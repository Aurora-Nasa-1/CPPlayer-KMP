package cp.player.app.ui.component

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import cp.player.app.i18n.cpStrings
import cp.player.app.ui.theme.cpSheetInnerSurface
import cp.player.core.music.TrackSummary
import cp.player.core.spectrum.RealtimeSpectrumSnapshot
import cp.player.core.spectrum.fetchRealtimeSpectrumSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

private const val RT_MIN_DB = -102f
private const val RT_MAX_DB = 0f
private const val RT_DB_SPAN = RT_MAX_DB - RT_MIN_DB
private const val RT_BIN_COUNT = 192
private const val MIN_ZOOM_SPAN_HZ = 200f

private val RealColor = Color(0xFF38BDF8)       // 青蓝：真实源信号（重采样前）
private val ResampledColor = Color(0xFF34D399)  // 翠绿：重采样后输出
private val DiffNegColor = Color(0xFFFB7185)    // 珊瑚红：OUT < SRC
private val ScopeBackground = Color(0xFF060A10) // 深空示波器底色
private val PeakHoldRealColor = Color(0xFF7DD3FC).copy(alpha = 0.55f)
private val PeakHoldOutColor = Color(0xFF6EE7B7).copy(alpha = 0.55f)

private enum class RealtimeViewMode {
    CompareResample, // 原始源 (SRC) vs 重采样后 (RES)
    CompareFinal,    // 处理前 (PRE-DSP) vs 最终输出 (FINAL, 同帧零延迟)
    RealOnly,        // 仅原始源 (SRC)
    FinalOnly,       // 仅最终输出 (FINAL)
}

private enum class RealtimeRenderStyle {
    Curve,
    Bars,
}

private enum class SmoothingSpeed(val attack: Float, val release: Float, val peakDecayDb: Float) {
    Fast(0.75f, 0.35f, 0.55f),
    Medium(0.50f, 0.18f, 0.28f),
    Slow(0.30f, 0.08f, 0.12f),
}

private enum class DiffScale(val halfSpanDb: Float, val label: String) {
    Fine(3f, "±3 dB"),
    Standard(12f, "±12 dB"),
    Wide(36f, "±36 dB"),
}

/**
 * 实时双通道 FFT 频谱分析仪弹窗（专业示波器/RTA 风格）。
 *
 * 支持：
 * - 真实源信号（重采样前）/ 重采样后输出信号 / 同轴精确叠加对比
 * - 频率区间硬件级放大（Rust FFT 原生切片插值）、快捷频段预设（低频/高频/过渡带）、滚轮缩放与视窗平移
 * - 独立残差差异示波器（Δ = OUT − SRC，可切 ±3 / ±12 / ±36 dB 灵敏度）
 * - 曲线 RTA / 柱状 LED 双视图、Peak Hold 峰值保持、LOG/LIN 频率轴、响应速度与冻结帧
 */
