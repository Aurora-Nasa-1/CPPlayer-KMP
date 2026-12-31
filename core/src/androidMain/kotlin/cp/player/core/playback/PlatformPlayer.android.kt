package cp.player.core.playback

import android.media.audiofx.DynamicsProcessing
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.drm.DefaultDrmSessionManager
import androidx.media3.exoplayer.drm.ExoMediaDrm
import androidx.media3.exoplayer.drm.FrameworkMediaDrm
import androidx.media3.exoplayer.drm.MediaDrmCallback
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import cp.player.core.monitor.AppLog
import cp.player.core.music.DrmPlaybackInfo
import cp.player.core.util.PlatformContext
import cp.player.core.util.androidContext
import cp.player.core.util.defaultSettingsStorage
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

private val WIDEVINE_UUID: UUID = UUID.fromString("edef8ba9-79d6-4ace-a3c8-27dcd51d21ed")
private const val MAX_DRM_LICENSE_BYTES = 8 * 1024 * 1024

/** Media3-backed player used by the Android shared PlaybackController. */
/** Shared process player used by PlaybackController and MediaSessionService. */
object SharedMedia3Player {
    /** 音频流磁盘缓存目录（位于 `cacheDir/media`，系统清理缓存时可能被回收）。 */
    const val CACHE_DIR_NAME = "media"

    /** 默认磁盘缓存上限：2 GiB，按 LRU 淘汰。 */
    const val DEFAULT_CACHE_SIZE_BYTES = 2L * 1024L * 1024L * 1024L

    /** 历史常量兼容（原 512 MiB，现为默认 2 GiB）。 */
    const val CACHE_SIZE_BYTES = DEFAULT_CACHE_SIZE_BYTES

    const val KEY_CACHE_CAPACITY = "cache_capacity_bytes"
    const val SETTINGS_NAMESPACE = "cp_player_cache"

    @Volatile
    private var instance: ExoPlayer? = null

    @Volatile
    private var mediaCache: SimpleCache? = null

    @Volatile
    private var cacheIndex: StreamCacheIndex? = null

    @Volatile
    private var evictor: DynamicLruCacheEvictor? = null

    @Volatile
    private var capacityBytes: Long = 0L

    /**
     * 音频流磁盘缓存。
     *
     * 收益：seek 回退到已下载区间不再重新拉流；重播同一 URL 直接命中缓存；
     * 配合 [CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR]，缓存损坏时自动回退网络，
     * 不会因为缓存问题导致播不出来。
     */
    @Synchronized
    fun getCache(context: android.content.Context): SimpleCache {
        val existing = mediaCache
        if (existing != null) return existing

        val savedCapacity = defaultSettingsStorage(SETTINGS_NAMESPACE)
            .getString(KEY_CACHE_CAPACITY)?.toLongOrNull()
            ?.takeIf { it > 0L } ?: DEFAULT_CACHE_SIZE_BYTES
        capacityBytes = savedCapacity

        val ev = DynamicLruCacheEvictor(savedCapacity)
        evictor = ev

        return SimpleCache(
            File(context.cacheDir, CACHE_DIR_NAME),
            ev,
            StandaloneDatabaseProvider(context.applicationContext),
        ).also { mediaCache = it }
    }

    fun getCapacityBytes(context: android.content.Context): Long {
        if (capacityBytes > 0L) return capacityBytes
        val saved = defaultSettingsStorage(SETTINGS_NAMESPACE)
            .getString(KEY_CACHE_CAPACITY)?.toLongOrNull()
            ?.takeIf { it > 0L } ?: DEFAULT_CACHE_SIZE_BYTES
        capacityBytes = saved
        return saved
    }

    @Synchronized
    fun setCapacityBytes(context: android.content.Context, bytes: Long) {
        val effective = if (bytes <= 0L) DEFAULT_CACHE_SIZE_BYTES else bytes
        capacityBytes = effective
        defaultSettingsStorage(SETTINGS_NAMESPACE).putString(KEY_CACHE_CAPACITY, effective.toString())
        val cache = mediaCache
        val ev = evictor
        if (cache != null && ev != null) {
            ev.setMaxBytes(cache, effective)
        }
    }

    @Synchronized
    internal fun getIndex(context: android.content.Context): StreamCacheIndex {
        val existing = cacheIndex
        if (existing != null) return existing
        // ⚠️ 绝不能存放在 context.cacheDir/media 目录：
        // SimpleCache 每次初始化都会把无法识别为分片的文件直接 file.delete()！
        // 存放在 filesDir 避免被 SimpleCache 误杀，也避免系统低存储空间清理缓存时丢失曲目展示信息。
        val target = File(context.filesDir, "stream_cache_index.json")
        val legacy = File(File(context.cacheDir, CACHE_DIR_NAME), "index.json")
        if (!target.exists() && legacy.exists()) {
            runCatching {
                legacy.copyTo(target, overwrite = true)
                legacy.delete()
            }
        }
        return StreamCacheIndex.get(target).also { cacheIndex = it }
    }

    fun recordMetadata(context: android.content.Context, key: String, metadata: PlaybackMetadata?) {
        if (key.isBlank()) return
        val qualityKey = key.substringAfterLast('@', "")
        val level = if (qualityKey.isBlank() || qualityKey == key) null else qualityKey.substringBefore('#')
        val index = getIndex(context)
        val existing = index.metaOf(key)
        val mediaId = metadata?.id?.takeIf { it.isNotBlank() }
            ?: existing?.mediaId
            ?: if (level != null) key.substringBeforeLast('@') else null
        index.put(
            key,
            StreamCacheMetaRecord(
                mediaId = mediaId,
                qualityLevel = level ?: existing?.qualityLevel,
                title = metadata?.title?.takeIf { it.isNotBlank() } ?: existing?.title,
                artist = metadata?.artist?.takeIf { it.isNotBlank() } ?: existing?.artist,
                recordedAtMs = System.currentTimeMillis(),
                namespaceHash = existing?.namespaceHash,
            )
        )
    }

    internal val audioEffectProcessor = Media3AudioEffectProcessor()
    internal val resamplerProcessor = Media3ResamplerAudioProcessor()

