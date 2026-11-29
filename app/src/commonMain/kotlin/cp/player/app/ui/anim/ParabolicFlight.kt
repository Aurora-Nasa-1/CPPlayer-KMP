package cp.player.app.ui.anim

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 抛物线动作反馈。
 *
 * 歌曲播放 / 左右滑动入队 / 更多菜单里的入队与下一首，不再走封面共享元素的直线飞行，
 * 而是让**封面本身**沿二次贝塞尔抛物线快速飞向 MiniPlayer，并在途中把圆角从列表封面的
 * 12dp 平滑 morph 到目标槽位圆角。
 *
 * 起点规则：
 * - 主列表 SongItem：封面 `onGloballyPositioned` 直接上报 `boundsInRoot()`，以**行实例**
 *   为 key 注册（同曲多行互不覆盖，某行离屏也不会删掉别人的起点）；
 * - 弹层内动作：ModalBottomSheet 是独立 Popup window，内部控件坐标不能跨 window 用，
 *   由调用方显式走 [launchFromSheet] 取宿主底部中央。
 *
 * ⚠️ 没有有效起点时**不播动画**，绝不用 (0,0) 或屏幕某个角兜底 —— 那正是历史 bug。
 */
object ParabolicFlight {

    enum class Kind { PLAY, PLAY_NEXT, ADD_TO_QUEUE }

    internal data class Flight(
        val id: Long,
        val kind: Kind,
        val coverUrl: String?,
        /** 起点矩形（根/窗口坐标）。弹层内触发时为 null，由宿主用底部中央坐标。 */
        val from: Rect?,
        val fromCorner: Dp,
    )

    private var idCounter = 0L
    private val _active = mutableStateOf<Flight?>(null)
    internal val active: State<Flight?> get() = _active

    internal data class Spot(val rect: Rect, val corner: Dp)

    /** 行实例 key → 起点。用行实例而非 trackId，避免同一首歌在多个列表互相覆盖。 */
    private val sourceRects = HashMap<String, Spot>()

    /** trackId → 最近注册的行实例 key，供 `CoverFlight.play(trackId)` 之类入口反查。 */
    private val trackSources = HashMap<String, String>()

    /**
     * 由 SongItem 在封面布局回调里登记矩形起点。
     * @param sourceKey 行实例唯一 key（不是 trackId）
     */
    fun registerSource(sourceKey: String, trackId: String, rect: Rect, corner: Dp) {
        sourceRects[sourceKey] = Spot(rect, corner)
        trackSources[trackId] = sourceKey
    }

    /** 只移除自己那一行，绝不牵连同一首歌的其他行。 */
    fun unregisterSource(sourceKey: String, trackId: String) {
        sourceRects.remove(sourceKey)
        if (trackSources[trackId] == sourceKey) trackSources.remove(trackId)
    }

    private fun spotFor(trackId: String): Spot? =
        trackSources[trackId]?.let { sourceRects[it] }

    /** 歌曲播放：起点是刚被点击的那一行封面，封面本身动。 */
    fun play(trackId: String, coverUrl: String?) =
        launchForTrack(trackId, Kind.PLAY, coverUrl)

    fun playNext(trackId: String, coverUrl: String?) =
        launchForTrack(trackId, Kind.PLAY_NEXT, coverUrl)

    fun addToQueue(trackId: String, coverUrl: String?) =
        launchForTrack(trackId, Kind.ADD_TO_QUEUE, coverUrl)

    private fun launchForTrack(trackId: String, kind: Kind, coverUrl: String?) {
        val spot = spotFor(trackId) ?: return
        launchSpot(spot, kind, coverUrl)
    }

    /** 按行实例 key 精确起飞，用于 SongItem 左滑（彻底绕开 trackId 反查的歧义）。 */
    fun playNextBySource(sourceKey: String, coverUrl: String?) =
        sourceRects[sourceKey]?.let { launchSpot(it, Kind.PLAY_NEXT, coverUrl) } ?: Unit

