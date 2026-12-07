package cp.player.app.ui.screen

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import coil3.compose.AsyncImage
import cp.player.app.AppModel
import cp.player.app.ui.component.CpActionButtonGroup
import cp.player.app.ui.component.CpActionGroupItem
import cp.player.app.ui.component.CpContextMenu
import cp.player.app.ui.component.CpContextMenuItem
import cp.player.app.ui.component.CpExpressiveArtwork
import cp.player.app.ui.component.CpPlayPauseButton
import cp.player.app.ui.component.CpPlayingEqualizer
import cp.player.app.ui.component.CpSpacing
import cp.player.app.ui.component.CpSplitButton
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.CpWavyProgress
import cp.player.app.ui.component.cpPressScale
import cp.player.app.ui.component.rememberActiveProviderSupports
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.CpText
import cp.player.app.ui.theme.CpTypography
import cp.player.app.ui.theme.LocalIsDarkTheme
import cp.player.app.ui.component.bentoOutline
import cp.player.app.ui.theme.cpCardSurface
import cp.player.app.ui.theme.cpNestedSurface
import cp.player.app.ui.util.formatTimeMs
import cp.player.app.ui.util.rememberCoverImageRequest
import cp.player.core.music.TrackSummary
import cp.player.core.provider.ProviderCapability

/** Real artwork with a static, readable failure state, including failed requests. */
@Composable
internal fun LandingArtwork(url: String?, modifier: Modifier = Modifier) {
    Box(modifier.background(MaterialTheme.colorScheme.secondaryContainer), contentAlignment = Alignment.Center) {
        Icon(
            Icons.Rounded.MusicNote, null,
            Modifier.fillMaxSize(0.3f), tint = MaterialTheme.colorScheme.onSecondaryContainer,
        )
        if (!url.isNullOrBlank()) {
            AsyncImage(
                model = rememberCoverImageRequest(url, targetPx = 512),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        }
    }
}

@Composable
internal fun DailySelectionFocus(
    songs: List<TrackSummary>,
    actions: HomeActions,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val isDark = LocalIsDarkTheme.current
    val interactionSource = remember { MutableInteractionSource() }
    val glowTint = MaterialTheme.colorScheme.tertiary
    Surface(
        onClick = actions.onOpenDaily,
        modifier = modifier.cpPressScale(interactionSource, pressedScale = 0.985f),
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.primaryContainer,
        interactionSource = interactionSource,
    ) {
        BoxWithConstraints(
            Modifier
                .fillMaxSize()
                .drawBehind {
                    val center = Offset(size.width * 0.82f, size.height * 0.45f)
                    val radius = size.maxDimension * 0.65f
                    drawCircle(
                        brush = Brush.radialGradient(
                            0f to glowTint.copy(alpha = if (isDark) 0.18f else 0.14f),
                            0.6f to glowTint.copy(alpha = if (isDark) 0.06f else 0.04f),
                            1f to Color.Transparent,
                            center = center,
                            radius = radius,
                        ),
                        radius = radius,
                        center = center,
                    )
                }
                .padding(horizontal = CpSpacing.pageHorizontal, vertical = 16.dp),
        ) {
            val small = maxWidth < 440.dp
            val extraCompact = maxWidth < 280.dp
            val artworkSize = if (compact || small) CpSpacing.musicArtworkCompact else CpSpacing.musicArtwork
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically)) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(CpSpacing.musicGap),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        CpText(
                            "为你精选",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                        CpText(
                            "每日推荐",
                            style = when {
                                extraCompact -> CpText.titleLargeEmphasized
                                small -> CpText.headlineSmallEmphasized
                                else -> CpText.headlineMediumEmphasized
                            },
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            maxLines = 2,
                        )
                        CpText(
                            if (extraCompact) "${songs.size} 首好歌" else "${songs.size} 首 · 每天更新",
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 2,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.82f),
                        )
                    }
                    DailyRecordStack(
                        songs = songs,
                        artworkSize = artworkSize,
                    )
                }
                CpSplitButton(
                    onLeadingClick = { songs.firstOrNull()?.let(actions.onPlayDailyTrack) },
                    leadingContent = {
                        Icon(Icons.Rounded.PlayArrow, null, Modifier.size(22.dp))
                        Spacer(Modifier.width(8.dp))
                        CpText("播放推荐", fontWeight = FontWeight.SemiBold)
                    },
                    onTrailingClick = actions.onOpenDaily,
                    trailingContent = { Icon(Icons.Rounded.ChevronRight, "查看每日推荐") },
                    modifier = Modifier.width(if (compact) 224.dp else 256.dp).height(CpSpacing.touchTarget),
                    colors = ButtonDefaults.buttonColors(),
                )
            }
        }
    }
}

