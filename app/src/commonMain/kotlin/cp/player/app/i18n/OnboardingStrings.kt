package cp.player.app.i18n

/**
 * 首次使用引导的文案。
 *
 * 引导是一条**独立流程**，五步共享同一套步骤名与导航按钮，因此单独成组：
 * 散到各页会出现「上一步」与「返回」两种说法，同一条权益说明也会被写出两个版本。
 *
 * 顺序与 `OnboardingPages` 一致：欢迎 → 音源 → 外观 → 账号 → 完成。
 * 每一组都按「标题 / 说明 / 细节」三段排列，页面按需取用。
 *
 * ⚠️ 带占位符的一律做成函数（`stepProgress` / `loginSuccess` …）：中英语序不同，
 * 在调用方拼字符串就永远译不了。
 */
interface OnboardingStrings {
    // ============================================================ 通用导航

    /** @param current 当前步骤序号（从 1 开始）；@param total 总步骤数。 */
    fun stepProgress(current: Int, total: Int): String

    val skip: String
    val back: String
    val previous: String
    val next: String
    val done: String
    val getStarted: String
    val startSetup: String
    val continueLabel: String

    // ============================================================ 1 · 欢迎

    val welcomeEyebrow: String

    /** 标题第一行（常规色）。 */
    val welcomeTitleLead: String

    /** 标题第二行（强调色）。两行分开是为了让强调色只染后半句。 */
    val welcomeTitleAccent: String

    val welcomeBody: String

    val welcomeChipLocal: String
    val welcomeChipProvider: String
    val welcomeChipDesktop: String

    val welcomeFeatureLocalTitle: String
    val welcomeFeatureLocalBody: String
    val welcomeFeatureProviderTitle: String
    val welcomeFeatureProviderBody: String
    val welcomeFeatureSyncTitle: String
    val welcomeFeatureSyncBody: String

    /** 欢迎页右上角语言切换按钮的无障碍标签。 */
    val languageLabel: String

    /** 欢迎页底部的合规小字：继续使用即视为同意诊断上报与在线配置获取。 */
    val consentHint: String

    /** 合规小字里的「查看详细说明」入口。 */
    val consentDetails: String
    val consentDialogTitle: String
    val consentDialogSentry: String
    val consentDialogCloud: String
    val consentDialogNote: String
    val consentDialogAck: String

    // ============================================================ 2 · 音源

    val providerTitle: String
    val providerBody: String
    val providerTabCloud: String
    val providerTabLocal: String

    val cloudSection: String
    val refreshCatalog: String
    val cloudDisabledNote: String
    val enableCloudAndFetch: String
    val fetchingCatalog: String
    val installing: String
    val installed: String
    val incompatible: String
    val fetch: String
    val noRecommended: String
    val retry: String

    val localImportTitle: String
    val localImportBody: String
    val importLocal: String
    val processingModule: String

    val loadedProviders: String
    val activeProvider: String
    /** 点已加载音源进行切换的提示，放在已加载列表标题旁。 */
    val providerTapToSwitch: String
    /** 欢迎页显示当前音源的入口胶囊标签（音源步的第一入口）。 */
    val welcomeProviderEntry: String
    fun providerSwitched(name: String): String
    fun providerSwitchFailed(name: String, error: String): String
    val localModeTitle: String
    val localModeBody: String
    val manageProviders: String

    val enableCloudTitle: String
    val enableCloudMessage: String
    val enableCloudConfirm: String

    fun catalogFetchFailed(error: String): String
    fun refreshFailed(error: String): String
    fun installedAndActivated(name: String): String
    fun installFailed(error: String): String
    fun importedAndActivated(name: String): String
    fun updatedAndActivated(name: String): String
    fun imported(name: String, active: String): String
    fun updated(name: String, active: String): String
    val noActiveProvider: String

    // ============================================================ 3 · 外观

