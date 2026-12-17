package cp.player.app.ui.screen

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Share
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import coil3.compose.AsyncImage
import cp.player.app.i18n.CpStrings
import cp.player.app.ui.component.CpAutoSizeText
import cp.player.app.ui.component.CpCircularWavyProgress
import cp.player.app.ui.component.CpCoverPlaceholder
import cp.player.app.ui.component.CpMorphShape
import cp.player.app.ui.component.CpPlayingEqualizer
import cp.player.app.ui.component.MorphingShape
import cp.player.app.ui.component.circadianColorForHour
import cp.player.app.ui.component.formatDurationCompact
import cp.player.app.ui.component.formatDurationShort
import cp.player.app.ui.component.CpText
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.cpCardSurface
import cp.player.app.ui.theme.cpNestedSurface
import cp.player.app.ui.util.rememberCoverImageRequest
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
) {
    val ins = strings.insights
    val scroll = rememberScrollState()
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scroll)
            .padding(horizontal = 24.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        ChapterEyebrowPill(text = ins.annualPrologueTag)

        // 巨型立体年份数字 + 社论标题
        CpAutoSizeText(
            text = report.year.toString(),
            style = MaterialTheme.typography.displayLarge.copy(
                fontSize = 84.sp,
                letterSpacing = (-3).sp,
                lineHeight = 84.sp,
            ),
            fontWeight = FontWeight.Black,
            color = MaterialTheme.colorScheme.primary,
            maxLines = 1,
            minFontSize = 52.sp,
        )
        CpText(
            text = ins.annualPrologueHeadline(report.year),
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
        )

        // 封面几何拼贴群（M3E 多形状张力）
        if (report.coverMosaic.isNotEmpty()) {
            val shapes = remember {
                listOf(
                    MaterialShapes.Sunny,
                    MaterialShapes.Cookie9Sided,
                    MaterialShapes.Clover4Leaf,
                    MaterialShapes.Pentagon,
                    MaterialShapes.Cookie12Sided,
                )
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                report.coverMosaic.take(5).forEachIndexed { idx, url ->
                    val poly = shapes[idx % shapes.size]
                    Box(
                        modifier = Modifier
                            .size(if (idx == 0) 92.dp else 74.dp)
                            .clip(CpMorphShape(poly)),
                    ) {
                        AnnualCoverArt(coverUrl = url, seedKey = url, modifier = Modifier.fillMaxSize())
                    }
                }
            }
        }

        // 年度第一首歌 & 最近一首歌
        report.firstPlay?.let { first ->
            MomentSpotlightCard(
                label = ins.annualFirstTrackLabel,
                title = first.name,
                subtitle = first.artist,
                timeBadge = "${first.dateKey} · ${pad2(first.hour)}:${pad2(first.minute)}",
                coverUrl = first.coverUrl,
                seedKey = first.mediaId,
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                shapePolygon = MaterialShapes.Cookie12Sided,
                onClick = { onPlayTrack(first.mediaId) },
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
                containerColor = cpCardSurface(),
                contentColor = MaterialTheme.colorScheme.onSurface,
                shapePolygon = MaterialShapes.Clover4Leaf,
                onClick = { onPlayTrack(latest.mediaId) },
            )
        }

        Spacer(Modifier.height(84.dp))
    }
}

