@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package cp.player.app.ui.screen

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Assessment
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cp.player.app.AppModel
import cp.player.app.i18n.CpStrings
import cp.player.app.ui.util.UiEvents
import cp.player.app.i18n.DeviceCapabilitiesStrings
import cp.player.app.i18n.cpStrings
import cp.player.app.platform.AudioCodecEntry
import cp.player.app.platform.AudioHardwareCapabilities
import cp.player.app.platform.CodecSource
import cp.player.app.platform.DecoderSupportTier
import cp.player.app.platform.DeviceCapabilitiesSnapshot
import cp.player.app.platform.DeviceInfoEntry
import cp.player.app.platform.DeviceMemorySummary
import cp.player.app.platform.DevicePlatformKind
import cp.player.app.platform.DeviceStorageSummary
import cp.player.app.platform.FormatSupportEntry
import cp.player.app.platform.collectDeviceCapabilities
import cp.player.app.platform.formatDeviceCapabilitiesReport
import cp.player.app.presentation.navigation.AppRoute
import cp.player.app.ui.component.CpAppBarStyle
import cp.player.app.ui.component.CpConnectedChoice
import cp.player.app.ui.component.CpContainedLoadingIndicator
import cp.player.app.ui.component.CpRouteScaffold
import cp.player.app.ui.component.CpShapeBadge
import cp.player.app.ui.component.CpSpacing
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.LocalMiniPlayerTailSpace
import cp.player.app.ui.component.TopBarAction
import cp.player.app.ui.navigation.LocalAppNavigator
import cp.player.app.ui.navigation.RoutePage
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.CpText as Type
import cp.player.app.ui.theme.cpCornerShape
import cp.player.app.ui.theme.cpNestedSurface
import cp.player.core.playback.AudioOutputDevice
import cp.player.core.playback.AudioOutputDeviceType
import cp.player.core.playback.AudioSignalPath
import cp.player.core.playback.SignalPathQuality
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 设备能力与实时播放链路页（M3E Expressive）。
 *
 * 参考 PixelPlayerOSS `DeviceCapabilitiesScreen` 信息架构，并按 CPPlayer-KMP 的
 * 跨平台真实能力（Android MediaCodec / AudioTrack Float / Offload / UAC2；
 * Desktop FlickEngine Symphonia / libopus / libwavpack / DSD / FFmpeg）与
 * 实时 [AudioSignalPath] 展示硬件解码与播放链路。
 */
class DeviceCapabilitiesScreen : RoutePage {

    @Composable
    override fun Content() {
        val navigator = LocalAppNavigator.current
        val scope = rememberCoroutineScope()
        val s = cpStrings()

        var snapshot by remember { mutableStateOf<DeviceCapabilitiesSnapshot?>(null) }
        var isLoading by remember { mutableStateOf(true) }

        val playbackState by AppModel.playback.state.collectAsState()
        val devices by AppModel.outputDevicesFlow.collectAsState()
        val activeDevice by AppModel.activeOutputDeviceFlow.collectAsState()
        val btCodec by AppModel.bluetoothCodecFlow.collectAsState()
        val audioEffect by AppModel.audioEffectFlow.collectAsState()
        val resamplerRate by AppModel.resamplerTargetRateFlow.collectAsState()
        val resamplerAlgo by AppModel.resamplerAlgorithmFlow.collectAsState()
        val dsdMode by AppModel.flickDsdModeFlow.collectAsState()
        val replayGain by AppModel.replayGainConfigFlow.collectAsState()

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

        val reload: () -> Unit = {
            scope.launch {
                isLoading = true
                AppModel.refreshOutputDevices()
                snapshot = collectDeviceCapabilities()
                isLoading = false
            }
        }

        LaunchedEffect(Unit) {
            AppModel.refreshOutputDevices()
            snapshot = collectDeviceCapabilities()
            isLoading = false
        }

        val refreshAction = TopBarAction(
            icon = {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = s.deviceCapabilities.refreshAction,
                )
            },
            onClick = reload,
            label = s.deviceCapabilities.refreshAction,
        )

        CpRouteScaffold(
            title = s.deviceCapabilities.screenTitle,
            onBack = { navigator.pop() },
            appBarStyle = CpAppBarStyle.MediumFlexible,
            topBarActions = listOf(refreshAction),
        ) { pageModifier ->
            DeviceCapabilitiesContent(
                snapshot = snapshot,
                isLoading = isLoading,
                signalPath = signalPath,
                outputRoutes = devices,
                onRefreshRoutes = { AppModel.refreshOutputDevices() },
                onOpenEngineSettings = { navigator.push(AppRoute.AudioEngineSettings) },
                onOpenAudioEffects = { navigator.push(AppRoute.AudioEffectSettings) },
                modifier = pageModifier,
            )
        }
    }
}

