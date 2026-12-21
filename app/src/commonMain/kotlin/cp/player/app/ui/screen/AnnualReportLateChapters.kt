package cp.player.app.ui.screen

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cp.player.app.i18n.CpStrings
import cp.player.app.insights.AnnualNarrativeUiState
import cp.player.app.insights.AnnualNextChapterMix
import cp.player.app.ui.component.CpAutoSizeText
import cp.player.app.ui.component.CpConnectedChoice
import cp.player.app.ui.component.CpMorphShape
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.MorphingShape
import cp.player.app.ui.component.formatDurationCompact
import cp.player.app.ui.component.formatDurationShort
import cp.player.app.ui.poster.AnnualPosterStyle
import cp.player.app.ui.theme.CpMotion
import cp.player.core.ai.AiFeatureStatus
import cp.player.core.insights.AnnualNarrativeLens
import cp.player.core.insights.AnnualNarrativeSource
import cp.player.core.insights.AnnualReportData
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * 章节 6：收听癖好（完播 vs 跳过对撞条、来源分布、深夜最晚一次记录）。
 */
@Composable
internal fun HabitsChapter(
    report: AnnualReportData,
    strings: CpStrings,
    onPlayTrack: (String) -> Unit,
    onCoverLoadFailed: (mediaId: String?, failedUrl: String) -> Unit = { _, _ -> },
    narrativeState: AnnualNarrativeUiState? = null,
    notesHidden: Boolean = false,
) {
    val ins = strings.insights
    val totalPlays = report.playCount.coerceAtLeast(1)
    val completionPct = ((report.completedCount * 100f) / totalPlays).roundToInt().coerceIn(0, 100)
    val skipPct = ((report.skippedCount * 100f) / totalPlays).roundToInt().coerceIn(0, 100)

    ChapterStageLayout(
        leftWeight = 0.96f,
        rightWeight = 1.04f,
        leftContent = { _ ->
            ChapterEyebrowPill(text = ins.annualHabitsTag)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                BentoStatTile(
                    value = "$completionPct%",
                    label = ins.metricCompletionRate,
                    containerColor = annualTonalColor(MaterialTheme.colorScheme.primaryContainer),
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    border = annualTonalBorder(MaterialTheme.colorScheme.onPrimaryContainer),
                    shape = MaterialTheme.shapes.extraLarge,
                    modifier = Modifier.weight(1f),
                )
                BentoStatTile(
                    value = "$skipPct%",
                    label = ins.metricSkipRate,
                    containerColor = annualGlassColor(),
                    contentColor = MaterialTheme.colorScheme.tertiary,
                    border = annualGlassBorder(),
                    shape = MaterialTheme.shapes.extraLarge,
                    modifier = Modifier.weight(1f),
                )
            }

            // 完播 vs 跳过胶囊对撞条
            val compWeight = completionPct.coerceAtLeast(8).toFloat()
            val skipWeight = skipPct.coerceAtLeast(8).toFloat()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(16.dp)
                    .clip(CircleShape),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Box(
                    Modifier
                        .weight(compWeight)
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary),
                )
                Box(
                    Modifier
                        .weight(skipWeight)
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.tertiary),
                )
            }

            report.latestNightPlay?.let { night ->
                Surface(
                    shape = MaterialTheme.shapes.extraLarge,
                    color = Color(0xFF1A1D32).copy(alpha = 0.88f),
                    border = BorderStroke(1.dp, Color(0xFFB3C5FF).copy(alpha = 0.22f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.extraLarge)
                        .clickable { onPlayTrack(night.mediaId) },
                ) {
                    Row(
                        modifier = Modifier.padding(18.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Box(modifier = Modifier.size(56.dp)) {
                            AnnualCoverArt(
                                coverUrl = night.coverUrl,
                                seedKey = night.mediaId,
                                onCoverError = { failed -> onCoverLoadFailed(night.mediaId, failed) },
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clip(MaterialTheme.shapes.large),
                            )
                            Surface(
                                shape = CircleShape,
                                color = Color(0xFF283466),
                                border = BorderStroke(1.dp, Color(0xFFB3C5FF).copy(alpha = 0.45f)),
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .offset(x = 4.dp, y = 4.dp)
                                    .size(22.dp),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        Icons.Filled.Bedtime,
                                        contentDescription = null,
                                        tint = Color(0xFFB3C5FF),
                                        modifier = Modifier.size(13.dp),
                                    )
                                }
                            }
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            CpText(
                                text = ins.annualLatestNightTitle,
                                style = MaterialTheme.typography.labelMedium,
                                color = Color(0xFFB3C5FF),
                            )
                            CpText(
                                text = night.name,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                                maxLines = 2,
                            )
                            CpText(
                                text = "${night.artist} · ${ins.annualLatestNightTime(night.dateKey, "${pad2(night.hour)}:${pad2(night.minute)}")}",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xCCF2F4FF),
                                maxLines = 2,
                            )
                        }
                    }
                }
            }
        },
        rightContent = { _ ->
            if (report.sourceShares.isNotEmpty()) {
                val totalSourceMs = report.sourceShares.sumOf { it.playedMs }.coerceAtLeast(1L)
                Surface(
                    shape = MaterialTheme.shapes.extraLarge,
                    color = annualGlassColor(),
                    border = annualGlassBorder(),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        CpText(
                            text = ins.annualSourceBreakdownTitle,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.ExtraBold,
                        )
                        report.sourceShares.take(6).forEachIndexed { idx, src ->
                            val frac = (src.playedMs.toFloat() / totalSourceMs).coerceIn(0.05f, 1f)
                            val pct = ((src.playedMs * 100f) / totalSourceMs).roundToInt()
                            val barColor = if (idx == 0) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.tertiary.copy(alpha = (0.9f - idx * 0.12f).coerceAtLeast(0.45f))
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    CpText(
                                        text = ins.annualSourceName(src.sourceType),
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 2,
                                        modifier = Modifier.weight(1f),
                                    )
                                    CpText(
                                        text = "$pct% · ${formatDurationCompact(src.playedMs, strings)}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                AnnualPillMeter(
                                    fraction = frac,
                                    brush = SolidColor(barColor),
                                    height = 11.dp,
                                )
                            }
                        }
                    }
                }
            }

            val nightEcho = narrativeState?.narrative?.lyricEcho?.takeIf {
                !notesHidden && it.mediaId == report.latestNightPlay?.mediaId &&
                    it.mediaId != report.topTracks.firstOrNull()?.mediaId
            }
            if (nightEcho != null) {
                AnnualLyricEchoCard(
                    echo = nightEcho,
                    strings = strings,
                    onPlayTrack = onPlayTrack,
                )
            }

            if (!notesHidden && narrativeState != null) {
                AnnualEditorialNoteCard(
                    note = narrativeState.narrative.habitsNote,
                    isAi = narrativeState.narrative.source == AnnualNarrativeSource.AI,
                    isRefreshing = narrativeState.isRefreshing,
                    strings = strings,
                )
            }
        },
    )
}

