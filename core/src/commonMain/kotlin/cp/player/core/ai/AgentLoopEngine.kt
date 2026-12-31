package cp.player.core.ai

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** 工具风险级别（决定默认审批与撤销策略）。 */
@Serializable
enum class ToolRiskLevel {
    /** 只读查询，无副作用，默认自动执行。 */
    READ,

    /** 可逆轻量写入（切歌、队列追加、调 EQ、导航、渲染卡片等），默认自动执行并支持撤销。 */
    SAFE_WRITE,

    /** 状态/数据变更（创建歌单、批量增删歌单歌曲、改设置、发起下载、切音源等），默认需内联确认。 */
    MUTATION,

    /** 不可逆/破坏性操作（清空队列、删歌单、删云盘文件、清缓存、删下载），始终强制确认。 */
    DESTRUCTIVE,
}

/** 工具能力域分类（用于按需动态加载与权限按类信任）。 */
@Serializable
enum class ToolCategory(val key: String, val label: String) {
    CORE("core", "核心"),
    PLAYBACK("playback", "播控与队列"),
    SEARCH("search", "搜索与发现"),
    PLAYLIST("playlist", "歌单与收藏"),
    LYRICS("lyrics", "歌词与元数据"),
    AUDIO("audio", "音效与输出"),
    LOCAL("local", "本地与下载"),
    INSIGHTS("insights", "听歌统计"),
    NAVIGATION("navigation", "界面与路由"),
    SETTINGS("settings", "应用设置"),
    SYSTEM("system", "音源与诊断"),
    UX("ux", "交互与界面"),
    SKILL("skill", "技能"),
    MCP("mcp", "外部 MCP"),
    FILES("files", "外部文件"),
    CODING("coding", "编程与命令"),
    SCRIPT("script", "JS 沙箱"),
}

/** 单个工具的执行结果（支持附加撤销快照、内联 A2UI 卡片、任务计划与选项卡片）。 */
data class AgentToolOutput(
    val content: String,
    val isError: Boolean = false,
    val summary: String = "",
    val undoLabel: String? = null,
    val undoAction: (suspend () -> Result<String>)? = null,
    val a2uiMessages: List<String>? = null,
    val verifiedTrackIds: List<String> = emptyList(),
    val planItems: List<AgentPlanItem>? = null,
    val choicePrompt: AgentChoicePrompt? = null,
)

/** Agent 多步任务清单条目。 */
@Serializable
data class AgentPlanItem(
    val id: String,
    val title: String,
    val status: String, // "pending" | "in_progress" | "done" | "failed"
)

/** 单个交互提问条目（支持单选、多选与自由补充）。 */
@Serializable
data class AgentQuestion(
    val id: String = "q1",
    val question: String,
    val options: List<String> = emptyList(),
    val multiSelect: Boolean = false,
    val allowFreeText: Boolean = true,
)

/** Agent 向用户发起的结构化选择题卡片（支持单题兼容与多题分组真阻塞提问）。 */
@Serializable
data class AgentChoicePrompt(
    val question: String,
    val options: List<String>,
    val allowFreeText: Boolean = true,
    val multiSelect: Boolean = false,
    val questions: List<AgentQuestion> = emptyList(),
) {
    fun effectiveQuestions(): List<AgentQuestion> =
        if (questions.isNotEmpty()) {
            questions
        } else {
            listOf(
                AgentQuestion(
                    id = "q1",
                    question = question,
                    options = options,
                    multiSelect = multiSelect,
                    allowFreeText = allowFreeText,
                ),
            )
        }
}

/** 通用可调用工具接口（供 AI 助手与后续 Agent 复用）。 */
interface RichAgentTool {
    val spec: AiToolSpec
    val category: ToolCategory
    val riskLevel: ToolRiskLevel
    val displayLabel: String

    /** 面向审批卡片的人话影响说明（参数变化时可动态生成）。 */
    fun describeApproval(args: JsonObject): String = "$displayLabel：${spec.description.take(80)}"

    suspend fun execute(args: JsonObject): AgentToolOutput
}

/** 通用审批请求。 */
data class AgentApprovalRequest(
    val callId: String,
    val toolName: String,
    val displayLabel: String,
    val riskLevel: ToolRiskLevel,
    val category: ToolCategory,
    val summary: String,
    val argumentsJson: String,
)

