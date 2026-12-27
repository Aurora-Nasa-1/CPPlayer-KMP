package cp.player.app.ui.screen

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.MenuOpen
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.window.core.layout.WindowSizeClass
import coil3.compose.AsyncImage
import cp.player.app.i18n.cpStrings
import cp.player.app.ui.component.CpContextMenu
import cp.player.app.ui.component.CpContextMenuItem
import cp.player.app.ui.component.CpHoverReveal
import cp.player.app.ui.component.CpHoverRevealPlacement
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.LocalLiquidGlassEnabled
import cp.player.app.ui.component.cpPressScale
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.cpNestedSurface
import cp.player.app.ui.theme.rememberCpCornerShape
import cp.player.app.ui.util.rememberCoverImageRequest
import cp.player.core.license.VipLicenseManager

/** 由实测侧栏宽度派生，0 为收起，1 为展开。 */
internal val LocalSidebarProgress = compositionLocalOf { 1f }

internal object SidebarMetrics {
    // WideNavigationRailItem 内部固定 20dp 缩进，56dp 指示器在 96dp 轨道上居中。
    val edge = 20.dp
    val railIndicatorWidth = 56.dp
    val collapsedWidth = railIndicatorWidth + edge * 2
    val expandedWidth = 240.dp

    fun expandedWidthFor(window: WindowSizeClass?, fontScale: Float): Dp = when {
        window?.isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_EXTRA_LARGE_LOWER_BOUND) == true ->
            if (fontScale >= 1.4f) 320.dp else 288.dp
        window?.isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_LARGE_LOWER_BOUND) == true ->
            if (fontScale >= 1.4f) 288.dp else 264.dp
        else -> expandedWidth
    }

    // 与原生横向导航项对齐。
    val itemHeight = 56.dp
    val itemHorizontal = 16.dp
    val iconSize = 24.dp
    val iconLabelGap = 8.dp
    val itemGap = 2.dp
    val playlistCover = 40.dp
    val railPlaylistCover = 32.dp

    // 动画端点对应 medium / large / largeIncreased / extraLarge。
    val cornerPressed = 12.dp
    val cornerRest = 16.dp
    val cornerCard = 20.dp
    val cornerSelected = 28.dp
}

@Composable
internal fun SidebarSectionDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(horizontal = SidebarMetrics.edge + 8.dp, vertical = 8.dp),
        thickness = 1.dp,
        color = MaterialTheme.colorScheme.outlineVariant,
    )
}

/** 只在图标模式挂载气泡，展开后的溢出文本由 [CpText] 自身处理。 */
@Composable
internal fun SidebarLabelHint(label: String, compact: Boolean, content: @Composable () -> Unit) {
    if (compact) {
        CpHoverReveal(fullText = label, placement = CpHoverRevealPlacement.End, content = content)
    } else {
        content()
    }
}

