package cp.player.app.presentation.navigation

import cp.player.core.util.SettingsStorage
import cp.player.core.util.currentTimeMillis
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlin.math.abs

/**
 * 离开页面时的行为信号，供返回意图预测器判断用户离开的目的。
 */
enum class ExitReason {
    /** 点击页内条目进入下一级详情页 */
    NAVIGATED_FORWARD,

    /** 点击播放或展开全屏播放页 */
    OPENED_PLAYER,

    /** 切换底部/侧栏 Tab 或桌面端覆盖面板 */
    SWITCHED_TAB_OR_PANE,

    /** 被其他页面覆盖或退出当前组合 */
    BACKGROUNDED,
}

/**
 * 回到页面时的导航方式。
 */
enum class ReturnMode {
    /** 通过返回键、出栈、前进或切回已保留的 Tab/面板回到该页 */
    POP,

    /** 通过新的 push 重新打开同语义路由（例如从首页再次点进同一长歌单） */
    REENTER,

    /** 用户主动点击当前已激活的 Tab 或执行 popToRoot */
    ACTIVE_TAB_TAP,
}

/**
 * 离开页面时正在播放的队列上下文，用于判断返回后是否应追随播放进度。
 */
data class PlaybackExitContext(
    val queueSourceKey: String?,
    val trackId: String?,
    val trackIndex: Int,
)

/**
 * 页面的语义位置快照。
 *
 * 与 Compose 具体状态对象（`LazyListState` / `ScrollState`）解耦，同时记录业务键、
 * 上下邻接键、索引、像素与相对视口比例，用于语义重定位与跨布局迁移。
 */
data class PageAnchorSnapshot(
    val routeKey: String,
    val subKey: String = "",
    val anchorKey: String? = null,
    val prevNeighborKey: String? = null,
    val nextNeighborKey: String? = null,
    val index: Int = 0,
    val offsetPx: Int = 0,
    val scrollValuePx: Int = 0,
    val viewportFraction: Float = 0f,
    val sectionId: String? = null,
    val focusedItemKey: String? = null,
    val totalItemCount: Int = 0,
    val exitReason: ExitReason = ExitReason.BACKGROUNDED,
    val playbackContext: PlaybackExitContext? = null,
    val sourceGen: Long = 0L,
    val accountGen: Long = 0L,
    val savedAtMs: Long = 0L,
    val userScrolled: Boolean = false,
) {
    val storageKey: String
        get() = if (subKey.isBlank()) routeKey else "$routeKey#$subKey"
}

/**
 * 回到页面时的实时上下文，输入给 [ReturnIntentPredictor]。
 */
data class ReturnContext(
    val mode: ReturnMode,
    val smartPredictionEnabled: Boolean = true,
    val currentSourceGen: Long = 0L,
    val currentAccountGen: Long = 0L,
    val nowMs: Long = currentTimeMillis(),
    val currentQueueSourceKey: String? = null,
    val currentPlayingTrackId: String? = null,
    val currentPlayingTrackIndex: Int = -1,
    val currentItemKeys: List<String> = emptyList(),
    val currentItemCount: Int = 0,
    val isFeedLikePage: Boolean = false,
    val suppressAutoFocusOnPop: Boolean = true,
)

/**
 * 返回页面后应执行的具体恢复策略。
 */
sealed interface ReturnStrategy {
    /** 停在顶部（首次进入、主动复位或旧位置已失效） */
    data object StayAtTop : ReturnStrategy

    /** 按语义锚点恢复到上次浏览位置 */
    data class RestoreAnchor(
        val targetIndex: Int,
        val offsetPx: Int,
        val scrollValuePx: Int,
        val anchorKey: String?,
        val sectionId: String?,
        val viewportFraction: Float,
        val highlightKey: String?,
        val suppressKeyboardFocus: Boolean,
        val jumpToPlayingTrackId: String? = null,
        val jumpToPlayingIndex: Int? = null,
        val reconciledFromDeletion: Boolean = false,
    ) : ReturnStrategy

    /** 追随同一来源的当前播放曲目（例如从播放页切歌后返回） */
    data class FollowPlayback(
        val targetIndex: Int,
        val trackId: String,
        val highlight: Boolean,
    ) : ReturnStrategy

