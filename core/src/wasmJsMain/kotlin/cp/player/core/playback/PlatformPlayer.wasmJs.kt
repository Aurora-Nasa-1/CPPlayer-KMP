package cp.player.core.playback

import cp.player.core.media.AudioFormatInfo
import cp.player.core.util.PlatformContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Wasm 端初步占位播放器（当前版本按需求暂未接入浏览器音频后端）。
 */
private class NoopWasmPlatformPlayer : PlatformPlayer {
    private val _state = MutableStateFlow<PlatformPlaybackState>(PlatformPlaybackState.Idle)
    override val state: StateFlow<PlatformPlaybackState> = _state.asStateFlow()

    private val _positionMs = MutableStateFlow(0L)
    override val positionMs: StateFlow<Long> = _positionMs.asStateFlow()

    private val _durationMs = MutableStateFlow(0L)
    override val durationMs: StateFlow<Long> = _durationMs.asStateFlow()

    private val _formatInfo = MutableStateFlow<AudioFormatInfo?>(null)
    override val formatInfo: StateFlow<AudioFormatInfo?> = _formatInfo.asStateFlow()

    private var volume = 1f

    override suspend fun load(
        url: String,
        startPositionMs: Long,
        headers: Map<String, String>,
        metadata: PlaybackMetadata?,
    ) {
        _positionMs.value = startPositionMs.coerceAtLeast(0L)
        _durationMs.value = 0L
        _state.value = PlatformPlaybackState.Error("Web/Wasm 音频后端尚未接入")
    }

    override fun play() {}

    override fun pause() {
        if (_state.value is PlatformPlaybackState.Playing) {
            _state.value = PlatformPlaybackState.Paused
        }
    }

    override fun seekTo(positionMs: Long) {
        _positionMs.value = positionMs.coerceAtLeast(0L)
    }

    override fun stop() {
        _state.value = PlatformPlaybackState.Idle
        _positionMs.value = 0L
    }

    override fun release() {
        stop()
    }

    override fun setVolume(volume: Float) {
        this.volume = volume.coerceIn(0f, 1f)
    }

    override fun getVolume(): Float = volume
}

actual fun createPlatformPlayer(context: PlatformContext): PlatformPlayer = NoopWasmPlatformPlayer()
