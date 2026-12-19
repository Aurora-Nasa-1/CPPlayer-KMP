package cp.player.app.ui.component

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImagePainter
import coil3.compose.LocalPlatformContext
import coil3.compose.rememberAsyncImagePainter
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.size.Precision
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.cpNestedSurface
import cp.player.app.ui.util.CpSvgThemePalette
import cp.player.app.ui.util.CpSvgThemePaletteExtraKey
import cp.player.app.ui.util.toSvgHex
import cp.player.core.pluginrepo.PluginInstallPhase
import cp.player.core.pluginrepo.PluginInstallTask
import kotlin.math.roundToInt

/** Visual download state rendered by [PluginIconWithDownloadProgress]. */
sealed interface PluginDownloadVisualState {
    data object Idle : PluginDownloadVisualState
    data object Indeterminate : PluginDownloadVisualState
    data class Progress(val fraction: Float) : PluginDownloadVisualState
}

internal fun PluginInstallTask?.isActive(): Boolean =
    this?.phase in setOf(
        PluginInstallPhase.DOWNLOADING,
        PluginInstallPhase.VERIFYING,
        PluginInstallPhase.INSTALLING,
    )

internal fun PluginInstallTask?.toVisualState(): PluginDownloadVisualState {
    val task = this ?: return PluginDownloadVisualState.Idle
    return when (task.phase) {
        PluginInstallPhase.DOWNLOADING ->
            if (task.totalBytes > 0L && task.downloadedBytes > 0L) {
                PluginDownloadVisualState.Progress(
                    (task.downloadedBytes.toFloat() / task.totalBytes).coerceIn(0f, 1f),
                )
            } else {
                PluginDownloadVisualState.Indeterminate
            }
        PluginInstallPhase.VERIFYING,
        PluginInstallPhase.INSTALLING,
        -> PluginDownloadVisualState.Indeterminate
        PluginInstallPhase.COMPLETE,
        PluginInstallPhase.RESTART_REQUIRED,
        PluginInstallPhase.FAILED,
        -> PluginDownloadVisualState.Idle
    }
}

internal fun PluginInstallTask?.visualStateFor(
    key: String,
    sourceUrl: String? = null,
): PluginDownloadVisualState {
    val task = this ?: return PluginDownloadVisualState.Idle
    if (task.key != key) return PluginDownloadVisualState.Idle
    if (sourceUrl != null && task.sourceUrl != sourceUrl) return PluginDownloadVisualState.Idle
    return task.toVisualState()
}

/**
 * 插件下载图标容器（内缩图标 + M3 Expressive 圆形波浪进度环）：
 * - 空闲态：以圆角方形展示插件图标（支持本地 `file://` 与远程 `https://` 图片，缺失或加载失败时回退到默认图标容器）；
 * - 下载/校验/安装态：图标弹性缩小并过渡为圆形，外围绘出 M3E 原生圆形波浪进度环；完成后弹簧回弹恢复原尺寸与圆角。
 */