/** 用户对单次审批请求的决定。 */
enum class AgentApprovalDecision {
    ALLOW_ONCE,
    ALLOW_CATEGORY_FOR_SESSION,
    DENY,
}

/** 运行时向上层 UI 派发的实时事件。 */
sealed interface AgentLoopEvent {
    data class TurnStarted(val step: Int, val maxSteps: Int) : AgentLoopEvent
    data class ReasoningDelta(val delta: String) : AgentLoopEvent
    data class TextDelta(val delta: String) : AgentLoopEvent
    data class ToolStarted(
        val callId: String,
        val name: String,
        val displayLabel: String,
        val category: ToolCategory,
        val riskLevel: ToolRiskLevel,
        val argumentsJson: String,
    ) : AgentLoopEvent

    data class ToolFinished(
        val callId: String,
        val name: String,
        val output: AgentToolOutput,
        val elapsedMs: Long,
        val undoId: String? = null,
    ) : AgentLoopEvent

    data class A2uiEmitted(val messages: List<String>) : AgentLoopEvent
    data class PlanUpdated(val items: List<AgentPlanItem>) : AgentLoopEvent
    data class ChoiceRequested(val prompt: AgentChoicePrompt) : AgentLoopEvent
    data class Paused(val completedSteps: Int, val reason: String) : AgentLoopEvent
    data class Finished(
        val finalText: String,
        val totalSteps: Int,
        val protocol: AiAgentTurnProtocol,
        val reasoningSummary: String,
    ) : AgentLoopEvent

    data class Failed(val message: String) : AgentLoopEvent
}

/** 单次循环执行配置。 */
data class AgentLoopConfig(
    val maxSteps: Int = 12,
    val maxCallsPerStep: Int = 6,
    val maxTotalToolCalls: Int = 40,
    val turnTimeoutMs: Long = 90_000L,
    val temperature: Float? = 0.4f,
    val modelOverride: String? = null,
    val allowTools: Boolean = true,
    /** 启用原生 API tool_calls / tool_use */
    val nativeToolsEnabled: Boolean = true,
    /** 启用提示词工具协议（关闭原生或端点不支持时使用） */
    val promptToolsEnabled: Boolean = true,
    /** Ask 只读模式：仅放行 [ToolRiskLevel.READ] 工具，拒绝一切写入/命令/破坏性操作。 */
    val readOnlyOnly: Boolean = false,
    val maxToolOutputChars: Int = ToolOutputGuard.DEFAULT_MAX_INLINE_BYTES,
    val spillDir: String? = null,
    val debugFeature: String = "AI 助手",
)

/**
 * 通用流式 ReAct Agent 循环引擎（`commonMain` 跨平台）。
 *
 * 核心设计：
 * - 支持「零工具即时流式问答」与「多步工具循环」共用一套调度器；
 * - 每步动态读取 [systemPromptProvider] 与 [toolsProvider]，**支持运行中按需加载新工具与领域提示词**；
 * - 同一轮内 `READ` 工具并发执行，写操作串行执行防竞态；
 * - 内置重复调用/死循环检测与自动结果截断保护；
 * - 当供应商不支持原生 `tool_calls` 时自动无感降级 JSON 动作协议。
 */
