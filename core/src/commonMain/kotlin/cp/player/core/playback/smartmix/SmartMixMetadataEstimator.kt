package cp.player.core.playback.smartmix

import cp.player.core.music.TrackSummary

/**
 * 尚未完成本地 PCM 解码时的元数据启发式估算器。
 *
 * 结合曲名/歌手/专辑关键词、时长以及可选 AI 歌曲画像 [SongMoodHint]，
 * 为在线流媒体曲目立即生成合理的情绪、能量、BPM 区间与保守切入点，
 * 待真实音频分析完成后无缝替换。
 */
object SmartMixMetadataEstimator {

    fun estimate(
        mediaId: String,
        summary: TrackSummary?,
        durationMsHint: Long = 0L,
        moodHint: SongMoodHint? = null,
        updatedAtMs: Long = 0L,
    ): TrackAudioProfile {
        val durationMs = (summary?.durationMs?.takeIf { it > 0L } ?: durationMsHint).coerceAtLeast(0L)
        val text = buildString {
            summary?.let {
                append(it.name)
                append(' ')
                append(it.artist)
                append(' ')
                append(it.album.orEmpty())
            }
            moodHint?.let {
                append(' ')
                append(it.styles.joinToString(" "))
                append(' ')
                append(it.moods.joinToString(" "))
                append(' ')
                append(it.scenes.joinToString(" "))
            }
        }.lowercase()

        var energy = 0.52f
        var valence = 0.50f
        var dynamicRange = 0.45f
        var bpm = 112f
        var bpmConfidence = 0.25f

        when {
            containsAny(text, "hardstyle", "drum and bass", "dnb", "dubstep", "psytrance", "metal", "重金属", "电音蹦迪") -> {
                energy = 0.88f; valence = 0.48f; dynamicRange = 0.30f; bpm = 148f; bpmConfidence = 0.35f
            }
            containsAny(text, "edm", "techno", "house", "trance", "club", "dj", "dance", "remix", "disco", "funk", "电音", "舞曲", "热歌", "蹦迪") -> {
                energy = 0.78f; valence = 0.70f; dynamicRange = 0.32f; bpm = 126f; bpmConfidence = 0.38f
            }
            containsAny(text, "rock", "punk", "rap", "hip-hop", "hiphop", "trap", "摇滚", "说唱", "嘻哈", "燃", "热血", "高能") -> {
                energy = 0.74f; valence = 0.46f; dynamicRange = 0.40f; bpm = 120f; bpmConfidence = 0.32f
            }
            containsAny(text, "ballad", "sad", "emo", "heartbreak", "lonely", "伤感", "悲伤", "失恋", "忧郁", "情歌", "抒情", "深夜") -> {
                energy = 0.34f; valence = 0.28f; dynamicRange = 0.58f; bpm = 76f; bpmConfidence = 0.30f
            }
            containsAny(text, "sleep", "lullaby", "ambient", "meditation", "piano", "classical", "symphony", "助眠", "晚安", "纯音乐", "钢琴", "冥想", "古典", "轻音乐") -> {
                energy = 0.24f; valence = 0.46f; dynamicRange = 0.72f; bpm = 70f; bpmConfidence = 0.22f
            }
            containsAny(text, "acoustic", "folk", "lofi", "lo-fi", "chill", "jazz", "bossa", "民谣", "爵士", "温柔", "惬意", "午后", "治愈") -> {
                energy = 0.38f; valence = 0.62f; dynamicRange = 0.56f; bpm = 88f; bpmConfidence = 0.28f
            }
            containsAny(text, "happy", "summer", "sunny", "sweet", "upbeat", "欢快", "快乐", "夏日", "甜蜜", "元气", "轻快") -> {
                energy = 0.66f; valence = 0.78f; dynamicRange = 0.42f; bpm = 122f; bpmConfidence = 0.30f
            }
        }

        val isInterludeOrShort = durationMs in 1L..95_000L || containsAny(text, "intro", "outro", "interlude", "skit", "序曲", "间奏", "尾声")
        if (isInterludeOrShort) {
            energy = (energy - 0.12f).coerceIn(0.1f, 1f)
            dynamicRange = (dynamicRange + 0.10f).coerceIn(0f, 1f)
        }

        val isLive = containsAny(text, "live", "concert", "现场", "演唱会")
        val tailPadMs = when {
            isLive -> 5_000L
            energy <= 0.38f -> 4_200L
            else -> 2_800L
        }
        val outroCueMs = if (durationMs > 0L) {
            (durationMs - minOf(tailPadMs, (durationMs * 0.20).toLong())).coerceAtLeast(0L)
        } else {
            0L
        }

        val base = TrackAudioProfile(
            mediaId = mediaId,
            durationMs = durationMs,
            bpm = bpm,
            bpmConfidence = bpmConfidence,
            energy = energy,
            valence = valence,
            dynamicRange = dynamicRange,
            mood = SmartMixSignalAnalyzer.classifyMood(energy, valence, dynamicRange),
            introCueMs = 0L,
            outroCueMs = outroCueMs,
            headSilenceMs = 0L,
            tailSilenceMs = 0L,
            beatPhaseMs = 0L,
            introEnergySlope = if (energy <= 0.4f) 0.25f else 0.75f,
            outroEnergySlope = if (energy <= 0.4f) -0.45f else -0.15f,
            source = AnalysisSource.METADATA_HEURISTIC,
            updatedAtMs = updatedAtMs,
        )
        return SmartMixSignalAnalyzer.applyMoodHint(base, moodHint)
    }

    private fun containsAny(text: String, vararg keys: String): Boolean =
        keys.any { text.contains(it) }
}
