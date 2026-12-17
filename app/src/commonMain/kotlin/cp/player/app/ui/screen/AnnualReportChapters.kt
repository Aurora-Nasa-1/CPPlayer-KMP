package cp.player.app.ui.screen

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Repeat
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.graphics.shapes.RoundedPolygon
import coil3.compose.AsyncImage
import cp.player.app.i18n.CpStrings
import cp.player.app.insights.AnnualNarrativeUiState
import cp.player.app.insights.AnnualNextChapterMix
import cp.player.app.ui.component.CpAutoSizeText
import cp.player.app.ui.component.CpCircularWavyProgress
import cp.player.app.ui.component.CpConnectedChoice
import cp.player.app.ui.component.CpCoverPlaceholder
import cp.player.app.ui.component.CpMorphShape
import cp.player.app.ui.component.CpPlayingEqualizer
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.CpWavyProgress
import cp.player.app.ui.component.MorphingShape
import cp.player.app.ui.component.circadianColorForHour
import cp.player.app.ui.component.formatDurationCompact
import cp.player.app.ui.component.formatDurationShort
import cp.player.app.ui.poster.AnnualPosterStyle
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.LocalIsDarkTheme
import cp.player.app.ui.util.rememberCoverImageRequest
import cp.player.core.ai.AiFeatureStatus
import cp.player.core.insights.AnnualLyricEcho
import cp.player.core.insights.AnnualNarrativeLens
import cp.player.core.insights.AnnualNarrativeSource
import cp.player.core.insights.AnnualReportData
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private val WideChapterThreshold = 780.dp

