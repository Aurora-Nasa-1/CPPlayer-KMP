package cp.player.app.ui.component

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import cp.player.app.i18n.cpStrings
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.cpCardSurface
import cp.player.app.ui.theme.cpNestedSurface
import cp.player.app.ui.util.rememberCoverImageRequest
import cp.player.core.music.AlbumSummary

/**
 * M3 Expressive 风格专辑列表项（与 [SongItem] 对齐）。
 *
 * 52dp 圆角封面 + 专辑名/歌手与发行信息 + 右侧 MoreVert 圆形按钮，
 * 按 [index] / [total] 拼接分段圆角并支持桌面端悬停播放遮罩、锚定更多菜单与右键菜单。
 */
@Composable
fun AlbumItem(
    album: AlbumSummary,
    onClick: () -> Unit,
    onOptionsClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    index: Int = 0,
    total: Int = 0,
    onLongClick: (() -> Unit)? = null,
    actions: AlbumMenuActions? = null,
) {
    val s = cpStrings()
    val effectiveContextMenu = actions?.let { albumContextMenuItems(it) }
    val hasContextMenu = !effectiveContextMenu.isNullOrEmpty()
    val showMoreButton = onOptionsClick != null || hasContextMenu
    val useAnchoredMenu = hasContextMenu && (LocalWindowChromeActive.current || onOptionsClick == null)

    val hoverEnabled = LocalWindowChromeActive.current
    val hoverInteraction = remember { MutableInteractionSource() }
    val isHovered by hoverInteraction.collectIsHoveredAsState()

    val thumbCorner = 12.dp
    val subtitle = albumSubtitle(album, s)

    ContextMenuRowContainer(menuItems = effectiveContextMenu, modifier = modifier) { rowModifier ->
        LegacyListItem(
            index = index.coerceAtLeast(0),
            total = total.coerceAtLeast(1),
            onClick = onClick,
            onLongClick = onLongClick,
            modifier = if (hoverEnabled) rowModifier.hoverable(hoverInteraction) else rowModifier,
            containerColor = cpCardSurface(),
            leadingContent = {
                Box(
                    Modifier
                        .size(52.dp)
                        .aspectRatio(1f)
                        .clip(RoundedCornerShape(thumbCorner))
                        .background(cpNestedSurface()),
                    contentAlignment = Alignment.Center,
                ) {
                    AlbumCoverThumb(
                        coverUrl = album.coverUrl,
                        corner = thumbCorner,
                        modifier = Modifier.fillMaxSize(),
                    )
                    if (hoverEnabled && actions?.onPlay != null) {
                        HoverPlayOverlay(
                            visible = isHovered,
                            onPlay = actions.onPlay,
                            contentDescription = s.library.playAll,
                        )
                    }
                }
            },
            headlineContent = {
                CpText(
                    text = album.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Normal,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                )
            },
            supportingContent = if (subtitle.isNotEmpty()) {
                {
                    CpText(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            } else {
                null
            },
            trailingContent = if (showMoreButton) {
                {
                    RowMoreOptionsButton(
                        menuItems = effectiveContextMenu,
                        useAnchoredMenu = useAnchoredMenu,
                        onOptionsClick = onOptionsClick,
                    )
                }
            } else {
                null
            },
        )
    }
}

/**
 * 专辑封面卡片（横向列表 / 桌面栅格）。
 *
 * [fillWidth] 语义与 [PlaylistCoverCard] 一致：false = 固定 160dp 正方形，true = 铺满给定宽度。
 */
@Composable
fun AlbumCoverCard(
    album: AlbumSummary,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    fillWidth: Boolean = false,
    onPlayClick: (() -> Unit)? = null,
) {
    val s = cpStrings()
    val interactionSource = remember { MutableInteractionSource() }
    val isHovered by interactionSource.collectIsHoveredAsState()
    val playBtnInteraction = remember { MutableInteractionSource() }
    val playBtnHovered by playBtnInteraction.collectIsHoveredAsState()
    val showPlayButton = onPlayClick != null && (isHovered || playBtnHovered)
    val imageScale by animateFloatAsState(
        targetValue = if (isHovered || playBtnHovered) 1.045f else 1f,
        animationSpec = CpMotion.spatialFast(),
        label = "albumCoverHoverScale",
    )
    Column(
        modifier = modifier
            .then(if (fillWidth) Modifier.fillMaxWidth() else Modifier.width(160.dp))
            .cpPressScale(interactionSource, pressedScale = 0.96f)
            .hoverable(interactionSource)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(MaterialTheme.shapes.extraLarge)
                .indication(interactionSource, LocalIndication.current),
        ) {
            AlbumCoverThumb(
                coverUrl = album.coverUrl,
                corner = 28.dp,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = imageScale
                        scaleY = imageScale
                    },
            )
            androidx.compose.animation.AnimatedVisibility(
                visible = showPlayButton,
                enter = fadeIn(CpMotion.effectsFast()) + scaleIn(CpMotion.spatialFast(), initialScale = 0.72f),
                exit = fadeOut(CpMotion.effectsFast()) + scaleOut(CpMotion.spatialFast(), targetScale = 0.72f),
                modifier = Modifier.align(Alignment.BottomEnd).padding(10.dp),
            ) {
                Surface(
                    onClick = { onPlayClick?.invoke() },
                    interactionSource = playBtnInteraction,
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    shadowElevation = 6.dp,
                    modifier = Modifier
                        .size(38.dp)
                        .hoverable(playBtnInteraction)
                        .cpPressScale(playBtnInteraction, pressedScale = 0.90f),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = s.library.playAll,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        // 标题放在封面**下方**而不是压在图上：专辑名普遍比歌单名长（常带版本后缀），
        // 压在图里两行截断会把关键信息吃掉。
        CpText(
            album.name,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            maxLines = 2,
            minLines = 2,
        )
        // 先存进局部变量再判空：`artistName` 是**跨模块的公开属性**，
        // Kotlin 不会对它做 smart cast（其它模块可能改成 var）。
        val artistName = album.artistName
        if (!artistName.isNullOrBlank()) {
            CpText(
                artistName,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

/**
 * 方形专辑封面缩略图。
 *
 * **占位块常驻最底层**（而不是「没有封面才画」）：URL 有值但图还在路上 / 已 404 时，
 * 只画 AsyncImage 会留下一块空白，看起来像渲染坏了。铺在底层三种情况都成立。
 */
@Composable
fun AlbumCoverThumb(
    coverUrl: String?,
    corner: Dp,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(corner))
            .background(cpNestedSurface()),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            Icons.Rounded.Album,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(28.dp),
        )
        if (!coverUrl.isNullOrBlank()) {
            AsyncImage(
                model = rememberCoverImageRequest(coverUrl, targetPx = 256),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        }
    }
}

/** 专辑副标题：`歌手 · N 首 · yyyy`，缺项自动省略。 */
internal fun albumSubtitle(album: AlbumSummary, s: cp.player.app.i18n.CpStrings): String = buildList {
    album.artistName?.takeIf { it.isNotBlank() }?.let(::add)
    if (album.trackCount > 0) add(s.contextMenu.trackCount(album.trackCount))
    albumYear(album)?.let(::add)
}.joinToString(" · ")

/**
 * 发行年份。
 *
 * 上游给的是毫秒时间戳，缺失或 <=0 时返回 null（**不能显示 1970** —— 那是「不知道」，
 * 不是「1970 年发的」）。
 *
 * ⚠️ 走 `cp.player.core.util.localDateTimeOf`（expect/actual）而**不是 kotlinx-datetime**：
 * 后者在本工程运行时解析到 0.7.x、编译期是 0.6.x，`kotlinx.datetime.Instant` 这个类
 * 在 0.7 里已不存在（变成 typealias），调用即 `NoClassDefFoundError`，
 * 被 `runCatching` 吞掉后表现为「年份永远不显示」。
 */
internal fun epochMillisToYear(ms: Long): String? {
    if (ms <= 0L) return null
    return runCatching { cp.player.core.util.localDateTimeOf(ms).year.toString() }.getOrNull()
}

internal fun albumYear(album: AlbumSummary): String? = album.publishTimeMs?.let(::epochMillisToYear)
