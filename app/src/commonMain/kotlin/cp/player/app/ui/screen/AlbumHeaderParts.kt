package cp.player.app.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cp.player.app.i18n.cpStrings
import cp.player.app.ui.component.AdaptiveSecondaryActionsFlow
import cp.player.app.ui.component.AlbumCoverThumb
import cp.player.app.ui.component.CpAnchoredMenu
import cp.player.app.ui.component.CpAutoSizeText
import cp.player.app.ui.component.CpContextMenuItem
import cp.player.app.ui.component.CpExpandableText
import cp.player.app.ui.component.CpSplitButton
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.SecondaryActionChip
import cp.player.app.ui.component.SecondaryActionItem
import cp.player.app.ui.component.epochMillisToYear
import cp.player.app.ui.theme.CoverFluidPaletteCache
import cp.player.app.ui.theme.LocalIsDarkTheme
import cp.player.app.ui.theme.cpCardSurface
import cp.player.app.ui.util.formatTimeMs
import cp.player.core.music.AlbumDetail

/**
 * 专辑详情**头部**：封面 + 名称 + 歌手 / 发行信息药丸 + 说明 + M3E 拆分主播放组 + 次级动作流。
 *
 * 拆到这个文件里（而不是留在 `AlbumDetailScreen.kt`）的唯一理由是**可出图**：
 * 整页要 `AppModel` + 网络才能起来，而这一块是纯数据驱动的 —— 收藏开关的选中态
 * 与文案宽度只能靠离屏渲染核对。
 *
 * 按 M3 Expressive 的「hero 详情头」组织（与 `PlaylistDetailScreen` 宽屏左栏同一套语言）：
 * 1. **纵向居中 Hero 结构**：在桌面双栏（`CpAdaptiveListDetailScaffold` 左侧约 360~410dp 窄栏）
 *    与移动单栏下均保持封面居中、标题居中、元数据药丸流式换行，避免宽屏左侧栏内「左图右文」
 *    把右侧文字与按钮组挤压到 ~100dp 导致「更多」溢出菜单与「收藏专辑」重叠；
 * 2. **标题用主色 + Bold** —— 一页的门面要一眼认出来；
 * 3. 封面圆角走 `shapes.extraLarge`（28dp），大图配大圆角与氛围光晕；
 * 4. **主次动作分离**：`CpSplitButton` 承载「全部播放 + 随机播放」主操作组；
 *    次级操作（「收藏专辑」+「添加到队列」+「搜索」+「下载全部」+「多选」+「更多」）
 *    统一使用 36dp [SecondaryActionChip]（对齐歌单页次级动作轨），经 [AdaptiveSecondaryActionsFlow]
 *    居中流式排布，高度一致且在折行余 1~2 项时自动将「更多」压成纯图标圆钮。
 *
 * ⚠️ 曲目为空时播放 / 队列 / 搜索 / 下载 / 多选动作**全部禁用**。拿不到曲目时头部仍会画出来（错误态也保留
 * 封面与名称），可点的按钮会让用户以为「点了没反应」—— 实际上队列里什么都没有。
 * 收藏与「更多」**不受曲目有无影响**：空曲目专辑同样可以被收藏、分享或查看歌手。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AlbumHeader(
    detail: AlbumDetail,
    trackCount: Int,
    totalDurationMs: Long,
    wide: Boolean,
    isFavorite: Boolean,
    favoritePending: Boolean,
    onToggleFavorite: () -> Unit,
    onPlayAll: () -> Unit,
    onShuffle: () -> Unit,
    onAddToQueue: () -> Unit,
    onDownloadAll: () -> Unit,
    searchActive: Boolean = false,
    onToggleSearch: (() -> Unit)? = null,
    selectionMode: Boolean = false,
    onToggleSelection: (() -> Unit)? = null,
    onMore: (() -> Unit)? = null,
    moreMenuItems: List<CpContextMenuItem>? = null,
    moreMenuExpanded: Boolean = false,
    onDismissMoreMenu: () -> Unit = {},
) {
    val s = cpStrings()
    val hasTracks = trackCount > 0
    val isDark = LocalIsDarkTheme.current
    val primary = MaterialTheme.colorScheme.primary
    val ambientTint = remember(detail.coverUrl, isDark, primary) {
        detail.coverUrl?.takeIf { it.isNotBlank() }?.let {
            CoverFluidPaletteCache.get(it, isDark)?.firstOrNull()
        } ?: primary
    }
    val glowModifier = Modifier.drawBehind {
        val center = Offset(size.width / 2f, size.height * 0.52f)
        val radius = size.maxDimension * 0.88f
        drawCircle(
            brush = Brush.radialGradient(
                0f to ambientTint.copy(alpha = if (isDark) 0.20f else 0.12f),
                0.6f to ambientTint.copy(alpha = if (isDark) 0.06f else 0.04f),
                1f to Color.Transparent,
                center = center,
                radius = radius,
            ),
            radius = radius,
            center = center,
        )
    }

    val coverModifier = if (wide) {
        Modifier.size(208.dp)
    } else {
        // ⚠️ `widthIn` 必须在 `fillMaxWidth` **之前**：顺序反了约束已被钉死，
        // `widthIn` 会变成空操作（见 AGENTS.md 的宽高约束约定）。
        Modifier
            .widthIn(max = 280.dp)
            .fillMaxWidth(0.62f)
            .aspectRatio(1f)
    }

    val yearLabel = detail.publishTimeMs?.let { ms ->
        epochMillisToYear(ms)?.let { year -> s.album.releasedYear(year) }
    }
    val releaseLabel = listOfNotNull(
        yearLabel?.takeIf { it.isNotBlank() },
        detail.company?.takeIf { it.isNotBlank() },
    ).joinToString(" · ")

    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(glowModifier) {
            AlbumCoverThumb(
                coverUrl = detail.coverUrl,
                corner = AlbumCoverCorner,
                modifier = coverModifier,
            )
        }
        Spacer(Modifier.height(16.dp))
        AlbumTitle(
            name = detail.name,
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp),
        )
        AlbumMetaPills(
            artistName = detail.artistName,
            releaseLabel = releaseLabel,
            trackMeta = if (hasTracks) s.album.albumMeta(trackCount, formatTimeMs(totalDurationMs)) else null,
        )
        AlbumDescriptionBlock(detail.description, maxLines = 6)
        Spacer(Modifier.height(16.dp))
        CpSplitButton(
            onLeadingClick = onPlayAll,
            leadingContent = {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    modifier = Modifier.size(if (wide) 24.dp else 22.dp),
                )
                Spacer(Modifier.width(8.dp))
                CpText(
                    text = s.library.playAll,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                )
            },
            onTrailingClick = onShuffle,
            trailingContent = {
                Icon(
                    imageVector = Icons.Rounded.Shuffle,
                    contentDescription = s.album.shufflePlay,
                    modifier = Modifier.size(if (wide) 22.dp else 20.dp),
                )
            },
            enabled = hasTracks,
            modifier = Modifier
                .fillMaxWidth()
                .height(if (wide) 56.dp else 52.dp),
        )
        Spacer(Modifier.height(10.dp))
        val actionItems = buildList {
            add(
                SecondaryActionItem(
                    id = "favorite",
                    label = if (isFavorite) s.album.favoriteAlbumActive else s.album.favoriteAlbum,
                    icon = if (isFavorite) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkAdd,
                    enabled = !favoritePending,
                    containerColor = if (isFavorite) MaterialTheme.colorScheme.primaryContainer else cpCardSurface(),
                    contentColor = if (isFavorite) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                    onClick = onToggleFavorite,
                )
            )
            add(
                SecondaryActionItem(
                    id = "queue",
                    label = s.library.addToQueue,
                    icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                    enabled = hasTracks,
                    onClick = onAddToQueue,
                )
            )
            if (onToggleSearch != null) {
                add(
                    SecondaryActionItem(
                        id = "search",
                        label = s.common.search,
                        icon = Icons.Rounded.Search,
                        enabled = hasTracks,
                        containerColor = if (searchActive) MaterialTheme.colorScheme.primaryContainer else cpCardSurface(),
                        contentColor = if (searchActive) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                        onClick = onToggleSearch,
                    )
                )
            }
            add(
                SecondaryActionItem(
                    id = "download",
                    label = s.library.downloadAll,
                    icon = Icons.Rounded.Download,
                    enabled = hasTracks,
                    onClick = onDownloadAll,
                )
            )
            if (onToggleSelection != null) {
                add(
                    SecondaryActionItem(
                        id = "select",
                        label = s.library.multiSelect,
                        icon = Icons.Rounded.SelectAll,
                        enabled = hasTracks,
                        containerColor = if (selectionMode) MaterialTheme.colorScheme.primaryContainer else cpCardSurface(),
                        contentColor = if (selectionMode) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                        onClick = onToggleSelection,
                    )
                )
            }
        }
        if (onMore != null) {
            val moreItem = SecondaryActionItem(
                id = "more",
                label = s.library.more,
                icon = Icons.Rounded.MoreVert,
                onClick = onMore,
            )
            CpAnchoredMenu(
                expanded = moreMenuExpanded,
                onDismiss = onDismissMoreMenu,
                items = moreMenuItems,
                modifier = Modifier.fillMaxWidth(),
            ) {
                AdaptiveSecondaryActionsFlow(
                    items = actionItems,
                    moreItem = moreItem,
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        } else {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                actionItems.forEach { item ->
                    SecondaryActionChip(
                        label = item.label,
                        icon = item.icon,
                        enabled = item.enabled,
                        containerColor = item.containerColor ?: cpCardSurface(),
                        contentColor = item.contentColor ?: MaterialTheme.colorScheme.onSurface,
                        onClick = item.onClick,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AlbumMetaPills(
    artistName: String?,
    releaseLabel: String,
    trackMeta: String?,
) {
    val artist = artistName?.takeIf { it.isNotBlank() }
    val release = releaseLabel.takeIf { it.isNotBlank() }
    val tracks = trackMeta?.takeIf { it.isNotBlank() }
    if (artist == null && release == null && tracks == null) return

    Spacer(Modifier.height(8.dp))
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (artist != null) {
            AlbumMetaPill(icon = Icons.Rounded.Person, text = artist)
        }
        if (release != null) {
            AlbumMetaPill(icon = Icons.Rounded.Album, text = release)
        }
        if (tracks != null) {
            AlbumMetaPill(icon = Icons.Rounded.MusicNote, text = tracks)
        }
    }
}

@Composable
private fun AlbumMetaPill(
    icon: ImageVector,
    text: String,
) {
    Surface(
        shape = CircleShape,
        color = cpCardSurface(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(14.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            CpText(
                text = text,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

/**
 * 专辑收藏开关。
 *
 * 与其余次级动作共用 36dp [SecondaryActionChip]，避免 `ToggleButton` 默认 48dp 最小触控框导致对齐偏低。
 *
 * @param pending 收藏请求在途时置灰 —— 连点会叠出多个 `album/sub` 请求，
 *   而它们的目标状态是按**点击那一刻的本地状态**算出来的，叠起来就是反复收藏 / 取消。
 */
