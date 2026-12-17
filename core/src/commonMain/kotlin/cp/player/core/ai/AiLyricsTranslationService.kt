package cp.player.core.ai

import cp.player.core.music.TrackSummary
import cp.player.core.playback.SyncedLyricLine
import cp.player.core.util.PlatformContext
import cp.player.core.util.PlatformDispatchers
import cp.player.core.util.PlatformSupport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.TimeSource

/**
 * AI 歌词翻译的运行态进度/结果快照（供设置页与播放器反馈展示）。
 */
sealed interface AiLyricsTranslationProgress {
    data object Idle : AiLyricsTranslationProgress
    data class Translating(
        val mediaId: String,
        val trackTitle: String,
        val model: String,
        val targetLanguage: String,
    ) : AiLyricsTranslationProgress
    data class Succeeded(
        val mediaId: String,
        val trackTitle: String,
        val model: String,
        val targetLanguage: String,
        val translatedLines: Int,
        val totalLines: Int,
        val elapsedMs: Long,
        val fromCache: Boolean,
    ) : AiLyricsTranslationProgress
    data class Skipped(
        val mediaId: String,
        val trackTitle: String,
        val reason: String,
    ) : AiLyricsTranslationProgress
    data class Failed(
        val mediaId: String,
        val trackTitle: String,
        val reason: String,
    ) : AiLyricsTranslationProgress
}

data class AiLyricsTranslationOutcome(
    val lines: List<SyncedLyricLine>,
    val translatedCount: Int,
    val totalCandidateCount: Int,
    val targetLanguage: AiLyricsTargetLanguage,
    val model: String,
    val elapsedMs: Long,
    val fromCache: Boolean,
)

/**
 * AI 歌词翻译服务。
 *
 * 协调流程：
 * 1. 检查中心化配置与功能开关（[AiFeatureId.LYRICS_TRANSLATION]）；
 * 2. 抽取待翻译歌词槽位并按需在自动模式下跳过已有译文或同语种曲目；
 * 3. 查找本地持久化缓存（[AiLyricsTranslationCache]），命中即刻返回；
 * 4. 合并并发相同请求，分批调用 [AiConfigManager.requestTextChat] 生成结构化译文并落盘缓存。
 */
