package cp.player.app

import androidx.compose.ui.input.key.KeyEvent
import cp.player.app.repository.MusicRepository
import cp.player.app.shortcut.ShortcutAction
import cp.player.app.shortcut.ShortcutBinding
import cp.player.app.shortcut.UNBOUND_SHORTCUT_MARKER
import cp.player.core.BackendResult
import cp.player.core.MusicBackend
import cp.player.core.api.LyricsSourceMode
import cp.player.core.playback.AndroidAudioFocusConfig
import cp.player.core.playback.AndroidAudioFocusSettings
import cp.player.core.playback.AudioEffectCapabilities
import cp.player.core.playback.AudioEffectConfig
import cp.player.core.playback.AudioEffectSettings
import cp.player.core.playback.AutoPlayCustomType
import cp.player.core.playback.AutoPlayMode
import cp.player.core.playback.EqualizerViewMode
import cp.player.core.playback.EqualizerWidthMode
import cp.player.core.playback.FadeConfig
import cp.player.core.playback.FadeSettings
import cp.player.core.playback.FlickEngineSettings
import cp.player.core.playback.FlickEngineToggles
import cp.player.core.playback.PlaybackController
import cp.player.core.playback.PlaybackSessionSettings
import cp.player.core.playback.PlaybackTempoPitch
import cp.player.core.playback.PlaybackTempoPitchConfig
import cp.player.core.playback.UserEqualizerPreset
import cp.player.core.provider.BackendProvider
import cp.player.core.util.SettingsStorage
import cp.player.core.util.runCatchingExceptCancellation
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.concurrent.Volatile

/**
 * 播放会话恢复、自动播放、输出内核/独占、音效、淡入淡出、音质、歌词源与桌面快捷键偏好（从 [AppModel] 拆出）。
 */
