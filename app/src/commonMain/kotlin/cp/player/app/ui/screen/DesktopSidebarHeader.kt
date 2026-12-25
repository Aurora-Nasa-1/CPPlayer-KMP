package cp.player.app.ui.screen

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.MenuOpen
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import cp.player.app.i18n.cpStrings
import cp.player.app.ui.component.CpContextMenu
import cp.player.app.ui.component.CpContextMenuItem
import cp.player.app.ui.component.CpHoverReveal
import cp.player.app.ui.component.CpHoverRevealPlacement
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.cpPressScale
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.CpShapes
import cp.player.app.ui.theme.LocalIsDarkTheme
import cp.player.app.ui.theme.cpNestedSurface
import cp.player.app.ui.util.rememberCoverImageRequest
import cp.player.core.license.VipLicenseManager

/**
 * 侧栏折叠进度：0 = 收起，1 = 展开。
 *
 * 用 CompositionLocal 下发而不是逐个参数传：条目、歌单行、分组标题都读它，
 * 调用点因此不必为「两档」各写一套 —— 只有**一套布局**，尺寸与透明度逐帧跟着它走。
 * 这是「看不见东西消失或出现」的前提：没有第二套内容，也就没有交叉淡化。
 */
internal val LocalSidebarProgress = staticCompositionLocalOf { 1f }

/**
 * 侧栏度量：全部落在 8dp 网格上（4dp 只作条目之间的半格过渡）。
 *
 * **为什么集中成对象**：这些数原先散在 6 个 composable 的 `padding()` / `heightIn()` 里
 * （46 / 22 / 14 / 10 / 6 / 2 …），改一次「条目高度」要同时翻三个函数，很容易出现
 * 「导航项 46dp、歌单项 42dp」这种同一列两种节拍。M3 导航栏的规格是死的：
 * 条目 56dp、图标 24dp、图标与文字 12dp、rail 指示器 56×32。
 */
internal object SidebarMetrics {

    /**
     * 展开态总宽 240dp（M3E 展开导航栏 220–260dp 档）。
     *
     * 悬浮卡片时代这里写 256，外面再扣掉 12+4 的 gutter，条目实际宽 216；
     * 贴边后不再有 gutter，写 240 才能让条目宽度与改造前**完全一致** ——
     * 换外壳不该顺带改变内容密度。
     */
    val expandedWidth = 240.dp

    /**
     * 折叠态总宽 80dp：M3 导航轨标准宽度。
     *
     * 悬浮卡片时代是 88（80 + 两侧各 4dp 呼吸），贴边后那 4dp 没有意义 ——
     * 左边就是窗口边缘，右侧由 1dp 分隔线收边。80dp 内条目撑满可用宽，
     * 56dp 指示器居中 ⇒ 两侧各 12dp，与 `NavigationRail` 一致。
     */
    val collapsedWidth = 80.dp

    /** 导航条目高度（M3 导航栏条目规格）。 */
    val itemHeight = 56.dp

    /** 条目水平内边距。 */
    val itemHorizontal = 16.dp

    /** 图标 24dp（M3 导航图标规格）。 */
    val iconSize = 24.dp

    /** 图标与文字间距 12dp（M3 导航条目规格）。 */
    val iconLabelGap = 12.dp

    /** 相邻条目间隙：上下各 2dp ⇒ 条目之间 4dp。 */
    val itemGap = 2.dp

    /** 顶栏（账号名片）与首个分组标题之间。 */
    val headerGap = 16.dp

    /**
     * 分组标题上方留白（第一个分组不加）。
     *
     * 分割线自身上下各 4dp，加上这里的 8dp ⇒ 分组之间约 45dp：
     * 8/16/24 的节奏里，分组是「24dp 量级」的停顿，不再往上堆。
     */
    val groupTop = 8.dp

    /** 分组标题与首个条目之间。 */
    val groupBottom = 8.dp

