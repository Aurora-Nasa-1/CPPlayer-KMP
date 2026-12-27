package cp.player.app.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Message
import androidx.compose.material.icons.filled.DynamicFeed
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.History
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import cp.player.app.i18n.AppLanguage
import cp.player.app.i18n.ProvideCpStrings
import cp.player.app.i18n.cpStrings
import cp.player.app.readPng
import cp.player.app.ui.component.DesktopTitleBarContent
import cp.player.app.ui.component.LocalIsExpanded
import cp.player.app.ui.component.LocalWindowChromeActive
import cp.player.app.ui.component.LocalWindowImmersive
import cp.player.app.ui.component.ProvideIsExpanded
import cp.player.app.ui.component.TitleBarHeight
import cp.player.app.ui.component.TopBarAction
import cp.player.app.ui.component.desktopTitleBarLayout
import cp.player.app.ui.component.formatDurationCompact
import cp.player.app.ui.navigation.MainDestination
import cp.player.app.ui.navigation.NavShortcuts
import cp.player.app.ui.theme.CpTheme
import cp.player.app.ui.theme.ThemeMode
import cp.player.app.ui.util.DesktopShell
import cp.player.core.music.PlaylistSummary
import java.io.File
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 与首页预览共用正式桌面壳层。仅替换网络数据与 Tao 的系统窗口回调。 */
@Composable
internal fun DesktopChromePreview(
    collapsed: Boolean,
    isMacOs: Boolean = false,
    content: @Composable () -> Unit,
) {
    val s = cpStrings()
    CompositionLocalProvider(LocalInspectionMode provides true, LocalWindowChromeActive provides true) {
        Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
            val sidebar = LocalIsExpanded.current
            val tabs = listOf(HOME_TAB, SEARCH_TAB, LIBRARY_TAB)
            PreviewTitleBar(isMacOs, showSettings = sidebar)
            Row(Modifier.weight(1f)) {
                // 与 MainScreen 保持相同分支。中等宽度在导航轨显示设置，标题栏省去重复入口。
                if (!sidebar) {
                    AppNavigationRail(
                        tabs = tabs,
                        selectedTabKey = MAIN_TAB_HOME,
                        onSelect = {},
                        onOpenAccount = {},
                        expanded = !collapsed,
                        shortcuts = NavShortcuts.DEFAULT.mapNotNull { railShortcut(it, messagesAvailable = false) },
                    )
                } else {
                    DesktopSidebarPanel(
                        tabs = tabs,
                        selectedDestination = MainDestination.Home,
                        collapsed = collapsed,
                        onToggleCollapse = {},
                        onSelect = {},
                        listState = rememberLazyListState(),
                        account = { SidebarAccountCard("Mira", avatarUrl = null, onOpenAccount = {}) },
                    ) {
                        item { SidebarSectionDivider() }
                        item { SidebarNavItemRow(Icons.Outlined.FavoriteBorder, s.navigation.likedMusic, false, {}) }
                        item { SidebarNavItemRow(Icons.Outlined.FolderOpen, s.navigation.localMusic, false, {}) }
                        item { SidebarNavItemRow(Icons.Outlined.History, s.navigation.recentPlays, false, {}) }
                        item { SidebarNavItemRow(Icons.Outlined.Download, s.navigation.downloads, false, {}, badge = 12) }
                        item {
                            SidebarListeningOverviewCard(
                                formatDurationCompact(42L * 60_000, s),
                                formatDurationCompact(38L * 3_600_000, s),
                                7,
                                selected = false,
                                onClick = {},
                            )
                        }
                        item { SidebarSectionDivider() }
                        item { SidebarPlaylistsHeader(s.navigation.sectionMyPlaylists, 18, true, {}) }
                        item {
                            SidebarPlaylistRow(
                                playlist = PlaylistSummary(1L, "Sunday · 雨天的午后", null, 120, null),
                                selected = false,
                                isPlayingSource = true,
                                onClick = {},
                            )
                        }
                        item {
                            SidebarPlaylistRow(
                                playlist = PlaylistSummary(2L, "City lights on the way home", null, 42, null),
                                selected = false,
                                onClick = {},
                            )
                        }
                    }
                }
                Box(Modifier.weight(1f).fillMaxHeight()) { content() }
            }
        }
    }
}