internal class AppPlaybackPrefsStore(
    private val settingsProvider: () -> SettingsStorage,
    private val backendProvider: () -> MusicBackend,
    private val scope: CoroutineScope,
    private val activeProvider: () -> BackendProvider?,
    private val musicRepositoryProvider: () -> MusicRepository,
    private val toMediaId: (String) -> String,
) {
    private val settings: SettingsStorage get() = settingsProvider()
    private val playback: PlaybackController get() = backendProvider().playbackController

    private companion object {
        const val KEY_PLAYBACK_QUALITY = "playback_quality"
        const val KEY_METERED_PLAYBACK_QUALITY = "playback_quality_metered"
        const val KEY_LISTEN_TOGETHER_ADD_NEXT = "listen_together_add_next"
        const val KEY_SHORTCUT_PREFIX = "shortcut_"
        const val KEY_KEYBOARD_SHORTCUTS_ENABLED = "keyboard_shortcuts_enabled"
    }

    // ---- 保留上次播放 & 自动播放 ----

    private val _keepLastPlayback = MutableStateFlow(keepLastPlayback())
    val keepLastPlaybackFlow: StateFlow<Boolean> = _keepLastPlayback.asStateFlow()

    fun keepLastPlayback(): Boolean =
        settings.getString(PlaybackSessionSettings.KEY_KEEP_LAST_PLAYBACK)?.toBooleanStrictOrNull()
            ?: PlaybackSessionSettings.DEFAULT_KEEP_LAST_PLAYBACK

    fun setKeepLastPlayback(enabled: Boolean) {
        settings.putString(PlaybackSessionSettings.KEY_KEEP_LAST_PLAYBACK, enabled.toString())
        if (!enabled) {
            settings.remove(PlaybackSessionSettings.KEY_LAST_SESSION)
            if (autoPlayMode() == AutoPlayMode.CONTINUE) setAutoPlayMode(AutoPlayMode.OFF)
        }
        _keepLastPlayback.value = enabled
    }

    private val _autoPlayMode = MutableStateFlow(autoPlayMode())
    val autoPlayModeFlow: StateFlow<AutoPlayMode> = _autoPlayMode.asStateFlow()

    fun autoPlayMode(): AutoPlayMode = PlaybackSessionSettings.autoPlayMode(settings)

    fun setAutoPlayMode(mode: AutoPlayMode) {
        settings.putString(PlaybackSessionSettings.KEY_AUTO_PLAY_MODE, mode.storageKey)
        if (mode == AutoPlayMode.CONTINUE && !keepLastPlayback()) setKeepLastPlayback(true)
        _autoPlayMode.value = mode
    }

    private val _autoPlayCustomType = MutableStateFlow(autoPlayCustomType())
    val autoPlayCustomTypeFlow: StateFlow<AutoPlayCustomType> = _autoPlayCustomType.asStateFlow()
    fun autoPlayCustomType(): AutoPlayCustomType = PlaybackSessionSettings.autoPlayCustomType(settings)

    private val _autoPlayCustomId = MutableStateFlow(autoPlayCustomId())
    val autoPlayCustomIdFlow: StateFlow<String> = _autoPlayCustomId.asStateFlow()
    fun autoPlayCustomId(): String = PlaybackSessionSettings.autoPlayCustomId(settings)

    private val _autoPlayCustomTitle = MutableStateFlow(autoPlayCustomTitle())
    val autoPlayCustomTitleFlow: StateFlow<String> = _autoPlayCustomTitle.asStateFlow()
    fun autoPlayCustomTitle(): String = PlaybackSessionSettings.autoPlayCustomTitle(settings)

    fun setAutoPlayCustomTarget(type: AutoPlayCustomType, id: String, title: String) {
        settings.putString(PlaybackSessionSettings.KEY_AUTO_PLAY_CUSTOM_TYPE, type.storageKey)
        settings.putString(PlaybackSessionSettings.KEY_AUTO_PLAY_CUSTOM_ID, id)
        settings.putString(PlaybackSessionSettings.KEY_AUTO_PLAY_CUSTOM_TITLE, title)
        _autoPlayCustomType.value = type
        _autoPlayCustomId.value = id
        _autoPlayCustomTitle.value = title
    }

    fun clearAutoPlayCustomTarget() {
        settings.remove(PlaybackSessionSettings.KEY_AUTO_PLAY_CUSTOM_ID)
        settings.remove(PlaybackSessionSettings.KEY_AUTO_PLAY_CUSTOM_TITLE)
        _autoPlayCustomId.value = ""
        _autoPlayCustomTitle.value = ""
    }

    @Volatile
    private var startupAutoPlayExecuted = false

    fun triggerStartupAutoPlay() {
        if (startupAutoPlayExecuted) return
        startupAutoPlayExecuted = true
        scope.launch { performStartupAutoPlay() }
    }

    private suspend fun performStartupAutoPlay() {
        val mode = autoPlayMode()
        if (mode == AutoPlayMode.OFF) return
        when (mode) {
            AutoPlayMode.OFF -> return
            AutoPlayMode.CONTINUE -> {
                if (playback.state.value.isPlaying) return
                if (playback.state.value.queue.isEmpty()) {
                    withTimeoutOrNull(3_000L) { playback.state.first { it.queue.isNotEmpty() } }
                }
                if (!playback.state.value.isPlaying && playback.state.value.queue.isNotEmpty()) {
                    playback.togglePlayPause()
                }
            }
            AutoPlayMode.DAILY -> {
                if (playback.state.value.isPlaying) return
                val dailyResult = runCatchingExceptCancellation {
                    musicRepositoryProvider().getRecommendedSongs()
                }.getOrNull()
                if (playback.state.value.isPlaying) return
                val tracks = (dailyResult as? BackendResult.Success)?.data.orEmpty()
                if (tracks.isNotEmpty()) {
                    playback.playQueue(tracks.map { toMediaId(it.id) }, startIndex = 0)
                }
            }
            AutoPlayMode.CUSTOM -> {
                if (playback.state.value.isPlaying) return
                val type = autoPlayCustomType()
                val id = autoPlayCustomId().trim()
                if (id.isBlank()) return
                when (type) {
                    AutoPlayCustomType.PLAYLIST -> {
                        val detailResult = runCatchingExceptCancellation {
                            musicRepositoryProvider().getPlaylistDetail(id)
                        }.getOrNull()
                        if (playback.state.value.isPlaying) return
                        val tracks = (detailResult as? BackendResult.Success)?.data?.tracks.orEmpty()
                        if (tracks.isNotEmpty()) {
                            playback.playQueue(tracks.map { toMediaId(it.id) }, startIndex = 0, sourceId = id)
                        }
                    }
                    AutoPlayCustomType.TRACK -> playback.play(toMediaId(id))
                }
            }
        }
    }

    // ---- 预加载、一起听、音频内核与硬件独占 ----

    val preloadNextPref = boolPref(
        settingsProvider,
        PlaybackSessionSettings.KEY_PRELOAD_NEXT,
        default = PlaybackSessionSettings.DEFAULT_PRELOAD_NEXT,
    ) { enabled -> playback.setPreloadNext(enabled) }

    val listenTogetherAddNextPref = boolPref(settingsProvider, KEY_LISTEN_TOGETHER_ADD_NEXT, default = true)

    val audioEnginePref = StoredPref(
        storage = settingsProvider,
        key = PlaybackSessionSettings.KEY_AUDIO_ENGINE,
        decode = { it ?: PlaybackSessionSettings.ENGINE_STANDARD },
        encode = { it },
        onChanged = { runCatching { playback.reloadEngine() } },
    )

    val wasapiExclusivePref = boolPref(
        settingsProvider,
        PlaybackSessionSettings.KEY_WASAPI_EXCLUSIVE,
        default = false,
    ) { runCatching { playback.reloadEngine() } }

    val androidUsbExclusivePref = boolPref(
        settingsProvider,
        PlaybackSessionSettings.KEY_ANDROID_USB_EXCLUSIVE,
        default = false,
    ) { runCatching { playback.reloadOutputRouting() } }

    val androidUsbAutoResumePref = boolPref(
        settingsProvider,
        PlaybackSessionSettings.KEY_ANDROID_USB_AUTO_RESUME,
        default = true,
    )

    private val _androidAudioFocus = MutableStateFlow(AndroidAudioFocusSettings.read(settings))
    val androidAudioFocusFlow: StateFlow<AndroidAudioFocusConfig> = _androidAudioFocus.asStateFlow()

    fun setAndroidAudioFocus(config: AndroidAudioFocusConfig) {
        val normalized = config.copy(duckVolumePercent = config.clampedDuckVolumePercent)
        AndroidAudioFocusSettings.write(settings, normalized)
        _androidAudioFocus.value = normalized
        runCatching { playback.reloadAudioFocusPolicy() }
    }

    private val _flickDsdMode = MutableStateFlow(FlickEngineSettings.dsdMode(settings))
    val flickDsdModeFlow: StateFlow<Int> = _flickDsdMode.asStateFlow()

    fun setFlickDsdMode(mode: Int) {
        val clamped = mode.coerceIn(FlickEngineSettings.DSD_MODE_PCM, FlickEngineSettings.DSD_MODE_AUTO)
        settings.putString(FlickEngineSettings.KEY_DSD_MODE, clamped.toString())
        FlickEngineToggles.applyDsdMode(clamped)
        _flickDsdMode.value = clamped
    }

    private val _ffmpegEnabled = MutableStateFlow(FlickEngineSettings.ffmpegEnabled(settings))
    val ffmpegEnabledFlow: StateFlow<Boolean> = _ffmpegEnabled.asStateFlow()

    private val _ffmpegMode = MutableStateFlow(FlickEngineSettings.ffmpegMode(settings))
    val ffmpegModeFlow: StateFlow<Int> = _ffmpegMode.asStateFlow()

    private val _ffmpegPath = MutableStateFlow(FlickEngineSettings.ffmpegPath(settings))
    val ffmpegPathFlow: StateFlow<String> = _ffmpegPath.asStateFlow()

    private val _resamplerTargetRate = MutableStateFlow(FlickEngineSettings.resamplerTargetRate(settings))
    val resamplerTargetRateFlow: StateFlow<Int> = _resamplerTargetRate.asStateFlow()

    private val _resamplerAlgorithm = MutableStateFlow(FlickEngineSettings.resamplerAlgorithm(settings))
    val resamplerAlgorithmFlow: StateFlow<Int> = _resamplerAlgorithm.asStateFlow()

    private val _usbVolumeMode = MutableStateFlow(FlickEngineSettings.usbVolumeMode(settings))
    val usbVolumeModeFlow: StateFlow<Int> = _usbVolumeMode.asStateFlow()

    private val _usbBitDepth = MutableStateFlow(FlickEngineSettings.usbBitDepth(settings))
    val usbBitDepthFlow: StateFlow<Int> = _usbBitDepth.asStateFlow()

    private val _usbVerifyClock = MutableStateFlow(FlickEngineSettings.usbVerifyClock(settings))
    val usbVerifyClockFlow: StateFlow<Boolean> = _usbVerifyClock.asStateFlow()

    private val _usbHardwareMute = MutableStateFlow(FlickEngineSettings.usbHardwareMute(settings))
    val usbHardwareMuteFlow: StateFlow<Boolean> = _usbHardwareMute.asStateFlow()

    fun setFfmpegEnabled(enabled: Boolean) {
        settings.putString(FlickEngineSettings.KEY_FFMPEG_ENABLED, enabled.toString())
        FlickEngineToggles.applyFfmpegEnabled(enabled)
        _ffmpegEnabled.value = enabled
        // Android Media3 需要在重建播放器时应用 extensionRendererMode
        runCatching { playback.reloadEngine() }
    }

    fun setFfmpegMode(mode: Int) {
        val clamped = mode.coerceIn(
            FlickEngineSettings.FFMPEG_MODE_FALLBACK,
            FlickEngineSettings.FFMPEG_MODE_PREFER,
        )
        settings.putString(FlickEngineSettings.KEY_FFMPEG_MODE, clamped.toString())
        FlickEngineToggles.applyFfmpegMode(clamped)
        _ffmpegMode.value = clamped
        runCatching { playback.reloadEngine() }
    }

    fun setFfmpegPath(path: String) {
        val normalized = path.trim()
        settings.putString(FlickEngineSettings.KEY_FFMPEG_PATH, normalized)
        FlickEngineToggles.applyFfmpegPath(normalized)
        _ffmpegPath.value = normalized
    }

    fun setResamplerTargetRate(rateHz: Int) {
        val validated = if (rateHz in FlickEngineSettings.SUPPORTED_RESAMPLER_RATES) {
            rateHz
        } else {
            FlickEngineSettings.DEFAULT_RESAMPLER_TARGET_RATE
        }
        settings.putString(FlickEngineSettings.KEY_RESAMPLER_TARGET_RATE, validated.toString())
        FlickEngineToggles.applyResamplerTargetRate(validated)
        _resamplerTargetRate.value = validated
    }

    fun setResamplerAlgorithm(algorithm: Int) {
        val clamped = algorithm.coerceIn(
            FlickEngineSettings.RESAMPLER_ALGO_AUTO,
            FlickEngineSettings.RESAMPLER_ALGO_LINEAR,
        )
        settings.putString(FlickEngineSettings.KEY_RESAMPLER_ALGORITHM, clamped.toString())
        FlickEngineToggles.applyResamplerAlgorithm(clamped)
        _resamplerAlgorithm.value = clamped
    }

    fun setUsbVolumeMode(mode: Int) {
        val clamped = mode.coerceIn(
            FlickEngineSettings.USB_VOLUME_MODE_AUTO_HARDWARE,
            FlickEngineSettings.USB_VOLUME_MODE_FIXED_MAX,
        )
        settings.putString(FlickEngineSettings.KEY_USB_VOLUME_MODE, clamped.toString())
        FlickEngineToggles.applyUsbVolumeMode(clamped)
        _usbVolumeMode.value = clamped
    }

    fun setUsbBitDepth(bitDepth: Int) {
        val validated = if (bitDepth in FlickEngineSettings.SUPPORTED_USB_BIT_DEPTHS) {
            bitDepth
        } else {
            FlickEngineSettings.DEFAULT_USB_BIT_DEPTH
        }
        settings.putString(FlickEngineSettings.KEY_USB_BIT_DEPTH, validated.toString())
        FlickEngineToggles.applyUsbBitDepth(validated)
        _usbBitDepth.value = validated
    }

    fun setUsbVerifyClock(enabled: Boolean) {
        settings.putString(FlickEngineSettings.KEY_USB_VERIFY_CLOCK, enabled.toString())
        FlickEngineToggles.applyUsbVerifyClock(enabled)
        _usbVerifyClock.value = enabled
    }

    fun setUsbHardwareMute(enabled: Boolean) {
        settings.putString(FlickEngineSettings.KEY_USB_HARDWARE_MUTE, enabled.toString())
        FlickEngineToggles.applyUsbHardwareMute(enabled)
        _usbHardwareMute.value = enabled
    }

    fun syncFlickEngineToggles() {
        FlickEngineToggles.applyFrom(settings)
        _flickDsdMode.value = FlickEngineToggles.dsdMode
        _ffmpegEnabled.value = FlickEngineToggles.ffmpegEnabled
        _ffmpegMode.value = FlickEngineToggles.ffmpegMode
        _ffmpegPath.value = FlickEngineToggles.ffmpegPath
        _resamplerTargetRate.value = FlickEngineToggles.resamplerTargetRate
        _resamplerAlgorithm.value = FlickEngineToggles.resamplerAlgorithm
        _usbVolumeMode.value = FlickEngineToggles.usbVolumeMode
        _usbBitDepth.value = FlickEngineToggles.usbBitDepth
        _usbVerifyClock.value = FlickEngineToggles.usbVerifyClock
        _usbHardwareMute.value = FlickEngineToggles.usbHardwareMute
    }

    // ---- 音效与淡入淡出 ----

    private val _audioEffect = MutableStateFlow(AudioEffectSettings.read(settings))
    val audioEffectFlow: StateFlow<AudioEffectConfig> = _audioEffect.asStateFlow()
    fun audioEffect(): AudioEffectConfig = _audioEffect.value

    fun audioEffectCapabilities(): AudioEffectCapabilities =
        runCatching { playback.audioEffectCapabilities }.getOrDefault(AudioEffectCapabilities.NONE)

    fun setAudioEffect(config: AudioEffectConfig) {
        AudioEffectSettings.write(settings, config)
        runCatching { playback.setAudioEffect(config) }
        _audioEffect.value = config
    }

    fun syncAudioEffect() {
        runCatching { playback.setAudioEffect(_audioEffect.value) }
    }

    private val _customPresets = MutableStateFlow(AudioEffectSettings.readCustomPresets(settings))
    val customPresetsFlow: StateFlow<List<UserEqualizerPreset>> = _customPresets.asStateFlow()

    fun setCustomPresets(presets: List<UserEqualizerPreset>) {
        AudioEffectSettings.writeCustomPresets(settings, presets)
        _customPresets.value = AudioEffectSettings.readCustomPresets(settings)
    }

    private val _pinnedPresets = MutableStateFlow(AudioEffectSettings.readPinnedPresets(settings))
    val pinnedPresetsFlow: StateFlow<List<String>> = _pinnedPresets.asStateFlow()

    fun setPinnedPresets(pinned: List<String>) {
        AudioEffectSettings.writePinnedPresets(settings, pinned)
        _pinnedPresets.value = pinned
    }

    private val _equalizerViewMode = MutableStateFlow(AudioEffectSettings.readViewMode(settings))
    val equalizerViewModeFlow: StateFlow<EqualizerViewMode> = _equalizerViewMode.asStateFlow()

    fun setEqualizerViewMode(mode: EqualizerViewMode) {
        AudioEffectSettings.writeViewMode(settings, mode)
        _equalizerViewMode.value = mode
    }

    private val _advancedPeqMode = MutableStateFlow(AudioEffectSettings.readAdvancedPeqMode(settings))
    val advancedPeqModeFlow: StateFlow<Boolean> = _advancedPeqMode.asStateFlow()

    fun setAdvancedPeqMode(enabled: Boolean) {
        AudioEffectSettings.writeAdvancedPeqMode(settings, enabled)
        _advancedPeqMode.value = enabled
    }

    private val _equalizerWidthMode = MutableStateFlow(AudioEffectSettings.readWidthMode(settings))
    val equalizerWidthModeFlow: StateFlow<EqualizerWidthMode> = _equalizerWidthMode.asStateFlow()

    fun setEqualizerWidthMode(mode: EqualizerWidthMode) {
        AudioEffectSettings.writeWidthMode(settings, mode)
        _equalizerWidthMode.value = mode
    }

    private val _fade = MutableStateFlow(FadeSettings.read(settings))
    val fadeFlow: StateFlow<FadeConfig> = _fade.asStateFlow()
    fun fade(): FadeConfig = _fade.value

    private fun installSmartMixMoodHints() {
        runCatching {
            playback.setSmartMixMoodHintProvider { mediaId ->
                val store = cp.player.app.ai.SongProfileStore.shared
                val profile = store.get(mediaId)
                    ?: cp.player.core.music.CPMediaId.parseOrNull(mediaId)?.resourceId?.let { store.get(it) }
                    ?: return@setSmartMixMoodHintProvider null
                cp.player.core.playback.smartmix.SongMoodHint(
                    styles = profile.styles,
                    moods = profile.moods,
                    scenes = profile.scenes,
                )
            }
        }
    }

    fun setFade(config: FadeConfig) {
        FadeSettings.write(settings, config)
        installSmartMixMoodHints()
        runCatching { playback.setFade(config) }
        _fade.value = config
    }

    fun syncFade() {
        installSmartMixMoodHints()
        runCatching { playback.setFade(_fade.value) }
    }

    // ---- 播放倍速与变调 ----

    private val _tempoPitch = MutableStateFlow(PlaybackTempoPitch.read(settings))
    val tempoPitchFlow: StateFlow<PlaybackTempoPitchConfig> = _tempoPitch.asStateFlow()
    fun tempoPitch(): PlaybackTempoPitchConfig = _tempoPitch.value

    fun supportsPlaybackSpeed(): Boolean =
        runCatching { playback.supportsPlaybackSpeed }.getOrDefault(false)

    fun supportsPlaybackPitch(): Boolean =
        runCatching { playback.supportsPlaybackPitch }.getOrDefault(false)

    fun setTempoPitch(config: PlaybackTempoPitchConfig) {
        val normalized = config.copy(
            speed = config.clampedSpeed,
            pitchSemitones = config.clampedSemitones,
        )
        PlaybackTempoPitch.write(settings, normalized)
        _tempoPitch.value = normalized
        applyTempoPitchToEngine(normalized)
    }

    fun setPlaybackSpeed(speed: Float) = setTempoPitch(_tempoPitch.value.copy(speed = speed))

    fun setPlaybackPitchSemitones(semitones: Float) =
        setTempoPitch(_tempoPitch.value.copy(pitchSemitones = semitones))

    fun setPlaybackPreservePitch(preserve: Boolean) =
        setTempoPitch(_tempoPitch.value.copy(preservePitch = preserve))

    fun resetPlaybackSpeedAndPitch() = setTempoPitch(PlaybackTempoPitchConfig.DEFAULT)

    fun syncPlaybackSpeedAndPitch() {
        applyTempoPitchToEngine(_tempoPitch.value)
    }

    private fun applyTempoPitchToEngine(config: PlaybackTempoPitchConfig) {
        runCatching { playback.setPlaybackSpeed(config.clampedSpeed) }
        runCatching { playback.setPlaybackPitch(config.effectivePitch) }
    }

    // ---- 播放音质与歌词来源 ----

    val qualityLevels: List<String> = listOf("standard", "exhigh", "lossless", "hires")

    fun currentQualityOptions(): List<AppModel.DisplayQualityOption> {
        val options = activeProvider()?.qualityOptions
        if (!options.isNullOrEmpty()) {
            return options.map {
                AppModel.DisplayQualityOption(
                    key = it.key,
                    targetQuality = it.targetQuality,
                    customLabel = it.label,
                )
            }
        }
        return qualityLevels.map { AppModel.DisplayQualityOption(key = it, targetQuality = it, customLabel = null) }
    }

    val playbackQualityPref = StoredPref(
        storage = settingsProvider,
        key = KEY_PLAYBACK_QUALITY,
        decode = { it ?: "exhigh" },
        encode = { it },
        onChanged = { syncPlaybackQuality() },
    )

    val meteredPlaybackQualityPref = StoredPref(
        storage = settingsProvider,
        key = KEY_METERED_PLAYBACK_QUALITY,
        decode = { it ?: "standard" },
        encode = { it },
        onChanged = { syncPlaybackQuality() },
    )

    private val _networkMetered = MutableStateFlow(false)

    fun effectivePlaybackQuality(): String =
        if (_networkMetered.value) meteredPlaybackQualityPref.read() else playbackQualityPref.read()

    fun onNetworkMeteredChanged(metered: Boolean) {
        if (_networkMetered.value == metered) return
        _networkMetered.value = metered
        syncPlaybackQuality()
    }

    fun syncPlaybackQuality() {
        runCatching { playback.setQuality(effectivePlaybackQuality()) }
    }

    val lyricsSourceModePref = StoredPref(
        storage = settingsProvider,
        key = LyricsSourceMode.SETTINGS_KEY,
        decode = { LyricsSourceMode.fromKey(it) },
        encode = { it.key },
    )

    // ---- 桌面快捷键 ----

    val keyboardShortcutsEnabledPref = boolPref(settingsProvider, KEY_KEYBOARD_SHORTCUTS_ENABLED, default = true)

    private val _shortcutBindings = MutableStateFlow(resolveShortcutBindings())
    val shortcutBindingsFlow: StateFlow<Map<String, ShortcutBinding?>> = _shortcutBindings.asStateFlow()

    private fun resolveShortcutBindings(): Map<String, ShortcutBinding?> =
        ShortcutAction.entries.associate { action -> action.id to shortcutBinding(action) }

    fun shortcutBinding(action: ShortcutAction): ShortcutBinding? {
        val fallback = action.defaultBindingFor()
        val raw = settings.getString(KEY_SHORTCUT_PREFIX + action.id) ?: return fallback
        if (raw == UNBOUND_SHORTCUT_MARKER) return null
        return ShortcutBinding.parse(raw) ?: fallback
    }

    fun setShortcutBinding(action: ShortcutAction, binding: ShortcutBinding) {
        settings.putString(KEY_SHORTCUT_PREFIX + action.id, binding.serialize())
        _shortcutBindings.value = resolveShortcutBindings()
    }

    fun unbindShortcut(action: ShortcutAction) {
        settings.putString(KEY_SHORTCUT_PREFIX + action.id, UNBOUND_SHORTCUT_MARKER)
        _shortcutBindings.value = resolveShortcutBindings()
    }

    fun resetShortcut(action: ShortcutAction) {
        settings.remove(KEY_SHORTCUT_PREFIX + action.id)
        _shortcutBindings.value = resolveShortcutBindings()
    }

    fun resetAllShortcuts() {
        ShortcutAction.entries.forEach { settings.remove(KEY_SHORTCUT_PREFIX + it.id) }
        _shortcutBindings.value = resolveShortcutBindings()
    }

    fun matchShortcut(event: KeyEvent): ShortcutAction? {
        val bindings = _shortcutBindings.value
        return ShortcutAction.entries.firstOrNull { action ->
            bindings[action.id]?.matches(event) == true
        }
    }
}
