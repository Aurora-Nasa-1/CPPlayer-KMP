package cp.player.app.ui.component

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.SubtitlesOff
import androidx.compose.material.icons.filled.TextDecrease
import androidx.compose.material.icons.filled.TextIncrease
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.rememberWindowState
import cp.player.app.AppModel
import cp.player.app.AppTheme
import cp.player.app.AppWindowIcon
import cp.player.app.i18n.FloatingLyricsStrings
import cp.player.app.i18n.floatingLyricsStrings
import cp.player.app.lyrics.floating.FloatingLyricsAlignment
import cp.player.app.lyrics.floating.FloatingLyricsConfig
import cp.player.app.lyrics.floating.FloatingLyricsController
import cp.player.app.lyrics.floating.FloatingLyricsRenderHelper
import cp.player.app.lyrics.floating.FloatingLyricsSecondaryMode
import cp.player.app.lyrics.floating.resolveHighlightColor
import cp.player.app.platform.TaoPrimaryDisplay
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.containsKana
import cp.player.app.ui.util.LyricOffsetManager
import cp.player.core.lyrics.RubyText
import cp.player.core.playback.LyricsState
import cp.player.core.playback.PlaybackUiState
import cp.player.core.util.defaultSettingsStorage
import dev.nucleusframework.application.DecoratedWindow
import dev.nucleusframework.window.tao.LocalTaoWindow
import dev.nucleusframework.window.windowDragArea
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map

/**
 * 桌面悬浮歌词（独立透明置顶副窗）状态与窗口位置持久化。
 *
 * 完整配置由 [FloatingLyricsController] 统一管理（跨平台共用命名空间 `cp_player_floating_lyrics`）；
 * 此处额外维护窗口位置与重置信号，并保留旧版 `isVisible` / `setEnabled` API 供托盘菜单无缝调用。
 */
object DesktopLyricsOverlay {
    var isVisible by mutableStateOf(false)
        private set

    private const val NAMESPACE = FloatingLyricsConfig.NAMESPACE
    private const val KEY_POS_X = "desktop.lyrics.pos_x"
    private const val KEY_POS_Y = "desktop.lyrics.pos_y"

    private const val DEFAULT_WINDOW_WIDTH_DP = 880f
    private const val MIN_WINDOW_WIDTH_DP = 460f
    private const val MIN_WINDOW_HEIGHT_DP = 104f
    private const val TOOLBAR_RESERVE_DP = 36f
    private const val BOTTOM_MARGIN_DP = 48f

    private val _resetPositionToken = MutableStateFlow(0L)
    internal val resetPositionToken = _resetPositionToken

    fun setEnabled(value: Boolean) {
        FloatingLyricsController.setEnabled(value)
    }

    fun syncFromConfig(config: FloatingLyricsConfig) {
        isVisible = config.enabled
    }

    fun requestResetPosition() {
        runCatching {
            val s = defaultSettingsStorage(namespace = NAMESPACE)
            s.remove(KEY_POS_X)
            s.remove(KEY_POS_Y)
        }
        _resetPositionToken.value += 1L
    }

    internal fun windowSizeFor(config: FloatingLyricsConfig): DpSize {
        val hasSecondary = config.secondaryMode != FloatingLyricsSecondaryMode.NONE
        val primaryLineHeight = config.fontSizeSp * 1.45f
        val secondaryLineHeight = if (hasSecondary) config.fontSizeSp * 0.65f * 1.45f + 6f else 0f
        val paddingVertical = 20f
        val totalHeight = (TOOLBAR_RESERVE_DP + primaryLineHeight + secondaryLineHeight + paddingVertical)
            .coerceAtLeast(MIN_WINDOW_HEIGHT_DP)
        val width = DEFAULT_WINDOW_WIDTH_DP.coerceAtLeast(MIN_WINDOW_WIDTH_DP)
        return DpSize(width.dp, totalHeight.dp)
    }

