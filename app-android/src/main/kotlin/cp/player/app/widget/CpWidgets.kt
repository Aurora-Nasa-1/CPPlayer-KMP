package cp.player.app.widget

import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.actionParametersOf
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.background
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import cp.player.app.AppModel
import cp.player.app.MainActivity
import cp.player.app.R
import cp.player.core.playback.RepeatMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.PI
import kotlin.math.abs

internal data class WidgetRenderFrame(
    val hasLive: Boolean = false,
    val state: WidgetPersistedState = WidgetPersistedState(),
    val wavePhaseRad: Float = 0f,
)

/**
 * Android 端 M3 Expressive 桌面小组件集合（4×1 悬浮条 / 4×2 播控卡 / 2×2 封面方格）。
 */
object AndroidWidgetBridge : PlatformWidgetHost.Sink {

    private const val WAVE_TICK_MS = 160L
    private const val WAVE_CYCLES_PER_SEC = 0.85
    private const val PERSIST_INTERVAL_MS = 10_000L
    private const val SESSION_KEEPALIVE_MS = 3_500L
    private const val WIDGET_IDS_REFRESH_MS = 5_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val wakeChannel = Channel<Unit>(Channel.CONFLATED)
    private val driverStarted = AtomicBoolean(false)
    private val receiverRegistered = AtomicBoolean(false)
    private val forceStructuralFlush = AtomicBoolean(false)
    private val widgetsCacheDirty = AtomicBoolean(true)
    private val activeSessions = ConcurrentHashMap<GlanceId, Any>()

    private val _renderFrameFlow = MutableStateFlow(WidgetRenderFrame())
    internal val renderFrameFlow: StateFlow<WidgetRenderFrame> = _renderFrameFlow.asStateFlow()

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

    internal fun onSessionActive(id: GlanceId, token: Any) {
        activeSessions[id] = token
    }

    internal fun onSessionInactive(id: GlanceId, token: Any) {
        activeSessions.remove(id, token)
        if (isInteractive && latestBaseState.isPlaying) {
            wakeChannel.trySend(Unit)
        }
    }