    /** 重新进入同语义长列表时，停在顶部并提供不打断的一键续看胶囊（选项 A） */
    data class OfferResumePill(
        val targetIndex: Int,
        val offsetPx: Int,
        val scrollValuePx: Int,
        val anchorKey: String?,
        val sectionId: String?,
        val viewportFraction: Float,
        /** 续看位置的名次提示；为 0 表示名次无意义，UI 退化为通用文案 */
        val displayPositionHint: Int,
        /** 当前歌单内含正在播放曲目时，优先提供「定位到正在播放」入口 */
        val jumpToPlayingTrackId: String? = null,
        val jumpToPlayingIndex: Int? = null,
    ) : ReturnStrategy
}

/**
 * 返回意图预测器（纯 Kotlin、无 UI 依赖、无网络调用）。
 *
 * 综合离开原因、播放队列变化、列表增删、账号/音源代际与导航方式，
 * 决策返回页面后最符合直觉的落点与提示方式。
 */
object ReturnIntentPredictor {
    internal const val FEED_STALE_RESET_MS = 30L * 60L * 1000L
    internal const val REENTER_MEMORY_MAX_MS = 24L * 60L * 60L * 1000L
    internal const val NEARBY_PLAYBACK_WINDOW = 12
    internal const val REENTER_MIN_INDEX = 4
    internal const val REENTER_MIN_SCROLL_PX = 360
    internal const val REENTER_MIN_FRACTION = 0.12f

    /** 正在播放曲目与续看位置相距不足该行数时，跳转提示没有意义 */
    internal const val PLAYING_JUMP_MIN_DISTANCE = 4

    private data class ResolvedPosition(
        val targetIndex: Int,
        val offsetPx: Int,
        val matchedKey: String?,
        val reconciledFromDeletion: Boolean,
    )

    fun predict(
        snapshot: PageAnchorSnapshot?,
        ctx: ReturnContext,
    ): ReturnStrategy {
        if (snapshot == null) return ReturnStrategy.StayAtTop
        if (ctx.currentSourceGen != snapshot.sourceGen || ctx.currentAccountGen != snapshot.accountGen) {
            return ReturnStrategy.StayAtTop
        }
        if (ctx.mode == ReturnMode.ACTIVE_TAB_TAP) {
            return ReturnStrategy.StayAtTop
        }

        if (ctx.isFeedLikePage &&
            (ctx.nowMs - snapshot.savedAtMs) > FEED_STALE_RESET_MS &&
            snapshot.index <= 1 &&
            snapshot.scrollValuePx < 240 &&
            snapshot.viewportFraction < 0.08f
        ) {
            return ReturnStrategy.StayAtTop
        }

        val resolved = resolvePosition(snapshot, ctx)

        if (ctx.mode == ReturnMode.REENTER) {
            if (!ctx.smartPredictionEnabled) return ReturnStrategy.StayAtTop
            val ageMs = ctx.nowMs - snapshot.savedAtMs
            if (ageMs < 0L || ageMs > REENTER_MEMORY_MAX_MS) return ReturnStrategy.StayAtTop
            val hasMeaningfulDepth = snapshot.userScrolled && (
                resolved.targetIndex >= REENTER_MIN_INDEX ||
                    snapshot.scrollValuePx >= REENTER_MIN_SCROLL_PX ||
                    snapshot.viewportFraction >= REENTER_MIN_FRACTION
                )
            if (!hasMeaningfulDepth) return ReturnStrategy.StayAtTop
            // 当前歌单里就有正在播放的曲目时，把入口优先让给「定位到正在播放」；
            // 两者相距很近时继续用续看提示，避免给出无意义的跳转。
            val jump = playingJump(ctx, resolved.targetIndex)
            return ReturnStrategy.OfferResumePill(
                targetIndex = resolved.targetIndex,
                offsetPx = resolved.offsetPx,
                scrollValuePx = snapshot.scrollValuePx,
                anchorKey = resolved.matchedKey,
                sectionId = snapshot.sectionId,
                viewportFraction = snapshot.viewportFraction,
                displayPositionHint = resumePositionHint(resolved),
                jumpToPlayingTrackId = jump?.first,
                jumpToPlayingIndex = jump?.second,
            )
        }

        // ReturnMode.POP
        if (ctx.smartPredictionEnabled) {
            val pb = snapshot.playbackContext
            val sameSource = pb != null &&
                !pb.queueSourceKey.isNullOrBlank() &&
                pb.queueSourceKey == ctx.currentQueueSourceKey
            val playingId = ctx.currentPlayingTrackId
            val trackChanged = sameSource && !playingId.isNullOrBlank() && playingId != pb?.trackId
            if (trackChanged && playingId != null) {
                val playingIdx = if (ctx.currentItemKeys.isNotEmpty()) {
                    ctx.currentItemKeys.indexOf(playingId)
                } else {
                    ctx.currentPlayingTrackIndex
                }
                if (playingIdx >= 0) {
                    val wasNearPlaying = pb != null &&
                        pb.trackIndex >= 0 &&
                        abs(snapshot.index - pb.trackIndex) <= NEARBY_PLAYBACK_WINDOW
                    val clickedOldPlaying = pb != null &&
                        snapshot.focusedItemKey != null &&
                        snapshot.focusedItemKey == pb.trackId
                    if (snapshot.exitReason == ExitReason.OPENED_PLAYER || wasNearPlaying || clickedOldPlaying) {
                        return ReturnStrategy.FollowPlayback(
                            targetIndex = playingIdx,
                            trackId = playingId,
                            highlight = true,
                        )
                    }
                    val jumpFarEnough = abs(playingIdx - resolved.targetIndex) >= PLAYING_JUMP_MIN_DISTANCE
                    return ReturnStrategy.RestoreAnchor(
                        targetIndex = resolved.targetIndex,
                        offsetPx = resolved.offsetPx,
                        scrollValuePx = snapshot.scrollValuePx,
                        anchorKey = resolved.matchedKey,
                        sectionId = snapshot.sectionId,
                        viewportFraction = snapshot.viewportFraction,
                        highlightKey = computeHighlightKey(snapshot, ctx),
                        suppressKeyboardFocus = ctx.suppressAutoFocusOnPop,
                        jumpToPlayingTrackId = playingId.takeIf { jumpFarEnough },
                        jumpToPlayingIndex = playingIdx.takeIf { jumpFarEnough },
                        reconciledFromDeletion = resolved.reconciledFromDeletion,
                    )
                }
            }
        }

        // 即使没有切歌，只要当前歌单里就有正在播放的曲目，也优先给出跳转入口。
        val jump = playingJump(ctx, resolved.targetIndex)
        return ReturnStrategy.RestoreAnchor(
            targetIndex = resolved.targetIndex,
            offsetPx = resolved.offsetPx,
            scrollValuePx = snapshot.scrollValuePx,
            anchorKey = resolved.matchedKey,
            sectionId = snapshot.sectionId,
            viewportFraction = snapshot.viewportFraction,
            highlightKey = computeHighlightKey(snapshot, ctx),
            suppressKeyboardFocus = ctx.suppressAutoFocusOnPop,
            jumpToPlayingTrackId = jump?.first,
            jumpToPlayingIndex = jump?.second,
            reconciledFromDeletion = resolved.reconciledFromDeletion,
        )
    }

