@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package cp.player.app.ui.screen

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.ChevronRight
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import cp.player.app.i18n.cpStrings
import cp.player.app.ui.component.CpAutoSizeText
import cp.player.app.ui.component.CpMorphShape
import cp.player.app.ui.component.CpShapeBadge
import cp.player.app.ui.component.CpSmoothCornerShape
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.cpPressScale
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.CpText
import cp.player.app.ui.theme.CpTypography
import cp.player.app.ui.theme.cpCardSurface
import cp.player.app.ui.theme.cpNestedSurface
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

/**
 * 「我的」页页头：一张**身份卡**，不是一个标题行。
 *
 * ### 为什么不是「问候 + 一排按钮」
 * 旧版页头是「新建 / 导入 / 搜索」三个动作按钮独占一行 —— 那是**工具栏**，
 * 不是「我的」。这个 tab 里唯一属于用户自己的东西（头像、昵称、有多少歌单、
 * 收藏了多少）一样都没出现，于是整页读起来像一张文件列表。
 *
 * 现在页头承担三件事，按阅读顺序排：
 * 1. **眉标** —— 一条短横线 + 时段问候（编辑式刊头手法，与首页首屏同源）；
 * 2. **身份** —— 有机多边形头像 + 昵称；
 * 3. **账目** —— 歌单 / 收藏 / 下载三格数字。
 *
 * 整块是 `primaryContainer` 容器 + 右上角同族辉光（[drawBehind] 径向渐变），
 * 让平涂色块有光源方向；整卡可点进账号页，右侧补一枚箭头作为可点提示。
 *
 * @param compact 窄屏档：头像与字号收一档，统计从右侧竖栏改为底部横排
 *   （窄屏右侧没有空间，硬塞会把昵称压成省略号）。
 */
@Composable
internal fun LibraryProfileHero(
    profile: LibraryProfileUi,
    overview: LibraryOverview,
    compact: Boolean,
    modifier: Modifier = Modifier,
) {
    val s = cpStrings()
    val scheme = MaterialTheme.colorScheme
    val container = scheme.primaryContainer
    val onContainer = scheme.onPrimaryContainer
    val interaction = remember { MutableInteractionSource() }
    val avatarSize = if (compact) 60.dp else 84.dp
    // 三格账目：歌单 / 收藏 / 下载。文案取曲库字符串里的既有 count* 对，
    // 单位与数字分开返回正是为了让它们用两个字号排。
    val stats = listOf(
        s.library.countPlaylist(overview.playlists.toString()),
        s.library.countLiked(overview.liked.toString()),
        s.library.countDownload(overview.downloads.toString()),
    ).map { (value, label) -> LibraryStat(value, label) }

    Surface(
        onClick = profile.onOpenAccount,
        interactionSource = interaction,
        shape = CpSmoothCornerShape(if (compact) 26.dp else 30.dp),
        color = container,
        contentColor = onContainer,
        border = BorderStroke(1.dp, onContainer.copy(alpha = 0.08f)),
        modifier = modifier.fillMaxWidth().cpPressScale(interaction, pressedScale = 0.985f),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .drawBehind {
                    // 右上角轻柔同族辉光：保留光源方向，控制低透明度避免色块过于浓重。
                    val center = Offset(size.width * 0.86f, size.height * 0.04f)
                    val radius = size.maxDimension * 0.92f
                    drawCircle(
                        brush = Brush.radialGradient(
                            0f to onContainer.copy(alpha = 0.11f),
                            0.52f to onContainer.copy(alpha = 0.03f),
                            1f to Color.Transparent,
                            center = center,
                            radius = radius,
                        ),
                        radius = radius,
                        center = center,
                    )
                },
        ) {
            if (compact) {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    IdentityRow(profile, avatarSize, compact = true)
                    HeroStatStrip(stats, onContainer)
                }
            } else {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    IdentityRow(profile, avatarSize, compact = false, modifier = Modifier.weight(1f))
                    HeroStatRail(stats, onContainer)
                    Box(
                        Modifier
                            .width(1.dp)
                            .height(30.dp)
                            .background(onContainer.copy(alpha = 0.18f)),
                    )
                    Icon(
                        Icons.Filled.ChevronRight,
                        contentDescription = null,
                        tint = onContainer.copy(alpha = 0.55f),
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
        }
    }
}

/** 「我的」页身份区的一项统计：数字与单位分开存，因为版面上是两个字号。 */
internal data class LibraryStat(val value: String, val label: String)

