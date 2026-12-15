package cp.player.app.ui.component

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import org.jetbrains.skia.DirectContext
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Rect
import org.jetbrains.skia.RuntimeEffect
import org.jetbrains.skia.RuntimeShaderBuilder
import org.jetbrains.skia.SamplingMode
import org.jetbrains.skia.Surface
import kotlin.math.roundToInt
import java.lang.foreign.Arena
import java.lang.foreign.FunctionDescriptor
import java.lang.foreign.Linker
import java.lang.foreign.MemorySegment
import java.lang.foreign.SymbolLookup
import java.lang.foreign.ValueLayout

internal actual fun fluidDarkOverlayAlpha(): Float = 0.20f

actual fun resolveFluidRenderTier(): FluidRenderTier = FluidRenderTier.RUNTIME_SHADER

@Composable
internal actual fun Modifier.renderPlatformFluid(
    tier: FluidRenderTier,
    sceneModel: State<FluidSceneModel>,
    fallback: Brush,
): Modifier {
    val runtimeEffect = remember { DesktopFluidShaderHolder.effect }
    if (runtimeEffect == null) {
        return this.cpMeshGradientBackground(sceneModel)
    }
    return this.cpSkslFluidBackground(runtimeEffect, sceneModel, fallback)
}

/**
 * 桌面端直接用 Skia SkSL [RuntimeEffect] 在 GPU 片元着色器中完成流体混合，
 * 绕过 `MeshGradientPainter.drawTriangles` 每帧海量顶点装箱分配（原 252MB/s）与离屏位图开销。
 */
@Composable
private fun Modifier.cpSkslFluidBackground(
    effect: RuntimeEffect,
    sceneModel: State<FluidSceneModel>,
    fallback: Brush,
): Modifier {
    val builder = remember(effect) { RuntimeShaderBuilder(effect) }
    val paint = remember { Paint().apply { isDither = true } }
    val lodCache = remember(effect) { FluidSkslLodCache() }
    DisposableEffect(lodCache, paint) {
        onDispose {
            lodCache.close()
            paint.close()
        }
    }
    return this.drawBehind {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) {
            drawRect(fallback)
            return@drawBehind
        }

        val model = sceneModel.value
        val rawW = w / FLUID_SKSL_LOD_FACTOR
        val rawH = h / FLUID_SKSL_LOD_FACTOR
        val maxDim = maxOf(rawW, rawH)
        val scale = if (maxDim > FLUID_SKSL_MAX_SIDE) FLUID_SKSL_MAX_SIDE / maxDim else 1f
        val lodW = (rawW * scale).roundToInt().coerceIn(16, FLUID_SKSL_MAX_SIDE_INT)
        val lodH = (rawH * scale).roundToInt().coerceIn(16, FLUID_SKSL_MAX_SIDE_INT)

        drawIntoCanvas { canvas ->
            val nativeCanvas = canvas.nativeCanvas
            val directContext = nativeCanvas.recordingContext
            val cachedImage = if (directContext != null) {
                lodCache.getOrRender(directContext, lodW, lodH, model, builder, paint)
            } else {
                null
            }
            if (cachedImage != null) {
                nativeCanvas.drawImageRect(
                    cachedImage,
                    Rect.makeWH(cachedImage.width.toFloat(), cachedImage.height.toFloat()),
                    Rect.makeWH(w, h),
                    SamplingMode.LINEAR,
                    paint,
                    false,
                )
            } else {
                applyFluidUniforms(builder, w, h, model)
                builder.makeShader().use { shader ->
                    paint.shader = shader
                    nativeCanvas.drawRect(Rect.makeXYWH(0f, 0f, w, h), paint)
                    paint.shader = null
                }
            }
        }
    }
}

private const val FLUID_SKSL_LOD_FACTOR = 4f
private const val FLUID_SKSL_MAX_SIDE = 320f
private const val FLUID_SKSL_MAX_SIDE_INT = 320

