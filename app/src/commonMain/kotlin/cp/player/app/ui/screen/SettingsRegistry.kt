package cp.player.app.ui.screen

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.SettingsEthernet
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.WavingHand
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.ui.graphics.vector.ImageVector
import cp.player.app.i18n.CpStrings
import cp.player.app.platform.isAndroidPlatform
import cp.player.app.platform.isHardwareKeyboardConnected
import cp.player.app.ui.navigation.RoutePage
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

internal data class SettingTarget(val entry: SettingsEntry, val subItem: SettingsSubItem)

internal data class SettingsMatches(
    val targets: List<SettingTarget>,
    val groups: List<SettingsEntry>,
) {
    fun openFirst(open: (SettingsEntry, String?) -> Unit) {
        val target = targets.firstOrNull()
        val entry = target?.entry ?: groups.firstOrNull() ?: return
        open(entry, target?.subItem?.id)
    }
}

private val searchWhitespace = Regex("\\s+")

/** 每个词都必须命中，不同词可以分别命中标题、说明、分组或关键词。 */
internal fun searchSettings(
    entries: List<SettingsEntry>,
    query: String,
    strings: CpStrings,
    isTablet: Boolean,
    hasHardwareKeyboard: Boolean,
    isMobilePreview: Boolean,
): SettingsMatches {
    if (query.isBlank()) return SettingsMatches(emptyList(), emptyList())
    val tokens = query.trim().lowercase().split(searchWhitespace)
    fun matches(keywords: List<String>, vararg labels: String?): Boolean {
        val fields = (keywords + labels.filterNotNull()).map { it.lowercase() }
        return tokens.all { token -> fields.any { token in it } }
    }

    val targets = mutableListOf<SettingTarget>()
    val groups = mutableListOf<SettingsEntry>()
    for (entry in entries) {
        if (matches(entry.keywords, entry.titleOf(strings), entry.subtitleOf(strings))) groups += entry
        for (item in entry.visibleSubItems(isTablet, hasHardwareKeyboard, isMobilePreview)) {
            val title = item.titleOf(strings)
            if (matches(item.keywords, title, item.subtitleOf?.invoke(strings), item.sectionOf?.invoke(strings))) {
                targets += SettingTarget(entry, item)
            }
        }
    }
    return SettingsMatches(targets, groups)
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

/** 子项注册 DSL 作用域，支持按分区与平台条件批量声明 [SettingsSubItem]。 */
internal class SubItemListScope(
    private val items: MutableList<SettingsSubItem>,
    private val defaultSectionOf: ((CpStrings) -> String)? = null,
    private val defaultDesktopOnly: Boolean = false,
    private val defaultAndroidOnly: Boolean = false,
    private val defaultMobileOnly: Boolean = false,
    private val defaultDebugOnly: Boolean = false,
    private val defaultHideOnTablet: Boolean = false,
    private val defaultRequiresKeyboard: Boolean = false,
) {
    fun section(
        sectionOf: ((CpStrings) -> String)? = defaultSectionOf,
        desktopOnly: Boolean = defaultDesktopOnly,
        androidOnly: Boolean = defaultAndroidOnly,
        mobileOnly: Boolean = defaultMobileOnly,
        debugOnly: Boolean = defaultDebugOnly,
        hideOnTablet: Boolean = defaultHideOnTablet,
        requiresKeyboard: Boolean = defaultRequiresKeyboard,
        block: SubItemListScope.() -> Unit,
    ) {
        SubItemListScope(
            items = items,
            defaultSectionOf = sectionOf,
            defaultDesktopOnly = desktopOnly,
            defaultAndroidOnly = androidOnly,
            defaultMobileOnly = mobileOnly,
            defaultDebugOnly = debugOnly,
            defaultHideOnTablet = hideOnTablet,
            defaultRequiresKeyboard = requiresKeyboard,
        ).block()
    }

    fun item(
        id: String,
        titleOf: (CpStrings) -> String,
        subtitleOf: ((CpStrings) -> String)? = null,
        keywords: List<String> = emptyList(),
        sectionOf: ((CpStrings) -> String)? = defaultSectionOf,
        desktopOnly: Boolean = defaultDesktopOnly,
        androidOnly: Boolean = defaultAndroidOnly,
        mobileOnly: Boolean = defaultMobileOnly,
        debugOnly: Boolean = defaultDebugOnly,
        hideOnTablet: Boolean = defaultHideOnTablet,
        requiresKeyboard: Boolean = defaultRequiresKeyboard,
    ) {
        items += SettingsSubItem(
            id = id,
            titleOf = titleOf,
            subtitleOf = subtitleOf,
            keywords = keywords,
            sectionOf = sectionOf,
            desktopOnly = desktopOnly,
            androidOnly = androidOnly,
            mobileOnly = mobileOnly,
            debugOnly = debugOnly,
            hideOnTablet = hideOnTablet,
            requiresKeyboard = requiresKeyboard,
        )
    }
}

internal fun subItems(block: SubItemListScope.() -> Unit): List<SettingsSubItem> =
    buildList { SubItemListScope(this).block() }

internal fun joinLabels(vararg labels: String): String = labels.joinToString(" · ")

private fun accountEntries(): List<SettingsEntry> = listOf(
    SettingsEntry(
        id = "account",
        group = SettingsGroup.ACCOUNT_PROVIDER,
        titleOf = { it.settings.itemAccount.title },
        subtitleOf = { it.settings.itemAccount.subtitle },
        icon = Icons.Filled.Person,
        accent = SettingsAccent.PRIMARY,
        keywords = listOf("账号", "登录", "退出", "扫码", "邮箱", "手机", "多账号", "隔离", "account", "login"),
        subItems = subItems {
            item(
                id = "account_login_manage",
                titleOf = { it.settings.itemAccount.title },
                subtitleOf = { it.settings.itemAccount.subtitle },
                keywords = listOf("登录", "账号", "扫码", "退出登录", "切换账号", "多账号", "cookie", "login", "account"),
                sectionOf = { it.account.screenTitle },
            )
        },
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
        subItems = subItems {
            item(
                id = "plugins_installed",
                titleOf = { it.pluginRepository.installed },
                subtitleOf = { it.pluginRepository.hubSubtitle },
                keywords = listOf(
                    "已安装", "音源", "歌词", "插件", "切换音源", "启用", "排序", "优先级",
                    "provider", "lyrics", "installed", "switch", "priority",
                ),
                sectionOf = { it.pluginRepository.installed },
            )
            item(
                id = "plugins_discover",
                titleOf = { it.pluginRepository.discoverPlugins },
                subtitleOf = { it.pluginRepository.discoverHint },
                keywords = listOf(
                    "发现", "浏览", "安装", "插件", "仓库", "音源", "歌词", "下载",
                    "discover", "browse", "install", "catalog", "plugin",
                ),
                sectionOf = { it.pluginRepository.browse },
            )
            item(
                id = "plugins_updates",
                titleOf = { it.pluginRepository.checkAllUpdates },
                subtitleOf = { it.pluginRepository.updatesHint },
                keywords = listOf(
                    "更新", "检查更新", "插件更新", "音源更新", "升级", "版本",
                    "update", "upgrade", "version", "check",
                ),
                sectionOf = { it.pluginRepository.updates },
            )
            item(
                id = "plugins_repositories",
                titleOf = { it.pluginRepository.repositories },
                subtitleOf = { it.pluginRepository.repositoriesHint },
                keywords = listOf(
                    "仓库", "联网", "自动检查", "HTTPS", "目录", "来源", "信任",
                    "repository", "catalog", "network", "auto check", "source",
                ),
                sectionOf = { it.pluginRepository.repositories },
            )
        },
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
        subItems = subItems {
            item(
                id = "external_access_switch",
                titleOf = { it.externalAccess.enabled },
                subtitleOf = { it.externalAccess.enabledNote },
                keywords = listOf("本地服务", "http服务", "服务器", "服务总开关", "server", "http"),
                sectionOf = { it.externalAccess.sectionService },
            )
            item(
                id = "external_access_port_bind",
                titleOf = { it.externalAccess.port },
                subtitleOf = { it.externalAccess.portNote },
                keywords = listOf("端口", "port", "64188", "绑定地址", "局域网", "127.0.0.1", "0.0.0.0", "bind"),
                sectionOf = { it.externalAccess.sectionPort },
            )
            item(
                id = "external_access_token",
                titleOf = { it.externalAccess.currentToken },
                subtitleOf = { it.externalAccess.tokenStorageNote },
                keywords = listOf("令牌", "token", "密钥", "鉴权", "bearer", "安全令牌", "auth"),
                sectionOf = { it.externalAccess.sectionToken },
            )
            item(
                id = "external_access_data_api",
                titleOf = { it.externalAccess.allowApi },
                subtitleOf = { it.externalAccess.allowApiNote },
                keywords = listOf("数据接口", "读取数据", "第三方", "数据开放", "api", "integration", "rest"),
                sectionOf = { it.externalAccess.sectionThirdParty },
            )
            item(
                id = "external_access_webhook",
                titleOf = { it.externalAccess.sectionPush },
                subtitleOf = { it.externalAccess.autoPushNote },
                keywords = listOf("推送", "webhook", "接收端", "事件推送", "push", "receiver"),
                sectionOf = { it.externalAccess.sectionPush },
            )
        },
        screen = { _ -> ExternalAccessSettingsScreen() },
    ),
    // 桌面 / 悬浮歌词（跨平台）：独立透明浮窗，桌面与 Android 共用本页配置。
    SettingsEntry(
        id = "floating_lyrics",
        group = SettingsGroup.CONNECTIVITY,
        titleOf = { s ->
            if (s === cp.player.app.i18n.CpStringsEn) {
                cp.player.app.i18n.FloatingLyricsStringsEn.entryTitle
            } else {
                cp.player.app.i18n.FloatingLyricsStringsZh.entryTitle
            }
        },
        subtitleOf = { s ->
            val fs = if (s === cp.player.app.i18n.CpStringsEn) {
                cp.player.app.i18n.FloatingLyricsStringsEn
            } else {
                cp.player.app.i18n.FloatingLyricsStringsZh
            }
            if (cp.player.app.lyrics.floating.FloatingLyricsPlatformControl.isDesktopWindow) {
                fs.entrySubtitleDesktop
            } else {
                fs.entrySubtitleAndroid
            }
        },
        icon = Icons.Filled.Lyrics,
        accent = SettingsAccent.SECONDARY,
        keywords = listOf(
            "桌面歌词", "悬浮歌词", "浮窗歌词", "歌词浮窗", "透明歌词", "鼠标穿透", "触摸穿透",
            "锁定歌词", "逐字歌词", "卡拉ok", "desktop lyrics", "floating lyrics", "overlay lyrics",
            "click through", "karaoke",
        ),
        screen = { _ -> FloatingLyricsSettingsScreen() },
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
        subItems = subItems {
            section({ it.settings.lyricPushSystemSection }, androidOnly = true) {
                item(
                    id = "lyric_push_status_bar",
                    titleOf = { it.settings.lyricPushStatusBarTitle },
                    subtitleOf = { it.settings.lyricPushStatusBarNote },
                    keywords = listOf("状态栏歌词", "通知歌词", "灵动岛", "超级岛", "实时活动", "胶囊", "ticker"),
                )
                item(
                    id = "lyric_push_floating",
                    titleOf = { it.settings.lyricPushFloatingTitle },
                    subtitleOf = { it.settings.lyricPushFloatingNote },
                    keywords = listOf("桌面歌词", "悬浮窗", "浮窗歌词", "悬浮歌词", "floating lyrics"),
                )
                item(
                    id = "lyric_push_lock_screen",
                    titleOf = { it.settings.lyricPushLockScreenTitle },
                    subtitleOf = { it.settings.lyricPushLockScreenNote },
                    keywords = listOf("锁屏歌词", "熄屏歌词", "锁屏显示", "lock screen"),
                )
            }
        },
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
        subItems = subItems {
            item(
                id = "standby_battery",
                titleOf = { it.playback.batteryWhitelist },
                subtitleOf = { it.playback.batteryWhitelistOff },
                keywords = listOf("电池优化", "白名单", "后台保活", "防杀后台", "熄屏中断", "keepalive"),
                sectionOf = { it.playback.sectionBackground },
                androidOnly = true,
            )
            item(
                id = "standby_wifi_lock",
                titleOf = { it.standby.aggressiveStandby },
                subtitleOf = { it.standby.aggressiveStandbyNote },
                keywords = listOf("wifi锁", "组播锁", "网络休眠", "息屏断连", "multicast", "wifi lock"),
                sectionOf = { it.standby.sectionKeepAlive },
                androidOnly = true,
            )
            item(
                id = "standby_device_sync",
                titleOf = { it.standby.autoSync },
                subtitleOf = { it.standby.autoSyncNote },
                keywords = listOf("设备同步", "局域网同步", "对等设备", "听歌记录同步", "handoff", "sync"),
                sectionOf = { it.standby.sectionAutoSync },
            )
        },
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
        subItems = subItems {
            item(
                id = "msg_notify_notifications",
                titleOf = { it.messageNotify.masterLabel },
                subtitleOf = { it.messageNotify.settingsSubtitle },
                keywords = listOf("消息", "私信", "通知", "提醒", "评论通知", "notification", "message"),
                sectionOf = { it.messageNotify.settingsTitle },
            )
            section({ it.settings.desktopBehaviorSection }, desktopOnly = true) {
                item(
                    id = "msg_notify_tray",
                    titleOf = { it.messageNotify.closeDialogMinimize },
                    subtitleOf = { it.messageNotify.closeBehaviorHint },
                    keywords = listOf("托盘", "系统托盘", "最小化", "关闭窗口", "后台播放", "关窗", "tray", "minimize"),
                )
                item(
                    id = "msg_notify_close_behavior",
                    titleOf = { it.messageNotify.closeBehaviorLabel },
                    subtitleOf = { it.messageNotify.closeBehaviorHint },
                    keywords = listOf("关闭行为", "关窗", "托盘", "退出", "询问", "close behavior"),
                )
                item(
                    id = "msg_notify_startup",
                    titleOf = { it.settings.autoStartTitle },
                    subtitleOf = { it.settings.autoStartNote },
                    keywords = listOf("开机启动", "自启动", "随系统启动", "开机自启", "autostart", "startup"),
                )
            }
        },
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
        subItems = subItems {
            item(
                id = "scrobble_lastfm",
                titleOf = { it.scrobble.lastFmTitle },
                subtitleOf = { it.scrobble.entrySubtitle },
                keywords = listOf("lastfm", "last.fm", "打卡", "记录"),
                sectionOf = { it.scrobble.sectionPlatforms },
            )
            item(
                id = "scrobble_offline_queue",
                titleOf = { it.scrobble.sectionQueue },
                subtitleOf = { it.scrobble.screenNote },
                keywords = listOf("离线", "重试", "队列", "queue"),
                sectionOf = { it.scrobble.sectionQueue },
            )
        },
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
        subItems = subItems {
            item(
                id = "insights_recording",
                titleOf = { it.insights.recordingEnabledTitle },
                subtitleOf = { it.insights.incognitoTitle },
                keywords = listOf("听歌记录", "无痕", "门槛", "recording", "incognito"),
                sectionOf = { it.insights.sectionRecording },
            )
            item(
                id = "insights_annual_timing",
                titleOf = { it.insights.annualTimingModeTitle },
                subtitleOf = { it.insights.annualPreviewNowTitle },
                keywords = listOf("年度总结", "时机", "年末", "预览", "annual", "wrapped", "timing"),
                sectionOf = { it.insights.sectionAnnualTiming },
            )
            item(
                id = "insights_backup",
                titleOf = { it.insights.exportHistoryTitle },
                subtitleOf = { it.insights.importHistoryTitle },
                keywords = listOf("导出", "导入", "jsonl", "清空", "export", "import", "backup"),
                sectionOf = { it.insights.sectionBackup },
            )
        },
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
        keywords = listOf("调试", "健康", "体检", "自检", "接口测试", "日志", "运行日志", "断点", "flick", "flickengine", "usb", "独占", "接口", "错误", "health", "debug", "log", "probe", "exclusive"),
        subItems = subItems {
            section({ it.health.screenTitle }) {
                item(
                    id = "diagnostics_system_info",
                    titleOf = { it.health.diagnosticTitle },
                    subtitleOf = { it.health.diagnosticSubtitle },
                    keywords = listOf("系统信息", "环境", "内存", "jvm", "网络测试", "连通性", "health", "system"),
                )
                item(
                    id = "diagnostics_export_logs",
                    titleOf = { it.health.tabLogs },
                    subtitleOf = { it.health.runtimeDiagnostics },
                    keywords = listOf("日志", "导出日志", "控制台", "错误排查", "log", "export"),
                )
            }
        },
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
        subItems = subItems {
            section({ it.settings.renderTuningSection }, desktopOnly = true, debugOnly = true) {
                item(
                    id = "render_tuning_backend",
                    titleOf = { it.settings.renderTuningBackendTitle },
                    subtitleOf = { it.settings.renderTuningBackendNote },
                    keywords = listOf("渲染后端", "directx", "opengl", "vulkan", "显卡", "gpu", "skia", "backend"),
                )
                item(
                    id = "render_tuning_vsync",
                    titleOf = { it.settings.renderTuningVsyncTitle },
                    subtitleOf = { it.settings.renderTuningVsyncNote },
                    keywords = listOf("垂直同步", "vsync", "撕裂", "刷新率", "帧率", "掉帧"),
                )
                item(
                    id = "render_tuning_vrr",
                    titleOf = { it.settings.renderTuningVrrTitle },
                    subtitleOf = { it.settings.renderTuningVrrNote },
                    keywords = listOf("vrr", "g-sync", "gsync", "可变刷新率", "刷新率", "闪烁", "nvidia", "驱动"),
                )
                item(
                    id = "render_tuning_low_latency",
                    titleOf = { it.settings.renderTuningLowLatencyTitle },
                    subtitleOf = { it.settings.renderTuningLowLatencyNote },
                    keywords = listOf("reflex", "anti-lag", "antilag", "antilag2", "低延迟", "nvidia", "amd", "radeon", "延迟"),
                )
            }
        },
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
        subItems = subItems {
            item(
                id = "onboarding_guide",
                titleOf = { it.settings.itemOnboarding.title },
                subtitleOf = { it.settings.itemOnboarding.subtitle },
                keywords = listOf("引导", "新手", "教程", "入门", "帮助", "onboarding"),
                sectionOf = { it.settings.itemOnboarding.title },
                debugOnly = true,
            )
        },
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
        subItems = subItems {
            item(
                id = "about_version_update",
                titleOf = { it.about.checkUpdate },
                subtitleOf = { it.settings.itemAbout.subtitle },
                keywords = listOf("版本", "更新", "检查更新", "升级", "最新版", "version", "update"),
                sectionOf = { it.about.screenTitle },
            )
            item(
                id = "about_github_sponsor",
                titleOf = { it.about.githubProject },
                subtitleOf = { it.about.sponsorDeveloperSubtitle },
                keywords = listOf("开源", "主页", "github", "赞助", "鸣谢", "支持", "sponsor"),
                sectionOf = { it.about.projectSection },
            )
        },
        screen = { _ -> AboutScreen() },
    ),
)
