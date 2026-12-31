package cp.player.app.ui.screen

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import cp.player.app.AppModel
import cp.player.app.i18n.cpStrings
import cp.player.app.platform.desktopPlatform
import cp.player.app.platform.isAndroidPlatform
import cp.player.app.platform.openUrl
import cp.player.app.ui.component.CpRouteScaffold
import cp.player.app.ui.component.SettingsBadge
import cp.player.app.ui.component.SettingsClickItem
import cp.player.app.ui.component.SettingsDropdownItem
import cp.player.app.ui.component.SettingsHeroCard
import cp.player.app.ui.component.SettingsNote
import cp.player.app.ui.component.SettingsNoteEmphasis
import cp.player.app.ui.component.SettingsPage
import cp.player.app.ui.component.SettingsSection
import cp.player.app.ui.component.SettingsSegmentedItem
import cp.player.app.ui.component.SettingsSwitchItem
import cp.player.app.ui.component.VipActivationDialog
import cp.player.app.ui.theme.cpNestedSurface
import cp.player.core.license.VipLicenseManager
import cp.player.core.playback.FlickEngineSettings
import cp.player.core.playback.PlaybackSessionSettings
import cp.player.app.ui.navigation.RoutePage
import cp.player.app.presentation.navigation.AppRoute
import cp.player.app.ui.navigation.LocalAppNavigator

/**
 * 「音频输出与发烧特性」设置页。
 *
 * ## 这一页要回答的唯一问题：我现在的音频链路到底走的是谁
 *
 * 四个平台/后端的**真实**能力并不一样，旧版文案把它们混成了一套说法（页面上写着
 * 「系统标准引擎 / FlickEngine 二选一」，而桌面端根本没有第二个引擎），用户按字面
 * 理解必然误解。现在按平台分开陈述，且**只写代码里真的存在的能力**：
 *
 * | | Windows 桌面 | 其它桌面 (Linux/macOS) | Web / wasm | Android |
 * | --- | --- | --- | --- | --- |
 * | 内核 | FlickEngine（**唯一**） | FlickEngine（唯一） | 浏览器 HTMLMediaElement | Media3 ExoPlayer / FlickEngine |
 * | 独占直通 | WASAPI Exclusive（VIP，**默认关**） | 不存在 | 不存在 | Oboe / USB DAC（FlickEngine 自带） |
 * | Bit-Perfect | 仅独占模式 | 否（经系统混音） | 否 | FlickEngine 直通时不重采样 |
 * | DSD 软解 | 引擎内置（两模式均可用） | 引擎内置 | 不支持 | 引擎内置（FlickEngine） |
 * | DSP | 引擎内 5 段 PEQ + 声道平衡/宽度 | 同左 | 不支持 | 引擎内 PEQ（FlickEngine）/ 系统音效链（Media3） |
 *
 * ⚠️ 两个「不要」：
 * 1. 不要把「独占」写成 FlickEngine 的默认属性。独占会**让其它应用全部静音**，
 *    是必须由用户自己打开的选择（`PlaybackSessionSettings.KEY_WASAPI_EXCLUSIVE`，默认 false）；
 * 2. 不要在 Android 上提 WASAPI，也不要在桌面上提「系统引擎」。
 *
 * ## 为什么把「取状态」与「画界面」拆开
 * 平台差异是这一页的**全部难点**，而平台在真机上不可切换 —— 只有把渲染输入收敛成
 * [AudioEngineUiState]，才能在离屏测试里把 Windows / 其它桌面 / Android 三种形态
 * 各出一张图核对（见 `AudioEngineSettingsVisualTest`）。改动版式请顺手重跑那个测试。
 */
class AudioEngineSettingsScreen : RoutePage {

