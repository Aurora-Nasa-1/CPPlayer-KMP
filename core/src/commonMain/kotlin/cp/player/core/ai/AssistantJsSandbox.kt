package cp.player.core.ai

/** JS 沙箱执行结果。 */
data class AssistantJsResult(
    val ok: Boolean,
    val output: String,
    val logs: List<String> = emptyList(),
    val elapsedMs: Long = 0L,
    val error: String? = null,
)

/**
 * 独立受控 QuickJS 沙箱（借鉴 `JsSdkProvider` 的 `dokar3:quickjs-kt` 配置，独立实例零互串）。
 *
 * - 强制 `memoryLimit`、`maxStackSize` 与执行超时/协程取消中断；
 * - 仅暴露纯数据 `ctx.input` 与受限 `console.log`，绝不暴露 JVM 反射/任意 IO/进程。
 */
expect object AssistantJsSandbox {
    val isAvailable: Boolean

    suspend fun evaluate(
        code: String,
        inputJson: String = "null",
        timeoutSec: Int = 5,
        memoryLimitBytes: Long = 24L * 1024 * 1024,
    ): AssistantJsResult
}
