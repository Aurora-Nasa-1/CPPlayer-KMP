package cp.player.core.playback.flick

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.content.ContextCompat
import cp.player.core.monitor.AppLog
import cp.player.core.license.VipLicenseManager
import cp.player.core.playback.AudioEffectCapabilities
import cp.player.core.playback.AudioEffectConfig
import cp.player.core.playback.AudioFormatInfo
import cp.player.core.playback.Media3PlatformPlayer
import cp.player.core.playback.NativeTrackTransition
import cp.player.core.playback.PlatformPlaybackState
import cp.player.core.playback.PlatformPlayer
import cp.player.core.playback.PlaybackMetadata
import cp.player.core.playback.PlaybackSessionSettings
import cp.player.core.playback.SeekFailure
import cp.player.core.playback.UsbReconnectStateMachine
import cp.player.core.util.SettingsStorage
import cp.player.core.util.defaultSettingsStorage
import cp.player.engine.RustEngine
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
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * 手机端播放引擎类型。
 */
enum class AndroidPlayerEngineType {
    /** 标准系统引擎（基于 AndroidX Media3 ExoPlayer），网络流鲁棒性高，兼容性好。 */
    STANDARD_MEDIA3,

    /**
     * 高级发烧引擎（基于 Rust Oboe / AAudio + Symphonia + 按需 UAC2 USB 独占 + DSD 软解）。
     * 适合用于后续「VIP / 发烧友 Hi-Res 专业版」付费特权功能。
     */
    HIRES_FLICK,
}

/**
 * 播放器引擎管理器，支持动态切换标准 Media3 (ExoPlayer) 与 Flick Hi-Res 引擎。
 */
object FlickEngineManager {
    private const val TAG = "FlickEngineManager"

    /** 检查当前设备与安装包是否支持 Flick Hi-Res 原生引擎 */
    val isHiResEngineSupported: Boolean
        get() = RustEngine.isAvailable

    private var activeDynamicPlayer: DynamicAndroidPlatformPlayer? = null
    /** 冷启动通过 USB_DEVICE_ATTACHED 拉起 Activity 时缓存设备，待播放器与权限广播接收器就绪后补发。 */
    @Volatile
    private var pendingAttachedUsbDevice: UsbDevice? = null

    /**
     * 根据偏好设置与底层可用性创建对应的平台播放器（返回支持动态热切换的路由代理）。
     */
    fun createPlayer(
        context: Context,
        preferredEngine: AndroidPlayerEngineType? = null,
        storage: SettingsStorage = defaultSettingsStorage(),
    ): PlatformPlayer {
        val player = DynamicAndroidPlatformPlayer(context, storage, preferredEngine)
        activeDynamicPlayer = player
        val pendingDevice = pendingAttachedUsbDevice
        pendingAttachedUsbDevice = null
        if (pendingDevice != null) {
            player.onUsbDeviceAttachedFromIntent(pendingDevice)
        }
        return player
    }

    /** 主动通知当前播放器重载/热切换引擎 */
    fun notifyEngineChanged() {
        activeDynamicPlayer?.checkAndSwitchEngine(force = true)
    }

    /** 切换 Android USB 独占模式时通知当前播放器即时重绑或释放 USB 声卡。 */
    fun notifyUsbExclusiveChanged(enabled: Boolean) {
        activeDynamicPlayer?.onUsbExclusiveModeChanged(enabled)
    }

    /** 若当前不在播放中，立即释放 USB 独占（供 Service 退出或划掉任务卡片时兜底调用）。 */
    fun releaseUsbIfIdle() {
        activeDynamicPlayer?.releaseUsbIfIdle()
    }

