package cp.player.app.ui.screen

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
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
import cp.player.app.ui.component.CpShimmerBox
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.SecondaryActionChip
import cp.player.app.ui.component.SecondaryActionItem
import cp.player.app.ui.component.TextBlockSkeleton
import cp.player.app.ui.component.cpBounceClickable
import cp.player.app.ui.component.epochMillisToYear
import cp.player.app.ui.theme.CoverFluidPaletteCache
import cp.player.app.ui.theme.LocalIsDarkTheme
import cp.player.app.ui.theme.cpCardSurface
import cp.player.app.ui.theme.cpNestedSurface
import cp.player.app.ui.util.formatTimeMs
import cp.player.core.music.AlbumDetail

/**
 * 专辑详情头部 —— 与歌单详情（`PlaylistDetailLayouts` / `PlaylistHeaderParts`）统一为同一套
 * Material 3 Expressive 视觉语言：
 *
 * - 居中大圆角专辑封面（桌面 `208dp` / 窄版 `176dp`，`extraLarge` 圆角、高光描边、8dp 投影与柔和封面环境光晕）；
 * - 居中粗体标题 + 圆角元数据药丸行（歌手可点击直达主页 / 发行信息 / 曲目数与总时长）；
 * - 可展开专辑说明（桌面左栏本身可滚动直接展开，窄版默认收起至 4 行）；
 * - 复用 [M3EPlayShufflePillGroup] 非对称双胶囊主操作组；
 * - 宽屏使用与歌单左栏一致的 [ExpressiveClusterButton] 表现性操作簇（圆形 / 圆角方形 / 宽圆角矩形交错），
 *   窄版使用 [AdaptiveSecondaryActionsFlow] 紧凑胶囊流。
 *
 * 曲目为空时播放 / 队列 / 搜索 / 下载 / 多选动作全部禁用；收藏与「更多」不受影响。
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
    onOpenArtist: (() -> Unit)? = null,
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
    val highlightBorder = remember(isDark) {
        Brush.verticalGradient(
            listOf(
                Color.White.copy(alpha = if (isDark) 0.18f else 0.50f),
                Color.White.copy(alpha = if (isDark) 0.03f else 0.12f),
            ),
        )
    }

    val coverSize = if (wide) trackListRailCoverSize() else 176.dp
    val yearLabel = detail.publishTimeMs?.let { ms ->
        epochMillisToYear(ms)?.let { year -> s.album.releasedYear(year) }
    }
    val releaseLabel = listOfNotNull(
        yearLabel?.takeIf { it.isNotBlank() },
        detail.company?.takeIf { it.isNotBlank() },
    ).joinToString(" · ")
    val trackMeta = if (hasTracks) s.album.albumMeta(trackCount, formatTimeMs(totalDurationMs)) else null

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (!wide) {
            Spacer(Modifier.height(4.dp))
        } else {
            Spacer(Modifier.height(12.dp))
        }
        // 1. M3E 居中大封面 + 环境光晕 + 高光发丝描边
        Box(
            modifier = Modifier.drawBehind {
                val center = Offset(size.width / 2f, size.height * 0.52f)
                val radius = size.maxDimension * 0.92f
                drawCircle(
                    brush = Brush.radialGradient(
                        0f to ambientTint.copy(alpha = if (isDark) 0.22f else 0.12f),
                        0.6f to ambientTint.copy(alpha = if (isDark) 0.07f else 0.04f),
                        1f to Color.Transparent,
                        center = center,
                        radius = radius,
                    ),
                    radius = radius,
                    center = center,
                )
            },
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                modifier = Modifier.widthIn(max = coverSize).fillMaxWidth().aspectRatio(1f),
                shape = MaterialTheme.shapes.extraLarge,
                color = cpNestedSurface(),
                shadowElevation = 3.dp,
                border = BorderStroke(1.dp, highlightBorder),
            ) {
                AlbumCoverThumb(
                    coverUrl = detail.coverUrl,
                    corner = AlbumCoverCorner,
                    targetSizeDp = coverSize,
                    placeholderBucketPx = 256,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }

        Spacer(Modifier.height(16.dp))

        // 2. 专辑标题
        CpAutoSizeText(
            text = detail.name,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
            maxLines = 2,
            minFontSize = 15.sp,
            modifier = Modifier
                .fillMaxWidth()
                .semantics { heading() }
                .padding(horizontal = 8.dp),
        )

        // 3. 元数据药丸行（歌手可点击跳转 / 发行信息 / 曲目数与总时长）
        AlbumMetaPills(
            artistName = detail.artistName,
            releaseLabel = releaseLabel,
            trackMeta = trackMeta,
            onOpenArtist = onOpenArtist,
        )

        Spacer(Modifier.height(if (wide) 20.dp else 16.dp))

        // 4. 与歌单详情统一的非对称双胶囊主操作组
        M3EPlayShufflePillGroup(
            onPlayAll = onPlayAll,
            onShuffle = onShuffle,
            hasTracks = hasTracks,
            isDesktopWide = wide,
            playLabel = s.library.playAll,
            shuffleDescription = s.player.shuffle,
            modifier = Modifier.fillMaxWidth(),
        )

        Spacer(Modifier.height(if (wide) 14.dp else 10.dp))

        // 5. 次级操作区：宽屏复用 M3E 表现性操作簇，窄版保持紧凑胶囊流
        if (wide) {
            val colors = MaterialTheme.colorScheme
            val clusterActions = buildList {
                add(
                    ExpressiveClusterAction(
                        id = "favorite",
                        label = if (isFavorite) s.album.favoriteAlbumActive else s.album.favoriteAlbum,
                        icon = if (isFavorite) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkAdd,
                        shape = ExpressiveActionShape.WideSquare,
                        active = isFavorite,
                        enabled = !favoritePending,
                        containerColor = if (isFavorite) colors.primaryContainer else colors.tertiaryContainer,
                        contentColor = if (isFavorite) colors.onPrimaryContainer else colors.onTertiaryContainer,
                        onClick = onToggleFavorite,
                    ),
                )
                add(
                    ExpressiveClusterAction(
                        id = "queue",
                        label = s.library.addToQueue,
                        icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                        shape = ExpressiveActionShape.Circle,
                        enabled = hasTracks,
                        onClick = onAddToQueue,
                    ),
                )
                if (onToggleSearch != null) {
                    add(
                        ExpressiveClusterAction(
                            id = "search",
                            label = s.common.search,
                            icon = Icons.Rounded.Search,
                            shape = if (searchActive) ExpressiveActionShape.Square else ExpressiveActionShape.Circle,
                            active = searchActive,
                            enabled = hasTracks,
                            onClick = onToggleSearch,
                        ),
                    )
                }
                add(
                    ExpressiveClusterAction(
                        id = "download",
                        label = s.library.downloadAll,
                        icon = Icons.Rounded.Download,
                        shape = ExpressiveActionShape.Circle,
                        enabled = hasTracks,
                        onClick = onDownloadAll,
                    ),
                )
                if (onToggleSelection != null) {
                    add(
                        ExpressiveClusterAction(
                            id = "select",
                            label = s.library.multiSelect,
                            icon = Icons.Rounded.SelectAll,
                            shape = if (selectionMode) ExpressiveActionShape.Circle else ExpressiveActionShape.Square,
                            active = selectionMode,
                            enabled = hasTracks,
                            onClick = onToggleSelection,
                        ),
                    )
                }
                if (onMore != null) {
                    add(
                        ExpressiveClusterAction(
                            id = "more",
                            label = s.library.more,
                            icon = Icons.Rounded.MoreVert,
                            shape = ExpressiveActionShape.Circle,
                            onClick = onMore,
                        ),
                    )
                }
            }
            val clusterContent: @Composable () -> Unit = {
                FlowRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    clusterActions.forEach { action ->
                        ExpressiveClusterButton(action = action)
                    }
                }
            }
            if (onMore != null) {
                CpAnchoredMenu(
                    expanded = moreMenuExpanded,
                    onDismiss = onDismissMoreMenu,
                    items = moreMenuItems,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    clusterContent()
                }
            } else {
                clusterContent()
            }
        } else {
            val actionItems = buildList {
                add(
                    SecondaryActionItem(
                        id = "favorite",
                        label = if (isFavorite) s.album.favoriteAlbumActive else s.album.favoriteAlbum,
                        icon = if (isFavorite) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkAdd,
                        enabled = !favoritePending,
                        containerColor = if (isFavorite) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.tertiaryContainer
                        },
                        contentColor = if (isFavorite) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onTertiaryContainer
                        },
                        onClick = onToggleFavorite,
                    ),
                )
                add(
                    SecondaryActionItem(
                        id = "queue",
                        label = s.library.addToQueue,
                        icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                        enabled = hasTracks,
                        onClick = onAddToQueue,
                    ),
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
                        ),
                    )
                }
                add(
                    SecondaryActionItem(
                        id = "download",
                        label = s.library.downloadAll,
                        icon = Icons.Rounded.Download,
                        enabled = hasTracks,
                        onClick = onDownloadAll,
                    ),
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
                        ),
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

        // 简介长度不应影响播放操作的位置。
        AlbumDescriptionBlock(
            text = detail.description,
            maxLines = 4,
            centered = wide,
        )
    }
}

/**
 * 移动端 `TwoRows` 折叠顶栏下方的紧凑 Hero（对齐歌单详情 `NarrowPlaylistHero`）。
 *
 * 封面、标题与状态已由可折叠顶栏承载，正文首屏直接呈现主播放操作组、高频次级操作、
 * 发行信息/可点歌手胶囊与可展开简介，让曲目列表在手机首屏立刻露出来。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AlbumCompactHero(
    detail: AlbumDetail,
    trackCount: Int,
    isFavorite: Boolean,
    favoritePending: Boolean,
    onToggleFavorite: () -> Unit,
    onPlayAll: () -> Unit,
    onShuffle: () -> Unit,
    onAddToQueue: () -> Unit,
    onDownloadAll: () -> Unit,
    onMore: () -> Unit,
    onOpenArtist: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val s = cpStrings()
    val hasTracks = trackCount > 0
    val yearLabel = detail.publishTimeMs?.let { ms ->
        epochMillisToYear(ms)?.let { year -> s.album.releasedYear(year) }
    }
    val releaseLabel = listOfNotNull(
        yearLabel?.takeIf { it.isNotBlank() },
        detail.company?.takeIf { it.isNotBlank() },
    ).joinToString(" · ")

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 4.dp, bottom = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        M3EPlayShufflePillGroup(
            onPlayAll = onPlayAll,
            onShuffle = onShuffle,
            hasTracks = hasTracks,
            isDesktopWide = false,
            playLabel = s.library.playAll,
            shuffleDescription = s.player.shuffle,
            modifier = Modifier.fillMaxWidth(),
        )

        Spacer(Modifier.height(10.dp))

        val items = listOf(
            SecondaryActionItem(
                id = "favorite",
                label = if (isFavorite) s.album.favoriteAlbumActive else s.album.favoriteAlbum,
                icon = if (isFavorite) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkAdd,
                enabled = !favoritePending,
                containerColor = if (isFavorite) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.tertiaryContainer
                },
                contentColor = if (isFavorite) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onTertiaryContainer
                },
                onClick = onToggleFavorite,
            ),
            SecondaryActionItem(
                id = "queue",
                label = s.library.addToQueue,
                icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                enabled = hasTracks,
                onClick = onAddToQueue,
            ),
            SecondaryActionItem(
                id = "download",
                label = s.library.downloadAll,
                icon = Icons.Rounded.Download,
                enabled = hasTracks,
                onClick = onDownloadAll,
            ),
        )
        val moreItem = SecondaryActionItem(
            id = "more",
            label = s.library.more,
            icon = Icons.Rounded.MoreVert,
            onClick = onMore,
        )
        AdaptiveSecondaryActionsFlow(
            items = items,
            moreItem = moreItem,
            horizontalAlignment = Alignment.Start,
            modifier = Modifier.fillMaxWidth(),
        )

        if (!detail.artistName.isNullOrBlank() || releaseLabel.isNotBlank()) {
            AlbumMetaPills(
                artistName = detail.artistName,
                releaseLabel = releaseLabel,
                trackMeta = null,
                onOpenArtist = onOpenArtist,
                centered = false,
            )
        }

        AlbumDescriptionBlock(
            text = detail.description,
            maxLines = 4,
            centered = false,
        )
    }
}

/** 与新版居中专辑详情左栏结构一一对应的骨架屏，避免加载完成时整块跳变。 */
@Composable
internal fun AlbumHeroSkeleton(
    wide: Boolean,
    modifier: Modifier = Modifier,
) {
    val coverSize = if (wide) trackListRailCoverSize() else 176.dp
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = if (wide) 20.dp else 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CpShimmerBox(
            modifier = Modifier.widthIn(max = coverSize).fillMaxWidth().aspectRatio(1f),
            shape = MaterialTheme.shapes.extraLarge,
        )
        Spacer(Modifier.height(16.dp))
        CpShimmerBox(
            modifier = Modifier.fillMaxWidth(0.65f).height(28.dp),
            shape = MaterialTheme.shapes.small,
        )
        Spacer(Modifier.height(10.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CpShimmerBox(modifier = Modifier.width(84.dp).height(24.dp), shape = CircleShape)
            CpShimmerBox(modifier = Modifier.width(108.dp).height(24.dp), shape = CircleShape)
        }
        Spacer(Modifier.height(16.dp))
        TextBlockSkeleton(lines = 2, lastLineFraction = 0.6f)
        Spacer(Modifier.height(20.dp))
        CpShimmerBox(
            modifier = Modifier
                .fillMaxWidth()
                .height(if (wide) 64.dp else 54.dp),
            shape = CircleShape,
        )
        Spacer(Modifier.height(14.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CpShimmerBox(modifier = Modifier.width(108.dp).height(46.dp), shape = MaterialTheme.shapes.medium)
            repeat(3) {
                CpShimmerBox(modifier = Modifier.size(48.dp), shape = CircleShape)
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
    onOpenArtist: (() -> Unit)? = null,
    centered: Boolean = true,
) {
    val artist = artistName?.takeIf { it.isNotBlank() }
    val release = releaseLabel.takeIf { it.isNotBlank() }
    val tracks = trackMeta?.takeIf { it.isNotBlank() }
    if (artist == null && release == null && tracks == null) return

    Spacer(Modifier.height(10.dp))
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (centered) {
            Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
        } else {
            Arrangement.spacedBy(8.dp)
        },
        verticalArrangement = Arrangement.spacedBy(8.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        if (artist != null) {
            AlbumMetaPill(
                icon = Icons.Rounded.Person,
                text = artist,
                accent = onOpenArtist != null,
                onClick = onOpenArtist,
            )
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
    accent: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    val tint = if (accent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    Surface(
        shape = CircleShape,
        color = cpCardSurface(),
        modifier = if (onClick != null) {
            Modifier.minimumInteractiveComponentSize().cpBounceClickable(shape = CircleShape, onClick = onClick)
        } else {
            Modifier
        },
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
                tint = tint,
            )
            CpText(
                text = text,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (accent) FontWeight.Medium else FontWeight.Normal,
                color = tint,
                maxLines = 1,
            )
        }
    }
}

/** 专辑说明。不套卡片：长文本直接落在页面表面上，与封面和动作区拉开阅读层次。 */
@Composable
private fun AlbumDescriptionBlock(
    text: String?,
    maxLines: Int,
    centered: Boolean = false,
) {
    val desc = text?.takeIf { it.isNotBlank() } ?: return
    Spacer(Modifier.height(if (centered) 14.dp else 10.dp))
    CpExpandableText(
        text = desc,
        collapsedMaxLines = maxLines,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = if (centered) 4.dp else 0.dp),
    )
}

/**
 * 专辑封面圆角，取 M3 形状刻度的 `extraLarge`（28dp）—— 与歌单大封面及弹层统一。
 */
private val AlbumCoverCorner = 28.dp
