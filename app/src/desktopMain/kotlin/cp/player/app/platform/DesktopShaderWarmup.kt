package cp.player.app.platform

import cp.player.app.ui.component.DesktopFluidShaderHolder
import cp.player.app.ui.lyrics.special.DesktopRainyWindowShaderHolder
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.BlendMode
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.Color4f
import org.jetbrains.skia.DirectContext
import org.jetbrains.skia.FilterTileMode
import org.jetbrains.skia.Font
import org.jetbrains.skia.GLAssembledInterface
import org.jetbrains.skia.Gradient
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageFilter
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.Paint
import org.jetbrains.skia.RRect
import org.jetbrains.skia.Rect
import org.jetbrains.skia.RuntimeShaderBuilder
import org.jetbrains.skia.Shader
import org.jetbrains.skia.SamplingMode
import org.jetbrains.skia.Surface
import org.jetbrains.skia.TextLine
import org.jetbrains.skia.VertexMode
import org.jetbrains.skia.makeGLWithInterface
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 桌面端 Windows ANGLE (OpenGL ES over D3D11) 着色器预热器：
 *
 * 1. **Velopack 安装 / 更新期无窗口预热**（`--warmup-shaders` 子进程）：
 *    利用 Nucleus `NativeTaoGlBridge.nativeEnsureHeadlessContext()` 在不创建任何窗口的前提下
 *    建立离屏 ANGLE GLES 上下文，触发 `D3DCompiler_47.dll` 将 Skia / SkSL / Blend / Blur /
 *    字形等高频管线提前编译进 Windows 驱动 `D3DSCache` / `DXCache`。子进程在 8 秒内受控退出，
 *    既彻底隔离 900MB 级的驱动编译原生峰值与潜在崩溃风险，又不拖慢 Velopack 钩子。
 * 2. **运行时首帧后分片兜底预热**：
 *    对便携版或驱动缓存失效后的首开，在主窗口稳定出帧数帧后每帧仅预热 1 个管线（共 6 步）
 *    并立即回收 scratch GPU 资源，避免进入歌词页瞬间再遭遇 SkSL/BlendMode.Plus 冷编译卡顿。
 */
internal object DesktopShaderWarmup {

    internal const val WARMUP_SHADERS_ARG = "--warmup-shaders"

    private const val TOTAL_STEPS = 6
    private const val WARMUP_SETTLE_FRAMES = 6
    private const val DEFAULT_SPAWN_TIMEOUT_SECONDS = 8L

    private val runtimeWarmupFinished = AtomicBoolean(false)
    private var settleFrames = 0
    private var nextStep = 0
    private var runtimeSurface: Surface? = null
    private var runtimeSurfaceCtx: DirectContext? = null

    fun spawnBoundedWarmupIfSafe(
        timeoutSeconds: Long = DEFAULT_SPAWN_TIMEOUT_SECONDS,
        exePathOverride: String? = null,
    ) {
        if (!System.getProperty("os.name").orEmpty().contains("win", ignoreCase = true)) return
        val exePath = exePathOverride
            ?: WindowsNvapiVrr.currentExePath()
            ?: ProcessHandle.current().info().command().orElse(null)
            ?: return
        val exeFile = File(exePath)
        if (!exeFile.isFile) return

        runCatching {
            val process = ProcessBuilder(exeFile.absolutePath, WARMUP_SHADERS_ARG)
                .directory(exeFile.parentFile)
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectError(ProcessBuilder.Redirect.DISCARD)
                .start()
            val finished = process.waitFor(timeoutSeconds, TimeUnit.SECONDS)
            if (!finished) {
                process.destroyForcibly()
                println("[ShaderWarmup] 安装期无窗口预热超过 ${timeoutSeconds}s，已安全终止子进程")
            } else {
                println("[ShaderWarmup] 安装期无窗口预热完成，exit=${process.exitValue()}")
            }
        }.onFailure { err ->
            println("[ShaderWarmup] 安装期无窗口预热跳过：${err.message}")
        }
    }

    fun warmupHeadlessProcess() {
        if (!System.getProperty("os.name").orEmpty().contains("win", ignoreCase = true)) return
        runCatching {
            val procAddrFn = NucleusHeadlessGlAccess.ensureHeadlessContextAndGetProcFn()
            if (procAddrFn == 0L) return@runCatching

            var glIface: GLAssembledInterface? = null
            var ctx: DirectContext? = null
            var surface: Surface? = null
            try {
                glIface = GLAssembledInterface.createFromNativePointers(0L, procAddrFn)
                ctx = DirectContext.makeGLWithInterface(glIface)
                surface = Surface.makeRenderTarget(ctx, false, ImageInfo.makeN32Premul(32, 32))
                    ?: return@runCatching
                val canvas = surface.canvas
                for (step in 0 until TOTAL_STEPS) {
                    drawWarmupStep(canvas, 32f, 32f, step)
                }
                surface.flushAndSubmit(true)
                DesktopSkiaLifecycle.purgeContextAfterWarmup(ctx)
            } finally {
                runCatching { surface?.close() }
                runCatching { ctx?.close() }
                runCatching { glIface?.close() }
            }
        }
        runCatching { WindowsNvapiVrr.applyNowSync() }
    }

