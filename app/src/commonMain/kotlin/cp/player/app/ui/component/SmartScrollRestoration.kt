package cp.player.app.ui.component

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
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
    ) : SmartScrollPill

    data class JumpToPlaying(
        val targetIndex: Int,
        val trackId: String,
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

private const val SMOOTH_SCROLL_DIRECT_MAX_ITEMS = 24
private const val SMOOTH_SCROLL_STAGING_ITEMS = 10
private const val SMOOTH_SCROLL_DIRECT_MAX_PX = 2400
private const val SMOOTH_SCROLL_STAGING_PX = 1000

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

/**
 * 列表平滑滚动辅助：近距离直接动画滑入；跨越大段列表时先无感瞬移到目标附近，
 * 再做收尾动画滑入，既保留流畅过渡感又避免跨越数百条项时的卡顿与漫长等待。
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
    val dist = abs(clamped - current)
    if (dist > SMOOTH_SCROLL_DIRECT_MAX_ITEMS) {
        val maxIdx = (total - 1).coerceAtLeast(0)
        val staging = if (clamped > current) {
            (clamped - SMOOTH_SCROLL_STAGING_ITEMS).coerceAtLeast(0)
        } else {
            (clamped + SMOOTH_SCROLL_STAGING_ITEMS).coerceAtMost(maxIdx)
        }
        if (staging != current) {
            listState.scrollToItem(staging)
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
    val dist = abs(clamped - current)
    if (dist > SMOOTH_SCROLL_DIRECT_MAX_ITEMS) {
        val maxIdx = (total - 1).coerceAtLeast(0)
        val staging = if (clamped > current) {
            (clamped - SMOOTH_SCROLL_STAGING_ITEMS).coerceAtLeast(0)
        } else {
            (clamped + SMOOTH_SCROLL_STAGING_ITEMS).coerceAtMost(maxIdx)
        }
        if (staging != current) {
            gridState.scrollToItem(staging)
        }
    }
    gridState.animateScrollToItem(clamped, offsetPx)
}

/**
 * 常规 ScrollState 平滑滚动辅助：跨屏较远时先无感定位到目标附近再减速滑入。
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
    if (dist > SMOOTH_SCROLL_DIRECT_MAX_PX) {
        val staging = if (clamped > current) {
            (clamped - SMOOTH_SCROLL_STAGING_PX).coerceAtLeast(0)
        } else {
            (clamped + SMOOTH_SCROLL_STAGING_PX).coerceAtMost(scrollState.maxValue)
        }
        if (staging != current) {
            scrollState.scrollTo(staging)
        }
    }
    scrollState.animateScrollTo(
        value = clamped,
        animationSpec = tween(durationMillis = 360, easing = FastOutSlowInEasing),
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
    listState: LazyListState = rememberLazyListState(),
): SmartLazyListHandle {
    val featureEnabled by FeatureFlags.observe(FeatureFlag.SMART_SCROLL_RETURN).collectAsState()
    val rememberEnabled by AppModel.rememberPageScrollPositionFlow.collectAsState()
    val smartPredictionEnabled by AppModel.smartReturnPredictionFlow.collectAsState()
    val activeEnabled = featureEnabled && rememberEnabled

    val effectiveReturnMode = rememberEffectiveReturnMode(routeKey, subKey)
    val playerReturnNonce = LocalPlayerReturnNonce.current
    val activeTabTapNonce = LocalActiveTabTapNonce.current
    val sourceGen by AppModel.sourceGeneration.collectAsState()
    val accountGen by AppModel.accountGeneration.collectAsState()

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
                    val shouldAnimate = !hadContentAtEntry || isInPlaceSubSwitch || strategy.reconciledFromDeletion
                    if (targetListIdx > 0 || strategy.offsetPx > 0) {
                        if (shouldAnimate) {
                            runCatching { smoothScrollToItem(listState, targetListIdx, strategy.offsetPx) }
                        } else {
                            runCatching {
                                ensureLazyItemsReady(listState)
                                val total = listState.layoutInfo.totalItemsCount
                                val clamped = if (total > 0) targetListIdx.coerceIn(0, total - 1) else targetListIdx
                                listState.scrollToItem(clamped, strategy.offsetPx)
                            }
                        }
                    } else if (isInPlaceSubSwitch && (listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0)) {
                        runCatching { listState.scrollToItem(0, 0) }
                    }
                    if (strategy.highlightKey != null) {
                        highlightedKey = strategy.highlightKey
                    }
                    if (strategy.jumpToPlayingTrackId != null && strategy.jumpToPlayingIndex != null) {
                        activePill = SmartScrollPill.JumpToPlaying(
                            targetIndex = strategy.jumpToPlayingIndex + headerCountState.value,
                            trackId = strategy.jumpToPlayingTrackId,
                        )
                    }
                }
                is ReturnStrategy.FollowPlayback -> {
                    val targetListIdx = (strategy.targetIndex + headerCountState.value).coerceAtLeast(0)
                    runCatching { smoothScrollToItem(listState, targetListIdx) }
                    if (strategy.highlight) {
                        highlightedKey = strategy.trackId
                    }
                }
                is ReturnStrategy.OfferResumePill -> {
                    if (isInPlaceSubSwitch && (listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0)) {
                        runCatching { listState.scrollToItem(0, 0) }
                    }
                    val targetListIdx = (strategy.targetIndex + headerCountState.value).coerceAtLeast(0)
                    if (strategy.jumpToPlayingTrackId != null && strategy.jumpToPlayingIndex != null) {
                        activePill = SmartScrollPill.JumpToPlaying(
                            targetIndex = strategy.jumpToPlayingIndex + headerCountState.value,
                            trackId = strategy.jumpToPlayingTrackId,
                        )
                    } else if (targetListIdx > 0) {
                        activePill = SmartScrollPill.ResumePosition(
                            targetIndex = targetListIdx,
                            offsetPx = strategy.offsetPx,
                            scrollValuePx = strategy.scrollValuePx,
                            displayPosition = strategy.displayPositionHint,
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
                runCatching { smoothScrollToItem(listState, targetListIdx) }
                if (strategy.highlight) highlightedKey = strategy.trackId
            }
            is ReturnStrategy.RestoreAnchor -> {
                if (strategy.jumpToPlayingTrackId != null && strategy.jumpToPlayingIndex != null) {
                    activePill = SmartScrollPill.JumpToPlaying(
                        targetIndex = strategy.jumpToPlayingIndex + headerCountState.value,
                        trackId = strategy.jumpToPlayingTrackId,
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
    scrollState: ScrollState = rememberScrollState(),
): SmartScrollHandle {
    val featureEnabled by FeatureFlags.observe(FeatureFlag.SMART_SCROLL_RETURN).collectAsState()
    val rememberEnabled by AppModel.rememberPageScrollPositionFlow.collectAsState()
    val smartPredictionEnabled by AppModel.smartReturnPredictionFlow.collectAsState()
    val activeEnabled = featureEnabled && rememberEnabled

    val effectiveReturnMode = rememberEffectiveReturnMode(routeKey, subKey)
    val activeTabTapNonce = LocalActiveTabTapNonce.current
    val sourceGen by AppModel.sourceGeneration.collectAsState()
    val accountGen by AppModel.accountGeneration.collectAsState()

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
                        if (!hadContentAtEntry || isInPlaceSubSwitch || strategy.reconciledFromDeletion) {
                            runCatching { smoothScrollTo(scrollState, targetY) }
                        } else {
                            if (scrollState.maxValue == 0) {
                                withTimeoutOrNull(350L) {
                                    snapshotFlow { scrollState.maxValue }.first { it > 0 }
                                } ?: yield()
                            }
                            runCatching { scrollState.scrollTo(targetY.coerceIn(0, scrollState.maxValue)) }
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
    gridState: LazyGridState = rememberLazyGridState(),
): SmartLazyGridHandle {
    val featureEnabled by FeatureFlags.observe(FeatureFlag.SMART_SCROLL_RETURN).collectAsState()
    val rememberEnabled by AppModel.rememberPageScrollPositionFlow.collectAsState()
    val smartPredictionEnabled by AppModel.smartReturnPredictionFlow.collectAsState()
    val activeEnabled = featureEnabled && rememberEnabled

    val effectiveReturnMode = rememberEffectiveReturnMode(routeKey, subKey)
    val activeTabTapNonce = LocalActiveTabTapNonce.current
    val sourceGen by AppModel.sourceGeneration.collectAsState()
    val accountGen by AppModel.accountGeneration.collectAsState()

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
                        val shouldAnimate = !hadContentAtEntry || isInPlaceSubSwitch || strategy.reconciledFromDeletion
                        if (shouldAnimate) {
                            runCatching { smoothScrollToItem(gridState, targetGridIdx, strategy.offsetPx) }
                        } else {
                            runCatching {
                                ensureLazyGridItemsReady(gridState)
                                val total = gridState.layoutInfo.totalItemsCount
                                val clamped = if (total > 0) targetGridIdx.coerceIn(0, total - 1) else targetGridIdx
                                gridState.scrollToItem(clamped, strategy.offsetPx)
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
    val fastEffects = CpMotion.effectsFast<Float>()
    val effectsSpec = CpMotion.effects<Float>()
    LaunchedEffect(active) {
        flash.animateTo(0.24f, fastEffects)
        flash.animateTo(0.04f, effectsSpec)
        flash.animateTo(0.16f, fastEffects)
        flash.animateTo(0f, effectsSpec)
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
