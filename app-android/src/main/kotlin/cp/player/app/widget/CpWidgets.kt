package cp.player.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews
import androidx.core.content.ContextCompat
import cp.player.app.AppModel
import cp.player.app.MainActivity
import cp.player.app.R
import cp.player.app.ui.theme.ThemeMode
import cp.player.core.playback.RepeatMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

/**
 * Android 端 M3 Expressive 原生 RemoteViews 桌面小组件集合（4×1 悬浮条 / 4×2 播控卡 / 2×2 封面方格）。
 *
 * 架构说明（方案 A）：
 * - 彻底移除 Glance 每帧 Compose 重组与 CPU 位图推图；
 * - 播放态波浪进度条使用 indeterminate ProgressBar + AnimatedVectorDrawable 作为顶层绘制源
 *   （ProgressBar 仅在 indeterminate 模式下会自动启动 Animatable，在 Launcher 本地 60/120Hz 循环渲染，0 帧波浪位图 IPC）；
 * - 右侧未播放区通过反向裁剪（RTL ClipDrawable）的卡片底色遮罩层与轨道层覆盖，仅更新进度整数即可精确裁切流动波浪；
 * - 仅在结构性变化（切歌、封面、歌词、播放/暂停、收藏、循环、随机、队列、主题色）时执行完整 updateAppWidget；
 * - 播放中仅每 500ms 发送一次极轻量的 partiallyUpdateAppWidget（不触碰波浪 AVD 本身，避免打断动画）。
 */
object AndroidWidgetBridge : PlatformWidgetHost.Sink {

    private const val PROGRESS_TICK_MS = 500L
    private const val PROGRESS_MAX = 1000
    private const val WAVE_TRACK_GAP_WIDE = 16
    private const val WAVE_TRACK_GAP_SQUARE = 32
    private const val WAVE_MASK_BITMAP_WIDTH = 256
    private const val PERSIST_INTERVAL_MS = 10_000L
    private const val WIDGET_IDS_REFRESH_MS = 5_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val wakeChannel = Channel<Unit>(Channel.CONFLATED)
    private val driverStarted = AtomicBoolean(false)
    private val receiverRegistered = AtomicBoolean(false)
    private val forceFullFlush = AtomicBoolean(false)
    private val widgetsCacheDirty = AtomicBoolean(true)

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var isInteractive: Boolean = true

    @Volatile
    private var hasLiveSnapshot: Boolean = false

    @Volatile
    private var latestBaseState: WidgetPersistedState = WidgetPersistedState()

    @Volatile
    private var latestBaseSignature: List<Any?>? = null

    @Volatile
    private var anchorPosMs: Long = 0L

    @Volatile
    private var anchorMarkMs: Long = 0L

    fun install(context: Context) {
        val appCtx = context.applicationContext
        appContext = appCtx
        isInteractive = queryScreenInteractive(appCtx)
        registerScreenReceiver(appCtx)
        ensureDriverLoop()
        PlatformWidgetHost.registerSink(this)
        WidgetPlatformControl.registerAndroidPinHandler { preset ->
            val ctx = appContext ?: return@registerAndroidPinHandler false
            requestPin(ctx, preset)
        }
    }

    internal fun onWidgetsChanged(context: Context) {
        if (appContext == null) {
            appContext = context.applicationContext
        }
        widgetsCacheDirty.set(true)
        forceFullFlush.set(true)
        ensureDriverLoop()
        wakeChannel.trySend(Unit)
    }

    override fun onSnapshot(snapshot: WidgetPlaybackSnapshot) {
        val state = WidgetPersistedState.fromSnapshot(snapshot)
        val sig = structuralSignatureOf(state)
        val nowMs = SystemClock.elapsedRealtime()
        val prevSig = latestBaseSignature
        val prevPos = anchorPosMs
        val structuralChanged = !hasLiveSnapshot || sig != prevSig
        val pausedSeek = !state.isPlaying && abs(state.positionMs - prevPos) >= 350L

        latestBaseState = state
        latestBaseSignature = sig
        anchorPosMs = state.positionMs
        anchorMarkMs = nowMs
        hasLiveSnapshot = true

        // 熄屏且非结构性变更时仅更新内存时间锚点，不唤醒 Binder 刷新
        if (!isInteractive && !structuralChanged && !pausedSeek) {
            return
        }
        if (structuralChanged || pausedSeek) {
            forceFullFlush.set(true)
        }
        wakeChannel.trySend(Unit)
    }

    override fun onRequestRefresh() {
        val ctx = appContext ?: return
        scope.launch {
            refreshAll(ctx)
        }
    }

    suspend fun refreshAll(context: Context) {
        if (appContext == null) {
            appContext = context.applicationContext
        }
        if (AppModel.initialized.value) {
            onSnapshot(NowPlayingWidgetCoordinator.snapshotFlow.value)
            forceFullFlush.set(true)
            ensureDriverLoop()
            wakeChannel.trySend(Unit)
        } else {
            val persisted = loadPersistedState(context)
            renderFullAll(context, persisted)
        }
    }

    private fun ensureDriverLoop() {
        if (!driverStarted.compareAndSet(false, true)) return
        scope.launch {
            runDriverLoop()
        }
    }