    @Composable
    override fun Content() {
        val navigator = LocalAppNavigator.current
        val isAndroid = isAndroidPlatform()
        val isWindowsDesktop = !isAndroid && desktopPlatform() == "windows"
        val isWeb = !isAndroid && desktopPlatform() == "wasm"

        val vipInfo by VipLicenseManager.licenseState.collectAsState()
        val engineKey by AppModel.audioEngineFlow.collectAsState()
        // ⚠️ 桌面端不再用 KEY_AUDIO_ENGINE 决定内核（只有 FlickEngine），独占才是那个选择。
        val exclusivePref by AppModel.wasapiExclusiveFlow.collectAsState()
        val androidUsbExclusive by AppModel.androidUsbExclusiveFlow.collectAsState()
        val androidUsbAutoResume by AppModel.androidUsbAutoResumeFlow.collectAsState()
        val flickDsdMode by AppModel.flickDsdModeFlow.collectAsState()
        val ffmpegEnabled by AppModel.ffmpegEnabledFlow.collectAsState()
        val ffmpegMode by AppModel.ffmpegModeFlow.collectAsState()
        val resamplerTargetRate by AppModel.resamplerTargetRateFlow.collectAsState()
        val resamplerAlgorithm by AppModel.resamplerAlgorithmFlow.collectAsState()
        val usbVolumeMode by AppModel.usbVolumeModeFlow.collectAsState()
        val usbBitDepth by AppModel.usbBitDepthFlow.collectAsState()
        val usbVerifyClock by AppModel.usbVerifyClockFlow.collectAsState()
        val usbHardwareMute by AppModel.usbHardwareMuteFlow.collectAsState()

        var showVipDialog by remember { mutableStateOf(false) }
        // 卡密框可能从「换内核 / 开独占 / 只想看看状态」三处打开，激活成功后要接着做的是
        // **用户刚才被打断的那件事**。
        var afterVipAction by remember { mutableStateOf<(() -> Unit)?>(null) }

        if (showVipDialog) {
            VipActivationDialog(
                onDismiss = { showVipDialog = false },
                onSuccess = {
                    afterVipAction?.invoke()
                    afterVipAction = null
                },
            )
        }

        AudioEngineSettingsContent(
            state = AudioEngineUiState(
                isAndroid = isAndroid,
                isWindowsDesktop = isWindowsDesktop,
                isWeb = isWeb,
                vipActivated = vipInfo.isActivated,
                vipPlanName = vipInfo.planName,
                vipLicenseKey = vipInfo.licenseKey,
                engineKey = engineKey,
                exclusivePref = exclusivePref,
                androidUsbExclusive = androidUsbExclusive,
                androidUsbAutoResume = androidUsbAutoResume,
                flickDsdMode = flickDsdMode,
                ffmpegEnabled = ffmpegEnabled,
                ffmpegMode = ffmpegMode,
                resamplerTargetRate = resamplerTargetRate,
                resamplerAlgorithm = resamplerAlgorithm,
                usbVolumeMode = usbVolumeMode,
                usbBitDepth = usbBitDepth,
                usbVerifyClock = usbVerifyClock,
                usbHardwareMute = usbHardwareMute,
            ),
            onSelectEngine = { index ->
                if (index == 1) {
                    if (!vipInfo.isActivated) {
                        afterVipAction = {
                            AppModel.setAudioEngine(PlaybackSessionSettings.ENGINE_FLICK_HIRES)
                        }
                        showVipDialog = true
                    } else {
                        AppModel.setAudioEngine(PlaybackSessionSettings.ENGINE_FLICK_HIRES)
                    }
                } else {
                    AppModel.setAudioEngine(PlaybackSessionSettings.ENGINE_STANDARD)
                }
            },
            onSelectExclusive = { index ->
                if (index == 1) {
                    if (!vipInfo.isActivated) {
                        afterVipAction = { AppModel.setWasapiExclusive(true) }
                        showVipDialog = true
                    } else {
                        AppModel.setWasapiExclusive(true)
                    }
                } else {
                    AppModel.setWasapiExclusive(false)
                }
            },
            onToggleAndroidUsbExclusive = { enabled ->
                if (enabled && !vipInfo.isActivated) {
                    afterVipAction = { AppModel.setAndroidUsbExclusive(true) }
                    showVipDialog = true
                } else {
                    AppModel.setAndroidUsbExclusive(enabled)
                }
            },
            onToggleAndroidUsbAutoResume = AppModel::setAndroidUsbAutoResume,
            onOpenVipDialog = {
                afterVipAction = null
                showVipDialog = true
            },
            onOpenAudioEffect = { navigator.push(AppRoute.AudioEffectSettings) },
            onOpenDeviceCapabilities = { navigator.push(AppRoute.DeviceCapabilities) },
            onOpenFlickHome = { openUrl("https://github.com/moss-apps/Flick") },
            onSelectDsdMode = AppModel::setFlickDsdMode,
            onToggleFfmpegEnabled = AppModel::setFfmpegEnabled,
            onSelectFfmpegMode = AppModel::setFfmpegMode,
            onSelectResamplerTargetRate = AppModel::setResamplerTargetRate,
            onSelectResamplerAlgorithm = AppModel::setResamplerAlgorithm,
            onSelectUsbVolumeMode = AppModel::setUsbVolumeMode,
            onSelectUsbBitDepth = AppModel::setUsbBitDepth,
            onToggleUsbVerifyClock = AppModel::setUsbVerifyClock,
            onToggleUsbHardwareMute = AppModel::setUsbHardwareMute,
            extraSections = { AudioOutputAdvancedSections(isAndroid = isAndroid) },
            onBack = { navigator.pop() },
        )
    }
}

