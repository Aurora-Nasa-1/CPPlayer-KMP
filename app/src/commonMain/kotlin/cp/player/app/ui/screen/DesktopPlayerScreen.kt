package cp.player.app.ui.screen

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cp.player.app.AppModel
import cp.player.app.i18n.cpStrings
import cp.player.app.platform.BackHandler
import cp.player.app.platform.isAndroidPlatform
import cp.player.app.presentation.navigation.AppRoute
import cp.player.app.ui.component.AmbientSpectrumStrip
import cp.player.app.ui.component.CpContextMenu
import cp.player.app.ui.component.CpExpressiveTransportCluster
import cp.player.app.ui.component.CpHoverReveal
import cp.player.app.ui.component.CpHoverRevealPlacement
import cp.player.app.ui.component.CpPlayerModeBar
import cp.player.app.ui.component.ExpressivePlayerPoster
import cp.player.app.ui.component.LocalPlayerTopInset
import cp.player.app.ui.component.PlayerArtworkStage
import cp.player.app.ui.component.PlayerInlineActionButton
import cp.player.app.ui.component.PlayerMoreSheets
import cp.player.app.ui.component.PlayerSecondarySheet
import cp.player.app.ui.component.PlayerSheet
import cp.player.app.ui.component.PlayerTrackInfoBlock
import cp.player.app.ui.component.RealtimeSpectrumDialog
import cp.player.app.ui.component.cpFluidBackground
import cp.player.app.ui.component.cpPressScale
import cp.player.app.ui.component.rememberActiveProviderSupports
import cp.player.app.ui.component.rememberPlayerModeBarSegments
import cp.player.app.ui.component.rememberPlayerMoreSheetState
import cp.player.app.ui.component.rememberPlayerPanels
import cp.player.app.ui.navigation.LocalAppNavigator
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.LocalIsDarkTheme
import cp.player.app.ui.util.LocalKeyboardSurfaceActive
import cp.player.app.ui.util.QueueToggleRegistry
import cp.player.app.ui.util.SeekAvailability
import cp.player.core.ai.AiConfigManager
import cp.player.core.ai.AiFeatureId
import cp.player.core.music.ArtistSummary
import cp.player.core.playback.PlaybackUiState
import cp.player.core.provider.ProviderCapability
import kotlinx.coroutines.flow.Flow

/**
 * 桌面播放页：左侧封面与播放控件，右侧歌词。队列和评论由独立入口打开。
 *
 * 「更多」入口在右栏顶栏右上；弹层与动作实现由
 * [cp.player.app.ui.component.PlayerMoreSheets] 与移动/平板播放页共享。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun DesktopPlayerScreen(
    state: PlaybackUiState,
    positionFlow: Flow<Long>? = null,
    initialPositionMs: Long = state.positionMs,
    onBack: () -> Unit,
    onTogglePlay: () -> Unit,
    onSeek: (Long) -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrev: () -> Unit,
    onRepeat: () -> Unit,
    onShuffle: () -> Unit,
    onLike: () -> Unit,
    onPlayAt: (Int) -> Unit,
    onMove: (Int, Int) -> Unit,
    onRemoveQueue: (Int) -> Unit = {},
    onClearQueue: () -> Unit = {},
    /** 页面转场是否还在进行；转场期间冻结流体背景以省下这段着色器开销。 */
    transitionRunning: Boolean = false,
    containerModifier: Modifier = Modifier,
    artworkModifier: Modifier = Modifier,
    titleModifier: Modifier = Modifier,
    artistModifier: Modifier = Modifier,
) {
    val playback = AppModel.playback
    DesktopPlayerLayout(
        state = state,
        positionFlow = positionFlow,
        initialPositionMs = initialPositionMs,
        volume = state.volume,
        onVolumeChange = { v -> playback.setVolume(v) },
        onBack = onBack,
        onTogglePlay = onTogglePlay,
        onSeek = onSeek,
        onSkipNext = onSkipNext,
        onSkipPrev = onSkipPrev,
        onRepeat = onRepeat,
        onShuffle = onShuffle,
        onLike = onLike,
        onPlayAt = onPlayAt,
        onMove = onMove,
        onRemoveQueue = onRemoveQueue,
        onClearQueue = onClearQueue,
        topChromeInset = LocalPlayerTopInset.current,
        transitionRunning = transitionRunning,
        containerModifier = containerModifier,
        artworkModifier = artworkModifier,
        titleModifier = titleModifier,
        artistModifier = artistModifier,
    )
}