@Composable
private fun DailyRecordStack(
    songs: List<TrackSummary>,
    artworkSize: Dp,
) {
    val hasStack = songs.size >= 2
    Box(
        modifier = Modifier.size(
            width = if (hasStack) artworkSize + 18.dp else artworkSize,
            height = artworkSize,
        ),
        contentAlignment = Alignment.CenterEnd,
    ) {
        songs.getOrNull(2)?.let { third ->
            Surface(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .offset(x = 2.dp, y = (-3).dp)
                    .size(artworkSize * 0.78f)
                    .graphicsLayer {
                        rotationZ = -9f
                        alpha = 0.78f
                    },
                shape = MaterialTheme.shapes.large,
                shadowElevation = 2.dp,
            ) {
                LandingArtwork(third.coverUrl, Modifier.fillMaxSize())
            }
        }
        songs.getOrNull(1)?.let { second ->
            Surface(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .offset(x = 9.dp, y = 3.dp)
                    .size(artworkSize * 0.86f)
                    .graphicsLayer {
                        rotationZ = 7f
                        alpha = 0.90f
                    },
                shape = MaterialTheme.shapes.large,
                shadowElevation = 4.dp,
            ) {
                LandingArtwork(second.coverUrl, Modifier.fillMaxSize())
            }
        }
        Box(Modifier.size(artworkSize)) {
            CpExpressiveArtwork(Modifier.fillMaxSize()) {
                LandingArtwork(songs.firstOrNull()?.coverUrl, Modifier.fillMaxSize())
            }
        }
    }
}

