package cp.player.app.ui.component

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
