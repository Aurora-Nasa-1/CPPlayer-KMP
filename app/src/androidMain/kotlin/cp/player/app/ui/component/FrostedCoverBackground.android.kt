package cp.player.app.ui.component

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap

internal actual fun frostedCoverBitmap(width: Int, height: Int, pixels: IntArray): ImageBitmap =
    Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888).asImageBitmap()

@Composable
internal actual fun rememberFrostedCoverWarp(): FrostedCoverWarp? =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) rememberAgslCoverWarp() else null

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
private fun rememberAgslCoverWarp(): FrostedCoverWarp? = remember {
    val shader = runCatching { RuntimeShader(FrostedCoverWarpSource) }.getOrNull() ?: return@remember null
    val brush = ShaderBrush(shader)
    val textures = HashMap<ImageBitmap, BitmapShader>(2)
    FrostedCoverWarp { frame, phase, alpha ->
        val texture = textures.getOrPut(frame.bitmap) {
            if (textures.size >= 2) textures.clear()
            BitmapShader(frame.bitmap.asAndroidBitmap(), Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                setFilterMode(BitmapShader.FILTER_MODE_LINEAR)
            }
        }
        val extent = frostedCoverSamplingExtent(size, frame)
        shader.setInputShader("uCover", texture)
        shader.setFloatUniform("uViewport", size.width, size.height)
        shader.setFloatUniform("uTextureSize", frame.bitmap.width.toFloat(), frame.bitmap.height.toFloat())
        shader.setFloatUniform("uExtent", extent.width, extent.height)
        shader.setFloatUniform("uPhase", phase)
        drawRect(brush = brush, alpha = alpha)
    }
}