@Composable
internal fun DeviceCapabilitiesContent(
    snapshot: DeviceCapabilitiesSnapshot?,
    isLoading: Boolean,
    signalPath: AudioSignalPath,
    outputRoutes: List<AudioOutputDevice>,
    onRefreshRoutes: () -> Unit,
    onOpenEngineSettings: () -> Unit,
    onOpenAudioEffects: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val s = cpStrings()
    val caps = s.deviceCapabilities
    val listState = rememberLazyListState()
    val tailSpace = LocalMiniPlayerTailSpace.current

    if (isLoading && snapshot == null) {
        Box(
            modifier = modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                CpContainedLoadingIndicator()
                CpText(
                    text = caps.loadingLabel,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        return
    }

    val loaded = snapshot ?: return

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .widthIn(max = CpSpacing.formMaxWidth)
                .fillMaxSize(),
            contentPadding = PaddingValues(
                start = CpSpacing.formHorizontal,
                end = CpSpacing.formHorizontal,
                top = 8.dp,
                bottom = CpSpacing.formBottomInset + tailSpace,
            ),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item(key = "hero") {
                ReadinessHeroCard(
                    snapshot = loaded,
                    signalPath = signalPath,
                    outputCount = outputRoutes.size,
                    caps = caps,
                )
            }

            item(key = "signal_path") {
                LiveSignalPathCard(
                    signalPath = signalPath,
                    snapshot = loaded,
                    s = s,
                    onOpenEngineSettings = onOpenEngineSettings,
                    onOpenAudioEffects = onOpenAudioEffects,
                )
            }

            item(key = "hardware") {
                AudioHardwareCard(
                    hardware = loaded.audioHardware,
                    outputRoutes = outputRoutes,
                    caps = caps,
                    onRefreshRoutes = onRefreshRoutes,
                )
            }

            item(key = "formats") {
                FormatCompatibilityCard(
                    formats = loaded.formatSupport,
                    caps = caps,
                )
            }

            item(key = "decoders") {
                DecodersInspectorCard(
                    snapshot = loaded,
                    caps = caps,
                )
            }

            item(key = "device_info") {
                DeviceInfoAndResourcesCard(
                    deviceInfo = loaded.deviceInfo,
                    memorySummary = loaded.memorySummary,
                    storageSummary = loaded.storageSummary,
                    caps = caps,
                )
            }

            item(key = "report") {
                CapabilityReportCard(
                    snapshot = loaded,
                    signalPath = signalPath,
                    outputRoutes = outputRoutes,
                    caps = caps,
                )
            }
        }
    }
}

