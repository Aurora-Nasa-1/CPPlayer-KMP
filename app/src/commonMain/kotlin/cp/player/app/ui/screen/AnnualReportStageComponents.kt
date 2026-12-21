package cp.player.app.ui.screen

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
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
import cp.player.app.ui.component.CpAutoSizeText
import cp.player.app.ui.component.CpCoverPlaceholder
import cp.player.app.ui.component.CpMorphShape
import cp.player.app.ui.component.CpPlayingEqualizer
import cp.player.app.ui.component.CpText
import cp.player.app.ui.theme.LocalIsDarkTheme
import cp.player.app.ui.util.rememberCoverImageRequest
import cp.player.core.insights.AnnualLyricEcho

private val WideChapterThreshold = 780.dp

// ============================================================
// 自适应舞台容器 & 公共 M3E 积木
// ============================================================

@Composable
internal fun ChapterStageLayout(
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
internal fun annualGlassColor(): Color {
    val isDark = LocalIsDarkTheme.current
    return MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = if (isDark) 0.56f else 0.74f)
}

@Composable
internal fun annualGlassBorder(): BorderStroke {
    val isDark = LocalIsDarkTheme.current
    return BorderStroke(
        width = 1.dp,
        color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (isDark) 0.13f else 0.08f),
    )
}

@Composable
internal fun annualTonalColor(container: Color): Color {
    val isDark = LocalIsDarkTheme.current
    return container.copy(alpha = if (isDark) 0.78f else 0.88f)
}

@Composable
internal fun annualTonalBorder(onContainer: Color): BorderStroke =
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
            maxLines = 2,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun MomentSpotlightCard(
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
            AnnualCoverArt(
                coverUrl = coverUrl,
                seedKey = seedKey,
                onCoverError = onCoverError,
                modifier = Modifier
                    .size(76.dp)
                    .clip(CpMorphShape(shapePolygon)),
            )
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
                    maxLines = 2,
                )
                CpText(
                    text = "$subtitle · $timeBadge",
                    style = MaterialTheme.typography.bodySmall,
                    color = contentColor.copy(alpha = 0.84f),
                    maxLines = 2,
                )
            }
        }
    }
}

@Composable
internal fun BentoStatTile(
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
                minFontSize = 14.sp,
            )
            CpText(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = contentColor.copy(alpha = 0.84f),
                maxLines = 3,
            )
        }
    }
}

@Composable
internal fun StatChipCard(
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
                maxLines = 3,
                modifier = Modifier.weight(1f, fill = false),
            )
        }
    }
}

@Composable
internal fun AnnualRankTrackRow(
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
            AnnualCoverArt(
                coverUrl = coverUrl,
                seedKey = seedKey,
                onCoverError = onCoverError,
                modifier = Modifier
                    .size(44.dp)
                    .clip(MaterialTheme.shapes.medium),
            )
            Column(Modifier.weight(1f)) {
                CpText(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                )
                CpText(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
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
internal fun AnnualEditorialNoteCard(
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
                    modifier = Modifier.weight(1f),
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
                        maxLines = 2,
                        modifier = Modifier.weight(1f, fill = false),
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
                maxLines = Int.MAX_VALUE,
            )
        }
    }
}

@Composable
internal fun AnnualLyricEchoCard(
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
                maxLines = 4,
            )
            CpText(
                text = "《${echo.trackName}》· ${echo.artist} — ${echo.reflection}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.86f),
                maxLines = 4,
            )
        }
    }
}

/**
 * 胶囊形比例进度条，用于歌手占比、来源分布与人格维度能量条。
 */
@Composable
internal fun AnnualPillMeter(
    fraction: Float,
    brush: Brush,
    height: Dp = 11.dp,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier
            .fillMaxWidth()
            .height(height)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)),
    ) {
        Box(
            Modifier
                .fillMaxWidth(fraction)
                .height(height)
                .clip(CircleShape)
                .background(brush),
        )
    }
}

internal fun pad2(v: Int): String = if (v < 10) "0$v" else v.toString()
