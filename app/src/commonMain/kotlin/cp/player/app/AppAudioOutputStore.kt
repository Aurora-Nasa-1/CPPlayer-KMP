package cp.player.app

import cp.player.app.platform.desktopPlatform
import cp.player.app.platform.isAndroidPlatform
import cp.player.core.MusicBackend
import cp.player.core.monitor.AppLog
import cp.player.core.playback.AudioDeviceProfile
import cp.player.core.playback.AudioDeviceProfileStore
import cp.player.core.playback.AudioEffectConfig
import cp.player.core.playback.AudioOutputDevice
import cp.player.core.playback.AudioOutputEvent
import cp.player.core.playback.AudioOutputMonitor
import cp.player.core.playback.AudioOutputSettings
import cp.player.core.playback.AudioSignalPath
import cp.player.core.playback.BluetoothCodecInfo
import cp.player.core.playback.FlickEngineToggles
import cp.player.core.playback.NoOpAudioOutputMonitor
import cp.player.core.playback.PlaybackController
import cp.player.core.playback.ReplayGainConfig
import cp.player.core.playback.buildAudioSignalPath
import cp.player.core.playback.createAudioOutputMonitor
import cp.player.core.util.PlatformContext
import cp.player.core.util.SettingsStorage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.concurrent.Volatile

/**
 * 本地输出设备（Preferred Device）、蓝牙策略、按设备音频档案（Per-Device Profile）、
 * ReplayGain 2.0、歌词延迟补偿、音量安全上限与真实信号路径的集中控制器（从 [AppModel] 拆出）。
 */