/**
 * 章节 2：体量 · 时间的重量（Bento 异形几何拼图）。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun VolumeChapter(
    report: AnnualReportData,
    strings: CpStrings,
    isActive: Boolean,
) {
    val ins = strings.insights
    val scroll = rememberScrollState()
    val totalMinutes = (report.totalMs / 60_000L).coerceAtLeast(0L)
    val countProgress by animateFloatAsState(
        targetValue = if (isActive) 1f else 0.15f,
        animationSpec = CpMotion.spatialSlow(),
        label = "volumeCount",
    )
    val animatedMs = (totalMinutes * countProgress).roundToInt() * 60_000L
    val movies = (totalMinutes / 115L).toInt().coerceAtLeast(1)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scroll)
            .padding(horizontal = 24.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        ChapterEyebrowPill(text = ins.annualVolumeTag)

        // 主 Hero Bento 巨卡
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.primaryContainer,
        ) {
            Column(
                modifier = Modifier.padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                CpAutoSizeText(
                    text = formatDurationShort(animatedMs, strings),
                    style = MaterialTheme.typography.displayMedium.copy(
                        fontSize = 54.sp,
                        letterSpacing = (-1.5).sp,
                    ),
                    fontWeight = FontWeight.Black,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    maxLines = 2,
                    minFontSize = 28.sp,
                )
                CpText(
                    text = ins.annualVolumeHeadline(formatDurationCompact(report.totalMs, strings)),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
                )
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary,
                ) {
                    CpText(
                        text = ins.annualVolumeMovieEquivalent(movies),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                    )
                }
            }
        }

        // 双列异形 Bento 块
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            BentoStatTile(
                value = "${report.playCount}",
                label = ins.annualActiveDays(report.activeDays),
                containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                shape = CircleShape,
                modifier = Modifier.weight(1f),
            )
            BentoStatTile(
                value = ins.tracksLabel(report.uniqueTrackCount),
                label = ins.annualDiscoveries(report.newDiscoveryCount),
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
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
                containerColor = cpCardSurface(),
                contentColor = MaterialTheme.colorScheme.onSurface,
                shape = MaterialTheme.shapes.extraLarge,
                modifier = Modifier.weight(1f),
            )
            val losslessPct = if (report.totalMs > 0L) {
                ((report.losslessMs * 100.0) / report.totalMs).roundToInt().coerceIn(0, 100)
            } else {
                0
            }
            BentoStatTile(
                value = "$losslessPct%",
                label = ins.annualLosslessShare(losslessPct),
                containerColor = cpCardSurface(),
                contentColor = MaterialTheme.colorScheme.primary,
                shape = CircleShape,
                modifier = Modifier.weight(1f),
            )
        }

        Spacer(Modifier.height(84.dp))
    }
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
) {
    val ins = strings.insights
    val top = report.topTracks.firstOrNull()
    val scroll = rememberScrollState()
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

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scroll)
            .padding(horizontal = 24.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        ChapterEyebrowPill(text = ins.annualAnthemTag)

        if (top != null) {
            Box(
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                // 外层呼吸星芒底盘 + 缓慢旋转黑胶封面
                MorphingShape(
                    from = MaterialShapes.Sunny,
                    to = MaterialShapes.Cookie12Sided,
                    periodMillis = 3200,
                    color = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.20f),
                    modifier = Modifier.size(236.dp),
                )
                Box(
                    modifier = Modifier
                        .size(196.dp)
                        .graphicsLayer { rotationZ = angle }
                        .clip(CpMorphShape(MaterialShapes.Cookie12Sided))
                        .clickable { onPlayTrack(top.mediaId) },
                ) {
                    AnnualCoverArt(
                        coverUrl = top.coverUrl,
                        seedKey = top.mediaId,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .clickable { onPlayTrack(top.mediaId) },
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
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
                                modifier = Modifier.size(16.dp),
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
                    style = MaterialTheme.typography.headlineLarge,
                    fontWeight = FontWeight.Black,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    minFontSize = 22.sp,
                )
                CpText(
                    text = top.artist,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }

            // 执念数据徽章组
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                StatChipCard(
                    icon = Icons.Filled.Repeat,
                    text = ins.annualAnthemRepeats(top.playCount),
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.weight(1f),
                )
                if (top.maxConsecutivePlays > 1) {
                    StatChipCard(
                        icon = Icons.Filled.LocalFireDepartment,
                        text = ins.annualAnthemStreak(top.maxConsecutivePlays),
                        containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            val peakDayKey = top.peakDayKey
            if (peakDayKey != null && top.peakDayCount > 1) {
                Surface(
                    shape = CircleShape,
                    color = cpCardSurface(),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    CpText(
                        text = ins.annualAnthemPeakDay(peakDayKey, top.peakDayCount),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
                    )
                }
            }

            // Top 2..5 快速可点曲目列表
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
                        )
                    }
                }
            }
        } else {
            CpText(ins.noData, style = MaterialTheme.typography.headlineLarge)
        }

        Spacer(Modifier.height(84.dp))
    }
}

/**
 * 章节 4：挚爱歌手 & 常驻专辑。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun MuseChapter(
    report: AnnualReportData,
    strings: CpStrings,
) {
    val ins = strings.insights
    val topArtist = report.topArtists.firstOrNull()
    val scroll = rememberScrollState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scroll)
            .padding(horizontal = 24.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        ChapterEyebrowPill(text = ins.annualMuseTag)

        if (topArtist != null) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.extraLarge,
                color = MaterialTheme.colorScheme.secondaryContainer,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(104.dp)) {
                        CpCircularWavyProgress(
                            progress = (topArtist.sharePercent / 100f).coerceIn(0.08f, 1f),
                            modifier = Modifier.size(104.dp),
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.14f),
                        )
                        Box(
                            modifier = Modifier
                                .size(76.dp)
                                .clip(CpMorphShape(MaterialShapes.Cookie9Sided)),
                        ) {
                            AnnualCoverArt(
                                coverUrl = topArtist.coverUrl,
                                seedKey = topArtist.name,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        CpAutoSizeText(
                            text = topArtist.name,
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Black,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            maxLines = 2,
                            minFontSize = 18.sp,
                        )
                        CpText(
                            text = ins.annualMuseShare(topArtist.sharePercent),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        topArtist.topTrackName?.let { sig ->
                            CpText(
                                text = ins.annualMuseSignatureTrack(sig),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f),
                                maxLines = 1,
                            )
                        }
                    }
                }
            }

            // Top 2..5 歌手梯队
            if (report.topArtists.size > 1) {
                val maxArtistMs = topArtist.playedMs.coerceAtLeast(1L)
                Surface(
                    shape = MaterialTheme.shapes.extraLarge,
                    color = cpCardSurface(),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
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
                                    Spacer(Modifier.height(4.dp))
                                    Box(
                                        Modifier
                                            .fillMaxWidth()
                                            .height(8.dp)
                                            .clip(CircleShape)
                                            .background(cpNestedSurface()),
                                    ) {
                                        Box(
                                            Modifier
                                                .fillMaxWidth(frac)
                                                .height(8.dp)
                                                .clip(CircleShape)
                                                .background(MaterialTheme.colorScheme.tertiary),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 年度专辑陈列
        if (report.topAlbums.isNotEmpty()) {
            CpText(
                text = ins.annualTopAlbumsTitle,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                report.topAlbums.take(3).forEachIndexed { idx, album ->
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = cpCardSurface(),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(MaterialTheme.shapes.medium),
                            ) {
                                AnnualCoverArt(album.coverUrl, album.key, Modifier.fillMaxSize())
                            }
                            Column(Modifier.weight(1f)) {
                                CpText(
                                    text = "#${idx + 1} ${album.name}",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                )
                                CpText(
                                    text = album.artist,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                )
                            }
                            CpText(
                                text = formatDurationCompact(album.playedMs, strings),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(84.dp))
    }
}

/**
 * 章节 5：四季流变与昼夜节拍（12 个月弹性胶囊柱 + 巅峰听歌日 + 最长连续区间）。
 */