    val appearanceTitle: String
    val appearanceBody: String
    val appearanceRecommended: String

    /** 三种主题模式各自的补充说明（标题复用 `ThemeMode.displayName`）。 */
    val appearanceModeSystemNote: String
    val appearanceModeLightNote: String
    val appearanceModeDarkNote: String

    val appearanceFooter: String

    // ============================================================ 4 · 账号

    val accountTitle: String
    val accountBody: String

    /** @param provider 当前音源名。 */
    fun accountAs(provider: String): String

    val accountBenefitSync: String
    val accountBenefitLibrary: String
    val accountBenefitMulti: String

    val loginLater: String
    val loginLaterNote: String
    val noProviderTitle: String
    val noProviderBody: String
    val goConfigureProvider: String
    val guestContinue: String

    /** @param provider 当前音源名。 */
    fun loginSuccess(provider: String): String

    val loggedIn: String
    val guestMode: String
    val accountPlaceholderTitle: String
    val accountPlaceholderBody: String

    // ============================================================ 5 · 完成

    val doneTitle: String
    val doneBody: String
    val doneProviderLabel: String
    val doneAccountLabel: String
    val doneAppearanceLabel: String
    val doneHint: String
    val providerUnconfigured: String
}

object OnboardingStringsZh : OnboardingStrings {
    override fun stepProgress(current: Int, total: Int) = "第 $current 步 / 共 $total 步"

    override val skip = "跳过"
    override val back = "返回"
    override val previous = "上一步"
    override val next = "下一步"
    override val done = "完成"
    override val getStarted = "开始听歌"
    override val startSetup = "开始设置"
    override val continueLabel = "继续"

    // ---------------------------------------------------------------- 欢迎

    override val welcomeEyebrow = "欢迎使用"
    override val welcomeTitleLead = "把音乐"
    override val welcomeTitleAccent = "留在自己手里"
    override val welcomeBody = "歌单、红心与下载都留在本机；音源只决定「从哪拿歌」。接下来三步就能开始。"
    override val welcomeChipLocal = "本地优先"
    override val welcomeChipProvider = "多音源"
    override val welcomeChipDesktop = "桌面级"
    override val welcomeFeatureLocalTitle = "本地音乐库"
    override val welcomeFeatureLocalBody = "扫描本机文件夹，离线也能畅听。"
    override val welcomeFeatureProviderTitle = "在线音源"
    override val welcomeFeatureProviderBody = "接入插件音源，从哪拿歌自己定。"
    override val welcomeFeatureSyncTitle = "多端同步"
    override val welcomeFeatureSyncBody = "歌单与红心在手机和电脑间同步。"

    override val consentHint = "继续使用即表示你同意 "
    override val consentDetails = "数据使用说明"
    override val consentDialogTitle = "数据使用说明"
    override val consentDialogSentry =
        "崩溃与错误诊断：本软件通过 Sentry 收集崩溃堆栈、异常信息与设备环境（系统、版本），" +
            "用于定位并修复问题；上报有本地频率限制，调试环境默认静默。"
    override val consentDialogCloud =
        "在线配置：启动时向官方服务获取一份配置，用于更新功能开关、推荐音源目录等内容。" +
            "配置在本地校验，获取失败时按内置默认值运行。"
    override val consentDialogNote = "不会上传你的本地音乐文件、歌单内容或账号密码。继续使用即表示你已知悉并同意以上两项。"
    override val consentDialogAck = "我知道了"
    override val languageLabel = "切换语言"

    // ---------------------------------------------------------------- 音源

    override val providerTitle = "选择音乐来源"
    override val providerBody = "音源是「从哪台服务器拿歌」的插件。装一个就能听在线曲库，不装也能播放本机音频。"
    override val providerTabCloud = "云端推荐"
    override val providerTabLocal = "本地导入"

