package cp.player.app.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import cp.player.app.i18n.AppLanguage
import cp.player.app.i18n.ProvideCpStrings
import cp.player.app.i18n.cpStrings
import cp.player.app.repository.HotSearch
import cp.player.app.repository.SearchType
import cp.player.app.ui.component.ContentLayout
import cp.player.app.ui.component.CpSearchField
import cp.player.app.ui.component.CpSearchSuggestionPanel
import cp.player.app.ui.component.CpSpacing
import cp.player.app.ui.component.LocalContentLayout
import cp.player.app.ui.component.contentLayout
import cp.player.app.ui.theme.CpTheme
import cp.player.app.ui.theme.ThemeMode
import cp.player.app.ui.theme.cpPageSurface
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LibrarySearchAdaptiveTest {
    @Test
    fun columnThresholdsRespectAvailableWidthAndFontScale() {
        assertEquals(1, libraryCoverColumns(263.dp, 1f))
        assertEquals(2, libraryCoverColumns(264.dp, 1f))
        assertEquals(1, libraryCoverColumns(358.dp, 1.5f))
        assertEquals(7, libraryCoverColumns(1336.dp, 1f))
        assertEquals(1, libraryEntryColumns(288.dp, 1.6f, 4))
        assertEquals(2, libraryEntryColumns(358.dp, 1f, 4))
        assertEquals(3, libraryEntryColumns(560.dp, 1f, 3))
        assertEquals(4, libraryEntryColumns(720.dp, 1f, 4))
        assertEquals(2, libraryEntryColumns(1040.dp, 1f, 2))
        assertEquals(1, localCategoryColumns(288.dp, 1.6f))
        assertEquals(2, localCategoryColumns(288.dp, 1f))
        assertEquals(3, localCategoryColumns(720.dp, 1f))
        assertEquals(6, localCategoryColumns(1040.dp, 1f))
    }

    @Test
    fun discoveryHeaderCountMatchesVisibleSections() {
        assertEquals(1, searchDiscoveryHeaderCount(history = false, hot = false))
        assertEquals(2, searchDiscoveryHeaderCount(history = false, hot = true))
        assertEquals(2, searchDiscoveryHeaderCount(history = true, hot = false))
        assertEquals(3, searchDiscoveryHeaderCount(history = true, hot = true))
    }

    private fun render(
        name: String,
        width: Int,
        height: Int,
        density: Int = 1,
        font: Float = 1f,
        language: AppLanguage = AppLanguage.ZH_HANS,
        theme: ThemeMode = ThemeMode.LIGHT,
        content: @Composable (ContentLayout) -> Unit,
    ) {
        val room = contentLayout(width.dp, height.dp, font)
        val scene = ImageComposeScene(
            width = width * density,
            height = height * density,
            density = Density(density.toFloat(), font),
        ) {
            CpTheme(themeMode = theme) {
                ProvideCpStrings(language) {
                    CompositionLocalProvider(LocalInspectionMode provides true, LocalContentLayout provides room) {
                        Box(Modifier.fillMaxSize().background(cpPageSurface()), contentAlignment = Alignment.TopCenter) {
                            content(room)
                        }
                    }
                }
            }
        }
        try {
            repeat(3) { scene.render() }
            val image = scene.render()
            assertEquals(width * density, image.width)
            assertEquals(height * density, image.height)
            val png = image.encodeToData()?.bytes ?: error("PNG encoding failed")
            assertTrue(png.size > 3000, "No visible UI in $name")
            File("build/adaptive/$name.png").apply { parentFile.mkdirs() }.writeBytes(png)
        } finally {
            scene.close()
        }
    }

    @Test
    fun libraryToolbarAtLargeTypeRemainsReachable() {
        var occupied = 0
        render("library-320-en-large", 320, 736, font = 1.6f, language = AppLanguage.ENGLISH) { room ->
            Column(Modifier.fillMaxWidth().padding(room.sidePadding)) {
                LibraryCollectionToolbar(
                    selectedTab = 1,
                    playlists = 123,
                    albums = 42,
                    gridView = true,
                    onGridViewChange = {},
                    onSelectTab = {},
                    onSearch = {},
                    onImport = {},
                    onCreatePlaylist = {},
                    modifier = Modifier.onSizeChanged { occupied = it.height },
                )
                LibraryProfileHero(
                    LibraryProfileUi("Good evening", cpStrings().account.notLoggedIn, "Sign in to sync your music", null) {},
                    LibraryOverview(12, 2388, 628, 101),
                    compact = true,
                    modifier = Modifier.padding(top = 16.dp),
                )
            }
        }
        assertTrue(occupied in 144..324, "Toolbar clipped or occupying too much height: $occupied")
    }

    @Test
    fun localLibraryControlsLeaveAUsableListOnShortWindows() {
        listOf(320, 740).forEach { width ->
            var available = 0
            var actionHeight = 0f
            render("local-library-$width-short", width, 276, theme = ThemeMode.DARK) { room ->
                val s = cpStrings()
                LocalLibraryFrame(
                    hasActions = true,
                    toolbar = {
                        CpSearchField(
                            query = "", onQueryChange = {}, onSubmit = {},
                            placeholder = s.downloads.librarySearchHint,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = room.sidePadding),
                        )
                    },
                    tabs = {
                        LocalLibrarySubTabs(
                            selected = 5, songCount = 128, albumCount = 28, artistCount = 38,
                            favoriteCount = 10, playlistCount = 8, folderCount = 9, strings = s,
                            onSelect = {},
                        )
                    },
                    actions = {
                        val utility = LocalQuickActionEmphasis.UTILITY
                        LocalLibraryQuickActions(
                            actions = listOf(
                                LocalLibraryQuickAction(s.downloads.playAll, Icons.Filled.PlayArrow, {}),
                                LocalLibraryQuickAction(s.downloads.shuffleAll, Icons.Filled.Shuffle, {}),
                                LocalLibraryQuickAction(s.downloads.scanDevice, Icons.Filled.Refresh, {}, emphasis = utility),
                                LocalLibraryQuickAction(s.downloads.importFolder, Icons.Filled.FolderOpen, {}, emphasis = utility),
                            ),
                            modifier = Modifier.padding(horizontal = room.sidePadding)
                                .onGloballyPositioned { actionHeight = it.boundsInRoot().height },
                            compactNarrow = true,
                        )
                    },
                ) {
                    LocalSectionHeader(s.downloads.tabFolders, 9)
                    Box(Modifier.fillMaxWidth().weight(1f).onSizeChanged { available = it.height })
                }
            }
            assertTrue(actionHeight >= 48f, "Playback controls cropped at $width dp: $actionHeight")
            assertTrue(available >= 88, "No space for songs or folders at $width dp: $available")
        }
    }

    @Test
    fun landscapeSearchLeavesRoomForKeyboardNavigation() {
        var filters = 0
        var suggestions = 0
        render("search-568-landscape", 568, 238, font = 1.4f, language = AppLanguage.ENGLISH, theme = ThemeMode.DARK) { room ->
            Column(Modifier.fillMaxSize().padding(horizontal = room.sidePadding)) {
                CpSearchField("Live", {}, {}, modifier = Modifier.fillMaxWidth())
                SearchFilters(
                    aiMode = false, deep = false, searchType = SearchType.PLAYLIST,
                    showType = true, short = room.short, onAiMode = {}, onDeepMode = {}, onType = {},
                    modifier = Modifier.fillMaxWidth().onSizeChanged { filters = it.height },
                )
                CpSearchSuggestionPanel(
                    suggestions = List(10) { "Live session ${it + 1}" },
                    highlightedIndex = 9,
                    onPick = {},
                    modifier = Modifier.fillMaxWidth().onSizeChanged { suggestions = it.height },
                )
            }
        }
        assertTrue(filters in 48..72, "Landscape filters must fit one row: $filters")
        assertTrue(suggestions in 96..134, "Suggestion list must stay within the remaining viewport: $suggestions")
    }

    @Test
    fun discoveryAtPhoneTabletAndWideWindowSizes() {
        listOf(360 to 800, 720 to 960, 1440 to 900).forEach { (width, height) ->
            render(
                name = "search-$width",
                width = width, height = height,
                density = if (width == 360) 2 else 1,
                theme = if (width == 720) ThemeMode.DARK else ThemeMode.LIGHT,
            ) { room ->
                Column(
                    Modifier.widthIn(max = SearchPageMaxWidth).fillMaxSize().padding(top = room.topPadding),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    CpSearchField(
                        query = "", onQueryChange = {}, onSubmit = {},
                        modifier = Modifier.widthIn(max = CpSpacing.formMaxWidth)
                            .fillMaxWidth().padding(horizontal = room.sidePadding),
                    )
                    SearchFilters(
                        aiMode = false, deep = false, searchType = SearchType.SONG,
                        showType = false, short = room.short, onAiMode = {}, onDeepMode = {}, onType = {},
                        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    )
                    LazyColumn(
                        contentPadding = PaddingValues(horizontal = room.sidePadding),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        searchDiscoveryItems(
                            history = listOf("夏夜", "轻音乐", "Acoustic sessions", "雨声", "专注"),
                            hotSearches = listOf(HotSearch("午后", "适合一个人的周末"), HotSearch("夜航"), HotSearch("夜航")),
                            historyExpanded = false,
                            compactGenre = !room.useWideFeed,
                            onSelectKeyword = {}, onHistoryExpandedChange = {}, onRequestClearHistory = {},
                        )
                    }
                }
            }
        }
    }
}
