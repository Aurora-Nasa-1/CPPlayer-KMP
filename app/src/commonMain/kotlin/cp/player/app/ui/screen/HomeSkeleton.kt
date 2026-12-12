package cp.player.app.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cp.player.app.ui.component.CpShimmerBox
import cp.player.app.ui.component.CpSpacing
import cp.player.app.ui.component.ScrollColumn
import cp.player.app.ui.component.desktopScrollbarGutter

/**
 * 首页加载骨架屏（桌面端与移动端）。
 *
 * ## 设计纪律
 * 1. 结构与真实内容完全对齐（轮播图、电台快捷按钮、每日推荐卡片、发现歌单网格、排行榜）。
 * 2. 颜色统一使用 [CpShimmerBox] 的容器色阶（`surfaceContainerHigh` -> `surfaceContainerHighest`），
 *    自动适配浅色/深色主题。
 * 3. 严格遵循 [CpSpacing] 的边距规则，数据返回替换时无突兀跳动。
 */

/**
 * 桌面端首页骨架屏。
 */
@Composable
fun DesktopHomeSkeleton(modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        val widthValue = maxWidth.value
        val horizontalPadding = CpSpacing.pageHorizontal
        val contentWidth = widthValue.coerceAtMost(CpSpacing.pageMaxWidth.value) -
            horizontalPadding.value * 2f - desktopScrollbarGutter.value
        val playlistColumns = CpSpacing.gridColumns(contentWidth.dp)

        ScrollColumn(
            modifier = Modifier.widthIn(max = CpSpacing.pageMaxWidth).fillMaxSize(),
            contentPadding = PaddingValues(
                start = horizontalPadding,
                end = horizontalPadding,
                top = CpSpacing.pageTop,
                bottom = WindowInsets.safeDrawing.asPaddingValues().calculateBottomPadding() + CpSpacing.formBottomInset,
            ),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                modifier = Modifier.widthIn(max = CpSpacing.pageMaxWidth).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(CpSpacing.section),
            ) {
                HomeSkeletonSectionHeader(titleWidth = 130.dp, subtitleWidth = 210.dp)
                // Focus has the same height and column ratio as the loaded desktop page.
                Row(
                    modifier = Modifier.fillMaxWidth().height(CpSpacing.wideMusicCardHeight),
                    horizontalArrangement = Arrangement.spacedBy(CpSpacing.pageHorizontal),
                ) {
                    CpShimmerBox(
                        modifier = Modifier.weight(1.65f).fillMaxHeight(),
                        shape = MaterialTheme.shapes.extraLarge,
                    )
                    if (contentWidth >= 900f) CpShimmerBox(
                        modifier = Modifier.weight(1f).fillMaxHeight(),
                        shape = MaterialTheme.shapes.extraLarge,
                    )
                }

                // Recently played: a heading followed by two responsive track rows.
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            CpShimmerBox(
                                modifier = Modifier.width(130.dp).height(22.dp),
                                shape = MaterialTheme.shapes.extraSmall,
                            )
                            CpShimmerBox(
                                modifier = Modifier.width(220.dp).height(13.dp),
                                shape = MaterialTheme.shapes.extraSmall,
                            )
                        }
                        CpShimmerBox(
                            modifier = Modifier.size(36.dp),
                            shape = MaterialTheme.shapes.small,
                        )
                    }

                    // 歌曲项网格（2 行，列数根据屏幕宽度自适应）
                    val trackCols = CpSpacing.gridColumns(contentWidth.dp, target = 280.dp, min = 2, max = 4)
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        repeat(2) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(16.dp),
                            ) {
                                repeat(trackCols) {
                                    Row(
                                        modifier = Modifier.weight(1f),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        CpShimmerBox(
                                            modifier = Modifier.size(48.dp),
                                            shape = MaterialTheme.shapes.medium,
                                        )
                                        Column(
                                            modifier = Modifier.weight(1f),
                                            verticalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            CpShimmerBox(
                                                modifier = Modifier.fillMaxWidth(0.72f).height(14.dp),
                                                shape = MaterialTheme.shapes.extraSmall,
                                            )
                                            CpShimmerBox(
                                                modifier = Modifier.fillMaxWidth(0.42f).height(11.dp),
                                                shape = MaterialTheme.shapes.extraSmall,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // 4. 发现歌单网格
                HomeSkeletonSectionHeader(
                    titleWidth = 100.dp,
                    subtitleWidth = 160.dp,
                    hasTrailingChips = true,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    repeat(playlistColumns) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            CpShimmerBox(
                                modifier = Modifier.fillMaxWidth().aspectRatio(1f),
                                shape = MaterialTheme.shapes.medium,
                            )
                            CpShimmerBox(
                                modifier = Modifier.fillMaxWidth(0.85f).height(14.dp),
                                shape = MaterialTheme.shapes.extraSmall,
                            )
                            CpShimmerBox(
                                modifier = Modifier.fillMaxWidth(0.55f).height(11.dp),
                                shape = MaterialTheme.shapes.extraSmall,
                            )
                        }
                    }
                }

                // 5. 排行榜
                HomeSkeletonSectionHeader(
                    titleWidth = 80.dp,
                    subtitleWidth = 140.dp,
                )
                val rankingCols = if (playlistColumns >= 5) 3 else 2
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    repeat(rankingCols) {
                        CpShimmerBox(
                            modifier = Modifier.weight(1f).height(130.dp),
                            shape = MaterialTheme.shapes.medium,
                        )
                    }
                }
            }
        }
    }
}