    override val cloudSection = "云端音源仓库"
    override val refreshCatalog = "刷新云端音源"
    override val cloudDisabledNote = "开启云端连接，即可浏览并一键安装官方推荐的音源，开箱即用。"
    override val enableCloudAndFetch = "开启云端并获取推荐音源"
    override val fetchingCatalog = "正在获取云端音源目录…"
    override val installing = "安装中"
    override val installed = "已安装"
    override val incompatible = "不兼容"
    override val fetch = "获取"
    override val noRecommended = "暂无可用的推荐音源"
    override val retry = "重试获取"

    override val localImportTitle = "导入本地模块"
    override val localImportBody = "手头有音源模块的 .zip 包？直接导入即可，导入后会自动激活。" +
        "音源模块与本应用同权限运行，请只导入你信任的来源。"
    override val importLocal = "选择 .zip 文件"
    override val processingModule = "正在处理模块…"

    override val loadedProviders = "已加载的音源"
    override val activeProvider = "当前活跃"
    override val providerTapToSwitch = "点按即可切换"
    override val welcomeProviderEntry = "当前音源"
    override fun providerSwitched(name: String) = "已切换到 $name"
    override fun providerSwitchFailed(name: String, error: String) = "切换到 $name 失败：$error"
    override val localModeTitle = "暂不装音源，先听本机音乐"
    override val localModeBody = "本地音乐模式随时可以补装音源，设置里的「音源管理」支持增删、切换与更新。"
    override val manageProviders = "前往音源管理"

    override val enableCloudTitle = "开启云端音源仓库"
    override val enableCloudMessage =
        "CPPlayer 将请求官方音源仓库目录以获取可用音源列表。音源模块在本地运行并拥有与应用相同的权限，请确认信任来源。"
    override val enableCloudConfirm = "开启并获取"

    override fun catalogFetchFailed(error: String) = "获取云端列表失败：$error"
    override fun refreshFailed(error: String) = "刷新失败：$error"
    override fun installedAndActivated(name: String) = "已安装并激活 $name"
    override fun installFailed(error: String) = "安装失败：$error"
    override fun importedAndActivated(name: String) = "已导入并自动激活 $name"
    override fun updatedAndActivated(name: String) = "已自动更新并激活 $name"
    override fun imported(name: String, active: String) = "已导入 $name（当前仍使用 $active）"
    override fun updated(name: String, active: String) = "已自动更新 $name（当前仍使用 $active）"
    override val noActiveProvider = "无"

    // ---------------------------------------------------------------- 外观

    override val appearanceTitle = "挑一个顺眼的主题"
    override val appearanceBody = "主题决定整个界面的配色与明暗，之后可以在「设置 → 外观」里随时更换。"
    override val appearanceRecommended = "推荐"
    override val appearanceModeSystemNote = "跟着系统的浅色 / 深色自动切换，白天晚上都舒服。"
    override val appearanceModeLightNote = "始终使用浅色界面。"
    override val appearanceModeDarkNote = "始终使用深色界面，夜间更护眼。"
    override val appearanceFooter = "配色、字体、纯黑模式等更多外观选项都在设置里。"

    // ---------------------------------------------------------------- 账号

    override val accountTitle = "登录你的账号"
    override val accountBody = "登录后可同步歌单、红心与播放记录。登录态按音源分开保存，换音源不会串号。"
    override fun accountAs(provider: String) = "登录 $provider 账号"
    override val accountBenefitSync = "歌单同步"
    override val accountBenefitLibrary = "红心与记录"
    override val accountBenefitMulti = "多账号切换"
    override val loginLater = "暂不登录，先体验"
    override val loginLaterNote = "稍后可在「设置 → 账号」登录"
    override val noProviderTitle = "还没有可登录的音源"
    override val noProviderBody = "登录需要音源账号。先回到上一步安装或选择一个音源，也可以先以游客模式继续。"
    override val goConfigureProvider = "去选音源"
    override val guestContinue = "先游客体验"
    override fun loginSuccess(provider: String) = "$provider · 登录成功"
    override val loggedIn = "已登录"
    override val guestMode = "游客模式"
    override val accountPlaceholderTitle = "登录你的账号"
    override val accountPlaceholderBody = "登录界面会在正式流程中内嵌在这里。"

