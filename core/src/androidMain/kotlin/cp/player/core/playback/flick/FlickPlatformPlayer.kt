package cp.player.core.playback.flick

import android.content.Context
import android.hardware.usb.UsbDevice
import android.os.PowerManager
import android.util.Log
import cp.player.core.license.VipLicenseManager
import cp.player.core.monitor.AppLog
import cp.player.core.playback.AndroidAudioOutputMonitor
import cp.player.core.playback.AudioEffectCapabilities
import cp.player.core.playback.AudioEffectConfig
import cp.player.core.playback.AudioFormatInfo
import cp.player.core.playback.AudioOutputSettings
import cp.player.core.playback.DesktopStreamLocalizer
import cp.player.core.playback.FlickEngineSettings
import cp.player.core.playback.FlickEngineToggles
import cp.player.core.playback.FlickPeqMapper
import cp.player.core.playback.NativeTrackTransition
import cp.player.core.playback.PendingSeekTracker
import cp.player.core.playback.PlatformPlaybackState
import cp.player.core.playback.PlatformPlayer
import cp.player.core.playback.PlaybackMetadata
import cp.player.core.playback.PlaybackSessionSettings
import cp.player.core.playback.SeekFailure
import cp.player.core.playback.SeekOrigin
import cp.player.core.playback.StreamLocalizer
import cp.player.core.playback.UsbFormatNegotiator
import cp.player.core.playback.UsbNegotiatedFormat
import cp.player.core.playback.isNativeQueuedTrackEnding
import cp.player.core.playback.isUsbTransportErrorMessage
import cp.player.core.playback.resolveNativeTransitionMediaId
import cp.player.core.playback.resolveUsbVolumePlan
import cp.player.core.util.SettingsStorage
import cp.player.core.util.defaultSettingsStorage
import cp.player.engine.AudioEvent
import cp.player.engine.RustEngine
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 基于 FlickPlayer (Rust 核心) 的发烧音频播放器实现。
 *
 * ### 能力特性
 * - 默认使用 AAudio / Oboe 共享低延迟输出；开启 USB 独占（[PlaybackSessionSettings.KEY_ANDROID_USB_EXCLUSIVE]）后，
 *   仅在实际播放期间接管 UAC 2.0 USB DAC，暂停 / 停止 / 播完 / 退出或失焦瞬间立刻释放，
 *   确保其它应用与通话音频不受影响、恢复播放也不因失效句柄而无声；
 * - 纯 Rust 底层 PEQ 均衡器与空间音频效果；
 * - 原生支持 DSD (DSF/DFF) 软解 / DoP / Native 输出与 HTTP Range 流式点播/Seek；
 * - 优雅降级：未授权 USB 或打开独占失败时无感回退 AAudio，保证始终有声。
 */
