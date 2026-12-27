package cp.player.app.ui.screen

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Comment
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.automirrored.rounded.VolumeDown
import androidx.compose.material.icons.automirrored.rounded.VolumeMute
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AccessAlarm
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.SmartDisplay
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FloatingActionButtonMenu
import androidx.compose.material3.FloatingActionButtonMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.ToggleFloatingActionButton
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import cp.player.app.i18n.cpStrings
import cp.player.app.platform.isAndroidPlatform
import cp.player.app.platform.shareText
import cp.player.app.ui.a2ui.rememberA2uiEntryEnabled
import cp.player.app.ui.component.CpArtworkImage
import cp.player.app.ui.component.CpChunkySlider
import cp.player.app.ui.component.CpConnectedIconAction
import cp.player.app.ui.component.CpContextMenuItem
import cp.player.app.ui.component.CpContextMenuSeparator
import cp.player.app.ui.component.CpExpressiveConnectedIconCluster
import cp.player.app.ui.component.CpExpressiveSlider
import cp.player.app.ui.component.CpHoverReveal
import cp.player.app.ui.component.CpHoverRevealPlacement
import cp.player.app.ui.component.CpLoadingIndicator
import cp.player.app.ui.component.CpSeekBar
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.PlayerMoreSheetState
import cp.player.app.ui.component.PlayerSheet
import cp.player.app.ui.component.cpPressScale
import cp.player.app.ui.component.miniPlayerMouseWheel
import cp.player.app.ui.component.miniPlayerWheelVolume
import cp.player.app.ui.component.triggerAiLyricsTranslation
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.CpTypography
import cp.player.app.ui.theme.LocalIsDarkTheme
import cp.player.app.ui.theme.cpNestedSurface
import cp.player.app.ui.util.SeekAvailability
import cp.player.app.ui.util.formatTimeMs
import cp.player.app.ui.util.rememberCoverImageRequest
import cp.player.core.playback.PlaybackUiState
import cp.player.core.playback.RepeatMode
import kotlinx.coroutines.flow.Flow
import kotlin.math.roundToInt

/**
 * 构建桌面播放页右键上下文菜单项列表。
 */
