package cp.player.app.ui.screen

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.navigation.rememberListDetailPaneScaffoldNavigator
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.Density
import cp.player.app.i18n.AppLanguage
import cp.player.app.i18n.ProvideCpStrings
import cp.player.app.ui.component.CpAdaptiveListDetailScaffold
import cp.player.app.ui.component.CpSpacing
import cp.player.app.ui.component.LazyScrollColumn
import cp.player.app.ui.theme.CpTheme
import cp.player.app.ui.theme.ThemeMode
import cp.player.core.music.AlbumDetail
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class, ExperimentalMaterial3AdaptiveApi::class)
class AlbumHeaderLayoutTest {

    private fun sampleAlbum() = AlbumDetail(
        id = 1001L,
        name = "夜航与远方 · 桌面端双栏布局验证专辑",
        coverUrl = null,
        artistName = "独立乐队",
        artistId = null,
        publishTimeMs = 1_700_000_000_000L,
        company = "CP Records",
        description = "一张用于验证桌面双栏模式下专辑头部封面、标题、元数据药丸、拆分播放按钮与次级操作流式换行互不遮挡的测试专辑。",
        tracks = emptyList(),
    )

    private fun Rect.overlapsStrict(other: Rect): Boolean {
        val horizontalOverlap = left < other.right - 0.5f && right > other.left + 0.5f
        val verticalOverlap = top < other.bottom - 0.5f && bottom > other.top + 0.5f
        return horizontalOverlap && verticalOverlap
    }

    @Test
    fun `desktop two-pane album header actions do not overlap`() = runComposeUiTest {
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                CpTheme(themeMode = ThemeMode.DARK) {
                    ProvideCpStrings(AppLanguage.ZH_HANS) {
                        Surface(
                            modifier = Modifier.fillMaxSize(),
                            color = MaterialTheme.colorScheme.surface,
                        ) {
                            val navigator = rememberListDetailPaneScaffoldNavigator<Unit>()
                            CpAdaptiveListDetailScaffold(
                                navigator = navigator,
                                listPane = { isDetailVisible ->
                                    LazyScrollColumn(
                                        modifier = Modifier.fillMaxSize(),
                                        contentPadding = PaddingValues(
                                            start = CpSpacing.pageHorizontal,
                                            end = CpSpacing.pageHorizontal,
                                            bottom = CpSpacing.formBottomInset,
                                        ),
                                    ) {
                                        item {
                                            AlbumHeader(
                                                detail = sampleAlbum(),
                                                trackCount = 12,
                                                totalDurationMs = 2_880_000L,
                                                wide = isDetailVisible,
                                                isFavorite = false,
                                                favoritePending = false,
                                                onToggleFavorite = {},
                                                onPlayAll = {},
                                                onShuffle = {},
                                                onAddToQueue = {},
                                                onDownloadAll = {},
                                                onToggleSearch = {},
                                                onToggleSelection = {},
                                                onMore = {},
                                                onOpenArtist = {},
                                            )
                                        }
                                    }
                                },
                                detailPane = {},
                            )
                        }
                    }
                }
            }
        }

        val playBounds = onNodeWithText("全部播放").fetchSemanticsNode().boundsInRoot
        val shuffleBounds = onNodeWithContentDescription("随机播放").fetchSemanticsNode().boundsInRoot
        val favoriteBounds = onNodeWithText("收藏专辑").fetchSemanticsNode().boundsInRoot
        val queueBounds = onNodeWithContentDescription("添加到队列").fetchSemanticsNode().boundsInRoot
        val searchBounds = onNodeWithContentDescription("搜索").fetchSemanticsNode().boundsInRoot
        val downloadBounds = onNodeWithContentDescription("下载全部").fetchSemanticsNode().boundsInRoot
        val selectBounds = onNodeWithContentDescription("多选").fetchSemanticsNode().boundsInRoot
        val moreBounds = onNodeWithContentDescription("更多").fetchSemanticsNode().boundsInRoot
        val artistBounds = onNodeWithText("独立乐队", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val releaseBounds = onNodeWithText("CP Records", substring = true, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot

        assertTrue(
            abs(artistBounds.top - releaseBounds.top) <= 1f &&
                abs(artistBounds.bottom - releaseBounds.bottom) <= 1f,
            "歌手($artistBounds) 与发行信息($releaseBounds) 应在同一水平线上齐平",
        )
        assertTrue(
            abs(favoriteBounds.top - queueBounds.top) <= 1f &&
                abs(favoriteBounds.bottom - queueBounds.bottom) <= 1f,
            "「收藏专辑」($favoriteBounds) 与「添加到队列」($queueBounds) 应在同一水平线上齐平",
        )

        val allBounds = listOf(
            "全部播放" to playBounds,
            "随机播放" to shuffleBounds,
            "收藏专辑" to favoriteBounds,
            "添加到队列" to queueBounds,
            "搜索" to searchBounds,
            "下载全部" to downloadBounds,
            "多选" to selectBounds,
            "更多" to moreBounds,
        )

        for (i in allBounds.indices) {
            for (j in i + 1 until allBounds.size) {
                val (nameA, rectA) = allBounds[i]
                val (nameB, rectB) = allBounds[j]
                assertFalse(
                    rectA.overlapsStrict(rectB),
                    "按钮「$nameA」($rectA) 与「$nameB」($rectB) 发生重叠",
                )
            }
        }
    }

    @Test
    fun `mobile album compact hero aligns artist and release pills and hides track meta`() = runComposeUiTest {
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                CpTheme(themeMode = ThemeMode.DARK) {
                    ProvideCpStrings(AppLanguage.ZH_HANS) {
                        Surface(
                            modifier = Modifier.fillMaxSize(),
                            color = MaterialTheme.colorScheme.surface,
                        ) {
                            AlbumCompactHero(
                                detail = sampleAlbum(),
                                trackCount = 12,
                                isFavorite = false,
                                favoritePending = false,
                                onToggleFavorite = {},
                                onPlayAll = {},
                                onShuffle = {},
                                onAddToQueue = {},
                                onDownloadAll = {},
                                onMore = {},
                                onOpenArtist = {},
                            )
                        }
                    }
                }
            }
        }

        val artistBounds = onNodeWithText("独立乐队", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val releaseBounds = onNodeWithText("CP Records", substring = true, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot

        assertTrue(
            abs(artistBounds.top - releaseBounds.top) <= 1f &&
                abs(artistBounds.bottom - releaseBounds.bottom) <= 1f,
            "手机端歌手($artistBounds) 与发行信息($releaseBounds) 应在同一水平线上齐平",
        )
        onNodeWithText("12 首", substring = true).assertDoesNotExist()
    }
}
