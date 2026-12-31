package cp.player.app.platform.floatinglyrics

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.TextUtils
import android.util.TypedValue
import android.view.Choreographer
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import cp.player.app.i18n.FloatingLyricsStrings
import cp.player.app.lyrics.floating.FloatingLyricsAlignment
import cp.player.app.lyrics.floating.FloatingLyricsConfig
import cp.player.app.lyrics.floating.FloatingLyricsRenderHelper
import cp.player.app.lyrics.floating.FloatingLyricsSecondaryMode
import cp.player.app.ui.util.LyricOffsetManager
import cp.player.core.lyricpush.LyricPushFrame
import cp.player.core.lyrics.RubyText
import cp.player.core.playback.SyncedLyricLine
import kotlin.math.abs

/**
 * 原生 Android 悬浮歌词视图（零 ComposeView 开销，避免 WindowManager 生命周期泄漏）。
 *
 * 特性：
 * - [KaraokeLyricView] 使用 `LinearGradient` 着色器 + `Choreographer` 实现 60fps 逐字平滑扫光；
 * - 暂停或无逐字时间戳时立即停止帧回调，零后台耗电；
 * - 未锁定时单击呼出播控条（4 秒自动收起），拖动平滑移动窗口位置；
 * - 锁定时自动隐藏播控条并配合服务切换 `FLAG_NOT_TOUCHABLE` 实现触摸穿透。
 */
