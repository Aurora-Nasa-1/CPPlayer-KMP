package cp.player.app.ui.component

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush

internal actual fun fluidDarkOverlayAlpha(): Float = 0.20f

actual fun resolveFluidRenderTier(): FluidRenderTier = FluidRenderTier.MESH_GRADIENT

@Composable
actual fun rememberFluidFpsConfig(targetFps: Int): FluidFpsConfig = remember(targetFps) {
    calculateFluidFpsConfig(screenHz = 60, targetFps = targetFps)
}

@Composable
internal actual fun Modifier.renderPlatformFluid(
    tier: FluidRenderTier,
    sceneModel: State<FluidSceneModel>,
    fallback: Brush,
): Modifier = when (tier) {
    FluidRenderTier.MESH_GRADIENT -> this.cpMeshGradientBackground(sceneModel)
    else -> this.cpCanvasBlobFluidBackground(sceneModel, fallback)
}
