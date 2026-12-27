@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package cp.player.app.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.WorkspacePremium
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import cp.player.app.AppModel
import cp.player.app.i18n.AppLanguage
import cp.player.app.i18n.cpStrings
import cp.player.app.platform.rememberZipPicker
import cp.player.app.presentation.navigation.AppRoute
import cp.player.app.repository.PluginRepository
import cp.player.app.ui.component.CpAlertDialog
import cp.player.app.ui.component.CpConfirmHost
import cp.player.app.ui.component.CpLoadingIndicator
import cp.player.app.ui.component.CpSpacing
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.PluginDownloadVisualState
import cp.player.app.ui.component.PluginIconWithDownloadProgress
import cp.player.app.ui.component.isActive
import cp.player.app.ui.component.rememberConfirmState
import cp.player.app.ui.navigation.LocalAppNavigator
import cp.player.app.ui.navigation.RoutePage
import cp.player.app.ui.navigation.pageModel
import cp.player.app.ui.screen.onboarding.OnboardingActionButton
import cp.player.app.ui.screen.onboarding.OnboardingArtwork
import cp.player.app.ui.screen.onboarding.OnboardingBottomBar
import cp.player.app.ui.screen.onboarding.OnboardingCard
import cp.player.app.ui.screen.onboarding.OnboardingChips
import cp.player.app.ui.screen.onboarding.OnboardingFeatureRow
import cp.player.app.ui.screen.onboarding.OnboardingFrame
import cp.player.app.ui.screen.onboarding.OnboardingHeader
import cp.player.app.ui.screen.onboarding.OnboardingIconCollage
import cp.player.app.ui.screen.onboarding.OnboardingNotice
import cp.player.app.ui.screen.onboarding.OnboardingOptionCard
import cp.player.app.ui.screen.onboarding.OnboardingStepLayout
import cp.player.app.ui.screen.onboarding.OnboardingSummaryRow
import cp.player.app.ui.screen.onboarding.OnboardingTabs
import cp.player.app.ui.screen.onboarding.onboardingUsesColumns
import cp.player.app.ui.theme.ThemeMode
import cp.player.app.ui.theme.cpCardSurface
import cp.player.app.ui.theme.cpNestedSurface
import cp.player.app.ui.theme.displayName
import cp.player.core.ImportResult
import cp.player.core.pluginrepo.RepositoryPluginKind
import kotlin.math.absoluteValue
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 首次使用引导（应用唯一的「欢迎」页）。
 *
 * 五步流程，版式参考 PixelPlayer 的 SetupScreen 重新设计：
 *
 * 1. **欢迎** —— 一句话定位 + 视觉主体 + 三条能力，让用户先知道这是个什么播放器；
 * 2. **音源** —— 云端推荐 / 本地导入两段式，装不装都能过（不装 = 本地音乐模式）；
 * 3. **外观** —— 主题明暗三选一，即时生效，让第一印象由用户自己定；
 * 4. **账号** —— 登录面板内嵌在本步，可游客继续（稍后再去 [AccountScreen]）；
 * 5. **完成** —— 音源 / 账号 / 外观三项摘要 + 开始使用。
 *
 * 版式与交互约定（改之前先读）：
 *
 * - **按可用空间排版**：窄屏纵向滚动，横屏或宽屏把说明与选择分栏显示；
 * - **底栏常驻**：主按钮与返回固定在系统安全区内（见 `OnboardingBottomBar`）；
 * - **不自动翻页**：登录成功的瞬间用户通常还在看手机，自动跳走会让「登录成功了没有」
 *   变成需要回头确认的问题；
 * - **跳过永远是合法路径**：任何一步都不能把用户困在引导里（`onboarding_done` 会置位）。
 *
 * @param replay 从设置里「重看一遍」进入时为 true：结束时**只返回**，
 *   不重写 `onboarding_done`，也不会把首屏路由顶掉。
 */