/** 头像 + 眉标问候 + 昵称 + 注解。窄屏与桌面共用，只差字号与头像尺寸。 */
@Composable
private fun IdentityRow(
    profile: LibraryProfileUi,
    avatarSize: Dp,
    compact: Boolean,
    modifier: Modifier = Modifier,
) {
    val onContainer = MaterialTheme.colorScheme.onPrimaryContainer
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (compact) 14.dp else 18.dp),
    ) {
        ProfileAvatar(
            url = profile.avatarUrl,
            size = avatarSize,
            containerColor = onContainer.copy(alpha = 0.16f),
            contentColor = onContainer,
        )
        Column(verticalArrangement = Arrangement.spacedBy(if (compact) 3.dp else 5.dp)) {
            // 眉标：一条短横线 + 字距 2sp 的问候，报刊刊头的手法（同首页首屏）。
            // 线与字之间留 10dp —— 8dp 时它读起来是一个破折号，不是一道分隔。
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    Modifier
                        .width(if (compact) 14.dp else 18.dp)
                        .height(1.5.dp)
                        .background(onContainer.copy(alpha = 0.45f)),
                )
                CpText(
                    text = profile.greeting,
                    style = MaterialTheme.typography.labelMedium,
                    letterSpacing = 2.sp,
                    color = onContainer.copy(alpha = 0.78f),
                    maxLines = 1,
                )
            }
            CpAutoSizeText(
                text = profile.name,
                style = if (compact) {
                    MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Medium)
                } else {
                    MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Medium)
                },
                color = onContainer,
                maxLines = 1,
                minFontSize = 15.sp,
            )
            CpText(
                text = profile.subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = onContainer.copy(alpha = 0.72f),
                maxLines = 2,
            )
        }
    }
}

