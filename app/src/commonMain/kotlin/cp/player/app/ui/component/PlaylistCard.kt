package cp.player.app.ui.component

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import cp.player.core.music.PlaylistSummary
import cp.player.app.i18n.CpStrings
import cp.player.app.i18n.cpStrings
import cp.player.app.ui.anim.CoverFlight
import cp.player.app.ui.anim.coverFlightSource
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.cpCardSurface
import cp.player.app.ui.theme.cpNestedSurface
import cp.player.app.ui.theme.rememberCpCornerShape
import cp.player.app.ui.util.rememberCoverImageRequest

/**
 * 歌单卡片副标题里的归属标签：
 * - 自建歌单：[ContextMenuStrings.ownedPlaylist]
 * - 非自建且已收藏：[ContextMenuStrings.favoritedPlaylist] · 创建者
 * - 非自建且未收藏：[ContextMenuStrings.publicPlaylist] · 创建者
 */
internal fun playlistItemOwnerLabel(
    strings: CpStrings,
    isOwner: Boolean,
    isFavorite: Boolean,
    creatorName: String?,
): String {
    val creator = creatorName?.takeIf(String::isNotBlank) ?: strings.contextMenu.unknownCreator
    return when {
        isOwner -> strings.contextMenu.ownedPlaylist
        isFavorite -> "${strings.contextMenu.favoritedPlaylist} · $creator"
        else -> "${strings.contextMenu.publicPlaylist} · $creator"
    }
}