    fun stepInFrame(ctx: DirectContext) {
        if (runtimeWarmupFinished.get()) return
        if (settleFrames < WARMUP_SETTLE_FRAMES) {
            settleFrames++
            return
        }

        if (runtimeSurface == null || runtimeSurfaceCtx !== ctx) {
            runCatching { runtimeSurface?.close() }
            runtimeSurface = runCatching {
                Surface.makeRenderTarget(ctx, false, ImageInfo.makeN32Premul(16, 16))
            }.getOrNull()
            runtimeSurfaceCtx = ctx
            if (runtimeSurface == null) {
                runtimeWarmupFinished.set(true)
                return
            }
        }

        val surface = runtimeSurface ?: return
        runCatching {
            drawWarmupStep(surface.canvas, 16f, 16f, nextStep)
            surface.flushAndSubmit(false)
        }
        nextStep++
        if (nextStep >= TOTAL_STEPS) {
            runtimeWarmupFinished.set(true)
            runCatching { runtimeSurface?.close() }
            runtimeSurface = null
            runtimeSurfaceCtx = null
            DesktopSkiaLifecycle.purgeContextAfterWarmup(ctx, scratchOnly = true)
        }
    }

    private fun drawWarmupStep(canvas: Canvas, width: Float, height: Float, step: Int) {
        when (step) {
            0 -> warmFluidSksl(canvas, width, height)
            1 -> warmGradientsAndRoundedRects(canvas, width, height)
            2 -> warmBlurFilter(canvas, width, height)
            3 -> warmVerticesAndBlendModes(canvas, width, height)
            4 -> warmTextAndImageSampling(canvas, width, height)
            5 -> warmRainyWindowSksl(canvas, width, height)
        }
    }

    private fun warmFluidSksl(canvas: Canvas, width: Float, height: Float) {
        val effect = DesktopFluidShaderHolder.effect ?: return
        val builder = RuntimeShaderBuilder(effect)
        builder.uniform("uResolution", width, height)
        builder.uniform("uTime", 1.25f)
        builder.uniform("uBaseColor", 0.06f, 0.08f, 0.14f, 1f)
        builder.uniform("uBlob1Center", 0.25f, 0.30f)
        builder.uniform("uBlob1Color", 0.35f, 0.45f, 0.85f, 0.80f)
        builder.uniform("uBlob1Reach", 0.60f)
        builder.uniform("uBlob2Center", 0.72f, 0.40f)
        builder.uniform("uBlob2Color", 0.65f, 0.25f, 0.65f, 0.75f)
        builder.uniform("uBlob2Reach", 0.55f)
        builder.uniform("uBlob3Center", 0.50f, 0.78f)
        builder.uniform("uBlob3Color", 0.20f, 0.60f, 0.70f, 0.70f)
        builder.uniform("uBlob3Reach", 0.50f)

        val paint = Paint().apply { isDither = true }
        try {
            builder.makeShader().use { shader ->
                paint.shader = shader
                canvas.drawRect(Rect.makeWH(width, height), paint)
                paint.shader = null
            }
        } finally {
            paint.close()
        }
    }

    private fun warmGradientsAndRoundedRects(canvas: Canvas, width: Float, height: Float) {
        val colors = Gradient(
            Gradient.Colors(
                arrayOf(
                    Color4f(0.24f, 0.36f, 0.68f, 1f),
                    Color4f(0.08f, 0.10f, 0.16f, 0f),
                ),
                floatArrayOf(0f, 1f),
                FilterTileMode.CLAMP,
                null,
            ),
        )
        val linear = Shader.makeLinearGradient(0f, 0f, width, height, colors)
        val radial = Shader.makeRadialGradient(width * 0.5f, height * 0.5f, width * 0.5f, colors)
        val paint = Paint().apply { isAntiAlias = true; isDither = true }
        try {
            paint.shader = linear
            canvas.drawRRect(RRect.makeXYWH(1f, 1f, width - 2f, height - 2f, 4f), paint)
            paint.shader = radial
            canvas.drawRRect(RRect.makeXYWH(2f, 2f, width - 4f, height - 4f, 6f), paint)
            paint.shader = null
        } finally {
            linear.close()
            radial.close()
            paint.close()
        }
    }