/**
 * 章节 1：序幕 · 这一年的声浪起点。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)
@Composable
internal fun PrologueChapter(
    report: AnnualReportData,
    strings: CpStrings,
    onPlayTrack: (String) -> Unit,
    onCoverLoadFailed: (mediaId: String?, failedUrl: String) -> Unit = { _, _ -> },
    narrativeState: AnnualNarrativeUiState? = null,
    notesHidden: Boolean = false,
) {
    val ins = strings.insights
    val mosaicShapes = remember {
        listOf(
            MaterialShapes.Sunny,
            MaterialShapes.Cookie12Sided,
            MaterialShapes.Clover4Leaf,
            MaterialShapes.SoftBurst,
            MaterialShapes.Pentagon,
        )
    }

    ChapterStageLayout(
        leftWeight = 1.08f,
        rightWeight = 0.92f,
        leftContent = { isWide ->
            ChapterEyebrowPill(text = ins.annualPrologueTag)

            CpAutoSizeText(
                text = report.year.toString(),
                style = MaterialTheme.typography.displayLarge.copy(
                    fontSize = if (isWide) 132.sp else 96.sp,
                    letterSpacing = (-4).sp,
                    lineHeight = if (isWide) 128.sp else 94.sp,
                ),
                fontWeight = FontWeight.Black,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                minFontSize = 60.sp,
            )

            CpAutoSizeText(
                text = ins.annualPrologueHeadline(report.year),
                style = if (isWide) MaterialTheme.typography.displaySmall else MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.ExtraBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                minFontSize = 22.sp,
            )

            if (report.coverMosaic.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    report.coverMosaic.take(5).forEachIndexed { idx, url ->
                        val poly = mosaicShapes[idx % mosaicShapes.size]
                        val tileSize = when {
                            idx == 0 && isWide -> 114.dp
                            idx == 0 -> 96.dp
                            isWide -> 92.dp
                            else -> 76.dp
                        }
                        Box(
                            modifier = Modifier
                                .size(tileSize)
                                .clip(CpMorphShape(poly)),
                        ) {
                            AnnualCoverArt(
                                coverUrl = url,
                                seedKey = url,
                                onCoverError = { failed -> onCoverLoadFailed(null, failed) },
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                }
            }

            if (!notesHidden && narrativeState != null) {
                AnnualEditorialNoteCard(
                    note = narrativeState.narrative.prologueNote,
                    isAi = narrativeState.narrative.source == AnnualNarrativeSource.AI,
                    isRefreshing = narrativeState.isRefreshing,
                    strings = strings,
                )
            }
        },
        rightContent = { _ ->
            // 快速总览摘要条：一眼抓住全年体量
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                BentoStatTile(
                    value = formatDurationCompact(report.totalMs, strings),
                    label = ins.metricTotal,
                    containerColor = annualTonalColor(MaterialTheme.colorScheme.primaryContainer),
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    border = annualTonalBorder(MaterialTheme.colorScheme.onPrimaryContainer),
                    shape = MaterialTheme.shapes.extraLarge,
                    modifier = Modifier.weight(1f),
                )
                BentoStatTile(
                    value = ins.tracksLabel(report.uniqueTrackCount),
                    label = ins.annualActiveDays(report.activeDays),
                    containerColor = annualGlassColor(),
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    border = annualGlassBorder(),
                    shape = MaterialTheme.shapes.extraLarge,
                    modifier = Modifier.weight(1f),
                )
            }

            report.firstPlay?.let { first ->
                MomentSpotlightCard(
                    label = ins.annualFirstTrackLabel,
                    title = first.name,
                    subtitle = first.artist,
                    timeBadge = "${first.dateKey} · ${pad2(first.hour)}:${pad2(first.minute)}",
                    coverUrl = first.coverUrl,
                    seedKey = first.mediaId,
                    containerColor = annualTonalColor(MaterialTheme.colorScheme.primaryContainer),
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    border = annualTonalBorder(MaterialTheme.colorScheme.onPrimaryContainer),
                    shapePolygon = MaterialShapes.Cookie12Sided,
                    onClick = { onPlayTrack(first.mediaId) },
                    onCoverError = { failed -> onCoverLoadFailed(first.mediaId, failed) },
                )
            }

            report.latestPlay?.takeIf { it.startedAt != report.firstPlay?.startedAt }?.let { latest ->
                MomentSpotlightCard(
                    label = ins.annualLatestTrackLabel,
                    title = latest.name,
                    subtitle = latest.artist,
                    timeBadge = "${latest.dateKey} · ${pad2(latest.hour)}:${pad2(latest.minute)}",
                    coverUrl = latest.coverUrl,
                    seedKey = latest.mediaId,
                    containerColor = annualGlassColor(),
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    border = annualGlassBorder(),
                    shapePolygon = MaterialShapes.Clover4Leaf,
                    onClick = { onPlayTrack(latest.mediaId) },
                    onCoverError = { failed -> onCoverLoadFailed(latest.mediaId, failed) },
                )
            }
        },
    )
}

/**
 * 章节 2：体量 · 时间的重量（M3E Bento 异形几何拼图）。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun VolumeChapter(
    report: AnnualReportData,
    strings: CpStrings,
    isActive: Boolean,
) {
    val ins = strings.insights
    val totalMinutes = (report.totalMs / 60_000L).coerceAtLeast(0L)
    val countProgress by animateFloatAsState(
        targetValue = if (isActive) 1f else 0.18f,
        animationSpec = CpMotion.spatialSlow(),
        label = "volumeCount",
    )
    val animatedMs = (totalMinutes * countProgress).roundToInt() * 60_000L
    val movies = (totalMinutes / 115L).toInt().coerceAtLeast(1)
    val losslessPct = if (report.totalMs > 0L) {
        ((report.losslessMs * 100.0) / report.totalMs).roundToInt().coerceIn(0, 100)
    } else {
        0
    }
    val animLossless by animateFloatAsState(
        targetValue = if (isActive) (losslessPct / 100f).coerceIn(0.05f, 1f) else 0.05f,
        animationSpec = CpMotion.spatial(),
        label = "losslessProgress",
    )

    ChapterStageLayout(
        leftWeight = 1.05f,
        rightWeight = 0.95f,
        leftContent = { isWide ->
            ChapterEyebrowPill(text = ins.annualVolumeTag)

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.extraLarge,
                color = annualTonalColor(MaterialTheme.colorScheme.primaryContainer),
                border = annualTonalBorder(MaterialTheme.colorScheme.onPrimaryContainer),
            ) {
                Column(
                    modifier = Modifier.padding(if (isWide) 28.dp else 22.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    CpAutoSizeText(
                        text = formatDurationShort(animatedMs, strings),
                        style = MaterialTheme.typography.displayLarge.copy(
                            fontSize = if (isWide) 76.sp else 58.sp,
                            letterSpacing = (-2).sp,
                            lineHeight = if (isWide) 78.sp else 60.sp,
                        ),
                        fontWeight = FontWeight.Black,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        maxLines = 2,
                        minFontSize = 32.sp,
                    )
                    CpText(
                        text = ins.annualVolumeHeadline(formatDurationCompact(report.totalMs, strings)),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.88f),
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CpMorphShape(MaterialShapes.SoftBurst))
                                .background(MaterialTheme.colorScheme.primary),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Filled.AutoAwesome,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primary,
                        ) {
                            CpText(
                                text = ins.annualVolumeMovieEquivalent(movies),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 7.dp),
                            )
                        }
                    }
                }
            }

            // 无损 / Hi-Res 占比波浪仪表
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.extraLarge,
                color = annualGlassColor(),
                border = annualGlassBorder(),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        CpText(
                            text = ins.annualLosslessShare(losslessPct),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        CpText(
                            text = "$losslessPct%",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Black,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    CpWavyProgress(
                        progress = animLossless,
                        color = MaterialTheme.colorScheme.primary,
                        waveFlowing = isActive && losslessPct > 0,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
        rightContent = { _ ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                BentoStatTile(
                    value = "${report.playCount}",
                    label = ins.annualActiveDays(report.activeDays),
                    containerColor = annualTonalColor(MaterialTheme.colorScheme.tertiaryContainer),
                    contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                    border = annualTonalBorder(MaterialTheme.colorScheme.onTertiaryContainer),
                    shape = CircleShape,
                    modifier = Modifier.weight(1f),
                )
                BentoStatTile(
                    value = ins.tracksLabel(report.uniqueTrackCount),
                    label = ins.annualDiscoveries(report.newDiscoveryCount),
                    containerColor = annualTonalColor(MaterialTheme.colorScheme.secondaryContainer),
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    border = annualTonalBorder(MaterialTheme.colorScheme.onSecondaryContainer),
                    shape = MaterialTheme.shapes.extraLarge,
                    modifier = Modifier.weight(1f),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                BentoStatTile(
                    value = ins.annualArtistsCount(report.uniqueArtistCount),
                    label = ins.annualAlbumsCount(report.uniqueAlbumCount),
                    containerColor = annualGlassColor(),
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    border = annualGlassBorder(),
                    shape = MaterialTheme.shapes.extraLarge,
                    modifier = Modifier.weight(1f),
                )
                BentoStatTile(
                    value = "$losslessPct%",
                    label = ins.annualLosslessShare(losslessPct),
                    containerColor = annualGlassColor(),
                    contentColor = MaterialTheme.colorScheme.primary,
                    border = annualGlassBorder(),
                    shape = CircleShape,
                    modifier = Modifier.weight(1f),
                )
            }
        },
    )
}

/**
 * 章节 3：年度单曲 · 旋转 Sunny 黑胶执念。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun AnthemChapter(
    report: AnnualReportData,
    strings: CpStrings,
    playingTrackId: String?,
    onPlayTrack: (String) -> Unit,
    onCoverLoadFailed: (mediaId: String?, failedUrl: String) -> Unit = { _, _ -> },
    narrativeState: AnnualNarrativeUiState? = null,
    notesHidden: Boolean = false,
) {
    val ins = strings.insights
    val top = report.topTracks.firstOrNull()
    val spinTransition = rememberInfiniteTransition(label = "vinylSpin")
    val angle by spinTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 22_000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "vinylAngle",
    )

    if (top == null) {
        Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            CpText(ins.noData, style = MaterialTheme.typography.headlineLarge)
        }
        return
    }

    ChapterStageLayout(
        leftWeight = 1f,
        rightWeight = 1f,
        leftContent = { isWide ->
            Box(Modifier.fillMaxWidth()) {
                ChapterEyebrowPill(text = ins.annualAnthemTag)
            }

            val haloSize = if (isWide) 276.dp else 236.dp
            val vinylSize = if (isWide) 228.dp else 196.dp
            Box(
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                MorphingShape(
                    from = MaterialShapes.Sunny,
                    to = MaterialShapes.Cookie12Sided,
                    periodMillis = 3200,
                    color = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.24f),
                    modifier = Modifier.size(haloSize),
                )
                Box(
                    modifier = Modifier
                        .size(vinylSize)
                        .graphicsLayer { rotationZ = angle }
                        .clip(CpMorphShape(MaterialShapes.Cookie12Sided))
                        .clickable { onPlayTrack(top.mediaId) },
                ) {
                    AnnualCoverArt(
                        coverUrl = top.coverUrl,
                        seedKey = top.mediaId,
                        onCoverError = { failed -> onCoverLoadFailed(top.mediaId, failed) },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    border = annualTonalBorder(MaterialTheme.colorScheme.onPrimaryContainer),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .clickable { onPlayTrack(top.mediaId) },
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (playingTrackId == top.mediaId) {
                            CpPlayingEqualizer(isPlaying = true, barColor = MaterialTheme.colorScheme.onPrimaryContainer)
                        } else {
                            Icon(
                                Icons.Filled.PlayArrow,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        CpText(
                            text = formatDurationShort(top.playedMs, strings),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                }
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                CpAutoSizeText(
                    text = top.name,
                    style = if (isWide) MaterialTheme.typography.displaySmall else MaterialTheme.typography.headlineLarge,
                    fontWeight = FontWeight.Black,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    minFontSize = 22.sp,
                )
                CpText(
                    text = top.artist,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        },
        rightContent = { _ ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                StatChipCard(
                    icon = Icons.Filled.Repeat,
                    text = ins.annualAnthemRepeats(top.playCount),
                    containerColor = annualTonalColor(MaterialTheme.colorScheme.primaryContainer),
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    border = annualTonalBorder(MaterialTheme.colorScheme.onPrimaryContainer),
                    modifier = Modifier.weight(1f),
                )
                if (top.maxConsecutivePlays > 1) {
                    StatChipCard(
                        icon = Icons.Filled.LocalFireDepartment,
                        text = ins.annualAnthemStreak(top.maxConsecutivePlays),
                        containerColor = annualTonalColor(MaterialTheme.colorScheme.tertiaryContainer),
                        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                        border = annualTonalBorder(MaterialTheme.colorScheme.onTertiaryContainer),
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            val peakDayKey = top.peakDayKey
            if (peakDayKey != null && top.peakDayCount > 1) {
                Surface(
                    shape = CircleShape,
                    color = annualGlassColor(),
                    border = annualGlassBorder(),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    CpText(
                        text = ins.annualAnthemPeakDay(peakDayKey, top.peakDayCount),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
                    )
                }
            }

            if (report.topTracks.size > 1) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    report.topTracks.drop(1).take(4).forEachIndexed { idx, track ->
                        AnnualRankTrackRow(
                            rank = idx + 2,
                            title = track.name,
                            subtitle = "${track.artist} · ${track.playCount}x",
                            durationText = formatDurationCompact(track.playedMs, strings),
                            coverUrl = track.coverUrl,
                            seedKey = track.mediaId,
                            playing = playingTrackId == track.mediaId,
                            onClick = { onPlayTrack(track.mediaId) },
                            onCoverError = { failed -> onCoverLoadFailed(track.mediaId, failed) },
                        )
                    }
                }
            }

            val anthemEcho = narrativeState?.narrative?.lyricEcho?.takeIf {
                !notesHidden && it.mediaId == top.mediaId
            }
            if (anthemEcho != null) {
                AnnualLyricEchoCard(
                    echo = anthemEcho,
                    strings = strings,
                    onPlayTrack = onPlayTrack,
                )
            }
        },
    )
}

/**
 * 章节 4：挚爱歌手 & 常驻专辑。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun MuseChapter(
    report: AnnualReportData,
    strings: CpStrings,
    onCoverLoadFailed: (mediaId: String?, failedUrl: String) -> Unit = { _, _ -> },
) {
    val ins = strings.insights
    val topArtist = report.topArtists.firstOrNull()

    ChapterStageLayout(
        leftWeight = 1.05f,
        rightWeight = 0.95f,
        leftContent = { isWide ->
            ChapterEyebrowPill(text = ins.annualMuseTag)

            if (topArtist != null) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.extraLarge,
                    color = annualTonalColor(MaterialTheme.colorScheme.secondaryContainer),
                    border = annualTonalBorder(MaterialTheme.colorScheme.onSecondaryContainer),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(if (isWide) 22.dp else 18.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(18.dp),
                    ) {
                        val ringSize = if (isWide) 120.dp else 104.dp
                        val avatarSize = if (isWide) 88.dp else 76.dp
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(ringSize)) {
                            CpCircularWavyProgress(
                                progress = (topArtist.sharePercent / 100f).coerceIn(0.08f, 1f),
                                modifier = Modifier.size(ringSize),
                                color = MaterialTheme.colorScheme.primary,
                                trackColor = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.16f),
                            )
                            Box(
                                modifier = Modifier
                                    .size(avatarSize)
                                    .clip(CpMorphShape(MaterialShapes.Cookie9Sided)),
                            ) {
                                AnnualCoverArt(
                                    coverUrl = topArtist.coverUrl,
                                    seedKey = topArtist.name,
                                    onCoverError = { failed -> onCoverLoadFailed(null, failed) },
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            CpAutoSizeText(
                                text = topArtist.name,
                                style = if (isWide) MaterialTheme.typography.headlineLarge else MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.Black,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                maxLines = 2,
                                minFontSize = 20.sp,
                            )
                            CpText(
                                text = ins.annualMuseShare(topArtist.sharePercent),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            topArtist.topTrackName?.let { sig ->
                                CpText(
                                    text = ins.annualMuseSignatureTrack(sig),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.84f),
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }

                if (report.topArtists.size > 1) {
                    val maxArtistMs = topArtist.playedMs.coerceAtLeast(1L)
                    Surface(
                        shape = MaterialTheme.shapes.extraLarge,
                        color = annualGlassColor(),
                        border = annualGlassBorder(),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            report.topArtists.drop(1).take(4).forEachIndexed { idx, artist ->
                                val frac = (artist.playedMs.toFloat() / maxArtistMs).coerceIn(0.06f, 1f)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    CpText(
                                        text = "0${idx + 2}",
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.Black,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                    Box(
                                        modifier = Modifier
                                            .size(38.dp)
                                            .clip(MaterialTheme.shapes.medium),
                                    ) {
                                        AnnualCoverArt(
                                            coverUrl = artist.coverUrl,
                                            seedKey = artist.name,
                                            onCoverError = { failed -> onCoverLoadFailed(null, failed) },
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    }
                                    Column(Modifier.weight(1f)) {
                                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                            CpText(
                                                text = artist.name,
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                modifier = Modifier.weight(1f),
                                            )
                                            CpText(
                                                text = formatDurationCompact(artist.playedMs, strings),
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                        Spacer(Modifier.height(5.dp))
                                        Box(
                                            Modifier
                                                .fillMaxWidth()
                                                .height(9.dp)
                                                .clip(CircleShape)
                                                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)),
                                        ) {
                                            Box(
                                                Modifier
                                                    .fillMaxWidth(frac)
                                                    .height(9.dp)
                                                    .clip(CircleShape)
                                                    .background(
                                                        Brush.horizontalGradient(
                                                            listOf(
                                                                MaterialTheme.colorScheme.primary,
                                                                MaterialTheme.colorScheme.tertiary,
                                                            ),
                                                        ),
                                                    ),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        rightContent = { _ ->
            if (report.topAlbums.isNotEmpty()) {
                CpText(
                    text = ins.annualTopAlbumsTitle,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.ExtraBold,
                )
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    report.topAlbums.take(4).forEachIndexed { idx, album ->
                        Surface(
                            shape = MaterialTheme.shapes.extraLarge,
                            color = annualGlassColor(),
                            border = annualGlassBorder(),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(58.dp)
                                        .clip(MaterialTheme.shapes.large),
                                ) {
                                    AnnualCoverArt(
                                        coverUrl = album.coverUrl,
                                        seedKey = album.key,
                                        onCoverError = { failed -> onCoverLoadFailed(null, failed) },
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    CpText(
                                        text = "#${idx + 1} ${album.name}",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                    )
                                    CpText(
                                        text = album.artist,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                    )
                                }
                                Surface(
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f),
                                ) {
                                    CpText(
                                        text = formatDurationCompact(album.playedMs, strings),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
    )
}

/**
 * 章节 5：四季流变与昼夜节拍（12 个月弹性胶囊柱 + 24 小时昼夜声波 + 巅峰听歌日 + 最长连续区间）。
 */