    fun addToQueueBySource(sourceKey: String, coverUrl: String?) =
        sourceRects[sourceKey]?.let { launchSpot(it, Kind.ADD_TO_QUEUE, coverUrl) } ?: Unit

    private fun launchSpot(spot: Spot, kind: Kind, coverUrl: String?) {
        if (spot.rect.width <= 1f || spot.rect.height <= 1f) return
        _active.value = Flight(++idCounter, kind, coverUrl, spot.rect, spot.corner)
    }

    /**
     * 弹层内动作（下一首 / 添加到队列）专用：起点取宿主底部中央，对应抽屉的拖拽横条位置。
     * 这样无需跨 window 做坐标换算，也不会从屏幕左上角误飞。
     */
    fun launchFromSheet(kind: Kind, coverUrl: String? = null) {
        _active.value = Flight(++idCounter, kind, coverUrl, null, 12.dp)
    }

    internal fun finish(id: Long) {
        if (_active.value?.id == id) _active.value = null
    }

    internal fun cancel() {
        _active.value = null
    }
}

/** 顶层宿主：与 [CoverFlightHost] 一起挂在 App 根，覆盖页面与 MiniPlayer。 */
@Composable
fun ParabolicFlightHost(modifier: Modifier = Modifier) {
    DisposableEffect(Unit) { onDispose { ParabolicFlight.cancel() } }
    val flight = ParabolicFlight.active.value
    var hostCoordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    Box(
        modifier = modifier
            .fillMaxSize()
            .onGloballyPositioned { hostCoordinates = it },
    ) {
        if (flight != null) {
            key(flight.id) {
                ParabolicRenderer(flight, hostCoordinates)
            }
        }
    }
}

