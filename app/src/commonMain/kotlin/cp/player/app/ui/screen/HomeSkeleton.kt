package cp.player.app.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import cp.player.app.ui.component.CpShimmerBox
import cp.player.app.ui.component.CpSongRowSkeleton
import cp.player.app.ui.component.CpSpacing
import cp.player.app.ui.component.LocalMobileTabChrome
import cp.player.app.ui.component.ScrollColumn
import cp.player.app.ui.component.contentLayout
import cp.player.app.ui.component.legacySegmentGridShape
import cp.player.app.ui.theme.LocalSmoothCornersEnabled

@Composable
fun DesktopHomeSkeleton(
    modifier: Modifier = Modifier,
    hasNowPlaying: Boolean = false,
    local: Boolean = false,
) {
    HomeSkeleton(modifier, wide = true, hasNowPlaying = hasNowPlaying, local = local)
}

@Composable
fun MobileHomeSkeleton(modifier: Modifier = Modifier, local: Boolean = false) {
    HomeSkeleton(modifier, wide = false, hasNowPlaying = false, local = local)
}

/** 与首页共用列数、卡片高度、字级断点和滚动边距，切换到数据时保持首屏稳定。 */
@Composable
private fun HomeSkeleton(modifier: Modifier, wide: Boolean, hasNowPlaying: Boolean, local: Boolean) {
    val scale = LocalDensity.current.fontScale
    val smooth = LocalSmoothCornersEnabled.current
    BoxWithConstraints(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        val layout = contentLayout(maxWidth, maxHeight, scale)
        ScrollColumn(
            modifier = Modifier.widthIn(max = CpSpacing.pageMaxWidth).fillMaxSize(),
            contentPadding = PaddingValues(
                start = layout.sidePadding, end = layout.sidePadding,
                top = layout.topPadding, bottom = CpSpacing.formBottomInset,
            ),
            verticalArrangement = Arrangement.spacedBy(layout.sectionGap),
            userScrollEnabled = false,
            autoHideScrollbar = !wide,
        ) {
            if (wide || LocalMobileTabChrome.current == null) {
                CpShimmerBox(Modifier.fillMaxWidth(0.34f).height(if (layout.short) 40.dp else 56.dp))
            }
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val split = hasNowPlaying && showListeningPane(maxWidth, scale)
                val height = homeFocusHeight(maxWidth, layout.short, split)
                val sideWidth = listeningPaneWidth(maxWidth)
                Row(horizontalArrangement = Arrangement.spacedBy(CpSpacing.musicGap)) {
                    CpShimmerBox(Modifier.weight(1f).height(height), MaterialTheme.shapes.extraLarge)
                    if (split) {
                        CpShimmerBox(Modifier.width(sideWidth).height(height), MaterialTheme.shapes.extraLarge)
                    }
                }
            }
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val count = 4
                val columns = shortcutColumns(maxWidth, count, scale)
                val rowCount = (count + columns - 1) / columns
                val cellWidth = (maxWidth - CpSpacing.listRowGap * (columns - 1)) / columns
                val cellHeight = if (cellWidth < 174.dp && !layout.largeText) 100.dp else 76.dp
                Column(verticalArrangement = Arrangement.spacedBy(CpSpacing.listRowGap)) {
                    repeat(rowCount) { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(CpSpacing.listRowGap)) {
                            repeat(columns) { column ->
                                CpShimmerBox(
                                    Modifier.weight(1f).height(cellHeight),
                                    legacySegmentGridShape(row, rowCount, column, columns, smooth),
                                )
                            }
                        }
                    }
                }
            }
            // 未配置在线音源时，首屏只有本地入口和快捷方式。
            if (local) return@ScrollColumn
            CpShimmerBox(Modifier.width(116.dp).height(24.dp))
            if (wide) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(CpSpacing.musicGap)) {
                    repeat(if (layout.largeText) 2 else 3) {
                        CpShimmerBox(Modifier.weight(1f).height(72.dp), MaterialTheme.shapes.large)
                    }
                }
            } else {
                CpSongRowSkeleton(rows = 4)
            }
        }
    }
}