internal class AndroidFloatingLyricsView(
    context: Context,
    private val strings: FloatingLyricsStrings,
    private val onDragMove: (dx: Int, dy: Int) -> Unit,
    private val onDragEnd: () -> Unit,
    private val onPrevious: () -> Unit,
    private val onPlayPause: () -> Unit,
    private val onNext: () -> Unit,
    private val onLock: () -> Unit,
    private val onClose: () -> Unit,
) : FrameLayout(context) {

    private val density = context.resources.displayMetrics.density
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val mainHandler = Handler(Looper.getMainLooper())
    private val hideToolbarRunnable = Runnable { setToolbarVisible(false) }

    private val cardBackground = GradientDrawable().apply {
        cornerRadius = dp(18f).toFloat()
        setColor(Color.argb(143, 16, 18, 22))
    }

    private val container = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        background = cardBackground
        setPadding(dp(16f), dp(8f), dp(16f), dp(10f))
    }

    private val toolbar = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
        visibility = View.GONE
        background = GradientDrawable().apply {
            cornerRadius = dp(999f).toFloat()
            setColor(Color.argb(56, 255, 255, 255))
        }
        setPadding(dp(6f), dp(2f), dp(6f), dp(2f))
    }

    private val playPauseButton: ImageButton

    private val primaryLineView = KaraokeLyricView(context)

    private val secondaryLineView = TextView(context).apply {
        setSingleLine(true)
        ellipsize = TextUtils.TruncateAt.MARQUEE
        marqueeRepeatLimit = -1
        isSelected = true
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        includeFontPadding = false
    }

    private var currentConfig = FloatingLyricsConfig()
    private var currentFrame: LyricPushFrame? = null
    private var toolbarVisible = false

    // 拖拽状态
    private var downRawX = 0f
    private var downRawY = 0f
    private var lastRawX = 0f
    private var lastRawY = 0f
    private var dragging = false

    // 逐帧外推时钟（仅在播且有逐字时间戳时启动 Choreographer）
    private var anchorPosMs = 0L
    private var anchorRealtimeMs = SystemClock.elapsedRealtime()
    private var isPlaying = false
    private var hasWordTimings = false
    private var frameCallbackPosted = false
    private val choreographer = Choreographer.getInstance()
    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            frameCallbackPosted = false
            if (!isPlaying || !hasWordTimings || !currentConfig.karaokeEnabled) return
            updateLyricProgressOnly()
            postNextFrame()
        }
    }

    init {
        val prevBtn = createToolbarButton(android.R.drawable.ic_media_previous, strings.actionPrevious) {
            onPrevious()
            scheduleToolbarAutoHide()
        }
        playPauseButton = createToolbarButton(android.R.drawable.ic_media_pause, strings.actionPlayPause) {
            onPlayPause()
            scheduleToolbarAutoHide()
        }
        val nextBtn = createToolbarButton(android.R.drawable.ic_media_next, strings.actionNext) {
            onNext()
            scheduleToolbarAutoHide()
        }
        val lockBtn = createToolbarButton(android.R.drawable.ic_lock_lock, strings.actionLock) {
            setToolbarVisible(false)
            onLock()
        }
        val closeBtn = createToolbarButton(android.R.drawable.ic_menu_close_clear_cancel, strings.actionClose) {
            onClose()
        }

        toolbar.addView(prevBtn)
        toolbar.addView(playPauseButton)
        toolbar.addView(nextBtn)
        toolbar.addView(lockBtn)
        toolbar.addView(closeBtn)

        val toolbarParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            dp(32f),
        ).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            bottomMargin = dp(4f)
        }
        container.addView(toolbar, toolbarParams)

        container.addView(
            primaryLineView,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ),
        )
        container.addView(
            secondaryLineView,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(2f)
            },
        )

        addView(
            container,
            LayoutParams(
                LayoutParams.MATCH_PARENT,
                LayoutParams.WRAP_CONTENT,
            ),
        )
        applyStyle(currentConfig)
    }

    override fun onDetachedFromWindow() {
        stopChoreographer()
        mainHandler.removeCallbacks(hideToolbarRunnable)
        super.onDetachedFromWindow()
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (currentConfig.locked) return false
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downRawX = ev.rawX
                downRawY = ev.rawY
                lastRawX = ev.rawX
                lastRawY = ev.rawY
                dragging = false
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = abs(ev.rawX - downRawX)
                val dy = abs(ev.rawY - downRawY)
                if (dx > touchSlop || dy > touchSlop) {
                    dragging = true
                    return true
                }
            }
        }
        return false
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (currentConfig.locked) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downRawX = event.rawX
                downRawY = event.rawY
                lastRawX = event.rawX
                lastRawY = event.rawY
                dragging = false
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val totalDx = abs(event.rawX - downRawX)
                val totalDy = abs(event.rawY - downRawY)
                if (!dragging && (totalDx > touchSlop || totalDy > touchSlop)) {
                    dragging = true
                }
                if (dragging) {
                    val stepDx = (event.rawX - lastRawX).toInt()
                    val stepDy = (event.rawY - lastRawY).toInt()
                    lastRawX = event.rawX
                    lastRawY = event.rawY
                    if (stepDx != 0 || stepDy != 0) {
                        onDragMove(stepDx, stepDy)
                    }
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (dragging) {
                    dragging = false
                    onDragEnd()
                } else {
                    performClick()
                    setToolbarVisible(!toolbarVisible)
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                if (dragging) {
                    dragging = false
                    onDragEnd()
                }
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    fun applyStyle(config: FloatingLyricsConfig) {
        currentConfig = config
        if (config.locked) {
            setToolbarVisible(false)
        }
        updateBackgroundAlpha()

        val highlightColor = resolveHighlightColor(config)
        val dimColor = Color.argb(
            (255 * 0.54f * config.textOpacity).toInt().coerceIn(0, 255),
            255,
            255,
            255,
        )
        val secondaryColor = Color.argb(
            (255 * 0.80f * config.textOpacity).toInt().coerceIn(0, 255),
            255,
            255,
            255,
        )
        val gravity = when (config.alignment) {
            FloatingLyricsAlignment.START -> Gravity.START or Gravity.CENTER_VERTICAL
            FloatingLyricsAlignment.CENTER -> Gravity.CENTER
            FloatingLyricsAlignment.END -> Gravity.END or Gravity.CENTER_VERTICAL
        }
        val textAlign = when (config.alignment) {
            FloatingLyricsAlignment.START -> View.TEXT_ALIGNMENT_VIEW_START
            FloatingLyricsAlignment.CENTER -> View.TEXT_ALIGNMENT_CENTER
            FloatingLyricsAlignment.END -> View.TEXT_ALIGNMENT_VIEW_END
        }

        primaryLineView.applyStyle(
            textSizePx = sp(config.fontSizeSp),
            highlightColor = highlightColor,
            dimColor = dimColor,
            shadowEnabled = config.showShadow,
            alignment = config.alignment,
        )
        secondaryLineView.setTextSize(TypedValue.COMPLEX_UNIT_PX, sp((config.fontSizeSp * 0.62f).coerceAtLeast(11f)))
        secondaryLineView.setTextColor(secondaryColor)
        secondaryLineView.gravity = gravity
        secondaryLineView.textAlignment = textAlign
        if (config.showShadow) {
            secondaryLineView.setShadowLayer(dp(4f).toFloat(), 0f, dp(1.5f).toFloat(), Color.argb(215, 0, 0, 0))
        } else {
            secondaryLineView.setShadowLayer(0f, 0f, 0f, Color.TRANSPARENT)
        }

        currentFrame?.let { updateFrame(it) }
        syncChoreographer()
    }

    fun updateFrame(frame: LyricPushFrame) {
        currentFrame = frame
        val offset = frame.track?.id?.takeIf { it.isNotBlank() }?.let(LyricOffsetManager::getOffset) ?: 0L
        anchorPosMs = frame.positionMs + offset
        anchorRealtimeMs = SystemClock.elapsedRealtime()
        isPlaying = frame.isPlaying

        playPauseButton.setImageResource(
            if (isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
        )

        val effectivePos = anchorPosMs
        val activeIndex = FloatingLyricsRenderHelper.activeIndexAt(frame.lines, effectivePos)
        val activeLine = frame.lines.getOrNull(activeIndex)
        hasWordTimings = activeLine?.words?.isNotEmpty() == true

        val fallback = frame.track?.let { t ->
            listOf(t.title, t.artist).filter { it.isNotBlank() }.joinToString(" — ")
        }?.takeIf { it.isNotBlank() } ?: strings.noLyricsPlaceholder

        val primaryText = activeLine?.let { RubyText.strip(it.text).trim() }
            ?.takeIf { it.isNotEmpty() }
            ?: fallback

        val progress = if (activeLine != null && currentConfig.karaokeEnabled && hasWordTimings) {
            FloatingLyricsRenderHelper.computeLineProgress(primaryText, activeLine.words, effectivePos)
        } else {
            -1f
        }
        primaryLineView.setLyric(primaryText, progress)

        val secondary = if (currentConfig.secondaryMode != FloatingLyricsSecondaryMode.NONE) {
            FloatingLyricsRenderHelper.resolveSecondaryText(
                lines = frame.lines,
                activeIndex = activeIndex,
                activeLine = activeLine,
                mode = currentConfig.secondaryMode,
            )
        } else {
            ""
        }
        if (secondary.isNotEmpty()) {
            secondaryLineView.text = secondary
            secondaryLineView.visibility = View.VISIBLE
        } else {
            secondaryLineView.visibility = View.GONE
        }

        syncChoreographer()
    }

    private fun updateLyricProgressOnly() {
        val frame = currentFrame ?: return
        val elapsed = (SystemClock.elapsedRealtime() - anchorRealtimeMs).coerceAtLeast(0L)
        val pos = anchorPosMs + elapsed
        val activeIndex = FloatingLyricsRenderHelper.activeIndexAt(frame.lines, pos)
        val activeLine: SyncedLyricLine = frame.lines.getOrNull(activeIndex) ?: return
        val primaryText = RubyText.strip(activeLine.text).trim()
        if (primaryText.isEmpty() || activeLine.words.isEmpty()) return
        val progress = FloatingLyricsRenderHelper.computeLineProgress(primaryText, activeLine.words, pos)
        primaryLineView.setProgress(progress)
    }

    private fun syncChoreographer() {
        if (isPlaying && hasWordTimings && currentConfig.karaokeEnabled && isAttachedToWindow) {
            postNextFrame()
        } else {
            stopChoreographer()
        }
    }

    private fun postNextFrame() {
        if (!frameCallbackPosted) {
            frameCallbackPosted = true
            choreographer.postFrameCallback(frameCallback)
        }
    }

    private fun stopChoreographer() {
        if (frameCallbackPosted) {
            choreographer.removeFrameCallback(frameCallback)
            frameCallbackPosted = false
        }
    }

    private fun setToolbarVisible(visible: Boolean) {
        if (toolbarVisible == visible) return
        toolbarVisible = visible
        toolbar.visibility = if (visible) View.VISIBLE else View.GONE
        updateBackgroundAlpha()
        mainHandler.removeCallbacks(hideToolbarRunnable)
        if (visible) {
            scheduleToolbarAutoHide()
        }
    }

    private fun scheduleToolbarAutoHide() {
        mainHandler.removeCallbacks(hideToolbarRunnable)
        mainHandler.postDelayed(hideToolbarRunnable, TOOLBAR_AUTO_HIDE_MS)
    }

    private fun updateBackgroundAlpha() {
        val effectiveBg = if (toolbarVisible && !currentConfig.locked) {
            currentConfig.backgroundOpacity.coerceAtLeast(0.55f)
        } else {
            currentConfig.backgroundOpacity
        }
        val alphaInt = (effectiveBg.coerceIn(0f, 1f) * 255f).toInt()
        cardBackground.setColor(Color.argb(alphaInt, 16, 18, 22))
        if (toolbarVisible && !currentConfig.locked) {
            cardBackground.setStroke(dp(1f), Color.argb(72, 255, 255, 255))
        } else if (effectiveBg > 0.05f && !currentConfig.locked) {
            cardBackground.setStroke(dp(1f), Color.argb(38, 255, 255, 255))
        } else {
            cardBackground.setStroke(0, Color.TRANSPARENT)
        }
    }

    private fun resolveHighlightColor(config: FloatingLyricsConfig): Int {
        val base = config.colorPreset.argb?.toInt() ?: DEFAULT_THEME_HIGHLIGHT
        val alpha = (255 * config.textOpacity).toInt().coerceIn(0, 255)
        return Color.argb(alpha, Color.red(base), Color.green(base), Color.blue(base))
    }

    private fun createToolbarButton(
        iconRes: Int,
        contentDescription: String,
        onClick: () -> Unit,
    ): ImageButton = ImageButton(context).apply {
        setImageResource(iconRes)
        setColorFilter(Color.argb(235, 255, 255, 255))
        background = null
        this.contentDescription = contentDescription
        scaleType = android.widget.ImageView.ScaleType.CENTER_INSIDE
        val pad = dp(5f)
        setPadding(pad, pad, pad, pad)
        layoutParams = LinearLayout.LayoutParams(dp(30f), dp(30f)).apply {
            marginStart = dp(2f)
            marginEnd = dp(2f)
        }
        setOnClickListener { onClick() }
    }

    private fun dp(value: Float): Int = (value * density).toInt()
    private fun sp(value: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, value, context.resources.displayMetrics)

    private companion object {
        const val TOOLBAR_AUTO_HIDE_MS = 4000L
        const val DEFAULT_THEME_HIGHLIGHT = 0xFF93C5FD.toInt()
    }
}

/**
 * 轻量 Canvas 逐字扫光歌词绘制控件。
 *
 * 使用硬边界柔和过渡的 `LinearGradient`（3% 羽化带）实现平滑左→右卡拉 OK 扫光，
 * 长句超出宽度时自动跟随演唱进度横向滚动，确保正在唱的字始终居中可见。
 */
private class KaraokeLyricView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }

    private var text: String = ""
    private var progress: Float = -1f
    private var highlightColor: Int = Color.WHITE
    private var dimColor: Int = Color.argb(140, 255, 255, 255)
    private var shadowEnabled: Boolean = true
    private var alignment: FloatingLyricsAlignment = FloatingLyricsAlignment.CENTER

    fun applyStyle(
        textSizePx: Float,
        highlightColor: Int,
        dimColor: Int,
        shadowEnabled: Boolean,
        alignment: FloatingLyricsAlignment,
    ) {
        paint.textSize = textSizePx
        this.highlightColor = highlightColor
        this.dimColor = dimColor
        this.shadowEnabled = shadowEnabled
        this.alignment = alignment
        if (shadowEnabled) {
            paint.setShadowLayer(textSizePx * 0.2f, 0f, textSizePx * 0.06f, Color.argb(220, 0, 0, 0))
        } else {
            paint.clearShadowLayer()
        }
        requestLayout()
        invalidate()
    }

    fun setLyric(text: String, progress: Float) {
        val textChanged = this.text != text
        val progressChanged = abs(this.progress - progress) > 0.002f
        if (!textChanged && !progressChanged) return
        this.text = text
        this.progress = progress
        if (textChanged) requestLayout()
        invalidate()
    }

    fun setProgress(progress: Float) {
        if (abs(this.progress - progress) <= 0.002f) return
        this.progress = progress
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val fm = paint.fontMetrics
        val desiredHeight = (fm.descent - fm.ascent + paint.textSize * 0.28f).toInt().coerceAtLeast(1)
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val height = resolveSize(desiredHeight, heightMeasureSpec)
        setMeasuredDimension(width, height)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (text.isEmpty()) return

        val availWidth = width.toFloat()
        if (availWidth <= 0f) return
        val textWidth = paint.measureText(text)
        val fm = paint.fontMetrics
        val baseline = (height - (fm.descent + fm.ascent)) / 2f

        val drawX = if (textWidth <= availWidth) {
            when (alignment) {
                FloatingLyricsAlignment.START -> 0f
                FloatingLyricsAlignment.CENTER -> (availWidth - textWidth) / 2f
                FloatingLyricsAlignment.END -> availWidth - textWidth
            }
        } else {
            // 超长歌词跟随当前演唱进度横向平滑滚动
            val scrollFraction = if (progress in 0f..1f) progress else 0f
            val overflow = textWidth - availWidth
            -(overflow * scrollFraction)
        }

        if (progress in 0f..1f && textWidth > 0f) {
            val sweepPos = (drawX + textWidth * progress).coerceIn(drawX, drawX + textWidth)
            val feather = (paint.textSize * 0.45f).coerceAtLeast(4f)
            val p0 = ((sweepPos - feather - drawX) / textWidth).coerceIn(0f, 1f)
            val p1 = ((sweepPos + feather - drawX) / textWidth).coerceIn(p0 + 0.001f, 1f).coerceAtMost(1f)
            paint.shader = LinearGradient(
                drawX,
                0f,
                drawX + textWidth,
                0f,
                intArrayOf(highlightColor, highlightColor, dimColor, dimColor),
                floatArrayOf(0f, p0, p1, 1f),
                Shader.TileMode.CLAMP,
            )
            paint.color = highlightColor
        } else {
            paint.shader = null
            paint.color = highlightColor
        }
        canvas.drawText(text, drawX, baseline, paint)
    }
}
