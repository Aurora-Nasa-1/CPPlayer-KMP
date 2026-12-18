package cp.player.app.widget

import cp.player.app.AppModel
import cp.player.core.playback.PlaybackController
import cp.player.core.playback.PlaybackUiState
import cp.player.core.util.platformSynchronized
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.concurrent.Volatile

/**
 * 平台侧小组件宿主桥接。
 *
 * - Android：将快照同步至 Glance/AppWidget 持久化状态并触发桌面小组件刷新。
 * - Desktop：驱动 M3E 桌面悬浮小组件窗口状态流。
 * - WasmJS：无对应桌面小组件宿主，空操作实现。
 */
expect object PlatformWidgetHost {
    fun pushSnapshot(snapshot: WidgetPlaybackSnapshot)
    fun requestRefresh()
}

/**
 * 跨平台小组件状态协调器。
 *
 * 订阅 [AppModel.playback]、收藏状态与主题取色，生成统一的 [WidgetPlaybackSnapshot]：
 * - 结构性变更（切歌、播放/暂停、加载、红心、循环/随机、当前歌词行、主题色）立即推送；
 * - 播放进度 `positionMs` 做高频节流推送（每 ~200ms 一次），兼顾 Android 小组件波浪动画刷新与功耗控制，
 *   同时桌面端 Compose 浮窗可直接订阅 [snapshotFlow] 或 [AppModel.playback] 保持丝滑波形动画。
 */
object NowPlayingWidgetCoordinator {

    private const val PROGRESS_PUSH_INTERVAL_MS = 200L
    private const val PAUSED_SEEK_PUSH_DELTA_MS = 500L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _snapshotFlow = MutableStateFlow(WidgetPlaybackSnapshot())
    val snapshotFlow: StateFlow<WidgetPlaybackSnapshot> = _snapshotFlow.asStateFlow()

    private val startLock = Any()

    @Volatile
    private var started = false

    @Volatile
    private var lastStructuralSignature: Any? = null

    fun start() {
        val shouldStart = platformSynchronized(startLock) {
            if (started) {
                false
            } else {
                started = true
                true
            }
        }
        if (!shouldStart) return
        scope.launch {
            val playback = resolvePlaybackController() ?: return@launch
            val themeTupleFlow = combine(
                AppModel.colorSourceFlow,
                AppModel.coverSeedFlow,
                AppModel.fixedColorPresetIdFlow,
                AppModel.paletteStyleFlow,
                AppModel.pureBlackFlow,
            ) { colorSource, coverSeed, fixedPresetId, paletteStyle, pureBlack ->
                WidgetM3ePaletteBuilder.resolve(
                    colorSource = colorSource,
                    coverSeed = coverSeed,
                    fixedPresetId = fixedPresetId,
                    paletteStyle = paletteStyle,
                    pureBlack = pureBlack,
                )
            }

            combine(
                playback.state,
                AppModel.currentFavoriteFlow,
                themeTupleFlow,
                AppModel.themeModeFlow,
                AppModel.pureBlackFlow,
            ) { ui, isFav, themePair, themeMode, pureBlack ->
                buildSnapshot(
                    ui = ui,
                    isFavorite = isFav,
                    themePair = themePair,
                    themeMode = themeMode,
                    pureBlack = pureBlack,
                )
            }.collect { snapshot ->
                _snapshotFlow.value = snapshot
                val sig = structuralSignatureOf(snapshot)
                val now = kotlin.time.TimeSource.Monotonic.markNow()
                val structuralChanged = sig != lastStructuralSignature
                val elapsedOk = (lastPushMark == null) ||
                    (lastPushMark!!.elapsedNow().inWholeMilliseconds >= PROGRESS_PUSH_INTERVAL_MS)
                val pausedSeekChanged = !snapshot.isPlaying &&
                    kotlin.math.abs(snapshot.positionMs - lastPushedPositionMs) >= PAUSED_SEEK_PUSH_DELTA_MS
                if (structuralChanged || pausedSeekChanged || (snapshot.isPlaying && elapsedOk)) {
                    lastStructuralSignature = sig
                    lastPushMark = now
                    lastPushedPositionMs = snapshot.positionMs
                    PlatformWidgetHost.pushSnapshot(snapshot)
                }
            }
        }
    }

    @Volatile
    private var lastPushMark: kotlin.time.TimeSource.Monotonic.ValueTimeMark? = null

    @Volatile
    private var lastPushedPositionMs: Long = -1L

    /**
     * 在主线程初始化/获取 [AppModel.playback]：Android 端 ExoPlayer/Media3 应在主线程构造与绑定，
     * 避免与 `Dispatchers.Default` 竞争 `playbackController` 懒加载锁并向主线程派发等待导致死锁黑屏。
     * 无主调度器的纯单测环境自动回退到直接读取。
     */
    private suspend fun resolvePlaybackController(): PlaybackController? = try {
        withContext(Dispatchers.Main.immediate) {
            runCatching { AppModel.playback }.getOrNull()
        }
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (_: Throwable) {
        runCatching { AppModel.playback }.getOrNull()
    }

    fun refreshNow() {
        PlatformWidgetHost.pushSnapshot(_snapshotFlow.value)
        PlatformWidgetHost.requestRefresh()
    }

    private fun buildSnapshot(
        ui: PlaybackUiState,
        isFavorite: Boolean,
        themePair: WidgetM3eThemePair?,
        themeMode: cp.player.app.ui.theme.ThemeMode,
        pureBlack: Boolean,
    ): WidgetPlaybackSnapshot {
        val track = ui.currentTrack
        val queuePreview = if (ui.queue.isEmpty()) {
            emptyList()
        } else {
            val start = (ui.currentIndex + 1).coerceAtLeast(0)
            ui.queue.drop(start).take(4).mapIndexed { offset, item ->
                WidgetQueueEntry(
                    index = start + offset,
                    mediaId = item.mediaId,
                    title = item.title,
                    artist = item.artist,
                )
            }
        }
        return WidgetPlaybackSnapshot(
            trackId = track?.id,
            title = track?.name.orEmpty(),
            artist = track?.artist.orEmpty(),
            album = track?.album.orEmpty(),
            coverUrl = track?.coverUrl?.takeIf { it.isNotBlank() },
            isPlaying = ui.isPlaying,
            isBuffering = ui.isBuffering,
            positionMs = ui.positionMs,
            durationMs = ui.durationMs,
            repeatMode = ui.repeatMode,
            shuffleEnabled = ui.shuffleEnabled,
            isFavorite = isFavorite,
            currentLyric = resolveActiveLyricLine(ui),
            queuePreview = queuePreview,
            themePair = themePair,
            themeMode = themeMode,
            pureBlack = pureBlack,
        )
    }

    private fun structuralSignatureOf(s: WidgetPlaybackSnapshot): List<Any?> = listOf(
        s.trackId,
        s.title,
        s.artist,
        s.coverUrl,
        s.isPlaying,
        s.isBuffering,
        s.durationMs,
        s.repeatMode,
        s.shuffleEnabled,
        s.isFavorite,
        s.currentLyric,
        s.queuePreview,
        s.themePair?.seedArgb,
        s.themeMode,
        s.pureBlack,
    )
}
