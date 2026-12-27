package cp.player.app.ui.screen

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cp.player.app.AppModel
import cp.player.app.platform.isAndroidPlatform
import cp.player.app.platform.onExitingHeavyVisualScene
import cp.player.app.ui.anim.LocalNavAnimatedVisibilityScope
import cp.player.app.ui.anim.LocalSharedTransitionScope
import cp.player.app.ui.component.CommentPane
import cp.player.app.ui.component.LocalPlayerAllowSharedBounds
import cp.player.app.ui.component.LocalPlayerDismissHandler
import cp.player.app.ui.component.LocalPlayerShareContainer
import cp.player.app.ui.component.LyricContent
import cp.player.app.ui.component.ModernPlayerScreenContent
import cp.player.app.ui.component.PlayerPanelHost
import cp.player.app.ui.component.isTabletLayout
import cp.player.app.ui.component.isWindowAdaptiveExpanded
import cp.player.app.ui.model.CommentScreenModel
import cp.player.app.ui.navigation.LocalAppNavigator
import cp.player.app.ui.navigation.RoutePage
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.FullPlayerCoverThemeHost
import cp.player.app.ui.util.DesktopRouteTitle
import cp.player.app.ui.util.DesktopShell
import cp.player.app.ui.util.next
import cp.player.app.ui.util.resolveMergedPlayMode
import cp.player.app.ui.util.toPlaybackModes
import cp.player.core.playback.PlaybackUiState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Projection used by the page root; position ticks are rendered by leaf progress nodes. */
private fun PlaybackUiState.withoutProgress(): PlaybackUiState =
    copy(positionMs = 0L, activeLyricIndex = -1)

/**
 * 全屏播放页路由宿主。
 *
 * 按窗口尺寸与设备形态分派到对应播放布局：
 * - 手机横屏：`LandscapePlayerScreen`
 * - 平板布局：`TabletPlayerScreen`
 * - 桌面宽屏：`DesktopPlayerScreen`
 * - 手机竖屏 / 紧凑预览：`ModernPlayerScreenContent`（支持简约与 M3E 表现力及可选三段横滑）
 */
class PlayerScreen : RoutePage {

    @OptIn(ExperimentalMaterial3Api::class, ExperimentalSharedTransitionApi::class)
    @Composable
    override fun Content() = FullPlayerCoverThemeHost {
        PlayerPanelHost { AdaptivePlayerContent() }
    }