/**
 * 页面渲染所需的**全部**输入：平台 + 授权 + 硬件开关。
 *
 * 不可变快照，不含 `AppModel` / CompositionLocal 依赖 —— 这样离屏测试能直接构造
 * 「Windows 且已激活独占」「Android 未激活」这类真机上很难复现的组合。
 */
internal data class AudioEngineUiState(
    val isAndroid: Boolean,
    val isWindowsDesktop: Boolean,
    /** Web / wasm：没有 FlickEngine，播放由浏览器媒体元素接管。 */
    val isWeb: Boolean = false,
    val vipActivated: Boolean,
    val vipPlanName: String = "",
    val vipLicenseKey: String? = null,
    val engineKey: String = PlaybackSessionSettings.ENGINE_STANDARD,
    val exclusivePref: Boolean = false,
    val androidUsbExclusive: Boolean = PlaybackSessionSettings.DEFAULT_ANDROID_USB_EXCLUSIVE,
    val androidUsbAutoResume: Boolean = PlaybackSessionSettings.DEFAULT_ANDROID_USB_AUTO_RESUME,
    val flickDsdMode: Int = FlickEngineSettings.DEFAULT_DSD_MODE,
    val ffmpegEnabled: Boolean = FlickEngineSettings.DEFAULT_FFMPEG_ENABLED,
    val ffmpegMode: Int = FlickEngineSettings.DEFAULT_FFMPEG_MODE,
    val resamplerTargetRate: Int = FlickEngineSettings.DEFAULT_RESAMPLER_TARGET_RATE,
    val resamplerAlgorithm: Int = FlickEngineSettings.DEFAULT_RESAMPLER_ALGORITHM,
    val usbVolumeMode: Int = FlickEngineSettings.DEFAULT_USB_VOLUME_MODE,
    val usbBitDepth: Int = FlickEngineSettings.DEFAULT_USB_BIT_DEPTH,
    val usbVerifyClock: Boolean = FlickEngineSettings.DEFAULT_USB_VERIFY_CLOCK,
    val usbHardwareMute: Boolean = FlickEngineSettings.DEFAULT_USB_HARDWARE_MUTE,
) {
    /** 发烧内核是否**真的**在跑（Android 才存在「换内核」这件事）。 */
    val flickEngineActive: Boolean
        get() = if (isAndroid) {
            vipActivated && engineKey == PlaybackSessionSettings.ENGINE_FLICK_HIRES
        } else {
            // 桌面只有这一个内核；原生库缺失时是无输出，不在这里假装「未启用」。
            true
        }

    /** 桌面 WASAPI 独占是否**真的**生效：平台支持 + VIP 有效 + 用户显式打开，三者缺一不可。 */
    val exclusiveActive: Boolean
        get() = isWindowsDesktop && vipActivated && exclusivePref

    /** Android UAC 2.0 USB 独占是否开启且已满足前置（FlickEngine 激活 + 开关开启）。 */
    val androidUsbExclusiveActive: Boolean
        get() = isAndroid && flickEngineActive && androidUsbExclusive
}

