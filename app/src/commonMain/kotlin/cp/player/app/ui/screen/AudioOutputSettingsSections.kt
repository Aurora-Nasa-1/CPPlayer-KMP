package cp.player.app.ui.screen

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Speaker
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import cp.player.app.AppModel
import cp.player.app.i18n.CpStrings
import cp.player.app.i18n.cpStrings
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.SettingsBadge
import cp.player.app.ui.component.SettingsClickItem
import cp.player.app.ui.component.SettingsDropdownItem
import cp.player.app.ui.component.SettingsDynamicSection
import cp.player.app.ui.component.SettingsNote
import cp.player.app.ui.component.SettingsNoteEmphasis
import cp.player.app.ui.component.SettingsSection
import cp.player.app.ui.component.SettingsSliderItem
import cp.player.app.ui.component.SettingsSwitchItem
import cp.player.app.ui.theme.cpNestedSurface
import cp.player.core.playback.AudioDeviceProfile
import cp.player.core.playback.AudioOutputDeviceType
import cp.player.core.playback.AudioOutputSettings
import cp.player.core.playback.AudioSignalPath
import cp.player.core.playback.ReplayGainMode
import cp.player.core.playback.SignalPathQuality
import kotlin.math.roundToInt

/**
 * 音频输出、信号路径诊断、首选设备（Preferred Device）、按设备档案、蓝牙策略、
 * 音量安全与 ReplayGain 2.0 设置区块（嵌入 [AudioEngineSettingsScreen]）。
 */