@Composable
internal fun LandingNowPlaying(
    snapshotState: androidx.compose.runtime.State<NowPlayingSnapshot>,
    actions: HomeActions,
    modifier: Modifier = Modifier,
) {
    val snapshot = snapshotState.value
    val track = snapshot.track ?: return
    val interactionSource = remember { MutableInteractionSource() }
    Surface(
        onClick = actions.onOpenPlayer,
        modifier = modifier.cpPressScale(interactionSource, pressedScale = 0.985f),
        shape = MaterialTheme.shapes.extraLarge,
        color = cpCardSurface(),
        interactionSource = interactionSource,
    ) {
        Column(
            Modifier.fillMaxSize().padding(horizontal = CpSpacing.pageHorizontal, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Equalizer, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(6.dp))
                CpText(
                    if (snapshot.isPlaying) "正在播放" else "继续收听",
                    style = MaterialTheme.typography.labelLarge,
                )
            }
            Row(
                Modifier.fillMaxWidth().weight(1f),
                horizontalArrangement = Arrangement.spacedBy(CpSpacing.musicGap),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CpExpressiveArtwork(
                    Modifier.size(72.dp),
                    active = snapshot.isPlaying,
                ) { LandingArtwork(track.coverUrl, Modifier.fillMaxSize()) }
                Column(Modifier.weight(1f)) {
                    CpText(track.name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 2)
                    Spacer(Modifier.height(4.dp))
                    CpText(track.artist, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            // 暂停键与波形播放条同排居中对齐；时间行另起一行并预留按钮宽度，
            // 避免「进度 + 时间」整体把按钮拽到播放条中心之下。
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CpWavyProgress(
                        if (snapshot.durationMs > 0) snapshot.positionMs.toFloat() / snapshot.durationMs else 0f,
                        waveFlowing = snapshot.isPlaying,
                        modifier = Modifier.weight(1f),
                    )
                    CpPlayPauseButton(
                        snapshot.isPlaying, actions.onTogglePlayPause,
                        size = CpSpacing.touchTarget,
                    )
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    CpText(
                        "${formatTimeMs(snapshot.positionMs)} / ${if (snapshot.durationMs > 0) formatTimeMs(snapshot.durationMs) else "--:--"}",
                        style = CpTypography.timecode(MaterialTheme.typography.labelSmall),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(CpSpacing.touchTarget))
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun LandingRadioActions(actions: HomeActions, compact: Boolean = false, dailyAvailable: Boolean = true) {
    val local = AppModel.activeProvider() == null
    val recommend = rememberActiveProviderSupports(ProviderCapability.RECOMMEND)
    val items = buildList {
        if (local || recommend) add(CpActionGroupItem(
            if (local) "本地随机" else "私人 FM",
            if (local) Icons.Rounded.Shuffle else Icons.Rounded.Radio,
            actions.onPlayPersonalFm,
        ))
        add(CpActionGroupItem(
            if (local) "本地曲库" else "心动模式",
            if (local) Icons.Rounded.FolderOpen else Icons.Rounded.Favorite,
            actions.onOpenIntelligence,
            enabled = local || dailyAvailable,
        ))
        add(CpActionGroupItem("最近播放", Icons.Rounded.History, actions.onOpenRecentPlays))
    }
    val outerRadius = 26.dp
    val innerRadius = 6.dp
    val hoverRadius = 12.dp
    val pressedRadius = 16.dp
    val cardColor = cpCardSurface()
    val outline = bentoOutline()
    val iconBadgeColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.56f)
    val iconTintBase = MaterialTheme.colorScheme.onSecondaryContainer

    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
    ) {
        items.forEachIndexed { index, item ->
            val interaction = remember { MutableInteractionSource() }
            val pressed by interaction.collectIsPressedAsState()
            val hovered by interaction.collectIsHoveredAsState()
            val targetInner = when {
                !item.enabled -> innerRadius
                pressed -> pressedRadius
                hovered -> hoverRadius
                else -> innerRadius
            }
            val animatedInner by animateDpAsState(
                targetValue = targetInner,
                animationSpec = CpMotion.spatialFast(),
                label = "landingActionInnerCorner$index",
            )
            val startRadius = if (index == 0) outerRadius else animatedInner
            val endRadius = if (index == items.lastIndex) outerRadius else animatedInner
            val shape = RoundedCornerShape(
                topStart = startRadius,
                bottomStart = startRadius,
                topEnd = endRadius,
                bottomEnd = endRadius,
            )
            val contentAlpha = if (item.enabled) 1f else 0.38f
            val iconTint = iconTintBase.copy(alpha = contentAlpha)
            Surface(
                onClick = item.onClick,
                enabled = item.enabled,
                interactionSource = interaction,
                modifier = Modifier.weight(1f).cpPressScale(interaction, pressedScale = 0.98f),
                shape = shape,
                color = cardColor,
                border = outline,
            ) {
                if (compact) {
                    Column(
                        Modifier.height(CpSpacing.musicConnectedActionHeight).padding(horizontal = 6.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            Modifier.size(28.dp).clip(CircleShape).background(iconBadgeColor),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(item.icon, null, Modifier.size(16.dp), tint = iconTint)
                        }
                        CpText(
                            item.label,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = contentAlpha),
                            maxLines = 1,
                        )
                    }
                } else {
                    Row(
                        Modifier.height(52.dp).padding(horizontal = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier.size(30.dp).clip(CircleShape).background(iconBadgeColor),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(item.icon, null, Modifier.size(17.dp), tint = iconTint)
                        }
                        CpText(
                            item.label,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = contentAlpha),
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun LandingTrackRow(
    track: TrackSummary,
    onPlay: () -> Unit,
    onOptions: () -> Unit,
    currentTrackId: String?,
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
    artworkSize: Dp = 52.dp,
) {
    val current = currentTrackId == track.id
    // 只表达「正在播放」；hover 反馈交给 Surface 自带的 M3 ripple，
    // 不再另加容器色（两层叠加 + 弹簧动画会闪两种颜色）。
    val container = if (current) MaterialTheme.colorScheme.secondaryContainer else cpCardSurface()
    CpContextMenu(
        items = listOf(
            CpContextMenuItem("播放", Icons.Rounded.PlayArrow, onClick = onPlay),
            CpContextMenuItem("更多", Icons.Rounded.MoreHoriz, onClick = onOptions),
        ),
        modifier = modifier,
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth().cpPressScale(),
            onClick = onPlay,
            color = container,
            shape = MaterialTheme.shapes.large,
        ) {
            Row(
                Modifier.padding(start = 8.dp, top = 8.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LandingArtwork(track.coverUrl, Modifier.size(artworkSize).clip(MaterialTheme.shapes.medium))
                Column(Modifier.weight(1f)) {
                    CpText(track.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    CpText(track.artist, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (current) CpPlayingEqualizer(
                    isPlaying = isPlaying, modifier = Modifier.size(18.dp),
                    barColor = MaterialTheme.colorScheme.primary,
                    scrimColor = Color.Transparent,
                )
                IconButton(onClick = onOptions, modifier = Modifier.size(CpSpacing.touchTarget)) {
                    Icon(Icons.Rounded.MoreHoriz, "更多", Modifier.size(20.dp))
                }
            }
        }
    }
}
