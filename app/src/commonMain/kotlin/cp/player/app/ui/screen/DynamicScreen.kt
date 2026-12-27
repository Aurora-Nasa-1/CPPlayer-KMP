@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package cp.player.app.ui.screen

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DynamicFeed
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cp.player.app.AppModel
import cp.player.app.i18n.cpStrings
import cp.player.app.model.DynamicOrigin
import cp.player.app.model.DynamicPost
import cp.player.app.presentation.SocialAvailability
import cp.player.app.presentation.SocialFeature
import cp.player.app.presentation.dynamic.DynamicFilter
import cp.player.app.presentation.navigation.AppRoute
import cp.player.app.ui.component.ContentState
import cp.player.app.ui.component.CpAppBarStyle
import cp.player.app.ui.component.CpConfirmHost
import cp.player.app.ui.component.CpLinearProgressIndeterminate
import cp.player.app.ui.component.CpLoadingIndicator
import cp.player.app.ui.component.CpRefreshablePage
import cp.player.app.ui.component.CpRouteScaffold
import cp.player.app.ui.component.CpSpacing
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.uniqueLazyKeys
import cp.player.app.ui.component.CpViewSwitcher
import cp.player.app.ui.component.CpViewSwitcherItem
import cp.player.app.ui.component.LazyScrollColumn
import cp.player.app.ui.component.LocalMiniPlayerTailSpace
import cp.player.app.ui.component.LocalMobileTabChrome
import cp.player.app.ui.component.LocalShellTopBarHost
import cp.player.app.ui.component.LocalTopActionTrailingInset
import cp.player.app.ui.component.LocalWindowChromeActive
import cp.player.app.ui.component.MobileTabScaffold
import cp.player.app.ui.component.SmartScrollActionPill
import cp.player.app.ui.component.StateSurface
import cp.player.app.ui.component.cpPressScale
import cp.player.app.ui.component.rememberConfirmState
import cp.player.app.ui.component.rememberSmartLazyListState
import cp.player.app.ui.component.smartScrollHighlight
import cp.player.app.ui.model.DynamicScreenModel
import cp.player.app.ui.model.DynamicUiState
import cp.player.app.ui.navigation.LocalAppNavigator
import cp.player.app.ui.navigation.RoutePage
import cp.player.app.ui.navigation.pageModel
import cp.player.app.ui.navigation.socialFeatureAvailability
import cp.player.app.ui.navigation.statusText
import cp.player.app.ui.theme.CpText as CpTextStyles
import cp.player.core.music.CPMediaId
import cp.player.core.music.TrackSummary

/**
 * 「动态」页（M3 Expressive 刊物式社交信息流）。
 *
 * 三种进入方式共用同一个页面实现：
 * - 主 tab（设置里允许它替代搜索）；
 * - 顶栏 / 侧栏动作位（未占 tab 时的路由页）；
 * - 用户主页 / 转发卡片里的「只看 TA」（[userId] 非空）。
 */
