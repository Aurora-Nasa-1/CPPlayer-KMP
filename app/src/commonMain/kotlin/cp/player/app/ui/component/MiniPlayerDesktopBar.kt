package cp.player.app.ui.component

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.automirrored.rounded.VolumeDown
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import cp.player.app.i18n.cpStrings
import cp.player.app.ui.anim.CoverFlight
import cp.player.app.ui.anim.coverFlightTarget
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.LocalIsDarkTheme
import cp.player.app.ui.theme.cpNestedSurface
import cp.player.app.ui.theme.cpSheetSurface
import cp.player.app.ui.theme.rememberCpCornerShape
import cp.player.app.ui.util.rememberCoverImageRequest
import cp.player.core.music.TrackSummary
import cp.player.core.playback.LyricsState
import cp.player.core.playback.PlaybackUiState
import cp.player.core.playback.RepeatMode
import kotlin.math.roundToInt

// =====================================================================
// 桌面底栏：左 / 中 / 右 三区
// =====================================================================

private val MINI_INFO_MAX_WIDTH = 460.dp
private val MiniBarButtonSize = 40.dp

/**
 * 迷你控制栏的 M3E 分组圆角位置。
 *
 * - [Standalone]：独立按钮（静止全圆胶囊，激活翻转圆角方，按压进一步收紧）。
 * - [Leading]：分组左端（外侧全圆，内侧小圆角 `6dp`）。
 * - [Middle]：分组中间（两侧均为小圆角 `6dp`）。
 * - [Trailing]：分组右端（内侧小圆角 `6dp`，外侧全圆）。
 * - [InnerLeading]：主播放键左侧邻位（外侧小圆角 `6dp`，贴近播放键一侧微圆 `8dp`）。
 * - [InnerTrailing]：主播放键右侧邻位（贴近播放键一侧微圆 `8dp`，外侧小圆角 `6dp`）。
 */
enum class MiniBarGroupPosition {
    Standalone,
    Leading,
    Middle,
    Trailing,
    InnerLeading,
    InnerTrailing,
}

/** 分组按钮静止态的微弱 tonal 底色，让内侧小圆角在未选中/未按压时也清晰可读。 */
@Composable
internal fun miniBarTonalContainerColor(
    ink: Color = MaterialTheme.colorScheme.onSurface,
): Color {
    val isDark = LocalIsDarkTheme.current
    return ink.copy(alpha = if (isDark) 0.11f else 0.065f)
}

/** 计算 M3E 分组按钮的弹簧形变圆角（按压 / 选中时内角弹性舒张，独立按钮则在圆与方之间翻转）。 */
@Composable
internal fun rememberMiniBarButtonShape(
    position: MiniBarGroupPosition,
    size: Dp,
    active: Boolean,
    pressed: Boolean,
): Shape {
    val outer = size / 2
    val innerRest = (size * 0.15f).coerceIn(5.dp, 7.dp)
    val innerHug = (size * 0.20f).coerceIn(7.dp, 9.dp)
    val innerExpanded = (size * 0.35f).coerceIn(11.dp, 14.dp)
    val standaloneActive = (size * 0.30f).coerceIn(10.dp, 14.dp)
    val standalonePressed = (size * 0.24f).coerceIn(8.dp, 12.dp)
    val expandedInner = pressed || active
    val targetStart = when (position) {
        MiniBarGroupPosition.Standalone -> when {
            pressed -> standalonePressed
            active -> standaloneActive
            else -> outer
        }
        MiniBarGroupPosition.Leading -> outer
        MiniBarGroupPosition.Middle,
        MiniBarGroupPosition.Trailing,
        MiniBarGroupPosition.InnerLeading -> if (expandedInner) innerExpanded else innerRest
        MiniBarGroupPosition.InnerTrailing -> if (expandedInner) innerExpanded else innerHug
    }
    val targetEnd = when (position) {
        MiniBarGroupPosition.Standalone -> when {
            pressed -> standalonePressed
            active -> standaloneActive
            else -> outer
        }
        MiniBarGroupPosition.Trailing -> outer
        MiniBarGroupPosition.Leading,
        MiniBarGroupPosition.Middle,
        MiniBarGroupPosition.InnerTrailing -> if (expandedInner) innerExpanded else innerRest
        MiniBarGroupPosition.InnerLeading -> if (expandedInner) innerExpanded else innerHug
    }
    val spec = CpMotion.spatialFast<Dp>()
    val startCorner by animateDpAsState(targetValue = targetStart, animationSpec = spec, label = "miniBarStartCorner")
    val endCorner by animateDpAsState(targetValue = targetEnd, animationSpec = spec, label = "miniBarEndCorner")
    return rememberCpCornerShape(
        topStart = startCorner.coerceAtLeast(0.dp),
        topEnd = endCorner.coerceAtLeast(0.dp),
        bottomEnd = endCorner.coerceAtLeast(0.dp),
        bottomStart = startCorner.coerceAtLeast(0.dp),
    )
}