class AiLyricsTranslationService(
    private val context: PlatformContext = PlatformContext(),
    private val configManager: AiConfigManager = AiConfigManager.instance,
    private val appLanguageProvider: () -> String = { "zh-Hans" },
    val cache: AiLyricsTranslationCache = AiLyricsTranslationCache {
        "${PlatformSupport.dataDir(context)}/ai-lyrics-translation-cache"
    },
) {
    companion object {
        private const val TRANSLATION_TEMPERATURE = 0.2f
        private const val MAX_SLOTS_PER_BATCH = 60
    }

    private val _statusFlow = MutableStateFlow<AiLyricsTranslationProgress>(AiLyricsTranslationProgress.Idle)
    val statusFlow: StateFlow<AiLyricsTranslationProgress> = _statusFlow.asStateFlow()

    private val inflightMutex = Mutex()
    private val inflightJobs = HashMap<String, Deferred<Result<AiLyricsTranslationOutcome>>>()

    /**
     * 播放期自动翻译入口：未开启自动翻译或条件不满足时返回 `null`。
     */
    suspend fun translateLyricsAutoIfReady(
        mediaId: String,
        summary: TrackSummary?,
        lines: List<SyncedLyricLine>,
        config: AiConfig = configManager.currentConfig,
    ): AiLyricsTranslationOutcome? {
        if (!config.lyricsTranslationAutoTranslate) return null
        if (!config.isFeatureReady(AiFeatureId.LYRICS_TRANSLATION)) return null
        return translateInternal(
            mediaId = mediaId,
            summary = summary,
            lines = lines,
            force = false,
            targetLanguageOverride = null,
            config = config,
        ).getOrNull()
    }

    /**
     * 播放器手动触发 AI 歌词翻译：返回结构化结果，便于前端展示明确提示。
     */
    suspend fun translateLyricsOnDemand(
        mediaId: String,
        summary: TrackSummary?,
        lines: List<SyncedLyricLine>,
        force: Boolean = true,
        targetLanguageOverride: String? = null,
        config: AiConfig = configManager.currentConfig,
    ): Result<AiLyricsTranslationOutcome> = translateInternal(
        mediaId = mediaId,
        summary = summary,
        lines = lines,
        force = force,
        targetLanguageOverride = targetLanguageOverride,
        config = config,
    )

    private suspend fun translateInternal(
        mediaId: String,
        summary: TrackSummary?,
        lines: List<SyncedLyricLine>,
        force: Boolean,
        targetLanguageOverride: String?,
        config: AiConfig,
    ): Result<AiLyricsTranslationOutcome> {
        val title = summary?.name?.ifBlank { null } ?: mediaId
        when (config.featureStatus(AiFeatureId.LYRICS_TRANSLATION)) {
            AiFeatureStatus.DISABLED_BY_MASTER ->
                return Result.failure(IllegalStateException("AI 服务总开关已关闭"))
            AiFeatureStatus.DISABLED_BY_FEATURE ->
                return Result.failure(IllegalStateException("AI 歌词翻译功能未开启"))
            AiFeatureStatus.NOT_CONFIGURED ->
                return Result.failure(IllegalStateException("请先在「设置 → AI 服务」配置接口、API Key 与模型"))
            AiFeatureStatus.READY -> Unit
        }

        if (lines.isEmpty()) {
            return Result.failure(IllegalStateException("当前曲目暂无可翻译的歌词"))
        }

        val effectiveSkipExisting = if (force) false else config.lyricsTranslationSkipExisting
        val slots = AiLyricsTranslator.collectTranslatableSlots(
            lines = lines,
            skipExisting = effectiveSkipExisting,
        )
        if (slots.isEmpty()) {
            val reason = "当前歌词已包含译文或无可翻译文本"
            _statusFlow.value = AiLyricsTranslationProgress.Skipped(mediaId, title, reason)
            return Result.failure(IllegalStateException(reason))
        }

        val targetLang = AiLyricsTargetLanguage.resolve(
            code = targetLanguageOverride ?: config.lyricsTranslationTargetLanguage,
            appLanguageCode = appLanguageProvider(),
        )
        if (!force && AiLyricsTranslator.isLikelyAlreadyInTargetLanguage(slots, targetLang)) {
            val reason = "歌词已为${targetLang.promptName}"
            _statusFlow.value = AiLyricsTranslationProgress.Skipped(mediaId, title, reason)
            return Result.failure(IllegalStateException(reason))
        }

        val effectiveModel = config.effectiveModelFor(AiFeatureId.LYRICS_TRANSLATION)
        val digest = AiLyricsTranslator.computeLyricsDigest(lines)

        cache.get(mediaId, digest, targetLang.code, effectiveModel)?.let { cachedEntries ->
            val (appliedLines, count) = AiLyricsTranslationCache.applyCachedEntries(
                lines = lines,
                entries = cachedEntries,
                skipExisting = effectiveSkipExisting,
            )
            if (count > 0) {
                _statusFlow.value = AiLyricsTranslationProgress.Succeeded(
                    mediaId = mediaId,
                    trackTitle = title,
                    model = effectiveModel,
                    targetLanguage = targetLang.code,
                    translatedLines = count,
                    totalLines = slots.size,
                    elapsedMs = 0L,
                    fromCache = true,
                )
                return Result.success(
                    AiLyricsTranslationOutcome(
                        lines = appliedLines,
                        translatedCount = count,
                        totalCandidateCount = slots.size,
                        targetLanguage = targetLang,
                        model = effectiveModel,
                        elapsedMs = 0L,
                        fromCache = true,
                    ),
                )
            }
        }

        val inflightKey = cache.cacheKey(mediaId, digest, targetLang.code, effectiveModel)
        val deferred = coroutineScope {
            inflightMutex.withLock {
                inflightJobs[inflightKey]?.takeIf { !it.isCancelled } ?: async(PlatformDispatchers.IO) {
                    performTranslation(
                        mediaId = mediaId,
                        title = title,
                        artist = summary?.artist.orEmpty(),
                        lines = lines,
                        slots = slots,
                        digest = digest,
                        targetLang = targetLang,
                        effectiveModel = effectiveModel,
                        skipExisting = effectiveSkipExisting,
                        config = config,
                    )
                }.also { created ->
                    inflightJobs[inflightKey] = created
                }
            }
        }

        return try {
            deferred.await()
        } catch (ce: CancellationException) {
            throw ce
        } finally {
            inflightMutex.withLock {
                if (inflightJobs[inflightKey] === deferred) {
                    inflightJobs.remove(inflightKey)
                }
            }
        }
    }

    private suspend fun performTranslation(
        mediaId: String,
        title: String,
        artist: String,
        lines: List<SyncedLyricLine>,
        slots: List<AiLyricsTranslator.TranslatableSlot>,
        digest: String,
        targetLang: AiLyricsTargetLanguage,
        effectiveModel: String,
        skipExisting: Boolean,
        config: AiConfig,
    ): Result<AiLyricsTranslationOutcome> {
        val mark = TimeSource.Monotonic.markNow()
        _statusFlow.value = AiLyricsTranslationProgress.Translating(
            mediaId = mediaId,
            trackTitle = title,
            model = effectiveModel,
            targetLanguage = targetLang.code,
        )

        val systemPrompt = AiLyricsTranslator.systemPrompt(targetLang)
        val mergedTranslations = LinkedHashMap<Int, String>(slots.size)
        val batches = slots.chunked(MAX_SLOTS_PER_BATCH)

        for ((batchIdx, batch) in batches.withIndex()) {
            val prompt = AiLyricsTranslator.buildPrompt(
                title = title,
                artist = artist,
                target = targetLang,
                slotsBatch = batch,
            )
            val featureLabel = if (batches.size > 1) {
                "AI 歌词翻译 ($title · ${batchIdx + 1}/${batches.size})"
            } else {
                "AI 歌词翻译 ($title)"
            }
            val rawResponse = configManager.requestTextChat(
                prompt = prompt,
                systemPrompt = systemPrompt,
                modelOverride = effectiveModel,
                temperatureOverride = TRANSLATION_TEMPERATURE,
                jsonMode = true,
                timeoutMs = 60_000L,
                debugFeature = featureLabel,
                config = config,
            ).getOrElse { err ->
                val msg = err.message ?: "歌词翻译请求失败"
                _statusFlow.value = AiLyricsTranslationProgress.Failed(mediaId, title, msg)
                return Result.failure(err)
            }

            val parsedBatch = AiLyricsTranslator.parseBatchTranslations(
                rawResponse = rawResponse,
                batchSlots = batch,
            ).getOrElse { err ->
                val msg = err.message ?: "翻译结果解析失败"
                _statusFlow.value = AiLyricsTranslationProgress.Failed(mediaId, title, msg)
                return Result.failure(err)
            }
            mergedTranslations.putAll(parsedBatch)
        }

        val applied = AiLyricsTranslator.applyTranslations(
            originalLines = lines,
            slots = slots,
            translationsBySlotId = mergedTranslations,
            skipExisting = skipExisting,
        )
        val elapsed = mark.elapsedNow().inWholeMilliseconds

        if (applied.translatedCount > 0) {
            val cacheEntries = AiLyricsTranslationCache.extractEntries(slots, mergedTranslations)
            cache.put(mediaId, digest, targetLang.code, effectiveModel, cacheEntries)
            _statusFlow.value = AiLyricsTranslationProgress.Succeeded(
                mediaId = mediaId,
                trackTitle = title,
                model = effectiveModel,
                targetLanguage = targetLang.code,
                translatedLines = applied.translatedCount,
                totalLines = applied.totalCandidateCount,
                elapsedMs = elapsed,
                fromCache = false,
            )
        } else {
            _statusFlow.value = AiLyricsTranslationProgress.Skipped(
                mediaId = mediaId,
                trackTitle = title,
                reason = "歌词无需额外翻译",
            )
        }

        return Result.success(
            AiLyricsTranslationOutcome(
                lines = applied.lines,
                translatedCount = applied.translatedCount,
                totalCandidateCount = applied.totalCandidateCount,
                targetLanguage = targetLang,
                model = effectiveModel,
                elapsedMs = elapsed,
                fromCache = false,
            ),
        )
    }

    fun clearCache(): Int {
        val removed = cache.clear()
        _statusFlow.value = AiLyricsTranslationProgress.Idle
        return removed
    }
}