    // ---------------------------------------------------------------- 完成

    override val doneTitle = "都准备好了"
    override val doneBody = "音质、睡眠定时、外观等都在「设置」里，想改随时回来。"
    override val doneProviderLabel = "音源"
    override val doneAccountLabel = "账号"
    override val doneAppearanceLabel = "外观"
    override val doneHint = "随时可以在「设置 → 首次使用引导」里重看这份引导。"
    override val providerUnconfigured = "未配置（仅本地播放）"
}

object OnboardingStringsEn : OnboardingStrings {
    override fun stepProgress(current: Int, total: Int) = "Step $current of $total"

    override val skip = "Skip"
    override val back = "Back"
    override val previous = "Previous"
    override val next = "Next"
    override val done = "Done"
    override val getStarted = "Start listening"
    override val startSetup = "Get started"
    override val continueLabel = "Continue"

    // ---------------------------------------------------------------- Welcome

    override val welcomeEyebrow = "Welcome"
    override val welcomeTitleLead = "Your music,"
    override val welcomeTitleAccent = "on your terms"
    override val welcomeBody = "Playlists, favorites and downloads stay on this device; a provider only decides where songs come from. Three quick steps to start."
    override val welcomeChipLocal = "Local first"
    override val welcomeChipProvider = "Plug-in providers"
    override val welcomeChipDesktop = "Desktop class"
    override val welcomeFeatureLocalTitle = "Local library"
    override val welcomeFeatureLocalBody = "Scan folders on this device and listen offline."
    override val welcomeFeatureProviderTitle = "Online providers"
    override val welcomeFeatureProviderBody = "Plug in sources and choose where songs come from."
    override val welcomeFeatureSyncTitle = "Sync across devices"
    override val welcomeFeatureSyncBody = "Playlists and favorites follow you between phone and desktop."

    override val consentHint = "By continuing you agree to "
    override val consentDetails = "how data is used"
    override val consentDialogTitle = "How data is used"
    override val consentDialogSentry =
        "Crash and error diagnostics: CPPlayer sends crash stacks, exceptions and device context (OS, app version) " +
            "through Sentry to help find and fix problems. Reporting is locally rate-limited and silent in debug builds."
    override val consentDialogCloud =
        "Online configuration: on startup the app fetches a configuration from our official service to update feature " +
            "switches and the recommended provider catalog. It is verified locally; if unavailable, built-in defaults apply."
    override val consentDialogNote = "Your local music files, playlists and account passwords are never uploaded. Continuing means you have read and agree to the above."
    override val consentDialogAck = "Got it"
    override val languageLabel = "Change language"

    // ---------------------------------------------------------------- Provider

    override val providerTitle = "Choose a music source"
    override val providerBody = "A provider is the plug-in that decides where songs come from. " +
        "Install one for online catalogs, or keep playing local audio without one."
    override val providerTabCloud = "Cloud catalog"
    override val providerTabLocal = "Local import"

    override val cloudSection = "Cloud provider catalog"
    override val refreshCatalog = "Refresh cloud providers"
    override val cloudDisabledNote = "Turn on cloud access to browse and install recommended providers in one tap."
    override val enableCloudAndFetch = "Enable cloud and fetch providers"
    override val fetchingCatalog = "Fetching the cloud provider catalog…"
    override val installing = "Installing"
    override val installed = "Installed"
    override val incompatible = "Incompatible"
    override val fetch = "Get"
    override val noRecommended = "No recommended providers available"
    override val retry = "Try again"

