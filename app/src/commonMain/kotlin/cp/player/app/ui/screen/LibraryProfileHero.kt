@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package cp.player.app.ui.screen

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.Morph
import coil3.compose.AsyncImage
import cp.player.app.i18n.cpStrings
import cp.player.app.ui.component.CpMorphShape
import cp.player.app.ui.component.CpShapeBadge
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.LocalContentLayout
import cp.player.app.ui.component.legacySegmentGridShape
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.CpText as Type
import cp.player.app.ui.theme.LocalSmoothCornersEnabled
import cp.player.app.ui.theme.cpCardSurface
import cp.player.app.ui.util.rememberCoverImageRequest

/**
 * 「我的」页身份区的全部展示数据。
 *
 * 这个类刻意不持有 model / StateFlow：昵称、头像、问候语由 [LibraryScreen] 取好后
 * 一次性传进来，版式层只负责摆。窄屏与桌面两套排布读同一份事实，
 * 不会出现「桌面显示昵称、手机显示『未登录』」的分叉。
 */
internal data class LibraryProfileUi(
    /** 时段问候（`早上好` / `Good evening`），排版上是身份区上方的眉标。 */
    val greeting: String,
    /** 主标题：已登录是昵称，未登录是「未登录」。 */
    val name: String,
    /** 一行注解：已登录是账号能力提示，未登录是「登录后可同步…」。 */
    val subtitle: String,
    val avatarUrl: String?,
    /** 整块可点：进「账号与登录」，与侧栏头像同一落点。 */
    val onOpenAccount: () -> Unit,
)

/**
 * 「我的」页的四个账目数字。
 *
 * 页头统计与快捷入口副标题读的是同一份 —— 否则会出现「页头写 348 首收藏、
 * 快捷卡写 347」这种同屏自相矛盾（两处各自读一次 StateFlow 就会差一帧）。
 */
internal data class LibraryOverview(
    val playlists: Int,
    val liked: Int,
    val localSongs: Int,
    val downloads: Int,
)

/** 身份信息和统计共用一张可进入账号页的卡片。窄窗口下统计移至第二行。 */
@Composable
internal fun LibraryProfileHero(
    profile: LibraryProfileUi,
    overview: LibraryOverview,
    compact: Boolean,
    modifier: Modifier = Modifier,
) {
    val s = cpStrings()
    val scheme = MaterialTheme.colorScheme
    val stats = listOf(
        s.library.countPlaylist(overview.playlists.toString()),
        s.library.countLiked(overview.liked.toString()),
        s.library.countDownload(overview.downloads.toString()),
    )
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val hovered by interaction.collectIsHoveredAsState()
    val focused by interaction.collectIsFocusedAsState()
    val short = LocalContentLayout.current?.short == true

    Surface(
        onClick = profile.onOpenAccount,
        interactionSource = interaction,
        modifier = modifier.fillMaxWidth(),
        color = cpCardSurface(),
        shape = MaterialTheme.shapes.extraLarge,
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(if (short) 12.dp else if (compact) 16.dp else 24.dp)) {
            val textWidth = maxWidth / LocalDensity.current.fontScale.coerceAtLeast(1f)
            val inline = !compact && textWidth >= 660.dp
            val small = compact || short || textWidth < 400.dp
            val identity: @Composable (Modifier) -> Unit = { bounds ->
                Row(
                    modifier = bounds,
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(if (small) 12.dp else 20.dp),
                ) {
                    ProfileAvatar(
                        url = profile.avatarUrl,
                        size = when {
                            textWidth < 200.dp -> 48.dp
                            small -> 60.dp
                            else -> 80.dp
                        },
                        morphed = pressed || hovered || focused,
                        containerColor = scheme.primaryContainer,
                        contentColor = scheme.onPrimaryContainer,
                    )
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        CpText(profile.greeting, style = Type.labelLargeEmphasized, color = scheme.primary)
                        CpText(
                            profile.name,
                            style = if (small) Type.headlineSmallEmphasized else Type.headlineMediumEmphasized,
                            color = scheme.onSurface,
                            maxLines = 2,
                        )
                        CpText(
                            profile.subtitle,
                            style = MaterialTheme.typography.bodyMedium,
                            color = scheme.onSurfaceVariant,
                            maxLines = 2,
                        )
                    }
                    if (!inline && textWidth >= 200.dp) {
                        Icon(Icons.AutoMirrored.Filled.ArrowForward, null, tint = scheme.primary)
                    }
                }
            }
            if (inline) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    identity(Modifier.weight(1f))
                    ProfileStats(stats, stacked = false, modifier = Modifier.weight(1f))
                    Icon(Icons.AutoMirrored.Filled.ArrowForward, null, tint = scheme.primary)
                }
            } else {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    identity(Modifier.fillMaxWidth())
                    ProfileStats(stats, stacked = textWidth < 228.dp, modifier = Modifier.fillMaxWidth())
                }
            }
        }
    }
}

@Composable
private fun ProfileStats(stats: List<Pair<String, String>>, stacked: Boolean, modifier: Modifier) {
    val scheme = MaterialTheme.colorScheme
    if (stacked) {
        Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            stats.forEach { (value, label) ->
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CpText(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 2)
                    CpText(value, style = Type.titleMediumEmphasized, color = scheme.primary)
                }
            }
        }
    } else {
        Row(modifier, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            stats.forEach { (value, label) ->
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    CpText(value, style = Type.titleLargeEmphasized, color = scheme.primary)
                    CpText(
                        label,
                        style = MaterialTheme.typography.labelMedium,
                        color = scheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                    )
                }
            }
        }
    }
}