/**
 * 移动端首页骨架屏。
 */
@Composable
fun MobileHomeSkeleton(modifier: Modifier = Modifier) {
    ScrollColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            top = CpSpacing.pageTop,
            bottom = 32.dp,
            start = CpSpacing.pageHorizontal,
            end = CpSpacing.pageHorizontal,
        ),
        verticalArrangement = Arrangement.spacedBy(CpSpacing.section),
    ) {
        // 1. 首屏编辑式「为你推荐」：眉标 + 大标题 + 右侧有机封面 + 底部随机键。
        // 用宽度比例（aspectRatio）而不是固定 dp 撑高度 —— 骨架屏也要跟着机型高度走一屏。
        Column(Modifier.fillMaxWidth()) {
            CpShimmerBox(
                modifier = Modifier.width(96.dp).height(12.dp),
                shape = MaterialTheme.shapes.extraSmall,
            )
            Spacer(Modifier.height(16.dp))
            CpShimmerBox(
                modifier = Modifier.width(190.dp).height(44.dp),
                shape = MaterialTheme.shapes.small,
            )
            Spacer(Modifier.height(28.dp))
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                CpShimmerBox(
                    modifier = Modifier.fillMaxWidth(0.70f).aspectRatio(1f),
                    shape = MaterialTheme.shapes.extraLarge,
                )
            }
            Spacer(Modifier.height(24.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    CpShimmerBox(
                        modifier = Modifier.width(54.dp).height(14.dp),
                        shape = MaterialTheme.shapes.extraSmall,
                    )
                    CpShimmerBox(
                        modifier = Modifier.width(38.dp).height(11.dp),
                        shape = MaterialTheme.shapes.extraSmall,
                    )
                }
                CpShimmerBox(
                    modifier = Modifier.width(96.dp).height(52.dp),
                    shape = MaterialTheme.shapes.large,
                )
            }
        }

        // 2. 每日推荐紧凑列表（6 行：序号 + 曲名/歌手 + 时长）
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            repeat(6) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    CpShimmerBox(
                        modifier = Modifier.width(18.dp).height(12.dp),
                        shape = MaterialTheme.shapes.extraSmall,
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        CpShimmerBox(
                            modifier = Modifier.fillMaxWidth(0.6f).height(14.dp),
                            shape = MaterialTheme.shapes.extraSmall,
                        )
                        CpShimmerBox(
                            modifier = Modifier.fillMaxWidth(0.34f).height(11.dp),
                            shape = MaterialTheme.shapes.extraSmall,
                        )
                    }
                    CpShimmerBox(
                        modifier = Modifier.width(28.dp).height(11.dp),
                        shape = MaterialTheme.shapes.extraSmall,
                    )
                }
            }
        }

        // 3. 快捷入口（4 个等宽小方块，无副标题）
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            repeat(4) {
                CpShimmerBox(
                    modifier = Modifier.weight(1f).height(84.dp),
                    shape = MaterialTheme.shapes.large,
                )
            }
        }

        // 4. 发现歌单
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            CpShimmerBox(
                modifier = Modifier.width(90.dp).height(18.dp),
                shape = MaterialTheme.shapes.extraSmall,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                repeat(3) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        CpShimmerBox(
                            modifier = Modifier.fillMaxWidth().aspectRatio(1f),
                            shape = MaterialTheme.shapes.medium,
                        )
                        CpShimmerBox(
                            modifier = Modifier.fillMaxWidth(0.85f).height(12.dp),
                            shape = MaterialTheme.shapes.extraSmall,
                        )
                    }
                }
            }
        }

        // 5. 排行榜
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            CpShimmerBox(
                modifier = Modifier.width(80.dp).height(18.dp),
                shape = MaterialTheme.shapes.extraSmall,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                repeat(2) {
                    CpShimmerBox(
                        modifier = Modifier.weight(1f).height(120.dp),
                        shape = MaterialTheme.shapes.medium,
                    )
                }
            }
        }
    }
}

@Composable
private fun HomeSkeletonSectionHeader(
    titleWidth: Dp,
    subtitleWidth: Dp? = null,
    hasTrailingChips: Boolean = false,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            CpShimmerBox(
                modifier = Modifier.width(titleWidth).height(20.dp),
                shape = MaterialTheme.shapes.extraSmall,
            )
            if (subtitleWidth != null) {
                CpShimmerBox(
                    modifier = Modifier.width(subtitleWidth).height(12.dp),
                    shape = MaterialTheme.shapes.extraSmall,
                )
            }
        }
        if (hasTrailingChips) {
            CpShimmerBox(
                modifier = Modifier.width(80.dp).height(28.dp),
                shape = MaterialTheme.shapes.small,
            )
        }
    }
}