/** 用去除侧栏、外边距之后的内部宽度判断。窄窗分两行，宽窗把播放键对准中央。 */
internal enum class MiniBarLayout { Stacked, Inline, Centered }

internal fun desktopMiniBarLayout(width: Dp, fontScale: Float): MiniBarLayout = when {
    width < if (fontScale >= 1.4f) 672.dp else 616.dp -> MiniBarLayout.Stacked
    width < if (fontScale >= 1.4f) 864.dp else 760.dp -> MiniBarLayout.Inline
    else -> MiniBarLayout.Centered
}

@Composable
internal fun MiniPlayerDesktopBar(
    state: PlaybackUiState,
    isFavorite: Boolean,
    qualityLevel: String,
    cover: @Composable () -> Unit,
    info: @Composable () -> Unit,
    onTogglePlay: () -> Unit,
    onSkipPrev: () -> Unit,
    onSkipNext: () -> Unit,
    onShuffle: () -> Unit,
    onRepeat: () -> Unit,
    onLike: () -> Unit,
    onQueue: () -> Unit,
    onMore: () -> Unit,
    onVolumeChange: (Float) -> Unit,
    onQualityChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    isDocked: Boolean = false,
) {
    val s = cpStrings()
    BoxWithConstraints(
        modifier = modifier.fillMaxWidth().padding(
            start = if (isDocked) 16.dp else 12.dp,
            end = if (isDocked) 16.dp else 12.dp,
            top = if (isDocked) 8.dp else 4.dp,
            bottom = if (isDocked) 2.dp else 4.dp,
        ),
    ) {
        val scale = LocalDensity.current.fontScale
        val layout = desktopMiniBarLayout(maxWidth, scale)
        val stacked = layout == MiniBarLayout.Stacked
        val labelSpace = if (stacked) 420.dp else 720.dp
        val showQualityLabel = maxWidth >= labelSpace && scale < 1.4f
        val lead: @Composable RowScope.() -> Unit = {
            BoxWithConstraints(Modifier.weight(1f)) {
                val maxTextWidth = (maxWidth - 48.dp - 12.dp - 16.dp - MiniBarButtonSize)
                    .coerceAtLeast(0.dp)
                    .coerceAtMost(MINI_INFO_MAX_WIDTH)
                val track = state.currentTrack
                val stableWidth = if (track != null) {
                    rememberStableTrackInfoWidth(
                        track = track,
                        lyrics = state.lyrics,
                        maxLimit = maxTextWidth,
                        titleStyle = MaterialTheme.typography.titleSmall,
                        lyricStyle = MaterialTheme.typography.bodySmall,
                    )
                } else maxTextWidth
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    cover()
                    Box(
                        modifier = Modifier
                            .padding(start = 12.dp)
                            .widthIn(max = stableWidth),
                    ) {
                        info()
                    }
                    Spacer(Modifier.weight(1f))
                    MiniBarIconButton(
                        icon = if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        contentDescription = if (isFavorite) s.player.unlike else s.player.like,
                        onClick = onLike,
                        active = isFavorite,
                        useTonalContainer = true,
                        activeContainerColor = MaterialTheme.colorScheme.tertiaryContainer,
                        activeContentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                    )
                }
            }
        }
        val transport: @Composable () -> Unit = {
            // 窄窗（320dp）两翼与主播放键间距压紧为 2dp 以保持零重叠；宽窗留 5dp 呼吸缝，两侧对称保证播放键居中。
            val playGap = if (stacked) 2.dp else 5.dp
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(playGap),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    MiniBarIconButton(
                        icon = Icons.Rounded.Shuffle,
                        contentDescription = s.player.shuffle,
                        onClick = onShuffle,
                        active = state.shuffleEnabled,
                        position = MiniBarGroupPosition.Leading,
                        useTonalContainer = true,
                    )
                    MiniBarIconButton(
                        icon = Icons.Rounded.SkipPrevious,
                        contentDescription = s.player.previousTrack,
                        onClick = onSkipPrev,
                        iconSize = 24.dp,
                        tint = MaterialTheme.colorScheme.onSurface,
                        position = MiniBarGroupPosition.InnerLeading,
                        useTonalContainer = true,
                    )
                }
                CpPlayPauseButton(
                    isPlaying = state.isPlaying,
                    onClick = onTogglePlay,
                    size = 48.dp,
                    isLoading = state.isBuffering,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    MiniBarIconButton(
                        icon = Icons.Rounded.SkipNext,
                        contentDescription = s.player.nextTrack,
                        onClick = onSkipNext,
                        iconSize = 24.dp,
                        tint = MaterialTheme.colorScheme.onSurface,
                        position = MiniBarGroupPosition.InnerTrailing,
                        useTonalContainer = true,
                    )
                    MiniBarIconButton(
                        icon = if (state.repeatMode == RepeatMode.ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                        contentDescription = s.player.repeat,
                        onClick = onRepeat,
                        active = state.repeatMode != RepeatMode.OFF,
                        position = MiniBarGroupPosition.Trailing,
                        useTonalContainer = true,
                    )
                }
            }
        }
        val quality: @Composable () -> Unit = {
            QualityMenuChip(
                level = qualityLevel,
                onSelect = onQualityChange,
                compact = !showQualityLabel,
                position = if (stacked) MiniBarGroupPosition.Standalone else MiniBarGroupPosition.Middle,
                useTonalContainer = true,
                modifier = Modifier.widthIn(max = 112.dp),
            )
        }
        val volume: @Composable () -> Unit = {
            MiniVolumeControl(
                volume = state.volume,
                onVolumeChange = onVolumeChange,
                onVolumeWheel = { deltaY ->
                    onVolumeChange(miniPlayerWheelVolume(state.volume, deltaY))
                },
                position = if (stacked) MiniBarGroupPosition.Standalone else MiniBarGroupPosition.Middle,
                useTonalContainer = true,
            )
        }
        val tools: @Composable () -> Unit = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                MiniBarIconButton(
                    icon = Icons.AutoMirrored.Rounded.QueueMusic,
                    contentDescription = s.player.queue,
                    onClick = onQueue,
                    position = MiniBarGroupPosition.Leading,
                    useTonalContainer = true,
                )
                if (!stacked) {
                    volume()
                    quality()
                }
                MiniBarIconButton(
                    icon = Icons.Rounded.MoreVert,
                    contentDescription = s.player.more,
                    onClick = onMore,
                    position = MiniBarGroupPosition.Trailing,
                    useTonalContainer = true,
                )
            }
        }
        if (stacked) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    lead()
                    tools()
                }
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    quality()
                    transport()
                    volume()
                }
            }
        } else {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                lead()
                Spacer(Modifier.width(14.dp))
                transport()
                Spacer(Modifier.width(14.dp))
                if (layout == MiniBarLayout.Centered) {
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) { tools() }
                } else {
                    tools()
                }
            }
        }
    }
}

