package cp.player.app.ui.screen

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import cp.player.app.ui.theme.CoverFluidPaletteCache
import cp.player.app.ui.theme.LocalIsDarkTheme
import cp.player.app.ui.theme.cpNestedSurface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import cp.player.app.i18n.cpStrings
import cp.player.app.ui.component.CpAutoSizeText
import cp.player.app.ui.component.CpCoverPlaceholder
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.LocalContentLayout
import cp.player.app.ui.component.ScrollColumn
import cp.player.app.ui.component.TrackListMetrics
import cp.player.app.ui.component.TrackPrimaryAction
import cp.player.app.ui.component.TrackPrimaryActionRow
import cp.player.app.ui.component.TrackSecondaryActionRow
import cp.player.app.ui.component.TrackSecondarySpec
import cp.player.app.ui.util.rememberCoverImageRequest
import cp.player.core.music.PlaylistSummary

/** 短窗口和放大字体下为播放按钮留出空间。封面仍受左栏实际宽度限制。 */
@Composable
internal fun trackListRailCoverSize(): Dp = when {
    LocalContentLayout.current?.short == true -> 156.dp
    LocalDensity.current.fontScale >= 1.4f -> 184.dp
    else -> 240.dp
}

/** 歌单和专辑的展开顶栏共用。大字体时把状态和统计合并为可完整揭示的一行。 */
@Composable
internal fun TrackListTitleDetails(
    title: String,
    status: String,
    metadata: String,
    modifier: Modifier = Modifier,
    statusContainer: Color = cpNestedSurface(),
    statusContent: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    val fontScale = LocalDensity.current.fontScale
    BoxWithConstraints(modifier) {
        val compactMeta = maxWidth < 244.dp || fontScale >= 1.3f
        val largeText = fontScale >= 1.3f
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            CpAutoSizeText(
                text = title,
                style = if (largeText) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                maxLines = if (largeText) 1 else 2,
                emphasized = largeText,
                minFontSize = 14.sp,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.semantics { heading() },
            )
            if (compactMeta) {
                CpAutoSizeText(
                    text = listOf(status, metadata).filter { it.isNotBlank() }.joinToString(" · "),
                    minFontSize = 11.sp,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Surface(shape = CircleShape, color = statusContainer) {
                        CpText(
                            text = status,
                            style = MaterialTheme.typography.labelMedium,
                            color = statusContent,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                    if (metadata.isNotBlank()) {
                        CpText(
                            text = metadata,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

/** 紧凑列表头按实际宽度给标题、创建者与曲目统计让出空间。 */
@Composable
internal fun PlaylistHeaderInfo(
    summary: PlaylistSummary,
    trackCountLabel: String,
    isFavorite: Boolean,
    modifier: Modifier = Modifier,
) {
    val isDark = LocalIsDarkTheme.current
    val highlightBorder = remember(isDark) {
        Brush.verticalGradient(
            listOf(
                Color.White.copy(alpha = if (isDark) 0.18f else 0.50f),
                Color.White.copy(alpha = if (isDark) 0.03f else 0.12f),
            ),
        )
    }
    BoxWithConstraints(modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        val compact = maxWidth < 320.dp || LocalDensity.current.fontScale >= 1.3f
        val coverSize = if (compact) 80.dp else 108.dp
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (compact) 12.dp else 16.dp),
        ) {
            Surface(
                modifier = Modifier.size(coverSize),
                shape = MaterialTheme.shapes.large,
                color = cpNestedSurface(),
                shadowElevation = 4.dp,
                border = BorderStroke(1.dp, highlightBorder),
            ) {
                Box(Modifier.fillMaxSize()) {
                    CpCoverPlaceholder(
                        modifier = Modifier.fillMaxSize(),
                        corner = 16.dp,
                        animated = false,
                    )
                    if (!summary.coverUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = rememberCoverImageRequest(
                                summary.coverUrl,
                                targetSizeDp = coverSize,
                                placeholderBucketPx = 256,
                            ),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    CpAutoSizeText(
                        text = summary.name,
                        color = MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = if (compact) 3 else 2,
                        minFontSize = 14.sp,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (isFavorite) {
                        Icon(
                            Icons.Rounded.Bookmark,
                            contentDescription = cpStrings().library.favorited,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                val creator = summary.creatorName
                if (!creator.isNullOrBlank()) {
                    CpText(
                        text = creator,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                    )
                }
                CpText(
                    text = trackCountLabel,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

/**
 * 歌单详情的**顶栏标题** —— 列表壳 `title` 槽。
 *
 * 高度固定由壳给（[TrackListMetrics.topBarHeight]），这一格里只排一行歌名。
 *
 * **不再放 44dp 封面**：封面已经进了下方信息卡，同一个封面在一屏里出现两次
 * 既冗余又让顶栏变挤（云盘页的顶栏同样只有「云盘」两个字）。
 * 曲目数 / 时长 / 作者也都在信息卡里，顶栏只承担「滚动时仍然知道是哪个歌单」。
 * **不做**滚动收缩、不做大标题展开 —— `LargeTopAppBar` 的 152dp 展开高度正是 G4 的来源。
 */
@Composable
internal fun PlaylistTopBarTitle(summary: PlaylistSummary) {
    CpAutoSizeText(
        text = summary.name,
        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = 1,
        minFontSize = 12.sp,
        modifier = Modifier.fillMaxWidth(),
    )
}

/**
 * 双栏左栏（信息栏）。宽屏桌面端大封面与沉浸式信息展示。
 */
@Composable
internal fun PlaylistInfoRail(
    summary: PlaylistSummary,
    isFavorite: Boolean,
    trackCountLabel: String,
    primaryActions: List<TrackPrimaryAction>,
    onPrimaryAction: (TrackPrimaryAction) -> Unit,
    primaryEnabled: Boolean,
    secondary: TrackSecondarySpec? = null,
    selectionMode: Boolean,
    selectedCount: Int,
    onToggleSelectAll: () -> Unit,
    onExitSelection: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isDark = LocalIsDarkTheme.current
    val coverSize = trackListRailCoverSize()
    val primary = MaterialTheme.colorScheme.primary
    val ambientTint = remember(summary.coverUrl, isDark, primary) {
        summary.coverUrl?.takeIf { it.isNotBlank() }?.let {
            CoverFluidPaletteCache.get(it, isDark)?.firstOrNull()
        } ?: primary
    }
    val highlightBorder = remember(isDark) {
        Brush.verticalGradient(
            listOf(
                Color.White.copy(alpha = if (isDark) 0.18f else 0.50f),
                Color.White.copy(alpha = if (isDark) 0.03f else 0.12f),
            ),
        )
    }
    ScrollColumn(
        modifier = modifier.fillMaxSize().padding(
            horizontal = 24.dp,
            vertical = 20.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(8.dp))
        // 桌面端宽屏大封面（208dp，extraLarge 28dp 圆角，8dp 阴影 + 柔和封面环境光晕）
        Box(
            modifier = Modifier.drawBehind {
                val center = Offset(size.width / 2f, size.height * 0.52f)
                val radius = size.maxDimension * 0.92f
                drawCircle(
                    brush = Brush.radialGradient(
                        0f to ambientTint.copy(alpha = if (isDark) 0.22f else 0.12f),
                        0.6f to ambientTint.copy(alpha = if (isDark) 0.07f else 0.04f),
                        1f to Color.Transparent,
                        center = center,
                        radius = radius,
                    ),
                    radius = radius,
                    center = center,
                )
            },
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                modifier = Modifier.widthIn(max = coverSize).fillMaxWidth().aspectRatio(1f),
                shape = MaterialTheme.shapes.extraLarge,
                color = cpNestedSurface(),
                shadowElevation = 8.dp,
                border = BorderStroke(1.dp, highlightBorder),
            ) {
                Box(Modifier.fillMaxSize()) {
                    CpCoverPlaceholder(
                        modifier = Modifier.fillMaxSize(),
                        corner = 28.dp,
                        animated = false,
                    )
                    if (!summary.coverUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = rememberCoverImageRequest(
                                summary.coverUrl,
                                targetSizeDp = coverSize,
                                placeholderBucketPx = 256,
                            ),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                CpAutoSizeText(
                    text = summary.name,
                    color = MaterialTheme.colorScheme.onSurface,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    minFontSize = 15.sp,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (isFavorite) {
                    Icon(
                        Icons.Rounded.Bookmark,
                        contentDescription = cpStrings().library.favorited,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
            val creator = summary.creatorName
            if (!creator.isNullOrBlank()) {
                CpText(
                    text = creator,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                )
            }
            CpText(
                text = trackCountLabel,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 1,
            )
        }

        TrackPrimaryActionRow(
            actions = primaryActions,
            enabled = primaryEnabled,
            onAction = onPrimaryAction,
        )
        if (secondary != null && secondary.actions.isNotEmpty()) {
            TrackSecondaryActionRow(secondary)
        }
        if (selectionMode) {
            SelectionSummary(
                selectedCount = selectedCount,
                onToggleSelectAll = onToggleSelectAll,
                onExitSelection = onExitSelection,
            )
        }
    }
}

@Composable
private fun SelectionSummary(
    selectedCount: Int,
    onToggleSelectAll: () -> Unit,
    onExitSelection: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val s = cpStrings()
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        CpText(
            text = s.library.selectedCount(selectedCount),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(1f),
        )
        androidx.compose.material3.TextButton(onClick = onToggleSelectAll) { CpText(s.library.selectAll) }
        androidx.compose.material3.TextButton(onClick = onExitSelection) { CpText(s.library.exitSelection) }
    }
}
