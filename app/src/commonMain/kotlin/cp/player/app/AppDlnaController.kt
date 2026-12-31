package cp.player.app

import cp.player.app.i18n.CpStrings
import cp.player.core.MusicBackend
import cp.player.core.dlna.DlnaCastResult
import cp.player.core.dlna.DlnaCastSession
import cp.player.core.dlna.DlnaController
import cp.player.core.dlna.DlnaDevice
import cp.player.core.dlna.createDlnaController
import cp.player.core.util.PlatformDispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * DLNA 发送端（DMC）应用层控制器（从 [AppModel] 拆出）。
 *
 * 负责 SSDP 设备发现生命周期、当前曲目解析与投送、以及远端播放控制。
 * UI 状态使用带类型密封接口 [DlnaCastUiState]，文案随当前语言实时解析。
 */
internal class AppDlnaController(
    private val backendProvider: () -> MusicBackend,
    private val scope: CoroutineScope,
) {
    sealed interface DlnaCastUiState {
        data object NoTrack : DlnaCastUiState
        data object UnplayableTrack : DlnaCastUiState
        data class Connecting(val deviceName: String) : DlnaCastUiState
        data class Casting(val deviceName: String) : DlnaCastUiState
        data class Failed(val deviceName: String, val reason: String?) : DlnaCastUiState

        val failed: Boolean
            get() = this is NoTrack || this is UnplayableTrack || this is Failed

        fun textOf(strings: CpStrings): String = when (this) {
            is NoTrack -> strings.standby.dlnaNoTrack
            is UnplayableTrack -> strings.standby.dlnaUnplayableTrack
            is Connecting -> strings.standby.dlnaConnecting(deviceName)
            is Casting -> strings.standby.dlnaCasting(deviceName)
            is Failed -> strings.standby.dlnaFailed(
                deviceName,
                reason?.takeIf { it.isNotBlank() } ?: strings.standby.noResponse,
            )
        }
    }

    private val controller: DlnaController by lazy {
        createDlnaController(runCatching { backendProvider().platformContext }.getOrNull())
    }

    private val playback get() = backendProvider().playbackController

    val devicesFlow: StateFlow<List<DlnaDevice>> get() = controller.devices
    val scanningFlow: StateFlow<Boolean> get() = controller.scanning
    val errorFlow: StateFlow<String?> get() = controller.lastError
    val activeSessionFlow: StateFlow<DlnaCastSession?> get() = controller.activeSession

    private val _statusState = MutableStateFlow<DlnaCastUiState?>(null)
    val statusStateFlow: StateFlow<DlnaCastUiState?> = _statusState.asStateFlow()

    private val busy = MutableStateFlow(false)

    fun startDiscovery() = controller.startDiscovery()
    fun stopDiscovery() = controller.stopDiscovery()
    fun refreshDiscovery() = controller.refreshDiscovery()

    fun castCurrentTrackTo(device: DlnaDevice) {
        val st = playback.state.value
        val track = st.currentTrack ?: run {
            _statusState.value = DlnaCastUiState.NoTrack
            return
        }
        if (!busy.compareAndSet(expect = false, update = true)) return
        _statusState.value = DlnaCastUiState.Connecting(device.friendlyName)
        val wasPlaying = st.isPlaying
        scope.launch(Dispatchers.Main) {
            try {
                val media = withContext(PlatformDispatchers.IO) {
                    backendProvider().resolveDlnaMedia(track)
                }
                if (media == null) {
                    _statusState.value = DlnaCastUiState.UnplayableTrack
                    return@launch
                }
                val result = controller.cast(
                    device = device,
                    media = media,
                    startPlaying = true,
                    trackId = track.id,
                )
                when (result) {
                    DlnaCastResult.Ok -> {
                        if (wasPlaying && playback.state.value.currentTrack?.id == track.id &&
                            playback.state.value.isPlaying
                        ) {
                            playback.pause()
                        }
                        _statusState.value = DlnaCastUiState.Casting(device.friendlyName)
                    }
                    is DlnaCastResult.Failed -> {
                        _statusState.value = DlnaCastUiState.Failed(device.friendlyName, result.message)
                    }
                }
            } finally {
                busy.value = false
            }
        }
    }

    fun togglePlayPause() {
        val session = controller.activeSession.value ?: return
        scope.launch {
            val result = if (session.isPlaying) controller.pause() else controller.play()
            if (result is DlnaCastResult.Failed) {
                _statusState.value = DlnaCastUiState.Failed(session.device.friendlyName, result.message)
            }
        }
    }

    fun stopCasting() {
        val session = controller.activeSession.value
        scope.launch {
            val result = controller.stopCasting()
            if (result is DlnaCastResult.Failed && session != null) {
                _statusState.value = DlnaCastUiState.Failed(session.device.friendlyName, result.message)
            } else {
                _statusState.value = null
            }
        }
    }

    fun seekTo(positionMs: Long) {
        scope.launch { controller.seekTo(positionMs) }
    }

    fun setVolume(percent: Int) {
        scope.launch { controller.setVolume(percent) }
    }

    fun setMute(muted: Boolean) {
        scope.launch { controller.setMute(muted) }
    }
}