    /**
     * 处理 `MainActivity` 从系统 `USB_DEVICE_ATTACHED` 选择器接收到的接入 Intent。
     * 确保开启 Flick + USB 独占时在入口第一时间检查并主动弹出 `UsbManager.requestPermission` 授权框。
     */
    fun handleUsbDeviceAttachedIntent(context: Context, intent: Intent?) {
        if (intent?.action != UsbManager.ACTION_USB_DEVICE_ATTACHED) return
        val device = AndroidAudioLifecycleManager.extractUsbDevice(intent) ?: return
        if (!AndroidAudioLifecycleManager.isUsbAudioDevice(device)) return

        val dynamic = activeDynamicPlayer
        if (dynamic != null) {
            dynamic.onUsbDeviceAttachedFromIntent(device)
            return
        }

        val storage = defaultSettingsStorage()
        val wantsFlick = storage.getString(PlaybackSessionSettings.KEY_AUDIO_ENGINE) ==
            PlaybackSessionSettings.ENGINE_FLICK_HIRES
        if (!wantsFlick ||
            !VipLicenseManager.isVipActive ||
            !isHiResEngineSupported ||
            !PlaybackSessionSettings.androidUsbExclusive(storage)
        ) {
            return
        }
        // 播放器与 usbPermissionReceiver 尚未注册：先缓存设备，避免冷启动时申请权限导致广播丢失。
        pendingAttachedUsbDevice = device
        Log.d(TAG, "Deferred USB_DEVICE_ATTACHED handling until player initializes (${device.productName})")
        AppLog.usb(AppLog.Level.INFO, TAG, "Deferred USB_DEVICE_ATTACHED until player ready ('${device.productName ?: device.deviceName}')")
    }
}

/**
 * 安卓端动态切换代理播放器：在标准 ExoPlayer 与发烧 FlickEngine 之间无缝热切换，
 * 并统一承担「USB 音频断开后 3 秒重连自动恢复播放」（跨引擎、跨 USB 独占开关一致生效）。
 */
