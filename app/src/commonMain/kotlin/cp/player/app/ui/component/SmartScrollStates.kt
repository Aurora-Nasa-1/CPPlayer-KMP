package cp.player.app.ui.component

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.platform.LocalInspectionMode
import cp.player.app.AppModel
import cp.player.app.presentation.navigation.ExitReason
import cp.player.app.presentation.navigation.NavigationAnchorStore
import cp.player.app.presentation.navigation.PageAnchorSnapshot
import cp.player.app.presentation.navigation.ReturnContext
import cp.player.app.presentation.navigation.ReturnIntentPredictor
import cp.player.app.presentation.navigation.ReturnMode
import cp.player.app.presentation.navigation.ReturnStrategy
import cp.player.app.ui.anim.LocalNavAnimatedVisibilityScope
import cp.player.app.ui.navigation.LocalActiveTabTapNonce
import cp.player.app.ui.navigation.LocalPlayerReturnNonce
import cp.player.app.ui.util.LocalKeyboardSurfaceActive
import cp.player.core.flags.FeatureFlag
import cp.player.core.flags.FeatureFlags
import cp.player.core.util.currentTimeMillis
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
private fun smartScrollEnabled(): Boolean {
    val featureEnabled by FeatureFlags.observe(FeatureFlag.SMART_SCROLL_RETURN).collectAsState()
    val rememberEnabled by AppModel.rememberPageScrollPositionFlow.collectAsState()
    return featureEnabled && rememberEnabled && !LocalInspectionMode.current
}

@Composable
private fun OnActiveTabReselected(routeKey: String, subKey: String, enabled: Boolean, onTap: suspend () -> Unit) {
    val nonce = LocalActiveTabTapNonce.current
    val active by rememberUpdatedState(LocalKeyboardSurfaceActive.current)
    var handled by remember(routeKey, subKey) { mutableIntStateOf(nonce) }
    LaunchedEffect(nonce, enabled) {
        if (nonce == handled) return@LaunchedEffect
        handled = nonce
        if (enabled && active) onTap()
    }
}

/** 滚动中不逐帧创建快照。恢复完成后在停稳和退出页面时共用同一套位置采集。 */
@Composable
private fun <T : Any> ObserveScrollPosition(
    state: ScrollableState,
    routeKey: String,
    subKey: String,
    enabled: Boolean,
    ready: Boolean,
    pendingRestore: () -> Boolean,
    position: () -> T,
    onScroll: () -> Unit,
    save: (T, Boolean) -> Unit,
) {
    if (!enabled) return
    key(state, routeKey, subKey) {
        val isReady by rememberUpdatedState(ready)
        val savePosition by rememberUpdatedState(save)
        LaunchedEffect(Unit) {
            snapshotFlow { if (state.isScrollInProgress) null else position() }.collect { settled ->
                if (settled == null) onScroll()
                else if (isReady && !pendingRestore()) savePosition(settled, false)
            }
        }
        DisposableEffect(Unit) {
            onDispose {
                if (isReady) savePosition(position(), true)
            }
        }
    }
}