    private fun warmBlurFilter(canvas: Canvas, width: Float, height: Float) {
        val blur = ImageFilter.makeBlur(6f, 6f, FilterTileMode.CLAMP)
        val paint = Paint().apply {
            isAntiAlias = true
            color = 0x883355AA.toInt()
            imageFilter = blur
        }
        try {
            canvas.drawRRect(RRect.makeXYWH(2f, 2f, width - 4f, height - 4f, 4f), paint)
            paint.imageFilter = null
        } finally {
            blur.close()
            paint.close()
        }
    }

    private fun warmVerticesAndBlendModes(canvas: Canvas, width: Float, height: Float) {
        val positions = floatArrayOf(
            0f, 0f,
            width, 0f,
            0f, height,
            width, height,
        )
        val colors = intArrayOf(
            0xFF284880.toInt(),
            0xFF553388.toInt(),
            0xFF183048.toInt(),
            0xFF226677.toInt(),
        )
        val indices = shortArrayOf(0, 1, 2, 1, 3, 2)
        val paint = Paint().apply {
            isAntiAlias = true
            isDither = true
        }
        try {
            canvas.drawVertices(
                VertexMode.TRIANGLES,
                positions,
                colors,
                null,
                indices,
                BlendMode.MODULATE,
                paint,
            )
            paint.blendMode = BlendMode.PLUS
            paint.color = 0x66FFFFFF
            canvas.drawRect(Rect.makeWH(width * 0.7f, height * 0.5f), paint)
            paint.blendMode = BlendMode.SRC_IN
            paint.color = 0xAAFFFFFF.toInt()
            canvas.drawRect(Rect.makeWH(width * 0.5f, height * 0.5f), paint)
        } finally {
            paint.close()
        }
    }

    private fun warmTextAndImageSampling(canvas: Canvas, width: Float, height: Float) {
        val font = Font(null, 12f)
        val line = TextLine.make("CPPlayer ♪歌词Aa", font)
        val paint = Paint().apply {
            isAntiAlias = true
            color = 0xFFFFFFFF.toInt()
        }
        val bitmap = Bitmap()
        var image: Image? = null
        try {
            canvas.drawTextLine(line, 1f, height * 0.7f, paint)
            if (bitmap.allocPixels(ImageInfo.makeN32Premul(4, 4))) {
                bitmap.erase(0xFF4466AA.toInt())
                image = Image.makeFromBitmap(bitmap)
                canvas.drawImageRect(
                    image,
                    Rect.makeWH(4f, 4f),
                    Rect.makeWH(width, height),
                    SamplingMode.LINEAR,
                    paint,
                    false,
                )
            }
        } finally {
            runCatching { image?.close() }
            runCatching { bitmap.close() }
            runCatching { line.close() }
            runCatching { font.close() }
            paint.close()
        }
    }

    private fun warmRainyWindowSksl(canvas: Canvas, width: Float, height: Float) {
        val effect = DesktopRainyWindowShaderHolder.windowEffect ?: return
        val builder = RuntimeShaderBuilder(effect)
        val paint = Paint().apply { isDither = true }
        val bitmap = Bitmap()
        var dummyImage: Image? = null
        var dummyShader: Shader? = null
        try {
            if (bitmap.allocPixels(ImageInfo.makeN32Premul(4, 4))) {
                bitmap.erase(0x00000000)
                dummyImage = Image.makeFromBitmap(bitmap)
                dummyShader = dummyImage.makeShader(
                    FilterTileMode.CLAMP,
                    FilterTileMode.CLAMP,
                    SamplingMode.LINEAR,
                    null,
                )
                builder.uniform("uResolution", width, height)
                builder.uniform("uTime", 21.6f)
                builder.uniform("uRain", 0.92f)
                builder.uniform("uFog", 0.68f)
                builder.uniform("uTone", 0f)
                builder.uniform("uCoverTint1", 0.25f, 0.45f, 0.72f)
                builder.uniform("uCoverTint2", 0.45f, 0.28f, 0.56f)
                builder.uniform("uWipeMaskSize", 4f, 4f)
                builder.child("uWipeMask", dummyShader)
                builder.makeShader().use { g ->
                    paint.shader = g
                    canvas.drawRect(Rect.makeWH(width, height), paint)
                    paint.shader = null
                }
            }
        } finally {
            runCatching { dummyShader?.close() }
            runCatching { dummyImage?.close() }
            runCatching { bitmap.close() }
            paint.close()
        }
    }
}
