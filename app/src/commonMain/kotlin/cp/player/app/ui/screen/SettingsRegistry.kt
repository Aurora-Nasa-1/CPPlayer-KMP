package cp.player.app.ui.screen

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SettingsEthernet
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.WavingHand
import androidx.compose.ui.graphics.vector.ImageVector
import cp.player.app.ui.navigation.RoutePage
import cp.player.app.i18n.CpStrings
import cp.player.app.platform.isAndroidPlatform
import cp.player.app.platform.isHardwareKeyboardConnected
import cp.player.app.version.AppVersion

/**
 * 设置树与设置项注册中心：集中定义全平台设置入口、分组及层级检索元数据。
 */
/**
 * 设置分组。
 *
 * ⚠️ 标题是 `(CpStrings) -> String`（取值函数）而不是 `String`（值）：本 Registry 的列表
 * 由**非 Composable 的顶层函数**构造，那里读不到 CompositionLocal，也没有 Compose 作用域。
 * 存取值函数、在渲染处代入，是这个问题唯一干净的解法 ——
 * 顺带换来「切换语言时列表自动跟着变」而不用重建列表、也不用把手伸进组合。
 *
 * 多语言改动须知见 `docs/dev/I18N.md`。
 */
enum class SettingsGroup(val titleOf: (CpStrings) -> String) {
    /** 日常会动的设置：外观、播放、存储、快捷键。一级页只放高频项，每组最多四个入口。 */
    ESSENTIAL({ it.settings.groupGeneral }),

    /** 账号、插件、AI 与听歌记录同步。AI 入口受总开关控制，关时本组只剩三项。 */
    ACCOUNT_PROVIDER({ it.settings.groupAccountProvider }),

    /** 与外界打交道：对外服务、歌词投放、后台常驻与消息通知。 */
    CONNECTIVITY({ it.settings.groupConnectivity }),

    /** 低频 + 开发者向。放最末；其中排查/开发专用的入口只在 debug 构建展示（`debugOnly`）。 */
    DEVELOPER({ it.settings.groupDeveloper }),

    /** 版本、更新与项目信息。单独垫底，不和「其他」混在一起。 */
    ABOUT({ it.settings.groupAbout }),
}

/**
 * 设置项图标的**强调色角色**。
 *
 * 原先这里是 10 组硬编码的浅色值（`Color(0xFFE8F5E9)` 之类），有两个问题：
 * 1. 它们是**浅色模式专用**的粉彩 —— 深色模式下底色发白、对比度直接崩掉；
 * 2. 写死的色相不跟随动态取色，用户换了封面配色后，设置页成了唯一「不跟着变」的地方。
 *
 * 改成引用主题的 **fixed 角色**：`primaryFixed / secondaryFixed / tertiaryFixed` 在 M3 里
 * 正是「不随明暗反转、但跟随种子色」的容器色，天然满足「给分类一个稳定身份」的需求。
 */
enum class SettingsAccent { PRIMARY, SECONDARY, TERTIARY }

/**
 * 一个设置入口。
 *
 * @param id 稳定标识：桌面左栏选中态、将来的深链与搜索都用它，**不要用标题当 key**
 * @param keywords 搜索同义词（「纯黑」→ oled / 省电 / amoled）。
 *   ⚠️ **同一个列表里同时放中英两套词**，不要做成随语言切换的资源：
 *   搜索的输入是用户此刻敲的东西 —— 中文用户在英文界面下照样会敲「纯黑」，
 *   反之亦然。按语言换词只会让「换个界面语言就搜不到」。
 * @param titleOf 入口标题的取值函数（`(CpStrings) -> String`，不是值）。理由见 [SettingsGroup] 的 KDoc
 * @param subtitleOf 入口副标题的取值函数
 * @param desktopOnly 仅桌面端出现。例：渲染后端对 Android 无意义 —— Android 的渲染
 *   完全交给系统，没有可切换的后端
 * @param androidOnly 仅 Android 出现。例：激进保活（Wi-Fi 高性能锁 / 组播锁）是
 *   Android 后台限制的产物，桌面既不需要也没有对应能力 —— 放上去只会让用户
 *   看到一个永远「未生效」的开关（见 `StandbySettingsScreen`）
 * @param debugOnly 仅 debug 构建出现（[cp.player.app.version.AppVersion.isDebugBuild]，
 *   即非 stable 渠道）。用于开发者向、或尚未打算对正式版用户开放的入口
 * @param subItems 具体设置子项列表（用于全景深度搜索与层级定位）
 */
data class SettingsEntry(
    val id: String,
    val group: SettingsGroup,
    val titleOf: (CpStrings) -> String,
    val subtitleOf: (CpStrings) -> String,
    val icon: ImageVector,
    val accent: SettingsAccent,
    val keywords: List<String> = emptyList(),
    val desktopOnly: Boolean = false,
    val androidOnly: Boolean = false,
    val debugOnly: Boolean = false,
    val requiresKeyboard: Boolean = false,
    val subItems: List<SettingsSubItem> = emptyList(),
    val screen: (targetSettingId: String?) -> RoutePage,
)

/**
 * 设置子项（具体设置项）的元数据，用于全景深度搜索与层级定位。
 *
 * @param id 设置子项唯一标识
 * @param titleOf 子项标题
 * @param subtitleOf 子项副标题或功能说明
 * @param keywords 搜索关键词同义词
 * @param sectionOf 所属页面内分区标题（例如「视觉与动效」、「发烧音频内核」等）
 * @param desktopOnly 仅桌面端适用
 * @param androidOnly 仅 Android 端适用
 * @param mobileOnly 仅 Android 端或桌面手机版预览模式下适用
 * @param debugOnly 仅 Debug 构建展示
 * @param hideOnTablet 平板导航布局下不适用
 */
data class SettingsSubItem(
    val id: String,
    val titleOf: (CpStrings) -> String,
    val subtitleOf: ((CpStrings) -> String)? = null,
    val keywords: List<String> = emptyList(),
    val sectionOf: ((CpStrings) -> String)? = null,
    val desktopOnly: Boolean = false,
    val androidOnly: Boolean = false,
    val mobileOnly: Boolean = false,
    val debugOnly: Boolean = false,
    val hideOnTablet: Boolean = false,
    val requiresKeyboard: Boolean = false,
)

/**
 * 当前平台、布局与渠道下可见的具体设置子项。
 */
fun SettingsEntry.visibleSubItems(
    isTablet: Boolean = false,
    hasHardwareKeyboard: Boolean = isHardwareKeyboardConnected(),
    isMobilePreview: Boolean = cp.player.app.ui.util.DesktopShell.isMobileMode,
): List<SettingsSubItem> = subItems.filter { item ->
    (!item.desktopOnly || !isAndroidPlatform()) &&
        (!item.androidOnly || isAndroidPlatform()) &&
        (!item.mobileOnly || isAndroidPlatform() || isMobilePreview) &&
        (!item.debugOnly || AppVersion.isDesktopRunOrDebug) &&
        (!item.hideOnTablet || !isTablet) &&
        (!item.requiresKeyboard || !isAndroidPlatform() || hasHardwareKeyboard)
}

/**
 * 设置搜索匹配项。
 */
sealed interface SettingsSearchResult {
    /** 命中具体的二级设置项。 */
    data class SubItemMatch(
        val entry: SettingsEntry,
        val subItem: SettingsSubItem,
    ) : SettingsSearchResult

    /** 命中一级分类入口。 */
    data class EntryMatch(
        val entry: SettingsEntry,
    ) : SettingsSearchResult
}

/**
 * 全部设置入口，按 [SettingsGroup] 的出现顺序排列。
 *
 * 顺序即渲染顺序：`ESSENTIAL` → `ACCOUNT_PROVIDER` → `CONNECTIVITY`
 * → `DEVELOPER` → `ABOUT`，每组原始定义最多四个入口。
 */
fun settingsEntries(
    hasHardwareKeyboard: Boolean = isHardwareKeyboardConnected(),
): List<SettingsEntry> = buildList {
    addAll(generalEntries())
    addAll(accountEntries())
    addAll(connectivityEntries())
    addAll(developerEntries())
    addAll(aboutEntries())
}.sortedBy { it.group.ordinal }.filter { entry ->
    (!entry.desktopOnly || !isAndroidPlatform()) &&
        (!entry.androidOnly || isAndroidPlatform()) &&
        (!entry.debugOnly || AppVersion.isDesktopRunOrDebug) &&
        (!entry.requiresKeyboard || !isAndroidPlatform() || hasHardwareKeyboard)
}