class OnboardingScreen(private val replay: Boolean = false) : RoutePage {
    @Composable
    override fun Content() {
        val navigator = LocalAppNavigator.current
        val coroutineScope = rememberCoroutineScope()

        // 欢迎/引导页是全屏门槛体验。设置里重看时它包在 SettingsEntry 路由内，
        // 根栈路由判定看不到 OnboardingScreen，因此由页面自身声明隐藏全局迷你播放器。
        cp.player.app.ui.util.DesktopShell.HideMiniPlayerEffect()

        // 已加载音源与导入状态。无音源首启（NoProvider）时本页是导入入口之一；
        // 导入成功后 backend 转 Ready，但 startDestination 仍是 Onboarding，
        // 不会被 App.kt 的自动导航打断。
        val providers by AppModel.backend.providersFlow.collectAsState()
        val activeProvider by AppModel.activeProviderFlow.collectAsState()
        val profile by AppModel.userProfileFlow.collectAsState()
        val themeMode by AppModel.themeModeFlow.collectAsState()
        val language by AppModel.appLanguageFlow.collectAsState()
        val s = cpStrings()
        val hasProvider = providers.isNotEmpty()
        // 有音源才创建登录模型：没有音源时既没有可登录的账号，也不该发二维码请求。
        val accountModel = if (hasProvider) {
            pageModel { AccountScreenModel(s.account) }
        } else {
            null
        }
        val accountLoggedIn = if (accountModel != null) {
            accountModel.isLogged.collectAsState().value
        } else {
            false
        }
        val accountMessage = if (accountModel != null) {
            accountModel.message.collectAsState().value
        } else {
            null
        }
        val accountVerifyUrl = if (accountModel != null) {
            accountModel.verifyUrl.collectAsState().value
        } else {
            null
        }
        val accountQrRestored = if (accountModel != null) {
            accountModel.qrRestored.collectAsState().value
        } else {
            false
        }
        @Suppress("DEPRECATION")
        val clipboardManager = LocalClipboardManager.current
        var isImporting by remember { mutableStateOf(false) }
        var importMessage by remember { mutableStateOf<String?>(null) }
        var importMessageIsError by remember { mutableStateOf(false) }

        // 云端插件仓库集成
        val pluginRepo = remember { PluginRepository.current() }
        LaunchedEffect(pluginRepo) {
            pluginRepo.load()
        }
        val repoState by pluginRepo.state.collectAsState()
        val confirmState = rememberConfirmState()

        val pickZip = rememberZipPicker { zipPath ->
            if (zipPath == null) return@rememberZipPicker
            coroutineScope.launch {
                isImporting = true
                val result = withContext(cp.player.core.util.PlatformDispatchers.IO) { AppModel.importModule(zipPath) }
                isImporting = false
                importMessageIsError = result is ImportResult.Failed
                importMessage = when (result) {
                    is ImportResult.Activated -> if (result.isUpdate) {
                        s.onboarding.updatedAndActivated(result.provider.name)
                    } else {
                        s.onboarding.importedAndActivated(result.provider.name)
                    }
                    is ImportResult.Loaded -> {
                        val active = activeProvider?.name ?: s.onboarding.noActiveProvider
                        if (result.isUpdate) {
                            s.onboarding.updated(result.provider.name, active)
                        } else {
                            s.onboarding.imported(result.provider.name, active)
                        }
                    }
                    is ImportResult.PendingRestart -> result.message
                    is ImportResult.Failed -> result.message
                }
            }
        }

        val cloudProviders = remember(repoState.entries, repoState.task) {
            repoState.entries
                .filter { it.plugin.kind == RepositoryPluginKind.PROVIDER }
                .map { entry ->
                    val activeTask = repoState.task?.takeIf {
                        it.key == entry.plugin.key && it.sourceUrl == entry.source.url && it.isActive()
                    }
                    val progress = if (activeTask != null && activeTask.totalBytes > 0L && activeTask.downloadedBytes > 0L) {
                        (activeTask.downloadedBytes.toFloat() / activeTask.totalBytes).coerceIn(0f, 1f)
                    } else null
                    OnboardCloudProviderItem(
                        key = entry.plugin.key,
                        name = entry.plugin.name,
                        version = entry.plugin.version,
                        description = entry.plugin.description,
                        icon = entry.plugin.icon,
                        isInstalled = entry.installed != null,
                        isCompatible = entry.artifact != null,
                        incompatibilityReason = entry.incompatibility,
                        isDownloading = activeTask != null,
                        downloadProgress = progress,
                    )
                }
        }

        val catalogError = remember(repoState.sourceErrors) {
            repoState.sourceErrors.values.firstOrNull()
        }

        Box(Modifier.fillMaxSize()) {
            OnboardingContent(
                replay = replay,
                language = language,
                onSelectLanguage = { AppModel.setAppLanguage(it) },
                hasProvider = hasProvider,
                isImporting = isImporting,
                importMessage = importMessage,
                importMessageIsError = importMessageIsError,
                loadedProviders = providers.map {
                    OnboardProviderRow(
                        id = it.id,
                        name = it.name,
                        meta = "${it.type.name} · v${it.version}",
                        active = it.id == activeProvider?.id,
                    )
                },
                providerSummary = activeProvider?.name ?: s.onboarding.providerUnconfigured,
                onActivateProvider = { providerId ->
                    // 切换是同步调用（底层会起停服务、可能阻塞），挪到 IO 线程再回主线程写提示，
                    // 避免点一下整屏假死；失败就地提示，不跳页、不改当前选择。
                    val target = providers.firstOrNull { it.id == providerId }
                    if (target != null && target.id != activeProvider?.id) {
                        val targetName = target.name
                        coroutineScope.launch {
                            val ok = withContext(cp.player.core.util.PlatformDispatchers.IO) {
                                AppModel.switchOrReport(target)
                            }
                            importMessageIsError = !ok
                            importMessage = if (ok) {
                                s.onboarding.providerSwitched(targetName)
                            } else {
                                s.onboarding.providerSwitchFailed(
                                    targetName,
                                    AppModel.lastSwitchError ?: targetName,
                                )
                            }
                        }
                    }
                },
                accountSummary = if (accountLoggedIn) {
                    profile?.nickname?.takeIf { it.isNotBlank() } ?: s.onboarding.loggedIn
                } else {
                    s.onboarding.guestMode
                },
                appearanceSummary = themeMode.displayName(s),
                selectedThemeMode = themeMode,
                onSelectThemeMode = { AppModel.setThemeMode(it) },
                isNetworkAllowed = repoState.networkEnabled,
                isRefreshingCatalog = repoState.refreshing,
                cloudProviders = cloudProviders,
                catalogError = catalogError,
                onEnableNetworkAndRefresh = {
                    confirmState.request(
                        title = s.onboarding.enableCloudTitle,
                        message = s.onboarding.enableCloudMessage,
                        confirmLabel = s.onboarding.enableCloudConfirm,
                        destructive = false,
                    ) {
                        pluginRepo.allowNetwork(true)
                        coroutineScope.launch {
                            try {
                                pluginRepo.refresh()
                            } catch (failure: Exception) {
                                importMessageIsError = true
                                importMessage = s.onboarding.catalogFetchFailed(failure.message ?: failure.toString())
                            }
                        }
                    }
                },
                onRefreshCatalog = {
                    coroutineScope.launch {
                        try {
                            pluginRepo.refresh()
                        } catch (failure: Exception) {
                            importMessageIsError = true
                            importMessage = s.onboarding.refreshFailed(failure.message ?: failure.toString())
                        }
                    }
                },
                onInstallCloudProvider = { key ->
                    coroutineScope.launch {
                        val targetEntry = repoState.entries.firstOrNull { it.plugin.key == key } ?: return@launch
                        isImporting = true
                        importMessage = null
                        try {
                            pluginRepo.install(targetEntry, replaceLocal = false)
                            importMessageIsError = false
                            importMessage = s.onboarding.installedAndActivated(targetEntry.plugin.name)
                        } catch (failure: Exception) {
                            importMessageIsError = true
                            importMessage = s.onboarding.installFailed(failure.message ?: failure.toString())
                        } finally {
                            isImporting = false
                        }
                    }
                },
                onPickZip = { pickZip() },
                onOpenProviderManagement = { navigator.push(AppRoute.PluginHub()) },
                accountPage = { pageModifier, goToProvider, goNext ->
                    OnboardingLoginPage(
                        modifier = pageModifier,
                        hasProvider = hasProvider,
                        providerName = activeProvider?.name,
                        isLogged = accountLoggedIn,
                        nickname = profile?.nickname,
                        message = accountMessage,
                        verifyUrl = accountVerifyUrl,
                        qrRestored = accountQrRestored,
                        onGoToProvider = goToProvider,
                        onContinue = goNext,
                        onOpenVerifyUrl = { accountModel?.openVerifyUrl() },
                        onDismissVerify = { accountModel?.clearVerifyUrl() },
                        onCopyVerifyUrl = {
                            accountVerifyUrl?.let { clipboardManager.setText(AnnotatedString(it)) }
                            accountModel?.message?.value = s.account.verifyCopied
                        },
                        loginPane = {
                            accountModel?.let { AccountLoginPane(it, wrapChannels = true) }
                        },
                    )
                },
                onFinish = {
                    if (replay) {
                        navigator.pop()
                    } else {
                        // 即使「跳过」也标记完成，避免下次再弹。
                        AppModel.setOnboardingDone(true)
                        navigator.replaceAll(AppRoute.Main)
                    }
                },
            )

            CpConfirmHost(confirmState)
        }
    }
}

