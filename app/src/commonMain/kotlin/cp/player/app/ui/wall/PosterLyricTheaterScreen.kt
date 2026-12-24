package cp.player.app.ui.wall

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cp.player.app.AppModel
import cp.player.app.i18n.cpStrings
import cp.player.app.platform.onExitingHeavyVisualScene
import cp.player.app.ui.component.CpArtworkImage
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.CpTitleBarHeight
import cp.player.app.ui.component.LocalIsExpanded
import cp.player.app.ui.component.LocalPlayerTopInset
import cp.player.app.ui.component.LocalWindowChromeActive
import cp.player.app.ui.component.SmoothPositionSource
import cp.player.app.ui.component.resolveFluidPalette
import cp.player.app.ui.lyrics.special.RainyWindowBackdrop
import cp.player.app.ui.lyrics.special.SpecialLyricPrefs
import cp.player.app.ui.theme.CoverFluidPaletteCache
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.util.DesktopShell
import cp.player.app.ui.util.LyricOffsetManager
import cp.player.app.ui.util.rememberCoverImageRequest
import cp.player.core.playback.LyricsState
import cp.player.core.playback.PlaybackUiState
import kotlinx.coroutines.delay

@Composable
internal fun PosterLyricTheaterScreen(
    playback: PlaybackUiState,
    onBack: () -> Unit,
    onPlayPause: () -> Unit,
    onSkipPrev: () -> Unit,
    onSkipNext: () -> Unit,
    onSeek: (Long) -> Unit,
) {
    DisposableEffect(Unit) {
        onDispose { onExitingHeavyVisualScene() }
    }
    val s = cpStrings()
    var selectedStyleIndex by rememberSaveable { mutableIntStateOf(0) }
    val style = PosterLyricStyle.fromSetting(selectedStyleIndex)
    var rainConfig by remember { mutableStateOf(SpecialLyricPrefs.loadRainyWindowConfig()) }
    var rainWipeTrigger by remember { mutableIntStateOf(0) }
    var rainRefogTrigger by remember { mutableIntStateOf(0) }

    val track = playback.currentTrack
    val trackId = track?.id
    val lyricsState = playback.lyrics
    val lyrics = (lyricsState as? LyricsState.Success)?.lines.orEmpty()
    val playing = playback.isPlaying

    // Frame-accurate position extrapolation (matches LyricContent) so spatial word lighting
    // runs at display refresh rate without recreating MutableState on every 200ms poll.
    val lyricOffsetMs = if (!trackId.isNullOrBlank()) LyricOffsetManager.getOffset(trackId) else 0L
    val positionSource = remember(trackId) { SmoothPositionSource() }
    val smoothPosition = remember(positionSource) { mutableLongStateOf(playback.positionMs + lyricOffsetMs) }
    val authoritativePos = rememberUpdatedState(playback.positionMs)
    val playingState = rememberUpdatedState(playing)

    LaunchedEffect(positionSource, lyricOffsetMs) {
        snapshotFlow { authoritativePos.value to playingState.value }.collect { (pos, isPlaying) ->
            positionSource.update(pos, isPlaying)
            if (!isPlaying) {
                smoothPosition.longValue = pos + lyricOffsetMs
            }
        }
    }
    LaunchedEffect(positionSource, playing, DesktopShell.isWindowHidden, lyricOffsetMs) {
        if (!playing || DesktopShell.isWindowHidden) return@LaunchedEffect
        while (true) {
            withFrameNanos {
                smoothPosition.longValue = positionSource.currentMs() + lyricOffsetMs
            }
        }
    }

    val time = rememberPosterSceneTime(playing)

    // Resolve dark-theater ambient palette from current track cover or theme primary.
    val playerCoverScope by AppModel.playerCoverScopeFlow.collectAsState()
    val allowCover = playerCoverScope.appliesToFull()
    val currentCoverPalette by AppModel.currentCoverFluidPalette.collectAsState()
    val primary = MaterialTheme.colorScheme.primary
    val rawAmbientPalette = remember(track?.coverUrl, currentCoverPalette, primary, allowCover) {
        val coverUrl = track?.coverUrl?.takeIf { it.isNotBlank() }
        val cachedCover = if (allowCover && coverUrl != null) {
            CoverFluidPaletteCache.get(coverUrl, dark = true)
        } else null
        resolveFluidPalette(
            explicit = null,
            cachedCover = cachedCover,
            currentCover = currentCoverPalette,
            primary = primary,
            base = Color(0xFF07080C),
            dark = true,
            allowCover = allowCover,
        )
    }
    val ambient0 by animateColorAsState(rawAmbientPalette.getOrElse(0) { DefaultPosterAmbientColors[0] }, CpMotion.effectsSlow(), label = "theaterAmb0")
    val ambient1 by animateColorAsState(rawAmbientPalette.getOrElse(1) { DefaultPosterAmbientColors[1] }, CpMotion.effectsSlow(), label = "theaterAmb1")
    val ambient2 by animateColorAsState(rawAmbientPalette.getOrElse(2) { DefaultPosterAmbientColors[2] }, CpMotion.effectsSlow(), label = "theaterAmb2")
    val ambient3 by animateColorAsState(rawAmbientPalette.getOrElse(3) { DefaultPosterAmbientColors[3] }, CpMotion.effectsSlow(), label = "theaterAmb3")
    val ambientColors = remember(ambient0, ambient1, ambient2, ambient3) {
        listOf(ambient0, ambient1, ambient2, ambient3)
    }

    var controlsVisible by rememberSaveable { mutableStateOf(true) }
    var stylePicker by remember { mutableStateOf(false) }
    var interacting by remember { mutableStateOf(false) }
    var hoveringControls by remember { mutableStateOf(false) }
    var activityTick by remember { mutableIntStateOf(0) }

    LaunchedEffect(controlsVisible, stylePicker, playing, interacting, hoveringControls, activityTick) {
        if (controlsVisible && !stylePicker && playing && !interacting && !hoveringControls) {
            delay(5000)
            controlsVisible = false
        }
    }

    val currentIndex by remember(lyrics) {
        derivedStateOf {
            if (lyrics.isEmpty()) -1
            else lyrics.indexOfLast { it.time <= smoothPosition.longValue }.takeIf { it >= 0 } ?: 0
        }
    }

    val statusSubtitle = when (lyricsState) {
        LyricsState.Loading -> s.player.lyricsLoading
        LyricsState.NoLyrics -> s.player.lyricsEmpty
        is LyricsState.Error -> s.player.lyricsError(lyricsState.message)
        else -> null
    }

    // Reserve full desktop titlebar inset immediately on Frame 0 so the top bar and
    // top-right style button never slide downward out from under the cursor during enter.
    val desktopImmersiveInset = if (LocalWindowChromeActive.current && LocalIsExpanded.current) {
        CpTitleBarHeight
    } else 0.dp
    val topChromeInset = maxOf(LocalPlayerTopInset.current, desktopImmersiveInset)
    val styleOptions = remember(s) {
        listOf(
            0 to s.wall.styleOrbit,
            1 to s.wall.styleClock,
            2 to s.wall.styleColorField,
            3 to s.wall.styleGlow,
            4 to s.wall.styleRainyWindow,
        )
    }
    val currentStyleLabel = styleOptions.firstOrNull { it.first == selectedStyleIndex }?.second ?: s.wall.styleOrbit

    val barHoverModifier = Modifier.pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                when (event.type) {
                    PointerEventType.Enter -> hoveringControls = true
                    PointerEventType.Exit -> hoveringControls = false
                    PointerEventType.Press -> activityTick++
                }
            }
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    interacting = true
                    try {
                        do {
                            val event = awaitPointerEvent(PointerEventPass.Final)
                        } while (event.changes.any { it.pressed })
                    } finally {
                        interacting = false
                    }
                }
            },
    ) {
        // Stage layer: handles tap-to-toggle, desktop mouse wake, and absorbs background drags.
        // Kept separate from controls so bar gaps/padding never fall through to hide controls,
        // and without consumeAllPointerInput() on the clickable node itself.
        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        var lastPos: Offset? = null
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            if (event.type == PointerEventType.Move) {
                                val pos = event.changes.firstOrNull()?.position
                                val prev = lastPos
                                if (pos != null && (prev == null || (pos - prev).getDistance() > 6f)) {
                                    lastPos = pos
                                    if (!controlsVisible) controlsVisible = true
                                    activityTick++
                                }
                            }
                        }
                    }
                }
                .pointerInput(style) {
                    if (style == PosterLyricStyle.RainyWindow) return@pointerInput
                    detectDragGestures { change, _ -> change.consume() }
                }
                .pointerInput(style, stylePicker) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val startPos = down.position
                        var movedFar = false
                        var up = false
                        while (!up) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id }
                            if (change == null) {
                                up = true
                            } else {
                                if ((change.position - startPos).getDistance() > viewConfiguration.touchSlop) {
                                    movedFar = true
                                }
                                if (!change.pressed) {
                                    up = true
                                }
                            }
                        }
                        if (!movedFar) {
                            if (stylePicker) {
                                stylePicker = false
                            } else {
                                controlsVisible = !controlsVisible
                            }
                            activityTick++
                        }
                    }
                },
        ) {
            if (style == PosterLyricStyle.RainyWindow) {
                RainyWindowBackdrop(
                    config = rainConfig,
                    accentColors = ambientColors,
                    playing = playing,
                    wipeTrigger = rainWipeTrigger,
                    refogTrigger = rainRefogTrigger,
                    onPointerInteract = { activityTick++ },
                    modifier = Modifier.fillMaxSize(),
                )
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(
                            Brush.radialGradient(
                                0f to Color.Black.copy(alpha = 0.20f),
                                0.56f to Color.Black.copy(alpha = 0.06f),
                                1f to Color.Transparent,
                            ),
                        ),
                )
                RainyWindowLyricStage(
                    lyrics = lyrics,
                    currentIndex = currentIndex,
                    position = smoothPosition,
                    showTranslation = rainConfig.showTranslation,
                    fallbackTitle = track?.name ?: s.player.lyricsIdle,
                    fallbackSubtitle = statusSubtitle ?: track?.artist,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 32.dp, vertical = 96.dp),
                )
            } else {
                PosterLyricScene(
                    style = style,
                    lyrics = lyrics,
                    currentIndex = currentIndex,
                    position = smoothPosition,
                    time = time,
                    fallbackTitle = track?.name ?: s.player.lyricsIdle,
                    fallbackSubtitle = statusSubtitle,
                    ambientColors = ambientColors,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }

        AnimatedVisibility(
            visible = controlsVisible,
            enter = fadeIn(tween(240)),
            exit = fadeOut(tween(240)),
            modifier = Modifier.fillMaxSize(),
        ) {
            DisposableEffect(Unit) {
                onDispose { hoveringControls = false }
            }
            Box(Modifier.fillMaxSize()) {
                // Top control bar with soft gradient scrim & desktop immersive inset
                Column(
                    Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .then(barHoverModifier)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { /* absorb bar background taps so controls stay open */ }
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    Color.Black.copy(alpha = 0.72f),
                                    Color.Black.copy(alpha = 0.34f),
                                    Color.Transparent,
                                ),
                            ),
                        )
                        .padding(top = topChromeInset)
                        .statusBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PosterIconButton(s.common.back, onBack) {
                            Icon(
                                Icons.AutoMirrored.Default.ArrowBack,
                                contentDescription = s.common.back,
                                tint = Color.White,
                                modifier = Modifier.size(24.dp),
                            )
                        }
                        val thumbCoverUrl = track?.coverUrl
                        if (!thumbCoverUrl.isNullOrBlank()) {
                            Spacer(Modifier.width(8.dp))
                            CpArtworkImage(
                                request = rememberCoverImageRequest(thumbCoverUrl, targetPx = 128),
                                contentDescription = track.name,
                                contentScale = ContentScale.Crop,
                                placeholderCorner = 8.dp,
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .border(0.6.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(8.dp)),
                            )
                        }
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 12.dp),
                        ) {
                            CpText(
                                track?.name.orEmpty(),
                                color = Color.White.copy(alpha = 0.92f),
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                emphasized = true,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val artist = track?.artist.orEmpty()
                            if (artist.isNotBlank()) {
                                CpText(
                                    artist,
                                    color = Color.White.copy(alpha = 0.62f),
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        Row(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = if (stylePicker) 0.24f else 0.14f))
                                .border(0.6.dp, Color.White.copy(alpha = 0.20f), CircleShape)
                                .clickable { stylePicker = !stylePicker }
                                .padding(start = 14.dp, end = 10.dp, top = 7.dp, bottom = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            CpText(
                                text = currentStyleLabel,
                                color = Color.White,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Icon(
                                if (stylePicker) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                                contentDescription = s.wall.posterWallLyricsStyle,
                                tint = Color.White.copy(alpha = 0.85f),
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }

                    // Inline dark style switcher for instant live preview without blocking the stage
                    AnimatedVisibility(
                        visible = stylePicker,
                        enter = fadeIn(tween(180)) + slideInVertically(tween(200)) { -it / 3 },
                        exit = fadeOut(tween(150)) + slideOutVertically(tween(150)) { -it / 3 },
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.End,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 10.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                styleOptions.forEach { (index, label) ->
                                    val selected = selectedStyleIndex == index
                                    CpText(
                                        text = label,
                                        color = if (selected) Color(0xFF101014) else Color.White.copy(alpha = 0.88f),
                                        fontSize = 12.5.sp,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(if (selected) Color.White else Color.Black.copy(alpha = 0.45f))
                                            .border(
                                                0.6.dp,
                                                if (selected) Color.White else Color.White.copy(alpha = 0.22f),
                                                CircleShape,
                                            )
                                            .clickable {
                                                selectedStyleIndex = index
                                                controlsVisible = true
                                            }
                                            .padding(horizontal = 14.dp, vertical = 7.dp),
                                    )
                                }
                            }
                            if (style == PosterLyricStyle.RainyWindow) {
                                WallRainyWindowControlsBar(
                                    config = rainConfig,
                                    isZh = s.player.songInfo == "歌曲信息",
                                    onConfigChange = { updated ->
                                        rainConfig = updated
                                        SpecialLyricPrefs.saveRainyWindowConfig(updated)
                                        activityTick++
                                    },
                                    onWipeAll = {
                                        rainWipeTrigger++
                                        activityTick++
                                    },
                                    onRefogAll = {
                                        rainRefogTrigger++
                                        activityTick++
                                    },
                                )
                            }
                        }
                    }
                }

                // Bottom control bar with soft gradient scrim & timestamps
                Row(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .then(barHoverModifier)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) { /* absorb bar background taps so controls stay open */ }
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    Color.Transparent,
                                    Color.Black.copy(alpha = 0.42f),
                                    Color.Black.copy(alpha = 0.82f),
                                ),
                            ),
                        )
                        .navigationBarsPadding()
                        .padding(horizontal = 24.dp, vertical = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    PosterPlayControls(
                        playing = playing,
                        onPrevious = onSkipPrev,
                        onToggle = onPlayPause,
                        onNext = onSkipNext,
                    )
                    Box(Modifier.weight(1f)) {
                        PosterPlayerProgress(
                            playback = playback,
                            compact = false,
                            onSeek = onSeek,
                        )
                    }
                }
            }
        }
    }
}