class DynamicScreen(
    private val userId: String? = null,
    private val userName: String? = null,
    private val embedded: Boolean = false,
) : RoutePage {

    @Composable
    override fun Content() {
        val model = pageModel { DynamicScreenModel() }
        val state by model.state.collectAsState()
        val navigator = LocalAppNavigator.current
        val isRoutePage = !embedded
        val provider by AppModel.activeProviderFlow.collectAsState()
        val providerId = provider?.id ?: AppModel.activeProviderId()
        val following = socialFeatureAvailability(provider, SocialFeature.Feed)
        val userFeed = socialFeatureAvailability(provider, SocialFeature.UserFeed)
        val canPublish = socialFeatureAvailability(provider, SocialFeature.PublishFeed) == SocialAvailability.Available
        val canShare = socialFeatureAvailability(provider, SocialFeature.ShareFeed) == SocialAvailability.Available
        val availability = when {
            state.filter is DynamicFilter.User || (!state.initialized && !userId.isNullOrBlank()) -> userFeed
            else -> following
        }
        val profile by AppModel.userProfileFlow.collectAsState()
        val selfId = profile?.uid?.toString().orEmpty()
        val scope = rememberCoroutineScope()

        LaunchedEffect(userId, provider, following, userFeed, selfId) {
            if (!userId.isNullOrBlank()) {
                if (userFeed == SocialAvailability.Available) {
                    model.setFilter(DynamicFilter.User(userId, userName ?: "TA 的动态"))
                    model.ensureLoaded()
                }
            } else if (following == SocialAvailability.Available && selfId.isNotBlank()) {
                model.ensureLoaded()
            }
        }

        val confirm = rememberConfirmState()
        var previewUrl by remember { mutableStateOf<String?>(null) }
        var forwardTarget by remember { mutableStateOf<DynamicPost?>(null) }
        val generation by AppModel.sourceGeneration.collectAsState()
        var composing by remember(provider, generation, selfId) { mutableStateOf(false) }
        var shareTrack by remember(provider, generation, selfId) { mutableStateOf<TrackSummary?>(null) }
        var fabExpanded by remember { mutableStateOf(true) }
        val onCompose: (() -> Unit)? = if (selfId.isNotBlank() && (canPublish || canShare)) ({
            shareTrack = if (canShare) AppModel.playback.state.value.currentTrack else null
            composing = true
        }) else null

        val body: @Composable (Modifier) -> Unit = { modifier ->
            DynamicContent(
                state = state,
                supportsFeed = availability == SocialAvailability.Available,
                availability = availability,
                supportsFollowing = following == SocialAvailability.Available,
                supportsUserFeed = userFeed == SocialAvailability.Available,
                requiresLogin = state.filter is DynamicFilter.Following && userId.isNullOrBlank() && selfId.isBlank(),
                selfId = selfId,
                hasFab = onCompose != null,
                modifier = modifier,
                onFabExpandedChanged = { fabExpanded = it },
                onRefresh = model::refresh,
                onLoadMore = model::loadMore,
                onSelectFollowing = { model.setFilter(DynamicFilter.Following) },
                onSelectOwn = model::showOwnPosts,
                onLike = model::toggleLike,
                onComment = model::openComments,
                onForward = { forwardTarget = it },
                onDelete = { post ->
                    confirm.request(
                        title = "删除动态",
                        message = "确定删除这条动态吗？删除后无法恢复。",
                        confirmLabel = "删除",
                        destructive = true,
                        onConfirm = { model.delete(post.id) },
                    )
                },
                onOpenResource = { post -> openResource(post, providerId, navigator, scope) },
                onOpenOrigin = { origin -> openOriginResource(origin, providerId, navigator, scope) },
                onOpenUser = { id, name ->
                    if (id.isNotBlank() && id != selfId) {
                        val uid = id.toLongOrNull()
                        if (uid != null && uid > 0L) navigator.push(AppRoute.UserProfile(uid, name, id))
                    }
                },
                onPreviewImage = { previewUrl = it },
            )
        }

        val fabSlot: @Composable () -> Unit = {
            if (onCompose != null) {
                DynamicComposeFab(
                    expanded = fabExpanded,
                    onClick = onCompose,
                )
            }
        }

        if (isRoutePage) {
            CpRouteScaffold(
                title = userName?.takeIf { it.isNotBlank() } ?: "动态",
                subtitle = provider?.name?.takeIf { it.isNotBlank() },
                appBarStyle = CpAppBarStyle.MediumFlexible,
                onBack = if (navigator.depth > 1) ({ navigator.pop() }) else null,
                floatingActionButton = fabSlot,
            ) { routeModifier -> body(routeModifier) }
        } else if (
            LocalMobileTabChrome.current != null &&
            LocalShellTopBarHost.current == null &&
            !LocalWindowChromeActive.current
        ) {
            MobileTabScaffold(
                title = cpStrings().navigation.tabDynamic,
                floatingActionButton = fabSlot,
            ) { body(Modifier.fillMaxSize()) }
        } else {
            Box(Modifier.fillMaxSize()) {
                body(Modifier)
                if (onCompose != null) {
                    val tail = LocalMiniPlayerTailSpace.current.coerceAtLeast(0.dp)
                    DynamicComposeFab(
                        expanded = fabExpanded,
                        onClick = onCompose,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(end = 16.dp, bottom = 16.dp + tail),
                    )
                }
            }
        }

        state.commentTarget?.let { target ->
            DynamicCommentSheet(
                state = state,
                target = target,
                onDismiss = model::closeComments,
                onLoad = model::loadComments,
                onDraftChange = model::setCommentDraft,
                onSend = model::postComment,
            )
        }

        forwardTarget?.let { target ->
            ForwardDialog(
                target = target,
                pending = target.id in state.pendingIds,
                onDismiss = { forwardTarget = null },
                onConfirm = { text ->
                    model.forward(target.id, text)
                    forwardTarget = null
                },
            )
        }

        previewUrl?.let { url ->
            ImagePreviewDialog(url = url, onDismiss = { previewUrl = null })
        }

        if (composing) {
            val track = shareTrack
            val song = CPMediaId.parseOrNull(track?.id)?.takeIf {
                canShare && it.providerId == providerId && it.resourceType == CPMediaId.RESOURCE_SONG
            }
            DynamicComposer(
                canPublishText = canPublish,
                songTitle = track?.name?.takeIf { song != null },
                songArtist = track?.artist?.takeIf { song != null },
                songCoverUrl = track?.coverUrl?.takeIf { song != null },
                onDismiss = { composing = false },
                onPublish = { text, attach -> model.publish(text, song.takeIf { attach }) },
            )
        }

        CpConfirmHost(confirm)
    }
}

