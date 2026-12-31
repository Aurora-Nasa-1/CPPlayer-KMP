package cp.player.app.ai.assistant

import cp.player.app.AppModel
import cp.player.app.ai.assistant.tools.AssistantMcpRemoteTool
import cp.player.app.ai.assistant.tools.AssistantToolContext
import cp.player.app.ai.assistant.tools.AssistantWorkspaceCallbacks
import cp.player.app.ai.assistant.tools.buildAudioTools
import cp.player.app.ai.assistant.tools.buildCoreMetaTools
import cp.player.app.ai.assistant.tools.buildInsightsTools
import cp.player.app.ai.assistant.tools.buildLocalAndDownloadTools
import cp.player.app.ai.assistant.tools.buildLyricsTools
import cp.player.app.ai.assistant.tools.buildNavigationTools
import cp.player.app.ai.assistant.tools.buildPlaybackTools
import cp.player.app.ai.assistant.tools.buildPlaylistTools
import cp.player.app.ai.assistant.tools.buildScriptTools
import cp.player.app.ai.assistant.tools.buildSearchTools
import cp.player.app.ai.assistant.tools.buildSettingsTools
import cp.player.app.ai.assistant.tools.buildSkillTools
import cp.player.app.ai.assistant.tools.buildSystemTools
import cp.player.app.ai.assistant.tools.buildWorkspaceCodingTools
import cp.player.app.presentation.navigation.AppNavigator
import cp.player.app.presentation.navigation.AppRoute
import cp.player.core.MusicBackend
import cp.player.core.ai.AgentApprovalDecision
import cp.player.core.ai.AgentApprovalRequest
import cp.player.core.ai.AgentChoicePrompt
import cp.player.core.ai.AgentLoopConfig
import cp.player.core.ai.AgentLoopEngine
import cp.player.core.ai.AgentLoopEvent
import cp.player.core.ai.AgentLoopOutcome
import cp.player.core.ai.AiAgentMessage
import cp.player.core.ai.AiConfigManager
import cp.player.core.ai.AiFeatureId
import cp.player.core.ai.AssistantFileBackend
import cp.player.core.ai.AssistantJsSandbox
import cp.player.core.ai.AssistantShellRunner
import cp.player.core.ai.AssistantWorkspaceSnapshot
import cp.player.core.ai.McpServerScope
import cp.player.core.ai.RichAgentTool
import cp.player.core.ai.ToolCategory
import cp.player.core.ai.ToolRiskLevel
import cp.player.core.util.PlatformDispatchers
import cp.player.core.util.PlatformSupport
import cp.player.core.util.currentTimeMillis
import cp.player.core.util.platformSynchronized
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * 独立 AI 助手工作台的核心状态与编排器（应用级单例，切页面/收起不中断后台 Agent 循环）。
 */