@OptIn(ExperimentalLayoutApi::class)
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

    // 缩放视窗状态：viewMaxHz == 0 表示自动全频段
    var zoomMinHz by remember { mutableFloatStateOf(0f) }
    var zoomMaxHz by remember { mutableFloatStateOf(0f) }
    var showDiffPanel by remember { mutableStateOf(true) }
    var diffScale by remember { mutableStateOf(DiffScale.Standard) }

    var latestSnapshot by remember { mutableStateOf<RealtimeSpectrumSnapshot?>(null) }
    var engineUnsupported by remember { mutableStateOf(false) }
    var smoothReal by remember { mutableStateOf(FloatArray(RT_BIN_COUNT) { RT_MIN_DB }) }
    var smoothOut by remember { mutableStateOf(FloatArray(RT_BIN_COUNT) { RT_MIN_DB }) }
    var peakReal by remember { mutableStateOf(FloatArray(RT_BIN_COUNT) { RT_MIN_DB }) }
    var peakOut by remember { mutableStateOf(FloatArray(RT_BIN_COUNT) { RT_MIN_DB }) }

    var cursorX by remember { mutableFloatStateOf(0.52f) }
    var resetPeakTick by remember { mutableStateOf(0) }

    val isCompare = viewMode == RealtimeViewMode.CompareResample || viewMode == RealtimeViewMode.CompareFinal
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
            val newHalf = ((hi - lo) * 0.5f * factor)
            val nLo = kotlin.math.exp(c - newHalf)
            val nHi = kotlin.math.exp(c + newHalf)
            applyZoom(nLo, nHi)
        } else {
            val half = (effectiveMaxHz - effectiveMinHz) * 0.5f * factor
            applyZoom(centerHz - half, centerHz + half)
        }
    }

    LaunchedEffect(resetPeakTick) {
        if (resetPeakTick > 0) resetPeak()
    }

    // 切换缩放或坐标轴时清零旧峰值避免错位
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
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .heightIn(max = 880.dp)
                .padding(vertical = 14.dp),
            shape = RoundedCornerShape(24.dp),
            color = colors.surfaceContainerHigh,
            tonalElevation = 8.dp,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 18.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // 顶部标题栏 + 实时状态指示灯
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(colors.primary.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.GraphicEq,
                            contentDescription = null,
                            tint = colors.primary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Column(Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = if (isZh) "实时频谱分析仪" else "Real-Time Spectrum Analyzer",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = colors.onSurface,
                                maxLines = 1,
                            )
                            val snap = latestSnapshot
                            val isLive = snap?.active == true && !frozen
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
                                    .padding(horizontal = 7.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(badgeColor),
                                )
                                Text(
                                    text = badgeText,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace,
                                    color = badgeColor,
                                )
                            }
                        }
                        if (track != null) {
                            Text(
                                text = listOf(track.name, track.artist).filter { it.isNotBlank() }.joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }

                    IconButton(onClick = { frozen = !frozen }) {
                        Icon(
                            imageVector = if (frozen) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                            contentDescription = if (frozen) {
                                if (isZh) "恢复" else "Resume"
                            } else {
                                if (isZh) "冻结" else "Hold"
                            },
                            tint = if (frozen) Color(0xFFF59E0B) else colors.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = { resetPeakTick++ }) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = if (isZh) "重置峰值" else "Reset Peak",
                            tint = colors.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = s.common.close,
                            tint = colors.onSurfaceVariant,
                        )
                    }
                }

                // 信号模式切换（对比叠加 / 真实源 / 重采样后） + 显示控制
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    RtSegmentedPill(
                        options = listOf(
                            if (isZh) "原始/重采样" else "Src/Res",
                            if (isZh) "原始/最终" else "Pre/Final",
                            if (isZh) "仅原始" else "Src",
                            if (isZh) "仅最终" else "Final",
                        ),
                        selectedIndex = when (viewMode) {
                            RealtimeViewMode.CompareResample -> 0
                            RealtimeViewMode.CompareFinal -> 1
                            RealtimeViewMode.RealOnly -> 2
                            RealtimeViewMode.FinalOnly -> 3
                        },
                        onSelect = {
                            viewMode = when (it) {
                                0 -> RealtimeViewMode.CompareResample
                                1 -> RealtimeViewMode.CompareFinal
                                2 -> RealtimeViewMode.RealOnly
                                else -> RealtimeViewMode.FinalOnly
                            }
                            resetPeak()
                        },
                        modifier = Modifier.weight(1f),
                    )
                    RtFilterPill(
                        text = if (isZh) "差异 Δ" else "Diff Δ",
                        active = showDiffPanel && isCompare,
                        enabled = isCompare,
                        onClick = { showDiffPanel = !showDiffPanel },
                    )
                    RtFilterPill(
                        text = if (renderStyle == RealtimeRenderStyle.Curve) {
                            if (isZh) "曲线" else "RTA"
                        } else {
                            if (isZh) "柱状" else "Bars"
                        },
                        active = renderStyle == RealtimeRenderStyle.Bars,
                        onClick = {
                            renderStyle = if (renderStyle == RealtimeRenderStyle.Curve) {
                                RealtimeRenderStyle.Bars
                            } else {
                                RealtimeRenderStyle.Curve
                            }
                        },
                    )
                    RtFilterPill(
                        text = if (logScale) "LOG" else "LIN",
                        active = logScale,
                        onClick = { logScale = !logScale },
                    )
                    RtFilterPill(
                        text = when (smoothing) {
                            SmoothingSpeed.Fast -> if (isZh) "快" else "Fast"
                            SmoothingSpeed.Medium -> if (isZh) "中" else "Mid"
                            SmoothingSpeed.Slow -> if (isZh) "慢" else "Slow"
                        },
                        active = smoothing != SmoothingSpeed.Medium,
                        onClick = {
                            smoothing = when (smoothing) {
                                SmoothingSpeed.Fast -> SmoothingSpeed.Medium
                                SmoothingSpeed.Medium -> SmoothingSpeed.Slow
                                SmoothingSpeed.Slow -> SmoothingSpeed.Fast
                            }
                        },
                    )
                }

                // 频段放大预设 + 缩放按钮条
                val snap = latestSnapshot
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        RtFilterPill(
                            text = if (isZh) "全频" else "Full",
                            active = !isZoomed,
                            onClick = {
                                zoomMinHz = 0f
                                zoomMaxHz = 0f
                            },
                        )
                        RtFilterPill(
                            text = if (isZh) "低频 20–500" else "Bass",
                            active = isZoomed && effectiveMaxHz <= 600f,
                            onClick = { applyZoom(fullMinHz, min(500f, fullMaxHz)) },
                        )
                        RtFilterPill(
                            text = if (isZh) "高频 10–25k" else "High",
                            active = isZoomed && effectiveMinHz >= 9000f && effectiveMaxHz <= 26_000f,
                            onClick = { applyZoom(10_000f, min(25_000f, fullMaxHz)) },
                        )
                        val nyq = snap?.sourceNyquistHz ?: 22_050f
                        RtFilterPill(
                            text = if (isZh) "过渡带" else "Edge",
                            active = isZoomed && effectiveMinHz >= nyq * 0.72f && effectiveMaxHz <= nyq * 1.4f,
                            onClick = {
                                applyZoom(nyq * 0.80f, min(fullMaxHz, nyq * 1.25f))
                            },
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        if (isZoomed) {
                            Text(
                                text = "${rtFormatFreq(effectiveMinHz)}–${rtFormatFreq(effectiveMaxHz)}",
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace,
                                color = colors.primary,
                                modifier = Modifier.padding(end = 4.dp),
                            )
                        }
                        IconButton(
                            onClick = { zoomAround(cursorX, 1.6f) },
                            modifier = Modifier.size(30.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Remove,
                                contentDescription = if (isZh) "缩小" else "Zoom out",
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        IconButton(
                            onClick = { zoomAround(cursorX, 0.55f) },
                            modifier = Modifier.size(30.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = if (isZh) "放大" else "Zoom in",
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        if (isZoomed) {
                            IconButton(
                                onClick = {
                                    zoomMinHz = 0f
                                    zoomMaxHz = 0f
                                },
                                modifier = Modifier.size(30.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.RestartAlt,
                                    contentDescription = if (isZh) "还原缩放" else "Reset zoom",
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }

                // 主频谱示波器画布（支持滚轮缩放与光标拖动）
                RealtimeSpectrumCanvas(
                    isZh = isZh,
                    snapshot = snap,
                    engineUnsupported = engineUnsupported,
                    viewMode = viewMode,
                    renderStyle = renderStyle,
                    logScale = logScale,
                    minHz = effectiveMinHz,
                    maxHz = effectiveMaxHz,
                    realBins = smoothReal,
                    outBins = smoothOut,
                    peakReal = peakReal,
                    peakOut = peakOut,
                    cursorX = cursorX,
                    onCursorMove = { cursorX = it },
                    onWheelZoom = { factor -> zoomAround(cursorX, factor) },
                )

                // 放大状态下的视窗平移滑块
                AnimatedVisibility(visible = isZoomed) {
                    val span = (effectiveMaxHz - effectiveMinHz).coerceAtLeast(MIN_ZOOM_SPAN_HZ)
                    val maxStart = (fullMaxHz - span).coerceAtLeast(fullMinHz + 1f)
                    val sliderVal = ((effectiveMinHz - fullMinHz) / (maxStart - fullMinHz).coerceAtLeast(1f)).coerceIn(0f, 1f)
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = if (isZh) "视窗位置" else "Pan",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.onSurfaceVariant,
                        )
                        Slider(
                            value = sliderVal,
                            onValueChange = { t ->
                                val newStart = fullMinHz + t * (maxStart - fullMinHz)
                                applyZoom(newStart, newStart + span)
                            },
                            modifier = Modifier.weight(1f).height(20.dp),
                            colors = SliderDefaults.colors(
                                thumbColor = colors.primary,
                                activeTrackColor = colors.primary,
                            ),
                        )
                        Text(
                            text = "${rtFormatFreq(span)}",
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            color = colors.onSurfaceVariant,
                        )
                    }
                }

                // 独立精密残差差异曲线（仅在对比模式下显示：RES − SRC 或 FINAL − PRE）
                AnimatedVisibility(visible = showDiffPanel && isCompare) {
                    RealtimeDiffScope(
                        isZh = isZh,
                        viewMode = viewMode,
                        minHz = effectiveMinHz,
                        maxHz = effectiveMaxHz,
                        logScale = logScale,
                        realBins = smoothReal,
                        outBins = smoothOut,
                        diffScale = diffScale,
                        onCycleScale = {
                            diffScale = when (diffScale) {
                                DiffScale.Fine -> DiffScale.Standard
                                DiffScale.Standard -> DiffScale.Wide
                                DiffScale.Wide -> DiffScale.Fine
                            }
                        },
                        cursorX = cursorX,
                        onCursorMove = { cursorX = it },
                    )
                }

                // 图例说明条
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        if (isCompare || viewMode == RealtimeViewMode.RealOnly) {
                            LegendDot(
                                color = RealColor,
                                label = if (viewMode == RealtimeViewMode.CompareFinal) {
                                    if (isZh) "处理前 (PRE-DSP)" else "Pre-DSP"
                                } else {
                                    if (isZh) "真实源（重采样前）" else "Real (pre-resample)"
                                },
                            )
                        }
                        if (isCompare || viewMode == RealtimeViewMode.FinalOnly) {
                            LegendDot(
                                color = ResampledColor,
                                label = if (viewMode == RealtimeViewMode.CompareFinal || viewMode == RealtimeViewMode.FinalOnly) {
                                    if (isZh) "最终输出 (POST-DSP + VOL)" else "Final (post-DSP + vol)"
                                } else {
                                    if (isZh) "重采样后（输出）" else "Resampled (output)"
                                },
                            )
                        }
                    }
                    val statusTag = when {
                        snap == null -> "—"
                        snap.isResampling -> if (isZh) {
                            "正在重采样 · ${resamplerAlgoLabel(snap.resamplerAlgo)}"
                        } else {
                            "Resampling · ${resamplerAlgoLabel(snap.resamplerAlgo)}"
                        }
                        else -> if (isZh) "直通模式 · 未重采样" else "Bit-direct · No resampling"
                    }
                    Text(
                        text = statusTag,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Medium,
                        color = if (snap?.isResampling == true) ResampledColor else colors.onSurfaceVariant,
                    )
                }

                // 底部专业遥测仪表盘（双卡片）
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    SignalTelemetryCard(
                        title = if (isZh) "真实源信号 (SRC)" else "Real Source (SRC)",
                        accent = RealColor,
                        sampleRateHz = snap?.sourceSampleRateHz ?: 0,
                        bitDepth = snap?.bitDepth ?: 0,
                        channels = snap?.channels ?: 0,
                        peakDb = snap?.sourcePeakDb ?: RT_MIN_DB,
                        rmsDb = snap?.sourceRmsDb ?: RT_MIN_DB,
                        cutoffHz = snap?.sourceCutoffHz ?: 0f,
                        isZh = isZh,
                        modifier = Modifier.weight(1f),
                    )
                    val rightIsFinal = viewMode == RealtimeViewMode.CompareFinal || viewMode == RealtimeViewMode.FinalOnly
                    SignalTelemetryCard(
                        title = if (rightIsFinal) {
                            if (isZh) "最终输出 (POST-DSP)" else "Final Output (POST-DSP)"
                        } else {
                            if (isZh) "重采样后输出 (OUT)" else "Resampled Output (OUT)"
                        },
                        accent = ResampledColor,
                        sampleRateHz = snap?.outputSampleRateHz ?: 0,
                        bitDepth = snap?.bitDepth ?: 0,
                        channels = snap?.channels ?: 0,
                        peakDb = if (rightIsFinal) (snap?.finalPeakDb ?: RT_MIN_DB) else (snap?.outputPeakDb ?: RT_MIN_DB),
                        rmsDb = if (rightIsFinal) (snap?.finalRmsDb ?: RT_MIN_DB) else (snap?.outputRmsDb ?: RT_MIN_DB),
                        cutoffHz = if (rightIsFinal) (snap?.finalCutoffHz ?: 0f) else (snap?.outputCutoffHz ?: 0f),
                        isZh = isZh,
                        modifier = Modifier.weight(1f),
                    )
                }

                // 底部技术规格摘要胶囊
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    RtSpecChip("FFT", "${snap?.fftSize ?: 2048} pt · Hann")
                    RtSpecChip(
                        if (isZh) "视窗范围" else "View",
                        "${rtFormatFreq(effectiveMinHz)} – ${rtFormatFreq(effectiveMaxHz)}",
                    )
                    RtSpecChip(
                        if (isZh) "分辨率" else "Bins",
                        "$RT_BIN_COUNT",
                    )
                    RtSpecChip(
                        if (isZh) "刷新率" else "Refresh",
                        "30 Hz",
                    )
                }
            }
        }
    }
}

