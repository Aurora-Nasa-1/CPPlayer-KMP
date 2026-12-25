package cp.player.app.ui.screen

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import cp.player.app.i18n.cpStrings
import cp.player.app.ui.component.CpCoverPlaceholder
import cp.player.app.ui.component.CpMorphingPlaylistCover
import cp.player.app.ui.component.CpPlayingEqualizer
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.cpPressScale
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.CpShapes
import cp.player.app.ui.theme.LocalIsDarkTheme
import cp.player.app.ui.util.rememberCoverImageRequest
import cp.player.core.music.PlaylistSummary

/**
 * 统一的导航条目（展开态），对齐 M3 导航栏条目规格：
 * - 高 56dp、图标 24dp、图标与文字间距 12dp、水平内边距 16dp；
 * - 选中：`secondaryContainer` 胶囊（28dp = 条目高度一半，即全圆）+ `onSecondaryContainer`，
 *   图标从 Outlined 换成 Filled；
 * - 未选中：透明底 + `onSurfaceVariant`；hover / press 只叠 M3 ripple（裁剪在胶囊内），
 *   不再另画一层自定义状态层底色 —— 侧栏其它入口用的也是 ripple，避免同栏两种悬停样式；
 * - 按压：形状从 16dp 收到 12dp 再弹回，叠加 `cpPressScale` 的微缩。
 *
 * 语义走 `selectable(role = Role.Tab)`：读屏能读到「标签页 / 已选中」，
 * 旧版是纯 `clickable`，只有文字、没有选中状态。
 */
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
    val isDark = LocalIsDarkTheme.current
    val (activeContainer, activeContent) = sidebarActiveColors()
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()

    val rawCorner by animateDpAsState(
        targetValue = when {
            pressed -> SidebarMetrics.cornerPressed
            selected -> SidebarMetrics.cornerSelected
            else -> SidebarMetrics.cornerRest
        },
        animationSpec = CpMotion.spatialFast(),
        label = "sidebarNavItemCorner",
    )
    val itemShape = RoundedCornerShape(rawCorner.coerceAtLeast(0.dp))
    val containerColor by animateColorAsState(
        targetValue = if (selected) activeContainer else Color.Transparent,
        animationSpec = CpMotion.effects(),
        label = "sidebarNavItemContainer",
    )
    val contentColor by animateColorAsState(
        targetValue = when {
            selected -> activeContent
            isPlayingSource -> MaterialTheme.colorScheme.primary
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = CpMotion.effects(),
        label = "sidebarNavItemContent",
    )

    val progress = LocalSidebarProgress.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = SidebarMetrics.itemGap)
            .height(SidebarMetrics.itemHeight)
            .clip(itemShape)
            .background(containerColor)
            .cpPressScale(interactionSource, 0.98f)
            // containerColor 只承载选中底色；hover / press 的视觉反馈统一交给 M3 ripple，
            // 涟漪由前面的 clip(itemShape) 裁在胶囊内，与选中胶囊完全同形。
            .selectable(
                selected = selected,
                interactionSource = interactionSource,
                indication = ripple(),
                role = Role.Tab,
                onClick = onClick,
            )
            .padding(horizontal = SidebarMetrics.itemHorizontal),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            if (selected) selectedIcon else icon,
            contentDescription = null,
            tint = contentColor,
            modifier = Modifier.size(SidebarMetrics.iconSize),
        )
        Spacer(Modifier.width(SidebarMetrics.iconLabelGap * progress))
        CpText(
            label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = when {
                selected -> FontWeight.SemiBold
                isPlayingSource -> FontWeight.Medium
                else -> FontWeight.Normal
            },
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            // 折叠时空槽：`weight` 在 56dp 内容宽里已经被图标 + 内边距占满，宽度自然收到 0，
            // 透明度再乘以进度 —— 文字因此是「从图标右侧长出来 / 收回去」，而不是淡入淡出两套。
            modifier = Modifier.weight(1f).alpha(progress),
        )
        if (isPlayingSource) {
            Spacer(Modifier.width(8.dp))
            CpPlayingEqualizer(
                isPlaying = isActivelyPlaying,
                barColor = if (selected) activeContent else MaterialTheme.colorScheme.primary,
                scrimColor = (if (selected) activeContent else MaterialTheme.colorScheme.primary)
                    .copy(alpha = if (isDark) 0.18f else 0.12f),
            )
        }
        if (badge > 0) {
            Spacer(Modifier.width(8.dp))
            Surface(
                shape = CpShapes.full,
                color = MaterialTheme.colorScheme.primary,
            ) {
                CpText(
                    if (badge > 99) "99+" else badge.toString(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                )
            }
        }
    }
}

/**
 * 侧栏**歌单项**（展开态），与导航条目同一节拍：高 56dp、缩略图 40dp、水平内边距 8dp。
 * - 容器 `largeIncreased`（20dp）与 `medium`（12dp）封面保持同心圆角，选中时同款全圆胶囊；
 * - 正在播放时封面形变为 `Cookie9Sided` 并叠均衡器；**未选中**但有播放源时铺一层
 *   `primaryContainer` 淡色底衬 —— 与「选中」的实色 `secondaryContainer` 区分开：
 *   一个是「正在放这张」，一个是「正开着这张」。
 */