/** 有机多边形头像；无头像时退回 `Person` 徽章（与 `CpEmptyState` 同一套形状语言）。 */
@Composable
private fun ProfileAvatar(
    url: String?,
    size: Dp,
    containerColor: Color,
    contentColor: Color,
) {
    if (url.isNullOrBlank()) {
        CpShapeBadge(
            icon = Icons.Filled.Person,
            polygon = MaterialShapes.Cookie9Sided,
            size = size,
            containerColor = containerColor,
            contentColor = contentColor,
        )
    } else {
        val shape = remember { CpMorphShape(MaterialShapes.Cookie9Sided) }
        Surface(shape = shape, color = containerColor, modifier = Modifier.size(size)) {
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

/**
 * 桌面档：统计竖栏（数字在上、单位在下），格与格之间一道 1dp 竖线。
 *
 * 竖栏而不是横排：桌面身份卡是**一行**，右侧天然是一条纵向留白带；
 * 三格数字摆成竖栏后与左侧头像块齐平，且不会把昵称挤窄。
 */
@Composable
private fun HeroStatRail(stats: List<LibraryStat>, contentColor: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        stats.forEachIndexed { index, stat ->
            if (index > 0) {
                Box(
                    Modifier
                        .padding(horizontal = 18.dp)
                        .width(1.dp)
                        .height(30.dp)
                        .background(contentColor.copy(alpha = 0.16f)),
                )
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CpText(
                    text = stat.value,
                    style = CpTypography.timecode(CpText.headlineSmallExtraBold),
                    color = contentColor,
                    maxLines = 1,
                )
                CpText(
                    text = stat.label,
                    style = MaterialTheme.typography.labelMedium,
                    color = contentColor.copy(alpha = 0.72f),
                    maxLines = 1,
                )
            }
        }
    }
}

/** 窄屏档：统计横排三等分，上方一道发丝线把它与身份行分开。 */
@Composable
private fun HeroStatStrip(stats: List<LibraryStat>, contentColor: Color) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(contentColor.copy(alpha = 0.14f)))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            stats.forEach { stat ->
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(1.dp),
                ) {
                    CpText(
                        text = stat.value,
                        style = CpTypography.timecode(CpText.titleLargeBold),
                        color = contentColor,
                        maxLines = 1,
                    )
                    CpText(
                        text = stat.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = contentColor.copy(alpha = 0.72f),
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

// ============================================================ 快捷入口

/**
 * 「我的」页的一个快捷入口。
 *
 * [featured] 的前两条（最近播放 / 本地媒体库）是「接着听」的决策入口，后两条
 * （私人 FM / 心动模式，在线时才出现）是「不用挑歌」的决策入口，四条走彩色容器大卡，
 * 宽屏四张平行一排、窄屏两张一行排成两行；
 * 其余几条是导航入口，收成中性卡面小行 —— 六条平铺时视觉重量被摊薄，
 * 点哪个都得逐个读小字（同一判断见首页 `HomeQuickEntry`）。
 */
internal data class LibraryQuickEntry(
    val title: String,
    val subtitle: String?,
    val icon: ImageVector,
    val onClick: () -> Unit,
    val featured: Boolean = false,
)

/** 快捷入口容器：克制的卡片表面 + 色调图标徽章，次级入口收在下方小行。 */
@Composable
internal fun LibraryQuickEntries(
    entries: List<LibraryQuickEntry>,
    compact: Boolean,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val featured = entries.filter { it.featured }
    val secondary = entries.filter { !it.featured }
    // 不再用大面积饱和容器铺满四张提级卡（避免与上方身份卡抢焦点），
    // 改把色调收敛到卡片内的图标徽章与悬停态微光上。
    val palettes = listOf(
        scheme.secondaryContainer to scheme.onSecondaryContainer,
        scheme.primaryContainer to scheme.onPrimaryContainer,
        scheme.primaryContainer to scheme.onPrimaryContainer,
        scheme.tertiaryContainer to scheme.onTertiaryContainer,
    )
    val polygons = listOf(
        MaterialShapes.Cookie9Sided,
        MaterialShapes.Clover4Leaf,
        MaterialShapes.Pentagon,
        MaterialShapes.Sunny,
    )
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (featured.isNotEmpty()) {
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val perRow = if (maxWidth >= 760.dp) featured.size.coerceAtLeast(1) else 2
                val containerModifier = if (compact || perRow > 2) Modifier.fillMaxWidth()
                else Modifier.widthIn(max = 760.dp)
                Column(
                    modifier = containerModifier,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    featured.chunked(perRow).forEachIndexed { rowIndex, rowEntries ->
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            rowEntries.forEachIndexed { columnIndex, entry ->
                                val index = rowIndex * perRow + columnIndex
                                val (bg, fg) = palettes[index % palettes.size]
                                QuickSpotlightCard(
                                    entry = entry,
                                    accentContainer = bg,
                                    accentContent = fg,
                                    polygon = polygons[index % polygons.size],
                                    compact = compact,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            if (rowEntries.size < perRow) {
                                repeat(perRow - rowEntries.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                }
            }
        }
        if (secondary.isNotEmpty()) {
            if (compact) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    secondary.forEach { entry ->
                        QuickMiniTile(entry, Modifier.weight(1f))
                    }
                    repeat(4 - secondary.size.coerceAtMost(4)) { Spacer(Modifier.weight(1f)) }
                }
            } else {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    secondary.forEach { entry ->
                        QuickSecondaryCard(entry, Modifier.weight(1f))
                    }
                    repeat(4 - secondary.size.coerceAtMost(4)) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

/**
 * 提级快捷卡：干净的卡片表面 + 圆角方色调徽章 + 克制的 Medium 标题 + 轻盈尾标。
 *
 * 悬停时底色向所属色调轻度晕染，边框提亮，既保留视觉引导又不抢上方身份卡的焦点。
 */
@Composable
private fun QuickSpotlightCard(
    entry: LibraryQuickEntry,
    accentContainer: Color,
    accentContent: Color,
    polygon: androidx.graphics.shapes.RoundedPolygon,
    compact: Boolean,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val cardBase = cpCardSurface()
    val containerColor by animateColorAsState(
        targetValue = if (hovered) lerp(cardBase, accentContainer, 0.20f) else cardBase,
        animationSpec = CpMotion.effects(),
        label = "quickCardContainer",
    )
    val borderColor by animateColorAsState(
        targetValue = if (hovered) {
            accentContent.copy(alpha = 0.26f)
        } else {
            scheme.outlineVariant.copy(alpha = 0.34f)
        },
        animationSpec = CpMotion.effects(),
        label = "quickCardBorder",
    )
    val arrowContainer by animateColorAsState(
        targetValue = if (hovered) accentContainer else cpNestedSurface(),
        animationSpec = CpMotion.effects(),
        label = "quickCardArrowBg",
    )
    val arrowTint by animateColorAsState(
        targetValue = if (hovered) accentContent else scheme.onSurfaceVariant,
        animationSpec = CpMotion.effects(),
        label = "quickCardArrowTint",
    )
    Surface(
        onClick = entry.onClick,
        interactionSource = interaction,
        shape = MaterialTheme.shapes.largeIncreased,
        color = containerColor,
        contentColor = scheme.onSurface,
        border = BorderStroke(1.dp, borderColor),
        modifier = modifier
            .height(if (compact) 96.dp else 92.dp)
            .hoverable(interaction)
            .cpPressScale(interaction, pressedScale = 0.98f),
    ) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            @Composable
            fun IconBadge(size: Dp) {
                CpShapeBadge(
                    icon = entry.icon,
                    polygon = polygon,
                    size = size,
                    containerColor = accentContainer,
                    contentColor = accentContent,
                )
            }

            @Composable
            fun ArrowPill(diameter: Dp) {
                Box(
                    Modifier.size(diameter).clip(CircleShape).background(arrowContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = null,
                        tint = arrowTint,
                        modifier = Modifier.size(diameter * 0.48f),
                    )
                }
            }

            if (maxWidth >= 260.dp) {
                Row(
                    Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    IconBadge(size = 44.dp)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        CpText(
                            text = entry.title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Medium,
                            color = scheme.onSurface,
                            maxLines = 1,
                        )
                        if (!entry.subtitle.isNullOrBlank()) {
                            CpText(
                                text = entry.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                    }
                    ArrowPill(32.dp)
                }
            } else {
                // 窄卡竖排：顶行徽章 + 轻箭头，底部满宽标题与说明。
                Column(Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 12.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        IconBadge(size = 34.dp)
                        Spacer(Modifier.weight(1f))
                        ArrowPill(26.dp)
                    }
                    Spacer(Modifier.weight(1f))
                    CpAutoSizeText(
                        text = entry.title,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium),
                        color = scheme.onSurface,
                        maxLines = 1,
                        minFontSize = 12.sp,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (!entry.subtitle.isNullOrBlank()) {
                        CpText(
                            text = entry.subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }
}

/**
 * 窄屏次级入口：72dp 迷你瓦片（圆形徽章 + 一行标签），四条并成一行。
 *
 * 与桌面那条横排小卡（[QuickSecondaryCard]）是同一批入口的两种密度：
 * 窄屏没有横向空间放「徽章 + 标题 + 副标题 + 箭头」，而纵向空间更贵，
 * 于是压成一行图标条 —— 它只需要被认出来、被点到，不需要被读。
 */
@Composable
private fun QuickMiniTile(
    entry: LibraryQuickEntry,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    Surface(
        onClick = entry.onClick,
        interactionSource = interaction,
        shape = MaterialTheme.shapes.large,
        color = cpCardSurface(),
        contentColor = scheme.onSurface,
        border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.28f)),
        modifier = modifier.height(72.dp).cpPressScale(interaction, pressedScale = 0.96f),
    ) {
        Column(
            Modifier.fillMaxSize().padding(horizontal = 4.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically),
        ) {
            Box(
                Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(scheme.secondaryContainer.copy(alpha = 0.7f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    entry.icon,
                    contentDescription = null,
                    tint = scheme.onSecondaryContainer,
                    modifier = Modifier.size(16.dp),
                )
            }
            CpAutoSizeText(
                text = entry.title,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
                color = scheme.onSurface,
                maxLines = 1,
                minFontSize = 9.sp,
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center,
            )
        }
    }
}

/** 次级入口：中性卡面小行（圆形徽章 + 标题 + 说明 + 箭头），保持同质描边与悬停微亮。 */
@Composable
private fun QuickSecondaryCard(
    entry: LibraryQuickEntry,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val cardBase = cpCardSurface()
    val containerColor by animateColorAsState(
        targetValue = if (hovered) lerp(cardBase, scheme.secondaryContainer, 0.14f) else cardBase,
        animationSpec = CpMotion.effects(),
        label = "secondaryCardContainer",
    )
    val borderColor by animateColorAsState(
        targetValue = scheme.outlineVariant.copy(alpha = if (hovered) 0.52f else 0.28f),
        animationSpec = CpMotion.effects(),
        label = "secondaryCardBorder",
    )
    Surface(
        onClick = entry.onClick,
        interactionSource = interaction,
        shape = MaterialTheme.shapes.largeIncreased,
        color = containerColor,
        contentColor = scheme.onSurface,
        border = BorderStroke(1.dp, borderColor),
        modifier = modifier
            .heightIn(min = 64.dp)
            .hoverable(interaction)
            .cpPressScale(interaction, pressedScale = 0.98f),
    ) {
        Row(
            Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(scheme.secondaryContainer.copy(alpha = 0.65f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    entry.icon,
                    contentDescription = null,
                    tint = scheme.onSecondaryContainer,
                    modifier = Modifier.size(18.dp),
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                CpText(
                    text = entry.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Medium,
                    color = scheme.onSurface,
                    maxLines = 1,
                )
                if (!entry.subtitle.isNullOrBlank()) {
                    CpText(
                        text = entry.subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
            Icon(
                Icons.Filled.ChevronRight,
                contentDescription = null,
                tint = scheme.onSurfaceVariant.copy(alpha = 0.7f),
                modifier = Modifier.size(18.dp),
            )
        }
    }
}