private fun applyFluidUniforms(
    builder: RuntimeShaderBuilder,
    resW: Float,
    resH: Float,
    model: FluidSceneModel,
) {
    builder.uniform("uResolution", resW, resH)
    builder.uniform("uTime", model.time)
    val base = model.baseColor
    builder.uniform("uBaseColor", base.red, base.green, base.blue, base.alpha)

    val blobs = model.blobs
    val b1 = blobs.getOrNull(0)
    val b2 = blobs.getOrNull(1)
    val b3 = blobs.getOrNull(2)

    if (b1 != null) {
        builder.uniform("uBlob1Center", b1.center.x, b1.center.y)
        builder.uniform("uBlob1Color", b1.color.red, b1.color.green, b1.color.blue, b1.intensity)
        builder.uniform("uBlob1Reach", b1.reach)
    }
    if (b2 != null) {
        builder.uniform("uBlob2Center", b2.center.x, b2.center.y)
        builder.uniform("uBlob2Color", b2.color.red, b2.color.green, b2.color.blue, b2.intensity)
        builder.uniform("uBlob2Reach", b2.reach)
    }
    if (b3 != null) {
        builder.uniform("uBlob3Center", b3.center.x, b3.center.y)
        builder.uniform("uBlob3Color", b3.color.red, b3.color.green, b3.color.blue, b3.intensity)
        builder.uniform("uBlob3Reach", b3.reach)
    }
}

/**
 * 流体 SkSL 低分辨率（最长边 <= 320px）GPU 离屏缓存：
 * 1. 仅在时间、背景色、Blob 参数或 LOD 尺寸变化时重绘着色器，暂停时完全复用快照；
 * 2. 相比全屏（如 2K/4K）逐像素运行，将片元数量降至约 1/16 ~ 1/144；
 * 3. 若处于软件渲染 / 测试 `ImageComposeScene`（`recordingContext == null`），自动回退到直接绘制。
 */
private class FluidSkslLodCache {
    private var ctx: DirectContext? = null
    private var surface: Surface? = null
    private var snapshot: Image? = null
    private var lodW: Int = 0
    private var lodH: Int = 0

    private var lastTime: Float = Float.NaN
    private var lastBaseValue: Long = Long.MIN_VALUE
    private var lastBlobCount: Int = -1
    private var lastB1X: Float = Float.NaN
    private var lastB1Y: Float = Float.NaN
    private var lastB1Reach: Float = Float.NaN
    private var lastB1Intensity: Float = Float.NaN
    private var lastB1Color: Long = Long.MIN_VALUE
    private var lastB2X: Float = Float.NaN
    private var lastB2Y: Float = Float.NaN
    private var lastB2Reach: Float = Float.NaN
    private var lastB2Intensity: Float = Float.NaN
    private var lastB2Color: Long = Long.MIN_VALUE
    private var lastB3X: Float = Float.NaN
    private var lastB3Y: Float = Float.NaN
    private var lastB3Reach: Float = Float.NaN
    private var lastB3Intensity: Float = Float.NaN
    private var lastB3Color: Long = Long.MIN_VALUE