    internal fun onWidgetsChanged(context: Context) {
        if (appContext == null) {
            appContext = context.applicationContext
        }
        widgetsCacheDirty.set(true)
        forceStructuralFlush.set(true)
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

        // 熄屏且非结构性变更时仅更新内存时间锚点，不唤醒渲染/Binder 刷新
        if (!isInteractive && !structuralChanged && !pausedSeek) {
            return
        }
        if (structuralChanged || pausedSeek) {
            forceStructuralFlush.set(true)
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
        if (AppModel.initialized.value) {
            onSnapshot(NowPlayingWidgetCoordinator.snapshotFlow.value)
            forceStructuralFlush.set(true)
            wakeChannel.trySend(Unit)
        } else {
            updateAllInstances(context)
        }
    }

    private fun ensureDriverLoop() {
        if (!driverStarted.compareAndSet(false, true)) return
        scope.launch {
            runDriverLoop()
        }
    }

    private suspend fun runDriverLoop() {
        var cachedBarIds = emptyList<GlanceId>()
        var cachedCardIds = emptyList<GlanceId>()
        var cachedSquareIds = emptyList<GlanceId>()
        var lastIdsRefreshMs = 0L

        var lastRenderMarkMs = 0L
        var lastRenderedSig: List<Any?>? = null
        var lastPersistedSig: List<Any?>? = null
        var lastPersistedPosMs = -1L
        var lastPersistMarkMs = 0L
        var lastSessionKeepaliveMs = 0L
        var lastWaveTickMs = SystemClock.elapsedRealtime()
        var waveAccumulatedRad = 0.0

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
                wakeChannel.receive()
                continue
            }

            val nowMs = SystemClock.elapsedRealtime()
            val needRefreshIds = widgetsCacheDirty.getAndSet(false) ||
                (nowMs - lastIdsRefreshMs >= WIDGET_IDS_REFRESH_MS)
            if (needRefreshIds) {
                val manager = GlanceAppWidgetManager(ctx)
                cachedBarIds = runCatching { manager.getGlanceIds(CpBarWidget4x1::class.java) }.getOrDefault(emptyList())
                cachedCardIds = runCatching { manager.getGlanceIds(CpControlWidget4x2::class.java) }.getOrDefault(emptyList())
                cachedSquareIds = runCatching { manager.getGlanceIds(CpSquareWidget2x2::class.java) }.getOrDefault(emptyList())
                lastIdsRefreshMs = nowMs
            }

            if (cachedBarIds.isEmpty() && cachedCardIds.isEmpty() && cachedSquareIds.isEmpty()) {
                lastWaveTickMs = nowMs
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
            val structuralChanged = forceStructuralFlush.getAndSet(false) || sig != lastRenderedSig
            val elapsedSinceRender = nowMs - lastRenderMarkMs
            if (!structuralChanged && elapsedSinceRender < (WAVE_TICK_MS - 25L)) {
                val remaining = (WAVE_TICK_MS - elapsedSinceRender).coerceIn(16L, WAVE_TICK_MS)
                withTimeoutOrNull(remaining) { wakeChannel.receive() }
                continue
            }

            if (effectiveState.isPlaying && !effectiveState.isBuffering) {
                val dtSec = (nowMs - lastWaveTickMs).coerceIn(0L, 500L) / 1000.0
                waveAccumulatedRad = (waveAccumulatedRad + dtSec * WAVE_CYCLES_PER_SEC * 2.0 * PI) % (2.0 * PI)
            }
            lastWaveTickMs = nowMs

            val needPersist = sig != lastPersistedSig ||
                (!effectiveState.isPlaying && abs(effectiveState.positionMs - lastPersistedPosMs) >= 350L) ||
                (nowMs - lastPersistMarkMs >= PERSIST_INTERVAL_MS)
            if (needPersist) {
                runCatching { CpWidgetStateDefinition.persist(ctx, effectiveState) }.getOrNull()
                lastPersistedSig = sig
                lastPersistedPosMs = effectiveState.positionMs
                lastPersistMarkMs = nowMs
            }

            _renderFrameFlow.value = WidgetRenderFrame(
                hasLive = true,
                state = effectiveState,
                wavePhaseRad = waveAccumulatedRad.toFloat(),
            )
            lastRenderMarkMs = nowMs
            lastRenderedSig = sig

            val needKeepalive = (effectiveState.isPlaying && nowMs - lastSessionKeepaliveMs >= SESSION_KEEPALIVE_MS) ||
                structuralChanged
            val triggeredSessionUpdate =
                syncWidgetSessions(ctx, cachedBarIds, barWidget, needKeepalive) or
                    syncWidgetSessions(ctx, cachedCardIds, cardWidget, needKeepalive) or
                    syncWidgetSessions(ctx, cachedSquareIds, squareWidget, needKeepalive)
            if (triggeredSessionUpdate) {
                lastSessionKeepaliveMs = nowMs
            }

            if (effectiveState.isPlaying && !effectiveState.isBuffering && isInteractive) {
                val nextDelay = (lastRenderMarkMs + WAVE_TICK_MS - SystemClock.elapsedRealtime())
                    .coerceIn(16L, WAVE_TICK_MS)
                withTimeoutOrNull(nextDelay) { wakeChannel.receive() }
            } else {
                wakeChannel.receive()
            }
        }
    }

    private fun registerScreenReceiver(context: Context) {
        if (!receiverRegistered.compareAndSet(false, true)) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                val interactive = when (intent?.action) {
                    Intent.ACTION_SCREEN_OFF -> false
                    Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT -> true
                    else -> queryScreenInteractive(ctx ?: context)
                }
                isInteractive = interactive
                if (interactive) {
                    forceStructuralFlush.set(true)
                    wakeChannel.trySend(Unit)
                }
            }
        }
        runCatching {
            ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        }.getOrNull()
    }

    private val barWidget by lazy { CpBarWidget4x1() }
    private val cardWidget by lazy { CpControlWidget4x2() }
    private val squareWidget by lazy { CpSquareWidget2x2() }

    private suspend fun syncWidgetSessions(
        context: Context,
        ids: List<GlanceId>,
        widget: GlanceAppWidget,
        needKeepalive: Boolean,
    ): Boolean {
        var updated = false
        ids.forEach { id ->
            if (!activeSessions.containsKey(id) || needKeepalive) {
                runCatching { widget.update(context, id) }.getOrNull()
                updated = true
            }
        }
        return updated
    }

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

    private suspend fun updateAllInstances(context: Context) {
        val manager = GlanceAppWidgetManager(context)
        manager.getGlanceIds(CpBarWidget4x1::class.java).forEach { id ->
            runCatching { CpBarWidget4x1().update(context, id) }
        }
        manager.getGlanceIds(CpControlWidget4x2::class.java).forEach { id ->
            runCatching { CpControlWidget4x2().update(context, id) }
        }
        manager.getGlanceIds(CpSquareWidget2x2::class.java).forEach { id ->
            runCatching { CpSquareWidget2x2().update(context, id) }
        }
    }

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

