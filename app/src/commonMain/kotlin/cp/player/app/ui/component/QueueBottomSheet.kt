@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package cp.player.app.ui.component

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Autorenew
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.DragIndicator
import androidx.compose.material.icons.rounded.LocationSearching
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.ToggleButtonShapes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import coil3.compose.AsyncImage
import cp.player.app.AppModel
import cp.player.app.i18n.cpStrings
import cp.player.app.platform.BackHandler
import cp.player.app.platform.shareText
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.LocalIsDarkTheme
import cp.player.app.ui.util.RegisterPageSearchFocus
import cp.player.app.ui.util.rememberCoverImageRequest
import cp.player.core.ai.AiConfigManager
import cp.player.core.ai.AiFeatureId
import cp.player.core.music.CPMediaId
import cp.player.core.music.TrackSummary
import cp.player.core.playback.PlaybackUiState
import cp.player.core.playback.QueueItem
import cp.player.core.playback.RepeatMode
import kotlinx.coroutines.launch

/** 顶部抬头区的层级底色（与列表层拉开明确明度差）。 */
@Composable
private fun queueHeaderLayerColor(): Color = if (LocalIsDarkTheme.current) {
    MaterialTheme.colorScheme.surfaceContainer
} else {
    MaterialTheme.colorScheme.surfaceContainerHigh
}

/** 歌曲列表容器的层级底色（承托默认大圆角歌曲卡片）。 */
@Composable
private fun queueListLayerColor(): Color = if (LocalIsDarkTheme.current) {
    MaterialTheme.colorScheme.surface
} else {
    MaterialTheme.colorScheme.surfaceContainerLow
}

/** 歌曲列表单行的卡片底色。 */
@Composable
private fun queueRowCardColor(): Color = if (LocalIsDarkTheme.current) {
    MaterialTheme.colorScheme.surfaceContainerHigh
} else {
    MaterialTheme.colorScheme.surfaceContainerLowest
}

/**
 * 播放队列在横屏与三栏中直接嵌入。传入 [onDismiss] 时改由桌面侧栏或手机底部弹层承载。
 * 只在队列可见时订阅续播配置，三个入口使用同一套开关和回调。
 */
@Composable
internal fun PlayerQueue(
    state: PlaybackUiState,
    onPlayAt: (Int) -> Unit,
    onRemove: (Int) -> Unit,
    onMove: (Int, Int) -> Unit,
    onClear: () -> Unit,
    onShuffle: (() -> Unit)? = null,
    onRepeat: (() -> Unit)? = null,
    onDismiss: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val aiConfig by AiConfigManager.instance.configFlow.collectAsState()
    val continuing by AppModel.queueContinueLoadingFlow.collectAsState()
    val canContinue = aiConfig.isFeatureEnabled(AiFeatureId.QUEUE_CONTINUE)
    val content: @Composable (Modifier, (() -> Unit)?) -> Unit = { container, onClose ->
        QueueContent(
            queue = state.queue,
            currentIndex = state.currentIndex,
            onPlayAt = onPlayAt,
            onRemove = onRemove,
            onMove = onMove,
            onClear = onClear,
            onClose = onClose,
            shuffleEnabled = state.shuffleEnabled,
            repeatMode = state.repeatMode,
            onShuffle = onShuffle,
            onRepeat = onRepeat,
            onContinueListening = if (canContinue) ({ AppModel.continueListeningWithAi() }) else null,
            isContinuingListening = continuing,
            autoContinueEnabled = aiConfig.queueContinueAuto,
            onToggleAutoContinue = if (canContinue) AppModel::toggleQueueContinueAuto else null,
            modifier = container,
        )
    }
    when {
        onDismiss == null -> content(modifier, null)
        LocalWindowChromeActive.current -> DesktopRightSideDrawer(onDismissRequest = onDismiss) {
            content(Modifier.weight(1f).fillMaxWidth(), onDismiss)
        }
        // 手机端由下滑或蒙层关闭，不重复显示关闭按钮。
        else -> LegacyModalBottomSheet(
            onDismissRequest = onDismiss,
            bottomPadding = 0.dp,
            skipPartiallyExpanded = true,
            containerColor = queueHeaderLayerColor(),
        ) { content(Modifier, null) }
    }
}