    @Volatile
    private var activeExtensionRendererMode: Int = resolveExtensionRendererMode(FlickEngineToggles.effectiveFfmpegMode)

    private fun resolveExtensionRendererMode(effectiveFfmpegMode: Int): Int = when (effectiveFfmpegMode) {
        FlickEngineSettings.FFMPEG_RUNTIME_OFF -> DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF
        FlickEngineSettings.FFMPEG_RUNTIME_PREFER -> DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER
        else -> DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON
    }

    init {
        FlickEngineToggles.registerFfmpegApplier { mode, _ ->
            val desired = resolveExtensionRendererMode(mode)
            if (desired != activeExtensionRendererMode) {
                activeExtensionRendererMode = desired
                Log.i("SharedMedia3Player", "FFmpeg extension renderer mode updated to $desired (applies on next player build/reload)")
            }
        }
        FlickEngineToggles.registerResamplerApplier { targetRate, algorithm ->
            resamplerProcessor.setConfig(targetRate, algorithm)
        }
    }

    @Synchronized
    fun get(context: android.content.Context): ExoPlayer = instance ?: run {
        val extMode = resolveExtensionRendererMode(FlickEngineToggles.effectiveFfmpegMode)
        activeExtensionRendererMode = extMode
        resamplerProcessor.setConfig(
            FlickEngineToggles.resamplerTargetRate,
            FlickEngineToggles.resamplerAlgorithm,
        )
        ExoPlayer.Builder(
            context,
            // 解码器回退：首选解码器不支持该编码时自动换一个，显著提升格式兼容性。
            // 扩展解码器（FFmpeg）：按用户设置的 OFF / FALLBACK / PREFER 控制启停与优先级。
            // 挂载软件 DSP 处理器（PEQ / 前级 / 音色 / 空间环绕 / 动态处理等）与通用高质量多算法重采样处理器。
            object : DefaultRenderersFactory(context) {
                override fun buildAudioSink(
                    context: android.content.Context,
                    enableFloatOutput: Boolean,
                    enableAudioTrackPlaybackParams: Boolean,
                ): AudioSink = DefaultAudioSink.Builder(context)
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .setAudioProcessors(arrayOf(audioEffectProcessor, resamplerProcessor))
                    .build()
            }
                .setEnableDecoderFallback(true)
                .setExtensionRendererMode(extMode),
        )
            .setMediaSourceFactory(DefaultMediaSourceFactory(DefaultHttpDataSource.Factory()))
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                false, // 由 AndroidAudioFocusController 统一按用户策略管理音频焦点
            )
            .setHandleAudioBecomingNoisy(true)
            // 熄屏后仍持有部分唤醒锁（需 manifest 声明 WAKE_LOCK 权限）：
            // 不设这个，锁屏几分钟后 WiFi 休眠断流，在线播放卡住且不切下一首。
            // NETWORK 模式同时覆盖解码时钟源与网络拉流；纯本地文件无副作用。
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
            .also { instance = it }
    }

    /** 释放播放器与缓存。由 [Media3PlatformPlayer.release] 调用，避免留下已释放的单例。 */
    @Synchronized
    fun release(expected: ExoPlayer? = null) {
        val current = instance
        if (expected != null && current !== expected) return
        current?.release()
        instance = null
        runCatching { mediaCache?.release() }
        mediaCache = null
    }
}