@Composable
internal fun SidebarPlaylistRow(
    playlist: PlaylistSummary,
    selected: Boolean,
    onClick: () -> Unit,
    isPlayingSource: Boolean = false,
    isActivelyPlaying: Boolean = false,
) {
    val s = cpStrings()
    val progress = LocalSidebarProgress.current
    val isDark = LocalIsDarkTheme.current
    val (activeContainer, activeContent) = sidebarActiveColors()
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()

    val rawCorner by animateDpAsState(
        targetValue = when {
            pressed -> SidebarMetrics.cornerPressed
            selected -> SidebarMetrics.cornerSelected
            else -> SidebarMetrics.cornerCard
        },
        animationSpec = CpMotion.spatialFast(),
        label = "sidebarPlaylistCorner",
    )
    val rowShape = RoundedCornerShape(rawCorner.coerceAtLeast(0.dp))
    val containerColor by animateColorAsState(
        targetValue = when {
            selected -> activeContainer
            isPlayingSource -> MaterialTheme.colorScheme.primaryContainer.copy(
                alpha = if (isDark) 0.28f else 0.34f,
            )
            else -> Color.Transparent
        },
        animationSpec = CpMotion.effects(),
        label = "sidebarPlaylistContainer",
    )
    val titleColor by animateColorAsState(
        targetValue = when {
            selected -> activeContent
            isPlayingSource -> MaterialTheme.colorScheme.primary
            else -> MaterialTheme.colorScheme.onSurface
        },
        animationSpec = CpMotion.effects(),
        label = "sidebarPlaylistTitle",
    )
    val subtitleColor by animateColorAsState(
        targetValue = if (selected) {
            activeContent.copy(alpha = 0.80f)
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = CpMotion.effects(),
        label = "sidebarPlaylistSubtitle",
    )

    val coverSize = SidebarMetrics.railPlaylistCover +
        (SidebarMetrics.playlistCover - SidebarMetrics.railPlaylistCover) * progress
    // 折叠态 32dp 封面需 12dp 水平内边距才能在 56dp 胶囊内水平居中，展开态 40dp 封面保持 8dp；
    // 封面中心始终落在 28dp（侧栏 40dp 中轴），展开/收起过程不横向偏移。
    val rowHorizontalPadding = (SidebarMetrics.railIndicatorWidth - coverSize) / 2

    Row(
        Modifier.fillMaxWidth()
            .padding(vertical = SidebarMetrics.itemGap)
            .height(SidebarMetrics.itemHeight)
            .clip(rowShape)
            .background(containerColor)
            .cpPressScale(interactionSource, 0.98f)
            // containerColor 只表达「选中 / 正在播放」，hover / press 统一走 M3 ripple。
            .selectable(
                selected = selected,
                interactionSource = interactionSource,
                indication = ripple(),
                role = Role.Tab,
                onClick = onClick,
            )
            .padding(horizontal = rowHorizontalPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CpMorphingPlaylistCover(
            active = isPlayingSource,
            idleShape = MaterialTheme.shapes.medium,
            // 封面 32 → 40 随进度连续放大：折叠态是缩略封面，展开态是完整行。
            modifier = Modifier.size(coverSize),
        ) {
            CpCoverPlaceholder(
                modifier = Modifier.fillMaxSize(),
                corner = 0.dp,
                animated = false,
            )
            if (!playlist.coverUrl.isNullOrBlank()) {
                AsyncImage(
                    model = rememberCoverImageRequest(playlist.coverUrl, targetPx = 128),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        Spacer(Modifier.width(SidebarMetrics.iconLabelGap * progress))
        Column(Modifier.weight(1f).alpha(progress)) {
            CpText(
                playlist.name,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = when {
                    selected || isPlayingSource -> FontWeight.SemiBold
                    else -> FontWeight.Medium
                },
                color = titleColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            CpText(
                s.navigation.playlistTrackCount(playlist.trackCount),
                style = MaterialTheme.typography.labelSmall,
                color = subtitleColor,
                maxLines = 1,
            )
        }
        if (isPlayingSource) {
            Spacer(Modifier.width(8.dp))
            CpPlayingEqualizer(
                isPlaying = isActivelyPlaying,
                barColor = if (selected) activeContent else MaterialTheme.colorScheme.primary,
                scrimColor = (if (selected) activeContent else MaterialTheme.colorScheme.primary)
                    .copy(alpha = if (isDark) 0.18f else 0.12f),
            )
        }
    }
}

/**
 * 侧栏折叠收起态高度归 0 的 M3E 听歌概况卡：展开态显示今日时长 / 累计时长 / 连续天数，
 * 点击直达听歌报告页。
 */
@Composable
internal fun SidebarListeningOverviewCard(
    todayDuration: String,
    totalDuration: String,
    streakDays: Int,
    progress: Float,
    onClick: () -> Unit,
) {
    if (progress <= 0.02f) return
    val s = cpStrings()
    val interactionSource = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(92.dp * progress)
            .alpha(progress)
            .clipToBounds()
            .padding(top = 8.dp),
    ) {
        Surface(
            onClick = onClick,
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f),
            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            interactionSource = interactionSource,
            modifier = Modifier
                .fillMaxSize()
                .cpPressScale(interactionSource, 0.98f),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    CpText(
                        text = s.insights.tabOverview,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        maxLines = 1,
                    )
                    if (streakDays > 0) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                        ) {
                            CpText(
                                text = s.insights.daysLabel(streakDays),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(Modifier.weight(1f)) {
                        CpText(
                            text = "${s.insights.metricToday} $todayDuration",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            maxLines = 1,
                        )
                        CpText(
                            text = "${s.insights.metricTotal} $totalDuration",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.76f),
                            maxLines = 1,
                        )
                    }
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f),
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}