sealed class CpBaseWidgetReceiver : GlanceAppWidgetReceiver() {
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
}

class CpBarWidget4x1Receiver : CpBaseWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = CpBarWidget4x1()
}

class CpControlWidget4x2Receiver : CpBaseWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = CpControlWidget4x2()
}

class CpSquareWidget2x2Receiver : CpBaseWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = CpSquareWidget2x2()
}

class CpBarWidget4x1 : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact
    override val stateDefinition = CpWidgetStateDefinition

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val initial = currentPersistedOrCoordinator(context, id)
        WidgetArtworkLoader.load(context, initial.coverUrl, targetPx = 144)
        provideContent {
            val frame = rememberLiveWidgetFrame(id)
            val state = frame.state
            val coverBitmap = rememberWidgetCoverBitmap(context, state.coverUrl, targetPx = 144)
            val providers = remember(state.palette) { state.palette?.toGlanceColorProviders() }
            if (providers != null) {
                GlanceTheme(colors = providers) {
                    BarWidgetContent(
                        state = state,
                        wavePhaseRad = frame.wavePhaseRad,
                        coverBitmap = coverBitmap,
                    )
                }
            } else {
                GlanceTheme {
                    BarWidgetContent(
                        state = state,
                        wavePhaseRad = frame.wavePhaseRad,
                        coverBitmap = coverBitmap,
                    )
                }
            }
        }
    }
}

class CpControlWidget4x2 : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact
    override val stateDefinition = CpWidgetStateDefinition

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val initial = currentPersistedOrCoordinator(context, id)
        WidgetArtworkLoader.load(context, initial.coverUrl, targetPx = 192)
        provideContent {
            val frame = rememberLiveWidgetFrame(id)
            val state = frame.state
            val coverBitmap = rememberWidgetCoverBitmap(context, state.coverUrl, targetPx = 192)
            val providers = remember(state.palette) { state.palette?.toGlanceColorProviders() }
            if (providers != null) {
                GlanceTheme(colors = providers) {
                    ControlCardWidgetContent(
                        state = state,
                        wavePhaseRad = frame.wavePhaseRad,
                        size = LocalSize.current,
                        coverBitmap = coverBitmap,
                    )
                }
            } else {
                GlanceTheme {
                    ControlCardWidgetContent(
                        state = state,
                        wavePhaseRad = frame.wavePhaseRad,
                        size = LocalSize.current,
                        coverBitmap = coverBitmap,
                    )
                }
            }
        }
    }
}

class CpSquareWidget2x2 : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact
    override val stateDefinition = CpWidgetStateDefinition

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val initial = currentPersistedOrCoordinator(context, id)
        WidgetArtworkLoader.load(context, initial.coverUrl, targetPx = 192)
        provideContent {
            val frame = rememberLiveWidgetFrame(id)
            val state = frame.state
            val coverBitmap = rememberWidgetCoverBitmap(context, state.coverUrl, targetPx = 192)
            val providers = remember(state.palette) { state.palette?.toGlanceColorProviders() }
            if (providers != null) {
                GlanceTheme(colors = providers) {
                    SquareWidgetContent(
                        state = state,
                        wavePhaseRad = frame.wavePhaseRad,
                        size = LocalSize.current,
                        coverBitmap = coverBitmap,
                    )
                }
            } else {
                GlanceTheme {
                    SquareWidgetContent(
                        state = state,
                        wavePhaseRad = frame.wavePhaseRad,
                        size = LocalSize.current,
                        coverBitmap = coverBitmap,
                    )
                }
            }
        }
    }
}

