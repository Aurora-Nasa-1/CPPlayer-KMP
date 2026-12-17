package cp.player.core.ai

import cp.player.core.playback.SyncedLyricLine
import cp.player.core.util.LruMap
import cp.player.core.util.PlatformSupport
import cp.player.core.util.platformSynchronized
import cp.player.core.util.stableHash64
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * AI 歌词翻译结果缓存（内存 LRU + 磁盘 JSON 持久化）。
 *
 * 按 `mediaId + 歌词摘要 + 目标语言 + 模型` 缓存稀疏译文条目（行号/伴唱序号 -> 译文），
 * 应用时只覆盖译文字段，不锁定逐字时间戳，便于与智能逐字 / AI 逐字对齐独立协同。
 */
class AiLyricsTranslationCache(
    private val cacheDirProvider: () -> String,
) {
    @Serializable
    data class CachedTranslationEntry(
        val lineIndex: Int,
        val accIndex: Int = -1,
        val translation: String,
    )

    @Serializable
    internal data class CacheRecord(
        val mediaId: String,
        val lyricsDigest: String,
        val targetLanguage: String,
        val model: String,
        val entries: List<CachedTranslationEntry>,
    )

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
    }

    private val memoryCache = LruMap<String, List<CachedTranslationEntry>>(32)

    fun cacheKey(
        mediaId: String,
        lyricsDigest: String,
        targetLanguage: String,
        model: String,
    ): String = stableHash64(
        "$mediaId#$lyricsDigest#${targetLanguage.trim()}#${model.trim()}",
    )

    fun get(
        mediaId: String,
        lyricsDigest: String,
        targetLanguage: String,
        model: String,
    ): List<CachedTranslationEntry>? {
        val key = cacheKey(mediaId, lyricsDigest, targetLanguage, model)
        platformSynchronized(memoryCache) {
            memoryCache[key]?.let { return it }
        }
        val filePath = "${cacheDirProvider()}/$key.json"
        val raw = PlatformSupport.readTextFile(filePath) ?: return null
        val record = runCatching { json.decodeFromString(CacheRecord.serializer(), raw) }.getOrNull()
            ?: return null
        if (record.entries.isEmpty()) return null
        platformSynchronized(memoryCache) {
            memoryCache[key] = record.entries
        }
        return record.entries
    }

    fun put(
        mediaId: String,
        lyricsDigest: String,
        targetLanguage: String,
        model: String,
        entries: List<CachedTranslationEntry>,
    ) {
        if (entries.isEmpty()) return
        val key = cacheKey(mediaId, lyricsDigest, targetLanguage, model)
        platformSynchronized(memoryCache) {
            memoryCache[key] = entries
        }
        val dir = cacheDirProvider()
        PlatformSupport.ensureDir(dir)
        val encoded = json.encodeToString(
            CacheRecord.serializer(),
            CacheRecord(
                mediaId = mediaId,
                lyricsDigest = lyricsDigest,
                targetLanguage = targetLanguage.trim(),
                model = model.trim(),
                entries = entries,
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

    companion object {
        fun extractEntries(
            slots: List<AiLyricsTranslator.TranslatableSlot>,
            translationsBySlotId: Map<Int, String>,
        ): List<CachedTranslationEntry> = slots.mapNotNull { slot ->
            val translated = translationsBySlotId[slot.id]?.trim()?.takeIf { it.isNotEmpty() }
                ?: return@mapNotNull null
            CachedTranslationEntry(
                lineIndex = slot.lineIndex,
                accIndex = slot.accompanimentIndex,
                translation = translated,
            )
        }

        fun applyCachedEntries(
            lines: List<SyncedLyricLine>,
            entries: List<CachedTranslationEntry>,
            skipExisting: Boolean,
        ): Pair<List<SyncedLyricLine>, Int> {
            val map = HashMap<Long, String>(entries.size)
            for (entry in entries) {
                val text = entry.translation.trim()
                if (text.isNotEmpty()) {
                    map[(entry.lineIndex.toLong() shl 32) or (entry.accIndex.toLong() and 0xFFFF_FFFFL)] = text
                }
            }
            var applied = 0
            val updated = lines.mapIndexed { lineIdx, line ->
                val nextMain = if (!skipExisting || line.translation.isNullOrBlank()) {
                    val candidate = map[(lineIdx.toLong() shl 32) or (-1L and 0xFFFF_FFFFL)]
                    if (!candidate.isNullOrBlank()) {
                        applied++
                        candidate
                    } else {
                        line.translation
                    }
                } else {
                    line.translation
                }
                val nextAcc = if (line.accompaniments.isEmpty()) {
                    line.accompaniments
                } else {
                    line.accompaniments.mapIndexed { accIdx, acc ->
                        if (!skipExisting || acc.translation.isNullOrBlank()) {
                            val candidate = map[(lineIdx.toLong() shl 32) or (accIdx.toLong() and 0xFFFF_FFFFL)]
                            if (!candidate.isNullOrBlank()) {
                                applied++
                                acc.copy(translation = candidate)
                            } else {
                                acc
                            }
                        } else {
                            acc
                        }
                    }
                }
                if (nextMain == line.translation && nextAcc == line.accompaniments) {
                    line
                } else {
                    line.copy(translation = nextMain, accompaniments = nextAcc)
                }
            }
            return updated to applied
        }
    }
}
