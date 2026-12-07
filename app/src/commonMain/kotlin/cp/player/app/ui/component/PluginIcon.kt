package cp.player.app.ui.component

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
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
 * Google Play Store 风格的插件下载图标容器：
 * - 空闲态：以圆角方形展示插件图标（支持本地 `file://` 与远程 `https://` 图片，缺失或加载失败时回退到默认图标容器）；
 * - 下载/校验/安装态：图标弹性缩小并过渡为圆形，外围绘出环形进度轨与进度弧；完成后弹簧回弹恢复原尺寸与圆角。
 */
@Composable
fun PluginIconWithDownloadProgress(
    icon: String?,
    modifier: Modifier = Modifier,
    downloadState: PluginDownloadVisualState = PluginDownloadVisualState.Idle,
    size: Dp = 44.dp,
    selected: Boolean = false,
    fallbackIcon: ImageVector = Icons.Filled.Extension,
    versionHint: String? = null,
    contentDescription: String? = null,
) {
    val isActive = downloadState != PluginDownloadVisualState.Idle
    val iconScale by animateFloatAsState(
        targetValue = if (isActive) 0.62f else 1f,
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
    val density = LocalDensity.current.density
    val targetPx = (size.value * density).roundToInt().coerceIn(48, 256)
    val cleanIcon = icon?.trim()?.takeIf { it.isNotEmpty() }
    val request = remember(context, cleanIcon, targetPx, versionHint, svgPalette) {
        cleanIcon?.let { data ->
            ImageRequest.Builder(context)
                .data(data)
                .size(targetPx, targetPx)
                .precision(Precision.INEXACT)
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
    val painter = request?.let { rememberAsyncImagePainter(model = it, contentScale = ContentScale.Crop) }
    val painterState = painter?.state?.collectAsState()?.value
    val showImage = painter != null && painterState is AsyncImagePainter.State.Success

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
                .background(containerColor),
            contentAlignment = Alignment.Center,
        ) {
            if (showImage) {
                Image(
                    painter = painter,
                    contentDescription = contentDescription,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Icon(
                    imageVector = fallbackIcon,
                    contentDescription = contentDescription,
                    tint = fallbackTint,
                    modifier = Modifier.size(size * 0.54f),
                )
            }
        }

        if (ringAlpha > 0.01f) {
            when (downloadState) {
                PluginDownloadVisualState.Indeterminate -> {
                    IndeterminatePlayStoreRing(
                        color = ringColor,
                        alpha = ringAlpha,
                        strokeWidth = strokeWidth,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                is PluginDownloadVisualState.Progress -> {
                    DeterminatePlayStoreRing(
                        progress = animatedProgress,
                        color = ringColor,
                        alpha = ringAlpha,
                        strokeWidth = strokeWidth,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                PluginDownloadVisualState.Idle -> Unit
            }
        }
    }
}

@Composable
private fun DeterminatePlayStoreRing(
    progress: Float,
    color: Color,
    alpha: Float,
    strokeWidth: Dp,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier) {
        val strokePx = strokeWidth.toPx()
        val inset = strokePx / 2f
        val arcSize = Size(
            (size.width - strokePx).coerceAtLeast(1f),
            (size.height - strokePx).coerceAtLeast(1f),
        )
        val topLeft = Offset(inset, inset)
        drawArc(
            color = color.copy(alpha = 0.18f * alpha),
            startAngle = 0f,
            sweepAngle = 360f,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = Stroke(width = strokePx),
        )
        val sweep = (360f * progress.coerceIn(0f, 1f)).coerceAtLeast(4f)
        drawArc(
            color = color.copy(alpha = alpha),
            startAngle = -90f,
            sweepAngle = sweep,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = Stroke(width = strokePx, cap = StrokeCap.Round),
        )
    }
}

@Composable
private fun IndeterminatePlayStoreRing(
    color: Color,
    alpha: Float,
    strokeWidth: Dp,
    modifier: Modifier = Modifier,
) {
    val infinite = rememberInfiniteTransition(label = "pluginIndeterminateRing")
    val rotation by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1100, easing = LinearEasing),
        ),
        label = "pluginRingRotation",
    )
    val sweep by infinite.animateFloat(
        initialValue = 56f,
        targetValue = 220f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 750, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "pluginRingSweep",
    )
    Canvas(modifier) {
        val strokePx = strokeWidth.toPx()
        val inset = strokePx / 2f
        val arcSize = Size(
            (size.width - strokePx).coerceAtLeast(1f),
            (size.height - strokePx).coerceAtLeast(1f),
        )
        val topLeft = Offset(inset, inset)
        drawArc(
            color = color.copy(alpha = 0.18f * alpha),
            startAngle = 0f,
            sweepAngle = 360f,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = Stroke(width = strokePx),
        )
        drawArc(
            color = color.copy(alpha = alpha),
            startAngle = rotation - 90f,
            sweepAngle = sweep,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = Stroke(width = strokePx, cap = StrokeCap.Round),
        )
    }
}