@Composable
internal fun RhythmChapter(
    report: AnnualReportData,
    strings: CpStrings,
    isActive: Boolean,
) {
    val ins = strings.insights
    val scroll = rememberScrollState()
    var selectedMonth by remember(report.year) {
        mutableStateOf(report.peakMonth ?: report.monthly.firstOrNull { it.playedMs > 0 }?.month ?: 1)
    }
    val selectedPoint = report.monthly.firstOrNull { it.month == selectedMonth }
    val maxMonthMs = (report.monthly.maxOfOrNull { it.playedMs } ?: 0L).coerceAtLeast(1L)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scroll)
            .padding(horizontal = 24.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        ChapterEyebrowPill(text = ins.annualRhythmTag)

        report.peakMonth?.let { pm ->
            val pMs = report.monthly.firstOrNull { it.month == pm }?.playedMs ?: 0L
            CpText(
                text = ins.annualPeakMonthLabel(pm, formatDurationShort(pMs, strings)),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
        }

        // 12 个月弹性胶囊山峰柱状图
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = cpCardSurface(),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().height(148.dp),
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
                                    .height((118 * animFrac).dp)
                                    .clip(CircleShape)
                                    .background(
                                        when {
                                            isSel -> MaterialTheme.colorScheme.tertiary
                                            pt.month == report.peakMonth -> MaterialTheme.colorScheme.primary
                                            pt.playedMs > 0L -> MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                                            else -> cpNestedSurface()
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
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        CpText(
                            text = "${ins.annualMonthShort(sp.month)} · ${formatDurationShort(sp.playedMs, strings)} (${sp.playCount}x)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        sp.topTrackName?.let { topName ->
                            CpText(
                                text = "♪ $topName",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                modifier = Modifier.width(160.dp),
                            )
                        }
                    }
                }
            }
        }

        // 年度巅峰日 + 最长连续区间
        report.peakDay?.let { pd ->
            Surface(
                shape = MaterialTheme.shapes.extraLarge,
                color = MaterialTheme.colorScheme.tertiaryContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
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
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                    )
                    if (!pd.topTrackName.isNullOrBlank() && pd.topTrackCount > 1) {
                        CpText(
                            text = "${pd.topTrackName} × ${pd.topTrackCount}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.85f),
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
                color = cpCardSurface(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                CpText(
                    text = ins.annualStreakWindow(
                        report.longestStreak.days,
                        streakStart,
                        streakEnd,
                    ),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
                )
            }
        }

        report.peakHour?.let { ph ->
            Surface(
                shape = MaterialTheme.shapes.large,
                color = cpCardSurface(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(16.dp)
                            .clip(CircleShape)
                            .background(circadianColorForHour(ph)),
                    )
                    CpText(
                        text = ins.sonicRingPeakHour(ph),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }

        Spacer(Modifier.height(84.dp))
    }
}

/**
 * 章节 6：收听癖好（完播 vs 跳过对撞条、来源分布、深夜最晚一次记录）。
 */
@Composable
internal fun HabitsChapter(
    report: AnnualReportData,
    strings: CpStrings,
    onPlayTrack: (String) -> Unit,
) {
    val ins = strings.insights
    val scroll = rememberScrollState()
    val totalPlays = report.playCount.coerceAtLeast(1)
    val completionPct = ((report.completedCount * 100f) / totalPlays).roundToInt().coerceIn(0, 100)
    val skipPct = ((report.skippedCount * 100f) / totalPlays).roundToInt().coerceIn(0, 100)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scroll)
            .padding(horizontal = 24.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        ChapterEyebrowPill(text = ins.annualHabitsTag)

        // 完播率 vs 跳过率对撞双卡
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            BentoStatTile(
                value = "$completionPct%",
                label = ins.metricCompletionRate,
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                shape = MaterialTheme.shapes.extraLarge,
                modifier = Modifier.weight(1f),
            )
            BentoStatTile(
                value = "$skipPct%",
                label = ins.metricSkipRate,
                containerColor = cpCardSurface(),
                contentColor = MaterialTheme.colorScheme.tertiary,
                shape = MaterialTheme.shapes.extraLarge,
                modifier = Modifier.weight(1f),
            )
        }

        // 来源分布
        if (report.sourceShares.isNotEmpty()) {
            val totalSourceMs = report.sourceShares.sumOf { it.playedMs }.coerceAtLeast(1L)
            Surface(
                shape = MaterialTheme.shapes.extraLarge,
                color = cpCardSurface(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CpText(
                        text = ins.annualSourceBreakdownTitle,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    report.sourceShares.take(5).forEach { src ->
                        val frac = (src.playedMs.toFloat() / totalSourceMs).coerceIn(0.05f, 1f)
                        val pct = ((src.playedMs * 100f) / totalSourceMs).roundToInt()
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                CpText(
                                    text = ins.annualSourceName(src.sourceType),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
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
                                    .height(10.dp)
                                    .clip(CircleShape)
                                    .background(cpNestedSurface()),
                            ) {
                                Box(
                                    Modifier
                                        .fillMaxWidth(frac)
                                        .height(10.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primary),
                                )
                            }
                        }
                    }
                }
            }
        }

        // 深夜最晚时刻
        report.latestNightPlay?.let { night ->
            Surface(
                shape = MaterialTheme.shapes.extraLarge,
                color = Color(0xFF1A1D32),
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
                    Surface(
                        shape = CircleShape,
                        color = Color(0xFF4E6BFF).copy(alpha = 0.25f),
                        modifier = Modifier.size(48.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.Filled.Bedtime,
                                contentDescription = null,
                                tint = Color(0xFFB3C5FF),
                            )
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

        Spacer(Modifier.height(84.dp))
    }
}

/**
 * 章节 7：年度声音人格 · 呼吸形变图腾 + 4 维能量条。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun PersonaChapter(
    report: AnnualReportData,
    strings: CpStrings,
    isActive: Boolean,
) {
    val ins = strings.insights
    val scroll = rememberScrollState()
    val radarValues = listOf(
        report.persona.radar.nocturnal,
        report.persona.radar.exploration,
        report.persona.radar.loyalty,
        report.persona.radar.immersion,
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scroll)
            .padding(horizontal = 24.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.fillMaxWidth()) {
            ChapterEyebrowPill(text = ins.annualPersonaTag)
        }

        // 双层持续变形几何图腾
        Box(
            modifier = Modifier.size(190.dp),
            contentAlignment = Alignment.Center,
        ) {
            MorphingShape(
                from = MaterialShapes.SoftBurst,
                to = MaterialShapes.Cookie9Sided,
                periodMillis = 2600,
                color = MaterialTheme.colorScheme.tertiaryContainer,
                modifier = Modifier.size(184.dp),
            )
            MorphingShape(
                from = MaterialShapes.Sunny,
                to = MaterialShapes.Clover4Leaf,
                periodMillis = 3200,
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.25f),
                modifier = Modifier.size(134.dp),
            )
            Icon(
                imageVector = Icons.Filled.AutoAwesome,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(54.dp),
            )
        }

        CpAutoSizeText(
            text = ins.annualPersonaTitle(report.persona.id),
            style = MaterialTheme.typography.displaySmall,
            fontWeight = FontWeight.Black,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            minFontSize = 24.sp,
        )
        CpText(
            text = ins.annualPersonaQuote(report.persona.id),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = cpCardSurface(),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ins.annualRadarLabels.forEachIndexed { idx, label ->
                    val target = if (isActive) radarValues.getOrElse(idx) { 0.2f }.coerceIn(0.1f, 1f) else 0.1f
                    val animVal by animateFloatAsState(
                        targetValue = target,
                        animationSpec = CpMotion.spatial(),
                        label = "radar-$idx",
                    )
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
                                .height(12.dp)
                                .clip(CircleShape)
                                .background(cpNestedSurface()),
                        ) {
                            Box(
                                Modifier
                                    .fillMaxWidth(animVal)
                                    .height(12.dp)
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

        Spacer(Modifier.height(84.dp))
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
) {
    val ins = strings.insights
    val scroll = rememberScrollState()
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

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scroll)
            .padding(horizontal = 24.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        ChapterEyebrowPill(text = ins.annualFinaleTag)

        CpAutoSizeText(
            text = ins.annualFinaleHeadline(report.year),
            style = MaterialTheme.typography.displaySmall,
            fontWeight = FontWeight.Black,
            maxLines = 2,
            minFontSize = 24.sp,
        )

        if (report.coverMosaic.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                report.coverMosaic.take(6).forEachIndexed { idx, url ->
                    Box(
                        modifier = Modifier
                            .size(72.dp)
                            .clip(CpMorphShape(collageShapes[idx % collageShapes.size])),
                    ) {
                        AnnualCoverArt(coverUrl = url, seedKey = url, modifier = Modifier.fillMaxSize())
                    }
                }
            }
        }

        // 行动卡片矩阵
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                onClick = onPlayTopTracks,
                enabled = report.topTracks.isNotEmpty(),
                shape = CircleShape,
                modifier = Modifier.fillMaxWidth().height(54.dp),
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
                    modifier = Modifier.weight(1f).height(52.dp),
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
                    modifier = Modifier.weight(1f).height(52.dp),
                ) {
                    Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    CpText(ins.annualExportPoster, maxLines = 1)
                }
            }

            OutlinedButton(
                onClick = onShareSummary,
                shape = CircleShape,
                modifier = Modifier.fillMaxWidth().height(48.dp),
            ) {
                Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                CpText(ins.annualShareSummary)
            }
        }

        Spacer(Modifier.height(84.dp))
    }
}

// ============================================================
// 章节公共积木
// ============================================================

@Composable
internal fun ChapterEyebrowPill(text: String) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f),
    ) {
        CpText(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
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
    shapePolygon: RoundedPolygon,
    onClick: () -> Unit,
) {
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = containerColor,
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.extraLarge)
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(70.dp)
                    .clip(CpMorphShape(shapePolygon)),
            ) {
                AnnualCoverArt(coverUrl = coverUrl, seedKey = seedKey, modifier = Modifier.fillMaxSize())
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                CpText(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = contentColor.copy(alpha = 0.72f),
                    maxLines = 1,
                )
                CpText(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = contentColor,
                    maxLines = 1,
                )
                CpText(
                    text = "$subtitle · $timeBadge",
                    style = MaterialTheme.typography.bodySmall,
                    color = contentColor.copy(alpha = 0.8f),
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
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = shape,
        color = containerColor,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            CpAutoSizeText(
                text = value,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Black,
                color = contentColor,
                maxLines = 1,
                minFontSize = 18.sp,
            )
            CpText(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = contentColor.copy(alpha = 0.82f),
                maxLines = 2,
            )
        }
    }
}

@Composable
private fun StatChipCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    text: String,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = containerColor,
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(icon, contentDescription = null, tint = contentColor, modifier = Modifier.size(18.dp))
            CpText(
                text = text,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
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
) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = if (playing) MaterialTheme.colorScheme.primaryContainer else cpCardSurface(),
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            CpText(
                text = "0$rank",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Black,
                color = MaterialTheme.colorScheme.primary,
            )
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(MaterialTheme.shapes.small),
            ) {
                AnnualCoverArt(coverUrl = coverUrl, seedKey = seedKey, modifier = Modifier.fillMaxSize())
            }
            Column(Modifier.weight(1f)) {
                CpText(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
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
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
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
) {
    Box(modifier = modifier) {
        CpCoverPlaceholder(modifier = Modifier.fillMaxSize())
        if (!coverUrl.isNullOrBlank()) {
            AsyncImage(
                model = rememberCoverImageRequest(coverUrl, targetPx = 320),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

private fun pad2(v: Int): String = if (v < 10) "0$v" else v.toString()