/**
 * 已加载音源的展示行（纯数据，便于离屏渲染核对，不携带 [cp.player.core.provider.BackendProvider]）。
 *
 * [id] 只用来把点击回传给接线层定位目标音源；切换本身由接线层经
 * `AppModel.switchOrReport` 完成，这里不碰后端对象。
 */
internal data class OnboardProviderRow(
    val id: String,
    val name: String,
    val meta: String,
    val active: Boolean,
)

/** 云端仓库推荐音源条目（纯数据，离屏渲染与预览友好）。 */
internal data class OnboardCloudProviderItem(
    val key: String,
    val name: String,
    val version: String,
    val description: String?,
    val icon: String? = null,
    val isInstalled: Boolean,
    val isCompatible: Boolean,
    val incompatibilityReason: String? = null,
    val isDownloading: Boolean = false,
    val downloadProgress: Float? = null,
)

/** 引导的五个步骤。顺序即流程顺序，索引同时用作底栏进度。 */
private enum class OnboardingPages {
    Welcome,
    Provider,
    Appearance,
    Account,
    Done,
}

/**
 * 引导页的纯参数主体（不读 AppModel），版式离屏渲染核对用。
 *
 * 跳过 / 下一步 / 完成统一走 [onFinish]；音源强制语义由 [hasProvider] 驱动。
 * 外观步骤通过 [selectedThemeMode] / [onSelectThemeMode] 注入，默认值让它可以在
 * 不接状态的情况下单独渲染。
 */