/**
 * 媒体库歌单列表项（Library 页面使用）。
 *
 * 独立圆角卡片（surfaceContainerHigh），封面 60dp（12dp 圆角）+ 歌单名 +
 * "创建的歌单/收藏 · 创建者 · N 首" 副标题 + 右侧 MoreVert 圆形按钮。
 * 外层列表负责提供 12dp 水平 / 4dp 垂直间距。
 *
 * ⚠️ 2026-10-01 订正：原文写「独立 24dp 圆角卡片 / 封面 56dp（12dp 圆角）」，
 * 与当时代码（20dp 卡片 / 60dp 封面 / 14dp 圆角）**早就对不上**了 ——
 * 这类"顺手写进 KDoc 的数字"最容易漂。现在卡片走 `shapes.largeIncreased`、
 * 封面圆角走 `thumbCorner` 常量，**不再在注释里写死尺寸**。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PlaylistItem(
    playlist: PlaylistSummary,
    isOwner: Boolean,
    onClick: () -> Unit,
    onOptionsClick: () -> Unit,
    modifier: Modifier = Modifier,
    /**
     * 是否为当前账号已收藏的歌单（仅在 [isOwner] 为 false 时生效）。
     * 媒体库等「已入库」列表保持默认 true；搜索结果等公开列表应按真实收藏状态传入，
     * 避免未收藏的歌单也显示「已收藏歌单」。
     */
    isFavorite: Boolean = true,
    /**
     * 歌单动作。非 null 时桌面端「更多」与右键共用 [playlistContextMenuItems] 的输出；
     * 手机 / 触屏仍走 [onOptionsClick] 的底部弹层。
     */
    menuActions: PlaylistMenuActions? = null,
) {
    val s = cpStrings()
    // 缩略图圆角。`coverFlightSource` 要的是 **Dp**（不是 Shape），所以这里必须留一个
    // Dp 常量给两处共用；值等于 `MaterialTheme.shapes.medium`(12dp)，改刻度时一起改。
    // ⚠️ 两处必须同值 —— 不一致的话封面飞行起止圆角会对不上，飞行途中会看到角"跳"一下。
    val thumbCorner = 12.dp
    val menuItems = menuActions?.let { playlistContextMenuItems(it) }
    val desktopMenu = menuItems != null && LocalWindowChromeActive.current
    var menuExpanded by remember { mutableStateOf(false) }
    val card: @Composable (Modifier) -> Unit = { cardModifier ->
        val cardInteraction = remember { MutableInteractionSource() }
        val rawPressed by cardInteraction.collectIsPressedAsState()
        val latchedPressed = rememberPressLatch(rawPressed, holdMillis = 110L)
        val cardCorner by animateDpAsState(
            targetValue = if (latchedPressed) 14.dp else 20.dp,
            animationSpec = CpMotion.spatialFast(),
            label = "playlistCardCorner",
        )
        Surface(
            onClick = {
                // 在卡片自身触发：无论哪条调用路径（库列表 / 搜索 / 快捷入口）都覆盖。
                CoverFlight.openPlaylist(playlist.resourceId, playlist.coverUrl)
                onClick()
            },
            interactionSource = cardInteraction,
            modifier = cardModifier
                .fillMaxWidth()
                .cpPressScale(cardInteraction, pressedScale = 0.985f),
            // 卡片静态圆角与 `shapes.largeIncreased`(20dp) 对齐，按压时弹簧收紧至 14dp。
            shape = rememberCpCornerShape(cardCorner),
            color = cpCardSurface(),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(60.dp).aspectRatio(1f).clip(rememberCpCornerShape(thumbCorner))
                        .background(cpNestedSurface())
                        .coverFlightSource(CoverFlight.playlistKey(playlist.resourceId), thumbCorner),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.AutoMirrored.Rounded.QueueMusic, null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(28.dp),
                    )
                    if (!playlist.coverUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = rememberCoverImageRequest(playlist.coverUrl, targetSizeDp = 60.dp),
                            contentDescription = null,
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop,
                        )
                    }
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    // CpText 而不是 Text：歌单名（尤其是「我喜欢的音乐 2026 年 10 月第 3 周合集」
                    // 这种）截断后仍可读全。静态观感不变，只在溢出时才挂悬停浮层。
                    CpText(
                        text = playlist.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                    Spacer(Modifier.height(2.dp))
                    val ownerStr = playlistItemOwnerLabel(s, isOwner, isFavorite, playlist.creatorName)
                    val countStr = if (playlist.trackCount > 0) s.contextMenu.trackCount(playlist.trackCount) else ""
                    CpText(
                        text = listOf(ownerStr, countStr).filter { it.isNotEmpty() }.joinToString(" · "),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
                Spacer(Modifier.width(8.dp))
                val moreButton: @Composable () -> Unit = {
                    FilledTonalIconButton(
                        onClick = {
                            if (desktopMenu) menuExpanded = true else onOptionsClick()
                        },
                        shapes = IconButtonDefaults.shapes(),
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = cpNestedSurface(),
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(
                            Icons.Rounded.MoreVert,
                            contentDescription = s.contextMenu.moreActions,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                if (desktopMenu) {
                    CpAnchoredMenu(
                        expanded = menuExpanded,
                        onDismiss = { menuExpanded = false },
                        items = menuItems,
                    ) { moreButton() }
                } else {
                    moreButton()
                }
            }
        }
    }
    if (menuItems != null) {
        CpContextMenu(items = menuItems, modifier = modifier) { card(Modifier) }
    } else {
        card(modifier)
    }
}

/**
 * M3 Expressive 歌单卡片（HorizontalPager / LazyRow / 桌面栅格使用）。
 *
 * 正方形封面 + 渐变叠加层 + 底部歌单名。
 *
 * @param fillWidth 默认 false = 固定 160dp 正方形（横向列表用）；
 *   true = 铺满调用方给定的宽度并保持正方形 —— 桌面栅格里配合 `Modifier.weight(1f)` 用，
 *   这样每行卡片能**正好铺满**而不会在右端留一条空隙。
 */
@Composable
fun PlaylistCoverCard(
    playlist: PlaylistSummary,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    fillWidth: Boolean = false,
    fillHeight: Boolean = false,
    onPlayClick: (() -> Unit)? = null,
) {
    val s = cpStrings()
    val overImage = !playlist.coverUrl.isNullOrBlank()
    val interactionSource = remember { MutableInteractionSource() }
    val isHovered by interactionSource.collectIsHoveredAsState()
    val playBtnInteraction = remember { MutableInteractionSource() }
    val playBtnHovered by playBtnInteraction.collectIsHoveredAsState()
    val showPlayButton = onPlayClick != null && (isHovered || playBtnHovered)
    val imageScale by animateFloatAsState(
        targetValue = if (isHovered || playBtnHovered) 1.045f else 1f,
        animationSpec = CpMotion.spatialFast(),
        label = "playlistCoverHoverScale",
    )
    Column(
        modifier = modifier
            .then(if (fillWidth) Modifier.fillMaxWidth() else Modifier.width(160.dp))
            .cpPressScale(interactionSource, pressedScale = 0.96f)
            .clip(MaterialTheme.shapes.extraLarge)
            .hoverable(interactionSource)
            .clickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                onClick = {
                    CoverFlight.openPlaylist(playlist.resourceId, playlist.coverUrl)
                    onClick()
                },
            ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (fillHeight) Modifier.fillMaxSize() else Modifier.aspectRatio(1f))
                .clip(MaterialTheme.shapes.extraLarge)
                .coverFlightSource(CoverFlight.playlistKey(playlist.resourceId), 28.dp),
        ) {
            // 占位块**常驻最底层**，而不是「没有封面时才画」。
            //
            // 只按「coverUrl 是否非空」决定画不画占位块，会漏掉最常见的一种中间态：
            // URL 有值、图还在路上（或已经 404）。那时 AsyncImage 什么都没画出来，
            // 只剩底部那条压暗渐变悬在卡片底色上 —— 整块磁贴看起来像渲染坏了。
            // 放在底层就三种情况都成立：图到位被盖住，图挂了/没到就露出占位块。
            // ⚠️ animated 必须为 false：桌面与手机首页一屏展示多张歌单卡片，若开动画会导致十几个
            // MorphingShape 在底层逐帧拓扑计算与重绘，引起静止时 CPU 占用与耗电。
            CpCoverPlaceholder(
                modifier = Modifier.fillMaxSize(),
                corner = 28.dp,
                animated = false,
            )
            if (overImage) {
                AsyncImage(
                    model = rememberCoverImageRequest(playlist.coverUrl, targetPx = 256),
                    contentDescription = null,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = imageScale
                            scaleY = imageScale
                        },
                    contentScale = ContentScale.Crop,
                )
                // 底部压暗遮罩，只为了让压在图上的白字可读。
                //
                // ⚠️ 这里必须用**分数** colorStops，不能写 `startY = 200f`：
                // 封面边长是 160dp，`startY=200` 已经越过底边，而 `endY` 默认无穷大
                // 会被 Compose 替换成 size.height ⇒ 渐变方向被翻转、整块被 clamp 到末色，
                // 结果是「整张封面被均匀压暗 40%」而不是「只有底部变暗」。
                Box(
                    modifier = Modifier.fillMaxSize()
                        .clip(MaterialTheme.shapes.extraLarge)
                        .background(
                            Brush.verticalGradient(
                                0.55f to Color.Transparent,
                                1f to Color.Black.copy(alpha = 0.55f),
                            )
                        ),
                )
            }
            androidx.compose.animation.AnimatedVisibility(
                visible = showPlayButton,
                enter = fadeIn(CpMotion.effectsFast()) + scaleIn(CpMotion.spatialFast(), initialScale = 0.72f),
                exit = fadeOut(CpMotion.effectsFast()) + scaleOut(CpMotion.spatialFast(), targetScale = 0.72f),
                modifier = Modifier.align(Alignment.TopEnd).padding(10.dp),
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
            CpText(
                text = playlist.name,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                // 没有封面时白字落在浅色占位块上几乎不可读，回落到主题色。
                color = if (overImage) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(Alignment.BottomStart).padding(12.dp),
            )
        }
    }
}