@Composable
private fun ReadinessHeroCard(
    snapshot: DeviceCapabilitiesSnapshot,
    signalPath: AudioSignalPath,
    outputCount: Int,
    caps: DeviceCapabilitiesStrings,
) {
    val hasRisk = signalPath.headroom.clippingRisk
    val hasHw = snapshot.hardwareDecoderCount > 0
    val isAndroid = snapshot.platformKind == DevicePlatformKind.ANDROID

    val containerColor = when {
        hasRisk -> MaterialTheme.colorScheme.errorContainer
        hasHw || signalPath.isBitPerfect -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.secondaryContainer
    }
    val contentColor = when {
        hasRisk -> MaterialTheme.colorScheme.onErrorContainer
        hasHw || signalPath.isBitPerfect -> MaterialTheme.colorScheme.onPrimaryContainer
        else -> MaterialTheme.colorScheme.onSecondaryContainer
    }
    val headline = when {
        hasHw -> caps.heroHwAccelTitle
        snapshot.supportedFormatCount > 0 -> caps.heroReadyTitle
        else -> caps.heroSoftwareOnlyTitle
    }
    val polygon = if (hasHw) MaterialShapes.SoftBurst else MaterialShapes.Cookie9Sided

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = cpCornerShape(28.dp),
        color = containerColor,
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                CpShapeBadge(
                    icon = if (hasRisk) Icons.Rounded.Warning else if (hasHw) Icons.Rounded.Verified else Icons.Rounded.GraphicEq,
                    polygon = polygon,
                    size = 52.dp,
                    containerColor = contentColor.copy(alpha = 0.14f),
                    contentColor = contentColor,
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    CpText(
                        text = headline,
                        style = Type.headlineSmallEmphasized,
                        color = contentColor,
                        maxLines = 2,
                        modifier = Modifier.semantics { heading() },
                    )
                    CpText(
                        text = if (isAndroid) caps.heroSubtitleAndroid else caps.heroSubtitleDesktop,
                        style = MaterialTheme.typography.bodySmall,
                        color = contentColor.copy(alpha = 0.80f),
                        maxLines = 3,
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                HeroMetricTile(
                    value = "${snapshot.supportedFormatCount}/${snapshot.formatSupport.size}",
                    label = caps.heroMetricFormats,
                    containerColor = contentColor.copy(alpha = 0.10f),
                    contentColor = contentColor,
                    modifier = Modifier.weight(1f),
                )
                HeroMetricTile(
                    value = snapshot.hardwareDecoderCount.toString(),
                    label = caps.heroMetricHwDecoders,
                    containerColor = contentColor.copy(alpha = 0.10f),
                    contentColor = contentColor,
                    modifier = Modifier.weight(1f),
                )
                HeroMetricTile(
                    value = outputCount.toString(),
                    label = caps.heroMetricOutputs,
                    containerColor = contentColor.copy(alpha = 0.10f),
                    contentColor = contentColor,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun LiveSignalPathCard(
    signalPath: AudioSignalPath,
    snapshot: DeviceCapabilitiesSnapshot,
    s: CpStrings,
    onOpenEngineSettings: () -> Unit,
    onOpenAudioEffects: () -> Unit,
) {
    val caps = s.deviceCapabilities
    val engine = s.engine
    val qualityLabel = when (signalPath.quality) {
        SignalPathQuality.BIT_PERFECT -> engine.signalPathBitPerfect
        SignalPathQuality.LOSSLESS_DIRECT -> engine.signalPathLosslessDirect
        SignalPathQuality.ENHANCED_DSP -> engine.signalPathEnhancedDsp
        SignalPathQuality.RESAMPLED -> engine.signalPathResampled
        SignalPathQuality.BLUETOOTH_HIRES -> engine.signalPathBtHiRes
        SignalPathQuality.BLUETOOTH_LOSSY -> engine.signalPathBtLossy
        SignalPathQuality.SHARED_MIXER -> engine.signalPathSharedMixer
        SignalPathQuality.UNKNOWN -> engine.signalPathUnknown
    }
    val isHighQuality = signalPath.quality == SignalPathQuality.BIT_PERFECT ||
        signalPath.quality == SignalPathQuality.LOSSLESS_DIRECT ||
        signalPath.quality == SignalPathQuality.BLUETOOTH_HIRES

    val sourceValue = buildList {
        signalPath.sourceCodec?.let { add(it) }
        signalPath.sourceBitDepth?.let { add("${it}bit") }
        signalPath.sourceSampleRateHz?.let { add(formatSampleRateKhz(it)) }
        signalPath.sourceChannels?.let { add("${it}ch") }
        signalPath.sourceBitrateKbps?.let { add("${it}kbps") }
    }.joinToString(" · ").ifBlank { engine.signalPathUnknown }

    val matchedDecoder = remember(signalPath.sourceCodec, snapshot.formatSupport, snapshot.codecs) {
        resolveDecoderSummary(signalPath.sourceCodec, snapshot, caps)
    }

    val resamplerValue = if (signalPath.isResampled) {
        val from = signalPath.sourceSampleRateHz?.let(::formatSampleRateKhz) ?: "?"
        val to = signalPath.outputSampleRateHz?.let(::formatSampleRateKhz) ?: "?"
        "${caps.resamplerActive} ($from → $to)"
    } else {
        caps.resamplerBypass
    }

    val dspValue = if (signalPath.activeDspNodes.isEmpty() && signalPath.replayGainDb == null) {
        caps.dspBypass
    } else {
        buildList {
            addAll(signalPath.activeDspNodes)
            signalPath.replayGainDb?.let { add("RG ${formatGainDb(it)}") }
        }.joinToString(" → ")
    }

    val engineMode = when {
        signalPath.isUsbDirect -> caps.modeUsbDirect
        signalPath.isBitPerfectMixer -> caps.modeBitPerfectMixer
        signalPath.isExclusive -> caps.modeExclusive
        else -> caps.modeSharedMixer
    }
    val engineValue = listOfNotNull(
        signalPath.engineName.takeIf { it.isNotBlank() },
        engineMode,
    ).joinToString(" · ")

    val outputValue = buildList {
        signalPath.outputDeviceName?.let { add(it) }
        signalPath.bluetoothCodec?.let { add(it.summaryLabel) }
        signalPath.outputBitDepth?.let { add("${it}bit") }
        signalPath.outputSampleRateHz?.let { add(formatSampleRateKhz(it)) }
        signalPath.usbClockVerified?.let {
            add(if (it) engine.signalPathUsbClockVerified else engine.signalPathUsbClockUnverified)
        }
    }.joinToString(" · ").ifBlank { engine.signalPathUnknown }

    CapabilityCard(
        title = caps.signalPathTitle,
        icon = Icons.Rounded.Route,
        trailing = {
            CapabilityPill(
                text = qualityLabel,
                containerColor = if (isHighQuality) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHighest
                },
                contentColor = if (isHighQuality) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
        },
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            PipelineNodeRow(
                label = caps.nodeSource,
                value = sourceValue,
                dotColor = MaterialTheme.colorScheme.primary,
                isFirst = true,
                isLast = false,
            )
            PipelineNodeRow(
                label = caps.nodeDecoder,
                value = matchedDecoder.first,
                dotColor = matchedDecoder.second,
                isFirst = false,
                isLast = false,
            )
            PipelineNodeRow(
                label = caps.nodeResampler,
                value = resamplerValue,
                dotColor = if (signalPath.isResampled) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.secondary,
                isFirst = false,
                isLast = false,
            )
            PipelineNodeRow(
                label = caps.nodeDsp,
                value = dspValue,
                dotColor = if (signalPath.hasActiveDsp || signalPath.replayGainDb != null) {
                    MaterialTheme.colorScheme.tertiary
                } else {
                    MaterialTheme.colorScheme.secondary
                },
                isFirst = false,
                isLast = false,
            )
            PipelineNodeRow(
                label = caps.nodeEngine,
                value = engineValue,
                dotColor = if (signalPath.isExclusive || signalPath.isUsbDirect || signalPath.isBitPerfectMixer) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.secondary
                },
                isFirst = false,
                isLast = false,
            )
            PipelineNodeRow(
                label = caps.nodeOutput,
                value = outputValue,
                dotColor = if (signalPath.outputDeviceName != null) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.outline
                },
                isFirst = false,
                isLast = true,
            )
        }

        if (signalPath.headroom.clippingRisk) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = cpCornerShape(16.dp),
                color = MaterialTheme.colorScheme.errorContainer,
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Warning,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.size(20.dp),
                    )
                    CpText(
                        text = caps.peakRiskBanner(
                            peakDb = formatGainDb(signalPath.headroom.estimatedPeakDb),
                            recommendedDb = formatGainDb(signalPath.headroom.recommendedPreampDb),
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        maxLines = 3,
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilledTonalButton(
                onClick = onOpenEngineSettings,
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier.weight(1f),
            ) {
                Icon(Icons.Rounded.Tune, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                CpText(caps.signalPathOpenEngine, maxLines = 1)
            }
            OutlinedButton(
                onClick = onOpenAudioEffects,
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier.weight(1f),
            ) {
                Icon(Icons.Rounded.Equalizer, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                CpText(caps.signalPathOpenEffects, maxLines = 1)
            }
        }
    }
}

@Composable
private fun PipelineNodeRow(
    label: String,
    value: String,
    dotColor: Color,
    isFirst: Boolean,
    isLast: Boolean,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(
            modifier = Modifier
                .width(18.dp)
                .fillMaxHeight(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier
                    .width(2.dp)
                    .weight(1f)
                    .background(
                        if (isFirst) Color.Transparent else MaterialTheme.colorScheme.outlineVariant,
                    ),
            )
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(dotColor),
            )
            Box(
                modifier = Modifier
                    .width(2.dp)
                    .weight(1f)
                    .background(
                        if (isLast) Color.Transparent else MaterialTheme.colorScheme.outlineVariant,
                    ),
            )
        }
        Surface(
            modifier = Modifier
                .weight(1f)
                .padding(vertical = 3.dp),
            shape = cpCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                CpText(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.width(62.dp),
                    maxLines = 1,
                )
                CpText(
                    text = value,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AudioHardwareCard(
    hardware: AudioHardwareCapabilities,
    outputRoutes: List<AudioOutputDevice>,
    caps: DeviceCapabilitiesStrings,
    onRefreshRoutes: () -> Unit,
) {
    val boolText: (Boolean?) -> String = { value ->
        when (value) {
            true -> caps.yes
            false -> caps.no
            null -> caps.unknownShort
        }
    }

    CapabilityCard(
        title = caps.hardwareTitle,
        icon = Icons.Rounded.Speaker,
    ) {
        TileGrid(
            items = buildList {
                add(
                    TileItem(
                        label = caps.labelBackend,
                        value = hardware.nativeBackendName,
                    ),
                )
                add(
                    TileItem(
                        label = caps.labelSampleRate,
                        value = hardware.outputSampleRateHz?.let { "$it Hz" } ?: caps.unknownShort,
                        supporting = hardware.framesPerBuffer?.let { caps.supportingBufferFrames(it) },
                    ),
                )
                add(
                    TileItem(
                        label = caps.labelPcmFloat,
                        value = boolText(hardware.isPcmFloatSupported),
                        supporting = if (hardware.isPcmFloatSupported == true) caps.supportingPcmFloat else null,
                    ),
                )
                if (hardware.isLowLatencySupported != null || hardware.isProAudioSupported != null) {
                    add(
                        TileItem(
                            label = caps.labelLowLatency,
                            value = boolText(hardware.isLowLatencySupported),
                            supporting = caps.supportingProAudio(boolText(hardware.isProAudioSupported)),
                        ),
                    )
                } else {
                    add(
                        TileItem(
                            label = caps.labelWasapiExclusive,
                            value = boolText(hardware.isWasapiExclusiveSupported),
                        ),
                    )
                }
                if (hardware.isSpatialAudioAvailable != null) {
                    add(
                        TileItem(
                            label = caps.labelSpatialAudio,
                            value = boolText(hardware.isSpatialAudioAvailable),
                        ),
                    )
                    add(
                        TileItem(
                            label = caps.labelBitPerfectApi,
                            value = boolText(hardware.isBitPerfectMixerApiSupported),
                        ),
                    )
                }
                add(
                    TileItem(
                        label = caps.labelFlickNative,
                        value = boolText(hardware.isNativeFlickAvailable),
                    ),
                )
                add(
                    TileItem(
                        label = caps.labelFfmpegExt,
                        value = boolText(hardware.isFfmpegAvailable),
                    ),
                )
            },
        )

        if (hardware.playerEngineSummary.isNotBlank()) {
            InfoTile(
                label = caps.labelPlayerEngine,
                value = hardware.playerEngineSummary,
                icon = Icons.Rounded.Memory,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        SectionSubHeader(caps.offloadSectionTitle)
        if (hardware.offloadSupportedFormats.isEmpty()) {
            CpText(
                text = caps.offloadEmpty,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
            )
        } else {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                hardware.offloadSupportedFormats.forEach { format ->
                    CapabilityPill(
                        text = format,
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            SectionSubHeader(caps.outputRoutesTitle)
            IconButton(
                onClick = onRefreshRoutes,
                modifier = Modifier.size(36.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = caps.refreshAction,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
            }
        }

        if (outputRoutes.isEmpty()) {
            CpText(
                text = caps.outputRoutesEmpty,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                outputRoutes.forEach { device ->
                    OutputRouteRow(device = device, caps = caps)
                }
            }
        }
    }
}

@Composable
private fun OutputRouteRow(
    device: AudioOutputDevice,
    caps: DeviceCapabilitiesStrings,
) {
    val detailText = buildList {
        device.bluetoothCodec?.let { add(it.summaryLabel) }
        device.batteryPercent?.let { add(caps.outputBattery(it)) }
        if (device.supportedSampleRates.isNotEmpty()) {
            val maxRate = device.supportedSampleRates.maxOrNull() ?: 0
            if (maxRate > 0) add("≤ ${formatSampleRateKhz(maxRate)}")
        }
        device.channelCount?.takeIf { it > 0 }?.let { add("${it}ch") }
        if (isEmpty()) add(device.type.name.replace('_', ' '))
    }.joinToString(" · ")

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = cpCornerShape(16.dp),
        color = if (device.isActive) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = outputDeviceIcon(device.type),
                contentDescription = null,
                tint = if (device.isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                CpText(
                    text = device.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                )
                CpText(
                    text = detailText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                )
            }
            if (device.isActive) {
                CapabilityPill(
                    text = caps.outputBadgeActive,
                    compact = true,
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            } else if (device.isDefault) {
                CapabilityPill(
                    text = caps.outputBadgeDefault,
                    compact = true,
                    containerColor = cpNestedSurface(),
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun FormatCompatibilityCard(
    formats: List<FormatSupportEntry>,
    caps: DeviceCapabilitiesStrings,
) {
    val supported = formats.count { it.isSupported }
    CapabilityCard(
        title = caps.formatsTitle,
        icon = Icons.Rounded.GraphicEq,
        trailing = {
            CapabilityPill(
                text = caps.formatsSummary(supported, formats.size),
                compact = true,
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        },
    ) {
        val rows = formats.chunked(2)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            rows.forEach { rowFormats ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    rowFormats.forEach { format ->
                        FormatSupportTile(
                            format = format,
                            caps = caps,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (rowFormats.size == 1) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FormatSupportTile(
    format: FormatSupportEntry,
    caps: DeviceCapabilitiesStrings,
    modifier: Modifier = Modifier,
) {
    val statusBg = when (format.tier) {
        DecoderSupportTier.HARDWARE -> MaterialTheme.colorScheme.primaryContainer
        DecoderSupportTier.SOFTWARE_PLATFORM -> MaterialTheme.colorScheme.secondaryContainer
        DecoderSupportTier.SOFTWARE_ENGINE -> MaterialTheme.colorScheme.tertiaryContainer
        DecoderSupportTier.SOFTWARE_EXTENSION -> MaterialTheme.colorScheme.surfaceContainerHighest
        DecoderSupportTier.UNSUPPORTED -> MaterialTheme.colorScheme.errorContainer
    }
    val statusInk = when (format.tier) {
        DecoderSupportTier.HARDWARE -> MaterialTheme.colorScheme.onPrimaryContainer
        DecoderSupportTier.SOFTWARE_PLATFORM -> MaterialTheme.colorScheme.onSecondaryContainer
        DecoderSupportTier.SOFTWARE_ENGINE -> MaterialTheme.colorScheme.onTertiaryContainer
        DecoderSupportTier.SOFTWARE_EXTENSION -> MaterialTheme.colorScheme.onSurfaceVariant
        DecoderSupportTier.UNSUPPORTED -> MaterialTheme.colorScheme.onErrorContainer
    }
    val tierLabel = when (format.tier) {
        DecoderSupportTier.HARDWARE -> caps.tierHardware
        DecoderSupportTier.SOFTWARE_PLATFORM -> caps.tierPlatformSw
        DecoderSupportTier.SOFTWARE_ENGINE -> caps.tierEngineSw
        DecoderSupportTier.SOFTWARE_EXTENSION -> caps.tierExtensionSw
        DecoderSupportTier.UNSUPPORTED -> caps.tierUnsupported
    }

    Surface(
        modifier = modifier
            .fillMaxHeight()
            .defaultMinSize(minHeight = 96.dp),
        shape = cpCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CpText(
                    text = format.label,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    modifier = Modifier.weight(1f),
                )
                Surface(shape = CircleShape, color = statusBg) {
                    Icon(
                        imageVector = if (format.isSupported) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                        contentDescription = null,
                        tint = statusInk,
                        modifier = Modifier
                            .padding(4.dp)
                            .size(15.dp),
                    )
                }
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                CapabilityPill(
                    text = tierLabel,
                    compact = true,
                    containerColor = statusBg,
                    contentColor = statusInk,
                )
                if (format.isOffloadSupported) {
                    CapabilityPill(
                        text = caps.chipOffload,
                        compact = true,
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
            }
        }
    }
}

@Composable
private fun DecodersInspectorCard(
    snapshot: DeviceCapabilitiesSnapshot,
    caps: DeviceCapabilitiesStrings,
) {
    var selectedFilter by remember { mutableIntStateOf(0) }
    var expanded by remember { mutableStateOf(false) }

    val labels = listOf(
        "${caps.filterAll} (${snapshot.codecs.size})",
        "${caps.filterHardware} (${snapshot.hardwareDecoderCount})",
        "${caps.filterSoftware} (${snapshot.softwareDecoderCount})",
        "${caps.filterExtension} (${snapshot.extensionDecoderCount})",
    )

    val filtered = remember(snapshot.codecs, selectedFilter) {
        when (selectedFilter) {
            1 -> snapshot.codecs.filter { it.isHardwareAccelerated }
            2 -> snapshot.codecs.filter { !it.isHardwareAccelerated && it.source != CodecSource.FFMPEG_EXTENSION }
            3 -> snapshot.codecs.filter { it.source == CodecSource.FFMPEG_EXTENSION }
            else -> snapshot.codecs
        }
    }

    val collapsedLimit = 8
    val visible = if (expanded || filtered.size <= collapsedLimit) filtered else filtered.take(collapsedLimit)

    CapabilityCard(
        title = caps.decodersTitle,
        icon = Icons.Rounded.Memory,
    ) {
        CpConnectedChoice(
            selectedIndex = selectedFilter,
            labels = labels,
            onSelect = {
                selectedFilter = it
                expanded = false
            },
            modifier = Modifier.fillMaxWidth(),
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        )

        if (filtered.isEmpty()) {
            val emptyMessage = when {
                snapshot.codecs.isEmpty() -> caps.decodersEmptyAll
                selectedFilter == 1 && snapshot.platformKind == DevicePlatformKind.ANDROID -> caps.decodersEmptyHardwareAndroid
                selectedFilter == 1 -> caps.decodersEmptyHardwareDesktop
                else -> caps.decodersEmptyFilter
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 20.dp, horizontal = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                CpShapeBadge(
                    icon = Icons.Rounded.Info,
                    polygon = MaterialShapes.Cookie9Sided,
                    size = 48.dp,
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                CpText(
                    text = emptyMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    maxLines = 4,
                )
            }
        } else {
            Column(
                modifier = Modifier.animateContentSize(animationSpec = CpMotion.spatial()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                visible.forEach { codec ->
                    DecoderRow(codec = codec, caps = caps)
                }
            }
            if (filtered.size > collapsedLimit) {
                TextButton(
                    onClick = { expanded = !expanded },
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                ) {
                    Icon(
                        imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    CpText(
                        if (expanded) caps.collapseDecoders else "${caps.showAllDecoders} (${filtered.size})",
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DecoderRow(
    codec: AudioCodecEntry,
    caps: DeviceCapabilitiesStrings,
) {
    val (badgeLabel, badgeBg, badgeInk) = when (codec.source) {
        CodecSource.PLATFORM_HARDWARE -> Triple(
            caps.badgeHw,
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.onPrimaryContainer,
        )
        CodecSource.PLATFORM_SOFTWARE -> Triple(
            caps.badgeSw,
            MaterialTheme.colorScheme.secondaryContainer,
            MaterialTheme.colorScheme.onSecondaryContainer,
        )
        CodecSource.ENGINE_BUILTIN -> Triple(
            caps.badgeEngine,
            MaterialTheme.colorScheme.tertiaryContainer,
            MaterialTheme.colorScheme.onTertiaryContainer,
        )
        CodecSource.FFMPEG_EXTENSION -> Triple(
            caps.badgeFfmpeg,
            MaterialTheme.colorScheme.surfaceContainerHighest,
            MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = cpCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = codec.name,
                    style = MaterialTheme.typography.labelLarge.copy(fontFamily = FontFamily.Monospace),
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                CapabilityPill(
                    text = badgeLabel,
                    compact = true,
                    containerColor = badgeBg,
                    contentColor = badgeInk,
                )
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                codec.mimeTypes.forEach { mime ->
                    Surface(
                        shape = cpCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    ) {
                        Text(
                            text = mime.removePrefix("audio/"),
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                        )
                    }
                }
                if (codec.maxSupportedInstances > 0) {
                    CpText(
                        text = caps.decoderMaxInstances(codec.maxSupportedInstances),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.align(Alignment.CenterVertically),
                    )
                }
            }
        }
    }
}

@Composable
private fun DeviceInfoAndResourcesCard(
    deviceInfo: List<DeviceInfoEntry>,
    memorySummary: DeviceMemorySummary?,
    storageSummary: DeviceStorageSummary?,
    caps: DeviceCapabilitiesStrings,
) {
    CapabilityCard(
        title = caps.deviceInfoTitle,
        icon = Icons.Rounded.Info,
    ) {
        TileGrid(
            items = deviceInfo.map { entry ->
                TileItem(
                    label = localizeInfoKey(entry.key, caps),
                    value = entry.value,
                )
            },
        )

        if (memorySummary != null || storageSummary != null) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                memorySummary?.let { mem ->
                    ResourceBarReadout(
                        label = caps.memoryRamLabel,
                        percentLabel = formatPercent(mem.ramUsedFraction, caps),
                        supporting = caps.sizeOfTotal(
                            formatByteSize(mem.availableRamBytes),
                            formatByteSize(mem.totalRamBytes),
                        ),
                        progress = mem.ramUsedFraction,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    if (mem.appHeapMaxBytes > 0L) {
                        val heapFree = (mem.appHeapMaxBytes - mem.appHeapUsedBytes).coerceAtLeast(0L)
                        ResourceBarReadout(
                            label = caps.memoryHeapLabel,
                            percentLabel = formatPercent(mem.heapUsedFraction, caps),
                            supporting = caps.sizeOfTotal(
                                formatByteSize(heapFree),
                                formatByteSize(mem.appHeapMaxBytes),
                            ),
                            progress = mem.heapUsedFraction,
                            color = MaterialTheme.colorScheme.secondary,
                        )
                    }
                    if (mem.isLowRamDevice) {
                        CapabilityPill(
                            text = caps.lowRamWarning,
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        )
                    }
                }
                storageSummary?.let { st ->
                    ResourceBarReadout(
                        label = caps.storageUsedLabel,
                        percentLabel = formatPercent(st.usedFraction, caps),
                        supporting = caps.sizeOfTotal(
                            formatByteSize(st.availableBytes),
                            formatByteSize(st.totalBytes),
                        ),
                        progress = st.usedFraction,
                        color = MaterialTheme.colorScheme.tertiary,
                    )
                }
            }
        }
    }
}

@Composable
private fun ResourceBarReadout(
    label: String,
    percentLabel: String,
    supporting: String,
    progress: Float,
    color: Color,
) {
    val clamped = progress.coerceIn(0f, 1f).let { if (it > 0f && it < 0.01f) 0.01f else it }
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CpText(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )
            CpText(
                text = percentLabel,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        LinearProgressIndicator(
            progress = { clamped },
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(CircleShape),
            color = color,
            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        )
        CpText(
            text = supporting,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun CapabilityReportCard(
    snapshot: DeviceCapabilitiesSnapshot,
    signalPath: AudioSignalPath,
    outputRoutes: List<AudioOutputDevice>,
    caps: DeviceCapabilitiesStrings,
) {
    val clipboard = LocalClipboardManager.current
    var showPreview by remember { mutableStateOf(false) }

    val reportText = remember(snapshot, signalPath, outputRoutes) {
        formatDeviceCapabilitiesReport(snapshot, signalPath, outputRoutes)
    }

    CapabilityCard(
        title = caps.reportTitle,
        icon = Icons.Rounded.Assessment,
    ) {
        CpText(
            text = caps.reportDescription,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 3,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Button(
                onClick = {
                    clipboard.setText(AnnotatedString(reportText))
                    UiEvents.notify(caps.reportCopied)
                },
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier.weight(1f),
            ) {
                Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                CpText(caps.reportCopy, maxLines = 1)
            }
            OutlinedButton(
                onClick = { showPreview = !showPreview },
                shapes = ButtonDefaults.shapes(),
                modifier = Modifier.weight(1f),
            ) {
                Icon(
                    imageVector = if (showPreview) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(6.dp))
                CpText(
                    if (showPreview) caps.reportPreviewToggleHide else caps.reportPreviewToggleShow,
                    maxLines = 1,
                )
            }
        }
        AnimatedVisibility(
            visible = showPreview,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically(),
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = cpCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                SelectionContainer {
                    Text(
                        text = reportText,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .padding(12.dp)
                            .heightIn(max = 280.dp)
                            .horizontalScroll(rememberScrollState()),
                    )
                }
            }
        }
    }
}

// ======================== Reusable M3E Building Blocks ========================

@Composable
private fun CapabilityCard(
    title: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = cpCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(
                    modifier = Modifier.size(40.dp),
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
                CpText(
                    text = title,
                    style = Type.titleMediumEmphasized,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .weight(1f)
                        .semantics { heading() },
                    maxLines = 2,
                )
                trailing?.invoke()
            }
            content()
        }
    }
}

@Composable
private fun HeroMetricTile(
    value: String,
    label: String,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .fillMaxHeight()
            .defaultMinSize(minHeight = 76.dp),
        shape = cpCornerShape(18.dp),
        color = containerColor,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            CpText(
                text = value,
                style = Type.titleLargeEmphasized,
                color = contentColor,
                maxLines = 1,
            )
            Spacer(Modifier.height(2.dp))
            CpText(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = contentColor.copy(alpha = 0.78f),
                maxLines = 2,
                textAlign = TextAlign.Center,
            )
        }
    }
}

private data class TileItem(
    val label: String,
    val value: String,
    val supporting: String? = null,
)

@Composable
private fun TileGrid(items: List<TileItem>) {
    val rows = items.chunked(2)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        rows.forEach { rowItems ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                rowItems.forEach { item ->
                    InfoTile(
                        label = item.label,
                        value = item.value,
                        supporting = item.supporting,
                        modifier = Modifier.weight(1f),
                    )
                }
                if (rowItems.size == 1) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun InfoTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    supporting: String? = null,
    icon: ImageVector? = null,
) {
    Surface(
        modifier = modifier
            .fillMaxHeight()
            .defaultMinSize(minHeight = 78.dp),
        shape = cpCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                icon?.let {
                    Icon(
                        imageVector = it,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(15.dp),
                    )
                }
                CpText(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                )
            }
            CpText(
                text = value,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
            )
            supporting?.let {
                CpText(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                )
            }
        }
    }
}

@Composable
private fun CapabilityPill(
    text: String,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerHighest,
    contentColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    compact: Boolean = false,
) {
    Surface(
        shape = CircleShape,
        color = containerColor,
    ) {
        CpText(
            text = text,
            style = if (compact) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            color = contentColor,
            maxLines = 1,
            modifier = Modifier.padding(
                horizontal = if (compact) 8.dp else 10.dp,
                vertical = if (compact) 4.dp else 6.dp,
            ),
        )
    }
}

@Composable
private fun SectionSubHeader(title: String) {
    CpText(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.semantics { heading() },
    )
}

// ======================== Helpers ========================

private fun resolveDecoderSummary(
    sourceCodec: String?,
    snapshot: DeviceCapabilitiesSnapshot,
    caps: DeviceCapabilitiesStrings,
): Pair<String, Color> {
    if (sourceCodec.isNullOrBlank()) {
        return caps.decoderUnknown to Color(0xFF8892A0)
    }
    val upper = sourceCodec.uppercase()
    val matchedFormat = snapshot.formatSupport.firstOrNull { fmt ->
        upper.contains(fmt.label.uppercase()) || fmt.label.uppercase().contains(upper)
    }
    if (matchedFormat != null) {
        val tierTag = when (matchedFormat.tier) {
            DecoderSupportTier.HARDWARE -> caps.tierHardware
            DecoderSupportTier.SOFTWARE_PLATFORM -> caps.tierPlatformSw
            DecoderSupportTier.SOFTWARE_ENGINE -> caps.tierEngineSw
            DecoderSupportTier.SOFTWARE_EXTENSION -> caps.tierExtensionSw
            DecoderSupportTier.UNSUPPORTED -> caps.tierUnsupported
        }
        val names = matchedFormat.decoderNames.take(2).joinToString(", ")
        val text = if (names.isNotBlank()) "$tierTag · $names" else tierTag
        val color = when (matchedFormat.tier) {
            DecoderSupportTier.HARDWARE -> Color(0xFF2E7D32)
            DecoderSupportTier.SOFTWARE_PLATFORM,
            DecoderSupportTier.SOFTWARE_ENGINE,
            -> Color(0xFF1565C0)
            DecoderSupportTier.SOFTWARE_EXTENSION -> Color(0xFFEF6C00)
            DecoderSupportTier.UNSUPPORTED -> Color(0xFFC62828)
        }
        return text to color
    }
    return sourceCodec to Color(0xFF546E7A)
}

private fun localizeInfoKey(key: String, caps: DeviceCapabilitiesStrings): String = when (key) {
    "manufacturer" -> caps.keyManufacturer
    "model" -> caps.keyModel
    "brand" -> caps.keyBrand
    "device" -> caps.keyDevice
    "os_version" -> caps.keyOsVersion
    "sdk_version" -> caps.keySdkVersion
    "hardware" -> caps.keyHardware
    "abi" -> caps.keyAbi
    "cpu_cores" -> caps.keyCpuCores
    "runtime" -> caps.keyRuntime
    else -> key
}

private fun outputDeviceIcon(type: AudioOutputDeviceType): ImageVector = when (type) {
    AudioOutputDeviceType.USB_DAC -> Icons.Rounded.Usb
    AudioOutputDeviceType.BLUETOOTH_HEADPHONES,
    AudioOutputDeviceType.BLUETOOTH_LE_AUDIO,
    AudioOutputDeviceType.BLUETOOTH_SCO,
    -> Icons.Rounded.Bluetooth
    AudioOutputDeviceType.BLUETOOTH_SPEAKER,
    AudioOutputDeviceType.BUILTIN_SPEAKER,
    -> Icons.Rounded.Speaker
    AudioOutputDeviceType.WIRED_HEADSET,
    AudioOutputDeviceType.LINE_OUT,
    -> Icons.Rounded.Headphones
    AudioOutputDeviceType.CAR_AUDIO -> Icons.Rounded.DirectionsCar
    AudioOutputDeviceType.HDMI_OR_DP -> Icons.Rounded.Tv
    AudioOutputDeviceType.UNKNOWN -> Icons.Rounded.Speaker
}

private fun formatSampleRateKhz(hz: Int): String {
    if (hz <= 0) return "$hz Hz"
    return if (hz % 1000 == 0) {
        "${hz / 1000} kHz"
    } else {
        val tenths = ((hz / 100.0).roundToInt()) / 10.0
        "$tenths kHz"
    }
}

private fun formatGainDb(db: Float): String {
    val tenths = (db * 10f).roundToInt()
    val sign = if (tenths > 0) "+" else if (tenths < 0) "-" else ""
    val absTenths = abs(tenths)
    return "$sign${absTenths / 10}.${absTenths % 10} dB"
}

private fun formatPercent(fraction: Float, caps: DeviceCapabilitiesStrings): String {
    val pct = fraction * 100f
    return when {
        fraction <= 0f -> "0%"
        pct < 1f -> caps.lessThanOnePercent
        else -> "${pct.roundToInt()}%"
    }
}

private fun formatByteSize(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val kb = 1024.0
    val mb = kb * 1024.0
    val gb = mb * 1024.0
    return when {
        bytes >= gb -> {
            val v = (bytes / gb * 10.0).roundToInt() / 10.0
            "$v GB"
        }
        bytes >= mb -> {
            val v = (bytes / mb * 10.0).roundToInt() / 10.0
            "$v MB"
        }
        bytes >= kb -> "${(bytes / kb).roundToInt()} KB"
        else -> "$bytes B"
    }
}
