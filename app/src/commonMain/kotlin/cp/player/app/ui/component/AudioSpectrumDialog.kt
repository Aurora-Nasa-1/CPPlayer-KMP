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
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import cp.player.app.AppModel
import cp.player.app.i18n.cpStrings
import cp.player.app.platform.shareText
import cp.player.app.ui.theme.cpSheetInnerSurface
import cp.player.app.ui.util.UiEvents
import cp.player.app.ui.util.formatTimeMs
import cp.player.core.model.DownloadStatus
import cp.player.core.music.TrackSummary
import cp.player.core.spectrum.AudioSpectrumAnalysis
import cp.player.core.spectrum.AudioSpectrumProgress
import cp.player.core.spectrum.SpectrumEvidence
import cp.player.core.spectrum.SpectrumLosslessVerdict
import cp.player.core.spectrum.SpectrumPrecisionEvidence
import cp.player.core.spectrum.SpectrumQualityReport
import cp.player.core.spectrum.SpectrumSignalGrade
import cp.player.core.spectrum.SpectrumSignalIssue
import cp.player.core.spectrum.SpectrumUpsamplingRisk
import cp.player.core.spectrum.analyzeAudioSpectrum
import cp.player.core.spectrum.evaluateSpectrumQuality
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * 解析可供本地频谱分析的音频文件路径：
 * 1. `local://audio/<path>` 本地曲库文件；
 * 2. 下载管理器中已完成的同 `mediaId` 音频文件。
 */
fun resolveAnalyzableLocalPath(trackId: String): String? {
    if (trackId.startsWith("local://audio/")) {
        return trackId.removePrefix("local://audio/").takeIf { it.isNotBlank() }
    }
    if (trackId.startsWith("local://")) return null
    return runCatching {
        AppModel.downloads.tasksFlow.value.firstOrNull {
            it.mediaId == trackId && it.status == DownloadStatus.COMPLETED && !it.localPath.isNullOrBlank()
        }?.localPath
    }.getOrNull()
}

private enum class SpectrumViewChannel { Stereo, Left, Right }