/**
 * 播放队列内容本体：提供分层双色容器、大圆角歌曲列表、搜索、拖拽重排与底部 M3E 悬浮按钮组。
 */
@Composable
fun QueueContent(
    queue: List<QueueItem>,
    currentIndex: Int,
    onPlayAt: (Int) -> Unit,
    onRemove: (Int) -> Unit,
    onMove: (Int, Int) -> Unit,
    onClear: () -> Unit,
    onClose: (() -> Unit)? = null,
    shuffleEnabled: Boolean = false,
    repeatMode: RepeatMode = RepeatMode.OFF,
    onShuffle: (() -> Unit)? = null,
    onRepeat: (() -> Unit)? = null,
    onContinueListening: (() -> Unit)? = null,
    isContinuingListening: Boolean = false,
    autoContinueEnabled: Boolean = false,
    onToggleAutoContinue: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val isDark = LocalIsDarkTheme.current
    val colors = MaterialTheme.colorScheme
    val headerColor = queueHeaderLayerColor()
    val listLayerColor = queueListLayerColor()
    val rowCardColor = queueRowCardColor()

    var showSaveSheet by remember { mutableStateOf(false) }
    var showLocalSaveDialog by remember { mutableStateOf(false) }
    var showMoreOverlay by remember { mutableStateOf(false) }
    var addToPlaylistTarget by remember { mutableStateOf<QueueItem?>(null) }
    var addToLocalPlaylistTarget by remember { mutableStateOf<QueueItem?>(null) }
    var detailTarget by remember { mutableStateOf<QueueItem?>(null) }
    var editTarget by remember { mutableStateOf<TrackSummary?>(null) }
    var optionsTarget by remember { mutableStateOf<Pair<Int, QueueItem>?>(null) }
    // 「清空队列」二次确认，防止误触。
    val confirm = rememberConfirmState()
    val s = cpStrings()

    var searchQuery by remember { mutableStateOf("") }
    var isSearchActive by remember { mutableStateOf(false) }
    var searchFocusNonce by remember { mutableIntStateOf(0) }
    val searchFocusRequester = remember { FocusRequester() }
    RegisterPageSearchFocus(enabled = queue.isNotEmpty()) {
        isSearchActive = true
        searchFocusNonce += 1
        true
    }
    val endSearch = {
        isSearchActive = false
        searchQuery = ""
    }
    val toggleSearch = {
        if (isSearchActive) endSearch() else isSearchActive = true
    }
    BackHandler(enabled = showMoreOverlay) {
        showMoreOverlay = false
    }
    BackHandler(enabled = isSearchActive && !showMoreOverlay, onBack = endSearch)

    // 保留原始下标，确保点击播放或移除时操作的是正确的队列项
    val indexedQueue = remember(queue) { queue.mapIndexed { index, item -> index to item } }
    val filteredQueue = remember(indexedQueue, searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) indexedQueue
        else indexedQueue.filter { (_, item) ->
            item.title.contains(q, ignoreCase = true) ||
                item.artist.contains(q, ignoreCase = true)
        }
    }

    // 为队列项生成稳定且唯一的 key：杜绝重复 key 异常的同时，
    // 坚决不能在 key 中混入当前下标（例如 "$idx:${it.mediaId}"）。
    val stableKeys = remember(queue) {
        val counts = mutableMapOf<String, Int>()
        queue.map { item ->
            val count = counts.getOrElse(item.mediaId) { 0 }
            counts[item.mediaId] = count + 1
            if (count == 0) item.mediaId else "${item.mediaId}#$count"
        }
    }

    // 拖拽换位与长列表边缘自动滚动联动：拖到视口边缘时自动滚动，支持跨屏长距离重排
    val onMoveAndScroll: (Int, Int) -> Unit = { from, to ->
        onMove(from, to)
        val layoutInfo = listState.layoutInfo
        val visibleItems = layoutInfo.visibleItemsInfo
        val firstVisible = visibleItems.firstOrNull()?.index ?: 0
        val lastVisible = visibleItems.lastOrNull()?.index ?: 0
        if (to <= firstVisible + 1 && to > 0) {
            scope.launch { listState.animateScrollToItem((to - 1).coerceAtLeast(0)) }
        } else if (to >= lastVisible - 1 && to < queue.size - 1) {
            scope.launch { listState.animateScrollToItem((to + 1).coerceAtMost(queue.lastIndex)) }
        }
    }

    // 两种高度共用同一组操作，尤其是本地/云端保存分流和清空前的二次确认。
    val queueActions = listOf(
        CpContextMenuItem(
            label = s.player.locateCurrent,
            icon = Icons.Rounded.LocationSearching,
            enabled = currentIndex in queue.indices,
            onClick = {
                val visibleIndex = filteredQueue.indexOfFirst { it.first == currentIndex }
                if (visibleIndex >= 0) {
                    scope.launch { listState.animateScrollToItem(visibleIndex) }
                } else if (currentIndex in queue.indices) {
                    endSearch()
                    listState.requestScrollToItem(currentIndex)
                }
            },
        ),
        CpContextMenuItem(
            label = s.player.saveAsPlaylist,
            icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
            enabled = queue.isNotEmpty(),
            onClick = {
                val isAllLocal = queue.all { CPMediaId.isLocal(it.mediaId) }
                if (isAllLocal) showLocalSaveDialog = true else showSaveSheet = true
            },
        ),
        CpContextMenuItem(
            label = s.player.clearQueue,
            icon = Icons.Rounded.DeleteSweep,
            enabled = queue.isNotEmpty(),
            danger = true,
            onClick = {
                confirm.request(
                    title = s.player.queueClearTitle,
                    message = s.player.queueClearMessage(queue.size),
                    confirmLabel = s.player.clearQueue,
                    onConfirm = onClear,
                )
            },
        ),
    )

    val searchField: @Composable (Modifier) -> Unit = { fieldModifier ->
        CpSearchField(
            query = searchQuery,
            onQueryChange = { searchQuery = it },
            onSubmit = {},
            modifier = fieldModifier,
            placeholder = s.player.searchQueue,
            textStyle = MaterialTheme.typography.bodyMedium,
            containerColor = rowCardColor,
            focusRequester = searchFocusRequester,
            height = CpSpacing.touchTarget,
            onEscape = {
                endSearch()
                true
            },
        )
    }

    val containerShape = cp.player.app.ui.theme.rememberCpCornerShape(topStart = 28.dp, topEnd = 28.dp)

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .clip(containerShape)
            .background(headerColor),
    ) {
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        // 仅当标题、首行歌曲和悬浮栏无法同时容纳时收起操作区，列表仍使用常规样式。
        val rows = if (isSearchActive) 3 else 2
        val headerHeight = 28.dp + CpSpacing.touchTarget * rows + 8.dp * (rows - 1)
        val firstSongHeight = 16.dp + CpSpacing.touchTarget * scale
        val compactHeader = maxHeight < headerHeight + 14.dp + firstSongHeight + 68.dp + 14.dp
        val compact = false
        val iconOnlyActions = maxWidth < 360.dp * scale
        LaunchedEffect(isSearchActive, searchFocusNonce, compactHeader) {
            if (isSearchActive) searchFocusRequester.requestFocus()
        }
        Column(Modifier.fillMaxWidth()) {
            if (compactHeader) {
                CompactQueueHeader(
                    count = queue.size,
                    searchActive = isSearchActive,
                    onToggleSearch = toggleSearch,
                    searchField = searchField,
                    onClose = onClose,
                    menuOpen = showMoreOverlay,
                    onMenuOpenChange = { showMoreOverlay = it },
                    shuffleEnabled = shuffleEnabled,
                    repeatMode = repeatMode,
                    onShuffle = onShuffle,
                    onRepeat = onRepeat,
                    onContinueListening = onContinueListening,
                    isContinuingListening = isContinuingListening,
                    autoContinueEnabled = autoContinueEnabled,
                    onToggleAutoContinue = onToggleAutoContinue,
                    queueActions = queueActions,
                )
            } else {
                // ── 上层抬头区：独立底色 + 圆角承载标题、搜索与续播动作 ──
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CpText(
                            s.player.queueUpNext,
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold,
                            color = colors.onSurface,
                            maxLines = 1,
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            if (queue.isNotEmpty()) {
                                IconButton(onClick = toggleSearch) {
                                    Icon(
                                        imageVector = if (isSearchActive) Icons.Rounded.Close else Icons.Rounded.Search,
                                        contentDescription = s.player.searchQueue,
                                        tint = if (isSearchActive) colors.primary else colors.onSurfaceVariant,
                                    )
                                }
                            }
                            if (onClose != null) {
                                IconButton(onClick = onClose) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = s.common.close,
                                        tint = colors.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CpText(
                            if (searchQuery.isNotBlank()) "${filteredQueue.size} / ${queue.size}" else s.player.queueCount(queue.size),
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                        )
                        QueueContinueControls(
                            iconOnly = iconOnlyActions,
                            autoEnabled = autoContinueEnabled,
                            onToggle = onToggleAutoContinue,
                            loading = isContinuingListening,
                            onContinue = onContinueListening,
                        )
                    }

                    if (isSearchActive) searchField(Modifier.fillMaxWidth())
                }

            }

            // ── 下层歌曲列表区：独立颜色层级 + 大圆角上缘，与抬头区形成清晰对比 ──
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false),
                shape = containerShape,
                color = listLayerColor,
            ) {
                LazyScrollColumn(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp),
                    state = listState,
                    contentPadding = PaddingValues(top = 14.dp, bottom = if (compactHeader) 14.dp else 108.dp),
                    verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 8.dp),
                ) {
                    if (filteredQueue.isEmpty()) {
                        item {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 32.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                CpText(
                                    if (searchQuery.isBlank()) s.player.queueEmptyHint else s.player.queueNoMatchHint,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                )
                                if (searchQuery.isBlank() && onContinueListening != null) {
                                    FilledTonalButton(
                                        onClick = { if (!isContinuingListening) onContinueListening() },
                                        enabled = !isContinuingListening,
                                    ) {
                                        if (isContinuingListening) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(16.dp),
                                                strokeWidth = 2.dp,
                                            )
                                        } else {
                                            Icon(
                                                imageVector = Icons.Rounded.AutoAwesome,
                                                contentDescription = null,
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                        Spacer(Modifier.width(6.dp))
                                        CpText(
                                            text = if (isContinuingListening) s.ai.queueContinueLoading else s.ai.queueContinueAction,
                                        )
                                    }
                                }
                            }
                        }
                    }
                    val canDrag = searchQuery.isBlank() && queue.size > 1
                    itemsIndexed(
                        filteredQueue,
                        key = { _, (originalIndex, it) -> stableKeys.getOrNull(originalIndex) ?: it.mediaId },
                    ) { _, (originalIndex, item) ->
                        val isCurrent = originalIndex == currentIndex
                        QueueRow(
                            item = item,
                            isCurrent = isCurrent,
                            index = originalIndex,
                            queueSize = queue.size,
                            canDrag = canDrag,
                            cardColor = rowCardColor,
                            onPlay = { onPlayAt(originalIndex) },
                            onRemove = { onRemove(originalIndex) },
                            onOptions = { optionsTarget = originalIndex to item },
                            onMove = onMoveAndScroll,
                            contextMenu = buildList {
                                add(CpContextMenuItem(s.player.play, Icons.Rounded.PlayArrow, onClick = { onPlayAt(originalIndex) }))
                                add(CpContextMenuItem(s.player.share, Icons.Rounded.Share, onClick = item::share))
                                add(CpContextMenuSeparator)
                                add(
                                    CpContextMenuItem(
                                        s.player.removeFromQueue,
                                        Icons.Rounded.Close,
                                        onClick = { onRemove(originalIndex) },
                                        danger = true,
                                    ),
                                )
                            },
                            modifier = Modifier.animateItem(),
                        )
                    }
                }
            }
        }

        if (!compactHeader) {
            // ── 更多操作浮层：从上而下的渐暗背景 + 底部三个悬浮矩形按钮 ──
            AnimatedVisibility(
                visible = showMoreOverlay,
                enter = fadeIn(CpMotion.effectsFast()),
                exit = fadeOut(CpMotion.effectsFast()),
                modifier = Modifier.matchParentSize(),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color.Black.copy(alpha = if (isDark) 0.14f else 0.06f),
                                    Color.Black.copy(alpha = if (isDark) 0.56f else 0.34f),
                                    Color.Black.copy(alpha = if (isDark) 0.88f else 0.72f),
                                ),
                            ),
                        )
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { showMoreOverlay = false },
                        ),
                )
            }

            AnimatedVisibility(
                visible = showMoreOverlay,
                enter = slideInVertically(CpMotion.spatialFast()) { it / 2 } + fadeIn(CpMotion.effectsFast()),
                exit = slideOutVertically(CpMotion.spatialFast()) { it / 2 } + fadeOut(CpMotion.effectsFast()),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(start = 16.dp, end = 16.dp, bottom = 94.dp),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    queueActions.forEach { action ->
                        QueueOverlayActionButton(
                            icon = requireNotNull(action.icon),
                            label = action.label,
                            enabled = action.enabled,
                            danger = action.danger,
                            onClick = {
                                showMoreOverlay = false
                                action.onClick()
                            },
                        )
                    }
                }
            }

            // ── 底部无阴影加大悬浮栏：M3E 连通按钮组（随机 / 循环）+ 右侧「更多」按钮 ──
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                QueueFloatingToolbar {
                    val standalone = ToggleButtonShapes(
                        shape = CircleShape,
                        pressedShape = RoundedCornerShape(16.dp),
                        checkedShape = RoundedCornerShape(16.dp),
                    )
                    if (onShuffle != null || onRepeat != null) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
                        ) {
                            val toggleColors = ToggleButtonDefaults.colors(
                                containerColor = colors.surfaceContainer,
                                contentColor = colors.onSurface,
                                checkedContainerColor = colors.primaryContainer,
                                checkedContentColor = colors.onPrimaryContainer,
                            )
                            if (onShuffle != null) {
                                ToggleButton(
                                    checked = shuffleEnabled,
                                    onCheckedChange = { onShuffle() },
                                    shapes = if (onRepeat == null) standalone else ButtonGroupDefaults.connectedLeadingButtonShapes(),
                                    colors = toggleColors,
                                    contentPadding = PaddingValues(horizontal = 18.dp, vertical = 0.dp),
                                    modifier = Modifier
                                        .height(52.dp)
                                        .widthIn(min = 60.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Shuffle,
                                        contentDescription = s.player.shuffle,
                                        modifier = Modifier.size(24.dp),
                                    )
                                }
                            }
                            if (onRepeat != null) {
                                ToggleButton(
                                    checked = repeatMode != RepeatMode.OFF,
                                    onCheckedChange = { onRepeat() },
                                    shapes = if (onShuffle == null) standalone else ButtonGroupDefaults.connectedTrailingButtonShapes(),
                                    colors = toggleColors,
                                    contentPadding = PaddingValues(horizontal = 18.dp, vertical = 0.dp),
                                    modifier = Modifier
                                        .height(52.dp)
                                        .widthIn(min = 60.dp),
                                ) {
                                    Icon(
                                        imageVector = if (repeatMode == RepeatMode.ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                                        contentDescription = s.player.repeat,
                                        modifier = Modifier.size(24.dp),
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                    }
                    ToggleButton(
                        checked = showMoreOverlay,
                        onCheckedChange = { showMoreOverlay = it },
                        shapes = standalone,
                        colors = ToggleButtonDefaults.colors(
                            containerColor = colors.secondaryContainer,
                            contentColor = colors.onSecondaryContainer,
                            checkedContainerColor = colors.primary,
                            checkedContentColor = colors.onPrimary,
                        ),
                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 0.dp),
                        modifier = Modifier
                            .height(52.dp)
                            .widthIn(min = 64.dp),
                    ) {
                        Icon(
                            imageVector = if (showMoreOverlay) Icons.Rounded.Close else Icons.Rounded.MoreHoriz,
                            contentDescription = if (showMoreOverlay) s.common.close else s.player.more,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }
            }
        }
    }

    if (showSaveSheet) {
        AddToPlaylistSheet(
            trackIds = queue.map { it.mediaId },
            onDismiss = { showSaveSheet = false },
            title = s.player.saveAsPlaylist,
        )
    }

    if (showLocalSaveDialog) {
        val paths = remember(queue) {
            queue.map { CPMediaId.toRawResourceId(it.mediaId) }.filter(String::isNotBlank)
        }
        AddToLocalPlaylistDialog(
            trackPaths = paths,
            onDismiss = { showLocalSaveDialog = false },
        )
    }

    optionsTarget?.let { (index, item) ->
        val likedIds by AppModel.playback.likedIds.collectAsState()
        val track = item.toTrackSummary(preserveMediaId = true)
        val isLocal = CPMediaId.isLocal(item.mediaId)
        SongOptionsSheet(
            songName = item.title,
            artistName = item.artist,
            trackInfo = track,
            isFavorite = !isLocal && AppModel.isTrackLiked(item.mediaId, likedIds),
            isDownloaded = isLocal || AppModel.isDownloaded(item.mediaId),
            onDismiss = { optionsTarget = null },
            onPlay = { onPlayAt(index) },
            onToggleFavorite = {
                scope.launch {
                    if (isLocal) {
                        AppModel.toggleFavoriteOf(item.mediaId)
                    } else {
                        AppModel.playback.toggleFavoriteFor(item.mediaId)
                    }
                }
            },
            onAddToQueue = {
                scope.launch {
                    AppModel.playback.addToQueue(item.mediaId)
                }
            },
            onPlayNext = {
                scope.launch {
                    AppModel.playback.addNextToQueue(item.mediaId)
                }
            },
            onAddToPlaylist = {
                if (isLocal) {
                    addToLocalPlaylistTarget = item
                } else {
                    addToPlaylistTarget = item
                }
            },
            onRemoveFromQueue = {
                optionsTarget = null
                onRemove(index)
            },
            onDownload = { AppModel.downloadTrack(track) },
            onShowInfo = { detailTarget = item },
            onEditMetadata = { editTarget = track },
            onShare = item::share,
            coverUrl = item.coverUrl,
        )
    }

    addToPlaylistTarget?.let { item ->
        AddToPlaylistSheet(
            trackId = item.mediaId,
            onDismiss = { addToPlaylistTarget = null },
        )
    }

    addToLocalPlaylistTarget?.let { item ->
        AddToLocalPlaylistDialog(
            trackPaths = listOf(CPMediaId.toRawResourceId(item.mediaId)),
            onDismiss = { addToLocalPlaylistTarget = null },
        )
    }

    detailTarget?.let { item ->
        SongDetailInfoDialog(
            track = item.toTrackSummary(),
            onDismiss = { detailTarget = null },
        )
    }

    editTarget?.let { track ->
        SongMetadataEditorDialog(
            track = AppModel.trackMetadata.applyTo(track),
            onDismiss = { editTarget = null },
        )
    }

    CpConfirmHost(confirm)
}