@Composable
internal fun OnboardingContent(
    replay: Boolean,
    hasProvider: Boolean,
    isImporting: Boolean,
    importMessage: String?,
    importMessageIsError: Boolean = false,
    loadedProviders: List<OnboardProviderRow>,
    providerSummary: String? = null,
    onActivateProvider: (String) -> Unit = {},
    accountSummary: String? = null,
    appearanceSummary: String? = null,
    selectedThemeMode: ThemeMode = ThemeMode.SYSTEM,
    onSelectThemeMode: (ThemeMode) -> Unit = {},
    initialPage: Int = 0,
    isNetworkAllowed: Boolean = false,
    isRefreshingCatalog: Boolean = false,
    cloudProviders: List<OnboardCloudProviderItem> = emptyList(),
    catalogError: String? = null,
    onEnableNetworkAndRefresh: () -> Unit = {},
    onRefreshCatalog: () -> Unit = {},
    onInstallCloudProvider: (String) -> Unit = {},
    onPickZip: () -> Unit = {},
    onOpenProviderManagement: () -> Unit = {},
    accountPage: @Composable (Modifier, () -> Unit, () -> Unit) -> Unit = { modifier, _, _ ->
        OnboardingAccountPlaceholder(modifier)
    },
    language: AppLanguage = AppLanguage.SYSTEM,
    onSelectLanguage: (AppLanguage) -> Unit = {},
    safeInsets: WindowInsets = WindowInsets.safeDrawing,
    onFinish: () -> Unit = {},
) {
    val s = cpStrings()
    val effectiveProviderSummary = providerSummary ?: s.onboarding.providerUnconfigured
    val effectiveAccountSummary = accountSummary ?: s.onboarding.guestMode
    val effectiveAppearanceSummary = appearanceSummary ?: selectedThemeMode.displayName(s)
    val coroutineScope = rememberCoroutineScope()
    val pages = OnboardingPages.entries
    val pagerState = rememberPagerState(initialPage = initialPage.coerceIn(0, pages.lastIndex)) { pages.size }
    val lastIndex = pages.lastIndex
    val current = pagerState.currentPage
    val stepCount = pages.size

    val goTo: (Int) -> Unit = { target ->
        val bounded = target.coerceIn(0, lastIndex)
        if (bounded != pagerState.currentPage) {
            coroutineScope.launch { pagerState.animateScrollToPage(bounded) }
        }
    }

    OnboardingFrame(safeInsets) {
        if (current == OnboardingPages.Welcome.ordinal) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (loadedProviders.size > 1) {
                    // 语言菜单优先测量，当前音源占剩余空间。
                    Box(Modifier.weight(1f)) {
                        OnboardingProviderPill(
                            label = s.onboarding.welcomeProviderEntry,
                            value = effectiveProviderSummary,
                            onClick = { goTo(OnboardingPages.Provider.ordinal) },
                        )
                    }
                } else {
                    CpText(
                        text = "CPPlayer",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                }
                OnboardingLanguagePill(current = language, onSelectLanguage = onSelectLanguage)
            }
        } else if (!replay) {
            TextButton(
                onClick = onFinish,
                modifier = Modifier.align(Alignment.End),
                shapes = ButtonDefaults.shapes(),
            ) {
                CpText(s.onboarding.skip, style = MaterialTheme.typography.labelLarge)
            }
        }

        HorizontalPager(
            state = pagerState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            // 翻页靠底栏按钮：内容页自己带纵向滚动，横向拖拽会和「滚动列表」抢手势。
            userScrollEnabled = false,
        ) { page ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        // 只做淡入淡出：位移交给底栏按钮的点击反馈，
                        // 两套动效叠在一起会让窄屏看起来在抖。
                        val offset = ((pagerState.currentPage - page) +
                            pagerState.currentPageOffsetFraction).absoluteValue
                        alpha = 1f - offset.coerceIn(0f, 1f)
                    },
            ) {
                when (pages[page]) {
                    OnboardingPages.Welcome -> OnboardingWelcomePage()
                    OnboardingPages.Provider -> OnboardingProviderPage(
                        stepIndex = page,
                        stepCount = stepCount,
                        hasProvider = hasProvider,
                        isImporting = isImporting,
                        importMessage = importMessage,
                        importMessageIsError = importMessageIsError,
                        loadedProviders = loadedProviders,
                        onActivateProvider = onActivateProvider,
                        isNetworkAllowed = isNetworkAllowed,
                        isRefreshingCatalog = isRefreshingCatalog,
                        cloudProviders = cloudProviders,
                        catalogError = catalogError,
                        onEnableNetworkAndRefresh = onEnableNetworkAndRefresh,
                        onRefreshCatalog = onRefreshCatalog,
                        onInstallCloudProvider = onInstallCloudProvider,
                        onPickZip = onPickZip,
                        onOpenProviderManagement = onOpenProviderManagement,
                    )
                    OnboardingPages.Appearance -> OnboardingAppearancePage(
                        stepIndex = page,
                        stepCount = stepCount,
                        selectedThemeMode = selectedThemeMode,
                        onSelectThemeMode = onSelectThemeMode,
                    )
                    OnboardingPages.Account -> accountPage(
                        Modifier.fillMaxSize(),
                        { goTo(OnboardingPages.Provider.ordinal) },
                        { goTo(OnboardingPages.Done.ordinal) },
                    )
                    OnboardingPages.Done -> OnboardingDonePage(
                        stepIndex = page,
                        stepCount = stepCount,
                        providerSummary = effectiveProviderSummary,
                        accountSummary = effectiveAccountSummary,
                        appearanceSummary = effectiveAppearanceSummary,
                    )
                }
            }
        }

        OnboardingBottomBar(
            stepIndex = current,
            stepCount = stepCount,
            primaryLabel = when {
                current == lastIndex -> if (replay) s.onboarding.done else s.onboarding.getStarted
                current == OnboardingPages.Welcome.ordinal -> s.onboarding.startSetup
                else -> s.onboarding.next
            },
            onPrimary = {
                if (current == lastIndex) onFinish() else goTo(current + 1)
            },
            primaryIcon = if (current == lastIndex) {
                Icons.Filled.Check
            } else {
                Icons.AutoMirrored.Filled.ArrowForward
            },
            // 返回语义（首次使用与「重看一遍」分开）：
            // - 首次使用第 1 页：整条栈只有引导根页，桌面标题栏的返回键也因 navigator.size == 1
            //   被禁用，所以这里明确不渲染「返回」——它既没有上一页可去，也绝不会退出到桌面；
            // - 首次使用第 2 页起：返回 = 回到上一个引导步骤（不是退出引导）；
            // - 重看引导第 1 页：返回 = 结束重看、pop 回设置页（不重写 onboarding_done）。
            backLabel = when {
                current > 0 -> s.onboarding.previous
                replay -> s.onboarding.back
                else -> null
            },
            onBack = when {
                current > 0 -> ({ goTo(current - 1) })
                replay -> ({ onFinish() })
                else -> null
            },
        )
    }
}

