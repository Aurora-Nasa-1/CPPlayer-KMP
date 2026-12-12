package cp.player.app.ui.component

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cp.player.app.AppModel
import cp.player.app.i18n.cpStrings
import cp.player.app.presentation.navigation.ExitReason
import cp.player.app.presentation.navigation.NavigationAnchorStore
import cp.player.app.presentation.navigation.PageAnchorSnapshot
import cp.player.app.presentation.navigation.PlaybackExitContext
import cp.player.app.presentation.navigation.ReturnContext
import cp.player.app.presentation.navigation.ReturnIntentPredictor
import cp.player.app.presentation.navigation.ReturnMode
import cp.player.app.presentation.navigation.ReturnStrategy
import cp.player.app.ui.anim.LocalNavAnimatedVisibilityScope
import cp.player.app.ui.navigation.LocalActiveTabTapNonce
import cp.player.app.ui.navigation.LocalPageReturnMode
import cp.player.app.ui.navigation.LocalPlayerReturnNonce
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.LocalIsDarkTheme
import cp.player.app.ui.theme.cpElevatedSurface
import cp.player.app.ui.util.LocalKeyboardSurfaceActive
import cp.player.core.flags.FeatureFlag
import cp.player.core.flags.FeatureFlags
import cp.player.core.util.currentTimeMillis
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.yield
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 智能返回提示胶囊模型。
 */
sealed interface SmartScrollPill {
    data class ResumePosition(
        val targetIndex: Int,
        val offsetPx: Int,
        val scrollValuePx: Int,
        val displayPosition: Int,
        val targetBelow: Boolean = true,
        val highlightKey: String? = null,
    ) : SmartScrollPill

    data class JumpToPlaying(
        val targetIndex: Int,
        val trackId: String,
        val targetBelow: Boolean = true,
    ) : SmartScrollPill
}

@Stable
class SmartLazyListHandle(
    val listState: LazyListState,
    private val routeKey: String,
    private val onDismissPill: () -> Unit,
    private val onTriggerPill: () -> Unit,
    highlightedKeyState: () -> String?,
    pillState: () -> SmartScrollPill?,
    suppressAutoFocusState: () -> Boolean,
) {
    private val highlightedKeyReader = highlightedKeyState
    private val pillReader = pillState
    private val suppressAutoFocusReader = suppressAutoFocusState

    val highlightedItemKey: String? get() = highlightedKeyReader()
    val activePill: SmartScrollPill? get() = pillReader()
    val suppressAutoFocus: Boolean get() = suppressAutoFocusReader()

    fun markNavigateForward(focusedItemKey: String? = null) {
        NavigationAnchorStore.markExitHint(routeKey, ExitReason.NAVIGATED_FORWARD, focusedItemKey)
    }

    fun markOpenedPlayer(focusedItemKey: String? = null) {
        NavigationAnchorStore.markExitHint(routeKey, ExitReason.OPENED_PLAYER, focusedItemKey)
    }

    fun triggerPill() = onTriggerPill()
    fun dismissPill() = onDismissPill()
}

@Stable
class SmartScrollHandle(
    val scrollState: ScrollState,
    private val routeKey: String,
    private val onDismissPill: () -> Unit,
    private val onTriggerPill: () -> Unit,
    pillState: () -> SmartScrollPill?,
) {
    private val pillReader = pillState
    val activePill: SmartScrollPill? get() = pillReader()

    fun markNavigateForward(focusedItemKey: String? = null) {
        NavigationAnchorStore.markExitHint(routeKey, ExitReason.NAVIGATED_FORWARD, focusedItemKey)
    }

    fun markOpenedPlayer(focusedItemKey: String? = null) {
        NavigationAnchorStore.markExitHint(routeKey, ExitReason.OPENED_PLAYER, focusedItemKey)
    }

    fun triggerPill() = onTriggerPill()
    fun dismissPill() = onDismissPill()
}

@Stable
class SmartLazyGridHandle(
    val gridState: LazyGridState,
    private val routeKey: String,
    private val onDismissPill: () -> Unit,
    private val onTriggerPill: () -> Unit,
    pillState: () -> SmartScrollPill?,
) {
    private val pillReader = pillState
    val activePill: SmartScrollPill? get() = pillReader()

    fun markNavigateForward(focusedItemKey: String? = null) {
        NavigationAnchorStore.markExitHint(routeKey, ExitReason.NAVIGATED_FORWARD, focusedItemKey)
    }

    fun triggerPill() = onTriggerPill()
    fun dismissPill() = onDismissPill()
}

private const val SMOOTH_SCROLL_DIRECT_MAX_ITEMS = 40
private const val SMOOTH_SCROLL_STAGING_ITEMS = 14
private const val SMOOTH_SCROLL_DIRECT_MAX_PX = 4000
private const val SMOOTH_SCROLL_STAGING_PX = 1200
private const val SMOOTH_SCROLL_LAUNCH_PX = 180f

private const val TRANSITION_SETTLE_TIMEOUT_MS = 800L

private const val SMART_HINT_DELAY_MS = 600L

/**
 * 等待所在路由/面板的转场动画彻底稳定（进入 Visible 且不再运行），
 * 避免平滑滚动跳转、脉冲高亮或续看胶囊与页面切换动画并发叠加，
 * 也防止预测性返回手势拖拽预览期间提前误触发。
 */
private suspend fun awaitTransitionSettled(scope: AnimatedVisibilityScope?) {
    val transition = scope?.transition ?: return
    if (transition.currentState == EnterExitState.Visible &&
        transition.targetState == EnterExitState.Visible &&
        !transition.isRunning
    ) {
        return
    }
    withTimeoutOrNull(TRANSITION_SETTLE_TIMEOUT_MS) {
        snapshotFlow {
            transition.currentState == EnterExitState.Visible &&
                transition.targetState == EnterExitState.Visible &&
                !transition.isRunning
        }.first { it }
    }
}

private suspend fun ensureLazyItemsReady(listState: LazyListState) {
    if (listState.layoutInfo.totalItemsCount == 0) {
        withTimeoutOrNull(350L) {
            snapshotFlow { listState.layoutInfo.totalItemsCount }.first { it > 0 }
        } ?: yield()
    }
}

private suspend fun ensureLazyGridItemsReady(gridState: LazyGridState) {
    if (gridState.layoutInfo.totalItemsCount == 0) {
        withTimeoutOrNull(350L) {
            snapshotFlow { gridState.layoutInfo.totalItemsCount }.first { it > 0 }
        } ?: yield()
    }
}

private fun estimateLazyListStepPx(listState: LazyListState): Float {
    val visible = listState.layoutInfo.visibleItemsInfo
    if (visible.size >= 2) {
        val span = (visible.last().offset - visible.first().offset).toFloat()
        val count = (visible.last().index - visible.first().index).coerceAtLeast(1)
        if (span > 0f) return (span / count).coerceIn(48f, 480f)
    }
    return visible.firstOrNull()?.size?.toFloat()?.coerceIn(48f, 480f) ?: 110f
}

private fun estimateLazyGridRowStepPx(gridState: LazyGridState): Float {
    val visible = gridState.layoutInfo.visibleItemsInfo
    if (visible.size >= 2) {
        val distinctRows = visible.map { it.offset.y }.distinct().sorted()
        if (distinctRows.size >= 2) {
            val step = (distinctRows.last() - distinctRows.first()).toFloat() / (distinctRows.size - 1)
            if (step > 0f) return step.coerceIn(64f, 640f)
        }
    }
    return visible.firstOrNull()?.size?.height?.toFloat()?.coerceIn(64f, 640f) ?: 180f
}

/**
 * 列表平滑滚动辅助：
 * - 目标已在视口内：直接用 EmphasizedDecelerate 像素级减速停靠；
 * - 近距离：按估算步长平滑减速滑入并精调对齐；
 * - 跨大段列表：先朝目标方向轻柔起势，再在运动中无感跃迁到目标附近并减速停靠，
 *   避免「原地突然闪现 + 匀速硬冲急刹」的生硬感。
 */
