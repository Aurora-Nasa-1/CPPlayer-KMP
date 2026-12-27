@file:OptIn(
    androidx.compose.material3.ExperimentalMaterial3Api::class,
    androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class,
)

package cp.player.app.ui.screen

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.graphics.shapes.Morph
import coil3.compose.AsyncImage
import cp.player.app.i18n.cpStrings
import cp.player.app.ui.component.CpAutoSizeText
import cp.player.app.ui.component.CpMorphShape
import cp.player.app.ui.component.CpShapeBadge
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.cpPressScale
import cp.player.app.ui.theme.CpExpTitle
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
 * 「我的」页页头：无大卡片的编辑式身份刊头（直接铺在页面底色上），与下方抽屉式内容台面形成
 * 「开放排印 ↔ 质感容器」的 M3 Expressive 层级对比。
 *
 * 按阅读顺序承担三件事：
 * 1. **有机形变头像** —— `Cookie9Sided` 随悬停 / 按压形变为 `Sunny`，保留唯一情绪锚点；
 * 2. **刊头身份与账号胶囊** —— 主色短横线 + 问候眉标 + 展示字昵称 + 可点账号状态胶囊；
 * 3. **轻盈账目栏** —— 歌单 / 收藏 / 下载三项数字直接排在界面上，用三组强调色点区分，不再叠套小卡片。
 *
 * @param compact 窄屏档：头像与字号收一档，统计从右侧横列移到下方三等分。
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
    val avatarSize = if (compact) 64.dp else 80.dp
    // 三格账目：歌单 / 收藏 / 下载。文案取曲库字符串里的既有 count* 对，
    // 单位与数字分开返回正是为了让它们用两个字号排，并各自配一枚 M3E 强调色点。
    val stats = listOf(
        s.library.countPlaylist(overview.playlists.toString()) to scheme.primary,
        s.library.countLiked(overview.liked.toString()) to scheme.tertiary,
        s.library.countDownload(overview.downloads.toString()) to scheme.secondary,
    ).map { (pair, accent) -> LibraryStat(pair.first, pair.second, accent) }

    if (compact) {
        Column(
            modifier = modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            IdentityRow(profile = profile, avatarSize = avatarSize, compact = true)
            HeroStatStrip(stats = stats)
        }
    } else {
        Row(
            modifier = modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            IdentityRow(
                profile = profile,
                avatarSize = avatarSize,
                compact = false,
                modifier = Modifier.weight(1f),
            )
            HeroStatRail(stats = stats)
        }
    }
}

/** 「我的」页身份区的一项统计：数字与单位分开存，搭配一枚强调色点。 */
internal data class LibraryStat(
    val value: String,
    val label: String,
    val accentColor: Color = Color.Unspecified,
)

/**
 * 头像 + 眉标问候 + 展示字昵称 + 账号状态胶囊。
 *
 * 不再包一层填满整行的 `primaryContainer` 大卡片，改把交互反馈集中在两处：
 * 悬停 / 按压时头像由 `Cookie9Sided` 弹性形变为 `Sunny`，账号状态胶囊过渡到 `primaryContainer`。
 */