    internal fun defaultPosition(size: DpSize): WindowPosition {
        val work = runCatching { TaoPrimaryDisplay.workAreaDp() }.getOrNull()
        return if (work != null) {
            val x = ((work.width.value - size.width.value) / 2f).coerceAtLeast(0f)
            val y = (work.height.value - size.height.value - BOTTOM_MARGIN_DP).coerceAtLeast(0f)
            WindowPosition(x.dp, y.dp)
        } else {
            WindowPosition(Alignment.BottomCenter)
        }
    }

    internal fun loadPosition(size: DpSize): WindowPosition {
        val s = runCatching { defaultSettingsStorage(namespace = NAMESPACE) }.getOrNull()
        val rawX = s?.getString(KEY_POS_X)?.toFloatOrNull()
        val rawY = s?.getString(KEY_POS_Y)?.toFloatOrNull()
        if (rawX != null && rawY != null) {
            val work = runCatching { TaoPrimaryDisplay.workAreaDp() }.getOrNull()
            if (work == null) return WindowPosition(rawX.dp, rawY.dp)
            val maxX = (work.width.value - size.width.value).coerceAtLeast(0f)
            val maxY = (work.height.value - size.height.value).coerceAtLeast(0f)
            return WindowPosition(rawX.coerceIn(0f, maxX).dp, rawY.coerceIn(0f, maxY).dp)
        }
        return defaultPosition(size)
    }

    internal fun savePosition(position: WindowPosition) {
        if (position !is WindowPosition.Absolute) return
        runCatching {
            val s = defaultSettingsStorage(namespace = NAMESPACE)
            s.putString(KEY_POS_X, position.x.value.toString())
            s.putString(KEY_POS_Y, position.y.value.toString())
        }
    }
}

/**
 * 挂在主窗口组合里的宿主：启动时恢复配置，开启时弹出独立透明悬浮歌词副窗。
 *
 * 副窗是 Nucleus 的 hosted window（在主窗口组合内再次调用 [DecoratedWindow]），
 * 主窗口隐藏到托盘后副窗仍可留在桌面。
 */
