package cp.player.core.ai

/** 单条命令执行结果。 */
data class AssistantCommandResult(
    val command: String,
    val exitCode: Int,
    val stdout: String,
    val stderr: String,
    val elapsedMs: Long,
    val timedOut: Boolean = false,
) {
    val succeeded: Boolean get() = exitCode == 0 && !timedOut

    fun combinedOutput(): String = buildString {
        if (stdout.isNotBlank()) appendLine(stdout.trimEnd())
        if (stderr.isNotBlank()) {
            if (isNotEmpty()) appendLine("[stderr]")
            appendLine(stderr.trimEnd())
        }
        if (timedOut) appendLine("[timeout] command exceeded timeout and was terminated")
    }.trimEnd()
}

/**
 * 跨平台非交互命令执行器（Desktop 真实执行，支持超时与进程树强杀；Android 优雅禁用）。
 */
expect object AssistantShellRunner {
    val isAvailable: Boolean

    /** 判定命令是否包含明显高风险/破坏性模式（触发强制 `DESTRUCTIVE` 审批）。 */
    fun isDestructiveCommand(command: String): Boolean

    /** 提取可用于「本会话信任该前缀」的命令前缀（如 `./gradlew`、`npm test`、`git`）。 */
    fun commandTrustPrefix(command: String): String

    /** 执行单条非交互命令（默认注入 `CI=1`）。 */
    suspend fun execute(
        command: String,
        cwd: String? = null,
        timeoutSec: Int = 45,
    ): AssistantCommandResult
}
