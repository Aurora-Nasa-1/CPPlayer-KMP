package cp.player.app.ui.a2ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

internal expect val A2UI_PROTOCOL_VERSION: String
internal const val A2UI_CATALOG_ID =
    "https://a2ui.org/specification/v0_9/catalogs/basic/catalog.json"

@Composable
expect fun rememberA2uiRuntime(): A2uiRuntime

expect class A2uiRuntime {
    var isGenerating: Boolean
        private set

    var statusLine: String
        private set

    var errorText: String?
        private set

    var receivedMessages: Int
        private set

    var rawOutput: String
        private set

    suspend fun generate(prompt: String): Result<Unit>
    fun submit(json: String)
    fun feed(chunk: String)
    fun flush()
    fun deleteAllSurfaces()
}

@Composable
expect fun A2uiSurfaceHost(
    runtime: A2uiRuntime,
    actionHandler: A2uiActionHandler,
    modifier: Modifier = Modifier,
    expressiveMotion: Boolean = true,
    emptyContent: @Composable () -> Unit = {},
)

expect class A2uiActionHandler

@Composable
expect fun rememberA2uiActionHandler(onPrompt: (String) -> Unit): A2uiActionHandler

/**
 * 把 A2UI 按钮传来的声场名映射到 5 段增益。
 *
 * 模型只能按系统提示词里的固定取值发事件，但不同模型仍可能给出同义词或中文名，
 * 因此这里同时接受英文规范名与常见中文说法。无法识别时返回 `null` —— 调用方
 * 必须保持当前声场不动，而不是把 EQ 静默重置成平直。
 */
internal fun eqPresetGains(rawPreset: String): List<Float>? {
    val preset = rawPreset.trim().lowercase()
    return when {
        preset in setOf("flat", "neutral", "平直", "原声") -> listOf(0f, 0f, 0f, 0f, 0f)
        preset in setOf("vocal", "voice", "人声") -> listOf(-2f, -1f, 3f, 2f, 0f)
        preset in setOf("bass", "低频", "重低音") -> listOf(6f, 4f, 1f, 0f, -1f)
        preset in setOf("night", "lofi", "夜间", "雨夜") -> listOf(3f, 2f, 0f, -1f, -2f)
        preset in setOf("bright", "air", "明亮", "通透") -> listOf(-1f, 0f, 1f, 3f, 4f)
        else -> null
    }
}

internal data class A2uiJsonBatch(
    val objects: List<String>,
    val remainder: String,
)

internal object A2uiJsonFramer {
    fun drain(input: String): A2uiJsonBatch {
        val objects = mutableListOf<String>()
        var start = -1
        var depth = 0
        var inString = false
        var escaped = false

        for (index in input.indices) {
            val char = input[index]
            if (start < 0) {
                if (char == '{') {
                    start = index
                    depth = 1
                }
                continue
            }

            if (inString) {
                when {
                    escaped -> escaped = false
                    char == '\\' -> escaped = true
                    char == '"' -> inString = false
                }
                continue
            }

            when (char) {
                '"' -> inString = true
                '{' -> depth += 1
                '}' -> {
                    depth -= 1
                    if (depth == 0) {
                        objects += input.substring(start, index + 1)
                        start = -1
                    }
                }
            }
        }

        return A2uiJsonBatch(
            objects = objects,
            remainder = if (start >= 0) input.substring(start) else "",
        )
    }
}

internal fun Map<String, Any?>.textValue(vararg keys: String): String? {
    for (key in keys) {
        when (val value = this[key]) {
            is String -> if (value.isNotBlank()) return value.trim()
            is Number, is Boolean -> return value.toString()
        }
    }
    return null
}

internal fun Map<String, Any?>.mediaIds(vararg keys: String): List<String> =
    keys.flatMap { key -> this[key].asStringList() }
        .map(String::trim)
        .filter(String::isNotBlank)
        .distinct()

private fun Any?.asStringList(): List<String> = when (this) {
    null -> emptyList()
    is String -> listOf(this)
    is Number, is Boolean -> listOf(toString())
    is List<*> -> flatMap { it.asStringList() }
    is Map<*, *> -> {
        val nested = listOf("mediaId", "media_id", "id", "trackId")
            .firstNotNullOfOrNull { key ->
                when (val value = this[key]) {
                    is String -> value
                    is Number -> value.toString()
                    else -> null
                }
            }
        nested?.let(::listOf).orEmpty()
    }
    else -> emptyList()
}
