package cp.player.app.ui.screen

import cp.player.app.i18n.CpStringsEn
import cp.player.app.i18n.CpStringsZh
import cp.player.app.version.AppVersion
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * [settingsEntries] 的不变量。
 *
 * 这份注册表是设置树的**唯一声明**（根列表 / 桌面左栏 / 详情渲染全部由它驱动），
 * 单测确保各分支结构与渠道过滤的一致性，防止配置漂移。
 *
 * 隔离：`settingsEntries()` 只读 `isAndroidPlatform()`（desktopTest 下为 false）、
 * `AppVersion.releaseChannel`（本文件内显式设置并恢复，不碰磁盘）
 * 与各 Screen 的构造函数，不碰 Compose 运行时。
 */
class SettingsRegistryTest {

    /** 临时切换发布渠道（debugOnly 入口的可见性由它决定），结束后原样恢复。 */
    private fun withReleaseChannel(channel: String, block: () -> Unit) {
        val saved = AppVersion.releaseChannel
        val savedRun = AppVersion.isDesktopRun
        AppVersion.releaseChannel = channel
        AppVersion.isDesktopRun = channel != "stable"
        try {
            block()
        } finally {
            AppVersion.releaseChannel = saved
            AppVersion.isDesktopRun = savedRun
        }
    }

    @Test
    fun `entry ids are unique`() {
        withReleaseChannel("debug") {
            val ids = settingsEntries().map { it.id }
            assertEquals(
                ids.size,
                ids.toSet().size,
                "设置项 id 必须唯一（桌面左栏选中态与将来的搜索都靠它）：$ids",
            )
        }
    }

    @Test
    fun `every entry is searchable`() {
        //
        // 这里原来是「缺标题 / 缺副标题」检查。**已删除，不要加回来**：
        // `titleOf` / `subtitleOf` 指向 [CpStrings] 的成员，而两份实现都实现同一个接口 ——
        // 漏一条、《英文》那份就编译不过。已经是编译期保证的事，不用再买运行时保险。
        //
        // 保留的是**编译期兜不住**的那一项：`keywords` 是手写的 list，漏写不会报错、
        // 只会让设置页搜索在这个入口上永远搜不到。
        //
        withReleaseChannel("debug") {
            settingsEntries().forEach { entry ->
                assertTrue(
                    entry.keywords.isNotEmpty(),
                    "id=${entry.id} 缺搜索关键词 —— 设置页搜索在这个入口上永远搜不到",
                )
            }
        }
    }

    @Test
    fun `groups are contiguous`() {
        // 同一分组的项必须连在一起。一旦交错，页面会渲染出两个同名分组标题。
        withReleaseChannel("debug") {
            val seen = mutableSetOf<SettingsGroup>()
            var previous: SettingsGroup? = null
            settingsEntries().forEach { entry ->
                if (entry.group != previous) {
                    assertTrue(
                        seen.add(entry.group),
                        "分组 ${entry.group} 被拆成了不连续的两段 —— 会渲染出两个同名分组标题",
                    )
                    previous = entry.group
                }
            }
        }
    }

    @Test
    fun `no two entries share a destination screen`() {
        withReleaseChannel("debug") {
            val classes = settingsEntries().map { it.screen(null)::class }
            assertEquals(
                classes.size,
                classes.toSet().size,
                "两个入口指向了同一个页面（合并设置项时最容易漏掉的一步）：$classes",
            )
        }
    }