@Composable
internal fun RhythmChapter(
    report: AnnualReportData,
    strings: CpStrings,
    isActive: Boolean,
    onCoverLoadFailed: (mediaId: String?, failedUrl: String) -> Unit = { _, _ -> },
    narrativeState: AnnualNarrativeUiState? = null,
    notesHidden: Boolean = false,
) {
    val ins = strings.insights
    var selectedMonth by remember(report.year) {
        mutableStateOf(report.peakMonth ?: report.monthly.firstOrNull { it.playedMs > 0 }?.month ?: 1)
    }
    val selectedPoint = report.monthly.firstOrNull { it.month == selectedMonth }
    val maxMonthMs = (report.monthly.maxOfOrNull { it.playedMs } ?: 0L).coerceAtLeast(1L)
    val maxHourMs = (report.hourBuckets.maxOrNull() ?: 0L).coerceAtLeast(1L)

    ChapterStageLayout(
        leftWeight = 1.05f,
        rightWeight = 0.95f,
        leftContent = { isWide ->
            ChapterEyebrowPill(text = ins.annualRhythmTag)

            report.peakMonth?.let { pm ->
                val pMs = report.monthly.firstOrNull { it.month == pm }?.playedMs ?: 0L
                CpText(
                    text = ins.annualPeakMonthLabel(pm, formatDurationShort(pMs, strings)),
                    style = if (isWide) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Black,
                )
            }

            // 12 个月弹性胶囊山峰柱状图
            val chartHeight = if (isWide) 182.dp else 148.dp
            val barMaxHeight = if (isWide) 148f else 118f
            Surface(
                shape = MaterialTheme.shapes.extraLarge,
                color = annualGlassColor(),
                border = annualGlassBorder(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().height(chartHeight),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.Bottom,
                    ) {
                        report.monthly.forEach { pt ->
                            val isSel = pt.month == selectedMonth
                            val targetFrac = if (isActive) {
                                (pt.playedMs.toFloat() / maxMonthMs).coerceIn(0.08f, 1f)
                            } else {
                                0.08f
                            }
                            val animFrac by animateFloatAsState(
                                targetValue = targetFrac,
                                animationSpec = CpMotion.spatial(),
                                label = "month-${pt.month}",
                            )
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(MaterialTheme.shapes.small)
                                    .clickable { selectedMonth = pt.month },
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Bottom,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height((barMaxHeight * animFrac).dp)
                                        .clip(CircleShape)
                                        .background(
                                            when {
                                                isSel -> MaterialTheme.colorScheme.tertiary
                                                pt.month == report.peakMonth -> MaterialTheme.colorScheme.primary
                                                pt.playedMs > 0L -> MaterialTheme.colorScheme.primary.copy(alpha = 0.50f)
                                                else -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
                                            },
                                        ),
                                )
                                Spacer(Modifier.height(6.dp))
                                CpText(
                                    text = pt.month.toString(),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (isSel) FontWeight.Bold else FontWeight.Normal,
                                    color = if (isSel) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                    selectedPoint?.let { sp ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            CpText(
                                text = "${ins.annualMonthShort(sp.month)} · ${formatDurationShort(sp.playedMs, strings)} (${sp.playCount}x)",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f),
                            )
                            sp.topTrackName?.let { topName ->
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(30.dp)
                                            .clip(MaterialTheme.shapes.small),
                                    ) {
                                        AnnualCoverArt(
                                            coverUrl = sp.topTrackCoverUrl,
                                            seedKey = topName,
                                            onCoverError = { failed -> onCoverLoadFailed(null, failed) },
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    }
                                    CpText(
                                        text = topName,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        maxLines = 1,
                                        modifier = Modifier.width(124.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (!notesHidden && narrativeState != null) {
                AnnualEditorialNoteCard(
                    note = narrativeState.narrative.rhythmNote,
                    isAi = narrativeState.narrative.source == AnnualNarrativeSource.AI,
                    isRefreshing = narrativeState.isRefreshing,
                    strings = strings,
                )
            }
        },
        rightContent = { _ ->
            // 24 小时昼夜声波条（按小时昼夜色彩分布）
            Surface(
                shape = MaterialTheme.shapes.extraLarge,
                color = annualGlassColor(),
                border = annualGlassBorder(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CpText(
                            text = ins.annualHourlyStripTitle,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        report.peakHour?.let { ph ->
                            CpText(
                                text = ins.sonicRingPeakHour(ph),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = circadianColorForHour(ph),
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth().height(64.dp),
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                        verticalAlignment = Alignment.Bottom,
                    ) {
                        for (h in 0 until 24) {
                            val ms = report.hourBuckets.getOrElse(h) { 0L }
                            val frac = if (isActive) (ms.toFloat() / maxHourMs).coerceIn(0.10f, 1f) else 0.10f
                            val animFrac by animateFloatAsState(
                                targetValue = frac,
                                animationSpec = CpMotion.spatial(),
                                label = "hour-$h",
                            )
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height((58 * animFrac).dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (ms > 0L) circadianColorForHour(h) else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f),
                                    ),
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        listOf("00:00", "06:00", "12:00", "18:00", "23:00").forEach { label ->
                            CpText(
                                text = label,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            report.peakDay?.let { pd ->
                Surface(
                    shape = MaterialTheme.shapes.extraLarge,
                    color = annualTonalColor(MaterialTheme.colorScheme.tertiaryContainer),
                    border = annualTonalBorder(MaterialTheme.colorScheme.onTertiaryContainer),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(18.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            CpText(
                                text = ins.annualPeakDayTitle(pd.dateKey),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.8f),
                            )
                            CpText(
                                text = ins.daySummary(formatDurationShort(pd.playedMs, strings), pd.playCount),
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Black,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                            )
                            if (!pd.topTrackName.isNullOrBlank() && pd.topTrackCount > 1) {
                                CpText(
                                    text = "${pd.topTrackName} × ${pd.topTrackCount}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.85f),
                                    maxLines = 1,
                                )
                            }
                        }
                        if (!pd.topTrackName.isNullOrBlank()) {
                            Box(
                                modifier = Modifier
                                    .size(58.dp)
                                    .clip(MaterialTheme.shapes.large),
                            ) {
                                AnnualCoverArt(
                                    coverUrl = pd.topTrackCoverUrl,
                                    seedKey = pd.dateKey,
                                    onCoverError = { failed -> onCoverLoadFailed(null, failed) },
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        }
                    }
                }
            }

            val streakStart = report.longestStreak.startDateKey
            val streakEnd = report.longestStreak.endDateKey
            if (report.longestStreak.days > 0 && streakStart != null && streakEnd != null) {
                Surface(
                    shape = CircleShape,
                    color = annualGlassColor(),
                    border = annualGlassBorder(),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    CpText(
                        text = ins.annualStreakWindow(
                            report.longestStreak.days,
                            streakStart,
                            streakEnd,
                        ),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
                    )
                }
            }
        },
    )
}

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
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clip(MaterialTheme.shapes.large),
                            ) {
                                AnnualCoverArt(
                                    coverUrl = night.coverUrl,
                                    seedKey = night.mediaId,
                                    onCoverError = { failed -> onCoverLoadFailed(night.mediaId, failed) },
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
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
                                maxLines = 1,
                            )
                            CpText(
                                text = "${night.artist} · ${ins.annualLatestNightTime(night.dateKey, "${pad2(night.hour)}:${pad2(night.minute)}")}",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xCCF2F4FF),
                                maxLines = 1,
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
                                        modifier = Modifier.weight(1f),
                                    )
                                    CpText(
                                        text = "$pct% · ${formatDurationCompact(src.playedMs, strings)}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .height(11.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)),
                                ) {
                                    Box(
                                        Modifier
                                            .fillMaxWidth(frac)
                                            .height(11.dp)
                                            .clip(CircleShape)
                                            .background(barColor),
                                    )
                                }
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
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .height(11.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)),
                            ) {
                                Box(
                                    Modifier
                                        .fillMaxWidth(animVal)
                                        .height(11.dp)
                                        .clip(CircleShape)
                                        .background(
                                            Brush.horizontalGradient(
                                                listOf(
                                                    MaterialTheme.colorScheme.primary,
                                                    MaterialTheme.colorScheme.tertiary,
                                                ),
                                            ),
                                        ),
                                )
                            }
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
            val angles = listOf(-90.0, 0.0, 90.0, 180.0).map { it * kotlin.math.PI / 180.0 }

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
                        Box(
                            modifier = Modifier
                                .size(if (isWide) 88.dp else 72.dp)
                                .clip(CpMorphShape(collageShapes[idx % collageShapes.size])),
                        ) {
                            AnnualCoverArt(
                                coverUrl = url,
                                seedKey = url,
                                onCoverError = { failed -> onCoverLoadFailed(null, failed) },
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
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
                    )
                    val topTrack = report.topTracks.firstOrNull()?.name ?: ins.noData
                    val topArtist = report.topArtists.firstOrNull()?.name ?: ins.noData
                    CpText(
                        text = "${formatDurationShort(report.totalMs, strings)} · $topArtist · 《$topTrack》",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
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
                        modifier = Modifier.fillMaxWidth().height(56.dp),
                    ) {
                        Icon(Icons.AutoMirrored.Filled.QueueMusic, contentDescription = null)
                        Spacer(Modifier.width(10.dp))
                        CpText(ins.annualPlayTopTracks, fontWeight = FontWeight.Bold)
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        FilledTonalButton(
                            onClick = onSavePlaylist,
                            enabled = !savingPlaylist && report.topTracks.isNotEmpty(),
                            shape = MaterialTheme.shapes.extraLarge,
                            modifier = Modifier.weight(1f).height(54.dp),
                        ) {
                            Icon(Icons.Filled.PlaylistAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            CpText(ins.annualSavePlaylist, maxLines = 1)
                        }
                        FilledTonalButton(
                            onClick = onExportPoster,
                            enabled = !exportingPoster,
                            shape = MaterialTheme.shapes.extraLarge,
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                            ),
                            modifier = Modifier.weight(1f).height(54.dp),
                        ) {
                            Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            CpText(ins.annualExportPoster, maxLines = 1)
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
                        modifier = Modifier.fillMaxWidth().height(50.dp),
                    ) {
                        Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        CpText(ins.annualShareSummary)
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
                                )
                                FilledTonalButton(
                                    onClick = onGenerateNextMix,
                                    enabled = !generatingMix && report.topTracks.isNotEmpty(),
                                    shape = CircleShape,
                                    modifier = Modifier.fillMaxWidth().height(44.dp),
                                ) {
                                    Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    CpText(
                                        text = if (generatingMix) ins.annualNextMixGenerating else ins.annualNextMixGenerate,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                            } else {
                                CpText(
                                    text = nextMix.themeNote,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.9f),
                                    maxLines = 2,
                                )
                                val preview = nextMix.tracks.take(4).joinToString(" · ") { "《${it.name}》" }
                                if (preview.isNotBlank()) {
                                    CpText(
                                        text = preview,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.78f),
                                        maxLines = 2,
                                    )
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Button(
                                        onClick = onPlayNextMix,
                                        shape = CircleShape,
                                        modifier = Modifier.weight(1f).height(42.dp),
                                    ) {
                                        Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        CpText(ins.annualNextMixPlay, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                                    }
                                    FilledTonalButton(
                                        onClick = onSaveNextMix,
                                        enabled = !savingPlaylist,
                                        shape = CircleShape,
                                        modifier = Modifier.weight(1f).height(42.dp),
                                    ) {
                                        Icon(Icons.Filled.PlaylistAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        CpText(ins.annualNextMixSave, style = MaterialTheme.typography.labelLarge, maxLines = 1)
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
                                    )
                                    CpText(
                                        text = ins.annualAiSetupPromptNote,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.82f),
                                        maxLines = 2,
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

// ============================================================
// 自适应舞台容器 & 公共 M3E 积木
// ============================================================

@Composable
private fun ChapterStageLayout(
    leftWeight: Float = 1f,
    rightWeight: Float = 1f,
    leftContent: @Composable ColumnScope.(isWide: Boolean) -> Unit,
    rightContent: @Composable ColumnScope.(isWide: Boolean) -> Unit,
) {
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isWide = maxWidth >= WideChapterThreshold
        if (isWide) {
            val leftScroll = rememberScrollState()
            val rightScroll = rememberScrollState()
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 36.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(28.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier
                        .weight(leftWeight)
                        .fillMaxHeight()
                        .verticalScroll(leftScroll),
                    verticalArrangement = Arrangement.Center,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        leftContent(true)
                    }
                    Spacer(Modifier.height(92.dp))
                }
                Column(
                    modifier = Modifier
                        .weight(rightWeight)
                        .fillMaxHeight()
                        .verticalScroll(rightScroll),
                    verticalArrangement = Arrangement.Center,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        rightContent(true)
                    }
                    Spacer(Modifier.height(92.dp))
                }
            }
        } else {
            val scroll = rememberScrollState()
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(scroll)
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                leftContent(false)
                rightContent(false)
                Spacer(Modifier.height(92.dp))
            }
        }
    }
}

@Composable
private fun annualGlassColor(): Color {
    val isDark = LocalIsDarkTheme.current
    return MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = if (isDark) 0.56f else 0.74f)
}

@Composable
private fun annualGlassBorder(): BorderStroke {
    val isDark = LocalIsDarkTheme.current
    return BorderStroke(
        width = 1.dp,
        color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (isDark) 0.13f else 0.08f),
    )
}

@Composable
private fun annualTonalColor(container: Color): Color {
    val isDark = LocalIsDarkTheme.current
    return container.copy(alpha = if (isDark) 0.78f else 0.88f)
}

@Composable
private fun annualTonalBorder(onContainer: Color): BorderStroke =
    BorderStroke(width = 1.dp, color = onContainer.copy(alpha = 0.15f))

@Composable
internal fun ChapterEyebrowPill(text: String) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.90f),
        border = annualTonalBorder(MaterialTheme.colorScheme.onPrimaryContainer),
    ) {
        CpText(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun MomentSpotlightCard(
    label: String,
    title: String,
    subtitle: String,
    timeBadge: String,
    coverUrl: String?,
    seedKey: String,
    containerColor: Color,
    contentColor: Color,
    border: BorderStroke,
    shapePolygon: RoundedPolygon,
    onClick: () -> Unit,
    onCoverError: ((failedUrl: String) -> Unit)? = null,
) {
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = containerColor,
        border = border,
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.extraLarge)
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(76.dp)
                    .clip(CpMorphShape(shapePolygon)),
            ) {
                AnnualCoverArt(
                    coverUrl = coverUrl,
                    seedKey = seedKey,
                    onCoverError = onCoverError,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                CpText(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    color = contentColor.copy(alpha = 0.76f),
                    maxLines = 1,
                )
                CpText(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.ExtraBold,
                    color = contentColor,
                    maxLines = 1,
                )
                CpText(
                    text = "$subtitle · $timeBadge",
                    style = MaterialTheme.typography.bodySmall,
                    color = contentColor.copy(alpha = 0.84f),
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun BentoStatTile(
    value: String,
    label: String,
    containerColor: Color,
    contentColor: Color,
    shape: Shape,
    border: BorderStroke? = null,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = shape,
        color = containerColor,
        border = border,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            CpAutoSizeText(
                text = value,
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.Black,
                color = contentColor,
                maxLines = 1,
                minFontSize = 20.sp,
            )
            CpText(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = contentColor.copy(alpha = 0.84f),
                maxLines = 2,
            )
        }
    }
}

@Composable
private fun StatChipCard(
    icon: ImageVector,
    text: String,
    containerColor: Color,
    contentColor: Color,
    border: BorderStroke? = null,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = containerColor,
        border = border,
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(icon, contentDescription = null, tint = contentColor, modifier = Modifier.size(18.dp))
            CpText(
                text = text,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = contentColor,
                maxLines = 2,
            )
        }
    }
}

@Composable
private fun AnnualRankTrackRow(
    rank: Int,
    title: String,
    subtitle: String,
    durationText: String,
    coverUrl: String?,
    seedKey: String,
    playing: Boolean,
    onClick: () -> Unit,
    onCoverError: ((failedUrl: String) -> Unit)? = null,
) {
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = if (playing) annualTonalColor(MaterialTheme.colorScheme.primaryContainer) else annualGlassColor(),
        border = if (playing) annualTonalBorder(MaterialTheme.colorScheme.onPrimaryContainer) else annualGlassBorder(),
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.extraLarge)
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            CpText(
                text = "0$rank",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Black,
                color = MaterialTheme.colorScheme.primary,
            )
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(MaterialTheme.shapes.medium),
            ) {
                AnnualCoverArt(
                    coverUrl = coverUrl,
                    seedKey = seedKey,
                    onCoverError = onCoverError,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Column(Modifier.weight(1f)) {
                CpText(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                )
                CpText(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            if (playing) {
                CpPlayingEqualizer(isPlaying = true)
            } else {
                CpText(
                    text = durationText,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
internal fun AnnualCoverStack(
    covers: List<String>,
    tileSize: Dp = 40.dp,
    maxCount: Int = 3,
    onCoverError: ((failedUrl: String) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val items = remember(covers, maxCount) {
        covers.asSequence().filter { it.isNotBlank() }.distinct().take(maxCount).toList()
    }
    if (items.isEmpty()) return
    val step = tileSize * 0.58f
    val totalWidth = tileSize + step * (items.size - 1)
    Box(modifier = modifier.width(totalWidth).height(tileSize)) {
        for (idx in items.indices.reversed()) {
            val url = items[idx]
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.surfaceContainerHigh),
                shadowElevation = 2.dp,
                modifier = Modifier
                    .offset(x = step * idx)
                    .size(tileSize),
            ) {
                AnnualCoverArt(
                    coverUrl = url,
                    seedKey = url,
                    onCoverError = onCoverError,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}

@Composable
internal fun AnnualCoverArt(
    coverUrl: String?,
    seedKey: String,
    modifier: Modifier = Modifier,
    onCoverError: ((failedUrl: String) -> Unit)? = null,
) {
    Box(modifier = modifier) {
        CpCoverPlaceholder(modifier = Modifier.fillMaxSize())
        if (!coverUrl.isNullOrBlank()) {
            AsyncImage(
                model = rememberCoverImageRequest(coverUrl, targetPx = 320),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                onError = { _ -> onCoverError?.invoke(coverUrl) },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
private fun AnnualEditorialNoteCard(
    note: String,
    isAi: Boolean,
    isRefreshing: Boolean,
    strings: CpStrings,
    modifier: Modifier = Modifier,
    titleOverride: String? = null,
    onRefreshClick: (() -> Unit)? = null,
) {
    val ins = strings.insights
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = annualGlassColor(),
        border = annualGlassBorder(),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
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
                        imageVector = if (isAi) Icons.Filled.AutoAwesome else Icons.Filled.MusicNote,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(15.dp),
                    )
                    CpText(
                        text = titleOverride ?: if (isAi) ins.annualAiBadgeAi else ins.annualAiBadgeLocal,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                when {
                    isRefreshing -> CpText(
                        text = ins.annualAiRefreshing,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    onRefreshClick != null -> Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable(onClick = onRefreshClick)
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Refresh,
                            contentDescription = ins.annualAiRefreshAction,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(13.dp),
                        )
                        CpText(
                            text = ins.annualAiRefreshAction,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
            CpText(
                text = note,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
private fun AnnualLyricEchoCard(
    echo: AnnualLyricEcho,
    strings: CpStrings,
    onPlayTrack: (String) -> Unit,
) {
    val ins = strings.insights
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = annualTonalColor(MaterialTheme.colorScheme.tertiaryContainer),
        border = annualTonalBorder(MaterialTheme.colorScheme.onTertiaryContainer),
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.extraLarge)
            .clickable { onPlayTrack(echo.mediaId) },
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            CpText(
                text = ins.annualLyricEchoTag,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.78f),
            )
            CpText(
                text = "“${echo.quote}”",
                style = MaterialTheme.typography.titleMedium.copy(fontStyle = FontStyle.Italic),
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
            )
            CpText(
                text = "《${echo.trackName}》· ${echo.artist} — ${echo.reflection}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.86f),
                maxLines = 2,
            )
        }
    }
}

private fun pad2(v: Int): String = if (v < 10) "0$v" else v.toString()