/**
 * 迷你控制栏图标按钮：支持 M3E 分组圆角（外全圆、内小圆角）、按压锁存形变与图标切换微缩放。
 *
 * 默认无常驻底色以兼容 `VerticalFloatingToolbar` 等已有容器场景；传入 [useTonalContainer] = true
 * 后渲染微弱 tonal 容器，让分组内侧小圆角在静止态即清晰可辨。
 */
@Composable
internal fun MiniBarIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = MiniBarButtonSize,
    iconSize: Dp = 20.dp,
    active: Boolean = false,
    tint: Color? = null,
    position: MiniBarGroupPosition = MiniBarGroupPosition.Standalone,
    useTonalContainer: Boolean = false,
    tonalContainerColor: Color? = null,
    activeContainerColor: Color = MaterialTheme.colorScheme.secondaryContainer,
    activeContentColor: Color = MaterialTheme.colorScheme.onSecondaryContainer,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val latched = rememberPressLatch(pressed, holdMillis = 100L)
    val idleContainer = when {
        !useTonalContainer -> Color.Transparent
        tonalContainerColor != null -> tonalContainerColor
        else -> miniBarTonalContainerColor()
    }
    val containerColor by animateColorAsState(
        targetValue = if (active) activeContainerColor else idleContainer,
        animationSpec = CpMotion.effectsFast(),
        label = "miniBarBtnBg",
    )
    val iconTint by animateColorAsState(
        targetValue = when {
            active -> activeContentColor
            tint != null -> tint
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = CpMotion.effectsFast(),
        label = "miniBarBtnTint",
    )
    val shape = rememberMiniBarButtonShape(
        position = position,
        size = size,
        active = active,
        pressed = latched,
    )
    Surface(
        onClick = onClick,
        interactionSource = interaction,
        modifier = modifier
            .size(size)
            .semantics { if (active) selected = true }
            .cpPressScale(interaction, pressedScale = 0.92f),
        shape = shape,
        color = containerColor,
        contentColor = iconTint,
    ) {
        Box(contentAlignment = Alignment.Center) {
            val iconFade = CpMotion.effectsFast<Float>()
            val iconScale = CpMotion.spatialFast<Float>()
            AnimatedContent(
                targetState = icon,
                transitionSpec = {
                    (fadeIn(iconFade) + scaleIn(iconScale, initialScale = 0.78f)) togetherWith
                        (fadeOut(iconFade) + scaleOut(iconScale, targetScale = 0.78f))
                },
                label = "miniBarBtnIcon",
            ) { currentIcon ->
                Icon(currentIcon, contentDescription, Modifier.size(iconSize))
            }
        }
    }
}