internal class AppAudioOutputStore(
    private val settingsProvider: () -> SettingsStorage,
    private val backendProvider: () -> MusicBackend,
    private val scope: CoroutineScope,
    private val audioEffectProvider: () -> AudioEffectConfig,
    private val applyAudioEffect: (AudioEffectConfig) -> Unit,
    private val isAndroidExclusiveActive: () -> Boolean,
) {
    private val settings: SettingsStorage get() = settingsProvider()
    private val playback: PlaybackController get() = backendProvider().playbackController

    @Volatile
    private var monitor: AudioOutputMonitor = NoOpAudioOutputMonitor
    private var eventJob: Job? = null
    private var mirrorJob: Job? = null
    @Volatile
    private var globalEffectBaseline: AudioEffectConfig? = null
    @Volatile
    private var activeProfileKey: String? = null

    private val _devices = MutableStateFlow<List<AudioOutputDevice>>(emptyList())
    val devicesFlow: StateFlow<List<AudioOutputDevice>> = _devices.asStateFlow()

    private val _activeDevice = MutableStateFlow<AudioOutputDevice?>(null)
    val activeDeviceFlow: StateFlow<AudioOutputDevice?> = _activeDevice.asStateFlow()

    private val _bluetoothCodec = MutableStateFlow<BluetoothCodecInfo?>(null)
    val bluetoothCodecFlow: StateFlow<BluetoothCodecInfo?> = _bluetoothCodec.asStateFlow()

    private val _preferredDeviceId = MutableStateFlow(AudioOutputSettings.preferredOutputDeviceId(settings))
    val preferredDeviceIdFlow: StateFlow<String> = _preferredDeviceId.asStateFlow()

    private val _profiles = MutableStateFlow(AudioDeviceProfileStore.readAll(settings))
    val profilesFlow: StateFlow<List<AudioDeviceProfile>> = _profiles.asStateFlow()

    private val _btAutoResume = MutableStateFlow(AudioOutputSettings.btAutoResume(settings))
    val btAutoResumeFlow: StateFlow<Boolean> = _btAutoResume.asStateFlow()

    private val _btPauseOnDisconnect = MutableStateFlow(AudioOutputSettings.btPauseOnDisconnect(settings))
    val btPauseOnDisconnectFlow: StateFlow<Boolean> = _btPauseOnDisconnect.asStateFlow()

    private val _btFallbackMute = MutableStateFlow(AudioOutputSettings.btFallbackMute(settings))
    val btFallbackMuteFlow: StateFlow<Boolean> = _btFallbackMute.asStateFlow()

    private val _btAvoidExclusive = MutableStateFlow(AudioOutputSettings.btAvoidExclusive(settings))
    val btAvoidExclusiveFlow: StateFlow<Boolean> = _btAvoidExclusive.asStateFlow()

    private val _btKeepAliveSilenceMs = MutableStateFlow(AudioOutputSettings.btKeepAliveSilenceMs(settings))
    val btKeepAliveSilenceMsFlow: StateFlow<Int> = _btKeepAliveSilenceMs.asStateFlow()

    private val _lyricLatencyOffsetMs = MutableStateFlow(AudioOutputSettings.lyricLatencyOffsetMs(settings))
    val lyricLatencyOffsetMsFlow: StateFlow<Int> = _lyricLatencyOffsetMs.asStateFlow()

    private val _volumeRampOnSwitch = MutableStateFlow(AudioOutputSettings.volumeRampOnSwitch(settings))
    val volumeRampOnSwitchFlow: StateFlow<Boolean> = _volumeRampOnSwitch.asStateFlow()

    private val _maxSafeVolumePercent = MutableStateFlow(AudioOutputSettings.maxSafeVolumePercent(settings))
    val maxSafeVolumePercentFlow: StateFlow<Int> = _maxSafeVolumePercent.asStateFlow()

    private val _deviceProfileAutoApply = MutableStateFlow(AudioOutputSettings.deviceProfileAutoApply(settings))
    val deviceProfileAutoApplyFlow: StateFlow<Boolean> = _deviceProfileAutoApply.asStateFlow()

    private val _replayGainConfig = MutableStateFlow(ReplayGainConfig.read(settings))
    val replayGainConfigFlow: StateFlow<ReplayGainConfig> = _replayGainConfig.asStateFlow()

    /** 启动输出设备与蓝牙监听器（幂等）。 */
    fun attachPlatform(platformContext: PlatformContext) {
        val next = runCatching { createAudioOutputMonitor(platformContext) }
            .getOrDefault(NoOpAudioOutputMonitor)
        if (next === monitor) {
            monitor.refresh()
            return
        }
        monitor.stop()
        eventJob?.cancel()
        mirrorJob?.cancel()
        monitor = next
        monitor.start()

        mirrorJob = scope.launch {
            launch { monitor.devices.collect { _devices.value = it } }
            launch { monitor.activeDevice.collect { _activeDevice.value = it } }
            launch { monitor.bluetoothCodec.collect { _bluetoothCodec.value = it } }
            launch { monitor.preferredDeviceId.collect { _preferredDeviceId.value = it } }
        }
        eventJob = scope.launch {
            monitor.events.collect(::handleOutputEvent)
        }
        syncToController()
    }

    /** 将当前输出策略 / ReplayGain / 延迟偏移 / 音量上限全量同步到播放控制器。 */
    fun syncToController() {
        runCatching {
            playback.setMaxSafeVolumePercent(_maxSafeVolumePercent.value)
            playback.setReplayGainConfig(_replayGainConfig.value)
            val active = _activeDevice.value
            val matchedProfile = if (_deviceProfileAutoApply.value) {
                AudioDeviceProfileStore.resolveForDevice(active, _profiles.value)
            } else {
                null
            }
            val effOffset = matchedProfile?.lyricLatencyOffsetMs ?: _lyricLatencyOffsetMs.value
            playback.setLyricLatencyOffsetMs(effOffset)
            playback.setDeviceMaxVolumeLimit(matchedProfile?.maxVolumeLimit ?: 1.0f)
            val pref = _preferredDeviceId.value
            if (pref.isNotEmpty()) playback.setPreferredOutputDevice(pref)
        }
    }

    fun refreshDevices() {
        monitor.refresh()
    }

    fun setPreferredOutputDevice(deviceId: String) {
        val trimmed = deviceId.trim()
        AudioOutputSettings.setPreferredOutputDeviceId(settings, trimmed)
        _preferredDeviceId.value = trimmed
        monitor.setPreferredDevice(trimmed)
        runCatching { playback.setPreferredOutputDevice(trimmed) }
    }

    // ---- 蓝牙行为开关 ----

    fun setBtAutoResume(enabled: Boolean) {
        settings.putString(AudioOutputSettings.KEY_BT_AUTO_RESUME, enabled.toString())
        _btAutoResume.value = enabled
    }

    fun setBtPauseOnDisconnect(enabled: Boolean) {
        settings.putString(AudioOutputSettings.KEY_BT_PAUSE_ON_DISCONNECT, enabled.toString())
        _btPauseOnDisconnect.value = enabled
    }

    fun setBtFallbackMute(enabled: Boolean) {
        settings.putString(AudioOutputSettings.KEY_BT_FALLBACK_MUTE, enabled.toString())
        _btFallbackMute.value = enabled
    }

    fun setBtAvoidExclusive(enabled: Boolean) {
        settings.putString(AudioOutputSettings.KEY_BT_AVOID_EXCLUSIVE, enabled.toString())
        _btAvoidExclusive.value = enabled
        runCatching { playback.reloadEngine() }
    }

    fun setBtKeepAliveSilenceMs(ms: Int) {
        val clamped = ms.coerceIn(
            AudioOutputSettings.MIN_KEEP_ALIVE_SILENCE_MS,
            AudioOutputSettings.MAX_KEEP_ALIVE_SILENCE_MS,
        )
        settings.putString(AudioOutputSettings.KEY_BT_KEEP_ALIVE_SILENCE_MS, clamped.toString())
        _btKeepAliveSilenceMs.value = clamped
    }

    // ---- 延迟补偿与音量安全 ----

    fun setLyricLatencyOffsetMs(ms: Int) {
        val clamped = ms.coerceIn(
            AudioOutputSettings.MIN_LYRIC_LATENCY_OFFSET_MS,
            AudioOutputSettings.MAX_LYRIC_LATENCY_OFFSET_MS,
        )
        settings.putString(AudioOutputSettings.KEY_LYRIC_LATENCY_OFFSET_MS, clamped.toString())
        _lyricLatencyOffsetMs.value = clamped
        val matched = if (_deviceProfileAutoApply.value) {
            AudioDeviceProfileStore.resolveForDevice(_activeDevice.value, _profiles.value)
        } else {
            null
        }
        if (matched == null) {
            runCatching { playback.setLyricLatencyOffsetMs(clamped) }
        }
    }

    fun setVolumeRampOnSwitch(enabled: Boolean) {
        settings.putString(AudioOutputSettings.KEY_VOLUME_RAMP_ON_SWITCH, enabled.toString())
        _volumeRampOnSwitch.value = enabled
    }

    fun setMaxSafeVolumePercent(percent: Int) {
        val clamped = percent.coerceIn(
            AudioOutputSettings.MIN_SAFE_VOLUME_PERCENT,
            AudioOutputSettings.MAX_SAFE_VOLUME_PERCENT,
        )
        settings.putString(AudioOutputSettings.KEY_MAX_SAFE_VOLUME_PERCENT, clamped.toString())
        _maxSafeVolumePercent.value = clamped
        runCatching { playback.setMaxSafeVolumePercent(clamped) }
    }

    fun setDeviceProfileAutoApply(enabled: Boolean) {
        settings.putString(AudioOutputSettings.KEY_DEVICE_PROFILE_AUTO_APPLY, enabled.toString())
        _deviceProfileAutoApply.value = enabled
        syncToController()
    }

    // ---- ReplayGain 2.0 ----

    fun setReplayGainConfig(config: ReplayGainConfig) {
        val normalized = config.copy(
            preampDb = config.preampDb.coerceIn(
                AudioOutputSettings.REPLAYGAIN_GAIN_MIN_DB,
                AudioOutputSettings.REPLAYGAIN_GAIN_MAX_DB,
            ),
            fallbackDb = config.fallbackDb.coerceIn(
                AudioOutputSettings.REPLAYGAIN_GAIN_MIN_DB,
                AudioOutputSettings.REPLAYGAIN_GAIN_MAX_DB,
            ),
        )
        ReplayGainConfig.write(settings, normalized)
        _replayGainConfig.value = normalized
        runCatching { playback.setReplayGainConfig(normalized) }
    }

    // ---- 按设备档案 CRUD ----

    fun saveProfile(profile: AudioDeviceProfile) {
        _profiles.value = AudioDeviceProfileStore.upsert(settings, profile)
        if (_deviceProfileAutoApply.value) {
            val active = _activeDevice.value
            if (active != null && AudioDeviceProfileStore.resolveForDevice(active, listOf(profile)) != null) {
                applyMatchedProfile(profile, ramp = false)
            }
        }
    }

    fun removeProfile(deviceKey: String) {
        _profiles.value = AudioDeviceProfileStore.remove(settings, deviceKey)
        if (activeProfileKey == deviceKey) {
            activeProfileKey = null
            globalEffectBaseline?.let {
                applyAudioEffect(it)
                globalEffectBaseline = null
            }
            syncToController()
        }
    }

    fun captureCurrentDeviceProfile(): AudioDeviceProfile? {
        val device = _activeDevice.value ?: return null
        val captured = AudioDeviceProfile.captureFrom(
            device = device,
            currentEffect = audioEffectProvider(),
            currentVolume = playback.currentVolume,
            lyricOffsetMs = _lyricLatencyOffsetMs.value,
        )
        saveProfile(captured)
        return captured
    }

    fun applySuggestedProfileForActiveDevice(): AudioDeviceProfile? {
        val device = _activeDevice.value ?: return null
        val suggested = AudioDeviceProfile.suggestedFor(device)
        saveProfile(suggested)
        return suggested
    }

    // ---- 事件联动 ----

    private fun handleOutputEvent(event: AudioOutputEvent) {
        when (event) {
            is AudioOutputEvent.ActiveDeviceChanged -> onActiveDeviceChanged(event.previous, event.current)
            is AudioOutputEvent.DeviceDisconnected -> {
                if (event.device.isBluetooth && _activeDevice.value?.isBluetooth != true) {
                    if (_btPauseOnDisconnect.value && playback.state.value.isPlaying) {
                        AppLog.i(
                            AppLog.Category.AUDIO,
                            "AppAudioOutputStore",
                            "Pausing playback on Bluetooth DeviceDisconnected: ${event.device.name}",
                            "active=${_activeDevice.value?.type}:${_activeDevice.value?.name}",
                        )
                        runCatching { playback.pause() }
                    }
                    if (_btFallbackMute.value) {
                        runCatching { playback.setVolume(0f) }
                    }
                }
            }
            is AudioOutputEvent.DeviceConnected -> {
                if (event.device.isBluetooth && _btAutoResume.value && !playback.state.value.isPlaying &&
                    playback.state.value.currentTrack != null
                ) {
                    AppLog.i(
                        AppLog.Category.AUDIO,
                        "AppAudioOutputStore",
                        "Auto-resuming playback on Bluetooth DeviceConnected: ${event.device.name}",
                    )
                    runCatching { playback.resume() }
                }
            }
            is AudioOutputEvent.BluetoothCodecChanged -> Unit
        }
    }

    private fun onActiveDeviceChanged(previous: AudioOutputDevice?, current: AudioOutputDevice?) {
        // 先记住旧设备的独立音量（如果已绑档案）
        if (previous != null) {
            val prevProfile = AudioDeviceProfileStore.resolveForDevice(previous, _profiles.value)
            if (prevProfile != null) {
                val updated = prevProfile.copy(savedVolume = playback.currentVolume.coerceIn(0f, 1f))
                _profiles.value = AudioDeviceProfileStore.upsert(settings, updated)
            }
        }

        // 蓝牙断开回退到非蓝牙设备时保护
        if (previous?.isBluetooth == true && current?.isBluetooth != true) {
            if (_btPauseOnDisconnect.value && playback.state.value.isPlaying) {
                AppLog.i(
                    AppLog.Category.AUDIO,
                    "AppAudioOutputStore",
                    "Pausing playback on ActiveDeviceChanged: ${previous.type}:${previous.name} -> ${current?.type}:${current?.name}",
                )
                runCatching { playback.pause() }
            }
            if (_btFallbackMute.value) {
                runCatching { playback.setVolume(0f) }
            }
        }

        // 桌面端切换蓝牙状态时触发重新评估独占回避
        if (!isAndroidPlatform() && previous?.isBluetooth != current?.isBluetooth && _btAvoidExclusive.value) {
            runCatching { playback.reloadEngine() }
        }

        val matched = if (_deviceProfileAutoApply.value) {
            AudioDeviceProfileStore.resolveForDevice(current, _profiles.value)
        } else {
            null
        }
        if (matched != null) {
            applyMatchedProfile(matched, ramp = _volumeRampOnSwitch.value || matched.keepAliveSilenceMs > 0)
        } else {
            // 回到未绑定设备：恢复切走前的全局音效基线
            if (activeProfileKey != null) {
                activeProfileKey = null
                globalEffectBaseline?.let {
                    applyAudioEffect(it)
                    globalEffectBaseline = null
                }
            }
            runCatching {
                playback.setDeviceMaxVolumeLimit(1.0f)
                playback.setLyricLatencyOffsetMs(_lyricLatencyOffsetMs.value)
                playback.setReplayGainConfig(_replayGainConfig.value)
            }
        }
    }

    private fun applyMatchedProfile(profile: AudioDeviceProfile, ramp: Boolean) {
        if (activeProfileKey == null && profile.autoApplyEffect) {
            globalEffectBaseline = audioEffectProvider()
        }
        activeProfileKey = profile.deviceKey

        if (profile.autoApplyEffect) {
            val base = globalEffectBaseline ?: audioEffectProvider()
            val nextEffect = profile.applyToEffectConfig(base)
            applyAudioEffect(nextEffect)
        }
        runCatching {
            playback.setDeviceMaxVolumeLimit(profile.maxVolumeLimit)
            playback.setLyricLatencyOffsetMs(profile.lyricLatencyOffsetMs)
            profile.replayGainModeOverride?.let { overrideMode ->
                playback.setReplayGainConfig(_replayGainConfig.value.copy(mode = overrideMode))
            }
            profile.savedVolume?.let { playback.setVolume(it) }
            val wakeMs = maxOf(
                if (ramp) 260 else 0,
                profile.keepAliveSilenceMs,
                if (_activeDevice.value?.isBluetooth == true) _btKeepAliveSilenceMs.value else 0,
            )
            if (wakeMs > 0 && playback.state.value.isPlaying) {
                playback.applyVolumeRamp(wakeMs.toLong())
            }
        }
    }

    /** 构建当前实时信号路径快照（供设置页/诊断卡展示）。 */
    fun currentSignalPath(): AudioSignalPath {
        val state = playback.state.value
        val isAndroid = isAndroidPlatform()
        val engineName = when {
            !isAndroid && desktopPlatform() == "wasm" -> "Web Audio"
            !isAndroid -> "FlickEngine"
            isAndroidExclusiveActive() -> "FlickEngine (Android)"
            else -> "Media3 ExoPlayer"
        }
        return buildAudioSignalPath(
            formatInfo = state.formatInfo,
            engineName = engineName,
            isExclusive = runCatching { playback.supportsExclusiveAudio }.getOrDefault(false),
            isUsbDirect = runCatching { playback.isUsbDirectActive }.getOrDefault(false),
            isBitPerfectMixer = runCatching { playback.isBitPerfectMixerActive }.getOrDefault(false),
            activeDevice = _activeDevice.value,
            effectConfig = audioEffectProvider(),
            resamplerTargetRateHz = FlickEngineToggles.resamplerTargetRate,
            resamplerAlgorithm = FlickEngineToggles.resamplerAlgorithm,
            dsdMode = FlickEngineToggles.dsdMode,
            usbBitDepthOverride = FlickEngineToggles.usbBitDepth,
            usbClockVerified = runCatching { playback.usbHardwareStatus?.clockVerified }.getOrNull(),
            replayGainDb = runCatching { playback.activeReplayGainDb }.getOrDefault(0f),
        )
    }
}