// ---------------------------------------------------------------- 1 · 欢迎

@Composable
private fun OnboardingWelcomePage() {
    var showConsent by remember { mutableStateOf(false) }
    val showDetails = { showConsent = true }
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val height = maxHeight
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        if (onboardingUsesColumns(maxWidth, height)) {
            val short = height < 380.dp
            OnboardingStepLayout(
                intro = {
                    if (!short) {
                        WelcomeTitle()
                        Spacer(Modifier.height(24.dp))
                    }
                    val artworkHeight = if (short) height - 16.dp else height * 0.48f
                    OnboardingArtwork(Modifier.height(artworkHeight.coerceIn(96.dp, 324.dp)))
                },
            ) {
                if (short) {
                    WelcomeTitle(showEyebrow = height / scale >= 184.dp)
                } else {
                    WelcomeFeatures(spacious = height > 480.dp)
                }
                Spacer(Modifier.height(8.dp))
                OnboardingConsentNote(showDetails)
            }
        } else {
            // 先给数据说明留出真实行高。屏幕再矮，滚动范围也只包括上方图文。
            val full = height >= 620.dp && scale <= 1.15f
            val compact = height / scale < 410.dp
            val artworkHeight = when {
                full -> height * 0.29f
                compact -> height * 0.34f
                else -> height * 0.42f
            }
            Column(
                modifier = Modifier.widthIn(max = 560.dp).fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(if (compact) 12.dp else 20.dp),
                ) {
                    WelcomeTitle(showEyebrow = !compact)
                    OnboardingArtwork(Modifier.height(artworkHeight.coerceIn(84.dp, 324.dp)))
                    if (full) {
                        WelcomeFeatures(spacious = height >= 800.dp)
                    } else if (height / scale >= 280.dp) {
                        val s = cpStrings().onboarding
                        OnboardingChips(listOf(s.welcomeChipLocal, s.welcomeChipProvider, s.welcomeChipDesktop))
                    }
                }
                OnboardingConsentNote(showDetails)
            }
        }
    }
    if (showConsent) {
        OnboardingConsentDialog(onDismiss = { showConsent = false })
    }
}

@Composable
private fun WelcomeTitle(showEyebrow: Boolean = true) {
    val s = cpStrings().onboarding
    OnboardingHeader(
        eyebrow = s.welcomeEyebrow.takeIf { showEyebrow },
        title = s.welcomeTitleLead,
        accentTitle = s.welcomeTitleAccent,
    )
}

@Composable
private fun WelcomeFeatures(spacious: Boolean) {
    val s = cpStrings().onboarding
    OnboardingCard {
        OnboardingFeatureRow(Icons.Filled.LibraryMusic, s.welcomeFeatureLocalTitle, s.welcomeFeatureLocalBody, spacious)
        OnboardingFeatureRow(Icons.Rounded.Extension, s.welcomeFeatureProviderTitle, s.welcomeFeatureProviderBody, spacious)
        OnboardingFeatureRow(Icons.Filled.SwapHoriz, s.welcomeFeatureSyncTitle, s.welcomeFeatureSyncBody, spacious)
    }
}

/** 整句都可点击。放不下时优先把说明链接整体移到下一行。 */
@Composable
private fun OnboardingConsentNote(onDetails: () -> Unit) {
    val s = cpStrings().onboarding
    TextButton(
        onClick = onDetails,
        shapes = ButtonDefaults.shapes(),
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
    ) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            CpText(
                text = s.consentHint.trimEnd(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = Int.MAX_VALUE,
            )
            CpText(
                text = s.consentDetails,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold,
                textDecoration = TextDecoration.Underline,
                textAlign = TextAlign.Center,
                maxLines = Int.MAX_VALUE,
            )
        }
    }
}