@Composable
private fun rememberLiveWidgetFrame(id: GlanceId): WidgetRenderFrame {
    val sessionToken = remember { Any() }
    DisposableEffect(id) {
        AndroidWidgetBridge.onSessionActive(id, sessionToken)
        onDispose {
            AndroidWidgetBridge.onSessionInactive(id, sessionToken)
        }
    }
    val persisted = currentState<WidgetPersistedState>()
    val liveFrame by AndroidWidgetBridge.renderFrameFlow.collectAsState()
    return if (liveFrame.hasLive) {
        liveFrame
    } else {
        WidgetRenderFrame(hasLive = false, state = persisted, wavePhaseRad = 0f)
    }
}

@Composable
private fun rememberWidgetCoverBitmap(
    context: Context,
    coverUrl: String?,
    targetPx: Int,
): Bitmap? {
    var bitmap by remember(coverUrl, targetPx) {
        mutableStateOf(WidgetArtworkLoader.getCached(coverUrl, targetPx))
    }
    LaunchedEffect(coverUrl, targetPx) {
        bitmap = WidgetArtworkLoader.load(context, coverUrl, targetPx)
    }
    return bitmap
}

private suspend fun currentPersistedOrCoordinator(context: Context, id: GlanceId): WidgetPersistedState {
    if (AppModel.initialized.value) {
        val live = WidgetPersistedState.fromSnapshot(NowPlayingWidgetCoordinator.snapshotFlow.value)
        if (live.hasTrack) {
            runCatching { updateAppWidgetState(context, CpWidgetStateDefinition, id) { live } }
            return live
        }
    }
    return runCatching {
        androidx.glance.appwidget.state.getAppWidgetState(context, CpWidgetStateDefinition, id)
    }.getOrDefault(WidgetPersistedState())
}

@Composable
private fun rememberWidgetWaveBitmap(
    context: Context,
    state: WidgetPersistedState,
    tokens: CpWidgetColorTokens,
    wavePhaseRad: Float,
    widthDp: Int,
    heightDp: Int,
): Bitmap {
    val wavePhase = if (state.isPlaying && !state.isBuffering) wavePhaseRad else 0f
    return remember(
        state.progressFraction,
        state.isPlaying,
        wavePhase,
        state.palette?.seedArgb,
        state.themeMode,
        state.pureBlack,
        widthDp,
        heightDp,
    ) {
        WidgetWavyProgressRenderer.render(
            context = context,
            progress = state.progressFraction,
            isPlaying = state.isPlaying,
            activeColorProvider = tokens.primary,
            trackColorProvider = tokens.onSurfaceVariant,
            widthDp = widthDp,
            heightDp = heightDp,
            wavePhaseRad = wavePhase,
        )
    }
}

