package cp.player.app.ai.assistant

import cp.player.core.MusicBackend
import cp.player.core.util.PlatformSupport
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * AI 助手多会话本地持久化存储（存放在 `PlatformSupport.dataDir/ai-assistant/`）。
 *
 * 采用「轻索引 + 单会话独立 JSON 文件」布局：启动与切换会话零阻塞，
 * 单个会话损坏不影响其他历史会话。
 */
internal class AiAssistantStore(
    private val baseDirProvider: () -> String? = {
        runCatching { "${PlatformSupport.dataDir(MusicBackend.instance.platformContext)}/ai-assistant" }.getOrNull()
    },
) {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        encodeDefaults = true
    }

    private fun indexPath(): String? = baseDirProvider()?.let { "$it/sessions_index.json" }
    private fun sessionPath(id: String): String? = baseDirProvider()?.let { "$it/sessions/${safeFileName(id)}.json" }

    fun loadIndex(): List<AssistantSessionMeta> {
        val path = indexPath() ?: return emptyList()
        val raw = runCatching { PlatformSupport.readTextFile(path) }.getOrNull() ?: return emptyList()
        return runCatching { json.decodeFromString<List<AssistantSessionMeta>>(raw) }
            .getOrDefault(emptyList())
            .sortedWith(compareByDescending<AssistantSessionMeta> { it.pinned }.thenByDescending { it.updatedAtMs })
    }

    fun saveIndex(list: List<AssistantSessionMeta>) {
        val dir = baseDirProvider() ?: return
        runCatching {
            PlatformSupport.ensureDir(dir)
            val sorted = list.sortedWith(
                compareByDescending<AssistantSessionMeta> { it.pinned }.thenByDescending { it.updatedAtMs },
            )
            PlatformSupport.writeTextFile("$dir/sessions_index.json", json.encodeToString(sorted))
        }
    }

    fun loadSession(id: String): AssistantSessionData? {
        val path = sessionPath(id) ?: return null
        val raw = runCatching { PlatformSupport.readTextFile(path) }.getOrNull() ?: return null
        return runCatching { json.decodeFromString<AssistantSessionData>(raw) }.getOrNull()
    }

    fun saveSession(data: AssistantSessionData) {
        val dir = baseDirProvider() ?: return
        val path = sessionPath(data.meta.id) ?: return
        runCatching {
            PlatformSupport.ensureDir("$dir/sessions")
            PlatformSupport.writeTextFile(path, json.encodeToString(data))
        }
    }

    fun deleteSession(id: String) {
        val path = sessionPath(id) ?: return
        runCatching { PlatformSupport.deleteRecursively(path) }
    }

    fun clearAll() {
        val dir = baseDirProvider() ?: return
        runCatching { PlatformSupport.deleteRecursively(dir) }
    }

    private fun safeFileName(raw: String): String =
        raw.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(64).ifEmpty { "session" }
}
