package cp.player.app.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import cp.player.app.i18n.AppLanguage
import cp.player.app.i18n.ProvideCpStrings
import cp.player.app.i18n.cpStrings
import cp.player.app.presentation.SocialAvailability
import cp.player.app.presentation.SocialNavigation
import cp.player.app.ui.component.ContentWidth
import cp.player.app.ui.component.LocalContentLayout
import cp.player.app.ui.component.LocalMainBottomBarActive
import cp.player.app.ui.component.LocalMobileTabChrome
import cp.player.app.ui.component.LocalWindowChromeActive
import cp.player.app.ui.component.MobileTabChrome
import cp.player.app.ui.component.MobileTabScaffold
import cp.player.app.ui.component.ProvideIsExpanded
import cp.player.app.ui.component.contentLayout
import cp.player.app.ui.model.HomeUiState
import cp.player.app.ui.theme.BottomBarStyle
import cp.player.app.ui.theme.CpTheme
import cp.player.app.ui.theme.ThemeMode
import cp.player.app.ui.theme.cpPageSurface
import cp.player.core.music.TrackSummary
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 使用正式的首页布局、窗口尺寸类、短导航栏和宽轨。内容来自离线固定样本。 */
class AdaptiveMusicVisualTest {
    private val tracks = listOf(
        TrackSummary("d1", "风穿过月台", "白昼观测站", null, null, 228_000L),
        TrackSummary("d2", "沿海公路的第七个弯道", "蓝色时刻", null, null, 172_000L),
        TrackSummary("d3", "Night Ferry", "Low Tide Quartet", null, null, 262_000L),
        TrackSummary("d4", "琥珀色的八月", "星期六的琴房", null, null, 231_000L),
    )
    private val actions = HomeActions(
        onRefresh = {}, onPlaylistSourceChange = {}, onNewSongRegionChange = {},
        onBannerClick = {}, onOpenPlaylist = {}, onOpenRanking = {}, onOpenAlbum = {},
        onOpenArtist = {}, onOpenDaily = {}, onPlayPersonalFm = {},
        onOpenIntelligence = {}, onRecentTrackClick = { _, _ -> }, onRecentPlayAll = {},
        onOpenRecentPlays = {}, onNewSongPlay = { _, _ -> }, onTrackOptions = {}, onOpenPlayer = {},
    )

    @Test
    fun tabletTabsPreserveSearchAndRespectSocialVisibility() {
        val social = SocialNavigation(
            feed = SocialAvailability.Available,
            inbox = SocialAvailability.Available,
            replaceSearch = false,
            hideDynamic = false,
            hideMessages = false,
        )
        val coreTabs = listOf(HOME_TAB, SEARCH_TAB, LIBRARY_TAB)
        assertEquals(coreTabs, mainTabsForWindow(false, social))
        assertEquals(listOf(HOME_TAB, SEARCH_TAB, DYNAMIC_TAB, LIBRARY_TAB), mainTabsForWindow(true, social))
        for (tablet in listOf(true, false)) {
            assertEquals(coreTabs, mainTabsForWindow(tablet, social.copy(hideDynamic = true, replaceSearch = true)))
            assertEquals(listOf(HOME_TAB, DYNAMIC_TAB, LIBRARY_TAB), mainTabsForWindow(tablet, social.copy(replaceSearch = true)))
        }
    }

