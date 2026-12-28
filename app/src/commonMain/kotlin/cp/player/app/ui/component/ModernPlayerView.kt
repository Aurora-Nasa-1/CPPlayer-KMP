package cp.player.app.ui.component

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import cp.player.app.AppModel
import cp.player.app.i18n.cpStrings
import cp.player.app.platform.isAndroidPlatform
import cp.player.app.platform.BackHandler
import cp.player.app.presentation.navigation.AppRoute
import cp.player.app.ui.feedback.CpHaptic
import cp.player.app.ui.feedback.LocalCpHaptics
import cp.player.app.ui.model.CommentScreenModel
import cp.player.app.ui.model.MobilePlayerStyle
import cp.player.app.ui.navigation.LocalAppNavigator
import cp.player.app.ui.util.next
import cp.player.app.ui.util.LocalKeyboardSurfaceActive
import cp.player.app.ui.util.QueueToggleRegistry
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.cpNestedSurface
import cp.player.core.music.ArtistSummary
import cp.player.core.playback.PlaybackUiState
import cp.player.core.provider.ProviderCapability
import kotlinx.coroutines.flow.Flow

internal fun modernPlayerFallbackColors(
    colorScheme: ColorScheme,
    expressive: Boolean = false,
): List<Color> = if (expressive) {
    val top = androidx.compose.ui.graphics.lerp(colorScheme.primaryContainer, colorScheme.surfaceContainerHigh, 0.35f)
    val mid = androidx.compose.ui.graphics.lerp(colorScheme.primaryContainer, colorScheme.surfaceContainerLow, 0.52f)
    val bottom = androidx.compose.ui.graphics.lerp(colorScheme.primaryContainer, colorScheme.surface, 0.65f)
    listOf(top, mid, bottom)
} else {
    listOf(colorScheme.surfaceContainerHigh, colorScheme.surfaceContainerLow, colorScheme.surface)
}

@Composable
internal fun rememberPlayerFallbackBrush(expressive: Boolean): Brush {
    val colors = MaterialTheme.colorScheme
    return remember(expressive, colors.primaryContainer, colors.surfaceContainerHigh, colors.surfaceContainerLow, colors.surface) {
        Brush.verticalGradient(modernPlayerFallbackColors(colors, expressive))
    }
}