private fun generalEntries(): List<SettingsEntry> = listOfNotNull(
    SettingsEntry(
        id = "appearance",
        group = SettingsGroup.ESSENTIAL,
        titleOf = { it.settings.itemAppearance.title },
        subtitleOf = { it.settings.itemAppearance.subtitle + " · " + it.appearance.themeMode },
        icon = Icons.Filled.Palette,
        accent = SettingsAccent.PRIMARY,
        keywords = listOf(
            "外观与主题", "appearance",
            "主题", "深色", "浅色", "暗黑", "取色", "配色", "纯黑", "oled", "amoled", "省电", "theme", "dark", "light",
            "动态取色", "莫奈", "monet", "material you", "动效", "转场", "流体", "流光", "背景", "封面飞行",
            "圆角", "字体", "font", "roundness", "专辑", "专辑名", "歌曲列表", "album",
            "滑动", "左滑", "右滑", "下一首", "队列", "手势", "swipe", "gesture", "queue",
            "语言", "中文", "英文", "简体", "繁体", "汉化", "翻译", "界面语言", "language", "locale", "chinese", "english", "i18n",
        ),
        subItems = listOf(
            SettingsSubItem(
                id = "appearance_theme_mode",
                titleOf = { it.appearance.themeMode },
                subtitleOf = {
                    listOf(
                        it.appearance.themeModeSystem,
                        it.appearance.themeModeLight,
                        it.appearance.themeModeDark,
                    ).joinToString(" · ")
                },
                keywords = listOf("主题", "深色", "浅色", "暗黑", "跟随系统", "夜间模式", "theme", "dark", "light", "mode"),
                sectionOf = { it.appearance.sectionLook },
            ),
            SettingsSubItem(
                id = "appearance_language",
                titleOf = { it.settings.itemLanguage.title },
                subtitleOf = { it.settings.itemLanguage.subtitle },
                keywords = listOf("语言", "界面语言", "中文", "英文", "简体", "繁体", "翻译", "locale", "language", "english", "chinese"),
                sectionOf = { it.language.screenTitle },
            ),
            SettingsSubItem(
                id = "appearance_color_source",
                titleOf = { it.appearance.colorSource },
                subtitleOf = {
                    listOf(
                        it.appearance.colorSourceCover,
                        it.appearance.colorSourcePlatform,
                        it.appearance.colorSourceFixed,
                    ).joinToString(" · ")
                },
                keywords = listOf("取色", "动态取色", "配色", "莫奈", "Monet", "Material You", "封面取色", "种子色", "color"),
                sectionOf = { it.appearance.sectionLook },
            ),
            SettingsSubItem(
                id = "appearance_fixed_color_preset",
                titleOf = { it.appearance.fixedColorPreset },
                subtitleOf = { it.appearance.fixedColorPresetNote },
                keywords = listOf("固定配色", "主题色", "预设", "色板", "fixed color", "accent", "preset"),
                sectionOf = { it.appearance.sectionLook },
            ),
            SettingsSubItem(
                id = "appearance_palette_style",
                titleOf = { it.appearance.paletteStyle },
                subtitleOf = { it.appearance.paletteStyleNote },
                keywords = listOf(
                    "调色风格", "配色风格", "鲜明", "表现力", "果缤纷", "palette style",
                    "vibrant", "expressive", "tonal spot", "fruit salad",
                ),
                sectionOf = { it.appearance.sectionLook },
            ),
            SettingsSubItem(
                id = "appearance_player_cover_scope",
                titleOf = { it.appearance.playerCoverScope },
                subtitleOf = {
                    listOf(
                        it.appearance.playerCoverScopeMiniTarget,
                        it.appearance.playerCoverScopeFullTarget,
                    ).joinToString(" · ")
                },
                keywords = listOf(
                    "取色", "封面", "迷你播放器", "大播放器", "播放器取色", "仅迷你", "仅大", "取色范围",
                    "player cover", "color scope", "mini player", "full player",
                ),
                sectionOf = { it.appearance.sectionLook },
            ),
            SettingsSubItem(
                id = "appearance_pure_black",
                titleOf = { it.appearance.pureBlack },
                subtitleOf = { it.appearance.pureBlackNote },
                keywords = listOf("纯黑", "oled", "amoled", "纯黑背景", "黑色", "省电", "black"),
                sectionOf = { it.appearance.sectionLook },
            ),
            SettingsSubItem(
                id = "appearance_custom_background",
                titleOf = { it.appearance.customBackground },
                subtitleOf = { it.appearance.customBackgroundNote },
                keywords = listOf("自定义背景", "背景图片", "壁纸", "播放器背景", "界面背景", "custom background", "wallpaper", "image"),
                sectionOf = { it.appearance.sectionCustomBackground },
            ),
            SettingsSubItem(
                id = "appearance_custom_background_scope",
                titleOf = { it.appearance.customBackgroundScope },
                subtitleOf = {
                    listOf(
                        it.appearance.customBackgroundScopePlayer,
                        it.appearance.customBackgroundScopeInterface,
                    ).joinToString(" · ")
                },
                keywords = listOf("自定义背景", "应用范围", "播放器", "界面", "background scope", "player", "interface"),
                sectionOf = { it.appearance.sectionCustomBackground },
            ),
            SettingsSubItem(
                id = "appearance_custom_background_player_image",
                titleOf = { it.appearance.customBackgroundPlayerImage },
                subtitleOf = { it.appearance.customBackgroundImageEmpty },
                keywords = listOf("播放器背景", "背景图片", "选择图片", "壁纸", "player background", "wallpaper", "image"),
                sectionOf = { it.appearance.sectionCustomBackground },
            ),
            SettingsSubItem(
                id = "appearance_custom_background_interface_image",
                titleOf = { it.appearance.customBackgroundInterfaceImage },
                subtitleOf = { it.appearance.customBackgroundImageEmpty },
                keywords = listOf("界面背景", "背景图片", "选择图片", "壁纸", "interface background", "wallpaper", "image"),
                sectionOf = { it.appearance.sectionCustomBackground },
            ),
            SettingsSubItem(
                id = "appearance_custom_background_color_extract",
                titleOf = { it.appearance.customBackgroundColorExtract },
                subtitleOf = { it.appearance.customBackgroundColorExtractNote },
                keywords = listOf("背景取色", "取色", "动态取色", "配色", "主题色", "extract color", "background color", "palette"),
                sectionOf = { it.appearance.sectionCustomBackground },
            ),
            SettingsSubItem(
                id = "appearance_custom_background_fluid_follow_player",
                titleOf = { it.appearance.fluidBackgroundFollowPlayer },
                subtitleOf = { it.appearance.fluidBackgroundFollowPlayerNote },
                keywords = listOf(
                    "流体背景", "不跟随", "跟随播放器", "封面取色", "背景图取色", "壁纸取色",
                    "fluid background", "follow player", "artwork color", "background image", "palette",
                ),
                sectionOf = { it.appearance.sectionCustomBackground },
            ),
            SettingsSubItem(
                id = "appearance_custom_background_split_tuning",
                titleOf = { it.appearance.customBackgroundSplitTuning },
                subtitleOf = { it.appearance.customBackgroundSplitTuningNote },
                keywords = listOf("分别调节", "独立调节", "压暗", "模糊", "split", "player", "interface", "dim", "blur"),
                sectionOf = { it.appearance.sectionCustomBackground },
            ),
            SettingsSubItem(
                id = "appearance_custom_background_dim",
                titleOf = { it.appearance.customBackgroundDim },
                subtitleOf = { it.appearance.customBackgroundDimNote },
                keywords = listOf("压暗", "压暗度", "亮度", "遮罩", "暗度", "dim", "dimming", "darkness", "overlay"),
                sectionOf = { it.appearance.sectionCustomBackground },
            ),
            SettingsSubItem(
                id = "appearance_custom_background_blur",
                titleOf = { it.appearance.customBackgroundBlur },
                subtitleOf = { it.appearance.customBackgroundBlurNote },
                keywords = listOf("模糊", "模糊度", "高斯模糊", "毛玻璃", "blur", "frosted"),
                sectionOf = { it.appearance.sectionCustomBackground },
            ),
            SettingsSubItem(
                id = "appearance_custom_background_glass",
                titleOf = { it.appearance.customBackgroundGlass },
                subtitleOf = { it.appearance.customBackgroundGlassNote },
                keywords = listOf("流体玻璃", "毛玻璃", "透明", "控件", "liquid glass", "glass", "transparent", "blur"),
                sectionOf = { it.appearance.sectionCustomBackground },
            ),
            SettingsSubItem(
                id = "appearance_cover_flight",
                titleOf = { it.appearance.coverFlight },
                subtitleOf = { it.appearance.coverFlightNote },
                keywords = listOf("封面", "飞行动画", "展开动画", "转场", "过渡", "动效", "flight", "animation"),
                sectionOf = { it.appearance.sectionMotion },
            ),
            SettingsSubItem(
                id = "appearance_fluid_background",
                titleOf = { it.appearance.fluidBackground },
                subtitleOf = { it.appearance.fluidBackgroundNote },
                keywords = listOf("流体", "流光", "动态背景", "渐变", "模糊", "弥散光晕", "fluid", "ambient", "background"),
                sectionOf = { it.appearance.sectionMotion },
            ),
            SettingsSubItem(
                id = "appearance_fluid_background_style",
                titleOf = { it.appearance.fluidBackgroundStyle },
                subtitleOf = { it.appearance.fluidBackgroundStyleNote },
                keywords = listOf("毛玻璃", "封面", "背景", "frosted", "glass", "artwork", "Apple Music"),
                sectionOf = { it.appearance.sectionMotion },
            ),
            SettingsSubItem(
                id = "appearance_fluid_background_dark_overlay",
                titleOf = { it.appearance.fluidBackgroundDarkOverlay },
                subtitleOf = { it.appearance.fluidBackgroundDarkOverlayNote },
                keywords = listOf("流体", "暗色", "深色", "遮罩", "fluid", "dark", "overlay"),
                sectionOf = { it.appearance.sectionMotion },
            ),
            SettingsSubItem(
                id = "appearance_fluid_background_fps",
                titleOf = { it.appearance.fluidBackgroundFps },
                subtitleOf = { it.appearance.fluidBackgroundFpsNote },
                keywords = listOf("流体", "帧率", "FPS", "刷新率", "省电", "fluid", "frame rate"),
                sectionOf = { it.appearance.sectionMotion },
            ),
            SettingsSubItem(
                id = "appearance_auto_hide_bottom_bar",
                titleOf = { it.appearance.autoHideBottomBar },
                subtitleOf = { it.appearance.autoHideBottomBarNote },
                keywords = listOf("底栏", "播放条", "隐藏底栏", "自动隐藏", "收起底栏", "全屏", "沉浸", "bottom bar"),
                sectionOf = { it.appearance.sectionMotion },
                mobileOnly = true,
            ),
            SettingsSubItem(
                id = "appearance_bottom_bar_style",
                titleOf = { it.appearance.bottomBarStyle },
                subtitleOf = { it.appearance.bottomBarStyleNote },
                keywords = listOf("底栏", "导航栏", "底部导航", "悬浮", "胶囊", "全宽", "贴边", "样式", "bottom bar", "navigation bar", "floating", "full width"),
                sectionOf = { it.appearance.sectionMotion },
                mobileOnly = true,
            ),
            SettingsSubItem(
                id = "appearance_bottom_bar_compact",
                titleOf = { it.appearance.bottomBarCompact },
                subtitleOf = { it.appearance.bottomBarCompactNote },
                keywords = listOf("底栏", "导航栏", "紧凑", "仅图标", "高度", "compact", "bottom bar", "navigation bar"),
                sectionOf = { it.appearance.sectionMotion },
                mobileOnly = true,
            ),
            SettingsSubItem(
                id = "appearance_bottom_bar_corner",
                titleOf = { it.appearance.bottomBarCorner },
                subtitleOf = { it.appearance.bottomBarCornerNote },
                keywords = listOf("底栏", "导航栏", "圆角", "半径", "corner", "radius", "bottom bar", "navigation bar"),
                sectionOf = { it.appearance.sectionMotion },
                mobileOnly = true,
            ),
            SettingsSubItem(
                id = "appearance_mini_player_floating",
                titleOf = { it.appearance.miniPlayerFloating },
                subtitleOf = { it.appearance.miniPlayerFloatingNote },
                keywords = listOf("迷你播放器", "底部播放器", "播放条", "悬浮", "贴边", "停靠", "融合", "mini player", "floating", "docked", "bottom bar"),
                sectionOf = { it.appearance.sectionMotion },
            ),
            SettingsSubItem(
                id = "appearance_predictive_back",
                titleOf = { it.appearance.predictiveBack },
                subtitleOf = { it.appearance.predictiveBackNote },
                keywords = listOf("预测性返回", "手势返回", "侧滑返回", "边缘返回", "返回动画", "predictive back", "gesture", "back"),
                sectionOf = { it.appearance.sectionMotion },
                androidOnly = true,
            ),
            SettingsSubItem(
                id = "appearance_remember_scroll_position",
                titleOf = { it.appearance.rememberScrollPosition },
                subtitleOf = { it.appearance.rememberScrollPositionNote },
                keywords = listOf("返回", "位置", "滚动位置", "记忆位置", "恢复位置", "scroll", "position", "restore", "back"),
                sectionOf = { it.appearance.sectionMotion },
            ),
            SettingsSubItem(
                id = "appearance_smart_return_prediction",
                titleOf = { it.appearance.smartReturnPrediction },
                subtitleOf = { it.appearance.smartReturnPredictionNote },
                keywords = listOf("智能", "预测", "返回", "正在播放", "续看", "胶囊", "smart", "prediction", "resume"),
                sectionOf = { it.appearance.sectionMotion },
            ),
            SettingsSubItem(
                id = "appearance_show_song_album",
                titleOf = { it.appearance.showSongAlbum },
                subtitleOf = { it.appearance.showSongAlbumNote },
                keywords = listOf("专辑", "专辑名", "歌曲列表", "单曲信息", "副标题", "album"),
                sectionOf = { it.appearance.sectionContent },
            ),
            SettingsSubItem(
                id = "appearance_playlist_fast_scrollbar",
                titleOf = { it.appearance.playlistFastScrollbar },
                subtitleOf = { it.appearance.playlistFastScrollbarNote },
                keywords = listOf("滚动条", "首字母", "字母", "索引", "快速滚动", "歌单", "胶囊", "scrollbar", "fast scroll", "index"),
                sectionOf = { it.appearance.sectionContent },
            ),
            SettingsSubItem(
                id = "appearance_song_swipe_actions",
                titleOf = { it.appearance.songSwipeActions },
                subtitleOf = { it.appearance.songSwipeActionsNote },
                keywords = listOf("滑动", "左滑", "右滑", "下一首", "队列", "添加到队列", "手势", "歌曲列表", "swipe", "gesture", "play next", "queue"),
                sectionOf = { it.appearance.sectionContent },
                androidOnly = true,
            ),
            SettingsSubItem(
                id = "appearance_playlist_double_click",
                titleOf = { it.appearance.playlistDoubleClickToPlay },
                subtitleOf = { it.appearance.playlistDoubleClickToPlayNote },
                keywords = listOf("双击", "单击", "歌单", "焦点框", "框", "播放", "桌面", "double click", "single click", "playlist", "focus"),
                sectionOf = { it.appearance.sectionContent },
                desktopOnly = true,
            ),
            SettingsSubItem(
                id = "appearance_desktop_widget",
                titleOf = { it.appearance.desktopWidgetTitle },
                subtitleOf = { it.appearance.desktopWidgetNote },
                keywords = listOf("小组件", "桌面小组件", "悬浮", "m3e", "widget", "desktop widget", "now playing"),
                sectionOf = { it.appearance.desktopWidgetSection },
                desktopOnly = true,
            ),
            SettingsSubItem(
                id = "appearance_desktop_widget_preset",
                titleOf = { it.appearance.desktopWidgetPreset },
                keywords = listOf("小组件", "形态", "尺寸", "4x1", "4x2", "2x2", "widget", "layout", "preset"),
                sectionOf = { it.appearance.desktopWidgetSection },
                desktopOnly = true,
            ),
            SettingsSubItem(
                id = "appearance_desktop_widget_pin",
                titleOf = { it.appearance.desktopWidgetAlwaysOnTop },
                subtitleOf = { it.appearance.desktopWidgetAlwaysOnTopNote },
                keywords = listOf("小组件", "置顶", "悬浮", "always on top", "pin", "widget"),
                sectionOf = { it.appearance.desktopWidgetSection },
                desktopOnly = true,
            ),
            SettingsSubItem(
                id = "appearance_android_widget_pin",
                titleOf = { it.appearance.androidWidgetPinCard },
                subtitleOf = { it.appearance.androidWidgetPinCardNote },
                keywords = listOf("小组件", "桌面小组件", "添加到桌面", "m3e", "widget", "home screen", "glance"),
                sectionOf = { it.appearance.androidWidgetSection },
                androidOnly = true,
            ),
            SettingsSubItem(
                id = "appearance_modern_mobile_player",
                titleOf = { it.appearance.playerStyle },
                subtitleOf = { it.appearance.playerStyleNote },
                keywords = listOf("标准", "简约", "表现力", "m3e", "播放器样式", "播放页", "播放界面", "歌词", "封面", "布局", "手机播放器", "player", "layout"),
                sectionOf = { it.appearance.sectionMobile },
                androidOnly = true,
            ),
            SettingsSubItem(
                id = "appearance_mobile_player_layout",
                titleOf = { it.appearance.mobilePreferences },
                subtitleOf = { it.appearance.mobilePreferencesNote },
                keywords = listOf("播放界面", "歌词翻译", "沉浸歌词", "恢复默认", "播放器"),
                sectionOf = { it.appearance.sectionMobile },
                androidOnly = true,
            ),
            SettingsSubItem(
                id = "mobile_player_three_pane",
                titleOf = { it.appearance.playerThreePaneLayout },
                subtitleOf = { it.appearance.playerThreePaneLayoutNote },
                keywords = listOf("三段式", "左右滑动", "横滑", "m3e", "歌词", "评论", "three-pane", "swipe", "pager"),
                sectionOf = { it.appearance.playerCoverAndSeekSection },
                androidOnly = true,
            ),
            SettingsSubItem(
                id = "mobile_player_wavy_seekbar",
                titleOf = { it.appearance.playerWavySeekBar },
                subtitleOf = { it.appearance.playerWavySeekBarNote },
                keywords = listOf("波浪", "波形", "进度条", "m3e", "wavy", "seekbar", "progress"),
                sectionOf = { it.appearance.playerCoverAndSeekSection },
                androidOnly = true,
            ),
            SettingsSubItem(
                id = "appearance_desktop_player_volume",
                titleOf = { it.appearance.desktopPlayerVolume },
                subtitleOf = { it.appearance.desktopPlayerVolumeNote },
                keywords = listOf("音量", "控制条", "桌面", "volume", "slider", "desktop"),
                sectionOf = { it.appearance.desktopPlayerControls },
                desktopOnly = true,
            ),
            SettingsSubItem(
                id = "mobile_player_lyrics_mini",
                titleOf = { it.playback.showMiniPlayerLyrics },
                subtitleOf = { it.playback.showMiniPlayerLyricsSubtitle },
                keywords = listOf("迷你播放器", "歌词", "歌手", "mini player"),
                sectionOf = { it.appearance.playerLyricsPresentation },
            ),
            SettingsSubItem(
                id = "mobile_player_translation",
                titleOf = { it.appearance.playerLyricsTranslation },
                subtitleOf = { it.appearance.playerLyricsTranslationNote },
                keywords = listOf("歌词翻译", "双语", "译文", "translation"),
                sectionOf = { it.appearance.playerLyricsPresentation },
            ),
            SettingsSubItem(
                id = "mobile_player_lyrics_ruby",
                titleOf = { it.playback.showRubyLyrics },
                subtitleOf = { it.playback.showRubyLyricsSubtitle },
                keywords = listOf("注音", "假名", "振假名", "日文", "furigana"),
                sectionOf = { it.appearance.playerLyricsPresentation },
            ),
            SettingsSubItem(
                id = "mobile_player_lyrics_segmentation",
                titleOf = { it.playback.lyricsWordSegmentation },
                subtitleOf = { it.playback.lyricsWordSegmentationSubtitle },
                keywords = listOf("分词", "断句", "换行", "日文", "segmentation"),
                sectionOf = { it.appearance.playerLyricsPresentation },
            ),
            SettingsSubItem(
                id = "mobile_player_lyrics_karaoke",
                titleOf = { it.playback.smartKaraokeLrc },
                subtitleOf = { it.playback.smartKaraokeLrcSubtitle },
                keywords = listOf("逐字", "卡拉OK", "高亮", "karaoke"),
                sectionOf = { it.appearance.playerLyricsPresentation },
            ),
            SettingsSubItem(
                id = "mobile_player_lyrics_source",
                titleOf = { it.playback.lyricsSource },
                subtitleOf = { it.playback.lyricsSourceNote },
                keywords = listOf("歌词来源", "AMLL", "歌词库", "lyrics source"),
                sectionOf = { it.appearance.playerLyricsPresentation },
            ),
            SettingsSubItem(
                id = "mobile_player_lyrics_immersive",
                titleOf = { it.appearance.playerLyricsImmersiveToggle },
                subtitleOf = { it.appearance.playerLyricsImmersiveNote },
                keywords = listOf("沉浸歌词", "全屏歌词", "隐藏控制栏", "immersive"),
                sectionOf = { it.appearance.playerLyricsImmersive },
                androidOnly = true,
            ),
            SettingsSubItem(
                id = "mobile_player_lyrics_timeout",
                titleOf = { it.appearance.playerLyricsImmersiveTimeout },
                subtitleOf = { it.appearance.playerLyricsImmersiveTimeoutNote },
                keywords = listOf("沉浸歌词", "等待时间", "自动隐藏", "timeout"),
                sectionOf = { it.appearance.playerLyricsImmersive },
                androidOnly = true,
            ),
            SettingsSubItem(
                id = "mobile_player_reset",
                titleOf = { it.appearance.playerReset },
                subtitleOf = { it.appearance.playerResetNote },
                keywords = listOf("恢复默认", "重置", "播放器设置", "reset"),
                sectionOf = { it.appearance.playerResetSection },
                androidOnly = true,
            ),
            SettingsSubItem(
                id = "appearance_font_roundness",
                titleOf = { it.appearance.fontRoundness },
                subtitleOf = { it.appearance.fontRoundnessNote },
                keywords = listOf("圆滑", "方正", "字体", "字形", "圆润", "roundness", "font"),
                sectionOf = { it.fontPacks.sectionTitle },
            ),
            SettingsSubItem(
                id = "appearance_font_google_sans",
                titleOf = { it.fontPacks.googleSansTitle },
                subtitleOf = { it.fontPacks.googleSansNote },
                keywords = listOf("Google Sans", "拉丁", "英文", "数字", "默认字体", "latin", "font"),
                sectionOf = { it.fontPacks.sectionTitle },
            ),
            SettingsSubItem(
                id = "appearance_font_noto_sans_jp",
                titleOf = { it.fontPacks.japaneseTitle },
                subtitleOf = { it.fontPacks.japaneseNote },
                keywords = listOf("Noto Sans JP", "日文", "日语", "假名", "日文汉字", "japanese", "font"),
                sectionOf = { it.fontPacks.sectionTitle },
            ),
            SettingsSubItem(
                id = "appearance_font_misans",
                titleOf = { it.fontPacks.misansTitle },
                subtitleOf = { it.fontPacks.misansNote },
                keywords = listOf("MiSans", "中文", "汉字", "标点", "小米", "chinese", "font"),
                sectionOf = { it.fontPacks.sectionTitle },
            ),
            SettingsSubItem(
                id = "appearance_mobile_preview",
                titleOf = { it.appearance.mobilePreview },
                subtitleOf = { it.appearance.mobilePreviewOff },
                keywords = listOf("手机", "手机版", "移动端", "mobile", "preview", "紧凑", "竖屏", "phone"),
                sectionOf = { it.appearance.sectionPreview },
                desktopOnly = true,
                debugOnly = true,
            ),
            SettingsSubItem(
                id = "navigation_dynamic_tab",
                titleOf = { it.navigation.settingsReplaceSearchTitle },
                subtitleOf = { it.navigation.settingsReplaceSearchHint },
                keywords = listOf("动态", "搜索", "tab", "替代", "顶栏", "导航", "dynamic", "search", "navigation"),
                sectionOf = { it.navigation.settingsSectionMainTab },
                hideOnTablet = true,
            ),
            SettingsSubItem(
                id = "navigation_hide_dynamic",
                titleOf = { it.navigation.settingsHideDynamicTitle },
                subtitleOf = { it.navigation.settingsHideDynamicHint },
                keywords = listOf("动态", "隐藏", "入口", "导航", "dynamic", "hide", "navigation"),
                sectionOf = { it.navigation.settingsSectionVisibility },
                hideOnTablet = true,
            ),
            SettingsSubItem(
                id = "navigation_hide_messages",
                titleOf = { it.navigation.settingsHideMessagesTitle },
                subtitleOf = { it.navigation.settingsHideMessagesHint },
                keywords = listOf("消息", "私信", "隐藏", "入口", "导航", "messages", "hide", "navigation"),
                sectionOf = { it.navigation.settingsSectionVisibility },
                hideOnTablet = true,
            ),
            SettingsSubItem(
                id = "navigation_provider_support",
                titleOf = { it.navigation.settingsSupportTitle },
                subtitleOf = { it.navigation.settingsSupportHint },
                keywords = listOf("音源", "支持", "能力", "不支持", "隐藏", "capability", "provider"),
                sectionOf = { it.navigation.settingsSectionProviderSupport },
                hideOnTablet = true,
            ),
        ),
        screen = { targetId ->
            if (isAndroidPlatform()) {
                if (targetId != null && targetId.startsWith("mobile_player_")) {
                    MobilePlayerSettingsScreen(targetId)
                } else if (targetId == "appearance_mobile_player_layout") {
                    MobilePlayerSettingsScreen(targetId)
                } else {
                    AppearanceSettingsScreen(targetId)
                }
            } else {
                AppearanceSettingsScreen(targetId)
            }
        },
    ),
    SettingsEntry(
        id = "playback",
        group = SettingsGroup.ESSENTIAL,
        titleOf = { it.settings.itemPlayback.title },
        subtitleOf = { it.settings.itemPlayback.subtitle },
        icon = Icons.Filled.PlayArrow,
        accent = SettingsAccent.SECONDARY,
        keywords = listOf(
            "音质", "无损", "hires", "quality",
            "flick", "engine", "wasapi", "exclusive", "独占", "bit-perfect", "源码",
            "内核", "发烧", "dsd", "asio", "声卡", "音频", "输出", "dac",
            "音效", "均衡器", "均衡", "eq", "peq", "调音", "混音", "平衡", "响度",
            "预加载", "preload", "一起听", "点歌", "下一首", "添加到下一首", "listen together",
            "音频焦点", "焦点", "打断", "混音", "降音", "duck", "audio focus", "来电",
        ),
        subItems = listOf(
            SettingsSubItem(
                id = "playback_quality",
                titleOf = { it.playback.defaultQuality },
                subtitleOf = {
                    listOf(
                        it.quality.labelOf("standard"),
                        it.quality.labelOf("exhigh"),
                        it.quality.labelOf("lossless"),
                        it.quality.labelOf("hires"),
                        it.quality.labelOf("sky"),
                    ).joinToString(" · ")
                },
                keywords = listOf("音质", "无损", "flac", "hires", "极高", "高品质", "码率", "quality", "lossless"),
                sectionOf = { it.playback.sectionQuality },
            ),
            SettingsSubItem(
                id = "playback_metered_quality",
                titleOf = { it.playback.meteredQuality },
                subtitleOf = { it.playback.meteredQualityNote },
                keywords = listOf("移动网络", "蜂窝数据", "流量", "省流量", "移动数据音质", "metered", "cellular"),
                sectionOf = { it.playback.sectionQuality },
                androidOnly = true,
            ),
            SettingsSubItem(
                id = "playback_preload",
                titleOf = { it.playback.preloadNext },
                subtitleOf = { it.playback.preloadNextNote },
                keywords = listOf("预加载", "缓冲", "预读", "提前加载", "preload", "buffer"),
                sectionOf = { it.playback.sectionQuality },
            ),
            SettingsSubItem(
                id = "playback_audio_engine",
                titleOf = { if (isAndroidPlatform()) it.engine.titleAndroid else it.engine.titleDesktop },
                subtitleOf = {
                    if (isAndroidPlatform()) it.playback.engineDetailAndroidNote else it.playback.engineDetailDesktopNote
                },
                keywords = listOf(
                    "音频引擎", "内核", "flick", "engine", "发烧", "hires", "dac", "直通", "源码输出",
                    "独占", "共享", "输出模式", "media3", "exoplayer", "oboe",
                ),
                sectionOf = {
                    if (isAndroidPlatform()) it.playback.sectionAudioEngineAndroid else it.playback.sectionAudioOutputDesktop
                },
            ),
            SettingsSubItem(
                id = "playback_wasapi_exclusive",
                titleOf = { it.engine.wasapiExclusiveTitle },
                subtitleOf = { it.engine.wasapiExclusiveNoteWindows },
                keywords = listOf(
                    "wasapi", "独占", "exclusive", "硬件独占", "bit-perfect", "源码", "混音器", "声卡",
                    "共享", "shared", "默认关闭",
                ),
                sectionOf = { it.playback.sectionAudioOutputDesktop },
                desktopOnly = true,
            ),
            SettingsSubItem(
                id = "playback_android_usb_exclusive",
                titleOf = { it.engine.androidUsbExclusiveTitle },
                subtitleOf = { it.engine.androidUsbExclusiveNote },
                keywords = listOf(
                    "aaudio", "usb", "dac", "uac2", "独占", "exclusive", "小尾巴", "释放", "无声",
                ),
                sectionOf = { it.playback.sectionAudioEngineAndroid },
                androidOnly = true,
            ),
            SettingsSubItem(
                id = "playback_android_usb_auto_resume",
                titleOf = { it.engine.androidUsbAutoResumeTitle },
                subtitleOf = { it.engine.androidUsbAutoResumeNote },
                keywords = listOf(
                    "usb", "重连", "断开", "自动恢复", "小尾巴", "耳机", "插拔", "reconnect", "resume",
                ),
                sectionOf = { it.playback.sectionAudioEngineAndroid },
                androidOnly = true,
            ),
            SettingsSubItem(
                id = "playback_android_audio_focus_preset",
                titleOf = { it.playback.audioFocusPresetTitle },
                subtitleOf = { it.playback.audioFocusPresetStandardDesc },
                keywords = listOf(
                    "音频焦点", "焦点", "打断", "混音", "共存", "降音", "duck", "audio focus", "来电", "导航",
                ),
                sectionOf = { it.playback.sectionAudioFocus },
                androidOnly = true,
            ),
            SettingsSubItem(
                id = "playback_android_audio_focus_permanent",
                titleOf = { it.playback.audioFocusPermanentLossTitle },
                subtitleOf = { it.playback.audioFocusPermanentLossNote },
                keywords = listOf(
                    "音频焦点", "抢占", "其他应用", "短视频", "混音", "暂停", "keep playing", "audio focus",
                ),
                sectionOf = { it.playback.sectionAudioFocus },
                androidOnly = true,
            ),
            SettingsSubItem(
                id = "playback_android_audio_focus_transient",
                titleOf = { it.playback.audioFocusTransientLossTitle },
                subtitleOf = { it.playback.audioFocusTransientPauseResume },
                keywords = listOf(
                    "音频焦点", "来电", "通话", "语音", "自动恢复", "transient", "audio focus",
                ),
                sectionOf = { it.playback.sectionAudioFocus },
                androidOnly = true,
            ),
            SettingsSubItem(
                id = "playback_android_audio_focus_duck",
                titleOf = { it.playback.audioFocusDuckLossTitle },
                subtitleOf = { it.playback.audioFocusTransientDuck },
                keywords = listOf(
                    "音频焦点", "导航", "提示音", "降音", "duck", "audio focus",
                ),
                sectionOf = { it.playback.sectionAudioFocus },
                androidOnly = true,
            ),
            SettingsSubItem(
                id = "playback_android_audio_focus_duck_volume",
                titleOf = { it.playback.audioFocusDuckVolumeTitle },
                subtitleOf = { it.playback.audioFocusDuckVolumeNote },
                keywords = listOf(
                    "音频焦点", "降音比例", "音量", "duck", "volume", "audio focus",
                ),
                sectionOf = { it.playback.sectionAudioFocus },
                androidOnly = true,
            ),
            SettingsSubItem(
                id = "playback_crossfade",
                titleOf = { it.playback.sectionFade },
                subtitleOf = { it.playback.fadeNote },
                keywords = listOf("淡入淡出", "淡入", "淡出", "渐变", "平滑过渡", "切歌过渡", "crossfade", "fade"),
                sectionOf = { it.playback.sectionFade },
            ),
            SettingsSubItem(
                id = "playback_keep_progress",
                titleOf = { it.playback.keepLastPlayback },
                subtitleOf = { it.playback.keepLastPlaybackNote },
                keywords = listOf("记忆播放", "断点续播", "进度", "恢复播放", "历史进度", "resume", "progress"),
                sectionOf = { it.playback.sectionLastPlayback },
            ),
            SettingsSubItem(
                id = "playback_auto_play",
                titleOf = { it.playback.autoPlayMode },
                subtitleOf = { it.playback.autoPlayModeNote },
                keywords = listOf(
                    "自动播放", "打开播放", "启动播放", "自启", "开机播放", "日推", "每日推荐", "续播",
                    "auto play", "autoplay", "startup", "daily", "resume",
                ),
                sectionOf = { it.playback.sectionAutoPlay },
            ),
            SettingsSubItem(
                id = "playback_listen_together_add_next",
                titleOf = { it.social.together.addNextOnPlay },
                subtitleOf = { it.social.together.addNextOnPlayNote },
                keywords = listOf("一起听", "点歌", "下一首", "下一首播放", "添加到下一首", "listen together", "add next"),
                sectionOf = { it.player.listenTogether },
            ),
            SettingsSubItem(
                id = "playback_audio_effect",
                titleOf = { it.audioEffect.screenTitle },
                subtitleOf = { it.audioEffect.entrySubtitle },
                keywords = listOf("音效", "均衡器", "eq", "equalizer", "调音", "频段", "高音", "低音", "中音", "peq"),
                sectionOf = { it.engine.sectionEffects },
            ),
            SettingsSubItem(
                id = "audio_effect_presets",
                titleOf = { it.audioEffect.equalizerPreset },
                subtitleOf = {
                    listOf(
                        it.audioEffect.presetPop,
                        it.audioEffect.presetRock,
                        it.audioEffect.presetVocal,
                        it.audioEffect.presetBassBoost,
                    ).joinToString(" · ")
                },
                keywords = listOf("预设", "风格", "低音增强", "人声", "摇滚", "流行", "古典", "bass", "preset"),
                sectionOf = { it.audioEffect.sectionEqualizer },
            ),
            SettingsSubItem(
                id = "audio_effect_balance",
                titleOf = { it.audioEffect.balance },
                subtitleOf = { it.audioEffect.balanceNote },
                keywords = listOf("声道", "平衡", "左右", "偏音", "声像", "balance", "pan"),
                sectionOf = { it.audioEffect.sectionMixer },
            ),
            SettingsSubItem(
                id = "audio_effect_loudness",
                titleOf = { it.audioEffect.levelingEnabled },
                subtitleOf = { it.audioEffect.levelingEnabledNote },
                keywords = listOf("响度", "音量均衡", "归一化", "防爆音", "防破音", "削顶", "loudness", "normalization"),
                sectionOf = { it.audioEffect.sectionLeveling },
            ),
        ),
        screen = { targetId -> PlaybackSettingsScreen(targetId) },
    ),
    SettingsEntry(
        id = "storage",
        group = SettingsGroup.ESSENTIAL,
        titleOf = { it.settings.itemStorage.title },
        subtitleOf = { it.settings.itemStorage.subtitle },
        icon = Icons.Filled.Storage,
        accent = SettingsAccent.PRIMARY,
        keywords = listOf(
            "下载", "目录", "缓存", "清理", "空间", "存储", "cache", "download",
            // 无损流落盘是磁盘占用最大的一块，用户找它时用的多半是这几个词。
            "歌曲缓存", "无损", "离线", "接口缓存", "命中率",
        ),
        subItems = listOf(
            SettingsSubItem(
                id = "storage_download_dir",
                titleOf = { it.storage.downloadDir },
                subtitleOf = {
                    if (isAndroidPlatform()) it.storage.downloadDirAndroid else it.storage.downloadDirDefault
                },
                keywords = listOf("下载", "目录", "文件夹", "路径", "存储位置", "download", "folder", "path"),
                sectionOf = { it.storage.sectionDownload },
            ),
            SettingsSubItem(
                id = "storage_song_cache_limit",
                titleOf = { it.storage.cacheCapacity },
                subtitleOf = { it.storage.cacheCapacityNote },
                keywords = listOf("缓存容量", "缓存上限", "缓存大小", "配额", "容量上限", "歌曲缓存", "cache limit"),
                sectionOf = { it.storage.sectionSongCache },
            ),
            SettingsSubItem(
                id = "storage_song_cache_inspect",
                titleOf = { it.songCache.screenTitle },
                subtitleOf = { it.storage.cachedSongs },
                keywords = listOf("已缓存", "缓存列表", "查看缓存", "离线歌曲", "歌曲明细", "cache list"),
                sectionOf = { it.storage.sectionSongCache },
            ),
            SettingsSubItem(
                id = "storage_clear_song_cache",
                titleOf = { it.storage.clearSongCache },
                subtitleOf = { it.storage.clearSongCacheNote },
                keywords = listOf("清理歌曲缓存", "清空缓存", "释放空间", "删除缓存", "clear song cache"),
                sectionOf = { it.storage.sectionSongCache },
            ),
            SettingsSubItem(
                id = "storage_clear_image_cache",
                titleOf = { it.storage.clearImageCache },
                subtitleOf = { it.storage.clearImageCacheNote },
                keywords = listOf("清理图片", "封面缓存", "清空图片缓存", "删除图片", "clear image cache"),
                sectionOf = { it.storage.sectionImageCache },
            ),
            SettingsSubItem(
                id = "storage_clear_http_cache",
                titleOf = { it.settings.clearHttpCacheTitle },
                subtitleOf = { it.settings.clearHttpCacheNote },
                keywords = listOf("网络缓存", "接口缓存", "数据缓存", "刷新接口", "clear http cache"),
                sectionOf = { it.storage.sectionImageCache },
            ),
        ),
        screen = { _ -> StorageSettingsScreen() },
    ),
    SettingsEntry(
        id = "shortcuts",
        group = SettingsGroup.ESSENTIAL,
        titleOf = { it.settings.itemShortcuts.title },
        subtitleOf = { it.settings.itemShortcuts.subtitle },
        icon = Icons.Filled.Keyboard,
        accent = SettingsAccent.SECONDARY,
        keywords = listOf(
            "快捷键", "键盘", "热键", "组合键", "键位", "翻页", "外接键盘", "蓝牙键盘", "外设", "音量", "搜索", "下载",
            "shortcut", "hotkey", "keyboard", "pageup", "pagedown", "home", "end",
        ),
        subItems = listOf(
            SettingsSubItem(
                id = "shortcuts_enabled",
                titleOf = { it.shortcuts.shortcutsEnabled },
                subtitleOf = { it.shortcuts.shortcutsEnabledNote },
                keywords = listOf("启用快捷键", "键盘开关", "外接键盘", "bluetooth keyboard", "enable shortcuts"),
                sectionOf = { it.shortcuts.screenTitle },
                requiresKeyboard = true,
            ),
            SettingsSubItem(
                id = "shortcuts_global",
                titleOf = { it.settings.itemShortcuts.title },
                subtitleOf = { it.settings.itemShortcuts.subtitle },
                keywords = listOf(
                    "快捷键", "热键", "键盘", "按键", "空格", "全局快捷键", "翻页",
                    "shortcut", "hotkey", "pageup", "pagedown", "home", "end",
                ),
                sectionOf = { it.shortcuts.screenTitle },
                requiresKeyboard = true,
            ),
        ),
        requiresKeyboard = true,
        screen = { _ -> ShortcutSettingsScreen() },
    ),
    SettingsEntry(
        id = "ai_settings",
        group = SettingsGroup.ACCOUNT_PROVIDER,
        titleOf = { it.ai.settingsTitle },
        subtitleOf = { it.ai.settingsSubtitle },
        icon = Icons.Filled.AutoAwesome,
        accent = SettingsAccent.TERTIARY,
        keywords = listOf(
            "ai", "a2ui", "大模型", "api key", "base uri", "openai", "deepseek", "gemini", "ollama",
            "多模态", "逐字歌词", "卡拉OK", "对齐", "karaoke", "alignment", "multimodal", "智能", "agent",
            "歌词翻译", "翻译", "translate", "translation", "lyrics",
            "接着听", "续播", "智能续播", "queue continue", "auto continue"
        ),
        subItems = listOfNotNull(
            SettingsSubItem(
                id = "ai_provider",
                titleOf = { it.ai.sectionConnection },
                subtitleOf = { it.ai.settingsSubtitle },
                keywords = listOf("ai", "provider", "base uri", "api key", "端点", "密钥", "deepseek", "gemini", "openai"),
                sectionOf = { it.ai.sectionConnection },
            ),
            SettingsSubItem(
                id = "ai_karaoke_alignment",
                titleOf = { it.ai.karaokeAlignmentTitle },
                subtitleOf = { it.ai.karaokeAlignmentNote },
                keywords = listOf("逐字", "卡拉OK", "多模态", "对齐", "歌词", "karaoke", "alignment", "multimodal", "ai"),
                sectionOf = { it.ai.sectionFeatures },
            ),
            SettingsSubItem(
                id = "ai_lyrics_translation",
                titleOf = { it.ai.lyricsTranslationTitle },
                subtitleOf = { it.ai.lyricsTranslationNote },
                keywords = listOf("歌词翻译", "翻译", "外语", "译文", "lyrics", "translation", "translate", "ai"),
                sectionOf = { it.ai.sectionFeatures },
            ),
            SettingsSubItem(
                id = "ai_queue_continue",
                titleOf = { it.ai.queueContinueTitle },
                subtitleOf = { it.ai.queueContinueNote },
                keywords = listOf("接着听", "续播", "智能续播", "队列", "queue", "continue", "auto", "ai"),
                sectionOf = { it.ai.sectionFeatures },
            ),
            SettingsSubItem(
                id = "ai_annual_insights",
                titleOf = { it.ai.annualInsightsTitle },
                subtitleOf = { it.ai.annualInsightsNote },
                keywords = listOf("年度总结", "编年史", "乐评", "歌词题记", "annual", "recap", "chronicle", "ai"),
                sectionOf = { it.ai.sectionFeatures },
            ),
            SettingsSubItem(
                id = "ai_test_connection",
                titleOf = { it.ai.sectionDiagnostics },
                subtitleOf = { it.ai.testConnectionNote },
                keywords = listOf("测试", "延迟", "ping", "连通性", "诊断", "test"),
                sectionOf = { it.ai.sectionDiagnostics },
            ),
            if (cp.player.app.ui.a2ui.A2UI_ENTRY_ENABLED) SettingsSubItem(
                id = "ai_expressive_motion",
                titleOf = { it.ai.motionTitle },
                subtitleOf = { it.ai.motionNote },
                keywords = listOf("动效", "m3e", "expressive", "弹簧", "波形", "触感", "震动", "motion"),
                sectionOf = { it.ai.sectionBehavior },
            ) else null,
        ),
        screen = { targetId -> AiSettingsScreen(targetId) },
    ),
)