/** 避免两枚文本按钮在大字号下挤掉歌曲计数，或把右侧操作压成一条窄缝。 */
@Composable
private fun QueueContinueControls(
    iconOnly: Boolean,
    autoEnabled: Boolean,
    onToggle: (() -> Unit)?,
    loading: Boolean,
    onContinue: (() -> Unit)?,
) {
    val labels = cpStrings().ai
    if (onToggle != null) {
        if (iconOnly) {
            FilledTonalIconToggleButton(
                checked = autoEnabled,
                onCheckedChange = { onToggle() },
                modifier = Modifier.size(CpSpacing.touchTarget),
                shapes = IconButtonDefaults.toggleableShapes(),
            ) {
                Icon(Icons.Rounded.Autorenew, labels.queueContinueAutoChip)
            }
        } else {
            ToggleButton(
                checked = autoEnabled,
                onCheckedChange = { onToggle() },
                contentPadding = PaddingValues(horizontal = 14.dp),
            ) {
                CpText(labels.queueContinueAutoChip, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
    if (onContinue != null) {
        val label = if (loading) labels.queueContinueLoading else labels.queueContinueAction
        val glyph: @Composable () -> Unit = {
            if (loading) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            } else {
                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(if (iconOnly) 24.dp else 18.dp))
            }
        }
        if (iconOnly) {
            FilledTonalIconButton(
                onClick = onContinue,
                enabled = !loading,
                modifier = Modifier.size(CpSpacing.touchTarget).semantics { contentDescription = label },
                shapes = IconButtonDefaults.shapes(),
            ) { glyph() }
        } else {
            FilledTonalButton(
                onClick = onContinue,
                enabled = !loading,
                contentPadding = PaddingValues(horizontal = 14.dp),
            ) {
                glyph()
                Spacer(Modifier.width(6.dp))
                CpText(label, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

/**
 * 队列专用无阴影加大悬浮胶囊：采用纯色层级 + 极细描边维持清晰边界，避免投影脏感。
 */
@Composable
private fun QueueFloatingToolbar(content: @Composable RowScope.() -> Unit) {
    val isDark = LocalIsDarkTheme.current
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = CircleShape,
        color = if (isDark) colors.surfaceContainerHighest else colors.surfaceContainerLowest,
        border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = if (isDark) 0.30f else 0.45f)),
        shadowElevation = 0.dp,
    ) {
        Row(
            modifier = Modifier
                .height(68.dp)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            content = content,
        )
    }
}

/**
 * 更多浮层内的悬浮矩形操作按钮。
 */
@Composable
private fun QueueOverlayActionButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    danger: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    val isDark = LocalIsDarkTheme.current
    val metrics = rememberMoreSheetMetrics()
    val containerColor = when {
        !enabled -> colors.surfaceContainerHigh.copy(alpha = 0.65f)
        danger -> colors.errorContainer
        isDark -> colors.surfaceContainerHighest
        else -> colors.surfaceContainerLowest
    }
    val contentColor = when {
        !enabled -> colors.onSurface.copy(alpha = 0.38f)
        danger -> colors.onErrorContainer
        else -> colors.onSurface
    }
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = cp.player.app.ui.theme.rememberCpCornerShape(16.dp),
        color = containerColor,
        contentColor = contentColor,
        shadowElevation = 0.dp,
        modifier = Modifier
            .fillMaxWidth()
            .height(metrics.rowMinHeight),
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = metrics.rowHorizontalPadding),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(metrics.rowIconGap),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(metrics.rowIconSize),
            )
            CpText(
                text = label,
                style = if (metrics.large) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = contentColor,
                maxLines = 1,
            )
        }
    }
}