@Composable
private fun PreviewTitleBar(
    isMacOs: Boolean,
    showSettings: Boolean = true,
    onControl: (String) -> Unit = {},
) {
    val s = cpStrings()
    val actions = listOfNotNull(
        Icons.Filled.Person to s.navigation.account,
        Icons.AutoMirrored.Filled.Message to s.navigation.messages,
        if (showSettings) Icons.Filled.Settings to s.navigation.settings else null,
        Icons.Filled.DynamicFeed to s.navigation.tabDynamic,
        Icons.Filled.PhoneAndroid to s.appearance.mobilePreview,
    ).map { (icon, label) ->
        TopBarAction(icon = { Icon(icon, label, Modifier.size(18.dp)) }, label = label, onClick = { onControl(label) })
    }
    DesktopTitleBarContent(
        title = s.navigation.tabHome,
        actions = actions,
        canGoBack = true,
        onBack = { onControl("back") },
        canGoForward = true,
        onForward = { onControl("forward") },
        onSearch = {},
        isMacOs = isMacOs,
        maximized = false,
        onClose = { onControl("close") },
        onMinimize = { onControl("minimize") },
        onZoom = { onControl("zoom") },
        onToggleMiniMode = { onControl("mini") },
        dragArea = { it },
    )
}

class DesktopChromeVisualTest {
    @Test
    fun titleAndActionsLeaveSpaceForGlobalSearch() {
        for (mac in listOf(false, true)) {
            for (actions in 1..5) {
                for (fontScale in listOf(1f, 1.3f, 1.5f, 2f)) {
                    for (width in 640..2048) {
                        val layout = desktopTitleBarLayout(width.dp, mac, actions, fontScale)
                        val search = width.dp - layout.leadingWidth - layout.trailingWidth - 12.dp
                        assertTrue(search >= 168.dp, "search=$search at width=$width mac=$mac scale=$fontScale")
                        assertTrue(layout.actionSlots in 1..actions)
                        if (width >= 1200) {
                            assertEquals(actions, layout.actionSlots)
                            assertEquals(layout.leadingWidth, layout.trailingWidth)
                        }
                    }
                }
            }
        }
    }

