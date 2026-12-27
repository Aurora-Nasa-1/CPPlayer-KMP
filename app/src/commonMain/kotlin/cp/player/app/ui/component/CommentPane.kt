@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package cp.player.app.ui.component

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Comment
import androidx.compose.material.icons.automirrored.rounded.Reply
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import cp.player.app.i18n.cpStrings
import cp.player.app.presentation.navigation.AppRoute
import cp.player.app.ui.feedback.CpHaptic
import cp.player.app.ui.feedback.LocalCpHaptics
import cp.player.app.ui.model.CommentFloorUi
import cp.player.app.ui.model.CommentScreenModel
import cp.player.app.ui.model.CommentSort
import cp.player.app.ui.model.CommentUiState
import cp.player.app.ui.navigation.LocalAppNavigator
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.CpText as CpTextStyles
import cp.player.app.ui.theme.CpTypography
import cp.player.app.ui.theme.LocalIsDarkTheme
import cp.player.app.ui.theme.cpCardSurface
import cp.player.app.ui.theme.cpElevatedSurface
import cp.player.app.ui.theme.cpNestedSurface
import cp.player.app.ui.util.rememberCoverImageRequest
import cp.player.core.music.COMMENT_MAX_LENGTH
import cp.player.core.music.Comment

/**
 * 评论区内容（窄屏评论页、桌面播放侧栏与移动弹层**共用**）。
 *
 * M3 Expressive 升级要点：
 * - 排序切换使用连通 `ToggleButton` 组（形状随选中状态变形）+ 右侧等宽数字计数胶囊；
 * - 每条顶层评论与其展开楼层收进统一的连续圆角卡片，热评以 `tertiaryContainer` 微光与火苗徽章突出；
 * - 点赞按钮带按压/激活圆角变形、弹簧图标回弹与计数垂直切换动效；
 * - 楼层展开采用 `AnimatedVisibility` 弹性展开 + 左侧主题色竖向引导线；
 * - 底部保留浮动药丸输入坞，回复提示条带滑入动画与自适应发送按钮。
 */
@Composable
fun CommentPane(
    model: CommentScreenModel,
    modifier: Modifier = Modifier,
    sortChipContainerColor: Color? = null,
    headerContent: (@Composable () -> Unit)? = null,
) {
    val state by model.state.collectAsState()
    val s = cpStrings()
    val resolvedSurfaceColor = sortChipContainerColor ?: cpCardSurface()
    val nestedFloorColor = if (sortChipContainerColor != null) {
        MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.72f)
    } else {
        cpNestedSurface()
    }

    Column(modifier.fillMaxSize()) {
        headerContent?.invoke()
        CommentSortRow(
            selected = state.sortType,
            totalCount = state.totalCount,
            sortTypes = state.visibleSortTypes,
            onSelect = model::setSort,
            chipContainerColor = resolvedSurfaceColor,
        )
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                state.loading && state.comments.isEmpty() -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            CpLoadingIndicator(Modifier.size(44.dp))
                            CpText(
                                text = s.social.comment.title,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                state.error != null && state.comments.isEmpty() -> {
                    ContentState(
                        title = s.player.commentsLoadFailed,
                        message = state.error,
                        error = true,
                        actionLabel = s.player.retry,
                        onAction = model::loadComments,
                    )
                }
                state.comments.isEmpty() -> {
                    ContentState(
                        title = s.social.comment.empty,
                        message = s.social.comment.emptyHint,
                    )
                }
                else -> {
                    CommentList(
                        state = state,
                        model = model,
                        cardColor = resolvedSurfaceColor,
                        floorColor = nestedFloorColor,
                    )
                }
            }
        }
        CommentComposer(state, model)
    }
}

