package cp.player.app.ui.screen

import cp.player.app.ui.component.CpText
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Comment
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.AccessAlarm
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.SmartDisplay
import androidx.compose.material.icons.rounded.ThumbUp
import androidx.compose.material.icons.rounded.Translate
import cp.player.app.ui.component.CpContextMenu
import cp.player.app.ui.component.CpContextMenuItem
import cp.player.app.ui.component.CpContextMenuSeparator
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ripple
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import cp.player.app.ui.theme.cpCardSurface
import cp.player.app.ui.theme.cpElevatedSurface
import cp.player.app.ui.theme.cpNestedSurface
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cp.player.app.ui.navigation.pageModel
import cp.player.app.ui.navigation.RoutePage
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.foundation.layout.width
import coil3.compose.AsyncImage
import cp.player.app.i18n.cpStrings
import cp.player.app.platform.isAndroidPlatform
import cp.player.app.ui.util.DesktopShell
import cp.player.app.ui.util.LocalKeyboardSurfaceActive
import cp.player.app.ui.util.PagePagerRegistry
import cp.player.app.ui.util.PagerStepDirection
import cp.player.app.ui.util.QueueToggleRegistry
import cp.player.app.AppModel
import cp.player.app.presentation.navigation.AppRoute
import cp.player.app.ui.anim.LocalNavAnimatedVisibilityScope
import cp.player.app.ui.anim.LocalSharedTransitionScope
import cp.player.app.ui.component.LocalPlayerAllowSharedBounds
import cp.player.app.ui.component.LocalPlayerDismissHandler
import cp.player.app.ui.component.LocalPlayerShareContainer
import cp.player.app.ui.component.isWindowAdaptiveExpanded
import cp.player.app.ui.component.playerDismissDragGesture
import cp.player.app.ui.component.LazyScrollColumn
import cp.player.app.ui.component.LegacyModalBottomSheet
import cp.player.app.ui.component.cpFluidBackground
import cp.player.app.ui.component.shouldPauseFluidBackgroundDuringNavigation
import cp.player.app.ui.component.desktopPagerMouseControl
import cp.player.app.ui.component.PlayerMoreSheets
import cp.player.app.ui.component.ModernPlayerScreenContent
import cp.player.app.ui.component.ProviderFeatureGate
import cp.player.app.ui.component.QueueBottomSheet
import cp.player.app.ui.component.SimilarSongsPanel
import cp.player.app.ui.component.rememberActiveProviderSupports
import cp.player.app.ui.component.rememberPlayerMoreSheetState
import cp.player.app.ui.model.CommentScreenModel
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.util.SeekAvailability
import cp.player.app.ui.theme.LocalIsDarkTheme
import cp.player.app.ui.util.formatTimeMs
import cp.player.app.ui.util.next
import cp.player.app.ui.util.rememberCoverImageRequest
import cp.player.app.ui.navigation.LocalAppNavigator
import cp.player.core.music.Comment
import cp.player.core.playback.LyricsState
import cp.player.core.playback.RepeatMode
import cp.player.core.provider.ProviderCapability
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlin.math.roundToInt

/** Projection used by the page root; position ticks are rendered by leaf progress nodes. */
private fun cp.player.core.playback.PlaybackUiState.withoutProgress(): cp.player.core.playback.PlaybackUiState =
    copy(positionMs = 0L, activeLyricIndex = -1)

/**
 * 全屏播放页（KMP 版 — 1:1 视觉移植自原项目 `app/.../ui/screen/PlayerScreen.kt`）。
 *
 * 用 KMP 等效写法替换原版仅 Android 才有的 API：
 * - 无 `SharedTransitionScope` / `WindowCompat` / `LocalOnBackPressedDispatcherOwner` → 用普通 fade/offset、systemBars inset、Voyager `pop()`。
 * - 无 `SyncedLyrics` 第三方库 → 用 KMP `cp.player.core.playback.SyncedLyricLine`。
 * - 无 `WindowWidthSizeClass` → 用 Material 3 Adaptive 的 `WindowAdaptiveInfo` 判宽屏：
 *   宽屏走 `DesktopPlayerScreen`，窄屏走移动布局。**不能**读 `LocalIsExpanded` ——
 *   它只在 `MainScreen` 内部被 provide，本页作为路由页与之是兄弟节点，永远拿到默认 false。
 *
 * 四页 HorizontalPager：歌词 / 播放器 / 评论 / 相似歌曲。播放器页可下拉关闭。
 * 已接入：收藏（likeSong）、加入歌单、睡眠定时、不感兴趣、随机播放、评论点赞。
 */
class PlayerScreen : RoutePage {