@Composable
private fun RealtimeSpectrumCanvas(
    isZh: Boolean,
    snapshot: RealtimeSpectrumSnapshot?,
    engineUnsupported: Boolean,
    viewMode: RealtimeViewMode,
    renderStyle: RealtimeRenderStyle,
    logScale: Boolean,
    minHz: Float,
    maxHz: Float,
    realBins: FloatArray,
    outBins: FloatArray,
    peakReal: FloatArray,
    peakOut: FloatArray,
    cursorX: Float,
    onCursorMove: (Float) -> Unit,
    onWheelZoom: (Float) -> Unit,
) {
    val cursorIdx = (cursorX * (RT_BIN_COUNT - 1)).roundToInt().coerceIn(0, RT_BIN_COUNT - 1)
    val cursorFreq = rtFreqAt(cursorX, minHz, maxHz, logScale)
    val realDbAtCursor = realBins.getOrElse(cursorIdx) { RT_MIN_DB }
    val outDbAtCursor = outBins.getOrElse(cursorIdx) { RT_MIN_DB }
    val deltaDb = outDbAtCursor - realDbAtCursor

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(260.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(ScopeBackground)
            .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(16.dp))
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    onCursorMove((down.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f))
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull() ?: break
                        if (!change.pressed) break
                        onCursorMove((change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f))
                        change.consume()
                    }
                }
            }
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        if (event.type == PointerEventType.Scroll) {
                            val change = event.changes.firstOrNull() ?: continue
                            val dy = change.scrollDelta.y
                            if (abs(dy) > 0.01f) {
                                onCursorMove((change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f))
                                onWheelZoom(if (dy > 0f) 1.25f else 0.78f)
                                change.consume()
                            }
                        }
                    }
                }
            },
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val padTop = 26f
            val padBottom = 22f
            val plotH = (h - padTop - padBottom).coerceAtLeast(1f)

            fun dbToY(db: Float): Float {
                val frac = ((RT_MAX_DB - db) / RT_DB_SPAN).coerceIn(0f, 1f)
                return padTop + frac * plotH
            }

            // 水平 dB 网格线
            val dbLines = listOf(0f, -18f, -36f, -54f, -72f, -90f)
            for (db in dbLines) {
                val y = dbToY(db)
                drawLine(
                    color = Color.White.copy(alpha = if (db == 0f) 0.14f else 0.07f),
                    start = Offset(0f, y),
                    end = Offset(w, y),
                    strokeWidth = 1f,
                )
            }

            // 垂直频率网格线
            val freqTicks = if (logScale && maxHz / max(minHz, 1f) > 3f) {
                listOf(50f, 100f, 200f, 500f, 1000f, 2000f, 5000f, 10_000f, 15_000f, 20_000f, 22_050f, 24_000f, 30_000f, 40_000f, 48_000f, 96_000f)
            } else {
                listOf(0.2f, 0.4f, 0.6f, 0.8f).map { minHz + it * (maxHz - minHz) }
            }
            for (hz in freqTicks) {
                if (hz <= minHz || hz >= maxHz) continue
                val x = rtFracOf(hz, minHz, maxHz, logScale) * w
                drawLine(
                    color = Color.White.copy(alpha = 0.07f),
                    start = Offset(x, padTop),
                    end = Offset(x, padTop + plotH),
                    strokeWidth = 1f,
                )
            }

            val isCompare = viewMode == RealtimeViewMode.CompareResample || viewMode == RealtimeViewMode.CompareFinal
            val showReal = isCompare || viewMode == RealtimeViewMode.RealOnly
            val showOut = isCompare || viewMode == RealtimeViewMode.FinalOnly

            if (renderStyle == RealtimeRenderStyle.Curve) {
                if (showReal) {
                    drawSpectrumCurve(
                        bins = realBins,
                        peakBins = peakReal,
                        w = w,
                        plotBottom = padTop + plotH,
                        dbToY = ::dbToY,
                        lineColor = RealColor,
                        fillAlphaTop = if (isCompare) 0.22f else 0.34f,
                        peakColor = PeakHoldRealColor,
                    )
                }
                if (showOut) {
                    drawSpectrumCurve(
                        bins = outBins,
                        peakBins = peakOut,
                        w = w,
                        plotBottom = padTop + plotH,
                        dbToY = ::dbToY,
                        lineColor = ResampledColor,
                        fillAlphaTop = if (isCompare) 0.16f else 0.34f,
                        peakColor = PeakHoldOutColor,
                    )
                }
            } else {
                drawSpectrumBars(
                    realBins = realBins,
                    outBins = outBins,
                    peakReal = peakReal,
                    peakOut = peakOut,
                    showReal = showReal,
                    showOut = showOut,
                    compare = isCompare,
                    w = w,
                    plotBottom = padTop + plotH,
                    dbToY = ::dbToY,
                )
            }

            // 源 / 输出 Nyquist 截止线
            snapshot?.let { s ->
                if (s.sourceNyquistHz > minHz && s.sourceNyquistHz <= maxHz * 1.001f) {
                    val x = rtFracOf(s.sourceNyquistHz, minHz, maxHz, logScale) * w
                    drawLine(
                        color = RealColor.copy(alpha = 0.78f),
                        start = Offset(x, padTop),
                        end = Offset(x, padTop + plotH),
                        strokeWidth = 1.6f,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f)),
                    )
                }
                if (s.isResampling && s.outputNyquistHz > minHz && s.outputNyquistHz <= maxHz * 1.001f && abs(s.outputNyquistHz - s.sourceNyquistHz) > 50f) {
                    val x = rtFracOf(s.outputNyquistHz, minHz, maxHz, logScale) * w
                    drawLine(
                        color = ResampledColor.copy(alpha = 0.78f),
                        start = Offset(x, padTop),
                        end = Offset(x, padTop + plotH),
                        strokeWidth = 1.6f,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f)),
                    )
                }
            }

            // 交互式十字准星
            val cx = cursorX * w
            drawLine(
                color = Color.White.copy(alpha = 0.42f),
                start = Offset(cx, padTop),
                end = Offset(cx, padTop + plotH),
                strokeWidth = 1.1f,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f, 5f)),
            )
            if (showReal) {
                drawCircle(color = RealColor, radius = 4f, center = Offset(cx, dbToY(realDbAtCursor)))
            }
            if (showOut) {
                drawCircle(color = ResampledColor, radius = 4f, center = Offset(cx, dbToY(outDbAtCursor)))
            }
        }

        // 左上角 dBFS 标尺
        Column(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .fillMaxHeight()
                .padding(start = 6.dp, top = 22.dp, bottom = 22.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            listOf("0", "-36", "-72", "-102").forEach { tick ->
                Text(
                    text = tick,
                    fontSize = 9.sp,
                    fontFamily = FontFamily.Monospace,
                    color = Color.White.copy(alpha = 0.46f),
                )
            }
        }

        // 顶部高精度读数浮标
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(8.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Color.Black.copy(alpha = 0.68f))
                .border(0.6.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(8.dp))
                .padding(horizontal = 9.dp, vertical = 4.dp),
        ) {
            val readout = when (viewMode) {
                RealtimeViewMode.RealOnly ->
                    "${rtFormatFreq(cursorFreq)}  SRC ${rtFmt1(realDbAtCursor)} dB"
                RealtimeViewMode.FinalOnly ->
                    "${rtFormatFreq(cursorFreq)}  FINAL ${rtFmt1(outDbAtCursor)} dB"
                RealtimeViewMode.CompareFinal -> {
                    val sign = if (deltaDb >= 0f) "+" else ""
                    "${rtFormatFreq(cursorFreq)}  PRE ${rtFmt1(realDbAtCursor)}  FINAL ${rtFmt1(outDbAtCursor)}  Δ${sign}${rtFmt1(deltaDb)} dB"
                }
                RealtimeViewMode.CompareResample -> {
                    val sign = if (deltaDb >= 0f) "+" else ""
                    "${rtFormatFreq(cursorFreq)}  SRC ${rtFmt1(realDbAtCursor)}  RES ${rtFmt1(outDbAtCursor)}  Δ${sign}${rtFmt1(deltaDb)} dB"
                }
            }
            Text(
                text = readout,
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace,
                color = Color.White.copy(alpha = 0.92f),
            )
        }

        // 底部频率刻度角标
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            val labels = listOf(0f, 0.25f, 0.5f, 0.75f, 1f).map { f ->
                rtFormatFreq(rtFreqAt(f, minHz, maxHz, logScale))
            }
            labels.forEach { label ->
                Text(
                    text = label,
                    fontSize = 9.sp,
                    fontFamily = FontFamily.Monospace,
                    color = Color.White.copy(alpha = 0.52f),
                )
            }
        }

        if (engineUnsupported || snapshot == null) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.Black.copy(alpha = 0.72f))
                    .border(0.8.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                Text(
                    text = when {
                        engineUnsupported && isZh -> "当前后端不支持实时双采样点 FFT（需最新版 FlickEngine 原生库）"
                        engineUnsupported -> "Current engine build does not expose real-time dual-tap FFT yet"
                        isZh -> "正在等待音频流输入…"
                        else -> "Waiting for live audio stream…"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White.copy(alpha = 0.85f),
                )
            }
        }
    }
}