@Composable
private fun IdentityRow(
    profile: LibraryProfileUi,
    avatarSize: Dp,
    compact: Boolean,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val pressed by interaction.collectIsPressedAsState()
    val interactiveActive = hovered || pressed

    val pillContainer by animateColorAsState(
        targetValue = if (interactiveActive) scheme.primaryContainer else scheme.surfaceContainerLow,
        animationSpec = CpMotion.effects(),
        label = "profilePillContainer",
    )
    val pillContent by animateColorAsState(
        targetValue = if (interactiveActive) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
        animationSpec = CpMotion.effects(),
        label = "profilePillContent",
    )
    val pillBorder by animateColorAsState(
        targetValue = if (interactiveActive) {
            scheme.primary.copy(alpha = 0.28f)
        } else {
            scheme.outlineVariant.copy(alpha = 0.26f)
        },
        animationSpec = CpMotion.effects(),
        label = "profilePillBorder",
    )

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.extraLarge)
            .hoverable(interaction)
            .cpPressScale(interaction, pressedScale = 0.99f)
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = profile.onOpenAccount,
            )
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (compact) 16.dp else 20.dp),
    ) {
        ProfileAvatar(
            url = profile.avatarUrl,
            size = avatarSize,
            morphed = interactiveActive,
            containerColor = scheme.primaryContainer,
            contentColor = scheme.onPrimaryContainer,
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 6.dp),
        ) {
            // 眉标：主色短横线 + 字距拉开的时段问候，直接铺在画布上。
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    Modifier
                        .width(if (compact) 16.dp else 20.dp)
                        .height(2.5.dp)
                        .clip(CircleShape)
                        .background(scheme.primary),
                )
                CpText(
                    text = profile.greeting,
                    style = MaterialTheme.typography.labelLarge,
                    letterSpacing = 1.8.sp,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            CpAutoSizeText(
                text = profile.name,
                style = if (compact) {
                    MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold)
                } else {
                    CpExpTitle.hero(profile.name)
                },
                color = scheme.onSurface,
                maxLines = 1,
                minFontSize = 18.sp,
            )
            // 轻量可点胶囊：不给整页头套大卡片，只用一枚随行胶囊提示「可点进账号与登录」。
            Surface(
                shape = CircleShape,
                color = pillContainer,
                contentColor = pillContent,
                border = BorderStroke(1.dp, pillBorder),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(if (interactiveActive) scheme.onPrimaryContainer else scheme.primary),
                    )
                    CpText(
                        text = profile.subtitle,
                        style = MaterialTheme.typography.labelMedium,
                        color = pillContent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Icon(
                        Icons.Filled.ChevronRight,
                        contentDescription = null,
                        tint = pillContent.copy(alpha = 0.78f),
                        modifier = Modifier.size(15.dp),
                    )
                }
            }
        }
    }
}

/** 有机多边形头像：悬停 / 按压时由 `Cookie9Sided` 弹性形变为 `Sunny`。 */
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

/**
 * 桌面档：无卡片衬底的横向统计栏，三组数字直接立在页面上，以发丝线与强调色点收节奏。
 */
@Composable
private fun HeroStatRail(stats: List<LibraryStat>) {
    val scheme = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically) {
        stats.forEachIndexed { index, stat ->
            if (index > 0) {
                Box(
                    Modifier
                        .padding(horizontal = 20.dp)
                        .width(1.dp)
                        .height(30.dp)
                        .background(scheme.outlineVariant.copy(alpha = 0.45f)),
                )
            }
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                CpText(
                    text = stat.value,
                    style = CpTypography.timecode(CpText.headlineSmallExtraBold),
                    color = scheme.onSurface,
                    maxLines = 1,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    if (stat.accentColor != Color.Unspecified) {
                        Box(
                            Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(stat.accentColor),
                        )
                    }
                    CpText(
                        text = stat.label,
                        style = MaterialTheme.typography.labelMedium,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/** 窄屏档：三等分统计直接铺在页面底色上，与下方抽屉背景台面拉开呼吸留白。 */
@Composable
private fun HeroStatStrip(stats: List<LibraryStat>) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        stats.forEachIndexed { index, stat ->
            if (index > 0) {
                Box(
                    Modifier
                        .width(1.dp)
                        .height(24.dp)
                        .background(scheme.outlineVariant.copy(alpha = 0.40f)),
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                CpText(
                    text = stat.value,
                    style = CpTypography.timecode(CpText.titleLargeBold),
                    color = scheme.onSurface,
                    maxLines = 1,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    if (stat.accentColor != Color.Unspecified) {
                        Box(
                            Modifier
                                .size(5.dp)
                                .clip(CircleShape)
                                .background(stat.accentColor),
                        )
                    }
                    CpText(
                        text = stat.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurfaceVariant,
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
            accentContent.copy(alpha = 0.28f)
        } else {
            scheme.outlineVariant.copy(alpha = 0.18f)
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
        border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.18f)),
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
        targetValue = scheme.outlineVariant.copy(alpha = if (hovered) 0.48f else 0.18f),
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