/** 「数据使用说明」详情弹窗：逐条说明上报内容与在线配置，避免把「同意」写成空白授权。 */
@Composable
private fun OnboardingConsentDialog(onDismiss: () -> Unit) {
    val s = cpStrings().onboarding
    CpAlertDialog(
        onDismissRequest = onDismiss,
        title = {
            CpText(
                text = s.consentDialogTitle,
                maxLines = Int.MAX_VALUE,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                CpText(
                    text = s.consentDialogSentry,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = Int.MAX_VALUE,
                )
                Spacer(Modifier.height(10.dp))
                CpText(
                    text = s.consentDialogCloud,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = Int.MAX_VALUE,
                )
                Spacer(Modifier.height(10.dp))
                CpText(
                    text = s.consentDialogNote,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = Int.MAX_VALUE,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                CpText(s.consentDialogAck, maxLines = 1)
            }
        },
    )
}

// ---------------------------------------------------------------- 2 · 音源

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OnboardingProviderPage(
    stepIndex: Int,
    stepCount: Int,
    hasProvider: Boolean,
    isImporting: Boolean,
    importMessage: String?,
    importMessageIsError: Boolean,
    loadedProviders: List<OnboardProviderRow>,
    onActivateProvider: (String) -> Unit = {},
    isNetworkAllowed: Boolean,
    isRefreshingCatalog: Boolean,
    cloudProviders: List<OnboardCloudProviderItem>,
    catalogError: String?,
    onEnableNetworkAndRefresh: () -> Unit,
    onRefreshCatalog: () -> Unit,
    onInstallCloudProvider: (String) -> Unit,
    onPickZip: () -> Unit,
    onOpenProviderManagement: () -> Unit,
) {
    val s = cpStrings().onboarding
    var tab by remember { mutableStateOf(0) }

    OnboardingStepLayout(
        intro = {
            OnboardingHeader(
                eyebrow = s.stepProgress(stepIndex + 1, stepCount),
                title = s.providerTitle,
                description = s.providerBody,
            )
        },
    ) {
        OnboardingTabs(
            labels = listOf(s.providerTabCloud, s.providerTabLocal),
            selectedIndex = tab,
            onSelect = { tab = it },
            icons = listOf(Icons.Filled.CloudQueue, Icons.Filled.FolderZip),
        )
        Spacer(Modifier.height(12.dp))

        if (tab == 0) {
            CloudProviderSection(
                isImporting = isImporting,
                isNetworkAllowed = isNetworkAllowed,
                isRefreshingCatalog = isRefreshingCatalog,
                cloudProviders = cloudProviders,
                catalogError = catalogError,
                onEnableNetworkAndRefresh = onEnableNetworkAndRefresh,
                onRefreshCatalog = onRefreshCatalog,
                onInstallCloudProvider = onInstallCloudProvider,
            )
        } else {
            LocalImportSection(
                isImporting = isImporting,
                onPickZip = onPickZip,
            )
        }

        importMessage?.let {
            Spacer(Modifier.height(10.dp))
            OnboardingNotice(text = it, isError = importMessageIsError)
        }

        if (loadedProviders.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            // 已加载音源做成可切换的单选卡（复用外观页的选中态动效）：
            // 点未激活的卡即切换，已激活的卡再点无操作；一次只高亮一张。
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                CpText(
                    text = s.loadedProviders,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = Int.MAX_VALUE,
                )
                if (loadedProviders.size > 1) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Icon(
                            imageVector = Icons.Filled.SwapHoriz,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp),
                        )
                        CpText(
                            text = s.providerTapToSwitch,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = Int.MAX_VALUE,
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Column(
                modifier = Modifier.selectableGroup(),
                verticalArrangement = Arrangement.spacedBy(CpSpacing.listRowGap),
            ) {
                loadedProviders.forEachIndexed { index, row ->
                    OnboardingOptionCard(
                        index = index,
                        count = loadedProviders.size,
                        icon = Icons.Rounded.Extension,
                        title = row.name,
                        description = row.meta,
                        selected = row.active,
                        enabled = !row.active && !isImporting,
                        badge = if (row.active) s.activeProvider else null,
                        onClick = { onActivateProvider(row.id) },
                    )
                }
            }
        } else if (!hasProvider) {
            Spacer(Modifier.height(12.dp))
            OnboardingCard {
                CpText(
                    text = s.localModeTitle,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = Int.MAX_VALUE,
                )
                Spacer(Modifier.height(4.dp))
                CpText(
                    text = s.localModeBody,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = Int.MAX_VALUE,
                )
            }
        }

        Spacer(Modifier.height(4.dp))
        TextButton(onClick = onOpenProviderManagement, enabled = !isImporting) {
            CpText(s.manageProviders, style = MaterialTheme.typography.labelLarge, maxLines = Int.MAX_VALUE)
        }
    }
}

@Composable
private fun CloudProviderSection(
    isImporting: Boolean,
    isNetworkAllowed: Boolean,
    isRefreshingCatalog: Boolean,
    cloudProviders: List<OnboardCloudProviderItem>,
    catalogError: String?,
    onEnableNetworkAndRefresh: () -> Unit,
    onRefreshCatalog: () -> Unit,
    onInstallCloudProvider: (String) -> Unit,
) {
    val s = cpStrings().onboarding
    OnboardingCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Filled.CloudQueue,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(8.dp))
            CpText(
                text = s.cloudSection,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = Int.MAX_VALUE,
                modifier = Modifier.weight(1f),
            )
            if (isNetworkAllowed) {
                IconButton(
                    onClick = onRefreshCatalog,
                    enabled = !isRefreshingCatalog && !isImporting,
                    shapes = IconButtonDefaults.shapes(),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Refresh,
                        contentDescription = s.refreshCatalog,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(10.dp))

        when {
            !isNetworkAllowed -> {
                CpText(
                    text = s.cloudDisabledNote,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = Int.MAX_VALUE,
                )
                Spacer(Modifier.height(12.dp))
                OnboardingActionButton(
                    label = s.enableCloudAndFetch,
                    onClick = onEnableNetworkAndRefresh,
                    icon = Icons.Filled.CloudQueue,
                )
            }
            isRefreshingCatalog && cloudProviders.isEmpty() -> {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 14.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CpLoadingIndicator(Modifier.size(20.dp))
                    Spacer(Modifier.width(10.dp))
                    CpText(
                        text = s.fetchingCatalog,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = Int.MAX_VALUE,
                    )
                }
            }
            cloudProviders.isNotEmpty() -> {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    cloudProviders.forEach { item ->
                        CloudProviderRow(
                            item = item,
                            isImporting = isImporting,
                            onInstall = { onInstallCloudProvider(item.key) },
                        )
                    }
                }
            }
            else -> {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    CpText(
                        text = catalogError ?: s.noRecommended,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (catalogError != null) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        textAlign = TextAlign.Center,
                        maxLines = Int.MAX_VALUE,
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = onRefreshCatalog, enabled = !isRefreshingCatalog) {
                        CpText(s.retry, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CloudProviderRow(
    item: OnboardCloudProviderItem,
    isImporting: Boolean,
    onInstall: () -> Unit,
) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = cpNestedSurface(),
        modifier = Modifier.fillMaxWidth(),
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(12.dp)) {
            val stack = maxWidth / LocalDensity.current.fontScale < 284.dp || !item.isCompatible
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = if (stack) Alignment.Top else Alignment.CenterVertically,
            ) {
                val downloadState = when {
                    !item.isDownloading -> PluginDownloadVisualState.Idle
                    item.downloadProgress != null && item.downloadProgress > 0f ->
                        PluginDownloadVisualState.Progress(item.downloadProgress)
                    else -> PluginDownloadVisualState.Indeterminate
                }
                PluginIconWithDownloadProgress(
                    icon = item.icon,
                    downloadState = downloadState,
                    size = 42.dp,
                    versionHint = item.version,
                )
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        CpText(
                            text = item.name,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = Int.MAX_VALUE,
                        )
                        CpText(
                            text = "v${item.version}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = Int.MAX_VALUE,
                        )
                    }
                    if (!item.description.isNullOrBlank()) {
                        CpText(
                            text = item.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 3,
                        )
                    }
                    if (stack) CloudProviderAction(item, isImporting, onInstall)
                }
                if (!stack) CloudProviderAction(item, isImporting, onInstall)
            }
        }
    }
}

