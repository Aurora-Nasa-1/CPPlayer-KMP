package cp.player.app.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Message
import androidx.compose.material.icons.automirrored.outlined.Message
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Insights
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.WideNavigationRailDefaults
import androidx.compose.material3.WideNavigationRailItem
import androidx.compose.material3.WideNavigationRailItemDefaults
import androidx.compose.material3.WideNavigationRailValue
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import cp.player.app.i18n.NavigationStrings
import cp.player.app.ui.component.CpText
import cp.player.app.ui.navigation.MainDestination
import cp.player.app.ui.navigation.NavShortcuts

/**
 * 快捷项在导航轨 / 手机侧栏里的展示信息：稳定 key → 文案 / 图标 / Nav3 顶层目的地。
 */
internal data class RailShortcut(
    val key: String,
    val labelOf: (NavigationStrings) -> String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val destination: MainDestination,
)

internal fun railShortcut(
    key: String,
    messagesAvailable: Boolean,
): RailShortcut? = when (key) {
    NavShortcuts.LIKED -> RailShortcut(
        key,
        { it.likedMusic },
        Icons.Filled.Favorite,
        Icons.Outlined.FavoriteBorder,
        MainDestination.LocalLibrary(initialTab = 3),
    )
    NavShortcuts.LOCAL -> RailShortcut(
        key,
        { it.localMusic },
        Icons.Filled.FolderOpen,
        Icons.Outlined.FolderOpen,
        MainDestination.LocalLibrary(initialTab = 0),
    )
    NavShortcuts.RECENT -> RailShortcut(
        key,
        { it.recentPlays },
        Icons.Filled.History,
        Icons.Outlined.History,
        MainDestination.RecentPlays,
    )
    NavShortcuts.DOWNLOADS -> RailShortcut(
        key,
        { it.downloads },
        Icons.Filled.Download,
        Icons.Outlined.Download,
        MainDestination.Downloads,
    )
    NavShortcuts.MESSAGES -> if (messagesAvailable) {
        RailShortcut(
            key,
            { it.messages },
            Icons.AutoMirrored.Filled.Message,
            Icons.AutoMirrored.Outlined.Message,
            MainDestination.Messages,
        )
    } else {
        null
    }
    NavShortcuts.INSIGHTS -> RailShortcut(
        key,
        { it.insights },
        Icons.Filled.Insights,
        Icons.Outlined.Insights,
        MainDestination.Insights,
    )
    else -> null
}

/** 快捷项的选中态：当前 Nav3 顶层目的地是否正好是它。 */
internal fun MainDestination.matches(shortcut: RailShortcut): Boolean =
    this.id == shortcut.destination.id

/**
 * 宽轨里的一个快捷项。
 */
@Composable
internal fun RailShortcutItem(
    shortcut: RailShortcut,
    selected: Boolean,
    railExpanded: Boolean,
    onClick: () -> Unit,
    labels: NavigationStrings,
) {
    val label = shortcut.labelOf(labels)
    WideNavigationRailItem(
        selected = selected,
        onClick = onClick,
        icon = {
            Icon(
                if (selected) shortcut.selectedIcon else shortcut.unselectedIcon,
                contentDescription = if (railExpanded) null else label,
                modifier = Modifier.size(24.dp),
            )
        },
        label = if (railExpanded) {
            {
                CpText(
                    label,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                )
            }
        } else {
            null
        },
        railExpanded = railExpanded,
        indicatorPadding = WideNavigationRailItemDefaults.indicatorPadding(
            railExpanded = railExpanded,
        ),
    )
}

/** 手机横屏主动收紧顶部空间，系统栏交给 WideNavigationRail 的 WindowInsets。 */
internal fun railContentPadding(railExpanded: Boolean, short: Boolean = false): PaddingValues = when {
    short -> PaddingValues(horizontal = if (railExpanded) 12.dp else 0.dp, vertical = 4.dp)
    railExpanded -> PaddingValues(horizontal = 12.dp, vertical = 12.dp)
    else -> WideNavigationRailDefaults.ContentPadding
}

/** 宽轨内容的纵向排布：顶部对齐并留 4dp 呼吸。 */
internal fun railArrangement(): Arrangement.Vertical =
    Arrangement.spacedBy(4.dp, Alignment.Top)

/** 当前 rail 形态是否展开（`WideNavigationRailValue.isExpanded` 是 internal，只能比枚举）。 */
internal fun WideNavigationRailValue.isExpandedValue(): Boolean =
    this == WideNavigationRailValue.Expanded