// ============================================================ 正文

@Composable
internal fun DynamicContent(
    state: DynamicUiState,
    supportsFeed: Boolean,
    availability: SocialAvailability = if (supportsFeed) SocialAvailability.Available else SocialAvailability.Unsupported,
    supportsFollowing: Boolean = supportsFeed,
    supportsUserFeed: Boolean = supportsFeed,
    requiresLogin: Boolean = false,
    selfId: String,
    hasFab: Boolean = false,
    modifier: Modifier,
    onFabExpandedChanged: (Boolean) -> Unit = {},
    onRefresh: () -> Unit,
    onLoadMore: () -> Unit,
    onSelectFollowing: () -> Unit,
    onSelectOwn: () -> Unit,
    onLike: (String) -> Unit,
    onComment: (DynamicPost) -> Unit,
    onForward: (DynamicPost) -> Unit,
    onDelete: (DynamicPost) -> Unit,
    onOpenResource: (DynamicPost) -> Unit,
    onOpenOrigin: (DynamicOrigin) -> Unit,
    onOpenUser: (String, String) -> Unit,
    onPreviewImage: (String) -> Unit,
) {
    val userFilter = state.filter as? DynamicFilter.User
    val viewingOtherUser = userFilter != null && userFilter.userId != selfId
    val postKeys = remember(state.posts) { state.posts.map { it.id } }
    val filterKey = when (val f = state.filter) {
        DynamicFilter.Following -> "following"
        is DynamicFilter.User -> "user:${f.userId}"
    }
    val smartScroll = rememberSmartLazyListState(
        routeKey = "dynamic:$filterKey",
        itemKeys = postKeys,
        headerCount = 1,
        isContentReady = !state.showSkeleton && state.posts.isNotEmpty(),
        isFeedLikePage = state.filter == DynamicFilter.Following,
        respondToActiveTabTap = true,
    )
    val isAtTop by remember(smartScroll.listState) {
        derivedStateOf {
            smartScroll.listState.firstVisibleItemIndex == 0 &&
                smartScroll.listState.firstVisibleItemScrollOffset < 48
        }
    }
    LaunchedEffect(isAtTop) {
        onFabExpandedChanged(isAtTop)
    }

    val refreshEnabled = supportsFeed && !state.unsupported && !requiresLogin
    val listBody: @Composable () -> Unit = {
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            AnimatedVisibility(visible = state.refreshing, enter = fadeIn(), exit = fadeOut()) {
                CpLinearProgressIndeterminate(modifier = Modifier.fillMaxWidth())
            }
            Box(Modifier.widthIn(max = 840.dp).fillMaxSize()) {
                LazyScrollColumn(
                    state = smartScroll.listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = CpSpacing.pageHorizontal,
                        end = CpSpacing.pageHorizontal,
                        top = CpSpacing.pageTop,
                        bottom = if (hasFab) 96.dp else CpSpacing.formBottomInset,
                    ),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    item {
                        DynamicTopControls(
                            state = state,
                            viewingOtherUser = viewingOtherUser,
                            userNickname = userFilter?.nickname,
                            supportsFollowing = supportsFollowing && !requiresLogin,
                            supportsOwn = supportsUserFeed && selfId.isNotBlank(),
                            showRefresh = refreshEnabled,
                            onSelectFollowing = onSelectFollowing,
                            onSelectOwn = onSelectOwn,
                            onRefresh = onRefresh,
                        )
                    }

                    when {
                        availability == SocialAvailability.Loading -> item {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                repeat(3) { DynamicSkeletonCard() }
                            }
                        }
                        !supportsFeed -> item {
                            StateSurface(Modifier.padding(top = 8.dp)) {
                                ContentState(
                                    title = availability.statusText("此动态列表"),
                                    modifier = Modifier.padding(vertical = 12.dp),
                                )
                            }
                        }
                        requiresLogin -> item {
                            StateSurface(Modifier.padding(top = 8.dp)) {
                                ContentState(
                                    title = "登录后查看动态",
                                    message = "登录当前音源账号后，关注的朋友与你的分享会出现在这里。",
                                )
                            }
                        }
                        state.unsupported -> item {
                            StateSurface(Modifier.padding(top = 8.dp)) {
                                ContentState(
                                    title = "当前音源没有开放动态",
                                    message = "音源没有实现社交动态接口。重试不会改变结果，请切换音源或稍后再来。",
                                    modifier = Modifier.padding(vertical = 12.dp),
                                )
                            }
                        }
                        state.showSkeleton -> item {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                repeat(3) { DynamicSkeletonCard() }
                            }
                        }
                        state.error != null && state.posts.isEmpty() -> item {
                            StateSurface(Modifier.padding(top = 8.dp)) {
                                ContentState(
                                    title = "没有加载到动态",
                                    message = state.error,
                                    error = true,
                                    actionLabel = "重试",
                                    onAction = onRefresh,
                                )
                            }
                        }
                        state.showEmpty -> item {
                            StateSurface(Modifier.padding(top = 8.dp)) {
                                ContentState(
                                    title = when (state.filter) {
                                        is DynamicFilter.User -> "还没有发过动态"
                                        DynamicFilter.Following -> "关注流还是空的"
                                    },
                                    message = when (state.filter) {
                                        is DynamicFilter.User -> "分享一首正在听的歌，记录此刻的旋律。"
                                        DynamicFilter.Following -> "关注一些朋友后，他们的分享会出现在这里。"
                                    },
                                    modifier = Modifier.padding(vertical = 12.dp),
                                )
                            }
                        }
                        else -> {
                            val postKeys = uniqueLazyKeys(state.posts) { it.id }
                            items(state.posts.size, key = { postKeys[it] }) { index ->
                                val post = state.posts[index]
                                DynamicPostCard(
                                    post = post,
                                    selfId = selfId,
                                    pending = post.id in state.pendingIds,
                                    onLike = { onLike(post.id) },
                                    onComment = { onComment(post) },
                                    onForward = { onForward(post) },
                                    onDelete = { onDelete(post) },
                                    onOpenResource = { onOpenResource(post) },
                                    onOpenOrigin = onOpenOrigin,
                                    onOpenUser = onOpenUser,
                                    onPreviewImage = onPreviewImage,
                                    modifier = Modifier
                                        .animateItem()
                                        .smartScrollHighlight(smartScroll.highlightedItemKey == post.id),
                                )
                            }
                            item {
                                DynamicFeedFooter(
                                    state = state,
                                    onLoadMore = onLoadMore,
                                    onRetry = onRefresh,
                                )
                            }
                        }
                    }
                }
                SmartScrollActionPill(
                    pill = smartScroll.activePill,
                    onAction = smartScroll::triggerPill,
                    onDismiss = smartScroll::dismissPill,
                )
            }
        }
    }

    if (refreshEnabled) {
        CpRefreshablePage(
            isRefreshing = state.refreshing,
            onRefresh = onRefresh,
            modifier = modifier.fillMaxSize(),
        ) {
            listBody()
        }
    } else {
        Box(modifier.fillMaxSize()) {
            listBody()
        }
    }
}

