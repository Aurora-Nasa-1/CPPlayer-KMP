package cp.player.core.insights

import cp.player.core.util.LruMap
import cp.player.core.util.PlatformSupport
import cp.player.core.util.platformSynchronized
import kotlinx.serialization.json.Json

/**
 * 年度 AI 叙事本地磁盘 + 内存缓存。
 *
 * 按 `year + language` 归档（`annual-ai-<year>-<lang>.json`），保存 `digestHash` 与生成时间戳：
 * - 命中相同 `digestHash` 与 `model` 时直接秒开，零重复 token 消耗；
 * - 数据小幅增长时仍可先秒显旧版叙事，不阻塞进入故事页，再由后台按需静默刷新。
 */
class AnnualAiCache(
    private val cacheDirProvider: () -> String,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val memoryCache = LruMap<String, AnnualAiNarrative>(8)

    private fun keyOf(
        year: Int,
        language: String,
        lens: AnnualNarrativeLens = AnnualNarrativeLens.RADIO_DJ,
    ): String {
        val normLang = if (language.startsWith("en", ignoreCase = true)) "en" else "zh"
        return "$year-$normLang-${lens.storageKey}"
    }

    private fun filePathOf(
        year: Int,
        language: String,
        lens: AnnualNarrativeLens = AnnualNarrativeLens.RADIO_DJ,
    ): String = "${cacheDirProvider()}/annual-ai-${keyOf(year, language, lens)}.json"

    private fun legacyFilePathOf(year: Int, language: String): String {
        val normLang = if (language.startsWith("en", ignoreCase = true)) "en" else "zh"
        return "${cacheDirProvider()}/annual-ai-$year-$normLang.json"
    }

    fun get(
        year: Int,
        language: String,
        lens: AnnualNarrativeLens = AnnualNarrativeLens.RADIO_DJ,
    ): AnnualAiNarrative? {
        val key = keyOf(year, language, lens)
        platformSynchronized(memoryCache) {
            memoryCache[key]?.let { return it }
        }
        val raw = PlatformSupport.readTextFile(filePathOf(year, language, lens))
            ?: if (lens == AnnualNarrativeLens.RADIO_DJ) {
                PlatformSupport.readTextFile(legacyFilePathOf(year, language))
            } else {
                null
            }
            ?: return null
        val parsed = runCatching {
            json.decodeFromString(AnnualAiNarrative.serializer(), raw)
        }.getOrNull() ?: return null
        if (parsed.lens != lens) return null
        platformSynchronized(memoryCache) {
            memoryCache[key] = parsed
        }
        return parsed
    }

    fun put(narrative: AnnualAiNarrative) {
        val key = keyOf(narrative.year, narrative.language, narrative.lens)
        platformSynchronized(memoryCache) {
            memoryCache[key] = narrative
        }
        val dir = cacheDirProvider()
        PlatformSupport.ensureDir(dir)
        val encoded = json.encodeToString(AnnualAiNarrative.serializer(), narrative)
        PlatformSupport.writeTextFile(filePathOf(narrative.year, narrative.language, narrative.lens), encoded)
    }

    fun countCachedEntries(): Int {
        val dir = cacheDirProvider()
        return PlatformSupport.listChildFiles(dir).count { path ->
            val name = fileNameOf(path)
            name.startsWith("annual-ai-") && name.endsWith(".json")
        }
    }

    fun clear(): Int {
        platformSynchronized(memoryCache) {
            memoryCache.clear()
        }
        val dir = cacheDirProvider()
        val files = PlatformSupport.listChildFiles(dir).filter { path ->
            val name = fileNameOf(path)
            name.startsWith("annual-ai-") && name.endsWith(".json")
        }
        var deleted = 0
        for (file in files) {
            if (PlatformSupport.deleteRecursively(file)) deleted++
        }
        return deleted
    }

    private fun fileNameOf(path: String): String {
        val idx = maxOf(path.lastIndexOf('/'), path.lastIndexOf('\\'))
        return if (idx >= 0) path.substring(idx + 1) else path
    }
}
