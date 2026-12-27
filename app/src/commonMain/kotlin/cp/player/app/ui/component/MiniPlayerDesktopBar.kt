package cp.player.app.ui.component

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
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
import cp.player.app.ui.theme.cpNestedSurface
import cp.player.app.ui.theme.cpSheetSurface
import cp.player.app.ui.util.rememberCoverImageRequest
import cp.player.core.music.TrackSummary
import cp.player.core.playback.LyricsState
import cp.player.core.playback.PlaybackUiState
import cp.player.core.playback.RepeatMode
import kotlin.math.roundToInt

// =====================================================================
// 桌面底栏：左 / 中 / 右 三区
// =====================================================================

/**
 * 桌面底部迷你播放器的**版式本体**（无 `SharedTransitionScope`、无 AppModel 依赖，
 * 封面与曲目信息以 slot 传入）—— 便于 `ImageComposeScene` 离屏核对各窗口宽度下的排布。
 *
 * ## 三区怎么分
 *
 * 中区（走带）**必须**在视觉中心：它是这一屏的主控件，窗口一拉宽就看见按钮往右漂，
 * 会以为布局错位。所以宽度足够时左区和右区**等权**（[MiniZoneThreshold] 以上），
 * 右区内容靠 `CenterEnd` 贴边 —— 这样中区正好落在整条底栏的中线上。
 *
 * 左区里真正显示歌名的那块**有上限**（[MINI_INFO_MAX_WIDTH]）：1280 / 1920 下如果让它
 * 一路吃掉剩余宽度，歌名与「喜欢」之间会空出一大片，而歌名又永远滚不起来 ——
 * 那正是「左边控制最大显示范围」要解决的问题。超出的部分交给 [CpText] 的跑马灯 /
 * 悬停浮出（见 `CpTextReveal`），而不是把整行拉长。
 *
 * 宽度分档只做一件事：窄到 560dp 以下就收掉音质文字（只留一个图标甚至整块收起）。
 * 音量**不占常驻宽度** —— 点击才浮出滑杆弹层，见 [MiniVolumeControl]。
 */
private val MINI_INFO_MAX_WIDTH = 460.dp

/**
 * 底栏小按钮的边长。
 *
 * 音量弹层的锚点偏移要按「按钮高」算（见 [MiniVolumeControl]），所以抽成常量 ——
 * 两处各写一个 `32.dp` 的话，哪天按钮改大，弹层就会压到按钮上。
 */
private val MiniBarButtonSize = 32.dp

/**
 * 左右等权（中区严格居中）的宽度下限。
 *
 * 取 760dp 而不是「窗口最小宽度 900dp」：这里量的是**底栏内部**的可用宽度
 * （窗口宽 - 两侧留白 - 底栏内边距），900dp 的窗口到这一层只剩 ~860dp。
 * 760 之下左右各只剩 < 294dp，右区那一排（队列 + 音量 + 音质 + 更多，约 168dp；
 * 音量收进弹层后省下了一条 84dp 的滑轨）
 * 就会把左区挤到只剩两个字，此时宁可让中区偏一点，也要保住歌名的可读宽度。
 */
