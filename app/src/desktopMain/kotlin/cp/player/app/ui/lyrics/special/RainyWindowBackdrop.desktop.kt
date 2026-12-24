package cp.player.app.ui.lyrics.special

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import cp.player.app.ui.util.DesktopShell
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.BlendMode
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.FilterTileMode
import org.jetbrains.skia.FilterBlurMode
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.MaskFilter
import org.jetbrains.skia.Paint
import org.jetbrains.skia.PaintMode
import org.jetbrains.skia.PaintStrokeCap
import org.jetbrains.skia.Rect
import org.jetbrains.skia.RuntimeEffect
import org.jetbrains.skia.RuntimeShaderBuilder
import org.jetbrains.skia.SamplingMode
import kotlin.math.abs
import kotlin.math.hypot

/**
 * 桌面端雨夜窗景 V2 —— 单 Pass 纯 GPU 着色器管线：
 *
 * - **零 CPU Raster 离屏模糊**：直接向主画布提交一条 SkSL 着色器，由 ANGLE D3D11 全程 GPU 加速，
 *   彻底解决之前 `recordingContext == null` 回退 `Surface.makeRaster` 导致的严重卡顿。
 * - **真摄影感夜景散景（50mm f/1.4 质感）**：用解析光学光圈弥散盘（亮边缘微环 + 柔和暗角 + 色彩层次）
 *   代替廉价方块大楼，背光水汽被暖黄路灯与绯红车灯自然照亮。
 * - **真物理光学雨滴**：多层大小递进的水滴 + 顺滑「停-滑-停」尾迹 + 内部倒置透镜折射 + 单侧冷白高光 + 微暗底缘。
 * - **轻量可选擦窗掩码**：仅在用户拖动擦窗时才增量更新 128×72 的微小掩码，平时 0 额外 CPU 开销。
 */