internal class FlickPlatformPlayer(
    private val context: Context,
    private val storage: SettingsStorage = defaultSettingsStorage(),
    private val onExternalFocusLoss: () -> Unit = {},
    private val onUsbHardwareDisconnectDetected: (deviceName: String?) -> Unit = {},
    private val localizer: StreamLocalizer = DesktopStreamLocalizer(
        cacheDir = File(context.cacheDir, "flick-stream-cache").apply { mkdirs() }
    ),
) : PlatformPlayer {

    companion object {
        private const val TAG = "FlickPlatformPlayer"
        private const val SETTLED_END_RELEASE_DELAY_MS = 900L
        /** 进入 Playing 后等待 UAC2 直通会话上报激活的宽限期（避免刚调 nativePlay 就误判回退并关闭 fd）。 */
        private const val USB_ACTIVATION_PLAYING_GRACE_MS = 750L
        /** 单次起播检查 USB 直通是否真正接管的最长等待窗口。 */
        private const val USB_ACTIVATION_MAX_WAIT_MS = 4_000L
        private const val USB_ACTIVATION_POLL_MS = 120L
    }

    private data class LoadRequest(
        val url: String,
        val startPositionMs: Long,
        val headers: Map<String, String>,
        val metadata: PlaybackMetadata?,
    )

    private data class QueuedNextRequest(
        val mediaId: String,
        val source: String,
        val headers: Map<String, String>,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var eventJob: Job? = null
    private var settledEndReleaseJob: Job? = null
    private var usbVerifyJob: Job? = null

    private val _state = MutableStateFlow<PlatformPlaybackState>(PlatformPlaybackState.Idle)
    override val state: StateFlow<PlatformPlaybackState> = _state.asStateFlow()

    private val _positionMs = MutableStateFlow(0L)
    override val positionMs: StateFlow<Long> = _positionMs.asStateFlow()

    private val _durationMs = MutableStateFlow(0L)
    override val durationMs: StateFlow<Long> = _durationMs.asStateFlow()

    private val _formatInfo = MutableStateFlow<AudioFormatInfo?>(null)
    override val formatInfo: StateFlow<AudioFormatInfo?> = _formatInfo.asStateFlow()

    private val _seekFailures = MutableSharedFlow<SeekFailure>(extraBufferCapacity = 8)
    override val seekFailures: SharedFlow<SeekFailure> = _seekFailures.asSharedFlow()

    override val supportsExclusiveAudio: Boolean get() = shouldUseUsbExclusiveForCurrentRoute()
    override val isUsbDirectActive: Boolean get() = usbDirectActive
    override val isBitPerfectMixerActive: Boolean get() = lifecycleManager.isBitPerfectMixerApplied()
    override val usbHardwareStatus: cp.player.core.playback.UsbHardwareStatus?
        get() = if (usbDirectActive) RustEngine.getDirectUsbHardwareStatus() else null

    override fun setPreferredOutputDevice(deviceId: String) {
        val trimmed = deviceId.trim()
        AudioOutputSettings.setPreferredOutputDeviceId(storage, trimmed)
        val matchedDevice = AndroidAudioOutputMonitor.current()
            ?.devices?.value?.firstOrNull { it.id == trimmed }
        if (matchedDevice != null && matchedDevice.isUsb) {
            AudioOutputSettings.setPreferredUsbDacKey(storage, matchedDevice.profileKey)
        } else {
            // 切回「跟随系统」或显式选择蓝牙/外放/有线耳机时清除首选 USB DAC 键。
            AudioOutputSettings.setPreferredUsbDacKey(storage, "")
        }
        if (isReleased) return
        val current = _state.value
        val activeNow = current == PlatformPlaybackState.Playing || current == PlatformPlaybackState.Buffering
        val wantsUsb = shouldUseUsbExclusiveForCurrentRoute()
        val needsSwitch = when {
            !wantsUsb && (usbDirectActive || lifecycleManager.hasUsbExclusiveActive()) -> true
            wantsUsb && lifecycleManager.hasConnectedUsbAudioDevice() -> true
            else -> false
        }
        if (!needsSwitch) return
        usbRouteRebindAttempted = false
        usbFallbackForCurrentTrack = false
        formatRebindAttempted = false
        if (activeNow) {
            rebindCurrentTrack(
                forcePermissionPrompt = false,
                tearDownBeforeLoad = true,
                reason = "preferred_device_changed",
            )
        } else {
            audioRouteDirtyWhilePaused = true
            if (!wantsUsb && (usbDirectActive || lifecycleManager.hasUsbExclusiveActive())) {
                val epoch = playbackEpoch.incrementAndGet()
                scope.launch(RustEngine.engineDispatcher) {
                    if (!isReleased && playbackEpoch.get() == epoch) {
                        releaseUsbAndShutdownLocked()
                    }
                }
            }
        }
    }

    override val supportsSeekableRemoteStreams: Boolean get() = true
    override val supportsPlaybackSpeed: Boolean get() = true
    override val playbackSpeed: Float get() = RustEngine.getPlaybackSpeed()
    override val supportsNativeCrossfade: Boolean get() = true

    /**
     * 引擎的交叉淡化需要下一首已入队，且当前不是 USB / 引擎直通或 DoP 管线。
     *
     * 旧引擎在网络流拿不到 `n_frames` 时会因总长为 0 而无法起手；新引擎已在解码器 EOF 后
     * 用 ring buffer 剩余量兜底。Kotlin 侧没有逐帧剩余事件，不能再用“引擎已报总长 > 0”作为
     * 让位前提，否则会出现 Rust 已能晚触发、宿主却同时跑音量斜坡的双重控制。
     */
    override val nativeCrossfadeReady: Boolean
        get() = hasQueuedNext &&
            !usbDirectActive &&
            RustEngine.isCrossfadePipelineActive()

    /**
     * UAC2 USB 独占启用且连着 USB DAC 时关闭原生无缝队列：
     * 下一首曲目可能具有不同采样率/位深/DSD 编码，由 `Ended → load()` 走完整格式重协商，
     * 同时 `PlaybackMediaLoader` 仍提前预解析下一首 URL/歌词，且 `SETTLED_END_RELEASE_DELAY_MS`
     * 在切歌间隙保持 USB 连接不释放。
     */
    override val supportsGaplessQueue: Boolean
        get() = !(shouldUseUsbExclusiveForCurrentRoute() && (usbDirectActive || lifecycleManager.hasConnectedUsbAudioDevice()))

    /** 引擎自报的总时长（只由 Progress 写入，不被曲目元信息污染）；0 = 引擎不知道。 */
    @Volatile private var engineKnownDurationMs = 0L

    /** 本曲是否已成功把下一首排进引擎队列（原生换源后清掉，等下一条 preload 再置位）。 */
    @Volatile private var hasQueuedNext = false

    /**
     * 刚执行完 [load]、引擎还没真正切到新源：此间轮询到的进度仍属于上一首。
     * 为真且仍处于 Buffering（且没有待定 seek）时丢弃进度事件，避免把刚清零的进度条
     * 又写回上一首断开的时间；引擎上报 Playing 或原生换源后解除。
     */
    @Volatile private var awaitingFreshProgress = false
    @Volatile private var pauseOrStopRequested = false
    @Volatile private var lastLoadStartPosMs = 0L

    private val _nativeTrackTransitions = MutableStateFlow<NativeTrackTransition?>(null)
    override val nativeTrackTransitions: StateFlow<NativeTrackTransition?> = _nativeTrackTransitions.asStateFlow()
    private val _nativeCrossfadeStartedEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 8)
    override val nativeCrossfadeStartedEvents: SharedFlow<Unit> =
        _nativeCrossfadeStartedEvents.asSharedFlow()
    private var nativeTransitionSequence = 0L
    @Volatile private var currentMediaId: String? = null
    private val queuedMediaIds = ConcurrentHashMap<String, String>()
    @Volatile private var lastQueuedNext: QueuedNextRequest? = null
    private val queueEpoch = AtomicLong(0L)
    /** 播放会话代次：防止异步 releaseUsbAndShutdownLocked() 误杀后续新发起的 load()/play()。 */
    private val playbackEpoch = AtomicLong(0L)

    private fun enqueueOnEngineLocked(source: String, headers: Map<String, String>): Boolean =
        if (source.startsWith("http://", true) || source.startsWith("https://", true)) {
            RustEngine.queueNextUrl(source, headers)
        } else {
            RustEngine.queueNext(source)
        }

    private suspend fun enqueueNext(mediaId: String?, source: String, headers: Map<String, String>): Boolean {
        val epoch = queueEpoch.incrementAndGet()
        hasQueuedNext = false
        lastQueuedNext = mediaId?.let { QueuedNextRequest(it, source, headers) }
        if (mediaId != null) {
            queuedMediaIds.entries.removeIf { it.value != currentMediaId }
            queuedMediaIds[source] = mediaId
        }
        return withContext(RustEngine.engineDispatcher) {
            if (queueEpoch.get() != epoch) return@withContext false
            val ok = enqueueOnEngineLocked(source, headers)
            if (queueEpoch.get() != epoch) return@withContext false
            if (ok) {
                hasQueuedNext = true
            } else {
                Log.w(TAG, "Unable to queue next source for native transition")
                if (mediaId != null) queuedMediaIds.remove(source)
            }
            ok
        }
    }

    override suspend fun queueNext(source: String, headers: Map<String, String>): Boolean =
        enqueueNext(null, source, headers)

    override suspend fun queueNext(mediaId: String, source: String, headers: Map<String, String>): Boolean =
        enqueueNext(mediaId, source, headers)

    override fun setPlaybackSpeed(speed: Float) {
        lastPlaybackSpeed = speed
        scope.launch(RustEngine.engineDispatcher) { RustEngine.setPlaybackSpeed(speed) }
    }

    override fun setNativeCrossfade(enabled: Boolean, durationMs: Long) {
        val clampedMs = durationMs.coerceAtLeast(0L)
        lastCrossfadeConfig = enabled to clampedMs
        scope.launch(RustEngine.engineDispatcher) {
            RustEngine.setCrossfade(enabled, clampedMs / 1000f)
        }
    }

    /**
     * ⚠️ `supportsPreamp` 刻意保持 false：前级增益的 JNI（`nativeSetPreampGain`）已在
     * `native/flick-player-engine` 里实现，但 Android 侧打包用的是 `flickJniDir` 下的
     * 预编译 `.so`，那份还没有该符号。控件宁可不出现，也不给一个拖了没反应的滑杆。
     * 重新产出 arm64 `.so` 后，把这里改成 true，并在 [applyAudioEffect] 里补一次
     * `RustEngine.setPreampGain`（与桌面 `DesktopHiResPlatformPlayer` 同一套指纹去抖）。
     */
    override val audioEffectCapabilities: AudioEffectCapabilities
        get() = AudioEffectCapabilities(
            supportsEqualizer = true,
            supportsBalance = true,
            supportsVirtualizer = true,
            supportsLeveling = false,
            supportsFilterTypes = RustEngine.supportsFilterTypes,
            supportsTone = RustEngine.supportsFilterTypes,
            supportsStereoWidth = true,
            supportsMonoOutput = true,
            supportsReverb = true,
            supportsCrossfeed = RustEngine.supportsSpatialAndConvolver,
            supportsSurround360 = RustEngine.supportsSpatialAndConvolver,
            supportsPanoramic360 = RustEngine.supportsSpatialAndConvolver,
            supportsConvolver = RustEngine.supportsSpatialAndConvolver,
            supportsUpmixer = RustEngine.supportsUpmixer,
        )

    private var currentVolume = 1.0f
    private var currentUrl: String? = null
    private var lastReportedEnginePositionMs = 0L
    @Volatile private var isReleased = false
    @Volatile private var usbDirectActive = false
    @Volatile private var lastLoadRequest: LoadRequest? = null
    @Volatile private var needsReloadOnPlay = false
    @Volatile private var audioRouteDirtyWhilePaused = false
    @Volatile private var lastPlaybackSpeed: Float? = null
    @Volatile private var lastCrossfadeConfig: Pair<Boolean, Long>? = null
    @Volatile private var lastAudioEffectConfig: AudioEffectConfig? = null
    @Volatile private var formatRebindAttempted = false
    @Volatile private var usbRouteRebindAttempted = false
    @Volatile private var usbFallbackForCurrentTrack = false
    @Volatile private var pendingResumeAfterPermission = false
    @Volatile private var preparedUsbFormat: UsbNegotiatedFormat? = null

    /**
     * 播放期 CPU 唤醒锁。
     *
     * UAC2 直通走 libusb，不经过 AudioTrack / AudioFlinger，系统不会替我们持音频唤醒锁；
     * 熄屏后 CPU 一旦休眠，USB 等时传输超时会被原生侧当成致命错误（直接停播）。
     * 与 Media3 路径的 `ExoPlayer.setWakeMode(C.WAKE_MODE_NETWORK)` 对齐：仅在
     * Playing / Buffering 期间持有，暂停 / 停止 / 播完 / 出错 / 释放时立刻归还。
     */
    private val playbackWakeLock: PowerManager.WakeLock? = runCatching {
        val pm = (context.applicationContext ?: context)
            .getSystemService(Context.POWER_SERVICE) as? PowerManager
        pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "cpplayer:flick-playback")?.apply {
            setReferenceCounted(false)
        }
    }.getOrNull()

    private fun acquirePlaybackWakeLock() {
        val lock = playbackWakeLock ?: return
        synchronized(lock) {
            if (!lock.isHeld) {
                runCatching { lock.acquire() }.onFailure {
                    Log.w(TAG, "Unable to acquire playback wake lock", it)
                }
            }
        }
    }

    private fun releasePlaybackWakeLock() {
        val lock = playbackWakeLock ?: return
        synchronized(lock) {
            if (lock.isHeld) {
                runCatching { lock.release() }.onFailure {
                    Log.w(TAG, "Unable to release playback wake lock", it)
                }
            }
        }
    }

    private val formatCacheLock = Any()
    private val trackFormatCache = object : LinkedHashMap<String, AudioFormatInfo>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, AudioFormatInfo>?): Boolean =
            size > 64
    }

    private fun lookupCachedFormat(url: String): AudioFormatInfo? = synchronized(formatCacheLock) {
        trackFormatCache[url]
    }

    private fun cacheTrackFormat(url: String?, info: AudioFormatInfo) {
        if (url.isNullOrBlank()) return
        synchronized(formatCacheLock) {
            trackFormatCache[url] = info
        }
    }

    private fun isUsbExclusiveEnabled(): Boolean =
        PlaybackSessionSettings.androidUsbExclusive(storage)

    /**
     * 判断当前路由是否应当使用 UAC2 USB 独占：
     * - 首先必须开启了 USB 独占开关；
     * - 若用户显式选择了**非 USB** 首选输出设备（例如蓝牙耳机、内置扬声器或 3.5mm 有线耳机）且该设备当前在线，
     *   则尊重用户选择，自动避让 USB 独占。
     */
    private fun shouldUseUsbExclusiveForCurrentRoute(): Boolean {
        if (!isUsbExclusiveEnabled()) return false
        val preferredId = AudioOutputSettings.preferredOutputDeviceId(storage)
        if (preferredId.isNotEmpty()) {
            val preferredDev = AndroidAudioOutputMonitor.current()
                ?.devices?.value?.firstOrNull { it.id == preferredId }
            if (preferredDev != null && !preferredDev.isUsb) {
                return false
            }
        }
        return true
    }

    internal fun isSelfInducedUsbRemoval(): Boolean = lifecycleManager.isSelfInducedUsbRemoval()

    internal fun isSelfInducedBecomingNoisy(): Boolean = lifecycleManager.isSelfInducedBecomingNoisy(usbDirectActive)

    internal fun isRecentSelfRelease(): Boolean = lifecycleManager.isRecentSelfRelease()

    /**
     * USB 断连 3 秒内插回自动续播前检查：若开启了 USB 独占、DAC 已连接但尚未获得 USB Host 权限，
     * 则先弹权限框并挂起续播，待用户点击允许后直接以 USB 独占起播，避免先外放炸音响。
     */
    internal fun requestUsbPermissionForPendingReconnect(): Boolean {
        if (isReleased || !shouldUseUsbExclusiveForCurrentRoute()) return false
        if (!lifecycleManager.hasConnectedUsbAudioDevice()) return false
        if (lifecycleManager.hasPermissionForConnectedUsbAudioDevice()) return false
        pendingResumeAfterPermission = true
        lifecycleManager.requestPermissionForConnectedUsbAudioDevice(forcePrompt = true)
        return true
    }

    private val lifecycleManager = AndroidAudioLifecycleManager(
        context = context,
        storage = storage,
        isActivelyPlaying = {
            !isReleased && (
                _state.value == PlatformPlaybackState.Playing ||
                    _state.value == PlatformPlaybackState.Buffering
                )
        },
        onAudioFocusLossPause = { permanent ->
            if (isReleased) return@AndroidAudioLifecycleManager
            if (permanent) {
                onExternalFocusLoss()
            }
            // 无论是否独占，失焦（来电/其它软件播放）时都暂停并释放 USB 独占，防止其它应用无声。
            pauseInternal(releaseUsb = true, forceShutdownOnRouteChange = false)
        },
        onResumeRequested = {
            if (!isReleased) {
                play()
            }
        },
        onDuckGainChanged = { _ ->
            if (!isReleased) {
                applyEffectiveVolume()
            }
        },
        onUsbPermissionGranted = {
            usbRouteRebindAttempted = false
            formatRebindAttempted = false
            usbFallbackForCurrentTrack = false
            val shouldAutoResume = pendingResumeAfterPermission
            pendingResumeAfterPermission = false
            if (isReleased || !shouldUseUsbExclusiveForCurrentRoute()) return@AndroidAudioLifecycleManager
            if (shouldAutoResume &&
                _state.value != PlatformPlaybackState.Playing &&
                _state.value != PlatformPlaybackState.Buffering
            ) {
                play()
                return@AndroidAudioLifecycleManager
            }
            val directNow = syncUsbDirectActiveFromEngine()
            if (!directNow &&
                !pauseOrStopRequested &&
                (_state.value == PlatformPlaybackState.Playing || _state.value == PlatformPlaybackState.Buffering)
            ) {
                rebindCurrentTrack(
                    forcePermissionPrompt = false,
                    tearDownBeforeLoad = true,
                    reason = "usb_permission_granted",
                )
            }
        },
        onUsbPermissionDenied = {
            pendingResumeAfterPermission = false
        },
    )

    private val seekTracker: PendingSeekTracker = PendingSeekTracker(
        enginePositionMs = { lastReportedEnginePositionMs },
        dispatchSeek = { target ->
            val isStartSeek = seekTracker.pendingOrigin == SeekOrigin.START_POSITION
            val requeue = if (isStartSeek) lastQueuedNext else null
            if (!isStartSeek) {
                lastQueuedNext = null
                queuedMediaIds.entries.removeIf { it.value != currentMediaId }
            }
            hasQueuedNext = false
            val epoch = queueEpoch.incrementAndGet()
            scope.launch(RustEngine.engineDispatcher) {
                val seekOk = RustEngine.seek(target / 1000.0)
                if (requeue != null && queueEpoch.get() == epoch) {
                    val requeued = seekOk && enqueueOnEngineLocked(requeue.source, requeue.headers)
                    if (requeued && queueEpoch.get() == epoch) {
                        hasQueuedNext = true
                    } else if (queueEpoch.get() == epoch) {
                        if (lastQueuedNext === requeue) lastQueuedNext = null
                        queuedMediaIds.remove(requeue.source)
                    }
                }
            }
            true
        },
    )

    init {
        val token = VipLicenseManager.signedToken()
        val ready = token != null && RustEngine.setVipLicense(token) && RustEngine.ensureInitialized(context)
        if (!ready) {
            Log.w(TAG, "RustEngine native backend not initialized (possibly missing .so library)")
            AppLog.flick(AppLog.Level.ERROR, TAG, "FlickPlatformPlayer init failed (hasVipToken=${token != null}, soAvailable=${RustEngine.isAvailable})")
            _state.value = PlatformPlaybackState.Error("Hi-Res Engine native library not available")
        } else {
            // 初始化阶段绝不抢占 USB 声卡：仅注册广播接收器并把直通开关设为当前用户偏好。
            val usbPreferred = shouldUseUsbExclusiveForCurrentRoute()
            RustEngine.setDirectUsbLockEnabled(false)
            RustEngine.setDirectUsbEnabled(usbPreferred)
            RustEngine.setUsbHardwareOptionsChangedListener { onUsbHardwareOptionsChanged() }
            lifecycleManager.startListening()
            observeRustEvents()
            AppLog.flick(
                AppLog.Level.INFO,
                TAG,
                "FlickPlatformPlayer initialized (apiLevel=${RustEngine.apiLevel}, usbExclusiveRoute=$usbPreferred)",
            )
            scope.launch {
                var installedToken = token
                VipLicenseManager.licenseState.collect {
                    val updated = VipLicenseManager.signedToken()
                    if (updated != installedToken) {
                        RustEngine.setVipLicense(updated.orEmpty())
                        installedToken = updated
                    }
                }
            }
        }
    }

    private fun observeRustEvents() {
        eventJob?.cancel()
        eventJob = scope.launch {
            RustEngine.audioEvents.collect { event ->
                when (event) {
                    is AudioEvent.StateChanged -> handleStateChanged(event.state)
                    is AudioEvent.Progress -> handleProgress(event)
                    is AudioEvent.FormatChanged -> handleFormatChanged(event)
                    is AudioEvent.TrackEnded -> handleTrackEnded(event.path)
                    is AudioEvent.CrossfadeStarted -> handleNativeTransition(event.toPath)
                    is AudioEvent.NextTrackReady -> {
                        // NextTrackReady 仅表示下一首在原生队列中完成探测与排队，绝非换源事件。
                    }
                    is AudioEvent.Error -> handleError(event.message)
                }
            }
        }
    }

    private fun handleStateChanged(engineState: String) {
        // crossfading 是引擎双源淡化真正起手的瞬时信号，不是新的播放状态：转发给淡化控制器后直接返回，
        // 避免落入 else -> _state.value 把同一状态写回 StateFlow，也跳过下面的 Ended/Paused 守卫。
        if (engineState.equals("crossfading", ignoreCase = true)) {
            _nativeCrossfadeStartedEvents.tryEmit(Unit)
            return
        }
        val newState = when (engineState.lowercase()) {
            "playing" -> PlatformPlaybackState.Playing
            "paused" -> PlatformPlaybackState.Paused
            "buffering" -> PlatformPlaybackState.Buffering
            "idle", "stopped" -> PlatformPlaybackState.Idle
            else -> _state.value
        }
        // 在「手动暂停并主动释放 USB/shutdownEngine」期间，底层关闭流会吐 Idle，
        // 若被其覆盖，UI 会误以为已停止而非暂停。Paused/Ended 需要守住当前状态直到下次 load/play。
        if (needsReloadOnPlay &&
            _state.value == PlatformPlaybackState.Paused &&
            (newState == PlatformPlaybackState.Idle || newState == PlatformPlaybackState.Buffering)
        ) {
            return
        }
        // 暂停/停止指令刚下发但尚未在引擎线程执行时，丢弃旧播放流程残留的 Buffering/Playing，
        // 避免界面重新转圈或误重新持唤醒锁。
        if (pauseOrStopRequested &&
            (newState == PlatformPlaybackState.Buffering || newState == PlatformPlaybackState.Playing)
        ) {
            return
        }
        if (_state.value == PlatformPlaybackState.Ended &&
            (newState == PlatformPlaybackState.Idle || newState == PlatformPlaybackState.Paused)
        ) {
            return
        }
        // 出错后异步 shutdownEngine() 会吐 Idle；不得覆盖 Error，否则 PlaybackMediaLoader
        // 的自动重试会被误判为已离开错误态，界面也会静默变成「已暂停」。
        if (_state.value is PlatformPlaybackState.Error && newState == PlatformPlaybackState.Idle) {
            return
        }
        if (newState == PlatformPlaybackState.Playing) awaitingFreshProgress = false
        _state.value = newState
        val playbackActive = (
            newState == PlatformPlaybackState.Playing ||
                newState == PlatformPlaybackState.Buffering
            ) && !needsReloadOnPlay
        if (playbackActive) acquirePlaybackWakeLock() else releasePlaybackWakeLock()
    }

    private fun syncUsbDirectActiveFromEngine(): Boolean {
        val direct = RustEngine.isRustDirectUsbSessionActive()
        if (direct != usbDirectActive) {
            usbDirectActive = direct
            Log.i(TAG, "USB direct session active: $direct")
            AppLog.usb(AppLog.Level.INFO, TAG, "USB direct session active changed -> $direct")
            if (direct) {
                usbVerifyJob?.cancel()
                usbFallbackForCurrentTrack = false
                if (!isReleased) {
                    scope.launch(RustEngine.engineDispatcher) {
                        applyUsbVolumeAndHardwareOptionsLocked(directActive = true, verifyClockIfEnabled = true)
                    }
                }
            } else if (!isReleased) {
                // 从硬件音量直通退回软件输出时，立刻恢复软件音量，避免外放或 AAudio 停留在 100% 满音量。
                scope.launch(RustEngine.engineDispatcher) {
                    applyUsbVolumeAndHardwareOptionsLocked(directActive = false, verifyClockIfEnabled = false)
                }
            }
        }
        return direct
    }

    private fun handleProgress(event: AudioEvent.Progress) {
        // 无论是否 awaitingFreshProgress，都先同步 USB 直通真实状态，避免 Buffering 期间误判重绑。
        syncUsbDirectActiveFromEngine()
        val actualPosMs = (event.positionSecs * 1000.0).toLong()
        // 换曲后引擎尚未切到新源（load 到引擎处理 PlayPrepared 之间）轮询到的仍是上一首的进度；
        // 若进度已明显回到新曲起始位置附近，解除屏蔽，避免因 Playing 事件丢失而永久停在缓冲中。
        if (awaitingFreshProgress &&
            _state.value == PlatformPlaybackState.Buffering &&
            seekTracker.targetMs == null
        ) {
            val nearStart = kotlin.math.abs(actualPosMs - lastLoadStartPosMs) <= 1_500L
            if (!nearStart) return
            awaitingFreshProgress = false
        }
        val durMs = (event.durationSecs * 1000.0).toLong()

        if (durMs > 0 && _durationMs.value != durMs) {
            _durationMs.value = durMs
        }
        // 仅记录引擎自报总长；未知时长不再作为原生淡化让位的必要条件（见 nativeCrossfadeReady）。
        if (durMs > 0) engineKnownDurationMs = durMs

        lastReportedEnginePositionMs = actualPosMs
        val isReady = _state.value == PlatformPlaybackState.Playing || _state.value == PlatformPlaybackState.Paused
        val isLoading = _state.value == PlatformPlaybackState.Buffering
        val tick = seekTracker.tick(actualPosMs, isReady, isLoading)

        when (tick) {
            is PendingSeekTracker.Tick.Hold -> _positionMs.value = tick.valueMs
            is PendingSeekTracker.Tick.Reached -> _positionMs.value = actualPosMs
            is PendingSeekTracker.Tick.GaveUp -> {
                _positionMs.value = tick.actualMs
                // 仅用户主动拖动超时才提示「该音源不支持拖动」，切歌起播位置对账超时不误报。
                if (tick.origin == SeekOrigin.USER) {
                    _seekFailures.tryEmit(SeekFailure(tick.targetMs, tick.actualMs))
                }
            }
            PendingSeekTracker.Tick.Idle -> _positionMs.value = actualPosMs
        }
    }

    private fun handleFormatChanged(event: AudioEvent.FormatChanged) {
        val info = AudioFormatInfo(
            codecName = event.codecName.ifEmpty { "PCM" },
            sampleRate = event.sampleRate,
            bitDepth = if (event.bitDepth > 0) event.bitDepth else 16,
            channels = if (event.channels > 0) event.channels else 2,
            bitrate = if (event.bitrate > 0) event.bitrate else null,
        )
        _formatInfo.value = info
        cacheTrackFormat(currentUrl, info)

        val req = lastLoadRequest ?: return
        val negotiated = UsbFormatNegotiator.negotiate(
            url = req.url,
            actualFormat = info,
            cachedFormat = null,
            hintFormat = req.metadata?.formatHint,
            dsdMode = FlickEngineToggles.dsdMode,
            resamplerTargetRateHz = FlickEngineToggles.resamplerTargetRate,
            usbBitDepthOverride = FlickEngineToggles.usbBitDepth,
        )

        val directNow = syncUsbDirectActiveFromEngine()
        if (directNow) {
            // 已经成功运行在 UAC2 直通上，仅更新记录的真实协商格式，绝不打断播放重绑。
            preparedUsbFormat = negotiated
            return
        }

        // 若首次加载时因预估采样率/位深与实际流不一致而导致 Rust 回退 AAudio，
        // 仅在已进入 Playing 且确认未走 UAC2 直通时立刻触发单次重绑；
        // 若仍在 Buffering，则交由 scheduleUsbActivationVerification 等待握手结果后再决策，避免误杀正在打开的 UAC2 流。
        if (!isReleased &&
            !pauseOrStopRequested &&
            shouldUseUsbExclusiveForCurrentRoute() &&
            !formatRebindAttempted &&
            !usbFallbackForCurrentTrack &&
            event.sampleRate > 0 &&
            _state.value == PlatformPlaybackState.Playing &&
            lifecycleManager.hasConnectedUsbAudioDevice() &&
            lifecycleManager.hasPermissionForConnectedUsbAudioDevice()
        ) {
            val mismatch = preparedUsbFormat != negotiated
            if (mismatch) {
                formatRebindAttempted = true
                AppLog.usb(
                    AppLog.Level.INFO,
                    TAG,
                    "Format mismatch detected while running non-direct; scheduling rebind",
                    "prepared=${preparedUsbFormat?.sampleRate}Hz/${preparedUsbFormat?.bitDepth}bit -> actual=${negotiated.sampleRate}Hz/${negotiated.bitDepth}bit",
                )
                rebindCurrentTrack(
                    forcePermissionPrompt = false,
                    tearDownBeforeLoad = true,
                    reason = "format_changed(${preparedUsbFormat?.sampleRate}->${negotiated.sampleRate}Hz)",
                )
            }
        }
    }

    private fun handleTrackEnded() {
        usbVerifyJob?.cancel()
        _state.value = PlatformPlaybackState.Ended
        // 若队列已播到末尾且短时间内没有下一首 load() 进来，再统一释放唤醒锁与 USB 独占。
        // 切歌过渡期（等待网络解析下一首 URL 并 load）不能提前放锁，否则熄屏 Doze 下 CPU 会休眠导致停播。
        scheduleSettledEndUsbRelease()
    }

    private fun handleTrackEnded(path: String) {
        if (isNativeQueuedTrackEnding(currentMediaId, queuedMediaIds, path)) return
        handleTrackEnded()
    }

    private fun scheduleSettledEndUsbRelease() {
        settledEndReleaseJob?.cancel()
        val epoch = playbackEpoch.get()
        settledEndReleaseJob = scope.launch {
            delay(SETTLED_END_RELEASE_DELAY_MS)
            val current = _state.value
            if (playbackEpoch.get() == epoch && (current == PlatformPlaybackState.Ended || current == PlatformPlaybackState.Idle)) {
                releasePlaybackWakeLock()
                if (usbDirectActive || lifecycleManager.hasUsbExclusiveActive()) {
                    withContext(RustEngine.engineDispatcher) {
                        val nowState = _state.value
                        if (playbackEpoch.get() == epoch && (nowState == PlatformPlaybackState.Ended || nowState == PlatformPlaybackState.Idle)) {
                            releaseUsbAndShutdownLocked()
                        }
                    }
                }
            }
        }
    }

    private fun handleNativeTransition(path: String) {
        val mediaId = resolveNativeTransitionMediaId(currentMediaId, queuedMediaIds, path) ?: return
        seekTracker.cancel()
        val transitioned = lastQueuedNext?.takeIf { it.mediaId == mediaId }
        if (transitioned != null) {
            currentUrl = transitioned.source
            lastLoadRequest = LoadRequest(transitioned.source, 0L, transitioned.headers, null)
        } else {
            val matchedSource = queuedMediaIds.entries.firstOrNull { it.value == mediaId }?.key ?: path
            if (matchedSource.isNotBlank()) {
                currentUrl = matchedSource
                lastLoadRequest = LoadRequest(matchedSource, 0L, emptyMap(), null)
            }
        }
        // 排队的下一首已被引擎提升为当前曲：这个标记随之作废，等新的 preload 再置位。
        queueEpoch.incrementAndGet()
        awaitingFreshProgress = false
        pauseOrStopRequested = false
        lastLoadStartPosMs = 0L
        lastQueuedNext = null
        hasQueuedNext = false
        engineKnownDurationMs = 0L
        val previous = currentMediaId
        currentMediaId = mediaId
        queuedMediaIds.entries.removeIf { it.value != mediaId }
        _positionMs.value = 0L
        _nativeTrackTransitions.value = NativeTrackTransition(mediaId, previous, ++nativeTransitionSequence)
    }

    private fun handleError(message: String) {
        if (message.contains("seek", ignoreCase = true)) {
            Log.w(TAG, "FlickEngine seek error (non-fatal): $message")
            if (seekTracker.pendingOrigin != SeekOrigin.START_POSITION) {
                _seekFailures.tryEmit(
                    SeekFailure(seekTracker.targetMs ?: lastReportedEnginePositionMs, lastReportedEnginePositionMs)
                )
            }
            return
        }
        // 主动暂停、停播、拔线清理或正在关闭旧会话期间，原生层吐出的中断错误属于预期副产物，不得覆写状态或触发重播。
        if (pauseOrStopRequested || needsReloadOnPlay || isReleased) {
            Log.d(TAG, "Ignoring Rust error while paused/stopping: $message")
            return
        }

        // 若正在使用 USB 独占且设备已从物理总线消失（libusb NO_DEVICE 往往早于系统 USB_DEVICE_DETACHED 广播到达），
        // 转为干净的硬件断开暂停，保留 3 秒插回续播窗口，绝不弹错误或回退外放。
        val holdingUsb = usbDirectActive || lifecycleManager.hasUsbExclusiveActive()
        if (holdingUsb) {
            val regName = lifecycleManager.currentRegisteredDeviceName()
            if (regName != null && !lifecycleManager.isUsbDevicePhysicallyPresent(regName)) {
                Log.w(TAG, "Rust USB error on physically detached device ($regName): $message; routing to hardware disconnect")
                AppLog.usb(AppLog.Level.WARN, TAG, "UAC2 error on detached device ($regName); routing to disconnect", message)
                onUsbHardwareDisconnectDetected(regName)
                return
            }
            // 设备仍在但出现挑剔 DAC 的 UAC2 传输错误：单次无感回退到 AAudio / Bit-Perfect Mixer，避免直接报错停播。
            if (isUsbTransportErrorMessage(message) && !usbFallbackForCurrentTrack && lastLoadRequest != null) {
                Log.w(TAG, "UAC2 transport error ($message) while DAC still connected; falling back once to AAudio")
                AppLog.usb(AppLog.Level.WARN, TAG, "UAC2 transport error while DAC connected; single fallback to AAudio", message)
                usbFallbackForCurrentTrack = true
                rebindCurrentTrack(
                    forcePermissionPrompt = false,
                    tearDownBeforeLoad = true,
                    reason = "usb_transport_error_fallback",
                )
                return
            }
        }

        Log.e(TAG, "Rust engine playback error: $message")
        AppLog.flick(AppLog.Level.ERROR, TAG, "Playback error: $message", "holdingUsb=$holdingUsb, usbDirect=$usbDirectActive")
        usbVerifyJob?.cancel()
        releasePlaybackWakeLock()
        val epoch = playbackEpoch.get()
        _state.value = PlatformPlaybackState.Error(message)
        scope.launch(RustEngine.engineDispatcher) {
            if (playbackEpoch.get() == epoch) {
                releaseUsbAndShutdownLocked()
            }
        }
    }

    override suspend fun load(
        url: String,
        startPositionMs: Long,
        headers: Map<String, String>,
        metadata: PlaybackMetadata?,
    ) {
        settledEndReleaseJob?.cancel()
        usbVerifyJob?.cancel()
        pendingResumeAfterPermission = false
        val loadEpoch = playbackEpoch.incrementAndGet()
        queueEpoch.incrementAndGet()
        lastQueuedNext = null
        queuedMediaIds.clear()
        // 换曲即失效：总长与「已排下一首」都属于上一首的事实，必须等新的 Progress / preload。
        engineKnownDurationMs = 0L
        hasQueuedNext = false
        currentMediaId = metadata?.id
        currentUrl = url
        needsReloadOnPlay = false
        pauseOrStopRequested = false
        audioRouteDirtyWhilePaused = false
        formatRebindAttempted = false
        usbRouteRebindAttempted = false
        usbFallbackForCurrentTrack = false
        preparedUsbFormat = null
        lastLoadStartPosMs = startPositionMs
        lastReportedEnginePositionMs = startPositionMs
        awaitingFreshProgress = true
        val req = LoadRequest(url, startPositionMs, headers, metadata)
        lastLoadRequest = req

        seekTracker.cancel()
        _formatInfo.value = null
        _durationMs.value = metadata?.durationMs ?: 0L
        _positionMs.value = startPositionMs
        if (!lifecycleManager.requestAudioFocus()) {
            Log.w(TAG, "Cannot start playback on load: Audio focus denied by Android system")
            AppLog.flick(AppLog.Level.WARN, TAG, "load blocked: audio focus denied")
            needsReloadOnPlay = true
            releasePlaybackWakeLock()
            _state.value = PlatformPlaybackState.Error("音频焦点被其他应用占用，无法开始播放")
            return
        }
        AppLog.flick(
            AppLog.Level.INFO,
            TAG,
            "load: ${AppLog.sanitizeSource(url)} (start=${startPositionMs}ms)",
            "epoch=$loadEpoch, usbRoute=${shouldUseUsbExclusiveForCurrentRoute()}, hint=${metadata?.formatHint?.codecName ?: "none"} ${metadata?.formatHint?.sampleRate ?: 0}Hz",
        )
        _state.value = PlatformPlaybackState.Buffering
        acquirePlaybackWakeLock()

        loadWithFallback(req, loadEpoch, forcePermissionPrompt = false)
    }

    /**
     * 先在专属 JNI 线程直连打开；若直连失败且为 HTTP 流，先释放 engineDispatcher
     * 再执行本地落盘回退，避免大文件下载阻塞 pause/stop/seek/load。
     * 本地落盘完成后同样走 [loadOnEngineThreadLocked]，确保 USB 独占也能正确接管本地副本。
     */
    private suspend fun loadWithFallback(
        req: LoadRequest,
        expectedEpoch: Long,
        forcePermissionPrompt: Boolean,
        tearDownBeforeLoad: Boolean = false,
    ) {
        val openedDirect = withContext(RustEngine.engineDispatcher) {
            if (isReleased || playbackEpoch.get() != expectedEpoch) return@withContext true
            if (tearDownBeforeLoad) {
                releaseUsbAndShutdownLocked()
            }
            if (isReleased || playbackEpoch.get() != expectedEpoch) return@withContext true
            loadOnEngineThreadLocked(
                req = req,
                expectedEpoch = expectedEpoch,
                forcePermissionPrompt = forcePermissionPrompt,
                deferErrorOnHttpFailure = true,
            )
        }
        if (openedDirect || isReleased || playbackEpoch.get() != expectedEpoch) return

        val isHttp = req.url.startsWith("http://", ignoreCase = true) ||
            req.url.startsWith("https://", ignoreCase = true)
        if (!isHttp) return

        val cacheKey = req.metadata?.cacheKey?.takeIf { it.isNotBlank() } ?: req.url
        val fallbackPath = localizer.cachedPath(cacheKey)
            ?: localizer.localize(req.url, cacheKey, req.headers, null)
        if (isReleased || playbackEpoch.get() != expectedEpoch) return

        withContext(RustEngine.engineDispatcher) {
            if (isReleased || playbackEpoch.get() != expectedEpoch) return@withContext
            if (fallbackPath != null) {
                loadOnEngineThreadLocked(
                    req = req.copy(url = fallbackPath),
                    expectedEpoch = expectedEpoch,
                    forcePermissionPrompt = false,
                    deferErrorOnHttpFailure = false,
                )
            } else {
                if (lifecycleManager.hasUsbExclusiveActive()) {
                    releaseUsbAndShutdownLocked()
                }
                releasePlaybackWakeLock()
                _state.value = PlatformPlaybackState.Error("Failed to open source in Hi-Res engine: ${req.url}")
            }
        }
    }

    private suspend fun loadOnEngineThreadLocked(
        req: LoadRequest,
        expectedEpoch: Long = playbackEpoch.get(),
        forcePermissionPrompt: Boolean = false,
        deferErrorOnHttpFailure: Boolean = false,
    ): Boolean {
        if (isReleased || playbackEpoch.get() != expectedEpoch) return true
        if (!RustEngine.ensureInitialized(context)) {
            releasePlaybackWakeLock()
            _state.value = PlatformPlaybackState.Error("Hi-Res Engine native library not available")
            return false
        }

        val wantsUsbExclusive = shouldUseUsbExclusiveForCurrentRoute() && !usbFallbackForCurrentTrack
        val hadActiveUsb = usbDirectActive || lifecycleManager.hasUsbExclusiveActive()
        if (!wantsUsbExclusive && hadActiveUsb) {
            releaseUsbAndShutdownLocked()
            if (!RustEngine.ensureInitialized(context)) {
                _state.value = PlatformPlaybackState.Error("Hi-Res Engine native library not available")
                return false
            }
        }

        val negotiated = UsbFormatNegotiator.negotiate(
            url = req.url,
            actualFormat = _formatInfo.value,
            cachedFormat = lookupCachedFormat(req.url),
            hintFormat = req.metadata?.formatHint,
            dsdMode = FlickEngineToggles.dsdMode,
            resamplerTargetRateHz = FlickEngineToggles.resamplerTargetRate,
            usbBitDepthOverride = FlickEngineToggles.usbBitDepth,
        )
        val preferredUsbKey = AudioOutputSettings.preferredUsbDacKey(storage).ifBlank { null }
        val preferredDeviceId = AudioOutputSettings.preferredOutputDeviceId(storage).ifBlank { null }

        val acquiredUsb = if (wantsUsbExclusive) {
            preparedUsbFormat = negotiated
            AppLog.usb(
                AppLog.Level.INFO,
                TAG,
                "Negotiated USB format: ${negotiated.sampleRate}Hz/${negotiated.bitDepth}bit/${negotiated.channels}ch (dop=${negotiated.isDop}, nativeDsd=${negotiated.isNativeDsd})",
                "preferredUsbKey=${preferredUsbKey ?: "auto"}, preferredDev=${preferredDeviceId ?: "auto"}",
            )
            lifecycleManager.acquireUsbDeviceForPlayback(
                sampleRate = negotiated.sampleRate,
                bitDepth = negotiated.bitDepth,
                channels = negotiated.channels,
                isDop = negotiated.isDop,
                isNativeDsd = negotiated.isNativeDsd,
                forcePermissionPrompt = forcePermissionPrompt,
                preferredUsbKey = preferredUsbKey,
            )
        } else {
            lifecycleManager.releaseUsbDevice(shutdownEngine = false)
            false
        }

        if (!acquiredUsb) {
            // 未插 USB、未授权、关闭独占或本曲已回退：确保直通彻底关闭，并在 API 34+ 尝试系统 Bit-Perfect Mixer。
            RustEngine.setDirectUsbLockEnabled(false)
            RustEngine.setDirectUsbEnabled(false)
            RustEngine.clearDirectUsbPlayback()
            val bpOk = lifecycleManager.applySystemBitPerfectFallback(
                sampleRate = negotiated.sampleRate,
                bitDepth = negotiated.bitDepth,
                channels = negotiated.channels,
                preferredDeviceId = preferredDeviceId,
            )
            if (wantsUsbExclusive) {
                AppLog.usb(
                    AppLog.Level.WARN,
                    TAG,
                    "USB exclusive not acquired; using AAudio/system path (api34BitPerfect=$bpOk)",
                )
            }
        }

        var ok = openTrackInRustLocked(req)
        var effectiveAcquiredUsb = acquiredUsb
        if (!ok && acquiredUsb) {
            // 若挑剔 DAC 在 UAC2 独占打开失败，立刻释放 USB 并尝试系统 Bit-Perfect Mixer / 回退 AAudio。
            Log.w(TAG, "USB exclusive open failed; releasing USB and falling back to AAudio cleanly")
            AppLog.usb(AppLog.Level.WARN, TAG, "USB exclusive open failed; releasing USB and retrying on AAudio")
            usbFallbackForCurrentTrack = true
            effectiveAcquiredUsb = false
            releaseUsbAndShutdownLocked()
            if (RustEngine.ensureInitialized(context)) {
                RustEngine.setDirectUsbLockEnabled(false)
                RustEngine.setDirectUsbEnabled(false)
                RustEngine.clearDirectUsbPlayback()
                lifecycleManager.applySystemBitPerfectFallback(
                    sampleRate = negotiated.sampleRate,
                    bitDepth = negotiated.bitDepth,
                    channels = negotiated.channels,
                    preferredDeviceId = preferredDeviceId,
                )
                ok = openTrackInRustLocked(req)
            }
        }

        if (!ok) {
            if (effectiveAcquiredUsb || lifecycleManager.hasUsbExclusiveActive()) {
                releaseUsbAndShutdownLocked()
            }
            val isHttp = req.url.startsWith("http://", ignoreCase = true) ||
                req.url.startsWith("https://", ignoreCase = true)
            if (deferErrorOnHttpFailure && isHttp) {
                return false
            }
            releasePlaybackWakeLock()
            _state.value = PlatformPlaybackState.Error("Failed to open source in Hi-Res engine: ${req.url}")
            return false
        } else {
            finalizeOpenedTrackLocked(
                req = req,
                expectedEpoch = expectedEpoch,
                acquiredUsb = effectiveAcquiredUsb,
                negotiated = negotiated,
                preferredDeviceId = preferredDeviceId,
            )
            return true
        }
    }

    private fun finalizeOpenedTrackLocked(
        req: LoadRequest,
        expectedEpoch: Long,
        acquiredUsb: Boolean,
        negotiated: UsbNegotiatedFormat,
        preferredDeviceId: String?,
    ) {
        val directNow = syncUsbDirectActiveFromEngine()
        // ⚠️ 严禁在此处同步因 `!directNow` 就释放 USB fd：
        // `nativePlay` / `nativePlayUrl` 在 Rust 侧是异步探测与打开 UAC2 等时流的，
        // 刚返回 true 时 `isRustDirectUsbSessionActive()` 往往尚未置位；
        // 立即关 fd 会把正在握手中的 USB 会话直接杀掉。改为异步延迟确认。
        if (acquiredUsb && !directNow) {
            scheduleUsbActivationVerification(
                expectedEpoch = expectedEpoch,
                negotiated = negotiated,
                preferredDeviceId = preferredDeviceId,
            )
        }
        replayEngineStateLocked(directActive = directNow)
        if (req.startPositionMs > 0L) {
            seekTracker.request(req.startPositionMs, engineReady = false, origin = SeekOrigin.START_POSITION)
        } else {
            // openTrackInRustLocked 会重置原生引擎队列；若不触发 start seek 回排，必须清掉旧的排队标记，
            // 避免 nativeCrossfadeReady / queuedMediaIds 残留旧曲目状态。
            queueEpoch.incrementAndGet()
            hasQueuedNext = false
            lastQueuedNext = null
            queuedMediaIds.clear()
        }
    }

    /**
     * 异步核验 Rust 是否真的进入了 UAC2 USB 直通会话。
     * 仅在进入 `Playing` 并经过稳定宽限期后仍未进入直通时，才认定 Rust 已静默回退到 AAudio，
     * 此时再释放空闲的 `UsbDeviceConnection` 并补上 API 34+ Bit-Perfect Mixer。
     */
    private fun scheduleUsbActivationVerification(
        expectedEpoch: Long,
        negotiated: UsbNegotiatedFormat,
        preferredDeviceId: String?,
    ) {
        usbVerifyJob?.cancel()
        usbVerifyJob = scope.launch {
            var waitedMs = 0L
            var playingObservedMs = 0L
            while (!isReleased && playbackEpoch.get() == expectedEpoch && !pauseOrStopRequested) {
                if (syncUsbDirectActiveFromEngine()) {
                    return@launch
                }
                val st = _state.value
                if (st == PlatformPlaybackState.Paused ||
                    st == PlatformPlaybackState.Idle ||
                    st == PlatformPlaybackState.Ended ||
                    st is PlatformPlaybackState.Error
                ) {
                    return@launch
                }
                if (st == PlatformPlaybackState.Playing) {
                    playingObservedMs += USB_ACTIVATION_POLL_MS
                    if (playingObservedMs >= USB_ACTIVATION_PLAYING_GRACE_MS) {
                        break
                    }
                }
                if (waitedMs >= USB_ACTIVATION_MAX_WAIT_MS && st == PlatformPlaybackState.Playing) {
                    break
                }
                if (waitedMs >= USB_ACTIVATION_MAX_WAIT_MS * 2) {
                    return@launch
                }
                delay(USB_ACTIVATION_POLL_MS)
                waitedMs += USB_ACTIVATION_POLL_MS
            }
            if (isReleased || playbackEpoch.get() != expectedEpoch || pauseOrStopRequested) return@launch
            // 若在 Buffering 期间已收到真实 FormatChanged 且与预协商格式不一致，先用真实格式重试一次 USB 独占，
            // 避免首曲因预估采样率偏差而直接放弃 UAC2 回退 AAudio。
            val latestInfo = _formatInfo.value
            val currentReq = lastLoadRequest
            if (latestInfo != null &&
                currentReq != null &&
                !formatRebindAttempted &&
                !usbFallbackForCurrentTrack &&
                shouldUseUsbExclusiveForCurrentRoute() &&
                lifecycleManager.hasConnectedUsbAudioDevice() &&
                lifecycleManager.hasPermissionForConnectedUsbAudioDevice()
            ) {
                val actualNegotiated = UsbFormatNegotiator.negotiate(
                    url = currentReq.url,
                    actualFormat = latestInfo,
                    cachedFormat = null,
                    hintFormat = currentReq.metadata?.formatHint,
                    dsdMode = FlickEngineToggles.dsdMode,
                    resamplerTargetRateHz = FlickEngineToggles.resamplerTargetRate,
                    usbBitDepthOverride = FlickEngineToggles.usbBitDepth,
                )
                if (actualNegotiated != preparedUsbFormat) {
                    formatRebindAttempted = true
                    rebindCurrentTrack(
                        forcePermissionPrompt = false,
                        tearDownBeforeLoad = true,
                        reason = "verify_format_mismatch(${preparedUsbFormat?.sampleRate}->${actualNegotiated.sampleRate}Hz)",
                    )
                    return@launch
                }
            }
            withContext(RustEngine.engineDispatcher) {
                if (isReleased || playbackEpoch.get() != expectedEpoch || pauseOrStopRequested) return@withContext
                if (!syncUsbDirectActiveFromEngine() && lifecycleManager.hasUsbExclusiveActive()) {
                    AppLog.usb(
                        AppLog.Level.WARN,
                        TAG,
                        "USB activation verification timed out without direct session; falling back to AAudio/Bit-Perfect Mixer",
                        "waitedMs=$waitedMs, playingObservedMs=$playingObservedMs",
                    )
                    usbFallbackForCurrentTrack = true
                    lifecycleManager.releaseUsbRegistrationIfFallback()
                    lifecycleManager.applySystemBitPerfectFallback(
                        sampleRate = negotiated.sampleRate,
                        bitDepth = negotiated.bitDepth,
                        channels = negotiated.channels,
                        preferredDeviceId = preferredDeviceId,
                    )
                    applyUsbVolumeAndHardwareOptionsLocked(directActive = false, verifyClockIfEnabled = false)
                }
            }
        }
    }

    private fun openTrackInRustLocked(req: LoadRequest): Boolean {
        val isHttp = req.url.startsWith("http://", ignoreCase = true) ||
            req.url.startsWith("https://", ignoreCase = true)
        val cachedPath = if (isHttp) {
            val cacheKey = req.metadata?.cacheKey?.takeIf { it.isNotBlank() } ?: req.url
            localizer.cachedPath(cacheKey)
        } else {
            req.url
        }
        return if (cachedPath != null) {
            RustEngine.play(cachedPath)
        } else {
            RustEngine.playUrl(req.url, req.headers)
        }
    }

    private fun replayEngineStateLocked(directActive: Boolean = syncUsbDirectActiveFromEngine()) {
        applyUsbVolumeAndHardwareOptionsLocked(directActive = directActive, verifyClockIfEnabled = directActive)
        lastPlaybackSpeed?.let { RustEngine.setPlaybackSpeed(it) }
        lastCrossfadeConfig?.let { RustEngine.setCrossfade(it.first, it.second / 1000f) }
        lastAudioEffectConfig?.let { applyAudioEffectLocked(it) }
        RustEngine.setDsdOutputMode(FlickEngineToggles.dsdMode)
    }

    /**
     * 统一在 `engineDispatcher` 上同步软件音量与 UAC2 硬件音量/静音/时钟校验。
     * 确保：
     * - 自动硬件音量模式且 DAC 支持 Feature Unit 时，软件音量固定 1.0（位完美）由硬件音量控制；
     * - 固定满音量模式时，软件与硬件均推至 1.0；
     * - 退出直通或回退 AAudio 时，立刻恢复用户软件音量，绝不残留 1.0 满音量。
     */
    private fun applyUsbVolumeAndHardwareOptionsLocked(
        directActive: Boolean,
        verifyClockIfEnabled: Boolean,
    ) {
        val hwStatus = if (directActive) RustEngine.getDirectUsbHardwareStatus() else null
        val plan = resolveUsbVolumePlan(
            usbDirectActive = directActive,
            userVolume = currentVolume,
            duckGain = lifecycleManager.currentDuckGain,
            volumeMode = FlickEngineToggles.usbVolumeMode,
            hardwareVolumeSupported = hwStatus?.hardwareVolumeSupported == true,
            hardwareMuteEnabled = FlickEngineToggles.usbHardwareMute,
        )
        RustEngine.setVolume(plan.softwareVolume)
        plan.hardwareMute?.let { RustEngine.setDirectUsbHardwareMute(it) }
        plan.hardwareVolume?.let { RustEngine.setDirectUsbHardwareVolume(it) }
        if (directActive && verifyClockIfEnabled && FlickEngineToggles.usbVerifyClock) {
            val verified = RustEngine.verifyDirectUsbHardwareVolume()
            Log.d(TAG, "USB hardware clock/volume verify=$verified (mode=${FlickEngineToggles.usbVolumeMode})")
            AppLog.usb(
                if (verified) AppLog.Level.INFO else AppLog.Level.WARN,
                TAG,
                "USB volume/clock verify=$verified (mode=${FlickEngineToggles.usbVolumeMode}, swVol=${plan.softwareVolume}, hwVol=${plan.hardwareVolume ?: "n/a"}, hwMute=${plan.hardwareMute})",
            )
        }
    }

    private fun onUsbHardwareOptionsChanged() {
        if (isReleased) return
        val current = _state.value
        val activeNow = current == PlatformPlaybackState.Playing || current == PlatformPlaybackState.Buffering
        val directNow = usbDirectActive
        val prevBits = preparedUsbFormat?.bitDepth
        val newBitPref = FlickEngineToggles.usbBitDepth
        val bitDepthChanged = directNow &&
            activeNow &&
            prevBits != null &&
            ((newBitPref > 0 && prevBits != newBitPref) ||
                (newBitPref == 0 && _formatInfo.value?.bitDepth != null && prevBits != _formatInfo.value?.bitDepth))
        if (bitDepthChanged) {
            formatRebindAttempted = false
            rebindCurrentTrack(
                forcePermissionPrompt = false,
                tearDownBeforeLoad = true,
                reason = "usb_bit_depth_changed($prevBits->$newBitPref)",
            )
            return
        }
        scope.launch(RustEngine.engineDispatcher) {
            if (!isReleased) {
                applyUsbVolumeAndHardwareOptionsLocked(
                    directActive = syncUsbDirectActiveFromEngine(),
                    verifyClockIfEnabled = true,
                )
            }
        }
    }

    /**
     * 统一代次保护的重绑入口（权限刚授予、真实采样率/位深变化、首选 DAC 切换、UAC2 传输失败回退共用）。
     * 绝不跳过 `loadWithFallback`，绝不绕过 `playbackEpoch` 或在已暂停时误起播。
     */
    private fun rebindCurrentTrack(
        forcePermissionPrompt: Boolean,
        tearDownBeforeLoad: Boolean,
        reason: String,
    ) {
        if (isReleased || pauseOrStopRequested) return
        val req = lastLoadRequest ?: return
        val resumePos = currentResumePositionMs(req.startPositionMs)
        val epoch = playbackEpoch.incrementAndGet()
        usbVerifyJob?.cancel()
        settledEndReleaseJob?.cancel()
        needsReloadOnPlay = false
        audioRouteDirtyWhilePaused = false
        lastLoadStartPosMs = resumePos
        awaitingFreshProgress = true
        _state.value = PlatformPlaybackState.Buffering
        acquirePlaybackWakeLock()
        Log.i(TAG, "Rebinding current track ($reason) at ${resumePos}ms")
        AppLog.usb(AppLog.Level.INFO, TAG, "Rebinding track ($reason) at ${resumePos}ms (tearDown=$tearDownBeforeLoad, forcePrompt=$forcePermissionPrompt)")
        scope.launch {
            if (!isReleased && playbackEpoch.get() == epoch && !pauseOrStopRequested) {
                loadWithFallback(
                    req = req.copy(startPositionMs = resumePos),
                    expectedEpoch = epoch,
                    forcePermissionPrompt = forcePermissionPrompt,
                    tearDownBeforeLoad = tearDownBeforeLoad,
                )
            }
        }
    }

    private fun releaseUsbAndShutdownLocked() {
        usbDirectActive = false
        lifecycleManager.clearSystemBitPerfectFallback()
        // 先在 releaseUsbDevice 内部停 Rust / 等 UAC2 会话退出 / shutdownEngine，最后再关闭 USB fd。
        lifecycleManager.releaseUsbDevice(shutdownEngine = true)
    }

    private fun currentResumePositionMs(fallbackMs: Long): Long =
        maxOf(_positionMs.value, lastReportedEnginePositionMs, fallbackMs).coerceAtLeast(0L)

    override fun play() {
        if (isReleased) return
        settledEndReleaseJob?.cancel()
        pendingResumeAfterPermission = false
        if (!lifecycleManager.requestAudioFocus()) {
            Log.w(TAG, "Cannot start playback: Audio focus denied by Android system")
            releasePlaybackWakeLock()
            _state.value = PlatformPlaybackState.Error("音频焦点被其他应用占用，无法开始播放")
            return
        }
        pauseOrStopRequested = false
        val currentState = _state.value
        val req = lastLoadRequest
        if (req != null) acquirePlaybackWakeLock()

        // ⚠️ PlaybackMediaLoader 在 platform.load() 结束后紧接着就会调用 platform.play()；
        // 若 load() 正在 Buffering 进行中且路由未脏，此时绝不能因为 Rust 还没置位 usbDirectActive
        // 就再次触发全量重载（此前会导致每切一首歌都双加载、重复弹 USB 权限框与音频抽风）。
        if (currentState == PlatformPlaybackState.Buffering &&
            !needsReloadOnPlay &&
            !audioRouteDirtyWhilePaused &&
            RustEngine.isEngineInitialized
        ) {
            return
        }

        val wantsUsbExclusive = shouldUseUsbExclusiveForCurrentRoute()
        val directNow = syncUsbDirectActiveFromEngine()
        val isRestartFromEnd = currentState == PlatformPlaybackState.Ended || currentState == PlatformPlaybackState.Idle
        val needsUsbReacquire = wantsUsbExclusive &&
            !directNow &&
            !usbFallbackForCurrentTrack &&
            !lifecycleManager.hasUsbExclusiveActive() &&
            lifecycleManager.hasConnectedUsbAudioDevice()
        val shouldReload = isRestartFromEnd ||
            needsReloadOnPlay ||
            audioRouteDirtyWhilePaused ||
            !RustEngine.isEngineInitialized ||
            needsUsbReacquire ||
            (!wantsUsbExclusive && (directNow || lifecycleManager.hasUsbExclusiveActive()))

        if (shouldReload && req != null) {
            val resumePos = if (currentState == PlatformPlaybackState.Ended) {
                0L
            } else {
                currentResumePositionMs(req.startPositionMs)
            }
            val epoch = playbackEpoch.incrementAndGet()
            usbVerifyJob?.cancel()
            needsReloadOnPlay = false
            audioRouteDirtyWhilePaused = false
            formatRebindAttempted = false
            usbRouteRebindAttempted = false
            usbFallbackForCurrentTrack = false
            lastLoadStartPosMs = resumePos
            awaitingFreshProgress = true
            _state.value = PlatformPlaybackState.Buffering
            scope.launch {
                if (!isReleased && playbackEpoch.get() == epoch) {
                    loadWithFallback(
                        req = req.copy(startPositionMs = resumePos),
                        expectedEpoch = epoch,
                        forcePermissionPrompt = true,
                    )
                }
            }
            return
        }

        audioRouteDirtyWhilePaused = false
        if (currentState == PlatformPlaybackState.Playing) {
            return
        }
        val resumeEpoch = playbackEpoch.get()
        scope.launch {
            val resumed = withContext(RustEngine.engineDispatcher) {
                if (isReleased || playbackEpoch.get() != resumeEpoch) return@withContext true
                RustEngine.resume()
            }
            if (!resumed && req != null && !isReleased && playbackEpoch.get() == resumeEpoch) {
                // Oboe / AAudio 流在长时间暂停后可能已失效；自动重装出声而不是静默无声。
                val resumePos = currentResumePositionMs(req.startPositionMs)
                lastLoadStartPosMs = resumePos
                awaitingFreshProgress = true
                _state.value = PlatformPlaybackState.Buffering
                loadWithFallback(req.copy(startPositionMs = resumePos), resumeEpoch, forcePermissionPrompt = false)
            }
        }
    }

    override fun pause() {
        lifecycleManager.abandonAudioFocus()
        pauseInternal(
            releaseUsb = isUsbExclusiveEnabled() || usbDirectActive || lifecycleManager.hasUsbExclusiveActive(),
            forceShutdownOnRouteChange = false,
        )
    }

    /** 耳机拔出或 USB 断连触发的硬件暂停：不污染用户手势标记。 */
    internal fun pauseForHardwareDisconnect() {
        lifecycleManager.abandonAudioFocus()
        pauseInternal(
            releaseUsb = isUsbExclusiveEnabled() || usbDirectActive || lifecycleManager.hasUsbExclusiveActive(),
            forceShutdownOnRouteChange = true,
        )
    }

    private fun pauseInternal(releaseUsb: Boolean, forceShutdownOnRouteChange: Boolean) {
        settledEndReleaseJob?.cancel()
        usbVerifyJob?.cancel()
        pendingResumeAfterPermission = false
        pauseOrStopRequested = true
        val epoch = playbackEpoch.incrementAndGet()
        val resumePos = currentResumePositionMs(0L)
        lastLoadRequest = lastLoadRequest?.copy(startPositionMs = resumePos)
        _positionMs.value = resumePos
        _state.value = PlatformPlaybackState.Paused
        releasePlaybackWakeLock()

        val tearDown = releaseUsb || forceShutdownOnRouteChange
        if (tearDown) {
            needsReloadOnPlay = true
            // 引擎即将 shutdown，Rust 侧已排队的下一首会被一并销毁；
            // 必须清掉旧队列快照，防止蓝牙/USB 重连续播时 seekTracker 盲目回排断开前可能已过期的 URL。
            queueEpoch.incrementAndGet()
            lastQueuedNext = null
            queuedMediaIds.clear()
            hasQueuedNext = false
        }
        AppLog.usb(
            AppLog.Level.INFO,
            TAG,
            "pauseInternal(releaseUsb=$releaseUsb, forceShutdown=$forceShutdownOnRouteChange, tearDown=$tearDown, pos=${resumePos}ms)",
        )
        lifecycleManager.clearSystemBitPerfectFallback()
        scope.launch(RustEngine.engineDispatcher) {
            if (playbackEpoch.get() != epoch) return@launch
            if (tearDown) {
                releaseUsbAndShutdownLocked()
            } else {
                RustEngine.pause()
            }
        }
    }

    internal fun onUsbAudioDisconnected(shouldPause: Boolean, deviceName: String? = null) {
        audioRouteDirtyWhilePaused = true
        usbRouteRebindAttempted = false
        pendingResumeAfterPermission = false
        usbVerifyJob?.cancel()
        val activePlayback = shouldPause ||
            _state.value == PlatformPlaybackState.Playing ||
            _state.value == PlatformPlaybackState.Buffering
        AppLog.usb(
            AppLog.Level.INFO,
            TAG,
            "onUsbAudioDisconnected(dev=${deviceName ?: "unknown"}, activePlayback=$activePlayback, usbDirect=$usbDirectActive)",
        )
        // USB 拔出的广播 / AudioDeviceCallback 都在主线程；onUsbAudioDetached 内的
        // releaseUsbDevice() 可能同步等待 native UAC2 会话停止（最长 2s）。放到引擎线程串行执行，
        // 避免卡住主线程（进而拖慢 UI 与依赖主线程恢复的 provider 响应）。
        if (activePlayback) {
            lifecycleManager.abandonAudioFocus()
            pauseInternal(releaseUsb = true, forceShutdownOnRouteChange = true)
            scope.launch(RustEngine.engineDispatcher) {
                lifecycleManager.onUsbAudioDetached(deviceName, shutdownEngine = false)
            }
        } else if (lifecycleManager.hasUsbExclusiveActive() || syncUsbDirectActiveFromEngine()) {
            val epoch = playbackEpoch.incrementAndGet()
            needsReloadOnPlay = true
            scope.launch(RustEngine.engineDispatcher) {
                if (!isReleased && playbackEpoch.get() == epoch) {
                    usbDirectActive = false
                    lifecycleManager.onUsbAudioDetached(deviceName, shutdownEngine = true)
                } else {
                    lifecycleManager.onUsbAudioDetached(deviceName, shutdownEngine = false)
                }
            }
        } else {
            scope.launch(RustEngine.engineDispatcher) {
                lifecycleManager.onUsbAudioDetached(deviceName, shutdownEngine = false)
            }
        }
    }

    internal fun onUsbAudioRouteChanged() {
        audioRouteDirtyWhilePaused = true
        if (isReleased || pauseOrStopRequested || !shouldUseUsbExclusiveForCurrentRoute()) return
        if (syncUsbDirectActiveFromEngine() || lifecycleManager.hasUsbExclusiveActive()) return
        val current = _state.value
        if (current != PlatformPlaybackState.Playing && current != PlatformPlaybackState.Buffering) return
        if (!lifecycleManager.hasConnectedUsbAudioDevice()) return
        if (!lifecycleManager.hasPermissionForConnectedUsbAudioDevice()) {
            lifecycleManager.requestPermissionForConnectedUsbAudioDevice(forcePrompt = false)
            return
        }
        rebindActivePlaybackToUsbIfNeeded()
    }

    internal fun onUsbDeviceAttachedFromIntent(device: UsbDevice) {
        if (isReleased || !shouldUseUsbExclusiveForCurrentRoute()) return
        audioRouteDirtyWhilePaused = true
        usbRouteRebindAttempted = false
        formatRebindAttempted = false
        usbFallbackForCurrentTrack = false
        val hasPermission = lifecycleManager.onUsbDeviceAttachedFromIntent(device)
        val current = _state.value
        if (hasPermission &&
            !usbDirectActive &&
            !pauseOrStopRequested &&
            (current == PlatformPlaybackState.Playing || current == PlatformPlaybackState.Buffering)
        ) {
            rebindActivePlaybackToUsbIfNeeded()
        }
    }

    private fun rebindActivePlaybackToUsbIfNeeded() {
        if (usbRouteRebindAttempted || pauseOrStopRequested) return
        if (lastLoadRequest == null) return
        usbRouteRebindAttempted = true
        rebindCurrentTrack(
            forcePermissionPrompt = false,
            tearDownBeforeLoad = true,
            reason = "usb_route_connected",
        )
    }

    internal fun onUsbExclusiveModeChanged(enabled: Boolean) {
        if (isReleased) return
        AppLog.usb(AppLog.Level.INFO, TAG, "USB exclusive mode toggled -> $enabled (state=${_state.value})")
        usbVerifyJob?.cancel()
        pendingResumeAfterPermission = false
        val epoch = playbackEpoch.incrementAndGet()
        if (enabled) {
            lifecycleManager.resetPermissionAttempts()
        }
        formatRebindAttempted = false
        usbRouteRebindAttempted = false
        usbFallbackForCurrentTrack = false
        val current = _state.value
        val req = lastLoadRequest
        val pos = currentResumePositionMs(0L)
        if ((current == PlatformPlaybackState.Playing || current == PlatformPlaybackState.Buffering) &&
            req != null &&
            !pauseOrStopRequested
        ) {
            lastLoadStartPosMs = pos
            awaitingFreshProgress = true
            _state.value = PlatformPlaybackState.Buffering
            scope.launch {
                if (isReleased || playbackEpoch.get() != epoch || pauseOrStopRequested) return@launch
                loadWithFallback(
                    req = req.copy(startPositionMs = pos),
                    expectedEpoch = epoch,
                    forcePermissionPrompt = enabled,
                    tearDownBeforeLoad = true,
                )
            }
        } else {
            if (current == PlatformPlaybackState.Paused && req != null) {
                lastLoadRequest = req.copy(startPositionMs = pos)
                needsReloadOnPlay = true
            }
            scope.launch(RustEngine.engineDispatcher) {
                if (isReleased || playbackEpoch.get() != epoch) return@launch
                releaseUsbAndShutdownLocked()
                RustEngine.setDirectUsbEnabled(enabled && shouldUseUsbExclusiveForCurrentRoute())
            }
        }
    }

    internal fun releaseUsbIfIdle() {
        if (isReleased) return
        val current = _state.value
        if (current == PlatformPlaybackState.Playing || current == PlatformPlaybackState.Buffering) return
        usbVerifyJob?.cancel()
        releasePlaybackWakeLock()
        if (current == PlatformPlaybackState.Paused) {
            val pos = currentResumePositionMs(0L)
            lastLoadRequest = lastLoadRequest?.copy(startPositionMs = pos)
            needsReloadOnPlay = true
        }
        lifecycleManager.clearSystemBitPerfectFallback()
        val epoch = playbackEpoch.get()
        if (lifecycleManager.hasUsbExclusiveActive() || syncUsbDirectActiveFromEngine()) {
            AppLog.usb(AppLog.Level.INFO, TAG, "releaseUsbIfIdle: scheduling USB release (state=$current, epoch=$epoch)")
            // 放到 engineDispatcher 串行执行，避免在主线程/Service Binder 线程阻塞 2s waitDirectUsbSessionStopped。
            // 执行前复核代次与状态，避免误杀刚发起的新播放。
            scope.launch(RustEngine.engineDispatcher) {
                val nowState = _state.value
                if (!isReleased && playbackEpoch.get() == epoch && nowState != PlatformPlaybackState.Playing && nowState != PlatformPlaybackState.Buffering) {
                    releaseUsbAndShutdownLocked()
                }
            }
        }
    }

    override fun seekTo(positionMs: Long) {
        val duration = _durationMs.value
        val clamped = if (duration > 0L) positionMs.coerceIn(0L, duration) else positionMs.coerceAtLeast(0L)
        val isReady = _state.value == PlatformPlaybackState.Playing || _state.value == PlatformPlaybackState.Paused
        seekTracker.request(clamped, isReady)
        _positionMs.value = clamped
    }

    override fun stop() {
        settledEndReleaseJob?.cancel()
        usbVerifyJob?.cancel()
        pendingResumeAfterPermission = false
        pauseOrStopRequested = true
        val epoch = playbackEpoch.incrementAndGet()
        seekTracker.cancel()
        awaitingFreshProgress = false
        queueEpoch.incrementAndGet()
        lastQueuedNext = null
        queuedMediaIds.clear()
        hasQueuedNext = false
        lifecycleManager.clearSystemBitPerfectFallback()
        lifecycleManager.abandonAudioFocus()
        lastLoadRequest = lastLoadRequest?.copy(startPositionMs = 0L)
        lastReportedEnginePositionMs = 0L
        needsReloadOnPlay = true
        _positionMs.value = 0L
        _state.value = PlatformPlaybackState.Idle
        releasePlaybackWakeLock()
        scope.launch(RustEngine.engineDispatcher) {
            if (playbackEpoch.get() != epoch) return@launch
            if (isUsbExclusiveEnabled() || usbDirectActive || lifecycleManager.hasUsbExclusiveActive()) {
                releaseUsbAndShutdownLocked()
            } else {
                RustEngine.stop()
            }
        }
    }

    override fun release() {
        isReleased = true
        pauseOrStopRequested = true
        pendingResumeAfterPermission = false
        playbackEpoch.incrementAndGet()
        settledEndReleaseJob?.cancel()
        usbVerifyJob?.cancel()
        RustEngine.setUsbHardwareOptionsChangedListener(null)
        scope.cancel()
        eventJob = null
        seekTracker.cancel()
        awaitingFreshProgress = false
        queueEpoch.incrementAndGet()
        lastQueuedNext = null
        queuedMediaIds.clear()
        hasQueuedNext = false
        usbDirectActive = false
        releasePlaybackWakeLock()
        // 严格顺序：先停底层 USB 会话并关闭引擎，确保 Rust 等时传输线程完全退出后，再关闭 Java UsbDeviceConnection fd。
        lifecycleManager.releaseUsbDevice(shutdownEngine = true)
        lifecycleManager.stopListening()
        RustEngine.setVipLicense("")
        _state.value = PlatformPlaybackState.Idle
    }

    private fun applyEffectiveVolume() {
        scope.launch(RustEngine.engineDispatcher) {
            if (!isReleased) {
                applyUsbVolumeAndHardwareOptionsLocked(
                    directActive = syncUsbDirectActiveFromEngine(),
                    verifyClockIfEnabled = false,
                )
            }
        }
    }

    override fun setVolume(volume: Float) {
        currentVolume = volume.coerceIn(0f, 1f)
        applyEffectiveVolume()
    }

    override fun reloadAudioFocusPolicy() {
        lifecycleManager.reloadAudioFocusConfig()
    }

    override fun getVolume(): Float = currentVolume

    override fun applyAudioEffect(config: AudioEffectConfig) {
        lastAudioEffectConfig = config
        if (!RustEngine.isAvailable) return

        scope.launch(RustEngine.engineDispatcher) {
            applyAudioEffectLocked(config)
        }
    }

    private fun applyAudioEffectLocked(config: AudioEffectConfig) {
        val peq = if (config.enabled) {
            FlickPeqMapper.peqPlan(
                config.equalizer,
                config.tone,
                supportsFilterTypes = RustEngine.supportsFilterTypes,
            )
        } else {
            FlickPeqMapper.PeqPlan.EMPTY
        }
        RustEngine.setEqualizerV3(peq.active, peq.freqsHz, peq.gainsDb, peq.qs, peq.types)
        val fx = if (config.enabled) {
            FlickPeqMapper.fxPlan(config.mixer, normalizedFx = RustEngine.supportsSpatialAndConvolver)
        } else {
            FlickPeqMapper.FxPlan.OFF
        }
        RustEngine.setFx(
            enabled = fx.enabled,
            balance = fx.balance,
            damp = fx.damp,
            filterHz = fx.filterHz,
            delayMs = fx.delayMs,
            size = fx.size,
            mix = fx.mix,
            feedback = fx.feedback,
            width = fx.width,
        )
        if (RustEngine.supportsSpatialAndConvolver) {
            val conv = FlickPeqMapper.convolverPlan(config.convolver, config.enabled)
            RustEngine.setConvolver(
                enabled = conv.enabled,
                irPath = conv.irPath,
                mix = conv.mix,
                gainDb = conv.gainDb,
                normalize = conv.normalize,
            )
            val sp = FlickPeqMapper.spatialPlan(config.spatial, config.enabled)
            RustEngine.setSpatial(
                surroundEnabled = sp.surroundEnabled,
                surroundIntensity = sp.surroundIntensity,
                surroundRotationSpeed = sp.surroundRotationSpeed,
                panoramicEnabled = sp.panoramicEnabled,
                panoramicIntensity = sp.panoramicIntensity,
                panoramicAzimuth = sp.panoramicAzimuth,
                panoramicElevation = sp.panoramicElevation,
                crossfeedEnabled = sp.crossfeedEnabled,
                crossfeedLowCutHz = sp.crossfeedLowCutHz,
                crossfeedHighCutHz = sp.crossfeedHighCutHz,
                crossfeedAttenuationDb = sp.crossfeedAttenuationDb,
            )
        }
        if (RustEngine.supportsUpmixer) {
            val up = FlickPeqMapper.upmixerPlan(config.spatial, config.enabled)
            RustEngine.setUpmixer(
                enabled = up.enabled,
                layout = up.layout,
                stretch = up.stretch,
                quality = up.quality,
                mix = up.mix,
            )
        }
    }
}