/**
 * 底栏的音量：**点一下才浮出滑杆**。
 *
 * 为什么不再常驻一条滑轨：底栏的横向空间是要留给歌名的 —— 一条 84dp 的滑轨
 * 等于永久借走两个字的位置，而音量是**偶尔才动一次**的参数。收进弹层后，
 * 静默状态下这颗按钮和其它小按钮一样只占 32dp。
 *
 * 图标本身就表达当前音量（静音 / 中低 / 偏高），**不再承担静音动作** ——
 * 那颗键的位置现在是「打开滑杆」，静音挪进弹层里，两个动作就不会抢同一个手势。
 *
 * 读的是 [PlaybackUiState.volume]（用户设定值，不是淡入淡出期间的瞬时音量）——
 * 与桌面播放页那条音量条同一个事实源，两处互相看得见。
 */
@Composable
private fun MiniVolumeControl(
    volume: Float,
    onVolumeChange: (Float) -> Unit,
    onVolumeWheel: (Float) -> Unit,
    modifier: Modifier = Modifier,
    position: MiniBarGroupPosition = MiniBarGroupPosition.Standalone,
    useTonalContainer: Boolean = false,
) {
    val s = cpStrings()
    var expanded by remember { mutableStateOf(false) }
    val muted = volume <= 0.001f
    val icon = when {
        muted -> Icons.AutoMirrored.Rounded.VolumeOff
        volume < 0.5f -> Icons.AutoMirrored.Rounded.VolumeDown
        else -> Icons.AutoMirrored.Rounded.VolumeUp
    }
    Box(modifier.miniPlayerMouseWheel(handleConsumed = true, onScroll = onVolumeWheel)) {
        MiniBarIconButton(
            icon = icon,
            contentDescription = s.player.volume,
            onClick = { expanded = true },
            active = expanded || muted,
            position = position,
            useTonalContainer = useTonalContainer,
        )
        if (expanded) {
            // 锚点只有按钮那么大（[MiniBarButtonSize]）。用 `BottomEnd` 让弹层的
            // **右下角**贴住按钮的右下角，再整体上移「按钮高 + 8dp」⇒ 弹层稳定落在
            // 底栏**上方**、右边缘与音量键对齐。关键在于这个偏移只跟**按钮**高度有关，
            // 与弹层自身宽高无关 —— 后者随字号 / 语言变，拿它算偏移就会错位。
            val lift = with(LocalDensity.current) { (MiniBarButtonSize + 8.dp).roundToPx() }
            Popup(
                alignment = Alignment.BottomEnd,
                offset = IntOffset(0, -lift),
                onDismissRequest = { expanded = false },
                // clippingEnabled = false：桌面端 Popup 是独立窗口，关掉钳制后才能
                // 伸出底栏 / 主窗口边界而不被裁掉（与 [CpContextMenu] 同一处理）。
                properties = PopupProperties(focusable = true, clippingEnabled = false),
            ) {
                MiniVolumePopupCard(volume = volume, onVolumeChange = onVolumeChange)
            }
        }
    }
}

