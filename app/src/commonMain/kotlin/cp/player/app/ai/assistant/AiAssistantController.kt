package cp.player.app.ai.assistant

import cp.player.app.AppModel
import cp.player.app.ai.assistant.tools.AssistantToolContext
import cp.player.app.ai.assistant.tools.buildAudioTools
import cp.player.app.ai.assistant.tools.buildCoreMetaTools
import cp.player.app.ai.assistant.tools.buildInsightsTools
import cp.player.app.ai.assistant.tools.buildLocalAndDownloadTools
import cp.player.app.ai.assistant.tools.buildLyricsTools
import cp.player.app.ai.assistant.tools.buildNavigationTools
import cp.player.app.ai.assistant.tools.buildPlaybackTools
import cp.player.app.ai.assistant.tools.buildPlaylistTools
import cp.player.app.ai.assistant.tools.buildSearchTools
import cp.player.app.ai.assistant.tools.buildSettingsTools
import cp.player.app.ai.assistant.tools.buildSystemTools
import cp.player.app.presentation.navigation.AppNavigator
import cp.player.app.presentation.navigation.AppRoute
import cp.player.core.ai.AgentApprovalDecision
import cp.player.core.ai.AgentApprovalRequest
import cp.player.core.ai.AgentLoopConfig
import cp.player.core.ai.AgentLoopEngine
import cp.player.core.ai.AgentLoopEvent
import cp.player.core.ai.AgentLoopOutcome
import cp.player.core.ai.AiAgentMessage
import cp.player.core.ai.AiConfigManager
import cp.player.core.ai.AiFeatureId
import cp.player.core.ai.RichAgentTool
import cp.player.core.ai.ToolCategory
import cp.player.core.ai.ToolRiskLevel
import cp.player.core.util.PlatformDispatchers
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
    private var navigatorRef: (() -> AppNavigator?) = { null }
    private var currentRouteSummaryProvider: (() -> String) = { "unknown" }

    // 每个会话独立记录已加载的工具包与指南（避免会话间串污染）
    private val loadedPacksBySession = LinkedHashMap<String, LinkedHashSet<String>>()
    private val loadedGuidesBySession = LinkedHashMap<String, LinkedHashSet<String>>()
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
        availableToolsOfPack = { packId -> toolsByPack[packId].orEmpty().map { it.spec.name } },
        updateProfile = { action, category, value -> applyProfileToolAction(action, category, value) },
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
        _state.update { it.copy(profile = loadedProfile) }
        val defaultMode = AssistantMode.fromWire(AiConfigManager.instance.currentConfig.aiAssistantDefaultMode)
        val index = store.loadIndex()
        if (index.isNotEmpty()) {
            val first = index.first()
            val data = store.loadSession(first.id)
            val loadedPacks = LinkedHashSet<String>(data?.loadedPacks.orEmpty())
            loadedPacksBySession[first.id] = loadedPacks
            loadedGuidesBySession[first.id] = LinkedHashSet(loadedPacks)
            _state.update {
                it.copy(
                    sessions = index,
                    activeSessionId = first.id,
                    activeSessionTitle = data?.meta?.title ?: first.title,
                    messages = data?.messages.orEmpty().map { m -> m.copy(isStreaming = false) },
                    mode = data?.meta?.mode ?: first.mode,
                    loadedPacks = loadedPacks.toSet(),
                    maxSteps = AiConfigManager.instance.currentConfig.aiAssistantMaxSteps.coerceIn(2, 30),
                )
            }
        } else {
            createNewSession(defaultMode = defaultMode)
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
        persistActiveSession()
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

    fun createNewSession(defaultMode: AssistantMode? = null) {
        stopGeneration()
        val id = "s_${currentTimeMillis()}_${sessionSeq++}"
        val mode = defaultMode ?: _state.value.mode
        val meta = AssistantSessionMeta(
            id = id,
            title = "新对话",
            updatedAtMs = currentTimeMillis(),
            mode = mode,
        )
        loadedPacksBySession[id] = LinkedHashSet()
        loadedGuidesBySession[id] = LinkedHashSet()
        _state.update { st ->
            val nextSessions = (listOf(meta) + st.sessions).take(MAX_SESSIONS)
            st.copy(
                sessions = nextSessions,
                activeSessionId = id,
                activeSessionTitle = meta.title,
                messages = emptyList(),
                loadedPacks = emptySet(),
                attachedChips = emptyList(),
                pausedCanContinue = false,
                pendingApproval = null,
                statusLine = "",
                currentStep = 0,
                mode = mode,
                trustedCategories = emptySet(),
            )
        }
        store.saveIndex(_state.value.sessions)
        store.saveSession(AssistantSessionData(meta = meta))
    }

    fun selectSession(sessionId: String) {
        if (sessionId == _state.value.activeSessionId) return
        stopGeneration()
        val data = store.loadSession(sessionId)
        val meta = data?.meta ?: _state.value.sessions.firstOrNull { it.id == sessionId } ?: return
        val packs = LinkedHashSet(data?.loadedPacks.orEmpty())
        loadedPacksBySession[sessionId] = packs
        loadedGuidesBySession[sessionId] = LinkedHashSet(packs)
        _state.update { st ->
            st.copy(
                activeSessionId = sessionId,
                activeSessionTitle = meta.title,
                messages = data?.messages.orEmpty().map { m -> m.copy(isStreaming = false) },
                mode = meta.mode,
                loadedPacks = packs.toSet(),
                pausedCanContinue = false,
                pendingApproval = null,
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
        activeJob?.cancel()
        activeJob = null
        _state.update { st ->
            st.copy(
                isRunning = false,
                pendingApproval = null,
                statusLine = if (st.isRunning) "已停止" else st.statusLine,
                messages = st.messages.map { m -> if (m.isStreaming) m.copy(isStreaming = false) else m },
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
        persistActiveSession()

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

            val allowTools = mode != AssistantMode.CHAT
            val maxSteps = when (mode) {
                AssistantMode.CHAT -> 1
                AssistantMode.AUTO -> minOf(config.aiAssistantMaxSteps.coerceIn(2, 30), 10)
                AssistantMode.AGENT -> config.aiAssistantMaxSteps.coerceIn(2, 30)
            }
            val loopConfig = AgentLoopConfig(
                maxSteps = maxSteps,
                maxCallsPerStep = 6,
                maxTotalToolCalls = maxSteps * 4,
                turnTimeoutMs = 60_000L,
                temperature = if (mode == AssistantMode.CHAT) config.temperature else minOf(config.temperature, 0.4f),
                modelOverride = config.effectiveModelFor(AiFeatureId.AI_ASSISTANT),
                allowTools = allowTools,
                debugFeature = "AI 助手 (${mode.label})",
            )

            val outcome = try {
                engine.run(
                    config = config,
                    loopConfig = loopConfig,
                    messages = llmMessages,
                    systemPromptProvider = {
                        val snapshot = buildCompactLiveContext()
                        val profile = _state.value.profile
                        if (mode == AssistantMode.CHAT) {
                            AssistantGuides.buildInstantChatPrompt(profile, snapshot)
                        } else {
                            AssistantGuides.buildCompactSystemPrompt(
                                mode = mode,
                                persona = profile,
                                contextSnapshot = snapshot,
                                loadedPacks = currentLoadedPacks(sessionId),
                                includeGuides = loadedGuidesBySession[sessionId].orEmpty(),
                            )
                        }
                    },
                    toolsProvider = { buildActiveTools(sessionId) },
                    approvalHandler = { req -> requestApproval(req, assistantMsgId) },
                    registerUndo = { label, action -> registerUndoAction(label, action) },
                    onVerifiedTracks = { ids ->
                        platformSynchronized(verifiedTracks) { verifiedTracks.addAll(ids) }
                        _state.update { it.copy(verifiedTrackIds = verifiedTracks.toSet()) }
                    },
                    onEvent = { ev -> handleEngineEvent(assistantMsgId, ev) },
                )
            } catch (ce: CancellationException) {
                updateAssistantMessage(assistantMsgId) { it.copy(isStreaming = false) }
                throw ce
            } catch (t: Throwable) {
                updateAssistantMessage(assistantMsgId) {
                    it.copy(
                        content = it.content.ifBlank { "执行出错：${t.message ?: "未知错误"}" },
                        isStreaming = false,
                        isError = true,
                    )
                }
                AgentLoopOutcome.Failed(t.message ?: "未知错误")
            }

            _state.update { st ->
                st.copy(
                    isRunning = false,
                    pendingApproval = null,
                    pausedCanContinue = outcome is AgentLoopOutcome.Paused,
                    statusLine = when (outcome) {
                        is AgentLoopOutcome.Completed -> "已完成（${outcome.steps} 步）"
                        is AgentLoopOutcome.Paused -> "已暂停（${outcome.steps} 步）"
                        is AgentLoopOutcome.Failed -> "失败：${outcome.message.take(40)}"
                    },
                )
            }
            activeJob = null
            persistActiveSession()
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
                    it.copy(isStreaming = false, pausedReason = ev.reason, totalSteps = ev.completedSteps)
                }
            }
            is AgentLoopEvent.Finished -> {
                updateAssistantMessage(messageId) { msg ->
                    msg.copy(
                        content = msg.content.ifBlank { ev.finalText },
                        reasoning = msg.reasoning.ifBlank { ev.reasoningSummary },
                        isStreaming = false,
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

    private fun currentLoadedPacks(sessionId: String = _state.value.activeSessionId): Set<String> =
        loadedPacksBySession[sessionId]?.toSet().orEmpty()

    private fun buildActiveTools(sessionId: String): List<RichAgentTool> {
        val result = LinkedHashMap<String, RichAgentTool>()
        coreTools.forEach { result[it.spec.name] = it }
        loadedPacksBySession[sessionId].orEmpty().forEach { packId ->
            toolsByPack[packId].orEmpty().forEach { result[it.spec.name] = it }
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

    private fun persistActiveSession() {
        val st = _state.value
        val sid = st.activeSessionId.ifBlank { return }
        val preview = st.messages.lastOrNull { it.content.isNotBlank() }?.content
            ?.replace('\n', ' ')
            ?.take(60)
            .orEmpty()
        val meta = AssistantSessionMeta(
            id = sid,
            title = st.activeSessionTitle.ifBlank { "新对话" },
            updatedAtMs = currentTimeMillis(),
            messageCount = st.messages.size,
            preview = preview,
            pinned = st.sessions.firstOrNull { it.id == sid }?.pinned ?: false,
            mode = st.mode,
        )
        val nextSessions = (listOf(meta) + st.sessions.filterNot { it.id == sid })
            .sortedWith(compareByDescending<AssistantSessionMeta> { it.pinned }.thenByDescending { it.updatedAtMs })
            .take(MAX_SESSIONS)
        _state.update { it.copy(sessions = nextSessions) }
        store.saveIndex(nextSessions)
        store.saveSession(
            AssistantSessionData(
                meta = meta,
                messages = st.messages.map { it.copy(isStreaming = false) },
                loadedPacks = currentLoadedPacks(sid).toList(),
            ),
        )
    }
}
