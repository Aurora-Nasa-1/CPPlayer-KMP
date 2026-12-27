package cp.player.app.ui.component

import androidx.compose.foundation.ScrollState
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
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.yield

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
    val activeEnabled = featureEnabled && rememberEnabled && !LocalInspectionMode.current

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
    val activeEnabled = featureEnabled && rememberEnabled && !LocalInspectionMode.current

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
    val activeEnabled = featureEnabled && rememberEnabled && !LocalInspectionMode.current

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
