package cp.player.app.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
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
import kotlinx.coroutines.launch

/**
 * Android 端 M3 Expressive 桌面小组件集合（4×1 悬浮条 / 4×2 播控卡 / 2×2 封面方格）。
 */
object AndroidWidgetBridge : PlatformWidgetHost.Sink {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Volatile
    private var appContext: Context? = null

    fun install(context: Context) {
        appContext = context.applicationContext
        PlatformWidgetHost.registerSink(this)
        WidgetPlatformControl.registerAndroidPinHandler { preset ->
            val ctx = appContext ?: return@registerAndroidPinHandler false
            requestPin(ctx, preset)
        }
    }

    override fun onSnapshot(snapshot: WidgetPlaybackSnapshot) {
        val ctx = appContext ?: return
        scope.launch {
            pushToAllWidgets(ctx, WidgetPersistedState.fromSnapshot(snapshot))
        }
    }

    override fun onRequestRefresh() {
        val ctx = appContext ?: return
        scope.launch {
            refreshAll(ctx)
        }
    }

    suspend fun refreshAll(context: Context) {
        val state = if (AppModel.initialized.value) {
            WidgetPersistedState.fromSnapshot(NowPlayingWidgetCoordinator.snapshotFlow.value)
        } else {
            null
        }
        if (state != null) {
            pushToAllWidgets(context, state)
        } else {
            updateAllInstances(context)
        }
    }

    private suspend fun pushToAllWidgets(context: Context, state: WidgetPersistedState) {
        val manager = GlanceAppWidgetManager(context)
        val barIds = manager.getGlanceIds(CpBarWidget4x1::class.java)
        val cardIds = manager.getGlanceIds(CpControlWidget4x2::class.java)
        val squareIds = manager.getGlanceIds(CpSquareWidget2x2::class.java)
        if (barIds.isEmpty() && cardIds.isEmpty() && squareIds.isEmpty()) return

        barIds.forEach { id ->
            runCatching {
                updateAppWidgetState(context, CpWidgetStateDefinition, id) { state }
                CpBarWidget4x1().update(context, id)
            }
        }
        cardIds.forEach { id ->
            runCatching {
                updateAppWidgetState(context, CpWidgetStateDefinition, id) { state }
                CpControlWidget4x2().update(context, id)
            }
        }
        squareIds.forEach { id ->
            runCatching {
                updateAppWidgetState(context, CpWidgetStateDefinition, id) { state }
                CpSquareWidget2x2().update(context, id)
            }
        }
    }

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

class CpBarWidget4x1Receiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = CpBarWidget4x1()
}

class CpControlWidget4x2Receiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = CpControlWidget4x2()
}

class CpSquareWidget2x2Receiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = CpSquareWidget2x2()
}