private suspend fun smoothScrollToItem(
    listState: LazyListState,
    targetIndex: Int,
    offsetPx: Int = 0,
) {
    ensureLazyItemsReady(listState)
    val total = listState.layoutInfo.totalItemsCount
    val clamped = if (total > 0) targetIndex.coerceIn(0, total - 1) else targetIndex.coerceAtLeast(0)
    val current = listState.firstVisibleItemIndex
    if (clamped == current && abs(listState.firstVisibleItemScrollOffset - offsetPx) <= 4) return

    val visibleTarget = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == clamped }
    if (visibleTarget != null) {
        val delta = (visibleTarget.offset - offsetPx).toFloat()
        if (abs(delta) > 2f) {
            listState.animateScrollBy(
                value = delta,
                animationSpec = tween(durationMillis = 320, easing = CpMotion.EmphasizedDecelerateEasing),
            )
        }
        return
    }

    val dist = abs(clamped - current)
    val direction = if (clamped >= current) 1f else -1f
    if (dist > SMOOTH_SCROLL_DIRECT_MAX_ITEMS) {
        listState.animateScrollBy(
            value = direction * SMOOTH_SCROLL_LAUNCH_PX,
            animationSpec = tween(durationMillis = 120, easing = FastOutLinearInEasing),
        )
        val maxIdx = (total - 1).coerceAtLeast(0)
        val staging = if (clamped > current) {
            (clamped - SMOOTH_SCROLL_STAGING_ITEMS).coerceAtLeast(0)
        } else {
            (clamped + SMOOTH_SCROLL_STAGING_ITEMS).coerceAtMost(maxIdx)
        }
        if (staging != listState.firstVisibleItemIndex) {
            listState.scrollToItem(staging)
        }
    }

    val remain = abs(clamped - listState.firstVisibleItemIndex)
    if (remain in 1..SMOOTH_SCROLL_DIRECT_MAX_ITEMS) {
        val stepPx = estimateLazyListStepPx(listState)
        val signedRemain = (clamped - listState.firstVisibleItemIndex).toFloat()
        val approxDelta = signedRemain * stepPx - listState.firstVisibleItemScrollOffset + offsetPx
        listState.animateScrollBy(
            value = approxDelta,
            animationSpec = tween(
                durationMillis = (260 + remain * 6).coerceIn(280, 480),
                easing = CpMotion.EmphasizedDecelerateEasing,
            ),
        )
        val settledTarget = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == clamped }
        if (settledTarget != null) {
            val fineDelta = (settledTarget.offset - offsetPx).toFloat()
            if (abs(fineDelta) > 6f) {
                listState.animateScrollBy(
                    value = fineDelta,
                    animationSpec = tween(durationMillis = 140, easing = CpMotion.EmphasizedDecelerateEasing),
                )
            }
            return
        }
    }
    listState.animateScrollToItem(clamped, offsetPx)
}

/**
 * 网格平滑滚动辅助（策略同列表版）。
 */
private suspend fun smoothScrollToItem(
    gridState: LazyGridState,
    targetIndex: Int,
    offsetPx: Int = 0,
) {
    ensureLazyGridItemsReady(gridState)
    val total = gridState.layoutInfo.totalItemsCount
    val clamped = if (total > 0) targetIndex.coerceIn(0, total - 1) else targetIndex.coerceAtLeast(0)
    val current = gridState.firstVisibleItemIndex
    if (clamped == current && abs(gridState.firstVisibleItemScrollOffset - offsetPx) <= 4) return

    val visibleTarget = gridState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == clamped }
    if (visibleTarget != null) {
        val delta = (visibleTarget.offset.y - offsetPx).toFloat()
        if (abs(delta) > 2f) {
            gridState.animateScrollBy(
                value = delta,
                animationSpec = tween(durationMillis = 320, easing = CpMotion.EmphasizedDecelerateEasing),
            )
        }
        return
    }

    val dist = abs(clamped - current)
    val direction = if (clamped >= current) 1f else -1f
    if (dist > SMOOTH_SCROLL_DIRECT_MAX_ITEMS) {
        gridState.animateScrollBy(
            value = direction * SMOOTH_SCROLL_LAUNCH_PX,
            animationSpec = tween(durationMillis = 120, easing = FastOutLinearInEasing),
        )
        val maxIdx = (total - 1).coerceAtLeast(0)
        val staging = if (clamped > current) {
            (clamped - SMOOTH_SCROLL_STAGING_ITEMS).coerceAtLeast(0)
        } else {
            (clamped + SMOOTH_SCROLL_STAGING_ITEMS).coerceAtMost(maxIdx)
        }
        if (staging != gridState.firstVisibleItemIndex) {
            gridState.scrollToItem(staging)
        }
    }

    val settledTarget = gridState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == clamped }
    if (settledTarget != null) {
        val delta = (settledTarget.offset.y - offsetPx).toFloat()
        if (abs(delta) > 2f) {
            gridState.animateScrollBy(
                value = delta,
                animationSpec = tween(durationMillis = 300, easing = CpMotion.EmphasizedDecelerateEasing),
            )
        }
        return
    }

    val stepPx = estimateLazyGridRowStepPx(gridState)
    val span = (clamped - gridState.firstVisibleItemIndex) / 2f
    if (abs(span) in 0.5f..8f) {
        gridState.animateScrollBy(
            value = span * stepPx,
            animationSpec = tween(durationMillis = 320, easing = CpMotion.EmphasizedDecelerateEasing),
        )
        val afterTarget = gridState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == clamped }
        if (afterTarget != null) {
            val fineDelta = (afterTarget.offset.y - offsetPx).toFloat()
            if (abs(fineDelta) > 6f) {
                gridState.animateScrollBy(
                    value = fineDelta,
                    animationSpec = tween(durationMillis = 140, easing = CpMotion.EmphasizedDecelerateEasing),
                )
            }
            return
        }
    }
    gridState.animateScrollToItem(clamped, offsetPx)
}

/**
 * 常规 ScrollState 平滑滚动辅助：跨屏较远时先起势滑出，再无感定位到目标附近并柔和减速滑入。
 */
private suspend fun smoothScrollTo(
    scrollState: ScrollState,
    targetY: Int,
) {
    if (scrollState.maxValue == 0 && targetY > 0) {
        withTimeoutOrNull(350L) {
            snapshotFlow { scrollState.maxValue }.first { it > 0 }
        } ?: yield()
    }
    val clamped = targetY.coerceIn(0, scrollState.maxValue)
    val current = scrollState.value
    val dist = abs(clamped - current)
    if (dist <= 2) return
    if (dist > SMOOTH_SCROLL_DIRECT_MAX_PX) {
        val direction = if (clamped >= current) 1f else -1f
        scrollState.animateScrollBy(
            value = direction * SMOOTH_SCROLL_LAUNCH_PX,
            animationSpec = tween(durationMillis = 120, easing = FastOutLinearInEasing),
        )
        val staging = if (clamped > current) {
            (clamped - SMOOTH_SCROLL_STAGING_PX).coerceAtLeast(0)
        } else {
            (clamped + SMOOTH_SCROLL_STAGING_PX).coerceAtMost(scrollState.maxValue)
        }
        if (staging != scrollState.value) {
            scrollState.scrollTo(staging)
        }
    }
    scrollState.animateScrollTo(
        value = clamped,
        animationSpec = tween(durationMillis = 360, easing = CpMotion.EmphasizedDecelerateEasing),
    )
}

