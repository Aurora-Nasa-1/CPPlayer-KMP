package cp.player.app.i18n

/**
 * 主导航的文案：底部 tab、桌面侧栏分组 / 入口、窗口 chrome 上的全局入口。
 *
 * 单独成组而不是散进各页：这些字是**跨页面共享的导航骨架**（`首页` 既是 tab 名，
 * 也是桌面标题栏的页面标题；`消息` 同时出现在侧栏、手机顶栏与窗口标题栏）。
 * 散在各处就会出现同一个入口两种译法。
 */
interface NavigationStrings {
    // —— 四个主 tab ——
    val tabHome: String
    val tabSearch: String
    val tabDynamic: String
    val tabLibrary: String

    // —— 侧栏分组标题 ——
    val sectionDiscover: String
    val sectionMyMusic: String
    val sectionMyPlaylists: String

    // —— 手机侧栏 hub：快捷方式分组与编辑入口 ——
    val sectionShortcuts: String
    val editShortcuts: String

    // —— 侧栏 / 全局入口 ——
    val likedMusic: String
    val localMusic: String
    val recentPlays: String
    val downloads: String
    val insights: String
    val aiAssistant: String
    val messages: String
    val scanQr: String
    val settings: String
    val account: String

    // —— 侧栏折叠与名片交互 ——
    val collapseSidebar: String
    val expandSidebar: String
    val musicSpace: String
    val switchAccount: String
    val switchAccountHint: String
    val profileOrSwitchHint: String
    val viewProfile: String

    // —— 本地音乐内的子页标题 ——
    val localLiked: String
    val localPlaylists: String

    /** 侧栏「查看全部 N 个歌单」。 */
    fun allPlaylists(count: Int): String

    /** 侧栏歌单副标题「N 首」。 */
    fun playlistTrackCount(count: Int): String

    // —— 界面设置：导航与音源支持 ——
    val settingsSectionMainTab: String
    val settingsReplaceSearchTitle: String
    val settingsReplaceSearchOff: String
    val settingsReplaceSearchOn: String
    val settingsReplaceSearchHidden: String
    fun settingsReplaceSearchPending(status: String): String
    val settingsReplaceSearchHint: String
    val settingsSectionVisibility: String
    val settingsHideDynamicTitle: String
    val settingsHideDynamicHint: String
    val settingsHideMessagesTitle: String
    val settingsHideMessagesHint: String
    val settingsVisibilityNote: String
    val settingsSectionProviderSupport: String
    val settingsSupportTitle: String
    val settingsSupportHint: String
    val settingsFeatureDynamic: String
    val settingsFeatureMessages: String
    val settingsFeatureSearch: String
    val settingsFeatureMainDynamic: String
    val settingsFeatureConversationList: String
    val settingsProviderSupportNote: String
    val providerStatusLoading: String
    val providerStatusNoProvider: String
    val providerStatusError: String
    fun providerStatusUnsupported(feature: String): String
    fun providerStatusAvailable(feature: String): String
}

object NavigationStringsZh : NavigationStrings {
    override val tabHome = "首页"
    override val tabSearch = "搜索"
    override val tabDynamic = "动态"
    override val tabLibrary = "我的"

    override val sectionDiscover = "发现音乐"
    override val sectionMyMusic = "我的音乐"
    override val sectionMyPlaylists = "我的歌单"
    override val sectionShortcuts = "快捷方式"
    override val editShortcuts = "管理快捷方式"

    override val likedMusic = "我喜欢的音乐"
    override val localMusic = "本地音乐"
    override val recentPlays = "最近播放"
    override val downloads = "下载管理"
    override val insights = "听歌统计"
    override val aiAssistant = "AI 助手"
    override val messages = "消息"
    override val scanQr = "扫一扫"
    override val settings = "设置"
    override val account = "账号"

    override val collapseSidebar = "收起侧栏"
    override val expandSidebar = "展开侧栏"
    override val musicSpace = "音乐空间"
    override val switchAccount = "切换账号"
    override val switchAccountHint = "点击登录或切换账号"
    override val profileOrSwitchHint = "个人主页 · 切换账号"
    override val viewProfile = "查看个人主页"

    override val localLiked = "本地喜欢"
    override val localPlaylists = "本地歌单"

    override fun allPlaylists(count: Int) = "查看全部 $count 个歌单"

    override fun playlistTrackCount(count: Int) = "$count 首"