@Composable
private fun CommentSortRow(
    selected: Int,
    totalCount: Long,
    sortTypes: List<Int>,
    onSelect: (Int) -> Unit,
    chipContainerColor: Color,
) {
    val s = cpStrings().social.comment
    val toggleColors = ToggleButtonDefaults.colors(
        containerColor = chipContainerColor,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (sortTypes.size >= 2) {
            Row(horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
                sortTypes.forEachIndexed { index, sort ->
                    val label = when (sort) {
                        CommentSort.HOT -> s.sortHot
                        CommentSort.LATEST -> s.sortLatest
                        else -> s.sortRecommend
                    }
                    ToggleButton(
                        checked = selected == sort,
                        onCheckedChange = { onSelect(sort) },
                        shapes = when (index) {
                            0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                            sortTypes.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                            else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                        },
                        colors = toggleColors,
                    ) {
                        CpText(
                            text = label,
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                        )
                    }
                }
            }
        } else {
            sortTypes.forEach { sort ->
                CpToggleChip(
                    checked = selected == sort,
                    onCheckedChange = { onSelect(sort) },
                    label = when (sort) {
                        CommentSort.HOT -> s.sortHot
                        CommentSort.LATEST -> s.sortLatest
                        else -> s.sortRecommend
                    },
                    containerColor = chipContainerColor,
                )
            }
        }

        Spacer(Modifier.weight(1f))

        if (totalCount > 0L) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
            ) {
                CpText(
                    s.totalCount(totalCount),
                    style = CpTypography.timecode(MaterialTheme.typography.labelMedium),
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp),
                )
            }
        }
    }
}