/** 底栏弹层与全屏播放器共用音量条，保留各自的图标和滚轮交互。 */
@Composable
internal fun PlayerVolumeSlider(
    volume: Float,
    onVolumeChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    Slider(
        value = volume,
        onValueChange = onVolumeChange,
        valueRange = 0f..1f,
        modifier = modifier,
        colors = SliderDefaults.colors(
            thumbColor = MaterialTheme.colorScheme.primary,
            activeTrackColor = MaterialTheme.colorScheme.primary,
            inactiveTrackColor = cpNestedSurface(),
        ),
    )
}

/** 拉向静音时不再用最后几个极低值覆盖之前的可听音量。 */
@Composable
internal fun rememberUnmuteVolume(volume: Float): Float {
    var previous by remember { mutableFloatStateOf(if (volume > 0.05f) volume else 1f) }
    if (volume > 0.05f) SideEffect { previous = volume }
    return previous
}

/**
 * 音量弹层的**本体**。
 *
 * 独立成函数是为了能离屏核对：桌面端 `Popup` 是另一个窗口，`ImageComposeScene`
 * 里抓不到它 —— 版式出图直接渲染这张卡片，量的就是用户看到的那块。
 */
@Composable
internal fun MiniVolumePopupCard(
    volume: Float,
    onVolumeChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val s = cpStrings()
    val lastNonZero = rememberUnmuteVolume(volume)
    val muted = volume <= 0.001f
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.largeIncreased,
        color = cpSheetSurface(),
        tonalElevation = 0.dp,
        shadowElevation = 8.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
    ) {
        Row(
            modifier = Modifier.padding(start = 6.dp, end = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MiniBarIconButton(
                icon = if (muted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                contentDescription = if (muted) s.player.unmute else s.player.mute,
                onClick = { onVolumeChange(if (muted) lastNonZero else 0f) },
                active = muted,
            )
            PlayerVolumeSlider(volume, onVolumeChange, Modifier.width(148.dp))
            CpText(
                // 数字用 ASCII 百分号：跟着数值走，不需要翻译。
                text = "${(volume * 100).roundToInt()}%",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.End,
                modifier = Modifier.widthIn(min = 34.dp),
            )
        }
    }
}

// =====================================================================
// 两套排布共用的小块
// =====================================================================

/** 底栏封面：有图就画图，没图走全应用统一的 Expressive 占位（见 [CpCoverPlaceholder]）。 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun SharedTransitionScope.MiniCover(
    track: TrackSummary,
    hideCover: Boolean,
    coverCorner: Dp,
    coverShape: Shape,
    isPlaying: Boolean,
    animatedVisibilityScope: AnimatedVisibilityScope,
    size: Dp,
    contentScale: ContentScale,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier
            .size(size)
            .coverFlightTarget(CoverFlight.TARGET_MINI, coverCorner)
            .graphicsLayer { alpha = if (hideCover) 0f else 1f },
    ) {
        CpArtworkImage(
            request = rememberCoverImageRequest(track.coverUrl, targetPx = 128),
            contentDescription = null,
            contentScale = contentScale,
            placeholderCorner = coverCorner,
            modifier = Modifier.fillMaxSize()
                .sharedBounds(
                    sharedContentState = rememberSharedContentState(key = "cover-${track.id}"),
                    animatedVisibilityScope = animatedVisibilityScope,
                    boundsTransform = CpMotion.PlayerSharedBoundsTransform,
                    zIndexInOverlay = 1f,
                    clipInOverlayDuringTransition = OverlayClip(coverShape),
                )
                .clip(coverShape),
        )
        // 「正在响」标记：与列表项里那颗均衡器**完全同款**。
        // 有它在，用户余光扫到底栏就知道还在放，不必去读播放/暂停按钮的图标。
        //
        // **常驻**（不再 `if (isPlaying)`）：播放中是跳动的三根棒，暂停时
        // 塌成三个点 —— 「当前这首」与「它在放还是停着」两件事都一眼可读。
        // 暂停态是静态绘制，不挂无限动画，所以常驻不等于常驻开销。
        CpPlayingEqualizer(
            modifier = Modifier.align(Alignment.BottomStart).padding(3.dp),
            isPlaying = isPlaying,
        )
    }
}

/**
 * 底栏的曲目信息（标题 + 副标题）。
 *
 * 标题一行是**焦点位**：溢出即跑马灯（[CpText.emphasized]），暂停时停住 ——
 * 画面跟着声音一起停。`basicMarquee` 只把无限宽约束发给子节点、自己上报的仍是父级
 * 给的受限尺寸，所以挂在它外面的 `sharedBounds` 量到的 bounds 不受影响
 * （守卫测试见 `CpTextMarqueeTest`）。
 *
 * @param lyricText 当前歌词行；非空时作为副标题并（在手机排布下）用主色。
 * @param secondLineEmphasized 副标题是否也允许跑马灯。桌面上为 false ⇒ 降级为悬停浮出。
 * @param lyricHighlight 副标题是歌词时是否用主色；桌面底栏与手机底栏的既有观感不同，
 *   这里显式区分而不是让两处各写一遍。
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun SharedTransitionScope.MiniTrackInfo(
    track: TrackSummary,
    isPlaying: Boolean,
    lyricText: String,
    titleStyle: TextStyle,
    secondLineStyle: TextStyle,
    animatedVisibilityScope: AnimatedVisibilityScope,
    secondLineEmphasized: Boolean,
    lyricHighlight: Boolean = true,
    titleColor: Color = MaterialTheme.colorScheme.onSurface,
    subtitleColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    modifier: Modifier = Modifier,
) {
    val isTransitionRunning = animatedVisibilityScope.transition.isRunning
    val isShowingArtist = lyricText.isBlank()
    Column(modifier, verticalArrangement = Arrangement.Center) {
        CpText(
            text = track.name,
            style = titleStyle,
            maxLines = 1,
            color = titleColor,
            emphasized = true,
            // 暂停或转场期间停住不滚：避免 sharedBounds 过渡期间字形横向滑出裁切。
            marqueeEnabled = isPlaying && !isTransitionRunning,
            modifier = Modifier.sharedBounds(
                sharedContentState = rememberSharedContentState(key = "title-${track.id}"),
                animatedVisibilityScope = animatedVisibilityScope,
                boundsTransform = CpMotion.PlayerSharedBoundsTransform,
                resizeMode = SharedTransitionScope.ResizeMode.scaleToBounds(ContentScale.Fit, Alignment.CenterStart),
                zIndexInOverlay = 1f,
            )
        )
        CpText(
            text = lyricText.ifBlank { track.artist },
            style = secondLineStyle,
            maxLines = 1,
            color = if (lyricHighlight && !isShowingArtist) {
                MaterialTheme.colorScheme.primary
            } else {
                subtitleColor
            },
            emphasized = secondLineEmphasized,
            marqueeEnabled = isPlaying && !isTransitionRunning,
            modifier = if (isShowingArtist) {
                Modifier.sharedBounds(
                    sharedContentState = rememberSharedContentState(key = "artist-${track.id}"),
                    animatedVisibilityScope = animatedVisibilityScope,
                    boundsTransform = CpMotion.PlayerSharedBoundsTransform,
                    resizeMode = SharedTransitionScope.ResizeMode.scaleToBounds(ContentScale.Fit, Alignment.CenterStart),
                    zIndexInOverlay = 1f,
                )
            } else {
                Modifier
            },
        )
    }
}

/**
 * 稳态曲目信息宽度计算器。
 *
 * 为保证底栏「收藏」按钮与各控制按钮位置绝对稳定、不随当前播放到的单句歌词长短而抖动，
 * 此处对当前曲目的整套文本环境进行稳态宽度测算：
 *
 * 1. 未显示歌词（无歌词 / 纯音乐 / 加载中 / 歌词行全空）：
 *    宽度完整容下标题与作者：max(measure(title), measure(artist))。
 * 2. 有歌词状态：
 *    遍历整首歌所有有效歌词行，取第 80 百分位长度（P80），并与标题宽度取 max：
 *    max(measure(title), lyricP80Width)。
 *    - 80% 的歌词行小于等于此长度，静态靠左清晰呈现，不触发滚动；
 *    - 超过此长度的极端长歌词行在当前宽度限制下触发跑马灯平滑滚动；
 *    - 无论播放到哪一句，计算出的宽度在单曲生命周期内完全恒定，保证外部容器稳定不动。
 */
@Composable
internal fun rememberStableTrackInfoWidth(
    track: TrackSummary,
    lyrics: LyricsState,
    maxLimit: Dp,
    titleStyle: TextStyle,
    lyricStyle: TextStyle,
    minLimit: Dp = 60.dp,
): Dp {
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current

    // 拖动窗口时只裁剪可用宽度，不随每个像素的变化重新测整首歌词。
    val naturalWidth = remember(track.name, track.artist, lyrics, textMeasurer, density, titleStyle, lyricStyle) {
        with(density) {
            val titleWidth = textMeasurer.measure(track.name, titleStyle).size.width.toDp()

            val success = lyrics as? LyricsState.Success
            val validLines = success?.lines?.mapNotNull { line ->
                val text = line.text.trim().ifEmpty { line.translation?.trim().orEmpty() }
                text.ifBlank { null }
            }.orEmpty()

            if (validLines.isEmpty()) {
                // 状态一：未显示歌词，完整显示作者/标题
                val artistWidth = textMeasurer.measure(track.artist, lyricStyle).size.width.toDp()
                maxOf(titleWidth, artistWidth)
            } else {
                // 状态二：有歌词，计算全部歌词大约平均的 80% 长度（第 80 百分位数）
                val sortedLyricWidths = validLines
                    .map { text -> textMeasurer.measure(text, lyricStyle).size.width.toDp() }
                    .sorted()

                val p80Index = ((sortedLyricWidths.size - 1) * 0.8f).roundToInt()
                val lyricP80Width = sortedLyricWidths.getOrElse(p80Index) { 0.dp }

                maxOf(titleWidth, lyricP80Width)
            }
        }
    }
    val limit = maxLimit.coerceAtLeast(0.dp)
    return naturalWidth.coerceIn(minLimit.coerceIn(0.dp, limit), limit)
}
