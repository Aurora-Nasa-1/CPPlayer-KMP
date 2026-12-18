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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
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
import cp.player.app.ui.navigation.LocalPageReturnMode
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.LocalIsDarkTheme
import cp.player.app.ui.theme.cpElevatedSurface
import cp.player.core.util.currentTimeMillis
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.yield
import kotlin.math.abs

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

internal const val SMART_HINT_DELAY_MS = 600L

/**
 * 等待所在路由/面板的转场动画彻底稳定（进入 Visible 且不再运行），
 * 避免平滑滚动跳转、脉冲高亮或续看胶囊与页面切换动画并发叠加，
 * 也防止预测性返回手势拖拽预览期间提前误触发。
 */
internal suspend fun awaitTransitionSettled(scope: AnimatedVisibilityScope?) {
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

internal suspend fun ensureLazyItemsReady(listState: LazyListState) {
    if (listState.layoutInfo.totalItemsCount == 0) {
        withTimeoutOrNull(350L) {
            snapshotFlow { listState.layoutInfo.totalItemsCount }.first { it > 0 }
        } ?: yield()
    }
}

internal suspend fun ensureLazyGridItemsReady(gridState: LazyGridState) {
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
internal suspend fun smoothScrollToItem(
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
internal suspend fun smoothScrollToItem(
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
internal suspend fun smoothScrollTo(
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

internal fun currentPlaybackContext(): PlaybackExitContext? {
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

internal fun buildLazySnapshot(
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
internal fun rememberEffectiveReturnMode(routeKey: String, subKey: String): ReturnMode {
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

internal fun resolveInitialRestoreAnchor(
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

// rememberSmartLazyListState / rememberSmartScrollState / rememberSmartLazyGridState 见 SmartScrollStates.kt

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