@Composable
internal fun rememberDesktopContextMenuItems(
    state: PlaybackUiState,
    showTranslation: Boolean,
    isZenMode: Boolean,
    supportsComments: Boolean,
    expressiveStyle: Boolean,
    aiLyricsTranslationEnabled: Boolean,
    moreSheets: PlayerMoreSheetState,
    onTogglePlay: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrev: () -> Unit,
    onLike: () -> Unit,
    onShuffle: () -> Unit,
    onRepeat: () -> Unit,
    onToggleDesktopStyle: () -> Unit,
    onToggleTranslation: () -> Unit,
    onToggleZenMode: () -> Unit,
    onOpenSheet: (PlayerSheet) -> Unit,
    onChangeLyricsSource: (() -> Unit)?,
    onOpenMv: (Long) -> Unit,
    onBack: () -> Unit,
): List<CpContextMenuItem> {
    val track = state.currentTrack ?: return emptyList()
    val s = cpStrings()
    val isAndroid = isAndroidPlatform()
    return remember(
        state.isPlaying,
        state.isFavorite,
        state.shuffleEnabled,
        state.repeatMode,
        showTranslation,
        isZenMode,
        supportsComments,
        expressiveStyle,
        aiLyricsTranslationEnabled,
        track,
        s,
    ) {
        buildList {
            add(
                CpContextMenuItem(
                    label = s.player.playOrPause(state.isPlaying),
                    icon = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    onClick = onTogglePlay,
                ),
            )
            add(
                CpContextMenuItem(
                    label = s.player.nextTrack,
                    icon = Icons.Rounded.SkipNext,
                    onClick = onSkipNext,
                ),
            )
            add(
                CpContextMenuItem(
                    label = s.player.previousTrack,
                    icon = Icons.Rounded.SkipPrevious,
                    onClick = onSkipPrev,
                ),
            )
            add(
                CpContextMenuItem(
                    label = if (state.isFavorite) s.player.unfavoriteTrack else s.player.favoriteTrack,
                    icon = if (state.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    isSelected = state.isFavorite,
                    onClick = onLike,
                ),
            )
            add(
                CpContextMenuItem(
                    label = s.player.shuffle,
                    icon = Icons.Rounded.Shuffle,
                    isSelected = state.shuffleEnabled,
                    onClick = onShuffle,
                ),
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
                ),
            )

            add(CpContextMenuSeparator)

            add(
                CpContextMenuItem(
                    label = if (expressiveStyle) "切换经典桌面样式" else "切换 M3E 表现力样式",
                    icon = Icons.Rounded.AutoAwesome,
                    isSelected = expressiveStyle,
                    onClick = onToggleDesktopStyle,
                ),
            )
            add(
                CpContextMenuItem(
                    label = s.player.showQueue,
                    icon = Icons.AutoMirrored.Rounded.QueueMusic,
                    onClick = { onOpenSheet(PlayerSheet.Queue) },
                ),
            )
            if (supportsComments) {
                add(
                    CpContextMenuItem(
                        label = s.player.showComments,
                        icon = Icons.AutoMirrored.Rounded.Comment,
                        onClick = { onOpenSheet(PlayerSheet.Comments) },
                    ),
                )
            }
            add(
                CpContextMenuItem(
                    label = if (showTranslation) s.player.hideLyricsTranslation else s.player.showLyricsTranslation,
                    icon = Icons.Rounded.Translate,
                    isSelected = showTranslation,
                    onClick = onToggleTranslation,
                ),
            )
            if (aiLyricsTranslationEnabled) {
                add(
                    CpContextMenuItem(
                        label = s.ai.lyricsTranslationAction,
                        icon = Icons.Rounded.AutoAwesome,
                        onClick = { triggerAiLyricsTranslation(s.ai, s.player.songInfo == "歌曲信息") },
                    ),
                )
            }
            if (isAndroid) {
                add(
                    CpContextMenuItem(
                        label = if (isZenMode) s.player.exitImmersive else s.player.immersive,
                        icon = if (isZenMode) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                        isSelected = isZenMode,
                        onClick = onToggleZenMode,
                    ),
                )
            }
            onChangeLyricsSource?.let { changeSource ->
                add(
                    CpContextMenuItem(
                        label = s.player.lyricsPluginSettings,
                        icon = Icons.Rounded.AutoAwesome,
                        onClick = changeSource,
                    ),
                )
            }
            track.mvId?.takeIf { it > 0 }?.let { mvId ->
                add(
                    CpContextMenuItem(
                        label = s.player.playMv,
                        icon = Icons.Rounded.SmartDisplay,
                        onClick = { onOpenMv(mvId) },
                    ),
                )
            }

            add(CpContextMenuSeparator)

            add(
                CpContextMenuItem(
                    label = s.player.addToPlaylistMenu,
                    icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                    onClick = { moreSheets.showAddToPlaylist = true },
                ),
            )
            add(
                CpContextMenuItem(
                    label = s.player.songDetailsMenu,
                    icon = Icons.Rounded.Info,
                    onClick = { moreSheets.showSongInfo = true },
                ),
            )
            add(
                CpContextMenuItem(
                    label = s.player.transferDeviceMenu,
                    icon = Icons.Rounded.Cast,
                    onClick = { moreSheets.showDevicePicker = true },
                ),
            )
            add(
                CpContextMenuItem(
                    label = s.player.sleepTimerMenu,
                    icon = Icons.Rounded.AccessAlarm,
                    onClick = { moreSheets.showSleepTimer = true },
                ),
            )
            add(
                CpContextMenuItem(
                    label = s.player.copyTrackInfo,
                    icon = Icons.Rounded.ContentCopy,
                    onClick = {
                        val info = "${track.name} - ${track.artist}"
                        shareText(info)
                    },
                ),
            )

            add(CpContextMenuSeparator)

            add(
                CpContextMenuItem(
                    label = s.player.collapsePlayer,
                    icon = Icons.Rounded.KeyboardArrowDown,
                    onClick = onBack,
                ),
            )
        }
    }
}

/**
 * 右栏顶角悬浮工具簇（样式切换 / 评论 / 队列 / 更多）。
 */