    override val settingsSectionMainTab = "主 tab"
    override val settingsReplaceSearchTitle = "用「动态」替代「搜索」tab"
    override val settingsReplaceSearchOff = "关闭时保留搜索 tab"
    override val settingsReplaceSearchOn = "已生效，搜索位于顶栏"
    override val settingsReplaceSearchHidden = "暂未生效：动态入口已隐藏"
    override fun settingsReplaceSearchPending(status: String) = "暂未生效：$status"
    override val settingsReplaceSearchHint = "第 2 个 tab 变成动态，搜索移到顶栏动作位"
    override val settingsSectionVisibility = "入口可见性"
    override val settingsHideDynamicTitle = "隐藏「动态」入口"
    override val settingsHideDynamicHint = "导航入口隐藏，动态数据与页面仍然可用"
    override val settingsHideMessagesTitle = "隐藏「消息」入口"
    override val settingsHideMessagesHint = "隐藏顶栏 / 侧栏 / 底栏的消息入口"
    override val settingsVisibilityNote =
        "入口隐藏只影响导航，不影响账号、收藏或历史记录；关掉开关入口即回来。"
    override val settingsSectionProviderSupport = "当前音源的功能支持"
    override val settingsSupportTitle = "音源功能支持清单"
    override val settingsSupportHint = "列出动态 / 消息 / 搜索在当前音源是否可用；不支持时对应入口直接隐藏"
    override val settingsFeatureDynamic = "社交动态"
    override val settingsFeatureMessages = "私信与消息"
    override val settingsFeatureSearch = "搜索"
    override val settingsFeatureMainDynamic = "主动态"
    override val settingsFeatureConversationList = "会话列表"
    override val settingsProviderSupportNote =
        "音源不声明某项能力时，对应入口会被物理隐藏（不占位、不显示「敬请期待」）。" +
            "切换音源后这份清单会立即刷新。"
    override val providerStatusLoading = "正在初始化音源"
    override val providerStatusNoProvider = "未启用在线音源"
    override val providerStatusError = "音源初始化失败"
    override fun providerStatusUnsupported(feature: String) = "当前音源不提供$feature"
    override fun providerStatusAvailable(feature: String) = "当前音源支持$feature"
}

object NavigationStringsEn : NavigationStrings {
    override val tabHome = "Home"
    override val tabSearch = "Search"
    override val tabDynamic = "Feed"
    override val tabLibrary = "Library"

    override val sectionDiscover = "Discover"
    override val sectionMyMusic = "My Music"
    override val sectionMyPlaylists = "My Playlists"
    override val sectionShortcuts = "Shortcuts"
    override val editShortcuts = "Manage shortcuts"

    override val likedMusic = "Liked Songs"
    override val localMusic = "Local Music"
    override val recentPlays = "Recently Played"
    override val downloads = "Downloads"
    override val insights = "Listening insights"
    override val aiAssistant = "AI Assistant"
    override val messages = "Messages"
    override val scanQr = "Scan QR code"
    override val settings = "Settings"
    override val account = "Account"

    override val collapseSidebar = "Collapse sidebar"
    override val expandSidebar = "Expand sidebar"
    override val musicSpace = "Music Space"
    override val switchAccount = "Switch account"
    override val switchAccountHint = "Sign in or switch account"
    override val profileOrSwitchHint = "Profile · Switch account"
    override val viewProfile = "View profile"

    override val localLiked = "Local Likes"
    override val localPlaylists = "Local Playlists"

    override fun allPlaylists(count: Int) = if (count == 1) "View 1 playlist" else "View all $count playlists"

    override fun playlistTrackCount(count: Int) = if (count == 1) "1 song" else "$count songs"

    override val settingsSectionMainTab = "Main tabs"
    override val settingsReplaceSearchTitle = "Replace \"Search\" tab with \"Feed\""
    override val settingsReplaceSearchOff = "Keep the Search tab when off"
    override val settingsReplaceSearchOn = "Active — Search is in the top bar"
    override val settingsReplaceSearchHidden = "Inactive: Feed entry is hidden"
    override fun settingsReplaceSearchPending(status: String) = "Inactive: $status"
    override val settingsReplaceSearchHint = "Second tab becomes Feed; Search moves to a top bar action"
    override val settingsSectionVisibility = "Entry visibility"
    override val settingsHideDynamicTitle = "Hide \"Feed\" entry"
    override val settingsHideDynamicHint = "Hides the navigation entry while keeping Feed data and pages available"
    override val settingsHideMessagesTitle = "Hide \"Messages\" entry"
    override val settingsHideMessagesHint = "Hides Messages from the top bar, sidebar, and bottom bar"
    override val settingsVisibilityNote =
        "Hiding an entry only affects navigation, not your account, favorites, or history. Turn the switch off to bring it back."
    override val settingsSectionProviderSupport = "Current source feature support"
    override val settingsSupportTitle = "Source capability list"
    override val settingsSupportHint = "Shows whether Feed, Messages, and Search are available on the active source; unsupported entries are hidden"
    override val settingsFeatureDynamic = "Social feed"
    override val settingsFeatureMessages = "Direct messages"
    override val settingsFeatureSearch = "Search"
    override val settingsFeatureMainDynamic = "Main feed"
    override val settingsFeatureConversationList = "Conversations"
    override val settingsProviderSupportNote =
        "When a source does not declare a capability, its entry is hidden completely instead of showing a placeholder. " +
            "This list refreshes immediately when you switch sources."
    override val providerStatusLoading = "Initializing music source"
    override val providerStatusNoProvider = "No online music source enabled"
    override val providerStatusError = "Music source initialization failed"
    override fun providerStatusUnsupported(feature: String) = "Current source does not provide $feature"
    override fun providerStatusAvailable(feature: String) = "Current source supports $feature"
}
