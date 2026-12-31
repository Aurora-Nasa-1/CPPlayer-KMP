package cp.player.app.ui.component

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.CastConnected
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Speaker
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cp.player.app.AppModel
import cp.player.app.i18n.cpStrings
import cp.player.app.platform.isAndroidPlatform
import cp.player.app.ui.theme.cpNestedSurface
import cp.player.core.dlna.DlnaCastSession
import cp.player.core.dlna.DlnaDevice
import cp.player.core.playback.AudioOutputDevice
import cp.player.core.playback.AudioOutputDeviceType
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlin.math.roundToInt

/**
 * 「转移到其他设备」选择弹层（播放器「更多」菜单的二级弹层）。
 *
 * 汇总三类目标：
 * 1. **本机播放设备**（Android `setPreferredAudioDevice` / USB 独占重绑；桌面端记录偏好并联动蓝牙策略与档案）；
 * 2. **DLNA 投屏设备**（SSDP 发现局域网 MediaRenderer + AVTransport/RenderingControl 投送与控播）；
 * 3. **局域网 CPPlayer 设备**（复用同步通道的整队列无缝转移 Handoff）。
 */
@Composable
fun DevicePickerSheet(
    onDismiss: () -> Unit,
) {
    val s = cpStrings()
    val engine = s.engine
    val isAndroid = isAndroidPlatform()

    val nowPlayingName = AppModel.playback.state.collectAsState().value.currentTrack?.name

    // 本机输出设备
    val outputDevices by AppModel.outputDevicesFlow.collectAsState()
    val preferredDeviceId by AppModel.preferredOutputDeviceIdFlow.collectAsState()

    // DLNA 设备与投屏会话
    val dlnaDevices by AppModel.dlnaDevicesFlow.collectAsState()
    val dlnaScanning by AppModel.dlnaScanningFlow.collectAsState()
    val dlnaError by AppModel.dlnaErrorFlow.collectAsState()
    val dlnaSession by AppModel.dlnaActiveSessionFlow.collectAsState()
    val dlnaStatus by AppModel.dlnaStatusStateFlow.collectAsState()

    // 局域网 CPPlayer 同端转移
    val peers by AppModel.discoveredPeersFlow.collectAsState()
    val running by AppModel.deviceDiscoveryRunningFlow.collectAsState()
    val discoveryError by AppModel.deviceDiscoveryErrorFlow.collectAsState()
    val handoffState by AppModel.handoffStateFlow.collectAsState()

    // 「在线与否」是时间的函数 —— 与设备页同款 2s 本地时钟，让掉线实时生效。
    var nowMs by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        while (isActive) {
            nowMs = cp.player.core.util.currentTimeMillis()
            delay(2_000)
        }
    }

    // 生命周期联动：打开即刷新本机输出并拉起局域网/DLNA 发现；关闭即释放弹层侧引用。
    DisposableEffect(Unit) {
        AppModel.refreshOutputDevices()
        AppModel.startDeviceDiscovery()
        AppModel.startDlnaDiscovery()
        onDispose {
            AppModel.stopDeviceDiscovery()
            AppModel.stopDlnaDiscovery()
        }
    }

    LegacyModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            CpText(
                text = s.standby.pickerTitle,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            CpText(
                text = nowPlayingName?.let { s.standby.pickerNowPlaying(it) } ?: s.standby.pickerNoTrack,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )

            // ==================== 1. 本机播放设备 ====================
            PickerSectionHeader(
                title = s.standby.pickerLocalSectionTitle,
                trailing = {
                    IconButton(
                        onClick = { AppModel.refreshOutputDevices() },
                        modifier = Modifier.size(32.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Refresh,
                            contentDescription = engine.preferredDeviceRefresh,
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
            )
            LocalOutputRow(
                title = engine.preferredDeviceFollowSystem,
                subtitle = engine.preferredDeviceFollowSystemNote,
                icon = Icons.Filled.Speaker,
                badge = if (preferredDeviceId.isBlank()) engine.preferredDeviceSelectedBadge else null,
                isSelected = preferredDeviceId.isBlank(),
                onClick = { AppModel.setPreferredOutputDevice("") },
            )
            if (outputDevices.isEmpty()) {
                SheetHint(engine.preferredDeviceEmpty)
            } else {
                outputDevices.forEach { device ->
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    val isSelected = preferredDeviceId == device.id
                    LocalOutputRow(
                        title = device.name,
                        subtitle = buildOutputSubtitle(device, engine::preferredDeviceBattery),
                        icon = outputDeviceIcon(device.type),
                        badge = when {
                            isSelected -> engine.preferredDeviceSelectedBadge
                            device.isActive -> engine.preferredDeviceActiveBadge
                            else -> null
                        },
                        isSelected = isSelected,
                        onClick = { AppModel.setPreferredOutputDevice(device.id) },
                    )
                }
            }
            if (!isAndroid) {
                CpText(
                    text = engine.preferredDeviceDesktopNote,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // ==================== 2. DLNA 投屏设备 ====================
            PickerSectionHeader(
                title = s.standby.pickerDlnaSectionTitle,
                trailing = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (dlnaScanning) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                            )
                            Spacer(Modifier.size(4.dp))
                        }
                        IconButton(
                            onClick = { AppModel.refreshDlnaDiscovery() },
                            modifier = Modifier.size(32.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Refresh,
                                contentDescription = engine.preferredDeviceRefresh,
                                modifier = Modifier.size(18.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                },
            )

            dlnaSession?.let { session ->
                ActiveDlnaSessionCard(
                    session = session,
                    label = s.standby.pickerDlnaNowCasting(session.device.friendlyName),
                    stopLabel = s.standby.pickerDlnaStopCast,
                    volumeLabel = s.standby.pickerDlnaVolume,
                    onTogglePlayPause = AppModel::dlnaTogglePlayPause,
                    onStop = AppModel::dlnaStopCasting,
                    onVolumeChange = AppModel::dlnaSetVolume,
                )
            }

            val dlnaErr = dlnaError
            when {
                dlnaErr != null -> SheetHint(s.standby.pickerDlnaDiscoveryFailed(dlnaErr))
                dlnaDevices.isEmpty() -> SheetHint(s.standby.pickerDlnaSearching)
                else -> {
                    dlnaDevices.forEachIndexed { index, device ->
                        val isActiveTarget = dlnaSession?.device?.id == device.id
                        DlnaDeviceRow(
                            device = device,
                            isActive = isActiveTarget,
                            castLabel = s.standby.pickerDlnaCastLabel,
                            onClick = { AppModel.dlnaCastCurrentTo(device) },
                        )
                        if (index != dlnaDevices.lastIndex) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                    }
                }
            }

            dlnaStatus?.let { status ->
                CpText(
                    text = status.textOf(s),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (status.failed) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // ==================== 3. 局域网 CPPlayer 同端转移 ====================
            PickerSectionHeader(title = s.standby.pickerHandoffSectionTitle)

            val online = peers.filter { it.isOnline(nowMs) }
            // ⚠️ `discoveryError` 是 `by collectAsState()` 的委托属性，**不能** smart cast
            // （编译器明确拒绝：委托属性每次读都可能有新值）。先落局部 val 再用。
            val discovery = discoveryError
            when {
                discovery != null -> SheetHint(s.standby.pickerDiscoveryFailed(discovery))
                online.isEmpty() -> SheetHint(
                    if (running) s.standby.pickerSearching else s.standby.discoveryNotStarted,
                )
                else -> {
                    online.forEachIndexed { index, peer ->
                        Column(
                            Modifier.fillMaxWidth().clickable {
                                AppModel.handoffTo(peer.address, peer.displayName)
                                onDismiss()
                            },
                        ) {
                            Row(
                                Modifier.fillMaxWidth().padding(vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                Icon(
                                    imageVector = if (peer.platform.contains("android", ignoreCase = true)) {
                                        Icons.Filled.PhoneAndroid
                                    } else {
                                        Icons.Filled.Computer
                                    },
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(26.dp),
                                )
                                Column(Modifier.weight(1f)) {
                                    CpText(
                                        text = peer.displayName,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                    )
                                    CpText(
                                        text = "${peer.address} · ${peer.platform}" +
                                            (peer.appVersion.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                    )
                                }
                                Icon(
                                    imageVector = Icons.Filled.Cast,
                                    contentDescription = s.standby.handoffToLabel,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (index != online.lastIndex) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            }
                        }
                    }
                    SheetHint(s.standby.pickerHint)
                }
            }

            handoffState?.let { state ->
                Spacer(Modifier.height(2.dp))
                CpText(
                    text = state.textOf(s),
                    style = MaterialTheme.typography.bodySmall,
                    // 成败看状态类型而非文案（旧版 `startsWith("转移失败")` 改文案就失配）。
                    color = if (state.failed) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
        }
    }
}

@Composable
private fun PickerSectionHeader(
    title: String,
    trailing: (@Composable () -> Unit)? = null,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        CpText(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
        )
        trailing?.invoke()
    }
}

@Composable
private fun LocalOutputRow(
    title: String,
    subtitle: String,
    icon: ImageVector,
    badge: String?,
    isSelected: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(24.dp),
        )
        Column(Modifier.weight(1f)) {
            CpText(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
            )
            if (subtitle.isNotBlank()) {
                CpText(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
        when {
            badge != null -> SettingsBadge(
                text = badge,
                containerColor = if (isSelected) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    cpNestedSurface()
                },
                contentColor = if (isSelected) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
            isSelected -> Icon(
                imageVector = Icons.Filled.Check,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun DlnaDeviceRow(
    device: DlnaDevice,
    isActive: Boolean,
    castLabel: String,
    onClick: () -> Unit,
) {
    val subtitle = buildList {
        device.modelName?.takeIf { it.isNotBlank() && it != device.friendlyName }?.let { add(it) }
        device.manufacturer?.takeIf { it.isNotBlank() && it != device.modelName }?.let { add(it) }
        if (device.host.isNotBlank()) add(device.host)
    }.joinToString(" · ").ifBlank { "DLNA MediaRenderer" }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(
            imageVector = if (isActive) Icons.Filled.CastConnected else Icons.Filled.Tv,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(24.dp),
        )
        Column(Modifier.weight(1f)) {
            CpText(
                text = device.friendlyName,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
            )
            CpText(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
        Icon(
            imageVector = if (isActive) Icons.Filled.CastConnected else Icons.Filled.Cast,
            contentDescription = castLabel,
            tint = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ActiveDlnaSessionCard(
    session: DlnaCastSession,
    label: String,
    stopLabel: String,
    volumeLabel: String,
    onTogglePlayPause: () -> Unit,
    onStop: () -> Unit,
    onVolumeChange: (Int) -> Unit,
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = cpNestedSurface(),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.CastConnected,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
                Column(Modifier.weight(1f)) {
                    CpText(
                        text = label,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                    )
                    CpText(
                        text = session.trackTitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
                IconButton(onClick = onTogglePlayPause) {
                    Icon(
                        imageVector = if (session.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = null,
                    )
                }
                IconButton(onClick = onStop) {
                    Icon(
                        imageVector = Icons.Filled.Stop,
                        contentDescription = stopLabel,
                    )
                }
            }
            val currentVol = session.volume
            if (currentVol != null) {
                var volDraft by remember(currentVol) { mutableFloatStateOf(currentVol.toFloat()) }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CpText(
                        text = "$volumeLabel ${volDraft.roundToInt()}%",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Slider(
                        value = volDraft,
                        onValueChange = { volDraft = it },
                        onValueChangeFinished = { onVolumeChange(volDraft.roundToInt()) },
                        valueRange = 0f..100f,
                        modifier = Modifier.weight(1f),
                    )
                }
            } else {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onStop) {
                        CpText(stopLabel)
                    }
                }
            }
        }
    }
}

private fun buildOutputSubtitle(
    device: AudioOutputDevice,
    batteryLabel: (Int) -> String,
): String = buildList {
    device.bluetoothCodec?.let { add(it.summaryLabel) }
    device.batteryPercent?.let { add(batteryLabel(it)) }
    if (device.supportedSampleRates.isNotEmpty()) {
        val maxRate = device.supportedSampleRates.maxOrNull() ?: 0
        if (maxRate > 0) add("≤ ${maxRate / 1000} kHz")
    }
    if (isEmpty()) add(device.type.name.replace('_', ' '))
}.joinToString(" · ")

private fun outputDeviceIcon(type: AudioOutputDeviceType): ImageVector = when (type) {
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

@Composable
private fun SheetHint(text: String) {
    CpText(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth(),
    )
}
