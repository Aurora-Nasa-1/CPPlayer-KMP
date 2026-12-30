package cp.player.app.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cp.player.app.ui.component.CpAutoSizeText
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.LocalCustomInterfaceBackgroundActive
import cp.player.app.ui.component.LocalLiquidGlassEnabled
import cp.player.app.ui.theme.LocalIsDarkTheme
import cp.player.app.ui.theme.LocalPureBlack
import cp.player.app.ui.theme.cpNestedSurface

/** 歌单 / 专辑下方曲目抽屉台面的顶部圆角（对齐 `DesktopLibraryLayout` 的 32dp 抽屉）。 */
internal val TrackListDrawerCorner: Dp = 32.dp

/**
 * 曲目抽屉台面底色：与 `DesktopLibraryLayout` / `MobileSideSheet` / `DesktopSidebar`
 * 同取 `surfaceContainerLow`，形成 M3E 三层明度阶梯：
 * - 浅色：页面 `surfaceContainer` (T93.5) → 抽屉 `surfaceContainerLow` (T96) → 歌曲行 `surfaceContainerLowest` (T100)
 * - 深色：页面 `surface` (T6) → 抽屉 `surfaceContainerLow` (T8) → 歌曲行 `surfaceContainerHigh` (T14.5)
 * - 纯黑：页面 `#000` → 抽屉 `oledStep(0x08)` → 歌曲行 `oledStep(0x15)`
 */
@Composable
internal fun cpTrackListDrawerSheetColor(): Color {
    val liquidGlass = LocalLiquidGlassEnabled.current
    val customInterfaceBg = LocalCustomInterfaceBackgroundActive.current
    val isDark = LocalIsDarkTheme.current
    val pureBlack = LocalPureBlack.current
    return when {
        liquidGlass -> MaterialTheme.colorScheme.surfaceContainerLow.copy(
            alpha = when {
                pureBlack -> 0.62f
                isDark -> 0.50f
                else -> 0.56f
            },
        )
        customInterfaceBg -> MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.86f)
        else -> MaterialTheme.colorScheme.surfaceContainerLow
    }
}

/** 曲目抽屉台面顶部发丝描边（与 `DesktopLibraryLayout` 同一档透明度）。 */
@Composable
internal fun cpTrackListDrawerStrokeColor(): Color {
    val isDark = LocalIsDarkTheme.current
    return MaterialTheme.colorScheme.outlineVariant.copy(
        alpha = if (isDark) 0.30f else 0.22f,
    )
}

/**
 * 窄屏 `LazyScrollColumn` 使用的滚动联动抽屉台面背景。
 *
 * 注意：调用方必须保持 `contentPadding.top = 0.dp`（把顶部留白放到首项内部），
 * 这样 `visibleItemsInfo.offset` 才能与 `drawBehind` 的视口 Y 坐标像素级对齐。
 *
 * - 存在 [heroKey] 时：抽屉从 Hero 底部（含 Hero 的底部留白）升起；Hero 滚出视口后铺满全屏。
 * - 不存在 [heroKey]（如多选态隐藏 Hero）时：抽屉从首项顶部下移 [topGap] 处升起，保持顶部圆角可见。
 */