/** 收起后仍提供查看全部歌单的入口，不留零高度的可聚焦按钮。 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun SidebarPlaylistsHeader(
    label: String,
    totalCount: Int,
    showAllAction: Boolean,
    onOpenAll: () -> Unit,
) {
    val progress = LocalSidebarProgress.current
    val compact = progress < 0.5f
    val actionLabel = cpStrings().navigation.allPlaylists(totalCount)
    if (compact) {
        if (showAllAction) {
            Box(Modifier.fillMaxWidth().padding(start = SidebarMetrics.edge + 4.dp)) {
                SidebarLabelHint(actionLabel, compact = true) {
                    IconButton(onClick = onOpenAll, shapes = IconButtonDefaults.shapes()) {
                        Icon(Icons.AutoMirrored.Filled.QueueMusic, actionLabel)
                    }
                }
            }
        }
        return
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = SidebarMetrics.edge + SidebarMetrics.itemHorizontal, end = SidebarMetrics.edge)
            .heightIn(min = 48.dp)
            .alpha(progress),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CpText(
            label,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
            maxLines = 1,
        )
        if (showAllAction) {
            TextButton(
                onClick = onOpenAll,
                modifier = Modifier.semantics { contentDescription = actionLabel },
            ) {
                CpText(totalCount.toString(), style = MaterialTheme.typography.labelLarge, maxLines = 1)
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, modifier = Modifier.size(18.dp))
            }
        }
    }
}

/** 折叠开关固定在导航轨中轴；账号与其余内容可一同滚动。 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun SidebarHeader(progress: Float, onToggleCollapse: () -> Unit) {
    val s = cpStrings()
    val collapsed = progress < 0.5f
    val label = if (collapsed) s.navigation.expandSidebar else s.navigation.collapseSidebar
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = SidebarMetrics.edge + 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CpHoverReveal(fullText = label, placement = CpHoverRevealPlacement.Below) {
            IconButton(
                onClick = onToggleCollapse,
                shapes = IconButtonDefaults.shapes(),
                modifier = Modifier.size(48.dp).semantics { contentDescription = label },
            ) {
                Box(Modifier.size(SidebarMetrics.iconSize)) {
                    Icon(
                        Icons.Filled.Menu,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize().alpha(1f - progress),
                    )
                    Icon(
                        Icons.AutoMirrored.Filled.MenuOpen,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize().alpha(progress),
                    )
                }
            }
        }
        if (!collapsed) {
            CpText(
                s.navigation.musicSpace,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                modifier = Modifier.weight(1f).padding(start = 8.dp).alpha(progress),
            )
        }
    }
}

@Composable
internal fun SidebarAccountCard(
    profileName: String?,
    avatarUrl: String?,
    onOpenAccount: () -> Unit,
    onOpenUserProfile: (() -> Unit)? = null,
) {
    val s = cpStrings()
    val progress = LocalSidebarProgress.current
    val compact = progress < 0.5f
    val displayName = profileName?.takeIf { it.isNotBlank() } ?: s.navigation.account
    val accountLabel = if (onOpenUserProfile == null) {
        s.navigation.switchAccountHint
    } else {
        "$displayName · ${s.navigation.profileOrSwitchHint}"
    }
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

    Box(
        Modifier.fillMaxWidth().padding(horizontal = SidebarMetrics.edge, vertical = 8.dp),
    ) {
        val cardInteraction = remember { MutableInteractionSource() }
        val cardHovered by cardInteraction.collectIsHoveredAsState()
        val cardPressed by cardInteraction.collectIsPressedAsState()
        val rawCorner by animateDpAsState(
            targetValue = when {
                cardPressed -> SidebarMetrics.cornerPressed
                compact -> SidebarMetrics.cornerSelected
                else -> SidebarMetrics.cornerCard
            },
            animationSpec = CpMotion.spatialFast(),
            label = "sidebarAccountCardCorner",
        )
        val cardShape = rememberCpCornerShape(rawCorner.coerceAtLeast(0.dp))
        // 卡片底色恒定：hover 的视觉反馈只交给 clickable 的 M3 ripple。
        // 之前这里在 hover 时把底色 anim 成 secondaryContainer（≈选中色），
        // 与 ripple 叠成两层悬停色，还让名片看起来像第三个「被选中」的条目。
        // 副标题文案 / 颜色与箭头位移仍随 cardHovered 变化，属于行为型反馈。
        val cardColor = if (LocalLiquidGlassEnabled.current) cpNestedSurface() else MaterialTheme.colorScheme.surfaceContainer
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
                        indication = ripple(focusRingShape = cardShape),
                        role = Role.Button,
                        onClickLabel = s.navigation.switchAccount,
                        onClick = onOpenAccount,
                    )
                    .semantics { if (compact) contentDescription = accountLabel }
                    // 封面、头像、动作和轨道指示器共享 48dp 中轴。
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SidebarAvatar(avatarUrl = avatarUrl, sizeDp = 40)
                if (compact) return@Row
                Spacer(Modifier.width(SidebarMetrics.iconLabelGap * progress))
                Column(Modifier.weight(1f).alpha(progress)) {
                    CpText(
                        displayName,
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

        SidebarLabelHint(accountLabel, compact) {
            if (onOpenUserProfile != null) {
                CpContextMenu(items = accountMenuItems) { cardContent() }
            } else {
                cardContent()
            }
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
        shape = MaterialTheme.shapes.small,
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