/** 首帧已对齐时不滚动，异步加载或删除条目后按最新条数重新定位。 */
private suspend fun restoreLazyPosition(
    target: Int,
    itemCount: () -> Int,
    aligned: (Int) -> Boolean,
    scrollTo: suspend (Int) -> Unit,
) {
    if (aligned(target)) return
    awaitScrollRange(itemCount)
    val total = itemCount()
    val index = if (total > 0) target.coerceAtMost(total - 1) else target
    if (!aligned(index)) scrollTo(index)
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
    val activeEnabled = smartScrollEnabled()
    val smartPredictionEnabled by AppModel.smartReturnPredictionFlow.collectAsState()

    val effectiveReturnMode = rememberEffectiveReturnMode(routeKey, subKey)
    val playerReturnNonce = LocalPlayerReturnNonce.current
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
    val sourceGenState = rememberUpdatedState(sourceGen.toLong())
    val accountGenState = rememberUpdatedState(accountGen.toLong())

    var highlightedKey by remember(routeKey, subKey) { mutableStateOf<String?>(null) }
    var activePill by remember(routeKey, subKey) { mutableStateOf<SmartScrollPill?>(null) }
    var pendingRestore by remember(routeKey, subKey) { mutableStateOf(activeEnabled) }
    var initializedEntry by remember(routeKey, subKey) { mutableStateOf(false) }
    val hadContentAtEntry = remember(routeKey, subKey) { isContentReady }
    var lastRestoredSubKey by remember(routeKey) { mutableStateOf<String?>(null) }
    var userScrolledBeforeHint by remember(routeKey, subKey) { mutableStateOf(false) }

    val suppressFocus = activeEnabled && effectiveReturnMode == ReturnMode.POP

    ObserveScrollPosition(
        listState, routeKey, subKey, activeEnabled, isContentReady,
        pendingRestore = { pendingRestore },
        position = { listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset },
        onScroll = {
            userScrolledBeforeHint = true
            activePill = null
        },
    ) { (index, offset), exiting ->
        val total = listState.layoutInfo.totalItemsCount
        if (total == 0) return@ObserveScrollPosition
        val hint = if (exiting) NavigationAnchorStore.consumeFreshExitHint(routeKey) else null
        val snapshot = buildLazySnapshot(
            routeKey = routeKey,
            subKey = subKey,
            index = index,
            offsetPx = offset,
            itemKeys = itemKeys,
            headerCount = headerCount,
            totalItemCount = total,
            queueSourceKey = queueSourceKey,
            sourceGen = sourceGen.toLong(),
            accountGen = accountGen.toLong(),
            exitReason = hint?.first ?: ExitReason.BACKGROUNDED,
            focusedItemKey = hint?.second,
            sectionIdProvider = sectionIdOfIndex,
        )
        NavigationAnchorStore.save(snapshot)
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
        suspend fun resetOnSubSwitch() {
            if (isInPlaceSubSwitch && (listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0)) {
                listState.scrollToItem(0)
            }
        }

        try {
            val snapshot = restoreSnapshot(routeKey, subKey)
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
                ReturnStrategy.StayAtTop -> resetOnSubSwitch()
                is ReturnStrategy.RestoreAnchor -> {
                    val targetListIdx = (strategy.targetIndex + headerCountState.value).coerceAtLeast(0)
                    if (hintOnlyRestore) {
                        resetOnSubSwitch()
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
                        return@LaunchedEffect
                    }

                    val atTop = targetListIdx == 0 && strategy.offsetPx <= 0
                    val animate = !atTop && (!hadContentAtEntry || strategy.reconciledFromDeletion)
                    when {
                        atTop -> resetOnSubSwitch()
                        animate -> {
                            awaitTransitionSettled(navVisibilityScope)
                            smoothScrollToItem(listState, targetListIdx, strategy.offsetPx)
                        }
                        else -> restoreLazyPosition(
                            target = targetListIdx,
                            itemCount = { listState.layoutInfo.totalItemsCount },
                            aligned = { index ->
                                listState.firstVisibleItemIndex == index &&
                                    abs(listState.firstVisibleItemScrollOffset - strategy.offsetPx) <= 4
                            },
                        ) { listState.scrollToItem(it, strategy.offsetPx) }
                    }
                    val offerJump = strategy.jumpToPlayingTrackId != null && strategy.jumpToPlayingIndex != null
                    if (!animate && (strategy.highlightKey != null || offerJump)) awaitTransitionSettled(navVisibilityScope)
                    strategy.highlightKey?.let { highlightedKey = it }
                    if (offerJump) {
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
                        smoothScrollToItem(listState, targetListIdx)
                        if (strategy.highlight) {
                            highlightedKey = strategy.trackId
                        }
                    }
                }
                is ReturnStrategy.OfferResumePill -> {
                    resetOnSubSwitch()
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
                    smoothScrollToItem(listState, targetListIdx)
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

    OnActiveTabReselected(routeKey, subKey, respondToActiveTabTap) {
        activePill = null
        if (listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 0) {
            smoothScrollToItem(listState, 0)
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
    return remember(listState, routeKey, subKey, suppressFocus, scope) {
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
                            smoothScrollToItem(listState, pill.targetIndex, pill.offsetPx)
                            pill.highlightKey?.let { highlightedKey = it }
                        }
                        is SmartScrollPill.JumpToPlaying -> {
                            smoothScrollToItem(listState, pill.targetIndex)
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
    val activeEnabled = smartScrollEnabled()
    val smartPredictionEnabled by AppModel.smartReturnPredictionFlow.collectAsState()

    val effectiveReturnMode = rememberEffectiveReturnMode(routeKey, subKey)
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

    val sourceGenState = rememberUpdatedState(sourceGen.toLong())
    val accountGenState = rememberUpdatedState(accountGen.toLong())
    var activePill by remember(routeKey, subKey) { mutableStateOf<SmartScrollPill?>(null) }
    var pendingRestore by remember(routeKey, subKey) { mutableStateOf(activeEnabled) }
    var initializedEntry by remember(routeKey, subKey) { mutableStateOf(false) }
    val hadContentAtEntry = remember(routeKey, subKey) { isContentReady }
    var lastRestoredSubKey by remember(routeKey) { mutableStateOf<String?>(null) }

    ObserveScrollPosition(
        scrollState, routeKey, subKey, activeEnabled, isContentReady,
        pendingRestore = { pendingRestore },
        position = { scrollState.value },
        onScroll = { activePill = null },
    ) { value, exiting ->
        val maxVal = scrollState.maxValue
        val hint = if (exiting) NavigationAnchorStore.consumeFreshExitHint(routeKey) else null
        val snapshot = PageAnchorSnapshot(
            routeKey = routeKey,
            subKey = subKey,
            scrollValuePx = value,
            viewportFraction = if (maxVal > 0) value.toFloat() / maxVal else 0f,
            sectionId = resolveSectionAtScroll?.invoke(value),
            exitReason = hint?.first ?: ExitReason.BACKGROUNDED,
            focusedItemKey = hint?.second,
            sourceGen = sourceGen.toLong(),
            accountGen = accountGen.toLong(),
            savedAtMs = currentTimeMillis(),
            userScrolled = value > 24,
        )
        NavigationAnchorStore.save(snapshot, persistIfEligible = false)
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
        suspend fun resetOnSubSwitch() {
            if (isInPlaceSubSwitch && scrollState.value > 0) {
                scrollState.scrollTo(0)
            }
        }

        try {
            val snapshot = restoreSnapshot(routeKey, subKey)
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
                            smoothScrollTo(scrollState, targetY)
                        } else if (abs(scrollState.value - targetY) > 4) {
                            awaitScrollRange { scrollState.maxValue }
                            val clampedY = targetY.coerceIn(0, scrollState.maxValue)
                            if (abs(scrollState.value - clampedY) > 4) {
                                scrollState.scrollTo(clampedY)
                            }
                        }
                    } else {
                        resetOnSubSwitch()
                    }
                }
                is ReturnStrategy.OfferResumePill -> {
                    resetOnSubSwitch()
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
                ReturnStrategy.StayAtTop -> resetOnSubSwitch()
                else -> Unit
            }
        } finally {
            pendingRestore = false
        }
    }

    OnActiveTabReselected(routeKey, subKey, respondToActiveTabTap) {
        activePill = null
        if (scrollState.value > 0) {
            smoothScrollTo(scrollState, 0)
        }
    }

    LaunchedEffect(activePill) {
        if (activePill != null) {
            delay(4_500L)
            activePill = null
        }
    }

    val scope = rememberCoroutineScope()
    return remember(scrollState, routeKey, subKey, scope) {
        SmartScrollHandle(
            scrollState = scrollState,
            routeKey = routeKey,
            onDismissPill = { activePill = null },
            onTriggerPill = {
                val pill = activePill as? SmartScrollPill.ResumePosition ?: return@SmartScrollHandle
                activePill = null
                scope.launch {
                    smoothScrollTo(scrollState, pill.scrollValuePx)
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
    val activeEnabled = smartScrollEnabled()
    val smartPredictionEnabled by AppModel.smartReturnPredictionFlow.collectAsState()

    val effectiveReturnMode = rememberEffectiveReturnMode(routeKey, subKey)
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
    val sourceGenState = rememberUpdatedState(sourceGen.toLong())
    val accountGenState = rememberUpdatedState(accountGen.toLong())

    var activePill by remember(routeKey, subKey) { mutableStateOf<SmartScrollPill?>(null) }
    var pendingRestore by remember(routeKey, subKey) { mutableStateOf(activeEnabled) }
    var initializedEntry by remember(routeKey, subKey) { mutableStateOf(false) }
    val hadContentAtEntry = remember(routeKey, subKey) { isContentReady }
    var lastRestoredSubKey by remember(routeKey) { mutableStateOf<String?>(null) }

    ObserveScrollPosition(
        gridState, routeKey, subKey, activeEnabled, isContentReady,
        pendingRestore = { pendingRestore },
        position = { gridState.firstVisibleItemIndex to gridState.firstVisibleItemScrollOffset },
        onScroll = { activePill = null },
    ) { (index, offset), exiting ->
        val total = gridState.layoutInfo.totalItemsCount
        if (total == 0) return@ObserveScrollPosition
        val hint = if (exiting) NavigationAnchorStore.consumeFreshExitHint(routeKey) else null
        val snapshot = buildLazySnapshot(
            routeKey = routeKey,
            subKey = subKey,
            index = index,
            offsetPx = offset,
            itemKeys = itemKeys,
            headerCount = headerCount,
            totalItemCount = total,
            queueSourceKey = null,
            sourceGen = sourceGen.toLong(),
            accountGen = accountGen.toLong(),
            exitReason = hint?.first ?: ExitReason.BACKGROUNDED,
            focusedItemKey = hint?.second,
        )
        NavigationAnchorStore.save(snapshot)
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
        suspend fun resetOnSubSwitch() {
            if (isInPlaceSubSwitch && (gridState.firstVisibleItemIndex > 0 || gridState.firstVisibleItemScrollOffset > 0)) {
                gridState.scrollToItem(0)
            }
        }

        try {
            val snapshot = restoreSnapshot(routeKey, subKey)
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
                ReturnStrategy.StayAtTop -> resetOnSubSwitch()
                is ReturnStrategy.RestoreAnchor -> {
                    val targetGridIdx = (strategy.targetIndex + headerCountState.value).coerceAtLeast(0)
                    if (targetGridIdx > 0 || strategy.offsetPx > 0) {
                        val shouldAnimate = !hadContentAtEntry || strategy.reconciledFromDeletion
                        if (shouldAnimate) {
                            awaitTransitionSettled(navVisibilityScope)
                            smoothScrollToItem(gridState, targetGridIdx, strategy.offsetPx)
                        } else {
                            restoreLazyPosition(
                                target = targetGridIdx,
                                itemCount = { gridState.layoutInfo.totalItemsCount },
                                aligned = { index ->
                                    gridState.firstVisibleItemIndex == index &&
                                        abs(gridState.firstVisibleItemScrollOffset - strategy.offsetPx) <= 4
                                },
                            ) { gridState.scrollToItem(it, strategy.offsetPx) }
                        }
                    } else {
                        resetOnSubSwitch()
                    }
                }
                is ReturnStrategy.OfferResumePill -> {
                    resetOnSubSwitch()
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

    OnActiveTabReselected(routeKey, subKey, respondToActiveTabTap) {
        activePill = null
        if (gridState.firstVisibleItemIndex > 0 || gridState.firstVisibleItemScrollOffset > 0) {
            smoothScrollToItem(gridState, 0)
        }
    }

    val scope = rememberCoroutineScope()
    return remember(gridState, routeKey, subKey, scope) {
        SmartLazyGridHandle(
            gridState = gridState,
            routeKey = routeKey,
            onDismissPill = { activePill = null },
            onTriggerPill = {
                val pill = activePill as? SmartScrollPill.ResumePosition ?: return@SmartLazyGridHandle
                activePill = null
                scope.launch {
                    smoothScrollToItem(gridState, pill.targetIndex, pill.offsetPx)
                }
            },
            pillState = { activePill },
        )
    }
}
