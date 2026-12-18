@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package cp.player.app.ui.a2ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.NightsStay
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.RoundedPolygon
import cp.player.app.ui.theme.CpShapes
import cp.player.app.ui.theme.cpCardSurface
import cp.player.app.ui.theme.cpNestedSurface
import cp.player.app.ui.theme.cpSheetInnerSurface

private val TemplatePattern = Regex("""\$\{([^}]+)\}""")

internal fun resolveTrackSpec(spec: A2uiTrackItemSpec, surface: A2uiSurfaceState): A2uiTrackItemSpec {
    val verified = surface.verifiedTracks[spec.mediaId]
        ?: surface.verifiedTracks.values.firstOrNull { candidate ->
            spec.title.isNotBlank() &&
                candidate.title.equals(spec.title, ignoreCase = true) &&
                (spec.artist.isBlank() || candidate.artist.contains(spec.artist, ignoreCase = true))
        }
        ?: return spec
    return spec.copy(
        mediaId = verified.mediaId,
        title = spec.title.ifBlank { verified.title },
        artist = spec.artist.ifBlank { verified.artist },
        album = spec.album ?: verified.album,
        coverUrl = spec.coverUrl ?: verified.coverUrl,
        durationMs = if (spec.durationMs > 0L) spec.durationMs else verified.durationMs,
    )
}

internal fun isNodeVisible(visibleIf: String?, surface: A2uiSurfaceState): Boolean {
    if (visibleIf.isNullOrBlank()) return true
    val raw = surface.dataModel[normalizePointer(visibleIf)] ?: return false
    return when (raw) {
        is Boolean -> raw
        is Number -> raw.toDouble() != 0.0
        is String -> raw.isNotBlank() && !raw.equals("false", ignoreCase = true)
        else -> true
    }
}

internal fun resolveBoolBinding(path: String?, surface: A2uiSurfaceState, default: Boolean): Boolean {
    if (path.isNullOrBlank()) return default
    val raw = surface.dataModel[normalizePointer(path)] ?: return default
    return when (raw) {
        is Boolean -> raw
        is String -> raw.equals("true", ignoreCase = true)
        is Number -> raw.toInt() != 0
        else -> default
    }
}

internal fun interpolate(text: String, surface: A2uiSurfaceState): String {
    if (!text.contains("\${")) return text
    return TemplatePattern.replace(text) { match ->
        val pointer = normalizePointer(match.groupValues[1])
        surface.dataModel[pointer]?.toString() ?: ""
    }
}

@Composable
internal fun cardPalette(
    variant: A2uiCardVariant,
    tone: A2uiTone,
): Triple<Color, Color, BorderStroke?> = when (variant) {
    A2uiCardVariant.HERO -> Triple(toneContainerColor(tone), toneOnContainerColor(tone), null)
    A2uiCardVariant.TONAL -> Triple(cpSheetInnerSurface(), MaterialTheme.colorScheme.onSurface, null)
    A2uiCardVariant.FILLED -> Triple(cpCardSurface(), MaterialTheme.colorScheme.onSurface, null)
    A2uiCardVariant.NESTED -> Triple(cpNestedSurface(), MaterialTheme.colorScheme.onSurface, null)
    A2uiCardVariant.ELEVATED -> Triple(MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.colorScheme.onSurface, null)
    A2uiCardVariant.OUTLINED -> Triple(Color.Transparent, MaterialTheme.colorScheme.onSurface, BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant))
}

@Composable
internal fun toneInkColor(tone: A2uiTone): Color = when (tone) {
    A2uiTone.DEFAULT -> MaterialTheme.colorScheme.onSurface
    A2uiTone.MUTED -> MaterialTheme.colorScheme.onSurfaceVariant
    A2uiTone.PRIMARY -> MaterialTheme.colorScheme.primary
    A2uiTone.SECONDARY -> MaterialTheme.colorScheme.secondary
    A2uiTone.TERTIARY -> MaterialTheme.colorScheme.tertiary
    A2uiTone.ERROR -> MaterialTheme.colorScheme.error
}

@Composable
internal fun toneContainerColor(tone: A2uiTone): Color = when (tone) {
    A2uiTone.DEFAULT, A2uiTone.MUTED -> cpNestedSurface()
    A2uiTone.PRIMARY -> MaterialTheme.colorScheme.primaryContainer
    A2uiTone.SECONDARY -> MaterialTheme.colorScheme.secondaryContainer
    A2uiTone.TERTIARY -> MaterialTheme.colorScheme.tertiaryContainer
    A2uiTone.ERROR -> MaterialTheme.colorScheme.errorContainer
}

@Composable
internal fun toneOnContainerColor(tone: A2uiTone): Color = when (tone) {
    A2uiTone.DEFAULT, A2uiTone.MUTED -> MaterialTheme.colorScheme.onSurface
    A2uiTone.PRIMARY -> MaterialTheme.colorScheme.onPrimaryContainer
    A2uiTone.SECONDARY -> MaterialTheme.colorScheme.onSecondaryContainer
    A2uiTone.TERTIARY -> MaterialTheme.colorScheme.onTertiaryContainer
    A2uiTone.ERROR -> MaterialTheme.colorScheme.onErrorContainer
}