private fun currentPlaybackContext(): PlaybackExitContext? {
    val st = AppModel.playback.state.value
    val trackId = st.queue.getOrNull(st.currentIndex)?.mediaId?.substringAfterLast('/')
        ?: st.currentTrack?.id?.substringAfterLast('/')
    val sourceKey = when {
        !st.sourceId.isNullOrBlank() -> "src:${st.sourceId}"
        st.queue.isNotEmpty() -> "q:${st.queue.first().mediaId}:${st.queue.size}"
        else -> null
    }
    return if (trackId == null && sourceKey == null) null
    else PlaybackExitContext(
        queueSourceKey = sourceKey,
        trackId = trackId,
        trackIndex = st.currentIndex,
    )
}

private fun buildLazySnapshot(
    routeKey: String,
    subKey: String,
    index: Int,
    offsetPx: Int,
    itemKeys: List<String>,
    headerCount: Int,
    totalItemCount: Int,
    queueSourceKey: String?,
    sourceGen: Long,
    accountGen: Long,
    exitReason: ExitReason,
    focusedItemKey: String?,
    sectionIdProvider: ((Int) -> String?)? = null,
): PageAnchorSnapshot {
    val itemIdx = (index - headerCount).coerceAtLeast(0)
    val anchorKey = itemKeys.getOrNull(itemIdx)
    val prevKey = if (itemIdx > 0) itemKeys.getOrNull(itemIdx - 1) else null
    val nextKey = itemKeys.getOrNull(itemIdx + 1)
    val fraction = if (totalItemCount > 0) (index.toFloat() / totalItemCount.toFloat()).coerceIn(0f, 1f) else 0f
    return PageAnchorSnapshot(
        routeKey = routeKey,
        subKey = subKey,
        anchorKey = anchorKey,
        prevNeighborKey = prevKey,
        nextNeighborKey = nextKey,
        index = itemIdx,
        offsetPx = offsetPx,
        scrollValuePx = 0,
        viewportFraction = fraction,
        sectionId = sectionIdProvider?.invoke(index),
        focusedItemKey = focusedItemKey,
        totalItemCount = itemKeys.size.takeIf { it > 0 } ?: totalItemCount,
        exitReason = exitReason,
        playbackContext = currentPlaybackContext(),
        sourceGen = sourceGen,
        accountGen = accountGen,
        savedAtMs = currentTimeMillis(),
        userScrolled = index > 0 || offsetPx > 24,
    )
}

@Composable
private fun rememberEffectiveReturnMode(routeKey: String, subKey: String): ReturnMode {
    val returnMode = LocalPageReturnMode.current
    val visitedSubKeys = remember(routeKey) { mutableSetOf<String>() }
    val effective = remember(routeKey, subKey, returnMode) {
        if (returnMode == ReturnMode.POP || (subKey.isNotBlank() && subKey in visitedSubKeys)) {
            ReturnMode.POP
        } else {
            returnMode
        }
    }
    DisposableEffect(routeKey, subKey) {
        if (subKey.isNotBlank()) visitedSubKeys.add(subKey)
        onDispose { }
    }
    return effective
}

private fun resolveInitialRestoreAnchor(
    activeEnabled: Boolean,
    isContentReady: Boolean,
    routeKey: String,
    subKey: String,
    returnMode: ReturnMode,
    smartPredictionEnabled: Boolean,
    sourceGen: Long,
    accountGen: Long,
    itemKeys: List<String> = emptyList(),
    isFeedLikePage: Boolean = false,
): ReturnStrategy.RestoreAnchor? {
    if (!activeEnabled || !isContentReady || returnMode != ReturnMode.POP) return null
    val snapshot = NavigationAnchorStore.get(routeKey, subKey)
        ?: if (subKey.isNotBlank()) NavigationAnchorStore.get(routeKey, "") else null
        ?: return null
    val pb = currentPlaybackContext()
    val strategy = ReturnIntentPredictor.predict(
        snapshot = snapshot,
        ctx = ReturnContext(
            mode = returnMode,
            smartPredictionEnabled = smartPredictionEnabled,
            currentSourceGen = sourceGen,
            currentAccountGen = accountGen,
            nowMs = currentTimeMillis(),
            currentQueueSourceKey = pb?.queueSourceKey,
            currentPlayingTrackId = pb?.trackId,
            currentPlayingTrackIndex = pb?.trackIndex ?: -1,
            currentItemKeys = itemKeys,
            currentItemCount = itemKeys.size,
            isFeedLikePage = isFeedLikePage,
        ),
    )
    return strategy as? ReturnStrategy.RestoreAnchor
}

