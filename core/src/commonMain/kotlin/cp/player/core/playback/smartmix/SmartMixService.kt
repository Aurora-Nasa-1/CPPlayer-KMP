package cp.player.core.playback.smartmix

import cp.player.core.music.CPMediaId
import cp.player.core.music.TrackSummary
import cp.player.core.playback.FadeConfig
import cp.player.core.playback.StreamLocalizer
import cp.player.core.util.PlatformContext
import cp.player.core.util.PlatformDispatchers
import cp.player.core.util.PlatformSupport
import cp.player.core.util.currentTimeMillis
import cp.player.core.util.platformSynchronized
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.concurrent.Volatile

/**
 * 智能混音特征缓存与分析服务：
 * - 维护内存 LRU + 本地 JSON 磁盘缓存（每首歌只解码分析一次）
 * - 自动从本地文件 / 下载文件 / 流缓存提取真实 PCM 特征
 * - 未落盘的在线曲目立即回退到 [SmartMixMetadataEstimator] + 可选 [moodHintProvider]
 */
class SmartMixService(
    private val context: PlatformContext = PlatformContext(),
    private val streamLocalizer: StreamLocalizer? = null,
    private val downloadedFileResolver: (mediaId: String) -> String? = { null },
    private val cachePathOverride: String? = null,
    private val enableDiskCache: Boolean = true,
) {
    companion object {
        private const val CACHE_DIR = "smart-mix"
        private const val CACHE_FILE = "audio-profiles.json"
        private const val CACHE_VERSION = 1
        private const val MAX_MEMORY_ENTRIES = 160
        private const val MAX_DISK_ENTRIES = 320
    }

    @Serializable
    private data class ProfileCacheFile(
        val version: Int = CACHE_VERSION,
        val profiles: List<TrackAudioProfile> = emptyList(),
    )

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val lock = Any()
    private val analyzeMutex = Mutex()
    private val pcmProfiles = LinkedHashMap<String, TrackAudioProfile>()
    private val inFlight = HashSet<String>()
    @Volatile private var diskLoaded = false

    private fun putBoundedLocked(profile: TrackAudioProfile) {
        pcmProfiles.remove(profile.mediaId)
        pcmProfiles[profile.mediaId] = profile
        while (pcmProfiles.size > MAX_MEMORY_ENTRIES) {
            val eldest = pcmProfiles.keys.firstOrNull() ?: break
            pcmProfiles.remove(eldest)
        }
    }

    @Volatile
    var moodHintProvider: (mediaId: String) -> SongMoodHint? = { null }

    private fun cacheDir(): String =
        cachePathOverride ?: "${PlatformSupport.dataDir(context)}/$CACHE_DIR"

    private fun cacheFilePath(): String = "${cacheDir()}/$CACHE_FILE"

    private fun tempDir(): String = "${cacheDir()}/tmp".also {
        runCatching { PlatformSupport.ensureDir(it) }
    }

    private fun loadDiskCacheIfNeeded() {
        if (!enableDiskCache || diskLoaded) return
        platformSynchronized(lock) {
            if (diskLoaded) return
            diskLoaded = true
            val raw = runCatching { PlatformSupport.readTextFile(cacheFilePath()) }.getOrNull() ?: return
            val parsed = runCatching { json.decodeFromString<ProfileCacheFile>(raw) }.getOrNull() ?: return
            if (parsed.version != CACHE_VERSION) return
            parsed.profiles.forEach { profile ->
                if (profile.mediaId.isNotBlank() && profile.source == AnalysisSource.AUDIO_PCM) {
                    putBoundedLocked(profile)
                }
            }
        }
    }

    private fun saveDiskCache() {
        if (!enableDiskCache) return
        val snapshot = platformSynchronized(lock) {
            pcmProfiles.values.take(MAX_DISK_ENTRIES).toList()
        }
        runCatching {
            PlatformSupport.ensureDir(cacheDir())
            PlatformSupport.writeTextFile(cacheFilePath(), json.encodeToString(ProfileCacheFile(profiles = snapshot)))
        }
    }

    /** 读取当前已缓存的真实 PCM 画像（不含启发式估算）。 */
    fun getCachedPcmProfile(mediaId: String): TrackAudioProfile? {
        loadDiskCacheIfNeeded()
        return platformSynchronized(lock) { pcmProfiles[mediaId] }
    }

    /** 直接注入或测试用写入画像。 */
    internal fun putProfileForTest(profile: TrackAudioProfile) {
        platformSynchronized(lock) {
            diskLoaded = true
            putBoundedLocked(profile)
        }
    }

    /** 获取当前可用的最佳画像：优先真实 PCM 缓存，否则即时元数据启发式估算，并融合可选外部情绪提示。 */
    fun resolveProfile(
        mediaId: String,
        summary: TrackSummary?,
        durationMsHint: Long = 0L,
    ): TrackAudioProfile {
        val hint = runCatching { moodHintProvider(mediaId) }.getOrNull()
        val cached = getCachedPcmProfile(mediaId)
        if (cached != null) {
            val effectiveDuration = if (durationMsHint > cached.durationMs && durationMsHint > 0L) {
                durationMsHint
            } else {
                cached.durationMs
            }
            val adjusted = if (effectiveDuration != cached.durationMs) {
                cached.copy(durationMs = effectiveDuration)
            } else {
                cached
            }
            return SmartMixSignalAnalyzer.applyMoodHint(adjusted, hint)
        }
        return SmartMixMetadataEstimator.estimate(
            mediaId = mediaId,
            summary = summary,
            durationMsHint = durationMsHint,
            moodHint = hint,
            updatedAtMs = currentTimeMillis(),
        )
    }

    /** 立即计算当前曲 -> 下一曲的智能混音方案。 */
    fun planTransition(
        currentMediaId: String,
        currentSummary: TrackSummary?,
        currentDurationMs: Long,
        nextMediaId: String,
        nextSummary: TrackSummary?,
        nextDurationMs: Long,
        userConfig: FadeConfig,
    ): SmartMixPlan {
        val currentProfile = resolveProfile(currentMediaId, currentSummary, currentDurationMs)
        val nextProfile = resolveProfile(nextMediaId, nextSummary, nextDurationMs)
        return SmartMixPlanner.plan(
            current = currentProfile,
            next = nextProfile,
            userConfig = userConfig,
        )
    }

    /**
     * 若曲目存在本地音频文件（本地曲库 / 已下载 / 流缓存）且尚未完成 PCM 分析，则在 IO 线程解码提取并落盘缓存。
     * 返回新提取的画像；未提取到或已命中缓存时返回现有或 `null`。
     */
    suspend fun analyzeIfLocal(
        mediaId: String,
        summary: TrackSummary?,
        durationMsHint: Long = 0L,
        cacheKey: String? = null,
    ): TrackAudioProfile? = withContext(PlatformDispatchers.IO) {
        loadDiskCacheIfNeeded()
        getCachedPcmProfile(mediaId)?.let { return@withContext it }

        val localPath = resolveLocalPath(mediaId, cacheKey) ?: return@withContext null
        val shouldStart = platformSynchronized(lock) {
            if (pcmProfiles.containsKey(mediaId) || !inFlight.add(mediaId)) false else true
        }
        if (!shouldStart) return@withContext getCachedPcmProfile(mediaId)

        try {
            analyzeMutex.withLock {
                getCachedPcmProfile(mediaId)?.let { return@withContext it }
                val effectiveDuration = summary?.durationMs?.takeIf { it > 0L } ?: durationMsHint
                val extracted = runCatching {
                    extractSmartMixProfile(
                        context = context,
                        mediaId = mediaId,
                        sourcePath = localPath,
                        durationMsHint = effectiveDuration,
                        tempDir = tempDir(),
                    )
                }.getOrNull() ?: return@withContext null
                platformSynchronized(lock) {
                    putBoundedLocked(extracted)
                }
                saveDiskCache()
                extracted
            }
        } finally {
            platformSynchronized(lock) { inFlight.remove(mediaId) }
        }
    }

    private fun resolveLocalPath(mediaId: String, cacheKey: String?): String? {
        val id = CPMediaId.parseOrNull(mediaId)
        val direct = when {
            id?.providerId == "local" -> id.resourceId
            else -> downloadedFileResolver(mediaId)
        }
        if (!direct.isNullOrBlank() && PlatformSupport.exists(direct)) return direct
        if (!cacheKey.isNullOrBlank()) {
            val cached = streamLocalizer?.cachedPath(cacheKey)
            if (!cached.isNullOrBlank() && PlatformSupport.exists(cached)) return cached
        }
        return null
    }

    fun clearCache() {
        platformSynchronized(lock) {
            pcmProfiles.clear()
            diskLoaded = false
        }
        runCatching { PlatformSupport.deleteRecursively(cacheFilePath()) }
    }
}