/**
 * 章节 7：年度声音人格 · 呼吸形变图腾 + 4 维菱形雷达 + 能量条。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun PersonaChapter(
    report: AnnualReportData,
    strings: CpStrings,
    isActive: Boolean,
    narrativeState: AnnualNarrativeUiState? = null,
    notesHidden: Boolean = false,
) {
    val ins = strings.insights
    val radarValues = listOf(
        report.persona.radar.nocturnal,
        report.persona.radar.exploration,
        report.persona.radar.loyalty,
        report.persona.radar.immersion,
    )

    ChapterStageLayout(
        leftWeight = 1f,
        rightWeight = 1f,
        leftContent = { isWide ->
            Box(Modifier.fillMaxWidth()) {
                ChapterEyebrowPill(text = ins.annualPersonaTag)
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                val outerSize = if (isWide) 216.dp else 188.dp
                val innerSize = if (isWide) 156.dp else 134.dp
                Box(
                    modifier = Modifier.size(outerSize),
                    contentAlignment = Alignment.Center,
                ) {
                    MorphingShape(
                        from = MaterialShapes.SoftBurst,
                        to = MaterialShapes.Cookie9Sided,
                        periodMillis = 2600,
                        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.85f),
                        modifier = Modifier.size(outerSize),
                    )
                    MorphingShape(
                        from = MaterialShapes.Sunny,
                        to = MaterialShapes.Clover4Leaf,
                        periodMillis = 3200,
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.30f),
                        modifier = Modifier.size(innerSize),
                    )
                    Icon(
                        imageVector = Icons.Filled.AutoAwesome,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(if (isWide) 64.dp else 54.dp),
                    )
                }

                CpAutoSizeText(
                    text = ins.annualPersonaTitle(report.persona.id),
                    style = if (isWide) MaterialTheme.typography.displayMedium else MaterialTheme.typography.displaySmall,
                    fontWeight = FontWeight.Black,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    minFontSize = 24.sp,
                )

                Surface(
                    shape = MaterialTheme.shapes.extraLarge,
                    color = annualGlassColor(),
                    border = annualGlassBorder(),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    CpText(
                        text = ins.annualPersonaQuote(report.persona.id),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = Int.MAX_VALUE,
                        modifier = Modifier.padding(18.dp),
                    )
                }

                if (!notesHidden && narrativeState != null) {
                    AnnualEditorialNoteCard(
                        note = narrativeState.narrative.personaNote,
                        isAi = narrativeState.narrative.source == AnnualNarrativeSource.AI,
                        isRefreshing = narrativeState.isRefreshing,
                        strings = strings,
                    )
                }
            }
        },
        rightContent = { _ ->
            val animRadar = radarValues.mapIndexed { idx, v ->
                val target = if (isActive) v.coerceIn(0.12f, 1f) else 0.12f
                animateFloatAsState(
                    targetValue = target,
                    animationSpec = CpMotion.spatial(),
                    label = "radarVal-$idx",
                ).value
            }

            Surface(
                shape = MaterialTheme.shapes.extraLarge,
                color = annualGlassColor(),
                border = annualGlassBorder(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    CpText(
                        text = ins.annualRadarTitle,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )

                    PersonaDiamondRadar(
                        values = animRadar,
                        labels = ins.annualRadarLabels,
                        modifier = Modifier.fillMaxWidth().height(176.dp),
                    )

                    val radarBrush = Brush.horizontalGradient(
                        listOf(
                            MaterialTheme.colorScheme.primary,
                            MaterialTheme.colorScheme.tertiary,
                        ),
                    )
                    ins.annualRadarLabels.forEachIndexed { idx, label ->
                        val animVal = animRadar.getOrElse(idx) { 0.2f }
                        val pct = (radarValues.getOrElse(idx) { 0.2f } * 100).roundToInt()
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                CpText(
                                    text = label,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f),
                                )
                                CpText(
                                    text = "$pct%",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                            AnnualPillMeter(
                                fraction = animVal,
                                brush = radarBrush,
                                height = 11.dp,
                            )
                        }
                    }
                }
            }
        },
    )
}

@Composable
private fun PersonaDiamondRadar(
    values: List<Float>,
    labels: List<String>,
    modifier: Modifier = Modifier,
) {
    val primary = MaterialTheme.colorScheme.primary
    val tertiary = MaterialTheme.colorScheme.tertiary
    val gridColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f)

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(136.dp)) {
            val cx = size.width / 2f
            val cy = size.height / 2f
            val maxR = size.minDimension * 0.44f
            val angles = listOf(-90.0, 0.0, 90.0, 180.0).map { it * PI / 180.0 }

            listOf(0.33f, 0.66f, 1f).forEach { ring ->
                val p = Path()
                angles.forEachIndexed { idx, rad ->
                    val x = cx + (cos(rad) * maxR * ring).toFloat()
                    val y = cy + (sin(rad) * maxR * ring).toFloat()
                    if (idx == 0) p.moveTo(x, y) else p.lineTo(x, y)
                }
                p.close()
                drawPath(p, color = gridColor, style = Stroke(width = 1.5f))
            }

            angles.forEach { rad ->
                drawLine(
                    color = gridColor,
                    start = Offset(cx, cy),
                    end = Offset(cx + (cos(rad) * maxR).toFloat(), cy + (sin(rad) * maxR).toFloat()),
                    strokeWidth = 1.5f,
                )
            }

            val dataPath = Path()
            angles.forEachIndexed { idx, rad ->
                val v = values.getOrElse(idx) { 0.2f }.coerceIn(0.1f, 1f)
                val x = cx + (cos(rad) * maxR * v).toFloat()
                val y = cy + (sin(rad) * maxR * v).toFloat()
                if (idx == 0) dataPath.moveTo(x, y) else dataPath.lineTo(x, y)
            }
            dataPath.close()
            drawPath(
                path = dataPath,
                brush = Brush.linearGradient(listOf(primary.copy(alpha = 0.42f), tertiary.copy(alpha = 0.42f))),
            )
            drawPath(
                path = dataPath,
                color = primary,
                style = Stroke(width = 3f, cap = StrokeCap.Round),
            )
        }

        // 4 个方位标签
        labels.getOrNull(0)?.let {
            CpText(it, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.TopCenter))
        }
        labels.getOrNull(1)?.let {
            CpText(it, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.CenterEnd))
        }
        labels.getOrNull(2)?.let {
            CpText(it, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.BottomCenter))
        }
        labels.getOrNull(3)?.let {
            CpText(it, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.CenterStart))
        }
    }
}

/**
 * 章节 8：终章 · 封存与分享这一年（一键歌单 / 连播 / 海报导出 / 分享文案）。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)
@Composable
internal fun FinaleChapter(
    report: AnnualReportData,
    strings: CpStrings,
    savingPlaylist: Boolean,
    exportingPoster: Boolean,
    onPlayTopTracks: () -> Unit,
    onSavePlaylist: () -> Unit,
    onExportPoster: () -> Unit,
    onShareSummary: () -> Unit,
    onCoverLoadFailed: (mediaId: String?, failedUrl: String) -> Unit = { _, _ -> },
    narrativeState: AnnualNarrativeUiState? = null,
    notesHidden: Boolean = false,
    selectedLens: AnnualNarrativeLens = AnnualNarrativeLens.RADIO_DJ,
    onSelectLens: (AnnualNarrativeLens) -> Unit = {},
    nextMix: AnnualNextChapterMix? = null,
    generatingMix: Boolean = false,
    onGenerateNextMix: () -> Unit = {},
    onRemixNextMix: () -> Unit = {},
    onPlayNextMix: () -> Unit = {},
    onSaveNextMix: () -> Unit = {},
    posterStyle: AnnualPosterStyle = AnnualPosterStyle.CLASSIC_DATA,
    onSelectPosterStyle: (AnnualPosterStyle) -> Unit = {},
    onRefreshAiNotes: () -> Unit = {},
    onOpenAiSettings: () -> Unit = {},
) {
    val ins = strings.insights
    val collageShapes = remember {
        listOf(
            MaterialShapes.Sunny,
            MaterialShapes.Cookie9Sided,
            MaterialShapes.Clover4Leaf,
            MaterialShapes.Pentagon,
            MaterialShapes.Cookie12Sided,
            MaterialShapes.Pill,
        )
    }

    ChapterStageLayout(
        leftWeight = 1.05f,
        rightWeight = 0.95f,
        leftContent = { isWide ->
            ChapterEyebrowPill(text = ins.annualFinaleTag)

            CpAutoSizeText(
                text = ins.annualFinaleHeadline(report.year),
                style = if (isWide) MaterialTheme.typography.displayMedium else MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.Black,
                maxLines = 2,
                minFontSize = 24.sp,
            )

            if (report.coverMosaic.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    report.coverMosaic.take(6).forEachIndexed { idx, url ->
                        AnnualCoverArt(
                            coverUrl = url,
                            seedKey = url,
                            onCoverError = { failed -> onCoverLoadFailed(null, failed) },
                            modifier = Modifier
                                .size(if (isWide) 88.dp else 72.dp)
                                .clip(CpMorphShape(collageShapes[idx % collageShapes.size])),
                        )
                    }
                }
            }

            // 年度速览汇总卡片
            Surface(
                shape = MaterialTheme.shapes.extraLarge,
                color = annualGlassColor(),
                border = annualGlassBorder(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CpText(
                        text = ins.annualPersonaTitle(report.persona.id),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.ExtraBold,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 2,
                    )
                    val topTrack = report.topTracks.firstOrNull()?.name ?: ins.noData
                    val topArtist = report.topArtists.firstOrNull()?.name ?: ins.noData
                    CpText(
                        text = "${formatDurationShort(report.totalMs, strings)} · $topArtist · 《$topTrack》",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 3,
                    )
                }
            }

            if (!notesHidden && narrativeState != null) {
                val lenses = AnnualNarrativeLens.entries
                CpConnectedChoice(
                    selectedIndex = lenses.indexOf(selectedLens).coerceAtLeast(0),
                    labels = lenses.map(ins::annualAiLensName),
                    onSelect = { idx -> lenses.getOrNull(idx)?.let(onSelectLens) },
                    modifier = Modifier.fillMaxWidth(),
                )
                AnnualEditorialNoteCard(
                    note = narrativeState.narrative.finaleLetter,
                    isAi = narrativeState.narrative.source == AnnualNarrativeSource.AI,
                    isRefreshing = narrativeState.isRefreshing,
                    strings = strings,
                    titleOverride = ins.annualAiLetterTitle,
                    onRefreshClick = if (narrativeState.aiStatus == AiFeatureStatus.READY) onRefreshAiNotes else null,
                )
            }
        },
        rightContent = { _ ->
            Surface(
                shape = MaterialTheme.shapes.extraLarge,
                color = annualGlassColor(),
                border = annualGlassBorder(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Button(
                        onClick = onPlayTopTracks,
                        enabled = report.topTracks.isNotEmpty(),
                        shape = CircleShape,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                    ) {
                        Icon(Icons.AutoMirrored.Filled.QueueMusic, contentDescription = null)
                        Spacer(Modifier.width(10.dp))
                        CpText(ins.annualPlayTopTracks, fontWeight = FontWeight.Bold, maxLines = 2)
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        FilledTonalButton(
                            onClick = onSavePlaylist,
                            enabled = !savingPlaylist && report.topTracks.isNotEmpty(),
                            shape = MaterialTheme.shapes.extraLarge,
                            modifier = Modifier.weight(1f).heightIn(min = 54.dp),
                        ) {
                            Icon(Icons.Filled.PlaylistAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            CpText(ins.annualSavePlaylist, maxLines = 2)
                        }
                        FilledTonalButton(
                            onClick = onExportPoster,
                            enabled = !exportingPoster,
                            shape = MaterialTheme.shapes.extraLarge,
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                            ),
                            modifier = Modifier.weight(1f).heightIn(min = 54.dp),
                        ) {
                            Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            CpText(ins.annualExportPoster, maxLines = 2)
                        }
                    }

                    val posterStyles = AnnualPosterStyle.entries
                    CpConnectedChoice(
                        selectedIndex = posterStyles.indexOf(posterStyle).coerceAtLeast(0),
                        labels = listOf(ins.annualPosterStyleClassic, ins.annualPosterStyleChronicle),
                        onSelect = { idx -> posterStyles.getOrNull(idx)?.let(onSelectPosterStyle) },
                        modifier = Modifier.fillMaxWidth(),
                    )

                    OutlinedButton(
                        onClick = onShareSummary,
                        shape = CircleShape,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
                    ) {
                        Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        CpText(ins.annualShareSummary, maxLines = 2)
                    }

                    // 跨年续章歌单卡：把年度记忆接力到下一年
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = annualTonalColor(MaterialTheme.colorScheme.primaryContainer),
                        border = annualTonalBorder(MaterialTheme.colorScheme.onPrimaryContainer),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.AutoAwesome,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.size(17.dp),
                                    )
                                    CpText(
                                        text = ins.annualNextMixTitle,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    )
                                }
                                if (nextMix != null) {
                                    Row(
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .clickable(enabled = !generatingMix, onClick = onRemixNextMix)
                                            .padding(horizontal = 8.dp, vertical = 3.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Refresh,
                                            contentDescription = ins.annualNextMixRefresh,
                                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                            modifier = Modifier.size(13.dp),
                                        )
                                        CpText(
                                            text = ins.annualNextMixRefresh,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        )
                                    }
                                }
                            }

                            if (nextMix == null) {
                                CpText(
                                    text = ins.annualNextMixSubtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
                                    maxLines = 3,
                                )
                                FilledTonalButton(
                                    onClick = onGenerateNextMix,
                                    enabled = !generatingMix && report.topTracks.isNotEmpty(),
                                    shape = CircleShape,
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                                ) {
                                    Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    CpText(
                                        text = if (generatingMix) ins.annualNextMixGenerating else ins.annualNextMixGenerate,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 2,
                                    )
                                }
                            } else {
                                CpText(
                                    text = nextMix.themeNote,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.9f),
                                    maxLines = 4,
                                )
                                val preview = nextMix.tracks.take(4).joinToString(" · ") { "《${it.name}》" }
                                if (preview.isNotBlank()) {
                                    CpText(
                                        text = preview,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f),
                                        maxLines = 3,
                                    )
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Button(
                                        onClick = onPlayNextMix,
                                        shape = CircleShape,
                                        modifier = Modifier.weight(1f).heightIn(min = 42.dp),
                                    ) {
                                        Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        CpText(ins.annualNextMixPlay, style = MaterialTheme.typography.labelLarge, maxLines = 2)
                                    }
                                    FilledTonalButton(
                                        onClick = onSaveNextMix,
                                        enabled = !savingPlaylist,
                                        shape = CircleShape,
                                        modifier = Modifier.weight(1f).heightIn(min = 42.dp),
                                    ) {
                                        Icon(Icons.Filled.PlaylistAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        CpText(ins.annualNextMixSave, style = MaterialTheme.typography.labelLarge, maxLines = 2)
                                    }
                                }
                            }
                        }
                    }

                    if (!notesHidden && narrativeState != null &&
                        narrativeState.aiStatus != AiFeatureStatus.READY
                    ) {
                        Surface(
                            shape = MaterialTheme.shapes.large,
                            color = annualTonalColor(MaterialTheme.colorScheme.secondaryContainer),
                            border = annualTonalBorder(MaterialTheme.colorScheme.onSecondaryContainer),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(MaterialTheme.shapes.large)
                                .clickable(onClick = onOpenAiSettings),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.AutoAwesome,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.size(18.dp),
                                )
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    CpText(
                                        text = ins.annualAiSetupPromptTitle,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        maxLines = 2,
                                    )
                                    CpText(
                                        text = ins.annualAiSetupPromptNote,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.82f),
                                        maxLines = 3,
                                    )
                                }
                                Icon(
                                    imageVector = Icons.Filled.Tune,
                                    contentDescription = ins.annualAiSetupAction,
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                }
            }
        },
    )
}