@Composable
internal fun DesktopLyricsTopCluster(
    visible: Boolean,
    expressiveStyle: Boolean,
    supportsComments: Boolean,
    playerSheet: PlayerSheet?,
    isDark: Boolean,
    onToggleDesktopStyle: () -> Unit,
    onOpenSheet: (PlayerSheet) -> Unit,
    onOpenMoreMenu: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val s = cpStrings()
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(CpMotion.effects()) + expandVertically(CpMotion.spatial()),
        exit = fadeOut(CpMotion.effects()) + shrinkVertically(CpMotion.spatial()),
        modifier = modifier,
    ) {
        val topClusterActions = buildList {
            add(
                CpConnectedIconAction(
                    icon = Icons.Rounded.AutoAwesome,
                    contentDescription = if (expressiveStyle) "切换经典桌面样式" else "切换 M3E 表现力样式",
                    onClick = onToggleDesktopStyle,
                    selected = expressiveStyle,
                ),
            )
            if (supportsComments) {
                add(
                    CpConnectedIconAction(
                        icon = Icons.AutoMirrored.Rounded.Comment,
                        contentDescription = s.player.songComments,
                        onClick = { onOpenSheet(PlayerSheet.Comments) },
                        selected = playerSheet == PlayerSheet.Comments,
                    ),
                )
            }
            add(
                CpConnectedIconAction(
                    icon = Icons.AutoMirrored.Rounded.QueueMusic,
                    contentDescription = s.player.queue,
                    onClick = { onOpenSheet(PlayerSheet.Queue) },
                    selected = playerSheet == PlayerSheet.Queue,
                ),
            )
            add(
                CpConnectedIconAction(
                    icon = Icons.Rounded.MoreHoriz,
                    contentDescription = s.player.more,
                    onClick = onOpenMoreMenu,
                ),
            )
        }
        CpExpressiveConnectedIconCluster(
            actions = topClusterActions,
            buttonSize = 48.dp,
            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest.copy(
                alpha = if (isDark) 0.56f else 0.72f,
            ),
            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onSurface,
            selectedContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        )
    }
}