@Composable
fun DesktopLyricsOverlayHost() {
    LaunchedEffect(Unit) {
        FloatingLyricsController.ensureLoaded()
    }
    val config by FloatingLyricsController.configFlow.collectAsState()
    if (!config.enabled) return

    val playbackState by AppModel.playback.state.collectAsState()
    val shouldShow = !config.hideWhenPaused || playbackState.isPlaying
    if (shouldShow) {
        DesktopLyricsWindow(
            config = config,
            onClose = { FloatingLyricsController.setEnabled(false) },
        )
    }
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun DesktopLyricsWindow(
    config: FloatingLyricsConfig,
    onClose: () -> Unit,
) {
    val targetSize = remember(config.fontSizeSp, config.secondaryMode) {
        DesktopLyricsOverlay.windowSizeFor(config)
    }
    val initialPos = remember { DesktopLyricsOverlay.loadPosition(targetSize) }
    val windowState = rememberWindowState(
        size = targetSize,
        position = initialPos,
    )
    val resetToken by DesktopLyricsOverlay.resetPositionToken.collectAsState()

    DecoratedWindow(
        onCloseRequest = onClose,
        state = windowState,
        title = "CPPlayer Lyrics",
        icon = AppWindowIcon.painter,
        alwaysOnTop = config.alwaysOnTop,
        focusable = false,
        resizable = false,
        undecorated = true,
        transparent = true,
        clickThrough = config.locked,
        hiddenFromDock = true,
        visibleOnAllWorkspaces = true,
        onKeyEvent = { false },
        minimumSize = DpSize(360.dp, 96.dp),
    ) {
        val taoWindow = LocalTaoWindow.current
        // 动态同步锁定（鼠标穿透）与置顶状态，无需销毁重建窗口。
        LaunchedEffect(taoWindow, config.locked, config.alwaysOnTop) {
            taoWindow?.let { win ->
                runCatching { win.setIgnoreCursorEvents(config.locked) }
                runCatching { win.setAlwaysOnTop(config.alwaysOnTop) }
                runCatching { win.setFocusable(false) }
            }
        }
        // 字号或副行模式变化时平滑调整窗口高度。
        LaunchedEffect(targetSize) {
            windowState.size = targetSize
        }
        // 重置位置请求。
        LaunchedEffect(resetToken) {
            if (resetToken > 0L) {
                windowState.position = DesktopLyricsOverlay.defaultPosition(targetSize)
            }
        }
        // 拖拽位置防抖持久化。
        LaunchedEffect(Unit) {
            snapshotFlow { windowState.position }
                .drop(1)
                .distinctUntilChanged()
                .collectLatest { pos ->
                    delay(350L)
                    DesktopLyricsOverlay.savePosition(pos)
                }
        }

        AppTheme {
            DesktopLyricsBar(
                config = config,
                onClose = onClose,
            )
        }
    }
}

@Composable
private fun DesktopLyricsBar(
    config: FloatingLyricsConfig,
    onClose: () -> Unit,
) {
    val taoWindow = checkNotNull(LocalTaoWindow.current) {
        "Desktop lyrics overlay requires a Tao window"
    }
    val s = floatingLyricsStrings()
    val stateFlow = remember { AppModel.playback.state }
    val initialState = remember { stateFlow.value }
    val playback by remember(stateFlow) {
        stateFlow.map { it.copy(positionMs = 0L, activeLyricIndex = -1) }.distinctUntilChanged()
    }.collectAsState(initial = initialState.copy(positionMs = 0L, activeLyricIndex = -1))
    val positionFlow = remember(stateFlow) {
        stateFlow.map { it.positionMs }.distinctUntilChanged()
    }

    val interactionSource = remember { MutableInteractionSource() }
    val isHovered by interactionSource.collectIsHoveredAsState()
    val showToolbar = !config.locked && isHovered

    val pillShape = RoundedCornerShape(18.dp)
    val bgAlpha = if (showToolbar) {
        config.backgroundOpacity.coerceAtLeast(0.52f)
    } else {
        config.backgroundOpacity
    }
    val borderAlpha = when {
        config.locked -> 0f
        showToolbar -> 0.28f
        config.backgroundOpacity > 0.05f -> 0.14f
        else -> 0f
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(4.dp)
            .hoverable(interactionSource),
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            shape = pillShape,
            color = if (bgAlpha <= 0.01f) Color.Transparent else Color(0xFF101216).copy(alpha = bgAlpha),
            border = if (borderAlpha > 0f) BorderStroke(1.dp, Color.White.copy(alpha = borderAlpha)) else null,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (!config.locked) Modifier.windowDragArea(taoWindow) else Modifier)
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.Center,
            ) {
                // 悬停时显示极简控制条（锁定状态下整窗穿透不触发悬停）。
                AnimatedVisibility(
                    visible = showToolbar,
                    enter = fadeIn(CpMotion.effectsFast()),
                    exit = fadeOut(CpMotion.effectsFast()),
                ) {
                    DesktopLyricsToolbar(
                        config = config,
                        isPlaying = playback.isPlaying,
                        s = s,
                        onPrevious = { runCatching { AppModel.playback.skipPrevious() } },
                        onPlayPause = { runCatching { AppModel.playback.togglePlayPause() } },
                        onNext = { runCatching { AppModel.playback.skipNext() } },
                        onToggleSecondary = {
                            FloatingLyricsController.update { cur ->
                                cur.copy(
                                    secondaryMode = if (cur.secondaryMode == FloatingLyricsSecondaryMode.NONE) {
                                        FloatingLyricsSecondaryMode.TRANSLATION
                                    } else {
                                        FloatingLyricsSecondaryMode.NONE
                                    },
                                )
                            }
                        },
                        onDecreaseFont = {
                            FloatingLyricsController.update { cur ->
                                cur.copy(fontSizeSp = (cur.fontSizeSp - 2f))
                            }
                        },
                        onIncreaseFont = {
                            FloatingLyricsController.update { cur ->
                                cur.copy(fontSizeSp = (cur.fontSizeSp + 2f))
                            }
                        },
                        onLock = { FloatingLyricsController.setLocked(true) },
                        onClose = onClose,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(28.dp),
                    )
                }

                // 实时逐字扫光歌词正文（复用 SmoothPositionSource 帧级外推）。
                DesktopFloatingKaraokeContent(
                    state = playback,
                    positionFlow = positionFlow,
                    initialPositionMs = initialState.positionMs,
                    config = config,
                    placeholder = s.noLyricsPlaceholder,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun DesktopLyricsToolbar(
    config: FloatingLyricsConfig,
    isPlaying: Boolean,
    s: FloatingLyricsStrings,
    onPrevious: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onToggleSecondary: () -> Unit,
    onDecreaseFont: () -> Unit,
    onIncreaseFont: () -> Unit,
    onLock: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.10f))
                .padding(horizontal = 6.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ToolbarIconButton(Icons.Filled.SkipPrevious, s.actionPrevious, onPrevious)
            ToolbarIconButton(
                if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                s.actionPlayPause,
                onPlayPause,
            )
            ToolbarIconButton(Icons.Filled.SkipNext, s.actionNext, onNext)
            ToolbarIconButton(
                if (config.secondaryMode == FloatingLyricsSecondaryMode.NONE) {
                    Icons.Filled.SubtitlesOff
                } else {
                    Icons.Filled.Subtitles
                },
                s.secondaryModeTitle,
                onToggleSecondary,
            )
            ToolbarIconButton(Icons.Filled.TextDecrease, s.fontSizeTitle, onDecreaseFont)
            ToolbarIconButton(Icons.Filled.TextIncrease, s.fontSizeTitle, onIncreaseFont)
            ToolbarIconButton(
                if (config.locked) Icons.Filled.Lock else Icons.Filled.LockOpen,
                s.actionLock,
                onLock,
            )
            ToolbarIconButton(Icons.Filled.Close, s.actionClose, onClose)
        }
    }
}

