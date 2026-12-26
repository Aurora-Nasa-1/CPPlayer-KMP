package cp.player.app.ui.component

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import cp.player.app.i18n.cpStrings
import cp.player.core.music.TrackSummary
import cp.player.core.spectrum.RealtimeSpectrumSnapshot
import cp.player.core.spectrum.fetchRealtimeSpectrumSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

/**
 * 实时双通道 FFT 频谱弹窗（精简示波器/RTA 风格，桌面端与手机端自适应）。
 *
 * 支持：
 * - 原始/重采样、处理前/最终、单通道查看与同轴叠加对比
 * - 频率区间硬件级放大（快捷频段预设、滚轮/按钮缩放与视窗平移）
 * - 可折叠残差差异示波器（Δ = OUT − SRC，手机端默认折叠，桌面端默认展开）
 * - 曲线 / 柱状双视图、Peak Hold 峰值保持、LOG/LIN 频率轴、响应速度与冻结帧
 */
@Composable
fun RealtimeSpectrumDialog(
    track: TrackSummary?,
    onDismiss: () -> Unit,
) {
    val s = cpStrings()
    val isZh = s.player.songInfo == "歌曲信息"
    val colors = MaterialTheme.colorScheme

    var viewMode by remember { mutableStateOf(RealtimeViewMode.CompareFinal) }
    var renderStyle by remember { mutableStateOf(RealtimeRenderStyle.Curve) }
    var logScale by remember { mutableStateOf(true) }
    var smoothing by remember { mutableStateOf(SmoothingSpeed.Medium) }
    var frozen by remember { mutableStateOf(false) }

    // 缩放视窗状态：zoomMaxHz == 0 表示自动全频段
    var zoomMinHz by remember { mutableFloatStateOf(0f) }
    var zoomMaxHz by remember { mutableFloatStateOf(0f) }
    var showDiffOverride by remember { mutableStateOf<Boolean?>(null) }
    var diffScale by remember { mutableStateOf(DiffScale.Standard) }

    var latestSnapshot by remember { mutableStateOf<RealtimeSpectrumSnapshot?>(null) }
    var engineUnsupported by remember { mutableStateOf(false) }
    var smoothReal by remember { mutableStateOf(FloatArray(RT_BIN_COUNT) { RT_MIN_DB }) }
    var smoothOut by remember { mutableStateOf(FloatArray(RT_BIN_COUNT) { RT_MIN_DB }) }
    var peakReal by remember { mutableStateOf(FloatArray(RT_BIN_COUNT) { RT_MIN_DB }) }
    var peakOut by remember { mutableStateOf(FloatArray(RT_BIN_COUNT) { RT_MIN_DB }) }

    var cursorX by remember { mutableFloatStateOf(0.52f) }
    var resetPeakTick by remember { mutableStateOf(0) }

    val fullMinHz = if (logScale) 20f else 0f
    val fullMaxHz = (latestSnapshot?.displayMaxHz ?: 22_050f).coerceAtLeast(1000f)
    val isZoomed = zoomMaxHz > zoomMinHz + 50f
    val effectiveMinHz = if (isZoomed) zoomMinHz.coerceIn(fullMinHz, fullMaxHz - MIN_ZOOM_SPAN_HZ) else fullMinHz
    val effectiveMaxHz = if (isZoomed) zoomMaxHz.coerceIn(effectiveMinHz + MIN_ZOOM_SPAN_HZ, fullMaxHz) else fullMaxHz

    fun resetPeak() {
        peakReal = FloatArray(RT_BIN_COUNT) { RT_MIN_DB }
        peakOut = FloatArray(RT_BIN_COUNT) { RT_MIN_DB }
    }

    fun applyZoom(newMin: Float, newMax: Float) {
        val lo = newMin.coerceIn(fullMinHz, fullMaxHz - MIN_ZOOM_SPAN_HZ)
        val hi = newMax.coerceIn(lo + MIN_ZOOM_SPAN_HZ, fullMaxHz)
        if (hi - lo >= (fullMaxHz - fullMinHz) * 0.96f) {
            zoomMinHz = 0f
            zoomMaxHz = 0f
        } else {
            zoomMinHz = lo
            zoomMaxHz = hi
        }
        resetPeak()
    }

    fun zoomAround(centerFrac: Float, factor: Float) {
        val centerHz = rtFreqAt(centerFrac, effectiveMinHz, effectiveMaxHz, logScale)
        if (logScale) {
            val lo = ln(effectiveMinHz.coerceAtLeast(1f))
            val hi = ln(effectiveMaxHz.coerceAtLeast(2f))
            val c = ln(centerHz.coerceAtLeast(1f))
            val newHalf = (hi - lo) * 0.5f * factor
            applyZoom(kotlin.math.exp(c - newHalf), kotlin.math.exp(c + newHalf))
        } else {
            val half = (effectiveMaxHz - effectiveMinHz) * 0.5f * factor
            applyZoom(centerHz - half, centerHz + half)
        }
    }

    LaunchedEffect(resetPeakTick) {
        if (resetPeakTick > 0) resetPeak()
    }

    LaunchedEffect(zoomMinHz, zoomMaxHz, logScale) {
        resetPeak()
    }

    LaunchedEffect(viewMode, logScale, frozen, smoothing, zoomMinHz, zoomMaxHz) {
        var nullStreak = 0
        while (true) {
            if (!frozen) {
                val reqMin = if (zoomMaxHz > zoomMinHz + 50f) zoomMinHz else 0f
                val reqMax = if (zoomMaxHz > zoomMinHz + 50f) zoomMaxHz else 0f
                val snap = withContext(Dispatchers.Default) {
                    fetchRealtimeSpectrumSnapshot(
                        logScale = logScale,
                        binCount = RT_BIN_COUNT,
                        minHz = reqMin,
                        maxHz = reqMax,
                    )
                }
                if (snap == null) {
                    nullStreak++
                    if (nullStreak >= 6) {
                        engineUnsupported = true
                    }
                } else {
                    nullStreak = 0
                    engineUnsupported = false
                    latestSnapshot = snap

                    val src = if ((viewMode == RealtimeViewMode.CompareFinal || viewMode == RealtimeViewMode.FinalOnly) && snap.preDspBinsDb.size == RT_BIN_COUNT) {
                        snap.preDspBinsDb
                    } else {
                        snap.sourceBinsDb
                    }
                    val out = if ((viewMode == RealtimeViewMode.CompareFinal || viewMode == RealtimeViewMode.FinalOnly) && snap.finalBinsDb.size == RT_BIN_COUNT) {
                        snap.finalBinsDb
                    } else {
                        snap.outputBinsDb
                    }
                    if (src.size == RT_BIN_COUNT && out.size == RT_BIN_COUNT) {
                        val nextReal = smoothReal.copyOf()
                        val nextOut = smoothOut.copyOf()
                        val nextPeakReal = peakReal.copyOf()
                        val nextPeakOut = peakOut.copyOf()
                        for (i in 0 until RT_BIN_COUNT) {
                            val targetR = src[i].coerceIn(RT_MIN_DB, RT_MAX_DB)
                            val alphaR = if (targetR > nextReal[i]) smoothing.attack else smoothing.release
                            nextReal[i] += (targetR - nextReal[i]) * alphaR
                            if (nextReal[i] >= nextPeakReal[i]) {
                                nextPeakReal[i] = nextReal[i]
                            } else {
                                nextPeakReal[i] = max(RT_MIN_DB, nextPeakReal[i] - smoothing.peakDecayDb)
                            }

                            val targetO = out[i].coerceIn(RT_MIN_DB, RT_MAX_DB)
                            val alphaO = if (targetO > nextOut[i]) smoothing.attack else smoothing.release
                            nextOut[i] += (targetO - nextOut[i]) * alphaO
                            if (nextOut[i] >= nextPeakOut[i]) {
                                nextPeakOut[i] = nextOut[i]
                            } else {
                                nextPeakOut[i] = max(RT_MIN_DB, nextPeakOut[i] - smoothing.peakDecayDb)
                            }
                        }
                        smoothReal = nextReal
                        smoothOut = nextOut
                        peakReal = nextPeakReal
                        peakOut = nextPeakOut
                    }
                }
            }
            delay(33L) // ~30 fps
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            val compact = maxWidth < 580.dp
            val showDiffPanel = showDiffOverride ?: !compact

            Surface(
                modifier = Modifier
                    .widthIn(max = 780.dp)
                    .fillMaxWidth()
                    .heightIn(max = 820.dp),
                shape = RoundedCornerShape(if (compact) 20.dp else 24.dp),
                color = colors.surfaceContainerHigh,
                tonalElevation = 8.dp,
            ) {
                RealtimeSpectrumContent(
                    isZh = isZh,
                    closeLabel = s.common.close,
                    track = track,
                    snapshot = latestSnapshot,
                    engineUnsupported = engineUnsupported,
                    compact = compact,
                    viewMode = viewMode,
                    onSelectViewMode = {
                        viewMode = it
                        resetPeak()
                    },
                    renderStyle = renderStyle,
                    onToggleRenderStyle = {
                        renderStyle = if (renderStyle == RealtimeRenderStyle.Curve) {
                            RealtimeRenderStyle.Bars
                        } else {
                            RealtimeRenderStyle.Curve
                        }
                    },
                    logScale = logScale,
                    onToggleLogScale = { logScale = !logScale },
                    smoothing = smoothing,
                    onCycleSmoothing = {
                        smoothing = when (smoothing) {
                            SmoothingSpeed.Fast -> SmoothingSpeed.Medium
                            SmoothingSpeed.Medium -> SmoothingSpeed.Slow
                            SmoothingSpeed.Slow -> SmoothingSpeed.Fast
                        }
                    },
                    frozen = frozen,
                    onToggleFrozen = { frozen = !frozen },
                    onResetPeak = { resetPeakTick++ },
                    showDiffPanel = showDiffPanel,
                    onToggleDiffPanel = { showDiffOverride = !showDiffPanel },
                    diffScale = diffScale,
                    onCycleDiffScale = {
                        diffScale = when (diffScale) {
                            DiffScale.Fine -> DiffScale.Standard
                            DiffScale.Standard -> DiffScale.Wide
                            DiffScale.Wide -> DiffScale.Fine
                        }
                    },
                    fullMinHz = fullMinHz,
                    fullMaxHz = fullMaxHz,
                    effectiveMinHz = effectiveMinHz,
                    effectiveMaxHz = effectiveMaxHz,
                    isZoomed = isZoomed,
                    onApplyZoom = ::applyZoom,
                    onResetZoom = {
                        zoomMinHz = 0f
                        zoomMaxHz = 0f
                    },
                    onZoomAroundCursor = { factor -> zoomAround(cursorX, factor) },
                    realBins = smoothReal,
                    outBins = smoothOut,
                    peakReal = peakReal,
                    peakOut = peakOut,
                    cursorX = cursorX,
                    onCursorMove = { cursorX = it },
                    onDismiss = onDismiss,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RealtimeSpectrumContent(
    isZh: Boolean,
    closeLabel: String,
    track: TrackSummary?,
    snapshot: RealtimeSpectrumSnapshot?,
    engineUnsupported: Boolean,
    compact: Boolean,
    viewMode: RealtimeViewMode,
    onSelectViewMode: (RealtimeViewMode) -> Unit,
    renderStyle: RealtimeRenderStyle,
    onToggleRenderStyle: () -> Unit,
    logScale: Boolean,
    onToggleLogScale: () -> Unit,
    smoothing: SmoothingSpeed,
    onCycleSmoothing: () -> Unit,
    frozen: Boolean,
    onToggleFrozen: () -> Unit,
    onResetPeak: () -> Unit,
    showDiffPanel: Boolean,
    onToggleDiffPanel: () -> Unit,
    diffScale: DiffScale,
    onCycleDiffScale: () -> Unit,
    fullMinHz: Float,
    fullMaxHz: Float,
    effectiveMinHz: Float,
    effectiveMaxHz: Float,
    isZoomed: Boolean,
    onApplyZoom: (Float, Float) -> Unit,
    onResetZoom: () -> Unit,
    onZoomAroundCursor: (Float) -> Unit,
    realBins: FloatArray,
    outBins: FloatArray,
    peakReal: FloatArray,
    peakOut: FloatArray,
    cursorX: Float,
    onCursorMove: (Float) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val isCompare = viewMode == RealtimeViewMode.CompareResample || viewMode == RealtimeViewMode.CompareFinal
    val rightIsFinal = viewMode == RealtimeViewMode.CompareFinal || viewMode == RealtimeViewMode.FinalOnly
    val spacing = if (compact) 8.dp else 10.dp

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(
                horizontal = if (compact) 12.dp else 16.dp,
                vertical = if (compact) 10.dp else 14.dp,
            ),
        verticalArrangement = Arrangement.spacedBy(spacing),
    ) {
        // 顶部标题栏：标题 + 状态徽标 + 副标题（含直通/重采样状态）+ 精简操作按钮
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 10.dp),
        ) {
            if (!compact) {
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(colors.primary.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.GraphicEq,
                        contentDescription = null,
                        tint = colors.primary,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = if (isZh) "实时频谱" else "Live Spectrum",
                        style = if (compact) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val isLive = snapshot?.active == true && !frozen
                    val badgeColor = when {
                        engineUnsupported -> Color(0xFFD94A4A)
                        frozen -> Color(0xFFF59E0B)
                        isLive -> Color(0xFF10B981)
                        else -> colors.onSurfaceVariant
                    }
                    val badgeText = when {
                        engineUnsupported -> if (isZh) "未连接" else "N/A"
                        frozen -> if (isZh) "冻结" else "HOLD"
                        isLive -> "LIVE"
                        else -> "IDLE"
                    }
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(badgeColor.copy(alpha = 0.14f))
                            .border(0.8.dp, badgeColor.copy(alpha = 0.45f), RoundedCornerShape(50))
                            .padding(horizontal = 6.dp, vertical = 1.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Box(Modifier.size(5.dp).clip(CircleShape).background(badgeColor))
                        Text(
                            text = badgeText,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                            color = badgeColor,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
                val trackLabel = track?.let {
                    listOf(it.name, it.artist).filter { part -> part.isNotBlank() }.joinToString(" · ")
                }.orEmpty()
                val statusTag = when {
                    snapshot == null -> ""
                    snapshot.isResampling -> if (compact) {
                        resamplerAlgoLabel(snapshot.resamplerAlgo)
                    } else if (isZh) {
                        "重采样 · ${resamplerAlgoLabel(snapshot.resamplerAlgo)}"
                    } else {
                        "Resampling · ${resamplerAlgoLabel(snapshot.resamplerAlgo)}"
                    }
                    else -> if (isZh) "直通" else "Direct"
                }
                if (trackLabel.isNotBlank() || statusTag.isNotBlank()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (trackLabel.isNotBlank()) {
                            Text(
                                text = trackLabel,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                        }
                        if (statusTag.isNotBlank()) {
                            Text(
                                text = if (trackLabel.isNotBlank()) "· $statusTag" else statusTag,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Medium,
                                color = if (snapshot?.isResampling == true) ResampledColor else colors.onSurfaceVariant.copy(alpha = 0.78f),
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }
            }

            val iconBtnSize = if (compact) 32.dp else 36.dp
            val iconSize = if (compact) 18.dp else 20.dp
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onToggleFrozen, modifier = Modifier.size(iconBtnSize)) {
                    Icon(
                        imageVector = if (frozen) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                        contentDescription = if (frozen) {
                            if (isZh) "恢复" else "Resume"
                        } else {
                            if (isZh) "冻结" else "Hold"
                        },
                        tint = if (frozen) Color(0xFFF59E0B) else colors.onSurfaceVariant,
                        modifier = Modifier.size(iconSize),
                    )
                }
                IconButton(onClick = onResetPeak, modifier = Modifier.size(iconBtnSize)) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = if (isZh) "重置峰值" else "Reset Peak",
                        tint = colors.onSurfaceVariant,
                        modifier = Modifier.size(iconSize),
                    )
                }
                IconButton(onClick = onDismiss, modifier = Modifier.size(iconBtnSize)) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = closeLabel,
                        tint = colors.onSurfaceVariant,
                        modifier = Modifier.size(iconSize),
                    )
                }
            }
        }

        // 信号模式切换 + 显示控制（宽屏单行，手机端两层避免挤压截断）
        val modeOptions = listOf(
            if (isZh) "源/重采样" else "Src/Res",
            if (isZh) "前/最终" else "Pre/Final",
            if (isZh) "仅源" else "Src",
            if (isZh) "仅最终" else "Final",
        )
        val selectedModeIndex = when (viewMode) {
            RealtimeViewMode.CompareResample -> 0
            RealtimeViewMode.CompareFinal -> 1
            RealtimeViewMode.RealOnly -> 2
            RealtimeViewMode.FinalOnly -> 3
        }
        val onModeSelect: (Int) -> Unit = { idx ->
            onSelectViewMode(
                when (idx) {
                    0 -> RealtimeViewMode.CompareResample
                    1 -> RealtimeViewMode.CompareFinal
                    2 -> RealtimeViewMode.RealOnly
                    else -> RealtimeViewMode.FinalOnly
                },
            )
        }

        val togglePills: @Composable () -> Unit = {
            RtFilterPill(
                text = if (isZh) "差异 Δ" else "Diff Δ",
                active = showDiffPanel && isCompare,
                enabled = isCompare,
                compact = compact,
                onClick = onToggleDiffPanel,
            )
            RtFilterPill(
                text = if (renderStyle == RealtimeRenderStyle.Curve) {
                    if (isZh) "曲线" else "RTA"
                } else {
                    if (isZh) "柱状" else "Bars"
                },
                active = renderStyle == RealtimeRenderStyle.Bars,
                compact = compact,
                onClick = onToggleRenderStyle,
            )
            RtFilterPill(
                text = if (logScale) "LOG" else "LIN",
                active = logScale,
                compact = compact,
                onClick = onToggleLogScale,
            )
            RtFilterPill(
                text = when (smoothing) {
                    SmoothingSpeed.Fast -> if (isZh) "快" else "Fast"
                    SmoothingSpeed.Medium -> if (isZh) "中" else "Mid"
                    SmoothingSpeed.Slow -> if (isZh) "慢" else "Slow"
                },
                active = smoothing != SmoothingSpeed.Medium,
                compact = compact,
                onClick = onCycleSmoothing,
            )
        }

        if (compact) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                RtSegmentedPill(
                    options = modeOptions,
                    selectedIndex = selectedModeIndex,
                    onSelect = onModeSelect,
                    compact = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    togglePills()
                }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                RtSegmentedPill(
                    options = modeOptions,
                    selectedIndex = selectedModeIndex,
                    onSelect = onModeSelect,
                    modifier = Modifier.weight(1f),
                )
                togglePills()
            }
        }

        // 频段预设 + 缩放按钮条（预设区 weight(1f) 避免挤压右侧按钮）
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            FlowRow(
                modifier = Modifier.weight(1f),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                RtFilterPill(
                    text = if (isZh) "全频" else "Full",
                    active = !isZoomed,
                    compact = compact,
                    onClick = onResetZoom,
                )
                RtFilterPill(
                    text = if (isZh) "低频" else "Bass",
                    active = isZoomed && effectiveMaxHz <= 600f,
                    compact = compact,
                    onClick = { onApplyZoom(fullMinHz, min(500f, fullMaxHz)) },
                )
                RtFilterPill(
                    text = if (isZh) "高频" else "High",
                    active = isZoomed && effectiveMinHz >= 9000f && effectiveMaxHz <= 26_000f,
                    compact = compact,
                    onClick = { onApplyZoom(10_000f, min(25_000f, fullMaxHz)) },
                )
                val nyq = snapshot?.sourceNyquistHz ?: 22_050f
                RtFilterPill(
                    text = if (isZh) "过渡带" else "Edge",
                    active = isZoomed && effectiveMinHz >= nyq * 0.72f && effectiveMaxHz <= nyq * 1.4f,
                    compact = compact,
                    onClick = { onApplyZoom(nyq * 0.80f, min(fullMaxHz, nyq * 1.25f)) },
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(1.dp),
            ) {
                val zoomBtnSize = if (compact) 28.dp else 30.dp
                IconButton(
                    onClick = { onZoomAroundCursor(1.6f) },
                    modifier = Modifier.size(zoomBtnSize),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Remove,
                        contentDescription = if (isZh) "缩小" else "Zoom out",
                        modifier = Modifier.size(17.dp),
                    )
                }
                IconButton(
                    onClick = { onZoomAroundCursor(0.55f) },
                    modifier = Modifier.size(zoomBtnSize),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = if (isZh) "放大" else "Zoom in",
                        modifier = Modifier.size(17.dp),
                    )
                }
                if (isZoomed) {
                    IconButton(
                        onClick = onResetZoom,
                        modifier = Modifier.size(zoomBtnSize),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.RestartAlt,
                            contentDescription = if (isZh) "还原缩放" else "Reset zoom",
                            modifier = Modifier.size(17.dp),
                        )
                    }
                }
            }
        }

        // 主频谱示波器画布
        RealtimeSpectrumCanvas(
            isZh = isZh,
            snapshot = snapshot,
            engineUnsupported = engineUnsupported,
            viewMode = viewMode,
            renderStyle = renderStyle,
            logScale = logScale,
            minHz = effectiveMinHz,
            maxHz = effectiveMaxHz,
            realBins = realBins,
            outBins = outBins,
            peakReal = peakReal,
            peakOut = peakOut,
            cursorX = cursorX,
            onCursorMove = onCursorMove,
            onWheelZoom = onZoomAroundCursor,
            compact = compact,
        )

        // 放大状态下的视窗平移滑块
        AnimatedVisibility(visible = isZoomed) {
            val span = (effectiveMaxHz - effectiveMinHz).coerceAtLeast(MIN_ZOOM_SPAN_HZ)
            val maxStart = (fullMaxHz - span).coerceAtLeast(fullMinHz + 1f)
            val sliderVal = ((effectiveMinHz - fullMinHz) / (maxStart - fullMinHz).coerceAtLeast(1f)).coerceIn(0f, 1f)
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = if (isZh) "视窗" else "Pan",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false,
                )
                Slider(
                    value = sliderVal,
                    onValueChange = { t ->
                        val newStart = fullMinHz + t * (maxStart - fullMinHz)
                        onApplyZoom(newStart, newStart + span)
                    },
                    modifier = Modifier.weight(1f).height(20.dp),
                    colors = SliderDefaults.colors(
                        thumbColor = colors.primary,
                        activeTrackColor = colors.primary,
                    ),
                )
                Text(
                    text = "${rtFormatFreq(effectiveMinHz).replace(" ", "")}–${rtFormatFreq(effectiveMaxHz).replace(" ", "")}",
                    fontSize = 9.5.sp,
                    fontFamily = FontFamily.Monospace,
                    color = colors.primary,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }

        // 可折叠残差差异示波器（仅在对比模式下显示）
        AnimatedVisibility(visible = showDiffPanel && isCompare) {
            RealtimeDiffScope(
                isZh = isZh,
                viewMode = viewMode,
                minHz = effectiveMinHz,
                maxHz = effectiveMaxHz,
                logScale = logScale,
                realBins = realBins,
                outBins = outBins,
                diffScale = diffScale,
                onCycleScale = onCycleDiffScale,
                cursorX = cursorX,
                onCursorMove = onCursorMove,
                compact = compact,
            )
        }

        // 精简信号遥测卡（单通道模式仅展示对应信号）
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 10.dp),
        ) {
            if (isCompare || viewMode == RealtimeViewMode.RealOnly) {
                val leftTitle = if (viewMode == RealtimeViewMode.CompareFinal) {
                    if (compact) "PRE" else if (isZh) "处理前 (PRE)" else "Pre-DSP (PRE)"
                } else {
                    if (compact) "SRC" else if (isZh) "真实源 (SRC)" else "Source (SRC)"
                }
                SignalTelemetryCard(
                    title = leftTitle,
                    accent = RealColor,
                    sampleRateHz = snapshot?.sourceSampleRateHz ?: 0,
                    bitDepth = snapshot?.bitDepth ?: 0,
                    channels = snapshot?.channels ?: 0,
                    peakDb = snapshot?.sourcePeakDb ?: RT_MIN_DB,
                    rmsDb = snapshot?.sourceRmsDb ?: RT_MIN_DB,
                    cutoffHz = snapshot?.sourceCutoffHz ?: 0f,
                    isZh = isZh,
                    compact = compact,
                    modifier = Modifier.weight(1f),
                )
            }
            if (isCompare || viewMode == RealtimeViewMode.FinalOnly) {
                val rightTitle = if (rightIsFinal) {
                    if (compact) "FINAL" else if (isZh) "最终输出 (FINAL)" else "Final (FINAL)"
                } else {
                    if (compact) "OUT" else if (isZh) "重采样输出 (OUT)" else "Output (OUT)"
                }
                SignalTelemetryCard(
                    title = rightTitle,
                    accent = ResampledColor,
                    sampleRateHz = snapshot?.outputSampleRateHz ?: 0,
                    bitDepth = snapshot?.bitDepth ?: 0,
                    channels = snapshot?.channels ?: 0,
                    peakDb = if (rightIsFinal) (snapshot?.finalPeakDb ?: RT_MIN_DB) else (snapshot?.outputPeakDb ?: RT_MIN_DB),
                    rmsDb = if (rightIsFinal) (snapshot?.finalRmsDb ?: RT_MIN_DB) else (snapshot?.outputRmsDb ?: RT_MIN_DB),
                    cutoffHz = if (rightIsFinal) (snapshot?.finalCutoffHz ?: 0f) else (snapshot?.outputCutoffHz ?: 0f),
                    isZh = isZh,
                    compact = compact,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        // 精简底部技术规格单行摘要
        Text(
            text = "FFT ${snapshot?.fftSize ?: 2048} · $RT_BIN_COUNT bins · 30 Hz",
            fontSize = 9.5.sp,
            fontFamily = FontFamily.Monospace,
            color = colors.onSurfaceVariant.copy(alpha = 0.65f),
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.align(Alignment.End),
        )
    }
}