@Composable
private fun BarWidgetContent(
    state: WidgetPersistedState,
    wavePhaseRad: Float,
    coverBitmap: Bitmap?,
) {
    val context = LocalContext.current
    val tokens = state.resolveColorTokens()
    val title = state.title.ifBlank { context.getString(R.string.app_name) }
    val subtitle = state.currentLyric?.takeIf { it.isNotBlank() }
        ?: state.artist.ifBlank { context.getString(R.string.widget_tap_to_open) }
    val artCorner = if (state.isPlaying) 16.dp else 12.dp
    val playCorner = if (state.isPlaying) 15.dp else 22.dp
    val waveBitmap = rememberWidgetWaveBitmap(
        context = context,
        state = state,
        tokens = tokens,
        wavePhaseRad = wavePhaseRad,
        widthDp = 280,
        heightDp = 12,
    )

    Box(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(tokens.cardBackground)
            .cornerRadius(28.dp)
            .padding(horizontal = 14.dp, vertical = 8.dp)
            .clickable(actionStartActivity<MainActivity>()),
    ) {
        Column(
            modifier = GlanceModifier.fillMaxSize(),
            verticalAlignment = Alignment.Vertical.CenterVertically,
        ) {
            Row(
                modifier = GlanceModifier.fillMaxWidth().defaultWeight(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                WidgetCoverBox(
                    bitmap = coverBitmap,
                    size = 44.dp,
                    cornerRadius = artCorner,
                    placeholderBg = tokens.innerSurface,
                    placeholderTint = tokens.onSurfaceVariant,
                )
                Spacer(GlanceModifier.width(10.dp))
                Column(
                    modifier = GlanceModifier.defaultWeight().fillMaxHeight(),
                    verticalAlignment = Alignment.Vertical.CenterVertically,
                ) {
                    Text(
                        text = title,
                        style = TextStyle(
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = tokens.onSurface,
                        ),
                        maxLines = 1,
                    )
                    Spacer(GlanceModifier.height(2.dp))
                    Text(
                        text = subtitle,
                        style = TextStyle(
                            fontSize = 12.sp,
                            color = if (!state.currentLyric.isNullOrBlank()) tokens.primary else tokens.onSurfaceVariant,
                        ),
                        maxLines = 1,
                    )
                }
                Spacer(GlanceModifier.width(8.dp))
                GlanceIconPill(
                    iconRes = R.drawable.ic_widget_skip_previous,
                    contentDescription = context.getString(R.string.widget_action_prev),
                    backgroundColor = tokens.controlBackground,
                    iconColor = tokens.controlIcon,
                    cornerRadius = 14.dp,
                    action = widgetAction(WidgetAction.SKIP_PREVIOUS),
                    modifier = GlanceModifier.size(38.dp),
                    iconSize = 20.dp,
                )
                Spacer(GlanceModifier.width(6.dp))
                GlanceIconPill(
                    iconRes = if (state.isPlaying) R.drawable.ic_widget_pause else R.drawable.ic_widget_play,
                    contentDescription = context.getString(
                        if (state.isPlaying) R.string.widget_action_pause else R.string.widget_action_play,
                    ),
                    backgroundColor = tokens.playBackground,
                    iconColor = tokens.playIcon,
                    cornerRadius = playCorner,
                    action = widgetAction(WidgetAction.TOGGLE_PLAY_PAUSE),
                    modifier = GlanceModifier.size(42.dp),
                    iconSize = 22.dp,
                )
                Spacer(GlanceModifier.width(6.dp))
                GlanceIconPill(
                    iconRes = R.drawable.ic_widget_skip_next,
                    contentDescription = context.getString(R.string.widget_action_next),
                    backgroundColor = tokens.controlBackground,
                    iconColor = tokens.controlIcon,
                    cornerRadius = 14.dp,
                    action = widgetAction(WidgetAction.SKIP_NEXT),
                    modifier = GlanceModifier.size(38.dp),
                    iconSize = 20.dp,
                )
            }
            Spacer(GlanceModifier.height(3.dp))
            Image(
                provider = ImageProvider(waveBitmap),
                contentDescription = null,
                modifier = GlanceModifier.fillMaxWidth().height(12.dp),
                contentScale = ContentScale.FillBounds,
            )
        }
    }
}

@Composable
private fun ControlCardWidgetContent(
    state: WidgetPersistedState,
    wavePhaseRad: Float,
    size: DpSize,
    coverBitmap: Bitmap?,
) {
    val context = LocalContext.current
    val tokens = state.resolveColorTokens()
    val title = state.title.ifBlank { context.getString(R.string.app_name) }
    val artist = state.artist.ifBlank { context.getString(R.string.widget_tap_to_open) }
    val lyric = state.currentLyric?.takeIf { it.isNotBlank() }
    val artCorner = if (state.isPlaying) 20.dp else 14.dp
    val playCorner = if (state.isPlaying) 16.dp else 26.dp
    val waveBitmap = rememberWidgetWaveBitmap(
        context = context,
        state = state,
        tokens = tokens,
        wavePhaseRad = wavePhaseRad,
        widthDp = 300,
        heightDp = 14,
    )

    Box(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(tokens.cardBackground)
            .cornerRadius(28.dp)
            .padding(16.dp)
            .clickable(actionStartActivity<MainActivity>()),
    ) {
        Column(
            modifier = GlanceModifier.fillMaxSize(),
            verticalAlignment = Alignment.Vertical.CenterVertically,
        ) {
            Row(
                modifier = GlanceModifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                WidgetCoverBox(
                    bitmap = coverBitmap,
                    size = 64.dp,
                    cornerRadius = artCorner,
                    placeholderBg = tokens.innerSurface,
                    placeholderTint = tokens.onSurfaceVariant,
                )
                Spacer(GlanceModifier.width(12.dp))
                Column(
                    modifier = GlanceModifier.defaultWeight(),
                    verticalAlignment = Alignment.Vertical.CenterVertically,
                ) {
                    Text(
                        text = title,
                        style = TextStyle(
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = tokens.onSurface,
                        ),
                        maxLines = 1,
                    )
                    Spacer(GlanceModifier.height(2.dp))
                    Text(
                        text = artist,
                        style = TextStyle(
                            fontSize = 12.sp,
                            color = tokens.onSurfaceVariant,
                        ),
                        maxLines = 1,
                    )
                    if (lyric != null) {
                        Spacer(GlanceModifier.height(2.dp))
                        Text(
                            text = lyric,
                            style = TextStyle(
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = tokens.primary,
                            ),
                            maxLines = 1,
                        )
                    }
                }
                Spacer(GlanceModifier.width(8.dp))
                GlanceIconPill(
                    iconRes = if (state.isFavorite) R.drawable.ic_widget_favorite else R.drawable.ic_widget_favorite_border,
                    contentDescription = context.getString(R.string.widget_action_favorite),
                    backgroundColor = if (state.isFavorite) tokens.favoriteBackground else tokens.innerSurface,
                    iconColor = if (state.isFavorite) tokens.favoriteIcon else tokens.onSurfaceVariant,
                    cornerRadius = 18.dp,
                    action = widgetAction(WidgetAction.TOGGLE_FAVORITE),
                    modifier = GlanceModifier.size(36.dp),
                    iconSize = 18.dp,
                )
            }

            Spacer(GlanceModifier.height(8.dp))

            Image(
                provider = ImageProvider(waveBitmap),
                contentDescription = null,
                modifier = GlanceModifier.fillMaxWidth().height(14.dp),
                contentScale = ContentScale.FillBounds,
            )

            Spacer(GlanceModifier.height(8.dp))

            Row(
                modifier = GlanceModifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GlanceIconPill(
                    iconRes = R.drawable.ic_widget_shuffle,
                    contentDescription = context.getString(R.string.widget_action_shuffle),
                    backgroundColor = if (state.shuffleEnabled) tokens.activePillBackground else tokens.innerSurface,
                    iconColor = if (state.shuffleEnabled) tokens.activePillIcon else tokens.onSurfaceVariant,
                    cornerRadius = if (state.shuffleEnabled) 14.dp else 20.dp,
                    action = widgetAction(WidgetAction.TOGGLE_SHUFFLE),
                    modifier = GlanceModifier.defaultWeight().height(46.dp),
                    iconSize = 18.dp,
                )
                Spacer(GlanceModifier.width(6.dp))
                GlanceIconPill(
                    iconRes = R.drawable.ic_widget_skip_previous,
                    contentDescription = context.getString(R.string.widget_action_prev),
                    backgroundColor = tokens.controlBackground,
                    iconColor = tokens.controlIcon,
                    cornerRadius = 16.dp,
                    action = widgetAction(WidgetAction.SKIP_PREVIOUS),
                    modifier = GlanceModifier.defaultWeight().height(46.dp),
                    iconSize = 22.dp,
                )
                Spacer(GlanceModifier.width(6.dp))
                GlanceIconPill(
                    iconRes = if (state.isPlaying) R.drawable.ic_widget_pause else R.drawable.ic_widget_play,
                    contentDescription = context.getString(
                        if (state.isPlaying) R.string.widget_action_pause else R.string.widget_action_play,
                    ),
                    backgroundColor = tokens.playBackground,
                    iconColor = tokens.playIcon,
                    cornerRadius = playCorner,
                    action = widgetAction(WidgetAction.TOGGLE_PLAY_PAUSE),
                    modifier = GlanceModifier.defaultWeight().height(46.dp),
                    iconSize = 24.dp,
                )
                Spacer(GlanceModifier.width(6.dp))
                GlanceIconPill(
                    iconRes = R.drawable.ic_widget_skip_next,
                    contentDescription = context.getString(R.string.widget_action_next),
                    backgroundColor = tokens.controlBackground,
                    iconColor = tokens.controlIcon,
                    cornerRadius = 16.dp,
                    action = widgetAction(WidgetAction.SKIP_NEXT),
                    modifier = GlanceModifier.defaultWeight().height(46.dp),
                    iconSize = 22.dp,
                )
                Spacer(GlanceModifier.width(6.dp))
                GlanceIconPill(
                    iconRes = if (state.repeatMode == RepeatMode.ONE) {
                        R.drawable.ic_widget_repeat_one
                    } else {
                        R.drawable.ic_widget_repeat
                    },
                    contentDescription = context.getString(R.string.widget_action_repeat),
                    backgroundColor = if (state.repeatMode != RepeatMode.OFF) {
                        tokens.activePillBackground
                    } else {
                        tokens.innerSurface
                    },
                    iconColor = if (state.repeatMode != RepeatMode.OFF) {
                        tokens.activePillIcon
                    } else {
                        tokens.onSurfaceVariant
                    },
                    cornerRadius = if (state.repeatMode != RepeatMode.OFF) 14.dp else 20.dp,
                    action = widgetAction(WidgetAction.CYCLE_REPEAT),
                    modifier = GlanceModifier.defaultWeight().height(46.dp),
                    iconSize = 18.dp,
                )
            }

            if (size.height >= 240.dp && state.queuePreview.isNotEmpty()) {
                Spacer(GlanceModifier.height(10.dp))
                Text(
                    text = context.getString(R.string.widget_up_next),
                    style = TextStyle(
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = tokens.onSurfaceVariant,
                    ),
                    maxLines = 1,
                )
                Spacer(GlanceModifier.height(4.dp))
                state.queuePreview.take(3).forEach { entry ->
                    Row(
                        modifier = GlanceModifier
                            .fillMaxWidth()
                            .cornerRadius(12.dp)
                            .background(tokens.innerSurface)
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                            .clickable(widgetAction(WidgetAction.PLAY_QUEUE_ITEM, entry.index)),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = entry.title,
                            style = TextStyle(
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = tokens.onSurface,
                            ),
                            maxLines = 1,
                            modifier = GlanceModifier.defaultWeight(),
                        )
                        Spacer(GlanceModifier.width(8.dp))
                        Text(
                            text = entry.artist,
                            style = TextStyle(
                                fontSize = 11.sp,
                                color = tokens.onSurfaceVariant,
                            ),
                            maxLines = 1,
                        )
                    }
                    Spacer(GlanceModifier.height(4.dp))
                }
            }
        }
    }
}