internal class DynamicAndroidPlatformPlayer(
    private val context: Context,
    private val storage: SettingsStorage,
    private val preferredEngine: AndroidPlayerEngineType?,
) : PlatformPlayer {

    companion object {
        private const val TAG = "DynamicAndroidPlatformPlayer"
        private const val USB_RECONNECT_SETTLE_MS = 480L
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val usbReconnectStateMachine = UsbReconnectStateMachine()
    private var usbAutoResumeJob: Job? = null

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

    override val supportsExclusiveAudio: Boolean
        get() = activePlayer.supportsExclusiveAudio

    override val audioEffectCapabilities: AudioEffectCapabilities
        get() = activePlayer.audioEffectCapabilities

    /** Used during the initial route decision as well as during subsequent loads. */
    @Volatile private var drmPinned = false
    private var currentEngineType: AndroidPlayerEngineType = resolveDesiredEngine()
    private var activePlayer: PlatformPlayer = createUnderlyingPlayer(currentEngineType)
    private var forwardJob: Job? = null

    private var lastVolume: Float = 1.0f
    private var lastEffectConfig: AudioEffectConfig? = null
    private var lastPlaybackSpeed: Float? = null
    private var lastPlaybackPitch: Float? = null
    private var lastCrossfade: Pair<Boolean, Long>? = null

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private var usbReceiverRegistered = false
    private var audioDeviceCallbackRegistered = false

    private val usbHardwareReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            when (intent?.action) {
                AudioManager.ACTION_AUDIO_BECOMING_NOISY -> {
                    val current = activePlayer
                    // 独占接管 USB DAC 时剥离内核 snd-usb-audio 会触发系统广播 BECOMING_NOISY；
                    // 若目标 USB 声卡仍在总线上物理连接，这是自触发事件而非拔线，必须忽略！
                    if (current is FlickPlatformPlayer && current.isSelfInducedBecomingNoisy()) {
                        Log.d(TAG, "Ignoring self-induced ACTION_AUDIO_BECOMING_NOISY during USB exclusive claim/stream")
                        AppLog.usb(AppLog.Level.DEBUG, TAG, "Ignored self-induced ACTION_AUDIO_BECOMING_NOISY (USB still on bus)")
                        return
                    }
                    AppLog.usb(AppLog.Level.INFO, TAG, "ACTION_AUDIO_BECOMING_NOISY received; pausing for hardware disconnect")
                    usbReconnectStateMachine.onBecomingNoisy()
                    if (current is FlickPlatformPlayer) {
                        current.pauseForHardwareDisconnect()
                    }
                }
                UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    val device = AndroidAudioLifecycleManager.extractUsbDevice(intent) ?: return
                    if (AndroidAudioLifecycleManager.isUsbAudioDevice(device)) {
                        AppLog.usb(AppLog.Level.INFO, TAG, "ACTION_USB_DEVICE_DETACHED: '${device.productName ?: device.deviceName}'")
                        handleUsbAudioDisconnected(device.deviceName)
                    }
                }
                UsbManager.ACTION_USB_DEVICE_ATTACHED -> {
                    val device = AndroidAudioLifecycleManager.extractUsbDevice(intent) ?: return
                    if (AndroidAudioLifecycleManager.isUsbAudioDevice(device)) {
                        AppLog.usb(AppLog.Level.INFO, TAG, "ACTION_USB_DEVICE_ATTACHED: '${device.productName ?: device.deviceName}'")
                        handleUsbAudioConnected()
                    }
                }
            }
        }
    }

    private val audioDeviceCallback: AudioDeviceCallback? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            object : AudioDeviceCallback() {
                override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
                    if (removedDevices?.any(::isUsbAudioDeviceInfo) == true) {
                        val current = activePlayer
                        // 剥离 snd-usb-audio 时 AudioManager 会移除 ALSA USB 设备，但 USB 总线上设备仍在。
                        if (current is FlickPlatformPlayer && current.isSelfInducedUsbRemoval()) {
                            Log.d(TAG, "Ignoring self-induced onAudioDevicesRemoved during USB exclusive claim")
                            AppLog.usb(AppLog.Level.DEBUG, TAG, "Ignored self-induced onAudioDevicesRemoved (snd-usb-audio unbound)")
                            return
                        }
                        AppLog.usb(AppLog.Level.INFO, TAG, "AudioDeviceCallback: USB audio output removed")
                        handleUsbAudioDisconnected()
                    }
                }

                override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
                    if (addedDevices?.any(::isUsbAudioDeviceInfo) == true) {
                        val current = activePlayer
                        // 刚释放 USB 独占后内核重新绑定 snd-usb-audio 触发的回添，不是用户插回新设备。
                        if (current is FlickPlatformPlayer && current.isRecentSelfRelease()) {
                            Log.d(TAG, "Ignoring self-induced onAudioDevicesAdded after USB exclusive release")
                            AppLog.usb(AppLog.Level.DEBUG, TAG, "Ignored self-induced onAudioDevicesAdded (post-release rebind)")
                            return
                        }
                        AppLog.usb(AppLog.Level.INFO, TAG, "AudioDeviceCallback: USB audio output added")
                        handleUsbAudioConnected()
                    }
                }
            }
        } else {
            null
        }

    override val supportsPlaybackSpeed: Boolean get() = activePlayer.supportsPlaybackSpeed
    override val playbackSpeed: Float get() = activePlayer.playbackSpeed
    override val supportsPlaybackPitch: Boolean get() = activePlayer.supportsPlaybackPitch
    override val playbackPitch: Float get() = activePlayer.playbackPitch
    override val supportsNativeCrossfade: Boolean get() = activePlayer.supportsNativeCrossfade
    override val nativeCrossfadeReady: Boolean get() = activePlayer.nativeCrossfadeReady
    override val supportsGaplessQueue: Boolean get() = activePlayer.supportsGaplessQueue
    private val _nativeTrackTransitions = MutableStateFlow<NativeTrackTransition?>(null)
    override val nativeTrackTransitions: StateFlow<NativeTrackTransition?> = _nativeTrackTransitions.asStateFlow()
    private val _nativeCrossfadeStartedEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 8)
    override val nativeCrossfadeStartedEvents: SharedFlow<Unit> = _nativeCrossfadeStartedEvents.asSharedFlow()
    override val supportsSeekableRemoteStreams: Boolean get() = activePlayer.supportsSeekableRemoteStreams
    /** 即使当前是 Flick，也能在 [loadDrm] 时强制切到 Media3，因此对上游声称可用。 */
    override val supportsDrm: Boolean get() = true

    init {
        bindUnderlyingPlayer(activePlayer)
        registerUsbMonitors()
        syncUsbAttachEntryPoint()
        scope.launch {
            VipLicenseManager.licenseState.map { it.isActivated }.distinctUntilChanged().collect { active ->
                if (active) {
                    checkAndSwitchEngine()
                } else if (currentEngineType == AndroidPlayerEngineType.HIRES_FLICK) {
                    switchEngine(AndroidPlayerEngineType.STANDARD_MEDIA3)
                }
                syncUsbAttachEntryPoint()
            }
        }
    }

    private fun registerUsbMonitors() {
        val filter = IntentFilter().apply {
            addAction(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.registerReceiver(usbHardwareReceiver, filter, Context.RECEIVER_EXPORTED)
            } else {
                ContextCompat.registerReceiver(
                    context,
                    usbHardwareReceiver,
                    filter,
                    ContextCompat.RECEIVER_EXPORTED,
                )
            }
            usbReceiverRegistered = true
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && audioDeviceCallback != null) {
            runCatching {
                audioManager?.registerAudioDeviceCallback(audioDeviceCallback, mainHandler)
                audioDeviceCallbackRegistered = true
            }
        }
    }

    private fun unregisterUsbMonitors() {
        if (usbReceiverRegistered) {
            runCatching { context.unregisterReceiver(usbHardwareReceiver) }
            usbReceiverRegistered = false
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && audioDeviceCallbackRegistered && audioDeviceCallback != null) {
            runCatching { audioManager?.unregisterAudioDeviceCallback(audioDeviceCallback) }
            audioDeviceCallbackRegistered = false
        }
    }

    private fun handleUsbAudioDisconnected(deviceName: String? = null) {
        usbAutoResumeJob?.cancel()
        val autoResumeEnabled = PlaybackSessionSettings.androidUsbAutoResume(storage)
        val shouldPause = usbReconnectStateMachine.onUsbAudioDisconnected(autoResumeEnabled)
        AppLog.usb(
            AppLog.Level.INFO,
            TAG,
            "handleUsbAudioDisconnected(dev=${deviceName ?: "unknown"}, shouldPause=$shouldPause, autoResume=$autoResumeEnabled)",
        )
        val current = activePlayer
        if (current is FlickPlatformPlayer) {
            current.onUsbAudioDisconnected(shouldPause, deviceName)
        } else if (shouldPause) {
            current.pause()
        }
    }

    private fun handleUsbAudioConnected() {
        (activePlayer as? FlickPlatformPlayer)?.onUsbAudioRouteChanged()
        val autoResumeEnabled = PlaybackSessionSettings.androidUsbAutoResume(storage)
        if (!usbReconnectStateMachine.onUsbAudioConnected(autoResumeEnabled)) return

        usbAutoResumeJob?.cancel()
        usbAutoResumeJob = scope.launch {
            delay(USB_RECONNECT_SETTLE_MS)
            val currentState = _state.value
            if (currentState != PlatformPlaybackState.Playing &&
                currentState != PlatformPlaybackState.Buffering
            ) {
                val current = activePlayer
                if (current is FlickPlatformPlayer && current.requestUsbPermissionForPendingReconnect()) {
                    Log.i(TAG, "USB audio reconnected within 3s; awaiting USB permission before resuming on DAC")
                    AppLog.usb(AppLog.Level.INFO, TAG, "USB reconnected within 3s; awaiting permission before auto-resume")
                    return@launch
                }
                Log.i(TAG, "USB audio reconnected within 3s; resuming playback on $currentEngineType")
                AppLog.usb(AppLog.Level.INFO, TAG, "USB reconnected within 3s; auto-resuming on $currentEngineType")
                usbReconnectStateMachine.onPlayRequested()
                activePlayer.play()
            }
        }
    }

    private fun isUsbAudioDeviceInfo(info: AudioDeviceInfo): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return false
        return info.isSink && when (info.type) {
            AudioDeviceInfo.TYPE_USB_DEVICE,
            AudioDeviceInfo.TYPE_USB_ACCESSORY,
            AudioDeviceInfo.TYPE_USB_HEADSET -> true
            else -> false
        }
    }

    private fun resolveDesiredEngine(ignoreDrmPin: Boolean = false): AndroidPlayerEngineType {
        if (!ignoreDrmPin && drmPinned) return AndroidPlayerEngineType.STANDARD_MEDIA3
        val wantsFlick = preferredEngine?.let { it == AndroidPlayerEngineType.HIRES_FLICK }
            ?: (storage.getString(PlaybackSessionSettings.KEY_AUDIO_ENGINE) == PlaybackSessionSettings.ENGINE_FLICK_HIRES)
        return if (wantsFlick && VipLicenseManager.isVipActive && FlickEngineManager.isHiResEngineSupported) {
            AndroidPlayerEngineType.HIRES_FLICK
        } else {
            AndroidPlayerEngineType.STANDARD_MEDIA3
        }
    }

    private fun syncUsbAttachEntryPoint() {
        val enabled = resolveDesiredEngine(ignoreDrmPin = true) == AndroidPlayerEngineType.HIRES_FLICK &&
            PlaybackSessionSettings.androidUsbExclusive(storage)
        AndroidUsbComponentManager.syncUsbAttachEntryPoint(context, enabled)
    }

    private fun createUnderlyingPlayer(type: AndroidPlayerEngineType): PlatformPlayer {
        return if (type == AndroidPlayerEngineType.HIRES_FLICK) {
            if (FlickEngineManager.isHiResEngineSupported) {
                Log.i(TAG, "Active: FlickPlatformPlayer (Rust Oboe / AAudio / UAC2 USB)")
                AppLog.flick(AppLog.Level.INFO, TAG, "Creating FlickPlatformPlayer (Oboe/AAudio/UAC2 USB)")
                runCatching {
                    FlickPlatformPlayer(
                        context = context,
                        storage = storage,
                        onExternalFocusLoss = { usbReconnectStateMachine.onUserPauseOrStop(stopped = false) },
                        onUsbHardwareDisconnectDetected = { deviceName ->
                            mainHandler.post { handleUsbAudioDisconnected(deviceName) }
                        },
                    )
                }.getOrElse { err ->
                    Log.w(TAG, "FlickPlatformPlayer creation failed ($err), falling back to ExoPlayer.")
                    AppLog.flick(AppLog.Level.ERROR, TAG, "FlickPlatformPlayer creation failed; fallback to Media3", throwable = err)
                    Media3PlatformPlayer(context, storage)
                }
            } else {
                Log.w(TAG, "Flick Hi-Res Engine unavailable (.so missing). Falling back to ExoPlayer.")
                AppLog.flick(AppLog.Level.WARN, TAG, "Flick native library missing; fallback to Media3")
                Media3PlatformPlayer(context, storage)
            }
        } else {
            Log.i(TAG, "Active: Media3PlatformPlayer (ExoPlayer)")
            AppLog.i(AppLog.Category.PLAYBACK, TAG, "Creating Media3PlatformPlayer (ExoPlayer)")
            Media3PlatformPlayer(context, storage)
        }
    }

    private fun bindUnderlyingPlayer(player: PlatformPlayer) {
        forwardJob?.cancel()
        forwardJob = scope.launch {
            launch {
                player.state.collect { st ->
                    _state.value = st
                    usbReconnectStateMachine.onPlaybackStateChanged(st)
                    // 仅原生库不可用时才降级回 ExoPlayer；单曲解码错误或焦点占用不静默杀掉用户所选引擎。
                    if (st is PlatformPlaybackState.Error &&
                        currentEngineType == AndroidPlayerEngineType.HIRES_FLICK &&
                        st.message.contains("native library not available", ignoreCase = true)
                    ) {
                        Log.w(TAG, "FlickEngine native library unavailable (${st.message}). Failing over to ExoPlayer!")
                        switchEngine(AndroidPlayerEngineType.STANDARD_MEDIA3)
                    }
                }
            }
            launch { player.positionMs.collect { _positionMs.value = it } }
            launch { player.durationMs.collect { _durationMs.value = it } }
            launch { player.formatInfo.collect { _formatInfo.value = it } }
            launch { player.seekFailures.collect { _seekFailures.tryEmit(it) } }
            launch { player.nativeTrackTransitions.collect { _nativeTrackTransitions.value = it } }
            launch { player.nativeCrossfadeStartedEvents.collect { _nativeCrossfadeStartedEvents.tryEmit(Unit) } }
        }
        player.setVolume(lastVolume)
        lastEffectConfig?.let { player.applyAudioEffect(it) }
        lastPlaybackSpeed?.let { player.setPlaybackSpeed(it) }
        lastPlaybackPitch?.let { player.setPlaybackPitch(it) }
        lastCrossfade?.let { player.setNativeCrossfade(it.first, it.second) }
        val savedPreferred = cp.player.core.playback.AudioOutputSettings.preferredOutputDeviceId(storage)
        if (savedPreferred.isNotEmpty()) {
            player.setPreferredOutputDevice(savedPreferred)
        }
    }

    private fun switchEngine(target: AndroidPlayerEngineType) {
        if (target == currentEngineType) return
        Log.i(TAG, "Switching active engine from $currentEngineType to $target")
        AppLog.flick(AppLog.Level.INFO, TAG, "Switching engine: $currentEngineType -> $target")
        usbAutoResumeJob?.cancel()
        val oldPlayer = activePlayer
        try {
            oldPlayer.release()
        } catch (t: Throwable) {
            Log.w(TAG, "Error releasing old player: ${t.message}")
        }
        currentEngineType = target
        activePlayer = createUnderlyingPlayer(target)
        bindUnderlyingPlayer(activePlayer)
        syncUsbAttachEntryPoint()
    }

    fun checkAndSwitchEngine(force: Boolean = false) {
        val desired = resolveDesiredEngine()
        if (desired != currentEngineType || force) {
            Log.i(TAG, "Switching engine from $currentEngineType to $desired")
            AppLog.flick(AppLog.Level.INFO, TAG, "checkAndSwitchEngine(force=$force): $currentEngineType -> $desired")
            usbAutoResumeJob?.cancel()
            val oldPlayer = activePlayer
            try {
                oldPlayer.release()
            } catch (t: Throwable) {
                Log.w(TAG, "Error releasing player: ${t.message}")
            }
            currentEngineType = desired
            activePlayer = createUnderlyingPlayer(desired)
            bindUnderlyingPlayer(activePlayer)
        }
        syncUsbAttachEntryPoint()
    }

    fun onUsbExclusiveModeChanged(enabled: Boolean) {
        syncUsbAttachEntryPoint()
        (activePlayer as? FlickPlatformPlayer)?.onUsbExclusiveModeChanged(enabled)
    }

    fun releaseUsbIfIdle() {
        (activePlayer as? FlickPlatformPlayer)?.releaseUsbIfIdle()
    }

    fun onUsbDeviceAttachedFromIntent(device: UsbDevice) {
        if (resolveDesiredEngine(ignoreDrmPin = true) != AndroidPlayerEngineType.HIRES_FLICK) return
        if (!PlaybackSessionSettings.androidUsbExclusive(storage)) return
        checkAndSwitchEngine()
        (activePlayer as? FlickPlatformPlayer)?.onUsbDeviceAttachedFromIntent(device)
    }

    override suspend fun load(
        url: String,
        startPositionMs: Long,
        headers: Map<String, String>,
        metadata: PlaybackMetadata?,
    ) {
        drmPinned = false
        usbAutoResumeJob?.cancel()
        usbReconnectStateMachine.onTrackLoaded()
        checkAndSwitchEngine()
        activePlayer.load(url, startPositionMs, headers, metadata)
    }

    override suspend fun loadDrm(
        url: String,
        drm: cp.player.core.music.DrmPlaybackInfo,
        startPositionMs: Long,
        headers: Map<String, String>,
        metadata: PlaybackMetadata?,
    ) {
        drmPinned = true
        usbAutoResumeJob?.cancel()
        usbReconnectStateMachine.onTrackLoaded()
        if (currentEngineType != AndroidPlayerEngineType.STANDARD_MEDIA3) {
            switchEngine(AndroidPlayerEngineType.STANDARD_MEDIA3)
        }
        if (!activePlayer.supportsDrm) {
            throw UnsupportedOperationException("The active Android engine does not support DRM")
        }
        activePlayer.loadDrm(url, drm, startPositionMs, headers, metadata)
    }

    override fun play() {
        usbAutoResumeJob?.cancel()
        usbReconnectStateMachine.onPlayRequested()
        checkAndSwitchEngine()
        activePlayer.play()
    }

    override fun pause() {
        usbAutoResumeJob?.cancel()
        usbReconnectStateMachine.onUserPauseOrStop(stopped = false)
        activePlayer.pause()
    }

    override fun stop() {
        usbAutoResumeJob?.cancel()
        usbReconnectStateMachine.onUserPauseOrStop(stopped = true)
        activePlayer.stop()
    }

    override fun seekTo(positionMs: Long) {
        activePlayer.seekTo(positionMs)
    }

    override fun setVolume(volume: Float) {
        lastVolume = volume
        activePlayer.setVolume(volume)
    }

    override fun getVolume(): Float = activePlayer.getVolume()

    override fun release() {
        usbAutoResumeJob?.cancel()
        usbReconnectStateMachine.reset()
        unregisterUsbMonitors()
        scope.cancel()
        activePlayer.release()
    }

    override fun applyAudioEffect(config: AudioEffectConfig) {
        lastEffectConfig = config
        activePlayer.applyAudioEffect(config)
    }

    override fun setPlaybackSpeed(speed: Float) {
        lastPlaybackSpeed = speed
        activePlayer.setPlaybackSpeed(speed)
    }

    override fun setPlaybackPitch(pitch: Float) {
        lastPlaybackPitch = pitch
        activePlayer.setPlaybackPitch(pitch)
    }

    override fun setNativeCrossfade(enabled: Boolean, durationMs: Long) {
        lastCrossfade = enabled to durationMs
        activePlayer.setNativeCrossfade(enabled, durationMs)
    }

    override suspend fun queueNext(source: String, headers: Map<String, String>): Boolean =
        activePlayer.queueNext(source, headers)

    override suspend fun queueNext(mediaId: String, source: String, headers: Map<String, String>): Boolean =
        activePlayer.queueNext(mediaId, source, headers)

    override suspend fun queueNext(
        mediaId: String,
        source: String,
        headers: Map<String, String>,
        cacheKey: String?,
        metadata: PlaybackMetadata?,
    ): Boolean = activePlayer.queueNext(mediaId, source, headers, cacheKey, metadata)

    override fun reloadEngine() {
        checkAndSwitchEngine(force = true)
    }

    override fun reloadOutputRouting() {
        onUsbExclusiveModeChanged(PlaybackSessionSettings.androidUsbExclusive(storage))
    }

    override fun reloadAudioFocusPolicy() {
        activePlayer.reloadAudioFocusPolicy()
    }

    override fun releaseExclusiveAudioIfIdle() {
        releaseUsbIfIdle()
    }

    override val isUsbDirectActive: Boolean get() = activePlayer.isUsbDirectActive
    override val isBitPerfectMixerActive: Boolean get() = activePlayer.isBitPerfectMixerActive
    override val usbHardwareStatus: cp.player.core.playback.UsbHardwareStatus? get() = activePlayer.usbHardwareStatus

    override fun setPreferredOutputDevice(deviceId: String) {
        val trimmed = deviceId.trim()
        cp.player.core.playback.AudioOutputSettings.setPreferredOutputDeviceId(storage, trimmed)
        val monitor = cp.player.core.playback.AndroidAudioOutputMonitor.getOrCreate(context, storage)
        monitor.setPreferredDevice(trimmed)
        activePlayer.setPreferredOutputDevice(trimmed)
    }
}