private fun accountEntries(): List<SettingsEntry> = listOf(
    SettingsEntry(
        id = "account",
        group = SettingsGroup.ACCOUNT_PROVIDER,
        titleOf = { it.settings.itemAccount.title },
        subtitleOf = { it.settings.itemAccount.subtitle },
        icon = Icons.Filled.Person,
        accent = SettingsAccent.PRIMARY,
        keywords = listOf("账号", "登录", "退出", "扫码", "邮箱", "手机", "多账号", "隔离", "account", "login"),
        subItems = listOf(
            SettingsSubItem(
                id = "account_login_manage",
                titleOf = { it.settings.itemAccount.title },
                subtitleOf = { it.settings.itemAccount.subtitle },
                keywords = listOf("登录", "账号", "扫码", "退出登录", "切换账号", "多账号", "cookie", "login", "account"),
                sectionOf = { it.account.screenTitle },
            ),
        ),
        screen = { _ -> AccountScreen() },
    ),
    SettingsEntry(
        id = "plugins",
        group = SettingsGroup.ACCOUNT_PROVIDER,
        titleOf = { it.pluginRepository.title },
        subtitleOf = { it.pluginRepository.subtitle },
        icon = Icons.Filled.Extension,
        accent = SettingsAccent.SECONDARY,
        keywords = listOf(
            "插件", "音源", "歌词", "仓库", "安装", "更新", "导入", "模块", "切换", "启用", "排序", "优先级",
            "音源配置", "歌词来源", "歌词插件", "provider", "lyrics", "plugin", "repository", "catalog",
            "install", "update", "source", "priority", "module", "settings",
        ),
        subItems = listOf(
            SettingsSubItem(
                id = "plugins_installed",
                titleOf = { it.pluginRepository.installed },
                subtitleOf = { it.pluginRepository.hubSubtitle },
                keywords = listOf(
                    "已安装", "音源", "歌词", "插件", "切换音源", "启用", "排序", "优先级",
                    "provider", "lyrics", "installed", "switch", "priority",
                ),
                sectionOf = { it.pluginRepository.installed },
            ),
            SettingsSubItem(
                id = "plugins_discover",
                titleOf = { it.pluginRepository.discoverPlugins },
                subtitleOf = { it.pluginRepository.discoverHint },
                keywords = listOf(
                    "发现", "浏览", "安装", "插件", "仓库", "音源", "歌词", "下载",
                    "discover", "browse", "install", "catalog", "plugin",
                ),
                sectionOf = { it.pluginRepository.browse },
            ),
            SettingsSubItem(
                id = "plugins_updates",
                titleOf = { it.pluginRepository.checkAllUpdates },
                subtitleOf = { it.pluginRepository.updatesHint },
                keywords = listOf(
                    "更新", "检查更新", "插件更新", "音源更新", "升级", "版本",
                    "update", "upgrade", "version", "check",
                ),
                sectionOf = { it.pluginRepository.updates },
            ),
            SettingsSubItem(
                id = "plugins_repositories",
                titleOf = { it.pluginRepository.repositories },
                subtitleOf = { it.pluginRepository.repositoriesHint },
                keywords = listOf(
                    "仓库", "联网", "自动检查", "HTTPS", "目录", "来源", "信任",
                    "repository", "catalog", "network", "auto check", "source",
                ),
                sectionOf = { it.pluginRepository.repositories },
            ),
        ),
        screen = { target ->
            PluginHubScreen(
                initialView = when (target) {
                    "plugins_discover" -> PluginHubView.DISCOVER
                    "plugins_updates" -> PluginHubView.UPDATES
                    "plugins_repositories" -> PluginHubView.REPOSITORIES
                    else -> PluginHubView.INSTALLED
                },
            )
        },
    ),
)