@Composable
private fun ToolbarIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
) {
    Icon(
        imageVector = icon,
        contentDescription = contentDescription,
        tint = Color.White.copy(alpha = 0.88f),
        modifier = Modifier
            .size(24.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick)
            .padding(4.dp),
    )
}

@Composable
private fun DesktopFloatingKaraokeContent(
    state: PlaybackUiState,
    positionFlow: kotlinx.coroutines.flow.Flow<Long>,
    initialPositionMs: Long,
    config: FloatingLyricsConfig,
    placeholder: String,
    modifier: Modifier = Modifier,
) {
    val trackId = state.currentTrack?.id
    val offset = remember(trackId) { trackId?.let(LyricOffsetManager::getOffset) ?: 0L }
    val lines = (state.lyrics as? LyricsState.Success)?.lines.orEmpty()
    val hasWordTimings = remember(lines) { lines.any { !it.isBackground && it.words.isNotEmpty() } }
    val isJapaneseLyrics = remember(lines) { lines.any { it.text.containsKana() } }

    val enginePosMs by positionFlow.collectAsState(initial = initialPositionMs)
    val positionSource = remember(trackId) { SmoothPositionSource() }
    val livePosMs = remember(trackId) { mutableLongStateOf(enginePosMs + offset) }

    LaunchedEffect(positionSource, enginePosMs, state.isPlaying, offset) {
        positionSource.update(enginePosMs + offset, state.isPlaying)
        livePosMs.longValue = positionSource.currentMs()
    }
    LaunchedEffect(positionSource, state.isPlaying, hasWordTimings, config.karaokeEnabled) {
        if (!state.isPlaying || !hasWordTimings || !config.karaokeEnabled) return@LaunchedEffect
        while (true) {
            withFrameNanos { livePosMs.longValue = positionSource.currentMs() }
        }
    }

    val position = livePosMs.longValue
    val activeIndex = FloatingLyricsRenderHelper.activeIndexAt(lines, position)
    val activeLine = lines.getOrNull(activeIndex)
    val secondaryText = remember(lines, activeIndex, activeLine, config.secondaryMode) {
        FloatingLyricsRenderHelper.resolveSecondaryText(lines, activeIndex, activeLine, config.secondaryMode)
    }

    val highlightColor = config.colorPreset
        .resolveHighlightColor(MaterialTheme.colorScheme.primary)
        .copy(alpha = config.textOpacity)
    val dimColor = Color.White.copy(alpha = 0.56f * config.textOpacity)
    val secondaryColor = Color.White.copy(alpha = 0.80f * config.textOpacity)
    val textShadow = if (config.showShadow) {
        Shadow(
            color = Color.Black.copy(alpha = 0.85f),
            offset = Offset(0f, 2f),
            blurRadius = 6f,
        )
    } else {
        null
    }

    val horizontalAlign = when (config.alignment) {
        FloatingLyricsAlignment.START -> Alignment.Start
        FloatingLyricsAlignment.CENTER -> Alignment.CenterHorizontally
        FloatingLyricsAlignment.END -> Alignment.End
    }
    val textAlign = when (config.alignment) {
        FloatingLyricsAlignment.START -> TextAlign.Start
        FloatingLyricsAlignment.CENTER -> TextAlign.Center
        FloatingLyricsAlignment.END -> TextAlign.End
    }

    val primaryFontSize = config.fontSizeSp.sp
    val secondaryFontSize = (config.fontSizeSp * 0.62f).coerceAtLeast(11f).sp

    val fallbackTrackLabel = state.currentTrack?.let { track ->
        listOfNotNull(
            track.name.takeIf { it.isNotBlank() },
            track.artist.takeIf { it.isNotBlank() },
        ).joinToString(" — ")
    }.takeUnless { it.isNullOrBlank() } ?: placeholder

    val enterFade = CpMotion.effects<Float>()
    val exitFade = CpMotion.effectsFast<Float>()
    val enterSlide = CpMotion.spatial<IntOffset>()
    val exitSlide = CpMotion.spatialFast<IntOffset>()

    Column(
        modifier = modifier,
        horizontalAlignment = horizontalAlign,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        AnimatedContent(
            targetState = activeLine,
            transitionSpec = {
                (fadeIn(enterFade) + slideInVertically(enterSlide) { h -> h / 3 }) togetherWith
                    (fadeOut(exitFade) + slideOutVertically(exitSlide) { h -> -h / 4 })
            },
            label = "desktopFloatingLyricLine",
        ) { line ->
            val rawText = line?.let { RubyText.strip(it.text).trim() }?.takeIf { it.isNotEmpty() }
                ?: fallbackTrackLabel
            val annotated = if (line != null && line.words.isNotEmpty() && config.karaokeEnabled) {
                FloatingLyricsRenderHelper.buildKaraokeAnnotatedString(
                    text = rawText,
                    words = line.words,
                    positionMs = position,
                    dim = dimColor,
                    bright = highlightColor,
                    karaokeEnabled = true,
                )
            } else {
                null
            }
            val style = MaterialTheme.typography.titleLarge.copy(
                fontSize = primaryFontSize,
                lineHeight = primaryFontSize * 1.28f,
                fontWeight = FontWeight.Bold,
                textAlign = textAlign,
                shadow = textShadow,
            )
            if (annotated != null) {
                CpText(
                    text = annotated,
                    style = style,
                    color = highlightColor,
                    maxLines = 1,
                    reveal = CpTextReveal.Marquee,
                    isJapanese = isJapaneseLyrics || rawText.containsKana(),
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                CpText(
                    text = rawText,
                    style = style,
                    color = if (line != null) highlightColor else Color.White.copy(alpha = 0.72f * config.textOpacity),
                    maxLines = 1,
                    reveal = CpTextReveal.Marquee,
                    isJapanese = isJapaneseLyrics || rawText.containsKana(),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        if (config.secondaryMode != FloatingLyricsSecondaryMode.NONE && secondaryText.isNotEmpty()) {
            CpText(
                text = secondaryText,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontSize = secondaryFontSize,
                    lineHeight = secondaryFontSize * 1.28f,
                    fontWeight = FontWeight.Medium,
                    textAlign = textAlign,
                    shadow = textShadow,
                ),
                color = secondaryColor,
                maxLines = 1,
                reveal = CpTextReveal.Marquee,
                isJapanese = config.secondaryMode != FloatingLyricsSecondaryMode.TRANSLATION &&
                    (isJapaneseLyrics || secondaryText.containsKana()),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