class CpBarWidget4x1 : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact
    override val stateDefinition = CpWidgetStateDefinition

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val initial = currentPersistedOrCoordinator(context, id)
        val coverBitmap = WidgetArtworkLoader.load(context, initial.coverUrl, targetPx = 192)
        provideContent {
            val state = currentState<WidgetPersistedState>()
            val providers = remember(state.palette) { state.palette?.toGlanceColorProviders() }
            if (providers != null) {
                GlanceTheme(colors = providers) {
                    BarWidgetContent(state = state, coverBitmap = coverBitmap)
                }
            } else {
                GlanceTheme {
                    BarWidgetContent(state = state, coverBitmap = coverBitmap)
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
        val coverBitmap = WidgetArtworkLoader.load(context, initial.coverUrl, targetPx = 256)
        provideContent {
            val state = currentState<WidgetPersistedState>()
            val providers = remember(state.palette) { state.palette?.toGlanceColorProviders() }
            if (providers != null) {
                GlanceTheme(colors = providers) {
                    ControlCardWidgetContent(state = state, size = LocalSize.current, coverBitmap = coverBitmap)
                }
            } else {
                GlanceTheme {
                    ControlCardWidgetContent(state = state, size = LocalSize.current, coverBitmap = coverBitmap)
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
        val coverBitmap = WidgetArtworkLoader.load(context, initial.coverUrl, targetPx = 256)
        provideContent {
            val state = currentState<WidgetPersistedState>()
            val providers = remember(state.palette) { state.palette?.toGlanceColorProviders() }
            if (providers != null) {
                GlanceTheme(colors = providers) {
                    SquareWidgetContent(state = state, size = LocalSize.current, coverBitmap = coverBitmap)
                }
            } else {
                GlanceTheme {
                    SquareWidgetContent(state = state, size = LocalSize.current, coverBitmap = coverBitmap)
                }
            }
        }
    }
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
private fun BarWidgetContent(
    state: WidgetPersistedState,
    coverBitmap: Bitmap?,
) {
    val context = LocalContext.current
    val tokens = state.resolveColorTokens()
    val title = state.title.ifBlank { context.getString(R.string.app_name) }
    val subtitle = state.currentLyric?.takeIf { it.isNotBlank() }
        ?: state.artist.ifBlank { context.getString(R.string.widget_tap_to_open) }
    val artCorner = if (state.isPlaying) 16.dp else 12.dp
    val playCorner = if (state.isPlaying) 15.dp else 22.dp

    val waveBitmap = remember(
        state.progressFraction,
        state.isPlaying,
        state.palette?.seedArgb,
        state.themeMode,
    ) {
        WidgetWavyProgressRenderer.render(
            context = context,
            progress = state.progressFraction,
            isPlaying = state.isPlaying,
            activeColorProvider = tokens.primary,
            trackColorProvider = tokens.onSurfaceVariant,
            widthDp = 280,
            heightDp = 10,
        )
    }

    Box(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(tokens.cardBackground)
            .cornerRadius(28.dp)
            .padding(horizontal = 14.dp, vertical = 10.dp)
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
                    size = 46.dp,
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
            Spacer(GlanceModifier.height(4.dp))
            Image(
                provider = ImageProvider(waveBitmap),
                contentDescription = null,
                modifier = GlanceModifier.fillMaxWidth().height(8.dp),
                contentScale = ContentScale.FillBounds,
            )
        }
    }
}

@Composable
private fun ControlCardWidgetContent(
    state: WidgetPersistedState,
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

    val waveBitmap = remember(
        state.progressFraction,
        state.isPlaying,
        state.palette?.seedArgb,
        state.themeMode,
    ) {
        WidgetWavyProgressRenderer.render(
            context = context,
            progress = state.progressFraction,
            isPlaying = state.isPlaying,
            activeColorProvider = tokens.primary,
            trackColorProvider = tokens.onSurfaceVariant,
            widthDp = 300,
            heightDp = 14,
        )
    }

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

            Spacer(GlanceModifier.height(10.dp))

            Image(
                provider = ImageProvider(waveBitmap),
                contentDescription = null,
                modifier = GlanceModifier.fillMaxWidth().height(12.dp),
                contentScale = ContentScale.FillBounds,
            )

            Spacer(GlanceModifier.height(10.dp))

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

    val waveBitmap = remember(
        state.progressFraction,
        state.isPlaying,
        state.palette?.seedArgb,
        state.themeMode,
    ) {
        WidgetWavyProgressRenderer.render(
            context = context,
            progress = state.progressFraction,
            isPlaying = state.isPlaying,
            activeColorProvider = tokens.primary,
            trackColorProvider = tokens.onSurfaceVariant,
            widthDp = 180,
            heightDp = 10,
        )
    }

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

                Spacer(GlanceModifier.height(4.dp))

                Image(
                    provider = ImageProvider(waveBitmap),
                    contentDescription = null,
                    modifier = GlanceModifier.fillMaxWidth().height(8.dp),
                    contentScale = ContentScale.FillBounds,
                )

                Spacer(GlanceModifier.height(6.dp))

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