    @OptIn(ExperimentalMaterial3Api::class, ExperimentalSharedTransitionApi::class)
    @Composable
    private fun AdaptivePlayerContent() {
        DisposableEffect(Unit) {
            onDispose { onExitingHeavyVisualScene() }
        }
        val controller = AppModel.playback
        // PlaybackController folds the 200ms position tick into PlaybackUiState. Keep that
        // high-frequency field out of the page root: otherwise every tick re-enters the
        // navigator, background and all player controls. Only progress-aware leaf nodes
        // collect the position flow below.
        val stateFlow = remember(controller) { controller.state }
        val initialState = remember(controller) { stateFlow.value }
        val state by remember(stateFlow) {
            stateFlow
                .map { it.withoutProgress() }
                .distinctUntilChanged()
        }.collectAsState(initial = initialState.withoutProgress())
        val positionFlow = remember(stateFlow) {
            stateFlow.map { it.positionMs }.distinctUntilChanged()
        }
        val initialPositionMs = initialState.positionMs
        val navigator = LocalAppNavigator.current
        val scope = rememberCoroutineScope()
        val onRepeat = { controller.setRepeatMode(state.repeatMode.next()) }
        val onCyclePlayMode = {
            val (nextRepeat, nextShuffle) = resolveMergedPlayMode(
                repeatMode = state.repeatMode,
                shuffleEnabled = state.shuffleEnabled,
            ).next().toPlaybackModes()
            if (nextRepeat != state.repeatMode) {
                controller.setRepeatMode(nextRepeat)
            }
            if (nextShuffle != state.shuffleEnabled) {
                controller.toggleShuffle()
            }
        }

        val isFav by AppModel.currentFavoriteFlow.collectAsState()
        val effectiveState = remember(state, isFav) { state.copy(isFavorite = isFav) }

        // 桌面窗口标题栏的标题：播放页是全屏沉浸页，窗口 chrome 仍要能显示"现在在哪"。
        // 本页的「收起」是折叠语义（↓ / ✕），与「返回上一页」不是一回事，所以不参与返回键统一。
        state.currentTrack?.let { DesktopRouteTitle(it.name) }

        val mobile = isAndroidPlatform() || DesktopShell.isMobileMode
        val isTablet = isTabletLayout()
        val expanded = isWindowAdaptiveExpanded()
        val sharedScope = LocalSharedTransitionScope.current
        val navAnimScope = LocalNavAnimatedVisibilityScope.current
        val dismissHandler = LocalPlayerDismissHandler.current
        val allowSharedBounds = LocalPlayerAllowSharedBounds.current
        val onClosePlayer = {
            if (dismissHandler != null) dismissHandler.requestDismiss()
            else navigator.pop()
            Unit
        }
        val currentTrack = effectiveState.currentTrack
        val sharedContainerModifier = if (allowSharedBounds && LocalPlayerShareContainer.current && sharedScope != null && navAnimScope != null) {
            with(sharedScope) {
                Modifier.sharedBounds(
                    rememberSharedContentState("player-container"),
                    navAnimScope,
                    boundsTransform = CpMotion.PlayerSharedBoundsTransform,
                    zIndexInOverlay = 0f,
                )
            }
        } else Modifier
        val sharedCoverModifier = if (allowSharedBounds && sharedScope != null && navAnimScope != null && currentTrack != null) {
            with(sharedScope) {
                Modifier.sharedBounds(
                    rememberSharedContentState("cover-${currentTrack.id}"),
                    navAnimScope,
                    boundsTransform = CpMotion.PlayerSharedBoundsTransform,
                    zIndexInOverlay = 1f,
                    clipInOverlayDuringTransition = OverlayClip(MaterialTheme.shapes.medium),
                )
            }
        } else Modifier
        val sharedTitleModifier = if (allowSharedBounds && sharedScope != null && navAnimScope != null && currentTrack != null) {
            with(sharedScope) {
                Modifier.sharedBounds(
                    rememberSharedContentState("title-${currentTrack.id}"),
                    navAnimScope,
                    boundsTransform = CpMotion.PlayerSharedBoundsTransform,
                    resizeMode = androidx.compose.animation.SharedTransitionScope.ResizeMode.scaleToBounds(
                        ContentScale.Fit,
                        Alignment.CenterStart,
                    ),
                    zIndexInOverlay = 1f,
                )
            }
        } else Modifier
        val sharedArtistModifier = if (allowSharedBounds && sharedScope != null && navAnimScope != null && currentTrack != null) {
            with(sharedScope) {
                Modifier.sharedBounds(
                    rememberSharedContentState("artist-${currentTrack.id}"),
                    navAnimScope,
                    boundsTransform = CpMotion.PlayerSharedBoundsTransform,
                    resizeMode = androidx.compose.animation.SharedTransitionScope.ResizeMode.scaleToBounds(
                        ContentScale.Fit,
                        Alignment.CenterStart,
                    ),
                    zIndexInOverlay = 1f,
                )
            }
        } else Modifier

        BoxWithConstraints(Modifier.fillMaxSize()) {
            val phoneLandscape = mobile && maxWidth >= 480.dp && maxHeight < 480.dp && maxWidth > maxHeight
            // 桌面窄横窗仍需音量、频谱与快捷菜单，按实际窗口比例判断能否保留双栏。
            val desktopSplit = !mobile && (expanded || (maxWidth >= 640.dp && maxWidth > maxHeight))
            if (phoneLandscape && state.currentTrack != null) {
                LandscapePlayerScreen(
                    state = effectiveState,
                    positionFlow = positionFlow,
                    initialPositionMs = initialPositionMs,
                    onBack = onClosePlayer,
                    onTogglePlay = controller::togglePlayPause,
                    onSeek = controller::seekTo,
                    onSkipNext = controller::skipNext,
                    onSkipPrev = controller::skipPrevious,
                    onRepeat = onRepeat,
                    onShuffle = controller::toggleShuffle,
                    onLike = { AppModel.toggleFavoriteOf(state.currentTrack?.id) },
                    onPlayAt = { idx -> scope.launch { controller.playAt(idx) } },
                    onMove = { from, to -> scope.launch { controller.moveQueueItem(from, to) } },
                    onRemoveQueue = { idx -> scope.launch { controller.removeQueueItem(idx) } },
                    onClearQueue = { scope.launch { controller.clearQueue() } },
                    transitionRunning = navAnimScope?.transition?.isRunning == true,
                    artworkModifier = sharedCoverModifier,
                    titleModifier = sharedTitleModifier,
                    artistModifier = sharedArtistModifier,
                )
            } else if (isTablet) {
                TabletPlayerScreen(
                    state = effectiveState,
                    positionFlow = positionFlow,
                    initialPositionMs = initialPositionMs,
                    volume = effectiveState.volume,
                    onVolumeChange = controller::setVolume,
                    onBack = onClosePlayer,
                    onTogglePlay = controller::togglePlayPause,
                    onSeek = controller::seekTo,
                    onSkipNext = controller::skipNext,
                    onSkipPrev = controller::skipPrevious,
                    onRepeat = onRepeat,
                    onShuffle = controller::toggleShuffle,
                    onLike = { AppModel.toggleFavoriteOf(state.currentTrack?.id) },
                    onPlayAt = { idx -> scope.launch { controller.playAt(idx) } },
                    onMove = { from, to -> scope.launch { controller.moveQueueItem(from, to) } },
                    onRemoveQueue = { idx -> scope.launch { controller.removeQueueItem(idx) } },
                    onClearQueue = { scope.launch { controller.clearQueue() } },
                    transitionRunning = navAnimScope?.transition?.isRunning == true,
                    containerModifier = sharedContainerModifier,
                    artworkModifier = sharedCoverModifier,
                    titleModifier = sharedTitleModifier,
                    artistModifier = sharedArtistModifier,
                )
            } else if (desktopSplit && state.currentTrack != null) {
                DesktopPlayerScreen(
                    state = effectiveState,
                    onBack = onClosePlayer,
                    onTogglePlay = controller::togglePlayPause,
                    onSeek = controller::seekTo,
                    onSkipNext = controller::skipNext,
                    onSkipPrev = controller::skipPrevious,
                    onRepeat = onRepeat,
                    onShuffle = controller::toggleShuffle,
                    onLike = { AppModel.toggleFavoriteOf(state.currentTrack?.id) },
                    positionFlow = positionFlow,
                    initialPositionMs = initialPositionMs,
                    onPlayAt = { idx -> scope.launch { controller.playAt(idx) } },
                    onMove = { from, to -> scope.launch { controller.moveQueueItem(from, to) } },
                    onRemoveQueue = { idx -> scope.launch { controller.removeQueueItem(idx) } },
                    onClearQueue = { scope.launch { controller.clearQueue() } },
                    transitionRunning = navAnimScope?.transition?.isRunning == true,
                    containerModifier = sharedContainerModifier,
                    artworkModifier = sharedCoverModifier,
                    titleModifier = sharedTitleModifier,
                    artistModifier = sharedArtistModifier,
                )
            } else {
                if (sharedScope != null && navAnimScope != null) {
                    with(sharedScope) {
                        ModernPlayerScreenContent(
                            state = effectiveState,
                            positionFlow = positionFlow,
                            initialPositionMs = initialPositionMs,
                            animatedVisibilityScope = navAnimScope,
                            onBack = onClosePlayer,
                            onTogglePlay = controller::togglePlayPause,
                            onSeek = controller::seekTo,
                            onSkipNext = controller::skipNext,
                            onSkipPrev = controller::skipPrevious,
                            onRepeat = onRepeat,
                            onShuffle = controller::toggleShuffle,
                            onCyclePlayMode = onCyclePlayMode,
                            onClearQueue = { scope.launch { controller.clearQueue() } },
                            onPlayAt = { idx -> scope.launch { controller.playAt(idx) } },
                            onRemoveQueue = { idx -> scope.launch { controller.removeQueueItem(idx) } },
                            onMoveQueue = { from, to -> scope.launch { controller.moveQueueItem(from, to) } },
                        )
                    }
                } else {
                    SharedTransitionLayout {
                        AnimatedVisibility(visible = true) {
                            ModernPlayerScreenContent(
                                state = effectiveState,
                                positionFlow = positionFlow,
                                initialPositionMs = initialPositionMs,
                                animatedVisibilityScope = this,
                                onBack = onClosePlayer,
                                onTogglePlay = controller::togglePlayPause,
                                onSeek = controller::seekTo,
                                onSkipNext = controller::skipNext,
                                onSkipPrev = controller::skipPrevious,
                                onRepeat = onRepeat,
                                onShuffle = controller::toggleShuffle,
                                onCyclePlayMode = onCyclePlayMode,
                                onClearQueue = { scope.launch { controller.clearQueue() } },
                                onPlayAt = { idx -> scope.launch { controller.playAt(idx) } },
                                onRemoveQueue = { idx -> scope.launch { controller.removeQueueItem(idx) } },
                                onMoveQueue = { from, to -> scope.launch { controller.moveQueueItem(from, to) } },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun DesktopLyricsContent(
    state: PlaybackUiState,
    positionFlow: Flow<Long>? = null,
    initialPositionMs: Long = state.positionMs,
    onSeek: (Long) -> Unit,
    showTranslation: Boolean = true,
    onRepeat: () -> Unit = {},
    onLikeClick: () -> Unit = {},
    onChangeSource: (() -> Unit)? = null,
    lineFontSize: TextUnit = 28.sp,
    contentPadding: PaddingValues = PaddingValues(vertical = 24.dp, horizontal = 16.dp),
    modifier: Modifier = Modifier,
    focusedPaneStyle: Boolean = false,
) {
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        LyricContent(
            state = state,
            positionFlow = positionFlow,
            initialPositionMs = initialPositionMs,
            showTranslation = showTranslation,
            onSeek = onSeek,
            onChangeSource = onChangeSource,
            lineFontSize = lineFontSize,
            modifier = Modifier
                .widthIn(max = 860.dp)
                .fillMaxWidth()
                .fillMaxHeight(),
            contentPadding = contentPadding,
            focusedPaneStyle = focusedPaneStyle,
        )
    }
}

@Composable
fun DesktopCommentContent(trackId: String) {
    // 列表 / 楼层 / 回复输入条全部在共享组件 CommentPane 里；
    // ⚠️ `remember` 必须带 key，否则切歌时会复用上一首的评论模型。
    val model = remember(trackId) { CommentScreenModel(trackId, "music") }
    CommentPane(model = model, modifier = Modifier.fillMaxSize())
}