    fun getOrRender(
        directContext: DirectContext,
        targetW: Int,
        targetH: Int,
        model: FluidSceneModel,
        builder: RuntimeShaderBuilder,
        paint: Paint,
    ): Image? {
        if (ctx !== directContext || surface == null || lodW != targetW || lodH != targetH) {
            runCatching { snapshot?.close() }
            snapshot = null
            runCatching { surface?.close() }
            surface = runCatching {
                Surface.makeRenderTarget(directContext, false, ImageInfo.makeN32Premul(targetW, targetH))
            }.getOrNull() ?: return null
            ctx = directContext
            lodW = targetW
            lodH = targetH
            lastTime = Float.NaN
        }

        val blobs = model.blobs
        val b1 = blobs.getOrNull(0)
        val b2 = blobs.getOrNull(1)
        val b3 = blobs.getOrNull(2)
        val baseValue = model.baseColor.value.toLong()
        val b1X = b1?.center?.x ?: Float.NaN
        val b1Y = b1?.center?.y ?: Float.NaN
        val b1R = b1?.reach ?: Float.NaN
        val b1I = b1?.intensity ?: Float.NaN
        val b1C = b1?.color?.value?.toLong() ?: 0L
        val b2X = b2?.center?.x ?: Float.NaN
        val b2Y = b2?.center?.y ?: Float.NaN
        val b2R = b2?.reach ?: Float.NaN
        val b2I = b2?.intensity ?: Float.NaN
        val b2C = b2?.color?.value?.toLong() ?: 0L
        val b3X = b3?.center?.x ?: Float.NaN
        val b3Y = b3?.center?.y ?: Float.NaN
        val b3R = b3?.reach ?: Float.NaN
        val b3I = b3?.intensity ?: Float.NaN
        val b3C = b3?.color?.value?.toLong() ?: 0L

        val unchanged = snapshot != null &&
            lastTime == model.time &&
            lastBaseValue == baseValue &&
            lastBlobCount == blobs.size &&
            lastB1X.sameOrBothNaN(b1X) && lastB1Y.sameOrBothNaN(b1Y) &&
            lastB1Reach.sameOrBothNaN(b1R) && lastB1Intensity.sameOrBothNaN(b1I) && lastB1Color == b1C &&
            lastB2X.sameOrBothNaN(b2X) && lastB2Y.sameOrBothNaN(b2Y) &&
            lastB2Reach.sameOrBothNaN(b2R) && lastB2Intensity.sameOrBothNaN(b2I) && lastB2Color == b2C &&
            lastB3X.sameOrBothNaN(b3X) && lastB3Y.sameOrBothNaN(b3Y) &&
            lastB3Reach.sameOrBothNaN(b3R) && lastB3Intensity.sameOrBothNaN(b3I) && lastB3Color == b3C

        if (unchanged) return snapshot

        val targetSurface = surface ?: return null
        // 先关闭旧快照，保证 surface 保持独占所有权以便 Skia 复用底层 GPU 纹理。
        runCatching { snapshot?.close() }
        snapshot = null

        applyFluidUniforms(builder, targetW.toFloat(), targetH.toFloat(), model)
        builder.makeShader().use { shader ->
            paint.shader = shader
            targetSurface.canvas.drawRect(Rect.makeXYWH(0f, 0f, targetW.toFloat(), targetH.toFloat()), paint)
            paint.shader = null
        }

        val rendered = runCatching { targetSurface.makeImageSnapshot() }.getOrNull()
        if (rendered != null) {
            snapshot = rendered
            lastTime = model.time
            lastBaseValue = baseValue
            lastBlobCount = blobs.size
            lastB1X = b1X; lastB1Y = b1Y; lastB1Reach = b1R; lastB1Intensity = b1I; lastB1Color = b1C
            lastB2X = b2X; lastB2Y = b2Y; lastB2Reach = b2R; lastB2Intensity = b2I; lastB2Color = b2C
            lastB3X = b3X; lastB3Y = b3Y; lastB3Reach = b3R; lastB3Intensity = b3I; lastB3Color = b3C
        }
        return rendered
    }

    fun close() {
        runCatching { snapshot?.close() }
        snapshot = null
        runCatching { surface?.close() }
        surface = null
        ctx = null
        lodW = 0
        lodH = 0
        lastTime = Float.NaN
    }
}

private fun Float.sameOrBothNaN(other: Float): Boolean =
    this == other || (this.isNaN() && other.isNaN())

internal object DesktopFluidShaderHolder {
    val effect: RuntimeEffect? = runCatching { RuntimeEffect.makeForShader(SKSL_FLUID_SRC) }.getOrNull()
}

