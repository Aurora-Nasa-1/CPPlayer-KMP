@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package cp.player.app.ui.screen

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Comment
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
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
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import cp.player.app.AppModel
import cp.player.app.model.DynamicOrigin
import cp.player.app.model.DynamicPost
import cp.player.app.presentation.navigation.AppNavigator
import cp.player.app.presentation.navigation.AppRoute
import cp.player.app.ui.component.CpCoverPlaceholder
import cp.player.app.ui.component.CpExpandableText
import cp.player.app.ui.component.CpLoadingIndicator
import cp.player.app.ui.component.CpShimmerBox
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.LiquidGlassPreset
import cp.player.app.ui.component.LocalLiquidGlassEnabled
import cp.player.app.ui.component.cpBounceClickable
import cp.player.app.ui.component.cpLiquidGlass
import cp.player.app.ui.component.cpPressScale
import cp.player.app.ui.component.rememberLiquidGlassBorder
import cp.player.app.ui.feedback.CpHaptic
import cp.player.app.ui.feedback.LocalCpHaptics
import cp.player.app.ui.model.DynamicUiState
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.CpText as CpTextStyles
import cp.player.app.ui.theme.CpTypography
import cp.player.app.ui.theme.LocalIsDarkTheme
import cp.player.app.ui.theme.cpCardSurface
import cp.player.app.ui.theme.cpNestedSurface
import cp.player.app.ui.util.UiEvents
import cp.player.app.ui.util.formatChatTime
import cp.player.app.ui.util.rememberCoverImageRequest
import cp.player.core.music.AlbumSummary
import cp.player.core.music.CPMediaId
import cp.player.core.music.PlaylistSummary
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

// ============================================================ 动态卡片

@Composable
internal fun DynamicPostCard(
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
    val cardShape = cp.player.app.ui.theme.rememberCpCornerShape(28.dp)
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
        shape = cp.player.app.ui.theme.rememberCpCornerShape(20.dp),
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
    val spatialFast = CpMotion.spatialFast<IntOffset>()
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
                    val shape = cp.player.app.ui.theme.rememberCpCornerShape(cornerRadius)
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
    val cardShape = cp.player.app.ui.theme.rememberCpCornerShape(20.dp)
    val thumbShape = cp.player.app.ui.theme.rememberCpCornerShape(14.dp)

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
    val shape = cp.player.app.ui.theme.rememberCpCornerShape(20.dp)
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
internal fun DynamicAvatar(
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
internal fun DynamicSkeletonCard() {
    val base = cpNestedSurface()
    val highlight = MaterialTheme.colorScheme.surfaceBright
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = cp.player.app.ui.theme.rememberCpCornerShape(28.dp),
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
            CpShimmerBox(Modifier.fillMaxWidth().height(84.dp), cp.player.app.ui.theme.rememberCpCornerShape(20.dp), base, highlight)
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
internal fun DynamicFeedFooter(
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

internal fun openResource(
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

internal fun openOriginResource(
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