    private suspend fun runDriverLoop() {
        var cachedBarIds = IntArray(0)
        var cachedCardIds = IntArray(0)
        var cachedSquareIds = IntArray(0)
        var lastIdsRefreshMs = 0L

        var lastFullSig: List<Any?>? = null
        var lastProgressInt = -1
        var lastPersistedSig: List<Any?>? = null
        var lastPersistedPosMs = -1L
        var lastPersistMarkMs = 0L
        var lastProgressMarkMs = 0L

        while (true) {
            val ctx = appContext
            if (ctx == null) {
                wakeChannel.receive()
                continue
            }
            if (!hasLiveSnapshot && AppModel.initialized.value) {
                val live = WidgetPersistedState.fromSnapshot(NowPlayingWidgetCoordinator.snapshotFlow.value)
                latestBaseState = live
                latestBaseSignature = structuralSignatureOf(live)
                anchorPosMs = live.positionMs
                anchorMarkMs = SystemClock.elapsedRealtime()
                hasLiveSnapshot = true
            }
            if (!hasLiveSnapshot) {
                val persisted = loadPersistedState(ctx)
                if (persisted.hasTrack) {
                    latestBaseState = persisted
                    latestBaseSignature = structuralSignatureOf(persisted)
                    anchorPosMs = persisted.positionMs
                    anchorMarkMs = SystemClock.elapsedRealtime()
                    hasLiveSnapshot = true
                } else {
                    wakeChannel.receive()
                    continue
                }
            }

            val nowMs = SystemClock.elapsedRealtime()
            val awm = AppWidgetManager.getInstance(ctx)
            val needRefreshIds = widgetsCacheDirty.getAndSet(false) ||
                (nowMs - lastIdsRefreshMs >= WIDGET_IDS_REFRESH_MS)
            if (needRefreshIds) {
                cachedBarIds = runCatching {
                    awm.getAppWidgetIds(ComponentName(ctx, CpBarWidget4x1Receiver::class.java))
                }.getOrDefault(IntArray(0))
                cachedCardIds = runCatching {
                    awm.getAppWidgetIds(ComponentName(ctx, CpControlWidget4x2Receiver::class.java))
                }.getOrDefault(IntArray(0))
                cachedSquareIds = runCatching {
                    awm.getAppWidgetIds(ComponentName(ctx, CpSquareWidget2x2Receiver::class.java))
                }.getOrDefault(IntArray(0))
                lastIdsRefreshMs = nowMs
            }

            if (cachedBarIds.isEmpty() && cachedCardIds.isEmpty() && cachedSquareIds.isEmpty()) {
                wakeChannel.receive()
                continue
            }

            val base = latestBaseState
            val effectiveState = if (base.isPlaying && !base.isBuffering && base.durationMs > 0L) {
                val interpolated = (anchorPosMs + (nowMs - anchorMarkMs)).coerceIn(0L, base.durationMs)
                base.copy(positionMs = interpolated)
            } else {
                base
            }

            val sig = structuralSignatureOf(effectiveState)
            val needFull = forceFullFlush.getAndSet(false) || sig != lastFullSig
            val progressInt = (effectiveState.progressFraction * PROGRESS_MAX).toInt().coerceIn(0, PROGRESS_MAX)

            val needPersist = sig != lastPersistedSig ||
                (!effectiveState.isPlaying && abs(effectiveState.positionMs - lastPersistedPosMs) >= 350L) ||
                (nowMs - lastPersistMarkMs >= PERSIST_INTERVAL_MS)
            if (needPersist) {
                runCatching { CpWidgetStateDefinition.persist(ctx, effectiveState) }
                lastPersistedSig = sig
                lastPersistedPosMs = effectiveState.positionMs
                lastPersistMarkMs = nowMs
            }

            if (needFull) {
                renderFullInstances(ctx, awm, cachedBarIds, cachedCardIds, cachedSquareIds, effectiveState)
                lastFullSig = sig
                lastProgressInt = progressInt
                lastProgressMarkMs = nowMs
            } else if (
                effectiveState.isPlaying &&
                !effectiveState.isBuffering &&
                isInteractive &&
                (progressInt != lastProgressInt || nowMs - lastProgressMarkMs >= PROGRESS_TICK_MS)
            ) {
                pushProgressPartial(ctx, awm, cachedBarIds, cachedCardIds, cachedSquareIds, effectiveState, progressInt)
                lastProgressInt = progressInt
                lastProgressMarkMs = nowMs
            }

            if (effectiveState.isPlaying && !effectiveState.isBuffering && isInteractive) {
                val nextDelay = (lastProgressMarkMs + PROGRESS_TICK_MS - SystemClock.elapsedRealtime())
                    .coerceIn(100L, PROGRESS_TICK_MS)
                withTimeoutOrNull(nextDelay) { wakeChannel.receive() }
            } else {
                wakeChannel.receive()
            }
        }
    }

    private suspend fun renderFullAll(context: Context, state: WidgetPersistedState) {
        val awm = AppWidgetManager.getInstance(context)
        val barIds = runCatching {
            awm.getAppWidgetIds(ComponentName(context, CpBarWidget4x1Receiver::class.java))
        }.getOrDefault(IntArray(0))
        val cardIds = runCatching {
            awm.getAppWidgetIds(ComponentName(context, CpControlWidget4x2Receiver::class.java))
        }.getOrDefault(IntArray(0))
        val squareIds = runCatching {
            awm.getAppWidgetIds(ComponentName(context, CpSquareWidget2x2Receiver::class.java))
        }.getOrDefault(IntArray(0))
        renderFullInstances(context, awm, barIds, cardIds, squareIds, state)
    }

