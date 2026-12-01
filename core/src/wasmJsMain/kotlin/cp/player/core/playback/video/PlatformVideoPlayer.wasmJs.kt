package cp.player.core.playback.video

import cp.player.core.media.VideoResolution
import cp.player.core.playback.PlaybackMetadata
import cp.player.core.playback.PlatformPlaybackState
import cp.player.core.util.PlatformContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

private class NoopWasmVideoPlayer : PlatformVideoPlayer {
    private val _state = MutableStateFlow<PlatformPlaybackState>(PlatformPlaybackState.Idle)
    override val state: StateFlow<PlatformPlaybackState> = _state.asStateFlow()

    private val _positionMs = MutableStateFlow(0L)
    override val positionMs: StateFlow<Long> = _positionMs.asStateFlow()

    private val _durationMs = MutableStateFlow(0L)
    override val durationMs: StateFlow<Long> = _durationMs.asStateFlow()

    private val _videoResolution = MutableStateFlow<VideoResolution?>(null)
    override val videoResolution: StateFlow<VideoResolution?> = _videoResolution.asStateFlow()

    private var volume = 1f

    override suspend fun load(
        url: String,
        startPositionMs: Long,
        headers: Map<String, String>,
        metadata: PlaybackMetadata?,
    ) {
        _state.value = PlatformPlaybackState.Error("Web/Wasm 视频后端尚未接入")
    }

    override suspend fun switchQuality(url: String, headers: Map<String, String>) {}

    override fun attachSurface(surfaceTarget: Any?) {}

    override fun play() {}

    override fun pause() {}

    override fun seekTo(positionMs: Long) {}

    override fun stop() {
        _state.value = PlatformPlaybackState.Idle
    }

    override fun release() {
        stop()
    }

    override fun setVolume(volume: Float) {
        this.volume = volume.coerceIn(0f, 1f)
    }

    override fun getVolume(): Float = volume
}

actual fun createPlatformVideoPlayer(context: PlatformContext): PlatformVideoPlayer = NoopWasmVideoPlayer()