@Composable
private fun CloudProviderAction(
    item: OnboardCloudProviderItem,
    isImporting: Boolean,
    onInstall: () -> Unit,
) {
    val s = cpStrings().onboarding
    when {
        item.isDownloading -> CpText(
            text = if (item.downloadProgress != null) {
                "${(item.downloadProgress * 100).toInt()}%"
            } else {
                s.installing
            },
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
            maxLines = Int.MAX_VALUE,
        )
        item.isInstalled -> Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = Icons.Filled.Check,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp),
            )
            CpText(
                text = s.installed,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Medium,
                maxLines = Int.MAX_VALUE,
            )
        }
        !item.isCompatible -> CpText(
            text = item.incompatibilityReason ?: s.incompatible,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.error,
            maxLines = Int.MAX_VALUE,
        )
        else -> Button(
            onClick = onInstall,
            enabled = !isImporting,
            shapes = ButtonDefaults.shapes(),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
            modifier = Modifier.heightIn(min = CpSpacing.touchTarget),
        ) {
            CpText(s.fetch, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        }
    }
}

@Composable
private fun LocalImportSection(
    isImporting: Boolean,
    onPickZip: () -> Unit,
) {
    val s = cpStrings().onboarding
    OnboardingCard {
        CpText(
            text = s.localImportTitle,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            maxLines = Int.MAX_VALUE,
        )
        Spacer(Modifier.height(4.dp))
        CpText(
            text = s.localImportBody,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = Int.MAX_VALUE,
        )
        Spacer(Modifier.height(12.dp))
        OnboardingActionButton(
            label = s.importLocal,
            onClick = onPickZip,
            icon = Icons.Filled.FolderZip,
            enabled = !isImporting,
            tonal = true,
        )
        if (isImporting) {
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CpLoadingIndicator(Modifier.size(20.dp))
                Spacer(Modifier.width(10.dp))
                CpText(
                    text = s.processingModule,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = Int.MAX_VALUE,
                )
            }
        }
    }
}

// ---------------------------------------------------------------- 3 · 外观