@Composable
private fun CommentList(
    state: CommentUiState,
    model: CommentScreenModel,
    cardColor: Color,
    floorColor: Color,
) {
    val s = cpStrings().social.comment
    val commentKeys = remember(state.comments) { uniqueLazyKeys(state.comments) { it.id.toString() } }
    val smartScroll = rememberSmartLazyListState(
        routeKey = "comments:${model.type}:${model.id}",
        subKey = "sort:${state.sortType}",
        itemKeys = commentKeys,
        isContentReady = !state.loading && state.comments.isNotEmpty(),
    )
    LazyScrollColumn(
        modifier = Modifier.fillMaxSize(),
        state = smartScroll.listState,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        items(state.comments.size, key = { commentKeys[it] }) { index ->
            val comment = state.comments[index]
            CommentRow(
                comment = comment,
                floor = state.floors[comment.id],
                model = model,
                cardColor = cardColor,
                floorColor = floorColor,
                modifier = Modifier.animateItem(),
            )
        }
        item {
            when {
                state.loadingMore -> Box(Modifier.fillMaxWidth().padding(14.dp), Alignment.Center) {
                    CpLoadingIndicator(Modifier.size(28.dp))
                }
                state.hasMore -> FooterAction(s.loadMore) { model.loadMore() }
                else -> Box(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Surface(
                        shape = CircleShape,
                        color = floorColor,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    ) {
                        CpText(
                            s.noMore,
                            style = MaterialTheme.typography.labelSmall,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FooterAction(label: String, onClick: () -> Unit) {
    Box(Modifier.fillMaxWidth().padding(vertical = 6.dp), Alignment.Center) {
        FilledTonalButton(
            onClick = onClick,
            shapes = ButtonDefaults.shapes(),
        ) {
            CpText(label, style = MaterialTheme.typography.labelLarge)
        }
    }
}

/** 一条顶层评论：收进 M3E 连续圆角卡片，热评带暖色微光边框，内部承载楼层。 */
@Composable
private fun CommentRow(
    comment: Comment,
    floor: CommentFloorUi?,
    model: CommentScreenModel,
    cardColor: Color,
    floorColor: Color,
    modifier: Modifier = Modifier,
) {
    val isDark = LocalIsDarkTheme.current
    val cardShape = cp.player.app.ui.theme.rememberCpCornerShape(22.dp)
    val resolvedBg = if (comment.isHot) {
        lerp(cardColor, MaterialTheme.colorScheme.tertiaryContainer, if (isDark) 0.16f else 0.22f)
    } else {
        cardColor
    }
    val border = if (comment.isHot) {
        BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = if (isDark) 0.28f else 0.22f))
    } else if (isDark) {
        BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.16f))
    } else {
        null
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = cardShape,
        color = resolvedBg,
        border = border,
    ) {
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            CommentBody(
                comment = comment,
                model = model,
                pillColor = floorColor,
                compact = false,
            )
            if (comment.replyCount > 0 || floor?.replies?.isNotEmpty() == true) {
                FloorSection(
                    comment = comment,
                    floor = floor,
                    model = model,
                    floorColor = floorColor,
                )
            }
        }
    }
}

/**
 * 楼层：带方向旋转箭头的切换胶囊 + 弹性展开的回复容器（含左侧竖向线索线）。
 */
@Composable
private fun FloorSection(
    comment: Comment,
    floor: CommentFloorUi?,
    model: CommentScreenModel,
    floorColor: Color,
) {
    val s = cpStrings().social.comment
    val expanded = floor?.expanded == true
    val count = maxOf(comment.replyCount, floor?.replies?.size ?: 0)
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = CpMotion.spatialFast(),
        label = "floorChevronRotation",
    )
    val chipBg by animateColorAsState(
        targetValue = if (expanded) MaterialTheme.colorScheme.secondaryContainer else floorColor,
        animationSpec = CpMotion.effectsFast(),
        label = "floorChipBg",
    )
    val chipInk by animateColorAsState(
        targetValue = if (expanded) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
        animationSpec = CpMotion.effectsFast(),
        label = "floorChipInk",
    )

    Column(Modifier.fillMaxWidth().padding(start = 48.dp, top = 10.dp)) {
        Surface(
            onClick = { model.toggleFloor(comment) },
            shape = CircleShape,
            color = chipBg,
            contentColor = chipInk,
            modifier = Modifier.cpPressScale(pressedScale = 0.96f),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                CpText(
                    text = if (expanded) s.collapseReplies else s.expandReplies(count),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Medium,
                )
                Icon(
                    imageVector = Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    modifier = Modifier
                        .size(16.dp)
                        .graphicsLayer { rotationZ = chevronRotation },
                )
            }
        }

        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(CpMotion.spatial()) + fadeIn(CpMotion.effects()),
            exit = shrinkVertically(CpMotion.spatial()) + fadeOut(CpMotion.effects()),
        ) {
            if (floor != null) {
                Surface(
                    shape = cp.player.app.ui.theme.rememberCpCornerShape(18.dp),
                    color = floorColor,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        // 左侧竖向线索线：把同一楼层的回复串成一条视觉线程
                        Box(
                            Modifier
                                .width(2.5.dp)
                                .fillMaxHeight()
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.34f)),
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            floor.replies.forEach { reply ->
                                CommentBody(
                                    comment = reply,
                                    model = model,
                                    pillColor = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.55f),
                                    compact = true,
                                )
                            }
                            when {
                                floor.replies.isEmpty() && floor.loading -> Box(
                                    Modifier.fillMaxWidth().padding(vertical = 8.dp),
                                    Alignment.Center,
                                ) {
                                    CpLoadingIndicator(Modifier.size(22.dp))
                                }
                                floor.replies.isEmpty() && floor.error != null -> CpText(
                                    s.repliesFailed,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                                floor.hasMore -> Surface(
                                    onClick = { model.loadMoreFloor(comment) },
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f),
                                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.cpPressScale(pressedScale = 0.96f),
                                ) {
                                    CpText(
                                        s.moreReplies,
                                        style = MaterialTheme.typography.labelMedium,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 评论正文（顶层评论与楼层回复共用）。
 */
@Composable
private fun CommentBody(
    comment: Comment,
    model: CommentScreenModel,
    pillColor: Color,
    compact: Boolean = false,
) {
    val s = cpStrings().social.comment
    val navigator = LocalAppNavigator.current
    val onUserClick: (() -> Unit)? = remember(navigator, comment.userId) {
        if (comment.userId <= 0L) null
        else { { navigator.push(AppRoute.UserProfile(comment.userId, comment.user)) } }
    }
    Row(Modifier.fillMaxWidth()) {
        val avatarSize = if (compact) 32.dp else 40.dp
        AsyncImage(
            model = rememberCoverImageRequest(comment.avatar, targetSizeDp = avatarSize),
            contentDescription = null,
            modifier = Modifier
                .size(avatarSize)
                .clip(CircleShape)
                .border(
                    width = 0.8.dp,
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.32f),
                    shape = CircleShape,
                )
                .let { if (onUserClick != null) it.cpBounceClickable(pressedScale = 0.92f, shape = CircleShape, onClick = onUserClick) else it },
            contentScale = ContentScale.Crop,
        )
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CpText(
                    comment.user,
                    style = if (compact) CpTextStyles.titleSmallEmphasized else MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    modifier = Modifier
                        .weight(1f)
                        .let {
                            if (onUserClick != null) {
                                it.clip(MaterialTheme.shapes.extraSmall).clickable(onClick = onUserClick)
                            } else it
                        },
                )
                if (comment.isHot) {
                    Spacer(Modifier.width(6.dp))
                    Surface(
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                        shape = CircleShape,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Icon(
                                Icons.Rounded.LocalFireDepartment,
                                contentDescription = null,
                                modifier = Modifier.size(11.dp),
                            )
                            CpText(
                                s.hotBadge,
                                style = MaterialTheme.typography.labelSmall,
                            )
                        }
                    }
                }
                Spacer(Modifier.width(8.dp))
                LikeButton(comment, model, idleBg = pillColor)
            }
            val meta = listOfNotNull(
                comment.time.takeIf { it.isNotBlank() },
                comment.ipLocation.takeIf { it.isNotBlank() },
            ).joinToString(" · ")
            if (meta.isNotBlank()) {
                CpText(
                    meta,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(6.dp))
            CommentText(comment, s.replyTo(comment.replyToNickname ?: ""))
            Spacer(Modifier.height(8.dp))
            Surface(
                onClick = { model.startReply(comment) },
                shape = CircleShape,
                color = pillColor,
                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.cpPressScale(pressedScale = 0.95f),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        Icons.AutoMirrored.Rounded.Reply,
                        contentDescription = null,
                        modifier = Modifier.size(13.dp),
                    )
                    CpText(
                        s.reply,
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
        }
    }
}

@Composable
private fun CommentText(comment: Comment, replyPrefix: String) {
    ProvideCpTextFullDisplay {
        val target = comment.replyToNickname
        val body = MaterialTheme.colorScheme.onSurface
        if (target.isNullOrBlank()) {
            CpText(comment.content, style = MaterialTheme.typography.bodyMedium, color = body)
            return@ProvideCpTextFullDisplay
        }
        val quote = MaterialTheme.colorScheme.primary
        CpText(
            buildAnnotatedString {
                withStyle(SpanStyle(color = quote, fontWeight = FontWeight.Medium)) { append(replyPrefix) }
                append("  ")
                append(comment.content)
            },
            style = MaterialTheme.typography.bodyMedium,
            color = body,
        )
    }
}

@Composable
private fun LikeButton(
    comment: Comment,
    model: CommentScreenModel,
    idleBg: Color,
) {
    val s = cpStrings().social.comment
    val haptics = LocalCpHaptics.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val corner by animateDpAsState(
        targetValue = when {
            pressed -> 8.dp
            comment.liked -> 16.dp
            else -> 11.dp
        },
        animationSpec = CpMotion.spatialFast(),
        label = "commentLikeCorner",
    )
    val bg by animateColorAsState(
        targetValue = if (comment.liked) MaterialTheme.colorScheme.primaryContainer else idleBg,
        animationSpec = CpMotion.effectsFast(),
        label = "commentLikeBg",
    )
    val ink by animateColorAsState(
        targetValue = if (comment.liked) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
        animationSpec = CpMotion.effectsFast(),
        label = "commentLikeInk",
    )
    val iconScale = remember { Animatable(1f) }
    val bounceFast = CpMotion.spatialFast<Float>()
    val bounceSettle = CpMotion.spatial<Float>()
    LaunchedEffect(comment.liked) {
        if (comment.liked) {
            iconScale.snapTo(0.8f)
            iconScale.animateTo(1.24f, bounceFast)
            iconScale.animateTo(1f, bounceSettle)
        }
    }

    val spatialFast = CpMotion.spatialFast<IntOffset>()
    val effectsFast = CpMotion.effectsFast<Float>()
    Surface(
        onClick = {
            haptics.perform(CpHaptic.Tick)
            model.toggleLike(comment)
        },
        interactionSource = interaction,
        shape = RoundedCornerShape(corner.coerceAtLeast(4.dp)),
        color = bg,
        contentColor = ink,
        modifier = Modifier.cpPressScale(interaction, pressedScale = 0.92f),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        ) {
            Icon(
                if (comment.liked) Icons.Filled.ThumbUp else Icons.Outlined.ThumbUp,
                contentDescription = if (comment.liked) s.unlike else s.like,
                modifier = Modifier
                    .size(14.dp)
                    .graphicsLayer {
                        scaleX = iconScale.value
                        scaleY = iconScale.value
                    },
            )
            if (comment.likedCount > 0) {
                AnimatedContent(
                    targetState = comment.likedCount,
                    transitionSpec = {
                        (slideInVertically(spatialFast) { it / 2 } + fadeIn(effectsFast)) togetherWith
                            (slideOutVertically(spatialFast) { -it / 2 } + fadeOut(effectsFast))
                    },
                    label = "commentLikeCount",
                ) { count ->
                    CpText(
                        count.toString(),
                        style = CpTypography.timecode(MaterialTheme.typography.labelSmall),
                        fontWeight = if (comment.liked) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/** 底部输入条：带回复横幅展开动效与形态响应发送钮的浮动胶囊 Dock。 */
@Composable
private fun CommentComposer(state: CommentUiState, model: CommentScreenModel) {
    val s = cpStrings().social.comment
    val isDark = LocalIsDarkTheme.current
    val focus = remember { FocusRequester() }
    LaunchedEffect(state.replyTarget?.id) {
        if (state.replyTarget != null) runCatching { focus.requestFocus() }
    }

    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        AnimatedVisibility(
            visible = state.replyTarget != null,
            enter = expandVertically(CpMotion.spatialFast()) + fadeIn(CpMotion.effectsFast()),
            exit = shrinkVertically(CpMotion.spatialFast()) + fadeOut(CpMotion.effectsFast()),
        ) {
            state.replyTarget?.let { target ->
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.padding(start = 6.dp, bottom = 6.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(start = 10.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            Icons.AutoMirrored.Rounded.Comment,
                            contentDescription = null,
                            modifier = Modifier.size(13.dp),
                        )
                        CpText(
                            s.replyTo(target.user),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable { model.cancelReply() }
                                .padding(2.dp),
                        ) {
                            Icon(
                                Icons.Rounded.Close,
                                contentDescription = s.cancelReply,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    }
                }
            }
        }

        val borderColor by animateColorAsState(
            targetValue = when {
                state.draftTooLong -> MaterialTheme.colorScheme.error.copy(alpha = 0.7f)
                state.replyTarget != null || state.draft.isNotBlank() ->
                    MaterialTheme.colorScheme.primary.copy(alpha = if (isDark) 0.45f else 0.35f)
                else -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = if (isDark) 0.22f else 0.32f)
            },
            animationSpec = CpMotion.effectsFast(),
            label = "commentDockBorder",
        )

        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.extraExtraLarge,
            color = cpElevatedSurface(),
            border = BorderStroke(width = 1.dp, color = borderColor),
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextField(
                    value = state.draft,
                    onValueChange = model::updateDraft,
                    modifier = Modifier.weight(1f).focusRequester(focus),
                    placeholder = {
                        CpText(
                            s.inputPlaceholder,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                    maxLines = 4,
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent,
                        unfocusedContainerColor = Color.Transparent,
                        focusedIndicatorColor = Color.Transparent,
                        unfocusedIndicatorColor = Color.Transparent,
                        cursorColor = MaterialTheme.colorScheme.primary,
                    ),
                )

                if (state.draft.length >= COMMENT_MAX_LENGTH - 30) {
                    CpText(
                        text = "${state.draft.length}/$COMMENT_MAX_LENGTH",
                        style = CpTypography.timecode(MaterialTheme.typography.labelSmall),
                        color = if (state.draftTooLong) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 6.dp),
                    )
                }

                val sendBtnBg by animateColorAsState(
                    targetValue = if (state.canSend) MaterialTheme.colorScheme.primary else Color.Transparent,
                    animationSpec = CpMotion.effects(),
                    label = "sendBtnBg",
                )
                val sendBtnTint by animateColorAsState(
                    targetValue = if (state.canSend) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
                    animationSpec = CpMotion.effects(),
                    label = "sendBtnTint",
                )
                val sendScale by animateFloatAsState(
                    targetValue = if (state.canSend) 1f else 0.9f,
                    animationSpec = CpMotion.spatialFast(),
                    label = "sendBtnScale",
                )

                FilledIconButton(
                    onClick = model::send,
                    enabled = state.canSend,
                    shapes = IconButtonDefaults.shapes(),
                    modifier = Modifier
                        .size(38.dp)
                        .graphicsLayer {
                            scaleX = sendScale
                            scaleY = sendScale
                        },
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = sendBtnBg,
                        contentColor = sendBtnTint,
                        disabledContainerColor = Color.Transparent,
                        disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.25f),
                    ),
                ) {
                    if (state.sending) {
                        CpLoadingIndicator(Modifier.size(18.dp), color = MaterialTheme.colorScheme.onPrimary)
                    } else {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Send,
                            contentDescription = s.send,
                            modifier = Modifier.size(17.dp),
                        )
                    }
                }
            }
        }

        val hint = state.sendError ?: if (state.draftTooLong) s.tooLong(COMMENT_MAX_LENGTH) else null
        if (hint != null) {
            CpText(
                hint,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(top = 4.dp, start = 12.dp),
            )
        }
    }
}