@Composable
fun rememberSmartLazyListState(
    routeKey: String,
    subKey: String = "",
    itemKeys: List<String> = emptyList(),
    headerCount: Int = 0,
    isContentReady: Boolean = true,
    isFeedLikePage: Boolean = false,
    queueSourceKey: String? = null,
    respondToActiveTabTap: Boolean = false,
    sectionIdOfIndex: ((Int) -> String?)? = null,
    listState: LazyListState? = null,
    hintOnlyRestore: Boolean = false,
): SmartLazyListHandle {
    val featureEnabled by FeatureFlags.observe(FeatureFlag.SMART_SCROLL_RETURN).collectAsState()
    val rememberEnabled by AppModel.rememberPageScrollPositionFlow.collectAsState()
    val smartPredictionEnabled by AppModel.smartReturnPredictionFlow.collectAsState()
    val activeEnabled = featureEnabled && rememberEnabled

    val effectiveReturnMode = rememberEffectiveReturnMode(routeKey, subKey)
    val playerReturnNonce = LocalPlayerReturnNonce.current
    val activeTabTapNonce = LocalActiveTabTapNonce.current
    val navVisibilityScope = LocalNavAnimatedVisibilityScope.current
    val sourceGen by AppModel.sourceGeneration.collectAsState()
    val accountGen by AppModel.accountGeneration.collectAsState()

    val initialAnchor = remember(routeKey, subKey) {
        if (hintOnlyRestore) null else resolveInitialRestoreAnchor(
            activeEnabled = activeEnabled,
            isContentReady = isContentReady,
            routeKey = routeKey,
            subKey = subKey,
            returnMode = effectiveReturnMode,
            smartPredictionEnabled = smartPredictionEnabled,
            sourceGen = sourceGen.toLong(),
            accountGen = accountGen.toLong(),
            itemKeys = itemKeys,
            isFeedLikePage = isFeedLikePage,
        )
    }
    @Suppress("NAME_SHADOWING")
    val listState = listState ?: key(routeKey, subKey) {
        rememberLazyListState(
            initialFirstVisibleItemIndex = initialAnchor?.let { (it.targetIndex + headerCount).coerceAtLeast(0) } ?: 0,
            initialFirstVisibleItemScrollOffset = initialAnchor?.offsetPx?.coerceAtLeast(0) ?: 0,
        )
    }

    val itemKeysState = rememberUpdatedState(itemKeys)
    val headerCountState = rememberUpdatedState(headerCount)
    val isReadyState = rememberUpdatedState(isContentReady)
    val sourceGenState = rememberUpdatedState(sourceGen.toLong())
    val accountGenState = rememberUpdatedState(accountGen.toLong())
    val queueSourceState = rememberUpdatedState(queueSourceKey)
    val surfaceActiveState = rememberUpdatedState(LocalKeyboardSurfaceActive.current)

    var highlightedKey by remember(routeKey, subKey) { mutableStateOf<String?>(null) }
    var activePill by remember(routeKey, subKey) { mutableStateOf<SmartScrollPill?>(null) }
    var pendingRestore by remember(routeKey, subKey) { mutableStateOf(activeEnabled) }
    var initializedEntry by remember(routeKey, subKey) { mutableStateOf(false) }
    val hadContentAtEntry = remember(routeKey, subKey) { isContentReady }
    var lastRestoredSubKey by remember(routeKey) { mutableStateOf<String?>(null) }
    var userScrolledBeforeHint by remember(routeKey, subKey) { mutableStateOf(false) }

    val suppressFocus = activeEnabled && effectiveReturnMode == ReturnMode.POP

    // 滚动停稳时防抖保存语义快照（不每帧分配）
    LaunchedEffect(listState, routeKey, subKey, activeEnabled) {
        if (!activeEnabled) return@LaunchedEffect
        snapshotFlow {
            Triple(
                listState.isScrollInProgress,
                listState.firstVisibleItemIndex,
                listState.firstVisibleItemScrollOffset,
            )
        }
            .distinctUntilChanged()
            .collect { (scrolling, index, offset) ->
                if (scrolling) {
                    userScrolledBeforeHint = true
                    if (activePill != null) activePill = null
                    return@collect
                }
                if (!isReadyState.value) return@collect
                // 等页面刚恢复完再采集，避免骨架首帧的 (0,0) 覆盖历史快照
                if (pendingRestore) return@collect
                val total = listState.layoutInfo.totalItemsCount
                if (total <= 0) return@collect
                val snap = buildLazySnapshot(
                    routeKey = routeKey,
                    subKey = subKey,
                    index = index,
                    offsetPx = offset,
                    itemKeys = itemKeysState.value,
                    headerCount = headerCountState.value,
                    totalItemCount = total,
                    queueSourceKey = queueSourceState.value,
                    sourceGen = sourceGenState.value,
                    accountGen = accountGenState.value,
                    exitReason = ExitReason.BACKGROUNDED,
                    focusedItemKey = null,
                    sectionIdProvider = sectionIdOfIndex,
                )
                NavigationAnchorStore.save(snap)
            }
    }

    // 离开组合前保存最终位置与 ExitReason
    DisposableEffect(routeKey, subKey, activeEnabled) {
        onDispose {
            if (!activeEnabled || !isReadyState.value) return@onDispose
            val total = listState.layoutInfo.totalItemsCount
            if (total <= 0) return@onDispose
            val hint = NavigationAnchorStore.consumeFreshExitHint(routeKey)
            val snap = buildLazySnapshot(
                routeKey = routeKey,
                subKey = subKey,
                index = listState.firstVisibleItemIndex,
                offsetPx = listState.firstVisibleItemScrollOffset,
                itemKeys = itemKeysState.value,
                headerCount = headerCountState.value,
                totalItemCount = total,
                queueSourceKey = queueSourceState.value,
                sourceGen = sourceGenState.value,
                accountGen = accountGenState.value,
                exitReason = hint?.first ?: ExitReason.BACKGROUNDED,
                focusedItemKey = hint?.second,
                sectionIdProvider = sectionIdOfIndex,
            )
            NavigationAnchorStore.save(snap)
        }
    }

    // 数据就绪 + 进入页面时的智能策略执行
    LaunchedEffect(routeKey, subKey, isContentReady, activeEnabled, effectiveReturnMode, smartPredictionEnabled) {
        if (!activeEnabled) {
            pendingRestore = false
            return@LaunchedEffect
        }
        if (!isContentReady) return@LaunchedEffect
        if (initializedEntry) return@LaunchedEffect
        initializedEntry = true
        val isInPlaceSubSwitch = lastRestoredSubKey != null && lastRestoredSubKey != subKey
        lastRestoredSubKey = subKey

        try {
            val snapshot = NavigationAnchorStore.get(routeKey, subKey)
                ?: if (subKey.isNotBlank()) NavigationAnchorStore.get(routeKey, "") else null
            val pb = currentPlaybackContext()
            val keys = itemKeysState.value
            val strategy = ReturnIntentPredictor.predict(
                snapshot = snapshot,
                ctx = ReturnContext(
                    mode = effectiveReturnMode,
                    smartPredictionEnabled = smartPredictionEnabled,
                    currentSourceGen = sourceGenState.value,
                    currentAccountGen = accountGenState.value,
                    nowMs = currentTimeMillis(),
                    currentQueueSourceKey = pb?.queueSourceKey,
                    currentPlayingTrackId = pb?.trackId,
                    currentPlayingTrackIndex = pb?.trackIndex ?: -1,
                    currentItemKeys = keys,
                    currentItemCount = keys.size,
                    isFeedLikePage = isFeedLikePage,
                ),
            )
            when (strategy) {
                ReturnStrategy.StayAtTop -> {
                    if (isInPlaceSubSwitch && (listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0)) {
                        runCatching { listState.scrollToItem(0, 0) }
                    }
                }
                is ReturnStrategy.RestoreAnchor -> {
                    val targetListIdx = (strategy.targetIndex + headerCountState.value).coerceAtLeast(0)
                    val shouldAnimate = !hadContentAtEntry || strategy.reconciledFromDeletion
                    if (hintOnlyRestore) {
                        if (isInPlaceSubSwitch && (listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0)) {
                            runCatching { listState.scrollToItem(0, 0) }
                        }
                        val currentIdx = listState.firstVisibleItemIndex
                        if (abs(targetListIdx - currentIdx) >= 3) {
                            awaitTransitionSettled(navVisibilityScope)
                            delay(SMART_HINT_DELAY_MS)
                            if (!userScrolledBeforeHint && !listState.isScrollInProgress && activePill == null) {
                                activePill = SmartScrollPill.ResumePosition(
                                    targetIndex = targetListIdx,
                                    offsetPx = strategy.offsetPx,
                                    scrollValuePx = strategy.scrollValuePx,
                                    displayPosition = 0,
                                    targetBelow = targetListIdx > currentIdx,
                                    highlightKey = strategy.highlightKey,
                                )
                            }
                        }
                    } else if (targetListIdx > 0 || strategy.offsetPx > 0) {
                        if (shouldAnimate) {
                            awaitTransitionSettled(navVisibilityScope)
                            runCatching { smoothScrollToItem(listState, targetListIdx, strategy.offsetPx) }
                        } else {
                            // 若首帧已同步对齐则不再重复 scrollToItem，避免转场中途硬位移；
                            // 仅在外部传入 listState 未对齐时兜底定位。
                            val alreadyAligned = listState.firstVisibleItemIndex == targetListIdx &&
                                abs(listState.firstVisibleItemScrollOffset - strategy.offsetPx) <= 4
                            if (!alreadyAligned) {
                                runCatching {
                                    ensureLazyItemsReady(listState)
                                    val total = listState.layoutInfo.totalItemsCount
                                    val clamped = if (total > 0) targetListIdx.coerceIn(0, total - 1) else targetListIdx
                                    if (listState.firstVisibleItemIndex != clamped ||
                                        abs(listState.firstVisibleItemScrollOffset - strategy.offsetPx) > 4
                                    ) {
                                        listState.scrollToItem(clamped, strategy.offsetPx)
                                    }
                                }
                            }
                            if (strategy.highlightKey != null || (strategy.jumpToPlayingTrackId != null && strategy.jumpToPlayingIndex != null)) {
                                awaitTransitionSettled(navVisibilityScope)
                            }
                        }
                    } else if (isInPlaceSubSwitch && (listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0)) {
                        runCatching { listState.scrollToItem(0, 0) }
                        if (strategy.highlightKey != null || (strategy.jumpToPlayingTrackId != null && strategy.jumpToPlayingIndex != null)) {
                            awaitTransitionSettled(navVisibilityScope)
                        }
                    } else if (strategy.highlightKey != null || (strategy.jumpToPlayingTrackId != null && strategy.jumpToPlayingIndex != null)) {
                        awaitTransitionSettled(navVisibilityScope)
                    }
                    if (!hintOnlyRestore && strategy.highlightKey != null) {
                        highlightedKey = strategy.highlightKey
                    }
                    if (!hintOnlyRestore && strategy.jumpToPlayingTrackId != null && strategy.jumpToPlayingIndex != null) {
                        activePill = SmartScrollPill.JumpToPlaying(
                            targetIndex = strategy.jumpToPlayingIndex + headerCountState.value,
                            trackId = strategy.jumpToPlayingTrackId,
                        )
                    }
                }
                is ReturnStrategy.FollowPlayback -> {
                    val targetListIdx = (strategy.targetIndex + headerCountState.value).coerceAtLeast(0)
                    if (hintOnlyRestore) {
                        val currentIdx = listState.firstVisibleItemIndex
                        if (abs(targetListIdx - currentIdx) >= 3) {
                            awaitTransitionSettled(navVisibilityScope)
                            delay(SMART_HINT_DELAY_MS)
                            if (!userScrolledBeforeHint && !listState.isScrollInProgress && activePill == null) {
                                activePill = SmartScrollPill.JumpToPlaying(
                                    targetIndex = targetListIdx,
                                    trackId = strategy.trackId,
                                    targetBelow = targetListIdx > currentIdx,
                                )
                            }
                        }
                    } else {
                        awaitTransitionSettled(navVisibilityScope)
                        runCatching { smoothScrollToItem(listState, targetListIdx) }
                        if (strategy.highlight) {
                            highlightedKey = strategy.trackId
                        }
                    }
                }
                is ReturnStrategy.OfferResumePill -> {
                    if (isInPlaceSubSwitch && (listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0)) {
                        runCatching { listState.scrollToItem(0, 0) }
                    }
                    val targetListIdx = (strategy.targetIndex + headerCountState.value).coerceAtLeast(0)
                    val hasPlayingPill = strategy.jumpToPlayingTrackId != null && strategy.jumpToPlayingIndex != null
                    if (hasPlayingPill || targetListIdx > 0) {
                        awaitTransitionSettled(navVisibilityScope)
                        if (hintOnlyRestore) {
                            delay(SMART_HINT_DELAY_MS)
                            if (userScrolledBeforeHint || listState.isScrollInProgress) return@LaunchedEffect
                        }
                    }
                    val currentIdx = listState.firstVisibleItemIndex
                    if (strategy.jumpToPlayingTrackId != null && strategy.jumpToPlayingIndex != null) {
                        val jumpTargetListIdx = strategy.jumpToPlayingIndex + headerCountState.value
                        if (!hintOnlyRestore || abs(jumpTargetListIdx - currentIdx) >= 3) {
                            activePill = SmartScrollPill.JumpToPlaying(
                                targetIndex = jumpTargetListIdx,
                                trackId = strategy.jumpToPlayingTrackId,
                                targetBelow = jumpTargetListIdx > currentIdx,
                            )
                        }
                    } else if (targetListIdx > 0 && (!hintOnlyRestore || abs(targetListIdx - currentIdx) >= 3)) {
                        activePill = SmartScrollPill.ResumePosition(
                            targetIndex = targetListIdx,
                            offsetPx = strategy.offsetPx,
                            scrollValuePx = strategy.scrollValuePx,
                            displayPosition = strategy.displayPositionHint,
                            targetBelow = targetListIdx > currentIdx,
                        )
                    }
                }
            }
        } finally {
            pendingRestore = false
        }
    }

    // 播放页覆盖层关闭时重新评估（是否切了歌）
    var handledPlayerReturnNonce by remember(routeKey, subKey) { mutableIntStateOf(playerReturnNonce) }
    LaunchedEffect(playerReturnNonce, activeEnabled, isContentReady, smartPredictionEnabled) {
        if (playerReturnNonce == handledPlayerReturnNonce) return@LaunchedEffect
        handledPlayerReturnNonce = playerReturnNonce
        if (!activeEnabled || !smartPredictionEnabled || !isContentReady) return@LaunchedEffect

        val hint = NavigationAnchorStore.consumeFreshExitHint(routeKey)
        val keys = itemKeysState.value
        val curIdx = (listState.firstVisibleItemIndex - headerCountState.value).coerceAtLeast(0)
        val snapshot = NavigationAnchorStore.get(routeKey, subKey)?.copy(
            index = curIdx,
            offsetPx = listState.firstVisibleItemScrollOffset,
            exitReason = hint?.first ?: ExitReason.OPENED_PLAYER,
            focusedItemKey = hint?.second,
        ) ?: return@LaunchedEffect
        val pb = currentPlaybackContext()
        val strategy = ReturnIntentPredictor.predict(
            snapshot = snapshot,
            ctx = ReturnContext(
                mode = ReturnMode.POP,
                smartPredictionEnabled = true,
                currentSourceGen = sourceGenState.value,
                currentAccountGen = accountGenState.value,
                nowMs = currentTimeMillis(),
                currentQueueSourceKey = pb?.queueSourceKey,
                currentPlayingTrackId = pb?.trackId,
                currentPlayingTrackIndex = pb?.trackIndex ?: -1,
                currentItemKeys = keys,
                currentItemCount = keys.size,
                isFeedLikePage = isFeedLikePage,
            ),
        )
        when (strategy) {
            is ReturnStrategy.FollowPlayback -> {
                val targetListIdx = (strategy.targetIndex + headerCountState.value).coerceAtLeast(0)
                if (hintOnlyRestore) {
                    val currentIdx = listState.firstVisibleItemIndex
                    if (abs(targetListIdx - currentIdx) >= 3 && !listState.isScrollInProgress) {
                        awaitTransitionSettled(navVisibilityScope)
                        delay(SMART_HINT_DELAY_MS)
                        if (!userScrolledBeforeHint && !listState.isScrollInProgress) {
                            activePill = SmartScrollPill.JumpToPlaying(
                                targetIndex = targetListIdx,
                                trackId = strategy.trackId,
                                targetBelow = targetListIdx > currentIdx,
                            )
                        }
                    }
                } else {
                    runCatching { smoothScrollToItem(listState, targetListIdx) }
                    if (strategy.highlight) highlightedKey = strategy.trackId
                }
            }
            is ReturnStrategy.RestoreAnchor -> {
                if (strategy.jumpToPlayingTrackId != null && strategy.jumpToPlayingIndex != null) {
                    val jumpTargetListIdx = strategy.jumpToPlayingIndex + headerCountState.value
                    activePill = SmartScrollPill.JumpToPlaying(
                        targetIndex = jumpTargetListIdx,
                        trackId = strategy.jumpToPlayingTrackId,
                        targetBelow = jumpTargetListIdx > listState.firstVisibleItemIndex,
                    )
                }
            }
            else -> Unit
        }
    }

    // 重复点击当前激活 Tab 时平滑回顶（仅限当前活跃表面，避免多 Tab 常驻时误触其他后台 Tab）
    var handledTabTapNonce by remember(routeKey, subKey) { mutableIntStateOf(activeTabTapNonce) }
    LaunchedEffect(activeTabTapNonce, respondToActiveTabTap) {
        if (activeTabTapNonce == handledTabTapNonce) return@LaunchedEffect
        handledTabTapNonce = activeTabTapNonce
        if (!respondToActiveTabTap || !surfaceActiveState.value) return@LaunchedEffect
        activePill = null
        if (listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0) {
            runCatching { smoothScrollToItem(listState, 0) }
        }
    }

    // 脉冲高亮自动消退
    LaunchedEffect(highlightedKey) {
        if (highlightedKey != null) {
            delay(1_400L)
            highlightedKey = null
        }
    }

    // 胶囊提示自动消退
    LaunchedEffect(activePill) {
        if (activePill != null) {
            delay(4_500L)
            activePill = null
        }
    }

    val scope = rememberCoroutineScope()
    return remember(listState, routeKey, scope) {
        SmartLazyListHandle(
            listState = listState,
            routeKey = routeKey,
            onDismissPill = { activePill = null },
            onTriggerPill = {
                val pill = activePill ?: return@SmartLazyListHandle
                activePill = null
                scope.launch {
                    when (pill) {
                        is SmartScrollPill.ResumePosition -> {
                            runCatching { smoothScrollToItem(listState, pill.targetIndex, pill.offsetPx) }
                            pill.highlightKey?.let { highlightedKey = it }
                        }
                        is SmartScrollPill.JumpToPlaying -> {
                            runCatching { smoothScrollToItem(listState, pill.targetIndex) }
                            highlightedKey = pill.trackId
                        }
                    }
                }
            },
            highlightedKeyState = { highlightedKey },
            pillState = { activePill },
            suppressAutoFocusState = { suppressFocus },
        )
    }
}

