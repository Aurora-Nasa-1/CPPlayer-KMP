package cp.player.app.insights

import cp.player.app.AppModel
import cp.player.app.ai.AiQueueContinueEngine
import cp.player.app.ai.ContinueSeed
import cp.player.app.ai.SongProfileStore
import cp.player.core.MusicBackend
import cp.player.core.ai.AiConfigManager
import cp.player.core.ai.AiFeatureId
import cp.player.core.ai.AiFeatureStatus
import cp.player.core.insights.AnnualAiDigest
import cp.player.core.insights.AnnualAiNarrative
import cp.player.core.insights.AnnualAiNarrativeEngine
import cp.player.core.insights.AnnualLyricCandidate
import cp.player.core.insights.AnnualNarrativeLens
import cp.player.core.insights.AnnualNarrativeSource
import cp.player.core.insights.AnnualReportData
import cp.player.core.insights.AnnualTrackTagHint
import cp.player.core.music.CPMediaId
import cp.player.core.music.TrackSummary
import cp.player.core.util.PlatformDispatchers
import cp.player.core.util.currentTimeMillis
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class AnnualNarrativeUiState(
    val narrative: AnnualAiNarrative,
    val aiStatus: AiFeatureStatus,
    val isRefreshing: Boolean = false,
    val hasNewerData: Boolean = false,
)

data class AnnualNextChapterMix(
    val targetYear: Int,
    val tracks: List<TrackSummary>,
    val mediaIds: List<String>,
    val usedLlm: Boolean,
    val themeNote: String,
)

enum class AnnualRefreshOutcome {
    UPDATED,
    UP_TO_DATE,
    UNAVAILABLE_OR_FAILED,
}

/**
 * 年度声音编年史应用层协调器（支持多视角重读切换 + 跨年续章歌单生成）。
 *
 * 零失落保证：
 * 1. 永远先返回「磁盘缓存」或「本地确定性叙事」，首帧立即可读；
 * 2. 联网生成仅在后台异步推进，失败/超时/未配置绝不展示红字或空态；
 * 3. 同一 `(year, language, lens)` 去重执行，切换视角后本地缓存不重复消耗 Token。
 */
class AnnualAiNarrativeService {