@Composable
internal fun AudioOutputAdvancedSections(isAndroid: Boolean) {
    val s = cpStrings()
    val engine = s.engine

    val playbackState by AppModel.playback.state.collectAsState()
    val audioEffect by AppModel.audioEffectFlow.collectAsState()
    val devices by AppModel.outputDevicesFlow.collectAsState()
    val activeDevice by AppModel.activeOutputDeviceFlow.collectAsState()
    val btCodec by AppModel.bluetoothCodecFlow.collectAsState()
    val preferredDeviceId by AppModel.preferredOutputDeviceIdFlow.collectAsState()
    val profiles by AppModel.deviceProfilesFlow.collectAsState()

    val btPauseOnDisconnect by AppModel.btPauseOnDisconnectFlow.collectAsState()
    val btFallbackMute by AppModel.btFallbackMuteFlow.collectAsState()
    val btAutoResume by AppModel.btAutoResumeFlow.collectAsState()
    val btAvoidExclusive by AppModel.btAvoidExclusiveFlow.collectAsState()
    val btKeepAliveMs by AppModel.btKeepAliveSilenceMsFlow.collectAsState()
    val lyricLatencyMs by AppModel.lyricLatencyOffsetMsFlow.collectAsState()
    val volumeRampOnSwitch by AppModel.volumeRampOnSwitchFlow.collectAsState()
    val maxSafeVolumePct by AppModel.maxSafeVolumePercentFlow.collectAsState()
    val profileAutoApply by AppModel.deviceProfileAutoApplyFlow.collectAsState()
    val replayGain by AppModel.replayGainConfigFlow.collectAsState()

    val resamplerRate by AppModel.resamplerTargetRateFlow.collectAsState()
    val resamplerAlgo by AppModel.resamplerAlgorithmFlow.collectAsState()
    val dsdMode by AppModel.flickDsdModeFlow.collectAsState()

    val signalPath = remember(
        playbackState.formatInfo,
        activeDevice,
        btCodec,
        audioEffect,
        resamplerRate,
        resamplerAlgo,
        dsdMode,
        replayGain,
    ) {
        AppModel.currentSignalPath()
    }

    // ---------------- 1. 信号路径诊断 ----------------
    SignalPathSection(s = s, path = signalPath)

    // ---------------- 2. 首选输出设备（Preferred Device） ----------------
    SettingsDynamicSection(engine.sectionPreferredDevice) {
        item { index, total ->
            SettingsClickItem(
                title = engine.preferredDeviceFollowSystem,
                subtitle = engine.preferredDeviceFollowSystemNote,
                index = index,
                total = total,
                onClick = { AppModel.setPreferredOutputDevice("") },
                trailingContent = {
                    if (preferredDeviceId.isBlank()) {
                        Icon(
                            imageVector = Icons.Filled.Check,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                },
            )
        }
        if (devices.isEmpty()) {
            item { index, total ->
                SettingsClickItem(
                    title = engine.preferredDeviceEmpty,
                    subtitle = engine.preferredDeviceRefresh,
                    index = index,
                    total = total,
                    onClick = { AppModel.refreshOutputDevices() },
                    trailingContent = {
                        IconButton(onClick = { AppModel.refreshOutputDevices() }) {
                            Icon(Icons.Filled.Refresh, contentDescription = engine.preferredDeviceRefresh)
                        }
                    },
                )
            }
        } else {
            devices.forEach { device ->
                val isSelected = preferredDeviceId == device.id
                val subtitle = buildList {
                    device.bluetoothCodec?.let { add(it.summaryLabel) }
                    device.batteryPercent?.let { add(engine.preferredDeviceBattery(it)) }
                    if (device.supportedSampleRates.isNotEmpty()) {
                        val maxRate = device.supportedSampleRates.maxOrNull() ?: 0
                        if (maxRate > 0) add("≤ ${maxRate / 1000} kHz")
                    }
                    if (isEmpty()) add(device.type.name.replace('_', ' '))
                }.joinToString(" · ")
                item { index, total ->
                    SettingsClickItem(
                        title = device.name,
                        subtitle = subtitle,
                        icon = deviceIcon(device.type),
                        index = index,
                        total = total,
                        onClick = { AppModel.setPreferredOutputDevice(device.id) },
                        trailingContent = {
                            when {
                                isSelected -> SettingsBadge(
                                    text = engine.preferredDeviceSelectedBadge,
                                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                                device.isActive -> SettingsBadge(
                                    text = engine.preferredDeviceActiveBadge,
                                    containerColor = cpNestedSurface(),
                                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        },
                    )
                }
            }
            item { index, total ->
                SettingsClickItem(
                    title = engine.preferredDeviceRefresh,
                    subtitle = activeDevice?.name,
                    icon = Icons.Filled.Refresh,
                    index = index,
                    total = total,
                    onClick = { AppModel.refreshOutputDevices() },
                )
            }
        }
    }
    if (!isAndroid) {
        SettingsNote(engine.preferredDeviceDesktopNote)
    }

    // ---------------- 3. 按设备音频档案（Per-Device Profile） ----------------
    SettingsDynamicSection(engine.sectionDeviceProfiles) {
        item { index, total ->
            SettingsSwitchItem(
                title = engine.deviceProfileAutoApplyTitle,
                subtitle = engine.deviceProfileAutoApplyNote,
                checked = profileAutoApply,
                onCheckedChange = AppModel::setDeviceProfileAutoApply,
                index = index,
                total = total,
            )
        }
        if (activeDevice != null) {
            item { index, total ->
                SettingsClickItem(
                    title = engine.deviceProfileSaveCurrentTitle,
                    subtitle = "${activeDevice?.name.orEmpty()} · ${engine.deviceProfileSaveCurrentNote}",
                    index = index,
                    total = total,
                    onClick = { AppModel.captureCurrentDeviceProfile() },
                )
            }
            item { index, total ->
                SettingsClickItem(
                    title = engine.deviceProfileApplySuggestedTitle,
                    subtitle = "${activeDevice?.name.orEmpty()} · ${engine.deviceProfileApplySuggestedNote}",
                    index = index,
                    total = total,
                    onClick = { AppModel.applySuggestedProfileForActiveDevice() },
                )
            }
        }
        if (profiles.isEmpty()) {
            item { index, total ->
                SettingsClickItem(
                    title = engine.deviceProfileEmpty,
                    subtitle = engine.deviceProfileApplySuggestedNote,
                    index = index,
                    total = total,
                )
            }
        } else {
            profiles.forEach { profile ->
                item { index, total ->
                    ProfileRow(
                        s = s,
                        profile = profile,
                        index = index,
                        total = total,
                        onRemove = { AppModel.removeDeviceProfile(profile.deviceKey) },
                    )
                }
            }
        }
    }

    // ---------------- 4. 蓝牙耳机与音箱策略 ----------------
    var keepAliveDraft by remember(btKeepAliveMs) { mutableStateOf(btKeepAliveMs) }
    var latencyDraft by remember(lyricLatencyMs) { mutableStateOf(lyricLatencyMs) }

    SettingsSection(engine.sectionBluetooth) {
        SettingsSwitchItem(
            title = engine.btPauseOnDisconnectTitle,
            subtitle = engine.btPauseOnDisconnectNote,
            checked = btPauseOnDisconnect,
            onCheckedChange = AppModel::setBtPauseOnDisconnect,
            index = 0,
            total = 6,
        )
        SettingsSwitchItem(
            title = engine.btFallbackMuteTitle,
            subtitle = engine.btFallbackMuteNote,
            checked = btFallbackMute,
            onCheckedChange = AppModel::setBtFallbackMute,
            index = 1,
            total = 6,
        )
        SettingsSwitchItem(
            title = engine.btAutoResumeTitle,
            subtitle = engine.btAutoResumeNote,
            checked = btAutoResume,
            onCheckedChange = AppModel::setBtAutoResume,
            index = 2,
            total = 6,
        )
        SettingsSwitchItem(
            title = engine.btAvoidExclusiveTitle,
            subtitle = engine.btAvoidExclusiveNote,
            checked = btAvoidExclusive,
            onCheckedChange = AppModel::setBtAvoidExclusive,
            index = 3,
            total = 6,
        )
        SettingsSliderItem(
            title = engine.btKeepAliveTitle,
            subtitle = engine.btKeepAliveNote,
            value = keepAliveDraft.toFloat(),
            valueLabel = "${keepAliveDraft} ms",
            valueRange = AudioOutputSettings.MIN_KEEP_ALIVE_SILENCE_MS.toFloat()..
                AudioOutputSettings.MAX_KEEP_ALIVE_SILENCE_MS.toFloat(),
            onValueChange = { keepAliveDraft = (it / 20f).roundToInt() * 20 },
            onValueChangeFinished = { AppModel.setBtKeepAliveSilenceMs(keepAliveDraft) },
            index = 4,
            total = 6,
        )
        SettingsSliderItem(
            title = engine.lyricLatencyOffsetTitle,
            subtitle = engine.lyricLatencyOffsetNote,
            value = latencyDraft.toFloat(),
            valueLabel = if (latencyDraft > 0) "+$latencyDraft ms" else "$latencyDraft ms",
            valueRange = AudioOutputSettings.MIN_LYRIC_LATENCY_OFFSET_MS.toFloat()..
                AudioOutputSettings.MAX_LYRIC_LATENCY_OFFSET_MS.toFloat(),
            onValueChange = { latencyDraft = (it / 10f).roundToInt() * 10 },
            onValueChangeFinished = { AppModel.setLyricLatencyOffsetMs(latencyDraft) },
            index = 5,
            total = 6,
        )
    }

    // ---------------- 5. 音量安全 ----------------
    var maxVolDraft by remember(maxSafeVolumePct) { mutableStateOf(maxSafeVolumePct) }
    SettingsSection(engine.sectionVolumeSafety) {
        SettingsSwitchItem(
            title = engine.volumeRampOnSwitchTitle,
            subtitle = engine.volumeRampOnSwitchNote,
            checked = volumeRampOnSwitch,
            onCheckedChange = AppModel::setVolumeRampOnSwitch,
            index = 0,
            total = 2,
        )
        SettingsSliderItem(
            title = engine.maxSafeVolumeTitle,
            subtitle = engine.maxSafeVolumeNote,
            value = maxVolDraft.toFloat(),
            valueLabel = "$maxVolDraft%",
            valueRange = AudioOutputSettings.MIN_SAFE_VOLUME_PERCENT.toFloat()..
                AudioOutputSettings.MAX_SAFE_VOLUME_PERCENT.toFloat(),
            onValueChange = { maxVolDraft = (it / 5f).roundToInt() * 5 },
            onValueChangeFinished = { AppModel.setMaxSafeVolumePercent(maxVolDraft) },
            index = 1,
            total = 2,
        )
    }

    // ---------------- 6. ReplayGain 2.0 静态响度归一 ----------------
    val rgModes = listOf(
        ReplayGainMode.OFF,
        ReplayGainMode.TRACK,
        ReplayGainMode.ALBUM,
        ReplayGainMode.AUTO,
    )
    val rgLabels = listOf(
        engine.replayGainOff,
        engine.replayGainTrack,
        engine.replayGainAlbum,
        engine.replayGainAuto,
    )
    var rgPreampDraft by remember(replayGain.preampDb) { mutableStateOf(replayGain.preampDb) }
    var rgFallbackDraft by remember(replayGain.fallbackDb) { mutableStateOf(replayGain.fallbackDb) }

    SettingsDynamicSection(engine.sectionReplayGain) {
        item { index, total ->
            SettingsDropdownItem(
                title = engine.replayGainModeTitle,
                options = rgLabels,
                selectedIndex = rgModes.indexOf(replayGain.mode).coerceAtLeast(0),
                onSelect = { idx ->
                    val mode = rgModes.getOrElse(idx) { ReplayGainMode.OFF }
                    AppModel.setReplayGainConfig(replayGain.copy(mode = mode))
                },
                index = index,
                total = total,
            )
        }
        if (replayGain.mode != ReplayGainMode.OFF) {
            item { index, total ->
                SettingsSliderItem(
                    title = engine.replayGainPreampTitle,
                    value = rgPreampDraft,
                    valueLabel = formatGain(rgPreampDraft),
                    valueRange = AudioOutputSettings.REPLAYGAIN_GAIN_MIN_DB..
                        AudioOutputSettings.REPLAYGAIN_GAIN_MAX_DB,
                    onValueChange = { rgPreampDraft = quantizeHalfDb(it) },
                    onValueChangeFinished = {
                        AppModel.setReplayGainConfig(replayGain.copy(preampDb = rgPreampDraft))
                    },
                    index = index,
                    total = total,
                )
            }
            item { index, total ->
                SettingsSliderItem(
                    title = engine.replayGainFallbackTitle,
                    value = rgFallbackDraft,
                    valueLabel = formatGain(rgFallbackDraft),
                    valueRange = AudioOutputSettings.REPLAYGAIN_GAIN_MIN_DB..
                        AudioOutputSettings.REPLAYGAIN_GAIN_MAX_DB,
                    onValueChange = { rgFallbackDraft = quantizeHalfDb(it) },
                    onValueChangeFinished = {
                        AppModel.setReplayGainConfig(replayGain.copy(fallbackDb = rgFallbackDraft))
                    },
                    index = index,
                    total = total,
                )
            }
            item { index, total ->
                SettingsSwitchItem(
                    title = engine.replayGainPreventClipTitle,
                    subtitle = engine.replayGainPreventClipNote,
                    checked = replayGain.preventClipping,
                    onCheckedChange = { checked ->
                        AppModel.setReplayGainConfig(replayGain.copy(preventClipping = checked))
                    },
                    index = index,
                    total = total,
                )
            }
        }
    }
    SettingsNote(engine.replayGainNote)
}

@Composable
private fun SignalPathSection(s: CpStrings, path: AudioSignalPath) {
    val engine = s.engine
    val badgeText = when (path.quality) {
        SignalPathQuality.BIT_PERFECT -> engine.signalPathBitPerfect
        SignalPathQuality.LOSSLESS_DIRECT -> engine.signalPathLosslessDirect
        SignalPathQuality.ENHANCED_DSP -> engine.signalPathEnhancedDsp
        SignalPathQuality.RESAMPLED -> engine.signalPathResampled
        SignalPathQuality.BLUETOOTH_HIRES -> engine.signalPathBtHiRes
        SignalPathQuality.BLUETOOTH_LOSSY -> engine.signalPathBtLossy
        SignalPathQuality.SHARED_MIXER -> engine.signalPathSharedMixer
        SignalPathQuality.UNKNOWN -> engine.signalPathUnknown
    }
    val isHighQuality = path.quality == SignalPathQuality.BIT_PERFECT ||
        path.quality == SignalPathQuality.LOSSLESS_DIRECT ||
        path.quality == SignalPathQuality.BLUETOOTH_HIRES

    val sourceSummary = buildList {
        path.sourceCodec?.let { add(it) }
        path.sourceBitDepth?.let { add("${it}bit") }
        path.sourceSampleRateHz?.let { add("${it / 1000.0} kHz".replace(".0 kHz", " kHz")) }
        path.sourceChannels?.let { add("${it}ch") }
        path.sourceBitrateKbps?.let { add("${it}kbps") }
    }.joinToString(" · ").ifBlank { engine.signalPathUnknown }

    val outputSummary = buildList {
        path.outputDeviceName?.let { add(it) }
        path.outputBitDepth?.let { add("${it}bit") }
        path.outputSampleRateHz?.let { add("${it / 1000.0} kHz".replace(".0 kHz", " kHz")) }
        if (path.isResampled) add("SRC")
        path.usbClockVerified?.let {
            add(if (it) engine.signalPathUsbClockVerified else engine.signalPathUsbClockUnverified)
        }
    }.joinToString(" · ").ifBlank { engine.signalPathUnknown }

    val dspSummary = if (path.activeDspNodes.isEmpty() && path.replayGainDb == null) {
        engine.signalPathDspBypass
    } else {
        buildList {
            addAll(path.activeDspNodes)
            path.replayGainDb?.let { add("RG ${formatGain(it)}") }
        }.joinToString(" → ")
    }

    SettingsDynamicSection(engine.sectionSignalPath) {
        item { index, total ->
            SettingsClickItem(
                title = engine.signalPathSourceLabel,
                subtitle = sourceSummary,
                index = index,
                total = total,
                trailingContent = {
                    SettingsBadge(
                        text = badgeText,
                        containerColor = if (isHighQuality) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            cpNestedSurface()
                        },
                        contentColor = if (isHighQuality) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                },
            )
        }
        item { index, total ->
            SettingsClickItem(
                title = engine.signalPathOutputLabel,
                subtitle = "${path.engineName} · $outputSummary",
                index = index,
                total = total,
            )
        }
        val bt = path.bluetoothCodec
        if (bt != null) {
            item { index, total ->
                SettingsClickItem(
                    title = engine.signalPathBtCodecLabel,
                    subtitle = bt.summaryLabel,
                    icon = Icons.Filled.Bluetooth,
                    index = index,
                    total = total,
                )
            }
        }
        item { index, total ->
            SettingsClickItem(
                title = engine.signalPathDspLabel,
                subtitle = dspSummary,
                index = index,
                total = total,
            )
        }
    }
    if (path.headroom.clippingRisk) {
        SettingsNote(
            text = engine.signalPathPeakWarning(
                formatGain(path.headroom.estimatedPeakDb),
                formatGain(path.headroom.recommendedPreampDb),
            ),
            emphasis = SettingsNoteEmphasis.WARNING,
        )
    }
}

@Composable
private fun ProfileRow(
    s: CpStrings,
    profile: AudioDeviceProfile,
    index: Int,
    total: Int,
    onRemove: () -> Unit,
) {
    val engine = s.engine
    val limitPct = (profile.maxVolumeLimit * 100f).roundToInt()
    val meta = engine.deviceProfileMeta(limitPct, profile.lyricLatencyOffsetMs)
    val badge = if (profile.bypassDsp) engine.deviceProfileBypassBadge else profile.eqPresetHint
    SettingsClickItem(
        title = profile.deviceName,
        subtitle = if (!badge.isNullOrBlank()) "$badge · $meta" else meta,
        icon = deviceIcon(profile.deviceType),
        index = index,
        total = total,
        trailingContent = {
            TextButton(onClick = onRemove) {
                CpText(engine.deviceProfileDeleteAction)
            }
        },
    )
}

private fun deviceIcon(type: AudioOutputDeviceType): ImageVector = when (type) {
    AudioOutputDeviceType.USB_DAC -> Icons.Filled.Usb
    AudioOutputDeviceType.BLUETOOTH_HEADPHONES,
    AudioOutputDeviceType.BLUETOOTH_LE_AUDIO,
    AudioOutputDeviceType.BLUETOOTH_SCO,
    -> Icons.Filled.Bluetooth
    AudioOutputDeviceType.BLUETOOTH_SPEAKER,
    AudioOutputDeviceType.BUILTIN_SPEAKER,
    -> Icons.Filled.Speaker
    AudioOutputDeviceType.WIRED_HEADSET,
    AudioOutputDeviceType.LINE_OUT,
    -> Icons.Filled.Headphones
    AudioOutputDeviceType.CAR_AUDIO -> Icons.Filled.DirectionsCar
    AudioOutputDeviceType.HDMI_OR_DP -> Icons.Filled.Tv
    AudioOutputDeviceType.UNKNOWN -> Icons.Filled.Speaker
}
