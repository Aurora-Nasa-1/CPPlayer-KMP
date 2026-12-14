package cp.player.core.ai

import cp.player.core.music.CPMediaId
import cp.player.core.music.SongUrl
import cp.player.core.music.TrackSummary
import cp.player.core.playback.StreamLocalizer
import cp.player.core.playback.SyncedLyricLine
import cp.player.core.util.PlatformContext
import cp.player.core.util.PlatformDispatchers
import cp.player.core.util.PlatformSupport
import cp.player.core.util.createHttpClient
import io.ktor.client.HttpClient
import io.ktor.client.plugins.timeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.HttpHeaders
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.random.Random
import kotlin.time.TimeSource

/**
 * 多模态 AI 逐字歌词对齐的运行态进度/结果快照（供设置页与诊断面板展示）。
 */
sealed interface AiAlignmentProgress {
    data object Idle : AiAlignmentProgress
    data class Aligning(val trackTitle: String, val model: String) : AiAlignmentProgress
    data class Succeeded(
        val trackTitle: String,
        val model: String,
        val alignedLines: Int,
        val totalLines: Int,
        val elapsedMs: Long,
        val fromCache: Boolean,
        val audioNote: String = "",
    ) : AiAlignmentProgress
    data class Skipped(val trackTitle: String, val reason: String) : AiAlignmentProgress
    data class Failed(val trackTitle: String, val reason: String) : AiAlignmentProgress
}

/**
 * 多模态逐字歌词高精度对齐服务。
 *
 * 协调流程：
 * 1. 先检查中心化配置与功能开关（[AiFeatureId.KARAOKE_ALIGNMENT]）；
 * 2. 查找本地持久化缓存（[AiKaraokeCache]），命中即毫秒级返回；
 * 3. 在磁盘侧定位/流式下载音频并按需转码压缩为低码率单声道音频（避免 OOM 与超大请求体）；
 * 4. 通过流式 Base64 编码调用 [AiConfigManager.requestMultimodalAudioFileChat] 完成多模态对齐；
 * 5. 解析、校验并落盘缓存后返回结果，并向 [AiDebugLog] 写入完整调用信息与模型原文。
 */
