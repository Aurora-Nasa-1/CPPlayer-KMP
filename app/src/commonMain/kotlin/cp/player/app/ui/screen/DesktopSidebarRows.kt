package cp.player.app.ui.screen

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.outlined.Insights
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.WideNavigationRailItem
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import coil3.compose.AsyncImage
import cp.player.app.i18n.cpStrings
import cp.player.app.ui.component.CpCoverPlaceholder
import cp.player.app.ui.component.CpMorphingPlaylistCover
import cp.player.app.ui.component.CpPlayingEqualizer
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.LocalLiquidGlassEnabled
import cp.player.app.ui.component.cpPressScale
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.cpNestedSurface
import cp.player.app.ui.theme.rememberCpCornerShape
import cp.player.app.ui.util.rememberCoverImageRequest
import cp.player.core.music.PlaylistSummary

/**
 * 主导航直接使用 M3E 的图标布局、语义和选中动画。
 * 原生横向指示器按标签测量，给标签分配剩余宽度即可与下方列表对齐。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun SidebarPrimaryItem(
    icon: ImageVector,
    selectedIcon: ImageVector,
    label: String,
    selected: Boolean,
    expanded: Boolean,
    railWidth: Dp,
    onClick: () -> Unit,
) {
    val labelWidth = railWidth - SidebarMetrics.edge * 2 - SidebarMetrics.itemHorizontal * 2 -
        SidebarMetrics.iconSize - SidebarMetrics.iconLabelGap
    WideNavigationRailItem(
        selected = selected,
        onClick = onClick,
        railExpanded = expanded,
        icon = { Icon(if (selected) selectedIcon else icon, null) },
        label = {
            CpText(
                text = label,
                maxLines = 1,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                modifier = if (expanded && labelWidth >= 72.dp) Modifier.width(labelWidth) else Modifier,
            )
        },
        modifier = Modifier.padding(vertical = SidebarMetrics.itemGap).heightIn(min = SidebarMetrics.itemHeight),
    )
}

/**
 * 快捷项、统计和歌单共享形变、焦点轮廓与选中语义。
 * 选中位置使用 secondaryContainer，音频来源使用 primary 与均衡器，两种状态可独立变化。
 */