    override val localImportTitle = "Import a local module"
    override val localImportBody = "Have a provider .zip at hand? Import it and it activates right away. " +
        "Provider modules run with the same permissions as the app, so only import sources you trust."
    override val importLocal = "Choose a .zip file"
    override val processingModule = "Processing module…"

    override val loadedProviders = "Loaded providers"
    override val activeProvider = "Active"
    override val providerTapToSwitch = "Tap to switch"
    override val welcomeProviderEntry = "Current provider"
    override fun providerSwitched(name: String) = "Switched to $name"
    override fun providerSwitchFailed(name: String, error: String) = "Couldn't switch to $name: $error"
    override val localModeTitle = "Skip providers and play local music"
    override val localModeBody = "Local music mode works right away; add a provider later from Provider management in Settings."
    override val manageProviders = "Open provider management"

    override val enableCloudTitle = "Enable the cloud provider catalog"
    override val enableCloudMessage = "CPPlayer will request the official provider catalog to list available providers. " +
        "Provider modules run locally with the same permissions as the app; only continue if you trust the source."
    override val enableCloudConfirm = "Enable and fetch"

    override fun catalogFetchFailed(error: String) = "Couldn't fetch the cloud catalog: $error"
    override fun refreshFailed(error: String) = "Refresh failed: $error"
    override fun installedAndActivated(name: String) = "Installed and activated $name"
    override fun installFailed(error: String) = "Installation failed: $error"
    override fun importedAndActivated(name: String) = "Imported and activated $name"
    override fun updatedAndActivated(name: String) = "Updated and activated $name"
    override fun imported(name: String, active: String) = "Imported $name (still using $active)"
    override fun updated(name: String, active: String) = "Updated $name (still using $active)"
    override val noActiveProvider = "none"

    // ---------------------------------------------------------------- Appearance

    override val appearanceTitle = "Pick a theme you like"
    override val appearanceBody = "The theme sets the colours and light / dark tone for the whole app. " +
        "You can change it anytime in Settings → Appearance."
    override val appearanceRecommended = "Recommended"
    override val appearanceModeSystemNote = "Follows the system light / dark setting automatically."
    override val appearanceModeLightNote = "Always use the light interface."
    override val appearanceModeDarkNote = "Always use the dark interface, easier on the eyes at night."
    override val appearanceFooter = "Colours, fonts and pure-black mode live in Settings."

    // ---------------------------------------------------------------- Account

    override val accountTitle = "Sign in to your account"
    override val accountBody = "Sign in to sync playlists, favorites and play history. " +
        "Sign-in state is stored per provider, so switching providers never mixes accounts."
    override fun accountAs(provider: String) = "Sign in to $provider"
    override val accountBenefitSync = "Playlist sync"
    override val accountBenefitLibrary = "Favorites and history"
    override val accountBenefitMulti = "Multiple accounts"
    override val loginLater = "Skip sign-in for now"
    override val loginLaterNote = "You can sign in later in Settings → Account"
    override val noProviderTitle = "No provider available to sign in"
    override val noProviderBody = "Signing in needs a provider account. Go back one step to install or select a provider, " +
        "or continue as a guest first."
    override val goConfigureProvider = "Choose a provider"
    override val guestContinue = "Continue as guest"
    override fun loginSuccess(provider: String) = "$provider · Signed in"
    override val loggedIn = "Signed in"
    override val guestMode = "Guest mode"
    override val accountPlaceholderTitle = "Sign in to your account"
    override val accountPlaceholderBody = "The sign-in form will be embedded here in the real flow."

    // ---------------------------------------------------------------- Done

    override val doneTitle = "You are all set"
    override val doneBody = "Audio quality, sleep timer and appearance live in Settings whenever you want to change them."
    override val doneProviderLabel = "Provider"
    override val doneAccountLabel = "Account"
    override val doneAppearanceLabel = "Appearance"
    override val doneHint = "You can replay this guide from Settings → First-run guide."
    override val providerUnconfigured = "Not configured (local playback only)"
}