/** Mobile player host. Playback, sheets and navigation stay outside the layout. */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun SharedTransitionScope.ModernPlayerScreenContent(
    state: PlaybackUiState,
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
    onCyclePlayMode: (() -> Unit)? = null,
) {
    val navigator = LocalAppNavigator.current
    val config by AppModel.mobilePlayerCustomConfigFlow.collectAsState()
    val haptics = LocalCpHaptics.current
    val supportsComments = rememberActiveProviderSupports(ProviderCapability.COMMENTS)
    val isExpressive = config.style == MobilePlayerStyle.Expressive
    val threePaneActive = isExpressive && config.threePaneEnabled
    val panes = rememberPlayerPanels()
    var lyricsExpanded by panes.lyrics
    var threePanePage by rememberSaveable { mutableIntStateOf(1) }
    var playerSheet by panes.sheet
    val showQueue = playerSheet == PlayerSheet.Queue
    val showComments = playerSheet == PlayerSheet.Comments && supportsComments
    val keyboardSurfaceActive = LocalKeyboardSurfaceActive.current
    val queueEntry = remember {
        QueueToggleRegistry.Entry(
            surfaceActive = keyboardSurfaceActive,
            priority = 2,
            onToggle = { playerSheet = if (playerSheet == PlayerSheet.Queue) null else PlayerSheet.Queue },
        )
    }
    SideEffect { queueEntry.surfaceActive = keyboardSurfaceActive }
    DisposableEffect(queueEntry) {
        QueueToggleRegistry.register(queueEntry)
        onDispose { QueueToggleRegistry.unregister(queueEntry) }
    }
    val more = rememberPlayerMoreSheetState()
    var isImmersiveActive by remember { mutableStateOf(false) }

    val anySheetOpen = showQueue || showComments || more.showMoreMenu || more.showSimilarSongs ||
        more.showAddToPlaylist || more.showSleepTimer || more.showSongInfo || more.showDevicePicker || more.showLyricOffset
    val isLyricsVisible = if (threePaneActive) threePanePage == 0 else lyricsExpanded
    val isImmersive = isAndroidPlatform() && isLyricsVisible && config.lyricsImmersiveEnabled && isImmersiveActive && !anySheetOpen

    BackHandler(enabled = isImmersive) {
        isImmersiveActive = false
    }

    BackHandler(enabled = !isImmersive && threePaneActive && threePanePage != 1 && !showQueue && !showComments) {
        threePanePage = 1
    }

    BackHandler(enabled = !isImmersive && !threePaneActive && lyricsExpanded && !showQueue && !showComments) {
        lyricsExpanded = false
    }

    val dismissal = rememberPlayerDismissModifiers(onBack)
    val allowSharedBounds = LocalPlayerAllowSharedBounds.current
    val playerGestureTransformActive = !allowSharedBounds
    val onArtist: ((ArtistSummary) -> Unit)? = remember(navigator) {
        { artist -> navigator.push(AppRoute.UserProfile(artist.id, artist.name, artist.resourceId)) }
    }
    val onChangeSource: (() -> Unit)? = remember(navigator) {
        { navigator.push(AppRoute.LyricsPluginSettings) }
    }

    val currentTrack = state.currentTrack
    val containerSharedModifier = if (allowSharedBounds && LocalPlayerShareContainer.current) {
        Modifier.sharedBounds(
            sharedContentState = rememberSharedContentState("player-container"),
            animatedVisibilityScope = animatedVisibilityScope,
            boundsTransform = CpMotion.PlayerSharedBoundsTransform,
            zIndexInOverlay = 0f,
        )
    } else Modifier

    val artworkSharedModifier = if (allowSharedBounds && currentTrack != null) {
        Modifier.sharedBounds(
            sharedContentState = rememberSharedContentState("cover-${currentTrack.id}"),
            animatedVisibilityScope = animatedVisibilityScope,
            boundsTransform = CpMotion.PlayerSharedBoundsTransform,
            zIndexInOverlay = 1f,
            clipInOverlayDuringTransition = OverlayClip(MaterialTheme.shapes.medium),
        )
    } else Modifier

    val titleModifier = if (allowSharedBounds && currentTrack != null) {
        Modifier.sharedBounds(
            sharedContentState = rememberSharedContentState("title-${currentTrack.id}"),
            animatedVisibilityScope = animatedVisibilityScope,
            boundsTransform = CpMotion.PlayerSharedBoundsTransform,
            resizeMode = SharedTransitionScope.ResizeMode.scaleToBounds(ContentScale.Fit, Alignment.CenterStart),
            zIndexInOverlay = 1f,
        )
    } else Modifier

    val artistModifier = if (allowSharedBounds && currentTrack != null) {
        Modifier.sharedBounds(
            sharedContentState = rememberSharedContentState("artist-${currentTrack.id}"),
            animatedVisibilityScope = animatedVisibilityScope,
            boundsTransform = CpMotion.PlayerSharedBoundsTransform,
            resizeMode = SharedTransitionScope.ResizeMode.scaleToBounds(ContentScale.Fit, Alignment.CenterStart),
            zIndexInOverlay = 1f,
        )
    } else Modifier

    val backgroundBrush = rememberPlayerFallbackBrush(isExpressive)
    val fluidBackground by AppModel.fluidBackgroundFlow.collectAsState()

    val toggleLyrics: () -> Unit = {
        haptics.perform(CpHaptic.Tick)
        val target = !lyricsExpanded
        lyricsExpanded = target
        if (!target) {
            isImmersiveActive = false
        }
    }
    val toggleTranslation: () -> Unit = {
        AppModel.updateMobilePlayerCustomConfig { it.copy(showTranslation = !it.showTranslation) }
    }
    val toggleImmersive: () -> Unit = {
        haptics.perform(CpHaptic.Tick)
        isImmersiveActive = !isImmersiveActive
    }
    val lyricsSlot: @Composable (Modifier) -> Unit = { lyricsModifier ->
        LyricContent(
            state = state,
            positionFlow = positionFlow,
            initialPositionMs = initialPositionMs,
            showTranslation = config.showTranslation,
            onSeek = onSeek,
            onChangeSource = onChangeSource,
            modifier = lyricsModifier,
            contentPadding = PaddingValues(vertical = 32.dp),
        )
    }
    val commentsSlot: (@Composable (Modifier) -> Unit)? = if (supportsComments && currentTrack != null) {
        { commentsModifier ->
            val model = remember(currentTrack.id) { CommentScreenModel(currentTrack.id, "music") }
            CommentPane(
                model = model,
                modifier = commentsModifier,
                sortChipContainerColor = cpNestedSurface(),
            )
        }
    } else null
    val queueSlot: (@Composable (Modifier) -> Unit)? = if (!supportsComments) {
        { queueModifier ->
            PlayerQueue(
                state = state,
                onPlayAt = onPlayAt,
                onRemove = onRemoveQueue,
                onMove = onMoveQueue,
                onClear = onClearQueue,
                onShuffle = onShuffle,
                onRepeat = onRepeat,
                modifier = queueModifier,
            )
        }
    } else null

    Box(
        Modifier.fillMaxSize()
            .then(dismissal.transform)
            .then(containerSharedModifier)
            .cpFluidBackground(
                enabled = fluidBackground,
                fallback = backgroundBrush,
                pauseShaderAnimation = shouldPauseFluidBackgroundDuringNavigation(
                    animatedVisibilityScope.transition.isRunning || playerGestureTransformActive,
                ),
                coverUrl = state.currentTrack?.coverUrl,
            ),
    ) {
        // 风格切换（Minimal ↔ Expressive）：Fade Through + 微缩放。两套版式控件密度不同，
        // 硬切会闪白底；旧版式快速淡出、新版式错峰淡入落位。封面/标题共享元素仍走
        // PlayerSharedBoundsTransform，AnimatedContent 只过渡非共享部分。
        AnimatedContent(
            targetState = isExpressive,
            modifier = Modifier.fillMaxSize(),
            transitionSpec = { CpMotion.playerStyleSwitch() using SizeTransform(clip = false) },
            label = "modern-player-style-switch",
        ) { expressive ->
            if (expressive) {
            MobileExpressiveNowPlayingLayout(
                state = state,
                positionFlow = positionFlow,
                initialPositionMs = initialPositionMs,
                config = config,
                lyricsExpanded = lyricsExpanded,
                threePanePage = threePanePage,
                onThreePanePageChange = { page ->
                    threePanePage = page
                    if (page != 0 && isImmersiveActive) {
                        isImmersiveActive = false
                    }
                },
                supportsComments = supportsComments,
                onBack = onBack,
                onToggleLyrics = toggleLyrics,
                onToggleTranslation = toggleTranslation,
                onTogglePlay = onTogglePlay,
                onSeek = onSeek,
                onSkipNext = onSkipNext,
                onSkipPrevious = onSkipPrev,
                onLike = { AppModel.toggleFavoriteOf(state.currentTrack?.id) },
                onArtistClick = onArtist,
                onQueue = { playerSheet = PlayerSheet.Queue },
                onComments = { playerSheet = PlayerSheet.Comments },
                onCast = { more.showDevicePicker = true },
                onMore = { more.showMoreMenu = true },
                onSongInfoAndQuality = { more.showSongInfo = true },
                onTogglePosterMode = {
                    haptics.perform(CpHaptic.Tick)
                    AppModel.updateMobilePlayerCustomConfig { it.copy(posterMode = !it.posterMode) }
                },
                onShuffle = onShuffle,
                onRepeat = onRepeat,
                onCyclePlayMode = onCyclePlayMode,
                modifier = Modifier.fillMaxSize(),
                contentModifier = Modifier.windowInsetsPadding(WindowInsets.systemBars),
                dismissGesture = dismissal.gesture,
                artworkModifier = artworkSharedModifier,
                titleModifier = titleModifier,
                artistModifier = artistModifier,
                isImmersive = isImmersive,
                onToggleImmersive = toggleImmersive,
                onImmersiveChange = { active -> isImmersiveActive = active },
                isTransitionRunning = animatedVisibilityScope.transition.isRunning,
                lyricsContent = lyricsSlot,
                commentsContent = commentsSlot,
                queueContent = queueSlot,
            )
            } else {
            MobileNowPlayingLayout(
                state = state,
                positionFlow = positionFlow,
                initialPositionMs = initialPositionMs,
                config = config,
                lyricsExpanded = lyricsExpanded,
                supportsComments = supportsComments,
                onBack = onBack,
                onToggleLyrics = toggleLyrics,
                onToggleTranslation = toggleTranslation,
                onTogglePlay = onTogglePlay,
                onSeek = onSeek,
                onSkipNext = onSkipNext,
                onSkipPrevious = onSkipPrev,
                onLike = { AppModel.toggleFavoriteOf(state.currentTrack?.id) },
                onArtistClick = onArtist,
                onQueue = { playerSheet = PlayerSheet.Queue },
                onComments = { playerSheet = PlayerSheet.Comments },
                onMore = { more.showMoreMenu = true },
                onCast = { more.showDevicePicker = true },
                onShuffle = onShuffle,
                onRepeat = onRepeat,
                modifier = Modifier.fillMaxSize(),
                contentModifier = Modifier.windowInsetsPadding(WindowInsets.systemBars),
                dismissGesture = dismissal.gesture,
                artworkModifier = artworkSharedModifier,
                titleModifier = titleModifier,
                artistModifier = artistModifier,
                isImmersive = isImmersive,
                onToggleImmersive = toggleImmersive,
                onImmersiveChange = { active -> isImmersiveActive = active },
                isTransitionRunning = animatedVisibilityScope.transition.isRunning,
                lyricsContent = lyricsSlot,
            )
            }
        }
    }

    PlayerSecondarySheet(
        sheet = playerSheet,
        state = state,
        supportsComments = supportsComments,
        onPlayAt = onPlayAt,
        onMove = onMoveQueue,
        onRemoveQueue = onRemoveQueue,
        onClearQueue = onClearQueue,
        onShuffle = onShuffle,
        onRepeat = onRepeat,
        onClose = { playerSheet = null },
    )
    PlayerMoreSheets(
        state = state,
        sheets = more,
        onOpenComments = if (supportsComments) ({ playerSheet = PlayerSheet.Comments }) else null,
    )
}

@Composable
fun ModernCommentBottomSheet(trackId: String, onClose: () -> Unit) {
    val model = remember(trackId) { CommentScreenModel(trackId, "music") }
    val s = cpStrings()
    if (LocalWindowChromeActive.current) {
        DesktopRightSideDrawer(onDismissRequest = onClose, width = 440.dp) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CpText(
                    text = s.player.tabComments,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                IconButton(onClick = onClose) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = s.common.close,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            CommentPane(
                model = model,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = CpSpacing.pageHorizontal),
                sortChipContainerColor = cpNestedSurface(),
            )
        }
        return
    }
    LegacyModalBottomSheet(onDismissRequest = onClose, skipPartiallyExpanded = true) {
        Column(
            Modifier.fillMaxWidth().fillMaxHeight(0.84f)
                .padding(horizontal = CpSpacing.pageHorizontal),
        ) {
            CommentPane(
                model = model,
                modifier = Modifier.fillMaxSize(),
                sortChipContainerColor = cpNestedSurface(),
            )
        }
    }
}