    /** 折叠态 rail 指示器 56×32（M3 `NavigationRailItem` 规格）。 */
    val railIndicatorWidth = 56.dp
    val railIndicatorHeight = 32.dp

    /** 折叠态条目最小高度：保证 ≥48dp 可点击区（指示器 + 标签）。 */
    val railItemMinHeight = 56.dp

    /** 展开态歌单缩略图 40dp；折叠态 32dp（与容器同心圆角）。 */
    val playlistCover = 40.dp
    val railPlaylistCover = 32.dp

    /**
     * 内容区水平内边距。
     *
     * ⚠️ 折叠态刻意与展开态**取同一个值**：折叠内容宽 = 80 − 24 = 56，正好等于 56dp 指示器，
     * 图标中心落在 12 + 28 = 40dp —— 与展开态的 12 + 16 + 12 = 40dp **完全重合**。
     * 两档要是差 4dp，切换时整列会横向跳一下，「边距不同、过渡不干净」说的就是这一下。
     */
    val contentHorizontalExpanded = 12.dp
    val contentHorizontalCollapsed = 12.dp

    // —— 形状：数值等于 `MaterialTheme.shapes` 的对应槽位，供 `animateDpAsState` 插值 ——

    /** 未选中条目：`shapes.large` 16dp。 */
    val cornerRest = 16.dp

    /** 账号名片 / 歌单条目：`shapes.largeIncreased` 20dp。 */
    val cornerCard = 20.dp

    /** 选中条目：28dp = 56dp 条目高度的一半 ⇒ 全圆 pill（`shapes.extraLarge`）。 */
    val cornerSelected = 28.dp

    /** 按压瞬间：`shapes.medium` 12dp，松手弹回（M3E 形状形变）。 */
    val cornerPressed = 12.dp
}

/**
 * 侧栏选中态配色：直接用主题的 `secondaryContainer` / `onSecondaryContainer`。
 *
 * 这里曾经把 `primaryContainer` 与 `secondaryContainer` 按比例 `lerp` 成「更饱和」的
 * 自定义胶囊 —— 代价是选中色不再可预期：换种子色、换明暗、纯黑模式下都会漂，
 * 而且同一界面里其他选中态（小播放器切换钮、设置行）用的是纯 `secondaryContainer`，
 * 两处对不上。M3 已经把这一组角色定义为「低强调容器 + 同族高对比前景」，直接用即可。
 */
@Composable
internal fun sidebarActiveColors(): Pair<Color, Color> {
    val scheme = MaterialTheme.colorScheme
    return scheme.secondaryContainer to scheme.onSecondaryContainer
}

/** 分组间 M3E Inset 水平分割线与上下留白（与标题留白合计 24dp 节奏）。 */
@Composable
internal fun SidebarSectionDivider(compact: Boolean = false) {
    HorizontalDivider(
        modifier = Modifier.padding(
            horizontal = if (compact) 12.dp else 8.dp,
            vertical = 4.dp,
        ),
        thickness = 1.dp,
        color = MaterialTheme.colorScheme.outlineVariant.copy(
            alpha = if (LocalIsDarkTheme.current) 0.28f else 0.42f,
        ),
    )
}

/**
 * 侧栏分组标题：`titleSmall`（14/20 Medium）。
 *
 * 之前是 `labelMedium + SemiBold` 再压到 78% 透明度：字小、又加粗，读起来像
 * 「一条被淡化的按钮文案」而不是分组标题。M3 的分组标题就取 `titleSmall`，
 * 与条目的 `labelLarge` 同字号但字重不同，靠形状和位置区分层级。
 */
@Composable
internal fun SidebarSection(label: String, first: Boolean = false) {
    CpText(
        label,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(
            start = SidebarMetrics.itemHorizontal,
            end = SidebarMetrics.itemHorizontal,
            top = if (first) 0.dp else SidebarMetrics.groupTop,
            bottom = SidebarMetrics.groupBottom,
        ),
    )
}

