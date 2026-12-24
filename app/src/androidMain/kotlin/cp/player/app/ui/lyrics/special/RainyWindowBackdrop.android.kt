package cp.player.app.ui.lyrics.special

import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import cp.player.app.ui.util.DesktopShell
import kotlin.math.hypot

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
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        AndroidAgslRainyWindowBackdrop(
            config = config,
            accentColors = accentColors,
            playing = playing,
            wipeTrigger = wipeTrigger,
            refogTrigger = refogTrigger,
            onPointerInteract = onPointerInteract,
            modifier = modifier,
        )
    } else {
        RainyWindowCanvasFallback(
            config = config,
            accentColors = accentColors,
            playing = playing,
            modifier = modifier,
        )
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
private fun AndroidAgslRainyWindowBackdrop(
    config: RainyWindowConfig,
    accentColors: List<Color>,
    playing: Boolean,
    wipeTrigger: Int,
    refogTrigger: Int,
    onPointerInteract: () -> Unit,
    modifier: Modifier,
) {
    val shader = remember {
        runCatching { RuntimeShader(AGSL_RAINY_WINDOW_SRC) }.getOrNull()
    }
    if (shader == null) {
        RainyWindowCanvasFallback(
            config = config,
            accentColors = accentColors,
            playing = playing,
            modifier = modifier,
        )
        return
    }
    val brush = remember(shader) { ShaderBrush(shader) }
    val active = playing || config.keepRainingWhenPaused
    val latestInteract = rememberUpdatedState(onPointerInteract)

    var timeSec by remember { mutableFloatStateOf(16.2f) }
    // Android 轻量单点擦窗：追踪当前擦拭中心与逐渐回雾衰减值
    var wipeCenter by remember { mutableStateOf(Offset(-1f, -1f)) }
    var wipeStrength by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(wipeTrigger) {
        if (wipeTrigger > 0) {
            wipeCenter = Offset(0.5f, 0.5f)
            wipeStrength = 1.6f
        }
    }
    LaunchedEffect(refogTrigger) {
        if (refogTrigger > 0) {
            wipeStrength = 0f
        }
    }

    LaunchedEffect(active, DesktopShell.isWindowHidden) {
        if (DesktopShell.isWindowHidden) return@LaunchedEffect
        var prev = 0L
        while (true) {
            val now = withFrameNanos { it }
            if (prev != 0L) {
                val dt = ((now - prev) / 1_000_000_000f).coerceIn(0f, 0.05f)
                if (active) {
                    timeSec = (timeSec + dt) % 3600f
                }
                if (wipeStrength > 0f) {
                    wipeStrength = (wipeStrength - dt * 0.08f).coerceAtLeast(0f)
                }
            }
            prev = now
        }
    }

    val pointerMod = Modifier.pointerInput(config.wipeEnabled) {
        if (!config.wipeEnabled) return@pointerInput
        awaitPointerEventScope {
            var last: Offset? = null
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.firstOrNull() ?: continue
                if (change.pressed) {
                    val w = size.width.toFloat().coerceAtLeast(1f)
                    val h = size.height.toFloat().coerceAtLeast(1f)
                    val norm = Offset(
                        (change.position.x / w).coerceIn(0f, 1f),
                        (change.position.y / h).coerceIn(0f, 1f),
                    )
                    if (last == null || hypot(norm.x - last!!.x, norm.y - last!!.y) > 0.004f) {
                        wipeCenter = norm
                        wipeStrength = 1.0f
                        last = norm
                        latestInteract.value()
                    }
                } else {
                    last = null
                }
            }
        }
    }

    val cover0 = accentColors.getOrElse(0) { Color(0xFF284D76) }
    val cover1 = accentColors.getOrElse(1) { Color(0xFF5D3A6E) }

    Box(
        modifier = modifier
            .then(pointerMod)
            .drawBehind {
                val w = size.width
                val h = size.height
                if (w <= 1f || h <= 1f) return@drawBehind
                shader.setFloatUniform("uResolution", w, h)
                shader.setFloatUniform("uTime", timeSec)
                shader.setFloatUniform("uRain", config.rainIntensity.factor)
                shader.setFloatUniform("uFog", config.fogLevel.targetAlpha)
                shader.setFloatUniform("uTone", config.tone.shaderIndex)
                shader.setFloatUniform("uCoverTint1", cover0.red, cover0.green, cover0.blue)
                shader.setFloatUniform("uCoverTint2", cover1.red, cover1.green, cover1.blue)
                shader.setFloatUniform("uWipe", wipeCenter.x, wipeCenter.y, wipeStrength)
                drawRect(brush = brush)
                if (config.showFrame) {
                    drawWindowFrameOverlay(w, h)
                }
            },
    )
}