/**
 * 「连接与集成」分组设置入口。
 */
private fun connectivityEntries(): List<SettingsEntry> = listOf(
    SettingsEntry(
        id = "external_access",
        group = SettingsGroup.CONNECTIVITY,
        titleOf = { it.settings.itemExternalAccess.title },
        subtitleOf = { it.settings.itemExternalAccess.subtitle },
        icon = Icons.Filled.SettingsEthernet,
        accent = SettingsAccent.SECONDARY,
        // 两个方向的词都在：用户不一定记得「拉流」和「推送」分别在哪一页（现在也不分家了）。
        keywords = listOf(
            "服务器", "端口", "绑定", "局域网", "令牌", "token", "端口占用",
            "推送", "接收端", "接口", "第三方", "集成", "外部", "访问",
            "stream", "server", "port", "push", "receiver", "api", "integration",
        ),
        subItems = listOf(
            SettingsSubItem(
                id = "external_access_switch",
                titleOf = { it.externalAccess.enabled },
                subtitleOf = { it.externalAccess.enabledNote },
                keywords = listOf("本地服务", "http服务", "服务器", "服务总开关", "server", "http"),
                sectionOf = { it.externalAccess.sectionService },
            ),
            SettingsSubItem(
                id = "external_access_port_bind",
                titleOf = { it.externalAccess.port },
                subtitleOf = { it.externalAccess.portNote },
                keywords = listOf("端口", "port", "64188", "绑定地址", "局域网", "127.0.0.1", "0.0.0.0", "bind"),
                sectionOf = { it.externalAccess.sectionPort },
            ),
            SettingsSubItem(
                id = "external_access_token",
                titleOf = { it.externalAccess.currentToken },
                subtitleOf = { it.externalAccess.tokenStorageNote },
                keywords = listOf("令牌", "token", "密钥", "鉴权", "bearer", "安全令牌", "auth"),
                sectionOf = { it.externalAccess.sectionToken },
            ),
            SettingsSubItem(
                id = "external_access_data_api",
                titleOf = { it.externalAccess.allowApi },
                subtitleOf = { it.externalAccess.allowApiNote },
                keywords = listOf("数据接口", "读取数据", "第三方", "数据开放", "api", "integration", "rest"),
                sectionOf = { it.externalAccess.sectionThirdParty },
            ),
            SettingsSubItem(
                id = "external_access_webhook",
                titleOf = { it.externalAccess.sectionPush },
                subtitleOf = { it.externalAccess.autoPushNote },
                keywords = listOf("推送", "webhook", "接收端", "事件推送", "push", "receiver"),
                sectionOf = { it.externalAccess.sectionPush },
            ),
        ),
        screen = { _ -> ExternalAccessSettingsScreen() },
    ),
    // 歌词投放与「外部访问」同族：都是「把本机正在发生的事交给别人」。
    // 区别只在出口 —— 那一页给的是 HTTP 接口，这一页给的是系统 UI 与歌词应用。
    SettingsEntry(
        id = "lyric_push",
        group = SettingsGroup.CONNECTIVITY,
        titleOf = { it.lyricPush.entryTitle },
        subtitleOf = { it.lyricPush.entrySubtitle },
        icon = Icons.Filled.Subtitles,
        accent = SettingsAccent.TERTIARY,
        // ⚠️ androidOnly：所有渠道都依赖 Android 的通知/前台服务/SDK，
        // 且两端**不共用设置存储** ⇒ 桌面显示这一页只会得到一堆永不生效的开关。
        androidOnly = true,
        keywords = listOf(
            "歌词", "词幕", "状态栏歌词", "桌面歌词", "锁屏歌词", "超级岛", "灵动岛",
            "实时活动", "通知歌词", "车机", "蓝牙", "投送", "投放", "外发",
            "lyric", "lyricon", "superlyric", "super island", "hyperos", "coloros",
            "oplus", "flyme", "ticker", "live update", "lock screen", "notification",
        ),
        subItems = listOf(
            SettingsSubItem(
                id = "lyric_push_status_bar",
                titleOf = { it.settings.lyricPushStatusBarTitle },
                subtitleOf = { it.settings.lyricPushStatusBarNote },
                keywords = listOf("状态栏歌词", "通知歌词", "灵动岛", "超级岛", "实时活动", "胶囊", "ticker"),
                sectionOf = { it.settings.lyricPushSystemSection },
                androidOnly = true,
            ),
            SettingsSubItem(
                id = "lyric_push_floating",
                titleOf = { it.settings.lyricPushFloatingTitle },
                subtitleOf = { it.settings.lyricPushFloatingNote },
                keywords = listOf("桌面歌词", "悬浮窗", "浮窗歌词", "悬浮歌词", "floating lyrics"),
                sectionOf = { it.settings.lyricPushSystemSection },
                androidOnly = true,
            ),
            SettingsSubItem(
                id = "lyric_push_lock_screen",
                titleOf = { it.settings.lyricPushLockScreenTitle },
                subtitleOf = { it.settings.lyricPushLockScreenNote },
                keywords = listOf("锁屏歌词", "熄屏歌词", "锁屏显示", "lock screen"),
                sectionOf = { it.settings.lyricPushSystemSection },
                androidOnly = true,
            ),
        ),
        screen = { _ -> LyricPushSettingsScreen() },
    ),
    SettingsEntry(
        id = "standby",
        group = SettingsGroup.CONNECTIVITY,
        titleOf = { it.settings.itemStandby.title },
        subtitleOf = { it.settings.itemStandby.subtitle },
        icon = Icons.Filled.Wifi,
        accent = SettingsAccent.PRIMARY,
        keywords = listOf(
            "设备", "同步", "保活", "后台", "常驻", "熄屏", "锁屏", "掉线", "搜不到",
            "设备发现", "局域网", "听歌记录", "wifi", "组播", "standby", "sync", "keepalive",
        ),
        subItems = listOf(
            SettingsSubItem(
                id = "standby_battery",
                titleOf = { it.playback.batteryWhitelist },
                subtitleOf = { it.playback.batteryWhitelistOff },
                keywords = listOf("电池优化", "白名单", "后台保活", "防杀后台", "熄屏中断", "keepalive"),
                sectionOf = { it.playback.sectionBackground },
                androidOnly = true,
            ),
            SettingsSubItem(
                id = "standby_wifi_lock",
                titleOf = { it.standby.aggressiveStandby },
                subtitleOf = { it.standby.aggressiveStandbyNote },
                keywords = listOf("wifi锁", "组播锁", "网络休眠", "息屏断连", "multicast", "wifi lock"),
                sectionOf = { it.standby.sectionKeepAlive },
                androidOnly = true,
            ),
            SettingsSubItem(
                id = "standby_device_sync",
                titleOf = { it.standby.autoSync },
                subtitleOf = { it.standby.autoSyncNote },
                keywords = listOf("设备同步", "局域网同步", "对等设备", "听歌记录同步", "handoff", "sync"),
                sectionOf = { it.standby.sectionAutoSync },
            ),
        ),
        screen = { _ -> StandbySettingsScreen() },
    ),
    // 「谁开了私信推送」的全貌 + 总开关 + 桌面关窗去向，都收在这一页。
    // 归在「连接与集成」而不是「通用」：它与「应用怎么和外界打交道」（这里指通知中心）
    // 同一类，且与 [StandbySettingsScreen] 的「后台常驻」是同一件事的两面 ——
    // 桌面端只有常驻托盘才收得到通知，两页的说明互相引用。
    SettingsEntry(
        id = "msg_notify",
        group = SettingsGroup.CONNECTIVITY,
        titleOf = { it.messageNotify.settingsTitle },
        subtitleOf = { it.messageNotify.settingsSubtitle },
        icon = Icons.Filled.Notifications,
        accent = SettingsAccent.SECONDARY,
        keywords = listOf(
            "消息", "私信", "通知", "推送", "提醒", "铃铛", "联系人",
            "托盘", "常驻", "最小化", "关窗",
            "notification", "notify", "message", "tray", "minimize",
        ),
        subItems = listOf(
            SettingsSubItem(
                id = "msg_notify_notifications",
                titleOf = { it.messageNotify.masterLabel },
                subtitleOf = { it.messageNotify.settingsSubtitle },
                keywords = listOf("消息", "私信", "通知", "提醒", "评论通知", "notification", "message"),
                sectionOf = { it.messageNotify.settingsTitle },
            ),
            SettingsSubItem(
                id = "msg_notify_tray",
                titleOf = { it.messageNotify.closeDialogMinimize },
                subtitleOf = { it.messageNotify.closeBehaviorHint },
                keywords = listOf("托盘", "系统托盘", "最小化", "关闭窗口", "后台播放", "关窗", "tray", "minimize"),
                sectionOf = { it.settings.desktopBehaviorSection },
                desktopOnly = true,
            ),
            SettingsSubItem(
                id = "msg_notify_close_behavior",
                titleOf = { it.messageNotify.closeBehaviorLabel },
                subtitleOf = { it.messageNotify.closeBehaviorHint },
                keywords = listOf("关闭行为", "关窗", "托盘", "退出", "询问", "close behavior"),
                sectionOf = { it.settings.desktopBehaviorSection },
                desktopOnly = true,
            ),
            SettingsSubItem(
                id = "msg_notify_startup",
                titleOf = { it.settings.autoStartTitle },
                subtitleOf = { it.settings.autoStartNote },
                keywords = listOf("开机启动", "自启动", "随系统启动", "开机自启", "autostart", "startup"),
                sectionOf = { it.settings.desktopBehaviorSection },
                desktopOnly = true,
            ),
        ),
        screen = { _ -> MessageNotifySettingsScreen() },
    ),
    SettingsEntry(
        id = "scrobble",
        group = SettingsGroup.ACCOUNT_PROVIDER,
        titleOf = { it.scrobble.entryTitle },
        subtitleOf = { it.scrobble.entrySubtitle },
        icon = Icons.Filled.CloudSync,
        accent = SettingsAccent.PRIMARY,
        keywords = listOf(
            "lastfm", "last.fm", "scrobble", "打卡", "听歌记录", "正在播放", "now playing", "红心", "外部同步",
        ),
        subItems = listOf(
            SettingsSubItem(
                id = "scrobble_lastfm",
                titleOf = { it.scrobble.lastFmTitle },
                subtitleOf = { it.scrobble.entrySubtitle },
                keywords = listOf("lastfm", "last.fm", "打卡", "记录"),
                sectionOf = { it.scrobble.sectionPlatforms },
            ),
            SettingsSubItem(
                id = "scrobble_offline_queue",
                titleOf = { it.scrobble.sectionQueue },
                subtitleOf = { it.scrobble.screenNote },
                keywords = listOf("离线", "重试", "队列", "queue"),
                sectionOf = { it.scrobble.sectionQueue },
            ),
        ),
        screen = { _ -> ScrobbleSettingsScreen() },
    ),
    SettingsEntry(
        id = "insights_settings",
        group = SettingsGroup.ACCOUNT_PROVIDER,
        titleOf = { it.insights.insightsSettingsTitle },
        subtitleOf = { it.insights.insightsSettingsSubtitle },
        icon = Icons.Filled.History,
        accent = SettingsAccent.SECONDARY,
        keywords = listOf(
            "听歌记录", "历史", "无痕", "年度总结", "年度报告", "时机", "导出", "导入", "备份",
            "insights", "history", "incognito", "annual", "wrapped", "recap", "export", "import",
        ),
        subItems = listOf(
            SettingsSubItem(
                id = "insights_recording",
                titleOf = { it.insights.recordingEnabledTitle },
                subtitleOf = { it.insights.incognitoTitle },
                keywords = listOf("听歌记录", "无痕", "门槛", "recording", "incognito"),
                sectionOf = { it.insights.sectionRecording },
            ),
            SettingsSubItem(
                id = "insights_annual_timing",
                titleOf = { it.insights.annualTimingModeTitle },
                subtitleOf = { it.insights.annualPreviewNowTitle },
                keywords = listOf("年度总结", "时机", "年末", "预览", "annual", "wrapped", "timing"),
                sectionOf = { it.insights.sectionAnnualTiming },
            ),
            SettingsSubItem(
                id = "insights_backup",
                titleOf = { it.insights.exportHistoryTitle },
                subtitleOf = { it.insights.importHistoryTitle },
                keywords = listOf("导出", "导入", "jsonl", "清空", "export", "import", "backup"),
                sectionOf = { it.insights.sectionBackup },
            ),
        ),
        screen = { _ -> InsightsSettingsScreen() },
    ),
)