/**
 * 音频频谱与“真假无损”音质分析弹窗（跨平台 Desktop + Android 共用）。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AudioSpectrumDialog(
    track: TrackSummary,
    localPath: String,
    formatHint: String = "",
    sampleRateHint: Int = 0,
    bitDepthHint: Int = 0,
    onDismiss: () -> Unit,
) {
    val s = cpStrings()
    val isZh = s.player.songInfo == "歌曲信息"
    val colors = MaterialTheme.colorScheme

    var analysis by remember(localPath) { mutableStateOf<AudioSpectrumAnalysis?>(null) }
    var progress by remember(localPath) { mutableStateOf(AudioSpectrumProgress(0f)) }
    var failed by remember(localPath) { mutableStateOf(false) }

    var showAverage by remember(localPath) { mutableStateOf(false) }
    var logarithmic by remember(localPath) { mutableStateOf(false) }
    var channel by remember(localPath) { mutableStateOf(SpectrumViewChannel.Stereo) }
    var cursorX by remember(localPath) { mutableFloatStateOf(0.35f) }
    var cursorY by remember(localPath) { mutableFloatStateOf(0.45f) }
    var detailsExpanded by remember(localPath) { mutableStateOf(true) }

    val resolvedFormat = remember(formatHint, localPath) {
        formatHint.ifBlank { localPath.substringAfterLast('.', "") }.lowercase()
    }

    LaunchedEffect(localPath) {
        analysis = null
        failed = false
        progress = AudioSpectrumProgress(0f)
        try {
            val result = analyzeAudioSpectrum(
                context = AppModel.backend.platformContext,
                sourcePath = localPath,
                durationHintMs = track.durationMs,
                sampleRateHint = sampleRateHint,
                bitDepthHint = bitDepthHint,
                onProgress = { progress = it },
            )
            if (result == null) failed = true else analysis = result
        } catch (c: CancellationException) {
            throw c
        } catch (_: Throwable) {
            failed = true
        }
    }

    val report: SpectrumQualityReport? = remember(analysis, resolvedFormat, localPath) {
        analysis?.let { evaluateSpectrumQuality(it, formatHint = resolvedFormat, filePath = localPath) }
    }

    val heatmap by produceState<ImageBitmap?>(null, analysis, channel, logarithmic) {
        value = null
        val source = analysis ?: return@produceState
        value = withContext(Dispatchers.Default) {
            renderSpectrumHeatmap(source, channel, logarithmic)
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .heightIn(max = 820.dp)
                .padding(vertical = 20.dp),
            shape = RoundedCornerShape(24.dp),
            color = colors.surfaceContainerHigh,
            tonalElevation = 6.dp,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // 标题栏
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.GraphicEq,
                        contentDescription = null,
                        tint = colors.primary,
                        modifier = Modifier.size(22.dp),
                    )
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = if (isZh) "频谱与音质分析" else "Spectrum & Quality Analysis",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = colors.onSurface,
                            maxLines = 1,
                        )
                        Text(
                            text = listOf(track.name, track.artist).filter { it.isNotBlank() }.joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (analysis != null && report != null) {
                        IconButton(onClick = {
                            val text = buildSpectrumReportText(isZh, track, resolvedFormat, analysis!!, report)
                            shareText(text)
                            UiEvents.notify(if (isZh) "已复制分析报告" else "Report copied")
                        }) {
                            Icon(
                                imageVector = Icons.Rounded.ContentCopy,
                                contentDescription = if (isZh) "复制报告" else "Copy report",
                                tint = colors.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = s.common.close,
                            tint = colors.onSurfaceVariant,
                        )
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    val current = analysis
                    val currentReport = report
                    when {
                        failed -> {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 48.dp, horizontal = 16.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ErrorOutline,
                                    contentDescription = null,
                                    tint = colors.error,
                                    modifier = Modifier.size(36.dp),
                                )
                                Text(
                                    text = if (isZh) {
                                        "无法解码该音频文件。桌面端非 WAV 格式需要系统已安装 ffmpeg。"
                                    } else {
                                        "Unable to decode this audio file. Non-WAV formats on Desktop require ffmpeg."
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.onSurfaceVariant,
                                )
                            }
                        }

                        current == null || currentReport == null -> {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 56.dp, horizontal = 24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                CpLoadingIndicator(Modifier.size(36.dp))
                                Text(
                                    text = if (isZh) {
                                        "正在解码并计算频谱… ${(progress.fraction * 100f).roundToInt()}%"
                                    } else {
                                        "Decoding and analyzing spectrum… ${(progress.fraction * 100f).roundToInt()}%"
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.onSurfaceVariant,
                                )
                                LinearProgressIndicator(
                                    progress = { progress.fraction.coerceIn(0f, 1f) },
                                    modifier = Modifier.fillMaxWidth(0.75f).clip(RoundedCornerShape(8.dp)),
                                )
                            }
                        }

                        else -> {
                            // 结论横幅卡片
                            VerdictCard(
                                isZh = isZh,
                                format = resolvedFormat,
                                analysis = current,
                                report = currentReport,
                                expanded = detailsExpanded,
                                onToggleExpand = { detailsExpanded = !detailsExpanded },
                            )

                            // 核心指标胶囊
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                MetricChip(
                                    label = if (isZh) "采样率" else "Sample Rate",
                                    value = "${fmt1(current.sampleRate / 1000f)} kHz",
                                )
                                MetricChip(
                                    label = if (isZh) "位深" else "Bit Depth",
                                    value = if (current.sourceBitDepth > 0) "${current.sourceBitDepth}-bit" else "—",
                                )
                                MetricChip(
                                    label = if (isZh) "有效频宽" else "Bandwidth",
                                    value = formatFreq(current.cutoffHz),
                                )
                                MetricChip(
                                    label = if (isZh) "峰值" else "Peak",
                                    value = "${fmt1(current.stereoPeakDb)} dB",
                                )
                                MetricChip(
                                    label = "RMS",
                                    value = "${fmt1(current.stereoAverageDb)} dB",
                                )
                                currentReport.crestDb?.let { crest ->
                                    MetricChip(
                                        label = if (isZh) "动态波峰因数" else "Crest",
                                        value = "${fmt1(crest)} dB",
                                    )
                                }
                                MetricChip(
                                    label = if (isZh) "时长" else "Duration",
                                    value = formatTimeMs(current.durationMs),
                                )
                            }

                            // 视图控制条
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                SegmentedPill(
                                    options = listOf(
                                        if (isZh) "瀑布图" else "Spectrogram",
                                        if (isZh) "平均频谱" else "Average",
                                    ),
                                    selectedIndex = if (showAverage) 1 else 0,
                                    onSelect = { showAverage = it == 1 },
                                    modifier = Modifier.weight(1f),
                                )
                                FilterPill(
                                    text = if (logarithmic) "LOG" else "LIN",
                                    active = logarithmic,
                                    onClick = { logarithmic = !logarithmic },
                                )
                                if (!showAverage && current.channels > 1) {
                                    FilterPill(
                                        text = when (channel) {
                                            SpectrumViewChannel.Stereo -> "L+R"
                                            SpectrumViewChannel.Left -> "L"
                                            SpectrumViewChannel.Right -> "R"
                                        },
                                        active = channel != SpectrumViewChannel.Stereo,
                                        onClick = {
                                            channel = when (channel) {
                                                SpectrumViewChannel.Stereo -> SpectrumViewChannel.Left
                                                SpectrumViewChannel.Left -> SpectrumViewChannel.Right
                                                SpectrumViewChannel.Right -> SpectrumViewChannel.Stereo
                                            }
                                        },
                                    )
                                }
                            }

                            // 交互式频谱图画布
                            SpectrumChartBox(
                                isZh = isZh,
                                analysis = current,
                                report = currentReport,
                                heatmap = heatmap,
                                showAverage = showAverage,
                                logarithmic = logarithmic,
                                channel = channel,
                                cursorX = cursorX,
                                cursorY = cursorY,
                                onCursorMove = { x, y -> cursorX = x; cursorY = y },
                            )

                            // 详细筛查信息（可折叠）
                            AnimatedVisibility(visible = detailsExpanded) {
                                QualityDetailSection(
                                    isZh = isZh,
                                    analysis = current,
                                    report = currentReport,
                                )
                            }

                            // 声明
                            Text(
                                text = if (isZh) {
                                    "提示：频谱与位深检测均为启发式物理特征筛查，可辅助识别低码率转无损与伪 24-bit，但不能绝对证明母带或录音来源。"
                                } else {
                                    "Note: Heuristic screening measures physical signal traits (band edge, bit grid, clipping). It helps spot transcodes or padded hi-res but cannot prove master provenance."
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.onSurfaceVariant.copy(alpha = 0.8f),
                                lineHeight = 16.sp,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VerdictCard(
    isZh: Boolean,
    format: String,
    analysis: AudioSpectrumAnalysis,
    report: SpectrumQualityReport,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val (title, accent, icon) = when (report.verdict) {
        SpectrumLosslessVerdict.ConsistentLossless -> Triple(
            if (isZh) "未见明显假无损特征" else "No obvious transcode flags",
            Color(0xFF2E9E62),
            Icons.Rounded.CheckCircle,
        )
        SpectrumLosslessVerdict.SuspiciousTranscode -> Triple(
            if (isZh) "疑似有损转无损" else "Suspicious lossy transcode",
            Color(0xFFD94A4A),
            Icons.Rounded.WarningAmber,
        )
        SpectrumLosslessVerdict.SuspiciousHiRes -> Triple(
            if (isZh) "疑似升频 / 伪高解析" else "Suspicious upsampling / padded bit depth",
            Color(0xFFD98A2B),
            Icons.Rounded.WarningAmber,
        )
        SpectrumLosslessVerdict.LossySource -> Triple(
            if (isZh) "有损编码音频" else "Lossy encoded audio",
            colors.primary,
            Icons.Rounded.Info,
        )
        SpectrumLosslessVerdict.Insufficient -> Triple(
            if (isZh) "有效信号不足，无法评级" else "Insufficient signal to rate",
            colors.onSurfaceVariant,
            Icons.Rounded.Info,
        )
    }

    val summary = buildString {
        if (format.isNotBlank()) append(format.uppercase())
        if (analysis.sampleRate > 0) {
            if (isNotEmpty()) append(" · ")
            append("${fmt1(analysis.sampleRate / 1000f)} kHz")
        }
        if (analysis.sourceBitDepth > 0) {
            append(" · ${analysis.sourceBitDepth}-bit")
        }
        report.bandEdge?.let { edge ->
            val tag = if (edge.evidence == SpectrumEvidence.Moderate) {
                if (isZh) "检测到约 ${formatFreq(edge.frequencyHz)} 陡峭截断" else "Sharp cutoff ~${formatFreq(edge.frequencyHz)}"
            } else {
                if (isZh) "约 ${formatFreq(edge.frequencyHz)} 处有弱边缘" else "Weak edge ~${formatFreq(edge.frequencyHz)}"
            }
            if (isNotEmpty()) append(" · ")
            append(tag)
        }
        if (report.precisionEvidence == SpectrumPrecisionEvidence.SixteenBitGrid) {
            append(if (isZh) " · 样本落在 16-bit 网格" else " · Samples aligned to 16-bit grid")
        }
    }

    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(accent.copy(alpha = 0.12f))
            .border(1.dp, accent.copy(alpha = 0.35f), shape)
            .clickable { onToggleExpand() }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = accent, modifier = Modifier.size(28.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                text = "$title · ${gradeLabel(isZh, report.grade)}",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = accent,
            )
            Text(
                text = summary,
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurface.copy(alpha = 0.85f),
            )
        }
        Icon(
            imageVector = Icons.Rounded.KeyboardArrowDown,
            contentDescription = null,
            tint = accent,
            modifier = Modifier
                .size(20.dp)
                .graphicsLayer { rotationZ = if (expanded) 180f else 0f },
        )
    }
}

@Composable
private fun MetricChip(label: String, value: String) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(cpSheetInnerSurface())
            .padding(horizontal = 10.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
        Text(
            text = value,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = colors.onSurface,
        )
    }
}

@Composable
private fun SegmentedPill(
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
private fun FilterPill(text: String, active: Boolean, onClick: () -> Unit) {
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
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = if (active) colors.primary else colors.onSurfaceVariant,
        )
    }
}

@Composable
private fun SpectrumChartBox(
    isZh: Boolean,
    analysis: AudioSpectrumAnalysis,
    report: SpectrumQualityReport,
    heatmap: ImageBitmap?,
    showAverage: Boolean,
    logarithmic: Boolean,
    channel: SpectrumViewChannel,
    cursorX: Float,
    cursorY: Float,
    onCursorMove: (Float, Float) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val maxHz = analysis.maxFrequencyHz.coerceAtLeast(1f)
    val cutoffHz = report.bandEdge?.takeIf { it.evidence == SpectrumEvidence.Moderate }?.frequencyHz

    val readout = if (showAverage) {
        val freq = spectrumFreqAt(cursorX, maxHz, logarithmic)
        val db = averageDbAt(analysis.averageSpectrumDb, freq, maxHz)
        "${formatFreq(freq)} · ${fmt1(db)} dBFS"
    } else {
        val freq = spectrumFreqAt(1f - cursorY, maxHz, logarithmic)
        val sec = (cursorX * analysis.durationMs / 1000f).coerceAtLeast(0f)
        val frame = (cursorX * (analysis.waterfallFrames - 1)).roundToInt().coerceIn(0, analysis.waterfallFrames - 1)
        val db = waterfallDbAt(analysis, frame, freq, channel)
        "${formatTimeMs((sec * 1000).toLong())} · ${formatFreq(freq)} · ${fmt1(db)} dBFS"
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(260.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Color(0xFF080E17))
                .pointerInput(analysis, showAverage) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        val update = { pos: Offset ->
                            val x = (pos.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                            val y = (pos.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                            onCursorMove(x, y)
                        }
                        update(down.position)
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull() ?: break
                            if (!change.pressed) break
                            update(change.position)
                            change.consume()
                        }
                    }
                },
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                if (showAverage) {
                    val avg = analysis.averageSpectrumDb
                    if (avg.size >= 2) {
                        val gridColor = Color.White.copy(alpha = 0.10f)
                        for (dbLine in listOf(-20f, -40f, -60f, -80f, -100f)) {
                            val y = ((-dbLine) / 120f).coerceIn(0f, 1f) * h
                            drawLine(gridColor, Offset(0f, y), Offset(w, y), 1f)
                        }
                        val path = Path()
                        val fill = Path()
                        val steps = 240
                        for (i in 0..steps) {
                            val t = i.toFloat() / steps
                            val freq = spectrumFreqAt(t, maxHz, logarithmic)
                            val db = averageDbAt(avg, freq, maxHz)
                            val x = t * w
                            val y = ((-db).coerceIn(0f, 120f) / 120f) * h
                            if (i == 0) {
                                path.moveTo(x, y)
                                fill.moveTo(x, h)
                                fill.lineTo(x, y)
                            } else {
                                path.lineTo(x, y)
                                fill.lineTo(x, y)
                            }
                        }
                        fill.lineTo(w, h)
                        fill.close()
                        drawPath(fill, color = Color(0xFF32ADCF).copy(alpha = 0.24f))
                        drawPath(path, color = Color(0xFF5AD2F0), style = Stroke(width = 2.2f))

                        cutoffHz?.let { cut ->
                            val cx = spectrumFracOf(cut, maxHz, logarithmic) * w
                            drawLine(
                                color = Color(0xFFFFB74D),
                                start = Offset(cx, 0f),
                                end = Offset(cx, h),
                                strokeWidth = 2f,
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f)),
                            )
                        }
                        val px = cursorX * w
                        drawLine(Color.White.copy(alpha = 0.55f), Offset(px, 0f), Offset(px, h), 1.2f)
                    }
                } else {
                    if (heatmap != null) {
                        drawImage(
                            image = heatmap,
                            dstSize = IntSize(w.roundToInt().coerceAtLeast(1), h.roundToInt().coerceAtLeast(1)),
                        )
                    }
                    cutoffHz?.let { cut ->
                        val cy = (1f - spectrumFracOf(cut, maxHz, logarithmic)) * h
                        drawLine(
                            color = Color(0xFFFFB74D),
                            start = Offset(0f, cy),
                            end = Offset(w, cy),
                            strokeWidth = 2f,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f)),
                        )
                    }
                    // 十字光标
                    val px = cursorX * w
                    val py = cursorY * h
                    drawLine(Color.White.copy(alpha = 0.55f), Offset(px, 0f), Offset(px, h), 1.2f)
                    drawLine(Color.White.copy(alpha = 0.55f), Offset(0f, py), Offset(w, py), 1.2f)
                    drawCircle(Color.White, radius = 4f, center = Offset(px, py))
                }
            }

            // 顶部浮标读数
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.Black.copy(alpha = 0.58f))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            ) {
                Text(
                    text = readout,
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                )
            }

            // 频率刻度角标
            val highTick = formatFreq(maxHz)
            val lowTick = if (logarithmic) "20 Hz" else "0 Hz"
            if (!showAverage) {
                Text(
                    text = highTick,
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.72f),
                    modifier = Modifier.align(Alignment.TopStart).padding(6.dp),
                )
                Text(
                    text = lowTick,
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.72f),
                    modifier = Modifier.align(Alignment.BottomStart).padding(6.dp),
                )
            } else {
                Text(
                    text = lowTick,
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.72f),
                    modifier = Modifier.align(Alignment.BottomStart).padding(6.dp),
                )
                Text(
                    text = highTick,
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.72f),
                    modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp),
                )
            }
        }

        // 颜色标尺说明
        if (!showAverage) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("-120 dB", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                Canvas(modifier = Modifier.weight(1f).height(6.dp).clip(CircleShape)) {
                    val lut = spectrumColorLut()
                    val step = size.width / lut.size
                    for (i in lut.indices) {
                        drawRect(Color(lut[i]), topLeft = Offset(i * step, 0f), size = Size(step + 1f, size.height))
                    }
                }
                Text("0 dB", style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
            }
        } else {
            Text(
                text = if (isZh) "拖动图表查看任意频率点平均能量（黄色虚线为检测到的陡峭截断位置）" else "Drag chart to inspect frequency energy (amber dashed line = detected cutoff)",
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun QualityDetailSection(
    isZh: Boolean,
    analysis: AudioSpectrumAnalysis,
    report: SpectrumQualityReport,
) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(cpSheetInnerSurface())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = if (isZh) "检测明细" else "Diagnostic Details",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = colors.onSurface,
        )
        HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.5f))

        DetailLine(
            label = if (isZh) "高频截断检测" else "Band-edge cutoff",
            value = report.bandEdge?.let { edge ->
                val drop = fmt1(edge.dropDb)
                if (isZh) {
                    "约 ${formatFreq(edge.frequencyHz)}，陡降 $drop dB（${edge.matchingFrames}/${edge.eligibleFrames} 活跃帧）"
                } else {
                    "~${formatFreq(edge.frequencyHz)}, drop $drop dB (${edge.matchingFrames}/${edge.eligibleFrames} active frames)"
                }
            } ?: if (isZh) "未检测到明显陡峭截断" else "No steep cutoff detected",
        )
        DetailLine(
            label = if (isZh) "量化位深网格" else "Bit-depth grid",
            value = when (report.precisionEvidence) {
                SpectrumPrecisionEvidence.SixteenBitGrid ->
                    if (isZh) "非零样本几乎全部落在 16-bit 网格（疑似补零伪 24-bit）" else "Samples align to 16-bit grid (possible zero-padded 24-bit)"
                SpectrumPrecisionEvidence.TwentyFourBitGrid ->
                    if (isZh) "样本落在 24-bit 网格" else "Samples align to 24-bit grid"
                SpectrumPrecisionEvidence.None ->
                    if (analysis.bitGridMeasured && analysis.sourceBitDepth in 24..32) {
                        if (isZh) "未见明显 16-bit 补零迹象" else "No 16-bit zero-padding detected"
                    } else if (isZh) "不适用 / 未测量" else "N/A / not measured"
            },
        )
        DetailLine(
            label = if (isZh) "升频线索" else "Upsampling clue",
            value = when (report.upsamplingRisk) {
                SpectrumUpsamplingRisk.CombinedEvidence ->
                    if (isZh) "强线索（低采样边界截断 + 16-bit 网格）" else "Strong clue (lower-rate cutoff + 16-bit grid)"
                SpectrumUpsamplingRisk.BandEdgeOnly ->
                    if (isZh) "仅频谱边界靠近低采样率奈奎斯特频率" else "Cutoff near lower-rate Nyquist boundary"
                SpectrumUpsamplingRisk.None ->
                    if (isZh) "无明显升频特征" else "No upsampling clue"
            },
        )
        DetailLine(
            label = if (isZh) "高频尾部中位电平" else "High-band tail median",
            value = report.highBandLevelDb?.let { "${fmt1(it)} dBFS" } ?: "—",
        )
        DetailLine(
            label = if (isZh) "持续削波 / 满刻度帧" else "Sustained rail / near-rail",
            value = "${analysis.sustainedRailFrameCount} / ${analysis.nearRailFrameCount} frames (${analysis.sustainedRailRunCount} runs)",
        )
        DetailLine(
            label = if (isZh) "立体声相关 / 左右平衡" else "Stereo corr / balance",
            value = buildString {
                append(if (analysis.stereoCorrelation.isFinite()) fmt2(analysis.stereoCorrelation) else "—")
                append(" · ")
                append(report.balanceDb?.let { "${fmt1(it)} dB" } ?: "—")
            },
        )
        DetailLine(
            label = if (isZh) "解码引擎与范围" else "Decoder & scope",
            value = "${analysis.decoderName.ifBlank { "PCM" }} · FFT ${analysis.fftSize} · ${analysis.channels}ch · ${report.activeFrames}/${report.inspectedFrames} active frames",
        )

        if (report.issues.isNotEmpty()) {
            Spacer(Modifier.height(2.dp))
            Text(
                text = report.issues.joinToString(" · ") { issueLabel(isZh, it) },
                style = MaterialTheme.typography.bodySmall,
                color = colors.error,
            )
        }
    }
}

@Composable
private fun DetailLine(label: String, value: String) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
            modifier = Modifier.padding(end = 12.dp),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            color = colors.onSurface,
        )
    }
}

private suspend fun renderSpectrumHeatmap(
    analysis: AudioSpectrumAnalysis,
    channel: SpectrumViewChannel,
    logarithmic: Boolean,
): ImageBitmap {
    val width = analysis.waterfallFrames.coerceAtLeast(1)
    val height = analysis.waterfallBins.coerceAtLeast(2)
    val lut = spectrumColorLut()
    val pixels = IntArray(width * height)
    for (y in 0 until height) {
        coroutineContext.ensureActive()
        val freq = spectrumFreqAt(1f - y.toFloat() / (height - 1), analysis.maxFrequencyHz, logarithmic)
        for (x in 0 until width) {
            val db = waterfallDbAt(analysis, x, freq, channel)
            val idx = ((db + 120f) / 120f * 255f).roundToInt().coerceIn(0, 255)
            pixels[y * width + x] = lut[idx]
        }
    }
    return frostedCoverBitmap(width, height, pixels)
}

private val CACHED_COLOR_LUT: IntArray by lazy {
    val stops = intArrayOf(
        0xFF080E17.toInt(),
        0xFF122550.toInt(),
        0xFF225BA1.toInt(),
        0xFF32ADCF.toInt(),
        0xFFF1CA6B.toInt(),
        0xFFFFAD48.toInt(),
        0xFFFFE9B1.toInt(),
    )
    IntArray(256) { index ->
        val pos = index / 255f * (stops.size - 1)
        val start = pos.toInt().coerceAtMost(stops.size - 2)
        val t = pos - start
        fun ch(shift: Int): Int {
            val a = (stops[start] ushr shift) and 0xFF
            val b = (stops[start + 1] ushr shift) and 0xFF
            return (a + (b - a) * t).roundToInt()
        }
        (0xFF shl 24) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }
}

private fun spectrumColorLut(): IntArray = CACHED_COLOR_LUT

private val WATERFALL_POWER_LUT: DoubleArray by lazy {
    DoubleArray(256) { 10.0.pow((it * (120.0 / 255.0) - 120.0) / 10.0) }
}

private fun spectrumFreqAt(fraction: Float, maxHz: Float, logarithmic: Boolean): Float {
    val max = maxHz.coerceAtLeast(1f)
    val min = minOf(20f, max)
    val t = fraction.coerceIn(0f, 1f)
    return if (logarithmic) min * (max / min).pow(t) else max * t
}

private fun spectrumFracOf(freqHz: Float, maxHz: Float, logarithmic: Boolean): Float {
    val max = maxHz.coerceAtLeast(1f)
    val min = minOf(20f, max)
    return if (logarithmic && max > min) {
        (log10(freqHz.coerceAtLeast(min) / min) / log10(max / min)).coerceIn(0f, 1f)
    } else (freqHz / max).coerceIn(0f, 1f)
}

private fun averageDbAt(avg: FloatArray, freqHz: Float, maxHz: Float): Float {
    if (avg.isEmpty()) return -120f
    val pos = (freqHz / maxHz.coerceAtLeast(1f) * avg.lastIndex).coerceIn(0f, avg.lastIndex.toFloat())
    val lo = pos.toInt()
    val hi = (lo + 1).coerceAtMost(avg.lastIndex)
    return avg[lo] + (avg[hi] - avg[lo]) * (pos - lo)
}

private fun waterfallDbAt(
    a: AudioSpectrumAnalysis,
    frame: Int,
    freqHz: Float,
    channel: SpectrumViewChannel,
): Float {
    if (a.waterfallBins <= 0 || a.waterfallFrames <= 0) return -120f
    val bin = (freqHz / a.maxFrequencyHz.coerceAtLeast(1f) * (a.waterfallBins - 1))
        .coerceIn(0f, (a.waterfallBins - 1).toFloat())
    val lo = bin.toInt()
    val hi = (lo + 1).coerceAtMost(a.waterfallBins - 1)
    val offset = frame.coerceIn(0, a.waterfallFrames - 1) * a.waterfallBins
    fun pwr(src: ByteArray): Double {
        val p0 = WATERFALL_POWER_LUT[(src.getOrNull(offset + lo)?.toInt() ?: 0) and 0xFF]
        val p1 = WATERFALL_POWER_LUT[(src.getOrNull(offset + hi)?.toInt() ?: 0) and 0xFF]
        return p0 + (p1 - p0) * (bin - lo)
    }
    val l = pwr(a.leftWaterfall)
    val combined = when {
        a.channels == 1 || channel == SpectrumViewChannel.Left -> l
        channel == SpectrumViewChannel.Right -> pwr(a.rightWaterfall)
        else -> 0.5 * (l + pwr(a.rightWaterfall))
    }
    return (10.0 * log10(combined.coerceAtLeast(1e-12))).toFloat()
}

private fun gradeLabel(isZh: Boolean, grade: SpectrumSignalGrade): String = when (grade) {
    SpectrumSignalGrade.Unrated -> if (isZh) "未评级" else "Unrated"
    SpectrumSignalGrade.Poor -> if (isZh) "信号异常" else "Poor"
    SpectrumSignalGrade.Fair -> if (isZh) "一般" else "Fair"
    SpectrumSignalGrade.HighNeedsReview -> if (isZh) "良好（建议复核）" else "High (Review)"
    SpectrumSignalGrade.High -> if (isZh) "良好" else "High"
}

private fun issueLabel(isZh: Boolean, issue: SpectrumSignalIssue): String = when (issue) {
    SpectrumSignalIssue.IncompleteDecode -> if (isZh) "解码不完整" else "Incomplete decode"
    SpectrumSignalIssue.Silence -> if (isZh) "几乎静音" else "Mostly silence"
    SpectrumSignalIssue.SustainedRail -> if (isZh) "持续削波" else "Sustained clipping"
    SpectrumSignalIssue.StrongDc -> if (isZh) "严重直流偏移" else "Strong DC offset"
    SpectrumSignalIssue.DcOffset -> if (isZh) "直流偏移" else "DC offset"
    SpectrumSignalIssue.MonoCancellation -> if (isZh) "单声道反相抵消" else "Mono phase cancellation"
    SpectrumSignalIssue.ChannelImbalance -> if (isZh) "左右声道失衡" else "Channel imbalance"
    SpectrumSignalIssue.StrongCompression -> if (isZh) "动态过度压缩" else "Heavy compression"
    SpectrumSignalIssue.LimitedBandwidth -> if (isZh) "频宽受限" else "Limited bandwidth"
    SpectrumSignalIssue.SourceResolutionReview -> if (isZh) "建议复核无损来源" else "Review lossless source"
    SpectrumSignalIssue.BitDepthPadded -> if (isZh) "疑似 16-bit 补零" else "Possible 16-bit padding"
}

private fun formatFreq(hz: Float): String {
    if (!hz.isFinite() || hz <= 0f) return "—"
    return if (hz >= 1000f) "${fmt1(hz / 1000f)} kHz" else "${hz.roundToInt()} Hz"
}

private fun fmt1(value: Float): String {
    if (!value.isFinite()) return "—"
    val rounded = (value * 10f).roundToInt()
    val sign = if (rounded < 0) "-" else ""
    val a = abs(rounded)
    return "$sign${a / 10}.${a % 10}"
}

private fun fmt2(value: Float): String {
    if (!value.isFinite()) return "—"
    val rounded = (value * 100f).roundToInt()
    val sign = if (rounded < 0) "-" else ""
    val a = abs(rounded)
    val frac = (a % 100).toString().padStart(2, '0')
    return "$sign${a / 100}.$frac"
}

private fun buildSpectrumReportText(
    isZh: Boolean,
    track: TrackSummary,
    format: String,
    a: AudioSpectrumAnalysis,
    r: SpectrumQualityReport,
): String = buildString {
    appendLine("${track.name} - ${track.artist}")
    appendLine(
        (if (isZh) "格式: " else "Format: ") +
            "${format.uppercase()} · ${fmt1(a.sampleRate / 1000f)} kHz · ${if (a.sourceBitDepth > 0) "${a.sourceBitDepth}-bit" else "—"} · ${a.channels}ch",
    )
    appendLine((if (isZh) "有效频宽: " else "Bandwidth: ") + formatFreq(a.cutoffHz))
    appendLine("Peak: ${fmt1(a.stereoPeakDb)} dBFS | RMS: ${fmt1(a.stereoAverageDb)} dBFS | Crest: ${r.crestDb?.let { "${fmt1(it)} dB" } ?: "—"}")
    appendLine((if (isZh) "结论: " else "Verdict: ") + "${r.verdict} (${gradeLabel(isZh, r.grade)})")
    r.bandEdge?.let { edge ->
        appendLine("Cutoff edge: ~${formatFreq(edge.frequencyHz)} (-${fmt1(edge.dropDb)} dB, ${edge.matchingFrames}/${edge.eligibleFrames} frames)")
    }
    if (r.issues.isNotEmpty()) {
        appendLine("Issues: ${r.issues.joinToString(", ") { issueLabel(isZh, it) }}")
    }
}