internal class Media3PlatformPlayer(
    context: android.content.Context,
    storage: cp.player.core.util.SettingsStorage = defaultSettingsStorage(),
) : PlatformPlayer {
    private val player = SharedMedia3Player.get(context)

    /** 供缓存目录等使用；持有 application context 不泄漏 Activity。 */
    private val appContext = context.applicationContext

    override val supportsDrm: Boolean = true

    override val supportsGaplessQueue: Boolean get() = true

    private val _nativeTrackTransitions = MutableStateFlow<NativeTrackTransition?>(null)
    override val nativeTrackTransitions: StateFlow<NativeTrackTransition?> =
        _nativeTrackTransitions.asStateFlow()

    private var nativeTransitionSequence = 0L

    @Volatile
    private var currentMediaId: String? = null

    private val queuedMediaIds = mutableMapOf<String, String>()

    /** 当前装载的 DRM 描述；license 回调只读取它，不缓存 challenge / license。 */
    @Volatile
    private var activeDrm: DrmPlaybackInfo? = null

    @Volatile
    private var drmSessionManager: DefaultDrmSessionManager? = null

    /** DRM 清单归一化代理；Media3 不认 Apple 的 `METHOD=ISO-23001-7`。 */
    private var drmPlaylistProxy: DrmPlaylistProxy? = null

    private val drmCallback = object : MediaDrmCallback {
        override fun executeProvisionRequest(
            uuid: UUID,
            request: ExoMediaDrm.ProvisionRequest,
        ): MediaDrmCallback.Response =
            throw UnsupportedOperationException("The host does not provide DRM provisioning")

        override fun executeKeyRequest(
            uuid: UUID,
            request: ExoMediaDrm.KeyRequest,
        ): MediaDrmCallback.Response {
            // A release request carries no challenge and needs no provider call.
            if (request.requestType == ExoMediaDrm.KeyRequest.REQUEST_TYPE_RELEASE) {
                return MediaDrmCallback.Response(ByteArray(0))
            }
            val drm = activeDrm ?: throw IllegalStateException("No active DRM descriptor")
            val license = drm.exchangeLicense?.let { exchange ->
                runBlocking { exchange(request.data) }
            } ?: directLicense(drm, request.data)
            return MediaDrmCallback.Response(license)
        }
    }

    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())

    @Volatile
    private var isReleased = false

    private val focusController = AndroidAudioFocusController(
        context = context,
        storage = storage,
        mainHandler = mainHandler,
        isActivelyPlaying = {
            if (isReleased) return@AndroidAudioFocusController false
            var active = false
            runOnMainThread {
                val playWhenReady = runCatching { player.playWhenReady }.getOrDefault(false)
                val playbackState = runCatching { player.playbackState }.getOrDefault(Player.STATE_IDLE)
                active = playWhenReady &&
                    playbackState != Player.STATE_IDLE &&
                    playbackState != Player.STATE_ENDED
            }
            active
        },
        onPauseByFocus = { _ ->
            postToMainThread {
                if (!isReleased) {
                    player.pause()
                }
            }
        },
        onResumeByFocus = {
            if (!isReleased) {
                play()
            }
        },
        onDuckGainChanged = { gain ->
            postToMainThread {
                if (!isReleased) {
                    player.volume = (lastRequestedVolume * gain).coerceIn(0f, 1f)
                }
            }
        },
    )

    /** 仅用于无需同步等待返回值的播放器操作，避免持锁线程向主线程阻塞等待造成 AB-BA 死锁。 */
    private fun postToMainThread(block: () -> Unit) {
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }

    private fun runOnMainThread(block: () -> Unit) {
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
            block()
        } else {
            val latch = java.util.concurrent.CountDownLatch(1)
            mainHandler.post {
                try {
                    block()
                } finally {
                    latch.countDown()
                }
            }
            latch.await()
        }
    }

    private val _state = MutableStateFlow<PlatformPlaybackState>(PlatformPlaybackState.Idle)
    override val state: StateFlow<PlatformPlaybackState> = _state.asStateFlow()
    private val _position = MutableStateFlow(0L)
    override val positionMs: StateFlow<Long> = _position.asStateFlow()
    private val _duration = MutableStateFlow(0L)
    override val durationMs: StateFlow<Long> = _duration.asStateFlow()
    private val _format = MutableStateFlow<AudioFormatInfo?>(null)
    override val formatInfo: StateFlow<AudioFormatInfo?> = _format.asStateFlow()

    private val scope = CoroutineScope(Dispatchers.Main)
    private var pollJob: Job? = null

    /**
     * 音效链（PEQ / 声道平衡 / 响度均衡）。
     *
     * ### 为什么在这里持有一条链，而不是每次 `applyAudioEffect` 现建
     * `DynamicsProcessing` 挂在**音频会话**上，重建一次就是一次系统资源申请
     * （且有咔哒声）。设置页拖动滑杆是连着来的，每调一次建一次链条不可用。
     * 所以持有实例、只改参数（见 [DynamicsProcessingChain]）。
     *
     * ### 为什么惰性创建（null 直到首次应用）
     * 首次读取 `player.audioSessionId` 会促使 ExoPlayer **申请**音频会话，
     * 也就提前占用了音频输出资源。一个从不碰音效的用户不该付出这个代价，
     * 所以拖到第一次真正应用音效时才建。
     *
     * 用 nullable 字段而不是 `by lazy`：`release()` 需要判断「建过没有」来决定
     * 是否释放 —— 而读 `lazy` 的 `isInitialized()` 之外碰一下就会反向触发创建。
     * 显式 nullable 让这件事一目了然。
     */
    @Volatile
    private var audioEffectChain: AudioEffectChain? = null

    /** 取出（必要时创建）音效链。API < 28 恒返回 [NoopAudioEffectChain]。 */
    private fun obtainAudioEffectChain(): AudioEffectChain {
        audioEffectChain?.let { return it }
        val chain = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            DynamicsProcessingChain(runCatching { player.audioSessionId }.getOrDefault(0))
        } else {
            NoopAudioEffectChain
        }
        audioEffectChain = chain
        return chain
    }

    /** 最近一次应用到链上的配置；会话变化时用来重放。 */
    @Volatile
    private var pendingAudioEffect: AudioEffectConfig? = null

    /**
     * 音频会话当前的值，用于发现会话重建。
     *
     * 0 是「尚未建立」的哨兵值，**不能**当作合法会话去建效果链，
     * 但也不能因此就一直不去看 —— 所以轮询里只在值**变为非 0 且与上次不同**时重建。
     */
    @Volatile
    private var observedSessionId: Int = 0

    /**
     * 待定 seek 的状态机：**安卓与桌面共用 [PendingSeekTracker]**，不再各写一份同构逻辑。
     *
     * ⚠️ `enginePositionMs` 必须读**引擎真实位置**。传 `_position.value` 是错的——
     * 那是乐观值，会让「引擎一步没动就补发」的判定永久失效（详见该类 KDoc）。
     */
    private val pendingSeek = PendingSeekTracker(
        enginePositionMs = {
            var pos = 0L
            runOnMainThread {
                pos = runCatching { player.currentPosition }.getOrDefault(0L).coerceAtLeast(0L)
            }
            pos
        },
        dispatchSeek = ::applySeekToEngine,
    )

    /** seek 失败事件：见 [SeekFailure]。轮询线程 `tryEmit`，缓冲满时丢弃（不阻塞轮询）。 */
    private val _seekFailures = MutableSharedFlow<SeekFailure>(extraBufferCapacity = 4)
    override val seekFailures: SharedFlow<SeekFailure> = _seekFailures.asSharedFlow()

    /**
     * ExoPlayer **不会**主动推送播放位置（只在状态变化时回调），
     * 因此必须自行轮询 `currentPosition`，否则 [positionMs] 会一直冻结，
     * 进度条、歌词高亮、媒体通知位置全部不动。
     */
    private val listener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            val hasError = runCatching { player.playerError != null }.getOrDefault(false)
            _state.value = when (playbackState) {
                Player.STATE_BUFFERING -> PlatformPlaybackState.Buffering
                Player.STATE_READY -> {
                    updateFormatInfo()
                    if (player.isPlaying) PlatformPlaybackState.Playing else PlatformPlaybackState.Paused
                }
                Player.STATE_ENDED -> PlatformPlaybackState.Ended
                else -> {
                    // ExoPlayer 报错时会先回调 onPlayerError，再回调 onPlaybackStateChanged(STATE_IDLE)；
                    // 若无条件覆写为 Idle，错误态会被吞掉，导致自动重试/过期 URL 刷新永不触发。
                    if (hasError && _state.value is PlatformPlaybackState.Error) {
                        _state.value
                    } else {
                        PlatformPlaybackState.Idle
                    }
                }
            }
            publishPosition()
        }

        override fun onTracksChanged(tracks: androidx.media3.common.Tracks) {
            updateFormatInfo()
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) return
            val nextMediaId = mediaItem?.mediaId ?: return
            val tracked = queuedMediaIds.containsValue(nextMediaId)
            AppLog.i(
                AppLog.Category.PLAYBACK,
                "Media3PlatformPlayer",
                "onMediaItemTransition(AUTO): next=$nextMediaId, tracked=$tracked, playWhenReady=${runCatching { player.playWhenReady }.getOrNull()}",
            )
            if (!tracked) return

            val previousMediaId = currentMediaId
            currentMediaId = nextMediaId
            queuedMediaIds.entries.removeIf { it.value != nextMediaId }
            _nativeTrackTransitions.value = NativeTrackTransition(
                nextMediaId,
                previousMediaId,
                ++nativeTransitionSequence,
            )
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            val reasonLabel = when (reason) {
                Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST -> "USER_REQUEST"
                Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS -> "AUDIO_FOCUS_LOSS"
                Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY -> "AUDIO_BECOMING_NOISY"
                Player.PLAY_WHEN_READY_CHANGE_REASON_REMOTE -> "REMOTE"
                Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM -> "END_OF_MEDIA_ITEM"
                Player.PLAY_WHEN_READY_CHANGE_REASON_SUPPRESSED_TOO_LONG -> "SUPPRESSED_TOO_LONG"
                else -> "REASON_$reason"
            }
            AppLog.i(
                AppLog.Category.PLAYBACK,
                "Media3PlatformPlayer",
                "onPlayWhenReadyChanged($playWhenReady, $reasonLabel)",
                "playbackState=${runCatching { player.playbackState }.getOrNull()}, isPlaying=${runCatching { player.isPlaying }.getOrNull()}",
            )
            // ExoPlayer 开启了 setHandleAudioBecomingNoisy(true)，蓝牙/耳机断开时会在内部直接暂停，
            // 绕过 Media3PlatformPlayer.pause()；必须同步清理焦点状态机并归还系统焦点，
            // 否则 hasAudioFocus 仍残留为 true，重连恢复时将不再向系统重新申请焦点。
            if (!playWhenReady && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY) {
                focusController.onUserPauseOrStop()
                AppLog.i(
                    AppLog.Category.AUDIO,
                    "Media3PlatformPlayer",
                    "Synced focus state after AUDIO_BECOMING_NOISY pause",
                )
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            // ⚠️ ExoPlayer 播完或切歌出错时，同一事件批内会先回调 onPlaybackStateChanged /
            // onPlayerError，紧接着回调 onIsPlayingChanged(false)。这里若无条件覆写，
            // Ended / Error / Idle 会在主线程上被 Paused 同步吞掉 —— 消费端（同样挂在主线程）
            // 只能看到 Paused ⇒ onTrackEnded() 与自动重试/过期链接刷新全部失效，
            // 表现为「切到下一首直接暂停，且必须手动回 App 点播放」。
            val playbackState = runCatching { player.playbackState }
                .getOrDefault(Player.STATE_IDLE)
            val hasError = runCatching { player.playerError != null }.getOrDefault(false)
            val playWhenReady = runCatching { player.playWhenReady }.getOrDefault(false)
            if (playbackState == Player.STATE_ENDED) {
                publishPosition()
                return
            }
            if (!isPlaying && (playbackState == Player.STATE_IDLE || hasError)) {
                publishPosition()
                return
            }
            if (!isPlaying && playbackState == Player.STATE_BUFFERING && playWhenReady) {
                publishPosition()
                return
            }
            _state.value = if (isPlaying) PlatformPlaybackState.Playing else PlatformPlaybackState.Paused
            publishPosition()
        }

        override fun onPlayerError(error: PlaybackException) {
            val httpStatus = generateSequence(error as Throwable?) { it.cause }
                .filterIsInstance<HttpDataSource.InvalidResponseCodeException>()
                .firstOrNull()?.responseCode
            val statusSuffix = httpStatus?.let { " HTTP status $it" }.orEmpty()
            _state.value = PlatformPlaybackState.Error(
                "${error.errorCodeName}: ${error.message ?: "Media playback error"}$statusSuffix",
            )
        }

        override fun onAudioSessionIdChanged(audioSessionId: Int) {
            if (audioSessionId != 0 && audioSessionId != observedSessionId) {
                observedSessionId = audioSessionId
                val chain = obtainAudioEffectChain()
                chain.onAudioSessionChanged(audioSessionId)
                pendingAudioEffect?.let(chain::apply)
            }
        }
    }

    init {
        postToMainThread {
            if (!isReleased) {
                player.addListener(listener)
            }
        }
        startPolling()
    }

    private fun startPolling() {
        pollJob?.cancel()
        pollJob = scope.launch {
            while (isActive) {
                publishPosition()
                delay(POSITION_POLL_MS)
            }
        }
    }

    private fun updateFormatInfo() {
        val format = player.audioFormat ?: return
        val mime = format.sampleMimeType
        val codec = when {
            mime?.contains("flac", ignoreCase = true) == true -> "FLAC"
            mime?.contains("mp4a", ignoreCase = true) == true -> "AAC"
            mime?.contains("mpeg", ignoreCase = true) == true -> "MP3"
            mime?.contains("vorbis", ignoreCase = true) == true -> "Vorbis"
            mime?.contains("opus", ignoreCase = true) == true -> "Opus"
            else -> mime?.substringAfterLast('/')?.uppercase()
        }
        val bitDepth = when (format.pcmEncoding) {
            androidx.media3.common.C.ENCODING_PCM_24BIT -> 24
            androidx.media3.common.C.ENCODING_PCM_32BIT -> 32
            androidx.media3.common.C.ENCODING_PCM_16BIT -> 16
            else -> if (codec == "FLAC") 16 else null
        }
        _format.value = AudioFormatInfo(
            codecName = codec,
            sampleRate = format.sampleRate.takeIf { it > 0 },
            bitDepth = bitDepth,
            channels = format.channelCount.takeIf { it > 0 },
            bitrate = format.bitrate.takeIf { it > 0 },
            mimeType = mime,
        )
    }

    override suspend fun load(url: String, startPositionMs: Long, headers: Map<String, String>, metadata: PlaybackMetadata?) = kotlinx.coroutines.withContext(Dispatchers.Main) {
        // 换曲：清掉上一首遗留的待定 seek，避免污染新曲目的位置。
        pendingSeek.cancel()
        currentMediaId = metadata?.id
        queuedMediaIds.clear()
        _format.value = null
        val uri = Uri.parse(url)
        val scheme = uri.scheme?.lowercase()
        val isRemote = scheme == "http" || scheme == "https"

        // 上游按 scheme 分派：http/https 走带 Cookie 的 HTTP 源，本地
        // （SAF 的 `content://`、`file://`、裸绝对路径）由 DefaultDataSource 分派到
        // ContentDataSource / FileDataSource —— 旧项目 BackendDataSource 就是这么做的。
        // 移植版一律用 DefaultHttpDataSource，导致本地文件压根打不开。
        val upstream: DataSource.Factory = DefaultDataSource.Factory(
            appContext,
            DefaultHttpDataSource.Factory()
                .setDefaultRequestProperties(headers)
                .setConnectTimeoutMs(HTTP_CONNECT_TIMEOUT_MS)
                .setReadTimeoutMs(HTTP_READ_TIMEOUT_MS)
                // CDN 常见 http→https 跳转，允许跨协议重定向，减少加载失败。
                .setAllowCrossProtocolRedirects(true),
        )

        // 磁盘流缓存只对远程有意义：本地文件本来就在磁盘上，再缓存一份纯属双倍占用，
        // 而且缓存是以 URL 为键的，包一层只会多一个出错的环节。
        val dataSource: DataSource.Factory = if (isRemote) {
            CacheDataSource.Factory()
                .setCache(SharedMedia3Player.getCache(appContext))
                .setUpstreamDataSourceFactory(upstream)
                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        } else {
            upstream
        }
        val mediaMetadata = metadata?.let {
            MediaMetadata.Builder()
                .setTitle(it.title)
                .setArtist(it.artist)
                .setAlbumTitle(it.album)
                .setArtworkUri(it.coverUrl?.let(Uri::parse))
                .build()
        }
        val mediaItem = MediaItem.Builder()
            .setUri(uri)
            .setMediaId(metadata?.id?.takeIf { it.isNotBlank() } ?: url)
            // 稳定的缓存键（mediaId@音质），避免 CDN 每次刷新鉴权 token 都新建一份磁盘缓存，
            // 也让 seek 回退到已下载区间时能真正命中缓存而不是重新拉流。本地文件不走缓存，无需设键。
            .apply {
                if (isRemote) metadata?.cacheKey?.takeIf { it.isNotBlank() }?.let(::setCustomCacheKey)
            }
            .setMediaMetadata(mediaMetadata ?: MediaMetadata.Builder().build())
            .build()
        if (isRemote) {
            val key = metadata?.cacheKey?.takeIf { it.isNotBlank() } ?: url
            SharedMedia3Player.recordMetadata(appContext, key, metadata)
        }
        val mediaSource = DefaultMediaSourceFactory(dataSource)
            .setLoadErrorHandlingPolicy(DefaultLoadErrorHandlingPolicy(MEDIA3_MAX_LOAD_RETRIES))
            .createMediaSource(mediaItem)

        runOnMainThread {
            if (!focusController.requestAudioFocus()) {
                player.pause()
                _state.value = PlatformPlaybackState.Error("音频焦点被其他应用占用，无法开始播放")
                return@runOnMainThread
            }
            if (startPositionMs > 0) {
                // 起始位置随 setMediaSource 原子传入，避免先拉第 0 字节再跳转造成的双重等待。
                player.setMediaSource(mediaSource, startPositionMs)
            } else {
                player.setMediaSource(mediaSource)
            }
            player.prepare()
            if (startPositionMs > 0) {
                // 起始位置同样纳入乐观值：prepare 尚未完成时引擎位置还是 0，
                // 不接管的话进度条会先显示 0 再跳到目标。
                // ⚠️ 发起方是 [SeekOrigin.START_POSITION]：恢复上次进度落不了地时不能弹提示。
                pendingSeek.request(startPositionMs, engineReady = false, origin = SeekOrigin.START_POSITION)
                _position.value = startPositionMs
            } else {
                // 从头播放不需要乐观值（目标就是引擎当前位置），直接定位即可。
                // 走 tracker 反而会挂一个「目标 0」的待定 seek，把位置冻在 0 直到宽限期结束。
                applySeekToEngine(0L)
            }
            player.volume = (lastRequestedVolume * focusController.currentDuckGain).coerceIn(0f, 1f)
            player.setPlaybackParameters(androidx.media3.common.PlaybackParameters(lastPlaybackSpeed, lastPlaybackPitch))
            player.play()
        }
    }

    override suspend fun loadDrm(
        url: String,
        drm: DrmPlaybackInfo,
        startPositionMs: Long,
        headers: Map<String, String>,
        metadata: PlaybackMetadata?,
    ) = kotlinx.coroutines.withContext(Dispatchers.Main) {
        val uuid = when (drm.keySystem.trim().lowercase()) {
            "widevine", "com.widevine.alpha", "urn:uuid:edef8ba9-79d6-4ace-a3c8-27dcd51d21ed" -> WIDEVINE_UUID
            else -> throw UnsupportedOperationException("Unsupported DRM key system: ${drm.keySystem}")
        }
        activeDrm = drm
        pendingSeek.cancel()
        currentMediaId = metadata?.id
        queuedMediaIds.clear()
        _format.value = null

        // DRM streams bypass the disk cache: ciphertext must not be persisted,
        // and SimpleCache cannot serve encrypted segments anyway.
        val upstream: DataSource.Factory = DefaultDataSource.Factory(
            appContext,
            DefaultHttpDataSource.Factory()
                .setDefaultRequestProperties(headers)
                .setConnectTimeoutMs(15_000)
                .setReadTimeoutMs(30_000)
                .setAllowCrossProtocolRedirects(true),
        )
        val manager = obtainDrmSessionManager(uuid)
        val proxy = obtainDrmPlaylistProxy()
        val proxiedUrl = try {
            proxy.playlistUrl(url)
        } catch (error: Exception) {
            throw IllegalStateException(
                "DRM 清单代理不可用：${proxy.lastError ?: error.message}",
                error,
            )
        }
        val mediaMetadata = metadata?.let {
            MediaMetadata.Builder()
                .setTitle(it.title)
                .setArtist(it.artist)
                .setAlbumTitle(it.album)
                .setArtworkUri(it.coverUrl?.let(Uri::parse))
                .build()
        }
        val mediaItem = MediaItem.Builder()
            .setUri(Uri.parse(proxiedUrl))
            .setMimeType(MimeTypes.APPLICATION_M3U8)
            .setMediaId(metadata?.id?.takeIf { it.isNotBlank() } ?: url)
            .setMediaMetadata(mediaMetadata ?: MediaMetadata.Builder().build())
            .setDrmConfiguration(
                MediaItem.DrmConfiguration.Builder(uuid)
                    .setMultiSession(false)
                    .build(),
            )
            .build()
        val mediaSource = DefaultMediaSourceFactory(upstream)
            .setDrmSessionManagerProvider { manager }
            .createMediaSource(mediaItem)

        runOnMainThread {
            if (!focusController.requestAudioFocus()) {
                player.pause()
                _state.value = PlatformPlaybackState.Error("音频焦点被其他应用占用，无法开始播放")
                return@runOnMainThread
            }
            player.setMediaSource(mediaSource)
            player.prepare()
            if (startPositionMs > 0) {
                pendingSeek.request(startPositionMs, engineReady = false, origin = SeekOrigin.START_POSITION)
                _position.value = startPositionMs
            } else {
                applySeekToEngine(0L)
            }
            player.volume = (lastRequestedVolume * focusController.currentDuckGain).coerceIn(0f, 1f)
            player.play()
        }
    }

    private fun obtainDrmSessionManager(uuid: UUID): DefaultDrmSessionManager {
        drmSessionManager?.let { return it }
        return DefaultDrmSessionManager.Builder()
            .setUuidAndExoMediaDrmProvider(uuid, FrameworkMediaDrm.DEFAULT_PROVIDER)
            .setMultiSession(false)
            .build(drmCallback)
            .also {
                it.prepare()
                drmSessionManager = it
            }
    }

    private suspend fun obtainDrmPlaylistProxy(): DrmPlaylistProxy {
        drmPlaylistProxy?.let { return it }
        val proxy = DrmPlaylistProxy()
        proxy.start()
        drmPlaylistProxy = proxy
        return proxy
    }

    override suspend fun queueNext(
        mediaId: String,
        source: String,
        headers: Map<String, String>,
    ): Boolean = queueNext(mediaId, source, headers, cacheKey = null, metadata = null)

    override suspend fun queueNext(
        mediaId: String,
        source: String,
        headers: Map<String, String>,
        cacheKey: String?,
        metadata: PlaybackMetadata?,
    ): Boolean = withContext(Dispatchers.Main) {
        try {
            if (isReleased ||
                currentMediaId == null ||
                player.mediaItemCount == 0 ||
                player.playbackState == Player.STATE_IDLE ||
                player.playbackState == Player.STATE_ENDED ||
                player.playerError != null ||
                player.currentMediaItem?.mediaId == mediaId
            ) {
                return@withContext false
            }
            val isRemote = source.startsWith("http://", ignoreCase = true) ||
                source.startsWith("https://", ignoreCase = true)

            val httpFactory = DefaultHttpDataSource.Factory()
                .setDefaultRequestProperties(headers)
                .setConnectTimeoutMs(HTTP_CONNECT_TIMEOUT_MS)
                .setReadTimeoutMs(HTTP_READ_TIMEOUT_MS)
                .setAllowCrossProtocolRedirects(true)

            val upstream: DataSource.Factory = DefaultDataSource.Factory(appContext, httpFactory)
            val dataSource: DataSource.Factory = if (isRemote) {
                CacheDataSource.Factory()
                    .setCache(SharedMedia3Player.getCache(appContext))
                    .setUpstreamDataSourceFactory(upstream)
                    .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
            } else {
                upstream
            }

            val effectiveCacheKey = cacheKey?.takeIf { it.isNotBlank() }
            val mediaMetadata = metadata?.let {
                MediaMetadata.Builder()
                    .setTitle(it.title)
                    .setArtist(it.artist)
                    .setAlbumTitle(it.album)
                    .setArtworkUri(it.coverUrl?.let(Uri::parse))
                    .build()
            }
            val mediaItem = MediaItem.Builder()
                .setUri(Uri.parse(source))
                .setMediaId(mediaId)
                .apply {
                    // 与 [load] 保持同一套稳定缓存键：预取落盘的下一首在自动切换后
                    // 仍归属同一首歌，不会以一次性鉴权 URL 为键变成「未知曲目」。
                    if (isRemote) effectiveCacheKey?.let(::setCustomCacheKey)
                }
                .setMediaMetadata(mediaMetadata ?: MediaMetadata.Builder().build())
                .build()
            if (isRemote && effectiveCacheKey != null) {
                SharedMedia3Player.recordMetadata(appContext, effectiveCacheKey, metadata)
            }
            val mediaSource = DefaultMediaSourceFactory(dataSource)
                .setLoadErrorHandlingPolicy(DefaultLoadErrorHandlingPolicy(MEDIA3_MAX_LOAD_RETRIES))
                .createMediaSource(mediaItem)

            var currentIndex = player.currentMediaItemIndex.coerceAtLeast(0)
            while (currentIndex > 0) {
                player.removeMediaItem(0)
                currentIndex--
            }
            while (player.mediaItemCount > 1) {
                player.removeMediaItem(1)
            }

            player.addMediaSource(mediaSource)

            queuedMediaIds.entries.removeIf { it.value != currentMediaId }
            queuedMediaIds[source] = mediaId
            true
        } catch (error: Throwable) {
            Log.w("Media3PlatformPlayer", "Unable to queue next media item", error)
            false
        }
    }

    override fun play() {
        postToMainThread {
            if (isReleased) return@postToMainThread
            if (!focusController.requestAudioFocus()) {
                player.pause()
                _state.value = PlatformPlaybackState.Error("音频焦点被其他应用占用，无法开始播放")
                return@postToMainThread
            }
            player.volume = (lastRequestedVolume * focusController.currentDuckGain).coerceIn(0f, 1f)
            player.play()
        }
    }

    override fun pause() {
        focusController.onUserPauseOrStop()
        postToMainThread {
            if (isReleased) return@postToMainThread
            player.volume = lastRequestedVolume
            player.pause()
        }
    }

    override fun seekTo(positionMs: Long) {
        val target = positionMs.coerceAtLeast(0L)
        // 乐观更新：立即把目标位置推给 UI，随后由轮询确认引擎是否已追上。
        // 基线捕获、补发、落定全部交给 [PendingSeekTracker]，本类不再内联这套逻辑。
        // engineReady 必须是**引擎真值**：media item 没设入时下发是空操作，需要轮询补发。
        var engineReady = false
        runOnMainThread {
            engineReady = runCatching { player.mediaItemCount }.getOrDefault(0) > 0
        }
        pendingSeek.request(target, engineReady = engineReady)
        _position.value = target
    }

    /**
     * 把一次 seek 交给 ExoPlayer，**不让异常冒到 UI 线程**。
     *
     * 两种「静默失效」都要挡住：
     * 1. 还没设入 media item（load 在途 / 刚 stop）——此时 `seekTo` 是空操作，
     *    乐观值会一直挂着直到超时再回弹。直接返回，交由轮询在装载完成后补发；
     * 2. 播放器已释放 —— 读位置/seek 会抛 `IllegalStateException`。
     */
    private fun applySeekToEngine(target: Long): Boolean {
        var success = false
        runOnMainThread {
            val mediaItemCount = runCatching { player.mediaItemCount }.getOrDefault(0)
            if (mediaItemCount > 0) {
                success = runCatching { player.seekTo(target) }.isSuccess
            }
        }
        return success
    }

    override fun stop() {
        // 停止后引擎位置无意义，残留的待定 seek 只会让进度条停在旧目标上。
        pendingSeek.cancel()
        queuedMediaIds.clear()
        currentMediaId = null
        focusController.onUserPauseOrStop()
        postToMainThread {
            if (isReleased) return@postToMainThread
            player.volume = lastRequestedVolume
            player.stop()
        }
        _state.value = PlatformPlaybackState.Idle
    }

    override fun release() {
        isReleased = true
        queuedMediaIds.clear()
        currentMediaId = null
        pollJob?.cancel()
        pollJob = null
        pendingSeek.cancel()
        focusController.release()
        // 效果链要显式释放：不释放会在系统里留一个持有音频会话的 effect，
        // 后续重建播放器时可能出现「会话被占用」的怪问题。
        // 用 nullable 字段判断「建过没有」，避免反向触发创建（见字段的 KDoc）。
        runCatching { audioEffectChain?.release() }
        audioEffectChain = null
        pendingAudioEffect = null
        observedSessionId = 0
        val targetPlayer = player
        postToMainThread {
            runCatching { targetPlayer.removeListener(listener) }
            // 走单例的统一释放：既释放 ExoPlayer 也清掉缓存句柄，
            // 避免 SharedMedia3Player.instance 指向一个已释放的播放器。
            SharedMedia3Player.release(targetPlayer)
        }
        activeDrm = null
        runCatching { drmSessionManager?.release() }
        drmSessionManager = null
        runCatching { drmPlaylistProxy?.stop() }
        drmPlaylistProxy = null
    }

    override fun setVolume(volume: Float) {
        val v = volume.coerceIn(0f, 1f)
        lastRequestedVolume = v
        SharedMedia3Player.audioEffectProcessor.setListeningVolume(v)
        postToMainThread {
            if (!isReleased) {
                player.volume = (v * focusController.currentDuckGain).coerceIn(0f, 1f)
            }
        }
    }

    override fun setFadeGain(gain: Float) {
        val safe = if (gain.isFinite()) gain.coerceIn(0f, 1f) else 1f
        SharedMedia3Player.audioEffectProcessor.setListeningVolume(lastRequestedVolume, safe)
    }

    override fun reloadAudioFocusPolicy() {
        focusController.reloadConfig()
    }

    @Volatile
    private var lastRequestedVolume: Float = 1f

    override fun getVolume(): Float = lastRequestedVolume

    override fun setPreferredOutputDevice(deviceId: String) {
        val trimmed = deviceId.trim()
        postToMainThread {
            if (isReleased) return@postToMainThread
            val targetInfo = if (trimmed.isEmpty()) {
                null
            } else {
                AndroidAudioOutputMonitor.getOrCreate(appContext).findAudioDeviceInfo(trimmed)
            }
            runCatching {
                player.setPreferredAudioDevice(targetInfo)
            }.onFailure {
                Log.w("Media3PlatformPlayer", "setPreferredAudioDevice failed for '$trimmed': ${it.message}")
            }
        }
    }

    // ============ 倍速与变调 ============

    @Volatile
    private var lastPlaybackSpeed: Float = 1f

    @Volatile
    private var lastPlaybackPitch: Float = 1f

    override val supportsPlaybackSpeed: Boolean = true
    override val supportsPlaybackPitch: Boolean = true
    override val playbackSpeed: Float get() = lastPlaybackSpeed
    override val playbackPitch: Float get() = lastPlaybackPitch

    override fun setPlaybackSpeed(speed: Float) {
        val clamped = speed.takeIf { it.isFinite() }
            ?.coerceIn(PlaybackTempoPitchConfig.MIN_SPEED, PlaybackTempoPitchConfig.MAX_SPEED)
            ?: 1f
        lastPlaybackSpeed = clamped
        applyPlaybackParameters()
    }

    override fun setPlaybackPitch(pitch: Float) {
        val clamped = pitch.takeIf { it.isFinite() }
            ?.coerceIn(PlaybackTempoPitchConfig.MIN_PITCH, PlaybackTempoPitchConfig.MAX_PITCH)
            ?: 1f
        lastPlaybackPitch = clamped
        applyPlaybackParameters()
    }

    private fun applyPlaybackParameters() {
        val speed = lastPlaybackSpeed
        val pitch = lastPlaybackPitch
        postToMainThread {
            if (!isReleased) {
                player.setPlaybackParameters(androidx.media3.common.PlaybackParameters(speed, pitch))
            }
        }
    }

    // ============ 音效 ============

    /**
     * 能力由链实现声明。
     *
     * ⚠️ 这里**不能**简单返回 `AudioEffectCapabilities.ANDROID_DYNAMICS`：
     * API < 28 时链是 [NoopAudioEffectChain]，能力位必须是全 false，
     * 否则设置页会在老设备上显示一组永远无效的控件。
     * 走 `audioEffectChain.capabilities` 就自动对上了 —— 但它会触发 `lazy`
     * （进而读 `audioSessionId`、提前申请音频会话）。所以**先判版本**，
     * 老系统直接短路，不碰链。
     */
    override val audioEffectCapabilities: AudioEffectCapabilities =
        AudioEffectCapabilities.ANDROID_MEDIA3_DSP

    override fun applyAudioEffect(config: AudioEffectConfig) {
        pendingAudioEffect = config
        SharedMedia3Player.audioEffectProcessor.setConfig(config)
    }

    private fun publishPosition() {
        if (isReleased) return
        // 轮询可能与 release() 竞态；播放器已释放时读位置会抛异常，直接忽略这一轮。
        var actual = -1L
        var playbackState = Player.STATE_IDLE
        var engineReady = false
        var duration = 0L
        runOnMainThread {
            if (isReleased) return@runOnMainThread
            actual = runCatching { player.currentPosition }.getOrNull()?.coerceAtLeast(0L) ?: -1L
            playbackState = runCatching { player.playbackState }.getOrDefault(Player.STATE_IDLE)
            engineReady = runCatching { player.mediaItemCount }.getOrDefault(0) > 0
            duration = runCatching { player.duration }.getOrNull()?.takeIf { it > 0 } ?: 0L
        }
        if (actual == -1L) return

        // 音效已迁至 Media3AudioEffectProcessor（PCM 软件链路），不再依赖 audioSessionId 绑定。

        // 装载/缓冲中：seek 到未缓冲区间要先建连拿首包，宽限期必须放宽，
        // 否则 800ms 一到就把乐观值丢掉，进度条回弹——用户看到的就是「seek 没生效」。
        val engineLoading = playbackState == Player.STATE_BUFFERING || playbackState == Player.STATE_IDLE
        // 引擎是否**真的建好了**：media item 已设入才算。
        // 未设入时 `seekTo` 是空操作（见 applySeekToEngine），必须靠轮询补发。
        // 不能改用「位置有没有动」去反推——见 PendingSeekTracker 的 KDoc。
        // 推进待定 seek：落定则释放乐观值；刚就绪 / 未就绪 / 就绪后没动 都要补发。
        val tick = pendingSeek.tick(
            enginePositionMs = actual,
            engineReady = engineReady,
            engineLoading = engineLoading,
        )
        // 宽限期过完仍没追上 ⇒ 上报失败，让 UI 能提示用户，
        // 而不是让进度条静默弹回原位（那正是「拖了没反应」的观感）。
        // ⚠️ 只有**用户发起**的那次才上报：起始位置（恢复上次进度）失败是误报 —— 见 [SeekOrigin]。
        if (tick is PendingSeekTracker.Tick.GaveUp && tick.origin == SeekOrigin.USER) {
            _seekFailures.tryEmit(SeekFailure(tick.targetMs, tick.actualMs))
        }
        _position.value = pendingSeek.displayMs() ?: actual
        _duration.value = duration
    }

    /**
     * 观察音频会话变化，会话重建时把效果链迁到新会话上。
     *
     * ### 为什么必须做这件事
     * `DynamicsProcessing`（以及所有 `audiofx` 效果）都绑定在 `audioSessionId` 上。
     * ExoPlayer 在部分设备 / 部分换源路径下会重新申请会话，**旧会话上的效果
     * 不会被报错，只是从此不再作用** —— 表现为「换了首歌音效就没了」。
     * 这是最难排查的一类问题（无声失败），所以在这里统一盯着。
     *
     * ### 只在真的应用过音效时才去读
     * 未应用过（`pendingAudioEffect == null`）说明用户没开音效，
     * 此时连 `audioSessionId` 都不该读（读它会促使 ExoPlayer 申请会话）。
     */
    private fun syncAudioSession() = Unit

    private companion object {
        /** 位置轮询间隔：ExoPlayer 无位置回调，需自行拉取。 */
        const val POSITION_POLL_MS = 200L
        /** 网络请求超时：让死链接尽快失败并进入 URL 刷新 / 自动重试链路。 */
        const val HTTP_CONNECT_TIMEOUT_MS = 10_000
        const val HTTP_READ_TIMEOUT_MS = 20_000
        /** Media3 内部单源重试上限，避免与上层退避重试叠加造成长时间转圈。 */
        const val MEDIA3_MAX_LOAD_RETRIES = 2
    }
}