private val MiniZoneThreshold = 760.dp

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
        // 桌面窗口最窄 900dp；这一档只在「侧栏把宽度吃掉」时才会命中。
        // 音量不再占常驻横向空间（点击才浮出弹层），所以只剩音质这一档。
        val showQualityChip = maxWidth >= 560.dp
        val centeredTransport = maxWidth >= MiniZoneThreshold
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // ── 左区：封面 + 曲目信息（80% 稳态限宽）+ 右对齐固定位置的收藏按钮 ──
            //
            // 收藏（喜欢）按钮通过 Spacer(weight(1f)) 右对齐锚定在左区最右侧，
            // 永久固定不动（不随单句歌词或歌名长短发生哪怕 1 像素位移）；
            // 文本区域最大宽度由 [rememberStableTrackInfoWidth] 计算出的稳态宽度控制：
            // - 未显示歌词：完整显示作者与歌名，不截断；
            // - 有歌词：按标题与全部歌词的 80% 分位数定宽，极端长歌词平滑滚动。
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
                    )
                }
            }

            Spacer(Modifier.width(10.dp))

            // ── 中区：M3E 播控胶囊（随机 / 上一首 / 播放 / 下一首 / 循环）──
            Surface(
                shape = CircleShape,
                color = if (isDocked) {
                    Color.Transparent
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.42f)
                },
            ) {
                Row(
                    modifier = Modifier.padding(
                        horizontal = if (isDocked) 0.dp else 6.dp,
                        vertical = if (isDocked) 0.dp else 3.dp,
                    ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    MiniBarIconButton(
                        icon = Icons.Rounded.Shuffle,
                        contentDescription = s.player.shuffle,
                        onClick = onShuffle,
                        active = state.shuffleEnabled,
                    )
                    MiniBarIconButton(
                        icon = Icons.Rounded.SkipPrevious,
                        contentDescription = s.player.previousTrack,
                        onClick = onSkipPrev,
                        tint = MaterialTheme.colorScheme.onSurface,
                    )
                    CpPlayPauseButton(
                        isPlaying = state.isPlaying,
                        onClick = onTogglePlay,
                        size = 40.dp,
                        isLoading = state.isBuffering,
                    )
                    MiniBarIconButton(
                        icon = Icons.Rounded.SkipNext,
                        contentDescription = s.player.nextTrack,
                        onClick = onSkipNext,
                        tint = MaterialTheme.colorScheme.onSurface,
                    )
                    MiniBarIconButton(
                        icon = if (state.repeatMode == RepeatMode.ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                        contentDescription = s.player.repeat,
                        onClick = onRepeat,
                        active = state.repeatMode != RepeatMode.OFF,
                    )
                }
            }

            Spacer(Modifier.width(10.dp))

            // ── 右区：队列 / 音量 / 音质 / 更多 ──
            val rightCluster = @Composable {
                MiniRightCluster(
                    state = state,
                    qualityLevel = qualityLevel,
                    showQualityChip = showQualityChip,
                    onQueue = onQueue,
                    onMore = onMore,
                    onVolumeChange = onVolumeChange,
                    onVolumeWheel = { deltaY ->
                        onVolumeChange(miniPlayerWheelVolume(state.volume, deltaY))
                    },
                    onQualityChange = onQualityChange,
                )
            }
            if (centeredTransport) {
                // 与左区等权、内容贴右：中区因此落在整条底栏的中线上。
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                    rightCluster()
                }
            } else {
                rightCluster()
            }
        }
    }
}

/** 右区那一排：队列、音量（点击浮出滑杆）、音质、更多。 */
@Composable
private fun MiniRightCluster(
    state: PlaybackUiState,
    qualityLevel: String,
    showQualityChip: Boolean,
    onQueue: () -> Unit,
    onMore: () -> Unit,
    onVolumeChange: (Float) -> Unit,
    onVolumeWheel: (Float) -> Unit,
    onQualityChange: (String) -> Unit,
) {
    val s = cpStrings()
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        MiniBarIconButton(
            icon = Icons.AutoMirrored.Rounded.QueueMusic,
            contentDescription = s.player.queue,
            onClick = onQueue,
        )
        MiniVolumeControl(
            volume = state.volume,
            onVolumeChange = onVolumeChange,
            onVolumeWheel = onVolumeWheel,
        )
        if (showQualityChip) {
            QualityMenuChip(level = qualityLevel, onSelect = onQualityChange)
        }
        MiniBarIconButton(
            icon = Icons.Rounded.MoreVert,
            contentDescription = s.player.more,
            onClick = onMore,
        )
    }
}