@Composable
private fun SquareWidgetContent(
    state: WidgetPersistedState,
    wavePhaseRad: Float,
    size: DpSize,
    coverBitmap: Bitmap?,
) {
    val context = LocalContext.current
    val tokens = state.resolveColorTokens()
    val minSide = min(size.width, size.height).coerceAtLeast(130.dp)
    val artCorner = if (state.isPlaying) 18.dp else 14.dp
    val playCorner = if (state.isPlaying) 16.dp else 28.dp
    val title = state.title.ifBlank { context.getString(R.string.app_name) }
    val subtitle = state.currentLyric?.takeIf { it.isNotBlank() }
        ?: state.artist.ifBlank { context.getString(R.string.widget_tap_to_open) }
    val waveBitmap = rememberWidgetWaveBitmap(
        context = context,
        state = state,
        tokens = tokens,
        wavePhaseRad = wavePhaseRad,
        widthDp = 180,
        heightDp = 11,
    )

    Box(
        modifier = GlanceModifier
            .fillMaxSize()
            .clickable(actionStartActivity<MainActivity>()),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = GlanceModifier
                .size(minSide)
                .background(tokens.cardBackground)
                .cornerRadius(28.dp)
                .padding(12.dp),
        ) {
            Column(modifier = GlanceModifier.fillMaxSize()) {
                Row(
                    modifier = GlanceModifier.fillMaxWidth().defaultWeight(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    WidgetCoverBox(
                        bitmap = coverBitmap,
                        size = (minSide.value * 0.38f).dp.coerceIn(48.dp, 76.dp),
                        cornerRadius = artCorner,
                        placeholderBg = tokens.innerSurface,
                        placeholderTint = tokens.onSurfaceVariant,
                        modifier = GlanceModifier.defaultWeight().fillMaxHeight(),
                    )
                    Spacer(GlanceModifier.width(6.dp))
                    GlanceIconPill(
                        iconRes = if (state.isPlaying) R.drawable.ic_widget_pause else R.drawable.ic_widget_play,
                        contentDescription = context.getString(
                            if (state.isPlaying) R.string.widget_action_pause else R.string.widget_action_play,
                        ),
                        backgroundColor = tokens.playBackground,
                        iconColor = tokens.playIcon,
                        cornerRadius = playCorner,
                        action = widgetAction(WidgetAction.TOGGLE_PLAY_PAUSE),
                        modifier = GlanceModifier.defaultWeight().fillMaxHeight(),
                        iconSize = 26.dp,
                    )
                }

                Spacer(GlanceModifier.height(6.dp))

                Text(
                    text = title,
                    style = TextStyle(
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = tokens.onSurface,
                    ),
                    maxLines = 1,
                )
                Text(
                    text = subtitle,
                    style = TextStyle(
                        fontSize = 11.sp,
                        color = if (!state.currentLyric.isNullOrBlank()) tokens.primary else tokens.onSurfaceVariant,
                    ),
                    maxLines = 1,
                )

                Spacer(GlanceModifier.height(3.dp))

                Image(
                    provider = ImageProvider(waveBitmap),
                    contentDescription = null,
                    modifier = GlanceModifier.fillMaxWidth().height(11.dp),
                    contentScale = ContentScale.FillBounds,
                )

                Spacer(GlanceModifier.height(5.dp))

                Row(
                    modifier = GlanceModifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    GlanceIconPill(
                        iconRes = R.drawable.ic_widget_skip_previous,
                        contentDescription = context.getString(R.string.widget_action_prev),
                        backgroundColor = tokens.controlBackground,
                        iconColor = tokens.controlIcon,
                        cornerRadius = 14.dp,
                        action = widgetAction(WidgetAction.SKIP_PREVIOUS),
                        modifier = GlanceModifier.defaultWeight().height(34.dp),
                        iconSize = 18.dp,
                    )
                    Spacer(GlanceModifier.width(6.dp))
                    GlanceIconPill(
                        iconRes = R.drawable.ic_widget_skip_next,
                        contentDescription = context.getString(R.string.widget_action_next),
                        backgroundColor = tokens.controlBackground,
                        iconColor = tokens.controlIcon,
                        cornerRadius = 14.dp,
                        action = widgetAction(WidgetAction.SKIP_NEXT),
                        modifier = GlanceModifier.defaultWeight().height(34.dp),
                        iconSize = 18.dp,
                    )
                }
            }
        }
    }
}