private fun developerEntries(): List<SettingsEntry> = listOf(
    SettingsEntry(
        id = "diagnostics",
        group = SettingsGroup.DEVELOPER,
        titleOf = { it.settings.itemDiagnostics.title },
        subtitleOf = { it.settings.itemDiagnostics.subtitle },
        icon = Icons.Filled.BugReport,
        accent = SettingsAccent.TERTIARY,
        keywords = listOf("调试", "健康", "体检", "自检", "接口测试", "日志", "接口", "错误", "health", "debug", "log", "probe"),
        subItems = listOf(
            SettingsSubItem(
                id = "diagnostics_system_info",
                titleOf = { it.health.diagnosticTitle },
                subtitleOf = { it.health.diagnosticSubtitle },
                keywords = listOf("系统信息", "环境", "内存", "jvm", "网络测试", "连通性", "health", "system"),
                sectionOf = { it.health.screenTitle },
            ),
            SettingsSubItem(
                id = "diagnostics_export_logs",
                titleOf = { it.health.tabLogs },
                subtitleOf = { it.health.runtimeDiagnostics },
                keywords = listOf("日志", "导出日志", "控制台", "错误排查", "log", "export"),
                sectionOf = { it.health.screenTitle },
            ),
        ),
        screen = { _ -> HealthScreen() },
    ),
    SettingsEntry(
        id = "render_tuning",
        group = SettingsGroup.DEVELOPER,
        titleOf = { it.settings.itemRenderTuning.title },
        subtitleOf = { it.settings.itemRenderTuning.subtitle },
        icon = Icons.Filled.Memory,
        accent = SettingsAccent.PRIMARY,
        keywords = listOf("渲染", "后端", "垂直同步", "vsync", "撕裂", "卡顿", "显卡", "render", "gpu"),
        desktopOnly = true,
        // 排查向功能：给遇到 VRR 闪烁等问题的开发者留的对照开关，
        // 不希望普通用户误入后把渲染后端改乱，故仅 debug 构建展示。
        debugOnly = true,
        subItems = listOf(
            SettingsSubItem(
                id = "render_tuning_backend",
                titleOf = { it.settings.renderTuningBackendTitle },
                subtitleOf = { it.settings.renderTuningBackendNote },
                keywords = listOf("渲染后端", "directx", "opengl", "vulkan", "显卡", "gpu", "skia", "backend"),
                sectionOf = { it.settings.renderTuningSection },
                desktopOnly = true,
                debugOnly = true,
            ),
            SettingsSubItem(
                id = "render_tuning_vsync",
                titleOf = { it.settings.renderTuningVsyncTitle },
                subtitleOf = { it.settings.renderTuningVsyncNote },
                keywords = listOf("垂直同步", "vsync", "撕裂", "刷新率", "帧率", "掉帧"),
                sectionOf = { it.settings.renderTuningSection },
                desktopOnly = true,
                debugOnly = true,
            ),
            SettingsSubItem(
                id = "render_tuning_vrr",
                titleOf = { it.settings.renderTuningVrrTitle },
                subtitleOf = { it.settings.renderTuningVrrNote },
                keywords = listOf("vrr", "g-sync", "gsync", "可变刷新率", "刷新率", "闪烁", "nvidia", "驱动"),
                sectionOf = { it.settings.renderTuningSection },
                desktopOnly = true,
                debugOnly = true,
            ),
            SettingsSubItem(
                id = "render_tuning_low_latency",
                titleOf = { it.settings.renderTuningLowLatencyTitle },
                subtitleOf = { it.settings.renderTuningLowLatencyNote },
                keywords = listOf("reflex", "anti-lag", "antilag", "antilag2", "低延迟", "nvidia", "amd", "radeon", "延迟"),
                sectionOf = { it.settings.renderTuningSection },
                desktopOnly = true,
                debugOnly = true,
            ),
        ),
        screen = { _ -> RenderTuningSettingsScreen() },
    ),
    SettingsEntry(
        id = "onboarding",
        group = SettingsGroup.DEVELOPER,
        titleOf = { it.settings.itemOnboarding.title },
        subtitleOf = { it.settings.itemOnboarding.subtitle },
        icon = Icons.Filled.WavingHand,
        accent = SettingsAccent.SECONDARY,
        keywords = listOf("引导", "教程", "新手", "onboarding", "tutorial"),
        // 主要用于开发期验证引导流程的改动；正式版用户没有重看的场景。
        debugOnly = true,
        subItems = listOf(
            SettingsSubItem(
                id = "onboarding_guide",
                titleOf = { it.settings.itemOnboarding.title },
                subtitleOf = { it.settings.itemOnboarding.subtitle },
                keywords = listOf("引导", "新手", "教程", "入门", "帮助", "onboarding"),
                sectionOf = { it.settings.itemOnboarding.title },
                debugOnly = true,
            ),
        ),
        screen = { _ -> OnboardingScreen(replay = true) },
    ),
    SettingsEntry(
        id = "feature_flags",
        group = SettingsGroup.DEVELOPER,
        titleOf = { it.settings.itemFeatureFlags.title },
        subtitleOf = { it.settings.itemFeatureFlags.subtitle },
        icon = Icons.Filled.Flag,
        accent = SettingsAccent.TERTIARY,
        keywords = listOf("feature", "flag", "开关", "实验", "灰度", "调试", "toggle", "a2ui"),
        // 统一 Feature Flag 调试页：仅 debug 渠道或本地运行展示，避免正式版用户误触实验开关。
        debugOnly = true,
        screen = { _ -> FeatureFlagsSettingsScreen() },
    ),
)

private fun aboutEntries(): List<SettingsEntry> = listOf(
    SettingsEntry(
        id = "about",
        group = SettingsGroup.ABOUT,
        titleOf = { it.settings.itemAbout.title },
        subtitleOf = { it.settings.itemAbout.subtitle },
        icon = Icons.Filled.Info,
        accent = SettingsAccent.SECONDARY,
        keywords = listOf("版本", "更新", "项目", "主页", "赞助", "支持", "about", "version", "update"),
        subItems = listOf(
            SettingsSubItem(
                id = "about_version_update",
                titleOf = { it.about.checkUpdate },
                subtitleOf = { it.settings.itemAbout.subtitle },
                keywords = listOf("版本", "更新", "检查更新", "升级", "最新版", "version", "update"),
                sectionOf = { it.about.screenTitle },
            ),
            SettingsSubItem(
                id = "about_github_sponsor",
                titleOf = { it.about.githubProject },
                subtitleOf = { it.about.sponsorDeveloperSubtitle },
                keywords = listOf("开源", "主页", "github", "赞助", "鸣谢", "支持", "sponsor"),
                sectionOf = { it.about.projectSection },
            ),
        ),
        screen = { _ -> AboutScreen() },
    ),
)