/**
 * 页面本体（无状态）。调用方负责取状态与执行副作用。
 *
 * 拆出来是为了离屏出图，理由见 [AudioEngineSettingsScreen] 的 KDoc。
 */
@Composable
internal fun AudioEngineSettingsContent(
    state: AudioEngineUiState,
    onSelectEngine: (Int) -> Unit,
    onSelectExclusive: (Int) -> Unit,
    onToggleAndroidUsbExclusive: (Boolean) -> Unit = {},
    onToggleAndroidUsbAutoResume: (Boolean) -> Unit = {},
    onOpenVipDialog: () -> Unit,
    onOpenAudioEffect: () -> Unit,
    onOpenDeviceCapabilities: () -> Unit = {},
    onOpenFlickHome: () -> Unit,
    onSelectDsdMode: (Int) -> Unit = {},
    onToggleFfmpegEnabled: (Boolean) -> Unit = {},
    onSelectFfmpegMode: (Int) -> Unit = {},
    onSelectResamplerTargetRate: (Int) -> Unit = {},
    onSelectResamplerAlgorithm: (Int) -> Unit = {},
    onSelectUsbVolumeMode: (Int) -> Unit = {},
    onSelectUsbBitDepth: (Int) -> Unit = {},
    onToggleUsbVerifyClock: (Boolean) -> Unit = {},
    onToggleUsbHardwareMute: (Boolean) -> Unit = {},
    extraSections: @Composable () -> Unit = {},
    onBack: () -> Unit,
) {
    val isAndroid = state.isAndroid
    val s = cpStrings()
    val engine = s.engine

    val body: @Composable (Modifier) -> Unit = { pageModifier ->
        SettingsPage(pageModifier) {
            SettingsHeroCard(
                title = when {
                    state.isWeb -> "Web Audio"
                    !isAndroid || state.flickEngineActive -> "FlickEngine"
                    else -> "Media3 ExoPlayer"
                },
                subtitle = when {
                    state.isWeb -> engine.heroSharedSystem
                    !isAndroid && state.exclusiveActive -> engine.heroExclusive
                    // ⚠️ 「WASAPI」只属于 Windows。其它桌面（Linux/macOS）上写它，
                    // 用户会照着去系统里找一个并不存在的设置（离屏出图时抓到的第一处）。
                    !isAndroid && state.isWindowsDesktop -> engine.heroSharedWasapi
                    !isAndroid -> engine.heroSharedSystem
                    state.flickEngineActive -> engine.heroAndroidFlick
                    else -> engine.heroAndroidStandard
                },
                icon = Icons.Filled.GraphicEq,
                badgeText = when {
                    state.isWeb -> engine.badgeDefault
                    !isAndroid && state.exclusiveActive -> engine.badgeExclusive
                    !isAndroid -> engine.badgeSharedDefault
                    state.flickEngineActive -> engine.badgeVip
                    else -> engine.badgeDefault
                },
                badgeContainerColor = if ((!isAndroid && state.exclusiveActive) || (isAndroid && state.flickEngineActive)) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.secondaryContainer
                },
                badgeContentColor = if ((!isAndroid && state.exclusiveActive) || (isAndroid && state.flickEngineActive)) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSecondaryContainer
                },
            )

            // ---------------- 内核 / 输出模式 ----------------
            if (isAndroid) {
                SettingsSection(engine.sectionKernel) {
                    SettingsSegmentedItem(
                        title = engine.kernelCurrent,
                        subtitle = when {
                            state.engineKey == PlaybackSessionSettings.ENGINE_FLICK_HIRES && !state.vipActivated ->
                                engine.kernelNeedsVip
                            state.engineKey == PlaybackSessionSettings.ENGINE_FLICK_HIRES ->
                                engine.kernelEnabled
                            else -> engine.kernelSystemNote
                        },
                        options = listOf(engine.kernelSystemOption, engine.kernelFlickOption),
                        selectedIndex = if (state.engineKey == PlaybackSessionSettings.ENGINE_FLICK_HIRES) 1 else 0,
                        onSelect = onSelectEngine,
                        index = 0,
                        total = 1,
                    )
                }
                SettingsNote(engine.kernelSwitchNote)
            } else {
                SettingsSection(engine.sectionOutputMode) {
                    if (state.isWindowsDesktop) {
                        SettingsSegmentedItem(
                            title = engine.wasapiMode,
                            subtitle = if (state.exclusiveActive) {
                                engine.wasapiExclusiveNote
                            } else {
                                engine.wasapiSharedNote
                            },
                            options = listOf(engine.wasapiSharedOption, engine.wasapiExclusiveOption),
                            selectedIndex = if (state.exclusiveActive) 1 else 0,
                            onSelect = onSelectExclusive,
                            index = 0,
                            total = 1,
                        )
                    } else {
                        SettingsClickItem(
                            title = engine.sharedOutput,
                            subtitle = engine.sharedOutputNote,
                            index = 0,
                            total = 1,
                            trailingContent = { StatusBadge(engine.ready, active = true) },
                        )
                    }
                }
                if (state.isWindowsDesktop) {
                    SettingsNote(engine.exclusiveWarning, emphasis = SettingsNoteEmphasis.WARNING)
                }
            }

            // ---------------- 能力矩阵 ----------------
            if (isAndroid) {
                SettingsSection(engine.sectionCapabilities) {
                    FeatureRow(
                        title = engine.oboeTitle,
                        subtitle = engine.oboeNote,
                        badge = when {
                            !state.flickEngineActive -> engine.badgeNeedsFlick
                            state.androidUsbExclusive -> engine.badgeAvailable
                            else -> engine.badgeActive
                        },
                        active = state.flickEngineActive && !state.androidUsbExclusive,
                        index = 0,
                        total = 3,
                    )
                    FeatureRow(
                        title = engine.usbDacTitle,
                        subtitle = engine.usbDacNote,
                        badge = when {
                            state.androidUsbExclusiveActive -> engine.badgeActive
                            state.flickEngineActive -> engine.badgeOff
                            else -> engine.badgeNeedsFlick
                        },
                        active = state.androidUsbExclusiveActive,
                        index = 1,
                        total = 3,
                    )
                    FeatureRow(
                        title = engine.dsdTitle,
                        subtitle = engine.dsdNoteAndroid,
                        badge = if (state.flickEngineActive) engine.badgeAvailable else engine.badgeNeedsFlick,
                        active = state.flickEngineActive,
                        index = 2,
                        total = 4,
                    )
                    FeatureRow(
                        title = engine.ffmpegCapTitle,
                        subtitle = engine.ffmpegCapNoteAndroid,
                        badge = if (state.ffmpegEnabled) engine.badgeActive else engine.badgeOff,
                        active = state.ffmpegEnabled,
                        index = 3,
                        total = 4,
                    )
                }
            } else {
                SettingsSection(engine.sectionCapabilities) {
                    FeatureRow(
                        title = engine.wasapiExclusiveTitle,
                        subtitle = if (state.isWindowsDesktop) {
                            engine.wasapiExclusiveNoteWindows
                        } else {
                            engine.wasapiExclusiveNoteOther
                        },
                        badge = when {
                            !state.isWindowsDesktop -> engine.badgeUnsupported
                            state.exclusiveActive -> engine.badgeActive
                            !state.vipActivated -> engine.badgeNeedsVip
                            else -> engine.badgeOff
                        },
                        active = state.exclusiveActive,
                        index = 0,
                        total = 5,
                    )
                    FeatureRow(
                        title = engine.bitPerfectTitle,
                        subtitle = when {
                            state.exclusiveActive -> engine.bitPerfectNoteActive
                            !state.isWindowsDesktop -> engine.bitPerfectNoteOther
                            else -> engine.bitPerfectNoteInactive
                        },
                        // 徽标只写**当前缺的那一环**：非 Windows 上「需独占」会让人去找一个
                        // 根本不存在的开关；VIP 未激活时先说 VIP，别让用户先去开独占再被拦一次。
                        badge = when {
                            !state.isWindowsDesktop -> engine.badgeUnsupported
                            state.exclusiveActive -> engine.badgeActive
                            !state.vipActivated -> engine.badgeNeedsVip
                            else -> engine.badgeNeedsExclusive
                        },
                        active = state.exclusiveActive,
                        index = 1,
                        total = 5,
                    )
                    FeatureRow(
                        title = engine.dsdTitle,
                        subtitle = engine.dsdNoteDesktop,
                        badge = if (state.isWeb) engine.badgeUnsupported else engine.badgeAvailable,
                        active = !state.isWeb,
                        index = 2,
                        total = 5,
                    )
                    FeatureRow(
                        title = engine.dspTitle,
                        subtitle = engine.dspNote,
                        badge = if (state.isWeb) engine.badgeUnsupported else engine.badgeAvailable,
                        active = !state.isWeb,
                        index = 3,
                        total = 5,
                    )
                    FeatureRow(
                        title = engine.ffmpegCapTitle,
                        subtitle = engine.ffmpegCapNoteDesktop,
                        badge = when {
                            state.isWeb -> engine.badgeUnsupported
                            state.ffmpegEnabled -> engine.badgeActive
                            else -> engine.badgeOff
                        },
                        active = !state.isWeb && state.ffmpegEnabled,
                        index = 4,
                        total = 5,
                    )
                }
            }

            // ---------------- 硬件输出与解码选项 ----------------
            //
            // 只保留真正控制硬件路由 / 解码格式的选项（不再展示与音效页、播放控制页重复的开关）：
            // - Android：USB 独占开关（仅开启 FlickEngine 时显示，默认关闭走 AAudio，不播时立刻释放）、USB 断连 3 秒恢复、DSD 模式；
            // - 桌面：DSD 输出模式（PCM 抽取 / DoP / Native / 自动）。
            // Web 端没有 DSD / 引擎硬件选项：整段隐藏，避免出现「能选但不生效」的开关。
            if (!state.isWeb) {
                SettingsSection(engine.sectionToggles) {
                    if (isAndroid) {
                        val showAndroidUsbExclusive = state.flickEngineActive
                        val total = if (showAndroidUsbExclusive) 3 else 2
                        var rowIndex = 0
                        if (showAndroidUsbExclusive) {
                            SettingsSwitchItem(
                                title = engine.androidUsbExclusiveTitle,
                                subtitle = engine.androidUsbExclusiveNote,
                                checked = state.androidUsbExclusive,
                                onCheckedChange = onToggleAndroidUsbExclusive,
                                index = rowIndex++,
                                total = total,
                            )
                        }
                        SettingsSwitchItem(
                            title = engine.androidUsbAutoResumeTitle,
                            subtitle = engine.androidUsbAutoResumeNote,
                            checked = state.androidUsbAutoResume,
                            onCheckedChange = onToggleAndroidUsbAutoResume,
                            index = rowIndex++,
                            total = total,
                        )
                        SettingsDropdownItem(
                            title = engine.dsdModeTitle,
                            options = listOf(
                                engine.dsdModePcm,
                                engine.dsdModeDop,
                                engine.dsdModeNative,
                                engine.dsdModeAuto,
                            ),
                            selectedIndex = state.flickDsdMode.coerceIn(0, 3),
                            onSelect = onSelectDsdMode,
                            index = rowIndex++,
                            total = total,
                        )
                    } else {
                        SettingsDropdownItem(
                            title = engine.dsdModeTitle,
                            // ⚠️ 不传 subtitle：SettingsDropdownItem 的副标题位就是「当前值」的
                            // 展示位（subtitle ?: options[selectedIndex]），传了说明文案反而
                            // 让用户看不到自己选的是哪一档。DSD 的适用范围写在下方小节注释里。
                            options = listOf(
                                engine.dsdModePcm,
                                engine.dsdModeDop,
                                engine.dsdModeNative,
                                engine.dsdModeAuto,
                            ),
                            selectedIndex = state.flickDsdMode.coerceIn(0, 3),
                            onSelect = onSelectDsdMode,
                            index = 0,
                            total = 1,
                        )
                    }
                }
                SettingsNote(engine.togglesNote)

                SettingsSection(engine.sectionFfmpeg) {
                    val ffmpegTotal = if (state.ffmpegEnabled) 2 else 1
                    SettingsSwitchItem(
                        title = engine.ffmpegEnableTitle,
                        subtitle = if (isAndroid) engine.ffmpegEnableNoteAndroid else engine.ffmpegEnableNoteDesktop,
                        checked = state.ffmpegEnabled,
                        onCheckedChange = onToggleFfmpegEnabled,
                        index = 0,
                        total = ffmpegTotal,
                    )
                    if (state.ffmpegEnabled) {
                        SettingsDropdownItem(
                            title = engine.ffmpegModeTitle,
                            options = listOf(
                                engine.ffmpegModeFallback,
                                engine.ffmpegModePrefer,
                            ),
                            selectedIndex = state.ffmpegMode.coerceIn(0, 1),
                            onSelect = onSelectFfmpegMode,
                            index = 1,
                            total = ffmpegTotal,
                        )
                    }
                }
                SettingsNote(if (isAndroid) engine.ffmpegNoteAndroid else engine.ffmpegNoteDesktop)

                SettingsSection(engine.sectionResampler) {
                    val rateOptions = FlickEngineSettings.SUPPORTED_RESAMPLER_RATES.map { hz ->
                        if (hz == 0) engine.resamplerRateFollowSource else "${hz / 1000.0} kHz".replace(".0 kHz", " kHz")
                    }
                    val selectedRateIdx = FlickEngineSettings.SUPPORTED_RESAMPLER_RATES
                        .indexOf(state.resamplerTargetRate)
                        .takeIf { it >= 0 } ?: 0
                    SettingsDropdownItem(
                        title = engine.resamplerTargetRateTitle,
                        options = rateOptions,
                        selectedIndex = selectedRateIdx,
                        onSelect = { idx ->
                            val hz = FlickEngineSettings.SUPPORTED_RESAMPLER_RATES.getOrElse(idx) { 0 }
                            onSelectResamplerTargetRate(hz)
                        },
                        index = 0,
                        total = 2,
                    )
                    SettingsDropdownItem(
                        title = engine.resamplerAlgoTitle,
                        options = listOf(
                            engine.resamplerAlgoAuto,
                            engine.resamplerAlgoR8brain,
                            engine.resamplerAlgoRubatoSeptic,
                            engine.resamplerAlgoSincHq,
                            engine.resamplerAlgoCubic,
                            engine.resamplerAlgoLinear,
                        ),
                        selectedIndex = state.resamplerAlgorithm.coerceIn(0, 5),
                        onSelect = onSelectResamplerAlgorithm,
                        index = 1,
                        total = 2,
                    )
                }
                SettingsNote(engine.resamplerNote)

                if (state.androidUsbExclusiveActive) {
                    SettingsSection(engine.sectionUsbHardware) {
                        val depthOptions = FlickEngineSettings.SUPPORTED_USB_BIT_DEPTHS.map { bits ->
                            if (bits == 0) engine.usbBitDepthAuto else "$bits-bit"
                        }
                        val selectedDepthIdx = FlickEngineSettings.SUPPORTED_USB_BIT_DEPTHS
                            .indexOf(state.usbBitDepth)
                            .takeIf { it >= 0 } ?: 0
                        SettingsDropdownItem(
                            title = engine.usbVolumeModeTitle,
                            options = listOf(
                                engine.usbVolumeModeAuto,
                                engine.usbVolumeModeSoftware,
                                engine.usbVolumeModeFixedMax,
                            ),
                            selectedIndex = state.usbVolumeMode.coerceIn(0, 2),
                            onSelect = onSelectUsbVolumeMode,
                            index = 0,
                            total = 4,
                        )
                        SettingsDropdownItem(
                            title = engine.usbBitDepthTitle,
                            options = depthOptions,
                            selectedIndex = selectedDepthIdx,
                            onSelect = { idx ->
                                val bits = FlickEngineSettings.SUPPORTED_USB_BIT_DEPTHS.getOrElse(idx) { 0 }
                                onSelectUsbBitDepth(bits)
                            },
                            index = 1,
                            total = 4,
                        )
                        SettingsSwitchItem(
                            title = engine.usbVerifyClockTitle,
                            subtitle = engine.usbVerifyClockNote,
                            checked = state.usbVerifyClock,
                            onCheckedChange = onToggleUsbVerifyClock,
                            index = 2,
                            total = 4,
                        )
                        SettingsSwitchItem(
                            title = engine.usbHardwareMuteTitle,
                            subtitle = engine.usbHardwareMuteNote,
                            checked = state.usbHardwareMute,
                            onCheckedChange = onToggleUsbHardwareMute,
                            index = 3,
                            total = 4,
                        )
                    }
                    SettingsNote(engine.usbHardwareNote)
                }
            }

            extraSections()

            SettingsSection(engine.sectionEffects) {
                SettingsClickItem(
                    title = s.deviceCapabilities.entryTitle,
                    subtitle = s.deviceCapabilities.entrySubtitle,
                    icon = Icons.Filled.Memory,
                    index = 0,
                    total = 2,
                    onClick = onOpenDeviceCapabilities,
                    trailingContent = {
                        SettingsBadge(
                            text = s.deviceCapabilities.entryBadge,
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    },
                    showChevron = true,
                )
                SettingsClickItem(
                    title = engine.openEffects,
                    subtitle = if (isAndroid) {
                        engine.effectsNoteAndroid
                    } else {
                        engine.effectsNoteDesktop
                    },
                    icon = Icons.Filled.Equalizer,
                    index = 1,
                    total = 2,
                    onClick = onOpenAudioEffect,
                    showChevron = true,
                )
            }

            SettingsSection(engine.sectionCredits) {
                SettingsClickItem(
                    title = "moss-apps / Flick",
                    subtitle = engine.creditsNote,
                    index = 0,
                    total = 1,
                    onClick = onOpenFlickHome,
                )
            }
        }
    }

    CpRouteScaffold(
        title = if (isAndroid) engine.titleAndroid else engine.titleDesktop,
        onBack = onBack,
        content = body,
    )
}

/**
 * 能力矩阵里的一行：不可点击，只陈述「能力 + 当前状态」。
 *
 * @param active 徽标是否按「已生效」着色。这是**着色**而不是事实来源 ——
 *   事实写在 [badge] 文案里，避免出现「颜色看着像开着、其实写着需 VIP」的矛盾。
 */
@Composable
private fun FeatureRow(
    title: String,
    subtitle: String,
    badge: String,
    active: Boolean,
    index: Int,
    total: Int,
) {
    SettingsClickItem(
        title = title,
        subtitle = subtitle,
        index = index,
        total = total,
        trailingContent = { StatusBadge(badge, active) },
    )
}

/** 状态徽标：已生效用容器色强调，未生效/不支持走中性色（不抢视觉但不隐藏）。 */
@Composable
private fun StatusBadge(text: String, active: Boolean) {
    if (active) {
        SettingsBadge(
            text = text,
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        )
    } else {
        SettingsBadge(
            text = text,
            containerColor = cpNestedSurface(),
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