@Composable
private fun SidebarAction(
    hint: String,
    selected: Boolean,
    onClick: () -> Unit,
    playingSource: Boolean = false,
    activelyPlaying: Boolean = false,
    restingColor: Color = Color.Transparent,
    restingCorner: Dp = SidebarMetrics.cornerRest,
    horizontalPadding: Dp = SidebarMetrics.itemHorizontal,
    content: @Composable RowScope.(Color) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val progress = LocalSidebarProgress.current
    val compact = progress < 0.5f
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val corner by animateDpAsState(
        targetValue = when {
            pressed -> SidebarMetrics.cornerPressed
            selected -> SidebarMetrics.cornerSelected
            else -> lerp(SidebarMetrics.cornerSelected, restingCorner, progress)
        },
        animationSpec = CpMotion.spatialFast(),
        label = "sidebarActionCorner",
    )
    val shape = rememberCpCornerShape(corner.coerceAtLeast(0.dp))
    val background by animateColorAsState(
        targetValue = if (selected) colors.secondaryContainer else restingColor,
        animationSpec = CpMotion.effectsFast(),
        label = "sidebarActionContainer",
    )
    val foreground by animateColorAsState(
        targetValue = when {
            selected -> colors.onSecondaryContainer
            playingSource -> colors.primary
            else -> colors.onSurfaceVariant
        },
        animationSpec = CpMotion.effectsFast(),
        label = "sidebarActionContent",
    )
    val playback = when {
        !playingSource -> null
        activelyPlaying -> cpStrings().home.nowPlaying
        else -> cpStrings().home.paused
    }
    SidebarLabelHint(hint, compact) {
        Row(
            Modifier.fillMaxWidth()
                .padding(horizontal = SidebarMetrics.edge, vertical = SidebarMetrics.itemGap)
                .cpPressScale(interaction, 0.98f)
                .clip(shape)
                .background(background)
                .selectable(
                    selected = selected,
                    interactionSource = interaction,
                    indication = ripple(color = foreground, focusRingShape = shape),
                    role = Role.Tab,
                    onClick = onClick,
                )
                .semantics {
                    if (compact) contentDescription = hint
                    if (playback != null) stateDescription = playback
                }
                .heightIn(min = SidebarMetrics.itemHeight)
                .padding(horizontal = horizontalPadding, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            content(foreground)
        }
    }
}

@Composable
internal fun SidebarNavItemRow(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    badge: Int = 0,
    selectedIcon: ImageVector = icon,
    isPlayingSource: Boolean = false,
    isActivelyPlaying: Boolean = false,
) {
    val progress = LocalSidebarProgress.current
    val compactAlpha = sidebarCompactAlpha(progress)
    val colors = MaterialTheme.colorScheme
    val trailingWidth = (
        LocalSidebarExpandedWidth.current - SidebarMetrics.edge * 2 -
            SidebarMetrics.itemHorizontal * 2 - SidebarMetrics.iconSize
        ).coerceAtLeast(1.dp)
    SidebarAction(
        hint = if (badge > 0) "$label · $badge" else label,
        selected = selected,
        onClick = onClick,
        playingSource = isPlayingSource,
        activelyPlaying = isActivelyPlaying,
    ) { color ->
        BadgedBox(
            badge = {
                if (compactAlpha > 0.001f && badge > 0) {
                    Badge(
                        containerColor = colors.primary,
                        modifier = Modifier.graphicsLayer {
                            alpha = compactAlpha
                            val scale = 0.7f + 0.3f * compactAlpha
                            scaleX = scale
                            scaleY = scale
                        },
                    )
                } else if (compactAlpha > 0.001f && isPlayingSource) {
                    Box(
                        Modifier.graphicsLayer {
                            alpha = compactAlpha
                            val scale = 0.7f + 0.3f * compactAlpha
                            scaleX = scale
                            scaleY = scale
                        },
                    ) {
                        CpPlayingEqualizer(
                            isPlaying = isActivelyPlaying,
                            barColor = colors.onPrimary,
                            scrimColor = colors.primary,
                        )
                    }
                }
            },
        ) {
            Icon(
                if (selected) selectedIcon else icon,
                contentDescription = null,
                tint = color,
                modifier = Modifier.size(SidebarMetrics.iconSize),
            )
        }
        SidebarTrailingReveal(progress = progress, minExpandedWidth = trailingWidth) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.width(SidebarMetrics.iconLabelGap))
                CpText(
                    label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    color = color,
                    maxLines = if (LocalDensity.current.fontScale >= 1.4f) 2 else 1,
                    modifier = Modifier.weight(1f),
                )
                if (isPlayingSource) {
                    Spacer(Modifier.width(8.dp))
                    SidebarEqualizer(color, isActivelyPlaying)
                }
                if (badge > 0) {
                    Spacer(Modifier.width(8.dp))
                    Badge(containerColor = colors.primary, contentColor = colors.onPrimary) {
                        CpText(
                            if (badge > 99) "99+" else badge.toString(),
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SidebarEqualizer(color: Color, active: Boolean) {
    CpPlayingEqualizer(
        isPlaying = active,
        barColor = color,
        scrimColor = color.copy(alpha = 0.12f),
    )
}

@Composable
internal fun SidebarPlaylistRow(
    playlist: PlaylistSummary,
    selected: Boolean,
    onClick: () -> Unit,
    isPlayingSource: Boolean = false,
    isActivelyPlaying: Boolean = false,
) {
    val progress = LocalSidebarProgress.current
    val compactAlpha = sidebarCompactAlpha(progress)
    val colors = MaterialTheme.colorScheme
    val trackCount = cpStrings().navigation.playlistTrackCount(playlist.trackCount)
    val coverSize = SidebarMetrics.railPlaylistCover +
        (SidebarMetrics.playlistCover - SidebarMetrics.railPlaylistCover) * progress
    val trailingWidth = (
        LocalSidebarExpandedWidth.current - SidebarMetrics.edge * 2 -
            (SidebarMetrics.railIndicatorWidth - SidebarMetrics.playlistCover) - SidebarMetrics.playlistCover
        ).coerceAtLeast(1.dp)
    SidebarAction(
        hint = "${playlist.name} · $trackCount",
        selected = selected,
        onClick = onClick,
        playingSource = isPlayingSource,
        activelyPlaying = isActivelyPlaying,
        restingCorner = SidebarMetrics.cornerCard,
        horizontalPadding = (SidebarMetrics.railIndicatorWidth - coverSize) / 2,
    ) { color ->
        CpMorphingPlaylistCover(
            active = isPlayingSource,
            idleShape = MaterialTheme.shapes.medium,
            modifier = Modifier.size(coverSize),
        ) {
            CpCoverPlaceholder(modifier = Modifier.fillMaxSize(), corner = 0.dp, animated = false)
            if (!playlist.coverUrl.isNullOrBlank()) {
                AsyncImage(
                    model = rememberCoverImageRequest(playlist.coverUrl, targetPx = 128),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            if (compactAlpha > 0.001f && isPlayingSource) {
                CpPlayingEqualizer(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .graphicsLayer {
                            alpha = compactAlpha
                            val scale = 0.75f + 0.25f * compactAlpha
                            scaleX = scale
                            scaleY = scale
                        },
                    isPlaying = isActivelyPlaying,
                    barColor = colors.onPrimary,
                    scrimColor = colors.primary,
                )
            }
        }
        SidebarTrailingReveal(progress = progress, minExpandedWidth = trailingWidth) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    CpText(
                        playlist.name,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (selected || isPlayingSource) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (selected || isPlayingSource) color else colors.onSurface,
                        maxLines = 1,
                    )
                    Spacer(Modifier.height(2.dp))
                    CpText(
                        trackCount,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (selected) color else colors.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
                if (isPlayingSource) {
                    Spacer(Modifier.width(8.dp))
                    SidebarEqualizer(color, isActivelyPlaying)
                }
            }
        }
    }
}

/** 单容器连续形变：收起为透明图标项，展开平滑过渡为带统计指标的卡片且无高度跳变。 */
@Composable
internal fun SidebarListeningOverviewCard(
    todayDuration: String,
    totalDuration: String,
    streakDays: Int,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val s = cpStrings()
    val progress = LocalSidebarProgress.current
    val colors = MaterialTheme.colorScheme
    val expandedCardColor = if (LocalLiquidGlassEnabled.current) cpNestedSurface() else colors.surfaceContainerHigh
    val expandedInnerWidth = (
        LocalSidebarExpandedWidth.current - SidebarMetrics.edge * 2 - SidebarMetrics.itemHorizontal * 2
        ).coerceAtLeast(120.dp)
    val headerTrailingWidth = (expandedInnerWidth - 20.dp).coerceAtLeast(1.dp)
    val iconSize = lerp(SidebarMetrics.iconSize, 20.dp, progress)

    SidebarAction(
        hint = s.navigation.insights,
        selected = selected,
        onClick = onClick,
        restingCorner = SidebarMetrics.cornerCard,
        restingColor = lerp(Color.Transparent, expandedCardColor, progress),
    ) { color ->
        val iconTint = if (selected) color else lerp(color, colors.primary, progress)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp * progress),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(iconSize), contentAlignment = Alignment.Center) {
                    if (selected) {
                        Icon(
                            imageVector = Icons.Filled.Insights,
                            contentDescription = null,
                            tint = iconTint,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        if (progress < 0.999f) {
                            Icon(
                                imageVector = Icons.Outlined.Insights,
                                contentDescription = null,
                                tint = iconTint,
                                modifier = Modifier.fillMaxSize().alpha(1f - progress),
                            )
                        }
                        if (progress > 0.001f) {
                            Icon(
                                imageVector = Icons.Filled.Insights,
                                contentDescription = null,
                                tint = iconTint,
                                modifier = Modifier.fillMaxSize().alpha(progress),
                            )
                        }
                    }
                }
                SidebarTrailingReveal(progress = progress, minExpandedWidth = headerTrailingWidth) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Spacer(Modifier.width(8.dp))
                        CpText(
                            text = s.navigation.insights,
                            style = MaterialTheme.typography.titleSmall,
                            color = if (selected) color else colors.onSurface,
                            maxLines = 2,
                            modifier = Modifier.weight(1f),
                        )
                        if (LocalDensity.current.fontScale < 1.4f) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                contentDescription = null,
                                tint = color,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
            if (progress > 0.001f) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .sidebarVerticalReveal(progress = progress, minWidth = expandedInnerWidth),
                ) {
                    Spacer(Modifier.height(6.dp))
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        SidebarMetric(s.insights.metricToday, todayDuration, color)
                        SidebarMetric(s.insights.metricTotal, totalDuration, color)
                        if (streakDays > 0) {
                            SidebarMetric(s.insights.metricStreak, s.insights.daysLabel(streakDays), color)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SidebarMetric(label: String, value: String, color: Color) {
    Column {
        CpText(
            text = value,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = color,
            maxLines = 1,
        )
        CpText(label, style = MaterialTheme.typography.labelSmall, color = color, maxLines = 1)
    }
}