/**
 * 独立残差差异示波器：绘制 `Δ = OUT − SRC`（单位 dB），放大查看通带纹波与阻带衰减。
 */
@Composable
private fun RealtimeDiffScope(
    isZh: Boolean,
    viewMode: RealtimeViewMode,
    minHz: Float,
    maxHz: Float,
    logScale: Boolean,
    realBins: FloatArray,
    outBins: FloatArray,
    diffScale: DiffScale,
    onCycleScale: () -> Unit,
    cursorX: Float,
    onCursorMove: (Float) -> Unit,
) {
    val halfSpan = diffScale.halfSpanDb
    // Bins below this level in both taps are noise-floor estimates: their dB
    // difference is dominated by random periodogram variance, not filter response.
    val gateDb = RT_MIN_DB + 22f
    fun diffAt(index: Int): Float {
        val r = realBins.getOrElse(index) { RT_MIN_DB }
        val o = outBins.getOrElse(index) { RT_MIN_DB }
        return if (max(r, o) <= gateDb) 0f else o - r
    }
    val cursorIdx = (cursorX * (RT_BIN_COUNT - 1)).roundToInt().coerceIn(0, RT_BIN_COUNT - 1)
    val deltaAtCursor = diffAt(cursorIdx)

    var maxAbsDelta = 0f
    for (i in 0 until min(realBins.size, outBins.size)) {
        val d = abs(diffAt(i))
        if (d > maxAbsDelta) maxAbsDelta = d
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(108.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(ScopeBackground)
            .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(14.dp))
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    onCursorMove((down.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f))
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull() ?: break
                        if (!change.pressed) break
                        onCursorMove((change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f))
                        change.consume()
                    }
                }
            },
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val padTop = 22f
            val padBottom = 8f
            val plotH = (h - padTop - padBottom).coerceAtLeast(1f)
            val zeroY = padTop + plotH * 0.5f

            fun diffToY(delta: Float): Float {
                val norm = (delta / halfSpan).coerceIn(-1f, 1f)
                return zeroY - norm * (plotH * 0.5f)
            }

            // 基准 0 dB 与 ±半量程虚线
            drawLine(
                color = Color.White.copy(alpha = 0.24f),
                start = Offset(0f, zeroY),
                end = Offset(w, zeroY),
                strokeWidth = 1f,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f)),
            )
            drawLine(
                color = Color.White.copy(alpha = 0.06f),
                start = Offset(0f, padTop),
                end = Offset(w, padTop),
                strokeWidth = 1f,
            )
            drawLine(
                color = Color.White.copy(alpha = 0.06f),
                start = Offset(0f, padTop + plotH),
                end = Offset(w, padTop + plotH),
                strokeWidth = 1f,
            )

            val n = min(realBins.size, outBins.size)
            if (n >= 2) {
                val last = n - 1
                val barStep = w / n
                for (i in 0 until n) {
                    val d = diffAt(i)
                    if (abs(d) < 0.05f) continue
                    val x = i * barStep
                    val y = diffToY(d)
                    val top = min(zeroY, y)
                    val bh = abs(y - zeroY).coerceAtLeast(1f)
                    val col = if (d >= 0f) ResampledColor else DiffNegColor
                    drawRect(
                        color = col.copy(alpha = 0.42f),
                        topLeft = Offset(x, top),
                        size = Size(max(barStep, 1.2f), bh),
                    )
                }

                val path = Path()
                for (i in 0..last) {
                    val x = (i.toFloat() / last) * w
                    val y = diffToY(diffAt(i))
                    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(
                    path = path,
                    color = Color.White.copy(alpha = 0.85f),
                    style = Stroke(width = 1.4f, cap = StrokeCap.Round, join = StrokeJoin.Round),
                )
            }

            // 同步十字准星
            val cx = cursorX * w
            drawLine(
                color = Color.White.copy(alpha = 0.42f),
                start = Offset(cx, padTop),
                end = Offset(cx, padTop + plotH),
                strokeWidth = 1.1f,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f, 5f)),
            )
            drawCircle(
                color = if (deltaAtCursor >= 0f) ResampledColor else DiffNegColor,
                radius = 3.5f,
                center = Offset(cx, diffToY(deltaAtCursor)),
            )
        }

        // 左上角标题与灵敏度说明
        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val diffTitle = when (viewMode) {
                RealtimeViewMode.CompareFinal -> if (isZh) "差异 Δ (FINAL − PRE)" else "Diff Δ (FINAL − PRE)"
                else -> if (isZh) "差异 Δ (RES − SRC)" else "Diff Δ (RES − SRC)"
            }
            Text(
                text = diffTitle,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = FontFamily.Monospace,
                color = Color.White.copy(alpha = 0.78f),
            )
            Text(
                text = "MAX ${rtFmt1(maxAbsDelta)} dB",
                fontSize = 9.sp,
                fontFamily = FontFamily.Monospace,
                color = Color.White.copy(alpha = 0.50f),
            )
        }

        // 右上角量程切换按钮（点击循环 ±3 / ±12 / ±36 dB）
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(horizontal = 8.dp, vertical = 4.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(Color.White.copy(alpha = 0.08f))
                .clickable(onClick = onCycleScale)
                .padding(horizontal = 6.dp, vertical = 2.dp),
        ) {
            val sign = if (deltaAtCursor >= 0f) "+" else ""
            Text(
                text = "${rtFormatFreq(rtFreqAt(cursorX, minHz, maxHz, logScale))}  ${sign}${rtFmt1(deltaAtCursor)} dB  [${diffScale.label}]",
                fontSize = 9.sp,
                fontFamily = FontFamily.Monospace,
                color = Color.White.copy(alpha = 0.85f),
            )
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawSpectrumCurve(
    bins: FloatArray,
    peakBins: FloatArray,
    w: Float,
    plotBottom: Float,
    dbToY: (Float) -> Float,
    lineColor: Color,
    fillAlphaTop: Float,
    peakColor: Color,
) {
    if (bins.size < 2) return
    val path = Path()
    val fill = Path()
    val peakPath = Path()
    val last = bins.size - 1

    for (i in 0..last) {
        val x = (i.toFloat() / last) * w
        val y = dbToY(bins[i])
        val py = dbToY(peakBins[i])
        if (i == 0) {
            path.moveTo(x, y)
            fill.moveTo(x, plotBottom)
            fill.lineTo(x, y)
            peakPath.moveTo(x, py)
        } else {
            path.lineTo(x, y)
            fill.lineTo(x, y)
            peakPath.lineTo(x, py)
        }
    }
    fill.lineTo(w, plotBottom)
    fill.close()

    drawPath(
        path = fill,
        brush = Brush.verticalGradient(
            colors = listOf(lineColor.copy(alpha = fillAlphaTop), Color.Transparent),
            startY = 0f,
            endY = plotBottom,
        ),
    )
    drawPath(
        path = peakPath,
        color = peakColor,
        style = Stroke(width = 1.2f, cap = StrokeCap.Round, join = StrokeJoin.Round),
    )
    drawPath(
        path = path,
        color = lineColor,
        style = Stroke(width = 2.0f, cap = StrokeCap.Round, join = StrokeJoin.Round),
    )
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawSpectrumBars(
    realBins: FloatArray,
    outBins: FloatArray,
    peakReal: FloatArray,
    peakOut: FloatArray,
    showReal: Boolean,
    showOut: Boolean,
    compare: Boolean,
    w: Float,
    plotBottom: Float,
    dbToY: (Float) -> Float,
) {
    val barCount = 64
    val step = w / barCount
    val groupPad = 1.5f
    val binsPerBar = (RT_BIN_COUNT / barCount).coerceAtLeast(1)

    for (b in 0 until barCount) {
        val start = b * binsPerBar
        val end = min(RT_BIN_COUNT, start + binsPerBar)
        var rMax = RT_MIN_DB
        var oMax = RT_MIN_DB
        var prMax = RT_MIN_DB
        var poMax = RT_MIN_DB
        for (i in start until end) {
            if (realBins[i] > rMax) rMax = realBins[i]
            if (outBins[i] > oMax) oMax = outBins[i]
            if (peakReal[i] > prMax) prMax = peakReal[i]
            if (peakOut[i] > poMax) poMax = peakOut[i]
        }

        val xBase = b * step + groupPad * 0.5f
        val availW = (step - groupPad).coerceAtLeast(1f)
        if (compare && showReal && showOut) {
            val halfW = (availW - 1f) * 0.5f
            val ry = dbToY(rMax)
            val oy = dbToY(oMax)
            drawRoundRect(
                color = RealColor.copy(alpha = 0.85f),
                topLeft = Offset(xBase, ry),
                size = Size(halfW, (plotBottom - ry).coerceAtLeast(0f)),
                cornerRadius = CornerRadius(1.5f, 1.5f),
            )
            drawRoundRect(
                color = ResampledColor.copy(alpha = 0.85f),
                topLeft = Offset(xBase + halfW + 1f, oy),
                size = Size(halfW, (plotBottom - oy).coerceAtLeast(0f)),
                cornerRadius = CornerRadius(1.5f, 1.5f),
            )
            val pry = dbToY(prMax)
            val poy = dbToY(poMax)
            drawRect(PeakHoldRealColor, Offset(xBase, pry), Size(halfW, 1.8f))
            drawRect(PeakHoldOutColor, Offset(xBase + halfW + 1f, poy), Size(halfW, 1.8f))
        } else {
            val valDb = if (showReal) rMax else oMax
            val pkDb = if (showReal) prMax else poMax
            val col = if (showReal) RealColor else ResampledColor
            val pkCol = if (showReal) PeakHoldRealColor else PeakHoldOutColor
            val y = dbToY(valDb)
            drawRoundRect(
                color = col.copy(alpha = 0.88f),
                topLeft = Offset(xBase, y),
                size = Size(availW, (plotBottom - y).coerceAtLeast(0f)),
                cornerRadius = CornerRadius(2f, 2f),
            )
            drawRect(pkCol, Offset(xBase, dbToY(pkDb)), Size(availW, 2f))
        }
    }
}

@Composable
private fun SignalTelemetryCard(
    title: String,
    accent: Color,
    sampleRateHz: Int,
    bitDepth: Int,
    channels: Int,
    peakDb: Float,
    rmsDb: Float,
    cutoffHz: Float,
    isZh: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier = modifier
            .clip(shape)
            .background(cpSheetInnerSurface())
            .border(0.8.dp, accent.copy(alpha = 0.28f), shape)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(Modifier.size(7.dp).clip(CircleShape).background(accent))
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = colors.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        val formatLine = buildList {
            if (sampleRateHz > 0) add("${rtFmt1(sampleRateHz / 1000f)} kHz")
            if (bitDepth > 0) add("${bitDepth}-bit")
            if (channels > 0) add("${channels}ch")
        }.joinToString(" · ").ifBlank { "—" }
        Text(
            text = formatLine,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            fontFamily = FontFamily.Monospace,
            color = accent,
            maxLines = 1,
        )
        MeterBar(label = "PK", db = peakDb, color = accent)
        MeterBar(label = "RMS", db = rmsDb, color = accent.copy(alpha = 0.7f))
        Text(
            text = if (isZh) {
                "实测截止 ${if (cutoffHz > 0f) rtFormatFreq(cutoffHz) else "—"}"
            } else {
                "Cutoff ${if (cutoffHz > 0f) rtFormatFreq(cutoffHz) else "—"}"
            },
            style = MaterialTheme.typography.labelSmall,
            color = colors.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

@Composable
private fun MeterBar(label: String, db: Float, color: Color) {
    val fraction = ((db - RT_MIN_DB) / RT_DB_SPAN).coerceIn(0f, 1f)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = label,
            fontSize = 9.sp,
            fontFamily = FontFamily.Monospace,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(22.dp),
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .height(5.dp)
                .clip(RoundedCornerShape(50))
                .background(Color.White.copy(alpha = 0.08f)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(fraction)
                    .clip(RoundedCornerShape(50))
                    .background(color),
            )
        }
        Text(
            text = rtFmt1(db),
            fontSize = 9.sp,
            fontFamily = FontFamily.Monospace,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(34.dp),
        )
    }
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun RtSegmentedPill(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(cpSheetInnerSurface())
            .padding(3.dp),
    ) {
        options.forEachIndexed { idx, label ->
            val active = idx == selectedIndex
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(50))
                    .background(if (active) colors.primary.copy(alpha = 0.16f) else Color.Transparent)
                    .clickable { onSelect(idx) }
                    .padding(vertical = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (active) colors.primary else colors.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun RtFilterPill(
    text: String,
    active: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (active) colors.primary.copy(alpha = 0.16f) else cpSheetInnerSurface())
            .border(
                width = 1.dp,
                color = if (active) colors.primary.copy(alpha = 0.45f) else Color.Transparent,
                shape = RoundedCornerShape(50),
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = when {
                !enabled -> colors.onSurfaceVariant.copy(alpha = 0.38f)
                active -> colors.primary
                else -> colors.onSurfaceVariant
            },
            maxLines = 1,
        )
    }
}

@Composable
private fun RtSpecChip(label: String, value: String) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(cpSheetInnerSurface())
            .padding(horizontal = 10.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
        Text(
            text = value,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            fontFamily = FontFamily.Monospace,
            color = colors.onSurface,
        )
    }
}

private fun rtFreqAt(frac: Float, minHz: Float, maxHz: Float, logScale: Boolean): Float {
    val t = frac.coerceIn(0f, 1f)
    return if (logScale) {
        val lo = minHz.coerceAtLeast(1f)
        val hi = maxHz.coerceAtLeast(lo + 1f)
        lo * (hi / lo).pow(t)
    } else {
        minHz + t * (maxHz - minHz)
    }
}

private fun rtFracOf(hz: Float, minHz: Float, maxHz: Float, logScale: Boolean): Float {
    if (hz <= minHz) return 0f
    if (hz >= maxHz) return 1f
    return if (logScale) {
        val lo = minHz.coerceAtLeast(1f)
        val hi = maxHz.coerceAtLeast(lo + 1f)
        (ln(hz / lo) / ln(hi / lo)).coerceIn(0f, 1f)
    } else {
        ((hz - minHz) / (maxHz - minHz).coerceAtLeast(1f)).coerceIn(0f, 1f)
    }
}

private fun rtFormatFreq(hz: Float): String {
    if (hz <= 0f) return "0 Hz"
    return if (hz >= 1000f) "${rtFmt1(hz / 1000f)} kHz" else "${hz.roundToInt()} Hz"
}

private fun rtFmt1(v: Float): String {
    val scaled = (v * 10f).roundToInt()
    val sign = if (scaled < 0) "-" else ""
    val absVal = abs(scaled)
    return "$sign${absVal / 10}.${absVal % 10}"
}

private fun resamplerAlgoLabel(code: Int): String = when (code) {
    1 -> "r8brain"
    2 -> "Rubato Septic"
    3 -> "Sinc HQ"
    4 -> "Cubic"
    5 -> "Linear"
    else -> "Auto"
}
