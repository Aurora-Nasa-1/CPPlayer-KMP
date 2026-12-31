package cp.player.app.ui.screen

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import cp.player.app.ui.navigation.RoutePage
import cp.player.app.AppModel
import cp.player.app.i18n.cpStrings
import cp.player.app.platform.desktopPlatform
import cp.player.app.platform.isAndroidPlatform
import cp.player.app.platform.isIgnoringBatteryOptimizations
import cp.player.app.platform.permissionRevision
import cp.player.app.platform.requestIgnoreBatteryOptimizations
import cp.player.app.presentation.navigation.AppRoute
import cp.player.app.ui.component.CpRouteScaffold
import cp.player.app.ui.component.SettingsBadge
import cp.player.app.ui.component.SettingsClickItem
import cp.player.app.ui.component.SettingsDropdownItem
import cp.player.app.ui.component.SettingsDynamicSection
import cp.player.app.ui.component.SettingsHeroCard
import cp.player.app.ui.component.SettingsNote
import cp.player.app.ui.navigation.LocalAppNavigator
import cp.player.app.ui.component.SettingsPage
import cp.player.app.ui.component.SettingsSection
import cp.player.app.ui.component.SettingsSegmentedItem
import cp.player.app.ui.component.SettingsSliderItem
import cp.player.app.ui.component.SettingsSwitchItem
import cp.player.app.ui.component.settingsSearchTarget
import cp.player.app.ui.component.AutoPlayCustomTargetDialog
import cp.player.app.ui.component.PlaylistPickerSheet
import cp.player.app.ui.component.VipActivationDialog
import cp.player.core.license.VipLicenseManager
import cp.player.core.playback.AudioFocusPermanentAction
import cp.player.core.playback.AudioFocusPreset
import cp.player.core.playback.AudioFocusTransientAction
import cp.player.core.playback.AndroidAudioFocusSettings
import cp.player.core.playback.AutoPlayCustomType
import cp.player.core.playback.AutoPlayMode
import cp.player.core.playback.PlaybackSessionSettings
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 播放与音质设置页面。
 */