/**
 * Android 13+ AGSL 单 Pass 实时雨夜窗景着色器。
 * 保持与桌面端同构的夜街散景、湿地反射、凝结雾气与 stick-slip 折射雨滴光学效果。
 */
private const val AGSL_RAINY_WINDOW_SRC = """
uniform float2 uResolution;
uniform float uTime;
uniform float uRain;
uniform float uFog;
uniform float uTone;
uniform float3 uCoverTint1;
uniform float3 uCoverTint2;
uniform float3 uWipe;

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

float N(float t) {
    return fract(sin(t * 12345.564) * 7658.76);
}

float Saw(float b, float t) {
    return smoothstep(0.0, b, t) * (1.0 - smoothstep(b, 1.0, t));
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

float bokeh(float2 uv, float2 c, float radius, float aspect, float blurBoost) {
    float2 d = (uv - c) * float2(aspect, 1.0);
    float r = length(d) / max(radius * blurBoost, 0.002);
    float core = 1.0 - smoothstep(0.0, 1.0, r);
    return core * core * 0.65 + exp(-r * r * 2.1) * 0.35;
}

float3 cityColor(float2 uv, float aspect, float t, float blurBoost) {
    float horizon = 0.69;
    float3 skyTop = float3(0.022, 0.036, 0.072);
    float3 skyGlow = float3(0.088, 0.128, 0.215);
    float3 lampCol = float3(1.00, 0.66, 0.30);
    float3 neonA = float3(0.20, 0.68, 0.85);
    float3 neonB = float3(0.86, 0.32, 0.46);

    if (uTone > 0.5 && uTone < 1.5) {
        skyTop = float3(0.048, 0.032, 0.038);
        skyGlow = float3(0.220, 0.125, 0.085);
        neonA = float3(0.95, 0.56, 0.24);
        neonB = float3(0.82, 0.34, 0.28);
    } else if (uTone >= 1.5) {
        skyTop = mix(float3(0.020, 0.028, 0.052), uCoverTint1 * 0.16, 0.65);
        skyGlow = mix(float3(0.095, 0.115, 0.180), uCoverTint2 * 0.36, 0.72);
        neonA = mix(float3(0.26, 0.68, 0.82), uCoverTint1, 0.65);
        neonB = mix(float3(0.86, 0.38, 0.50), uCoverTint2, 0.65);
    }

    float yRefl = uv.y > horizon ? clamp(horizon - (uv.y - horizon) * 0.45, 0.0, horizon) : uv.y;
    float2 q = float2(uv.x, yRefl);
    float skyGrad = smoothstep(0.0, horizon + 0.04, q.y);
    float skyCurve = skyGrad * sqrt(max(skyGrad, 0.0));
    float3 col = mix(skyTop, skyGlow, skyCurve);

    for (int i = 0; i < 6; i++) {
        float fi = float(i);
        float lx = 0.08 + fi * 0.168 + (hash11(fi * 2.3) - 0.5) * 0.04;
        float ly = horizon - 0.10 - hash11(fi * 6.1) * 0.12;
        col += lampCol * bokeh(q, float2(lx, ly), 0.085, aspect, blurBoost) * 0.50;
        float sx = 0.12 + fi * 0.15;
        float sy = horizon - 0.04 - hash11(fi * 4.7) * 0.07;
        float3 nc = (mod(fi, 2.0) < 0.5) ? neonA : neonB;
        col += nc * bokeh(q, float2(sx, sy), 0.068, aspect, blurBoost) * 0.34;
    }

    for (int i = 0; i < 3; i++) {
        float fi = float(i);
        float hx = fract(t * (0.045 + fi * 0.009) + fi * 0.33) * 1.4 - 0.2;
        float tx = 1.2 - fract(t * (0.036 + fi * 0.008) + fi * 0.37) * 1.4;
        col += float3(0.92, 0.96, 1.0) * bokeh(q, float2(hx, horizon + 0.008), 0.072, aspect, blurBoost) * 0.55;
        col += float3(1.0, 0.20, 0.24) * bokeh(q, float2(tx, horizon + 0.024), 0.066, aspect, blurBoost) * 0.62;
    }

    if (uv.y > horizon) {
        float dy = (uv.y - horizon) / max(1.0 - horizon, 0.01);
        col *= mix(0.88, 0.22, dy);
    }
    return col / (col + float3(0.85));
}

float4 dropLayer(float2 uv, float t) {
    float2 UV = uv;
    // AGSL y 向下为正：uv.y -= speed * t 严格向下下落
    uv.y -= t * 0.48;
    float2 a = float2(6.0, 1.0);
    float2 grid = a * 2.0;
    float2 id = floor(uv * grid);
    uv.y += N(id.x * 1.13);
    id = floor(uv * grid);
    float3 n = N13(id.x * 35.2 + id.y * 2376.1);
    float2 st = fract(uv * grid) - float2(0.5, 0.0);
    float x = (n.x - 0.5);
    float y = UV.y * 16.0;
    x += sin(y + sin(y * 1.5 + n.z * 6.28)) * (0.45 - abs(x)) * (n.z - 0.5);
    x *= 0.68;
    float ti = fract(t * 0.62 + n.z);
    y = 0.5 + (0.5 - Saw(0.84, ti)) * 0.62;
    float2 p = float2(x, y);
    float2 dp = (st - p) * a.yx;
    dp.y *= (dp.y < 0.0) ? 1.18 : 0.84;
    float d = length(dp);
    float mainDrop = 1.0 - smoothstep(0.0, 0.38, d);
    float above = y - st.y;
    float r = sqrt(max(1.0 - smoothstep(0.0, max(y, 0.05), above), 0.0));
    float rSafe = max(r, 0.03);
    float cd = abs(st.x - x);
    float trail = (1.0 - smoothstep(0.03 * rSafe, 0.18 * rSafe, cd)) * smoothstep(-0.02, 0.03, above) * r * r;
    float2 off = (st - p) * mainDrop * 0.95;
    return float4(off, mainDrop, trail);
}

half4 main(float2 fragCoord) {
    float2 res = max(uResolution, float2(1.0));
    float2 uv = fragCoord / res;
    float aspect = res.x / res.y;
    float2 dropUv = (fragCoord - 0.5 * res) / res.y;
    float t = uTime * (0.14 + clamp(uRain, 0.35, 1.5) * 0.07);

    float4 l1 = dropLayer(dropUv * 1.2, t);
    float4 l2 = dropLayer(dropUv * 1.85 + float2(2.7, 1.3), t * 1.15);
    float dropMask = clamp(l1.z + l2.z * 0.75, 0.0, 1.0);
    float trailMask = clamp(l1.w + l2.w * 0.75, 0.0, 1.0);
    float2 off = l1.xy * 0.075 + l2.xy * 0.048;

    float fogNoise = 0.82 + 0.26 * vnoise(uv * float2(aspect * 8.0, 8.0));
    float wipeCut = 0.0;
    if (uWipe.z > 0.01) {
        float wd = length((uv - uWipe.xy) * float2(aspect, 1.0));
        float rad = uWipe.z > 1.2 ? 2.5 : 0.22;
        wipeCut = (1.0 - smoothstep(0.0, rad, wd)) * min(uWipe.z, 1.0);
    }
    float fog = clamp(uFog * fogNoise * (1.0 - wipeCut) * (1.0 - smoothstep(0.06, 0.7, trailMask + dropMask)), 0.0, 0.92);

    float3 sharpCol = cityColor(clamp(uv - off * 1.35, 0.002, 0.998), aspect, uTime, 1.0);
    float3 blurCol = cityColor(uv, aspect, uTime, 2.25);
    float3 col = mix(sharpCol, blurCol, fog);
    col = mix(col, col * 0.85 + float3(0.55, 0.63, 0.74) * 0.14, fog * 0.62);

    if (dropMask > 0.05) {
        float rim = smoothstep(0.20, 0.56, dropMask) * (1.0 - smoothstep(0.56, 0.92, dropMask));
        float spec = clamp(dot(normalize(off + float2(0.0001)), float2(-0.5, -0.86)), 0.0, 1.0);
        float spec3 = spec * spec * spec;
        col = mix(col, sharpCol + float3(0.76, 0.88, 1.0) * spec3 * rim * 0.55, smoothstep(0.05, 0.45, dropMask));
    }

    float vig = 1.0 - smoothstep(0.42, 0.96, length((uv - 0.5) * float2(1.06, 1.0)));
    col *= mix(0.46, 1.0, vig);
    return half4(half3(clamp(col, 0.0, 1.0)), 1.0);
}
"""