@Composable
private fun WidgetCoverBox(
    bitmap: Bitmap?,
    size: Dp,
    cornerRadius: Dp,
    placeholderBg: ColorProvider,
    placeholderTint: ColorProvider,
    modifier: GlanceModifier = GlanceModifier.size(size),
) {
    if (bitmap != null && !bitmap.isRecycled) {
        Image(
            provider = ImageProvider(bitmap),
            contentDescription = LocalContext.current.getString(R.string.widget_album_art),
            modifier = modifier.cornerRadius(cornerRadius),
            contentScale = ContentScale.Crop,
        )
    } else {
        Box(
            modifier = modifier
                .background(placeholderBg)
                .cornerRadius(cornerRadius),
            contentAlignment = Alignment.Center,
        ) {
            Image(
                provider = ImageProvider(R.drawable.ic_widget_music_note),
                contentDescription = LocalContext.current.getString(R.string.widget_album_art),
                modifier = GlanceModifier.size(22.dp),
                colorFilter = ColorFilter.tint(placeholderTint),
            )
        }
    }
}

@Composable
private fun GlanceIconPill(
    iconRes: Int,
    contentDescription: String,
    backgroundColor: ColorProvider,
    iconColor: ColorProvider,
    cornerRadius: Dp,
    action: androidx.glance.action.Action,
    modifier: GlanceModifier,
    iconSize: Dp = 20.dp,
) {
    Box(
        modifier = modifier
            .background(backgroundColor)
            .cornerRadius(cornerRadius)
            .clickable(action),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            provider = ImageProvider(iconRes),
            contentDescription = contentDescription,
            modifier = GlanceModifier.size(iconSize),
            colorFilter = ColorFilter.tint(iconColor),
        )
    }
}

private fun widgetAction(action: WidgetAction, queueIndex: Int = -1) = actionRunCallback<CpWidgetActionCallback>(
    actionParametersOf(
        WidgetActionKeys.ACTION to action.name,
        WidgetActionKeys.QUEUE_INDEX to queueIndex,
    ),
)