    @Test
    fun `group contents match the agreed information architecture`() {
        // 快照测试：把「商定好的信息架构」钉死（在 debug 渠道下看全量）。
        // 改这里的失败是在问「这是一次有意的 IA 变更吗？」—— 而不是在说代码坏了。
        withReleaseChannel("debug") {
            val byGroup = settingsEntries().groupBy { it.group }
            assertEquals(
                listOf(
                    "appearance", "playback", "storage", "shortcuts",
                ),
                byGroup[SettingsGroup.ESSENTIAL]?.map { it.id },
                "「常用」组的内容或顺序变了",
            )
            assertEquals(
                // AI 入口受 A2UI_ENTRY_ENABLED 控制；关时本组只剩三项。
                // 顺序即渲染顺序：注册表按分组 ordinal 稳定排序，`scrobble` 的
                // 定义留在连接区文件段落里，但渲染时归到本组末尾。
                listOf("account", "plugins") +
                    if (cp.player.app.ui.a2ui.A2UI_ENTRY_ENABLED) listOf("ai_settings") else emptyList<String>() +
                    listOf("scrobble"),
                byGroup[SettingsGroup.ACCOUNT_PROVIDER]?.map { it.id },
                "「账号与同步」组的内容或顺序变了",
            )
            assertEquals(
                // ⚠️ `standby`（局域网设备）与 `msg_notify`（私信通知）是同一件事的两面
                // （桌面端只有常驻托盘才收得到通知），所以紧挨着。
                // `external_access` 是唯一的对外服务入口（2026-10-10 合并自
                // `stream_output` + `integration`，两者共用同一份 LocalServerConfig）。
                listOf("external_access") +
                    if (cp.player.app.platform.isAndroidPlatform()) listOf("lyric_push") else emptyList<String>() +
                    listOf("standby", "msg_notify"),
                byGroup[SettingsGroup.CONNECTIVITY]?.map { it.id },
                "「连接与集成」组的内容或顺序变了",
            )
            // 一级页每组最多四个入口（按原始定义计）：标准行平铺时单组过长会挤压可读性。
            byGroup.forEach { (group, groupEntries) ->
                assertTrue(
                    groupEntries.size <= 4,
                    "分组 $group 有 ${groupEntries.size} 个可见入口，超过一级页上限 4",
                )
            }
            assertEquals(
                // ⚠️ `standby`（局域网设备）是后来加的入口，这一行当时没跟着更新，
                // 于是快照测试一直挂在红灯上 —— 本次迁移顺手补回来。
                // `msg_notify`（私信通知）同理：它与 `standby` 是同一件事的两面
                // （桌面端只有常驻托盘才收得到通知），所以紧挨着它。
                //
                // ⚠️ 2026-10-10：`stream_output` + `integration` 合成 `external_access`
                // ——两者共用同一份 LocalServerConfig，分成两个入口时「允许第三方读数据」
                // 依赖的总开关在另一页。合并后这一组只剩一个对外入口。
                listOf("diagnostics", "render_tuning", "onboarding", "feature_flags"),
                byGroup[SettingsGroup.DEVELOPER]?.map { it.id },
                "「开发者」组的内容或顺序变了",
            )
            assertEquals(
                listOf("about"),
                byGroup[SettingsGroup.ABOUT]?.map { it.id },
                "「关于」组的内容或顺序变了",
            )
        }
    }

    /**
     * debugOnly 入口只在 debug 构建出现。
     *
     * 正式渠道（stable）的普通用户不该看到排查向入口；同时也要保证
     * stable 列表仍然是连续、去重、指向不同页面的（上面的不变量在 debug 下已覆盖全量）。
     */
    @Test
    fun `debug only entries are hidden in stable and shown in debug`() {
        withReleaseChannel("stable") {
            val ids = settingsEntries().map { it.id }
            assertFalse("render_tuning" in ids, "stable 构建不应出现「渲染后端」入口")
            assertFalse("onboarding" in ids, "stable 构建不应出现「重看新手引导」入口")
            assertFalse("feature_flags" in ids, "stable 构建不应出现「Feature Flags 调试开关」入口")
            assertTrue("diagnostics" in ids, "诊断不是 debugOnly，stable 下仍应可见")
        }
        withReleaseChannel("debug") {
            val ids = settingsEntries().map { it.id }
            assertTrue("render_tuning" in ids, "debug 构建应出现「渲染后端」入口")
            assertTrue("onboarding" in ids, "debug 构建应出现「重看新手引导」入口")
            assertTrue("feature_flags" in ids, "debug 构建应出现「Feature Flags 调试开关」入口")
        }
    }