// ============================================================ M3E 顶部控制条

@Composable
private fun DynamicTopControls(
    state: DynamicUiState,
    viewingOtherUser: Boolean,
    userNickname: String?,
    supportsFollowing: Boolean,
    supportsOwn: Boolean,
    showRefresh: Boolean,
    onSelectFollowing: () -> Unit,
    onSelectOwn: () -> Unit,
    onRefresh: () -> Unit,
) {
    val countBadge = state.posts.size.takeIf { it > 0 }?.toString()
    val isFollowing = state.filter is DynamicFilter.Following
    val isOwn = state.filter is DynamicFilter.User && !viewingOtherUser

    Column(
        modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            CpViewSwitcher(
                items = listOf(
                    CpViewSwitcherItem(
                        label = "关注",
                        icon = Icons.Rounded.DynamicFeed,
                        badge = if (isFollowing) countBadge else null,
                        enabled = supportsFollowing,
                    ),
                    CpViewSwitcherItem(
                        label = "我的动态",
                        icon = Icons.Rounded.Person,
                        badge = if (isOwn) countBadge else null,
                        enabled = supportsOwn,
                    ),
                ),
                selectedIndex = when {
                    isFollowing -> 0
                    isOwn -> 1
                    else -> -1
                },
                onSelect = { index ->
                    when (index) {
                        0 -> if (!isFollowing) onSelectFollowing()
                        1 -> if (!isOwn) onSelectOwn()
                    }
                },
                modifier = Modifier.weight(1f),
            )
            if (showRefresh) {
                FilledTonalIconButton(
                    onClick = onRefresh,
                    enabled = !state.refreshing,
                    shapes = IconButtonDefaults.shapes(),
                    modifier = Modifier.size(46.dp),
                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    ),
                ) {
                    if (state.refreshing) {
                        CpLoadingIndicator(Modifier.size(20.dp))
                    } else {
                        Icon(Icons.Rounded.Refresh, contentDescription = "刷新")
                    }
                }
                val inset = LocalTopActionTrailingInset.current
                if (inset > 0.dp) Spacer(Modifier.width(inset))
            }
        }
        if (viewingOtherUser) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            ) {
                CpText(
                    text = buildString {
                        append(userNickname?.takeIf { it.isNotBlank() } ?: "TA 的动态")
                        if (countBadge != null) append(" · 已加载 $countBadge 条")
                    },
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                )
            }
        }
    }
}

// ============================================================ FAB

@Composable
private fun DynamicComposeFab(
    expanded: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    ExtendedFloatingActionButton(
        onClick = onClick,
        expanded = expanded,
        icon = {
            Icon(
                imageVector = Icons.Rounded.Edit,
                contentDescription = "发布动态",
            )
        },
        text = { CpText("发动态", style = CpTextStyles.labelLargeEmphasized) },
        containerColor = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        modifier = modifier.cpPressScale(pressedScale = 0.94f),
    )
}