/**
 * 桌面播放页的版式刻度：一套尺寸全由窗口可用宽高推导。
 */
private data class PlayerMetrics(
    val contentWidth: Dp,
    val leftColumnWidth: Dp,
    val controlsWidth: Dp,
    val maxArtworkSize: Dp,
    val columnGap: Dp,
    val horizontalPadding: Dp,
    val verticalPadding: Dp,
    val artToTitle: Dp,
    val titleToSeek: Dp,
    val seekToTransport: Dp,
    val transportToVolume: Dp,
    val showMetaChips: Boolean,
    val transportScale: Float,
    val isShort: Boolean,
)

// The desktop columns start below the 24 dp grabber, which sits 8 dp from the top.
private val DesktopColumnsTopPadding = 36.dp

private fun playerMetrics(
    maxWidth: Dp,
    maxHeight: Dp,
    fontScale: Float,
): PlayerMetrics {
    val textHeight = maxHeight / fontScale.coerceAtLeast(1f)
    val isVeryShort = maxHeight < 580.dp || textHeight < 460.dp
    val isShort = maxHeight < 700.dp || textHeight < 600.dp
    val isUltraWide = maxWidth >= 2200.dp
    val isWide = maxWidth >= 1600.dp
    val isMedium = maxWidth >= 1100.dp

    val horizontalPadding = when {
        isUltraWide -> 56.dp
        isWide -> 44.dp
        isMedium -> 32.dp
        else -> 20.dp
    }
    val verticalPadding = when {
        isVeryShort -> 10.dp
        isShort -> 14.dp
        isWide -> 24.dp
        else -> 18.dp
    }

    val availableWidth = (maxWidth - horizontalPadding * 2).coerceAtLeast(300.dp)

    val contentMaxWidth = when {
        isUltraWide -> 1920.dp
        isWide -> 1680.dp
        isMedium -> 1400.dp
        else -> availableWidth
    }
    val contentWidth = minOf(availableWidth, contentMaxWidth)

    val leftColumnWidth = when {
        maxWidth < 760.dp -> 280.dp
        isShort -> (contentWidth * 0.39f).coerceIn(304.dp, 440.dp)
        isWide -> (contentWidth * 0.35f).coerceIn(440.dp, 520.dp)
        else -> (contentWidth * 0.38f).coerceIn(320.dp, 440.dp)
    }

    val columnGap = when {
        maxWidth < 760.dp -> 16.dp
        isWide -> 48.dp
        isMedium -> 32.dp
        else -> 24.dp
    }

    val transportScale = when {
        isVeryShort -> 0.86f
        isShort -> 0.92f
        leftColumnWidth >= 460.dp -> 1.12f
        leftColumnWidth >= 400.dp -> 1.04f
        else -> 0.96f
    }

    val maxArtworkSize = minOf(leftColumnWidth, if (isWide) 500.dp else 420.dp)
    val controlsWidth = minOf(leftColumnWidth, if (isWide) 480.dp else 420.dp)

    val artToTitle = when {
        isVeryShort -> 8.dp
        isShort -> 12.dp
        else -> 18.dp
    }
    val titleToSeek = when {
        isVeryShort -> 6.dp
        isShort -> 8.dp
        else -> 12.dp
    }
    val seekToTransport = when {
        isVeryShort -> 8.dp
        isShort -> 10.dp
        else -> 14.dp
    }
    val transportToVolume = when {
        isVeryShort -> 8.dp
        isShort -> 10.dp
        else -> 14.dp
    }
    val showMetaChips = !isShort

    return PlayerMetrics(
        contentWidth = contentWidth,
        leftColumnWidth = leftColumnWidth,
        controlsWidth = controlsWidth,
        maxArtworkSize = maxArtworkSize,
        columnGap = columnGap,
        horizontalPadding = horizontalPadding,
        verticalPadding = verticalPadding,
        artToTitle = artToTitle,
        titleToSeek = titleToSeek,
        seekToTransport = seekToTransport,
        transportToVolume = transportToVolume,
        showMetaChips = showMetaChips,
        transportScale = transportScale,
        isShort = isShort,
    )
}

/**
 * 桌面播放页版式本体（无 `AppModel.playback` 依赖，便于 `ImageComposeScene` 离屏核对）。
 */
