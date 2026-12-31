package cp.player.app.ui.screen

import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Message
import androidx.compose.material.icons.automirrored.outlined.Message
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Insights
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.WideNavigationRailItem
import androidx.compose.runtime.Composable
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

// 侧栏与导航轨共用入口元数据。文案在渲染时解析，切换语言无需重建入口。
internal val LIKED_SHORTCUT = RailShortcut(
    NavShortcuts.LIKED, { it.likedMusic }, Icons.Filled.Favorite, Icons.Outlined.FavoriteBorder,
    MainDestination.LocalLibrary(initialTab = 3),
)
internal val LOCAL_SHORTCUT = RailShortcut(
    NavShortcuts.LOCAL, { it.localMusic }, Icons.Filled.FolderOpen, Icons.Outlined.FolderOpen,
    MainDestination.LocalLibrary(initialTab = 0),
)
internal val RECENT_SHORTCUT = RailShortcut(
    NavShortcuts.RECENT, { it.recentPlays }, Icons.Filled.History, Icons.Outlined.History, MainDestination.RecentPlays,
)
internal val DOWNLOADS_SHORTCUT = RailShortcut(
    NavShortcuts.DOWNLOADS, { it.downloads }, Icons.Filled.Download, Icons.Outlined.Download, MainDestination.Downloads,
)
internal val MESSAGES_SHORTCUT = RailShortcut(
    NavShortcuts.MESSAGES, { it.messages }, Icons.AutoMirrored.Filled.Message, Icons.AutoMirrored.Outlined.Message,
    MainDestination.Messages,
)
internal val INSIGHTS_SHORTCUT = RailShortcut(
    NavShortcuts.INSIGHTS, { it.insights }, Icons.Filled.Insights, Icons.Outlined.Insights, MainDestination.Insights,
)
internal val AI_ASSISTANT_SHORTCUT = RailShortcut(
    "ai_assistant", { it.aiAssistant }, Icons.Filled.AutoAwesome, Icons.Outlined.AutoAwesome, MainDestination.AiAssistant,
)

// 设置是固定入口，不参与用户的快捷项选择。
internal val RAIL_SETTINGS = RailShortcut(
    MainDestination.Settings.id, { it.settings }, Icons.Filled.Settings, Icons.Outlined.Settings, MainDestination.Settings,
)

private val shortcutsByKey = listOf(
    LIKED_SHORTCUT, LOCAL_SHORTCUT, RECENT_SHORTCUT, DOWNLOADS_SHORTCUT, MESSAGES_SHORTCUT, INSIGHTS_SHORTCUT,
).associateBy { it.key }

internal fun railShortcut(key: String, messagesAvailable: Boolean): RailShortcut? =
    if (key == NavShortcuts.MESSAGES && !messagesAvailable) null else shortcutsByKey[key]

@Composable
internal fun RailDestinationItem(
    selected: Boolean,
    railExpanded: Boolean,
    icon: ImageVector,
    label: String,
    showLabel: Boolean,
    shortcut: Boolean = false,
    onClick: () -> Unit,
) {
    WideNavigationRailItem(
        selected = selected,
        onClick = onClick,
        icon = { Icon(icon, contentDescription = if (showLabel) null else label, modifier = Modifier.size(24.dp)) },
        label = if (showLabel) {
            {
                CpText(
                    label,
                    style = if (shortcut) MaterialTheme.typography.labelLarge else LocalTextStyle.current,
                    maxLines = 1,
                )
            }
        } else {
            null
        },
        railExpanded = railExpanded,
    )
}