    @Test
    fun narrowWindowControlsAndHistoryRemainClickable() {
        val clicked = mutableListOf<String>()
        val scene = ImageComposeScene(width = 640, height = 540, density = Density(1f, 1.5f)) {
            CpTheme(themeMode = ThemeMode.LIGHT) {
                ProvideCpStrings(AppLanguage.ZH_HANS) {
                    CompositionLocalProvider(LocalInspectionMode provides true) {
                        Column(Modifier.fillMaxSize()) { PreviewTitleBar(false) { clicked += it } }
                    }
                }
            }
        }
        try {
            scene.render(0L)
            for ((i, x) in listOf(22, 58, 486, 530, 574, 618).withIndex()) {
                val at = Offset(x.toFloat(), 22f)
                val time = 100L + i * 100L
                scene.sendPointerEvent(PointerEventType.Press, at, Offset.Zero, time, PointerType.Mouse, button = PointerButton.Primary)
                scene.sendPointerEvent(PointerEventType.Release, at, Offset.Zero, time + 20, PointerType.Mouse, button = PointerButton.Primary)
                scene.render((time + 50) * 1_000_000L)
            }
            assertEquals(listOf("back", "forward", "mini", "minimize", "zoom", "close"), clicked)
        } finally {
            scene.close()
        }
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun narrowMenuRetainsActionsInTheOverflow() = runComposeUiTest {
        val clicks = mutableListOf<String>()
        setContent {
            CpTheme(themeMode = ThemeMode.DARK) {
                ProvideCpStrings(AppLanguage.ZH_HANS) {
                    CompositionLocalProvider(LocalDensity provides Density(1f), LocalInspectionMode provides true) {
                        Column(Modifier.width(640.dp).testTag("title")) {
                            PreviewTitleBar(false) { clicks += it }
                        }
                    }
                }
            }
        }
        val bar = onNodeWithTag("title")
        bar.performMouseInput { click(Offset(375f, 22f)) }
        bar.performMouseInput { click(Offset(423f, 22f)) }
        onNodeWithText("设置").performClick()
        assertEquals(listOf("账号", "设置"), clicks)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun keyboardRequestIsConsumedOnlyOnceAcrossImmersiveMode() = runComposeUiTest {
        val immersive = mutableStateOf(false)
        val original = DesktopShell.focusGlobalSearchNonce
        try {
            setContent {
                CpTheme(themeMode = ThemeMode.LIGHT) {
                    CompositionLocalProvider(
                        LocalWindowImmersive provides immersive.value,
                        LocalDensity provides Density(1f, 1.5f),
                        LocalInspectionMode provides true,
                    ) {
                        Column(Modifier.width(640.dp)) { PreviewTitleBar(false) }
                    }
                }
            }
            val field = onNode(hasSetTextAction())
            assertTrue(field.fetchSemanticsNode().boundsInRoot.width >= 168f)
            runOnIdle { DesktopShell.focusGlobalSearchNonce++ }
            field.assertIsFocused()
            runOnIdle { immersive.value = true }
            waitForIdle()
            field.assertDoesNotExist()
            runOnIdle { immersive.value = false }
            waitForIdle()
            field.assertIsNotFocused()
            runOnIdle { DesktopShell.focusGlobalSearchNonce++ }
            field.assertIsFocused()
        } finally {
            runOnIdle { DesktopShell.focusGlobalSearchNonce = original }
        }
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun collapsedRailKeepsStatisticsAndPlaylistActionsReachable() = runComposeUiTest {
        val expanded = mutableStateOf(false)
        val statsSelected = mutableStateOf(false)
        var allPlaylists = false
        setContent {
            CpTheme(themeMode = ThemeMode.DARK) {
                ProvideCpStrings(AppLanguage.ZH_HANS) {
                    val progress = if (expanded.value) 1f else 0f
                    CompositionLocalProvider(
                        LocalSidebarProgress provides progress,
                        LocalDensity provides Density(1f, 1.5f),
                    ) {
                        Column(Modifier.width(if (expanded.value) 288.dp else 96.dp)) {
                            SidebarHeader(progress) { expanded.value = !expanded.value }
                            SidebarListeningOverviewCard("38 分", "211 小时", 7, statsSelected.value) {
                                statsSelected.value = true
                            }
                            SidebarPlaylistsHeader("我的歌单", 12, true) { allPlaylists = true }
                        }
                    }
                }
            }
        }
        val stats = onNodeWithContentDescription("听歌统计")
        val bounds = stats.fetchSemanticsNode().boundsInRoot
        assertTrue(bounds.width >= 48f && bounds.height >= 48f, bounds.toString())
        stats.performClick()
        stats.assertIsSelected()
        onNodeWithContentDescription("查看全部 12 个歌单").performClick()
        assertTrue(allPlaylists)
        onNodeWithContentDescription("展开侧栏").performClick()
        onNodeWithText("听歌统计").assertIsSelected()
        onNodeWithContentDescription("收起侧栏").performClick()
        stats.assertIsSelected()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun sidebarStatisticsAndPlaylistsAnimateMonotonicallyAcrossProgress() = runComposeUiTest {
        val progressState = mutableStateOf(0f)
        setContent {
            CpTheme(themeMode = ThemeMode.DARK) {
                ProvideCpStrings(AppLanguage.ZH_HANS) {
                    val p = progressState.value
                    val width = (96f + (264f - 96f) * p).dp
                    CompositionLocalProvider(
                        LocalSidebarProgress provides p,
                        LocalSidebarExpandedWidth provides 264.dp,
                        LocalDensity provides Density(1f, 1f),
                    ) {
                        Column(Modifier.width(width)) {
                            Box(Modifier.testTag("stats")) {
                                SidebarListeningOverviewCard("38 分", "211 小时", 7, selected = false) {}
                            }
                            Box(Modifier.testTag("header-no-action")) {
                                SidebarPlaylistsHeader("我的歌单", 4, showAllAction = false) {}
                            }
                            Box(Modifier.testTag("header-with-action")) {
                                SidebarPlaylistsHeader("我的歌单", 12, showAllAction = true) {}
                            }
                        }
                    }
                }
            }
        }
        val samples = listOf(0f, 0.1f, 0.25f, 0.4f, 0.5f, 0.65f, 0.85f, 1f)
        val statsHeights = mutableListOf<Float>()
        val headerNoActionHeights = mutableListOf<Float>()
        val headerWithActionHeights = mutableListOf<Float>()
        for (p in samples) {
            runOnIdle { progressState.value = p }
            waitForIdle()
            statsHeights += onNodeWithTag("stats").fetchSemanticsNode().boundsInRoot.height
            headerNoActionHeights += onNodeWithTag("header-no-action").fetchSemanticsNode().boundsInRoot.height
            headerWithActionHeights += onNodeWithTag("header-with-action").fetchSemanticsNode().boundsInRoot.height
        }
        for (i in 1 until samples.size) {
            assertTrue(
                statsHeights[i] >= statsHeights[i - 1] - 0.5f,
                "stats height dropped between ${samples[i - 1]} and ${samples[i]}: $statsHeights",
            )
            assertTrue(
                headerNoActionHeights[i] >= headerNoActionHeights[i - 1] - 0.5f,
                "header-no-action height dropped between ${samples[i - 1]} and ${samples[i]}: $headerNoActionHeights",
            )
            assertTrue(
                abs(headerWithActionHeights[i] - headerWithActionHeights[0]) <= 1f,
                "header-with-action height jumped: $headerWithActionHeights",
            )
        }
        assertTrue(statsHeights.last() > statsHeights.first() + 20f, "stats should expand: $statsHeights")
        assertTrue(headerNoActionHeights.first() <= 1f, "header-no-action should start collapsed: $headerNoActionHeights")
        assertTrue(headerNoActionHeights.last() >= 47f, "header-no-action should reach 48dp: $headerNoActionHeights")
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun keyboardTabletCanOpenSettingsWithoutScrollingBackToTheTop() = runComposeUiTest {
        val collapsed = mutableStateOf(false)
        var taps = 0
        setContent {
            CpTheme(themeMode = ThemeMode.LIGHT) {
                ProvideCpStrings(AppLanguage.ZH_HANS) {
                    CompositionLocalProvider(
                        LocalInspectionMode provides true,
                        LocalDensity provides Density(1f, 1.5f),
                    ) {
                        Box(Modifier.size(360.dp, 320.dp)) {
                            DesktopSidebarPanel(
                                tabs = listOf(HOME_TAB, SEARCH_TAB, LIBRARY_TAB),
                                selectedDestination = MainDestination.Settings,
                                collapsed = collapsed.value,
                                onToggleCollapse = { collapsed.value = !collapsed.value },
                                onSelect = {},
                                listState = rememberLazyListState(initialFirstVisibleItemIndex = 8),
                                account = {},
                                onSettings = { taps++ },
                            ) {
                                items(22) { Box(Modifier.size(56.dp)) }
                            }
                        }
                    }
                }
            }
        }
        val expandedItem = onNodeWithText("设置").assertIsSelected()
        val bounds = expandedItem.fetchSemanticsNode().touchBoundsInRoot
        assertTrue(bounds.top >= 0f && bounds.height >= 48f && bounds.bottom <= 320f, bounds.toString())
        expandedItem.performClick()
        onNodeWithContentDescription("收起侧栏").performClick()
        onNodeWithContentDescription("设置").assertIsSelected().performClick()
        assertEquals(2, taps)
    }

    @Test
    fun renderWindowSizes() {
        render("compact", 640, 540, collapsed = true, rail = 96)
        render("collapsed", 1000, 960, collapsed = true, rail = 96, dark = true)
        render("expanded", 1280, 1024, collapsed = false, rail = 264)
        render("large-type", 1344, 1000, collapsed = false, rail = 288, density = 1.25f, scale = 1.5f, english = true)
        render("wide", 1920, 1040, collapsed = false, rail = 288, dark = true, mac = true)
        render("high-dpi", 1600, 960, collapsed = false, rail = 320, density = 2f, scale = 2f, english = true)
    }

    private fun render(
        name: String,
        width: Int,
        height: Int,
        collapsed: Boolean,
        rail: Int,
        density: Float = 1f,
        scale: Float = 1f,
        english: Boolean = false,
        dark: Boolean = false,
        mac: Boolean = false,
    ) {
        var measuredWidth = 0
        var measuredHeight = 0
        val scene = ImageComposeScene(
            width = (width * density).toInt(),
            height = (height * density).toInt(),
            density = Density(density, scale),
        ) {
            CpTheme(themeMode = if (dark) ThemeMode.DARK else ThemeMode.LIGHT) {
                ProvideCpStrings(if (english) AppLanguage.ENGLISH else AppLanguage.ZH_HANS) {
                    ProvideIsExpanded {
                        DesktopChromePreview(collapsed = collapsed, isMacOs = mac) {
                            Box(Modifier.fillMaxSize().onSizeChanged {
                                measuredWidth = it.width
                                measuredHeight = it.height
                            })
                        }
                    }
                }
            }
        }
        try {
            scene.render(0L)
            val bytes = scene.render(100_000_000L).encodeToData()?.bytes ?: error(name)
            File("build/visual/m3e/chrome-$name.png").apply {
                parentFile.mkdirs()
                writeBytes(bytes)
            }
            if (dark && !mac) {
                // 透明 Surface 和未指定内容色的 Box 会让 IconButton 继承黑色，暗色下几乎不可见。
                val shot = readPng(bytes)
                fun assertContrast(cx: Int, cy: Int) {
                    val x = (cx * density).toInt()
                    val y = (cy * density).toInt()
                    val r = (12 * density).toInt()
                    val background = Color(shot.getRGB(x - r, y - r)).luminance()
                    val foreground = (y - r..y + r).maxOf { row ->
                        (x - r..x + r).maxOf { col -> Color(shot.getRGB(col, row)).luminance() }
                    }
                    assertTrue((foreground + 0.05f) / (background + 0.05f) >= 3f, "$name icon at ($cx,$cy)")
                }
                assertContrast(22, 22)
                assertContrast(width - 193 - 24, 22)
                assertContrast(48, 76)
            }
            assertTrue(abs(measuredWidth / density - (width - rail)) <= 1f, "$name width=$measuredWidth")
            assertTrue(abs(measuredHeight / density - (height - TitleBarHeight.value)) <= 1f, "$name height=$measuredHeight")
        } finally {
            scene.close()
        }
    }
}
