package cp.player.app.ui.component

import androidx.compose.foundation.background
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import cp.player.app.i18n.cpStrings
import cp.player.app.ui.theme.cpCardSurface
import cp.player.app.ui.theme.cpNestedSurface
import cp.player.app.ui.util.rememberCoverImageRequest
import cp.player.core.music.ArtistSummary

/**
 * M3 Expressive 风格歌手 / 用户列表项（与 [SongItem] 对齐）。
 *
 * 52dp 圆形头像（与内容页方形封面区分）+ 歌手名/副标题 + 右侧 MoreVert 圆形按钮，
 * 按 [index] / [total] 拼接分段圆角并支持桌面端悬停播放遮罩、锚定更多菜单与右键菜单。
 */
@Composable
fun ArtistItem(
    artist: ArtistSummary,
    onClick: () -> Unit,
    onOptionsClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    index: Int = 0,
    total: Int = 0,
    subtitle: String? = null,
    onLongClick: (() -> Unit)? = null,
    actions: ArtistMenuActions? = null,
) {
    val s = cpStrings()
    val effectiveContextMenu = actions?.let { artistContextMenuItems(it) }
    val hasContextMenu = !effectiveContextMenu.isNullOrEmpty()
    val showMoreButton = onOptionsClick != null || hasContextMenu
    val useAnchoredMenu = hasContextMenu && (LocalWindowChromeActive.current || onOptionsClick == null)

    val hoverEnabled = LocalWindowChromeActive.current
    val hoverInteraction = remember { MutableInteractionSource() }
    val isHovered by hoverInteraction.collectIsHoveredAsState()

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
                        .clip(CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    ArtistAvatar(artist.avatarUrl, 52.dp)
                    if (hoverEnabled && actions?.onPlay != null) {
                        HoverPlayOverlay(
                            visible = isHovered,
                            onPlay = actions.onPlay,
                            contentDescription = s.contextMenu.playTopSongs,
                        )
                    }
                }
            },
            headlineContent = {
                CpText(
                    text = artist.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Normal,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                )
            },
            supportingContent = {
                CpText(
                    text = subtitle ?: s.playlistSheet.artistFallback,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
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
 * 圆形头像。
 *
 * [size] 为 null 时铺满调用方给的约束；否则固定边长（列表项用）。
 * 占位块同样**常驻最底层** —— 头像 URL 有值但图没到 / 404 时，
 * 只有 `Person` 图标可看，比一块空白可读得多。
 */
@Composable
fun ArtistAvatar(
    url: String?,
    size: Dp?,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier
            .then(if (size != null) Modifier.size(size) else Modifier.fillMaxSize())
            .clip(CircleShape)
            .background(cpNestedSurface()),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            Icons.Filled.Person,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.fillMaxSize(0.45f),
        )
        if (!url.isNullOrBlank()) {
            AsyncImage(
                model = rememberCoverImageRequest(url, targetPx = 256),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        }
    }
}
