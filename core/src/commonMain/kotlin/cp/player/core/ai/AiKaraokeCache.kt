package cp.player.core.ai

import cp.player.core.playback.SyncedLyricLine
import cp.player.core.util.LruMap
import cp.player.core.util.PlatformSupport
import cp.player.core.util.platformSynchronized
import cp.player.core.util.stableHash64
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * AI 多模态逐字歌词对齐结果缓存（内存 LRU + 磁盘 JSON 持久化）。
 *
 * 同一首歌曲在同一歌词文本/时间轴摘要与同一模型下只发起一次多模态推理，
 * 后续重播毫秒级命中缓存，避免重复消耗 Token。
 */
class AiKaraokeCache(
    private val cacheDirProvider: () -> String,
) {
    @Serializable
    internal data class CacheEntry(
        val mediaId: String,
        val lyricsDigest: String,
        val model: String,
        val lines: List<SyncedLyricLine>,
    )

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
    }

    private val memoryCache = LruMap<String, List<SyncedLyricLine>>(16)

    fun cacheKey(mediaId: String, lyricsDigest: String, model: String): String =
        stableHash64("$mediaId#$lyricsDigest#${model.trim()}")

    fun get(mediaId: String, lyricsDigest: String, model: String): List<SyncedLyricLine>? {
        val key = cacheKey(mediaId, lyricsDigest, model)
        platformSynchronized(memoryCache) {
            memoryCache[key]?.let { return it }
        }
        val filePath = "${cacheDirProvider()}/$key.json"
        val raw = PlatformSupport.readTextFile(filePath) ?: return null
        val entry = runCatching { json.decodeFromString(CacheEntry.serializer(), raw) }.getOrNull()
            ?: return null
        if (entry.lines.isEmpty()) return null
        platformSynchronized(memoryCache) {
            memoryCache[key] = entry.lines
        }
        return entry.lines
    }

    fun put(mediaId: String, lyricsDigest: String, model: String, lines: List<SyncedLyricLine>) {
        if (lines.isEmpty()) return
        val key = cacheKey(mediaId, lyricsDigest, model)
        platformSynchronized(memoryCache) {
            memoryCache[key] = lines
        }
        val dir = cacheDirProvider()
        PlatformSupport.ensureDir(dir)
        val encoded = json.encodeToString(
            CacheEntry.serializer(),
            CacheEntry(
                mediaId = mediaId,
                lyricsDigest = lyricsDigest,
                model = model.trim(),
                lines = lines,
            ),
        )
        PlatformSupport.writeTextFile("$dir/$key.json", encoded)
    }

    fun countCachedEntries(): Int {
        val dir = cacheDirProvider()
        return PlatformSupport.listChildFiles(dir).count { it.endsWith(".json") }
    }

    fun clear(): Int {
        platformSynchronized(memoryCache) {
            memoryCache.clear()
        }
        val dir = cacheDirProvider()
        val files = PlatformSupport.listChildFiles(dir).filter { it.endsWith(".json") }
        var deleted = 0
        for (file in files) {
            if (PlatformSupport.deleteRecursively(file)) deleted++
        }
        return deleted
    }
}