private const val SKSL_FLUID_SRC = """
uniform float2 uResolution;
uniform float uTime;
uniform half4 uBaseColor;

uniform float2 uBlob1Center;
uniform half4 uBlob1Color;
uniform float uBlob1Reach;

uniform float2 uBlob2Center;
uniform half4 uBlob2Color;
uniform float uBlob2Reach;

uniform float2 uBlob3Center;
uniform half4 uBlob3Color;
uniform float uBlob3Reach;

float3 srgbToLinear(float3 c) {
    return mix(
        c / 12.92,
        pow(max((c + 0.055) / 1.055, float3(0.0)), float3(2.4)),
        step(float3(0.04045), c)
    );
}

float3 linearToSrgb(float3 c) {
    return mix(
        c * 12.92,
        1.055 * pow(max(c, float3(0.0)), float3(1.0 / 2.4)) - 0.055,
        step(float3(0.0031308), c)
    );
}

float hash(float2 p) {
    float2 q = fract(p * float2(123.34, 456.21));
    q += dot(q, q + 45.32);
    return fract(q.x * q.y);
}

float vnoise(float2 p) {
    float2 i = floor(p);
    float2 f = fract(p);
    float2 u = f * f * (3.0 - 2.0 * f);
    float a = hash(i);
    float b = hash(i + float2(1.0, 0.0));
    float c = hash(i + float2(0.0, 1.0));
    float d = hash(i + float2(1.0, 1.0));
    return mix(mix(a, b, u.x), mix(c, d, u.x), u.y);
}

half4 main(float2 fragCoord) {
    float2 uv = fragCoord / max(uResolution, float2(1.0));
    float t = uTime * 0.15;
    float warp = vnoise(uv * 2.2 + float2(t * 0.4, t * 0.3));
    float2 warpedUv = uv + float2(cos(warp * 6.28318), sin(warp * 6.28318)) * 0.06;

    float3 colLin = srgbToLinear(float3(uBaseColor.rgb));

    float d1 = length(warpedUv - uBlob1Center) / max(0.1, uBlob1Reach);
    float w1 = (1.0 - smoothstep(0.0, 1.0, d1)) * 0.76 * clamp(float(uBlob1Color.a), 0.7, 1.1);
    colLin = mix(colLin, srgbToLinear(float3(uBlob1Color.rgb)), w1);

    float d2 = length(warpedUv - uBlob2Center) / max(0.1, uBlob2Reach);
    float w2 = (1.0 - smoothstep(0.0, 1.0, d2)) * 0.76 * clamp(float(uBlob2Color.a), 0.7, 1.1);
    colLin = mix(colLin, srgbToLinear(float3(uBlob2Color.rgb)), w2);

    float d3 = length(warpedUv - uBlob3Center) / max(0.1, uBlob3Reach);
    float w3 = (1.0 - smoothstep(0.0, 1.0, d3)) * 0.72 * clamp(float(uBlob3Color.a), 0.7, 1.1);
    colLin = mix(colLin, srgbToLinear(float3(uBlob3Color.rgb)), w3);

    return half4(half3(linearToSrgb(clamp(colLin, 0.0, 1.0))), 1.0);
}
"""

/**
 * 用 Win32 `EnumDisplaySettingsW` 读主显示器刷新率，不碰 AWT `GraphicsEnvironment`。
 *
 * `DEVMODEW.dmDisplayFrequency` 位于偏移 184（Windows SDK `wingdi.h` 核对：
 * 64 字节设备名 + 8 × WORD/DWORD 头 + 8 字节 union + 10 × short + 64 字节 formName
 * + WORD + 6 × DWORD）。查询失败一律回 60 Hz —— 与原实现的兜底一致。
 *
 * ⚠️ `jint(void*, jint, void*)` 这条 downcall 签名登记在
 * `app/graalvm/reachability-metadata.json`，改动要同步。
 */
@Composable
actual fun rememberFluidFpsConfig(targetFps: Int): FluidFpsConfig {
    return remember(targetFps) {
        val hz = runCatching { displayRefreshRateHz() }
            .getOrDefault(60)
            .takeIf { it in 1..240 } ?: 60
        calculateFluidFpsConfig(hz, targetFps)
    }
}

private fun displayRefreshRateHz(): Int {
    if (!System.getProperty("os.name").orEmpty().startsWith("Windows", ignoreCase = true)) return 60
    return Arena.ofConfined().use { arena ->
        val linker = Linker.nativeLinker()
        val user32 = SymbolLookup.libraryLookup("user32", arena)
        val enumDisplaySettings = linker.downcallHandle(
            user32.find("EnumDisplaySettingsW").orElseThrow(),
            FunctionDescriptor.of(
                ValueLayout.JAVA_INT,
                ValueLayout.ADDRESS,
                ValueLayout.JAVA_INT,
                ValueLayout.ADDRESS,
            ),
        )
        val devMode = arena.allocate(DEVMODEW_BYTES)
        // DEVMODEW.dmSize = sizeof(DEVMODEW)，EnumDisplaySettingsW 要求调用方先填。
        devMode.set(ValueLayout.JAVA_SHORT, DM_SIZE_OFFSET, DEVMODEW_SIZE.toShort())
        val ok = enumDisplaySettings.invokeWithArguments(
            MemorySegment.NULL, ENUM_CURRENT_SETTINGS, devMode,
        ) as Int
        if (ok == 0) return@use 60
        devMode.get(ValueLayout.JAVA_INT, DM_DISPLAY_FREQUENCY_OFFSET)
    }
}

private const val DEVMODEW_BYTES = 256L
private const val DEVMODEW_SIZE = 220
private const val DM_SIZE_OFFSET = 68L
private const val DM_DISPLAY_FREQUENCY_OFFSET = 184L
private const val ENUM_CURRENT_SETTINGS = -1
