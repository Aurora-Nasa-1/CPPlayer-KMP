package cp.player.core.ai

actual object AssistantShellRunner {
    actual val isAvailable: Boolean = false

    actual fun isDestructiveCommand(command: String): Boolean = true

    actual fun commandTrustPrefix(command: String): String = command.trim().substringBefore(' ')

    actual suspend fun execute(
        command: String,
        cwd: String?,
        timeoutSec: Int,
    ): AssistantCommandResult = AssistantCommandResult(
        command = command,
        exitCode = -1,
        stdout = "",
        stderr = "Android 平台暂不支持直接执行本地 Shell 命令，可改用 JS 沙箱或远程 MCP。",
        elapsedMs = 0L,
    )
}