@Composable
fun rememberSmartScrollState(
    routeKey: String,
    subKey: String = "",
    isContentReady: Boolean = true,
    isFeedLikePage: Boolean = false,
    respondToActiveTabTap: Boolean = false,
    resolveSectionAtScroll: ((Int) -> String?)? = null,
    resolveScrollForSection: ((String) -> Int?)? = null,
    scrollState: ScrollState? = null,
): SmartScrollHandle {
    val featureEnabled by FeatureFlags.observe(FeatureFlag.SMART_SCROLL_RETURN).collectAsState()
    val rememberEnabled by AppModel.rememberPageScrollPositionFlow.collectAsState()
    val smartPredictionEnabled by AppModel.smartReturnPredictionFlow.collectAsState()
    val activeEnabled = featureEnabled && rememberEnabled

    val effectiveReturnMode = rememberEffectiveReturnMode(routeKey, subKey)
    val activeTabTapNonce = LocalActiveTabTapNonce.current
    val navVisibilityScope = LocalNavAnimatedVisibilityScope.current
    val sourceGen by AppModel.sourceGeneration.collectAsState()
    val accountGen by AppModel.accountGeneration.collectAsState()

    val initialScrollPx = remember(routeKey, subKey) {
        val anchor = resolveInitialRestoreAnchor(
            activeEnabled = activeEnabled,
            isContentReady = isContentReady,
            routeKey = routeKey,
            subKey = subKey,
            returnMode = effectiveReturnMode,
            smartPredictionEnabled = smartPredictionEnabled,
            sourceGen = sourceGen.toLong(),
            accountGen = accountGen.toLong(),
            isFeedLikePage = isFeedLikePage,
        )
        val sectionY = anchor?.sectionId?.let { resolveScrollForSection?.invoke(it) }
        (sectionY ?: anchor?.scrollValuePx ?: 0).coerceAtLeast(0)
    }
    @Suppress("NAME_SHADOWING")
    val scrollState = scrollState ?: key(routeKey, subKey) {
        rememberScrollState(initial = initialScrollPx)
    }

    val isReadyState = rememberUpdatedState(isContentReady)
    val sourceGenState = rememberUpdatedState(sourceGen.toLong())
    val accountGenState = rememberUpdatedState(accountGen.toLong())
    val surfaceActiveState = rememberUpdatedState(LocalKeyboardSurfaceActive.current)
    var activePill by remember(routeKey, subKey) { mutableStateOf<SmartScrollPill?>(null) }
    var pendingRestore by remember(routeKey, subKey) { mutableStateOf(activeEnabled) }
    var initializedEntry by remember(routeKey, subKey) { mutableStateOf(false) }
    val hadContentAtEntry = remember(routeKey, subKey) { isContentReady }
    var lastRestoredSubKey by remember(routeKey) { mutableStateOf<String?>(null) }

    LaunchedEffect(scrollState, routeKey, subKey, activeEnabled) {
        if (!activeEnabled) return@LaunchedEffect
        snapshotFlow { scrollState.isScrollInProgress to scrollState.value }
            .distinctUntilChanged()
            .collect { (scrolling, value) ->
                if (scrolling) {
                    if (activePill != null) activePill = null
                    return@collect
                }
                if (!isReadyState.value || pendingRestore) return@collect
                val maxVal = scrollState.maxValue
                val fraction = if (maxVal > 0) (value.toFloat() / maxVal.toFloat()).coerceIn(0f, 1f) else 0f
                val snap = PageAnchorSnapshot(
                    routeKey = routeKey,
                    subKey = subKey,
                    scrollValuePx = value,
                    viewportFraction = fraction,
                    sectionId = resolveSectionAtScroll?.invoke(value),
                    sourceGen = sourceGenState.value,
                    accountGen = accountGenState.value,
                    savedAtMs = currentTimeMillis(),
                    userScrolled = value > 24,
                )
                NavigationAnchorStore.save(snap, persistIfEligible = false)
            }
    }

    DisposableEffect(routeKey, subKey, activeEnabled) {
        onDispose {
            if (!activeEnabled || !isReadyState.value) return@onDispose
            val value = scrollState.value
            val maxVal = scrollState.maxValue
            val fraction = if (maxVal > 0) (value.toFloat() / maxVal.toFloat()).coerceIn(0f, 1f) else 0f
            val hint = NavigationAnchorStore.consumeFreshExitHint(routeKey)
            val snap = PageAnchorSnapshot(
                routeKey = routeKey,
                subKey = subKey,
                scrollValuePx = value,
                viewportFraction = fraction,
                sectionId = resolveSectionAtScroll?.invoke(value),
                exitReason = hint?.first ?: ExitReason.BACKGROUNDED,
                focusedItemKey = hint?.second,
                sourceGen = sourceGenState.value,
                accountGen = accountGenState.value,
                savedAtMs = currentTimeMillis(),
                userScrolled = value > 24,
            )
            NavigationAnchorStore.save(snap, persistIfEligible = false)
        }
    }

    LaunchedEffect(routeKey, subKey, isContentReady, activeEnabled, effectiveReturnMode, smartPredictionEnabled) {
        if (!activeEnabled) {
            pendingRestore = false
            return@LaunchedEffect
        }
        if (!isContentReady || initializedEntry) return@LaunchedEffect
        initializedEntry = true
        val isInPlaceSubSwitch = lastRestoredSubKey != null && lastRestoredSubKey != subKey
        lastRestoredSubKey = subKey

        try {
            val snapshot = NavigationAnchorStore.get(routeKey, subKey)
                ?: if (subKey.isNotBlank()) NavigationAnchorStore.get(routeKey, "") else null
            val strategy = ReturnIntentPredictor.predict(
                snapshot = snapshot,
                ctx = ReturnContext(
                    mode = effectiveReturnMode,
                    smartPredictionEnabled = smartPredictionEnabled,
                    currentSourceGen = sourceGenState.value,
                    currentAccountGen = accountGenState.value,
                    nowMs = currentTimeMillis(),
                    isFeedLikePage = isFeedLikePage,
                ),
            )
            when (strategy) {
                is ReturnStrategy.RestoreAnchor -> {
                    val sectionY = strategy.sectionId?.let { resolveScrollForSection?.invoke(it) }
                    val targetY = sectionY ?: if (strategy.scrollValuePx > 0) {
                        strategy.scrollValuePx
                    } else if (strategy.viewportFraction > 0f && scrollState.maxValue > 0) {
                        (strategy.viewportFraction * scrollState.maxValue).roundToInt()
                    } else {
                        0
                    }
                    if (targetY > 0) {
                        if (!hadContentAtEntry || strategy.reconciledFromDeletion) {
                            awaitTransitionSettled(navVisibilityScope)
                            runCatching { smoothScrollTo(scrollState, targetY) }
                        } else if (abs(scrollState.value - targetY) > 4) {
                            if (scrollState.maxValue == 0) {
                                withTimeoutOrNull(350L) {
                                    snapshotFlow { scrollState.maxValue }.first { it > 0 }
                                } ?: yield()
                            }
                            val clampedY = targetY.coerceIn(0, scrollState.maxValue)
                            if (abs(scrollState.value - clampedY) > 4) {
                                runCatching { scrollState.scrollTo(clampedY) }
                            }
                        }
                    } else if (isInPlaceSubSwitch && scrollState.value > 0) {
                        runCatching { scrollState.scrollTo(0) }
                    }
                }
                is ReturnStrategy.OfferResumePill -> {
                    if (isInPlaceSubSwitch && scrollState.value > 0) {
                        runCatching { scrollState.scrollTo(0) }
                    }
                    val sectionY = strategy.sectionId?.let { resolveScrollForSection?.invoke(it) }
                    val targetY = sectionY ?: strategy.scrollValuePx
                    if (targetY > 240) {
                        awaitTransitionSettled(navVisibilityScope)
                        activePill = SmartScrollPill.ResumePosition(
                            targetIndex = 0,
                            offsetPx = 0,
                            scrollValuePx = targetY,
                            displayPosition = strategy.displayPositionHint,
                        )
                    }
                }
                ReturnStrategy.StayAtTop -> {
                    if (isInPlaceSubSwitch && scrollState.value > 0) {
                        runCatching { scrollState.scrollTo(0) }
                    }
                }
                else -> Unit
            }
        } finally {
            pendingRestore = false
        }
    }

    var handledTabTapNonce by remember(routeKey, subKey) { mutableIntStateOf(activeTabTapNonce) }
    LaunchedEffect(activeTabTapNonce, respondToActiveTabTap) {
        if (activeTabTapNonce == handledTabTapNonce) return@LaunchedEffect
        handledTabTapNonce = activeTabTapNonce
        if (!respondToActiveTabTap || !surfaceActiveState.value) return@LaunchedEffect
        activePill = null
        if (scrollState.value > 0) {
            runCatching { smoothScrollTo(scrollState, 0) }
        }
    }

    LaunchedEffect(activePill) {
        if (activePill != null) {
            delay(4_500L)
            activePill = null
        }
    }

    val scope = rememberCoroutineScope()
    return remember(scrollState, routeKey, scope) {
        SmartScrollHandle(
            scrollState = scrollState,
            routeKey = routeKey,
            onDismissPill = { activePill = null },
            onTriggerPill = {
                val pill = activePill as? SmartScrollPill.ResumePosition ?: return@SmartScrollHandle
                activePill = null
                scope.launch {
                    runCatching { smoothScrollTo(scrollState, pill.scrollValuePx) }
                }
            },
            pillState = { activePill },
        )
    }
}

