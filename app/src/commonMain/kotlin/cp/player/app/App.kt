package cp.player.app

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Transition
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isBackPressed
import androidx.compose.ui.input.pointer.isForwardPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.PlatformTextInputInterceptor
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import cp.player.app.ui.navigation.AppNavKey
import cp.player.app.ui.theme.visibleBottomInset
import cp.player.app.ui.navigation.CpNavDisplay
import cp.player.app.ui.navigation.CpNavStack
import cp.player.app.ui.navigation.PageMotion
import cp.player.app.ui.navigation.createAppEntryProvider
import cp.player.app.ui.navigation.rememberCpNavStack
import cp.player.app.ui.anim.CoverFlightHost
import cp.player.app.ui.anim.ParabolicFlightHost
import cp.player.app.presentation.navigation.AppRoute
import cp.player.app.ui.component.CpTitleBarHeight
import cp.player.app.ui.component.LocalCustomInterfaceBackgroundActive
import cp.player.app.ui.component.LandscapePlaybackGutter
import cp.player.app.ui.component.LandscapePlaybackMargin
import cp.player.app.ui.component.MiniPlayer
import cp.player.app.ui.component.useLandscapePlaybackToolbar
import cp.player.app.ui.component.ProvideIsExpanded
import cp.player.app.ui.component.cpCustomInterfaceBackground
import cp.player.app.ui.component.rememberCustomBackgroundFor
import cp.player.app.ui.component.CustomBackgroundTarget
import cp.player.app.ui.screen.MainScreen
import cp.player.app.ui.screen.OnboardingScreen
import cp.player.app.ui.screen.PlayerScreen
import cp.player.app.ui.theme.CpMotion
import cp.player.app.i18n.cpStrings
import cp.player.app.platform.PlatformMediaControlsEffect
import cp.player.app.update.AppUpdateHost
import cp.player.app.ui.util.popToMainShell
import cp.player.core.MusicBackend
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * 应用根 Composable。
 *
 * 假定平台入口已在调用前完成 [MusicBackend.init]（由 androidMain/desktopMain 执行）。
 * 负责主题应用与 Nav3 根栈的初始路由判定：
 * - `onboarding_done` 未置位 → [OnboardingScreen]（首次使用引导；音源导入是**可选**一步，
 *   用户可以不导入音源、只播本机音乐）
 * - 其余（含 `BackendState.NoProvider` 的本地模式）→ [MainScreen]
 *
 * 通过观察 [MusicBackend.stateFlow] 响应 Provider 增删导致的瞬态切换，
 * 根 Navigator 起点由首次组合决定；后续 Ready 状态变化通过 LaunchedEffect 自动导航。
 *
 * @param titleBar 桌面端自绘窗口标题栏的槽位，由 `desktopMain` 的 `Main.kt` 注入。
 *   它被渲染在**主题之内、Navigator 之上**，这两个位置都是硬约束：
 *   放到主题外拿不到配色；放到 Navigator 之下（例如塞进 `MainScreen`）会在 push 到
 *   `AccountScreen` / `SettingsScreen` 时被目标页面盖住 —— 窗口已经没有系统边框了，
 *   那意味着用户既移不动也关不掉窗口。Android 侧传 null，布局与改动前完全一致。
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun App(
    titleBar: (@Composable (CpNavStack<AppNavKey>) -> Unit)? = null,
) {
    PlaybackMediaControlsBridge()
    NextTrackCoverPrefetchEffect()

    // 系统通知被点击 → 把目标会话记进 AppModel（**不在这里直接导航**）。
    //
    // 为什么不直接 push：Android 冷启动时点击发生在**组合之前**，此刻还没有 navigator。
    // 平台层把这次点击缓存下来、在注册这一刻补投（见 PlatformNotifications 的说明），
    // 这里只负责落成状态，真正的导航在下面的 Navigator 作用域里消费。
    androidx.compose.runtime.LaunchedEffect(Unit) {
        cp.player.app.platform.setOnMessageNotificationClick { providerId, peerUid, title ->
            AppModel.onMessageNotificationClicked(providerId, peerUid, title)
        }
    }

    // 启动：应用持久化音质到播放控制器 + 拉取用户资料/收藏 + 启动播放历史记录 + 补齐最近播放缺失字段
    // + 启动封面取色（「跟随封面」主题用）
    androidx.compose.runtime.LaunchedEffect(Unit) {
        AppModel.syncPlaybackQuality()
        AppModel.syncAudioEffect()
        AppModel.syncFade()
        AppModel.syncPlaybackSpeedAndPitch()
        AppModel.syncFlickEngineToggles()
        AppModel.syncAudioOutput()
        AppModel.syncSmartKaraokeLrc()
        AppModel.restoreLocalServer()
        AppModel.restoreLyricPush()
        cp.player.app.lyrics.floating.FloatingLyricsController.ensureLoaded()
        AppModel.restoreAggressiveStandby()
        AppModel.restoreLanSync()
        AppModel.restoreLanVisibility()
        AppModel.refreshUserProfile()
        AppModel.startHistoryRecorder()
        AppModel.startListeningRecorder()
        AppModel.startRecentTracksEnrich()
        AppModel.startCoverColorTracking()
        AppModel.startFmAutoLoader()
        AppModel.startQueueContinueWatcher()
        AppModel.startWebDavAutoBackup()
    }

    // 网络类型变化（WiFi ↔ 蜂窝/热点）：按当前网络重选音质档位并同步给播放控制器。
    // 与上面的启动块分开一个 LaunchedEffect：这条流要持续收集整个会话，
    // Android 侧首发射会纠正初始 metered 状态（冷启动就在蜂窝上的情形）。
    androidx.compose.runtime.LaunchedEffect(Unit) {
        cp.player.app.platform.networkMeteredChanges()
            .collect { AppModel.onNetworkMeteredChanged(it) }
    }

    AppTheme {
        val s = cpStrings()
        val hardwareKeyboardConnected by cp.player.app.platform.hardwareKeyboardConnectedChanges()
            .collectAsState(initial = cp.player.app.platform.isHardwareKeyboardConnected())
        val latestHardwareKeyboard by androidx.compose.runtime.rememberUpdatedState(hardwareKeyboardConnected)
        androidx.compose.runtime.DisposableEffect(Unit) {
            cp.player.app.shortcut.AndroidShortcutBridge.onKeyEvent = { keyEvent ->
                cp.player.app.shortcut.dispatchAppShortcut(keyEvent, hasHardwareKeyboard = latestHardwareKeyboard)
            }
            onDispose {
                cp.player.app.shortcut.AndroidShortcutBridge.onKeyEvent = null
            }
        }
        var activeTextInputSessions by androidx.compose.runtime.remember {
            androidx.compose.runtime.mutableIntStateOf(0)
        }
        @OptIn(ExperimentalComposeUiApi::class)
        val textInputInterceptor = remember {
            PlatformTextInputInterceptor { request, nextHandler ->
                activeTextInputSessions++
                val endShortcutGuard = cp.player.app.shortcut.TextInputShortcutGuard.beginSession()
                try {
                    nextHandler.startInputMethod(request)
                } finally {
                    endShortcutGuard()
                    activeTextInputSessions--
                }
            }
        }
        CompositionLocalProvider(
            cp.player.app.ui.util.LocalHardwareKeyboardConnected provides hardwareKeyboardConnected,
        ) {
        @OptIn(ExperimentalComposeUiApi::class)
        InterceptPlatformTextInput(textInputInterceptor) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                // 桌面端在预览阶段先分流非输入态快捷键：避免 LazyColumn/ScrollColumn/LazyRow 的
                // ScrollableNode 先吞掉 PageUp/PageDown，或获得初始焦点的按钮吞掉 Space。
                // 输入框聚焦期间（activeTextInputSessions > 0）及 Esc 返回键仍交给下层优先处理，
                // 未消费的组合键再回落到窗口级 onKeyEvent。
                .onPreviewKeyEvent { keyEvent ->
                    if (!cp.player.app.platform.isAndroidPlatform() && activeTextInputSessions == 0) {
                        cp.player.app.shortcut.dispatchAppShortcut(
                            event = keyEvent,
                            hasHardwareKeyboard = hardwareKeyboardConnected,
                            handleBack = false,
                        )
                    } else {
                        false
                    }
                }
                .onKeyEvent { keyEvent ->
                    if (cp.player.app.platform.isAndroidPlatform()) {
                        cp.player.app.shortcut.dispatchAppShortcut(
                            event = keyEvent,
                            hasHardwareKeyboard = hardwareKeyboardConnected,
                        )
                    } else {
                        false
                    }
                },
            // 整窗底板由 AppCustomInterfaceBackgroundHost 统一绘制（默认走 cpPageSurface，开启界面自定义背景时画壁纸）。
            // 显式指定 contentColor = onSurface：Material3 Surface 在透明底色下无法通过 contentColorFor 推导，会回退到黑色。
            color = Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ) {
            AppCustomInterfaceBackgroundHost {
            val initialized by AppModel.initialized.collectAsState()
            val state by AppModel.backendState.collectAsState()
            // onboarding_done 必须进 remember key：否则引导完成时 startDestination 还是旧值，
            // 下面的 LaunchedEffect(startDestination) 不会触发，replaceAll 会把人留在引导页。
            val onboardingDone by AppModel.onboardingDoneFlow.collectAsState()
            val startDestination = remember(initialized, state, onboardingDone) {
                AppState.startDestination(initialized, state, onboardingDone)
            }
            val start = remember(startDestination, s) {
                val vid = cp.player.app.ui.navigation.nextAppNavVisitId()
                when (startDestination) {
                    AppStartDestination.Loading -> AppNavKey.Startup(s.common.initializingBackend, visitId = vid)
                    AppStartDestination.Onboarding -> AppNavKey.Route(AppRoute.Onboarding(), visitId = vid)
                    AppStartDestination.Main -> AppNavKey.Route(AppRoute.Main, visitId = vid)
                    is AppStartDestination.Error -> AppNavKey.BackendError(startDestination.message, visitId = vid)
                }
            }
            AppModel.ensureAnchorStoreConfigured()
            val navigator = rememberCpNavStack<AppNavKey>(start, "window-routes", AppNavKey::contentKey)
            val rootEntryProvider = remember { createAppEntryProvider() }
            val playerOverlay = cp.player.app.ui.navigation.rememberPlayerOverlayController()
            val returnSignals = remember { cp.player.app.ui.navigation.NavigationReturnSignalState() }
            val playerOverlayVisible = playerOverlay.isVisibleOnScreen
            var prevPlayerOverlayVisible by remember { mutableStateOf(playerOverlayVisible) }
            LaunchedEffect(playerOverlayVisible) {
                if (prevPlayerOverlayVisible && !playerOverlayVisible) {
                    returnSignals.notifyPlayerClosed()
                }
                prevPlayerOverlayVisible = playerOverlayVisible
            }
            val independentPlayerPage = remember { PlayerScreen() }
            run {
                val appNavigator = remember(navigator, playerOverlay) {
                    cp.player.app.ui.navigation.CpNavAppNavigator(navigator, navigator, playerOverlay)
                }
                // Backend startup changes the root, independently of pages above it.
                LaunchedEffect(startDestination) {
                    if (startDestination !is AppStartDestination.Main) {
                        playerOverlay.closeImmediately()
                    }
                    val current = navigator.first
                    val sameRootKind = when {
                        current is AppNavKey.Route && start is AppNavKey.Route ->
                            current.route::class == start.route::class
                        else -> current::class == start::class
                    }
                    if (!sameRootKind ||
                        (startDestination is AppStartDestination.Error &&
                            current is AppNavKey.BackendError &&
                            start is AppNavKey.BackendError &&
                            current.message != start.message)
                    ) {
                        navigator.replaceAll(start)
                    }
                }

                // 启动且进入主界面后，触发「打开软件自动播放」
                LaunchedEffect(startDestination) {
                    if (startDestination is AppStartDestination.Main) {
                        AppModel.triggerStartupAutoPlay()
                    }
                }

                // 通知点击 → 跳到对应会话。
                //
                // 必须在 Navigator 作用域内：要 push 到根栈。先 `popToMainShell()` 是因为
                // 点击可能发生在任意路由页（播放页 / 设置 / 引导）之上 —— 直接 push 会叠在
                // 那层之上，用户返回时看到的还是原来的页面，观感像「跳歪了」。
                // 引导流程（尚未进主壳层）里不导航：那时还没有消息页可回。
                val pendingOpen = AppModel.pendingMessageOpenFlow.collectAsState().value
                LaunchedEffect(pendingOpen, startDestination) {
                    val target = pendingOpen ?: return@LaunchedEffect
                    if (!MessageDeepLinkRouting.shouldHandle(
                            isMain = startDestination is AppStartDestination.Main,
                            hasPendingRequest = true,
                        )
                    ) return@LaunchedEffect
                    val provider = MessageDeepLinkRouting.resolveProvider(
                        requestedProviderId = target.providerId,
                        providers = AppModel.availableProviders(),
                        providerId = { it.id },
                    )
                    if (provider == null) {
                        AppModel.consumePendingMessageOpen()
                        println("通知会话未打开：找不到音源 ${target.providerId}")
                        return@LaunchedEffect
                    }
                    if (!MessageDeepLinkRouting.isAlreadyActive(target.providerId, AppModel.activeProviderId())) {
                        when (val result = AppModel.switchProvider(provider)) {
                            is cp.player.core.BackendResult.Success -> Unit
                            is cp.player.core.BackendResult.Error -> {
                                AppModel.consumePendingMessageOpen()
                                println("通知会话未打开：切换音源失败 (${result.message})")
                                return@LaunchedEffect
                            }
                            is cp.player.core.BackendResult.Unsupported -> {
                                AppModel.consumePendingMessageOpen()
                                println("通知会话未打开：音源不支持切换 (${result.message})")
                                return@LaunchedEffect
                            }
                        }
                    }
                    AppModel.consumePendingMessageOpen()
                    playerOverlay.closeImmediately()
                    navigator.popToMainShell()
                    appNavigator.push(
                        AppRoute.Chat(
                            peerUid = target.peerUid,
                            peerName = target.title.ifBlank { null },
                        )
                    )
                }

                // 桌面端 Esc 兜底回退（后注册优先，不干扰内层页面的 BackHandler；与标题栏返回键同链）。
                if (!cp.player.app.platform.isAndroidPlatform()) {
                    cp.player.app.platform.BackHandler(
                        enabled = navigator.size > 1 || cp.player.app.ui.util.DesktopShell.pageCanGoBack,
                    ) {
                        if (navigator.size > 1) navigator.pop()
                        else if (cp.player.app.ui.util.DesktopShell.pageCanGoBack) {
                            cp.player.app.ui.util.DesktopShell.backRequested = true
                        }
                    }
                }

                // 桌面全局快捷键「打开设置」（默认 Ctrl + ,）。
                //
                // 必须在这里消费，不能在按键回调里直接置 `settingsRequested` —— 后者在
                // `MainScreen` 离开组合时没人接（见 `DesktopShell.openSettingsFromShortcut` 的
                // KDoc）。先 `popToMainShell()` 把 `MainScreen` 拉回栈顶，它随后的组合里
                // `LaunchedEffect(settingsRequested)` 就会读到刚置上的 `true` 并打开面板。
                // 顺序不能反：先置标志，`MainScreen` 那时还没回到栈顶，指令又会悬空。
                val openSettingsFromShortcut =
                    cp.player.app.ui.util.DesktopShell.openSettingsFromShortcut
                LaunchedEffect(openSettingsFromShortcut) {
                    if (openSettingsFromShortcut) {
                        cp.player.app.ui.util.DesktopShell.openSettingsFromShortcut = false
                        playerOverlay.closeImmediately()
                        navigator.popToMainShell()
                        cp.player.app.ui.util.DesktopShell.settingsRequested = true
                    }
                }

                val togglePlayerFromShortcut = cp.player.app.ui.util.DesktopShell.togglePlayerFromShortcut
                LaunchedEffect(togglePlayerFromShortcut, initialized) {
                    if (togglePlayerFromShortcut) {
                        cp.player.app.ui.util.DesktopShell.togglePlayerFromShortcut = false
                        if (initialized) playerOverlay.toggle()
                    }
                }

                val openSearchFromShortcut = cp.player.app.ui.util.DesktopShell.openSearchFromShortcut
                LaunchedEffect(openSearchFromShortcut) {
                    if (openSearchFromShortcut) {
                        cp.player.app.ui.util.DesktopShell.openSearchFromShortcut = false
                        playerOverlay.closeImmediately()
                        navigator.popToMainShell()
                        cp.player.app.ui.util.DesktopShell.openSearchRequested = true
                    }
                }

                val focusGlobalSearchFromShortcut =
                    cp.player.app.ui.util.DesktopShell.focusGlobalSearchFromShortcut
                LaunchedEffect(focusGlobalSearchFromShortcut, titleBar != null) {
                    if (focusGlobalSearchFromShortcut) {
                        cp.player.app.ui.util.DesktopShell.focusGlobalSearchFromShortcut = false
                        playerOverlay.closeImmediately()
                        if (titleBar != null) {
                            cp.player.app.ui.util.DesktopShell.focusGlobalSearchNonce++
                        } else {
                            navigator.popToMainShell()
                            cp.player.app.ui.util.DesktopShell.openSearchRequested = true
                        }
                    }
                }

                val backFromShortcut = cp.player.app.ui.util.DesktopShell.backFromShortcut
                LaunchedEffect(backFromShortcut) {
                    if (backFromShortcut) {
                        cp.player.app.ui.util.DesktopShell.backFromShortcut = false
                        if (!cp.player.app.platform.dispatchPageBack()) {
                            if (navigator.size > 1) navigator.pop()
                            else if (cp.player.app.ui.util.DesktopShell.pageCanGoBack) {
                                cp.player.app.ui.util.DesktopShell.backRequested = true
                            }
                        }
                    }
                }

                val forwardFromShortcut = cp.player.app.ui.util.DesktopShell.forwardFromShortcut
                LaunchedEffect(forwardFromShortcut) {
                    if (forwardFromShortcut) {
                        cp.player.app.ui.util.DesktopShell.forwardFromShortcut = false
                        if (!cp.player.app.platform.hasPageBackHandler()) {
                            if (navigator.canForward) navigator.forward()
                            else if (cp.player.app.ui.util.DesktopShell.pageCanGoForward) {
                                cp.player.app.ui.util.DesktopShell.forwardRequested = true
                            }
                        }
                    }
                }

                val openDownloadsFromShortcut = cp.player.app.ui.util.DesktopShell.openDownloadsFromShortcut
                LaunchedEffect(openDownloadsFromShortcut) {
                    if (openDownloadsFromShortcut) {
                        cp.player.app.ui.util.DesktopShell.openDownloadsFromShortcut = false
                        playerOverlay.closeImmediately()
                        navigator.popToMainShell()
                        cp.player.app.ui.util.DesktopShell.downloadsRequested = true
                    }
                }

                val openAiAssistantFromShortcut = cp.player.app.ui.util.DesktopShell.openAiAssistantFromShortcut
                LaunchedEffect(openAiAssistantFromShortcut) {
                    if (openAiAssistantFromShortcut) {
                        cp.player.app.ui.util.DesktopShell.openAiAssistantFromShortcut = false
                        playerOverlay.closeImmediately()
                        navigator.popToMainShell()
                        cp.player.app.ui.util.DesktopShell.aiAssistantRequested = true
                    }
                }

                val switchTabIndexFromShortcut = cp.player.app.ui.util.DesktopShell.switchTabIndexFromShortcut
                LaunchedEffect(switchTabIndexFromShortcut) {
                    val idx = switchTabIndexFromShortcut
                    if (idx != null) {
                        cp.player.app.ui.util.DesktopShell.switchTabIndexFromShortcut = null
                        playerOverlay.closeImmediately()
                        navigator.popToMainShell()
                        cp.player.app.ui.util.DesktopShell.requestedTabIndex = idx
                    }
                }

                // 把「窗口是否够宽」发布给**整棵 Navigator**。
                // 必须在这里 provide 一次：MainScreen 内部也 provide 了同一个 local，
                // 但 push 出去的路由页与 MainScreen 是 Navigator 里的兄弟节点，拿不到它，
                // 于是设置 / 账号 / 引导这些页面在宽窗口上也会读到默认 false（手机布局）。
                ProvideIsExpanded {
                    // ── 播放页沉浸态（见 LocalWindowImmersive / LocalPlayerTopInset）──
                    //
                    // 三件事同时成立才算：注入了自绘标题栏（桌面端）、窗口是 Expanded 宽度、
                    // **有桌面播放页在显示**。
                    val immersive = titleBar != null &&
                        cp.player.app.ui.component.LocalIsExpanded.current &&
                        (cp.player.app.ui.component.isPlayerStageActive ||
                            playerOverlay.isExpanded ||
                            (navigator.lastOrNull as? AppNavKey.Route)?.route is AppRoute.Player ||
                            (navigator.lastOrNull as? AppNavKey.Route)?.route is AppRoute.AnnualReport)
                    val topInset by animateDpAsState(
                        targetValue = if (immersive) 0.dp else CpTitleBarHeight,
                        animationSpec = tween(
                            durationMillis = CpMotion.PlayerExpandMs,
                            easing = FastOutSlowInEasing,
                        ),
                        label = "playerImmersiveTopInset",
                    )
                    // 仍钳一道：换动效规格（或将来有人改回 spring）时不至于抛异常。
                    val clampedTopInset = topInset.coerceAtLeast(0.dp)
                    val mouseNavModifier = if (!cp.player.app.platform.isAndroidPlatform()) {
                        Modifier.pointerInput(navigator, playerOverlay) {
                            awaitPointerEventScope {
                                while (true) {
                                    val event = awaitPointerEvent(PointerEventPass.Initial)
                                    if (event.type == PointerEventType.Press) {
                                        when {
                                            event.buttons.isBackPressed -> {
                                                event.changes.forEach { it.consume() }
                                                if (!cp.player.app.platform.dispatchPageBack()) {
                                                    if (navigator.size > 1) navigator.pop()
                                                    else if (cp.player.app.ui.util.DesktopShell.pageCanGoBack) {
                                                        cp.player.app.ui.util.DesktopShell.backRequested = true
                                                    }
                                                }
                                            }
                                            event.buttons.isForwardPressed -> {
                                                event.changes.forEach { it.consume() }
                                                if (!cp.player.app.platform.hasPageBackHandler()) {
                                                    if (navigator.canForward) navigator.forward()
                                                    else if (cp.player.app.ui.util.DesktopShell.pageCanGoForward) {
                                                        cp.player.app.ui.util.DesktopShell.forwardRequested = true
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        Modifier
                    }
                    // 页面级滚轮兜底（**所有平台**，不再只有 Android）。
                    //
                    // Compose 的滚轮只在 `Main` pass 由**可滚动容器自己**消费：鼠标落在
                    // 页面的固定 header（问候抬头 / 每日推荐 / 下载页的页签行）、顶栏空白、
                    // 卡片之间的留白上时，hit path 上没有任何 scrollable ⇒ 事件无人消费，
                    // 页面一格都滚不动。而页面一旦滚下去，那片区域被列表接管，滚轮又「好了」，
                    // 用户看到的就是「页面在顶部时鼠标滚轮向下滚没反应」。
                    //
                    // 这里在根节点（`Final` pass，晚于所有消费者）兜底：只有 `isConsumed`
                    // 全为 false 才把滚动量交给 `PageScrollRegistry` 派发给当前页面的滚动容器。
                    // 列表自己能滚时早已消费，横向卡片行的 `desktopHorizontalWheelScroll`
                    // 也已在同一 pass 更早（子先父后）判断过，不会互相抢。
                    //
                    // ⚠️ 每格像素按平台取：桌面端 `scrollDelta.y` 单位是「行」
                    // （AWT `preciseWheelRotation`，一格 = 1.0），乘 64dp 会一格滚掉大半屏。
                    val pageWheelFallbackModifier = run {
                        val stepDp = if (cp.player.app.platform.isAndroidPlatform()) 64.dp else 48.dp
                        val scrollFactorPx = with(LocalDensity.current) { stepDp.toPx() }
                        Modifier.pointerInput(scrollFactorPx) {
                            awaitPointerEventScope {
                                while (true) {
                                    val event = awaitPointerEvent(PointerEventPass.Final)
                                    if (event.type == PointerEventType.Scroll &&
                                        event.changes.none { it.isConsumed }
                                    ) {
                                        val change = event.changes.firstOrNull() ?: continue
                                        val scrollY = change.scrollDelta.y
                                        if (scrollY != 0f) {
                                            val deltaPx = scrollY * scrollFactorPx
                                            if (cp.player.app.ui.util.PageScrollRegistry.dispatchScrollDelta(
                                                    deltaPx = deltaPx,
                                                    windowX = change.position.x,
                                                    windowY = change.position.y,
                                                )
                                            ) {
                                                event.changes.forEach { it.consume() }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    Box(Modifier.fillMaxSize().then(mouseNavModifier).then(pageWheelFallbackModifier)) {
                        Column(Modifier.fillMaxSize()) {
                            // 标题栏的**占位**（不是标题栏本身）：它和下面的内容同处一个 Column，
                            // 所以非沉浸态的内容位置与改造前完全一致；沉浸态收成 0，
                            // 内容才真的顶到窗口上沿、让背景铺满。
                            if (titleBar != null) {
                                Spacer(Modifier.height(clampedTopInset))
                            }

                            // 把「窗口级顶栏是否已接管账号 / 设置入口」告诉下层。
                            // 判据是**槽位是否被注入**，不是「是不是桌面」—— 展开态分支的条件是宽度，
                            // 宽屏平板也走同一套顶栏；而且将来若给无边框加「回退到系统标题栏」的开关，
                            // 那时 isDesktop 仍为 true 但并没有标题栏。理由详见 LocalWindowChromeActive。
                            androidx.compose.runtime.CompositionLocalProvider(
                                cp.player.app.ui.component.LocalWindowChromeActive provides (titleBar != null),
                                // 根 Navigator 下发给整棵树：桌面宽屏的内容区里有内嵌 Navigator，
                                // 页面读 LocalNavigator 拿到的是内嵌那一条；要整窗路由（播放页）
                                // 的调用点必须显式用这一条。见 LocalRootNavigator 的 KDoc。
                                cp.player.app.ui.util.LocalRootNavigator provides navigator,
                                // 根导航契约：所有页面与组件通过 AppRoute 表达跳转意图。
                                cp.player.app.ui.navigation.LocalAppNavigator provides appNavigator,
                                cp.player.app.ui.navigation.LocalPlayerOverlayController provides playerOverlay,
                                cp.player.app.ui.navigation.LocalPlayerReturnNonce provides returnSignals.playerReturnNonce,
                                // 播放页要补回来的顶部内边距 = 标题栏让出的量（见 LocalPlayerTopInset）。
                                // 两者之和恒等于 CpTitleBarHeight ⇒ 内容不动，只有背景在长高。
                                cp.player.app.ui.component.LocalPlayerTopInset provides
                                    if (titleBar == null) 0.dp
                                    else (CpTitleBarHeight - clampedTopInset).coerceAtLeast(0.dp),
                            ) {
                                // 整窗「空白处右键 → 返回上一级」兜底。
                                val backItem = cp.player.app.ui.component.rememberBackContextMenuItem()
                                cp.player.app.ui.component.CpContextMenu(
                                    items = backItem?.let { listOf(it) },
                                    modifier = Modifier.fillMaxSize().weight(1f),
                                    passive = true,
                                    enabled = !cp.player.app.platform.isAndroidPlatform(),
                                ) {
                                    val isDesktopExpanded = cp.player.app.ui.component.LocalIsExpanded.current
                                    val isDesktop = isDesktopExpanded || titleBar != null
                                    val predictiveBackSetting by AppModel.predictiveBackEnabledFlow.collectAsState()
                                    val predictiveBackEnabled =
                                        cp.player.app.platform.isPredictiveBackSupported() && predictiveBackSetting
                                    val overlayCoverageState = remember { mutableFloatStateOf(0f) }
                                    val desktopPlayerMotion = isDesktopExpanded && !cp.player.app.platform.isAndroidPlatform()
                                    val playerTransition = cp.player.app.ui.navigation.rememberPlayerOverlayTransition(
                                        playerOverlay, desktopPlayerMotion,
                                    )

                                    // 全应用只有**一处** SharedTransitionLayout：本函数底部那份，
                                    // 只罩「全局 MiniPlayer + 独立播放页覆盖层」这一对（小卡片长成全屏）。
                                    // 页面栈刻意留在它之外 —— 顶栏归壳层、不进页面转场，栈里没有
                                    // 任何共享元素，塞进 LookaheadScope 只会让整棵页面树每帧白跑一遍测量。
                                    GlobalMiniPlayerHost(
                                        show = shouldShowGlobalMiniPlayer(
                                            startDestination = startDestination,
                                            lastItem = navigator.lastOrNull,
                                            miniPlayerBlockedByChat =
                                                cp.player.app.ui.util.DesktopShell.miniPlayerBlockedByChat,
                                            miniPlayerHiddenByOverlay =
                                                cp.player.app.ui.util.DesktopShell.isMiniPlayerHiddenByOverlay,
                                            contentTopRoute = cp.player.app.ui.util.DesktopShell.contentTopRoute,
                                        ),
                                        playerTransition = playerTransition,
                                        desktopPlayerMotion = desktopPlayerMotion,
                                        onClick = { playerOverlay.open() },
                                        overlayContent = {
                                            cp.player.app.ui.navigation.PlayerOverlayHost(
                                                controller = playerOverlay,
                                                transition = playerTransition,
                                                desktopMotion = desktopPlayerMotion,
                                                predictiveBackEnabled = predictiveBackEnabled,
                                                overlayCoverageState = overlayCoverageState,
                                            ) {
                                                CompositionLocalProvider(
                                                    cp.player.app.ui.anim.LocalNavAnimatedVisibilityScope provides this,
                                                    cp.player.app.ui.util.LocalKeyboardSurfaceActive provides playerOverlay.isVisibleOnScreen,
                                                ) {
                                                    independentPlayerPage.Content()
                                                }
                                            }
                                        },
                                    ) {
                                        // 转场规格只在组合期取一次：`transition` 是普通 lambda，
                                        // 里面不能调用 @Composable 的 CpMotion 取值函数。
                                        val pageTransitions = cp.player.app.ui.theme.rememberCpPageTransitions()
                                        val densityForBg = LocalDensity.current
                                        Box(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                // 播放页覆盖期间保留后台路由的滚动状态，但不再向读屏提供两套控件。
                                                .then(
                                                    if (playerOverlayVisible) {
                                                        Modifier.clearAndSetSemantics { hideFromAccessibility() }
                                                    } else {
                                                        Modifier
                                                    },
                                                )
                                                .graphicsLayer {
                                                    val coverage = if (desktopPlayerMotion) 0f else overlayCoverageState.floatValue
                                                    val scale = 1f - 0.06f * coverage
                                                    scaleX = scale
                                                    scaleY = scale
                                                    clip = coverage > 0.001f
                                                    if (clip) {
                                                        val radiusPx = with(densityForBg) { (20.dp * coverage).toPx() }
                                                        shape = RoundedCornerShape(radiusPx)
                                                    }
                                                },
                                        ) {
                                            CompositionLocalProvider(
                                                cp.player.app.ui.util.LocalKeyboardSurfaceActive provides !playerOverlay.isVisibleOnScreen,
                                            ) {
                                                val routeStack: @Composable () -> Unit = {
                                                    CpNavDisplay(
                                                        stack = navigator,
                                                        entryProvider = rootEntryProvider,
                                                        contentKeyOf = AppNavKey::contentKey,
                                                        routeKeyNameOf = AppNavKey::routeKeyName,
                                                        backEnabled = !playerOverlay.isExpanded,
                                                        predictiveBackEnabled = predictiveBackEnabled,
                                                        transition = { _, to, isPop ->
                                                            if (isDesktop) {
                                                                if (!isPop && to == PageMotion.Playlist) {
                                                                    // 仅桌面端进入歌单详情/每日推荐时配合 CoverFlight 落位；
                                                                    // 返回（isPop）走统一桌面返回转场。
                                                                    pageTransitions.playlistEnter()
                                                                } else {
                                                                    pageTransitions.desktopRoute(isPop = isPop)
                                                                }
                                                            } else {
                                                                pageTransitions.mobilePage(isPop = isPop)
                                                            }
                                                        },
                                                        predictiveTransition = { _, _, swipeEdge ->
                                                            cp.player.app.ui.navigation.cpPredictivePopTransition(swipeEdge)
                                                        },
                                                    )
                                                }
                                                // 页面栈**不放**进 SharedTransitionLayout：顶栏由壳层画、
                                                // 不进页面转场，栈里没有任何共享元素，套一层 LookaheadScope
                                                // 只会让整棵页面树每帧多跑一遍测量。
                                                routeStack()
                                            }
                                            // 播放页背景压暗遮罩（只读 FloatState 在 Draw 阶段绘制，0 重组）
                                            if (!desktopPlayerMotion) {
                                                Box(
                                                    Modifier
                                                        .fillMaxSize()
                                                        .drawBehind {
                                                            val coverage = overlayCoverageState.floatValue
                                                            if (coverage > 0.001f) {
                                                                drawRect(Color.Black.copy(alpha = 0.34f * coverage))
                                                            }
                                                        },
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // 桌面自绘窗口标题栏。**覆盖在内容之上**（不是 Column 里的第一行）：
                        // 只有这样播放页的背景才能长到窗口顶边、从标题栏底下透上来，
                        // 而常规态由上面那条 [Spacer] 占住同样的高度，版式与改造前一致。
                        //
                        // 仍在 ScreenTransition 之前、且在 Navigator 作用域内：前者保证 push
                        // 任何页面都不会盖住它（无边框窗口只能靠它移动 / 关闭），后者让它能拿到
                        // navigator 去跳账号页 / 设置页。详见 App 的 KDoc。
                        if (titleBar != null) {
                            // 标题栏**不在**上面那个 provider 里（它是 Box 的另一个孩子），
                            // 沉浸态要单独下发一次，值同源、只此一处。
                            androidx.compose.runtime.CompositionLocalProvider(
                                cp.player.app.ui.component.LocalWindowImmersive provides immersive,
                            ) {
                                Box(Modifier.align(Alignment.TopCenter).fillMaxWidth()) {
                                    titleBar.invoke(navigator)
                                }
                            }
                        }

                        // 全局反馈浮岛：挂在根 Box 最上层，位于页面栈、全局 MiniPlayer 与
                        // 播放页覆盖层之上，打开全屏播放页后 toast 也不会被盖住。
                        cp.player.app.ui.component.GlobalSnackbarHost(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 96.dp, start = 20.dp, end = 20.dp),
                        )

                        // 封面飞行器：压在整窗最顶层（页面、MiniPlayer 与桌面标题栏之上最后绘制）。
                        CoverFlightHost()
                        // 抛物线动作反馈：与封面飞行器同层，压在页面与 MiniPlayer 之上。
                        ParabolicFlightHost()
                    }
                }
            }
            AppUpdateHost()
            }
        }
        }
        }
    }
}

@Composable
private fun AppCustomInterfaceBackgroundHost(content: @Composable () -> Unit) {
    val pageSurface = cp.player.app.ui.theme.cpPageSurface()
    val resolvedBg = rememberCustomBackgroundFor(CustomBackgroundTarget.INTERFACE)
    val bgActive = resolvedBg != null
    val glassPref by AppModel.customBackgroundGlassFlow.collectAsState()
    val glassActive = bgActive && glassPref
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .then(
                    if (resolvedBg != null) {
                        Modifier.cpCustomInterfaceBackground(resolvedBg, pageSurface)
                    } else {
                        Modifier.drawBehind { drawRect(pageSurface) }
                    },
                ),
        )
        cp.player.app.ui.component.ProvideLiquidWallpaperBackdrop(
            enabled = glassActive,
            resolvedBg = resolvedBg,
            pageSurface = pageSurface,
        ) {
            CompositionLocalProvider(
                LocalCustomInterfaceBackgroundActive provides bgActive,
                cp.player.app.ui.component.LocalLiquidGlassEnabled provides glassActive,
            ) {
                content()
            }
        }
    }
}

@Composable
private fun NextTrackCoverPrefetchEffect() {
    val preloadNext by AppModel.preloadNextFlow.collectAsState()
    val platformContext = coil3.compose.LocalPlatformContext.current
    val nextCoverUrl by remember {
        AppModel.playback.state
            .map { st -> cp.player.app.ui.util.CoverPrefetcher.resolveNextTrackCoverUrl(st) }
            .distinctUntilChanged()
    }.collectAsState(initial = null)
    androidx.compose.runtime.LaunchedEffect(preloadNext, nextCoverUrl) {
        if (!preloadNext || nextCoverUrl.isNullOrBlank()) return@LaunchedEffect
        cp.player.app.ui.util.CoverPrefetcher.prefetchCover(
            context = platformContext,
            url = nextCoverUrl,
            targetPx = 128,
            writeMemoryCache = true,
        )
        cp.player.app.ui.util.CoverPrefetcher.prefetchCover(
            context = platformContext,
            url = nextCoverUrl,
            targetPx = 512,
            writeMemoryCache = true,
        )
    }
}

/**
 * 根栈当前页是否应该显示全局迷你播放器。
 *
 * 首次启动时 `startDestination` 还不是 [AppStartDestination.Main]，本来就不会显示；
 * 真正漏的是「从设置里重看引导」——那时 `startDestination` 仍是 Main，只有按当前
 * 路由排除 [OnboardingScreen] 才能把它藏掉。
 *
 * ⚠️ [contentTopRoute] 是 `MainScreen` 内容区（内嵌 Navigator）的栈顶路由。
 * NAV3 把壳层拆成「侧栏 / 底栏目的地」+「内容区栈」两层之后，聊天、视频、重看引导
 * 都推进**内容区**那条栈，根栈顶恒为 `MainScreen` —— 只看根栈会把这些页面一律判成
 * 「在首页」，小播放器就重新压在聊天输入栏和欢迎页上。所以两侧都要看。
 */
internal fun shouldShowGlobalMiniPlayer(
    startDestination: AppStartDestination,
    lastItem: Any?,
    miniPlayerBlockedByChat: Boolean,
    playerExpanded: Boolean = false,
    miniPlayerHiddenByOverlay: Boolean = false,
    contentTopRoute: cp.player.app.presentation.navigation.AppRoute? = null,
): Boolean {
    val route = (lastItem as? AppNavKey.Route)?.route
    val hidesOnRootRoute = route is AppRoute.Player ||
        route is AppRoute.Chat ||
        route is AppRoute.VideoPlayer ||
        route is AppRoute.Onboarding ||
        route is AppRoute.AnnualReport
    val hidesOnContentRoute = contentTopRoute is AppRoute.Player ||
        contentTopRoute is AppRoute.Chat ||
        contentTopRoute is AppRoute.VideoPlayer ||
        contentTopRoute is AppRoute.Onboarding ||
        contentTopRoute is AppRoute.AnnualReport
    return startDestination is AppStartDestination.Main &&
        !playerExpanded &&
        !hidesOnRootRoute &&
        !hidesOnContentRoute &&
        !miniPlayerBlockedByChat &&
        !miniPlayerHiddenByOverlay
}

/**
 * 全局 MiniPlayer 宿主（根 Navigator 上的路由页通用底栏；MainScreen 自己有一份）。
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun GlobalMiniPlayerHost(
    show: Boolean,
    playerTransition: Transition<Boolean>,
    desktopPlayerMotion: Boolean,
    onClick: () -> Unit,
    overlayContent: @Composable SharedTransitionScope.() -> Unit = {},
    pageContent: @Composable () -> Unit,
) {
    // 尾留白的判据只依赖「有没有当前曲目」—— 起/停歌才翻转。派生成独立布尔流，
    // 不订阅 200ms 的完整状态（理由见 KDoc）。remember 以 flow 实例为 key：
    // playbackController 是 `by lazy` 单例，key 平时稳定；换后端时自动重派生。
    val hasTrack by remember(AppModel.playback.state) {
        AppModel.playback.state
            .map { it.currentTrack != null }
            .distinctUntilChanged()
    }.collectAsState(initial = false)
    val density = LocalDensity.current
    var barHeightPx by remember { mutableIntStateOf(0) }
    val expanded = cp.player.app.ui.component.LocalIsExpanded.current
    val isTablet = cp.player.app.ui.component.isTabletLayout()
    val desktopChrome = cp.player.app.ui.component.LocalWindowChromeActive.current
    val sideToolbar = !desktopChrome && useLandscapePlaybackToolbar()
    val miniPlayerFloating by AppModel.miniPlayerFloatingFlow.collectAsState()
    // 贴边迷你播放器只对全宽贴边底栏成立；悬浮胶囊底栏下它必须转成悬浮卡片（见
    // `resolveMiniPlayerPresentation` 的 `bottomBarStyle` 参数）—— 这里先把「形态偏好」
    // 与「实际形态」分开：`effectiveFloating` 是实际形态（已适配），偏好值另行保留给
    // Overlay 的落点公式使用，两者不能混成一个布尔。
    val bottomBarStyleHost by AppModel.bottomBarStyleFlow.collectAsState()
    val bottomBarCompactHost by AppModel.bottomBarCompactFlow.collectAsState()
    val isFullWidthBarHost = bottomBarStyleHost == cp.player.app.ui.theme.BottomBarStyle.FULL_WIDTH
    // 仅手机窄屏（无桌面 chrome、非平板）才按底栏样式降级：桌面宽屏走侧栏、
    // 底栏样式对它无意义，不能把桌面贴边底栏误转成悬浮卡片。
    val effectiveFloating = isTablet || miniPlayerFloating ||
        (!desktopChrome && !isTablet && !isFullWidthBarHost)
    val isDesktopDocked = desktopChrome && !isTablet && !effectiveFloating
    val isMobileDocked = !desktopChrome && !isTablet && !effectiveFloating
    val dockedDesktopVisible = isDesktopDocked && show && hasTrack && barHeightPx > 0
    SideEffect {
        cp.player.app.ui.util.DesktopShell.isDockedDesktopMiniPlayerVisible = dockedDesktopVisible
    }
    DisposableEffect(Unit) {
        onDispose { cp.player.app.ui.util.DesktopShell.isDockedDesktopMiniPlayerVisible = false }
    }
    val navigationBarInset = WindowInsets.navigationBars.asPaddingValues()
        .calculateBottomPadding().coerceAtLeast(0.dp)
    // 尾留白直接取目标值，不逐帧做 animateDpAsState：
    // 它是列表末尾的底部留白，逐帧变化只会在页面转场期间让进出两个页面的 LazyColumn
    // 每帧重新测量布局并触发全树重组，带来明显顿挫。
    // 「底栏在不在」读 `isBottomBarShown`（窄屏 + 栈顶是主壳层），不能用根栈判据 ——
    // NAV3 之后根栈顶恒为 `MainScreen`，二级页盖上来时它照样为真。
    val bottomBarOnScreenForTail = cp.player.app.ui.util.DesktopShell.isBottomBarShown
    val measuredBarBody = cp.player.app.ui.util.DesktopShell.bottomBarBodyHeightPx
    val floatingNavBarBaseDp = when {
        measuredBarBody > 0 -> with(density) { measuredBarBody.toDp() }
        bottomBarCompactHost -> cp.player.app.ui.theme.BOTTOM_BAR_COMPACT_HEIGHT_DP.dp
        else -> cp.player.app.ui.theme.BOTTOM_BAR_HEIGHT_DP.dp
    }
    // 悬浮底栏模式下，内容区不再用 Scaffold 的 bottom padding 裁短视口（内容真正从悬浮胶囊下方滚过）；
    // 因此尾留白要把「悬浮底栏本体 + 悬空间隙 + 12dp 呼吸间距」一并算进去，保证即使没有播歌也能滚到底。
    val floatingNavClearance = if (
        bottomBarOnScreenForTail && !isTablet && !expanded && !isFullWidthBarHost
    ) {
        floatingNavBarBaseDp + bottomBarStyleHost.visibleBottomInset(navigationBarInset, 0f) + 12.dp
    } else {
        0.dp
    }
    val targetTailSpace = when {
        sideToolbar -> floatingNavClearance
        !show || !hasTrack || barHeightPx <= 0 -> floatingNavClearance
        isDesktopDocked -> 0.dp
        desktopPlayerMotion && playerTransition.targetState -> 0.dp
        isMobileDocked -> {
            val innerInset = if (bottomBarOnScreenForTail) 0.dp else navigationBarInset
            (with(density) { barHeightPx.toDp() } - innerInset).coerceAtLeast(0.dp) + 8.dp
        }
        else -> {
            val extraGap = when {
                !bottomBarOnScreenForTail -> 0.dp
                isTablet -> maxOf(12.dp, navigationBarInset + 12.dp)
                expanded -> 12.dp
                !isFullWidthBarHost -> floatingNavClearance
                else -> 0.dp
            }
            with(density) { barHeightPx.toDp() } + 12.dp + extraGap
        }
    }.coerceAtLeast(0.dp)

    CompositionLocalProvider(
        cp.player.app.ui.component.LocalMiniPlayerTailSpace provides targetTailSpace,
    ) {
        cp.player.app.ui.component.ProvideLiquidSceneBackdrop(
            enabled = cp.player.app.ui.component.LocalLiquidGlassEnabled.current,
        ) { sceneModifier ->
            Box(Modifier.fillMaxSize()) {
                // 页面子树**不**下发实时场景背板（显式 provide null）：
                // 它本身就在 `ProvideLiquidSceneBackdrop` 被录制的图层里，任何在页面内
                // 「采样场景层」的控件（窄屏悬浮底栏就是）都会让
                // `blurred → source → 控件自己的 graphicsLayer → blurred` 成环，
                // Skia 回放时无限递归并在原生层爆栈（EXCEPTION_STACK_OVERFLOW，见 LiquidGlass）。
                // 真正悬浮在场景之上的 Chrome（MiniPlayer / overlay）仍然拿得到。
                androidx.compose.runtime.CompositionLocalProvider(
                    cp.player.app.ui.component.LocalLiquidSceneBackdrop provides null,
                ) {
                    // 桌面贴边底栏留白动画单独隔离在子组合中，避免驱动 pageContent 逐帧重组。
                    DockedDesktopSceneContainer(
                        dockedDesktopVisible = dockedDesktopVisible,
                        barHeightPx = barHeightPx,
                        // 矮横屏把操作留在内容区外侧，设置列表和搜索栏都能完整点按。
                        modifier = if (sideToolbar && show && hasTrack) {
                            sceneModifier.padding(end = LandscapePlaybackGutter)
                        } else sceneModifier,
                        pageContent = pageContent,
                    )
                }
                // 仅「全局 MiniPlayer」与「独立播放页覆盖层」共用这一份 SharedTransitionLayout。
                SharedTransitionLayout(Modifier.fillMaxSize()) {
                    CompositionLocalProvider(
                        cp.player.app.ui.anim.LocalSharedTransitionScope provides this,
                    ) {
                        Box(Modifier.fillMaxSize()) {
                            GlobalMiniPlayerBarOverlay(
                                show = show,
                                expanded = expanded,
                                isTablet = isTablet,
                                desktopChrome = desktopChrome,
                                effectiveFloating = effectiveFloating,
                                isMobileDocked = isMobileDocked,
                                playerTransition = playerTransition,
                                desktopPlayerMotion = desktopPlayerMotion,
                                onClick = onClick,
                                onBarHeight = { barHeightPx = it },
                                sideToolbar = sideToolbar,
                                modifier = Modifier.align(
                                    when {
                                        sideToolbar -> Alignment.CenterEnd
                                        isTablet -> Alignment.BottomEnd
                                        else -> Alignment.BottomCenter
                                    },
                                ),
                            )
                            overlayContent()
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DockedDesktopSceneContainer(
    dockedDesktopVisible: Boolean,
    barHeightPx: Int,
    modifier: Modifier = Modifier,
    pageContent: @Composable () -> Unit,
) {
    val density = LocalDensity.current
    val dockedDesktopReserved by animateDpAsState(
        targetValue = if (dockedDesktopVisible) with(density) { barHeightPx.toDp() } else 0.dp,
        animationSpec = cp.player.app.ui.theme.CpMotion.spatial(),
        label = "dockedDesktopReservedHeight",
    )
    val safeDockedDesktopReserved = dockedDesktopReserved.coerceAtLeast(0.dp)
    Box(modifier.fillMaxSize()) {
        // 页面（**含左侧栏**）整体让出贴边条的高度：内容不会被条压住。
        Box(Modifier.fillMaxSize().padding(bottom = safeDockedDesktopReserved)) {
            pageContent()
        }
        if (dockedDesktopVisible && safeDockedDesktopReserved > 0.dp) {
            val sidebarInset = with(density) {
                cp.player.app.ui.util.DesktopShell.sidebarOccupiedWidthPx.toDp()
            }.coerceAtLeast(0.dp)
            if (sidebarInset > 0.dp) {
                val customInterfaceBg = LocalCustomInterfaceBackgroundActive.current
                val fillerColor = cp.player.app.ui.theme.cpChromeSurface().let {
                    if (customInterfaceBg) it.copy(alpha = 0.78f) else it
                }
                // 接缝上 18dp 的软过渡：侧栏内容在缩短后的下缘被裁掉，直接接一块实色
                // 会留下一条硬边。
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .offset(y = -safeDockedDesktopReserved)
                        .width(sidebarInset)
                        .height(18.dp)
                        .background(
                            androidx.compose.ui.graphics.Brush.verticalGradient(
                                0f to Color.Transparent,
                                0.35f to fillerColor.copy(alpha = fillerColor.alpha * 0.24f),
                                0.72f to fillerColor.copy(alpha = fillerColor.alpha * 0.68f),
                                1f to fillerColor.copy(alpha = fillerColor.alpha * 0.94f),
                            ),
                        ),
                )
            }
        }
    }
}

/**
 * 隔离迷你播放器的位移动画（侧栏退让、底栏伴随升降、悬浮/贴边过渡），
 * 使其逐帧重组仅限于本层，不波及 [GlobalMiniPlayerHost] 与页面栈。
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun SharedTransitionScope.GlobalMiniPlayerBarOverlay(
    show: Boolean,
    sideToolbar: Boolean,
    expanded: Boolean,
    isTablet: Boolean,
    desktopChrome: Boolean,
    effectiveFloating: Boolean,
    isMobileDocked: Boolean,
    playerTransition: Transition<Boolean>,
    desktopPlayerMotion: Boolean,
    onClick: () -> Unit,
    onBarHeight: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val sidebarWidthPx = cp.player.app.ui.util.DesktopShell.sidebarOccupiedWidthPx
    // 贴边融合底栏（DesktopDocked）横跨整窗、顶到左右两边：页面（含左侧栏）已在
    // DockedDesktopSceneContainer 整体让出底栏高度，侧栏收在底栏上方，其右下以 6dp
    // 内角与条顶边圆弧相接（见 DesktopSidebar 的 bottomShellCornerActive），因此贴边态
    // 不再按侧栏宽度缩进。只有悬浮胶囊（DesktopFloating）才让到侧栏右侧的内容区。
    val isDesktopDocked = desktopChrome && !isTablet && !effectiveFloating
    val rawSidebarInset = if (expanded && !isTablet && !isDesktopDocked && sidebarWidthPx > 0f) {
        with(density) { sidebarWidthPx.toDp() }
    } else 0.dp
    val sidebarInset by animateDpAsState(
        targetValue = rawSidebarInset,
        animationSpec = cp.player.app.ui.theme.CpMotion.spatial(),
        label = "miniPlayerSidebarInset",
    )
    val bottomBarVisiblePx = cp.player.app.ui.util.DesktopShell.miniPlayerBottomBarVisiblePx
    // 「底栏是否真的在屏上」：窄屏布局 + 栈顶仍是主壳层，由 `MainScreen` 发布。
    // ⚠️ 不能用「根栈顶是不是 MainScreen」这种判据：NAV3 之后根栈顶恒为 `MainScreen`，
    // 二级页盖上来时它照样为真，小播放器就会一直悬在离屏底一整个底栏高的位置。
    val bottomBarShown = cp.player.app.ui.util.DesktopShell.isBottomBarShown
    // 底栏的**收起进度**：与底栏自身下沉量同源（`MainScreen` 的 `bottomBarHide.fraction`）。
    // 小播放器的形态变换全吃这一个数 —— 底栏沉多少、卡片就收多少。
    val bottomBarCollapseRaw = cp.player.app.ui.util.DesktopShell.miniPlayerBottomBarCollapseFraction
    val navigationBarInsets = WindowInsets.navigationBars.asPaddingValues()
    val navigationBarInset = navigationBarInsets.calculateBottomPadding().coerceAtLeast(0.dp)
    val navigationBarEndInset = navigationBarInsets.calculateEndPadding(LocalLayoutDirection.current).coerceAtLeast(0.dp)
    // 底栏样式 / 紧凑状态必须在兜底高度之前读到 —— 兜底要跟新底栏本体同高，
    // 不能再用旧的 80dp（未初始化那几帧会按旧高算落点，偏一截）。
    val bottomBarStyle by AppModel.bottomBarStyleFlow.collectAsState()
    val bottomBarCompact by AppModel.bottomBarCompactFlow.collectAsState()
    val isFullWidthBar = bottomBarStyle == cp.player.app.ui.theme.BottomBarStyle.FULL_WIDTH
    val fallbackBodyDp = if (bottomBarCompact) {
        cp.player.app.ui.theme.BOTTOM_BAR_COMPACT_HEIGHT_DP.dp
    } else {
        cp.player.app.ui.theme.BOTTOM_BAR_HEIGHT_DP.dp
    }
    val barVisibleDp = if (bottomBarVisiblePx >= 0f) {
        with(density) { bottomBarVisiblePx.toDp() }
    } else {
        fallbackBodyDp
    }
    // 「底栏正躺在屏上」= 窄屏 + 栈顶仍是主壳层 + 宿主已经量到过高度（负值 = 未初始化）。
    // 只有这种场景下小播放器才该**跟手**；其余场景（二级页 / 平板 / 桌面宽屏）没有可跟随的对象。
    val bottomBarOnScreen = bottomBarShown && !isTablet && bottomBarCollapseRaw >= 0f
    val bottomBarCollapse = when {
        isTablet -> 1f
        !bottomBarShown -> 1f
        bottomBarCollapseRaw >= 0f -> bottomBarCollapseRaw.coerceIn(0f, 1f)
        else -> 0f
    }
    // 「底栏在屏上」的动画量（push/pop 时 1↔0）：底栏退出时槽位跟着收（见 `DestinationBar`），
    // 小播放器的间隙必须也乘这个量，否则返回主屏时会「先跳到全高、再等底栏浮上来」。
    val navBarPresence by animateFloatAsState(
        targetValue = if (bottomBarShown) 1f else 0f,
        animationSpec = cp.player.app.ui.theme.CpMotion.spatial(),
        label = "miniPlayerNavBarPresence",
    )
    val isBottomBarShowing = bottomBarShown && !isTablet &&
        (if (bottomBarVisiblePx >= 0f) barVisibleDp > 36.dp else true)
    // 采用和 DestinationBar 相同的底部安全区，避免全宽底栏半收起时迷你播放器压到导航。
    val floatingBarExtraGap = bottomBarStyle.visibleBottomInset(navigationBarInset, bottomBarCollapse)
    val floatingTargetBottomGap = when {
        isTablet -> maxOf(12.dp, navigationBarInset + 12.dp)
        expanded -> 12.dp
        // 底栏真的在屏上时才按它的可见高抬升；二级页没有底栏，落点直接贴到窗口底。
        bottomBarShown -> maxOf(
            (barVisibleDp + floatingBarExtraGap) * navBarPresence.coerceIn(0f, 1f) + 12.dp,
            navigationBarInset + 8.dp,
        )
        else -> navigationBarInset + 8.dp
    }
    val animatedFloatingBottomGap by animateDpAsState(
        targetValue = floatingTargetBottomGap,
        animationSpec = cp.player.app.ui.theme.CpMotion.spatial(),
        label = "miniPlayerBottomGap",
    )
    // ⚠️ 底栏在屏上时**直接用原始值**，不再过 `animateDpAsState`。
    // 底栏本身是逐帧跟手下沉的（`BottomBarHideState` 每帧回写），这里再套一层 spring，
    // 两者就有了相位差 —— 端上表现为「导航栏已经沉下去了，小播放器还在半路」。
    // 没有底栏可跟随时（子页面 / 平板 / 宽屏）才交给动画，避免那几处切换变成瞬移。
    val floatingBottomGap = if (bottomBarOnScreen) floatingTargetBottomGap else animatedFloatingBottomGap
    val floatingProgress by animateFloatAsState(
        targetValue = if (effectiveFloating) 1f else 0f,
        animationSpec = cp.player.app.ui.theme.CpMotion.spatial(),
        label = "miniPlayerFloatingProgress",
    )
    val clampedFloatingProgress = floatingProgress.coerceIn(0f, 1f)
    // 贴边融合形态（MobileDocked，仅 FULL_WIDTH 底栏）：卡片底边与导航本体底边重合。
    // 本体下缘距屏底 = inset（全宽样式视觉间隙为 0），故不再叠 `floatingBarExtraGap`；
    // `computeMobileDockedBottomGeometry` 的减法按「本体可见高 + inset」口径成立。
    val dockedBarDpWithInset = if (isFullWidthBar) {
        (barVisibleDp + navigationBarInset).coerceAtLeast(0.dp)
    } else {
        barVisibleDp
    }
    val (mobileDockedGap, mobileDockedInnerInset) = cp.player.app.ui.component.computeMobileDockedBottomGeometry(
        barVisibleDp = dockedBarDpWithInset,
        navBarPresence = navBarPresence,
        navigationBarInset = navigationBarInset,
    )
    val rawDockedBottomGap = if (isMobileDocked) mobileDockedGap else 0.dp
    val rawDockedInnerInset = if (isMobileDocked) mobileDockedInnerInset else 0.dp
    val safeBottomGap = lerp(
        rawDockedBottomGap,
        floatingBottomGap.coerceAtLeast(0.dp),
        clampedFloatingProgress,
    ).coerceAtLeast(0.dp)
    val safeDockedInnerBottomInset = lerp(
        rawDockedInnerInset,
        0.dp,
        clampedFloatingProgress,
    ).coerceAtLeast(0.dp)
    val hasBottomNavBarBelow = !isTablet && !desktopChrome && mobileDockedGap > 2.dp

    GlobalMiniPlayerBar(
        show = show,
        sideToolbar = sideToolbar,
        isDockedToBottomBar = isBottomBarShowing,
        isFloating = effectiveFloating,
        dockedBottomInset = safeDockedInnerBottomInset,
        dockedBottomGap = safeBottomGap,
        hasBottomNavBarBelow = hasBottomNavBarBelow,
        bottomBarCollapse = bottomBarCollapse,
        bottomBarStyle = bottomBarStyle,
        playerTransition = playerTransition,
        desktopPlayerMotion = desktopPlayerMotion,
        onClick = onClick,
        onBarHeight = onBarHeight,
        modifier = if (sideToolbar) {
            modifier
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical + WindowInsetsSides.End))
                .padding(horizontal = LandscapePlaybackMargin, vertical = 4.dp)
        } else modifier.padding(
            // 导航轨已由 M3 自身动画驱动，跟随实测宽度，避免二次缓动遮住侧栏。
            start = if (isTablet) {
                with(density) { cp.player.app.ui.util.DesktopShell.tabletRailWidthPx.toDp() }
            } else sidebarInset.coerceAtLeast(0.dp),
            end = if (isTablet) navigationBarEndInset else 0.dp,
            bottom = safeBottomGap,
        ),
    )
}

/**
 * 小播放器浮层本体 —— **完整播放状态的唯一订阅点**（见 [GlobalMiniPlayerHost]）。
 *
 * 播放中它随位置轮询每 200ms 重组一次，但重组范围只有这一小块：
 * 页面（[GlobalMiniPlayerHost] 的 `pageContent`）与宿主 Box 都不在它的作用域内。
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun SharedTransitionScope.GlobalMiniPlayerBar(
    show: Boolean,
    sideToolbar: Boolean,
    isDockedToBottomBar: Boolean,
    isFloating: Boolean,
    dockedBottomInset: Dp,
    dockedBottomGap: Dp,
    hasBottomNavBarBelow: Boolean,
    bottomBarCollapse: Float,
    bottomBarStyle: cp.player.app.ui.theme.BottomBarStyle = cp.player.app.ui.theme.BottomBarStyle.DEFAULT,
    playerTransition: Transition<Boolean>,
    desktopPlayerMotion: Boolean,
    onClick: () -> Unit,
    onBarHeight: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val playbackState by AppModel.playback.state.collectAsState()
    val customInterfaceBg = LocalCustomInterfaceBackgroundActive.current
    val shellChromeColor = cp.player.app.ui.theme.cpChromeSurface().let {
        if (customInterfaceBg) it.copy(alpha = 0.78f) else it
    }
    val mobileDockedSurfaceColor = if (cp.player.app.ui.theme.LocalIsDarkTheme.current) {
        MaterialTheme.colorScheme.surfaceContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow
    }.let {
        if (customInterfaceBg) it.copy(alpha = 0.80f) else it
    }
    val shellOutlineVariant = MaterialTheme.colorScheme.outlineVariant
    val fade = if (desktopPlayerMotion) {
        tween(CpMotion.PlayerExpandMs, easing = FastOutSlowInEasing)
    } else CpMotion.effects<Float>()
    playerTransition.AnimatedVisibility(
        visible = { expanded -> !expanded && show && playbackState.currentTrack != null },
        enter = fadeIn(fade),
        exit = fadeOut(fade),
        modifier = modifier,
    ) {
        val animScope = this
        with(this@GlobalMiniPlayerBar) {
            cp.player.app.ui.theme.MiniPlayerCoverThemeHost {
                MiniPlayer(
                    state = playbackState,
                    animatedVisibilityScope = animScope,
                    isDockedToBottomBar = isDockedToBottomBar,
                    isFloating = isFloating,
                    dockedBottomInset = dockedBottomInset,
                    dockedBottomGap = dockedBottomGap,
                    hasBottomNavBarBelow = hasBottomNavBarBelow,
                    bottomBarCollapse = bottomBarCollapse,
                    bottomBarStyle = bottomBarStyle,
                    shellChromeColor = shellChromeColor,
                    mobileDockedSurfaceColor = mobileDockedSurfaceColor,
                    shellOutlineVariant = shellOutlineVariant,
                    onClick = onClick,
                    onTogglePlay = AppModel.playback::togglePlayPause,
                    onSkipPrev = AppModel.playback::skipPrevious,
                    onSkipNext = AppModel.playback::skipNext,
                    sideToolbar = sideToolbar,
                    modifier = if (sideToolbar) Modifier else Modifier.onSizeChanged { onBarHeight(it.height) },
                )
            }
        }
    }
}

/**
 * 系统媒体控制（SMTC / MPRIS）的接线层。
 *
 * **刻意不把这段留在 [App] 里。** 播放中 `AppModel.playback.state` 每 200 ms
 * （位置轮询）就会换一个新对象，若 [App] 直接 `collectAsState()` 它，[App] 自身
 * 会每秒重组 5 次；由于该状态是不稳定类型，其 lambda 无法被 Compose 跳过，会连带
 * Navigator / SlideTransition / SharedTransitionLayout 一起重算，与出帧抢 CPU。
 * 隔离到这一层后，跟随播放状态重组的只剩这个极小的 composable。
 */
@Composable
private fun PlaybackMediaControlsBridge() {
    val playbackState by AppModel.playback.state.collectAsState()
    PlatformMediaControlsEffect(
        controller = AppModel.playback,
        state = playbackState,
    )
}

/**
 * 主题宿主。
 *
 * **刻意把主题状态的订阅收在这一层**，理由与 [PlaybackMediaControlsBridge] 完全相同：
 * `coverSeedFlow` 每换一首歌就变，若 [App] 自己 `collectAsState` 它，[App] 会跟着重组，
 * 而 [App] 的函数体会连带 Navigator / SlideTransition / SharedTransitionLayout 一起重算。
 * 隔到这一层后，跟随换色重组的只剩这个极小的 composable；
 * 真正需要换色的那些 composable 由 `CompositionLocal` 的读取失效单独驱动，不受影响。
 */
@Composable
internal fun AppTheme(content: @Composable () -> Unit) {
    val themeMode by AppModel.themeModeFlow.collectAsState()
    val colorSource by AppModel.colorSourceFlow.collectAsState()
    val fixedColorPresetId by AppModel.fixedColorPresetIdFlow.collectAsState()
    val fixedSeedColor = remember(fixedColorPresetId) {
        cp.player.app.ui.theme.resolveFixedSeedColor(fixedColorPresetId)
    }
    val pureBlack by AppModel.pureBlackFlow.collectAsState()
    val smoothCorners by AppModel.smoothCornersFlow.collectAsState()
    val desktopContextMenuLarge by AppModel.desktopContextMenuLargeFlow.collectAsState()
    val paletteStyle by AppModel.paletteStyleFlow.collectAsState()
    val coverSeed by AppModel.coverSeedFlow.collectAsState()
    val wallpaperSeed by AppModel.wallpaperSeedFlow.collectAsState()
    val customBgInterfaceSeed by AppModel.customBackgroundInterfaceSeedFlow.collectAsState()
    val fontRoundness by AppModel.fontRoundnessFlow.collectAsState()
    val fontFaceEnabled by AppModel.fontFaceEnabledFlow.collectAsState()
    // 语言必须在这里订阅一次：`ProvideCpStrings` 要覆盖整棵树（含 Navigator 与
    // 桌面的自绘标题栏），而 AppTheme 是全树唯一的主题宿主 —— 挂在这里才能保证
    // 「切换语言后立即生效」不需要重启，也不会漏掉任何分支。
    val appLanguage by AppModel.appLanguageFlow.collectAsState()
    cp.player.app.ui.theme.CpTheme(
        themeMode = themeMode,
        colorSource = colorSource,
        fixedSeedColor = fixedSeedColor,
        paletteStyle = paletteStyle,
        pureBlack = pureBlack,
        coverSeed = coverSeed,
        wallpaperSeed = wallpaperSeed,
        customBackgroundSeed = customBgInterfaceSeed,
        fontRoundness = fontRoundness,
        fontFaceEnabled = fontFaceEnabled,
        smoothCorners = smoothCorners,
        // 触觉执行器必须在内容**之前**提供：它依赖 LocalView，而 LocalView 要在
        // setContent 的组合树里才拿得到宿主 View。放在主题内层可以保证
        // Navigator / 各 Screen 都在作用域内。
        content = {
            androidx.compose.runtime.CompositionLocalProvider(
                cp.player.app.ui.feedback.LocalCpHaptics provides
                    cp.player.app.ui.feedback.rememberPlatformHaptics(),
                cp.player.app.ui.component.LocalDesktopContextMenuLarge provides desktopContextMenuLarge,
            ) {
                cp.player.app.i18n.ProvideCpStrings(appLanguage) {
                    content()
                }
            }
        },
    )
}
