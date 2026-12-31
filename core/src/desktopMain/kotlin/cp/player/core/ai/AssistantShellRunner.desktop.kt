package cp.player.core.ai

import cp.player.core.util.monotonicTimeNanos
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit

actual object AssistantShellRunner {
    actual val isAvailable: Boolean = true

    private val destructivePatterns = listOf(
        Regex("""(?i)\brm\s+-[a-z]*r[a-z]*f\b"""),
        Regex("""(?i)\brm\s+-[a-z]*f[a-z]*r\b"""),
        Regex("""(?i)\bremove-item\b.*-recurse"""),
        Regex("""(?i)\brmdir\s+/s\b|\bdel\s+/[sfq]\b"""),
        Regex("""(?i)\bgit\s+(reset\s+--hard|clean\s+-[a-z]*f|push\s+.*--force|push\s+-f)\b"""),
        Regex("""(?i)\bformat\s+[a-z]:|\bmkfs\.|\bdd\s+if=|\bshutdown\b|\breboot\b"""),
        Regex("""(?i)\bdrop\s+(table|database)\b|\btruncate\s+table\b"""),
        Regex("""(?i)\breg\s+(delete|add)\b|\bchmod\s+-R\s+777\b"""),
    )

    actual fun isDestructiveCommand(command: String): Boolean =
        destructivePatterns.any { it.containsMatchIn(command) }

    actual fun commandTrustPrefix(command: String): String {
        val parts = command.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (parts.isEmpty()) return ""
        val first = parts.first().lowercase()
        return if (parts.size >= 2 && first in setOf("git", "npm", "pnpm", "yarn", "npx", "node", "python", "python3", "cargo", "pwsh", "powershell")) {
            "${parts[0]} ${parts[1]}"
        } else {
            parts[0]
        }
    }

    actual suspend fun execute(
        command: String,
        cwd: String?,
        timeoutSec: Int,
    ): AssistantCommandResult = withContext(Dispatchers.IO) {
        val startNs = monotonicTimeNanos()
        val isWindows = System.getProperty("os.name").orEmpty().contains("win", ignoreCase = true)
        val cmdLine = if (isWindows) {
            listOf("powershell.exe", "-NoProfile", "-NonInteractive", "-Command", command)
        } else {
            listOf("/bin/sh", "-lc", command)
        }
        val pb = ProcessBuilder(cmdLine)
        if (!cwd.isNullOrBlank()) {
            val dir = File(cwd)
            if (dir.isDirectory) pb.directory(dir)
        }
        val env = pb.environment()
        env["CI"] = "1"
        env["TERM"] = "dumb"

        var proc: Process? = null
        try {
            proc = pb.start()
            val stdoutSb = StringBuilder()
            val stderrSb = StringBuilder()
            val outThread = Thread {
                runCatching {
                    proc.inputStream.bufferedReader(Charsets.UTF_8).use { r ->
                        val buf = CharArray(2048)
                        while (true) {
                            val n = r.read(buf)
                            if (n < 0) break
                            if (stdoutSb.length < 256_000) stdoutSb.append(buf, 0, n)
                        }
                    }
                }
            }.apply { isDaemon = true; start() }
            val errThread = Thread {
                runCatching {
                    proc.errorStream.bufferedReader(Charsets.UTF_8).use { r ->
                        val buf = CharArray(2048)
                        while (true) {
                            val n = r.read(buf)
                            if (n < 0) break
                            if (stderrSb.length < 128_000) stderrSb.append(buf, 0, n)
                        }
                    }
                }
            }.apply { isDaemon = true; start() }

            val finished = proc.waitFor(timeoutSec.coerceIn(1, 180).toLong(), TimeUnit.SECONDS)
            if (!finished) {
                destroyProcessTree(proc)
            }
            outThread.join(1_000L)
            errThread.join(1_000L)
            val elapsed = ((monotonicTimeNanos() - startNs) / 1_000_000L).coerceAtLeast(0L)
            AssistantCommandResult(
                command = command,
                exitCode = if (finished) proc.exitValue() else -1,
                stdout = stdoutSb.toString(),
                stderr = stderrSb.toString(),
                elapsedMs = elapsed,
                timedOut = !finished,
            )
        } catch (ce: kotlinx.coroutines.CancellationException) {
            proc?.let(::destroyProcessTree)
            throw ce
        } catch (t: Throwable) {
            val elapsed = ((monotonicTimeNanos() - startNs) / 1_000_000L).coerceAtLeast(0L)
            AssistantCommandResult(
                command = command,
                exitCode = -1,
                stdout = "",
                stderr = t.message ?: "命令启动失败",
                elapsedMs = elapsed,
            )
        }
    }

    private fun destroyProcessTree(proc: Process) {
        runCatching {
            proc.descendants().forEach { child -> runCatching { child.destroyForcibly() } }
            proc.destroyForcibly()
        }
    }
}