class AiAssistantController internal constructor(
    private val store: AiAssistantStore = AiAssistantStore(),
    private val engine: AgentLoopEngine = AgentLoopEngine(),
    private val profileManager: AssistantProfileManager = AssistantProfileManager(),
    internal val skillManager: AssistantSkillManager = AssistantSkillManager(),
) {
    companion object {
        val shared: AiAssistantController by lazy { AiAssistantController() }

        private const val MAX_SESSIONS = 40
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val undoLock = Any()
    private val undoActions = LinkedHashMap<String, Pair<String, suspend () -> Result<String>>>()
    private var undoSeq = 1
    private var sessionSeq = 1
    private var msgSeq = 1

    private var activeJob: Job? = null
    private var pendingApprovalDeferred: CompletableDeferred<AgentApprovalDecision>? = null
    private var pendingQuestionDeferred: CompletableDeferred<String?>? = null
    private var navigatorRef: (() -> AppNavigator?) = { null }
    private var currentRouteSummaryProvider: (() -> String) = { "unknown" }

    // 每个会话独立记录已加载的工具包、指南、技能、MCP 服务、工作区授权（避免会话间串污染）
    private val loadedPacksBySession = LinkedHashMap<String, LinkedHashSet<String>>()
    private val loadedGuidesBySession = LinkedHashMap<String, LinkedHashSet<String>>()
    private val loadedSkillsBySession = LinkedHashMap<String, LinkedHashSet<String>>()
    private val loadedMcpBySession = LinkedHashMap<String, LinkedHashSet<String>>()
    private val dynamicMcpToolsBySession = LinkedHashMap<String, LinkedHashMap<String, List<RichAgentTool>>>()
    private val grantedRootsBySession = LinkedHashMap<String, LinkedHashSet<String>>()
    private val trustedCmdPrefixesBySession = LinkedHashMap<String, LinkedHashSet<String>>()
    private val workspaceSnapshotCache = LinkedHashMap<String, AssistantWorkspaceSnapshot>()
    private val verifiedTracks = LinkedHashSet<String>()
    private val verifiedPlaylists = LinkedHashSet<String>()
    private var initialized = false

    private val _state = MutableStateFlow(AssistantUiState())
    val state: StateFlow<AssistantUiState> = _state.asStateFlow()

    // 所有工具按 pack id 惰性构建
    private val toolCtx = AssistantToolContext(
        navigatorProvider = { navigatorRef() },
        currentRouteSummaryProvider = { currentRouteSummaryProvider() },
        verifiedTrackIds = verifiedTracks,
        verifiedPlaylistIds = verifiedPlaylists,
        loadCapabilities = { packs, includeGuide -> loadCapabilitiesInternal(packs, includeGuide) },
        loadedPacksProvider = { currentLoadedPacks() },
        allPackIdsProvider = { AssistantGuides.allPacks.map { it.id } },
        availableToolsOfPack = { packId -> resolveToolsForPackId(packId).map { it.spec.name } },
        updateProfile = { action, category, value -> applyProfileToolAction(action, category, value) },
        loadCapabilitiesAsync = { packs, includeGuide -> loadCapabilitiesAsyncInternal(packs, includeGuide) },
    )

    private val workspaceCallbacks = AssistantWorkspaceCallbacks(
        allowedRootsProvider = { effectiveWorkspaceRoots() },
        primaryRootProvider = { effectiveWorkspaceRoots().firstOrNull() },
        isTrustedCommandPrefix = { prefix ->
            prefix.isNotBlank() && prefix in _state.value.trustedCommandPrefixes
        },
        onBlindReadBlocked = {
            _state.update { st -> st.copy(metrics = st.metrics.copy(blindReadBlocked = st.metrics.blindReadBlocked + 1)) }
        },
        onFileMutated = { path, added, removed ->
            _state.update { st ->
                val prev = st.workspaceChanges.firstOrNull { it.path == path }
                val updated = AssistantFileChangeSummary(
                    path = path,
                    addedLines = (prev?.addedLines ?: 0) + added,
                    removedLines = (prev?.removedLines ?: 0) + removed,
                )
                st.copy(workspaceChanges = st.workspaceChanges.filterNot { it.path == path } + updated)
            }
        },
        onRequestShellApproval = { command, cwd, destructive ->
            val prefix = AssistantShellRunner.commandTrustPrefix(command)
            val msgId = _state.value.messages.lastOrNull { it.role == AssistantMessageRole.ASSISTANT }?.id.orEmpty()
            val req = AgentApprovalRequest(
                callId = "shell_${currentTimeMillis()}",
                toolName = "run_checks",
                displayLabel = if (destructive) "高风险命令" else "执行命令",
                riskLevel = if (destructive) ToolRiskLevel.DESTRUCTIVE else ToolRiskLevel.MUTATION,
                category = ToolCategory.CODING,
                summary = buildString {
                    append(command.take(140))
                    if (!cwd.isNullOrBlank()) append("\n目录：$cwd")
                    if (!destructive && prefix.isNotBlank()) append("\n（信任「编程与命令」可免重复确认）")
                },
                argumentsJson = command,
            )
            val dec = requestApproval(req, msgId)
            if (dec == AgentApprovalDecision.ALLOW_CATEGORY_FOR_SESSION && !destructive && prefix.isNotBlank()) {
                val sid = _state.value.activeSessionId
                trustedCmdPrefixesBySession.getOrPut(sid) { LinkedHashSet() } += prefix
                _state.update { it.copy(trustedCommandPrefixes = trustedCmdPrefixesBySession[sid]?.toSet().orEmpty()) }
            }
            dec != AgentApprovalDecision.DENY
        },
        shellEnabledProvider = { AiConfigManager.instance.currentConfig.aiAssistantShellEnabled },
    )

    private val coreTools: List<RichAgentTool> by lazy { buildCoreMetaTools(toolCtx) }
    private val toolsByPack: Map<String, List<RichAgentTool>> by lazy {
        mapOf(
            "playback" to buildPlaybackTools(toolCtx),
            "search" to buildSearchTools(toolCtx),
            "playlist" to buildPlaylistTools(toolCtx),
            "lyrics" to buildLyricsTools(toolCtx),
            "audio" to buildAudioTools(toolCtx),
            "local" to buildLocalAndDownloadTools(toolCtx),
            "insights" to buildInsightsTools(toolCtx),
            "navigation" to buildNavigationTools(toolCtx),
            "settings" to buildSettingsTools(toolCtx),
            "system" to buildSystemTools(toolCtx),
            "coding" to buildWorkspaceCodingTools(workspaceCallbacks),
            "script" to buildScriptTools { AiConfigManager.instance.currentConfig.aiAssistantJsTimeoutSec },
            "skill" to buildSkillTools(skillManager) { skillId ->
                val sid = _state.value.activeSessionId
                loadedSkillsBySession.getOrPut(sid) { LinkedHashSet() } += skillId
                _state.update { st ->
                    val skills = loadedSkillsBySession[sid]?.toSet().orEmpty()
                    st.copy(
                        loadedSkills = skills,
                        metrics = st.metrics.copy(loadedSkillCount = skills.size),
                    )
                }
            },
            "ux" to emptyList(), // UX 工具（A2UI / Todo / Choice）已在核心包内常驻
        )
    }

    /** 绑定当前界面导航器与当前路由摘要提供器（由 `AiAssistantScreen` 或主壳层注册）。 */
    fun bindHost(
        navigatorProvider: () -> AppNavigator?,
        routeSummaryProvider: () -> String = { navigatorProvider()?.currentKey ?: "main" },
    ) {
        navigatorRef = navigatorProvider
        currentRouteSummaryProvider = routeSummaryProvider
    }

    /** 确保会话列表与活动会话已从本地存储加载。 */
    fun ensureInitialized() {
        if (initialized) return
        initialized = true
        val loadedProfile = profileManager.load()
        val skills = runCatching { skillManager.listSkills() }.getOrDefault(emptyList())
        _state.update {
            it.copy(
                profile = loadedProfile,
                availableSkills = skills,
                jsAvailable = AssistantJsSandbox.isAvailable,
                shellAvailable = AssistantShellRunner.isAvailable,
            )
        }
        val defaultMode = AssistantMode.fromWire(AiConfigManager.instance.currentConfig.aiAssistantDefaultMode)
        val index = store.loadIndex()
        if (index.isNotEmpty()) {
            val first = index.first()
            val data = store.loadSession(first.id)
            val loadedPacks = LinkedHashSet<String>(data?.loadedPacks.orEmpty())
            val loadedSkills = LinkedHashSet<String>(data?.loadedSkills.orEmpty())
            val loadedMcps = LinkedHashSet<String>(data?.loadedMcpServers.orEmpty())
            val grantedRoots = LinkedHashSet<String>(data?.grantedWorkspaceRoots.orEmpty())
            val trustedCmds = LinkedHashSet<String>(data?.trustedCommandPrefixes.orEmpty())
            val wsRoot = data?.meta?.workspaceRoot ?: first.workspaceRoot
            if (!wsRoot.isNullOrBlank()) grantedRoots += wsRoot
            loadedPacksBySession[first.id] = loadedPacks
            loadedGuidesBySession[first.id] = LinkedHashSet(loadedPacks)
            loadedSkillsBySession[first.id] = loadedSkills
            loadedMcpBySession[first.id] = loadedMcps
            grantedRootsBySession[first.id] = grantedRoots
            trustedCmdPrefixesBySession[first.id] = trustedCmds
            val allRoots = effectiveWorkspaceRoots(first.id)
            _state.update {
                it.copy(
                    sessions = index,
                    activeSessionId = first.id,
                    activeSessionTitle = data?.meta?.title ?: first.title,
                    messages = data?.messages.orEmpty().map { m -> m.copy(isStreaming = false) },
                    mode = data?.meta?.mode ?: first.mode,
                    loadedPacks = loadedPacks.toSet(),
                    loadedSkills = loadedSkills.toSet(),
                    loadedMcpServers = loadedMcps.toSet(),
                    workspaceRoots = allRoots,
                    workspaceLabel = wsRoot?.let(::extractBasename) ?: allRoots.firstOrNull()?.let(::extractBasename).orEmpty(),
                    activeWorkspaceRoot = wsRoot,
                    knownWorkspaces = computeKnownWorkspaces(index),
                    trustedCommandPrefixes = trustedCmds.toSet(),
                    maxSteps = AiConfigManager.instance.currentConfig.aiAssistantMaxSteps.coerceIn(2, 40),
                )
            }
        } else {
            createNewSession(defaultMode = defaultMode)
        }
    }

    /** 刷新本地已安装的 SKILL.md 技能列表。 */
    fun refreshSkills() {
        val list = runCatching { skillManager.listSkills() }.getOrDefault(emptyList())
        _state.update { it.copy(availableSkills = list) }
    }

    /** 将外部目录附加为当前会话的工作区（自动采集 <=250ms 瞬时快照，并绑定会话工作区归属）。 */
    fun attachExternalDirectory(dirPath: String) {
        val canon = AssistantFileBackend.canonicalize(dirPath) ?: return
        val sid = _state.value.activeSessionId
        grantedRootsBySession.getOrPut(sid) { LinkedHashSet() } += canon
        val label = extractBasename(canon)
        val chip = AssistantContextChip(
            id = "dir_$canon",
            kind = AssistantContextChipKind.EXTERNAL_DIR,
            label = label,
            payloadId = canon,
        )
        _state.update { st ->
            val roots = effectiveWorkspaceRoots(sid)
            val nextSessions = st.sessions.map { m -> if (m.id == sid) m.copy(workspaceRoot = canon) else m }
            st.copy(
                sessions = nextSessions,
                workspaceRoots = roots,
                workspaceLabel = label,
                activeWorkspaceRoot = canon,
                knownWorkspaces = computeKnownWorkspaces(nextSessions),
                attachedChips = (st.attachedChips + chip).distinctBy { it.id },
            )
        }
        scope.launch(PlatformDispatchers.IO) {
            val snap = AssistantFileBackend.buildWorkspaceSnapshot(canon)
            workspaceSnapshotCache[canon] = snap
        }
        persistActiveSession(bumpTimestamp = false)
    }

    /** 切换或解绑当前会话的主工作区（传 null 回到简单日常助手）。 */
    fun bindSessionWorkspace(root: String?) {
        val sid = _state.value.activeSessionId.ifBlank { return }
        val canon = root?.takeIf { it.isNotBlank() }?.let { AssistantFileBackend.canonicalize(it) ?: it }
        if (canon != null) {
            grantedRootsBySession.getOrPut(sid) { LinkedHashSet() } += canon
            scope.launch(PlatformDispatchers.IO) {
                workspaceSnapshotCache[canon] = AssistantFileBackend.buildWorkspaceSnapshot(canon)
            }
        }
        _state.update { st ->
            val nextSessions = st.sessions.map { m -> if (m.id == sid) m.copy(workspaceRoot = canon) else m }
            val roots = effectiveWorkspaceRoots(sid)
            st.copy(
                sessions = nextSessions,
                activeWorkspaceRoot = canon,
                workspaceRoots = roots,
                workspaceLabel = canon?.let(::extractBasename).orEmpty(),
                knownWorkspaces = computeKnownWorkspaces(nextSessions),
            )
        }
        persistActiveSession(bumpTimestamp = false)
    }

    /** 刷新已知工作区列表（如设置页增删持久目录后调用）。 */
    fun refreshKnownWorkspaces() {
        _state.update { st -> st.copy(knownWorkspaces = computeKnownWorkspaces(st.sessions)) }
    }

    /** 将外部文件附加为单次对话芯片（自动授权其所在父目录只读/编辑访问）。 */
    fun attachExternalFile(filePath: String) {
        val canon = AssistantFileBackend.canonicalize(filePath) ?: return
        val parent = canon.substringBeforeLast('/', canon.substringBeforeLast('\\', canon))
        val sid = _state.value.activeSessionId
        if (parent.isNotBlank() && AssistantFileBackend.isDirectory(parent)) {
            grantedRootsBySession.getOrPut(sid) { LinkedHashSet() } += parent
        }
        val label = extractBasename(canon)
        val chip = AssistantContextChip(
            id = "file_$canon",
            kind = AssistantContextChipKind.EXTERNAL_FILE,
            label = label,
            payloadId = canon,
        )
        _state.update { st ->
            val roots = effectiveWorkspaceRoots(sid)
            st.copy(
                workspaceRoots = roots,
                workspaceLabel = roots.firstOrNull()?.let(::extractBasename).orEmpty(),
                attachedChips = (st.attachedChips + chip).distinctBy { it.id },
            )
        }
        persistActiveSession(bumpTimestamp = false)
    }

    /** 将技能芯片附加到输入舱（输入 `/` 选择时触发）。 */
    fun attachSkillChip(manifest: AssistantSkillManifest) {
        val chip = AssistantContextChip(
            id = "skill_${manifest.id}",
            kind = AssistantContextChipKind.SKILL,
            label = manifest.name,
            payloadId = manifest.id,
        )
        _state.update { st ->
            st.copy(attachedChips = (st.attachedChips + chip).distinctBy { it.id })
        }
    }

    /** 应用从其他页面传入的种子上下文（提示词、附着芯片、可选自动发送）。 */
    fun applySeed(seed: AssistantSeedContext) {
        ensureInitialized()
        if (seed.chips.isNotEmpty()) {
            _state.update { st ->
                val merged = (st.attachedChips + seed.chips).distinctBy { it.id }
                st.copy(attachedChips = merged)
            }
        }
        seed.preferredMode?.let { setMode(it) }
        val prompt = seed.initialPrompt.trim()
        if (seed.autoSend && prompt.isNotEmpty() && !_state.value.isRunning) {
            sendMessage(prompt)
        }
    }

    fun setMode(mode: AssistantMode) {
        _state.update { it.copy(mode = mode) }
        persistActiveSession(bumpTimestamp = false)
    }

    fun toggleChip(chip: AssistantContextChip) {
        _state.update { st ->
            val exists = st.attachedChips.any { it.id == chip.id }
            val next = if (exists) st.attachedChips.filterNot { it.id == chip.id } else st.attachedChips + chip
            st.copy(attachedChips = next)
        }
    }

    fun removeChip(id: String) {
        _state.update { st -> st.copy(attachedChips = st.attachedChips.filterNot { it.id == id }) }
    }

    fun createNewSession(defaultMode: AssistantMode? = null, workspaceRoot: String? = null) {
        stopGeneration()
        val id = "s_${currentTimeMillis()}_${sessionSeq++}"
        val mode = defaultMode ?: _state.value.mode
        val canonWs = workspaceRoot?.takeIf { it.isNotBlank() }?.let { AssistantFileBackend.canonicalize(it) ?: it }
        val meta = AssistantSessionMeta(
            id = id,
            title = "新对话",
            updatedAtMs = currentTimeMillis(),
            mode = mode,
            workspaceRoot = canonWs,
        )
        loadedPacksBySession[id] = LinkedHashSet()
        loadedGuidesBySession[id] = LinkedHashSet()
        loadedSkillsBySession[id] = LinkedHashSet()
        loadedMcpBySession[id] = LinkedHashSet()
        dynamicMcpToolsBySession[id] = LinkedHashMap()
        grantedRootsBySession[id] = LinkedHashSet<String>().apply { if (canonWs != null) add(canonWs) }
        trustedCmdPrefixesBySession[id] = LinkedHashSet()
        val sessionRoots = if (canonWs != null) listOf(canonWs) else emptyList()
        _state.update { st ->
            val nextSessions = (listOf(meta) + st.sessions).take(MAX_SESSIONS)
            st.copy(
                sessions = nextSessions,
                activeSessionId = id,
                activeSessionTitle = meta.title,
                messages = emptyList(),
                loadedPacks = emptySet(),
                loadedSkills = emptySet(),
                loadedMcpServers = emptySet(),
                workspaceRoots = sessionRoots,
                workspaceLabel = canonWs?.let(::extractBasename).orEmpty(),
                activeWorkspaceRoot = canonWs,
                knownWorkspaces = computeKnownWorkspaces(nextSessions),
                workspaceChanges = emptyList(),
                attachedChips = emptyList(),
                pausedCanContinue = false,
                pendingApproval = null,
                pendingQuestion = null,
                statusLine = "",
                currentStep = 0,
                mode = mode,
                trustedCategories = emptySet(),
                trustedCommandPrefixes = emptySet(),
                metrics = AssistantSessionMetrics(),
            )
        }
        if (canonWs != null) {
            scope.launch(PlatformDispatchers.IO) {
                workspaceSnapshotCache[canonWs] = AssistantFileBackend.buildWorkspaceSnapshot(canonWs)
            }
        }
        store.saveIndex(_state.value.sessions)
        store.saveSession(AssistantSessionData(meta = meta, grantedWorkspaceRoots = sessionRoots))
    }

    /** 从指定消息分叉出一个全新会话（保留该消息及之前的完整历史、工作区与能力包）。 */
    fun forkSessionFromMessage(messageId: String) {
        val st = _state.value
        val idx = st.messages.indexOfFirst { it.id == messageId }
        if (idx < 0) return
        stopGeneration()
        val sid = "s_${currentTimeMillis()}_${sessionSeq++}"
        val sourceSid = st.activeSessionId
        val forkedMessages = st.messages.take(idx + 1).map { m -> m.copy(isStreaming = false) }
        val baseTitle = st.activeSessionTitle.removeSuffix(" (分支)").ifBlank { "新对话" }
        val forkTitle = "${baseTitle.take(18)} (分支)"
        val wsRoot = st.activeWorkspaceRoot
        val packs = LinkedHashSet(loadedPacksBySession[sourceSid].orEmpty())
        val guides = LinkedHashSet(loadedGuidesBySession[sourceSid].orEmpty())
        val skills = LinkedHashSet(loadedSkillsBySession[sourceSid].orEmpty())
        val mcps = LinkedHashSet(loadedMcpBySession[sourceSid].orEmpty())
        val roots = LinkedHashSet(grantedRootsBySession[sourceSid].orEmpty()).apply { if (wsRoot != null) add(wsRoot) }
        val cmds = LinkedHashSet(trustedCmdPrefixesBySession[sourceSid].orEmpty())
        val meta = AssistantSessionMeta(
            id = sid,
            title = forkTitle,
            updatedAtMs = currentTimeMillis(),
            messageCount = forkedMessages.size,
            preview = forkedMessages.lastOrNull { it.content.isNotBlank() }?.content?.replace('\n', ' ')?.take(60).orEmpty(),
            mode = st.mode,
            workspaceRoot = wsRoot,
            parentSessionId = sourceSid,
            forkedFromMessageId = messageId,
        )
        loadedPacksBySession[sid] = packs
        loadedGuidesBySession[sid] = guides
        loadedSkillsBySession[sid] = skills
        loadedMcpBySession[sid] = mcps
        dynamicMcpToolsBySession[sid] = LinkedHashMap()
        grantedRootsBySession[sid] = roots
        trustedCmdPrefixesBySession[sid] = cmds
        val allRoots = effectiveWorkspaceRoots(sid)
        _state.update { cur ->
            val nextSessions = (listOf(meta) + cur.sessions).take(MAX_SESSIONS)
            cur.copy(
                sessions = nextSessions,
                activeSessionId = sid,
                activeSessionTitle = forkTitle,
                messages = forkedMessages,
                loadedPacks = packs.toSet(),
                loadedSkills = skills.toSet(),
                loadedMcpServers = mcps.toSet(),
                workspaceRoots = allRoots,
                workspaceLabel = wsRoot?.let(::extractBasename).orEmpty(),
                activeWorkspaceRoot = wsRoot,
                knownWorkspaces = computeKnownWorkspaces(nextSessions),
                trustedCommandPrefixes = cmds.toSet(),
                workspaceChanges = emptyList(),
                pausedCanContinue = false,
                pendingApproval = null,
                pendingQuestion = null,
                statusLine = "已从消息分叉新会话",
                currentStep = 0,
            )
        }
        store.saveIndex(_state.value.sessions)
        store.saveSession(
            AssistantSessionData(
                meta = meta,
                messages = forkedMessages,
                loadedPacks = packs.toList(),
                loadedSkills = skills.toList(),
                loadedMcpServers = mcps.toList(),
                grantedWorkspaceRoots = roots.toList(),
                trustedCommandPrefixes = cmds.toList(),
            ),
        )
    }

    /** 修改用户消息；若 [resend] 为 true，则截断其后的消息并重新生成回复。 */
    fun editUserMessage(messageId: String, newContent: String, resend: Boolean = true) {
        if (_state.value.isRunning) return
        val clean = newContent.trim()
        if (clean.isEmpty()) return
        val msgs = _state.value.messages
        val idx = msgs.indexOfFirst { it.id == messageId && it.role == AssistantMessageRole.USER }
        if (idx < 0) return
        if (!resend) {
            _state.update { st ->
                st.copy(messages = st.messages.map { m -> if (m.id == messageId) m.copy(content = clean, isEdited = true) else m })
            }
            persistActiveSession(bumpTimestamp = false)
            return
        }
        val target = msgs[idx]
        _state.update { st ->
            st.copy(
                messages = msgs.take(idx),
                attachedChips = target.contextChips,
            )
        }
        sendMessage(clean)
    }

    /** 修改助手消息文本（原地更新并落盘）。 */
    fun editAssistantMessage(messageId: String, newContent: String) {
        if (_state.value.isRunning) return
        val idx = _state.value.messages.indexOfFirst { it.id == messageId && it.role == AssistantMessageRole.ASSISTANT }
        if (idx < 0) return
        _state.update { st ->
            st.copy(messages = st.messages.map { m -> if (m.id == messageId) m.copy(content = newContent.trim(), isEdited = true) else m })
        }
        persistActiveSession(bumpTimestamp = false)
    }

    fun selectSession(sessionId: String) {
        if (sessionId == _state.value.activeSessionId) return
        stopGeneration()
        val data = store.loadSession(sessionId)
        val meta = data?.meta ?: _state.value.sessions.firstOrNull { it.id == sessionId } ?: return
        val packs = LinkedHashSet(data?.loadedPacks.orEmpty())
        val skills = LinkedHashSet(data?.loadedSkills.orEmpty())
        val mcps = LinkedHashSet(data?.loadedMcpServers.orEmpty())
        val roots = LinkedHashSet(data?.grantedWorkspaceRoots.orEmpty())
        val cmds = LinkedHashSet(data?.trustedCommandPrefixes.orEmpty())
        val wsRoot = meta.workspaceRoot
        if (!wsRoot.isNullOrBlank()) roots += wsRoot
        loadedPacksBySession[sessionId] = packs
        loadedGuidesBySession[sessionId] = LinkedHashSet(packs)
        loadedSkillsBySession[sessionId] = skills
        loadedMcpBySession[sessionId] = mcps
        grantedRootsBySession[sessionId] = roots
        trustedCmdPrefixesBySession[sessionId] = cmds
        val allRoots = effectiveWorkspaceRoots(sessionId)
        _state.update { st ->
            st.copy(
                activeSessionId = sessionId,
                activeSessionTitle = meta.title,
                messages = data?.messages.orEmpty().map { m -> m.copy(isStreaming = false) },
                mode = meta.mode,
                loadedPacks = packs.toSet(),
                loadedSkills = skills.toSet(),
                loadedMcpServers = mcps.toSet(),
                workspaceRoots = allRoots,
                workspaceLabel = wsRoot?.let(::extractBasename) ?: allRoots.firstOrNull()?.let(::extractBasename).orEmpty(),
                activeWorkspaceRoot = wsRoot,
                knownWorkspaces = computeKnownWorkspaces(st.sessions),
                workspaceChanges = emptyList(),
                trustedCommandPrefixes = cmds.toSet(),
                pausedCanContinue = false,
                pendingApproval = null,
                pendingQuestion = null,
                statusLine = "",
                currentStep = 0,
            )
        }
    }

    fun togglePinSession(sessionId: String) {
        _state.update { st ->
            val next = st.sessions.map {
                if (it.id == sessionId) it.copy(pinned = !it.pinned) else it
            }.sortedWith(compareByDescending<AssistantSessionMeta> { it.pinned }.thenByDescending { it.updatedAtMs })
            store.saveIndex(next)
            st.copy(sessions = next)
        }
    }

    fun deleteSession(sessionId: String) {
        if (sessionId == _state.value.activeSessionId) stopGeneration()
        store.deleteSession(sessionId)
        loadedPacksBySession.remove(sessionId)
        loadedGuidesBySession.remove(sessionId)
        val remaining = _state.value.sessions.filterNot { it.id == sessionId }
        store.saveIndex(remaining)
        if (remaining.isEmpty()) {
            _state.update { it.copy(sessions = emptyList(), activeSessionId = "") }
            createNewSession()
        } else if (sessionId == _state.value.activeSessionId) {
            _state.update { it.copy(sessions = remaining, activeSessionId = "") }
            selectSession(remaining.first().id)
        } else {
            _state.update { it.copy(sessions = remaining) }
        }
    }

    fun clearAllSessions() {
        stopGeneration()
        store.clearAll()
        loadedPacksBySession.clear()
        loadedGuidesBySession.clear()
        _state.update { it.copy(sessions = emptyList(), activeSessionId = "") }
        createNewSession()
    }

    // ============ 人设与随对话学习画像 ============

    fun selectPersona(preset: AssistantPersonaPreset) {
        updateProfileState { it.copy(persona = preset) }
    }

    fun updateCustomPersona(name: String, prompt: String) {
        updateProfileState { it.copy(persona = AssistantPersonaPreset.CUSTOM, customPersonaName = name.trim().take(20), customPersonaPrompt = prompt.trim().take(220)) }
    }

    fun updatePreferredUserName(name: String) {
        updateProfileState { it.copy(preferredUserName = name.trim().take(16)) }
    }

    fun setAutoLearnEnabled(enabled: Boolean) {
        updateProfileState { it.copy(autoLearnEnabled = enabled) }
    }

    fun removeUserTrait(idOrKeyword: String) {
        val next = profileManager.forgetTrait(_state.value.profile, idOrKeyword)
        _state.update { it.copy(profile = next) }
    }

    fun clearUserTraits() {
        updateProfileState { it.copy(traits = emptyList(), recentImpression = "") }
    }

    private fun updateProfileState(transform: (AssistantUserProfile) -> AssistantUserProfile) {
        val next = transform(_state.value.profile)
        profileManager.save(next)
        _state.update { it.copy(profile = next) }
    }

    private fun applyProfileToolAction(action: String, category: String, value: String): String {
        val cur = _state.value.profile
        return when (action.lowercase()) {
            "set_name" -> {
                updateProfileState { it.copy(preferredUserName = value.trim().take(16)) }
                "以后会称呼你为「${value.trim()}」"
            }
            "forget" -> {
                val next = profileManager.forgetTrait(cur, value)
                _state.update { it.copy(profile = next) }
                "已忘掉与「$value」相关的偏好"
            }
            else -> {
                val next = profileManager.upsertTrait(cur, category, value)
                _state.update { it.copy(profile = next) }
                "已记住：$value"
            }
        }
    }

    /** 响应用户在审批卡片上的点击。 */
    fun resolveApproval(decision: AgentApprovalDecision) {
        val pending = _state.value.pendingApproval
        if (pending != null && decision == AgentApprovalDecision.ALLOW_CATEGORY_FOR_SESSION) {
            _state.update { it.copy(trustedCategories = it.trustedCategories + pending.category) }
        }
        _state.update { it.copy(pendingApproval = null) }
        pendingApprovalDeferred?.complete(decision)
        pendingApprovalDeferred = null
    }

    /** 响应阻塞式 AI Ask 提问卡片（null 表示跳过）。 */
    fun resolveQuestion(answer: String?) {
        _state.update { it.copy(pendingQuestion = null) }
        pendingQuestionDeferred?.complete(answer)
        pendingQuestionDeferred = null
    }

    /** 撤销某次可逆工具执行。 */
    fun undoToolAction(messageId: String, callId: String, undoId: String) {
        val entry = platformSynchronized(undoLock) { undoActions.remove(undoId) } ?: return
        scope.launch {
            val result = entry.second.invoke()
            val note = result.fold(
                onSuccess = { "已撤销：$it" },
                onFailure = { "撤销失败：${it.message ?: "未知错误"}" },
            )
            updateToolCallRecord(messageId, callId) { rec ->
                rec.copy(
                    undone = result.isSuccess,
                    resultSummary = note,
                )
            }
            persistActiveSession()
        }
    }

    /** 停止正在进行的推理或工具循环。 */
    fun stopGeneration() {
        pendingApprovalDeferred?.complete(AgentApprovalDecision.DENY)
        pendingApprovalDeferred = null
        pendingQuestionDeferred?.complete(null)
        pendingQuestionDeferred = null
        activeJob?.cancel()
        activeJob = null
        _state.update { st ->
            st.copy(
                isRunning = false,
                pendingApproval = null,
                pendingQuestion = null,
                statusLine = if (st.isRunning) "已停止" else st.statusLine,
                messages = st.messages.map { m ->
                    if (m.isStreaming) m.copy(isStreaming = false, completedAtMs = currentTimeMillis()) else m
                },
            )
        }
        persistActiveSession()
    }

    /** 继续执行上一次因达到步数上限而暂停的 Agent 任务。 */
    fun continuePausedTask() {
        if (_state.value.isRunning) return
        sendMessage("请基于上面的进度继续完成未完成的任务。", isContinue = true)
    }

    /** 重新生成最后一条助手回复。 */
    fun regenerateLastResponse() {
        if (_state.value.isRunning) return
        val msgs = _state.value.messages
        val lastUserIdx = msgs.indexOfLast { it.role == AssistantMessageRole.USER }
        if (lastUserIdx < 0) return
        val lastUser = msgs[lastUserIdx]
        _state.update { it.copy(messages = msgs.take(lastUserIdx)) }
        _state.update { it.copy(attachedChips = lastUser.contextChips) }
        sendMessage(lastUser.content)
    }

    /** 快捷发送消息（支持附着芯片与三种模式）。 */
    fun sendMessage(rawText: String, isContinue: Boolean = false) {
        ensureInitialized()
        val text = rawText.trim()
        if (text.isEmpty() || _state.value.isRunning) return

        val config = AiConfigManager.instance.currentConfig
        val mode = _state.value.mode
        val chips = if (isContinue) emptyList() else _state.value.attachedChips
        val sessionId = _state.value.activeSessionId

        // 根据附着芯片智能预热相应能力包（不阻塞、仅省一轮往返）
        val prewarm = ArrayList<String>()
        chips.forEach { chip ->
            when (chip.kind) {
                AssistantContextChipKind.CURRENT_TRACK,
                AssistantContextChipKind.CURRENT_QUEUE,
                -> prewarm += "playback"
                AssistantContextChipKind.CURRENT_LYRICS -> prewarm += "lyrics"
                AssistantContextChipKind.CURRENT_ROUTE -> prewarm += "navigation"
                AssistantContextChipKind.HEALTH_LOGS -> prewarm += "system"
                AssistantContextChipKind.PLAYLIST -> prewarm += "playlist"
                AssistantContextChipKind.EXTERNAL_FILE,
                AssistantContextChipKind.EXTERNAL_DIR,
                -> if (config.aiAssistantFilesEnabled) prewarm += "coding"
                AssistantContextChipKind.SKILL -> if (config.aiAssistantSkillsEnabled) {
                    prewarm += "skill"
                    chip.payloadId?.let { sid ->
                        loadedSkillsBySession.getOrPut(sessionId) { LinkedHashSet() } += sid
                    }
                }
            }
        }
        if (prewarm.isNotEmpty()) {
            loadCapabilitiesInternal(prewarm.distinct(), includeGuide = true)
        }

        val now = currentTimeMillis()
        val userMsg = AssistantMessage(
            id = "u_${now}_${msgSeq++}",
            role = AssistantMessageRole.USER,
            content = text,
            contextChips = chips,
            createdAtMs = now,
            mode = mode,
        )
        val assistantMsgId = "a_${now}_${msgSeq++}"
        val assistantPlaceholder = AssistantMessage(
            id = assistantMsgId,
            role = AssistantMessageRole.ASSISTANT,
            content = "",
            createdAtMs = now + 1,
            startedAtMs = now + 1,
            mode = mode,
            isStreaming = true,
        )

        val newTitle = if (_state.value.messages.isEmpty()) {
            text.replace('\n', ' ').take(22)
        } else {
            _state.value.activeSessionTitle
        }

        _state.update { st ->
            st.copy(
                activeSessionTitle = newTitle,
                messages = st.messages + userMsg + assistantPlaceholder,
                attachedChips = emptyList(),
                isRunning = true,
                pausedCanContinue = false,
                statusLine = if (mode == AssistantMode.CHAT) "正在思考…" else "正在准备上下文与能力…",
                currentStep = 1,
                maxSteps = config.aiAssistantMaxSteps.coerceIn(2, 30),
            )
        }
        persistActiveSession(bumpTimestamp = true)

        // 构造给模型的历史消息（保留最近 14 条，附着上下文注入到最新用户消息）
        val llmMessages = buildLlmHistory(
            history = _state.value.messages.dropLast(1),
            attachedContextText = buildAttachedChipsSnapshot(chips),
        ).toMutableList()

        activeJob = scope.launch {
            if (!config.hasValidCredentials() || !config.isFeatureEnabled(AiFeatureId.AI_ASSISTANT)) {
                val msg = when {
                    !config.enabled -> "全局 AI 总开关已关闭，请前往「设置 → AI 与 A2UI」开启。"
                    !config.isFeatureEnabled(AiFeatureId.AI_ASSISTANT) -> "AI 助手功能开关已关闭，请前往 AI 设置开启。"
                    else -> "尚未配置 API Key，请点击上方快捷卡片前往 AI 设置完成配置。"
                }
                updateAssistantMessage(assistantMsgId) {
                    it.copy(content = msg, isStreaming = false, isError = true)
                }
                _state.update { it.copy(isRunning = false, statusLine = "未就绪") }
                persistActiveSession()
                return@launch
            }

            // Ask(CHAT) 模式：平时零工具轻快直出；若存在工作区/外部附件/MCP/技能则自动升级为「只读 Ask」
            val hasReadContext = chips.any {
                it.kind == AssistantContextChipKind.EXTERNAL_FILE ||
                    it.kind == AssistantContextChipKind.EXTERNAL_DIR ||
                    it.kind == AssistantContextChipKind.SKILL
            } || effectiveWorkspaceRoots(sessionId).isNotEmpty() ||
                config.effectiveMcpServers(McpServerScope.ASSISTANT).isNotEmpty()
            val isReadOnlyAsk = mode == AssistantMode.CHAT && hasReadContext
            val allowTools = mode != AssistantMode.CHAT || isReadOnlyAsk
            val maxSteps = when {
                mode == AssistantMode.CHAT && !isReadOnlyAsk -> 1
                isReadOnlyAsk -> 8
                mode == AssistantMode.AUTO -> minOf(config.aiAssistantMaxSteps.coerceIn(2, 40), 14)
                else -> config.aiAssistantMaxSteps.coerceIn(2, 40)
            }
            val spillDir = runCatching {
                "${PlatformSupport.dataDir(MusicBackend.instance.platformContext)}/ai-assistant/spills/$sessionId"
            }.getOrNull()
            val loopConfig = AgentLoopConfig(
                maxSteps = maxSteps,
                maxCallsPerStep = 6,
                maxTotalToolCalls = maxSteps * 4,
                turnTimeoutMs = if (mode == AssistantMode.AGENT) 120_000L else 75_000L,
                temperature = if (mode == AssistantMode.CHAT) config.temperature else minOf(config.temperature, 0.4f),
                modelOverride = config.effectiveModelFor(AiFeatureId.AI_ASSISTANT),
                allowTools = allowTools,
                nativeToolsEnabled = config.aiAssistantNativeToolsEnabled,
                promptToolsEnabled = config.aiAssistantPromptToolsEnabled,
                readOnlyOnly = isReadOnlyAsk,
                spillDir = spillDir,
                debugFeature = "AI 助手 (${mode.label})",
            )

            val stableSkillsLine = if (config.aiAssistantSkillsEnabled) {
                _state.value.availableSkills.joinToString(" | ") { "${it.id}: ${it.description.take(48)}" }
            } else ""
            val stableMcpLine = config.effectiveMcpServers(McpServerScope.ASSISTANT)
                .joinToString(" | ") { s ->
                    val count = AiConfigManager.instance.mcpPool.cachedToolCount(s.id)
                    val suffix = if (count != null) "(${count}工具)" else "(懒加载)"
                    "${s.effectiveAlias()}$suffix"
                }
            val workspaceAgents = effectiveWorkspaceRoots(sessionId).firstOrNull()?.let { root ->
                workspaceSnapshotCache[root]?.agentsMdSnippet
            }.orEmpty()
            val initialSnapshotNote = buildCompactLiveContext()

            val outcome = try {
                engine.run(
                    config = config,
                    loopConfig = loopConfig,
                    messages = llmMessages,
                    systemPromptProvider = {
                        val profile = _state.value.profile
                        when {
                            mode == AssistantMode.CHAT && !isReadOnlyAsk ->
                                AssistantGuides.buildInstantChatPrompt(profile, initialSnapshotNote)
                            isReadOnlyAsk ->
                                AssistantGuides.buildAskReadOnlyPrompt(
                                    persona = profile,
                                    skillsIndexLine = stableSkillsLine,
                                    mcpIndexLine = stableMcpLine,
                                    hasWorkspace = effectiveWorkspaceRoots(sessionId).isNotEmpty(),
                                )
                            else ->
                                AssistantGuides.buildCompactSystemPrompt(
                                    mode = mode,
                                    persona = profile,
                                    contextSnapshot = "",
                                    loadedPacks = currentLoadedPacks(sessionId),
                                    includeGuides = loadedGuidesBySession[sessionId].orEmpty(),
                                    skillsIndexLine = stableSkillsLine,
                                    mcpIndexLine = stableMcpLine,
                                    workspaceAgentsSnippet = workspaceAgents,
                                )
                        }
                    },
                    liveContextNoteProvider = {
                        val ws = effectiveWorkspaceRoots(sessionId).firstOrNull()?.let { root ->
                            workspaceSnapshotCache[root]?.summary
                        }
                        buildString {
                            append("[实时状态] ")
                            append(buildCompactLiveContext())
                            if (!ws.isNullOrBlank()) {
                                append('\n')
                                append(ws)
                            }
                        }
                    },
                    toolsProvider = { buildActiveTools(sessionId) },
                    approvalHandler = { req -> requestApproval(req, assistantMsgId) },
                    askUserHandler = { callId, prompt -> requestQuestion(callId, prompt) },
                    registerUndo = { label, action -> registerUndoAction(label, action) },
                    onVerifiedTracks = { ids ->
                        platformSynchronized(verifiedTracks) { verifiedTracks.addAll(ids) }
                        _state.update { it.copy(verifiedTrackIds = verifiedTracks.toSet()) }
                    },
                    onOutputSpilled = {
                        _state.update { st -> st.copy(metrics = st.metrics.copy(spilledOutputs = st.metrics.spilledOutputs + 1)) }
                    },
                    onEvent = { ev -> handleEngineEvent(assistantMsgId, ev) },
                )
            } catch (ce: CancellationException) {
                updateAssistantMessage(assistantMsgId) { it.copy(isStreaming = false, completedAtMs = currentTimeMillis()) }
                throw ce
            } catch (t: Throwable) {
                updateAssistantMessage(assistantMsgId) {
                    it.copy(
                        content = it.content.ifBlank { "执行出错：${t.message ?: "未知错误"}" },
                        isStreaming = false,
                        completedAtMs = currentTimeMillis(),
                        isError = true,
                    )
                }
                AgentLoopOutcome.Failed(t.message ?: "未知错误")
            }

            _state.update { st ->
                st.copy(
                    isRunning = false,
                    pendingApproval = null,
                    pendingQuestion = null,
                    pausedCanContinue = outcome is AgentLoopOutcome.Paused,
                    metrics = st.metrics.copy(turns = st.metrics.turns + 1),
                    statusLine = when (outcome) {
                        is AgentLoopOutcome.Completed -> "已完成（${outcome.steps} 步）"
                        is AgentLoopOutcome.Paused -> "已暂停（${outcome.steps} 步）"
                        is AgentLoopOutcome.Failed -> "失败：${outcome.message.take(40)}"
                    },
                )
            }
            activeJob = null
            persistActiveSession(bumpTimestamp = true)
            // 轻量后台沉淀用户偏好（不阻塞主界面、失败静默）
            val curProfile = _state.value.profile.copy(interactionCount = _state.value.profile.interactionCount + 1)
            profileManager.save(curProfile)
            _state.update { it.copy(profile = curProfile) }
            val replyText = _state.value.messages.firstOrNull { it.id == assistantMsgId }?.content.orEmpty()
            if (outcome is AgentLoopOutcome.Completed && profileManager.shouldDistill(text, curProfile.interactionCount)) {
                scope.launch(cp.player.core.util.PlatformDispatchers.IO) {
                    val distilled = profileManager.distillFromTurn(_state.value.profile, text, replyText)
                    if (distilled != _state.value.profile) {
                        _state.update { it.copy(profile = distilled) }
                    }
                }
            }
        }
    }

    private fun handleEngineEvent(messageId: String, ev: AgentLoopEvent) {
        when (ev) {
            is AgentLoopEvent.TurnStarted -> {
                _state.update {
                    it.copy(
                        currentStep = ev.step,
                        maxSteps = ev.maxSteps,
                        statusLine = if (ev.maxSteps == 1) "正在回答…" else "第 ${ev.step}/${ev.maxSteps} 步推理中…",
                    )
                }
            }
            is AgentLoopEvent.ReasoningDelta -> {
                updateAssistantMessage(messageId) { it.copy(reasoning = it.reasoning + ev.delta) }
            }
            is AgentLoopEvent.TextDelta -> {
                updateAssistantMessage(messageId) { it.copy(content = it.content + ev.delta) }
            }
            is AgentLoopEvent.ToolStarted -> {
                _state.update { it.copy(statusLine = "正在执行：${ev.displayLabel}") }
                val rec = AssistantToolCallRecord(
                    callId = ev.callId,
                    name = ev.name,
                    displayLabel = ev.displayLabel,
                    category = ev.category,
                    riskLevel = ev.riskLevel,
                    argumentsJson = ev.argumentsJson,
                    status = ToolCallUiStatus.RUNNING,
                )
                updateAssistantMessage(messageId) { msg ->
                    msg.copy(toolCalls = msg.toolCalls.filterNot { it.callId == ev.callId } + rec)
                }
            }
            is AgentLoopEvent.ToolFinished -> {
                val nextStatus = when {
                    ev.output.content.contains("\"cancelled\":true") -> ToolCallUiStatus.CANCELLED
                    ev.output.isError -> ToolCallUiStatus.FAILED
                    else -> ToolCallUiStatus.SUCCEEDED
                }
                val undoLabel = ev.undoId?.let { id ->
                    platformSynchronized(undoLock) { undoActions[id]?.first }
                }
                updateToolCallRecord(messageId, ev.callId) { rec ->
                    rec.copy(
                        status = nextStatus,
                        resultSummary = ev.output.summary.ifBlank {
                            if (ev.output.isError) "执行失败" else "完成"
                        },
                        resultPreview = ev.output.content.take(600),
                        elapsedMs = ev.elapsedMs,
                        isError = ev.output.isError,
                        undoId = ev.undoId,
                        undoLabel = undoLabel,
                    )
                }
            }
            is AgentLoopEvent.A2uiEmitted -> {
                updateAssistantMessage(messageId) { it.copy(a2uiMessages = it.a2uiMessages + ev.messages) }
            }
            is AgentLoopEvent.PlanUpdated -> {
                updateAssistantMessage(messageId) { it.copy(planItems = ev.items) }
            }
            is AgentLoopEvent.ChoiceRequested -> {
                updateAssistantMessage(messageId) { it.copy(choicePrompt = ev.prompt) }
            }
            is AgentLoopEvent.Paused -> {
                updateAssistantMessage(messageId) {
                    it.copy(isStreaming = false, completedAtMs = currentTimeMillis(), pausedReason = ev.reason, totalSteps = ev.completedSteps)
                }
            }
            is AgentLoopEvent.Finished -> {
                updateAssistantMessage(messageId) { msg ->
                    msg.copy(
                        content = msg.content.ifBlank { ev.finalText },
                        reasoning = msg.reasoning.ifBlank { ev.reasoningSummary },
                        isStreaming = false,
                        completedAtMs = currentTimeMillis(),
                        protocolLabel = ev.protocol.label,
                        totalSteps = ev.totalSteps,
                    )
                }
            }
            is AgentLoopEvent.Failed -> {
                updateAssistantMessage(messageId) { msg ->
                    msg.copy(
                        content = msg.content.ifBlank { ev.message },
                        isStreaming = false,
                        completedAtMs = currentTimeMillis(),
                        isError = true,
                    )
                }
            }
        }
    }

    private suspend fun requestApproval(
        req: AgentApprovalRequest,
        messageId: String,
    ): AgentApprovalDecision {
        val policy = AiConfigManager.instance.currentConfig.aiAssistantPermissionPolicy
        val autoAllowMutation = policy == "ASK_DESTRUCTIVE_ONLY" && req.riskLevel == ToolRiskLevel.MUTATION
        val sessionTrusted = req.category in _state.value.trustedCategories && req.riskLevel != ToolRiskLevel.DESTRUCTIVE
        if (autoAllowMutation || sessionTrusted) {
            return AgentApprovalDecision.ALLOW_ONCE
        }

        val deferred = CompletableDeferred<AgentApprovalDecision>()
        pendingApprovalDeferred = deferred
        updateToolCallRecord(messageId, req.callId) {
            it.copy(status = ToolCallUiStatus.AWAITING_APPROVAL, resultSummary = "等待你的确认")
        }
        _state.update {
            it.copy(
                statusLine = "等待确认：${req.displayLabel}",
                pendingApproval = AssistantPendingApproval(
                    callId = req.callId,
                    toolName = req.toolName,
                    displayLabel = req.displayLabel,
                    riskLevel = req.riskLevel,
                    category = req.category,
                    summary = req.summary,
                    argumentsJson = req.argumentsJson,
                ),
            )
        }
        val decision = deferred.await()
        if (decision != AgentApprovalDecision.DENY) {
            updateToolCallRecord(messageId, req.callId) {
                it.copy(status = ToolCallUiStatus.RUNNING, resultSummary = "正在执行…")
            }
        }
        return decision
    }

    private suspend fun requestQuestion(
        callId: String,
        prompt: AgentChoicePrompt,
    ): String? {
        val deferred = CompletableDeferred<String?>()
        pendingQuestionDeferred = deferred
        _state.update {
            it.copy(
                statusLine = "等待你的回答…",
                pendingQuestion = AssistantPendingQuestion(callId = callId, prompt = prompt),
            )
        }
        return deferred.await()
    }

    private fun registerUndoAction(label: String, action: suspend () -> Result<String>): String =
        platformSynchronized(undoLock) {
            val id = "undo_${undoSeq++}"
            undoActions[id] = label to action
            if (undoActions.size > 30) {
                val oldest = undoActions.keys.firstOrNull()
                if (oldest != null) undoActions.remove(oldest)
            }
            id
        }

    private fun loadCapabilitiesInternal(packs: List<String>, includeGuide: Boolean): List<String> {
        val sid = _state.value.activeSessionId
        val packSet = loadedPacksBySession.getOrPut(sid) { LinkedHashSet() }
        val guideSet = loadedGuidesBySession.getOrPut(sid) { LinkedHashSet() }
        val newlyLoaded = ArrayList<String>()
        for (raw in packs) {
            val id = raw.trim().lowercase()
            if (AssistantGuides.find(id) == null) continue
            packSet += id
            if (includeGuide) guideSet += id
            newlyLoaded += id
        }
        _state.update { it.copy(loadedPacks = packSet.toSet()) }
        return newlyLoaded
    }

    private suspend fun loadCapabilitiesAsyncInternal(packs: List<String>, includeGuide: Boolean): List<String> {
        val sid = _state.value.activeSessionId
        val regular = ArrayList<String>()
        val mcpAliases = ArrayList<String>()
        for (raw in packs) {
            val clean = raw.trim()
            if (clean.startsWith("mcp:", ignoreCase = true)) {
                mcpAliases += clean.substringAfter(':').trim().lowercase()
            } else {
                regular += clean
            }
        }
        val loaded = ArrayList(loadCapabilitiesInternal(regular, includeGuide))
        if (mcpAliases.isNotEmpty()) {
            val config = AiConfigManager.instance.currentConfig
            val pool = AiConfigManager.instance.mcpPool
            val servers = config.effectiveMcpServers(McpServerScope.ASSISTANT)
            val mcpSet = loadedMcpBySession.getOrPut(sid) { LinkedHashSet() }
            val toolBucket = dynamicMcpToolsBySession.getOrPut(sid) { LinkedHashMap() }
            for (alias in mcpAliases) {
                val server = servers.firstOrNull {
                    it.effectiveAlias() == alias || it.id.lowercase() == alias || it.name.lowercase() == alias
                } ?: continue
                val defs = pool.listTools(server).getOrNull() ?: continue
                val wrappers = defs.take(24).map { AssistantMcpRemoteTool(pool, server, it) }
                toolBucket[server.effectiveAlias()] = wrappers
                mcpSet += server.effectiveAlias()
                loaded += "mcp:${server.effectiveAlias()}"
            }
            _state.update { st ->
                val mcps = mcpSet.toSet()
                st.copy(
                    loadedMcpServers = mcps,
                    metrics = st.metrics.copy(loadedMcpCount = mcps.size),
                )
            }
        }
        return loaded
    }

    private fun resolveToolsForPackId(packId: String): List<RichAgentTool> {
        val sid = _state.value.activeSessionId
        if (packId.startsWith("mcp:", ignoreCase = true)) {
            val alias = packId.substringAfter(':').trim().lowercase()
            return dynamicMcpToolsBySession[sid]?.get(alias).orEmpty()
        }
        return toolsByPack[packId].orEmpty()
    }

    private fun effectiveWorkspaceRoots(sessionId: String = _state.value.activeSessionId): List<String> {
        val granted = grantedRootsBySession[sessionId].orEmpty()
        val bound = _state.value.sessions.firstOrNull { it.id == sessionId }?.workspaceRoot
        return buildList {
            if (!bound.isNullOrBlank()) add(bound)
            addAll(granted)
        }
            .mapNotNull { AssistantFileBackend.canonicalize(it) ?: it.takeIf(String::isNotBlank) }
            .distinct()
    }

    private fun computeKnownWorkspaces(sessions: List<AssistantSessionMeta>): List<String> =
        (AiConfigManager.instance.currentConfig.aiAssistantWorkspaceRoots + sessions.mapNotNull { it.workspaceRoot })
            .mapNotNull { AssistantFileBackend.canonicalize(it) ?: it.takeIf(String::isNotBlank) }
            .distinct()

    private fun extractBasename(path: String): String =
        path.trimEnd('/', '\\').substringAfterLast('/').substringAfterLast('\\').ifBlank { path }

    private fun currentLoadedPacks(sessionId: String = _state.value.activeSessionId): Set<String> =
        loadedPacksBySession[sessionId]?.toSet().orEmpty()

    private fun buildActiveTools(sessionId: String): List<RichAgentTool> {
        val result = LinkedHashMap<String, RichAgentTool>()
        val cfg = AiConfigManager.instance.currentConfig
        coreTools.forEach { result[it.spec.name] = it }
        loadedPacksBySession[sessionId].orEmpty().forEach { packId ->
            if (packId == "coding" && !cfg.aiAssistantFilesEnabled) return@forEach
            if (packId == "script" && !cfg.aiAssistantJsEnabled) return@forEach
            if (packId == "skill" && !cfg.aiAssistantSkillsEnabled) return@forEach
            toolsByPack[packId].orEmpty().forEach { result[it.spec.name] = it }
        }
        dynamicMcpToolsBySession[sessionId]?.values?.forEach { list ->
            list.forEach { result[it.spec.name] = it }
        }
        return result.values.toList()
    }

    private fun buildCompactLiveContext(): String = runCatching {
        val pb = AppModel.playback.state.value
        val track = pb.currentTrack?.let { "${it.name} - ${it.artist} (${if (pb.isPlaying) "播放中" else "已暂停"})" } ?: "无"
        val provider = runCatching { AppModel.backend.activeProviderName() }.getOrDefault("unknown")
        val route = currentRouteSummaryProvider()
        "音源=$provider | 曲目=$track | 队列=${pb.queue.size}首 | 页面=$route"
    }.getOrDefault("就绪")

    private fun buildAttachedChipsSnapshot(chips: List<AssistantContextChip>): String {
        if (chips.isEmpty()) return ""
        return buildString {
            appendLine("[用户附着上下文]")
            chips.forEach { chip ->
                when (chip.kind) {
                    AssistantContextChipKind.CURRENT_TRACK -> {
                        val t = runCatching { AppModel.playback.state.value.currentTrack }.getOrNull()
                        if (t != null) {
                            platformSynchronized(verifiedTracks) {
                                verifiedTracks += (t.originalMediaId?.ifBlank { null } ?: t.id)
                            }
                            appendLine("- 当前曲目: ${t.name} - ${t.artist} (album=${t.album.orEmpty()}, mediaId=${t.originalMediaId ?: t.id})")
                        }
                    }
                    AssistantContextChipKind.CURRENT_QUEUE -> {
                        val q = runCatching { AppModel.playback.state.value.queue }.getOrNull().orEmpty()
                        appendLine("- 当前队列共 ${q.size} 首，前 15 首:")
                        q.take(15).forEachIndexed { idx, t ->
                            appendLine("  $idx. ${t.title} - ${t.artist} [${t.mediaId}]")
                        }
                    }
                    AssistantContextChipKind.CURRENT_LYRICS -> {
                        val state = runCatching { AppModel.playback.state.value.lyrics }.getOrNull()
                        val lines = (state as? cp.player.core.playback.LyricsState.Success)?.lines.orEmpty()
                        appendLine("- 当前歌词片段（前 40 行）:")
                        lines.take(40).forEach { appendLine("  ${it.text}") }
                    }
                    AssistantContextChipKind.CURRENT_ROUTE -> {
                        appendLine("- 当前页面路由: ${currentRouteSummaryProvider()}")
                    }
                    AssistantContextChipKind.HEALTH_LOGS -> {
                        appendLine("- 已请求附着诊断日志，请按需调用 system 能力包中的诊断工具读取详情。")
                    }
                    AssistantContextChipKind.PLAYLIST -> {
                        appendLine("- 附着歌单: ${chip.label} (playlistId=${chip.payloadId.orEmpty()})")
                    }
                    AssistantContextChipKind.EXTERNAL_FILE -> {
                        val path = chip.payloadId.orEmpty()
                        val lines = AssistantFileBackend.lineCount(path)
                        val size = AssistantFileBackend.fileSize(path)
                        appendLine("- 附着外部文件: $path ($lines lines, ${size}B)")
                        if (size in 1..12_000 && lines in 1..250) {
                            AssistantFileBackend.readText(path, 12_000).getOrNull()?.let { content ->
                                appendLine("```\n$content\n```")
                            }
                        } else {
                            appendLine("  (请先用 code_outline / read_slices 分段或按符号读取)")
                        }
                    }
                    AssistantContextChipKind.EXTERNAL_DIR -> {
                        val path = chip.payloadId.orEmpty()
                        val snap = workspaceSnapshotCache[path] ?: AssistantFileBackend.buildWorkspaceSnapshot(path).also {
                            workspaceSnapshotCache[path] = it
                        }
                        appendLine("- 附着工作区目录: ${snap.summary}")
                    }
                    AssistantContextChipKind.SKILL -> {
                        val id = chip.payloadId.orEmpty()
                        skillManager.loadSkillBody(id)?.let { (_, body) ->
                            appendLine("- 已显式启用技能 `$id`:\n$body")
                        }
                    }
                }
            }
        }
    }

    private fun buildLlmHistory(
        history: List<AssistantMessage>,
        attachedContextText: String,
    ): List<AiAgentMessage> {
        val trimmed = history.takeLast(16)
        return trimmed.mapIndexed { idx, msg ->
            when (msg.role) {
                AssistantMessageRole.USER -> {
                    val isLastUser = idx == trimmed.indexOfLast { it.role == AssistantMessageRole.USER }
                    val text = if (isLastUser && attachedContextText.isNotBlank()) {
                        "$attachedContextText\n${msg.content}"
                    } else {
                        msg.content
                    }
                    AiAgentMessage.User(text)
                }
                AssistantMessageRole.ASSISTANT -> {
                    val toolNote = if (msg.toolCalls.isNotEmpty()) {
                        "\n[此前已执行工具: ${msg.toolCalls.joinToString(", ") { "${it.name}(${it.resultSummary})" }}]"
                    } else {
                        ""
                    }
                    AiAgentMessage.Assistant(text = (msg.content + toolNote).trim())
                }
            }
        }
    }

    private fun updateAssistantMessage(messageId: String, transform: (AssistantMessage) -> AssistantMessage) {
        _state.update { st ->
            st.copy(
                messages = st.messages.map { m -> if (m.id == messageId) transform(m) else m },
            )
        }
    }

    private fun updateToolCallRecord(
        messageId: String,
        callId: String,
        transform: (AssistantToolCallRecord) -> AssistantToolCallRecord,
    ) {
        updateAssistantMessage(messageId) { msg ->
            msg.copy(toolCalls = msg.toolCalls.map { rec -> if (rec.callId == callId) transform(rec) else rec })
        }
    }

    private fun persistActiveSession(bumpTimestamp: Boolean = false) {
        val st = _state.value
        val sid = st.activeSessionId.ifBlank { return }
        val existingMeta = st.sessions.firstOrNull { it.id == sid }
        val preview = st.messages.lastOrNull { it.content.isNotBlank() }?.content
            ?.replace('\n', ' ')
            ?.take(60)
            .orEmpty()
        val meta = AssistantSessionMeta(
            id = sid,
            title = st.activeSessionTitle.ifBlank { "新对话" },
            updatedAtMs = if (bumpTimestamp || existingMeta == null) currentTimeMillis() else existingMeta.updatedAtMs,
            messageCount = st.messages.size,
            preview = preview,
            pinned = existingMeta?.pinned ?: false,
            mode = st.mode,
            workspaceRoot = existingMeta?.workspaceRoot ?: st.activeWorkspaceRoot,
            parentSessionId = existingMeta?.parentSessionId,
            forkedFromMessageId = existingMeta?.forkedFromMessageId,
        )
        // 仅在真正发送/完成新消息时置顶重排；切换旧对话或改模式一律保持原顺序
        val nextSessions = if (bumpTimestamp || existingMeta == null) {
            (listOf(meta) + st.sessions.filterNot { it.id == sid })
                .sortedWith(compareByDescending<AssistantSessionMeta> { it.pinned }.thenByDescending { it.updatedAtMs })
                .take(MAX_SESSIONS)
        } else {
            st.sessions.map { if (it.id == sid) meta else it }
        }
        _state.update { it.copy(sessions = nextSessions) }
        store.saveIndex(nextSessions)
        store.saveSession(
            AssistantSessionData(
                meta = meta,
                messages = st.messages.map { it.copy(isStreaming = false) },
                loadedPacks = currentLoadedPacks(sid).toList(),
                loadedSkills = loadedSkillsBySession[sid]?.toList().orEmpty(),
                loadedMcpServers = loadedMcpBySession[sid]?.toList().orEmpty(),
                grantedWorkspaceRoots = grantedRootsBySession[sid]?.toList().orEmpty(),
                trustedCommandPrefixes = trustedCmdPrefixesBySession[sid]?.toList().orEmpty(),
            ),
        )
    }
}