    companion object {
        val shared: AnnualAiNarrativeService by lazy { AnnualAiNarrativeService() }
        private const val LLM_TIMEOUT_MS = 25_000L
        private const val LLM_TEMPERATURE = 0.55f
        private const val NEXT_CHAPTER_MIX_SIZE = 12
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val inFlightMutex = Mutex()
    private val activeKeys = HashSet<String>()
    private val mixMutex = Mutex()

    private val _states = MutableStateFlow<Map<String, AnnualNarrativeUiState>>(emptyMap())
    val statesFlow: StateFlow<Map<String, AnnualNarrativeUiState>> = _states.asStateFlow()

    private val _mixStates = MutableStateFlow<Map<String, AnnualNextChapterMix>>(emptyMap())
    val mixStatesFlow: StateFlow<Map<String, AnnualNextChapterMix>> = _mixStates.asStateFlow()

    private val _generatingMixKeys = MutableStateFlow<Set<String>>(emptySet())
    val generatingMixKeysFlow: StateFlow<Set<String>> = _generatingMixKeys.asStateFlow()

    fun keyOf(
        year: Int,
        language: String,
        lens: AnnualNarrativeLens = AnnualNarrativeLens.RADIO_DJ,
    ): String {
        val norm = if (language.startsWith("en", ignoreCase = true)) "en" else "zh"
        return "$year-$norm-${lens.storageKey}"
    }

    fun mixKeyOf(year: Int, language: String, providerId: String): String {
        val norm = if (language.startsWith("en", ignoreCase = true)) "en" else "zh"
        return "$year-$norm-$providerId"
    }

    /** 同步构造即时可见的保底状态（磁盘缓存优先，否则本地确定性叙事），用于 Compose 首帧渲染。 */
    fun immediateFallbackState(
        report: AnnualReportData,
        language: String,
        lens: AnnualNarrativeLens = AnnualNarrativeLens.RADIO_DJ,
    ): AnnualNarrativeUiState {
        val normLang = if (language.startsWith("en", ignoreCase = true)) "en" else "zh"
        val key = keyOf(report.year, normLang, lens)
        _states.value[key]?.let { existing ->
            if (existing.narrative.year == report.year &&
                existing.narrative.language == normLang &&
                existing.narrative.lens == lens
            ) {
                return existing
            }
        }
        val config = AiConfigManager.instance.currentConfig
        val aiStatus = config.featureStatus(AiFeatureId.ANNUAL_INSIGHTS)
        val cached = runCatching { MusicBackend.instance.annualAiCache.get(report.year, normLang, lens) }.getOrNull()
        val digest = buildDigestWithoutLyrics(report, normLang, lens)
        val narrative = cached ?: AnnualAiNarrativeEngine.buildDeterministicNarrative(report, digest)
        return AnnualNarrativeUiState(
            narrative = narrative,
            aiStatus = aiStatus,
            isRefreshing = false,
            hasNewerData = cached != null && cached.digestHash != digest.digestHash,
        )
    }

    /** 当年终横幅/弹窗就绪且用户已启用 AI 功能时，后台静默预生成，点开年度总结即可秒出。 */
    fun prewarmIfEligible(
        report: AnnualReportData,
        language: String,
        lens: AnnualNarrativeLens = AnnualNarrativeLens.RADIO_DJ,
    ) {
        if (!report.hasEnoughData) return
        val config = AiConfigManager.instance.currentConfig
        if (!config.isFeatureReady(AiFeatureId.ANNUAL_INSIGHTS)) return
        val normLang = if (language.startsWith("en", ignoreCase = true)) "en" else "zh"
        val key = keyOf(report.year, normLang, lens)
        if (_states.value[key]?.narrative?.source == AnnualNarrativeSource.AI) return
        scope.launch {
            runCatching { ensureLoaded(report, normLang, lens = lens, forceRefresh = false) }
        }
    }

    suspend fun ensureLoaded(
        report: AnnualReportData,
        language: String,
        lens: AnnualNarrativeLens = AnnualNarrativeLens.RADIO_DJ,
        forceRefresh: Boolean = false,
    ): AnnualRefreshOutcome {
        if (!report.hasEnoughData) return AnnualRefreshOutcome.UNAVAILABLE_OR_FAILED
        val normLang = if (language.startsWith("en", ignoreCase = true)) "en" else "zh"
        val key = keyOf(report.year, normLang, lens)

        val acquired = inFlightMutex.withLock {
            if (key in activeKeys) false else {
                activeKeys.add(key)
                true
            }
        }
        if (!acquired) return AnnualRefreshOutcome.UP_TO_DATE

        return try {
            performLoad(report, normLang, lens, key, forceRefresh)
        } finally {
            inFlightMutex.withLock { activeKeys.remove(key) }
        }
    }

    /**
     * 基于今年高频曲目与近期曲库偏好生成「跨年续章歌单」（优先延展同调性新歌，失败或无结果时自动回退本地推荐或年度未播完的延伸曲）。
     */
    suspend fun generateNextChapterMix(
        report: AnnualReportData,
        language: String,
        providerId: String,
        forceRefresh: Boolean = false,
    ): AnnualNextChapterMix? {
        if (!report.hasEnoughData || report.topTracks.isEmpty()) return null
        val normLang = if (language.startsWith("en", ignoreCase = true)) "en" else "zh"
        val mixKey = mixKeyOf(report.year, normLang, providerId)
        if (!forceRefresh) {
            _mixStates.value[mixKey]?.let { return it }
        }

        val acquired = mixMutex.withLock {
            if (mixKey in _generatingMixKeys.value) false else {
                _generatingMixKeys.update { it + mixKey }
                true
            }
        }
        if (!acquired) return _mixStates.value[mixKey]

        return try {
            val seeds = buildList {
                report.topTracks.take(2).forEach { t ->
                    add(ContinueSeed(mediaId = t.mediaId, title = t.name, artist = t.artist, album = t.album))
                }
                report.latestNightPlay?.let { night ->
                    if (none { it.mediaId == night.mediaId }) {
                        add(ContinueSeed(mediaId = night.mediaId, title = night.name, artist = night.artist))
                    }
                }
            }
            val excluded = buildSet {
                report.topTracks.take(3).forEach { t ->
                    add(t.mediaId)
                    val raw = CPMediaId.toRawResourceId(t.mediaId)
                    if (raw.isNotBlank()) add(raw)
                }
            }
            val targetYear = report.year + 1
            val sysPrompt = if (normLang == "en") {
                "You are curating a $targetYear opening playlist based on the listener's ${report.year} highlights. Pick ONLY from the given candidate indices to carry their sonic taste forward into fresh discoveries. Never invent tracks."
            } else {
                "你正在基于听众 ${report.year} 年的听歌品味策划一张 $targetYear 开篇续章歌单。只能从给定编号候选中挑选兼具风格延续感与新鲜度的可播曲目，禁止编造编号外歌曲。"
            }
            val result = AiQueueContinueEngine.shared.generateFromSeeds(
                rawSeeds = seeds,
                excludedIds = excluded,
                systemPrompt = sysPrompt,
                debugFeature = "跨年续章歌单",
                featureId = AiFeatureId.ANNUAL_INSIGHTS,
                targetCount = NEXT_CHAPTER_MIX_SIZE,
                fallbackExcludedIfTooFew = true,
            )

            // 终极保底：若候选库依然为空（例如纯离线仅有年度 Top 曲目），用可播的年度非 Top1 曲目或 Top 曲目兜底，保证绝不返回空
            val finalTracks = if (result.tracks.isNotEmpty()) {
                result.tracks
            } else {
                report.topTracks.drop(1).ifEmpty { report.topTracks }.map { t ->
                    TrackSummary(
                        id = t.mediaId,
                        name = t.name,
                        artist = t.artist,
                        album = t.album,
                        coverUrl = t.coverUrl,
                        durationMs = 0L,
                    )
                }
            }
            val finalIds = if (result.mediaIds.isNotEmpty()) {
                result.mediaIds
            } else {
                finalTracks.map { CPMediaId.toCanonicalMediaId(it.id, providerId) }
            }
            if (finalTracks.isEmpty()) return null

            val themeNote = result.reason ?: if (normLang == "en") {
                "Curated from your ${report.year} favorites to start $targetYear"
            } else {
                "顺着 ${report.year} 年的旋律脉络，为你挑好的 $targetYear 开篇曲目"
            }
            val mix = AnnualNextChapterMix(
                targetYear = targetYear,
                tracks = finalTracks,
                mediaIds = finalIds,
                usedLlm = result.usedLlm,
                themeNote = themeNote,
            )
            _mixStates.update { it + (mixKey to mix) }
            mix
        } finally {
            mixMutex.withLock { _generatingMixKeys.update { it - mixKey } }
        }
    }

    fun clearCachedStates() {
        _states.value = emptyMap()
        _mixStates.value = emptyMap()
    }

    private suspend fun performLoad(
        report: AnnualReportData,
        normLang: String,
        lens: AnnualNarrativeLens,
        key: String,
        forceRefresh: Boolean,
    ): AnnualRefreshOutcome {
        val manager = AiConfigManager.instance
        val config = manager.currentConfig
        val aiStatus = config.featureStatus(AiFeatureId.ANNUAL_INSIGHTS)
        val cache = runCatching { MusicBackend.instance.annualAiCache }.getOrNull()
        val cached = withContext(PlatformDispatchers.IO) {
            runCatching { cache?.get(report.year, normLang, lens) }.getOrNull()
        }

        val baseDigest = buildDigestWithoutLyrics(report, normLang, lens)
        val baseDeterministic = AnnualAiNarrativeEngine.buildDeterministicNarrative(report, baseDigest)
        val currentShown = cached ?: baseDeterministic
        updateState(
            key = key,
            state = AnnualNarrativeUiState(
                narrative = currentShown,
                aiStatus = aiStatus,
                isRefreshing = false,
                hasNewerData = cached != null && cached.digestHash != baseDigest.digestHash,
            ),
        )

        val lyricCandidates = withContext(PlatformDispatchers.IO) {
            collectLyricCandidates(report, normLang)
        }
        val richDigest = buildDigestWithLyrics(report, normLang, lens, lyricCandidates)
        val richDeterministic = AnnualAiNarrativeEngine.buildDeterministicNarrative(report, richDigest)

        val latestShown = if (cached != null && cached.source == AnnualNarrativeSource.AI) {
            if (cached.lyricEcho == null && richDeterministic.lyricEcho != null) {
                cached.copy(lyricEcho = richDeterministic.lyricEcho)
            } else {
                cached
            }
        } else {
            richDeterministic
        }
        updateState(
            key = key,
            state = AnnualNarrativeUiState(
                narrative = latestShown,
                aiStatus = aiStatus,
                isRefreshing = false,
                hasNewerData = cached != null && cached.digestHash != richDigest.digestHash,
            ),
        )

        if (aiStatus != AiFeatureStatus.READY) {
            return AnnualRefreshOutcome.UNAVAILABLE_OR_FAILED
        }

        val effectiveModel = config.effectiveModelFor(AiFeatureId.ANNUAL_INSIGHTS)
        val needAiCall = forceRefresh ||
            cached == null ||
            cached.source != AnnualNarrativeSource.AI ||
            cached.model != effectiveModel ||
            (cached.lyricEcho == null && richDigest.lyricCandidates.isNotEmpty()) ||
            (cached.digestHash != richDigest.digestHash && shouldAutoRefresh(cached, richDigest))

        if (!needAiCall) {
            return AnnualRefreshOutcome.UP_TO_DATE
        }

        updateState(
            key = key,
            state = AnnualNarrativeUiState(
                narrative = latestShown,
                aiStatus = aiStatus,
                isRefreshing = true,
                hasNewerData = false,
            ),
        )

        val (sysPrompt, userPrompt) = AnnualAiNarrativeEngine.buildPrompts(richDigest)
        val result = manager.requestTextChat(
            prompt = userPrompt,
            systemPrompt = sysPrompt,
            modelOverride = effectiveModel,
            temperatureOverride = LLM_TEMPERATURE,
            jsonMode = true,
            timeoutMs = LLM_TIMEOUT_MS,
            debugFeature = "年度声音编年史(${lens.storageKey})",
            config = config,
        )

        val rawText = result.getOrNull()
        val parsed = rawText?.let {
            AnnualAiNarrativeEngine.parseAndValidate(
                rawResponse = it,
                digest = richDigest,
                fallback = richDeterministic,
                model = effectiveModel,
                generatedAtMs = currentTimeMillis(),
            )
        }

        if (parsed != null) {
            withContext(PlatformDispatchers.IO) {
                runCatching { cache?.put(parsed) }
            }
            updateState(
                key = key,
                state = AnnualNarrativeUiState(
                    narrative = parsed,
                    aiStatus = aiStatus,
                    isRefreshing = false,
                    hasNewerData = false,
                ),
            )
            return AnnualRefreshOutcome.UPDATED
        }

        updateState(
            key = key,
            state = AnnualNarrativeUiState(
                narrative = latestShown,
                aiStatus = aiStatus,
                isRefreshing = false,
                hasNewerData = cached != null && cached.digestHash != richDigest.digestHash,
            ),
        )
        return AnnualRefreshOutcome.UNAVAILABLE_OR_FAILED
    }

    private fun shouldAutoRefresh(cached: AnnualAiNarrative, digest: AnnualAiDigest): Boolean {
        val elapsedMs = (currentTimeMillis() - cached.generatedAtMs).coerceAtLeast(0L)
        return elapsedMs >= 30 * 60_000L && cached.digestHash != digest.digestHash
    }

    private fun updateState(key: String, state: AnnualNarrativeUiState) {
        _states.update { prev -> prev + (key to state) }
    }

    private fun collectTrackTags(report: AnnualReportData): List<AnnualTrackTagHint> {
        val store = runCatching { SongProfileStore.shared }.getOrNull() ?: return emptyList()
        return report.topTracks.take(5).mapNotNull { track ->
            val profile = runCatching { store.get(track.mediaId) }.getOrNull() ?: return@mapNotNull null
            AnnualTrackTagHint(
                mediaId = track.mediaId,
                trackName = track.name,
                styles = profile.styles.take(3),
                moods = profile.moods.take(3),
                scenes = profile.scenes.take(2),
                era = profile.era,
            )
        }
    }

    private suspend fun collectLyricCandidates(
        report: AnnualReportData,
        language: String,
    ): List<AnnualLyricCandidate> {
        val backend = runCatching { MusicBackend.instance }.getOrNull() ?: return emptyList()
        val isEn = language == "en"
        val result = ArrayList<AnnualLyricCandidate>(2)
        val seenIds = HashSet<String>()

        report.topTracks.firstOrNull()?.let { top ->
            if (seenIds.add(top.mediaId)) {
                val lines = runCatching {
                    backend.loadCleanLyricsForInsights(
                        mediaId = top.mediaId,
                        title = top.name,
                        artist = top.artist,
                        album = top.album,
                        allowNetworkLookup = true,
                    )
                }.getOrDefault(emptyList())
                if (lines.isNotEmpty()) {
                    val label = if (isEn) {
                        "Your #1 song of ${report.year} · played ${top.playCount} times"
                    } else {
                        "${report.year} 年度循环之最 · 共播放 ${top.playCount} 遍"
                    }
                    result += AnnualLyricCandidate(
                        mediaId = top.mediaId,
                        trackName = top.name,
                        artist = top.artist,
                        contextLabel = label,
                        lines = lines,
                    )
                }
            }
        }

        report.latestNightPlay?.let { night ->
            if (seenIds.add(night.mediaId)) {
                val lines = runCatching {
                    backend.loadCleanLyricsForInsights(
                        mediaId = night.mediaId,
                        title = night.name,
                        artist = night.artist,
                        allowNetworkLookup = true,
                    )
                }.getOrDefault(emptyList())
                if (lines.isNotEmpty()) {
                    val hh = if (night.hour < 10) "0${night.hour}" else night.hour.toString()
                    val mm = if (night.minute < 10) "0${night.minute}" else night.minute.toString()
                    val label = if (isEn) {
                        "Late-night companion at $hh:$mm on ${night.dateKey}"
                    } else {
                        "${night.dateKey} 深夜 $hh:$mm 陪在耳边的歌"
                    }
                    result += AnnualLyricCandidate(
                        mediaId = night.mediaId,
                        trackName = night.name,
                        artist = night.artist,
                        contextLabel = label,
                        lines = lines,
                    )
                }
            }
        }

        return result
    }

    private fun buildDigestWithoutLyrics(
        report: AnnualReportData,
        language: String,
        lens: AnnualNarrativeLens,
    ): AnnualAiDigest = AnnualAiNarrativeEngine.buildDigest(
        report = report,
        language = language,
        lens = lens,
        trackTags = collectTrackTags(report),
        lyricCandidates = emptyList(),
    )

    private fun buildDigestWithLyrics(
        report: AnnualReportData,
        language: String,
        lens: AnnualNarrativeLens,
        lyricCandidates: List<AnnualLyricCandidate>,
    ): AnnualAiDigest = AnnualAiNarrativeEngine.buildDigest(
        report = report,
        language = language,
        lens = lens,
        trackTags = collectTrackTags(report),
        lyricCandidates = lyricCandidates,
    )
}