@Composable
private fun ProfileAvatar(
    url: String?,
    size: Dp,
    morphed: Boolean,
    containerColor: Color,
    contentColor: Color,
) {
    val restPolygon = MaterialShapes.Cookie9Sided
    val activePolygon = MaterialShapes.Sunny
    val morph = remember(restPolygon, activePolygon) { Morph(restPolygon, activePolygon) }
    val fraction by animateFloatAsState(
        targetValue = if (morphed) 1f else 0f,
        animationSpec = CpMotion.spatialFast(),
        label = "profileAvatarMorph",
    )
    val shape = remember(morph, fraction) { CpMorphShape(restPolygon, morph, fraction) }
    Surface(
        shape = shape,
        color = containerColor,
        contentColor = contentColor,
        modifier = Modifier.size(size),
    ) {
        if (url.isNullOrBlank()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Icon(
                    Icons.Filled.Person,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(size * 0.44f),
                )
            }
        } else {
            Box(Modifier.fillMaxSize().padding(size * 0.05f).clip(shape)) {
                AsyncImage(
                    model = rememberCoverImageRequest(url, targetPx = 256),
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
            }
        }
    }
}

/** 快捷入口与账户能力一起变化，隐藏不可用的服务。 */
internal data class LibraryQuickEntry(
    val title: String,
    val subtitle: String?,
    val icon: ImageVector,
    val onClick: () -> Unit,
    val featured: Boolean = false,
)

/** 按入口的实际数量分组。三项和四项在窄屏分别排成 2+1、2+2，末行始终铺满。 */
internal fun libraryEntryColumns(width: Dp, fontScale: Float, count: Int): Int {
    val room = width / fontScale.coerceAtLeast(1f)
    return when {
        room < 264.dp -> 1
        count == 3 && room >= 516.dp -> 3
        room >= 720.dp -> 4
        else -> 2
    }.coerceAtMost(count.coerceAtLeast(1))
}

@Composable
internal fun LibraryQuickEntries(
    entries: List<LibraryQuickEntry>,
    compact: Boolean,
    modifier: Modifier = Modifier,
) {
    val (featured, other) = entries.partition { it.featured }
    val short = LocalContentLayout.current?.short == true
    val smooth = LocalSmoothCornersEnabled.current
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val width = maxWidth
        val scale = LocalDensity.current.fontScale
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(if (short) 8.dp else 12.dp)) {
            listOf(featured, other).filter { it.isNotEmpty() }.forEach { group ->
                val primary = group.first().featured
                val columns = libraryEntryColumns(width, scale, group.size)
                val rows = group.chunked(columns)
                val gap = if (primary) 8.dp else 2.dp
                Column(verticalArrangement = Arrangement.spacedBy(gap)) {
                    rows.forEachIndexed { row, items ->
                        // 让同一行背景等高，但不固定文字高度，尊重大字号和翻译的行数。
                        Row(
                            Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                            horizontalArrangement = Arrangement.spacedBy(gap),
                        ) {
                            items.forEachIndexed { column, entry ->
                                val room = (width - gap * (items.size - 1)) / items.size / scale.coerceAtLeast(1f)
                                val shape = if (primary) MaterialTheme.shapes.largeIncreased else {
                                    legacySegmentGridShape(row, rows.size, column, items.size, smooth)
                                }
                                QuickEntry(
                                    entry = entry,
                                    index = row * columns + column,
                                    shape = shape,
                                    compact = compact || short,
                                    stacked = primary && room < 204.dp && !short,
                                    showNote = !short && (room >= 220.dp || primary && room >= 156.dp),
                                    modifier = Modifier.weight(1f).fillMaxHeight(),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickEntry(
    entry: LibraryQuickEntry,
    index: Int,
    shape: androidx.compose.ui.graphics.Shape,
    compact: Boolean,
    stacked: Boolean,
    showNote: Boolean,
    modifier: Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val (background, foreground) = when {
        !entry.featured -> cpCardSurface() to colors.onSurface
        index == 0 -> colors.primaryContainer to colors.onPrimaryContainer
        index == 3 -> colors.tertiaryContainer to colors.onTertiaryContainer
        else -> colors.secondaryContainer to colors.onSecondaryContainer
    }
    val caption: @Composable () -> Unit = {
        CpText(
            entry.title,
            style = if (entry.featured) Type.titleMediumEmphasized else Type.labelLargeEmphasized,
            color = foreground,
            maxLines = 2,
        )
        if (showNote && !entry.subtitle.isNullOrBlank()) {
            CpText(
                entry.subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = if (entry.featured) foreground else colors.onSurfaceVariant,
                maxLines = 2,
            )
        }
    }
    Surface(
        onClick = entry.onClick,
        modifier = modifier.heightIn(min = if (compact) 56.dp else 68.dp),
        shape = shape,
        color = background,
        contentColor = foreground,
    ) {
        val padding = if (compact) 12.dp else 16.dp
        if (stacked) {
            Column(
                Modifier.padding(padding),
                verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
            ) {
                Icon(entry.icon, contentDescription = null)
                caption()
            }
        } else {
            Row(
                Modifier.padding(horizontal = padding, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (entry.featured && showNote) {
                    CpShapeBadge(
                        icon = entry.icon,
                        polygon = when (index) {
                            0 -> MaterialShapes.Cookie9Sided
                            1 -> MaterialShapes.Clover4Leaf
                            2 -> MaterialShapes.Pentagon
                            else -> MaterialShapes.Sunny
                        },
                        size = 44.dp,
                        containerColor = foreground,
                        contentColor = background,
                    )
                } else {
                    Icon(entry.icon, contentDescription = null, tint = if (entry.featured) foreground else colors.primary)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) { caption() }
            }
        }
    }
}