@Composable
private fun OnboardingAppearancePage(
    stepIndex: Int,
    stepCount: Int,
    selectedThemeMode: ThemeMode,
    onSelectThemeMode: (ThemeMode) -> Unit,
) {
    val strings = cpStrings()
    val s = strings.onboarding
    OnboardingStepLayout(
        intro = {
            OnboardingHeader(
                eyebrow = s.stepProgress(stepIndex + 1, stepCount),
                title = s.appearanceTitle,
                description = s.appearanceBody,
            )
        },
    ) {
        Column(
            modifier = Modifier.selectableGroup(),
            verticalArrangement = Arrangement.spacedBy(CpSpacing.listRowGap),
        ) {
            ThemeMode.entries.forEachIndexed { index, mode ->
                OnboardingOptionCard(
                    index = index,
                    count = ThemeMode.entries.size,
                    icon = when (mode) {
                        ThemeMode.SYSTEM -> Icons.Filled.Computer
                        ThemeMode.LIGHT -> Icons.Filled.LightMode
                        ThemeMode.DARK -> Icons.Filled.DarkMode
                    },
                    title = mode.displayName(strings),
                    description = when (mode) {
                        ThemeMode.SYSTEM -> s.appearanceModeSystemNote
                        ThemeMode.LIGHT -> s.appearanceModeLightNote
                        ThemeMode.DARK -> s.appearanceModeDarkNote
                    },
                    selected = mode == selectedThemeMode,
                    badge = if (mode == ThemeMode.SYSTEM) s.appearanceRecommended else null,
                    onClick = { onSelectThemeMode(mode) },
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        CpText(
            text = s.appearanceFooter,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            maxLines = Int.MAX_VALUE,
            modifier = Modifier.padding(horizontal = 12.dp),
        )
    }
}

// ---------------------------------------------------------------- 5 · 完成

@Composable
private fun OnboardingDonePage(
    stepIndex: Int,
    stepCount: Int,
    providerSummary: String,
    accountSummary: String,
    appearanceSummary: String,
) {
    val s = cpStrings().onboarding
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    OnboardingStepLayout(
        intro = { height ->
            OnboardingIconCollage(
                icons = listOf(
                    Icons.Filled.CheckCircle,
                    Icons.Filled.Favorite,
                    Icons.Filled.GraphicEq,
                    Icons.Filled.LibraryMusic,
                    Icons.Filled.AutoAwesome,
                ),
                height = (height / scale * 0.30f).coerceIn(72.dp, 178.dp),
            )
            Spacer(Modifier.height(6.dp))
            OnboardingHeader(
                eyebrow = s.stepProgress(stepIndex + 1, stepCount),
                title = s.doneTitle,
                description = s.doneBody,
            )
        },
    ) {
        OnboardingCard {
            OnboardingSummaryRow(
                icon = Icons.Filled.Extension,
                label = s.doneProviderLabel,
                value = providerSummary,
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            OnboardingSummaryRow(
                icon = Icons.Filled.WorkspacePremium,
                label = s.doneAccountLabel,
                value = accountSummary,
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
            OnboardingSummaryRow(
                icon = Icons.Filled.AutoAwesome,
                label = s.doneAppearanceLabel,
                value = appearanceSummary,
            )
        }
        Spacer(Modifier.height(12.dp))
        CpText(
            text = s.doneHint,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            maxLines = Int.MAX_VALUE,
            modifier = Modifier.padding(horizontal = 12.dp),
        )
    }
}

// ---------------------------------------------------------------- 辅助

/** 默认登录占位（纯预览 / 未注入登录面板时）。 */
@Composable
private fun OnboardingAccountPlaceholder(modifier: Modifier) {
    val s = cpStrings().onboarding
    OnboardingStepLayout(
        modifier = modifier,
        intro = {
            OnboardingHeader(
                eyebrow = s.stepProgress(4, 5),
                title = s.accountPlaceholderTitle,
                description = s.accountPlaceholderBody,
            )
        },
    ) { }
}

/** 首步可直接转到音源切换。 */
@Composable
private fun OnboardingProviderPill(
    label: String,
    value: String,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = cpCardSurface(),
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    ) {
        Row(
            modifier = Modifier.heightIn(min = CpSpacing.touchTarget).padding(horizontal = 14.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Rounded.Extension,
                contentDescription = label,
                modifier = Modifier.size(18.dp),
            )
            Box(Modifier.weight(1f, fill = false)) {
                CpText(
                    text = value,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
            }
            Icon(
                imageVector = Icons.Filled.SwapHoriz,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun OnboardingLanguagePill(
    current: AppLanguage,
    onSelectLanguage: (AppLanguage) -> Unit,
) {
    val s = cpStrings()
    var expanded by remember { mutableStateOf(false) }
    val currentLabel = when (current) {
        AppLanguage.SYSTEM -> s.language.optionSystem
        AppLanguage.ZH_HANS -> s.language.optionZhHans
        AppLanguage.ENGLISH -> s.language.optionEnglish
    }
    BoxWithConstraints {
        val compact = maxWidth < 272.dp * LocalDensity.current.fontScale
        Surface(
            onClick = { expanded = true },
            modifier = Modifier.semantics { if (compact) stateDescription = currentLabel },
            shape = CircleShape,
            color = cpCardSurface(),
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        ) {
            Row(
                modifier = Modifier.heightIn(min = CpSpacing.touchTarget).padding(horizontal = 14.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Filled.Language,
                    contentDescription = s.onboarding.languageLabel,
                    modifier = Modifier.size(18.dp),
                )
                if (compact) {
                    Icon(Icons.Filled.ArrowDropDown, contentDescription = null, modifier = Modifier.size(20.dp))
                } else {
                    CpText(
                        text = currentLabel,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                }
            }
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            AppLanguage.entries.forEach { language ->
                val label = when (language) {
                    AppLanguage.SYSTEM -> s.language.optionSystem
                    AppLanguage.ZH_HANS -> s.language.optionZhHans
                    AppLanguage.ENGLISH -> s.language.optionEnglish
                }
                DropdownMenuItem(
                    text = {
                        CpText(
                            text = label,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (language == current) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            maxLines = 1,
                        )
                    },
                    trailingIcon = if (language == current) {
                        {
                            Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    } else {
                        null
                    },
                    onClick = {
                        expanded = false
                        onSelectLanguage(language)
                    },
                )
            }
        }
    }
}