class AiKaraokeAlignmentService(
    private val context: PlatformContext = PlatformContext(),
    private val configManager: AiConfigManager = AiConfigManager.instance,
    private val streamLocalizer: StreamLocalizer? = null,
    private val downloadedFileResolver: (mediaId: String) -> String? = { null },
    private val cacheNamespaceForProvider: ((providerId: String) -> String)? = null,
    private val cacheNamespace: () -> String = { "" },
    private val songUrlResolver: suspend (mediaId: String) -> SongUrl? = { null },
    private val httpClientProvider: () -> HttpClient = { createHttpClient() },
    val cache: AiKaraokeCache = AiKaraokeCache {
        "${PlatformSupport.dataDir(context)}/ai-karaoke-cache"
    },
) {
    companion object {
        /** 压缩后或流式直传的上传音频体积上限（20 MiB）。 */
        const val MAX_AUDIO_BYTES = 20 * 1024 * 1024

        /** 允许读取/下载后交给压缩器处理的源音频上限（80 MiB）。 */
        const val MAX_SOURCE_AUDIO_BYTES = 80L * 1024L * 1024L

        private const val ALIGNMENT_TEMPERATURE = 0.1f
    }

    private val _statusFlow = MutableStateFlow<AiAlignmentProgress>(AiAlignmentProgress.Idle)
    val statusFlow: StateFlow<AiAlignmentProgress> = _statusFlow.asStateFlow()

    private val inflightMutex = Mutex()
    private val inflightJobs = HashMap<String, Deferred<Result<List<SyncedLyricLine>>>>()

    private var ownedHttpClient: HttpClient? = null

    private fun obtainHttpClient(): HttpClient {
        val existing = ownedHttpClient
        if (existing != null) return existing
        return httpClientProvider().also { ownedHttpClient = it }
    }

    private fun tempAudioDir(): String =
        "${PlatformSupport.dataDir(context)}/ai-karaoke-tmp".also {
            PlatformSupport.ensureDir(it)
        }

    /**
     * 尝试对 [rawLines] 执行多模态高精度逐字对齐；未启用或条件不足时返回 `null`。
     */
    suspend fun alignLyricsIfReady(
        mediaId: String,
        summary: TrackSummary?,
        rawLines: List<SyncedLyricLine>,
        config: AiConfig = configManager.currentConfig,
    ): List<SyncedLyricLine>? {
        val title = summary?.name?.ifBlank { null } ?: mediaId
        if (!config.isFeatureReady(AiFeatureId.KARAOKE_ALIGNMENT)) {
            return null
        }
        val nonBlankLines = rawLines.filter { it.text.isNotBlank() }
        if (nonBlankLines.isEmpty()) return null

        val alreadyHasNativeWords = nonBlankLines.all { it.words.isNotEmpty() }
        if (config.karaokeAlignmentSkipExistingWordLevel && alreadyHasNativeWords) {
            _statusFlow.value = AiAlignmentProgress.Skipped(title, "已有原生逐字歌词")
            return null
        }

        val effectiveModel = config.effectiveModelFor(AiFeatureId.KARAOKE_ALIGNMENT)
        val digest = AiKaraokeAligner.computeLyricsDigest(rawLines)

        cache.get(mediaId, digest, effectiveModel)?.let { cached ->
            val alignedCount = cached.count { it.text.isNotBlank() && it.words.isNotEmpty() }
            _statusFlow.value = AiAlignmentProgress.Succeeded(
                trackTitle = title,
                model = effectiveModel,
                alignedLines = alignedCount,
                totalLines = nonBlankLines.size,
                elapsedMs = 0L,
                fromCache = true,
            )
            return cached
        }

        val inflightKey = cache.cacheKey(mediaId, digest, effectiveModel)
        val deferred = coroutineScope {
            inflightMutex.withLock {
                inflightJobs[inflightKey]?.takeIf { !it.isCancelled } ?: async(PlatformDispatchers.IO) {
                    performAlignment(
                        mediaId = mediaId,
                        title = title,
                        artist = summary?.artist.orEmpty(),
                        durationMs = summary?.durationMs ?: 0L,
                        rawLines = rawLines,
                        digest = digest,
                        effectiveModel = effectiveModel,
                        config = config,
                    )
                }.also { created ->
                    inflightJobs[inflightKey] = created
                }
            }
        }

        return try {
            deferred.await().getOrNull()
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

    private suspend fun performAlignment(
        mediaId: String,
        title: String,
        artist: String,
        durationMs: Long,
        rawLines: List<SyncedLyricLine>,
        digest: String,
        effectiveModel: String,
        config: AiConfig,
    ): Result<List<SyncedLyricLine>> {
        val mark = TimeSource.Monotonic.markNow()
        _statusFlow.value = AiAlignmentProgress.Aligning(trackTitle = title, model = effectiveModel)

        val prepared = resolvePreparedAudio(mediaId, config)
        if (prepared == null) {
            val reason = "未获取到可用于多模态对齐的音频（文件过大或当前不可下载）"
            _statusFlow.value = AiAlignmentProgress.Skipped(trackTitle = title, reason = reason)
            AiDebugLog.record(
                feature = "逐字歌词对齐 ($title)",
                model = effectiveModel,
                endpoint = config.normalizedBaseUri(),
                requestMeta = "mediaId=$mediaId",
                rawResponse = "",
                success = false,
                elapsedMs = mark.elapsedNow().inWholeMilliseconds,
                statusSummary = reason,
            )
            return Result.failure(IllegalStateException("无法读取音频数据"))
        }

        val prompt = AiKaraokeAligner.buildPrompt(
            title = title,
            artist = artist,
            durationMs = durationMs,
            lines = rawLines,
        )
        val candidateCount = rawLines.count { it.text.isNotBlank() }
        val requestMeta = "${prepared.compressionNote} | 歌词 $candidateCount 行"

        return try {
            val responseResult = configManager.requestMultimodalAudioFileChat(
                prompt = prompt,
                systemPrompt = AiKaraokeAligner.systemPrompt(),
                audioFilePath = prepared.filePath,
                audioByteCount = prepared.sizeBytes,
                audioFormat = prepared.format,
                modelOverride = effectiveModel,
                temperatureOverride = ALIGNMENT_TEMPERATURE,
                jsonMode = true,
                config = config,
            )

            val rawResponse = responseResult.getOrElse { err ->
                val msg = err.message ?: "多模态模型请求失败"
                _statusFlow.value = AiAlignmentProgress.Failed(trackTitle = title, reason = msg)
                AiDebugLog.record(
                    feature = "逐字歌词对齐 ($title)",
                    model = effectiveModel,
                    endpoint = config.normalizedBaseUri(),
                    requestMeta = requestMeta,
                    promptPreview = prompt,
                    rawResponse = msg,
                    success = false,
                    elapsedMs = mark.elapsedNow().inWholeMilliseconds,
                    statusSummary = msg,
                )
                return Result.failure(err)
            }

            val parsed = AiKaraokeAligner.parseAndApply(
                rawResponse = rawResponse,
                originalLines = rawLines,
                durationMs = durationMs,
            ).getOrElse { err ->
                val msg = err.message ?: "对齐结果解析失败"
                _statusFlow.value = AiAlignmentProgress.Failed(trackTitle = title, reason = msg)
                AiDebugLog.record(
                    feature = "逐字歌词对齐 ($title)",
                    model = effectiveModel,
                    endpoint = config.normalizedBaseUri(),
                    requestMeta = requestMeta,
                    promptPreview = prompt,
                    rawResponse = rawResponse,
                    success = false,
                    elapsedMs = mark.elapsedNow().inWholeMilliseconds,
                    statusSummary = "JSON 解析失败: $msg",
                )
                return Result.failure(err)
            }

            val elapsed = mark.elapsedNow().inWholeMilliseconds
            cache.put(mediaId, digest, effectiveModel, parsed.lines)
            _statusFlow.value = AiAlignmentProgress.Succeeded(
                trackTitle = title,
                model = effectiveModel,
                alignedLines = parsed.stats.alignedLineCount,
                totalLines = parsed.stats.totalCandidateLineCount,
                elapsedMs = elapsed,
                fromCache = false,
                audioNote = prepared.compressionNote,
            )
            AiDebugLog.record(
                feature = "逐字歌词对齐 ($title)",
                model = effectiveModel,
                endpoint = config.normalizedBaseUri(),
                requestMeta = requestMeta,
                promptPreview = prompt,
                rawResponse = rawResponse,
                success = true,
                elapsedMs = elapsed,
                statusSummary = "对齐 ${parsed.stats.alignedLineCount}/${parsed.stats.totalCandidateLineCount} 行",
            )
            Result.success(parsed.lines)
        } finally {
            if (prepared.deleteOnClose) {
                deleteTempAudioFile(prepared.filePath)
            }
        }
    }

    fun clearCache(): Int {
        val removed = cache.clear()
        _statusFlow.value = AiAlignmentProgress.Idle
        return removed
    }

    fun close() {
        try {
            ownedHttpClient?.close()
        } catch (_: Throwable) {
        }
        ownedHttpClient = null
    }

    private suspend fun resolvePreparedAudio(mediaId: String, config: AiConfig): AiPreparedAudio? =
        withContext(PlatformDispatchers.IO) {
            val id = CPMediaId.parseOrNull(mediaId)
            val tmpDir = tempAudioDir()
            val preferMp3Only = configManager.prefersStrictMp3OrWavAudio(config)
            val maxUpload = MAX_AUDIO_BYTES.toLong()

            val localCandidate = when {
                id?.providerId == "local" -> id.resourceId
                else -> downloadedFileResolver(mediaId)
            }
            if (!localCandidate.isNullOrBlank()) {
                prepareAudioFileForMultimodalAi(
                    context = context,
                    sourcePathOrUri = localCandidate,
                    originalFormatHint = localCandidate,
                    preferMp3Only = preferMp3Only,
                    maxUploadBytes = maxUpload,
                    tempDir = tmpDir,
                )?.let { return@withContext it }
            }

            // 检查流缓存（支持大文件先在磁盘压缩再流式上传）
            if (id != null && streamLocalizer != null) {
                val ns = cacheNamespaceForProvider?.invoke(id.providerId) ?: cacheNamespace()
                val entry = streamLocalizer.findByMediaId(mediaId, ns)
                val cachedPath = entry?.let { streamLocalizer.entryPath(it.id) }
                if (!cachedPath.isNullOrBlank()) {
                    prepareAudioFileForMultimodalAi(
                        context = context,
                        sourcePathOrUri = cachedPath,
                        originalFormatHint = cachedPath,
                        preferMp3Only = preferMp3Only,
                        maxUploadBytes = maxUpload,
                        tempDir = tmpDir,
                    )?.let { return@withContext it }
                }
            }

            // 在线拉取紧凑音质流到临时文件（32 KB 流式落盘，不占堆内存）
            val songUrl = runCatching { songUrlResolver(mediaId) }.getOrNull()
            if (songUrl != null && songUrl.url.isNotBlank()) {
                if (!songUrl.url.startsWith("http://", ignoreCase = true) &&
                    !songUrl.url.startsWith("https://", ignoreCase = true)
                ) {
                    prepareAudioFileForMultimodalAi(
                        context = context,
                        sourcePathOrUri = songUrl.url,
                        originalFormatHint = songUrl.codec ?: songUrl.url,
                        preferMp3Only = preferMp3Only,
                        maxUploadBytes = maxUpload,
                        tempDir = tmpDir,
                    )?.let { return@withContext it }
                } else if (songUrl.drm == null) {
                    val rawTmpPath = "$tmpDir/ai-dl-${Random.nextLong().toULong().toString(16)}.tmp"
                    val downloadedSize = downloadAudioToTempFile(songUrl, rawTmpPath)
                    if (downloadedSize != null && downloadedSize > 0L) {
                        val extHint = songUrl.codec?.lowercase() ?: songUrl.url
                        val prepared = prepareAudioFileForMultimodalAi(
                            context = context,
                            sourcePathOrUri = rawTmpPath,
                            originalFormatHint = extHint,
                            preferMp3Only = preferMp3Only,
                            maxUploadBytes = maxUpload,
                            tempDir = tmpDir,
                        )
                        if (prepared == null) {
                            deleteTempAudioFile(rawTmpPath)
                        } else if (prepared.filePath != rawTmpPath) {
                            deleteTempAudioFile(rawTmpPath)
                            return@withContext prepared
                        } else {
                            return@withContext prepared.copy(deleteOnClose = true)
                        }
                    } else {
                        deleteTempAudioFile(rawTmpPath)
                    }
                }
            }

            null
        }

    private suspend fun downloadAudioToTempFile(songUrl: SongUrl, destPath: String): Long? = runCatching {
        val client = obtainHttpClient()
        val response = client.get(songUrl.url) {
            songUrl.headers?.forEach { (k, v) -> header(k, v) }
            songUrl.cookie?.takeIf { it.isNotBlank() }?.let { header("Cookie", it) }
            timeout {
                requestTimeoutMillis = 45_000
                connectTimeoutMillis = 10_000
                socketTimeoutMillis = 30_000
            }
        }
        if (!response.status.isSuccess()) return@runCatching null
        val contentLength = response.headers[HttpHeaders.ContentLength]?.toLongOrNull()
        if (contentLength != null && contentLength > MAX_SOURCE_AUDIO_BYTES) return@runCatching null
        streamChannelToTempFile(
            channel = response.bodyAsChannel(),
            destFilePath = destPath,
            maxBytes = MAX_SOURCE_AUDIO_BYTES,
        )
    }.getOrNull()

    internal fun detectAudioFormat(bytes: ByteArray, hint: String): String {
        detectAudioFormatFromBytes(bytes)?.let { return it }
        val cleanHint = hint.substringBefore('?').substringAfterLast('.', hint).trim().lowercase()
        return configManager.normalizeAudioFormat(cleanHint)
    }
}