    /**
     * 当前列表包含正在播放的曲目、且与目标落点相距足够远时，返回跳转参数。
     * 仅在 [ReturnContext.currentItemKeys] 中确认真实成员关系，避免误用队列下标。
     */
    private fun playingJump(ctx: ReturnContext, restoreIndex: Int): Pair<String, Int>? {
        if (!ctx.smartPredictionEnabled) return null
        val playingId = ctx.currentPlayingTrackId?.takeIf { it.isNotBlank() } ?: return null
        if (ctx.currentItemKeys.isEmpty()) return null
        val playingIdx = ctx.currentItemKeys.indexOf(playingId)
        if (playingIdx < 0) return null
        if (abs(playingIdx - restoreIndex) < PLAYING_JUMP_MIN_DISTANCE) return null
        return playingId to playingIdx
    }

    private fun resumePositionHint(resolved: ResolvedPosition): Int =
        // 深度主要来自页头滚动而非条目索引时，具体名次没有意义，交给 UI 的通用文案。
        if (resolved.targetIndex >= 2) resolved.targetIndex + 1 else 0

    private fun computeHighlightKey(snapshot: PageAnchorSnapshot, ctx: ReturnContext): String? {
        if (!ctx.smartPredictionEnabled) return null
        if (snapshot.exitReason != ExitReason.NAVIGATED_FORWARD) return null
        val target = snapshot.focusedItemKey ?: return null
        return if (ctx.currentItemKeys.isEmpty() || target in ctx.currentItemKeys) target else null
    }

