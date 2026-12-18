package cp.player.core.lyrics

import cp.player.core.ai.AiKaraokeAligner
import cp.player.core.ai.deleteTempAudioFile
import cp.player.core.ai.streamChannelToTempFile
import cp.player.core.music.CPMediaId
import cp.player.core.music.SongUrl
import cp.player.core.playback.StreamLocalizer
import cp.player.core.playback.SyncedLyricLine
import cp.player.core.util.LruMap
import cp.player.core.util.PlatformContext
import cp.player.core.util.PlatformDispatchers
import cp.player.core.util.PlatformSupport
import cp.player.core.util.createHttpClient
import cp.player.core.util.platformSynchronized
import io.ktor.client.HttpClient
import io.ktor.client.plugins.timeout
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.HttpHeaders
import io.ktor.http.isSuccess
import kotlinx.coroutines.withContext
import kotlin.random.Random

/**
 * 智能逐字歌词的「原曲能量校直」服务。
 *
 * 针对 [SmartKaraokeLrcSynthesizer] 标记出的异常长时间行：
 * 1. 定位原曲音频（本地/已下载 → 流缓存 → 在线紧凑流临时下载，与多模态 AI 对齐同源）；
 * 2. 解码为 PCM 并提取短时能量包络（[AudioEnergyEnvelope]）；
 * 3. 由 [VocalEndRefiner] 找出行尾留白前的真实歌唱结束点，再以 [SmartKaraokeLrcSynthesizer.synthesizeWithHints]
 *    重新合成，让歌词高亮在真实收声处结束，而不是拖进间奏/片尾留白。
 *
 * 任何一步不可用（无音频、DRM 流、解码失败）都返回 `null`，调用方保留纯算法结果。
 */
class KaraokeVocalEndService(
    private val context: PlatformContext = PlatformContext(),
    private val streamLocalizer: StreamLocalizer? = null,
    private val downloadedFileResolver: (mediaId: String) -> String? = { null },
    private val cacheNamespaceForProvider: ((providerId: String) -> String)? = null,
    private val cacheNamespace: () -> String = { "" },
    private val songUrlResolver: suspend (mediaId: String) -> SongUrl? = { null },
    private val httpClientProvider: () -> HttpClient = { createHttpClient() },
) {
    companion object {
        /** 允许下载到临时文件再分析的源音频上限（80 MiB）。 */
        private const val MAX_SOURCE_AUDIO_BYTES = 80L * 1024L * 1024L
    }

    private data class ResolvedAudio(
        val path: String,
        val deleteOnClose: Boolean,
    )

    private val resultCache = LruMap<String, List<SyncedLyricLine>>(6)
    private var ownedHttpClient: HttpClient? = null

    private fun obtainHttpClient(): HttpClient {
        val existing = ownedHttpClient
        if (existing != null) return existing
        return httpClientProvider().also { ownedHttpClient = it }
    }

    private fun tempAudioDir(): String =
        "${PlatformSupport.dataDir(context)}/karaoke-vocal-end-tmp".also {
            PlatformSupport.ensureDir(it)
        }

    /**
     * 对含异常长时间行的歌词执行原曲能量校直；无异常或无法分析时返回 `null`。
     */
    suspend fun refineIfNeeded(
        mediaId: String,
        rawLines: List<SyncedLyricLine>,
    ): List<SyncedLyricLine>? {
        val anomalies = SmartKaraokeLrcSynthesizer.detectLongLineAnomalies(rawLines)
        if (anomalies.isEmpty()) return null

        val digest = AiKaraokeAligner.computeLyricsDigest(rawLines)
        val cacheKey = "$mediaId#$digest"
        platformSynchronized(resultCache) { resultCache[cacheKey] }?.let { return it }

        val baseline = SmartKaraokeLrcSynthesizer.synthesizeWithReport(rawLines)
        val source = resolveAudioSource(mediaId) ?: return null
        return try {
            val envelope = extractAudioEnergyEnvelope(context, source.path, tempAudioDir()) ?: return null
            val hints = VocalEndRefiner.refineLineEnds(baseline.lines, baseline.anomalies, envelope)
            if (hints.isEmpty()) return null
            val refined = SmartKaraokeLrcSynthesizer.synthesizeWithHints(rawLines, hints)
            platformSynchronized(resultCache) { resultCache[cacheKey] = refined }
            refined
        } finally {
            if (source.deleteOnClose) deleteTempAudioFile(source.path)
        }
    }

    fun clearCache() {
        platformSynchronized(resultCache) { resultCache.clear() }
    }

    fun close() {
        try {
            ownedHttpClient?.close()
        } catch (_: Throwable) {
        }
        ownedHttpClient = null
    }

    private suspend fun resolveAudioSource(mediaId: String): ResolvedAudio? = withContext(PlatformDispatchers.IO) {
        val id = CPMediaId.parseOrNull(mediaId)

        val localCandidate = when {
            id?.providerId == "local" -> id.resourceId
            else -> downloadedFileResolver(mediaId)
        }
        if (!localCandidate.isNullOrBlank() && PlatformSupport.exists(localCandidate)) {
            return@withContext ResolvedAudio(localCandidate, deleteOnClose = false)
        }

        if (id != null && streamLocalizer != null) {
            val ns = cacheNamespaceForProvider?.invoke(id.providerId) ?: cacheNamespace()
            val entry = streamLocalizer.findByMediaId(mediaId, ns)
            val cachedPath = entry?.let { streamLocalizer.entryPath(it.id) }
            if (!cachedPath.isNullOrBlank() && PlatformSupport.exists(cachedPath)) {
                return@withContext ResolvedAudio(cachedPath, deleteOnClose = false)
            }
        }

        val songUrl = runCatching { songUrlResolver(mediaId) }.getOrNull() ?: return@withContext null
        if (songUrl.url.isBlank()) return@withContext null
        if (!songUrl.url.startsWith("http://", ignoreCase = true) &&
            !songUrl.url.startsWith("https://", ignoreCase = true)
        ) {
            return@withContext if (PlatformSupport.exists(songUrl.url)) {
                ResolvedAudio(songUrl.url, deleteOnClose = false)
            } else {
                null
            }
        }
        if (songUrl.drm != null) return@withContext null

        val tmpPath = "${tempAudioDir()}/vocal-end-${Random.nextLong().toULong().toString(16)}.tmp"
        val downloadedSize = downloadToTempFile(songUrl, tmpPath)
        if (downloadedSize != null && downloadedSize > 0L) {
            ResolvedAudio(tmpPath, deleteOnClose = true)
        } else {
            deleteTempAudioFile(tmpPath)
            null
        }
    }

    private suspend fun downloadToTempFile(songUrl: SongUrl, destPath: String): Long? = runCatching {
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
}