@Composable
private fun ParabolicRenderer(
    flight: ParabolicFlight.Flight,
    hostCoordinates: LayoutCoordinates?,
) {
    val density = LocalDensity.current
    // 触屏反馈要快：整段飞行 420ms；最后 32% 逐渐淡出，封面在接近 MiniPlayer 时自然消失。
    val flightDuration = 420
    val progress = remember(flight.id) { Animatable(0f) }

    LaunchedEffect(flight.id) {
        progress.animateTo(1f, tween(flightDuration, easing = FastOutSlowInEasing))
        ParabolicFlight.finish(flight.id)
    }

    val hostPos = hostCoordinates?.positionInRoot() ?: Offset.Zero
    val hostSize = hostCoordinates?.size
    // 只有弹层触发（from == null）才用宿主底部中央；主列表起点必须来自 SongItem 上报的矩形。
    // 矩形无效时直接不渲染，绝不用 (0,0) 或宿主某个角兜底。
    val from = flight.from?.takeIf { it.width > 1f && it.height > 1f }
        ?: run {
            val sheetStartOffset = with(density) { 200.dp.toPx() }
            val w = hostSize?.width?.toFloat() ?: with(density) { 400.dp.toPx() }
            val h = hostSize?.height?.toFloat() ?: with(density) { 800.dp.toPx() }
            val sheetCenter = Offset(w / 2f, h - sheetStartOffset)
            val side = with(density) { 52.dp.toPx() }
            Rect(
                left = sheetCenter.x - side / 2f + hostPos.x,
                top = sheetCenter.y - side / 2f + hostPos.y,
                right = sheetCenter.x + side / 2f + hostPos.x,
                bottom = sheetCenter.y + side / 2f + hostPos.y,
            )
        }
    val start = Offset(from.center.x - hostPos.x, from.center.y - hostPos.y)
    // MiniPlayer 封面槽位注册过就飞向它，同时借用它的尺寸与圆角做 morph。
    val targetSpot = CoverFlight.peekTarget(CoverFlight.TARGET_MINI)
    val end = if (targetSpot != null) {
        Offset(
            targetSpot.rect.center.x - hostPos.x,
            targetSpot.rect.center.y - hostPos.y,
        )
    } else {
        Offset(
            start.x + with(density) { 72.dp.toPx() },
            start.y - with(density) { 110.dp.toPx() },
        )
    }
    val arcPx = with(density) { 96.dp.toPx() }
    val control = Offset(
        (start.x + end.x) / 2f,
        minOf(start.y, end.y) - arcPx,
    )

    fun pointAt(t: Float): Offset {
        val u = 1f - t
        return Offset(
            u * u * start.x + 2f * u * t * control.x + t * t * end.x,
            u * u * start.y + 2f * u * t * control.y + t * t * end.y,
        )
    }

    val p = progress.value.coerceIn(0f, 1f)
    // 末段渐隐：p=0.68 起线性淡到 0，落位时封面已消失，不再叠在 MiniPlayer 上。
    val fadeStart = 0.68f
    val alpha = if (p <= fadeStart) 1f else (1f - (p - fadeStart) / (1f - fadeStart)).coerceIn(0f, 1f)
    val center = pointAt(p)

    // 尺寸 / 圆角按进度插值，避免过冲时形状反算。
    val toWidth = targetSpot?.rect?.width ?: from.width
    val toHeight = targetSpot?.rect?.height ?: from.height
    val width = lerpFloat(from.width, toWidth, p)
    val height = lerpFloat(from.height, toHeight, p)
    val fromCornerPx = with(density) { flight.fromCorner.toPx() }
    val toCornerPx = targetSpot?.corner?.let { with(density) { it.toPx() } }
        ?: min(from.width, from.height) / 2f
    val cornerPx = lerpFloat(fromCornerPx, toCornerPx, p)
    val cornerDp = with(density) { cornerPx.toDp() }

    val icon = when (flight.kind) {
        ParabolicFlight.Kind.PLAY -> Icons.Filled.PlayArrow
        ParabolicFlight.Kind.PLAY_NEXT -> Icons.Filled.SkipNext
        ParabolicFlight.Kind.ADD_TO_QUEUE -> Icons.AutoMirrored.Filled.QueueMusic
    }
    val badgeColor = when (flight.kind) {
        ParabolicFlight.Kind.ADD_TO_QUEUE -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.primary
    }
    val badgeContentColor = when (flight.kind) {
        ParabolicFlight.Kind.ADD_TO_QUEUE -> MaterialTheme.colorScheme.onTertiary
        else -> MaterialTheme.colorScheme.onPrimary
    }

    // 拖尾：几个更晚出现、更小更淡的圆点沿同一条抛物线跟随。
    for (index in 1..4) {
        val tailProgress = p - index * 0.045f
        if (tailProgress > 0f) {
            val tail = pointAt(tailProgress)
            val tailSize = (5 - index).dp
            val tailPx = with(density) { tailSize.toPx() }
            Box(
                Modifier
                    .offset {
                        IntOffset(
                            (tail.x - tailPx / 2f).roundToInt(),
                            (tail.y - tailPx / 2f).roundToInt(),
                        )
                    }
                    .size(tailSize)
                    .background(
                        badgeColor.copy(alpha = (0.32f - index * 0.06f) * alpha),
                        CircleShape,
                    ),
            )
        }
    }

    Box(
        Modifier
            .size(with(density) { width.toDp() }, with(density) { height.toDp() })
            .offset {
                IntOffset(
                    (center.x - width / 2f).roundToInt(),
                    (center.y - height / 2f).roundToInt(),
                )
            }
            .graphicsLayer {
                this.alpha = alpha
                shape = RoundedCornerShape(cornerDp)
                clip = true
                shadowElevation = with(density) { 10.dp.toPx() }
            }
            .background(MaterialTheme.colorScheme.secondaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        if (!flight.coverUrl.isNullOrBlank()) {
            AsyncImage(
                model = cp.player.app.ui.util.rememberCoverImageRequest(flight.coverUrl, targetPx = 256),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        }
        // 右下角小动作徽标：封面仍是主角，但要看得出是「下一首 / 入队 / 播放」。
        Box(
            Modifier
                .align(Alignment.BottomEnd)
                .padding(4.dp)
                .size(20.dp)
                .background(badgeColor, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = badgeContentColor,
                modifier = Modifier.size(12.dp),
            )
        }
    }
}

private fun lerpFloat(a: Float, b: Float, f: Float): Float = a + (b - a) * f