@Composable
fun PluginIconWithDownloadProgress(
    icon: String?,
    modifier: Modifier = Modifier,
    downloadState: PluginDownloadVisualState = PluginDownloadVisualState.Idle,
    size: Dp = 44.dp,
    selected: Boolean = false,
    fallbackIcon: ImageVector = Icons.Filled.Extension,
    fallbackIconUrl: String? = null,
    versionHint: String? = null,
    contentDescription: String? = null,
) {
    val isActive = downloadState != PluginDownloadVisualState.Idle
    val iconScale by animateFloatAsState(
        targetValue = if (isActive) 0.56f else 1f,
        animationSpec = CpMotion.spatial(),
        label = "pluginIconScale",
    )
    val cornerFraction by animateFloatAsState(
        targetValue = if (isActive) 0.5f else 0.25f,
        animationSpec = CpMotion.spatial(),
        label = "pluginIconCorner",
    )
    val ringAlpha by animateFloatAsState(
        targetValue = if (isActive) 1f else 0f,
        animationSpec = CpMotion.effects(),
        label = "pluginRingAlpha",
    )
    val targetFraction = (downloadState as? PluginDownloadVisualState.Progress)
        ?.fraction
        ?.coerceIn(0f, 1f)
        ?: 0f
    val animatedProgress by animateFloatAsState(
        targetValue = targetFraction,
        animationSpec = CpMotion.spatial(),
        label = "pluginDownloadProgress",
    )

    val ringColor = MaterialTheme.colorScheme.primary
    val strokeWidth = if (size <= 40.dp) 2.5.dp else 3.dp
    val containerColor = if (selected) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
    } else {
        cpNestedSurface()
    }
    val fallbackTint = if (selected) {
        settingsRowHighlightContent()
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    val svgCurrentColor = if (selected) {
        settingsRowHighlightContent()
    } else {
        MaterialTheme.colorScheme.primary
    }
    val scheme = MaterialTheme.colorScheme
    val svgPalette = remember(
        svgCurrentColor,
        scheme.primary,
        scheme.onPrimary,
        scheme.primaryContainer,
        scheme.onPrimaryContainer,
        scheme.secondary,
        containerColor,
        scheme.onSurface,
    ) {
        CpSvgThemePalette(
            currentColorHex = svgCurrentColor.toSvgHex(),
            primaryHex = scheme.primary.toSvgHex(),
            onPrimaryHex = scheme.onPrimary.toSvgHex(),
            primaryContainerHex = scheme.primaryContainer.toSvgHex(),
            onPrimaryContainerHex = scheme.onPrimaryContainer.toSvgHex(),
            secondaryHex = scheme.secondary.toSvgHex(),
            surfaceHex = containerColor.toSvgHex(),
            onSurfaceHex = scheme.onSurface.toSvgHex(),
        )
    }

    val context = LocalPlatformContext.current
    val densityInstance = LocalDensity.current
    val density = densityInstance.density
    val ringStroke = remember(densityInstance, strokeWidth) {
        Stroke(
            width = with(densityInstance) { strokeWidth.toPx() },
            cap = StrokeCap.Round,
        )
    }
    val wavyWavelength = if (size <= 48.dp) 12.dp else 15.dp
    val wavyGapSize = if (size <= 40.dp) 2.dp else 3.dp
    val targetPx = (size.value * density).roundToInt().coerceIn(48, 256)
    val iconCandidates = remember(icon, fallbackIconUrl) {
        buildList {
            icon?.trim()?.takeIf { it.isNotEmpty() }?.let(::add)
            fallbackIconUrl?.trim()?.takeIf { it.isNotEmpty() && it !in this }?.let(::add)
        }
    }
    var candidateIndex by remember(iconCandidates) { mutableIntStateOf(0) }
    val activeIcon = iconCandidates.getOrNull(candidateIndex)
    val request = remember(context, activeIcon, targetPx, versionHint, svgPalette) {
        activeIcon?.let { data ->
            ImageRequest.Builder(context)
                .data(data)
                .size(targetPx, targetPx)
                .precision(Precision.INEXACT)
                .crossfade(false)
                .memoryCacheKey("plugin_icon:$data:${versionHint.orEmpty()}:$targetPx:${svgPalette.cacheKey}")
                .apply {
                    extras[CpSvgThemePaletteExtraKey] = svgPalette
                    if (data.startsWith("file:", ignoreCase = true)) {
                        diskCachePolicy(CachePolicy.DISABLED)
                    }
                }
                .build()
        }
    }
    val painter = rememberAsyncImagePainter(model = request, contentScale = ContentScale.Crop)
    val painterState by painter.state.collectAsState()
    var lastSuccessPainter by remember(iconCandidates) { mutableStateOf<Painter?>(null) }

    LaunchedEffect(painterState, candidateIndex, iconCandidates) {
        when (val current = painterState) {
            is AsyncImagePainter.State.Success -> lastSuccessPainter = current.painter
            is AsyncImagePainter.State.Error -> {
                if (candidateIndex < iconCandidates.lastIndex) {
                    candidateIndex += 1
                } else {
                    lastSuccessPainter = null
                }
            }
            else -> Unit
        }
    }

    val isSuccess = request != null && painterState is AsyncImagePainter.State.Success
    val keepPreviousDuringReload = request != null &&
        (painterState is AsyncImagePainter.State.Loading || painterState is AsyncImagePainter.State.Empty) &&
        lastSuccessPainter != null
    val hasVisualImage = isSuccess || keepPreviousDuringReload

    Box(
        modifier = modifier.size(size),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = iconScale
                    scaleY = iconScale
                    shape = RoundedCornerShape((this.size.minDimension * cornerFraction).coerceAtLeast(0f))
                    clip = true
                }
                .then(if (hasVisualImage) Modifier else Modifier.background(containerColor)),
            contentAlignment = Alignment.Center,
        ) {
            if (!hasVisualImage) {
                Icon(
                    imageVector = fallbackIcon,
                    contentDescription = contentDescription,
                    tint = fallbackTint,
                    modifier = Modifier.size(size * 0.54f),
                )
            } else if (keepPreviousDuringReload) {
                Image(
                    painter = lastSuccessPainter!!,
                    contentDescription = contentDescription,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            if (request != null) {
                Image(
                    painter = painter,
                    contentDescription = if (hasVisualImage) contentDescription else null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }

        if (ringAlpha > 0.01f) {
            when (downloadState) {
                PluginDownloadVisualState.Indeterminate -> {
                    CpCircularWavyProgressIndeterminate(
                        modifier = Modifier.fillMaxSize(),
                        color = ringColor.copy(alpha = ringAlpha),
                        trackColor = ringColor.copy(alpha = 0.18f * ringAlpha),
                        stroke = ringStroke,
                        trackStroke = ringStroke,
                        gapSize = wavyGapSize,
                        wavelength = wavyWavelength,
                    )
                }
                is PluginDownloadVisualState.Progress -> {
                    CpCircularWavyProgress(
                        progress = animatedProgress,
                        modifier = Modifier.fillMaxSize(),
                        color = ringColor.copy(alpha = ringAlpha),
                        trackColor = ringColor.copy(alpha = 0.18f * ringAlpha),
                        stroke = ringStroke,
                        trackStroke = ringStroke,
                        gapSize = wavyGapSize,
                        wavelength = wavyWavelength,
                    )
                }
                PluginDownloadVisualState.Idle -> Unit
            }
        }
    }
}