    @Test
    fun contentBreakpointsUseAvailableDpAndTypography() {
        for ((width, expected) in listOf(
            320 to ContentWidth.Compact, 599 to ContentWidth.Compact, 600 to ContentWidth.Medium,
            839 to ContentWidth.Medium, 840 to ContentWidth.Expanded, 1199 to ContentWidth.Expanded,
            1200 to ContentWidth.Large, 1599 to ContentWidth.Large, 1600 to ContentWidth.ExtraLarge,
        )) {
            assertEquals(expected, contentLayout(width.dp, 800.dp, 1f).width)
        }
        assertFalse(contentLayout(840.dp - 240.dp, 820.dp, 1f).allowDetailPane)
        assertTrue(contentLayout(840.dp, 820.dp, 1f).allowDetailPane)
        assertFalse(contentLayout(850.dp, 820.dp, 2f).allowDetailPane)
        assertTrue(contentLayout(740.dp, 479.dp, 1f).short)
        assertFalse(contentLayout(740.dp, 480.dp, 1f).short)
        assertFalse(showListeningPane(799.dp, 1f))
        assertTrue(showListeningPane(800.dp, 1f))
        assertFalse(showListeningPane(940.dp, 2f))
        assertEquals(2, shortcutColumns(288.dp, 4, 1f))
        assertEquals(1, shortcutColumns(288.dp, 4, 2f))
        assertEquals(4, shortcutColumns(980.dp, 4, 1f))
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun allDestinationsAreReachableInBothBarStyles() = runComposeUiTest {
        val tabs = listOf(HOME_TAB, SEARCH_TAB, DYNAMIC_TAB, LIBRARY_TAB)
        val labels = mutableListOf<String>()
        val taps = mutableListOf<String>()
        val compact = mutableStateOf(false)
        val style = mutableStateOf(BottomBarStyle.FULL_WIDTH)
        val selected = mutableStateOf(MAIN_TAB_HOME)
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f, 1.5f)) {
                CpTheme(themeMode = ThemeMode.DARK) {
                    val navigation = cpStrings().navigation
                    labels.clear()
                    labels.addAll(tabs.map { it.labelOf(navigation) })
                    Column(Modifier.width(320.dp)) {
                        DestinationBar(
                            tabs = tabs, selectedTabKey = selected.value,
                            onSelect = { selected.value = it; taps.add(it) },
                            style = style.value, compact = compact.value, cornerRadiusDp = 32,
                        )
                    }
                }
            }
        }
        for (variant in BottomBarStyle.entries) {
            for (iconsOnly in listOf(false, true)) {
                runOnIdle { style.value = variant; compact.value = iconsOnly }
                waitForIdle()
                var right = 0f
                labels.toList().forEachIndexed { index, label ->
                    val tab = if (iconsOnly) onNodeWithContentDescription(label) else onNodeWithText(label)
                    val bounds = tab.fetchSemanticsNode().boundsInRoot
                    assertTrue(bounds.width >= 48 && bounds.height >= 48, "$label $bounds")
                    assertTrue(bounds.left >= right && bounds.right <= 320, "$label $bounds")
                    right = bounds.right
                    tab.performClick()
                    tab.assertIsSelected()
                    assertEquals(tabs[index].key, taps.last())
                }
            }
        }
        assertEquals(16, taps.size)
    }

    @Test
    fun compactAndLandscapeHome() {
        render("compact-320", 320, 568)
        render("compact-large-text", 320, 568, density = 2f, fontScale = 2f)
        render("phone", 412, 892, density = 2.625f)
        render("phone-dark", 390, 844, dark = true)
        render("phone-local", 360, 720, local = true)
        render("phone-large-type", 360, 800, fontScale = 2f, english = true)
        render("landscape", 740, 360, dark = true)
    }

    @Test
    fun tabletAndDesktopHome() {
        render("medium-expanded-rail", 600, 900, expandedRail = true)
        render("tablet", 840, 980)
        render("tablet-large-type", 1024, 768, expandedRail = true, fontScale = 1.5f)
        render("desktop-narrow", 640, 540, desktop = true)
        render("desktop", 1320, 860, desktop = true)
        render("desktop-dark", 1440, 900, dark = true, desktop = true)
        render("desktop-1440p", 2048, 1152, density = 1.25f, desktop = true)
        render("desktop-4k", 1920, 1080, density = 2f, dark = true, desktop = true)
        render("desktop-local", 1180, 768, desktop = true, local = true)
        render("wide", 2200, 900, dark = true, desktop = true, english = true)
    }

    private fun render(
        name: String,
        width: Int,
        height: Int,
        density: Float = 1f,
        fontScale: Float = 1f,
        dark: Boolean = false,
        local: Boolean = false,
        desktop: Boolean = false,
        expandedRail: Boolean = false,
        english: Boolean = false,
    ) {
        val tabs = listOf(HOME_TAB, SEARCH_TAB, LIBRARY_TAB)
        val state = HomeUiState(
            dailySongs = if (local) emptyList() else tracks,
            loading = false, dailyLoaded = true,
        )
        val recent = if (local) emptyList() else tracks.reversed()
        var barHeight = 0
        var contentWidth = 0
        val scene = ImageComposeScene(
            width = (width * density).toInt(),
            height = (height * density).toInt(),
            density = Density(density, fontScale),
        ) {
            CpTheme(themeMode = if (dark) ThemeMode.DARK else ThemeMode.LIGHT) {
                ProvideCpStrings(if (english) AppLanguage.ENGLISH else AppLanguage.ZH_HANS) {
                    ProvideIsExpanded {
                        val phone = width < 600
                        val chrome = remember { MobileTabChrome({}, {}, {}, {}, {}) }
                        CompositionLocalProvider(
                            LocalInspectionMode provides true,
                            LocalWindowChromeActive provides desktop,
                            LocalMainBottomBarActive provides phone,
                            LocalMobileTabChrome provides if (phone) chrome else null,
                        ) {
                            val bodyWithRail: @Composable () -> Unit = {
                                Row(Modifier.fillMaxSize().background(cpPageSurface())) {
                                    if (!phone && !desktop) {
                                        AppNavigationRail(
                                            tabs, MAIN_TAB_HOME, onSelect = {}, expanded = expandedRail,
                                            onOpenAccount = {}, shortcuts = listOfNotNull(railShortcut("recent", true)),
                                        )
                                    }
                                    Column(Modifier.weight(1f).fillMaxHeight()) {
                                        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().onSizeChanged { contentWidth = it.width }) {
                                            val layout = contentLayout(maxWidth, maxHeight, LocalDensity.current.fontScale)
                                            CompositionLocalProvider(LocalContentLayout provides layout) {
                                                if (layout.useWideFeed) {
                                                    DesktopHomeLayout(
                                                        state, local, recent, tracks[2].id, true,
                                                        remember { mutableStateOf(NowPlayingSnapshot(if (local) null else tracks[2], !local, 72_000L, 262_000L)) },
                                                        actions,
                                                    )
                                                } else {
                                                    val body: @Composable () -> Unit = { MobileHomeLayout(state, local, recent, actions) }
                                                    if (phone) MobileTabScaffold(homeTimeGreeting(), content = body) else body()
                                                }
                                            }
                                        }
                                        if (phone) {
                                            DestinationBar(
                                                tabs, MAIN_TAB_HOME, {}, BottomBarStyle.FULL_WIDTH, false, 0,
                                                onHeightChanged = { barHeight = it },
                                            )
                                        }
                                    }
                                }
                            }
                            if (desktop) {
                                DesktopChromePreview(collapsed = width < 1200, content = bodyWithRail)
                            } else {
                                bodyWithRail()
                            }
                        }
                    }
                }
            }
        }
        try {
            val bytes = scene.render().encodeToData()?.bytes ?: error(name)
            val file = File("build/visual/m3e/$name.png")
            file.parentFile.mkdirs()
            file.writeBytes(bytes)
            assertTrue(contentWidth >= 320 * density - 1, "$name content=$contentWidth")
            if (width < 600) assertTrue(barHeight / density in 63f..112f, "$name bar=$barHeight")
            assertTrue(bytes.size > 5_000, "$name did not render enough content")
        } finally {
            scene.close()
        }
    }
}