/**
 * 「我的歌单」分组标题行：附带简洁总数 / 全部入口。
 *
 * 入口的**可点击区 48dp、可见胶囊 32dp**：M3 的 chip 就是 32dp 高，
 * 但把点击区一起压到 32dp 会让它在鼠标下难命中，所以外层撑 48dp 命中区、
 * 内层才画胶囊。
 */
@Composable
internal fun SidebarPlaylistsHeader(
    label: String,
    totalCount: Int,
    showAllAction: Boolean,
    onOpenAll: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val s = cpStrings()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(
                start = SidebarMetrics.itemHorizontal,
                end = 8.dp,
                top = SidebarMetrics.groupTop,
                bottom = if (showAllAction) 0.dp else SidebarMetrics.groupBottom,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CpText(
            label,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        if (showAllAction) {
            val interaction = remember { MutableInteractionSource() }
            Box(
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .cpPressScale(interaction, 0.96f)
                    .clickable(
                        interactionSource = interaction,
                        indication = null,
                        onClick = onOpenAll,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    modifier = Modifier
                        .clip(CpShapes.full)
                        // hover / press 统一交给 M3 ripple；涟漪按可见胶囊裁剪，
                        // 不会盖到 48dp 命中区外圈。
                        .indication(interaction, ripple())
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CpText(
                        totalCount.toString(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Icon(
                        Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = s.navigation.allPlaylists(totalCount),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}

/**
 * M3E 侧栏顶部：
 * - 顶行左侧锚定折叠/展开开关（展开与收起态同位置，不与桌面标题栏冲突），不再展示音源标志；
 * - 下方放置无边框色调化的个人名片胶囊（`cpNestedSurface`），支持点击切号与右键查看个人主页。
 */
@Composable
internal fun SidebarHeader(
    profileName: String?,
    avatarUrl: String?,
    progress: Float = 1f,
    onToggleCollapse: () -> Unit = {},
    onOpenAccount: () -> Unit = {},
    onOpenUserProfile: (() -> Unit)? = null,
) {
    val s = cpStrings()
    val collapsed = progress < 0.5f
    val accountMenuItems = remember(onOpenUserProfile, onOpenAccount, s) {
        buildList {
            if (onOpenUserProfile != null) {
                add(
                    CpContextMenuItem(
                        s.navigation.viewProfile,
                        Icons.Filled.Person,
                        onClick = onOpenUserProfile,
                    ),
                )
            }
            add(
                CpContextMenuItem(
                    s.navigation.switchAccount,
                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    onClick = onOpenAccount,
                ),
            )
        }
    }

    // 折叠态**不再走另一套布局**：下面这棵 Column（开关 + 名片）在两档下是同一棵，
    // 只是宽度变窄、文字透明度收到 0。原先这里有一条 `if (collapsed) { … return }` 的
    // 早退分支，两套结构切换时就是「东西消失又出现」的来源。
    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            CpHoverReveal(
                fullText = if (collapsed) s.navigation.expandSidebar else s.navigation.collapseSidebar,
                placement = CpHoverRevealPlacement.Below,
            ) {
                IconButton(
                    onClick = onToggleCollapse,
                    modifier = Modifier.size(48.dp),
                ) {
                    // 两个图标叠在同一点、按进度交叉透明度：位置不动，也没有第二套布局。
                    Box(Modifier.size(SidebarMetrics.iconSize)) {
                        Icon(
                            Icons.Filled.Menu,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.fillMaxSize().alpha(1f - progress),
                        )
                        Icon(
                            Icons.AutoMirrored.Filled.MenuOpen,
                            contentDescription = s.navigation.collapseSidebar,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.fillMaxSize().alpha(progress),
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(8.dp))

        val cardInteraction = remember { MutableInteractionSource() }
        val cardHovered by cardInteraction.collectIsHoveredAsState()
        val cardPressed by cardInteraction.collectIsPressedAsState()
        val rawCorner by animateDpAsState(
            targetValue = if (cardPressed) {
                SidebarMetrics.cornerPressed
            } else {
                SidebarMetrics.cornerCard
            },
            animationSpec = CpMotion.spatialFast(),
            label = "sidebarAccountCardCorner",
        )
        val cardShape = RoundedCornerShape(rawCorner.coerceAtLeast(0.dp))
        // 卡片底色恒定：hover 的视觉反馈只交给 clickable 的 M3 ripple。
        // 之前这里在 hover 时把底色 anim 成 secondaryContainer（≈选中色），
        // 与 ripple 叠成两层悬停色，还让名片看起来像第三个「被选中」的条目。
        // 副标题文案 / 颜色与箭头位移仍随 cardHovered 变化，属于行为型反馈。
        val cardColor = cpNestedSurface()
        val arrowShiftPx = with(LocalDensity.current) { 2.dp.roundToPx() }
        val arrowOffsetX by animateIntAsState(
            targetValue = if (cardHovered) arrowShiftPx else 0,
            animationSpec = CpMotion.spatialFast(),
            label = "sidebarAccountArrowOffset",
        )
        // 副标题不再写「切换账号」：那一行留给身份标识 ——
        // 音频授权已激活就挂 VIP 徽标，未激活（或该能力不可用）则挂产品名 CPPlayer。
        // 切号入口本身还在：点卡片、右键菜单都能到，删掉的只是这行字。
        val vipLicense by VipLicenseManager.licenseState.collectAsState()
        val vipActivated = vipLicense.isActivated

        val cardContent: @Composable () -> Unit = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .cpPressScale(cardInteraction, 0.98f)
                    .clip(cardShape)
                    .background(cardColor)
                    .clickable(
                        interactionSource = cardInteraction,
                        indication = ripple(),
                        onClick = onOpenAccount,
                    )
                    // 水平内边距取 8：折叠态头像中心在 12 + 28 = 40dp，
                    // 这里 12 + 8 + 20(头像半径) = 40dp —— 两档头像同心，切换时不会横移。
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SidebarAvatar(avatarUrl = avatarUrl, sizeDp = 40)
                Spacer(Modifier.width(SidebarMetrics.iconLabelGap * progress))
                Column(Modifier.weight(1f).alpha(progress)) {
                    CpText(
                        profileName ?: s.navigation.musicSpace,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(2.dp))
                    if (vipActivated) {
                        SidebarVipBadge()
                    } else {
                        CpText(
                            "CPPlayer",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Spacer(Modifier.width(4.dp * progress))
                Icon(
                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = if (cardHovered) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f)
                    },
                    modifier = Modifier
                        .size(20.dp)
                        .alpha(progress)
                        .offset { IntOffset(arrowOffsetX, 0) },
                )
            }
        }

        if (onOpenUserProfile != null) {
            CpContextMenu(items = accountMenuItems) {
                cardContent()
            }
        } else {
            cardContent()
        }
    }
}

@Composable
private fun SidebarAvatar(avatarUrl: String?, sizeDp: Int) {
    if (!avatarUrl.isNullOrBlank()) {
        AsyncImage(
            model = rememberCoverImageRequest(avatarUrl, targetPx = 128),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(sizeDp.dp).clip(CircleShape),
        )
    } else {
        Surface(
            modifier = Modifier.size(sizeDp.dp),
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primaryContainer,
        ) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Icon(
                    Icons.Filled.Person,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size((sizeDp * 0.52f).dp),
                )
            }
        }
    }
}

/**
 * 账号卡片副标题位的身份徽标。
 *
 * 只有两档：音频授权已激活 → VIP 胶囊；否则 → 产品名（见调用点）。
 *
 * 底色刻意用 `tertiaryContainer` 而不是 `primaryContainer`：后者在导航里已经是
 * 「选中条目」的语义，挂到账号上会和左侧高亮的条目撞车，让人以为账号也是一个被选中项。
 */
@Composable
private fun SidebarVipBadge() {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
    ) {
        Box(Modifier.padding(horizontal = 6.dp, vertical = 1.dp)) {
            CpText(
                "VIP",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}
