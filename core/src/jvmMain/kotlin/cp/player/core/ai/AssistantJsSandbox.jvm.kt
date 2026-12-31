package cp.player.core.ai

import com.dokar.quickjs.QuickJs
import com.dokar.quickjs.binding.function
import cp.player.core.util.monotonicTimeNanos
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

actual object AssistantJsSandbox {
    actual val isAvailable: Boolean by lazy {
        runCatching {
            val probe = QuickJs.create(Dispatchers.Default)
            probe.close()
            true
        }.getOrDefault(false)
    }

    actual suspend fun evaluate(
        code: String,
        inputJson: String,
        timeoutSec: Int,
        memoryLimitBytes: Long,
    ): AssistantJsResult = withContext(Dispatchers.Default) {
        val startNs = monotonicTimeNanos()
        if (code.length > 256 * 1024) {
            return@withContext AssistantJsResult(ok = false, output = "", error = "脚本体积超过 256 KB 上限")
        }
        val logs = ArrayList<String>()
        var qjs: QuickJs? = null
        try {
            qjs = QuickJs.create(Dispatchers.Default)
            qjs.memoryLimit = memoryLimitBytes.coerceIn(8L * 1024 * 1024, 64L * 1024 * 1024)
            qjs.maxStackSize = 512L * 1024
            qjs.evaluationTimeoutMillis = (timeoutSec.coerceIn(1, 15)) * 1000L

            qjs.function<String>("__cpLog") { args ->
                if (logs.size < 64) {
                    val line = args.joinToString(" ") { it?.toString() ?: "null" }.take(500)
                    logs += line
                }
                ""
            }
            val safeInput = inputJson.ifBlank { "null" }
            val bootstrap = """
                var console = {
                    log: function() { __cpLog.apply(null, Array.prototype.slice.call(arguments).map(function(x){ return typeof x === 'object' ? JSON.stringify(x) : String(x); })); },
                    warn: function() { __cpLog('[warn]', Array.prototype.slice.call(arguments).join(' ')); },
                    error: function() { __cpLog('[error]', Array.prototype.slice.call(arguments).join(' ')); }
                };
                var ctx = { input: JSON.parse(${quoteJsString(safeInput)}) };
            """.trimIndent()
            qjs.evaluate<Any?>(bootstrap)

            val wrapped = """
                (function() {
                    const __res = (function() {
                        $code
                    })();
                    if (__res === undefined) return "";
                    if (typeof __res === "string") return __res;
                    try { return JSON.stringify(__res, null, 2); } catch (e) { return String(__res); }
                })();
            """.trimIndent()
            val rawOut = qjs.evaluate<Any?>(wrapped)?.toString().orEmpty()
            val elapsed = ((monotonicTimeNanos() - startNs) / 1_000_000L).coerceAtLeast(0L)
            val truncated = if (rawOut.length > 16_000) rawOut.take(16_000) + "\n... (output truncated)" else rawOut
            AssistantJsResult(
                ok = true,
                output = truncated,
                logs = logs,
                elapsedMs = elapsed,
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            val elapsed = ((monotonicTimeNanos() - startNs) / 1_000_000L).coerceAtLeast(0L)
            AssistantJsResult(
                ok = false,
                output = "",
                logs = logs,
                elapsedMs = elapsed,
                error = t.message ?: "JS 执行失败",
            )
        } finally {
            runCatching { qjs?.close() }
        }
    }

    private fun quoteJsString(value: String): String = buildString(value.length + 2) {
        append('"')
        for (ch in value) {
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                '\u2028' -> append("\\u2028")
                '\u2029' -> append("\\u2029")
                else -> append(ch)
            }
        }
        append('"')
    }
}
