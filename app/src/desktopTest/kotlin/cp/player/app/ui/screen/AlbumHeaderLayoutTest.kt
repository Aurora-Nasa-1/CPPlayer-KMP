package cp.player.app.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.adaptive.ExperimentalMaterial3AdaptiveApi
import androidx.compose.material3.adaptive.navigation.rememberListDetailPaneScaffoldNavigator
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import cp.player.app.i18n.AppLanguage
import cp.player.app.i18n.CpStrings
import cp.player.app.i18n.ProvideCpStrings
import cp.player.app.ui.component.AlbumCoverThumb
import cp.player.app.ui.component.AppScaffold
import cp.player.app.ui.component.CpAdaptiveListDetailScaffold
import cp.player.app.ui.component.CpAppBarStyle
import cp.player.app.ui.component.CpSpacing
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.LazyScrollColumn
import cp.player.app.ui.component.ScrollColumn
import cp.player.app.ui.component.SongItem
import cp.player.app.ui.theme.CpTheme
import cp.player.app.ui.theme.ThemeMode
import cp.player.core.music.AlbumDetail
import cp.player.core.music.TrackSummary
import java.io.File
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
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

        val strings = CpStrings.zh
        val playBounds = onNodeWithText(strings.library.playAll).fetchSemanticsNode().boundsInRoot
        val shuffleBounds = onNodeWithContentDescription(strings.player.shuffle).fetchSemanticsNode().boundsInRoot
        val favoriteBounds = onNodeWithText(strings.album.favoriteAlbum).fetchSemanticsNode().boundsInRoot
        val queueBounds = onNodeWithContentDescription(strings.library.addToQueue).fetchSemanticsNode().boundsInRoot
        val searchBounds = onNodeWithContentDescription(strings.common.search).fetchSemanticsNode().boundsInRoot
        val downloadBounds = onNodeWithContentDescription(strings.library.downloadAll).fetchSemanticsNode().boundsInRoot
        val selectBounds = onNodeWithContentDescription(strings.library.multiSelect).fetchSemanticsNode().boundsInRoot
        val moreBounds = onNodeWithContentDescription(strings.library.more).fetchSemanticsNode().boundsInRoot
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

    @Test
    fun `compact album actions wrap without losing touch targets at large font scales`() = runComposeUiTest {
        val actions = mutableListOf<String>()
        val strings = CpStrings.en
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, fontScale = 1.5f)) {
                CpTheme(themeMode = ThemeMode.LIGHT) {
                    ProvideCpStrings(AppLanguage.ENGLISH) {
                        AlbumCompactHero(
                            detail = sampleAlbum(),
                            trackCount = 12,
                            isFavorite = false,
                            favoritePending = false,
                            onToggleFavorite = { actions += "favorite" },
                            onPlayAll = { actions += "play" },
                            onShuffle = { actions += "shuffle" },
                            onAddToQueue = { actions += "queue" },
                            onDownloadAll = { actions += "download" },
                            onMore = { actions += "more" },
                            modifier = Modifier.width(280.dp),
                        )
                    }
                }
            }
        }

        val controls = listOf(
            onNodeWithText(strings.library.playAll),
            onNodeWithContentDescription(strings.player.shuffle),
            onNodeWithText(strings.album.favoriteAlbum),
            onNodeWithText(strings.library.addToQueue),
            onNodeWithText(strings.library.downloadAll),
            onNodeWithText(strings.library.more),
        )
        // Material 按钮的可见图形小于触控区域，核对实际命中范围。
        val bounds = controls.map { it.fetchSemanticsNode().touchBoundsInRoot }
        bounds.forEachIndexed { index, rect ->
            assertTrue(rect.height >= 48 && rect.width >= 48, "Small target at $index: $rect")
            assertTrue(rect.left >= 0 && rect.right <= 280, "Overflow at $index: $rect")
            assertFalse(bounds.take(index).any { it.overlapsStrict(rect) }, "Overlapping action at $index")
        }
        controls.forEach { it.performClick() }
        assertEquals(listOf("play", "shuffle", "favorite", "queue", "download", "more"), actions)
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Test
    fun `album detail uses the expanded top bar and production actions in small windows`() {
        val album = sampleAlbum()
        val strings = CpStrings.zh
        val output = File("build/preview-tracklist").apply { mkdirs() }
        for ((width, fontScale) in listOf(320 to 1.6f, 390 to 1f)) {
            val scene = ImageComposeScene(width, 760, density = Density(1f, fontScale)) {
                CpTheme(themeMode = ThemeMode.LIGHT) {
                    ProvideCpStrings(AppLanguage.ZH_HANS) {
                        AppScaffold(
                            title = { CpText(album.name) },
                            appBarStyle = CpAppBarStyle.TwoRows,
                            containerColor = MaterialTheme.colorScheme.surface,
                            onBackPressed = {},
                            twoRowsTitle = { expanded ->
                                if (expanded) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        AlbumCoverThumb(
                                            coverUrl = null, corner = 12.dp, targetSizeDp = 56.dp,
                                            placeholderBucketPx = 256, modifier = Modifier.size(56.dp),
                                        )
                                        TrackListTitleDetails(
                                            title = album.name, status = strings.album.fallbackTitle,
                                            metadata = strings.album.albumMeta(12, "47:30"),
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                } else {
                                    CpText(album.name, maxLines = 1)
                                }
                            },
                        ) { padding ->
                            ScrollColumn(
                                modifier = Modifier.fillMaxSize().padding(padding),
                                contentPadding = PaddingValues(horizontal = 16.dp),
                            ) {
                                AlbumCompactHero(
                                    detail = album, trackCount = 12, isFavorite = false,
                                    favoritePending = false, onToggleFavorite = {}, onPlayAll = {},
                                    onShuffle = {}, onAddToQueue = {}, onDownloadAll = {},
                                    onMore = {}, onOpenArtist = {},
                                )
                                repeat(5) { index ->
                                    SongItem(
                                        track = TrackSummary(
                                            id = "test-$index", name = "第 ${index + 1} 首夜行曲目",
                                            artist = "独立乐队", album = album.name,
                                            durationMs = 210_000L, coverUrl = null,
                                        ),
                                        index = index, total = 5, onClick = {}, onOptionsClick = {},
                                        isCurrentlyPlaying = index == 1,
                                        modifier = Modifier.padding(bottom = 2.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
            try {
                val png = scene.render().encodeToData()?.bytes ?: error("PNG encoding failed")
                File(output, "album-$width.png").writeBytes(png)
                assertTrue(png.size > 8000)
            } finally {
                scene.close()
            }
        }
    }
}