class PlaybackSettingsScreen(
    private val targetSettingId: String? = null,
) : RoutePage {
    @Composable
    override fun Content() {
        val navigator = LocalAppNavigator.current
        val s = cpStrings()
        val quality by AppModel.playbackQualityFlow.collectAsState()
        val meteredQuality by AppModel.meteredPlaybackQualityFlow.collectAsState()
        val keepLastPlayback by AppModel.keepLastPlaybackFlow.collectAsState()
        val autoPlayMode by AppModel.autoPlayModeFlow.collectAsState()
        val autoPlayCustomType by AppModel.autoPlayCustomTypeFlow.collectAsState()
        val autoPlayCustomId by AppModel.autoPlayCustomIdFlow.collectAsState()
        val autoPlayCustomTitle by AppModel.autoPlayCustomTitleFlow.collectAsState()
        val preloadNext by AppModel.preloadNextFlow.collectAsState()
        val listenTogetherAddNext by AppModel.listenTogetherAddNextFlow.collectAsState()
        val playbackState by AppModel.playback.state.collectAsState()
        // 淡入淡出配置：拖动滑杆时只改本地 draft，松手才提交（与音效页同一节奏，
        // 因为 SettingsStorage 是全量文件回写，拖一次就写一次盘会很浪费）。
        val fadePersisted by AppModel.fadeFlow.collectAsState()
        var fadeDraft by remember(fadePersisted) { mutableStateOf(fadePersisted) }
        val smartMixPlan by AppModel.playback.smartMixPlan.collectAsState()
        val audioEffectPersisted by AppModel.audioEffectFlow.collectAsState()
        var showAutoPlayTargetDialog by remember { mutableStateOf(false) }
        var showPlaylistPicker by remember { mutableStateOf(false) }

        val qualityIndex = AppModel.qualityLevels.indexOfFirst { it == quality }.coerceAtLeast(0)
        val meteredQualityIndex =
            AppModel.qualityLevels.indexOfFirst { it == meteredQuality }.coerceAtLeast(0)
        // 移动数据音质只在 Android 有意义：桌面端没有计费网络概念，恒走默认音质。
        val showMeteredQuality = isAndroidPlatform()
        val qualityLabels = AppModel.qualityLevels.map { s.quality.labelOf(it) }

        val audioEngine by AppModel.audioEngineFlow.collectAsState()
        // ⚠️ 桌面端「发烧」不是一个二选一的引擎，而是一个独占开关（默认关）。
        // 见 `PlaybackSessionSettings.KEY_WASAPI_EXCLUSIVE` 与 [AudioEngineSettingsScreen] 的平台对照表。
        val wasapiExclusive by AppModel.wasapiExclusiveFlow.collectAsState()
        val effectCaps = remember(audioEngine, wasapiExclusive) { AppModel.audioEffectCapabilities() }
        val androidUsbExclusive by AppModel.androidUsbExclusiveFlow.collectAsState()
        val androidUsbAutoResume by AppModel.androidUsbAutoResumeFlow.collectAsState()
        val audioFocusConfig by AppModel.androidAudioFocusFlow.collectAsState()
        var duckVolumeDraft by remember(audioFocusConfig.clampedDuckVolumePercent) {
            mutableStateOf(audioFocusConfig.clampedDuckVolumePercent)
        }
        val vipInfo by VipLicenseManager.licenseState.collectAsState()
        var showVipDialog by remember { mutableStateOf(false) }
        // 卡密框可能从多个入口打开（换内核 / 开独占 / 只想看看状态），
        // 激活成功后要接着做的是**用户刚才被打断的那件事**，而不是无脑切引擎。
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

        val isAndroid = isAndroidPlatform()
        val isWindowsDesktop = !isAndroid && desktopPlatform() == "windows"
        // 独占是否真的在生效：平台支持 + VIP 有效 + 开关打开
        val exclusiveActive = isWindowsDesktop && vipInfo.isActivated && wasapiExclusive
        // 发烧内核是否真的在生效（Android 才有「内核」概念）
        val flickEngineActive = if (isAndroid) {
            vipInfo.isActivated && audioEngine == PlaybackSessionSettings.ENGINE_FLICK_HIRES
        } else {
            true
        }

        val body: @Composable (Modifier) -> Unit = { pageModifier ->
            SettingsPage(pageModifier) {
                val activeOutputLabel = when {
                    isAndroid && flickEngineActive -> s.playback.engineFlick
                    isAndroid -> s.playback.engineMedia3
                    exclusiveActive -> s.playback.outputExclusive
                    else -> s.playback.outputShared
                }
                val activeOutputDesc = when {
                    isAndroid && audioEngine == PlaybackSessionSettings.ENGINE_FLICK_HIRES && !vipInfo.isActivated ->
                        s.playback.kernelVipInactive
                    isAndroid && flickEngineActive -> s.playback.kernelFlickActive
                    isAndroid -> s.playback.kernelMedia3
                    exclusiveActive -> s.playback.kernelExclusiveActive
                    else -> s.playback.kernelShared
                }
                SettingsHeroCard(
                    title = activeOutputLabel,
                    subtitle = activeOutputDesc,
                    icon = Icons.Filled.Tune,
                    badgeText = s.quality.labelOf(quality),
                )

                // 1. 流媒体与音频音质
                SettingsDynamicSection(s.playback.sectionQuality) {
                    item { index, total ->
                        SettingsDropdownItem(
                            title = s.playback.defaultQuality,
                            modifier = Modifier.settingsSearchTarget("playback_quality", targetSettingId),
                            subtitle = s.playback.defaultQualityNote,
                            options = qualityLabels,
                            selectedIndex = qualityIndex,
                            onSelect = { selected ->
                                AppModel.qualityLevels.getOrNull(selected)?.let(AppModel::setPlaybackQuality)
                            },
                            index = index,
                            total = total,
                        )
                    }
                    if (showMeteredQuality) {
                        item { index, total ->
                            SettingsDropdownItem(
                                title = s.playback.meteredQuality,
                                modifier = Modifier.settingsSearchTarget("playback_metered_quality", targetSettingId),
                                subtitle = s.playback.meteredQualityNote,
                                options = qualityLabels,
                                selectedIndex = meteredQualityIndex,
                                onSelect = { selected ->
                                    AppModel.qualityLevels.getOrNull(selected)
                                        ?.let(AppModel::setMeteredPlaybackQuality)
                                },
                                index = index,
                                total = total,
                            )
                        }
                    }
                    item { index, total ->
                        SettingsSwitchItem(
                            title = s.playback.preloadNext,
                            modifier = Modifier.settingsSearchTarget("playback_preload", targetSettingId),
                            subtitle = s.playback.preloadNextNote,
                            checked = preloadNext,
                            onCheckedChange = { AppModel.setPreloadNext(it) },
                            index = index,
                            total = total,
                        )
                    }
                    item { index, total ->
                        val tempoPitch by AppModel.tempoPitchFlow.collectAsState()
                        val tempoBadge = if (tempoPitch.isDefault) {
                            cp.player.core.playback.PlaybackTempoPitch.formatSpeedPreset(tempoPitch.clampedSpeed)
                        } else {
                            val speedPart = cp.player.core.playback.PlaybackTempoPitch.formatSpeed(tempoPitch.clampedSpeed)
                            if (kotlin.math.abs(tempoPitch.clampedSemitones) >= 0.05f) {
                                "$speedPart · ${cp.player.core.playback.PlaybackTempoPitch.formatSemitones(tempoPitch.clampedSemitones)}st"
                            } else {
                                speedPart
                            }
                        }
                        var showSpeedDialog by remember { mutableStateOf(false) }
                        SettingsClickItem(
                            title = s.player.playbackSpeed,
                            modifier = Modifier.settingsSearchTarget("playback_speed_pitch", targetSettingId),
                            subtitle = s.player.playbackSpeedNote,
                            trailingContent = { SettingsBadge(tempoBadge) },
                            showChevron = true,
                            onClick = { showSpeedDialog = true },
                            index = index,
                            total = total,
                        )
                        if (showSpeedDialog) {
                            cp.player.app.ui.component.PlaybackSpeedDialog(
                                onDismiss = { showSpeedDialog = false },
                            )
                        }
                    }
                }

                // 2. 音频输出内核 / 输出模式
                //
                // ⚠️ 两端的「选择」不是同一件事，文案必须分开写（详见 AudioEngineSettingsScreen 的对照表）：
                // - Android：Media3（默认）↔ FlickEngine（VIP），换的是**内核**；
                // - 桌面：共享（默认）↔ WASAPI 独占（VIP），换的是**同一内核的输出模式**。
                SettingsDynamicSection(
                    if (isAndroid) s.playback.sectionAudioEngineAndroid else s.playback.sectionAudioOutputDesktop,
                ) {
                    val engineOptions = if (isAndroid) {
                        listOf(s.playback.engineMedia3, s.playback.engineFlick)
                    } else {
                        listOf(s.playback.outputShared, s.playback.outputExclusive)
                    }
                    val selectedKernel = if (isAndroid) {
                        if (audioEngine == PlaybackSessionSettings.ENGINE_FLICK_HIRES) 1 else 0
                    } else {
                        if (exclusiveActive) 1 else 0
                    }
                    val showAndroidUsbExclusive = isAndroid &&
                        (flickEngineActive || targetSettingId == "playback_android_usb_exclusive")
                    item { index, total ->
                        SettingsSegmentedItem(
                            title = if (isAndroid) s.playback.activeKernel else s.playback.wasapiMode,
                            modifier = Modifier.settingsSearchTarget("playback_audio_engine", targetSettingId),
                            subtitle = activeOutputDesc,
                            options = engineOptions,
                            selectedIndex = selectedKernel,
                            onSelect = { selected ->
                                if (isAndroid) {
                                    if (selected == 1) {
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
                                } else {
                                    if (selected == 1) {
                                        if (!vipInfo.isActivated) {
                                            afterVipAction = { AppModel.setWasapiExclusive(true) }
                                            showVipDialog = true
                                        } else {
                                            AppModel.setWasapiExclusive(true)
                                        }
                                    } else {
                                        AppModel.setWasapiExclusive(false)
                                    }
                                }
                            },
                            index = index,
                            total = total,
                        )
                    }
                    if (showAndroidUsbExclusive) {
                        item { index, total ->
                            SettingsSwitchItem(
                                title = s.engine.androidUsbExclusiveTitle,
                                modifier = Modifier.settingsSearchTarget("playback_android_usb_exclusive", targetSettingId),
                                subtitle = s.engine.androidUsbExclusiveNote,
                                checked = androidUsbExclusive,
                                onCheckedChange = { enabled ->
                                    if (enabled && !vipInfo.isActivated) {
                                        afterVipAction = { AppModel.setAndroidUsbExclusive(true) }
                                        showVipDialog = true
                                    } else {
                                        AppModel.setAndroidUsbExclusive(enabled)
                                    }
                                },
                                index = index,
                                total = total,
                            )
                        }
                    }
                    if (isAndroid) {
                        item { index, total ->
                            SettingsSwitchItem(
                                title = s.engine.androidUsbAutoResumeTitle,
                                modifier = Modifier.settingsSearchTarget("playback_android_usb_auto_resume", targetSettingId),
                                subtitle = s.engine.androidUsbAutoResumeNote,
                                checked = androidUsbAutoResume,
                                onCheckedChange = AppModel::setAndroidUsbAutoResume,
                                index = index,
                                total = total,
                            )
                        }
                    }
                    item { index, total ->
                        SettingsClickItem(
                            title = if (isAndroid) {
                                s.playback.engineDetailAndroid
                            } else {
                                s.playback.engineDetailDesktop
                            },
                            modifier = Modifier.settingsSearchTarget("playback_wasapi_exclusive", targetSettingId),
                            subtitle = if (isAndroid) {
                                s.playback.engineDetailAndroidNote
                            } else if (!isWindowsDesktop) {
                                s.playback.engineDetailDesktopUnsupportedNote
                            } else {
                                s.playback.engineDetailDesktopNote
                            },
                            index = index,
                            total = total,
                            onClick = { navigator.push(AppRoute.AudioEngineSettings) },
                            trailingContent = {
                                SettingsBadge(
                                    text = s.playback.featureDetails,
                                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                            },
                        )
                    }
                    item { index, total ->
                        SettingsClickItem(
                            title = s.deviceCapabilities.entryTitle,
                            modifier = Modifier.settingsSearchTarget("playback_device_capabilities", targetSettingId),
                            subtitle = s.deviceCapabilities.entrySubtitle,
                            index = index,
                            total = total,
                            onClick = { navigator.push(AppRoute.DeviceCapabilities) },
                            trailingContent = {
                                SettingsBadge(
                                    text = s.deviceCapabilities.entryBadge,
                                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                )
                            },
                            showChevron = true,
                        )
                    }
                    item { index, total ->
                        SettingsClickItem(
                            title = s.playback.dspSection,
                            // ⚠️ 不要写成「空间环绕」：引擎的 FX 只有「拉宽侧声道」（set_fx 的 width），
                            // 不是真正的环绕声。见 docs/dev/FLICK_ENGINE.md §2 能力矩阵。
                            subtitle = s.playback.dspNote,
                            icon = Icons.Filled.Equalizer,
                            index = index,
                            total = total,
                            onClick = { navigator.push(AppRoute.AudioEffectSettings) },
                            trailingContent = {
                                SettingsBadge(text = s.playback.mixer)
                            },
                        )
                    }
                }

                // 2.5 Android 音频焦点与打断行为（Media3 与 FlickEngine 通用）
                if (isAndroid) {
                    val activePreset = audioFocusConfig.preset
                    val presetOptions = listOf(
                        AudioFocusPreset.STANDARD,
                        AudioFocusPreset.STRICT_PAUSE,
                        AudioFocusPreset.QUIET_NO_RESUME,
                        AudioFocusPreset.MIX_DUCK,
                        AudioFocusPreset.IGNORE_ALL,
                        AudioFocusPreset.CUSTOM,
                    )
                    val presetLabels = listOf(
                        s.playback.audioFocusPresetStandard,
                        s.playback.audioFocusPresetStrictPause,
                        s.playback.audioFocusPresetQuietNoResume,
                        s.playback.audioFocusPresetMixDuck,
                        s.playback.audioFocusPresetIgnoreAll,
                        s.playback.audioFocusPresetCustom,
                    )
                    val presetDesc = when (activePreset) {
                        AudioFocusPreset.STANDARD -> s.playback.audioFocusPresetStandardDesc
                        AudioFocusPreset.STRICT_PAUSE -> s.playback.audioFocusPresetStrictPauseDesc
                        AudioFocusPreset.QUIET_NO_RESUME -> s.playback.audioFocusPresetQuietNoResumeDesc
                        AudioFocusPreset.MIX_DUCK -> s.playback.audioFocusPresetMixDuckDesc
                        AudioFocusPreset.IGNORE_ALL -> s.playback.audioFocusPresetIgnoreAllDesc
                        AudioFocusPreset.CUSTOM -> s.playback.audioFocusPresetCustomDesc
                    }
                    val transientActions = listOf(
                        AudioFocusTransientAction.PAUSE_AND_RESUME,
                        AudioFocusTransientAction.PAUSE_ONLY,
                        AudioFocusTransientAction.DUCK,
                        AudioFocusTransientAction.IGNORE,
                    )
                    val transientLabels = listOf(
                        s.playback.audioFocusTransientPauseResume,
                        s.playback.audioFocusTransientPauseOnly,
                        s.playback.audioFocusTransientDuck,
                        s.playback.audioFocusTransientIgnore,
                    )
                    val duckActions = listOf(
                        AudioFocusTransientAction.DUCK,
                        AudioFocusTransientAction.PAUSE_AND_RESUME,
                        AudioFocusTransientAction.PAUSE_ONLY,
                        AudioFocusTransientAction.IGNORE,
                    )
                    val duckLabels = listOf(
                        s.playback.audioFocusTransientDuck,
                        s.playback.audioFocusTransientPauseResume,
                        s.playback.audioFocusTransientPauseOnly,
                        s.playback.audioFocusTransientIgnore,
                    )
                    SettingsDynamicSection(s.playback.sectionAudioFocus) {
                        item { index, total ->
                            SettingsDropdownItem(
                                title = s.playback.audioFocusPresetTitle,
                                modifier = Modifier.settingsSearchTarget(
                                    "playback_android_audio_focus_preset",
                                    targetSettingId,
                                ),
                                options = presetLabels,
                                selectedIndex = presetOptions.indexOf(activePreset).coerceAtLeast(0),
                                onSelect = { selected ->
                                    presetOptions.getOrNull(selected)?.let { preset ->
                                        AppModel.setAndroidAudioFocus(audioFocusConfig.withPreset(preset))
                                    }
                                },
                                index = index,
                                total = total,
                            )
                        }
                        if (audioFocusConfig.enabled) {
                            item { index, total ->
                                SettingsSegmentedItem(
                                    title = s.playback.audioFocusPermanentLossTitle,
                                    modifier = Modifier.settingsSearchTarget(
                                        "playback_android_audio_focus_permanent",
                                        targetSettingId,
                                    ),
                                    subtitle = s.playback.audioFocusPermanentLossNote,
                                    options = listOf(
                                        s.playback.audioFocusActionPause,
                                        s.playback.audioFocusActionKeepPlaying,
                                    ),
                                    selectedIndex = if (
                                        audioFocusConfig.permanentLossAction == AudioFocusPermanentAction.IGNORE
                                    ) 1 else 0,
                                    onSelect = { selected ->
                                        val nextAction = if (selected == 1) {
                                            AudioFocusPermanentAction.IGNORE
                                        } else {
                                            AudioFocusPermanentAction.PAUSE
                                        }
                                        AppModel.setAndroidAudioFocus(
                                            audioFocusConfig.copy(permanentLossAction = nextAction),
                                        )
                                    },
                                    index = index,
                                    total = total,
                                )
                            }
                            item { index, total ->
                                SettingsDropdownItem(
                                    title = s.playback.audioFocusTransientLossTitle,
                                    modifier = Modifier.settingsSearchTarget(
                                        "playback_android_audio_focus_transient",
                                        targetSettingId,
                                    ),
                                    options = transientLabels,
                                    selectedIndex = transientActions
                                        .indexOf(audioFocusConfig.transientLossAction)
                                        .coerceAtLeast(0),
                                    onSelect = { selected ->
                                        transientActions.getOrNull(selected)?.let { action ->
                                            AppModel.setAndroidAudioFocus(
                                                audioFocusConfig.copy(transientLossAction = action),
                                            )
                                        }
                                    },
                                    index = index,
                                    total = total,
                                )
                            }
                            item { index, total ->
                                SettingsDropdownItem(
                                    title = s.playback.audioFocusDuckLossTitle,
                                    modifier = Modifier.settingsSearchTarget(
                                        "playback_android_audio_focus_duck",
                                        targetSettingId,
                                    ),
                                    options = duckLabels,
                                    selectedIndex = duckActions
                                        .indexOf(audioFocusConfig.duckLossAction)
                                        .coerceAtLeast(0),
                                    onSelect = { selected ->
                                        duckActions.getOrNull(selected)?.let { action ->
                                            AppModel.setAndroidAudioFocus(
                                                audioFocusConfig.copy(duckLossAction = action),
                                            )
                                        }
                                    },
                                    index = index,
                                    total = total,
                                )
                            }
                            if (audioFocusConfig.usesDucking) {
                                item { index, total ->
                                    SettingsSliderItem(
                                        title = s.playback.audioFocusDuckVolumeTitle,
                                        modifier = Modifier.settingsSearchTarget(
                                            "playback_android_audio_focus_duck_volume",
                                            targetSettingId,
                                        ),
                                        subtitle = s.playback.audioFocusDuckVolumeNote,
                                        value = duckVolumeDraft.toFloat(),
                                        valueLabel = "${duckVolumeDraft}%",
                                        valueRange = AndroidAudioFocusSettings.MIN_DUCK_VOLUME_PERCENT.toFloat()..
                                            AndroidAudioFocusSettings.MAX_DUCK_VOLUME_PERCENT.toFloat(),
                                        steps = (
                                            (
                                                AndroidAudioFocusSettings.MAX_DUCK_VOLUME_PERCENT -
                                                    AndroidAudioFocusSettings.MIN_DUCK_VOLUME_PERCENT
                                                ) / AndroidAudioFocusSettings.DUCK_VOLUME_STEP_PERCENT
                                            ) - 1,
                                        onValueChange = { raw ->
                                            val step = AndroidAudioFocusSettings.DUCK_VOLUME_STEP_PERCENT
                                            val snapped = ((raw.toInt() + step / 2) / step) * step
                                            duckVolumeDraft = snapped.coerceIn(
                                                AndroidAudioFocusSettings.MIN_DUCK_VOLUME_PERCENT,
                                                AndroidAudioFocusSettings.MAX_DUCK_VOLUME_PERCENT,
                                            )
                                        },
                                        onValueChangeFinished = {
                                            AppModel.setAndroidAudioFocus(
                                                audioFocusConfig.copy(duckVolumePercent = duckVolumeDraft),
                                            )
                                        },
                                        index = index,
                                        total = total,
                                    )
                                }
                            }
                        }
                    }
                    SettingsNote("$presetDesc\n${s.playback.audioFocusEngineNote}")
                }

                // 3. 交叉淡入淡出与算法智能混音（未启用交叉淡入淡出时折叠子项）
                fun commitFade(next: cp.player.core.playback.FadeConfig) {
                    // 单一开关必须两段同时生效：旧版允许只开一半，
                    // 这里顺手规整，避免“开关开着却只淡出”。
                    val half = next.fadeIn != next.fadeOut
                    val both = next.fadeIn || next.fadeOut
                    val normalized = next.copy(
                        fadeIn = if (half) both else next.fadeIn,
                        fadeOut = if (half) both else next.fadeOut,
                        enabled = both,
                    )
                    fadeDraft = normalized
                    AppModel.setFade(normalized)
                }
                val curveOptions = listOf(
                    cp.player.core.playback.MixCurve.AUTO to s.playback.mixCurveAuto,
                    cp.player.core.playback.MixCurve.EQUAL_POWER to s.playback.mixCurveEqualPower,
                    cp.player.core.playback.MixCurve.LINEAR to s.playback.mixCurveLinear,
                    cp.player.core.playback.MixCurve.SQRT to s.playback.mixCurveSqrt,
                    cp.player.core.playback.MixCurve.S_CURVE to s.playback.mixCurveSCurve,
                )
                SettingsDynamicSection(s.playback.sectionFade) {
                    item { index, total ->
                        SettingsSwitchItem(
                            title = s.playback.fadeToggle,
                            modifier = Modifier.settingsSearchTarget("playback_crossfade", targetSettingId),
                            subtitle = s.playback.fadeNote,
                            checked = fadeDraft.enabled,
                            onCheckedChange = { enabled ->
                                commitFade(fadeDraft.copy(fadeIn = enabled, fadeOut = enabled))
                            },
                            index = index,
                            total = total,
                        )
                    }
                    if (fadeDraft.enabled) {
                        item { index, total ->
                            SettingsSwitchItem(
                                title = s.playback.smartMixToggle,
                                subtitle = s.playback.smartMixNote,
                                checked = fadeDraft.smartMixEnabled,
                                onCheckedChange = { enabled ->
                                    commitFade(fadeDraft.copy(smartMixEnabled = enabled))
                                },
                                index = index,
                                total = total,
                            )
                        }
                        item { index, total ->
                            SettingsSwitchItem(
                                title = s.playback.crossfadeEnhancedToggle,
                                subtitle = s.playback.crossfadeEnhancedNote,
                                checked = fadeDraft.crossfadeEnhanced,
                                onCheckedChange = { enabled ->
                                    commitFade(fadeDraft.copy(crossfadeEnhanced = enabled))
                                },
                                index = index,
                                total = total,
                            )
                        }
                        item { index, total ->
                            val selectedCurveIdx = curveOptions
                                .indexOfFirst { it.first == fadeDraft.curve }
                                .coerceAtLeast(0)
                            SettingsDropdownItem(
                                title = s.playback.mixCurveTitle,
                                subtitle = s.playback.mixCurveNote,
                                options = curveOptions.map { it.second },
                                selectedIndex = selectedCurveIdx,
                                onSelect = { idx ->
                                    val chosen = curveOptions.getOrNull(idx)?.first
                                        ?: cp.player.core.playback.MixCurve.AUTO
                                    commitFade(fadeDraft.copy(curve = chosen))
                                },
                                index = index,
                                total = total,
                            )
                        }
                        item { index, total ->
                            SettingsSliderItem(
                                title = s.playback.fadeDuration,
                                subtitle = if (fadeDraft.smartMixEnabled) {
                                    s.playback.fadeDurationSmartNote
                                } else {
                                    s.playback.fadeDurationNote
                                },
                                value = fadeDraft.durationMs.toFloat(),
                                valueLabel = fadeDurationLabel(s, fadeDraft.durationMs),
                                valueRange = cp.player.core.playback.FadeConfig.MIN_DURATION_MS.toFloat()..
                                    cp.player.core.playback.FadeConfig.MAX_DURATION_MS.toFloat(),
                                steps = (
                                    (cp.player.core.playback.FadeConfig.MAX_DURATION_MS -
                                        cp.player.core.playback.FadeConfig.MIN_DURATION_MS) /
                                        cp.player.core.playback.FadeConfig.DURATION_STEP_MS
                                    ) - 1,
                                enabled = fadeDraft.enabled,
                                onValueChange = { fadeDraft = fadeDraft.copy(durationMs = it.toInt()) },
                                onValueChangeFinished = { commitFade(fadeDraft) },
                                index = index,
                                total = total,
                            )
                        }
                    }
                    if (effectCaps.supportsLoudnessContour) {
                        item { index, total ->
                            SettingsSwitchItem(
                                title = s.audioEffect.loudnessContourEnabled,
                                subtitle = s.audioEffect.loudnessContourFadeAwareNote,
                                checked = audioEffectPersisted.enabled && audioEffectPersisted.enhancement.loudnessContourEnabled,
                                onCheckedChange = { enabled ->
                                    val nextEnh = audioEffectPersisted.enhancement.copy(
                                        loudnessContourEnabled = enabled,
                                        loudnessContourDynamic = true,
                                        loudnessContourFadeAware = true,
                                    )
                                    val updated = audioEffectPersisted.copy(enhancement = nextEnh)
                                    AppModel.setAudioEffect(updated.copy(enabled = updated.anyFeatureEnabled))
                                },
                                index = index,
                                total = total,
                            )
                        }
                    }
                }
                if (fadeDraft.enabled && fadeDraft.smartMixEnabled) {
                    val plan = smartMixPlan
                    val noteText = if (plan == null) {
                        s.playback.smartMixPlanIdle
                    } else {
                        val curBpm = plan.effectiveBpmCurrent?.toInt()?.let { "$it BPM" } ?: "-- BPM"
                        val nextBpm = plan.effectiveBpmNext?.toInt()?.let { "$it BPM" } ?: "-- BPM"
                        val moodPct = (plan.moodAffinity * 100f).toInt()
                        val sourceLabel = if (
                            plan.currentProfile.source == cp.player.core.playback.smartmix.AnalysisSource.AUDIO_PCM ||
                            plan.nextProfile.source == cp.player.core.playback.smartmix.AnalysisSource.AUDIO_PCM
                        ) {
                            s.playback.smartMixSourcePcm
                        } else {
                            s.playback.smartMixSourceMeta
                        }
                        val outSec = ((plan.fadeOutStartMs / 100L) / 10.0)
                        val inSec = ((plan.fadeInStartOffsetMs / 100L) / 10.0)
                        val isZh = s.playback.smartMixToggle.any { it.code in 0x4E00..0x9FFF }
                        val curMood = smartMixMoodLabel(plan.currentProfile.mood, isZh)
                        val nextMood = smartMixMoodLabel(plan.nextProfile.mood, isZh)
                        val cueLabel = if (isZh) "切出 ${outSec}s / 切入 +${inSec}s" else "Out ${outSec}s / In +${inSec}s"
                        "${plan.reason}\n$curBpm → $nextBpm · $curMood → $nextMood ($moodPct%) · $cueLabel · $sourceLabel"
                    }
                    SettingsNote(noteText)
                }

                SettingsSection(s.playback.sectionLastPlayback) {
                    SettingsSwitchItem(
                        title = s.playback.keepLastPlayback,
                        modifier = Modifier.settingsSearchTarget("playback_keep_progress", targetSettingId),
                        subtitle = s.playback.keepLastPlaybackNote,
                        checked = keepLastPlayback,
                        onCheckedChange = { checked ->
                            AppModel.setKeepLastPlayback(checked)
                            if (!checked && autoPlayMode == AutoPlayMode.CONTINUE) {
                                AppModel.setAutoPlayMode(AutoPlayMode.OFF)
                            }
                        },
                        index = 0,
                        total = 1,
                    )
                }

                val autoPlayOptions = listOf(
                    s.playback.autoPlayModeOff,
                    s.playback.autoPlayModeContinue,
                    s.playback.autoPlayModeDaily,
                    s.playback.autoPlayModeCustom,
                )
                val autoPlaySelectedIndex = when (autoPlayMode) {
                    AutoPlayMode.OFF -> 0
                    AutoPlayMode.CONTINUE -> 1
                    AutoPlayMode.DAILY -> 2
                    AutoPlayMode.CUSTOM -> 3
                }
                SettingsDynamicSection(s.playback.sectionAutoPlay) {
                    item { index, total ->
                        SettingsDropdownItem(
                            title = s.playback.autoPlayMode,
                            modifier = Modifier.settingsSearchTarget("playback_auto_play", targetSettingId),
                            subtitle = s.playback.autoPlayModeNote,
                            options = autoPlayOptions,
                            selectedIndex = autoPlaySelectedIndex,
                            onSelect = { selected ->
                                val mode = when (selected) {
                                    1 -> AutoPlayMode.CONTINUE
                                    2 -> AutoPlayMode.DAILY
                                    3 -> AutoPlayMode.CUSTOM
                                    else -> AutoPlayMode.OFF
                                }
                                AppModel.setAutoPlayMode(mode)
                            },
                            index = index,
                            total = total,
                        )
                    }
                    if (autoPlayMode == AutoPlayMode.CUSTOM) {
                        val targetSubtitle = if (autoPlayCustomId.isNotBlank()) {
                            val typeLabel = if (autoPlayCustomType == AutoPlayCustomType.PLAYLIST) {
                                s.playback.autoPlayTypePlaylist
                            } else {
                                s.playback.autoPlayTypeTrack
                            }
                            val titleLabel = autoPlayCustomTitle.ifBlank { autoPlayCustomId }
                            "$typeLabel: $titleLabel"
                        } else {
                            s.playback.autoPlayCustomTargetEmpty
                        }
                        item { index, total ->
                            SettingsClickItem(
                                title = s.playback.autoPlayCustomTarget,
                                subtitle = targetSubtitle,
                                index = index,
                                total = total,
                                onClick = { showAutoPlayTargetDialog = true },
                                trailingContent = {
                                    SettingsBadge(
                                        text = if (autoPlayCustomId.isNotBlank()) s.playback.edit else s.playback.set,
                                    )
                                },
                            )
                        }
                    }
                }

                // 6. 社交互动与系统协作
                SettingsSection(s.player.listenTogether) {
                    SettingsSwitchItem(
                        title = s.social.together.addNextOnPlay,
                        modifier = Modifier.settingsSearchTarget("playback_listen_together_add_next", targetSettingId),
                        subtitle = s.social.together.addNextOnPlayNote,
                        checked = listenTogetherAddNext,
                        onCheckedChange = { AppModel.setListenTogetherAddNext(it) },
                        index = 0,
                        total = 1,
                    )
                }

                if (isAndroidPlatform()) {
                    SettingsSection(s.playback.sectionBackground) {
                        val scope = rememberCoroutineScope()
                        val permRev by permissionRevision.collectAsState()
                        var batteryIgnored by remember(permRev) {
                            mutableStateOf(isIgnoringBatteryOptimizations())
                        }
                        SettingsClickItem(
                            title = s.playback.batteryWhitelist,
                            subtitle = if (batteryIgnored) {
                                s.playback.batteryWhitelistOn
                            } else {
                                s.playback.batteryWhitelistOff
                            },
                            icon = Icons.Filled.Lock,
                            index = 0,
                            total = 1,
                            onClick = {
                                batteryIgnored = isIgnoringBatteryOptimizations()
                                requestIgnoreBatteryOptimizations()
                                scope.launch {
                                    delay(2_000)
                                    batteryIgnored = isIgnoringBatteryOptimizations()
                                }
                            },
                        )
                    }
                    SettingsNote(s.playback.vendorNote)
                }
            }
        }

        if (showAutoPlayTargetDialog) {
            AutoPlayCustomTargetDialog(
                currentType = autoPlayCustomType,
                currentId = autoPlayCustomId,
                currentTitle = autoPlayCustomTitle,
                playbackState = playbackState,
                onDismiss = { showAutoPlayTargetDialog = false },
                onPickFromPlaylists = {
                    showAutoPlayTargetDialog = false
                    showPlaylistPicker = true
                },
                onSetTarget = { type, id, title ->
                    AppModel.setAutoPlayCustomTarget(type, id, title)
                    showAutoPlayTargetDialog = false
                },
                onClearTarget = {
                    AppModel.clearAutoPlayCustomTarget()
                    showAutoPlayTargetDialog = false
                },
            )
        }

        if (showPlaylistPicker) {
            PlaylistPickerSheet(
                title = s.playback.autoPlayPickFromPlaylists,
                onDismiss = { showPlaylistPicker = false },
                onSelected = { playlist ->
                    AppModel.setAutoPlayCustomTarget(
                        type = AutoPlayCustomType.PLAYLIST,
                        id = playlist.resourceId.ifBlank { playlist.id.toString() },
                        title = playlist.name,
                    )
                    showPlaylistPicker = false
                },
            )
        }

        CpRouteScaffold(
            title = s.playback.screenTitle,
            onBack = { navigator.pop() },
        ) { pageModifier -> body(pageModifier) }
    }
}

/**
 * 时长标签：把毫秒转成「3.5 秒」这种一位小数的秒数。
 *
 * 抽出来是为了让单位与数字分开拼（中英语序不同，整句必须由文案层给），
 * 而且 3500ms 要显示成 `3.5` 而不是 `3`（滑杆步进是 500ms，
 * 整除截断会让相邻两档显示成同一个数字，用户以为滑杆坏了）。
 */
private fun fadeDurationLabel(
    s: cp.player.app.i18n.CpStrings,
    ms: Int,
): String {
    val tenths = (ms / 100f).toInt()
    val text = if (tenths % 10 == 0) "${tenths / 10}" else "${tenths / 10}.${tenths % 10}"
    return s.playback.fadeDurationSeconds(text)
}

private fun smartMixMoodLabel(
    mood: cp.player.core.playback.smartmix.TrackMood,
    isZh: Boolean,
): String = when (mood) {
    cp.player.core.playback.smartmix.TrackMood.CALM -> if (isZh) "舒缓" else "Calm"
    cp.player.core.playback.smartmix.TrackMood.MELANCHOLIC -> if (isZh) "忧郁" else "Melancholic"
    cp.player.core.playback.smartmix.TrackMood.WARM -> if (isZh) "温暖" else "Warm"
    cp.player.core.playback.smartmix.TrackMood.ENERGETIC -> if (isZh) "动感" else "Energetic"
    cp.player.core.playback.smartmix.TrackMood.EUPHORIC -> if (isZh) "欢快高能" else "Euphoric"
    cp.player.core.playback.smartmix.TrackMood.INTENSE -> if (isZh) "强烈" else "Intense"
    cp.player.core.playback.smartmix.TrackMood.NEUTRAL -> if (isZh) "均衡" else "Neutral"
}