    private suspend fun renderFullInstances(
        context: Context,
        awm: AppWidgetManager,
        barIds: IntArray,
        cardIds: IntArray,
        squareIds: IntArray,
        state: WidgetPersistedState,
    ) {
        val colors = resolveWidgetColors(context, state)
        val progressInt = (state.progressFraction * PROGRESS_MAX).toInt().coerceIn(0, PROGRESS_MAX)
        val isWavyActive = state.isPlaying && !state.isBuffering

        if (barIds.isNotEmpty()) {
            val cover = WidgetArtworkLoader.loadRounded(
                context = context,
                coverUrl = state.coverUrl,
                targetPx = 144,
                cornerRadiusDp = if (state.isPlaying) 16f else 12f,
            )
            val rv = buildBarRemoteViews(context, state, colors, cover, progressInt, isWavyActive)
            barIds.forEach { id -> runCatching { awm.updateAppWidget(id, rv) } }
        }

        if (cardIds.isNotEmpty()) {
            val cover = WidgetArtworkLoader.loadRounded(
                context = context,
                coverUrl = state.coverUrl,
                targetPx = 192,
                cornerRadiusDp = if (state.isPlaying) 20f else 14f,
            )
            cardIds.forEach { id ->
                val options = runCatching { awm.getAppWidgetOptions(id) }.getOrNull()
                val minHeightDp = options?.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0) ?: 0
                val showQueue = minHeightDp >= 240 && state.queuePreview.isNotEmpty()
                val rv = buildControlCardRemoteViews(context, state, colors, cover, progressInt, isWavyActive, showQueue)
                runCatching { awm.updateAppWidget(id, rv) }
            }
        }

