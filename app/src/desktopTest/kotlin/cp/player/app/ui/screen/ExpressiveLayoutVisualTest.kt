package cp.player.app.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import cp.player.app.i18n.AppLanguage
import cp.player.app.i18n.ProvideCpStrings
import cp.player.app.i18n.cpStrings
import cp.player.app.presentation.navigation.AppNavigator
import cp.player.app.presentation.navigation.AppRoute
import cp.player.app.ui.component.LocalWindowChromeActive
import cp.player.app.ui.component.ListeningCalendar
import cp.player.app.ui.component.ListeningCalendarLegend
import cp.player.app.ui.component.MonthListeningCalendar
import cp.player.app.ui.component.SectionHeader
import cp.player.app.ui.component.SonicRingCard
import cp.player.app.ui.navigation.LocalAppNavigator
import cp.player.app.ui.theme.CpTheme
import cp.player.app.ui.theme.ThemeMode
import cp.player.core.insights.DailyAgg
import cp.player.core.insights.Insights
import cp.player.core.insights.InsightsSummary
import cp.player.app.version.AppVersion
import kotlin.test.assertTrue
import cp.player.core.insights.RankItem
import cp.player.core.music.AlbumDetail
import cp.player.core.util.localDateTimeOf
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * M3E 表现力大改的离屏出图验证：专辑 Hero 头、设置瓷砖墙、听歌概览大数字 Hero。
 * 只负责**出图核对人眼**（溢出 / 挤压 / 错位一眼可见），不测业务逻辑；
 * 断言仅是 PNG 非空，与 `TabletSettingsScreenVisualTest` 同款。
 *
 * ⚠️ 设置与听歌都走**组件级**出图：整页 `RouteDisplay` 会在 JUnit 线程上
 * 撞 `LifecycleRegistry.setCurrentState must be called on the main thread`
 * （`rememberLifecycleOwner` 初始化的线程钉死在启动线程，与本次改动无关）。
 * 组件本身（瓷砖网格 / Hero 指标 / 声环 / 日图 / 日历 / 排行行）都是
 * `internal` 或 public，用真实入口参数直接渲染即可。
 */
class ExpressiveLayoutVisualTest {

    private class MockNavigator : AppNavigator {
        override val depth: Int = 2
        override val currentKey: String? = "Visual"
        override fun push(route: AppRoute) {}
        override fun pushRoot(route: AppRoute) {}
        override fun replace(route: AppRoute) {}
        override fun replaceAll(route: AppRoute) {}
        override fun pop(): Boolean = true
        override fun popToRoot() {}
    }

    private fun render(
        fileName: String,
        width: Int,
        height: Int,
        mode: ThemeMode = ThemeMode.DARK,
        content: @Composable () -> Unit,
    ): ByteArray {
        val scene = ImageComposeScene(width = width, height = height, density = Density(1f)) {
            CpTheme(themeMode = mode) {
                ProvideCpStrings(AppLanguage.ZH_HANS) {
                    CompositionLocalProvider(
                        LocalWindowChromeActive provides false,
                        LocalAppNavigator provides MockNavigator(),
                    ) {
                        Surface(
                            modifier = Modifier.fillMaxSize(),
                            color = MaterialTheme.colorScheme.surface,
                        ) { content() }
                    }
                }
            }
        }
        return try {
            scene.render().encodeToData()?.bytes ?: error("PNG 编码失败: $fileName")
        } finally {
            scene.close()
        }
    }

    private fun save(name: String, png: ByteArray) {
        File("app/build/visual/$name.png").apply {
            parentFile?.mkdirs()
            writeBytes(png)
        }
        assertTrue(png.size > 10_000, "$name 预览不应为空，实际 ${png.size} bytes")
    }

    private fun sampleAlbum() = AlbumDetail(
        id = 1001L,
        name = "夜航与远方 · 桌面端双栏布局验证专辑与一首很长的歌名混剪",
        coverUrl = null,
        artistName = "独立乐队",
        artistId = null,
        publishTimeMs = 1_700_000_000_000L,
        company = "CP Records",
        description = "一张用于验证双栏布局下专辑头部封面、标题、发行信息与主次动作互不遮挡的测试专辑。说明本身故意写得长一些，看看面板外正文的排版与展开入口是否还站得住。",
        tracks = emptyList(),
    )

    @Test
    fun `album hero header renders narrow and wide`() {
        val album = sampleAlbum()
        val narrow = render("album-hero-narrow", 390, 760) {
            Column(Modifier.fillMaxSize().padding(16.dp)) {
                AlbumHeader(
                    detail = album, trackCount = 12, totalDurationMs = 2_880_000L, wide = false,
                    isFavorite = false, favoritePending = false,
                    onToggleFavorite = {}, onPlayAll = {}, onShuffle = {}, onAddToQueue = {},
                    onDownloadAll = {}, onToggleSearch = {}, onToggleSelection = {}, onMore = {},
                )
            }
        }
        save("album-hero-narrow-dark", narrow)
        val wide = render("album-hero-wide", 400, 760) {
            Column(Modifier.fillMaxSize().padding(16.dp)) {
                AlbumHeader(
                    detail = album, trackCount = 12, totalDurationMs = 2_880_000L, wide = true,
                    isFavorite = true, favoritePending = false,
                    onToggleFavorite = {}, onPlayAll = {}, onShuffle = {}, onAddToQueue = {},
                    onDownloadAll = {}, onToggleSearch = {}, onToggleSelection = {}, onMore = {},
                )
            }
        }
        save("album-hero-wide-dark", wide)
    }