/**
 * 右栏右下角展开式快捷操作 FAB 菜单。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun DesktopLyricsFabMenu(
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    showTranslation: Boolean,
    aiLyricsTranslationEnabled: Boolean,
    moreSheets: PlayerMoreSheetState,
    onToggleTranslation: () -> Unit,
    spectrumVisible: Boolean = true,
    onToggleSpectrumVisible: (() -> Unit)? = null,
    onOpenRealtimeSpectrum: (() -> Unit)? = null,
    onOpenAudioEffects: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val s = cpStrings()
    val isZh = s.player.songInfo == "歌曲信息"
    FloatingActionButtonMenu(
        expanded = expanded,
        modifier = modifier,
        button = {
            ToggleFloatingActionButton(
                checked = expanded,
                onCheckedChange = onExpandedChange,
            ) {
                Icon(
                    imageVector = if (expanded) Icons.Rounded.Close else Icons.Rounded.MoreHoriz,
                    contentDescription = s.player.more,
                )
            }
        },
    ) {
        FloatingActionButtonMenuItem(
            onClick = {
                onExpandedChange(false)
                onToggleTranslation()
            },
            icon = { Icon(Icons.Rounded.Translate, contentDescription = null) },
            text = {
                CpText(
                    if (showTranslation) s.player.hideLyricsTranslation else s.player.showLyricsTranslation,
                )
            },
        )
        if (aiLyricsTranslationEnabled) {
            FloatingActionButtonMenuItem(
                onClick = {
                    onExpandedChange(false)
                    triggerAiLyricsTranslation(s.ai, s.player.songInfo == "歌曲信息")
                },
                icon = { Icon(Icons.Rounded.AutoAwesome, contentDescription = null) },
                text = { CpText(s.ai.lyricsTranslationAction) },
            )
        }
        if (onToggleSpectrumVisible != null) {
            FloatingActionButtonMenuItem(
                onClick = {
                    onExpandedChange(false)
                    onToggleSpectrumVisible()
                },
                icon = { Icon(Icons.Rounded.GraphicEq, contentDescription = null) },
                text = {
                    CpText(
                        if (spectrumVisible) {
                            if (isZh) "隐藏播放页频谱" else "Hide Spectrum Strip"
                        } else {
                            if (isZh) "显示播放页频谱" else "Show Spectrum Strip"
                        },
                    )
                },
            )
        }
        if (onOpenRealtimeSpectrum != null) {
            FloatingActionButtonMenuItem(
                onClick = {
                    onExpandedChange(false)
                    onOpenRealtimeSpectrum()
                },
                icon = { Icon(Icons.Rounded.Equalizer, contentDescription = null) },
                text = {
                    CpText(if (isZh) "实时频谱分析仪" else "Real-Time Spectrum")
                },
            )
        }
        if (onOpenAudioEffects != null) {
            FloatingActionButtonMenuItem(
                onClick = {
                    onExpandedChange(false)
                    onOpenAudioEffects()
                },
                icon = { Icon(Icons.Rounded.Tune, contentDescription = null) },
                text = {
                    CpText(if (isZh) "音效与音频引擎" else "Audio Effects & Engine")
                },
            )
        }
        FloatingActionButtonMenuItem(
            onClick = {
                onExpandedChange(false)
                moreSheets.showSleepTimer = true
            },
            icon = { Icon(Icons.Rounded.AccessAlarm, contentDescription = null) },
            text = { CpText(s.player.sleepTimerMenu) },
        )
        FloatingActionButtonMenuItem(
            onClick = {
                onExpandedChange(false)
                moreSheets.showDevicePicker = true
            },
            icon = { Icon(Icons.Rounded.Cast, contentDescription = null) },
            text = { CpText(s.player.transferDeviceMenu) },
        )
        FloatingActionButtonMenuItem(
            onClick = {
                onExpandedChange(false)
                moreSheets.showSongInfo = true
            },
            icon = { Icon(Icons.Rounded.Info, contentDescription = null) },
            text = { CpText(s.player.songDetailsMenu) },
        )
        if (rememberA2uiEntryEnabled()) {
            FloatingActionButtonMenuItem(
                onClick = {
                    onExpandedChange(false)
                    moreSheets.showDjDesk = true
                },
                icon = { Icon(Icons.Rounded.AutoAwesome, contentDescription = null) },
                text = { CpText(s.ai.djDeskTitle) },
            )
        }
        FloatingActionButtonMenuItem(
            onClick = {
                onExpandedChange(false)
                moreSheets.showMoreMenu = true
            },
            icon = { Icon(Icons.Rounded.MoreHoriz, contentDescription = null) },
            text = { CpText(s.player.more) },
        )
    }
}

/**
 * 顶部抓手：一根 36×3.5 的圆角横条。
 *
 * 悬停时两根**重叠的**横条各自旋到 ±45°、同时缩短到 13dp ⇒ 读起来就是「横条变成 ✕」，
 * 而不是横条淡出、✕ 淡入（后者在 120ms 内会有一帧两者都半透明，看着像抖）。
 * 收起动作与旧版左上角 X 一致（`onBack`）。
 */
@Composable
internal fun PlayerSheetGrabber(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val s = cpStrings()
    // hover 只驱动「横条变 ✕」这个行为；视觉反馈统一交给 M3 自带 ripple。
    // 不再改图标颜色 —— 以前自定义色 + ripple 两层叠在一起，且颜色动画用弹簧
    // 会先冲到深色再回落到浅色，就是用户说的「先闪深色再保持浅色」。
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val morph by animateFloatAsState(
        targetValue = if (hovered) 1f else 0f,
        animationSpec = CpMotion.spatialFast(),
        label = "playerGrabberMorph",
    )
    val color = MaterialTheme.colorScheme.outline
    Box(
        modifier = modifier
            .width(68.dp)
            .height(24.dp)
            .clickable(
                interactionSource = interaction,
                indication = ripple(),
                onClickLabel = s.player.collapsePlayer,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val barLength = lerp(38.dp.toPx(), 16.dp.toPx(), morph)
            val thickness = 3.5.dp.toPx()
            val angle = 45f * morph
            val center = Offset(size.width / 2f, size.height / 2f)
            val topLeft = Offset(center.x - barLength / 2f, center.y - thickness / 2f)
            val barSize = Size(barLength, thickness)
            val corner = CornerRadius(thickness / 2f)
            rotate(angle, center) {
                drawRoundRect(color, topLeft, barSize, corner)
            }
            rotate(-angle, center) {
                drawRoundRect(color, topLeft, barSize, corner)
            }
        }
    }
}