private fun QueueItem.share() {
    shareText("「$title」 https://music.163.com/#/song?id=${CPMediaId.toRawResourceId(mediaId)}")
}

@Composable
private fun QueueRow(
    item: QueueItem,
    isCurrent: Boolean,
    index: Int,
    queueSize: Int,
    canDrag: Boolean,
    cardColor: Color,
    onPlay: () -> Unit,
    onRemove: () -> Unit,
    onOptions: () -> Unit,
    onMove: (Int, Int) -> Unit,
    modifier: Modifier = Modifier,
    /** 桌面端右键菜单项；null 时不启用。 */
    contextMenu: List<CpContextMenuItem>? = null,
) {
    val isDark = LocalIsDarkTheme.current
    var dragAccum by remember { mutableStateOf(0f) }
    var measuredHeight by remember { mutableIntStateOf(0) }

    val latestMove by rememberUpdatedState(onMove)
    val latestQueueSize by rememberUpdatedState(queueSize)
    var pos by remember { mutableStateOf(index) }
    var dragging by remember { mutableStateOf(false) }
    SideEffect { if (!dragging) pos = index }

    val targetBg = if (dragging) {
        if (isDark) MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.95f)
        else MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.78f)
    } else if (isCurrent) {
        if (isDark) MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.85f)
        else MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.52f)
    } else {
        cardColor
    }
    val animatedBg by animateColorAsState(
        targetValue = targetBg,
        animationSpec = CpMotion.effects(),
        label = "queueRowBgAnim",
    )
    // 默认大圆角：普通行 24dp，当前播放行 28dp，拖拽中收紧至 20dp。
    val rowCorner by animateDpAsState(
        targetValue = if (dragging) 20.dp else if (isCurrent) 28.dp else 24.dp,
        animationSpec = CpMotion.spatial(),
        label = "queueRowCornerMorph",
    )
    val coverCorner by animateDpAsState(
        targetValue = if (isCurrent) 24.dp else 16.dp,
        animationSpec = CpMotion.spatial(),
        label = "queueCoverCornerMorph",
    )
    val coverShape = cp.player.app.ui.theme.rememberCpCornerShape(coverCorner)
    val rowShape = cp.player.app.ui.theme.rememberCpCornerShape(rowCorner)
    val scale by animateFloatAsState(
        targetValue = if (dragging) 1.02f else 1f,
        animationSpec = CpMotion.spatial(),
        label = "queueRowScaleAnim",
    )
    val shadowElevation by animateDpAsState(
        targetValue = if (dragging) 8.dp else 0.dp,
        animationSpec = CpMotion.spatial(),
        label = "queueRowShadowAnim",
    )
    val titleColor by animateColorAsState(
        targetValue = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        animationSpec = CpMotion.effects(),
        label = "queueTitleColorAnim",
    )
    val s = cpStrings()
    val density = LocalDensity.current

    CpContextMenu(items = contextMenu, modifier = modifier.zIndex(if (dragging) 2f else 0f)) {
        Surface(
            Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    this.shadowElevation = shadowElevation.toPx()
                    shape = rowShape
                    clip = false
                },
            shape = rowShape,
            color = animatedBg,
        ) {
            Row(
                Modifier
                    .onSizeChanged { measuredHeight = it.height }
                    .padding(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val dragModifier = if (canDrag) {
                    Modifier
                        .semantics { contentDescription = s.player.queueReorderHint }
                        .pointerHoverIcon(PointerIcon.Hand)
                        .pointerInput(density) {
                            detectDragGestures(
                                onDragStart = {
                                    dragAccum = 0f
                                    dragging = true
                                },
                                onDrag = { change, dragAmount ->
                                    change.consume()
                                    dragAccum += dragAmount.y
                                    val gap = 8.dp
                                    val threshold = measuredHeight.coerceAtLeast(CpSpacing.touchTarget.roundToPx()) + gap.toPx()
                                    while (dragAccum > threshold) {
                                        val target = pos + 1
                                        if (target >= latestQueueSize) { dragAccum = 0f; break }
                                        latestMove(pos, target)
                                        pos = target
                                        dragAccum -= threshold
                                    }
                                    while (dragAccum < -threshold) {
                                        val target = pos - 1
                                        if (target < 0) { dragAccum = 0f; break }
                                        latestMove(pos, target)
                                        pos = target
                                        dragAccum += threshold
                                    }
                                },
                                onDragEnd = { dragAccum = 0f; dragging = false },
                                onDragCancel = { dragAccum = 0f; dragging = false },
                            )
                        }
                } else {
                    Modifier
                }

                Box(Modifier.size(CpSpacing.touchTarget).then(dragModifier), contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Rounded.DragIndicator,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (canDrag) 1f else 0.38f),
                    )
                }
                Row(
                    Modifier.weight(1f)
                        .cpBounceClickable { onPlay() }
                        .heightIn(min = CpSpacing.touchTarget),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val coverSize = 48.dp
                    Box(Modifier.size(coverSize).aspectRatio(1f)) {
                        // 本地媒体即使提供了 URI 也可能没有嵌入封面。加载中或读取失败时保留音符底图。
                        CpCoverPlaceholder(
                            modifier = Modifier.fillMaxSize(),
                            corner = coverCorner,
                            animated = false,
                        )
                        if (!item.coverUrl.isNullOrBlank()) {
                            AsyncImage(
                                model = rememberCoverImageRequest(item.coverUrl, targetSizeDp = coverSize),
                                contentDescription = s.player.coverContentDescription,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize().clip(coverShape),
                            )
                        }
                        if (isCurrent) {
                            CpPlayingEqualizer(
                                modifier = Modifier.align(Alignment.BottomStart).padding(3.dp),
                            )
                        }
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        CpText(
                            item.title,
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium,
                            color = titleColor,
                            maxLines = 1,
                            emphasized = isCurrent,
                        )
                        if (item.artist.isNotBlank()) {
                            CpText(
                                item.artist,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                emphasized = isCurrent,
                            )
                        }
                    }
                }
                IconButton(onClick = onOptions, shapes = IconButtonDefaults.shapes()) {
                    Icon(Icons.Rounded.MoreVert, s.player.more)
                }
                if (isCurrent) {
                    Spacer(Modifier.width(6.dp))
                    Box(
                        Modifier.width(4.dp).height(32.dp).clip(RoundedCornerShape(2.dp))
                            .background(MaterialTheme.colorScheme.primary)
                    )
                } else {
                    Spacer(Modifier.width(10.dp))
                }
            }
        }
    }
}
