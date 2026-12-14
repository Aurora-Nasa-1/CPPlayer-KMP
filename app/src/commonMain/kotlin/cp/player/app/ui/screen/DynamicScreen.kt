@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package cp.player.app.ui.screen

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Comment
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DynamicFeed
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import cp.player.app.AppModel
import cp.player.app.i18n.cpStrings
import cp.player.app.model.DynamicOrigin
import cp.player.app.model.DynamicPost
import cp.player.app.presentation.SocialAvailability
import cp.player.app.presentation.SocialFeature
import cp.player.app.presentation.dynamic.DynamicFilter
import cp.player.app.presentation.navigation.AppNavigator
import cp.player.app.presentation.navigation.AppRoute
import cp.player.app.ui.component.ContentState
import cp.player.app.ui.component.CpAlertDialog
import cp.player.app.ui.component.CpConfirmHost
import cp.player.app.ui.component.CpCoverPlaceholder
import cp.player.app.ui.component.CpDialog
import cp.player.app.ui.component.CpExpandableText
import cp.player.app.ui.component.CpLinearProgress
import cp.player.app.ui.component.CpLinearProgressIndeterminate
import cp.player.app.ui.component.CpLoadingIndicator
import cp.player.app.ui.component.CpRefreshablePage
import cp.player.app.ui.component.CpRouteScaffold
import cp.player.app.ui.component.CpShimmerBox
import cp.player.app.ui.component.CpSmoothCornerShape
import cp.player.app.ui.component.CpSpacing
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.CpViewSwitcher
import cp.player.app.ui.component.CpViewSwitcherItem
import cp.player.app.ui.component.LazyScrollColumn
import cp.player.app.ui.component.LegacyModalBottomSheet
import cp.player.app.ui.component.LiquidGlassPreset
import cp.player.app.ui.component.LocalEmbeddedInPane
import cp.player.app.ui.component.LocalLiquidGlassEnabled
import cp.player.app.ui.component.LocalMiniPlayerTailSpace
import cp.player.app.ui.component.LocalMobileTabChrome
import cp.player.app.ui.component.LocalShellTopBarHost
import cp.player.app.ui.component.LocalTopActionTrailingInset
import cp.player.app.ui.component.LocalWindowChromeActive
import cp.player.app.ui.component.MobileTabScaffold
import cp.player.app.ui.component.SmartScrollActionPill
import cp.player.app.ui.component.StateSurface
import cp.player.app.ui.component.cpBounceClickable
import cp.player.app.ui.component.cpLiquidGlass
import cp.player.app.ui.component.cpPressScale
import cp.player.app.ui.component.cpSwitchThumbContent
import cp.player.app.ui.component.rememberConfirmState
import cp.player.app.ui.component.rememberLiquidGlassBorder
import cp.player.app.ui.component.rememberSmartLazyListState
import cp.player.app.ui.component.smartScrollHighlight
import cp.player.app.ui.feedback.CpHaptic
import cp.player.app.ui.feedback.LocalCpHaptics
import cp.player.app.ui.model.DynamicScreenModel
import cp.player.app.ui.model.DynamicUiState
import cp.player.app.ui.navigation.LocalAppNavigator
import cp.player.app.ui.navigation.RoutePage
import cp.player.app.ui.navigation.pageModel
import cp.player.app.ui.navigation.socialFeatureAvailability
import cp.player.app.ui.navigation.statusText
import cp.player.app.ui.theme.CpExpTitle
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.CpShapes
import cp.player.app.ui.theme.CpText as CpTextStyles
import cp.player.app.ui.theme.CpTypography
import cp.player.app.ui.theme.LocalIsDarkTheme
import cp.player.app.ui.theme.cpCardSurface
import cp.player.app.ui.theme.cpElevatedSurface
import cp.player.app.ui.theme.cpNestedSurface
import cp.player.app.ui.theme.cpSheetInnerSurface
import cp.player.app.ui.util.UiEvents
import cp.player.app.ui.util.formatChatTime
import cp.player.app.ui.util.rememberCoverImageRequest
import cp.player.core.music.AlbumSummary
import cp.player.core.music.COMMENT_MAX_LENGTH
import cp.player.core.music.CPMediaId
import cp.player.core.music.Comment
import cp.player.core.music.PlaylistSummary
import cp.player.core.music.TrackSummary
import cp.player.core.music.commentCodePointLength
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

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

        if (isRoutePage) {
            CpRouteScaffold(
                title = userName?.takeIf { it.isNotBlank() } ?: "动态",
                onBack = if (navigator.depth > 1) ({ navigator.pop() }) else null,
                floatingActionButton = {
                    if (onCompose != null) {
                        DynamicComposeFab(
                            expanded = fabExpanded,
                            onClick = onCompose,
                        )
                    }
                },
            ) { routeModifier -> body(routeModifier) }
        } else if (
            LocalMobileTabChrome.current != null &&
            LocalShellTopBarHost.current == null &&
            !LocalWindowChromeActive.current
        ) {
            MobileTabScaffold(
                title = cpStrings().navigation.tabDynamic,
                floatingActionButton = {
                    if (onCompose != null) {
                        DynamicComposeFab(
                            expanded = fabExpanded,
                            onClick = onCompose,
                        )
                    }
                },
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
                            items(state.posts, key = { it.id }) { post ->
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

// ============================================================ 动态卡片

@Composable
private fun DynamicPostCard(
    post: DynamicPost,
    selfId: String,
    pending: Boolean,
    onLike: () -> Unit,
    onComment: () -> Unit,
    onForward: () -> Unit,
    onDelete: () -> Unit,
    onOpenResource: () -> Unit,
    onOpenOrigin: (DynamicOrigin) -> Unit,
    onOpenUser: (String, String) -> Unit,
    onPreviewImage: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val isOwn = selfId.isNotBlank() && post.userId == selfId
    val isDark = LocalIsDarkTheme.current
    val liquidGlass = LocalLiquidGlassEnabled.current
    val cardShape = remember { CpSmoothCornerShape(28.dp) }
    val isQuoteHighlight = post.text.length in 1..64 &&
        post.imageUrls.isEmpty() &&
        !post.hasResource &&
        post.forwardedFrom == null

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .cpLiquidGlass(preset = LiquidGlassPreset.Card, shape = cardShape),
        shape = cardShape,
        color = if (liquidGlass) Color.Transparent else cpCardSurface(),
        border = if (liquidGlass) {
            rememberLiquidGlassBorder(LiquidGlassPreset.Card)
        } else if (isDark) {
            BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.22f))
        } else {
            null
        },
    ) {
        Column(Modifier.fillMaxWidth().padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                DynamicAvatar(
                    url = post.avatarUrl,
                    contentDescription = post.userName,
                    size = 46.dp,
                    accentRing = isOwn,
                    onClick = { onOpenUser(post.userId, post.userName) },
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        CpText(
                            post.userName.ifBlank { "未知用户" },
                            style = CpTextStyles.titleMediumEmphasized,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            modifier = Modifier
                                .clip(MaterialTheme.shapes.small)
                                .clickable { onOpenUser(post.userId, post.userName) },
                        )
                        if (isOwn) {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            ) {
                                CpText(
                                    "我",
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                                )
                            }
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        CpText(
                            formatChatTime(post.publishedAtEpochMs),
                            style = CpTypography.timecode(MaterialTheme.typography.labelSmall),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (!post.location.isNullOrBlank()) {
                            Surface(
                                shape = CircleShape,
                                color = cpNestedSurface(),
                                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                                ) {
                                    Icon(
                                        Icons.Rounded.LocationOn,
                                        contentDescription = null,
                                        modifier = Modifier.size(11.dp),
                                    )
                                    CpText(
                                        post.location,
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                }
                if (isOwn) {
                    IconButton(
                        onClick = onDelete,
                        enabled = !pending,
                        shapes = IconButtonDefaults.shapes(),
                    ) {
                        Icon(
                            Icons.Rounded.DeleteOutline,
                            contentDescription = "删除动态",
                            modifier = Modifier.size(20.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            if (post.text.isNotBlank()) {
                if (isQuoteHighlight) {
                    DynamicEditorialQuote(
                        text = post.text,
                        modifier = Modifier.padding(top = 14.dp),
                    )
                } else {
                    CpExpandableText(
                        text = post.text,
                        collapsedMaxLines = 6,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.padding(top = 14.dp),
                        expandLabel = "展开全文",
                        collapseLabel = "收起",
                    )
                }
            }

            if (post.imageUrls.isNotEmpty()) {
                DynamicImageGrid(
                    urls = post.imageUrls,
                    onPreview = onPreviewImage,
                    modifier = Modifier.padding(top = 14.dp),
                )
            }

            if (post.hasResource) {
                DynamicResourceCard(
                    post = post,
                    onClick = onOpenResource,
                    modifier = Modifier.padding(top = 14.dp),
                )
            }

            post.forwardedFrom?.let { origin ->
                DynamicForwardCard(
                    origin = origin,
                    onClick = { onOpenOrigin(origin) },
                    onOpenUser = onOpenUser,
                    onPreviewImage = onPreviewImage,
                    modifier = Modifier.padding(top = 14.dp),
                )
            }

            DynamicActionRow(
                post = post,
                pending = pending,
                onLike = onLike,
                onComment = onComment,
                onForward = onForward,
                modifier = Modifier.padding(top = 16.dp),
            )
        }
    }
}

@Composable
private fun DynamicEditorialQuote(
    text: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = CpSmoothCornerShape(20.dp),
        color = cpNestedSurface(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Box(
                Modifier
                    .width(3.dp)
                    .height(28.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.tertiary),
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                CpText(
                    text = text,
                    style = CpTextStyles.titleLargeEmphasized,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = Int.MAX_VALUE,
                )
            }
            Icon(
                Icons.Rounded.FormatQuote,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.65f),
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun DynamicActionRow(
    post: DynamicPost,
    pending: Boolean,
    onLike: () -> Unit,
    onComment: () -> Unit,
    onForward: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalCpHaptics.current
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FeedActionPill(
            icon = if (post.liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
            count = post.likedCount,
            contentDescription = if (post.liked) "取消点赞" else "点赞",
            active = post.liked,
            activeContainerColor = MaterialTheme.colorScheme.tertiaryContainer,
            activeContentColor = MaterialTheme.colorScheme.onTertiaryContainer,
            enabled = !pending,
            bounceOnActivate = true,
            onClick = {
                haptics.perform(CpHaptic.Tick)
                onLike()
            },
        )
        FeedActionPill(
            icon = Icons.AutoMirrored.Rounded.Comment,
            count = post.commentCount,
            contentDescription = "评论",
            active = false,
            onClick = onComment,
        )
        FeedActionPill(
            icon = Icons.Rounded.Repeat,
            count = post.forwardCount,
            contentDescription = "转发",
            active = false,
            enabled = !pending,
            onClick = onForward,
        )
        Spacer(Modifier.weight(1f))
        if (pending) {
            CpLoadingIndicator(Modifier.size(20.dp))
        }
    }
}

@Composable
private fun FeedActionPill(
    icon: ImageVector,
    count: Int,
    contentDescription: String,
    onClick: () -> Unit,
    active: Boolean = false,
    activeContainerColor: Color = MaterialTheme.colorScheme.primaryContainer,
    activeContentColor: Color = MaterialTheme.colorScheme.onPrimaryContainer,
    enabled: Boolean = true,
    bounceOnActivate: Boolean = false,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val corner by animateDpAsState(
        targetValue = when {
            pressed -> 10.dp
            active -> 20.dp
            else -> 14.dp
        },
        animationSpec = CpMotion.spatialFast(),
        label = "feedActionCorner",
    )
    val bg by animateColorAsState(
        targetValue = if (active) activeContainerColor else cpNestedSurface(),
        animationSpec = CpMotion.effectsFast(),
        label = "feedActionBg",
    )
    val ink by animateColorAsState(
        targetValue = if (active) activeContentColor else MaterialTheme.colorScheme.onSurfaceVariant,
        animationSpec = CpMotion.effectsFast(),
        label = "feedActionInk",
    )
    val iconBounce = remember { Animatable(1f) }
    val bounceFast = CpMotion.spatialFast<Float>()
    val bounceSettle = CpMotion.spatial<Float>()
    LaunchedEffect(active) {
        if (active && bounceOnActivate) {
            iconBounce.snapTo(0.82f)
            iconBounce.animateTo(1.24f, bounceFast)
            iconBounce.animateTo(1f, bounceSettle)
        }
    }

    val label = count.compactCount()
    val spatialFast = CpMotion.spatialFast<androidx.compose.ui.unit.IntOffset>()
    val effectsFast = CpMotion.effectsFast<Float>()
    Surface(
        onClick = onClick,
        enabled = enabled,
        interactionSource = interaction,
        shape = RoundedCornerShape(corner.coerceAtLeast(4.dp)),
        color = bg,
        contentColor = ink,
        modifier = Modifier
            .cpPressScale(interaction, pressedScale = 0.94f)
            .alpha(if (enabled) 1f else 0.5f),
    ) {
        Row(
            Modifier.padding(horizontal = 13.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                icon,
                contentDescription = contentDescription,
                modifier = Modifier
                    .size(18.dp)
                    .graphicsLayer {
                        scaleX = iconBounce.value
                        scaleY = iconBounce.value
                    },
            )
            if (label.isNotBlank()) {
                AnimatedContent(
                    targetState = label,
                    transitionSpec = {
                        (slideInVertically(spatialFast) { it / 2 } + fadeIn(effectsFast)) togetherWith
                            (slideOutVertically(spatialFast) { -it / 2 } + fadeOut(effectsFast))
                    },
                    label = "feedActionCount",
                ) { text ->
                    CpText(
                        text = text,
                        style = CpTypography.timecode(MaterialTheme.typography.labelMedium),
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

private fun Int.compactCount(): String = when {
    this <= 0 -> ""
    this < 10_000 -> toString()
    else -> "${(this / 1000)}k"
}

@Composable
private fun DynamicImageGrid(
    urls: List<String>,
    onPreview: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val shown = urls.take(6)
    val overflow = (urls.size - shown.size).coerceAtLeast(0)
    val columns = when (shown.size) {
        1 -> 1
        2, 4 -> 2
        else -> 3
    }
    val itemHeight = when (shown.size) {
        1 -> 224.dp
        2 -> 168.dp
        4 -> 144.dp
        else -> 114.dp
    }
    val cornerRadius = when (shown.size) {
        1 -> 20.dp
        2, 4 -> 16.dp
        else -> 14.dp
    }

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val rows = shown.chunked(columns)
        rows.forEachIndexed { rowIndex, row ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEachIndexed { colIndex, url ->
                    val isLastOverflow = overflow > 0 && rowIndex == rows.lastIndex && colIndex == row.lastIndex
                    val shape = remember(cornerRadius) { CpSmoothCornerShape(cornerRadius) }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(itemHeight)
                            .cpBounceClickable(pressedScale = 0.98f, shape = shape) { onPreview(url) }
                            .background(cpNestedSurface()),
                    ) {
                        AsyncImage(
                            model = rememberCoverImageRequest(url, targetPx = 1024, cropSquare = false),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                        if (isLastOverflow) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(Color.Black.copy(alpha = 0.44f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Surface(
                                    shape = CircleShape,
                                    color = Color.Black.copy(alpha = 0.56f),
                                    contentColor = Color.White,
                                ) {
                                    CpText(
                                        "+$overflow",
                                        style = CpTypography.timecode(CpTextStyles.titleMediumEmphasized),
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                    )
                                }
                            }
                        }
                    }
                }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun DynamicResourceCard(
    post: DynamicPost,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val container = MaterialTheme.colorScheme.secondaryContainer
    val onContainer = MaterialTheme.colorScheme.onSecondaryContainer
    val glow = MaterialTheme.colorScheme.tertiary
    val cardShape = remember { CpSmoothCornerShape(20.dp) }
    val thumbShape = remember { CpSmoothCornerShape(14.dp) }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .cpBounceClickable(pressedScale = 0.985f, shape = cardShape, onClick = onClick),
        shape = cardShape,
        color = container,
        contentColor = onContainer,
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .drawBehind {
                    val center = Offset(size.width * 0.92f, size.height * 0.25f)
                    val radius = size.maxDimension * 0.55f
                    drawCircle(
                        brush = Brush.radialGradient(
                            0f to glow.copy(alpha = 0.18f),
                            1f to Color.Transparent,
                            center = center,
                            radius = radius,
                        ),
                        radius = radius,
                        center = center,
                    )
                }
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                Modifier
                    .size(58.dp)
                    .clip(thumbShape)
                    .background(cpNestedSurface()),
                contentAlignment = Alignment.Center,
            ) {
                CpCoverPlaceholder(Modifier.fillMaxSize(), corner = 14.dp)
                if (!post.resourceCoverUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = rememberCoverImageRequest(post.resourceCoverUrl, targetSizeDp = 58.dp),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                resourceTypeLabel(post.resourceType)?.let { typeLabel ->
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                    ) {
                        CpText(
                            typeLabel,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 1.dp),
                        )
                    }
                }
                CpText(
                    post.resourceTitle?.takeIf { it.isNotBlank() } ?: "关联内容",
                    style = CpTextStyles.titleSmallEmphasized,
                    color = onContainer,
                    maxLines = 2,
                )
                post.resourceSubtitle?.takeIf { it.isNotBlank() }?.let { sub ->
                    CpText(
                        sub,
                        style = MaterialTheme.typography.bodySmall,
                        color = onContainer.copy(alpha = 0.82f),
                        maxLines = 1,
                    )
                }
            }
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.size(38.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = if (post.resourceType == "song") Icons.Rounded.PlayArrow else Icons.Rounded.MusicNote,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun DynamicForwardCard(
    origin: DynamicOrigin,
    onClick: () -> Unit,
    onOpenUser: (String, String) -> Unit,
    onPreviewImage: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = remember { CpSmoothCornerShape(20.dp) }
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = shape,
        color = cpNestedSurface(),
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                DynamicAvatar(
                    url = origin.avatarUrl,
                    contentDescription = origin.userName,
                    size = 26.dp,
                    onClick = { onOpenUser(origin.userId, origin.userName) },
                )
                Spacer(Modifier.width(8.dp))
                CpText(
                    "@${origin.userName.ifBlank { "未知用户" }}",
                    style = CpTextStyles.labelLargeEmphasized,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .clip(MaterialTheme.shapes.extraSmall)
                        .clickable { onOpenUser(origin.userId, origin.userName) },
                )
                Spacer(Modifier.weight(1f))
                CpText(
                    formatChatTime(origin.publishedAtEpochMs),
                    style = CpTypography.timecode(MaterialTheme.typography.labelSmall),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (origin.text.isNotBlank()) {
                CpExpandableText(
                    text = origin.text,
                    collapsedMaxLines = 4,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 8.dp),
                    expandLabel = "展开",
                    collapseLabel = "收起",
                )
            }
            if (origin.imageUrls.isNotEmpty()) {
                DynamicImageGrid(
                    urls = origin.imageUrls,
                    onPreview = onPreviewImage,
                    modifier = Modifier.padding(top = 10.dp).clickable(onClick = onClick),
                )
            }
            if (!origin.resourceId.isNullOrBlank() && !origin.resourceType.isNullOrBlank()) {
                val snapshot = DynamicPost(
                    id = origin.id,
                    userId = origin.userId,
                    userName = origin.userName,
                    avatarUrl = origin.avatarUrl,
                    text = origin.text,
                    publishedAtEpochMs = origin.publishedAtEpochMs,
                    resourceId = origin.resourceId,
                    resourceType = origin.resourceType,
                    resourceTitle = origin.resourceTitle,
                    resourceCoverUrl = origin.resourceCoverUrl,
                    resourceSubtitle = origin.resourceSubtitle,
                )
                DynamicResourceCard(snapshot, onClick = onClick, modifier = Modifier.padding(top = 10.dp))
            }
        }
    }
}

@Composable
private fun DynamicAvatar(
    url: String,
    contentDescription: String,
    size: Dp,
    accentRing: Boolean = false,
    onClick: () -> Unit,
) {
    val ringColor = if (accentRing) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
    } else {
        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
    }
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.primaryContainer)
            .border(width = if (accentRing) 1.5.dp else 0.8.dp, color = ringColor, shape = CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (url.isNotBlank()) {
            AsyncImage(
                model = rememberCoverImageRequest(url, targetSizeDp = size, maxPx = 256),
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Icon(
                Icons.Rounded.Person,
                contentDescription = contentDescription,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.fillMaxSize(0.55f),
            )
        }
    }
}

// ============================================================ 骨架 / 页脚

@Composable
private fun DynamicSkeletonCard() {
    val base = cpNestedSurface()
    val highlight = MaterialTheme.colorScheme.surfaceBright
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = CpSmoothCornerShape(28.dp),
        color = cpCardSurface(),
    ) {
        Column(Modifier.fillMaxWidth().padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CpShimmerBox(Modifier.size(46.dp), CircleShape, base, highlight)
                Column(Modifier.weight(1f).padding(start = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    CpShimmerBox(Modifier.fillMaxWidth(0.36f).height(14.dp), MaterialTheme.shapes.extraSmall, base, highlight)
                    CpShimmerBox(Modifier.fillMaxWidth(0.24f).height(10.dp), CircleShape, base, highlight)
                }
            }
            Spacer(Modifier.height(14.dp))
            CpShimmerBox(Modifier.fillMaxWidth().height(14.dp), MaterialTheme.shapes.extraSmall, base, highlight)
            Spacer(Modifier.height(8.dp))
            CpShimmerBox(Modifier.fillMaxWidth(0.74f).height(14.dp), MaterialTheme.shapes.extraSmall, base, highlight)
            Spacer(Modifier.height(14.dp))
            CpShimmerBox(Modifier.fillMaxWidth().height(84.dp), CpSmoothCornerShape(20.dp), base, highlight)
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                repeat(3) {
                    CpShimmerBox(Modifier.width(64.dp).height(34.dp), MaterialTheme.shapes.medium, base, highlight)
                }
            }
        }
    }
}

@Composable
private fun DynamicFeedFooter(
    state: DynamicUiState,
    onLoadMore: () -> Unit,
    onRetry: () -> Unit,
) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        when {
            state.loadingMore -> CpLoadingIndicator(Modifier.size(28.dp))
            state.error != null -> {
                CpText(
                    state.error,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    textAlign = TextAlign.Center,
                )
                FilledTonalButton(onClick = onRetry, shapes = ButtonDefaults.shapes()) {
                    CpText("重试")
                }
            }
            state.hasMore -> FilledTonalButton(onClick = onLoadMore, shapes = ButtonDefaults.shapes()) {
                CpText("加载更多")
            }
            state.posts.isNotEmpty() -> Surface(
                shape = CircleShape,
                color = cpNestedSurface(),
                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            ) {
                CpText(
                    "已经到底了",
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                )
            }
        }
    }
}

// ============================================================ 评论弹层

@Composable
private fun DynamicCommentSheet(
    state: DynamicUiState,
    target: DynamicPost,
    onDismiss: () -> Unit,
    onLoad: (Boolean) -> Unit,
    onDraftChange: (String) -> Unit,
    onSend: () -> Unit,
) {
    LegacyModalBottomSheet(onDismissRequest = onDismiss, skipPartiallyExpanded = true) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    CpText(
                        "动态评论",
                        style = CpExpTitle.section("动态评论"),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CpText(
                            target.userName.ifBlank { "未知用户" },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        ) {
                            CpText(
                                "${target.commentCount} 条",
                                style = CpTypography.timecode(MaterialTheme.typography.labelSmall),
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
                FilledTonalIconButton(
                    onClick = onDismiss,
                    shapes = IconButtonDefaults.shapes(),
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = "关闭")
                }
            }

            when {
                state.commentsLoading && state.comments.isEmpty() -> Box(
                    Modifier.fillMaxWidth().height(220.dp),
                    contentAlignment = Alignment.Center,
                ) { CpLoadingIndicator(Modifier.size(34.dp)) }

                state.commentsError != null && state.comments.isEmpty() -> ContentState(
                    title = "评论加载失败",
                    message = state.commentsError,
                    error = true,
                    actionLabel = "重试",
                    onAction = { onLoad(true) },
                )

                state.comments.isEmpty() -> ContentState(
                    title = "还没有评论",
                    message = "说点什么吧",
                    modifier = Modifier.padding(vertical = 16.dp),
                )

                else -> LazyScrollColumn(
                    Modifier.fillMaxWidth().heightIn(max = 420.dp),
                    contentPadding = PaddingValues(vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(state.comments, key = { it.id }) { comment ->
                        DynamicCommentRow(comment)
                    }
                    if (state.commentsHasMore) {
                        item {
                            Box(Modifier.fillMaxWidth().padding(vertical = 6.dp), contentAlignment = Alignment.Center) {
                                FilledTonalButton(
                                    onClick = { onLoad(false) },
                                    shapes = ButtonDefaults.shapes(),
                                ) { CpText(if (state.commentsLoading) "加载中…" else "查看更多评论") }
                            }
                        }
                    }
                }
            }

            state.commentsError?.takeIf { state.comments.isNotEmpty() }?.let { error ->
                CpText(
                    error,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }

            Spacer(Modifier.height(10.dp))
            val length = commentCodePointLength(state.commentDraft)
            val canSend = state.commentDraft.isNotBlank() && !state.commentSending && length <= COMMENT_MAX_LENGTH
            val isDark = LocalIsDarkTheme.current
            Surface(
                modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
                shape = MaterialTheme.shapes.extraExtraLarge,
                color = cpSheetInnerSurface(),
                border = BorderStroke(
                    width = 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = if (isDark) 0.18f else 0.30f),
                ),
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextField(
                        value = state.commentDraft,
                        onValueChange = onDraftChange,
                        modifier = Modifier.weight(1f),
                        placeholder = {
                            CpText(
                                "写评论…",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        },
                        maxLines = 3,
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = Color.Transparent,
                            unfocusedContainerColor = Color.Transparent,
                            focusedIndicatorColor = Color.Transparent,
                            unfocusedIndicatorColor = Color.Transparent,
                            cursorColor = MaterialTheme.colorScheme.primary,
                        ),
                    )
                    if (length > COMMENT_MAX_LENGTH - 30) {
                        CpText(
                            "$length/$COMMENT_MAX_LENGTH",
                            style = CpTypography.timecode(MaterialTheme.typography.labelSmall),
                            color = if (length > COMMENT_MAX_LENGTH) MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 6.dp),
                        )
                    }
                    val sendBg by animateColorAsState(
                        targetValue = if (canSend) MaterialTheme.colorScheme.primary else Color.Transparent,
                        animationSpec = CpMotion.effects(),
                        label = "dynamicCommentSendBg",
                    )
                    val sendTint by animateColorAsState(
                        targetValue = if (canSend) MaterialTheme.colorScheme.onPrimary
                        else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
                        animationSpec = CpMotion.effects(),
                        label = "dynamicCommentSendTint",
                    )
                    FilledIconButton(
                        onClick = onSend,
                        enabled = canSend,
                        shapes = IconButtonDefaults.shapes(),
                        modifier = Modifier.size(38.dp),
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = sendBg,
                            contentColor = sendTint,
                            disabledContainerColor = Color.Transparent,
                            disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.25f),
                        ),
                    ) {
                        if (state.commentSending) {
                            CpLoadingIndicator(Modifier.size(18.dp))
                        } else {
                            Icon(
                                Icons.AutoMirrored.Rounded.Send,
                                contentDescription = "发送评论",
                                modifier = Modifier.size(17.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DynamicCommentRow(comment: Comment) {
    Surface(
        shape = CpSmoothCornerShape(18.dp),
        color = cpSheetInnerSurface(),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.Top,
        ) {
            DynamicAvatar(
                url = comment.avatar,
                contentDescription = comment.user,
                size = 34.dp,
                onClick = {},
            )
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    CpText(
                        comment.user.ifBlank { "匿名用户" },
                        style = CpTextStyles.titleSmallEmphasized,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (comment.isHot) {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.tertiaryContainer,
                            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Icon(
                                    Icons.Rounded.LocalFireDepartment,
                                    contentDescription = null,
                                    modifier = Modifier.size(11.dp),
                                )
                                CpText("热评", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
                CpText(
                    comment.content,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = Int.MAX_VALUE,
                    modifier = Modifier.padding(top = 4.dp),
                )
                Row(
                    Modifier.padding(top = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CpText(
                        comment.time,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (comment.ipLocation.isNotBlank()) {
                        CpText(
                            comment.ipLocation,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (comment.likedCount > 0) {
                        CpText(
                            "♥ ${comment.likedCount}",
                            style = CpTypography.timecode(MaterialTheme.typography.labelSmall),
                            color = if (comment.liked) MaterialTheme.colorScheme.tertiary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

// ============================================================ 弹层与 FAB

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

@Composable
private fun DynamicComposer(
    canPublishText: Boolean,
    songTitle: String?,
    songArtist: String?,
    songCoverUrl: String?,
    onDismiss: () -> Unit,
    onPublish: suspend (String, Boolean) -> String?,
) {
    val scope = rememberCoroutineScope()
    var text by remember { mutableStateOf("") }
    var attach by remember { mutableStateOf(!canPublishText && songTitle != null) }
    var pending by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val length = commentCodePointLength(text)
    val hasAttachment = attach && songTitle != null
    val canSubmit = !pending && length <= 140 && (hasAttachment || (canPublishText && text.isNotBlank()))

    LegacyModalBottomSheet(
        onDismissRequest = { if (!pending) onDismiss() },
        skipPartiallyExpanded = true,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 22.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    CpText(
                        "发布动态",
                        style = CpExpTitle.section("发布动态"),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    CpText(
                        "分享此刻正在听的旋律或心情",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                FilledTonalIconButton(
                    onClick = { if (!pending) onDismiss() },
                    enabled = !pending,
                    shapes = IconButtonDefaults.shapes(),
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = cpStrings().common.close)
                }
            }

            OutlinedTextField(
                value = text,
                onValueChange = { text = it; error = null },
                modifier = Modifier.fillMaxWidth(),
                enabled = !pending,
                placeholder = { CpText("说点什么…", style = MaterialTheme.typography.bodyLarge) },
                minLines = 3,
                maxLines = 6,
                isError = length > 140,
                shape = CpSmoothCornerShape(20.dp),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                CpLinearProgress(
                    progress = (length / 140f).coerceIn(0f, 1f),
                    color = if (length > 140) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.weight(1f),
                )
                CpText(
                    "$length/140",
                    style = CpTypography.timecode(MaterialTheme.typography.labelMedium),
                    color = if (length > 140) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (songTitle != null) {
                Surface(
                    shape = CpSmoothCornerShape(20.dp),
                    color = if (hasAttachment) MaterialTheme.colorScheme.secondaryContainer else cpSheetInnerSurface(),
                    contentColor = if (hasAttachment) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            Modifier.size(44.dp).clip(CpSmoothCornerShape(10.dp)),
                            contentAlignment = Alignment.Center,
                        ) {
                            CpCoverPlaceholder(Modifier.fillMaxSize(), corner = 10.dp)
                            if (!songCoverUrl.isNullOrBlank()) {
                                AsyncImage(
                                    model = rememberCoverImageRequest(songCoverUrl, targetSizeDp = 44.dp),
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            CpText(
                                "附上当前曲目",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (hasAttachment) MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f)
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            CpText(
                                listOfNotNull(songTitle, songArtist?.takeIf { it.isNotBlank() }).joinToString(" · "),
                                style = CpTextStyles.titleSmallEmphasized,
                                maxLines = 1,
                            )
                        }
                        Switch(
                            checked = hasAttachment,
                            onCheckedChange = { attach = it },
                            enabled = !pending && canPublishText,
                            thumbContent = cpSwitchThumbContent(hasAttachment),
                        )
                    }
                }
            } else if (!canPublishText) {
                Surface(
                    shape = CpSmoothCornerShape(16.dp),
                    color = cpSheetInnerSurface(),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    CpText(
                        "先播放一首当前音源的歌曲，即可分享到动态。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }

            error?.let {
                CpText(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(
                    onClick = onDismiss,
                    enabled = !pending,
                    shapes = ButtonDefaults.shapes(),
                ) { CpText("取消") }
                Button(
                    enabled = canSubmit,
                    shapes = ButtonDefaults.shapes(),
                    onClick = {
                        pending = true
                        error = null
                        scope.launch {
                            try {
                                error = onPublish(text.trim(), hasAttachment)
                                if (error == null) onDismiss()
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                error = e.message ?: "发布失败，请先查看动态确认发布结果"
                            } finally {
                                pending = false
                            }
                        }
                    },
                ) {
                    if (pending) {
                        CpLoadingIndicator(Modifier.size(18.dp), color = MaterialTheme.colorScheme.onPrimary)
                        Spacer(Modifier.width(8.dp))
                    }
                    CpText(if (pending) "发布中…" else "发布")
                }
            }
        }
    }
}

@Composable
private fun ForwardDialog(
    target: DynamicPost,
    pending: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var text by remember { mutableStateOf("") }
    CpAlertDialog(
        onDismissRequest = onDismiss,
        title = { CpText("转发动态", style = CpExpTitle.section("转发动态")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Surface(
                    shape = CpSmoothCornerShape(16.dp),
                    color = cpSheetInnerSurface(),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(12.dp)) {
                        CpText(
                            "@${target.userName.ifBlank { "未知用户" }}",
                            style = CpTextStyles.labelLargeEmphasized,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        CpText(
                            target.text.ifBlank { "这条动态没有正文" },
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 3,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
                OutlinedTextField(
                    value = text,
                    onValueChange = { if (it.length <= 200) text = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { CpText("说点什么…") },
                    maxLines = 4,
                    shape = CpSmoothCornerShape(16.dp),
                    supportingText = {
                        CpText(
                            "${text.length}/200",
                            style = CpTypography.timecode(MaterialTheme.typography.labelSmall),
                        )
                    },
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(text.trim()) },
                enabled = !pending,
                shapes = ButtonDefaults.shapes(),
            ) { CpText("转发") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, shapes = ButtonDefaults.shapes()) { CpText("取消") }
        },
    )
}

@Composable
private fun ImagePreviewDialog(url: String, onDismiss: () -> Unit) {
    CpDialog(
        onDismissRequest = onDismiss,
        containerColor = Color.Black,
        modifier = Modifier
            .padding(16.dp)
            .fillMaxWidth(0.92f)
            .fillMaxHeight(0.86f),
    ) {
        Box(
            Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            AsyncImage(
                model = url,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )
            FilledTonalIconButton(
                onClick = onDismiss,
                shapes = IconButtonDefaults.shapes(),
                modifier = Modifier.align(Alignment.TopEnd).padding(12.dp),
            ) {
                Icon(Icons.Rounded.Close, contentDescription = cpStrings().common.close)
            }
        }
    }
}

// ============================================================ 工具

private fun resourceTypeLabel(type: String?): String? = when (type) {
    "song" -> "单曲"
    "playlist" -> "歌单"
    "album" -> "专辑"
    "mv" -> "MV"
    "video" -> "视频"
    "dj" -> "电台"
    else -> null
}

private fun openResource(
    post: DynamicPost,
    providerId: String,
    navigator: AppNavigator,
    scope: CoroutineScope,
) = openTypedResource(
    resourceId = post.resourceId,
    resourceType = post.resourceType,
    title = post.resourceTitle,
    coverUrl = post.resourceCoverUrl,
    subtitle = post.resourceSubtitle,
    providerId = providerId,
    navigator = navigator,
    scope = scope,
)

private fun openOriginResource(
    origin: DynamicOrigin,
    providerId: String,
    navigator: AppNavigator,
    scope: CoroutineScope,
) = openTypedResource(
    resourceId = origin.resourceId,
    resourceType = origin.resourceType,
    title = origin.resourceTitle,
    coverUrl = origin.resourceCoverUrl,
    subtitle = origin.resourceSubtitle,
    providerId = providerId,
    navigator = navigator,
    scope = scope,
)

private fun openTypedResource(
    resourceId: String?,
    resourceType: String?,
    title: String?,
    coverUrl: String?,
    subtitle: String?,
    providerId: String,
    navigator: AppNavigator,
    scope: CoroutineScope,
) {
    val id = resourceId?.takeIf { it.isNotBlank() } ?: return
    when (resourceType) {
        "song" -> {
            val mediaId = CPMediaId.toCanonicalMediaId(id, providerId, "song")
            scope.launch {
                AppModel.playback.playQueue(listOf(mediaId), startIndex = 0)
            }
        }
        "playlist" -> navigator.push(
            AppRoute.PlaylistDetail(
                PlaylistSummary(
                    id = id.toLongOrNull() ?: 0L,
                    name = title?.takeIf { it.isNotBlank() } ?: "歌单",
                    coverUrl = coverUrl,
                    trackCount = 0,
                    creatorName = subtitle,
                    resourceId = id,
                ),
            )
        )
        "album" -> navigator.push(
            AppRoute.AlbumDetail(
                albumId = id.toLongOrNull() ?: 0L,
                fallback = AlbumSummary(
                    id = id.toLongOrNull() ?: 0L,
                    name = title?.takeIf { it.isNotBlank() } ?: "专辑",
                    coverUrl = coverUrl,
                    artistName = subtitle,
                    trackCount = 0,
                    resourceId = id,
                ),
            )
        )
        "mv", "video" -> navigator.push(
            AppRoute.VideoPlayer(
                mediaId = CPMediaId.toCanonicalMediaId(id, providerId, resourceType),
                title = title,
            )
        )
        else -> UiEvents.notify("暂不支持打开${resourceTypeLabel(resourceType) ?: "该内容"}")
    }
}