@Composable
internal fun DesktopPlayerLayout(
    state: PlaybackUiState,
    positionFlow: Flow<Long>? = null,
    initialPositionMs: Long = state.positionMs,
    volume: Float,
    onVolumeChange: (Float) -> Unit,
    onBack: () -> Unit,
    onTogglePlay: () -> Unit,
    onSeek: (Long) -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrev: () -> Unit,
    onRepeat: () -> Unit,
    onShuffle: () -> Unit,
    onLike: () -> Unit,
    onPlayAt: (Int) -> Unit,
    onMove: (Int, Int) -> Unit,
    onRemoveQueue: (Int) -> Unit = {},
    onClearQueue: () -> Unit = {},
    topChromeInset: Dp = 0.dp,
    transitionRunning: Boolean = false,
    containerModifier: Modifier = Modifier,
    artworkModifier: Modifier = Modifier,
    titleModifier: Modifier = Modifier,
    artistModifier: Modifier = Modifier,
    modifier: Modifier = Modifier,
) {
    val track = state.currentTrack ?: return
    val navigator = LocalAppNavigator.current
    val isDark = LocalIsDarkTheme.current
    val isAndroid = isAndroidPlatform()
    val desktop = !isAndroid
    val onArtistClick: ((ArtistSummary) -> Unit)? = remember(navigator) {
        { artist -> navigator.push(AppRoute.UserProfile(artist.id, artist.name, artist.resourceId)) }
    }
    val onChangeLyricsSource: (() -> Unit)? = remember(navigator) {
        { navigator.push(AppRoute.LyricsPluginSettings) }
    }
    val onOpenMv: (Long) -> Unit = remember(navigator, track.id) {
        { mvId -> navigator.push(AppRoute.VideoPlayer(AppModel.toMvMediaId(mvId, trackId = track.id))) }
    }
    val moreSheets = rememberPlayerMoreSheetState()
    var playerSheet by rememberPlayerPanels().sheet
    val keyboardSurfaceActive = LocalKeyboardSurfaceActive.current
    val queueEntry = remember {
        QueueToggleRegistry.Entry(
            surfaceActive = keyboardSurfaceActive,
            priority = 2,
            onToggle = {
                playerSheet = if (playerSheet == PlayerSheet.Queue) null else PlayerSheet.Queue
            },
        )
    }
    SideEffect { queueEntry.surfaceActive = keyboardSurfaceActive }
    DisposableEffect(queueEntry) {
        QueueToggleRegistry.register(queueEntry)
        onDispose { QueueToggleRegistry.unregister(queueEntry) }
    }
    var isZenMode by remember { mutableStateOf(false) }
    var fabMenuExpanded by remember { mutableStateOf(false) }
    var showRealtimeSpectrum by remember(track.id) { mutableStateOf(false) }
    val expressiveStyle by AppModel.desktopPlayerExpressiveStyleFlow.collectAsState()
    val toggleDesktopPlayerStyle = {
        AppModel.setDesktopPlayerExpressiveStyle(!expressiveStyle)
    }
    val desktopVolumeVisible by AppModel.desktopPlayerVolumeVisibleFlow.collectAsState()
    val desktopSpectrumVisible by AppModel.desktopPlayerSpectrumVisibleFlow.collectAsState()
    val showVolume = !isZenMode && (!desktop || desktopVolumeVisible)
    val supportsComments = rememberActiveProviderSupports(ProviderCapability.COMMENTS)

    val playerConfig by AppModel.mobilePlayerCustomConfigFlow.collectAsState()
    val aiConfig by AiConfigManager.instance.configFlow.collectAsState()
    val aiLyricsTranslationEnabled = aiConfig.isFeatureEnabled(AiFeatureId.LYRICS_TRANSLATION)
    var showTranslation by remember(playerConfig.showTranslation) { mutableStateOf(playerConfig.showTranslation) }
    val toggleTranslation = {
        val next = !showTranslation
        showTranslation = next
        AppModel.updateMobilePlayerCustomConfig { it.copy(showTranslation = next) }
    }
    val duration = state.durationMs.coerceAtLeast(0L)
    val seekable = SeekAvailability.isSeekable(duration, state.isLocalizing)

    val colors = MaterialTheme.colorScheme
    val background = Brush.verticalGradient(
        listOf(if (expressiveStyle) colors.surfaceContainerHigh else colors.surfaceContainerLow, colors.surface),
    )
    val fluidBackground by AppModel.fluidBackgroundFlow.collectAsState()

    BackHandler(enabled = isZenMode) {
        isZenMode = false
    }

    if (showRealtimeSpectrum) {
        RealtimeSpectrumDialog(
            track = track,
            onDismiss = { showRealtimeSpectrum = false },
        )
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .cpFluidBackground(
                enabled = fluidBackground,
                fallback = background,
                pauseShaderAnimation = transitionRunning,
                coverUrl = track.coverUrl,
                playing = state.isPlaying,
            )
            .then(containerModifier),
    ) {
        val effectiveHeight = (maxHeight - topChromeInset).coerceAtLeast(200.dp)
        val fontScale = LocalDensity.current.fontScale
        val metrics = remember(maxWidth, effectiveHeight, fontScale) {
            playerMetrics(maxWidth, effectiveHeight, fontScale)
        }
        val leftColumnWidth = metrics.leftColumnWidth
        val columnsTopPadding = if (desktop) DesktopColumnsTopPadding else metrics.verticalPadding

        val titleStyle = when {
            metrics.isShort -> MaterialTheme.typography.titleLarge
            leftColumnWidth >= 480.dp -> MaterialTheme.typography.headlineMedium
            leftColumnWidth >= 360.dp -> MaterialTheme.typography.headlineSmall
            else -> MaterialTheme.typography.titleLarge
        }
        val artistStyle = when {
            metrics.isShort -> MaterialTheme.typography.bodyMedium
            leftColumnWidth >= 480.dp -> MaterialTheme.typography.titleLarge
            else -> MaterialTheme.typography.titleMedium
        }
        val lyricFontSize = when {
            maxWidth < 760.dp -> 20.sp
            metrics.isShort -> 24.sp
            leftColumnWidth >= 480.dp -> 34.sp
            leftColumnWidth >= 400.dp -> 30.sp
            else -> 28.sp
        }

        val s = cpStrings()

        val contextMenuItems = rememberDesktopContextMenuItems(
            state = state,
            showTranslation = showTranslation,
            isZenMode = isZenMode,
            supportsComments = supportsComments,
            expressiveStyle = expressiveStyle,
            aiLyricsTranslationEnabled = aiLyricsTranslationEnabled,
            moreSheets = moreSheets,
            onTogglePlay = onTogglePlay,
            onSkipNext = onSkipNext,
            onSkipPrev = onSkipPrev,
            onLike = onLike,
            onShuffle = onShuffle,
            onRepeat = onRepeat,
            onToggleDesktopStyle = toggleDesktopPlayerStyle,
            onToggleTranslation = toggleTranslation,
            onToggleZenMode = { isZenMode = !isZenMode },
            onOpenSheet = { playerSheet = it },
            onChangeLyricsSource = onChangeLyricsSource,
            onOpenMv = onOpenMv,
            onBack = onBack,
        )

        CpContextMenu(
            items = contextMenuItems,
            modifier = Modifier.fillMaxSize(),
            passive = true,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(
                        top = topChromeInset + columnsTopPadding,
                        bottom = metrics.verticalPadding,
                        start = metrics.horizontalPadding,
                        end = metrics.horizontalPadding,
                    ),
                contentAlignment = Alignment.TopCenter,
            ) {
                Row(
                    modifier = Modifier
                        .width(metrics.contentWidth)
                        .fillMaxHeight(),
                    horizontalArrangement = Arrangement.spacedBy(metrics.columnGap),
                ) {
                    // 桌面封面与右栏工具共用同一条顶线。
                    Column(
                        modifier = Modifier.width(leftColumnWidth).fillMaxHeight(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        if (expressiveStyle) {
                            ExpressivePlayerPoster(
                                track = track,
                                state = state,
                                config = playerConfig,
                                onArtistClick = onArtistClick,
                                onToggleStyle = toggleDesktopPlayerStyle,
                                modifier = Modifier.fillMaxWidth().weight(1f),
                                artworkModifier = artworkModifier,
                                titleModifier = titleModifier.clickable { moreSheets.showSongInfo = true },
                                artistModifier = artistModifier,
                            )
                            Spacer(Modifier.height(metrics.titleToSeek))
                        } else {
                            val artHoverInteraction = remember { MutableInteractionSource() }
                            val artHovered by artHoverInteraction.collectIsHoveredAsState()
                            BoxWithConstraints(
                                modifier = Modifier.fillMaxWidth().weight(1f, fill = false),
                                contentAlignment = Alignment.Center,
                            ) {
                                val artSize = minOf(maxWidth, maxHeight, metrics.maxArtworkSize)
                                PlayerArtworkStage(
                                    track = track,
                                    isPlaying = state.isPlaying,
                                    size = artSize,
                                    modifier = Modifier.hoverable(artHoverInteraction),
                                    artworkModifier = artworkModifier,
                                    pinTopEdge = desktop,
                                    overlay = {
                                        androidx.compose.animation.AnimatedVisibility(
                                            visible = isAndroid && (artHovered || isZenMode),
                                            enter = fadeIn(CpMotion.effectsFast()),
                                            exit = fadeOut(CpMotion.effectsFast()),
                                            modifier = Modifier
                                                .align(Alignment.BottomEnd)
                                                .padding(12.dp),
                                        ) {
                                            CpHoverReveal(
                                                fullText = if (isZenMode) s.player.exitImmersive else s.player.immersive,
                                                placement = CpHoverRevealPlacement.Above,
                                            ) {
                                                Surface(
                                                    onClick = { isZenMode = !isZenMode },
                                                    shape = CircleShape,
                                                    color = Color.Black.copy(alpha = if (isDark) 0.45f else 0.36f),
                                                    border = BorderStroke(0.5.dp, Color.White.copy(alpha = 0.24f)),
                                                    modifier = Modifier.size(34.dp).cpPressScale(),
                                                ) {
                                                    Box(contentAlignment = Alignment.Center) {
                                                        Icon(
                                                            imageVector = if (isZenMode) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                                                            contentDescription = if (isZenMode) s.player.exitImmersive else s.player.immersive,
                                                            modifier = Modifier.size(18.dp),
                                                            tint = Color.White,
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    },
                                )
                            }

                            Spacer(Modifier.height(metrics.artToTitle))
                        }

                        Column(
                            modifier = Modifier.width(metrics.controlsWidth),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            if (!expressiveStyle) {
                                PlayerTrackInfoBlock(
                                    state = state,
                                    track = track,
                                    titleStyle = titleStyle,
                                    artistStyle = artistStyle,
                                    onArtistClick = onArtistClick,
                                    onLike = onLike,
                                    onOpenMv = onOpenMv,
                                    onOpenAudioEngine = { navigator.push(AppRoute.AudioEngineSettings) },
                                    showMetaChips = metrics.showMetaChips && !isZenMode,
                                    touchFriendly = false,
                                    outlinedQualityBadge = desktop,
                                    titleModifier = titleModifier,
                                    artistModifier = artistModifier,
                                )

                                Spacer(Modifier.height(metrics.titleToSeek))
                            }

                            AnimatedVisibility(
                                visible = desktopSpectrumVisible,
                                enter = fadeIn(CpMotion.effects()) + expandVertically(CpMotion.spatial()),
                                exit = fadeOut(CpMotion.effects()) + shrinkVertically(CpMotion.spatial()),
                            ) {
                                AmbientSpectrumStrip(
                                    isPlaying = state.isPlaying,
                                    height = if (metrics.isShort) 24.dp else 32.dp,
                                    centered = true,
                                    onClick = { showRealtimeSpectrum = true },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(bottom = if (metrics.isShort) 4.dp else 6.dp),
                                )
                            }

                            DesktopProgressSection(
                                state = state,
                                positionFlow = positionFlow,
                                initialPositionMs = initialPositionMs,
                                duration = duration,
                                seekable = seekable,
                                trackKey = track.id,
                                onSeek = onSeek,
                                useWavy = !expressiveStyle || playerConfig.useWavySeekBar,
                            )

                            Spacer(Modifier.height(metrics.seekToTransport))

                            if (expressiveStyle) {
                                CpExpressiveTransportCluster(
                                    isPlaying = state.isPlaying,
                                    isBuffering = state.isBuffering,
                                    onPrevious = onSkipPrev,
                                    onTogglePlay = onTogglePlay,
                                    onNext = onSkipNext,
                                    compact = metrics.isShort || !desktop,
                                    modifier = Modifier.fillMaxWidth(),
                                )

                                Spacer(Modifier.height(if (metrics.isShort) 8.dp else 10.dp))

                                val modeSegments = rememberPlayerModeBarSegments(
                                    state = state,
                                    onShuffle = onShuffle,
                                    onRepeat = onRepeat,
                                    onLike = onLike,
                                )
                                CpPlayerModeBar(
                                    segments = modeSegments,
                                    trailingIcon = Icons.AutoMirrored.Rounded.QueueMusic,
                                    trailingContentDescription = s.player.queue,
                                    onTrailingClick = { playerSheet = PlayerSheet.Queue },
                                    trailingActive = playerSheet == PlayerSheet.Queue,
                                    height = if (metrics.isShort) 48.dp else 52.dp,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            } else {
                                PlayerTransportRow(
                                    state = state,
                                    onTogglePlay = onTogglePlay,
                                    onSkipNext = onSkipNext,
                                    onSkipPrev = onSkipPrev,
                                    onRepeat = onRepeat,
                                    onShuffle = onShuffle,
                                    scale = metrics.transportScale,
                                    modifier = Modifier.fillMaxWidth(),
                                    subtle = desktop,
                                )
                            }

                            AnimatedVisibility(
                                visible = showVolume,
                                enter = fadeIn(CpMotion.effects()) + expandVertically(CpMotion.spatial()),
                                exit = fadeOut(CpMotion.effects()) + shrinkVertically(CpMotion.spatial()),
                            ) {
                                Column {
                                    Spacer(Modifier.height(metrics.transportToVolume))
                                    if (expressiveStyle) {
                                        DesktopExpressiveVolumeControl(
                                            volume = volume,
                                            onVolumeChange = onVolumeChange,
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                    } else {
                                        DesktopVolumeControl(
                                            volume = volume,
                                            onVolumeChange = onVolumeChange,
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // 队列与评论沿用手机端弹层；右栏工具悬浮在歌词上，歌词占满整栏高度。
                    Box(Modifier.weight(1f).fillMaxHeight()) {
                        DesktopLyricsContent(
                            state = state,
                            positionFlow = positionFlow,
                            initialPositionMs = initialPositionMs,
                            onSeek = onSeek,
                            showTranslation = showTranslation,
                            onRepeat = onRepeat,
                            onLikeClick = onLike,
                            onChangeSource = onChangeLyricsSource,
                            lineFontSize = lyricFontSize,
                            focusedPaneStyle = desktop,
                            modifier = if (isZenMode) Modifier else Modifier.padding(top = 56.dp, bottom = 56.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        )
                        DesktopLyricsTopCluster(
                            visible = !isZenMode,
                            expressiveStyle = expressiveStyle,
                            supportsComments = supportsComments,
                            playerSheet = playerSheet,
                            isDark = isDark,
                            onToggleDesktopStyle = toggleDesktopPlayerStyle,
                            onOpenSheet = { playerSheet = it },
                            onOpenMoreMenu = { moreSheets.showMoreMenu = true },
                            modifier = Modifier.align(Alignment.TopEnd).padding(4.dp),
                        )
                        if (!isZenMode) {
                            DesktopLyricsFabMenu(
                                expanded = fabMenuExpanded,
                                onExpandedChange = { fabMenuExpanded = it },
                                showTranslation = showTranslation,
                                aiLyricsTranslationEnabled = aiLyricsTranslationEnabled,
                                moreSheets = moreSheets,
                                onToggleTranslation = toggleTranslation,
                                spectrumVisible = desktopSpectrumVisible,
                                onToggleSpectrumVisible = {
                                    AppModel.setDesktopPlayerSpectrumVisible(!desktopSpectrumVisible)
                                },
                                onOpenRealtimeSpectrum = { showRealtimeSpectrum = true },
                                onOpenAudioEffects = { navigator.push(AppRoute.AudioEngineSettings) },
                                modifier = Modifier.align(Alignment.BottomEnd),
                            )
                        }
                    }
                }
            }

            AnimatedVisibility(
                visible = !isZenMode,
                enter = fadeIn(CpMotion.effectsFast()),
                exit = fadeOut(CpMotion.effectsFast()),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 8.dp + topChromeInset),
            ) {
                PlayerSheetGrabber(onClick = onBack)
            }

            AnimatedVisibility(
                visible = isZenMode,
                enter = fadeIn(CpMotion.effectsFast()),
                exit = fadeOut(CpMotion.effectsFast()),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 12.dp + topChromeInset, end = metrics.horizontalPadding),
            ) {
                PlayerInlineActionButton(
                    icon = Icons.Rounded.FullscreenExit,
                    label = s.player.exitImmersive,
                    active = true,
                    size = 48.dp,
                    onClick = { isZenMode = false },
                )
            }
        }
    }

    PlayerSecondarySheet(
        sheet = playerSheet,
        state = state,
        supportsComments = supportsComments,
        onPlayAt = onPlayAt,
        onMove = onMove,
        onRemoveQueue = onRemoveQueue,
        onClearQueue = onClearQueue,
        onShuffle = onShuffle,
        onRepeat = onRepeat,
        onClose = { playerSheet = null },
    )
    PlayerMoreSheets(state = state, sheets = moreSheets)
}