@Composable
fun rememberSmartLazyGridState(
    routeKey: String,
    subKey: String = "",
    itemKeys: List<String> = emptyList(),
    headerCount: Int = 0,
    isContentReady: Boolean = true,
    respondToActiveTabTap: Boolean = false,
    gridState: LazyGridState? = null,
): SmartLazyGridHandle {
    val featureEnabled by FeatureFlags.observe(FeatureFlag.SMART_SCROLL_RETURN).collectAsState()
    val rememberEnabled by AppModel.rememberPageScrollPositionFlow.collectAsState()
    val smartPredictionEnabled by AppModel.smartReturnPredictionFlow.collectAsState()
    val activeEnabled = featureEnabled && rememberEnabled

    val effectiveReturnMode = rememberEffectiveReturnMode(routeKey, subKey)
    val activeTabTapNonce = LocalActiveTabTapNonce.current
    val navVisibilityScope = LocalNavAnimatedVisibilityScope.current
    val sourceGen by AppModel.sourceGeneration.collectAsState()
    val accountGen by AppModel.accountGeneration.collectAsState()

    val initialAnchor = remember(routeKey, subKey) {
        resolveInitialRestoreAnchor(
            activeEnabled = activeEnabled,
            isContentReady = isContentReady,
            routeKey = routeKey,
            subKey = subKey,
            returnMode = effectiveReturnMode,
            smartPredictionEnabled = smartPredictionEnabled,
            sourceGen = sourceGen.toLong(),
            accountGen = accountGen.toLong(),
            itemKeys = itemKeys,
        )
    }
    @Suppress("NAME_SHADOWING")
    val gridState = gridState ?: key(routeKey, subKey) {
        rememberLazyGridState(
            initialFirstVisibleItemIndex = initialAnchor?.let { (it.targetIndex + headerCount).coerceAtLeast(0) } ?: 0,
            initialFirstVisibleItemScrollOffset = initialAnchor?.offsetPx?.coerceAtLeast(0) ?: 0,
        )
    }

    val itemKeysState = rememberUpdatedState(itemKeys)
    val headerCountState = rememberUpdatedState(headerCount)
    val isReadyState = rememberUpdatedState(isContentReady)
    val sourceGenState = rememberUpdatedState(sourceGen.toLong())
    val accountGenState = rememberUpdatedState(accountGen.toLong())
    val surfaceActiveState = rememberUpdatedState(LocalKeyboardSurfaceActive.current)

    var activePill by remember(routeKey, subKey) { mutableStateOf<SmartScrollPill?>(null) }
    var pendingRestore by remember(routeKey, subKey) { mutableStateOf(activeEnabled) }
    var initializedEntry by remember(routeKey, subKey) { mutableStateOf(false) }
    val hadContentAtEntry = remember(routeKey, subKey) { isContentReady }
    var lastRestoredSubKey by remember(routeKey) { mutableStateOf<String?>(null) }

    LaunchedEffect(gridState, routeKey, subKey, activeEnabled) {
        if (!activeEnabled) return@LaunchedEffect
        snapshotFlow {
            Triple(
                gridState.isScrollInProgress,
                gridState.firstVisibleItemIndex,
                gridState.firstVisibleItemScrollOffset,
            )
        }
            .distinctUntilChanged()
            .collect { (scrolling, index, offset) ->
                if (scrolling) {
                    if (activePill != null) activePill = null
                    return@collect
                }
                if (!isReadyState.value || pendingRestore) return@collect
                val total = gridState.layoutInfo.totalItemsCount
                if (total <= 0) return@collect
                val snap = buildLazySnapshot(
                    routeKey = routeKey,
                    subKey = subKey,
                    index = index,
                    offsetPx = offset,
                    itemKeys = itemKeysState.value,
                    headerCount = headerCountState.value,
                    totalItemCount = total,
                    queueSourceKey = null,
                    sourceGen = sourceGenState.value,
                    accountGen = accountGenState.value,
                    exitReason = ExitReason.BACKGROUNDED,
                    focusedItemKey = null,
                )
                NavigationAnchorStore.save(snap)
            }
    }

    DisposableEffect(routeKey, subKey, activeEnabled) {
        onDispose {
            if (!activeEnabled || !isReadyState.value) return@onDispose
            val total = gridState.layoutInfo.totalItemsCount
            if (total <= 0) return@onDispose
            val hint = NavigationAnchorStore.consumeFreshExitHint(routeKey)
            val snap = buildLazySnapshot(
                routeKey = routeKey,
                subKey = subKey,
                index = gridState.firstVisibleItemIndex,
                offsetPx = gridState.firstVisibleItemScrollOffset,
                itemKeys = itemKeysState.value,
                headerCount = headerCountState.value,
                totalItemCount = total,
                queueSourceKey = null,
                sourceGen = sourceGenState.value,
                accountGen = accountGenState.value,
                exitReason = hint?.first ?: ExitReason.BACKGROUNDED,
                focusedItemKey = hint?.second,
            )
            NavigationAnchorStore.save(snap)
        }
    }

    LaunchedEffect(routeKey, subKey, isContentReady, activeEnabled, effectiveReturnMode, smartPredictionEnabled) {
        if (!activeEnabled) {
            pendingRestore = false
            return@LaunchedEffect
        }
        if (!isContentReady || initializedEntry) return@LaunchedEffect
        initializedEntry = true
        val isInPlaceSubSwitch = lastRestoredSubKey != null && lastRestoredSubKey != subKey
        lastRestoredSubKey = subKey

        try {
            val snapshot = NavigationAnchorStore.get(routeKey, subKey)
                ?: if (subKey.isNotBlank()) NavigationAnchorStore.get(routeKey, "") else null
            val keys = itemKeysState.value
            val strategy = ReturnIntentPredictor.predict(
                snapshot = snapshot,
                ctx = ReturnContext(
                    mode = effectiveReturnMode,
                    smartPredictionEnabled = smartPredictionEnabled,
                    currentSourceGen = sourceGenState.value,
                    currentAccountGen = accountGenState.value,
                    nowMs = currentTimeMillis(),
                    currentItemKeys = keys,
                    currentItemCount = keys.size,
                ),
            )
            when (strategy) {
                ReturnStrategy.StayAtTop -> {
                    if (isInPlaceSubSwitch && (gridState.firstVisibleItemIndex > 0 || gridState.firstVisibleItemScrollOffset > 0)) {
                        runCatching { gridState.scrollToItem(0, 0) }
                    }
                }
                is ReturnStrategy.RestoreAnchor -> {
                    val targetGridIdx = (strategy.targetIndex + headerCountState.value).coerceAtLeast(0)
                    if (targetGridIdx > 0 || strategy.offsetPx > 0) {
                        val shouldAnimate = !hadContentAtEntry || strategy.reconciledFromDeletion
                        if (shouldAnimate) {
                            awaitTransitionSettled(navVisibilityScope)
                            runCatching { smoothScrollToItem(gridState, targetGridIdx, strategy.offsetPx) }
                        } else {
                            val alreadyAligned = gridState.firstVisibleItemIndex == targetGridIdx &&
                                abs(gridState.firstVisibleItemScrollOffset - strategy.offsetPx) <= 4
                            if (!alreadyAligned) {
                                runCatching {
                                    ensureLazyGridItemsReady(gridState)
                                    val total = gridState.layoutInfo.totalItemsCount
                                    val clamped = if (total > 0) targetGridIdx.coerceIn(0, total - 1) else targetGridIdx
                                    if (gridState.firstVisibleItemIndex != clamped ||
                                        abs(gridState.firstVisibleItemScrollOffset - strategy.offsetPx) > 4
                                    ) {
                                        gridState.scrollToItem(clamped, strategy.offsetPx)
                                    }
                                }
                            }
                        }
                    } else if (isInPlaceSubSwitch && (gridState.firstVisibleItemIndex > 0 || gridState.firstVisibleItemScrollOffset > 0)) {
                        runCatching { gridState.scrollToItem(0, 0) }
                    }
                }
                is ReturnStrategy.OfferResumePill -> {
                    if (isInPlaceSubSwitch && (gridState.firstVisibleItemIndex > 0 || gridState.firstVisibleItemScrollOffset > 0)) {
                        runCatching { gridState.scrollToItem(0, 0) }
                    }
                    val targetGridIdx = (strategy.targetIndex + headerCountState.value).coerceAtLeast(0)
                    if (targetGridIdx > 0) {
                        awaitTransitionSettled(navVisibilityScope)
                        activePill = SmartScrollPill.ResumePosition(
                            targetIndex = targetGridIdx,
                            offsetPx = strategy.offsetPx,
                            scrollValuePx = 0,
                            displayPosition = strategy.displayPositionHint,
                        )
                    }
                }
                else -> Unit
            }
        } finally {
            pendingRestore = false
        }
    }

    var handledTabTapNonce by remember(routeKey, subKey) { mutableIntStateOf(activeTabTapNonce) }
    LaunchedEffect(activeTabTapNonce, respondToActiveTabTap) {
        if (activeTabTapNonce == handledTabTapNonce) return@LaunchedEffect
        handledTabTapNonce = activeTabTapNonce
        if (!respondToActiveTabTap || !surfaceActiveState.value) return@LaunchedEffect
        activePill = null
        if (gridState.firstVisibleItemIndex > 0 || gridState.firstVisibleItemScrollOffset > 0) {
            runCatching { smoothScrollToItem(gridState, 0) }
        }
    }

    val scope = rememberCoroutineScope()
    return remember(gridState, routeKey, scope) {
        SmartLazyGridHandle(
            gridState = gridState,
            routeKey = routeKey,
            onDismissPill = { activePill = null },
            onTriggerPill = {
                val pill = activePill as? SmartScrollPill.ResumePosition ?: return@SmartLazyGridHandle
                activePill = null
                scope.launch {
                    runCatching { smoothScrollToItem(gridState, pill.targetIndex, pill.offsetPx) }
                }
            },
            pillState = { activePill },
        )
    }
}