@Composable
actual fun RainyWindowBackdrop(
    config: RainyWindowConfig,
    accentColors: List<Color>,
    playing: Boolean,
    wipeTrigger: Int,
    refogTrigger: Int,
    onPointerInteract: () -> Unit,
    modifier: Modifier,
) {
    val windowEffect = remember { DesktopRainyWindowShaderHolder.windowEffect }
    if (windowEffect == null) {
        RainyWindowCanvasFallback(
            config = config,
            accentColors = accentColors,
            playing = playing,
            modifier = modifier,
        )
        return
    }

    val renderer = remember(windowEffect) { DesktopRainyWindowRenderer(windowEffect) }
    DisposableEffect(renderer) {
        onDispose { renderer.close() }
    }

    val latestConfig = rememberUpdatedState(config)
    val latestAccents = rememberUpdatedState(accentColors)
    val latestInteract = rememberUpdatedState(onPointerInteract)
    val active = playing || config.keepRainingWhenPaused

    val frameTick = remember { mutableLongStateOf(0L) }

    LaunchedEffect(wipeTrigger) {
        if (wipeTrigger > 0) {
            renderer.clearFog()
            frameTick.longValue++
        }
    }
    LaunchedEffect(refogTrigger) {
        if (refogTrigger > 0) {
            renderer.refogAll()
            frameTick.longValue++
        }
    }

    LaunchedEffect(active, DesktopShell.isWindowHidden) {
        if (DesktopShell.isWindowHidden) return@LaunchedEffect
        var prevNanos = 0L
        while (true) {
            val now = withFrameNanos { it }
            if (prevNanos != 0L) {
                val dt = ((now - prevNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
                if (active) {
                    renderer.advance(dt, latestConfig.value)
                    frameTick.longValue++
                }
            }
            prevNanos = now
        }
    }

    val pointerMod = Modifier.pointerInput(config.wipeEnabled) {
        if (!config.wipeEnabled) return@pointerInput
        awaitPointerEventScope {
            var lastNorm: Offset? = null
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.firstOrNull() ?: continue
                val w = size.width.toFloat().coerceAtLeast(1f)
                val h = size.height.toFloat().coerceAtLeast(1f)
                val norm = Offset(
                    (change.position.x / w).coerceIn(0f, 1f),
                    (change.position.y / h).coerceIn(0f, 1f),
                )
                if (change.pressed) {
                    val prev = lastNorm
                    if (prev != null) {
                        if (hypot(norm.x - prev.x, norm.y - prev.y) > 0.002f) {
                            renderer.wipeLine(prev.x, prev.y, norm.x, norm.y)
                            frameTick.longValue++
                            latestInteract.value()
                        }
                    } else {
                        renderer.wipeLine(norm.x, norm.y, norm.x, norm.y)
                        frameTick.longValue++
                        latestInteract.value()
                    }
                    lastNorm = norm
                } else {
                    lastNorm = null
                }
            }
        }
    }

    Box(
        modifier = modifier
            .then(pointerMod)
            .drawBehind {
                val _tick = frameTick.longValue
                val w = size.width
                val h = size.height
                if (w <= 1f || h <= 1f) return@drawBehind
                val cfg = latestConfig.value
                val accents = latestAccents.value
                drawIntoCanvas { canvas ->
                    renderer.draw(canvas.nativeCanvas, w, h, cfg, accents)
                }
                if (cfg.showFrame) {
                    drawWindowFrameOverlay(w, h)
                }
            },
    )
}

internal object DesktopRainyWindowShaderHolder {
    val windowEffect: RuntimeEffect? = runCatching {
        RuntimeEffect.makeForShader(SKSL_RAINY_WINDOW_V2)
    }.onFailure {
        println("[RainyWindow] V2 SkSL 编译失败: ${it.message}")
    }.getOrNull()
}

private const val WIPE_MASK_W = 128
private const val WIPE_MASK_H = 72

private class DesktopRainyWindowRenderer(
    effect: RuntimeEffect,
) {
    private val builder = RuntimeShaderBuilder(effect)
    private val paint = Paint().apply { isAntiAlias = false; isDither = true }

    // 极小 128x72 擦窗掩码（仅在用户拖动擦窗/点按钮时才重绘上传，平时完全静态零开销）
    private val maskBitmap = Bitmap().apply {
        allocPixels(ImageInfo.makeN32Premul(WIPE_MASK_W, WIPE_MASK_H))
        erase(0x00000000)
    }
    private val maskCanvas = Canvas(maskBitmap)
    private val wipePaint = Paint().apply {
        isAntiAlias = true
        color = 0xCCFFFFFF.toInt()
        mode = PaintMode.STROKE
        strokeCap = PaintStrokeCap.ROUND
        strokeWidth = 9.5f
        maskFilter = MaskFilter.makeBlur(FilterBlurMode.NORMAL, 2.8f)
    }
    private val regrowPaint = Paint().apply {
        isAntiAlias = false
        blendMode = BlendMode.DST_OUT
        color = 0x05FFFFFF
    }

    private var maskImage: Image? = null
    private var maskDirty = true
    private var hasAnyWipe = false
    private var regrowAccum = 0f
    private var timeSec = 21.6f
    private var globalWipeBoost = 0f

    fun advance(dt: Float, config: RainyWindowConfig) {
        timeSec = (timeSec + dt) % 3600f
        if (globalWipeBoost > 0f) {
            globalWipeBoost = (globalWipeBoost - dt * 0.08f).coerceAtLeast(0f)
        }
        // 仅当存在用户擦除痕迹时才低频 (~5Hz) 缓慢回雾
        if (hasAnyWipe) {
            regrowAccum += dt
            if (regrowAccum >= 0.22f) {
                regrowAccum = 0f
                val fadeA = (config.fogLevel.regrowRate * 2600f).toInt().coerceIn(1, 5)
                regrowPaint.color = (fadeA shl 24) or 0xFFFFFF
                maskCanvas.drawRect(Rect.makeWH(WIPE_MASK_W.toFloat(), WIPE_MASK_H.toFloat()), regrowPaint)
                maskDirty = true
            }
        }
    }

    fun wipeLine(x0: Float, y0: Float, x1: Float, y1: Float) {
        val sx = x0 * WIPE_MASK_W
        val sy = y0 * WIPE_MASK_H
        val ex = x1 * WIPE_MASK_W
        val ey = y1 * WIPE_MASK_H
        if (abs(ex - sx) < 0.2f && abs(ey - sy) < 0.2f) {
            maskCanvas.drawCircle(sx, sy, 4.8f, wipePaint.apply { mode = PaintMode.FILL })
            wipePaint.mode = PaintMode.STROKE
        } else {
            maskCanvas.drawLine(sx, sy, ex, ey, wipePaint)
        }
        hasAnyWipe = true
        maskDirty = true
    }

    fun clearFog() {
        globalWipeBoost = 1.0f
        maskCanvas.clear(0xEEFFFFFF.toInt())
        hasAnyWipe = true
        maskDirty = true
    }

    fun refogAll() {
        globalWipeBoost = 0f
        maskCanvas.clear(0x00000000)
        hasAnyWipe = false
        maskDirty = true
    }

    fun draw(
        canvas: Canvas,
        width: Float,
        height: Float,
        config: RainyWindowConfig,
        accentColors: List<Color>,
    ) {
        if (maskDirty || maskImage == null) {
            maskImage?.close()
            maskImage = Image.makeFromBitmap(maskBitmap)
            maskDirty = false
        }
        val img = maskImage ?: return
        val cover0 = accentColors.getOrElse(0) { Color(0xFF284D76) }
        val cover1 = accentColors.getOrElse(1) { Color(0xFF5D3A6E) }

        val maskShader = img.makeShader(
            FilterTileMode.CLAMP,
            FilterTileMode.CLAMP,
            SamplingMode.LINEAR,
            null,
        )
        try {
            builder.uniform("uResolution", width, height)
            builder.uniform("uTime", timeSec)
            builder.uniform("uRain", config.rainIntensity.factor)
            builder.uniform("uFog", (config.fogLevel.targetAlpha * (1f - globalWipeBoost * 0.85f)).coerceIn(0.05f, 1f))
            builder.uniform("uTone", config.tone.shaderIndex)
            builder.uniform("uCoverTint1", cover0.red, cover0.green, cover0.blue)
            builder.uniform("uCoverTint2", cover1.red, cover1.green, cover1.blue)
            builder.uniform("uWipeMaskSize", WIPE_MASK_W.toFloat(), WIPE_MASK_H.toFloat())
            builder.child("uWipeMask", maskShader)
            builder.makeShader().use { shader ->
                paint.shader = shader
                canvas.drawRect(Rect.makeWH(width, height), paint)
                paint.shader = null
            }
        } finally {
            maskShader.close()
        }
    }

    fun close() {
        maskImage?.close()
        maskImage = null
        maskCanvas.close()
        maskBitmap.close()
        paint.close()
        wipePaint.close()
        regrowPaint.close()
    }
}

/**
 * 电影级雨夜窗景单 Pass SkSL 着色器（V2）：
 *
 * - 景深外焦街景：模拟 50mm f/1.4 大光圈真实散景（柔和边缘亮环 + 暖钠灯 / 绯红尾灯 / 冷白前灯 / 远景店招微光）
 * - 背光凝结水雾：水汽本身被后方的街景暖光/冷光透射照亮，边缘微厚，不再是廉价灰蒙蒙遮罩
 * - 真实光学雨滴：三层比例层次（细密微水珠 + 慢滑中水滴 + 清晰大水滴），
 *   带顺滑停-滑-停尾迹、倒置凸透镜折射与单侧微冷高光
 * - 全程无 `pow(0/负数)`、无发散分支纹理采样，100% ANGLE D3D11 安全且极速
 */
private const val SKSL_RAINY_WINDOW_V2 = """
uniform float2 uResolution;
uniform float uTime;
uniform float uRain;
uniform float uFog;
uniform float uTone;
uniform float3 uCoverTint1;
uniform float3 uCoverTint2;
uniform float2 uWipeMaskSize;
uniform shader uWipeMask;

float hash11(float p) {
    p = fract(p * 0.1031);
    p *= p + 33.33;
    p *= p + p;
    return fract(p);
}

float hash21(float2 p) {
    float3 p3 = fract(float3(p.x, p.y, p.x) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}

float3 N13(float p) {
    float3 p3 = fract(float3(p) * float3(0.1031, 0.11369, 0.13787));
    p3 += dot(p3, p3.yzx + 19.19);
    return fract(float3((p3.x + p3.y) * p3.z, (p3.x + p3.z) * p3.y, (p3.y + p3.z) * p3.x));
}

float vnoise(float2 p) {
    float2 i = floor(p);
    float2 f = fract(p);
    float2 u = f * f * (3.0 - 2.0 * f);
    return mix(
        mix(hash21(i), hash21(i + float2(1.0, 0.0)), u.x),
        mix(hash21(i + float2(0.0, 1.0)), hash21(i + float2(1.0, 1.0)), u.x),
        u.y
    );
}

float Saw(float b, float t) {
    return smoothstep(0.0, b, t) * (1.0 - smoothstep(b, 1.0, t));
}

float pow2(float x) {
    return x * x;
}

// 真实大光圈散景光斑：柔和内 disc + 微亮光学边缘环 + 远扩散晕
float lensBokeh(float2 uv, float2 c, float radius, float aspect, float softness) {
    float2 d = (uv - c) * float2(aspect, 1.0);
    float r = length(d) / max(radius, 0.002);
    float edge = clamp(softness, 0.18, 0.85);
    float disc = 1.0 - smoothstep(1.0 - edge, 1.0 + edge * 0.35, r);
    float rt = (r - 0.80) * 6.5;
    float rim = exp(-rt * rt) * (1.0 - smoothstep(0.85, 1.25, r));
    float halo = exp(-r * r * 1.15);
    return disc * 0.58 + rim * (0.28 * (1.0 - edge)) + halo * 0.34;
}

// 模拟失焦后的城市夜街与车流灯光（无生硬矩形大楼，真摄影景深）
float3 nightStreetBokeh(float2 uv, float aspect, float t, float blurScale) {
    float3 skyTop = float3(0.010, 0.018, 0.042);
    float3 skyMid = float3(0.032, 0.052, 0.095);
    float3 horizonGlow = float3(0.088, 0.072, 0.082);
    float3 roadCol = float3(0.012, 0.015, 0.026);
    float3 warmA = float3(1.00, 0.64, 0.24);
    float3 warmB = float3(1.00, 0.80, 0.48);
    float3 neonCyan = float3(0.22, 0.72, 0.90);
    float3 neonRose = float3(0.92, 0.28, 0.44);
    float3 tailRed = float3(1.00, 0.16, 0.22);
    float3 headWhite = float3(0.94, 0.96, 1.00);

    if (uTone > 0.5 && uTone < 1.5) {
        skyTop = float3(0.028, 0.016, 0.018);
        skyMid = float3(0.078, 0.042, 0.032);
        horizonGlow = float3(0.185, 0.095, 0.055);
        neonCyan = float3(1.00, 0.62, 0.24);
        neonRose = float3(0.90, 0.32, 0.24);
    } else if (uTone >= 1.5) {
        skyTop = mix(float3(0.010, 0.014, 0.030), uCoverTint1 * 0.12, 0.68);
        skyMid = mix(float3(0.035, 0.046, 0.082), uCoverTint2 * 0.24, 0.68);
        horizonGlow = mix(float3(0.085, 0.080, 0.110), uCoverTint1 * 0.30, 0.58);
        neonCyan = mix(neonCyan, uCoverTint1, 0.72);
        neonRose = mix(neonRose, uCoverTint2, 0.72);
    }

    // 暗部夜空 → 柔和雨夜地平线 → 深色湿润街道
    float vSky = smoothstep(0.0, 0.64, uv.y);
    float3 col = mix(skyTop, skyMid, vSky);
    float hBand = exp(-((uv.y - 0.64) * 4.2) * ((uv.y - 0.64) * 4.2));
    col += horizonGlow * hBand;
    float vRoad = smoothstep(0.66, 0.98, uv.y);
    col = mix(col, roadCol, vRoad * 0.76);

    // 柔焦建筑阴影剪影（用平滑噪声起伏，绝不出现生硬像素块）
    float skyline = 0.42 + 0.13 * sin(uv.x * 9.0 + 0.7) + 0.08 * sin(uv.x * 21.0 - 1.2) + 0.06 * vnoise(float2(uv.x * 11.0, 3.0));
    float bMass = smoothstep(skyline - 0.05 * blurScale, skyline + 0.06 * blurScale, uv.y) * (1.0 - smoothstep(0.68, 0.80, uv.y));
    col *= (1.0 - bMass * 0.46);

    float soft = clamp(0.28 * blurScale, 0.24, 0.84);

    // 远景暖色路灯 & 店内灯火散景群（不同焦距层次的大小变化）
    col += warmA * lensBokeh(uv, float2(0.08, 0.57), 0.110 * blurScale, aspect, soft) * 0.54;
    col += warmB * lensBokeh(uv, float2(0.19, 0.49), 0.072 * blurScale, aspect, soft * 0.9) * 0.50;
    col += neonCyan * lensBokeh(uv, float2(0.29, 0.62), 0.092 * blurScale, aspect, soft) * 0.34;
    col += warmA * lensBokeh(uv, float2(0.41, 0.54), 0.128 * blurScale, aspect, soft * 1.1) * 0.44;
    col += warmB * lensBokeh(uv, float2(0.54, 0.46), 0.064 * blurScale, aspect, soft * 0.85) * 0.46;
    col += neonRose * lensBokeh(uv, float2(0.65, 0.58), 0.105 * blurScale, aspect, soft) * 0.36;
    col += warmA * lensBokeh(uv, float2(0.76, 0.52), 0.095 * blurScale, aspect, soft) * 0.52;
    col += warmB * lensBokeh(uv, float2(0.88, 0.44), 0.068 * blurScale, aspect, soft * 0.85) * 0.48;
    col += neonCyan * lensBokeh(uv, float2(0.93, 0.63), 0.085 * blurScale, aspect, soft) * 0.30;

    // 中远景细碎高楼暖窗散景点（错落柔和光斑，不做整齐格子）
    col += warmB * lensBokeh(uv, float2(0.14, 0.35), 0.026 * blurScale, aspect, soft) * 0.42;
    col += warmA * lensBokeh(uv, float2(0.24, 0.40), 0.022 * blurScale, aspect, soft) * 0.38;
    col += warmB * lensBokeh(uv, float2(0.47, 0.36), 0.024 * blurScale, aspect, soft) * 0.34;
    col += neonCyan * lensBokeh(uv, float2(0.60, 0.38), 0.028 * blurScale, aspect, soft) * 0.24;
    col += warmA * lensBokeh(uv, float2(0.82, 0.34), 0.026 * blurScale, aspect, soft) * 0.40;

    // 流动的车辆灯光（近景大红尾灯 + 冷白前灯 + 柔和路面拖影倒影）
    float h1 = fract(t * 0.036 + 0.12) * 1.56 - 0.28;
    float t1 = 1.28 - fract(t * 0.029 + 0.41) * 1.56;
    float t2 = 1.28 - fract(t * 0.043 + 0.78) * 1.56;

    float headGlow = lensBokeh(uv, float2(h1, 0.65), 0.082 * blurScale, aspect, soft) * 0.68
                   + lensBokeh(uv, float2(h1 - 0.048, 0.65), 0.068 * blurScale, aspect, soft) * 0.46;
    float tailGlow = lensBokeh(uv, float2(t1, 0.67), 0.092 * blurScale, aspect, soft) * 0.78
                   + lensBokeh(uv, float2(t1 + 0.044, 0.67), 0.072 * blurScale, aspect, soft) * 0.50
                   + lensBokeh(uv, float2(t2, 0.69), 0.064 * blurScale, aspect, soft) * 0.52;

    col += headWhite * headGlow;
    col += tailRed * tailGlow;

    // 湿润路面的长条柔光倒影（用 smoothstep 无缝融进地平线，绝无硬横线）
    float roadMask = smoothstep(0.62, 0.72, uv.y);
    float ry = max(uv.y - 0.65, 0.0) * 2.8;
    float rFade = exp(-ry * 1.15) * roadMask;
    col += warmA * exp(-pow2((uv.x - 0.08) * 6.5)) * rFade * 0.28;
    col += warmA * exp(-pow2((uv.x - 0.41) * 5.8)) * rFade * 0.24;
    col += neonRose * exp(-pow2((uv.x - 0.65) * 6.2)) * rFade * 0.20;
    col += warmB * exp(-pow2((uv.x - 0.76) * 6.8)) * rFade * 0.26;
    col += headWhite * exp(-pow2((uv.x - h1) * 8.0)) * rFade * 0.34;
    col += tailRed * exp(-pow2((uv.x - t1) * 7.2)) * rFade * 0.42;

    return col;
}

// 干净自然的滑落雨滴（直接 Skia y 向下坐标系：严格重力下落 + 停-滑-停节奏 + 向上收尖尾迹）
// 返回 float4(normalX, normalY, dropMask, trailMask)
float4 dropLayer(float2 uv, float t, float scale) {
    float2 UV = uv;
    // Skia y 向下为正：uv.y -= speed * t 使网格严格向下滚动（物理重力方向）
    uv.y -= t * 0.48;
    float2 a = float2(5.2, 1.0) * scale;
    float2 grid = a * 2.0;
    float2 id = floor(uv * grid);
    uv.y += hash11(id.x * 13.7 + scale * 31.1);
    id = floor(uv * grid);

    float3 n = N13(id.x * 35.2 + id.y * 2376.1 + scale * 77.3);
    float activeKeep = step(0.28, n.y); // 自然稀疏，不要像密密麻麻的黑钉子
    float2 st = fract(uv * grid) - float2(0.5, 0.0);

    float x = (n.x - 0.5) * 0.68;
    float yy = UV.y * 12.0;
    float wiggle = sin(yy + sin(yy * 1.3 + n.z * 6.283)) * 0.55;
    x += wiggle * (0.42 - abs(x)) * (n.z - 0.5);

    // 停-滑-停（stick-slip）：任何时刻净下落速度均 > 0，绝不反重力上飘
    float ti = fract(t * 0.62 + n.z);
    float y = 0.5 + (0.5 - Saw(0.84, ti)) * 0.62;
    float2 p = float2(x, y);

    // 饱满圆润泪滴（下圆上微尖）
    float2 dp = (st - p) * a.yx;
    dp.y *= (dp.y < 0.0) ? 1.18 : 0.84;
    float d = length(dp);
    float mainDrop = (1.0 - smoothstep(0.0, 0.34, d)) * activeKeep;

    // 向上渐细淡出的纤细擦雾尾迹（仅在水滴上方 st.y < y 存在）
    float above = y - st.y;
    float r = sqrt(max(1.0 - smoothstep(0.0, max(y, 0.05), above), 0.0));
    float rSafe = max(r, 0.03);
    float cd = abs(st.x - x);
    float trailFront = smoothstep(-0.02, 0.03, above);
    float trail = (1.0 - smoothstep(0.02 * rSafe, 0.13 * rSafe, cd)) * trailFront * r * r * activeKeep;

    // 尾迹中稀疏清透的残留小珠（停留在玻璃原位不跟随下滑）
    float y2 = fract(UV.y * 7.5 + n.y * 3.0) + (st.y - 0.5);
    float dd = length(st - float2(x, y2));
    float trailBead = (1.0 - smoothstep(0.0, 0.15 * rSafe, dd)) * r * trailFront * activeKeep * step(0.42, n.z);

    float m = clamp(mainDrop + trailBead * 0.68, 0.0, 1.0);
    float2 off = (st - p) * mainDrop * 1.05
               + (st - float2(x, y2)) * trailBead * 0.36;
    return float4(off, m, clamp(trail, 0.0, 1.0));
}

// 细密静止冷凝微水珠
float3 staticDrops(float2 uv, float t, float density) {
    uv *= density;
    float2 id = floor(uv);
    uv = fract(uv) - 0.5;
    float3 n = N13(id.x * 107.45 + id.y * 3543.654);
    float2 p = (n.xy - 0.5) * 0.72;
    float d = length(uv - p);
    float fade = Saw(0.03, fract(t * 0.22 + n.z));
    float rad = 0.19 + 0.10 * n.y;
    float c = (1.0 - smoothstep(0.0, rad, d)) * fract(n.z * 9.3) * (0.40 + 0.60 * fade);
    return float3((uv - p) * c, c);
}

half4 main(float2 fragCoord) {
    float2 res = max(uResolution, float2(1.0));
    float2 uv = fragCoord / res;
    float aspect = res.x / res.y;
    float2 dropUv = (fragCoord - 0.5 * res) / res.y;

    float rainScale = clamp(uRain, 0.35, 1.5);
    float t = uTime * (0.14 + rainScale * 0.06);

    // 1. 多层次雨滴计算
    float3 sdFine = staticDrops(dropUv, uTime * 0.14, 32.0);
    float3 sdMid = staticDrops(dropUv + float2(4.1, 2.3), uTime * 0.11, 18.0);
    float4 l1 = dropLayer(dropUv * 1.02, t, 1.0);
    float4 l2 = dropLayer(dropUv * 1.56 + float2(3.1, 1.7), t * 1.18, 1.0);

    float staticAmt = 0.26 + rainScale * 0.34;
    float dropMask = clamp(sdFine.z * staticAmt * 0.68 + sdMid.z * staticAmt * 0.48 + l1.z + l2.z * 0.66, 0.0, 1.0);
    float trailMask = clamp(l1.w * 0.85 + l2.w * 0.60, 0.0, 1.0);
    float2 normalOff = sdFine.xy * staticAmt * 0.020 + sdMid.xy * staticAmt * 0.028 + l1.xy * 0.082 + l2.xy * 0.052;

    // 2. 背光凝结水雾（角落与底部更浓，尾迹柔和透出底层景深）
    float wiped = float(uWipeMask.eval(clamp(uv, 0.0, 1.0) * uWipeMaskSize).a);
    float mistTex = 0.82 + 0.30 * vnoise(uv * float2(aspect * 5.2, 5.2) + float2(1.7, 3.3));
    float edgeBoost = 0.86 + 0.30 * smoothstep(0.28, 0.92, length((uv - float2(0.5, 0.44)) * float2(1.0, 1.15)));
    float baseFog = clamp(uFog * mistTex * edgeBoost * (1.0 - wiped * 0.92), 0.0, 0.96);
    float fog = baseFog * (1.0 - smoothstep(0.08, 0.72, trailMask * 0.85 + dropMask * 0.88));

    // 3. 解析景深合成：清晰夜街散景 vs 雾散柔焦夜街
    float3 sharpCol = nightStreetBokeh(uv, aspect, uTime, 1.0);
    float3 fogCol = nightStreetBokeh(uv, aspect, uTime, 2.35);
    float3 glassCol = mix(sharpCol, fogCol, fog);

    // 水汽被背后的路灯/车灯「背光透射」，自然不死灰
    float lum = dot(fogCol, float3(0.299, 0.587, 0.114));
    float3 backLitMist = mix(float3(0.08, 0.11, 0.17), fogCol * 1.48 + float3(0.04, 0.045, 0.06), clamp(lum * 3.8, 0.0, 1.0));
    glassCol = mix(glassCol, backLitMist, fog * 0.52);

    // 4. 通透凸透镜水滴折射（带微亮环境透光，不再发黑像汞珠）
    float2 refractUv = clamp(uv - normalOff * 1.45, 0.002, 0.998);
    float3 refractSrc = mix(sharpCol, fogCol, 0.35);
    float3 refractShift = nightStreetBokeh(refractUv, aspect, uTime, 0.85);
    float3 refracted = mix(refractSrc, refractShift, 0.78) * 1.18 + float3(0.05, 0.07, 0.10);

    float rim = smoothstep(0.16, 0.52, dropMask) * (1.0 - smoothstep(0.52, 0.92, dropMask));
    float2 nDir = normalize(normalOff + float2(0.0001));
    float topSpec = clamp(dot(nDir, float2(-0.46, -0.89)), 0.0, 1.0);
    float botShade = clamp(dot(nDir, float2(0.28, 0.96)), 0.0, 1.0);
    float spec = topSpec * topSpec * topSpec;

    refracted *= (1.0 - botShade * 0.24 * rim);
    refracted += float3(0.86, 0.93, 1.00) * spec * rim * 0.68;
    refracted += float3(1.00, 0.82, 0.54) * rim * 0.12;
    glassCol = mix(glassCol, refracted, smoothstep(0.06, 0.44, dropMask));

    // 清透湿润尾迹泛光（替代之前发黑的针状竖线）
    glassCol += (float3(0.22, 0.28, 0.36) + fogCol * 0.55) * trailMask * baseFog * 0.16;

    // 5. 柔电影色调映射 + 四角暗角 + 防色带胶片微颗粒
    glassCol = glassCol / (glassCol + float3(0.76));
    glassCol = clamp(glassCol * 1.18, 0.0, 1.0);

    float vig = 1.0 - smoothstep(0.42, 1.06, length((uv - 0.5) * float2(1.02, 1.0)));
    glassCol *= mix(0.56, 1.0, vig);

    float grain = (hash21(fragCoord + fract(uTime * 7.3) * 19.0) - 0.5) * 0.016;
    return half4(half3(clamp(glassCol + grain, 0.0, 1.0)), 1.0);
}
"""
