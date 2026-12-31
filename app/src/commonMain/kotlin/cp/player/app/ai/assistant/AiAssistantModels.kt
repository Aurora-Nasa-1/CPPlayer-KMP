package cp.player.app.ai.assistant

import cp.player.core.ai.AgentChoicePrompt
import cp.player.core.ai.AgentPlanItem
import cp.player.core.ai.ToolCategory
import cp.player.core.ai.ToolRiskLevel
import kotlinx.serialization.Serializable

/** AI 助手运行模式。 */
@Serializable
enum class AssistantMode(val wireValue: String, val label: String) {
    /** 自动判定：简单问答直出，需要查库/操作时升级为多步 Agent 循环。 */
    AUTO("AUTO", "自动"),

    /** 即时问答：零工具流式直出，低延迟、省 Token。 */
    CHAT("CHAT", "即时问答"),

    /** 完整 Agent 循环：多步规划、并行查库、改歌单/改设置等全能执行。 */
    AGENT("AGENT", "Agent"),
    ;

    companion object {
        fun fromWire(value: String?): AssistantMode =
            entries.firstOrNull { it.wireValue.equals(value, ignoreCase = true) } ?: AUTO
    }
}

/** 可附着到消息上的实时上下文芯片类型。 */
@Serializable
enum class AssistantContextChipKind {
    CURRENT_TRACK,
    CURRENT_LYRICS,
    CURRENT_QUEUE,
    CURRENT_ROUTE,
    HEALTH_LOGS,
    PLAYLIST,
}

/** 上下文芯片。 */
@Serializable
data class AssistantContextChip(
    val id: String,
    val kind: AssistantContextChipKind,
    val label: String,
    val payloadId: String? = null,
)

/** 从其他页面跳转至 AI 助手时携带的初始上下文。 */
data class AssistantSeedContext(
    val initialPrompt: String = "",
    val chips: List<AssistantContextChip> = emptyList(),
    val preferredMode: AssistantMode? = null,
    val autoSend: Boolean = false,
    val extraNote: String? = null,
)

/** 单次工具调用在 UI 中的可视化状态。 */
@Serializable
enum class ToolCallUiStatus {
    RUNNING,
    AWAITING_APPROVAL,
    SUCCEEDED,
    FAILED,
    CANCELLED,
}

/** 单条消息内的工具调用轨迹记录（支持持久化与展开查看详情）。 */
@Serializable
data class AssistantToolCallRecord(
    val callId: String,
    val name: String,
    val displayLabel: String,
    val category: ToolCategory,
    val riskLevel: ToolRiskLevel,
    val argumentsJson: String = "{}",
    val status: ToolCallUiStatus = ToolCallUiStatus.RUNNING,
    val resultSummary: String = "",
    val resultPreview: String = "",
    val elapsedMs: Long = 0L,
    val isError: Boolean = false,
    val undoId: String? = null,
    val undoLabel: String? = null,
    val undone: Boolean = false,
)

/** 待用户内联审批的操作请求。 */
data class AssistantPendingApproval(
    val callId: String,
    val toolName: String,
    val displayLabel: String,
    val riskLevel: ToolRiskLevel,
    val category: ToolCategory,
    val summary: String,
    val argumentsJson: String,
)

/** 对话消息角色。 */
@Serializable
enum class AssistantMessageRole {
    USER,
    ASSISTANT,
}

/** 单条可持久化聊天消息。 */
@Serializable
data class AssistantMessage(
    val id: String,
    val role: AssistantMessageRole,
    val content: String = "",
    val reasoning: String = "",
    val toolCalls: List<AssistantToolCallRecord> = emptyList(),
    val a2uiMessages: List<String> = emptyList(),
    val planItems: List<AgentPlanItem> = emptyList(),
    val choicePrompt: AgentChoicePrompt? = null,
    val contextChips: List<AssistantContextChip> = emptyList(),
    val createdAtMs: Long,
    val mode: AssistantMode = AssistantMode.AUTO,
    val isStreaming: Boolean = false,
    val isError: Boolean = false,
    val protocolLabel: String? = null,
    val totalSteps: Int = 0,
    val pausedReason: String? = null,
)

/** 会话列表索引条目。 */
@Serializable
data class AssistantSessionMeta(
    val id: String,
    val title: String,
    val updatedAtMs: Long,
    val messageCount: Int = 0,
    val preview: String = "",
    val pinned: Boolean = false,
    val mode: AssistantMode = AssistantMode.AUTO,
)

/** 单会话完整落盘数据。 */
@Serializable
data class AssistantSessionData(
    val meta: AssistantSessionMeta,
    val messages: List<AssistantMessage> = emptyList(),
    val loadedPacks: List<String> = emptyList(),
)

/** AI 助手工作台完整响应式 UI 状态。 */
data class AssistantUiState(
    val sessions: List<AssistantSessionMeta> = emptyList(),
    val activeSessionId: String = "",
    val activeSessionTitle: String = "新对话",
    val messages: List<AssistantMessage> = emptyList(),
    val mode: AssistantMode = AssistantMode.AUTO,
    val attachedChips: List<AssistantContextChip> = emptyList(),
    val loadedPacks: Set<String> = emptySet(),
    val trustedCategories: Set<ToolCategory> = emptySet(),
    val isRunning: Boolean = false,
    val statusLine: String = "",
    val currentStep: Int = 0,
    val maxSteps: Int = 12,
    val pendingApproval: AssistantPendingApproval? = null,
    val pausedCanContinue: Boolean = false,
    val verifiedTrackIds: Set<String> = emptySet(),
    val profile: AssistantUserProfile = AssistantUserProfile(),
)