    private fun resolvePosition(
        snapshot: PageAnchorSnapshot,
        ctx: ReturnContext,
    ): ResolvedPosition {
        val keys = ctx.currentItemKeys
        if (keys.isNotEmpty()) {
            snapshot.anchorKey?.let { key ->
                val idx = keys.indexOf(key)
                if (idx >= 0) {
                    return ResolvedPosition(idx, snapshot.offsetPx, key, reconciledFromDeletion = false)
                }
            }
            snapshot.nextNeighborKey?.let { key ->
                val idx = keys.indexOf(key)
                if (idx >= 0) {
                    return ResolvedPosition(idx, 0, key, reconciledFromDeletion = true)
                }
            }
            snapshot.prevNeighborKey?.let { key ->
                val idx = keys.indexOf(key)
                if (idx >= 0) {
                    return ResolvedPosition(idx, 0, key, reconciledFromDeletion = true)
                }
            }
            if (snapshot.anchorKey == null && snapshot.sectionId != null) {
                val secIdx = keys.indexOf(snapshot.sectionId)
                if (secIdx >= 0) {
                    return ResolvedPosition(secIdx, 0, snapshot.sectionId, reconciledFromDeletion = false)
                }
            }
        }
        val count = if (ctx.currentItemCount > 0) ctx.currentItemCount else keys.size
        val mappedFromFraction = if (
            snapshot.index == 0 &&
            snapshot.scrollValuePx > 0 &&
            snapshot.viewportFraction > 0f &&
            count > 1
        ) {
            (snapshot.viewportFraction * (count - 1)).toInt().coerceIn(0, count - 1)
        } else {
            null
        }
        val clamped = mappedFromFraction
            ?: if (count > 0) snapshot.index.coerceIn(0, count - 1) else snapshot.index.coerceAtLeast(0)
        val sameIndex = clamped == snapshot.index && mappedFromFraction == null
        return ResolvedPosition(
            targetIndex = clamped,
            offsetPx = if (sameIndex) snapshot.offsetPx else 0,
            matchedKey = snapshot.anchorKey,
            reconciledFromDeletion = !sameIndex && count > 0,
        )
    }
}

/**
 * 跨页面语义位置记忆仓库（LRU 内存缓存 + 可选长列表持久化）。
 *
 * 说明：调用方约定位于 UI 主线程；内部同时维护各路由最近的离开意图信号，
 * 用于在 `onDispose` / 覆盖前补全 [ExitReason] 与点击聚焦项。
 */
object NavigationAnchorStore {
    private const val MAX_MEMORY_ENTRIES = 64
    private const val MAX_PERSISTED_ENTRIES = 24
    private const val STORAGE_KEY_SNAPSHOTS = "nav_smart_scroll_snapshots_v1"

    private val snapshots = mutableMapOf<String, PageAnchorSnapshot>()
    private val lruKeys = mutableListOf<String>()
    private val exitHints = mutableMapOf<String, ExitHint>()
    private var storage: SettingsStorage? = null
    private var loadedFromStorage = false

    private data class ExitHint(
        val reason: ExitReason,
        val focusedItemKey: String?,
        val recordedAtMs: Long,
    )

    fun configureStorage(settingsStorage: SettingsStorage) {
        storage = settingsStorage
        loadedFromStorage = false
        ensureLoaded()
    }

    fun markExitHint(
        routeKey: String,
        reason: ExitReason,
        focusedItemKey: String? = null,
        nowMs: Long = currentTimeMillis(),
    ) {
        exitHints[routeKey] = ExitHint(reason, focusedItemKey, nowMs)
    }

    fun consumeFreshExitHint(
        routeKey: String,
        nowMs: Long = currentTimeMillis(),
        maxAgeMs: Long = 5_000L,
    ): Pair<ExitReason, String?>? {
        val hint = exitHints.remove(routeKey) ?: return null
        if (nowMs - hint.recordedAtMs > maxAgeMs) return null
        return hint.reason to hint.focusedItemKey
    }

    fun save(snapshot: PageAnchorSnapshot, persistIfEligible: Boolean = true) {
        ensureLoaded()
        val key = snapshot.storageKey
        snapshots[key] = snapshot
        lruKeys.remove(key)
        lruKeys.add(key)
        while (lruKeys.size > MAX_MEMORY_ENTRIES) {
            val evicted = lruKeys.removeAt(0)
            snapshots.remove(evicted)
        }
        if (persistIfEligible && shouldPersist(snapshot)) {
            persistToStorage()
        }
    }

    fun get(routeKey: String, subKey: String = ""): PageAnchorSnapshot? {
        ensureLoaded()
        val key = if (subKey.isBlank()) routeKey else "$routeKey#$subKey"
        val found = snapshots[key] ?: return null
        lruKeys.remove(key)
        lruKeys.add(key)
        return found
    }

    fun clearRoute(routeKey: String) {
        ensureLoaded()
        val matching = snapshots.keys.filter { it == routeKey || it.startsWith("$routeKey#") }
        matching.forEach { key ->
            snapshots.remove(key)
            lruKeys.remove(key)
        }
        if (matching.isNotEmpty()) persistToStorage()
    }