        if (squareIds.isNotEmpty()) {
            val cover = WidgetArtworkLoader.loadRounded(
                context = context,
                coverUrl = state.coverUrl,
                targetPx = 192,
                cornerRadiusDp = if (state.isPlaying) 18f else 14f,
            )
            val rv = buildSquareRemoteViews(context, state, colors, cover, progressInt, isWavyActive)
            squareIds.forEach { id -> runCatching { awm.updateAppWidget(id, rv) } }
        }
    }

    private fun pushProgressPartial(
        context: Context,
        awm: AppWidgetManager,
        barIds: IntArray,
        cardIds: IntArray,
        squareIds: IntArray,
        state: WidgetPersistedState,
        progressInt: Int,
    ) {
        val isWavyActive = state.isPlaying && !state.isBuffering
        val dotVisibility = if (progressInt < 990) View.VISIBLE else View.GONE
        val maskBitmap = if (isWavyActive && Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            createWaveMaskBitmap(resolveWidgetColors(context, state).cardBg, progressInt)
        } else {
            null
        }

        fun applyPartial(layoutRes: Int, trackGapUnits: Int): RemoteViews =
            RemoteViews(context.packageName, layoutRes).apply {
                if (isWavyActive) {
                    val (maskInt, trackInt) = computeWaveMaskAndTrack(progressInt, trackGapUnits)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        setProgressBar(R.id.widget_progress_wavy_mask, PROGRESS_MAX, maskInt, false)
                    } else if (maskBitmap != null) {
                        setImageViewBitmap(R.id.widget_progress_wavy_mask_img, maskBitmap)
                    }
                    setProgressBar(R.id.widget_progress_wavy_track, PROGRESS_MAX, trackInt, false)
                } else {
                    setProgressBar(R.id.widget_progress_flat, PROGRESS_MAX, progressInt, false)
                }
                setViewVisibility(R.id.widget_progress_dot, dotVisibility)
            }

        if (barIds.isNotEmpty()) {
            val rv = applyPartial(R.layout.cp_widget_bar_4x1, WAVE_TRACK_GAP_WIDE)
            barIds.forEach { id -> runCatching { awm.partiallyUpdateAppWidget(id, rv) } }
        }
        if (cardIds.isNotEmpty()) {
            val rv = applyPartial(R.layout.cp_widget_control_4x2, WAVE_TRACK_GAP_WIDE)
            cardIds.forEach { id -> runCatching { awm.partiallyUpdateAppWidget(id, rv) } }
        }
        if (squareIds.isNotEmpty()) {
            val rv = applyPartial(R.layout.cp_widget_square_2x2, WAVE_TRACK_GAP_SQUARE)
            squareIds.forEach { id -> runCatching { awm.partiallyUpdateAppWidget(id, rv) } }
        }
    }

    private fun buildBarRemoteViews(
        context: Context,
        state: WidgetPersistedState,
        colors: ResolvedWidgetColors,
        coverBitmap: Bitmap?,
        progressInt: Int,
        isWavyActive: Boolean,
    ): RemoteViews = RemoteViews(context.packageName, R.layout.cp_widget_bar_4x1).apply {
        val title = state.title.ifBlank { context.getString(R.string.app_name) }
        val subtitle = state.currentLyric?.takeIf { it.isNotBlank() }
            ?: state.artist.ifBlank { context.getString(R.string.widget_tap_to_open) }

        setOnClickPendingIntent(R.id.widget_root, openAppPendingIntent(context))
        setInt(R.id.widget_bg, "setColorFilter", colors.cardBg)

        bindCover(this, coverBitmap, colors)

        setTextViewText(R.id.widget_title, title)
        setTextColor(R.id.widget_title, colors.onSurface)
        setTextViewText(R.id.widget_subtitle, subtitle)
        setTextColor(
            R.id.widget_subtitle,
            if (!state.currentLyric.isNullOrBlank()) colors.primary else colors.onSurfaceVariant,
        )

        bindIconPill(
            rv = this,
            containerId = R.id.widget_btn_prev,
            bgId = R.id.widget_btn_prev_bg,
            iconId = R.id.widget_btn_prev_icon,
            bgColor = colors.controlBg,
            iconColor = colors.controlIcon,
            iconRes = R.drawable.ic_widget_skip_previous,
            contentDescription = context.getString(R.string.widget_action_prev),
            action = WidgetAction.SKIP_PREVIOUS,
            receiverClass = CpBarWidget4x1Receiver::class.java,
            context = context,
        )
        setImageViewResource(
            R.id.widget_btn_play_bg,
            if (state.isPlaying) R.drawable.cp_widget_shape_round_16 else R.drawable.cp_widget_shape_round_22,
        )
        bindIconPill(
            rv = this,
            containerId = R.id.widget_btn_play,
            bgId = R.id.widget_btn_play_bg,
            iconId = R.id.widget_btn_play_icon,
            bgColor = colors.playBg,
            iconColor = colors.playIcon,
            iconRes = if (state.isPlaying) R.drawable.ic_widget_pause else R.drawable.ic_widget_play,
            contentDescription = context.getString(
                if (state.isPlaying) R.string.widget_action_pause else R.string.widget_action_play,
            ),
            action = WidgetAction.TOGGLE_PLAY_PAUSE,
            receiverClass = CpBarWidget4x1Receiver::class.java,
            context = context,
        )
        bindIconPill(
            rv = this,
            containerId = R.id.widget_btn_next,
            bgId = R.id.widget_btn_next_bg,
            iconId = R.id.widget_btn_next_icon,
            bgColor = colors.controlBg,
            iconColor = colors.controlIcon,
            iconRes = R.drawable.ic_widget_skip_next,
            contentDescription = context.getString(R.string.widget_action_next),
            action = WidgetAction.SKIP_NEXT,
            receiverClass = CpBarWidget4x1Receiver::class.java,
            context = context,
        )

        bindProgress(this, colors, progressInt, isWavyActive, WAVE_TRACK_GAP_WIDE)
    }

    private fun buildControlCardRemoteViews(
        context: Context,
        state: WidgetPersistedState,
        colors: ResolvedWidgetColors,
        coverBitmap: Bitmap?,
        progressInt: Int,
        isWavyActive: Boolean,
        showQueue: Boolean,
    ): RemoteViews = RemoteViews(context.packageName, R.layout.cp_widget_control_4x2).apply {
        val title = state.title.ifBlank { context.getString(R.string.app_name) }
        val artist = state.artist.ifBlank { context.getString(R.string.widget_tap_to_open) }
        val lyric = state.currentLyric?.takeIf { it.isNotBlank() }

        setOnClickPendingIntent(R.id.widget_root, openAppPendingIntent(context))
        setInt(R.id.widget_bg, "setColorFilter", colors.cardBg)

        bindCover(this, coverBitmap, colors)

        setTextViewText(R.id.widget_title, title)
        setTextColor(R.id.widget_title, colors.onSurface)
        setTextViewText(R.id.widget_artist, artist)
        setTextColor(R.id.widget_artist, colors.onSurfaceVariant)
        if (lyric != null) {
            setViewVisibility(R.id.widget_lyric, View.VISIBLE)
            setTextViewText(R.id.widget_lyric, lyric)
            setTextColor(R.id.widget_lyric, colors.primary)
        } else {
            setViewVisibility(R.id.widget_lyric, View.GONE)
        }

        bindIconPill(
            rv = this,
            containerId = R.id.widget_btn_favorite,
            bgId = R.id.widget_btn_favorite_bg,
            iconId = R.id.widget_btn_favorite_icon,
            bgColor = if (state.isFavorite) colors.favoriteBg else colors.innerSurface,
            iconColor = if (state.isFavorite) colors.favoriteIcon else colors.onSurfaceVariant,
            iconRes = if (state.isFavorite) R.drawable.ic_widget_favorite else R.drawable.ic_widget_favorite_border,
            contentDescription = context.getString(R.string.widget_action_favorite),
            action = WidgetAction.TOGGLE_FAVORITE,
            receiverClass = CpControlWidget4x2Receiver::class.java,
            context = context,
        )

        bindProgress(this, colors, progressInt, isWavyActive, WAVE_TRACK_GAP_WIDE)

        setImageViewResource(
            R.id.widget_btn_shuffle_bg,
            if (state.shuffleEnabled) R.drawable.cp_widget_shape_round_14 else R.drawable.cp_widget_shape_round_20,
        )
        bindIconPill(
            rv = this,
            containerId = R.id.widget_btn_shuffle,
            bgId = R.id.widget_btn_shuffle_bg,
            iconId = R.id.widget_btn_shuffle_icon,
            bgColor = if (state.shuffleEnabled) colors.activePillBg else colors.innerSurface,
            iconColor = if (state.shuffleEnabled) colors.activePillIcon else colors.onSurfaceVariant,
            iconRes = R.drawable.ic_widget_shuffle,
            contentDescription = context.getString(R.string.widget_action_shuffle),
            action = WidgetAction.TOGGLE_SHUFFLE,
            receiverClass = CpControlWidget4x2Receiver::class.java,
            context = context,
        )
        bindIconPill(
            rv = this,
            containerId = R.id.widget_btn_prev,
            bgId = R.id.widget_btn_prev_bg,
            iconId = R.id.widget_btn_prev_icon,
            bgColor = colors.controlBg,
            iconColor = colors.controlIcon,
            iconRes = R.drawable.ic_widget_skip_previous,
            contentDescription = context.getString(R.string.widget_action_prev),
            action = WidgetAction.SKIP_PREVIOUS,
            receiverClass = CpControlWidget4x2Receiver::class.java,
            context = context,
        )
        setImageViewResource(
            R.id.widget_btn_play_bg,
            if (state.isPlaying) R.drawable.cp_widget_shape_round_16 else R.drawable.cp_widget_shape_round_26,
        )
        bindIconPill(
            rv = this,
            containerId = R.id.widget_btn_play,
            bgId = R.id.widget_btn_play_bg,
            iconId = R.id.widget_btn_play_icon,
            bgColor = colors.playBg,
            iconColor = colors.playIcon,
            iconRes = if (state.isPlaying) R.drawable.ic_widget_pause else R.drawable.ic_widget_play,
            contentDescription = context.getString(
                if (state.isPlaying) R.string.widget_action_pause else R.string.widget_action_play,
            ),
            action = WidgetAction.TOGGLE_PLAY_PAUSE,
            receiverClass = CpControlWidget4x2Receiver::class.java,
            context = context,
        )
        bindIconPill(
            rv = this,
            containerId = R.id.widget_btn_next,
            bgId = R.id.widget_btn_next_bg,
            iconId = R.id.widget_btn_next_icon,
            bgColor = colors.controlBg,
            iconColor = colors.controlIcon,
            iconRes = R.drawable.ic_widget_skip_next,
            contentDescription = context.getString(R.string.widget_action_next),
            action = WidgetAction.SKIP_NEXT,
            receiverClass = CpControlWidget4x2Receiver::class.java,
            context = context,
        )
        setImageViewResource(
            R.id.widget_btn_repeat_bg,
            if (state.repeatMode != RepeatMode.OFF) R.drawable.cp_widget_shape_round_14 else R.drawable.cp_widget_shape_round_20,
        )
        bindIconPill(
            rv = this,
            containerId = R.id.widget_btn_repeat,
            bgId = R.id.widget_btn_repeat_bg,
            iconId = R.id.widget_btn_repeat_icon,
            bgColor = if (state.repeatMode != RepeatMode.OFF) colors.activePillBg else colors.innerSurface,
            iconColor = if (state.repeatMode != RepeatMode.OFF) colors.activePillIcon else colors.onSurfaceVariant,
            iconRes = if (state.repeatMode == RepeatMode.ONE) {
                R.drawable.ic_widget_repeat_one
            } else {
                R.drawable.ic_widget_repeat
            },
            contentDescription = context.getString(R.string.widget_action_repeat),
            action = WidgetAction.CYCLE_REPEAT,
            receiverClass = CpControlWidget4x2Receiver::class.java,
            context = context,
        )

        if (showQueue) {
            setViewVisibility(R.id.widget_queue_section, View.VISIBLE)
            setTextColor(R.id.widget_queue_header, colors.onSurfaceVariant)
            val rows = listOf(
                Triple(R.id.widget_queue_item_0, R.id.widget_queue_bg_0, R.id.widget_queue_title_0 to R.id.widget_queue_artist_0),
                Triple(R.id.widget_queue_item_1, R.id.widget_queue_bg_1, R.id.widget_queue_title_1 to R.id.widget_queue_artist_1),
                Triple(R.id.widget_queue_item_2, R.id.widget_queue_bg_2, R.id.widget_queue_title_2 to R.id.widget_queue_artist_2),
            )
            val preview = state.queuePreview.take(3)
            rows.forEachIndexed { idx, (itemId, bgId, textIds) ->
                val entry = preview.getOrNull(idx)
                if (entry != null) {
                    setViewVisibility(itemId, View.VISIBLE)
                    setInt(bgId, "setColorFilter", colors.innerSurface)
                    setTextViewText(textIds.first, entry.title)
                    setTextColor(textIds.first, colors.onSurface)
                    setTextViewText(textIds.second, entry.artist)
                    setTextColor(textIds.second, colors.onSurfaceVariant)
                    setOnClickPendingIntent(
                        itemId,
                        widgetActionPendingIntent(
                            context = context,
                            receiverClass = CpControlWidget4x2Receiver::class.java,
                            action = WidgetAction.PLAY_QUEUE_ITEM,
                            queueIndex = entry.index,
                        ),
                    )
                } else {
                    setViewVisibility(itemId, View.GONE)
                }
            }
        } else {
            setViewVisibility(R.id.widget_queue_section, View.GONE)
        }
    }

    private fun buildSquareRemoteViews(
        context: Context,
        state: WidgetPersistedState,
        colors: ResolvedWidgetColors,
        coverBitmap: Bitmap?,
        progressInt: Int,
        isWavyActive: Boolean,
    ): RemoteViews = RemoteViews(context.packageName, R.layout.cp_widget_square_2x2).apply {
        val title = state.title.ifBlank { context.getString(R.string.app_name) }
        val subtitle = state.currentLyric?.takeIf { it.isNotBlank() }
            ?: state.artist.ifBlank { context.getString(R.string.widget_tap_to_open) }

        setOnClickPendingIntent(R.id.widget_root, openAppPendingIntent(context))
        setInt(R.id.widget_bg, "setColorFilter", colors.cardBg)

        bindCover(this, coverBitmap, colors)

        setImageViewResource(
            R.id.widget_btn_play_bg,
            if (state.isPlaying) R.drawable.cp_widget_shape_round_16 else R.drawable.cp_widget_shape_round_28,
        )
        bindIconPill(
            rv = this,
            containerId = R.id.widget_btn_play,
            bgId = R.id.widget_btn_play_bg,
            iconId = R.id.widget_btn_play_icon,
            bgColor = colors.playBg,
            iconColor = colors.playIcon,
            iconRes = if (state.isPlaying) R.drawable.ic_widget_pause else R.drawable.ic_widget_play,
            contentDescription = context.getString(
                if (state.isPlaying) R.string.widget_action_pause else R.string.widget_action_play,
            ),
            action = WidgetAction.TOGGLE_PLAY_PAUSE,
            receiverClass = CpSquareWidget2x2Receiver::class.java,
            context = context,
        )

        setTextViewText(R.id.widget_title, title)
        setTextColor(R.id.widget_title, colors.onSurface)
        setTextViewText(R.id.widget_subtitle, subtitle)
        setTextColor(
            R.id.widget_subtitle,
            if (!state.currentLyric.isNullOrBlank()) colors.primary else colors.onSurfaceVariant,
        )

        bindProgress(this, colors, progressInt, isWavyActive, WAVE_TRACK_GAP_SQUARE)

        bindIconPill(
            rv = this,
            containerId = R.id.widget_btn_prev,
            bgId = R.id.widget_btn_prev_bg,
            iconId = R.id.widget_btn_prev_icon,
            bgColor = colors.controlBg,
            iconColor = colors.controlIcon,
            iconRes = R.drawable.ic_widget_skip_previous,
            contentDescription = context.getString(R.string.widget_action_prev),
            action = WidgetAction.SKIP_PREVIOUS,
            receiverClass = CpSquareWidget2x2Receiver::class.java,
            context = context,
        )
        bindIconPill(
            rv = this,
            containerId = R.id.widget_btn_next,
            bgId = R.id.widget_btn_next_bg,
            iconId = R.id.widget_btn_next_icon,
            bgColor = colors.controlBg,
            iconColor = colors.controlIcon,
            iconRes = R.drawable.ic_widget_skip_next,
            contentDescription = context.getString(R.string.widget_action_next),
            action = WidgetAction.SKIP_NEXT,
            receiverClass = CpSquareWidget2x2Receiver::class.java,
            context = context,
        )
    }

    private fun bindCover(
        rv: RemoteViews,
        coverBitmap: Bitmap?,
        colors: ResolvedWidgetColors,
    ) {
        rv.setInt(R.id.widget_cover_bg, "setColorFilter", colors.innerSurface)
        rv.setInt(R.id.widget_cover_placeholder, "setColorFilter", colors.onSurfaceVariant)
        if (coverBitmap != null && !coverBitmap.isRecycled) {
            rv.setImageViewBitmap(R.id.widget_cover_image, coverBitmap)
            rv.setViewVisibility(R.id.widget_cover_image, View.VISIBLE)
            rv.setViewVisibility(R.id.widget_cover_placeholder, View.GONE)
        } else {
            rv.setViewVisibility(R.id.widget_cover_image, View.GONE)
            rv.setViewVisibility(R.id.widget_cover_placeholder, View.VISIBLE)
        }
    }

    private fun bindIconPill(
        rv: RemoteViews,
        containerId: Int,
        bgId: Int,
        iconId: Int,
        bgColor: Int,
        iconColor: Int,
        iconRes: Int,
        contentDescription: String,
        action: WidgetAction,
        receiverClass: Class<out CpBaseWidgetReceiver>,
        context: Context,
    ) {
        rv.setInt(bgId, "setColorFilter", bgColor)
        rv.setImageViewResource(iconId, iconRes)
        rv.setInt(iconId, "setColorFilter", iconColor)
        rv.setContentDescription(iconId, contentDescription)
        rv.setOnClickPendingIntent(
            containerId,
            widgetActionPendingIntent(context, receiverClass, action),
        )
    }

    private fun bindProgress(
        rv: RemoteViews,
        colors: ResolvedWidgetColors,
        progressInt: Int,
        isWavyActive: Boolean,
        trackGapUnits: Int,
    ) {
        if (isWavyActive) {
            val (maskInt, trackInt) = computeWaveMaskAndTrack(progressInt, trackGapUnits)
            rv.setViewVisibility(R.id.widget_progress_wavy, View.VISIBLE)
            rv.setViewVisibility(R.id.widget_progress_wavy_track, View.VISIBLE)
            rv.setViewVisibility(R.id.widget_progress_flat, View.GONE)
            rv.setProgressBar(R.id.widget_progress_wavy_track, PROGRESS_MAX, trackInt, false)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                rv.setViewVisibility(R.id.widget_progress_wavy_mask, View.VISIBLE)
                rv.setViewVisibility(R.id.widget_progress_wavy_mask_img, View.GONE)
                rv.setProgressBar(R.id.widget_progress_wavy_mask, PROGRESS_MAX, maskInt, false)
                applyWavyTintCompat(rv, colors)
            } else {
                rv.setViewVisibility(R.id.widget_progress_wavy_mask, View.GONE)
                rv.setViewVisibility(R.id.widget_progress_wavy_mask_img, View.VISIBLE)
                rv.setImageViewBitmap(
                    R.id.widget_progress_wavy_mask_img,
                    createWaveMaskBitmap(colors.cardBg, progressInt),
                )
            }
        } else {
            rv.setViewVisibility(R.id.widget_progress_wavy, View.GONE)
            rv.setViewVisibility(R.id.widget_progress_wavy_mask, View.GONE)
            rv.setViewVisibility(R.id.widget_progress_wavy_mask_img, View.GONE)
            rv.setViewVisibility(R.id.widget_progress_wavy_track, View.GONE)
            rv.setViewVisibility(R.id.widget_progress_flat, View.VISIBLE)
            rv.setProgressBar(R.id.widget_progress_flat, PROGRESS_MAX, progressInt, false)
            applyProgressTintCompat(rv, R.id.widget_progress_flat, colors)
        }
        rv.setInt(R.id.widget_progress_dot, "setColorFilter", colors.primary)
        rv.setViewVisibility(
            R.id.widget_progress_dot,
            if (progressInt < 990) View.VISIBLE else View.GONE,
        )
    }

    private fun computeWaveMaskAndTrack(progressInt: Int, trackGapUnits: Int): Pair<Int, Int> {
        val safeProgress = progressInt.coerceIn(0, PROGRESS_MAX)
        val maskInt = (PROGRESS_MAX - safeProgress).coerceIn(0, PROGRESS_MAX)
        val gap = if (safeProgress in 1..989) trackGapUnits else 0
        val trackInt = (maskInt - gap).coerceIn(0, PROGRESS_MAX)
        return maskInt to trackInt
    }

    private fun createWaveMaskBitmap(cardBgArgb: Int, progressInt: Int): Bitmap {
        val opaqueBg = cardBgArgb or 0xFF000000.toInt()
        val cutX = ((progressInt.coerceIn(0, PROGRESS_MAX).toFloat() / PROGRESS_MAX) * WAVE_MASK_BITMAP_WIDTH)
            .toInt()
            .coerceIn(0, WAVE_MASK_BITMAP_WIDTH)
        val pixels = IntArray(WAVE_MASK_BITMAP_WIDTH)
        for (i in cutX until WAVE_MASK_BITMAP_WIDTH) {
            pixels[i] = opaqueBg
        }
        return Bitmap.createBitmap(pixels, WAVE_MASK_BITMAP_WIDTH, 1, Bitmap.Config.ARGB_8888)
    }

    private fun applyWavyTintCompat(
        rv: RemoteViews,
        colors: ResolvedWidgetColors,
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val activeTint = ColorStateList.valueOf(colors.primary)
            val maskTint = ColorStateList.valueOf(colors.cardBg or 0xFF000000.toInt())
            val trackTint = ColorStateList.valueOf((colors.onSurfaceVariant and 0x00FFFFFF) or 0x33000000)
            rv.setColorStateList(R.id.widget_progress_wavy, "setIndeterminateTintList", activeTint)
            rv.setColorStateList(R.id.widget_progress_wavy_mask, "setProgressTintList", maskTint)
            rv.setColorStateList(R.id.widget_progress_wavy_track, "setProgressTintList", trackTint)
        }
    }

    private fun applyProgressTintCompat(
        rv: RemoteViews,
        progressId: Int,
        colors: ResolvedWidgetColors,
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val activeTint = ColorStateList.valueOf(colors.primary)
            val trackTint = ColorStateList.valueOf((colors.onSurfaceVariant and 0x00FFFFFF) or 0x33000000)
            rv.setColorStateList(progressId, "setProgressTintList", activeTint)
            rv.setColorStateList(progressId, "setProgressBackgroundTintList", trackTint)
        }
    }

    private fun openAppPendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        return PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun widgetActionPendingIntent(
        context: Context,
        receiverClass: Class<out CpBaseWidgetReceiver>,
        action: WidgetAction,
        queueIndex: Int = -1,
    ): PendingIntent {
        val intent = Intent(context, receiverClass).apply {
            this.action = WidgetActionKeys.BROADCAST_ACTION
            putExtra(WidgetActionKeys.EXTRA_ACTION, action.name)
            putExtra(WidgetActionKeys.EXTRA_QUEUE_INDEX, queueIndex)
        }
        val requestCode = action.ordinal * 100 + queueIndex.coerceAtLeast(0) + receiverClass.simpleName.hashCode()
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun registerScreenReceiver(context: Context) {
        if (!receiverRegistered.compareAndSet(false, true)) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_CONFIGURATION_CHANGED)
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                when (intent?.action) {
                    Intent.ACTION_SCREEN_OFF -> isInteractive = false
                    Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT -> {
                        isInteractive = true
                        forceFullFlush.set(true)
                        wakeChannel.trySend(Unit)
                    }
                    Intent.ACTION_CONFIGURATION_CHANGED -> {
                        forceFullFlush.set(true)
                        wakeChannel.trySend(Unit)
                    }
                    else -> {
                        isInteractive = queryScreenInteractive(ctx ?: context)
                    }
                }
            }
        }
        runCatching {
            ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        }
    }

    private suspend fun loadPersistedState(context: Context): WidgetPersistedState = runCatching {
        CpWidgetStateDefinition.getDataStore(context, "").data.first()
    }.getOrDefault(WidgetPersistedState())

    private fun queryScreenInteractive(context: Context): Boolean = runCatching {
        context.getSystemService(PowerManager::class.java)?.isInteractive ?: true
    }.getOrDefault(true)

    private fun structuralSignatureOf(s: WidgetPersistedState): List<Any?> = listOf(
        s.trackId,
        s.title,
        s.artist,
        s.coverUrl,
        s.isPlaying,
        s.isBuffering,
        s.durationMs,
        s.repeatMode,
        s.shuffleEnabled,
        s.isFavorite,
        s.currentLyric,
        s.queuePreview,
        s.palette?.seedArgb,
        s.themeMode,
        s.pureBlack,
    )

    fun requestPin(context: Context, preset: WidgetSizePreset): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
        val awm = context.getSystemService(AppWidgetManager::class.java) ?: return false
        if (!awm.isRequestPinAppWidgetSupported) return false
        val receiverClass = when (preset) {
            WidgetSizePreset.COMPACT_BAR -> CpBarWidget4x1Receiver::class.java
            WidgetSizePreset.CONTROL_CARD -> CpControlWidget4x2Receiver::class.java
            WidgetSizePreset.SQUARE_TILE -> CpSquareWidget2x2Receiver::class.java
        }
        return runCatching {
            awm.requestPinAppWidget(ComponentName(context, receiverClass), null, null)
        }.getOrDefault(false)
    }
}