/**
 * 桌面播放页进度条与时间码区域。
 */
@Composable
internal fun DesktopProgressSection(
    state: PlaybackUiState,
    positionFlow: Flow<Long>?,
    initialPositionMs: Long,
    duration: Long,
    seekable: Boolean,
    trackKey: String,
    onSeek: (Long) -> Unit,
    useWavy: Boolean = true,
) {
    // Keep the 200ms position tick inside this small subtree. The surrounding desktop
    // player owns artwork, metadata, queue and transport controls and remains skippable.
    val positionMs = positionFlow?.collectAsState(initial = initialPositionMs)?.value
        ?: state.positionMs
    var scrubMs by remember(trackKey, useWavy) { mutableStateOf<Long?>(null) }
    if (useWavy) {
        CpSeekBar(
            positionMs = positionMs,
            durationMs = duration,
            onSeek = onSeek,
            enabled = seekable,
            waveFlowing = state.isPlaying,
            trackKey = trackKey,
            modifier = Modifier.fillMaxWidth(),
        )
    } else {
        CpExpressiveSlider(
            positionMs = positionMs,
            durationMs = duration,
            onSeek = onSeek,
            enabled = seekable,
            trackKey = trackKey,
            onScrubPreview = { scrubMs = it },
            modifier = Modifier.fillMaxWidth(),
        )
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val shownMs = scrubMs ?: positionMs
        val formattedPosition = remember(shownMs / 1000) { formatTimeMs(shownMs) }
        val timeStyle = CpTypography.timecode(MaterialTheme.typography.labelMedium)
        CpText(
            formattedPosition,
            style = timeStyle,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        CpText(
            SeekAvailability.durationLabel(duration),
            style = timeStyle,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    SeekAvailability.disabledReason(duration, state.isLocalizing)?.let { reason ->
        CpText(
            reason,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/**
 * 走带行：随机 / 上一首 / 播放·暂停 / 下一首 / 循环。
 *
 * 每颗按钮都是**定尺寸**，行内用 `SpaceBetween` 摊开剩余宽度，占满父级 `controlsWidth`，
 * 与上方的进度条和下方的音量控制形成完全一致的边界对齐。
 */
@Composable
internal fun PlayerTransportRow(
    state: PlaybackUiState,
    onTogglePlay: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrev: () -> Unit,
    onRepeat: () -> Unit,
    onShuffle: () -> Unit,
    /** 按键缩放：封面变大时整排跟着变大（见 `PlayerMetrics.transportScale`）。 */
    scale: Float = 1f,
    modifier: Modifier = Modifier,
    subtle: Boolean = false,
) {
    val s = cpStrings()
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PlayerModeButton(
            icon = Icons.Rounded.Shuffle,
            label = s.player.shuffle,
            active = state.shuffleEnabled,
            onClick = onShuffle,
            size = 40.dp * scale,
            subtle = subtle,
        )
        PlayerSkipButton(
            icon = Icons.Rounded.SkipPrevious,
            label = s.player.previousTrack,
            onClick = onSkipPrev,
            size = (if (subtle) 44.dp else 48.dp) * scale,
        )
        PlayerPlayPauseButton(
            isPlaying = state.isPlaying,
            isBuffering = state.isBuffering,
            onClick = onTogglePlay,
            size = 62.dp * scale,
            subtle = subtle,
        )
        PlayerSkipButton(
            icon = Icons.Rounded.SkipNext,
            label = s.player.nextTrack,
            onClick = onSkipNext,
            size = (if (subtle) 44.dp else 48.dp) * scale,
        )
        PlayerModeButton(
            icon = if (state.repeatMode == RepeatMode.ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
            label = when (state.repeatMode) {
                RepeatMode.ONE -> s.player.repeatOne
                RepeatMode.ALL -> s.player.repeatAll
                RepeatMode.OFF -> s.player.repeat
            },
            active = state.repeatMode != RepeatMode.OFF,
            onClick = onRepeat,
            size = 40.dp * scale,
            subtle = subtle,
        )
    }
}

/** 随机 / 循环：40dp 圆钮（随走带缩放），激活时填充 `primaryContainer`（不改形状，避免行内跳动）。 */
@Composable
private fun PlayerModeButton(
    icon: ImageVector,
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    size: Dp = 40.dp,
    subtle: Boolean = false,
) {
    // 只保留激活态；hover / press 反馈统一交给 Surface 自带的 M3 ripple。
    val container by animateColorAsState(
        targetValue = if (active) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = if (subtle) 0.85f else 1f)
        } else {
            Color.Transparent
        },
        animationSpec = CpMotion.effectsFast(),
        label = "modeButtonContainer",
    )
    Surface(
        onClick = onClick,
        modifier = Modifier.size(size),
        shape = CircleShape,
        color = container,
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                modifier = Modifier.size(size * 0.5f),
                tint = if (active) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        }
    }
}

@Composable
private fun PlayerSkipButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    size: Dp = 48.dp,
) {
    val interaction = remember { MutableInteractionSource() }
    IconButton(
        onClick = onClick,
        modifier = Modifier.size(size).cpPressScale(interaction),
        interactionSource = interaction,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            modifier = Modifier.size(size * 0.625f),
            tint = MaterialTheme.colorScheme.onSurface,
        )
    }
}

/** 中央播放键：62dp 主色圆钮（随走带缩放），按下时圆角收紧 + 图标回弹。 */
@Composable
private fun PlayerPlayPauseButton(
    isPlaying: Boolean,
    isBuffering: Boolean,
    onClick: () -> Unit,
    size: Dp = 62.dp,
    subtle: Boolean = false,
) {
    val s = cpStrings()
    val colors = MaterialTheme.colorScheme
    val isDark = LocalIsDarkTheme.current
    val iconColor = if (subtle) colors.onPrimaryContainer else colors.onPrimary
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val idleCorner = if (isPlaying) size / 2f else size * 0.34f
    val corner by animateDpAsState(
        targetValue = if (pressed) size * 0.28f else idleCorner,
        animationSpec = CpMotion.spatialFast(),
        label = "desktopPlayCorner",
    )
    val iconScale by animateFloatAsState(
        targetValue = if (pressed) 0.9f else 1f,
        animationSpec = CpMotion.spatialFast(),
        label = "desktopPlayIconScale",
    )
    val subtleBorder = remember(subtle, isDark) {
        if (subtle) {
            BorderStroke(
                1.dp,
                Brush.verticalGradient(
                    listOf(
                        Color.White.copy(alpha = if (isDark) 0.16f else 0.45f),
                        Color.Transparent,
                    ),
                ),
            )
        } else {
            null
        }
    }
    Surface(
        onClick = onClick,
        modifier = Modifier.size(size).cpPressScale(interaction, pressedScale = 0.96f),
        shape = cp.player.app.ui.theme.rememberCpCornerShape(corner),
        color = if (subtle) colors.primaryContainer else colors.primary,
        contentColor = iconColor,
        border = subtleBorder,
        interactionSource = interaction,
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            if (isBuffering) {
                CpLoadingIndicator(
                    modifier = Modifier.size(size * 0.42f),
                    color = iconColor,
                )
            } else {
                val effectsFast = CpMotion.effectsFast<Float>()
                AnimatedContent(
                    targetState = isPlaying,
                    transitionSpec = { fadeIn(effectsFast) togetherWith fadeOut(effectsFast) },
                    label = "desktopPlayIcon",
                ) { playing ->
                    Icon(
                        imageVector = if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = s.player.playOrPause(playing),
                        modifier = Modifier
                            .size(size * 0.52f)
                            .graphicsLayer {
                                scaleX = iconScale
                                scaleY = iconScale
                            },
                    )
                }
            }
        }
    }
}

