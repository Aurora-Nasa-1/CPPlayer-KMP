package cp.player.app.ui.screen

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cp.player.app.i18n.CpStrings
import cp.player.app.insights.AnnualNarrativeUiState
import cp.player.app.ui.component.CpAutoSizeText
import cp.player.app.ui.component.CpCircularWavyProgress
import cp.player.app.ui.component.CpMorphShape
import cp.player.app.ui.component.CpPlayingEqualizer
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.CpWavyProgress
import cp.player.app.ui.component.MorphingShape
import cp.player.app.ui.component.circadianColorForHour
import cp.player.app.ui.component.formatDurationCompact
import cp.player.app.ui.component.formatDurationShort
import cp.player.app.ui.theme.CpMotion
import cp.player.core.insights.AnnualNarrativeSource
import cp.player.core.insights.AnnualReportData
import kotlin.math.roundToInt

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
                        AnnualCoverArt(
                            coverUrl = url,
                            seedKey = url,
                            onCoverError = { failed -> onCoverLoadFailed(null, failed) },
                            modifier = Modifier
                                .size(tileSize)
                                .clip(CpMorphShape(poly)),
                        )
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
                        maxLines = 2,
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
                            modifier = Modifier.weight(1f, fill = false),
                        ) {
                            CpText(
                                text = ins.annualVolumeMovieEquivalent(movies),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimary,
                                maxLines = 2,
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
                            maxLines = 2,
                            modifier = Modifier.weight(1f),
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
                AnnualCoverArt(
                    coverUrl = top.coverUrl,
                    seedKey = top.mediaId,
                    onCoverError = { failed -> onCoverLoadFailed(top.mediaId, failed) },
                    modifier = Modifier
                        .size(vinylSize)
                        .graphicsLayer { rotationZ = angle }
                        .clip(CpMorphShape(MaterialShapes.Cookie12Sided))
                        .clickable { onPlayTrack(top.mediaId) },
                )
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
                    maxLines = 2,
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
                        maxLines = 2,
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
                            AnnualCoverArt(
                                coverUrl = topArtist.coverUrl,
                                seedKey = topArtist.name,
                                onCoverError = { failed -> onCoverLoadFailed(null, failed) },
                                modifier = Modifier
                                    .size(avatarSize)
                                    .clip(CpMorphShape(MaterialShapes.Cookie9Sided)),
                            )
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
                                maxLines = 2,
                            )
                            topArtist.topTrackName?.let { sig ->
                                CpText(
                                    text = ins.annualMuseSignatureTrack(sig),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.84f),
                                    maxLines = 2,
                                )
                            }
                        }
                    }
                }

                if (report.topArtists.size > 1) {
                    val maxArtistMs = topArtist.playedMs.coerceAtLeast(1L)
                    val artistBrush = Brush.horizontalGradient(
                        listOf(
                            MaterialTheme.colorScheme.primary,
                            MaterialTheme.colorScheme.tertiary,
                        ),
                    )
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
                                    AnnualCoverArt(
                                        coverUrl = artist.coverUrl,
                                        seedKey = artist.name,
                                        onCoverError = { failed -> onCoverLoadFailed(null, failed) },
                                        modifier = Modifier
                                            .size(38.dp)
                                            .clip(MaterialTheme.shapes.medium),
                                    )
                                    Column(Modifier.weight(1f)) {
                                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                            CpText(
                                                text = artist.name,
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 2,
                                                modifier = Modifier.weight(1f),
                                            )
                                            CpText(
                                                text = formatDurationCompact(artist.playedMs, strings),
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                        Spacer(Modifier.height(5.dp))
                                        AnnualPillMeter(
                                            fraction = frac,
                                            brush = artistBrush,
                                            height = 9.dp,
                                        )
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
                                AnnualCoverArt(
                                    coverUrl = album.coverUrl,
                                    seedKey = album.key,
                                    onCoverError = { failed -> onCoverLoadFailed(null, failed) },
                                    modifier = Modifier
                                        .size(58.dp)
                                        .clip(MaterialTheme.shapes.large),
                                )
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    CpText(
                                        text = "#${idx + 1} ${album.name}",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 2,
                                    )
                                    CpText(
                                        text = album.artist,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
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
                    maxLines = 2,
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
                                maxLines = 2,
                                modifier = Modifier.weight(1f),
                            )
                            sp.topTrackName?.let { topName ->
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    AnnualCoverArt(
                                        coverUrl = sp.topTrackCoverUrl,
                                        seedKey = topName,
                                        onCoverError = { failed -> onCoverLoadFailed(null, failed) },
                                        modifier = Modifier
                                            .size(30.dp)
                                            .clip(MaterialTheme.shapes.small),
                                    )
                                    CpText(
                                        text = topName,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        maxLines = 2,
                                        modifier = Modifier.widthIn(max = 180.dp),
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
                            maxLines = 2,
                            modifier = Modifier.weight(1f),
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
                                maxLines = 2,
                            )
                            CpText(
                                text = ins.daySummary(formatDurationShort(pd.playedMs, strings), pd.playCount),
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Black,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                maxLines = 2,
                            )
                            if (!pd.topTrackName.isNullOrBlank() && pd.topTrackCount > 1) {
                                CpText(
                                    text = "${pd.topTrackName} × ${pd.topTrackCount}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.85f),
                                    maxLines = 2,
                                )
                            }
                        }
                        if (!pd.topTrackName.isNullOrBlank()) {
                            AnnualCoverArt(
                                coverUrl = pd.topTrackCoverUrl,
                                seedKey = pd.dateKey,
                                onCoverError = { failed -> onCoverLoadFailed(null, failed) },
                                modifier = Modifier
                                    .size(58.dp)
                                    .clip(MaterialTheme.shapes.large),
                            )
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
                        maxLines = 2,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
                    )
                }
            }
        },
    )
}