actual fun createPlatformPlayer(context: PlatformContext): PlatformPlayer =
    cp.player.core.playback.flick.FlickEngineManager.createPlayer(
        context.androidContext() ?: error("PlatformContext needs Android Context"),
    )

/**
 * Direct license POST for descriptors that expose a license URL and no
 * provider exchange callback. Challenge and response stay in memory.
 */
private fun directLicense(drm: DrmPlaybackInfo, challenge: ByteArray): ByteArray {
    val url = drm.licenseUrl ?: throw UnsupportedOperationException(
        "DRM descriptor has neither a license URL nor an exchange callback",
    )
    val connection = java.net.URL(url).openConnection() as java.net.HttpURLConnection
    try {
        connection.requestMethod = "POST"
        connection.doOutput = true
        connection.connectTimeout = 15_000
        connection.readTimeout = 30_000
        connection.setRequestProperty("Content-Type", "application/octet-stream")
        drm.headers.forEach { (name, value) -> connection.setRequestProperty(name, value) }
        connection.outputStream.use { it.write(challenge) }
        val status = connection.responseCode
        if (status !in 200..299) {
            throw IllegalStateException("DRM license endpoint returned HTTP $status")
        }
        val output = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        connection.inputStream.use { input ->
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                output.write(buffer, 0, read)
                if (output.size() > MAX_DRM_LICENSE_BYTES) {
                    throw IllegalStateException("DRM license response is too large")
                }
            }
        }
        return output.toByteArray().takeIf { it.isNotEmpty() }
            ?: throw IllegalStateException("DRM license endpoint returned no license")
    } finally {
        connection.disconnect()
    }
}