/**
 * 音量：Apple Music 风格对称设计（静音/低音量图标 + 细滑轨 + 高音量图标），放在走带**下方**。
 *
 * 两端图标均为 24dp 交互尺寸（16dp 图标），中间为纤细滑轨，与上方的随机/循环按钮及进度条两端
 * 保持严格的水平基准线对齐，解决视觉重心右移与单侧不平衡问题。
 */
@Composable
internal fun DesktopVolumeControl(
    volume: Float,
    onVolumeChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val s = cpStrings()
    var lastNonZero by remember { mutableStateOf(if (volume > 0.05f) volume else 1f) }
    SideEffect { if (volume > 0.05f) lastNonZero = volume }
    val isMuted = volume <= 0.001f

    // 支持鼠标滚轮微调音量，两端按钮带 Tooltip 提示。
    Row(
        modifier = modifier.miniPlayerMouseWheel { deltaY ->
            onVolumeChange(miniPlayerWheelVolume(volume, deltaY))
        },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        VolumeIconButton(
            icon = when {
                isMuted -> Icons.AutoMirrored.Rounded.VolumeOff
                volume < 0.35f -> Icons.AutoMirrored.Rounded.VolumeMute
                else -> Icons.AutoMirrored.Rounded.VolumeDown
            },
            label = if (isMuted) s.player.unmute else s.player.mute,
            tint = if (isMuted) MaterialTheme.colorScheme.error
            else MaterialTheme.colorScheme.onSurfaceVariant,
            onClick = { if (isMuted) onVolumeChange(lastNonZero) else onVolumeChange(0f) },
        )

        Spacer(Modifier.width(6.dp))

        Slider(
            value = volume,
            onValueChange = onVolumeChange,
            valueRange = 0f..1f,
            modifier = Modifier.weight(1f),
            colors = SliderDefaults.colors(
                thumbColor = MaterialTheme.colorScheme.primary,
                activeTrackColor = MaterialTheme.colorScheme.primary,
                inactiveTrackColor = cpNestedSurface(),
            ),
        )

        Spacer(Modifier.width(6.dp))

        VolumeIconButton(
            icon = Icons.AutoMirrored.Rounded.VolumeUp,
            label = s.player.maxVolume,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            onClick = { onVolumeChange(1f) },
        )
    }
}