    fun clearAll() {
        snapshots.clear()
        lruKeys.clear()
        exitHints.clear()
        storage?.remove(STORAGE_KEY_SNAPSHOTS)
    }

    private fun shouldPersist(snapshot: PageAnchorSnapshot): Boolean =
        snapshot.userScrolled &&
            snapshot.totalItemCount >= 24 &&
            (snapshot.index >= ReturnIntentPredictor.REENTER_MIN_INDEX ||
                snapshot.scrollValuePx >= ReturnIntentPredictor.REENTER_MIN_SCROLL_PX)

    private fun ensureLoaded() {
        if (loadedFromStorage) return
        loadedFromStorage = true
        val raw = storage?.getString(STORAGE_KEY_SNAPSHOTS) ?: return
        runCatching {
            val array = Json.parseToJsonElement(raw) as? JsonArray ?: return
            for (elem in array) {
                val obj = elem as? JsonObject ?: continue
                val snap = decodeSnapshot(obj) ?: continue
                val key = snap.storageKey
                if (key !in snapshots) {
                    snapshots[key] = snap
                    lruKeys.add(key)
                }
            }
        }
    }

    private fun persistToStorage() {
        val target = storage ?: return
        runCatching {
            val eligible = lruKeys.asReversed()
                .mapNotNull { snapshots[it] }
                .filter(::shouldPersist)
                .take(MAX_PERSISTED_ENTRIES)
                .asReversed()
            val array = buildJsonArray {
                eligible.forEach { add(encodeSnapshot(it)) }
            }
            target.putString(STORAGE_KEY_SNAPSHOTS, array.toString())
        }
    }

    private fun encodeSnapshot(s: PageAnchorSnapshot): JsonObject = buildJsonObject {
        put("routeKey", JsonPrimitive(s.routeKey))
        put("subKey", JsonPrimitive(s.subKey))
        s.anchorKey?.let { put("anchorKey", JsonPrimitive(it)) }
        s.prevNeighborKey?.let { put("prevNeighborKey", JsonPrimitive(it)) }
        s.nextNeighborKey?.let { put("nextNeighborKey", JsonPrimitive(it)) }
        put("index", JsonPrimitive(s.index))
        put("offsetPx", JsonPrimitive(s.offsetPx))
        put("scrollValuePx", JsonPrimitive(s.scrollValuePx))
        put("viewportFraction", JsonPrimitive(s.viewportFraction))
        s.sectionId?.let { put("sectionId", JsonPrimitive(it)) }
        put("totalItemCount", JsonPrimitive(s.totalItemCount))
        put("sourceGen", JsonPrimitive(s.sourceGen))
        put("accountGen", JsonPrimitive(s.accountGen))
        put("savedAtMs", JsonPrimitive(s.savedAtMs))
        put("userScrolled", JsonPrimitive(s.userScrolled))
    }

    private fun decodeSnapshot(obj: JsonObject): PageAnchorSnapshot? {
        val routeKey = obj["routeKey"]?.jsonPrimitive?.content ?: return null
        return PageAnchorSnapshot(
            routeKey = routeKey,
            subKey = obj["subKey"]?.jsonPrimitive?.content.orEmpty(),
            anchorKey = obj["anchorKey"]?.jsonPrimitive?.content,
            prevNeighborKey = obj["prevNeighborKey"]?.jsonPrimitive?.content,
            nextNeighborKey = obj["nextNeighborKey"]?.jsonPrimitive?.content,
            index = obj["index"]?.jsonPrimitive?.intOrNull ?: 0,
            offsetPx = obj["offsetPx"]?.jsonPrimitive?.intOrNull ?: 0,
            scrollValuePx = obj["scrollValuePx"]?.jsonPrimitive?.intOrNull ?: 0,
            viewportFraction = obj["viewportFraction"]?.jsonPrimitive?.floatOrNull ?: 0f,
            sectionId = obj["sectionId"]?.jsonPrimitive?.content,
            totalItemCount = obj["totalItemCount"]?.jsonPrimitive?.intOrNull ?: 0,
            sourceGen = obj["sourceGen"]?.jsonPrimitive?.longOrNull ?: 0L,
            accountGen = obj["accountGen"]?.jsonPrimitive?.longOrNull ?: 0L,
            savedAtMs = obj["savedAtMs"]?.jsonPrimitive?.longOrNull ?: 0L,
            userScrolled = obj["userScrolled"]?.jsonPrimitive?.booleanOrNull ?: false,
        )
    }
}