class AgentLoopEngine(
    private val aiConfigManager: AiConfigManager = AiConfigManager.instance,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    suspend fun run(
        config: AiConfig,
        loopConfig: AgentLoopConfig,
        messages: MutableList<AiAgentMessage>,
        systemPromptProvider: () -> String,
        toolsProvider: () -> List<RichAgentTool>,
        approvalHandler: suspend (AgentApprovalRequest) -> AgentApprovalDecision,
        askUserHandler: (suspend (callId: String, prompt: AgentChoicePrompt) -> String?)? = null,
        liveContextNoteProvider: (() -> String)? = null,
        registerUndo: ((label: String, action: suspend () -> Result<String>) -> String)? = null,
        onVerifiedTracks: ((List<String>) -> Unit)? = null,
        onOutputSpilled: ((spillPath: String) -> Unit)? = null,
        onEvent: (AgentLoopEvent) -> Unit,
    ): AgentLoopOutcome {
        if (!loopConfig.allowTools || (!loopConfig.nativeToolsEnabled && !loopConfig.promptToolsEnabled)) {
            val stable = systemPromptProvider()
            val live = liveContextNoteProvider?.invoke()?.takeIf { it.isNotBlank() }
            if (live != null && messages.isNotEmpty()) {
                val lastIdx = messages.lastIndex
                val last = messages[lastIdx]
                if (last is AiAgentMessage.User) {
                    messages[lastIdx] = AiAgentMessage.User("$live\n\n${last.text}")
                }
            }
            return runInstantChatOnly(config, loopConfig, messages, stable, onEvent)
        }

        var usedJsonFallback = !loopConfig.nativeToolsEnabled && loopConfig.promptToolsEnabled
        var lastProtocol = AiAgentTurnProtocol.OPENAI_CHAT
        var lastResponseId: String? = null
        val totalText = StringBuilder()
        val totalReasoning = StringBuilder()
        var totalToolCalls = 0
        val repeatCounter = LinkedHashMap<String, Int>()
        val failureCounter = LinkedHashMap<String, Int>()
        var lastStepCompleted = 0
        var waitingForChoice = false

        val maxSteps = loopConfig.maxSteps.coerceIn(1, 40)
        for (step in 1..maxSteps) {
            lastStepCompleted = step
            onEvent(AgentLoopEvent.TurnStarted(step = step, maxSteps = maxSteps))

            val rawTools = toolsProvider()
            val activeTools = if (loopConfig.readOnlyOnly) {
                rawTools.filter { it.riskLevel == ToolRiskLevel.READ }
            } else {
                rawTools
            }
            val toolMap = activeTools.associateBy { it.spec.name }
            // Prefix Cache 友好：systemPrompt 保持稳定前缀；动态实时状态仅作为尾部消息注记附加
            val stableSystemPrompt = systemPromptProvider()
            val stepSystemPrompt = buildStepSystemPrompt(stableSystemPrompt, step, maxSteps)
            val turnMessages = if (liveContextNoteProvider != null) {
                val live = liveContextNoteProvider().trim()
                if (live.isNotEmpty() && messages.isNotEmpty()) {
                    messages.toMutableList().apply {
                        val lastUserIdx = indexOfLast { it is AiAgentMessage.User }
                        if (lastUserIdx >= 0) {
                            val u = this[lastUserIdx] as AiAgentMessage.User
                            this[lastUserIdx] = AiAgentMessage.User("$live\n\n${u.text}")
                        }
                    }
                } else {
                    messages
                }
            } else {
                messages
            }

            val turnResult = if (!usedJsonFallback) {
                val streamed = aiConfigManager.streamAgentTurn(
                    systemPrompt = stepSystemPrompt,
                    messages = turnMessages,
                    tools = activeTools.map { it.spec },
                    modelOverride = loopConfig.modelOverride,
                    temperatureOverride = loopConfig.temperature,
                    timeoutMs = loopConfig.turnTimeoutMs,
                    debugFeature = "${loopConfig.debugFeature} · 第 $step 步",
                    config = config,
                    previousResponseId = lastResponseId,
                    onEvent = { ev ->
                        when (ev) {
                            is AiAgentStreamEvent.ReasoningDelta -> {
                                totalReasoning.append(ev.text)
                                onEvent(AgentLoopEvent.ReasoningDelta(ev.text))
                            }
                            is AiAgentStreamEvent.TextDelta -> onEvent(AgentLoopEvent.TextDelta(delta = ev.text))
                            is AiAgentStreamEvent.ToolCallStarted -> Unit
                        }
                    },
                )
                if (streamed.isSuccess) {
                    streamed.getOrThrow().also {
                        lastProtocol = it.protocol
                        if (!it.responseId.isNullOrBlank()) lastResponseId = it.responseId
                    }
                } else {
                    val err = streamed.exceptionOrNull()
                    if (err is CancellationException) throw err
                    if (err is AiException && (err.kind == AiErrorKind.AUTH || err.kind == AiErrorKind.QUOTA)) {
                        val msg = err.message ?: "请求失败"
                        onEvent(AgentLoopEvent.Failed(msg))
                        return AgentLoopOutcome.Failed(msg)
                    }
                    if (!loopConfig.promptToolsEnabled) {
                        val msg = err?.message ?: "原生工具调用失败（已关闭提示词工具回退）"
                        onEvent(AgentLoopEvent.Failed(msg))
                        return AgentLoopOutcome.Failed(msg)
                    }
                    // 仅当允许提示词工具回退时降级
                    usedJsonFallback = true
                    requestJsonActionFallback(
                        config = config,
                        loopConfig = loopConfig,
                        systemPrompt = stepSystemPrompt,
                        messages = messages,
                        specs = activeTools.map { it.spec },
                        step = step,
                    )?.also {
                        lastProtocol = it.protocol
                        if (it.reasoningText.isNotBlank()) {
                            totalReasoning.append(it.reasoningText)
                            onEvent(AgentLoopEvent.ReasoningDelta(it.reasoningText))
                        }
                        if (it.text.isNotBlank()) onEvent(AgentLoopEvent.TextDelta(it.text))
                    } ?: run {
                        val msg = err?.message ?: "模型请求失败"
                        onEvent(AgentLoopEvent.Failed(msg))
                        return AgentLoopOutcome.Failed(msg)
                    }
                }
            } else {
                requestJsonActionFallback(
                    config = config,
                    loopConfig = loopConfig,
                    systemPrompt = stepSystemPrompt,
                    messages = messages,
                    specs = activeTools.map { it.spec },
                    step = step,
                )?.also {
                    lastProtocol = it.protocol
                    if (it.reasoningText.isNotBlank()) {
                        totalReasoning.append(it.reasoningText)
                        onEvent(AgentLoopEvent.ReasoningDelta(it.reasoningText))
                    }
                    if (it.text.isNotBlank()) onEvent(AgentLoopEvent.TextDelta(it.text))
                } ?: run {
                    val msg = "模型未返回有效响应"
                    onEvent(AgentLoopEvent.Failed(msg))
                    return AgentLoopOutcome.Failed(msg)
                }
            }

            if (turnResult.text.isNotBlank()) {
                if (totalText.isNotEmpty()) totalText.append("\n\n")
                totalText.append(turnResult.text)
            }

            val calls = turnResult.toolCalls.take(loopConfig.maxCallsPerStep)
            if (calls.isEmpty()) {
                messages += AiAgentMessage.Assistant(
                    text = turnResult.text,
                    thinkingBlocks = turnResult.thinkingBlocks,
                )
                onEvent(
                    AgentLoopEvent.Finished(
                        finalText = turnResult.text.ifBlank { totalText.toString() },
                        totalSteps = step,
                        protocol = lastProtocol,
                        reasoningSummary = totalReasoning.toString(),
                    ),
                )
                return AgentLoopOutcome.Completed(step)
            }

            messages += AiAgentMessage.Assistant(
                text = turnResult.text,
                toolCalls = calls,
                thinkingBlocks = turnResult.thinkingBlocks,
            )

            val remainingBudget = (loopConfig.maxTotalToolCalls - totalToolCalls).coerceAtLeast(0)
            if (remainingBudget == 0) {
                val reason = "已达到本轮最大工具调用次数（${loopConfig.maxTotalToolCalls}）"
                onEvent(AgentLoopEvent.Paused(completedSteps = step, reason = reason))
                return AgentLoopOutcome.Paused(step, reason)
            }

            val executable = calls.take(remainingBudget)
            totalToolCalls += executable.size

            // 将本轮调用按 READ（并发）和写操作（串行）分组，同时保持结果按原序回传
            val resultsByCallId = LinkedHashMap<String, AiToolResult>()
            val readCalls = executable.filter { toolMap[it.name]?.riskLevel == ToolRiskLevel.READ }
            val writeOrUnknownCalls = executable.filter { toolMap[it.name]?.riskLevel != ToolRiskLevel.READ }

            suspend fun runSingleCall(call: AiToolCall): AiToolResult {
                val tool = toolMap[call.name]
                val argsObj = parseArgsObject(call.argumentsJson)
                val sigKey = "${call.name}|${argsObj}"
                val count = (repeatCounter[sigKey] ?: 0) + 1
                repeatCounter[sigKey] = count

                if (tool == null) {
                    val out = AgentToolOutput(
                        content = buildJsonObject {
                            put("error", "未加载或不存在的工具: ${call.name}，请先调用 load_tools / list_capabilities 查看可用工具")
                        }.toString(),
                        isError = true,
                        summary = "未找到工具 ${call.name}",
                    )
                    return AiToolResult(callId = call.id, name = call.name, content = out.content, isError = true)
                }

                // 重复空转守卫
                if (count >= 3 || (failureCounter[sigKey] ?: 0) >= 2) {
                    val guardMsg = buildJsonObject {
                        put("error", "检测到重复或连续失败调用，请换一种思路或直接向用户说明情况。")
                    }.toString()
                    onEvent(
                        AgentLoopEvent.ToolStarted(
                            callId = call.id,
                            name = call.name,
                            displayLabel = tool.displayLabel,
                            category = tool.category,
                            riskLevel = tool.riskLevel,
                            argumentsJson = call.argumentsJson,
                        ),
                    )
                    onEvent(
                        AgentLoopEvent.ToolFinished(
                            callId = call.id,
                            name = call.name,
                            output = AgentToolOutput(guardMsg, isError = true, summary = "已拦截重复调用"),
                            elapsedMs = 0L,
                        ),
                    )
                    return AiToolResult(callId = call.id, name = call.name, content = guardMsg, isError = true)
                }

                onEvent(
                    AgentLoopEvent.ToolStarted(
                        callId = call.id,
                        name = call.name,
                        displayLabel = tool.displayLabel,
                        category = tool.category,
                        riskLevel = tool.riskLevel,
                        argumentsJson = call.argumentsJson,
                    ),
                )

                if (loopConfig.readOnlyOnly && tool.riskLevel != ToolRiskLevel.READ) {
                    val roMsg = buildJsonObject {
                        put("error", "当前为只读问答（Ask）模式，禁止执行写入或命令工具；请提示用户切换到「自动」或「Agent」。")
                    }.toString()
                    onEvent(
                        AgentLoopEvent.ToolFinished(
                            callId = call.id,
                            name = call.name,
                            output = AgentToolOutput(roMsg, isError = true, summary = "只读模式已拦截"),
                            elapsedMs = 0L,
                        ),
                    )
                    return AiToolResult(callId = call.id, name = call.name, content = roMsg, isError = true)
                }

                // 审批门控（MUTATION / DESTRUCTIVE）
                if (tool.riskLevel == ToolRiskLevel.MUTATION || tool.riskLevel == ToolRiskLevel.DESTRUCTIVE) {
                    val req = AgentApprovalRequest(
                        callId = call.id,
                        toolName = tool.spec.name,
                        displayLabel = tool.displayLabel,
                        riskLevel = tool.riskLevel,
                        category = tool.category,
                        summary = tool.describeApproval(argsObj),
                        argumentsJson = call.argumentsJson,
                    )
                    val decision = approvalHandler(req)
                    if (decision == AgentApprovalDecision.DENY) {
                        val denied = AgentToolOutput(
                            content = buildJsonObject { put("cancelled", true); put("reason", "用户取消了此操作") }.toString(),
                            isError = false,
                            summary = "已取消",
                        )
                        onEvent(AgentLoopEvent.ToolFinished(call.id, call.name, denied, 0L))
                        return AiToolResult(callId = call.id, name = call.name, content = denied.content, isError = false)
                    }
                }

                val startNs = cp.player.core.util.monotonicTimeNanos()
                val rawOutput = try {
                    tool.execute(argsObj)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    AgentToolOutput(
                        content = buildJsonObject { put("error", t.message ?: "工具执行失败") }.toString(),
                        isError = true,
                        summary = t.message?.take(60) ?: "执行失败",
                    )
                }
                val elapsedMs = ((cp.player.core.util.monotonicTimeNanos() - startNs) / 1_000_000L).coerceAtLeast(0L)

                if (rawOutput.isError) {
                    failureCounter[sigKey] = (failureCounter[sigKey] ?: 0) + 1
                }
                if (rawOutput.verifiedTrackIds.isNotEmpty()) {
                    onVerifiedTracks?.invoke(rawOutput.verifiedTrackIds)
                }
                rawOutput.a2uiMessages?.takeIf { it.isNotEmpty() }?.let {
                    onEvent(AgentLoopEvent.A2uiEmitted(it))
                }
                rawOutput.planItems?.let {
                    onEvent(AgentLoopEvent.PlanUpdated(it))
                }
                val choicePrompt = rawOutput.choicePrompt
                var effectiveRawContent = rawOutput.content
                var effectiveSummary = rawOutput.summary
                if (choicePrompt != null) {
                    if (askUserHandler != null) {
                        val answer = askUserHandler(call.id, choicePrompt)
                        if (answer != null) {
                            effectiveRawContent = buildJsonObject {
                                put("answered", true)
                                put("question", choicePrompt.question)
                                put("userAnswer", answer)
                            }.toString()
                            effectiveSummary = "已回答：${answer.replace('\n', ' ').take(40)}"
                        } else {
                            effectiveRawContent = buildJsonObject {
                                put("cancelled", true)
                                put("reason", "用户跳过或取消了提问")
                            }.toString()
                            effectiveSummary = "已跳过提问"
                        }
                    } else {
                        waitingForChoice = true
                        onEvent(AgentLoopEvent.ChoiceRequested(choicePrompt))
                    }
                }
                val undoId = if (!rawOutput.isError && rawOutput.undoAction != null && registerUndo != null) {
                    registerUndo(rawOutput.undoLabel ?: "撤销「${tool.displayLabel}」", rawOutput.undoAction)
                } else {
                    null
                }

                val guarded = ToolOutputGuard.enforce(
                    content = effectiveRawContent,
                    callId = call.id,
                    toolName = call.name,
                    spillDir = loopConfig.spillDir,
                    maxBytes = loopConfig.maxToolOutputChars,
                    preferHeadTail = call.name == "run_checks" || call.name == "shell_exec",
                )
                guarded.spilledPath?.let { onOutputSpilled?.invoke(it) }
                val finalOutput = rawOutput.copy(content = guarded.text, summary = effectiveSummary)
                onEvent(AgentLoopEvent.ToolFinished(call.id, call.name, finalOutput, elapsedMs, undoId = undoId))
                return AiToolResult(callId = call.id, name = call.name, content = guarded.text, isError = rawOutput.isError)
            }

            if (readCalls.isNotEmpty()) {
                coroutineScope {
                    readCalls.map { call -> async { call.id to runSingleCall(call) } }.awaitAll()
                }.forEach { (id, res) -> resultsByCallId[id] = res }
            }
            for (call in writeOrUnknownCalls) {
                resultsByCallId[call.id] = runSingleCall(call)
            }

            val orderedResults = executable.mapNotNull { resultsByCallId[it.id] }
            messages += AiAgentMessage.Tool(orderedResults)

            // 如果工具触发了「向用户提问选择」，本轮直接收口等待用户点选
            if (waitingForChoice) {
                onEvent(
                    AgentLoopEvent.Finished(
                        finalText = turnResult.text.ifBlank { totalText.toString() },
                        totalSteps = step,
                        protocol = lastProtocol,
                        reasoningSummary = totalReasoning.toString(),
                    ),
                )
                return AgentLoopOutcome.Completed(step)
            }

            // 步数将满前的轻量压缩（保留最近消息与系统关键线索）
            compactOldToolOutputsIfNeeded(messages, config.maxContextTokens)
        }

        val reason = "已执行 $maxSteps 步，你可以点击「继续执行」让我接着完成。"
        onEvent(AgentLoopEvent.Paused(completedSteps = lastStepCompleted, reason = reason))
        return AgentLoopOutcome.Paused(lastStepCompleted, reason)
    }

    private suspend fun runInstantChatOnly(
        config: AiConfig,
        loopConfig: AgentLoopConfig,
        messages: MutableList<AiAgentMessage>,
        systemPrompt: String,
        onEvent: (AgentLoopEvent) -> Unit,
    ): AgentLoopOutcome {
        onEvent(AgentLoopEvent.TurnStarted(step = 1, maxSteps = 1))
        val streamed = aiConfigManager.streamAgentTurn(
            systemPrompt = systemPrompt,
            messages = messages,
            tools = emptyList(),
            modelOverride = loopConfig.modelOverride,
            temperatureOverride = loopConfig.temperature,
            timeoutMs = loopConfig.turnTimeoutMs,
            debugFeature = "${loopConfig.debugFeature} · 即时问答",
            config = config,
            onEvent = { ev ->
                when (ev) {
                    is AiAgentStreamEvent.ReasoningDelta -> onEvent(AgentLoopEvent.ReasoningDelta(ev.text))
                    is AiAgentStreamEvent.TextDelta -> onEvent(AgentLoopEvent.TextDelta(ev.text))
                    is AiAgentStreamEvent.ToolCallStarted -> Unit
                }
            },
        )
        return streamed.fold(
            onSuccess = { turn ->
                messages += AiAgentMessage.Assistant(text = turn.text)
                onEvent(
                    AgentLoopEvent.Finished(
                        finalText = turn.text,
                        totalSteps = 1,
                        protocol = turn.protocol,
                        reasoningSummary = turn.reasoningText,
                    ),
                )
                AgentLoopOutcome.Completed(1)
            },
            onFailure = { err ->
                if (err is CancellationException) throw err
                val msg = err.message ?: "请求失败"
                onEvent(AgentLoopEvent.Failed(msg))
                AgentLoopOutcome.Failed(msg)
            },
        )
    }

    private suspend fun requestJsonActionFallback(
        config: AiConfig,
        loopConfig: AgentLoopConfig,
        systemPrompt: String,
        messages: List<AiAgentMessage>,
        specs: List<AiToolSpec>,
        step: Int,
    ): AiAgentTurnResponse? {
        val toolDocs = specs.joinToString("\n") { s -> "- ${s.name}: ${s.description.take(120)} 参数=${s.parameters}" }
        val transcript = messages.takeLast(16).joinToString("\n\n") { msg ->
            when (msg) {
                is AiAgentMessage.User -> "[用户]\n${msg.text}"
                is AiAgentMessage.Assistant -> "[助手]\n${msg.text}\ncalls=${msg.toolCalls.map { "${it.name}(${it.argumentsJson})" }}"
                is AiAgentMessage.Tool -> "[工具]\n${msg.results.joinToString("\n") { "${it.name}: ${it.content.take(800)}" }}"
            }
        }
        val prompt = """
可用工具：
$toolDocs

对话记录：
$transcript

输出格式（严格 JSON）：
- 调用工具：{"thought":"简短思考","tool_calls":[{"name":"工具名","arguments":{}}],"final_answer":""}
- 结束回答：{"thought":"简短思考","tool_calls":[],"final_answer":"面向用户的中文回答"}
""".trimIndent()
        val raw = aiConfigManager.requestTextChat(
            prompt = prompt,
            systemPrompt = systemPrompt,
            modelOverride = loopConfig.modelOverride,
            temperatureOverride = loopConfig.temperature,
            jsonMode = true,
            timeoutMs = loopConfig.turnTimeoutMs,
            debugFeature = "${loopConfig.debugFeature} · 提示词工具 $step",
            config = config,
        ).getOrNull()?.trim().orEmpty()
        if (raw.isEmpty()) return null
        // 兼容 <tool_call>{...}</tool_call> 标签
        val xmlCallRegex = Regex("(?is)<tool_call>(.*?)</tool_call>")
        val xmlMatches = xmlCallRegex.findAll(raw).toList()
        if (xmlMatches.isNotEmpty()) {
            val calls = xmlMatches.mapIndexedNotNull { idx, m ->
                val obj = runCatching { json.parseToJsonElement(m.groupValues[1].trim()).jsonObject }.getOrNull()
                    ?: return@mapIndexedNotNull null
                val name = obj["name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                if (name.isEmpty()) return@mapIndexedNotNull null
                AiToolCall(id = "pt_${step}_$idx", name = name, argumentsJson = obj["arguments"]?.toString() ?: "{}")
            }
            val cleaned = xmlCallRegex.replace(raw, "").trim()
            val (text, thinkText) = splitThinkingAndContent(cleaned)
            return AiAgentTurnResponse(
                text = if (calls.isEmpty()) text else "",
                toolCalls = calls,
                protocol = AiAgentTurnProtocol.JSON_FALLBACK,
                rawResponse = raw,
                reasoningText = thinkText,
            )
        }
        val jsonStart = raw.indexOf('{')
        val jsonEnd = raw.lastIndexOf('}')
        if (jsonStart < 0 || jsonEnd <= jsonStart) {
            val (clean, think) = splitThinkingAndContent(raw)
            return AiAgentTurnResponse(
                text = clean,
                toolCalls = emptyList(),
                protocol = AiAgentTurnProtocol.JSON_FALLBACK,
                reasoningText = think,
            )
        }
        val obj = runCatching { json.parseToJsonElement(raw.substring(jsonStart, jsonEnd + 1)).jsonObject }
            .getOrNull() ?: return null
        val thought = obj["thought"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val finalAnswer = obj["final_answer"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val calls = (obj["tool_calls"] as? JsonArray).orEmpty().mapIndexedNotNull { idx, el ->
            val item = el as? JsonObject ?: return@mapIndexedNotNull null
            val name = item["name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            if (name.isEmpty()) return@mapIndexedNotNull null
            AiToolCall(id = "json_${step}_$idx", name = name, argumentsJson = item["arguments"]?.toString() ?: "{}")
        }
        return AiAgentTurnResponse(
            text = if (calls.isEmpty()) finalAnswer.ifBlank { thought } else "",
            toolCalls = calls,
            protocol = AiAgentTurnProtocol.JSON_FALLBACK,
            rawResponse = raw,
            reasoningText = thought,
        )
    }

    private fun buildStepSystemPrompt(base: String, step: Int, maxSteps: Int): String =
        if (step >= maxSteps) {
            "$base\n\n[预算提醒] 当前是最后一步（$step/$maxSteps），请尽量给出总结与当前结果；如未完成可告知用户点击继续。"
        } else {
            base
        }

    private fun compactOldToolOutputsIfNeeded(messages: MutableList<AiAgentMessage>, maxContextTokens: Int = 0) {
        // 自定义最大上下文时按约 1.4 chars/token 动态缩放折叠阈值（默认 28,000 字符）
        val thresholdChars = if (maxContextTokens > 0) {
            (maxContextTokens * 1.4f).toInt().coerceIn(8_000, 600_000)
        } else {
            28_000
        }
        val totalChars = messages.sumOf { msg ->
            when (msg) {
                is AiAgentMessage.User -> msg.text.length
                is AiAgentMessage.Assistant -> msg.text.length + msg.toolCalls.sumOf { it.argumentsJson.length }
                is AiAgentMessage.Tool -> msg.results.sumOf { it.content.length }
            }
        }
        if (totalChars < thresholdChars || messages.size <= 8) return
        val cutoff = messages.size - 6
        for (i in 0 until cutoff) {
            val msg = messages[i] as? AiAgentMessage.Tool ?: continue
            messages[i] = AiAgentMessage.Tool(
                msg.results.map { res ->
                    if (res.content.length > 360) {
                        res.copy(content = res.content.take(280) + "...(旧结果已折叠)")
                    } else {
                        res
                    }
                },
            )
        }
    }

    private fun parseArgsObject(raw: String): JsonObject =
        runCatching { json.parseToJsonElement(raw.ifBlank { "{}" }).jsonObject }
            .getOrElse { JsonObject(emptyMap()) }
}

sealed interface AgentLoopOutcome {
    data class Completed(val steps: Int) : AgentLoopOutcome
    data class Paused(val steps: Int, val reason: String) : AgentLoopOutcome
    data class Failed(val message: String) : AgentLoopOutcome
}

/** 构造工具参数 Schema 的便捷 DSL 工具。 */
fun toolSchema(
    required: List<String> = emptyList(),
    properties: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit,
): JsonObject = buildJsonObject {
    put("type", "object")
    put("properties", buildJsonObject(properties))
    if (required.isNotEmpty()) {
        put("required", buildJsonArray { required.forEach { add(kotlinx.serialization.json.JsonPrimitive(it)) } })
    }
}