@Composable
private fun VolumeIconButton(
    icon: ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit,
) {
    CpHoverReveal(
        fullText = label,
        placement = CpHoverRevealPlacement.Above,
    ) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(CircleShape)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = ripple(),
                    onClickLabel = label,
                    onClick = onClick,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                modifier = Modifier.size(16.dp),
                tint = tint,
            )
        }
    }
}

@Composable
internal fun DesktopExpressiveVolumeControl(
    volume: Float,
    onVolumeChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val s = cpStrings()
    val isMuted = volume <= 0.001f

    CpChunkySlider(
        value = volume.coerceIn(0f, 1f),
        onValueChange = onVolumeChange,
        leadingIcon = when {
            isMuted -> Icons.AutoMirrored.Rounded.VolumeOff
            volume < 0.35f -> Icons.AutoMirrored.Rounded.VolumeMute
            else -> Icons.AutoMirrored.Rounded.VolumeUp
        },
        trailingLabel = "${(volume.coerceIn(0f, 1f) * 100f).roundToInt()}%",
        contentDescription = if (isMuted) s.player.unmute else s.player.mute,
        haloColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier.miniPlayerMouseWheel { deltaY ->
            onVolumeChange(miniPlayerWheelVolume(volume, deltaY))
        },
    )
}

@Composable
internal fun Artwork(
    url: String?,
    modifier: Modifier,
    targetSize: Dp = 420.dp,
) {
    val targetPx = with(LocalDensity.current) { targetSize.toPx() }
        .toInt()
        .coerceIn(160, 1024)
    CpArtworkImage(
        request = rememberCoverImageRequest(url, targetPx = targetPx, placeholderBucketPx = 256),
        contentDescription = null,
        contentScale = ContentScale.Crop,
        placeholderCorner = 24.dp,
        modifier = modifier,
    )
}