    @Test
    fun `settings tile wall renders at phone width`() {
        // 组件级：SettingsGroupedList 的 selectedId=null 分支即单栏瓷砖墙，
        // 显式切到正式渠道（stable 且非桌面运行），确保截图里的就是非 DEBUG
        // 可见列表：take(9) 仅为截图取景，生产按同口径遍历完整过滤列表。
        val savedChannel = AppVersion.releaseChannel
        val savedRun = AppVersion.isDesktopRun
        AppVersion.releaseChannel = "stable"
        AppVersion.isDesktopRun = false
        val entries = try {
            settingsEntries(hasHardwareKeyboard = true).take(9)
        } finally {
            AppVersion.releaseChannel = savedChannel
            AppVersion.isDesktopRun = savedRun
        }
        assertTrue(entries.none { it.debugOnly }, "非 DEBUG 截图不应包含 debugOnly 入口")
        val png = render("settings-tiles", 390, 1180) {
            Column(
                Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SettingsGroupedList(entries, selectedId = null, onSelect = {})
            }
        }
        save("settings-tiles-dark", png)
        val light = render("settings-tiles-light", 390, 1180, ThemeMode.LIGHT) {
            Column(
                Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SettingsGroupedList(entries, selectedId = null, onSelect = {})
            }
        }
        save("settings-tiles-light", light)
    }

    private fun sampleSummary() = InsightsSummary(
        totalMs = 36_000_000L * 3 + 1_800_000L, // 约 30.5h
        todayMs = 7_200_000L,
        weekMs = 21_600_000L,
        monthMs = 54_000_000L,
        currentStreak = 12,
        longestStreak = 27,
        playCount = 1284,
        completedCount = 902,
        skippedCount = 156,
        uniqueTrackCount = 342,
        newTrackCount = 58,
        hourBuckets = List(24) { (it % 7 + 1) * 600_000L },
        weekdayBuckets = List(7) { (it + 2) * 900_000L },
        topArtists = listOf(
            RankItem(key = "a1", label = "五月天", playedMs = 28_000_000L, count = 312),
            RankItem(key = "a2", label = "周杰伦", playedMs = 21_000_000L, count = 268),
            RankItem(key = "a3", label = "邓紫棋", playedMs = 14_000_000L, count = 171),
            RankItem(key = "a4", label = "李荣浩", playedMs = 9_000_000L, count = 104),
            RankItem(key = "a5", label = "独立乐队", playedMs = 5_400_000L, count = 63),
        ),
        topTracks = listOf(
            RankItem(key = "t1", label = "夜航", playedMs = 9_600_000L, count = 88),
        ),
    )

    private fun sampleDaily(): List<DailyAgg> = (0 until 28).map { idx ->
        DailyAgg(
            date = "2026-11-%02d".format(28 - idx),
            playedMs = (idx % 5 + 1) * 1_800_000L,
            playCount = (idx % 9 + 3),
            uniqueTracks = (idx % 7 + 2),
            newTracks = idx % 3,
        )
    }

    @Test
    fun `insights overview hero renders narrow and wide`() {
        val summary = sampleSummary()
        val daily = sampleDaily()
        fun overview(width: Int, height: Int, mode: ThemeMode, name: String) {
            val png = render(name, width, height, mode) {
                // 组件级直拼概览纵列（与 InsightsScreen.overviewTab 同顺序、同组件）：
                // Hero 大数字 → 声环 → 日图 → 日历 → 歌手名次行。
                // 整页 InsightsScreen 会走 AppModel 单例 + RouteDisplay 生命周期，测试线程装不起来。
                val strings = cpStrings()
                val scale = remember(daily) { Insights.heatScaleOf(daily, "2026-11-28") }
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    item { InsightsHeroMetrics(summary, strings) }
                    item { Spacer(Modifier.height(8.dp)) }
                    item { SonicRingCard(summary = summary, strings = strings) }
                    item { CpListeningDayChart(daily = daily, strings = strings) }
                    item {
                        SectionHeader(
                            title = strings.insights.calendarTitle,
                            supportingText = strings.insights.calendarNote,
                        )
                    }
                    item {
                        InsightCard {
                            BoxWithConstraints(Modifier.fillMaxWidth()) {
                                if (width >= 600) {
                                    val gap = 3.dp
                                    val cell = ((maxWidth - gap * 52) / 53).coerceIn(5.dp, 16.dp)
                                    ListeningCalendar(
                                        daily = daily, scale = scale, todayKey = "2026-11-28",
                                        classicGreen = false, cellSize = cell, gap = gap,
                                        modifier = Modifier.align(Alignment.TopCenter),
                                        onDayClick = {},
                                    )
                                } else {
                                    val now = remember { localDateTimeOf(cp.player.core.util.currentTimeMillis()) }
                                    MonthListeningCalendar(
                                        daily = daily, scale = scale, year = now.year, month = now.month,
                                        todayKey = "2026-11-28", classicGreen = false, onDayClick = {},
                                    )
                                }
                            }
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                ListeningCalendarLegend(classicGreen = false)
                            }
                        }
                    }
                    item {
                        SectionHeader(
                            title = strings.insights.topArtistsTitle,
                            supportingText = strings.insights.rankedByPlayTime,
                        )
                    }
                    item {
                        InsightCard(spacing = 8.dp) {
                            summary.topArtists.forEachIndexed { index, artist ->
                                RankRowExpressive(index + 1, artist, summary.topArtists.first().playedMs, strings)
                            }
                        }
                    }
                }
            }
            save(name, png)
        }
        overview(390, 1280, ThemeMode.DARK, "insights-narrow-dark")
        overview(900, 1280, ThemeMode.DARK, "insights-wide-dark")
        overview(390, 1280, ThemeMode.LIGHT, "insights-narrow-light")
    }
}