@Composable
internal fun Modifier.trackListDrawerBackdrop(
    listState: LazyListState,
    heroKey: Any?,
    cornerRadius: Dp = TrackListDrawerCorner,
    topGap: Dp = 0.dp,
): Modifier {
    val sheetColor = cpTrackListDrawerSheetColor()
    val strokeColor = cpTrackListDrawerStrokeColor()
    val density = LocalDensity.current
    val cornerPx = with(density) { cornerRadius.toPx() }
    val strokePx = with(density) { 1.dp.toPx() }
    val topGapPx = with(density) { topGap.toPx() }
    val fillPath = remember { Path() }
    val strokePath = remember { Path() }

    return this
        .clipToBounds()
        .drawBehind {
            val visible = listState.layoutInfo.visibleItemsInfo
            if (visible.isEmpty()) return@drawBehind
            val firstIndex = visible.first().index
            val heroItem = heroKey?.let { key -> visible.firstOrNull { it.key == key } }
            val sheetTopPx = when {
                heroItem != null -> (heroItem.offset + heroItem.size).toFloat()
                heroKey != null && firstIndex > 0 -> -cornerPx * 2f
                firstIndex == 0 -> visible.first().offset.toFloat() + topGapPx
                else -> -cornerPx * 2f
            }
            if (sheetTopPx >= size.height) return@drawBehind

            if (sheetTopPx <= -cornerPx) {
                drawRect(color = sheetColor)
                return@drawBehind
            }

            val r = cornerPx.coerceAtMost(size.width / 2f)
            val bottomExtend = (size.height + r).coerceAtLeast(sheetTopPx + r * 2f)
            fillPath.reset()
            fillPath.addRoundRect(
                RoundRect(
                    left = 0f,
                    top = sheetTopPx,
                    right = size.width,
                    bottom = bottomExtend,
                    topLeftCornerRadius = CornerRadius(r, r),
                    topRightCornerRadius = CornerRadius(r, r),
                    bottomLeftCornerRadius = CornerRadius.Zero,
                    bottomRightCornerRadius = CornerRadius.Zero,
                ),
            )
            drawPath(fillPath, color = sheetColor)

            strokePath.reset()
            strokePath.moveTo(0f, sheetTopPx + r)
            strokePath.arcTo(
                rect = Rect(0f, sheetTopPx, r * 2f, sheetTopPx + r * 2f),
                startAngleDegrees = 180f,
                sweepAngleDegrees = 90f,
                forceMoveTo = false,
            )
            strokePath.lineTo(size.width - r, sheetTopPx)
            strokePath.arcTo(
                rect = Rect(size.width - r * 2f, sheetTopPx, size.width, sheetTopPx + r * 2f),
                startAngleDegrees = 270f,
                sweepAngleDegrees = 90f,
                forceMoveTo = false,
            )
            drawPath(
                path = strokePath,
                color = strokeColor,
                style = Stroke(width = strokePx),
            )
        }
}

/**
 * 宽屏双栏右栏 / 窄屏骨架屏共用的静态抽屉台面容器。
 *
 * 顶部大圆角、贴底无缝（仅在左/顶/右三侧描发丝边，底部不画线），与窄屏滚动抽屉保持一致轮廓。
 */
@Composable
internal fun TrackListDrawerSurface(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = TrackListDrawerCorner,
    drawSideStrokes: Boolean = true,
    content: @Composable () -> Unit,
) {
    val sheetColor = cpTrackListDrawerSheetColor()
    val strokeColor = cpTrackListDrawerStrokeColor()
    val shape = remember(cornerRadius) {
        RoundedCornerShape(topStart = cornerRadius, topEnd = cornerRadius)
    }
    val density = LocalDensity.current
    val cornerPx = with(density) { cornerRadius.toPx() }
    val strokePx = with(density) { 1.dp.toPx() }
    val halfStrokePx = strokePx / 2f
    val strokePath = remember { Path() }

    Box(
        modifier = modifier
            .clip(shape)
            .drawBehind {
                drawRect(color = sheetColor)
            }
            .drawWithContent {
                drawContent()
                val r = cornerPx.coerceAtMost(size.width / 2f)
                val top = halfStrokePx
                val left = halfStrokePx
                val right = size.width - halfStrokePx
                strokePath.reset()
                if (drawSideStrokes) {
                    strokePath.moveTo(left, size.height)
                    strokePath.lineTo(left, top + r)
                } else {
                    strokePath.moveTo(0f, top + r)
                }
                strokePath.arcTo(
                    rect = Rect(left, top, left + r * 2f, top + r * 2f),
                    startAngleDegrees = 180f,
                    sweepAngleDegrees = 90f,
                    forceMoveTo = false,
                )
                strokePath.lineTo(right - r, top)
                strokePath.arcTo(
                    rect = Rect(right - r * 2f, top, right, top + r * 2f),
                    startAngleDegrees = 270f,
                    sweepAngleDegrees = 90f,
                    forceMoveTo = false,
                )
                if (drawSideStrokes) {
                    strokePath.lineTo(right, size.height)
                }
                drawPath(
                    path = strokePath,
                    color = strokeColor,
                    style = Stroke(width = strokePx),
                )
            },
    ) {
        content()
    }
}

/** 大字体下缩小封面，为播放按钮留出空间。 */
@Composable
internal fun trackListRailCoverSize(): Dp = if (LocalDensity.current.fontScale >= 1.4f) 184.dp else 240.dp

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
        val largeText = fontScale >= 1.3f
        val compactMeta = largeText || maxWidth < 244.dp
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