@Composable
internal fun A2uiShapeToken.toShape(): Shape = when (this) {
    A2uiShapeToken.EXTRA_SMALL -> MaterialTheme.shapes.extraSmall
    A2uiShapeToken.SMALL -> MaterialTheme.shapes.small
    A2uiShapeToken.MEDIUM -> MaterialTheme.shapes.medium
    A2uiShapeToken.LARGE -> MaterialTheme.shapes.large
    A2uiShapeToken.LARGE_INCREASED -> MaterialTheme.shapes.largeIncreased
    A2uiShapeToken.EXTRA_LARGE -> MaterialTheme.shapes.extraLarge
    A2uiShapeToken.PILL -> CpShapes.full
}

internal fun A2uiShapePreset.toPolygon(): RoundedPolygon = when (this) {
    A2uiShapePreset.ROUNDED -> MaterialShapes.Pill
    A2uiShapePreset.CIRCLE -> MaterialShapes.Oval
    A2uiShapePreset.COOKIE -> MaterialShapes.Cookie9Sided
    A2uiShapePreset.CLOVER -> MaterialShapes.Cookie4Sided
    A2uiShapePreset.SUNNY -> MaterialShapes.Sunny
    A2uiShapePreset.ARCH -> MaterialShapes.Pentagon
    A2uiShapePreset.SOFT_BOOM -> MaterialShapes.SoftBurst
}

internal fun A2uiSpacingScale.toDp(): Dp = when (this) {
    A2uiSpacingScale.NONE -> 0.dp
    A2uiSpacingScale.XS -> 4.dp
    A2uiSpacingScale.SM -> 8.dp
    A2uiSpacingScale.MD -> 12.dp
    A2uiSpacingScale.LG -> 18.dp
}

internal fun A2uiAlign.toHorizontalAlignment(): Alignment.Horizontal = when (this) {
    A2uiAlign.START, A2uiAlign.STRETCH -> Alignment.Start
    A2uiAlign.CENTER -> Alignment.CenterHorizontally
    A2uiAlign.END -> Alignment.End
}

internal fun A2uiAlign.toVerticalAlignment(): Alignment.Vertical = when (this) {
    A2uiAlign.START -> Alignment.Top
    A2uiAlign.CENTER, A2uiAlign.STRETCH -> Alignment.CenterVertically
    A2uiAlign.END -> Alignment.Bottom
}

internal fun verticalArrangementFor(justify: A2uiJustify, spacing: Dp): Arrangement.Vertical = when (justify) {
    A2uiJustify.CENTER -> Arrangement.spacedBy(spacing, Alignment.CenterVertically)
    A2uiJustify.END -> Arrangement.spacedBy(spacing, Alignment.Bottom)
    A2uiJustify.SPACE_BETWEEN -> Arrangement.SpaceBetween
    A2uiJustify.SPACE_AROUND -> Arrangement.SpaceAround
    A2uiJustify.START -> Arrangement.spacedBy(spacing)
}

internal fun horizontalArrangementFor(justify: A2uiJustify, spacing: Dp): Arrangement.Horizontal = when (justify) {
    A2uiJustify.CENTER -> Arrangement.spacedBy(spacing, Alignment.CenterHorizontally)
    A2uiJustify.END -> Arrangement.spacedBy(spacing, Alignment.End)
    A2uiJustify.SPACE_BETWEEN -> Arrangement.SpaceBetween
    A2uiJustify.SPACE_AROUND -> Arrangement.SpaceAround
    A2uiJustify.START -> Arrangement.spacedBy(spacing)
}

internal fun A2uiIconToken.toImageVector(): ImageVector = when (this) {
    A2uiIconToken.AUTO_AWESOME -> Icons.Rounded.AutoAwesome
    A2uiIconToken.PLAY -> Icons.Rounded.PlayArrow
    A2uiIconToken.QUEUE -> Icons.AutoMirrored.Rounded.QueueMusic
    A2uiIconToken.SEARCH -> Icons.Rounded.Search
    A2uiIconToken.EQUALIZER -> Icons.Rounded.Equalizer
    A2uiIconToken.MUSIC -> Icons.Rounded.MusicNote
    A2uiIconToken.INSIGHTS -> Icons.Rounded.Insights
    A2uiIconToken.SPARK -> Icons.Rounded.Bolt
    A2uiIconToken.TUNE -> Icons.Rounded.Tune
    A2uiIconToken.HEADPHONES -> Icons.Rounded.Headphones
    A2uiIconToken.HEART -> Icons.Rounded.Favorite
    A2uiIconToken.SHUFFLE -> Icons.Rounded.Shuffle
    A2uiIconToken.ADD -> Icons.Rounded.Add
    A2uiIconToken.CHECK -> Icons.Rounded.Check
    A2uiIconToken.CHEVRON_RIGHT -> Icons.Rounded.ChevronRight
    A2uiIconToken.INFO -> Icons.Rounded.Info
    A2uiIconToken.NIGHT -> Icons.Rounded.NightsStay
    A2uiIconToken.VOCAL -> Icons.Rounded.Mic
    A2uiIconToken.BASS -> Icons.Rounded.GraphicEq
    A2uiIconToken.BRIGHT -> Icons.Rounded.WbSunny
}

internal fun formatTrackTime(durationMs: Long): String {
    if (durationMs <= 0L) return ""
    val totalSeconds = durationMs / 1_000
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return "$minutes:${seconds.toString().padStart(2, '0')}"
}