    @OptIn(ExperimentalMaterial3Api::class, androidx.compose.animation.ExperimentalSharedTransitionApi::class)
    @Composable
    override fun Content() = cp.player.app.ui.theme.FullPlayerCoverThemeHost {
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

        val isFav by AppModel.currentFavoriteFlow.collectAsState()
        val effectiveState = remember(state, isFav) { state.copy(isFavorite = isFav) }

        // 桌面窗口标题栏的标题：播放页是全屏沉浸页，窗口 chrome 仍要能显示"现在在哪"。
        // 本页的「收起」是折叠语义（↓ / ✕），与「返回上一页」不是一回事，所以不参与返回键统一。
        state.currentTrack?.let { cp.player.app.ui.util.DesktopRouteTitle(it.name) }

        val mobile = isAndroidPlatform() || DesktopShell.isMobileMode
        val isTablet = cp.player.app.ui.component.isTabletLayout()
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
            } else if (expanded && state.currentTrack != null) {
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
                val modernPlayerEnabled by AppModel.modernMobilePlayerEnabledFlow.collectAsState()

                if (sharedScope != null && navAnimScope != null) {
                    with(sharedScope) {
                        if (modernPlayerEnabled) {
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
                                onClearQueue = { scope.launch { controller.clearQueue() } },
                                onPlayAt = { idx -> scope.launch { controller.playAt(idx) } },
                                onRemoveQueue = { idx -> scope.launch { controller.removeQueueItem(idx) } },
                                onMoveQueue = { from, to -> scope.launch { controller.moveQueueItem(from, to) } },
                            )
                        } else {
                            PlayerScreenContent(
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
                                onClearQueue = { scope.launch { controller.clearQueue() } },
                                onPlayAt = { idx -> scope.launch { controller.playAt(idx) } },
                                onRemoveQueue = { idx -> scope.launch { controller.removeQueueItem(idx) } },
                                onMoveQueue = { from, to -> scope.launch { controller.moveQueueItem(from, to) } },
                            )
                        }
                    }
                } else {
                    androidx.compose.animation.SharedTransitionLayout {
                        androidx.compose.animation.AnimatedVisibility(visible = true) {
                            if (modernPlayerEnabled) {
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
                                    onClearQueue = { scope.launch { controller.clearQueue() } },
                                    onPlayAt = { idx -> scope.launch { controller.playAt(idx) } },
                                    onRemoveQueue = { idx -> scope.launch { controller.removeQueueItem(idx) } },
                                    onMoveQueue = { from, to -> scope.launch { controller.moveQueueItem(from, to) } },
                                )
                            } else {
                                PlayerScreenContent(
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
}

// ==============================================================================

@OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class, ExperimentalMaterial3Api::class)
@Composable
fun androidx.compose.animation.SharedTransitionScope.PlayerScreenContent(
    state: cp.player.core.playback.PlaybackUiState,
    positionFlow: Flow<Long>? = null,
    initialPositionMs: Long = state.positionMs,
    animatedVisibilityScope: AnimatedVisibilityScope,
    onBack: () -> Unit,
    onTogglePlay: () -> Unit,
    onSeek: (Long) -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrev: () -> Unit,
    onRepeat: () -> Unit,
    onShuffle: () -> Unit,
    onClearQueue: () -> Unit,
    onPlayAt: (Int) -> Unit,
    onRemoveQueue: (Int) -> Unit,
    onMoveQueue: (Int, Int) -> Unit,
) {
    val s = cpStrings()
    val track = state.currentTrack
    if (track == null) {
        // 「无曲目 + 有错误」不能永远转圈：加载失败时 currentTrack 就是 null，
        // 不配这层的话用户只能疑惑「加载不出来」。错误必须是看得见的终点，
        // 不是转圈的背景音。
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            if (!state.error.isNullOrBlank()) {
                cp.player.app.ui.component.CpText(
                    state.error ?: "",
                    color = MaterialTheme.colorScheme.error,
                    // 无曲目 + 有错误时，这一屏**只有**这行错误可读，不能截断。
                    maxLines = Int.MAX_VALUE,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 32.dp),
                )
            } else {
                cp.player.app.ui.component.CpLoadingIndicator(Modifier.size(40.dp))
            }
        }
        return
    }

    // 状态：sheet / 弹窗。「更多」弹层的开关状态收在 PlayerMoreSheetState 里，
    // 宿主与动作实现是共享组件 PlayerMoreSheets（本页末尾挂载；桌面播放页
    // DesktopPlayerScreen 同款复用）—— 两套布局互斥切换，各持一份状态。
    var showQueueSheet by remember { mutableStateOf(false) }
    val playerConfig by AppModel.mobilePlayerCustomConfigFlow.collectAsState()
    var showTranslation by remember(playerConfig.showTranslation) { mutableStateOf(playerConfig.showTranslation) }
    val toggleTranslation: () -> Unit = {
        val next = !showTranslation
        showTranslation = next
        AppModel.updateMobilePlayerCustomConfig { it.copy(showTranslation = next) }
    }
    val moreSheets = rememberPlayerMoreSheetState()
    val playerScope = rememberCoroutineScope()
    val controller = AppModel.playback

    // 点歌手 → 歌手主页。多歌手逐个分段可点（见 TrackArtistText 的 KDoc）。
    // ⚠️ 拿不到 Navigator 时**不挂点击区**（传 null 走纯文本分支）：与其点了只弹一句
    // 「打不开」，不如一开始就不长得像能点。
    val navigator = LocalAppNavigator.current
    val onArtistClick: ((cp.player.core.music.ArtistSummary) -> Unit)? = remember(navigator) {
        { artist -> navigator.push(AppRoute.UserProfile(artist.id, artist.name, artist.resourceId)) }
    }

    // 「没歌词 → 换源」。与点歌手同一契约：拿不到 Navigator 就不显示入口
    // （宁可没有按钮，也不要一个点了没反应的按钮）。
    val onChangeLyricsSource: (() -> Unit)? = remember(navigator) {
        { navigator.push(AppRoute.LyricsPluginSettings) }
    }

    // 手机端 Pager：0=歌词，1=播放器/歌曲，2=评论（若音源支持能力）
    val supportsComments = rememberActiveProviderSupports(ProviderCapability.COMMENTS)
    val pageCount = if (supportsComments) 3 else 2
    val pagerState = rememberPagerState(initialPage = 1) { pageCount }
    val scope = rememberCoroutineScope()
    val outerSurfaceActive = LocalKeyboardSurfaceActive.current
    var isLaidOut by remember { mutableStateOf(false) }
    val pagerEntry = remember(pagerState, pageCount) {
        PagePagerRegistry.Entry(
            surfaceActive = outerSurfaceActive,
            isVisibleAndLaidOut = isLaidOut,
            isFallback = false,
            step = { direction ->
                val delta = if (direction == PagerStepDirection.PREV) -1 else 1
                val target = (pagerState.currentPage + delta).coerceIn(0, pageCount - 1)
                if (target == pagerState.currentPage) {
                    false
                } else {
                    scope.launch { pagerState.animateScrollToPage(target) }
                    true
                }
            },
        )
    }
    val queueEntry = remember {
        QueueToggleRegistry.Entry(
            surfaceActive = outerSurfaceActive,
            isVisibleAndLaidOut = isLaidOut,
            priority = 2,
            onToggle = { showQueueSheet = !showQueueSheet },
        )
    }
    SideEffect {
        pagerEntry.surfaceActive = outerSurfaceActive
        pagerEntry.isVisibleAndLaidOut = isLaidOut
        queueEntry.surfaceActive = outerSurfaceActive
        queueEntry.isVisibleAndLaidOut = isLaidOut
    }
    DisposableEffect(pagerEntry, queueEntry) {
        PagePagerRegistry.register(pagerEntry)
        QueueToggleRegistry.register(queueEntry)
        onDispose {
            PagePagerRegistry.unregister(pagerEntry)
            QueueToggleRegistry.unregister(queueEntry)
        }
    }

    // 下拉关闭手势（仅播放器页启用）
    var isOnPlayerPage by remember { mutableStateOf(true) }
    val offsetY = remember { Animatable(0f) }
    val maxDrag = with(LocalDensity.current) { 400.dp.toPx() }

    LaunchedEffect(pagerState.settledPage) {
        isOnPlayerPage = pagerState.settledPage == 1
        if (pagerState.settledPage != 1 && offsetY.value > 0f) offsetY.snapTo(0f)
    }

    // 背景：流体网格渐变（仿 Apple Music），用户关掉时回退到竖向渐变。
    //
    // 两个色都取自 MaterialTheme，所以「跟随封面 / 跟随系统」换色时这里会一起变。
    // 深色分支原先硬编码 `#1B1B22 → #0A0A0F` —— 那是「KMP 还没有封面取色」时期的替代品，
    // 副作用是播放页会成为全应用唯一不跟随主题的表面。现在改用主题的容器色，
    // 深色下依然是「上略亮、下近黑」的走向。
    //
    // ⚠️ `remember` 必须把两个颜色本身作为 key：只 key `isDark` 的话，换色时 Brush 不会重建，
    // 背景会停在旧配色上而其余控件已经换色 —— 看起来就像「主题只换了一半」。
    // ⚠️ 读 LocalIsDarkTheme（已解析的明暗），**不要**读 isSystemInDarkTheme()：
    // 播放页允许用户显式选浅色/深色，用系统状态会在「应用深色 + 系统浅色」时取错色板。
    //
    // ⚠️ 这支渐变是 `enabled = false`（用户在「外观」里关了流体背景）时的**唯一背景**。
    // 它不是可以随便糊弄的兜底，观感必须能单独站住。
    val isDark = LocalIsDarkTheme.current
    // 不再按明暗分支：`surfaceContainerHigh → surface` 这一对在两种模式下方向都是对的
    // ——浅色是被压暗的顶、深色是被提亮的顶，都满足「上端更近、下端更远」。
    // 旧版浅色分支读的是已弃用的 `surfaceVariant`，它在深色 / 纯黑下与
    // `surfaceContainerHighest` 不等值，换主题时会闪一档。
    val surfaceTop = MaterialTheme.colorScheme.surfaceContainerHigh
    val surfaceBottom = MaterialTheme.colorScheme.surface
    val bgBrush = remember(surfaceTop, surfaceBottom) {
        Brush.verticalGradient(listOf(surfaceTop, surfaceBottom))
    }
    val fluidBackground by AppModel.fluidBackgroundFlow.collectAsState()

    val contextMenuItems = remember(
        state.isPlaying,
        state.isFavorite,
        state.shuffleEnabled,
        state.repeatMode,
        pagerState.currentPage,
        showTranslation,
        track,
        s,
    ) {
        buildList {
            // 走带控制
            add(
                CpContextMenuItem(
                    label = s.player.playOrPause(state.isPlaying),
                    icon = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    onClick = onTogglePlay,
                )
            )
            add(
                CpContextMenuItem(
                    label = s.player.nextTrack,
                    icon = Icons.Rounded.SkipNext,
                    onClick = onSkipNext,
                )
            )
            add(
                CpContextMenuItem(
                    label = s.player.previousTrack,
                    icon = Icons.Rounded.SkipPrevious,
                    onClick = onSkipPrev,
                )
            )
            add(
                CpContextMenuItem(
                    label = if (state.isFavorite) s.player.unfavoriteTrack else s.player.favoriteTrack,
                    icon = if (state.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    isSelected = state.isFavorite,
                    onClick = { AppModel.toggleFavoriteOf(track.id) },
                )
            )
            add(
                CpContextMenuItem(
                    label = s.player.shuffle,
                    icon = Icons.Rounded.Shuffle,
                    isSelected = state.shuffleEnabled,
                    onClick = onShuffle,
                )
            )
            add(
                CpContextMenuItem(
                    label = when (state.repeatMode) {
                        RepeatMode.ONE -> s.player.repeatOne
                        RepeatMode.ALL -> s.player.repeatAll
                        RepeatMode.OFF -> s.player.repeatOff
                    },
                    icon = if (state.repeatMode == RepeatMode.ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                    isSelected = state.repeatMode != RepeatMode.OFF,
                    onClick = onRepeat,
                )
            )

            add(CpContextMenuSeparator)

            // 视图切换
            add(
                CpContextMenuItem(
                    label = s.player.showLyrics,
                    icon = Icons.Rounded.Lyrics,
                    isSelected = pagerState.currentPage == 0,
                    onClick = { scope.launch { pagerState.animateScrollToPage(0) } },
                )
            )
            add(
                CpContextMenuItem(
                    label = s.player.playMainView,
                    icon = Icons.Rounded.MusicNote,
                    isSelected = pagerState.currentPage == 1,
                    onClick = { scope.launch { pagerState.animateScrollToPage(1) } },
                )
            )
            add(
                CpContextMenuItem(
                    label = s.player.showComments,
                    icon = Icons.AutoMirrored.Rounded.Comment,
                    isSelected = pagerState.currentPage == 2,
                    onClick = { scope.launch { pagerState.animateScrollToPage(2) } },
                )
            )
            if (pagerState.currentPage == 0) {
                add(
                    CpContextMenuItem(
                        label = if (showTranslation) s.player.hideLyricsTranslation else s.player.showLyricsTranslation,
                        icon = Icons.Rounded.Translate,
                        isSelected = showTranslation,
                        onClick = toggleTranslation,
                    )
                )
            }
            onChangeLyricsSource?.let { changeSource ->
                add(
                    CpContextMenuItem(
                        label = s.player.lyricsPluginSettings,
                        icon = Icons.Rounded.AutoAwesome,
                        onClick = changeSource,
                    )
                )
            }
            track.mvId?.takeIf { it > 0 }?.let { mvId ->
                add(
                    CpContextMenuItem(
                        label = s.player.playMv,
                        icon = Icons.Rounded.SmartDisplay,
                        onClick = { navigator.push(AppRoute.VideoPlayer(AppModel.toMvMediaId(mvId, trackId = track.id))) },
                    )
                )
            }

            add(CpContextMenuSeparator)

            // 队列与歌曲操作
            add(
                CpContextMenuItem(
                    label = s.player.showQueue,
                    icon = Icons.AutoMirrored.Rounded.QueueMusic,
                    onClick = { showQueueSheet = true },
                )
            )
            add(
                CpContextMenuItem(
                    label = s.player.addToPlaylistMenu,
                    icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                    onClick = { moreSheets.showAddToPlaylist = true },
                )
            )
            add(
                CpContextMenuItem(
                    label = s.player.songDetailsMenu,
                    icon = Icons.Rounded.Info,
                    onClick = { moreSheets.showSongInfo = true },
                )
            )
            add(
                CpContextMenuItem(
                    label = s.player.transferDeviceMenu,
                    icon = Icons.Rounded.Cast,
                    onClick = { moreSheets.showDevicePicker = true },
                )
            )
            add(
                CpContextMenuItem(
                    label = s.player.sleepTimerMenu,
                    icon = Icons.Rounded.AccessAlarm,
                    onClick = { moreSheets.showSleepTimer = true },
                )
            )
            add(
                CpContextMenuItem(
                    label = s.player.copyTrackInfo,
                    icon = Icons.Rounded.ContentCopy,
                    onClick = {
                        val info = "${track.name} - ${track.artist}"
                        cp.player.app.platform.shareText(info)
                    },
                )
            )

            add(
                CpContextMenuItem(
                    label = s.player.switchToStandardPlayer,
                    icon = Icons.Rounded.AutoAwesome,
                    onClick = { AppModel.setModernMobilePlayerEnabled(true) },
                )
            )

            // 收起
            add(
                CpContextMenuItem(
                    label = s.player.collapsePlayer,
                    icon = Icons.Rounded.KeyboardArrowDown,
                    onClick = onBack,
                )
            )
        }
    }

    val dismissHandler = LocalPlayerDismissHandler.current
    val allowSharedBounds = LocalPlayerAllowSharedBounds.current
    val containerSharedModifier = if (allowSharedBounds && LocalPlayerShareContainer.current) {
        Modifier.sharedBounds(
            sharedContentState = rememberSharedContentState(key = "player-container"),
            animatedVisibilityScope = animatedVisibilityScope,
            boundsTransform = CpMotion.PlayerSharedBoundsTransform,
            zIndexInOverlay = 0f,
        )
    } else Modifier

    Box(
        Modifier
            .fillMaxSize()
            .then(
                if (dismissHandler == null && offsetY.value > 0f) {
                    Modifier.offset { IntOffset(0, offsetY.value.roundToInt()) }
                } else Modifier
            )
            .then(containerSharedModifier)
            .cpFluidBackground(
                enabled = fluidBackground,
                fallback = bgBrush,
                pauseShaderAnimation = shouldPauseFluidBackgroundDuringNavigation(
                    animatedVisibilityScope.transition.isRunning,
                ),
                coverUrl = track.coverUrl,
            )
            .windowInsetsPadding(WindowInsets.systemBars)
    ) {
        CpContextMenu(
            items = contextMenuItems,
            modifier = Modifier.fillMaxSize(),
            passive = true,
        ) {
            Surface(
            modifier = Modifier
                .fillMaxSize()
                .onGloballyPositioned { coords ->
                    isLaidOut = coords.isAttached && coords.size.width > 0 && coords.size.height > 0
                }
                .then(
                    if (!isOnPlayerPage) {
                        Modifier
                    } else if (dismissHandler != null) {
                        Modifier.playerDismissDragGesture(dismissHandler)
                    } else {
                        Modifier.pointerInput(Unit) {
                            detectVerticalDragGestures(
                                onDragEnd = {
                                    if (offsetY.value > 0) {
                                        val target = if (offsetY.value > maxDrag / 2) maxDrag * 2 else 0f
                                        if (target > 0f) onBack()
                                        scope.launch {
                                            offsetY.animateTo(target, tween(250))
                                        }
                                    }
                                },
                                onDragCancel = {
                                    if (offsetY.value > 0) {
                                        scope.launch { offsetY.animateTo(0f, spring(stiffness = Spring.StiffnessMediumLow)) }
                                    }
                                },
                                onVerticalDrag = { change, dragAmount ->
                                    if (dragAmount > 0 || offsetY.value > 0) {
                                        val newOffset = (offsetY.value + dragAmount).coerceIn(0f, maxDrag * 2)
                                        scope.launch { offsetY.snapTo(newOffset) }
                                        change.consume()
                                    }
                                },
                            )
                        }
                    }
                ),
            color = Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ) {
            Scaffold(
                containerColor = Color.Transparent,
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                topBar = {
                    CenterAlignedTopAppBar(
                        title = {
                            AnimatedContent(
                                targetState = pagerState.currentPage == 1,
                                label = "TopBarTitle"
                            ) { isPlayerPage ->
                                if (isPlayerPage) {
                                    MobilePlayerTabSelector(
                                        currentPage = pagerState.currentPage,
                                        onSelect = { page -> scope.launch { pagerState.animateScrollToPage(page) } },
                                    )
                                } else {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        modifier = Modifier
                                            .clip(MaterialTheme.shapes.small)
                                            .clickable(
                                                interactionSource = remember { MutableInteractionSource() },
                                                indication = ripple(),
                                                onClickLabel = s.player.backToPlayer,
                                            ) {
                                                scope.launch { pagerState.animateScrollToPage(1) }
                                            }
                                            .padding(horizontal = 8.dp, vertical = 2.dp)
                                    ) {
                                        cp.player.app.ui.component.CpText(
                                            text = track.name,
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            textAlign = TextAlign.Center,
                                            emphasized = true,
                                            marqueeEnabled = state.isPlaying,
                                        )
                                        Spacer(Modifier.height(1.dp))
                                        cp.player.app.ui.component.TrackArtistText(
                                            track = track,
                                            onArtistClick = onArtistClick,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            textAlign = TextAlign.Center,
                                        )
                                    }
                                }
                            }
                        },
                        navigationIcon = {
                            IconButton(onClick = onBack) {
                                Icon(
                                    imageVector = Icons.Rounded.KeyboardArrowDown,
                                    contentDescription = s.player.collapse,
                                    tint = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        },
                        actions = {
                            AnimatedContent(
                                targetState = pagerState.currentPage,
                                label = "TopBarActions"
                            ) { page ->
                                when (page) {
                                    0 -> {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            IconButton(
                                                onClick = toggleTranslation,
                                                modifier = Modifier.padding(end = 4.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Translate,
                                                    contentDescription = s.player.translation,
                                                    tint = if (showTranslation) MaterialTheme.colorScheme.primary
                                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                            FilledIconButton(
                                                onClick = { showQueueSheet = true },
                                                modifier = Modifier.padding(end = 8.dp),
                                                colors = IconButtonDefaults.filledIconButtonColors(
                                                    containerColor = cpCardSurface(),
                                                    contentColor = MaterialTheme.colorScheme.onSurface,
                                                ),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                                                    contentDescription = s.player.queue,
                                                )
                                            }
                                        }
                                    }
                                    else -> {
                                        FilledIconButton(
                                            onClick = { showQueueSheet = true },
                                            modifier = Modifier.padding(end = 8.dp),
                                            colors = IconButtonDefaults.filledIconButtonColors(
                                                containerColor = cpCardSurface(),
                                                contentColor = MaterialTheme.colorScheme.onSurface,
                                            ),
                                        ) {
                                            Icon(
                                                imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                                                contentDescription = s.player.queue,
                                            )
                                        }
                                    }
                                }
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = Color.Transparent
                        )
                    )
                }
            ) { inner ->
                Column(Modifier.fillMaxSize().padding(inner)) {
                    HorizontalPager(
                        state = pagerState,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            // 鼠标滚轮翻页：歌词 ↔ 播放器 ↔ 评论 三页在桌面端此前**只能用
                            // 触控板横向滑动**切（而台式机没有），用户看到的就是「滚轮没反应」。
                            // 桌面 actual 把垂直滚轮映射成翻页，安卓 actual 为空实现。
                            .desktopPagerMouseControl(
                                onScrollLeft = {
                                    val target = (pagerState.currentPage - 1).coerceAtLeast(0)
                                    if (target != pagerState.currentPage) {
                                        scope.launch { pagerState.animateScrollToPage(target) }
                                    }
                                },
                                onScrollRight = {
                                    val last = pagerState.pageCount - 1
                                    val target = (pagerState.currentPage + 1).coerceAtMost(last)
                                    if (target != pagerState.currentPage) {
                                        scope.launch { pagerState.animateScrollToPage(target) }
                                    }
                                },
                                pageCount = pagerState.pageCount,
                            ),
                    ) { page ->
                        CompositionLocalProvider(LocalKeyboardSurfaceActive provides (outerSurfaceActive && pagerState.currentPage == page)) {
                        when (page) {
                            0 -> LyricsPage(
                                state = state,
                                positionFlow = positionFlow,
                                initialPositionMs = initialPositionMs,
                                showTranslation = showTranslation,
                                onSeek = onSeek,
                                onRepeat = onRepeat,
                                isFavorite = state.isFavorite,
                                onLikeClick = { AppModel.toggleFavoriteOf(track.id) },
                                onChangeSource = onChangeLyricsSource,
                            )
                            1 -> PlayerPage(
                                state = state,
                                positionFlow = positionFlow,
                                initialPositionMs = initialPositionMs,
                                animatedVisibilityScope = animatedVisibilityScope,
                                onTogglePlay = onTogglePlay,
                                onSkipNext = onSkipNext,
                                onSkipPrev = onSkipPrev,
                                onSeek = onSeek,
                                onRepeat = onRepeat,
                                onShuffle = onShuffle,
                                onLikeClick = { AppModel.toggleFavoriteOf(track.id) },
                                onArtistClick = onArtistClick,
                                onMoreClick = { moreSheets.showMoreMenu = true },
                                onSleepTimer = {
                                    moreSheets.showMoreMenu = false
                                    moreSheets.showSleepTimer = true
                                },
                            )
                            2 -> CommentPage(track.id, "music")
                        }
                        }
                    }
                }
            }
        }
    }
}

    if (showQueueSheet) {
        QueueBottomSheet(
            queue = state.queue,
            currentIndex = state.currentIndex,
            onPlayAt = onPlayAt,
            onRemove = onRemoveQueue,
            onMove = onMoveQueue,
            onClear = onClearQueue,
            onClose = { showQueueSheet = false },
        )
    }

    // 「更多」弹层 + 二级弹窗：宿主与动作实现全在共享组件 PlayerMoreSheets 里，
    // 桌面播放页（DesktopPlayerScreen）以同一组件、各自的状态复用同一套行为。
    PlayerMoreSheets(state = state, sheets = moreSheets)
}

// ============================== 歌词页 ==============================

@Composable
private fun LyricsPage(
    state: cp.player.core.playback.PlaybackUiState,
    positionFlow: Flow<Long>? = null,
    initialPositionMs: Long = state.positionMs,
    showTranslation: Boolean,
    onSeek: (Long) -> Unit,
    onRepeat: () -> Unit,
    isFavorite: Boolean,
    onLikeClick: () -> Unit,
    onChangeSource: (() -> Unit)? = null,
) {
    val s = cpStrings()
    // 沉浸歌词（影院模式）：歌词自己判定「无操作够久了」，这里负责把控件收起来。
    // 状态由 LyricContent 持有并回调（它才知道什么时候算「无操作」）。
    var lyricsImmersive by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxSize().padding(horizontal = 24.dp).padding(bottom = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            cp.player.app.ui.component.LyricContent(
                state = state,
                positionFlow = positionFlow,
                initialPositionMs = initialPositionMs,
                showTranslation = showTranslation,
                onSeek = onSeek,
                onChangeSource = onChangeSource,
                onImmersiveChange = { lyricsImmersive = it },
            )
        }
        // 浮动胶囊：**按内容宽度**收口并居中，而不是铺满整宽。
        // 原先这枚只有两个按钮却长满一行，`SpaceEvenly` 把它们推到 1/4 与 3/4 处，
        // 中间空出一大块 —— 看起来像「少了两个按钮」。
        // 换成与播放器页同款的 CpFloatingToolbar 之后，左右滑动换页时底部不再跳。
        //
        // 沉浸态整条收起来：屏幕只剩歌词。`Modifier.align` 必须留在 AnimatedVisibility
        // **外面** —— 里面的 scope 是 AnimatedVisibilityScope，不是 ColumnScope。
        AnimatedVisibility(
            visible = !lyricsImmersive,
            modifier = Modifier.align(Alignment.CenterHorizontally),
        ) {
            cp.player.app.ui.component.CpFloatingToolbar(
                modifier = Modifier.padding(top = 8.dp),
            ) {
                IconButton(onClick = onRepeat) {
                    val icon = when (state.repeatMode) {
                        RepeatMode.ONE -> Icons.Rounded.RepeatOne
                        else -> Icons.Rounded.Repeat
                    }
                    Icon(
                        icon, s.player.repeat, Modifier.size(24.dp),
                        tint = if (state.repeatMode != RepeatMode.OFF) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                cp.player.app.ui.component.ExpressiveLikeButton(
                    isFavorite = state.isFavorite,
                    onClick = onLikeClick,
                )
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

// ============================== 播放器页 ==============================

@OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun androidx.compose.animation.SharedTransitionScope.PlayerPage(
    state: cp.player.core.playback.PlaybackUiState,
    positionFlow: Flow<Long>? = null,
    initialPositionMs: Long = state.positionMs,
    animatedVisibilityScope: androidx.compose.animation.AnimatedVisibilityScope,
    onTogglePlay: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrev: () -> Unit,
    onSeek: (Long) -> Unit,
    onRepeat: () -> Unit,
    onShuffle: () -> Unit,
    onLikeClick: () -> Unit,
    onArtistClick: ((cp.player.core.music.ArtistSummary) -> Unit)?,
    onMoreClick: () -> Unit,
    onSleepTimer: () -> Unit,
) {
    val s = cpStrings()
    val track = state.currentTrack ?: return

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val screenHeight = maxHeight
        val isUltraCompact = screenHeight < 620.dp
        val isCompact = screenHeight in 620.dp..760.dp
        // 标准现代手机（20:9 上下，dp 高约 780~915）就该算长屏：阈值不能定得太苛刻，
        // 否则主流机型全掉进 else 分支，「长屏专属」的控件加高永远不生效。
        val isTall = screenHeight > 780.dp

        val horizontalPadding = if (isUltraCompact) 14.dp else 18.dp
        val topPadding = if (isUltraCompact) 2.dp else 6.dp
        val bottomPadding = when {
            isUltraCompact -> 6.dp
            isCompact -> 12.dp
            isTall -> 28.dp
            else -> 18.dp
        }
        // 长屏主控件「变胖」：按钮条更高、图标同步放大，与更宽的屏宽成比例
        val controlsHeight = when {
            isUltraCompact -> 54.dp
            isCompact -> 64.dp
            isTall -> 84.dp
            else -> 68.dp
        }
        val sideIconSize = when {
            isUltraCompact -> 24.dp
            isCompact -> 30.dp
            isTall -> 38.dp
            else -> 34.dp
        }
        val centerIconSize = when {
            isUltraCompact -> 28.dp
            isCompact -> 34.dp
            isTall -> 44.dp
            else -> 38.dp
        }

        // 封面到歌曲信息必须保持紧密，不能把长屏余量全部塞进这一处；否则标准手机上
        // 封面悬在顶部、控件沉到底部，中间会形成明显断层。剩余空间交给整组内容的
        // SpaceEvenly 分配到顶部、各段之间与底部，不让任何单个间距无限拉长。
        val artToInfoGap = when {
            isUltraCompact -> 6.dp
            isCompact -> 10.dp
            else -> 12.dp
        }
        val infoToProgressGap = when {
            isUltraCompact -> 4.dp
            isCompact -> 8.dp
            else -> 10.dp
        }
        val progressToControlsGap = when {
            isUltraCompact -> 6.dp
            isCompact -> 10.dp
            else -> 12.dp
        }

        // 封面尺寸预算：扣除底部所有控件所需的基础高度，矮屏下自动收缩，标准长屏吃满可用宽度。
        // 长屏仍保留少量纵向余量，供整组内容均匀呼吸，而不是只在封面下形成空洞。
        val bottomControlsBudget = when {
            isUltraCompact -> 230.dp
            isCompact -> 270.dp
            isTall -> 320.dp
            else -> 300.dp
        }
        val maxArtByHeight = (screenHeight - bottomControlsBudget).coerceAtLeast(160.dp)
        val artSize = minOf(maxWidth, maxArtByHeight)

        Column(
            Modifier
                .fillMaxSize()
                .padding(horizontal = horizontalPadding)
                .padding(bottom = bottomPadding),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = if (isUltraCompact) Arrangement.Top else Arrangement.SpaceEvenly,
        ) {
            if (isUltraCompact) Spacer(Modifier.height(topPadding))

            // 封面区域：长屏直接充满整个屏幕可用宽度，紧贴顶栏下方，视觉沉浸饱满
            val coverCorner by animateDpAsState(
                targetValue = if (state.isPlaying) 22.dp else 34.dp,
                animationSpec = cp.player.app.ui.theme.CpMotion.spatialSlow(),
                label = "coverCorner",
            )
            val coverElevation by animateDpAsState(
                targetValue = if (state.isPlaying) 28.dp else 12.dp,
                animationSpec = cp.player.app.ui.theme.CpMotion.spatialSlow(),
                label = "coverElevation",
            )
            val coverScale by animateFloatAsState(
                targetValue = if (state.isPlaying) 1f else 0.95f,
                animationSpec = CpMotion.spatial(),
                label = "coverScale",
            )
            val allowSharedBounds = LocalPlayerAllowSharedBounds.current
            val isTransitionRunning = animatedVisibilityScope.transition.isRunning
            val coverShape = RoundedCornerShape(coverCorner)
            val coverSharedModifier = if (allowSharedBounds) {
                Modifier.sharedBounds(
                    sharedContentState = rememberSharedContentState(key = "cover-${track.id}"),
                    animatedVisibilityScope = animatedVisibilityScope,
                    boundsTransform = CpMotion.PlayerSharedBoundsTransform,
                    zIndexInOverlay = 1f,
                    clipInOverlayDuringTransition = OverlayClip(coverShape),
                )
            } else Modifier
            val titleSharedModifier = if (allowSharedBounds) {
                Modifier.sharedBounds(
                    sharedContentState = rememberSharedContentState(key = "title-${track.id}"),
                    animatedVisibilityScope = animatedVisibilityScope,
                    boundsTransform = CpMotion.PlayerSharedBoundsTransform,
                    resizeMode = androidx.compose.animation.SharedTransitionScope.ResizeMode.scaleToBounds(
                        ContentScale.Fit,
                        Alignment.CenterStart,
                    ),
                    zIndexInOverlay = 1f,
                )
            } else Modifier
            val artistSharedModifier = if (allowSharedBounds) {
                Modifier.sharedBounds(
                    sharedContentState = rememberSharedContentState(key = "artist-${track.id}"),
                    animatedVisibilityScope = animatedVisibilityScope,
                    boundsTransform = CpMotion.PlayerSharedBoundsTransform,
                    resizeMode = androidx.compose.animation.SharedTransitionScope.ResizeMode.scaleToBounds(
                        ContentScale.Fit,
                        Alignment.CenterStart,
                    ),
                    zIndexInOverlay = 1f,
                )
            } else Modifier
            Surface(
                shape = coverShape,
                modifier = Modifier
                    .size(artSize)
                    .aspectRatio(1f)
                    .then(coverSharedModifier)
                    .graphicsLayer {
                        scaleX = coverScale
                        scaleY = coverScale
                    }
                    .clip(coverShape),
                color = cpNestedSurface().copy(alpha = 0.5f),
                shadowElevation = coverElevation,
            ) {
                cp.player.app.ui.component.CpArtworkImage(
                    request = rememberCoverImageRequest(
                        track.coverUrl,
                        targetSizeDp = artSize,
                        placeholderBucketPx = 128,
                    ),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    placeholderCorner = coverCorner,
                    modifier = Modifier.fillMaxSize(),
                )
            }

            Spacer(Modifier.height(artToInfoGap))

            // 歌曲信息行：标题 / 歌手 / 喜欢
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    cp.player.app.ui.component.CpText(
                        text = track.name,
                        style = if (isUltraCompact) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        color = MaterialTheme.colorScheme.onSurface,
                        emphasized = true,
                        marqueeEnabled = state.isPlaying && !isTransitionRunning,
                        modifier = titleSharedModifier,
                    )
                    Spacer(Modifier.height(if (isUltraCompact) 0.dp else 2.dp))
                    cp.player.app.ui.component.TrackArtistText(
                        track = track,
                        onArtistClick = onArtistClick,
                        style = if (isUltraCompact) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        marqueeEnabled = state.isPlaying && !isTransitionRunning,
                        modifier = artistSharedModifier,
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    track.mvId?.takeIf { it > 0 }?.let { mvId ->
                        val nav = LocalAppNavigator.current
                        IconButton(
                            onClick = {
                                nav.push(AppRoute.VideoPlayer(AppModel.toMvMediaId(mvId, trackId = track.id)))
                            },
                        ) {
                            Icon(
                                Icons.Rounded.SmartDisplay,
                                contentDescription = s.player.playMv,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                    cp.player.app.ui.component.ExpressiveLikeButton(
                        isFavorite = state.isFavorite,
                        onClick = onLikeClick,
                    )
                }
            }

            Spacer(Modifier.height(infoToProgressGap))

            // 进度条（含中央音质 chip）
            ProgressRow(state, positionFlow, initialPositionMs, onSeek)

            Spacer(Modifier.height(progressToControlsGap))

            // 主控件（prev / play-pause / next）：自适应按键高度
            cp.player.app.ui.component.PlaybackControls(
                isPlaying = state.isPlaying,
                isBuffering = state.isBuffering,
                onPlayPause = onTogglePlay,
                onSkipNext = onSkipNext,
                onSkipPrevious = onSkipPrev,
                modifier = Modifier.fillMaxWidth().padding(vertical = if (isUltraCompact) 0.dp else 2.dp),
                sideButtonModifier = Modifier.height(controlsHeight),
                centerButtonModifier = Modifier.height(controlsHeight),
                sideWeight = 1f,
                centerWeight = 1.2f,
                sideIconSize = sideIconSize,
                centerIconSize = centerIconSize,
            )

            // 主控件与底部工具条保持成组；整屏余量由 Column 均匀分配。
            Spacer(Modifier.height(if (isUltraCompact) 6.dp else 8.dp))

            // 错误提示
            AnimatedVisibility(visible = !state.error.isNullOrBlank()) {
                CpText(
                    state.error ?: "",
                    Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 6.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    textAlign = TextAlign.Center,
                    // 播放页上的错误是唯一线索（可能含 URL / 解码器名），
                    // 固定 2 行会把关键后半段吃掉。
                    maxLines = 4,
                )
            }

            cp.player.app.ui.component.CpFloatingToolbar(
                modifier = Modifier.align(Alignment.CenterHorizontally),
            ) {
                cp.player.app.ui.component.CpModeToggle(
                    active = state.shuffleEnabled,
                    onClick = onShuffle,
                    icon = Icons.Rounded.Shuffle,
                    label = s.player.shuffle,
                )
                cp.player.app.ui.component.CpModeToggle(
                    active = state.repeatMode != RepeatMode.OFF,
                    onClick = onRepeat,
                    icon = when (state.repeatMode) {
                        RepeatMode.ONE -> Icons.Rounded.RepeatOne
                        else -> Icons.Rounded.Repeat
                    },
                    label = s.player.repeat,
                )
                cp.player.app.ui.component.CpModeToggle(
                    active = (state.sleepTimerRemainingMs ?: 0L) > 0 || state.sleepAfterTrack,
                    onClick = onSleepTimer,
                    icon = Icons.Rounded.AccessAlarm,
                    label = s.player.sleepTimer,
                    activeTint = MaterialTheme.colorScheme.primary,
                )
                IconButton(onClick = onMoreClick) {
                    Icon(
                        Icons.Rounded.MoreVert, s.player.more,
                        Modifier.size(24.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

// SongInfoDialog 已随「更多」弹层宿主（PlayerMoreSheets）迁往
// ui/component/PlayerMoreBottomSheet.kt —— 桌面播放页（DesktopPlayerScreen）与
// 窄屏布局共用同一宿主，SongInfoDialog 作为其二级弹窗必须同处一处。

/**
 * 手机端顶栏页面指示器：极简圆角胶囊形态。
 *
 * 将原先占用较大面积的「歌词 / 歌曲 / 评论」大文本胶囊收敛为精致灵动的微型指示条：
 * - 紧凑磨砂胶囊外壳，视觉轻盈、不抢封面与全屏背景视线；
 * - 选中的页面胶囊自然伸展为指示条，未选中为微圆点，伴随平滑弹簧动效；
 * - 保留直接点击切换能力与无障碍语义（歌词 / 歌曲 / 评论），让用户一眼可知有三个界面可滑动切换。
 */
@Composable
private fun MobilePlayerTabSelector(
    currentPage: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val s = cpStrings()
    val isDark = LocalIsDarkTheme.current
    val supportsComments = rememberActiveProviderSupports(ProviderCapability.COMMENTS)
    val tabs = remember(supportsComments, s) {
        if (supportsComments) {
            listOf(s.player.tabLyrics, s.player.tabSong, s.player.tabComments)
        } else {
            listOf(s.player.tabLyrics, s.player.tabSong)
        }
    }
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = cpElevatedSurface().copy(alpha = if (isDark) 0.30f else 0.40f),
        border = BorderStroke(
            width = 0.5.dp,
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = if (isDark) 0.15f else 0.25f),
        ),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            tabs.forEachIndexed { index, title ->
                val selected = currentPage == index
                val indicatorWidth by animateDpAsState(
                    targetValue = if (selected) 18.dp else 5.dp,
                    animationSpec = CpMotion.spatial(),
                    label = "mobileIndicatorWidth$index",
                )
                val indicatorColor by animateColorAsState(
                    targetValue = if (selected) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (isDark) 0.35f else 0.45f)
                    },
                    animationSpec = CpMotion.effects(),
                    label = "mobileIndicatorColor$index",
                )

                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = ripple(),
                            onClickLabel = s.player.switchToTab(title),
                        ) { onSelect(index) }
                        .padding(vertical = 3.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .height(4.5.dp)
                            .width(indicatorWidth)
                            .clip(CircleShape)
                            .background(indicatorColor)
                    )
                }
            }
        }
    }
}

@Composable
private fun ProgressRow(
    state: cp.player.core.playback.PlaybackUiState,
    positionFlow: Flow<Long>? = null,
    initialPositionMs: Long = state.positionMs,
    onSeek: (Long) -> Unit,
) {
    val positionMs = positionFlow?.let { flow ->
        flow.collectAsState(initial = initialPositionMs).value
    } ?: state.positionMs
    val s = cpStrings()
    val duration = state.durationMs.coerceAtLeast(0L)
    // 时长未知（流媒体元信息还没到、直播流）时滑条位置无法换算成绝对时间，
    // 拖出来必然是错的——保持禁用。但**必须说明原因**：静默失效会让用户
    // 分不清「我拖错了」和「这个音源拖不了」，观感就是「拖了没反应」。
    // 判定与标签统一走 SeekAvailability，不再各处各写一遍。
    // 无损曲后台落盘期间同样禁用：此时引擎放的是不可定位的流，拖了也不会动。
    val seekable = SeekAvailability.isSeekable(duration, state.isLocalizing)
    Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
        // 旧版同款**直线**进度条 —— 1:1 移植自 reference/cp-player-legacy 的 ProgressSection
        // （移动端不用波形；波形留给桌面播放页的 CpSeekBar）。视觉就是 M3 Slider 的
        // 默认 Expressive 观感。拖动期间由 CpPlainSeekBar 自己接管视觉，松手才回调 onSeek。
        cp.player.app.ui.component.CpPlainSeekBar(
            positionMs = positionMs,
            durationMs = duration,
            onSeek = onSeek,
            enabled = seekable,
            trackKey = state.currentTrack?.id,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 时间戳用 onSurfaceVariant，不再写 `onSurface.copy(alpha = 0.6f)`。
            // 手写 alpha 有两个代价：①「跟随封面取色」时对比度不可控 —— 封面色一深，
            // 次级文字就掉到可读性下限以下；② 同一层级的文字在不同页面深浅不一
            // （这里 0.6、顶栏 0.6、歌词页 0.6、评论区 0.7、迷你播放器 0.8），
            // 这正是「浅色主题看着不精致」最主要的来源。
            val formattedPosition = remember(positionMs / 1000) { formatTimeMs(positionMs) }
            CpText(
                formattedPosition,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            // 中间槽位：睡眠定时倒计时优先，没开定时时回落到音质标签。
            // 原先这里只有一条 50% 透明的 labelSmall 音质文字 —— 那个位置等于不存在。
            // 睡眠定时是**持续状态**（可能跨好几首歌），必须常驻可见，
            // 否则用户根本想不起来自己设过，只能去 more 弹层里翻。
            val sleepRemainingMs = state.sleepTimerRemainingMs ?: 0L
            val sleepActive = sleepRemainingMs > 0 || state.sleepAfterTrack
            if (sleepActive) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Rounded.AccessAlarm,
                        contentDescription = null,
                        modifier = Modifier.size(13.dp),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(Modifier.width(4.dp))
                    val formattedSleepRemaining = remember(sleepRemainingMs / 1000) { formatTimeMs(sleepRemainingMs) }
                    CpText(
                        text = if (sleepRemainingMs > 0) {
                            s.player.sleepRemainingLabel(formattedSleepRemaining)
                        } else {
                            s.player.sleepEndsWithTrack
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            } else {
                val formatQuality = state.formatInfo?.qualityLabel?.takeIf { it.isNotBlank() }
                val sourceQuality = state.sourceQualityLabel?.takeIf { it.isNotBlank() }
                val label = when {
                    sourceQuality != null && formatQuality != null -> "$sourceQuality · $formatQuality"
                    sourceQuality != null -> sourceQuality
                    else -> formatQuality
                }
                if (label != null) {
                    CpText(
                        label,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            CpText(
                SeekAvailability.durationLabel(duration),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        // 禁用滑条必须给出原因：静默失效的观感就是「拖了没反应」。
        // 两种原因互斥呈现（落盘优先），由 SeekAvailability 统一决定。
        SeekAvailability.disabledReason(duration, state.isLocalizing)?.let { reason ->
            CpText(
                reason,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
            )
        }
    }
}

// ============================== 评论页 ==============================

@Composable
private fun CommentPage(id: String, type: String) {
    // 列表 / 楼层 / 回复输入条全部在共享组件 CommentPane 里（窄屏评论页与桌面弹层同一份）。
    //
    // ⚠️ `remember` 必须带 key。这里是 pager 的一页，位置不随曲目变化 —— 不带 key 时切歌
    // 会**复用同一个模型**，评论页显示的仍是上一首的评论（模型构造参数只在第一次生效）。
    val model = remember(id, type) { cp.player.app.ui.model.CommentScreenModel(id, type) }
    cp.player.app.ui.component.CommentPane(model = model, modifier = Modifier.fillMaxSize())
}

@Composable
fun DesktopLyricsContent(
    state: cp.player.core.playback.PlaybackUiState,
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
        cp.player.app.ui.component.LyricContent(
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
    CommentPage(trackId, "music")
}