/**
 * 底栏的小图标按钮：**静止时没有任何底色**，hover / press 反馈统一用 M3 自带 ripple。
 *
 * 以前这里自己给 hover 加一层薄底色，而 `Surface(onClick)` 还会叠一层 ripple 状态层，
 * 同一控件出现两种悬停样式；自定义底色动画又用弹簧，先深后浅地闪一下。现在只保留
 * 激活态（随机 / 循环 / 已收藏）的主色图标，不给按钮常驻底色。
 */
@Composable
internal fun MiniBarIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = MiniBarButtonSize,
    iconSize: Dp = 18.dp,
    active: Boolean = false,
    tint: Color? = null,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val corner by androidx.compose.animation.core.animateDpAsState(
        targetValue = when {
            pressed -> 10.dp
            active -> 12.dp
            else -> size / 2
        },
        animationSpec = CpMotion.spatialFast(),
        label = "miniBarBtnCorner",
    )
    val buttonShape = cp.player.app.ui.theme.rememberCpCornerShape(corner.coerceAtLeast(0.dp))
    val containerColor by animateColorAsState(
        targetValue = if (active) {
            MaterialTheme.colorScheme.secondaryContainer
        } else {
            Color.Transparent
        },
        animationSpec = CpMotion.effectsFast(),
        label = "miniBarBtnBg",
    )
    val iconTint by animateColorAsState(
        targetValue = when {
            active -> MaterialTheme.colorScheme.onSecondaryContainer
            tint != null -> tint
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = CpMotion.effectsFast(),
        label = "miniBarBtnTint",
    )
    Surface(
        onClick = onClick,
        modifier = modifier
            .size(size)
            .cpPressScale(interactionSource, pressedScale = 0.90f),
        shape = buttonShape,
        color = containerColor,
        interactionSource = interactionSource,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                modifier = Modifier.size(iconSize),
                tint = iconTint,
            )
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
    // 记住「静音前是多少」：点静音键要能回到原音量，而不是回到 100%。
    var lastNonZero by remember { mutableStateOf(if (volume > 0.05f) volume else 1f) }
    SideEffect { if (volume > 0.05f) lastNonZero = volume }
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
            Slider(
                value = volume,
                onValueChange = onVolumeChange,
                valueRange = 0f..1f,
                modifier = Modifier.width(148.dp),
                colors = SliderDefaults.colors(
                    thumbColor = MaterialTheme.colorScheme.primary,
                    activeTrackColor = MaterialTheme.colorScheme.primary,
                    inactiveTrackColor = cpNestedSurface(),
                ),
            )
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

    return remember(track.id, lyrics, maxLimit, titleStyle, lyricStyle) {
        with(density) {
            val titleWidth = textMeasurer.measure(track.name, titleStyle).size.width.toDp()

            val success = lyrics as? LyricsState.Success
            val validLines = success?.lines?.mapNotNull { line ->
                val text = line.text.trim().ifEmpty { line.translation?.trim().orEmpty() }
                text.ifBlank { null }
            }.orEmpty()

            val effectiveMax = maxLimit.coerceAtLeast(0.dp)
            val effectiveMin = minLimit.coerceAtMost(effectiveMax)

            if (validLines.isEmpty()) {
                // 状态一：未显示歌词，完整显示作者/标题
                val artistWidth = textMeasurer.measure(track.artist, lyricStyle).size.width.toDp()
                maxOf(titleWidth, artistWidth).coerceIn(effectiveMin, effectiveMax)
            } else {
                // 状态二：有歌词，计算全部歌词大约平均的 80% 长度（第 80 百分位数）
                val sortedLyricWidths = validLines
                    .map { text -> textMeasurer.measure(text, lyricStyle).size.width.toDp() }
                    .sorted()

                val p80Index = ((sortedLyricWidths.size - 1) * 0.8f).roundToInt()
                val lyricP80Width = sortedLyricWidths.getOrElse(p80Index) { 0.dp }

                maxOf(titleWidth, lyricP80Width).coerceIn(effectiveMin, effectiveMax)
            }
        }
    }
}