    @Test
    fun `subItem ids are unique`() {
        withReleaseChannel("debug") {
            val allSubItems = settingsEntries().flatMap { it.subItems }
            val ids = allSubItems.map { it.id }
            assertEquals(
                ids.size,
                ids.toSet().size,
                "具体设置子项 id 必须唯一：$ids",
            )
        }
    }

    @Test
    fun `every subItem has keywords and title`() {
        val locales = listOf("zh" to CpStringsZh, "en" to CpStringsEn)
        val cjk = Regex("[\\u4e00-\\u9fff]")
        withReleaseChannel("debug") {
            settingsEntries().forEach { entry ->
                locales.forEach { (lang, s) ->
                    assertTrue(
                        entry.titleOf(s).isNotBlank(),
                        "[$lang] entry id=${entry.id} 标题不能为空",
                    )
                    assertTrue(
                        entry.subtitleOf(s).isNotBlank(),
                        "[$lang] entry id=${entry.id} 副标题不能为空",
                    )
                    if (lang == "en") {
                        assertFalse(
                            cjk.containsMatchIn(entry.titleOf(s)),
                            "[en] entry id=${entry.id} title contains CJK: ${entry.titleOf(s)}",
                        )
                        assertFalse(
                            cjk.containsMatchIn(entry.subtitleOf(s)),
                            "[en] entry id=${entry.id} subtitle contains CJK: ${entry.subtitleOf(s)}",
                        )
                    }
                }
                entry.subItems.forEach { subItem ->
                    locales.forEach { (lang, s) ->
                        assertTrue(
                            subItem.titleOf(s).isNotBlank(),
                            "[$lang] subItem id=${subItem.id} 标题不能为空",
                        )
                        if (lang == "en") {
                            assertFalse(
                                cjk.containsMatchIn(subItem.titleOf(s)),
                                "[en] subItem id=${subItem.id} title contains CJK: ${subItem.titleOf(s)}",
                            )
                            subItem.subtitleOf?.invoke(s)?.let { sub ->
                                assertFalse(
                                    cjk.containsMatchIn(sub),
                                    "[en] subItem id=${subItem.id} subtitle contains CJK: $sub",
                                )
                            }
                            subItem.sectionOf?.invoke(s)?.let { sec ->
                                assertFalse(
                                    cjk.containsMatchIn(sec),
                                    "[en] subItem id=${subItem.id} section contains CJK: $sec",
                                )
                            }
                        }
                    }
                    assertTrue(
                        subItem.keywords.isNotEmpty(),
                        "subItem id=${subItem.id} 缺搜索关键词",
                    )
                }
            }
        }
    }

    @Test
    fun `deep search matches subItems correctly`() {
        val s = CpStringsZh
        withReleaseChannel("debug") {
            val entries = settingsEntries()

            // 搜索 "纯黑"：能精准匹配到外观下的具体子项 appearance_pure_black
            val pureBlackSubItems = entries.flatMap { entry ->
                entry.visibleSubItems().filter { subItem ->
                    subItem.keywords.any { it.contains("纯黑") } || subItem.titleOf(s).contains("纯黑")
                }
            }
            assertTrue(
                pureBlackSubItems.any { it.id == "appearance_pure_black" },
                "深度搜索未搜到「纯黑模式」具体设置项",
            )

            // 搜索 "缓存"：能搜出容量上限、明细、清空等具体项
            val cacheSubItems = entries.flatMap { entry ->
                entry.visibleSubItems().filter { subItem ->
                    subItem.keywords.any { it.contains("缓存") } || subItem.titleOf(s).contains("缓存")
                }
            }
            assertTrue(
                cacheSubItems.size >= 4,
                "搜索「缓存」应当命中多个具体子项，实际命中：${cacheSubItems.map { it.id }}",
            )

            // 搜索 "一起听"：能精准匹配到一起听点歌添加到下一首播放具体项
            val ltSubItems = entries.flatMap { entry ->
                entry.visibleSubItems().filter { subItem ->
                    subItem.keywords.any { it.contains("一起听") } || subItem.titleOf(s).contains("一起听")
                }
            }
            assertTrue(
                ltSubItems.any { it.id == "playback_listen_together_add_next" },
                "深度搜索未搜到「一起听点歌添加到下一首播放」具体设置项",
            )
        }
    }