private data class ResolvedWidgetColors(
    val cardBg: Int,
    val innerSurface: Int,
    val onSurface: Int,
    val onSurfaceVariant: Int,
    val primary: Int,
    val playBg: Int,
    val playIcon: Int,
    val controlBg: Int,
    val controlIcon: Int,
    val activePillBg: Int,
    val activePillIcon: Int,
    val favoriteBg: Int,
    val favoriteIcon: Int,
)

private fun resolveWidgetColors(context: Context, state: WidgetPersistedState): ResolvedWidgetColors {
    val pal = state.palette
    val useDark = when (state.themeMode) {
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
        ThemeMode.SYSTEM -> {
            (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
        }
    }
    if (pal != null) {
        val c = if (useDark) pal.dark else pal.light
        return ResolvedWidgetColors(
            cardBg = c.surfaceContainer,
            innerSurface = c.surfaceContainerHigh,
            onSurface = c.onSurface,
            onSurfaceVariant = c.onSurfaceVariant,
            primary = c.primary,
            playBg = c.tertiaryFixedDim,
            playIcon = c.onTertiaryFixed,
            controlBg = c.secondaryContainer,
            controlIcon = c.onSecondaryContainer,
            activePillBg = c.primaryContainer,
            activePillIcon = c.onPrimaryContainer,
            favoriteBg = c.tertiaryContainer,
            favoriteIcon = c.onTertiaryContainer,
        )
    }
    return ResolvedWidgetColors(
        cardBg = ContextCompat.getColor(context, R.color.cp_widget_surface),
        innerSurface = ContextCompat.getColor(context, R.color.cp_widget_inner),
        onSurface = ContextCompat.getColor(context, R.color.cp_widget_on_surface),
        onSurfaceVariant = ContextCompat.getColor(context, R.color.cp_widget_on_surface_variant),
        primary = ContextCompat.getColor(context, R.color.cp_widget_primary),
        playBg = ContextCompat.getColor(context, R.color.cp_widget_primary),
        playIcon = ContextCompat.getColor(context, R.color.cp_widget_on_primary),
        controlBg = ContextCompat.getColor(context, R.color.cp_widget_inner),
        controlIcon = ContextCompat.getColor(context, R.color.cp_widget_on_secondary_container),
        activePillBg = ContextCompat.getColor(context, R.color.cp_widget_primary),
        activePillIcon = ContextCompat.getColor(context, R.color.cp_widget_on_primary),
        favoriteBg = ContextCompat.getColor(context, R.color.cp_widget_primary),
        favoriteIcon = ContextCompat.getColor(context, R.color.cp_widget_on_primary),
    )
}

sealed class CpBaseWidgetReceiver : AppWidgetProvider() {

    private val actionScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == WidgetActionKeys.BROADCAST_ACTION) {
            val actionName = intent.getStringExtra(WidgetActionKeys.EXTRA_ACTION) ?: return
            val action = runCatching { WidgetAction.valueOf(actionName) }.getOrNull() ?: return
            val queueIndex = intent.getIntExtra(WidgetActionKeys.EXTRA_QUEUE_INDEX, -1)
            val pendingResult = goAsync()
            actionScope.launch {
                try {
                    handleWidgetAction(context, action, queueIndex)
                } finally {
                    pendingResult.finish()
                }
            }
            return
        }
        super.onReceive(context, intent)
    }

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        AndroidWidgetBridge.onWidgetsChanged(context)
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        AndroidWidgetBridge.onWidgetsChanged(context)
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        super.onDeleted(context, appWidgetIds)
        AndroidWidgetBridge.onWidgetsChanged(context)
    }

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        super.onUpdate(context, appWidgetManager, appWidgetIds)
        AndroidWidgetBridge.onWidgetsChanged(context)
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: Bundle,
    ) {
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
        AndroidWidgetBridge.onWidgetsChanged(context)
    }
}

class CpBarWidget4x1Receiver : CpBaseWidgetReceiver()

class CpControlWidget4x2Receiver : CpBaseWidgetReceiver()

class CpSquareWidget2x2Receiver : CpBaseWidgetReceiver()