@Composable
internal fun AlbumFavoriteChip(
    isFavorite: Boolean,
    pending: Boolean,
    onClick: () -> Unit,
) {
    val s = cpStrings()
    SecondaryActionChip(
        label = if (isFavorite) s.album.favoriteAlbumActive else s.album.favoriteAlbum,
        icon = if (isFavorite) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkAdd,
        enabled = !pending,
        containerColor = if (isFavorite) MaterialTheme.colorScheme.primaryContainer else cpCardSurface(),
        contentColor = if (isFavorite) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
        onClick = onClick,
    )
}

/**
 * 专辑名。**主色 + Bold** —— 详情页的门面。
 *
 * 超过三行时先在 16sp 以内向下缩字，仍放不下才退回省略号。
 */
@Composable
private fun AlbumTitle(
    name: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
) {
    CpAutoSizeText(
        name,
        modifier = modifier,
        style = style,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary,
        textAlign = TextAlign.Center,
        maxLines = 3,
        minFontSize = 16.sp,
    )
}

/** 专辑说明。**不套卡片**：说明本身是长文，再包一层容器只会多一道边框和一层内边距。 */
@Composable
private fun AlbumDescriptionBlock(text: String?, maxLines: Int) {
    val desc = text?.takeIf { it.isNotBlank() } ?: return
    Spacer(Modifier.height(12.dp))
    // 专辑说明是上游写的介绍（可能几百字），6 行之外必须能展开读全 ——
    // 原来第 7 行起直接消失，没有任何入口。
    CpExpandableText(
        text = desc,
        collapsedMaxLines = maxLines,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth(),
    )
}

/**
 * 专辑封面圆角，取 M3 形状刻度的 `extraLarge`（28dp）—— 与卡片 / 弹层同一档。
 *
 * 不沿用列表缩略图的 12dp：那个值是按 60dp 的图定的，套到 208dp 的封面上会显得很方。
 */
private val AlbumCoverCorner = 28.dp