    @Test
    fun `desktop hides mobile player style switcher but exposes lyrics options`() {
        withReleaseChannel("debug") {
            val entries = settingsEntries()
            val appearanceEntry = entries.first { it.id == "appearance" }
            val visibleSubItemIds = appearanceEntry.visibleSubItems().map { it.id }.toSet()

            // 桌面端不显示手机端播放器界面设置切换与手机播放器专属项
            assertFalse(
                "appearance_modern_mobile_player" in visibleSubItemIds,
                "桌面端不应显示手机端播放器样式切换 (appearance_modern_mobile_player)",
            )
            assertFalse(
                "appearance_mobile_player_layout" in visibleSubItemIds,
                "桌面端不应显示手机播放器偏好入口 (appearance_mobile_player_layout)",
            )
            assertFalse(
                "mobile_player_lyrics_immersive" in visibleSubItemIds,
                "桌面端不应显示手机端专属沉浸歌词 (mobile_player_lyrics_immersive)",
            )

            // 桌面端显示可以调整的歌词选项
            val expectedLyricsOptions = listOf(
                "mobile_player_translation",
                "mobile_player_lyrics_mini",
                "mobile_player_lyrics_ruby",
                "mobile_player_lyrics_segmentation",
                "mobile_player_lyrics_karaoke",
                "mobile_player_lyrics_source",
            )
            for (id in expectedLyricsOptions) {
                assertTrue(
                    id in visibleSubItemIds,
                    "桌面端应包含可调整的歌词选项: $id",
                )
                // 且桌面端点击定位应直接打开 AppearanceSettingsScreen
                val screen = appearanceEntry.screen(id)
                assertTrue(
                    screen is AppearanceSettingsScreen,
                    "桌面端歌词子项应直接指向 AppearanceSettingsScreen，实际指向: ${screen::class.simpleName}",
                )
            }
        }
    }

    @Test
    fun `desktop hides auto hide bottom bar unless mobile preview is enabled`() {
        withReleaseChannel("debug") {
            val entries = settingsEntries()
            val appearanceEntry = entries.first { it.id == "appearance" }

            val desktopSubItemIds = appearanceEntry.visibleSubItems(isMobilePreview = false).map { it.id }.toSet()
            assertFalse(
                "appearance_auto_hide_bottom_bar" in desktopSubItemIds,
                "桌面端未开启手机版预览模式时不应显示自动隐藏底栏 (appearance_auto_hide_bottom_bar)",
            )

            val mobilePreviewSubItemIds = appearanceEntry.visibleSubItems(isMobilePreview = true).map { it.id }.toSet()
            assertTrue(
                "appearance_auto_hide_bottom_bar" in mobilePreviewSubItemIds,
                "桌面端开启手机版预览模式时应显示自动隐藏底栏 (appearance_auto_hide_bottom_bar)",
            )
        }
    }

    /**
     * 标准行顺序即注册表（按分组）顺序，过滤只删不重排。
     * 这里钉住前提：stable 与 debug 两轨的可见列表，
     * 差集恰好是三个 debugOnly 入口，且 stable 顺序是 debug 顺序的子序列。
     */
    @Test
    fun `row order follows registry order and stable is debug minus debugOnly`() {
        withReleaseChannel("stable") {
            val stable = settingsEntries().map { it.id }
            withReleaseChannel("debug") {
                val debug = settingsEntries().map { it.id }
                val stableSet = stable.toSet()
                assertEquals(
                    listOf("feature_flags", "onboarding", "render_tuning"),
                    debug.filter { it !in stableSet }.sorted(),
                    "debug 与 stable 的差集应恰好是三个 debugOnly 入口",
                )
                assertEquals(
                    stable,
                    debug.filter { it in stableSet },
                    "stable 可见顺序必须是 debug 顺序的子序列（过滤不重排）",
                )
            }
        }
    }
}