/**
 * 为被返回定位的目标条目提供短暂温柔的脉冲底色高亮。
 */
@Composable
fun Modifier.smartScrollHighlight(active: Boolean): Modifier {
    if (!active) return this
    val flash = remember { Animatable(0f) }
    val color = MaterialTheme.colorScheme.primary
    LaunchedEffect(active) {
        flash.animateTo(0.16f, tween(durationMillis = 180, easing = CpMotion.StandardDecelerateEasing))
        flash.animateTo(0f, tween(durationMillis = 720, easing = CpMotion.EmphasizedDecelerateEasing))
    }
    return drawWithContent {
        drawContent()
        if (flash.value > 0.005f) {
            drawRect(color.copy(alpha = flash.value))
        }
    }
}

/**
 * 轻量悬浮提示胶囊：用于重进长列表时的「续看上次位置」或浏览远处时的「定位到正在播放」。
 */
@Composable
fun BoxScope.SmartScrollActionPill(
    pill: SmartScrollPill?,
    onAction: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    bottomPadding: Dp = 16.dp,
    compactCircle: Boolean = false,
) {
    val s = cpStrings()
    val tailSpace = LocalMiniPlayerTailSpace.current.coerceAtLeast(0.dp)
    val isDark = LocalIsDarkTheme.current
    val borderColor by animateColorAsState(
        targetValue = MaterialTheme.colorScheme.outlineVariant.copy(alpha = if (isDark) 0.25f else 0.32f),
        label = "smartPillBorder",
    )

    AnimatedVisibility(
        visible = pill != null,
        enter = fadeIn(CpMotion.effects()) + slideInVertically(CpMotion.spatial()) { it / 2 },
        exit = fadeOut(CpMotion.effects()) + slideOutVertically(CpMotion.effects()) { it / 2 },
        modifier = modifier
            .align(Alignment.BottomCenter)
            .padding(bottom = tailSpace + bottomPadding, start = 16.dp, end = 16.dp),
    ) {
        val current = pill ?: return@AnimatedVisibility
        val label = when (current) {
            is SmartScrollPill.ResumePosition ->
                if (current.displayPosition > 0) {
                    s.appearance.resumePositionPill(current.displayPosition)
                } else {
                    s.appearance.resumeScrollPill
                }
            is SmartScrollPill.JumpToPlaying -> s.appearance.jumpToNowPlayingPill
        }
        val icon = when (current) {
            is SmartScrollPill.ResumePosition -> Icons.Filled.History
            is SmartScrollPill.JumpToPlaying -> Icons.Filled.MusicNote
        }
        if (compactCircle) {
            val targetBelow = when (current) {
                is SmartScrollPill.ResumePosition -> current.targetBelow
                is SmartScrollPill.JumpToPlaying -> current.targetBelow
            }
            Surface(
                onClick = onAction,
                shape = CircleShape,
                color = cpElevatedSurface(),
                contentColor = MaterialTheme.colorScheme.onSurface,
                shadowElevation = 6.dp,
                border = BorderStroke(1.dp, borderColor),
                modifier = Modifier.size(48.dp),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.fillMaxSize(),
                ) {
                    Icon(
                        imageVector = if (targetBelow) Icons.Filled.KeyboardArrowDown else Icons.Filled.KeyboardArrowUp,
                        contentDescription = label,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(26.dp),
                    )
                }
            }
        } else {
            Surface(
                onClick = onAction,
                shape = CircleShape,
                color = cpElevatedSurface(),
                contentColor = MaterialTheme.colorScheme.onSurface,
                shadowElevation = 6.dp,
                border = BorderStroke(1.dp, borderColor),
            ) {
                Row(
                    modifier = Modifier.padding(PaddingValues(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp)),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                    CpText(
                        text = label,
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                    )
                    Spacer(Modifier.width(2.dp))
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.size(28.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = s.appearance.scrollPillDismiss,
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}
