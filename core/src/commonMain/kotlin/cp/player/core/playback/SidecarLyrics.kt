package cp.player.core.playback

import cp.player.core.model.LyricsInfo
import cp.player.core.util.PlatformDocuments
import cp.player.core.util.PlatformSupport

/**
 * 边车歌词（sidecar lyrics）：与音频文件**同名同目录**的歌词文件。
 *
 * 支持的扩展名：`.lrc` / `.ttml` / `.elrc`（大小写都试）。例如：
 * ```
 * Music/
 *   ├── Song.flac
 *   ├── Song.lrc        ← 优先
 *   └── Song.ttml
 * ```
 *
 * ### 为什么它排在所有在线来源之前
 * 用户把歌词文件放在音频旁边，是一个**明确的、本地优先的意图** —— 它比任何在线匹配都更
 * 可信（尤其是冷门曲 / 现场版 / 自制翻译）。因此本地歌曲一旦命中边车歌词就直接采用，
 * 不再去打 AMLL 或音源接口。
 *
 * ### content:// 的处理
 * Android SAF 导入的文件只有 `content://` URI，没有可拼接的目录路径；
 * 但 SAF 下载产物（tree 限定文档 URI）位于下载根目录下，可按同名在根目录查找兄弟文档，
 * 因此这类条目同样能命中下载时落地的 `.lrc`。其他 provider 的 content:// 仍走在线歌词来源。
 */
internal object SidecarLyrics {

    /**
     * 尝试从音频文件同目录加载边车歌词。
     *
     * @param audioPath 音频文件绝对路径（即 `CPMediaId.resourceId`）
     * @return 命中的歌词与来源信息；没有边车文件或解析不出内容时返回 null
     */
    fun load(audioPath: String): Pair<LyricsState, LyricsInfo>? {
        val hit = SidecarLyricLoader.load(audioPath) ?: return null
        return LyricsState.Success(hit.first) to hit.second
    }
}

/**
 * 边车歌词的**纯加载器**（只出行级结果，不碰 [LyricsState] / [LyricsInfo]）。
 *
 * 拆出来是为了让统一来源体系（`cp.player.core.lyrics.SidecarLyricsSource`）复用同一份
 * 「找同目录同名文件 + 按扩展名分派解析器」的逻辑 —— 两份实现必然漂移，而这里最容易漂移的
 * 恰是**大小写双试**与 **content:// 跳过**这两个边界判据。
 */
internal object SidecarLyricLoader {

    private val EXTENSIONS = listOf("lrc", "ttml", "elrc", "krc", "yrc", "lys")

    /**
     * @param audioPath 音频文件绝对路径（即 `CPMediaId.resourceId`）
     * @return `行列表 to 来源信息`；没有边车文件或解析不出内容时返回 null
     */
    fun load(audioPath: String): Pair<List<SyncedLyricLine>, LyricsInfo>? {
        if (audioPath.isBlank()) return null
        // Android SAF 下载产物（content:// 文档 URI）：在同目录（下载根目录）下按同名找边车文件。
        if (audioPath.startsWith("content://")) {
            val displayName = PlatformDocuments.displayName(audioPath) ?: return null
            val baseName = displayName.substringBeforeLast('.', "")
            if (baseName.isBlank()) return null
            for (extension in EXTENSIONS) {
                for (candidateExt in listOf(extension, extension.uppercase())) {
                    val candidate = PlatformDocuments.findSibling(audioPath, "$baseName.$candidateExt") ?: continue
                    val raw = PlatformSupport.readTextFile(candidate) ?: continue
                    parse(raw, extension)?.let { return it }
                }
            }
            return null
        }
        // 其他带 scheme 的 URI：没有可拼接的目录路径。
        if (audioPath.contains("://")) return null

        val separator = maxOf(audioPath.lastIndexOf('/'), audioPath.lastIndexOf('\\'))
        val dot = audioPath.lastIndexOf('.')
        // 没有扩展名，或点在目录名里（`/a.b/Song`）：无法推出基名。
        if (dot <= separator + 1) return null
        val base = audioPath.substring(0, dot)

        for (extension in EXTENSIONS) {
            // 大小写敏感文件系统（Linux）下 `.LRC` 与 `.lrc` 是两个文件，两种都试。
            for (candidate in listOf("$base.$extension", "$base.${extension.uppercase()}")) {
                if (!PlatformSupport.exists(candidate)) continue
                val raw = PlatformSupport.readTextFile(candidate) ?: continue
                // .lrc 也可能是增强 LRC（带 <mm:ss.xx> 词级标签）：parseEnhancedLrc 在
                // 没有词级标签时会退化成行级，与 parseLrc 结果一致，因此统一走它。
                parse(raw, extension)?.let { return it }
            }
        }
        return null
    }

    private fun parse(raw: String, extension: String): Pair<List<SyncedLyricLine>, LyricsInfo>? {
        val lines = LyricsParser.parseText(raw)
        if (lines.isEmpty()) return null
        return lines to LyricsInfo(
            source = "Sidecar .$extension",
            format = extension.uppercase(),
            hasWordLevel = lines.any { it.words.isNotEmpty() },
            hasTranslation = lines.any { !it.translation.isNullOrBlank() },
            hasPhonetic = lines.any { !it.romanization.isNullOrBlank() },
        )
    }
}
