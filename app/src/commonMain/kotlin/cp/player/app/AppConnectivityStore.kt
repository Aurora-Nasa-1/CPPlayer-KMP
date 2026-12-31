package cp.player.app

import cp.player.core.MusicBackend
import cp.player.core.control.LocalServerConfig
import cp.player.core.control.LocalServerConfigStore
import cp.player.core.control.LocalServerStatus
import cp.player.core.control.OutputMode
import cp.player.core.control.PushResult
import cp.player.core.lyricpush.LiveUpdateDisplayMode
import cp.player.core.lyricpush.LiveUpdateSecondaryMode
import cp.player.core.lyricpush.LyricContentMode
import cp.player.core.lyricpush.LyricPushConfig
import cp.player.core.lyricpush.LyricPushConfigStore
import cp.player.core.lyricpush.LyricSecondaryMode
import cp.player.core.lyricpush.OPlusLyricMode
import cp.player.core.lyricpush.XiaomiSuperIslandConfig
import cp.player.core.util.SettingsStorage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * 本地服务器输出、外部推送与歌词投放配置管理（从 [AppModel] 拆出）。
 */
internal class AppConnectivityStore(
    private val settingsProvider: () -> SettingsStorage,
    private val backendProvider: () -> MusicBackend,
    private val scope: CoroutineScope,
) {
    private val settings: SettingsStorage get() = settingsProvider()
    private val backend: MusicBackend get() = backendProvider()

    private val _localServerConfig = MutableStateFlow(LocalServerConfigStore.read(settings))
    val localServerConfigFlow: StateFlow<LocalServerConfig> = _localServerConfig.asStateFlow()
    val localServerStatus: StateFlow<LocalServerStatus> get() = backend.localServerStatus
    val lastPushResult: StateFlow<PushResult?> get() = backend.lastPushResult

    fun localServerConfig(): LocalServerConfig = _localServerConfig.value

    private fun ensureTokenIfNeeded(enabled: Boolean, current: LocalServerConfig): String =
        if (enabled && current.accessToken.isBlank()) {
            LocalServerConfigStore.ensureToken(settings)
        } else {
            current.accessToken
        }

    fun setLocalServerEnabled(enabled: Boolean) {
        val current = _localServerConfig.value
        updateLocalServer(current.copy(enabled = enabled, accessToken = ensureTokenIfNeeded(enabled, current)))
    }

    fun setOutputMode(mode: OutputMode) = updateLocalServer(_localServerConfig.value.copy(outputMode = mode))

    fun setLocalServerBind(address: String) {
        if (address !in LocalServerConfig.BIND_OPTIONS) return
        updateLocalServer(_localServerConfig.value.copy(bindAddress = address))
    }

    fun setLocalServerStreamPort(port: Int) = updateLocalServer(
        _localServerConfig.value.copy(
            streamPort = LocalServerConfig.normalizePort(port, LocalServerConfig.DEFAULT_STREAM_PORT),
        ),
    )

    fun setReceiverBaseUrl(url: String) =
        updateLocalServer(_localServerConfig.value.copy(receiverBaseUrl = url.trim()))

    fun setPushEnabled(enabled: Boolean) =
        updateLocalServer(_localServerConfig.value.copy(pushEnabled = enabled))

    fun setExposeStream(enabled: Boolean) =
        updateLocalServer(_localServerConfig.value.copy(exposeStream = enabled))

    fun setExposeDataApi(enabled: Boolean) {
        val current = _localServerConfig.value
        updateLocalServer(current.copy(exposeDataApi = enabled, accessToken = ensureTokenIfNeeded(enabled, current)))
    }

    fun setAllowRemoteControl(enabled: Boolean) =
        updateLocalServer(_localServerConfig.value.copy(allowRemoteControl = enabled))

    fun setExposeMcp(enabled: Boolean) {
        val current = _localServerConfig.value
        updateLocalServer(current.copy(exposeMcp = enabled, accessToken = ensureTokenIfNeeded(enabled, current)))
    }

    fun regenerateLocalServerToken(): String {
        val token = LocalServerConfigStore.regenerateToken(settings)
        updateLocalServer(_localServerConfig.value.copy(accessToken = token))
        return token
    }

    fun restoreLocalServer() {
        val config = _localServerConfig.value
        if (config.enabled) runCatching { backend.applyOutputConfig(config) }
    }

    fun probeReceiver(onResult: (PushResult) -> Unit) {
        scope.launch { onResult(backend.probeReceiver()) }
    }

    fun pushCurrentTrack(onResult: (PushResult) -> Unit) {
        scope.launch { onResult(backend.pushCurrentTrack()) }
    }

    fun pushQueueToReceiver(onResult: (PushResult) -> Unit) {
        scope.launch { onResult(backend.pushQueue()) }
    }

    private fun updateLocalServer(config: LocalServerConfig) {
        LocalServerConfigStore.write(settings, config)
        _localServerConfig.value = config
        runCatching { backend.applyOutputConfig(config) }
    }

    // ---- 歌词投放 ----

    private val _lyricPushConfig = MutableStateFlow(LyricPushConfigStore.read(settings))
    val lyricPushConfigFlow: StateFlow<LyricPushConfig> = _lyricPushConfig.asStateFlow()

    fun lyricPushConfig(): LyricPushConfig = _lyricPushConfig.value

    fun restoreLyricPush() {
        val config = _lyricPushConfig.value
        if (config.anyEnabled) runCatching { backend.applyLyricPushConfig(config) }
    }

    fun updateLyricPush(transform: (LyricPushConfig) -> LyricPushConfig) {
        val config = transform(_lyricPushConfig.value)
        LyricPushConfigStore.write(settings, config)
        _lyricPushConfig.value = config
        runCatching { backend.applyLyricPushConfig(config) }
    }

    fun setLyriconEnabled(enabled: Boolean) = updateLyricPush { it.copy(lyriconEnabled = enabled) }
    fun setLyriconSecondary(mode: LyricSecondaryMode) = updateLyricPush { it.copy(lyriconSecondary = mode) }
    fun setSuperLyricEnabled(enabled: Boolean) = updateLyricPush { it.copy(superLyricEnabled = enabled) }
    fun setSuperLyricSecondary(mode: LyricSecondaryMode) = updateLyricPush { it.copy(superLyricSecondary = mode) }
    fun setLyricGetterEnabled(enabled: Boolean) = updateLyricPush { it.copy(lyricGetterEnabled = enabled) }
    fun setXiaomiSuperIslandEnabled(enabled: Boolean) = updateLyricPush { it.copy(xiaomiSuperIslandEnabled = enabled) }
    fun setXiaomiSuperIsland(config: XiaomiSuperIslandConfig) = updateLyricPush { it.copy(xiaomiSuperIsland = config) }
    fun setColorOsEnabled(enabled: Boolean) = updateLyricPush { it.copy(colorOsEnabled = enabled) }
    fun setColorOsMode(mode: OPlusLyricMode) = updateLyricPush { it.copy(colorOsMode = mode) }
    fun setStatusBarLyricEnabled(enabled: Boolean) = updateLyricPush { it.copy(statusBarLyricEnabled = enabled) }
    fun setStatusBarSecondary(mode: LyricSecondaryMode) = updateLyricPush { it.copy(statusBarSecondary = mode) }
    fun setHeadsUpLyricEnabled(enabled: Boolean) = updateLyricPush { it.copy(headsUpLyricEnabled = enabled) }
    fun setLiveUpdateEnabled(enabled: Boolean) = updateLyricPush { it.copy(liveUpdateEnabled = enabled) }
    fun setLiveUpdateContent(mode: LyricContentMode) = updateLyricPush { it.copy(liveUpdateContent = mode) }
    fun setLiveUpdateDisplay(mode: LiveUpdateDisplayMode) = updateLyricPush { it.copy(liveUpdateDisplay = mode) }
    fun setLiveUpdateSecondary(mode: LiveUpdateSecondaryMode) = updateLyricPush { it.copy(liveUpdateSecondary = mode) }
    fun setMediaNotificationLyricEnabled(enabled: Boolean) = updateLyricPush { it.copy(mediaNotificationLyricEnabled = enabled) }
    fun setMediaNotificationSecondary(mode: LyricSecondaryMode) = updateLyricPush { it.copy(mediaNotificationSecondary = mode) }
}
