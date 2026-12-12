package cp.player.app.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import cp.player.app.AppModel
import cp.player.app.i18n.cpStrings
import cp.player.app.platform.BackHandler
import cp.player.app.ui.component.CpText
import cp.player.app.ui.navigation.NavShortcuts
import cp.player.app.ui.util.rememberCoverImageRequest
import kotlinx.coroutines.launch

/**
 * 手机端侧边导航宿主（参考 PixelPlayerOSS `AppSidebarDrawer`）。
 *
 * ## 延迟是怎么修的
 *
 * 旧实现用 M3E `ModalWideNavigationRail` 且关闭时 `if (!visible) return`。卡顿来自两处：
 * 1. `ModalWideNavigationRail` 基于**独立 Dialog 窗口**，每次打开都新建窗口、冷组合全部条目；
 * 2. 关闭要先 `collapse()`（模态轨会收缩成窄轨）再 dispose，动画语义不对、拖影明显。
 *
 * 这里保留「关闭即不进组合」的零覆盖节点做法，但把组件换成 PixelPlayerOSS 同款的
 * `ModalNavigationDrawer` + `ModalDrawerSheet` + `DrawerState` —— 它是**布局内**的
 * AnchoredDraggable，没有窗口反复创建；开关只走 `drawerState.open()` / `close()`，
 * 遮罩点击 / 边缘手势 / 返回键 / 选中条目都触发同一条滑出动画，**动画结束后**再由
 * [onDismiss] 通知宿主移出组合，不会瞬间消失，也不会在关闭途中被 dispose。
 *
 * ## 面板定位
 *
 * 它不是「第二根底部导航栏」。顶部是账号名片，中间是主 tab + 快捷方式便当格，底部固定设置 ——
 * 一个承载快捷入口与更多目的地的 hub，主 tab 只是其中一组。快捷项顺序 / 开关来自 [NavShortcuts]。
 *
 * @param visible 宿主期望的开关状态（顶栏菜单按钮置 true，关闭回调置 false）
 * @param onDismiss 请求关闭；抽屉滑出动画真正结束后才回调，由宿主把 [visible] 置 false
 */
@Composable
internal fun MobileSideSheet(
    visible: Boolean,
    onDismiss: () -> Unit,
    tabs: List<TabItem>,
    selectedTabKey: String,
    onSelectTab: (String) -> Unit,
    shortcuts: List<RailShortcut>,
    messagesAvailable: Boolean,
    onSelectShortcut: (RailShortcut) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenAccount: () -> Unit,
) {
    // 关闭态完全不进组合：不留下任何全屏覆盖节点，从根上杜绝覆盖层挡住下方点击
    // （本仓库曾有覆盖 Box 吞掉整屏手势、把设置面板点死的事故）。
    if (!visible) return

    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    // 初始是 Closed 锚点；记录是否已经展开过，避免首帧 Closed 被误判成「用户关闭」而立刻 onDismiss。
    var didOpen by remember { mutableStateOf(false) }

    // 进入组合（visible=true）即从屏幕外滑入。
    LaunchedEffect(Unit) { drawerState.open() }

    // 唯一的关闭同步口：遮罩 / 手势 / 返回 / 选中条目都只调用 drawerState.close()，
    // 等 target=Closed 且动画 settle（isOpen=false）、并且确实展开过，才通知宿主移出组合。
    LaunchedEffect(drawerState.isOpen, drawerState.targetValue) {
        if (drawerState.targetValue == DrawerValue.Open) didOpen = true
        if (didOpen &&
            drawerState.targetValue == DrawerValue.Closed &&
            !drawerState.isOpen
        ) {
            onDismiss()
        }
    }

    // 返回键：抽屉开着时先关抽屉（只触发滑出动画），不退出当前页 / app；关闭同步交给上面的观察器。
    BackHandler(enabled = true) {
        scope.launch { drawerState.close() }
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        gesturesEnabled = drawerState.isOpen,
        drawerContent = {
            ModalDrawerSheet(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(0.84f)
                    .widthIn(max = 340.dp),
                drawerContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                MobileDrawerHub(
                    tabs = tabs,
                    selectedTabKey = selectedTabKey,
                    shortcuts = shortcuts,
                    messagesAvailable = messagesAvailable,
                    onSelectTab = onSelectTab,
                    onSelectShortcut = onSelectShortcut,
                    onOpenSettings = onOpenSettings,
                    onOpenAccount = onOpenAccount,
                    onRequestClose = { scope.launch { drawerState.close() } },
                )
            }
        },
    ) {
        // ModalNavigationDrawer 必填的内容槽：抽屉作为兄弟覆盖层挂在 Scaffold 之上，这里留空；
        // 关闭态整个 MobileSideSheet 已 early-return 移出组合，不存在常驻全屏节点。
        Box(Modifier.fillMaxSize())
    }
}

/**
 * 抽屉正文：账号名片头 → 主导航 + 快捷方式便当格（可滚动中部）→ 底部固定设置。
 */
@Composable
private fun MobileDrawerHub(
    tabs: List<TabItem>,
    selectedTabKey: String,
    shortcuts: List<RailShortcut>,
    messagesAvailable: Boolean,
    onSelectTab: (String) -> Unit,
    onSelectShortcut: (RailShortcut) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenAccount: () -> Unit,
    onRequestClose: () -> Unit,
) {
    val strings = cpStrings()
    val labels = strings.navigation
    val profile by AppModel.userProfileFlow.collectAsState()
    var showEditor by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxHeight()) {
        DrawerHeader(
            avatarUrl = profile?.avatarUrl,
            title = labels.musicSpace,
            subtitle = labels.profileOrSwitchHint,
            editContentDescription = labels.editShortcuts,
            onHeaderClick = {
                onOpenAccount()
                onRequestClose()
            },
            onEditClick = { showEditor = true },
        )

        HorizontalDivider(
            modifier = Modifier.padding(horizontal = 16.dp),
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
        )

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
        ) {
            Spacer(Modifier.height(12.dp))

            tabs.forEach { tab ->
                val selected = tab.key == selectedTabKey
                NavigationDrawerItem(
                    label = {
                        CpText(
                            tab.labelOf(labels),
                            style = MaterialTheme.typography.labelLarge,
                        )
                    },
                    selected = selected,
                    onClick = {
                        onSelectTab(tab.key)
                        onRequestClose()
                    },
                    icon = {
                        Icon(
                            if (selected) tab.selectedIcon else tab.unselectedIcon,
                            contentDescription = null,
                            modifier = Modifier.size(24.dp),
                        )
                    },
                    modifier = Modifier.padding(vertical = 2.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = drawerItemColors(),
                )
            }

            if (shortcuts.isNotEmpty()) {
                Spacer(Modifier.height(16.dp))
                SectionLabel(labels.sectionShortcuts)
                Spacer(Modifier.height(8.dp))
                ShortcutGrid(
                    shortcuts = shortcuts,
                    onSelect = { shortcut ->
                        onSelectShortcut(shortcut)
                        onRequestClose()
                    },
                )
            }

            Spacer(Modifier.height(16.dp))
        }

        HorizontalDivider(
            modifier = Modifier.padding(horizontal = 16.dp),
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
        )

        NavigationDrawerItem(
            label = {
                CpText(labels.settings, style = MaterialTheme.typography.labelLarge)
            },
            selected = false,
            onClick = {
                onOpenSettings()
                onRequestClose()
            },
            icon = {
                Icon(
                    Icons.Filled.Settings,
                    contentDescription = labels.settings,
                    modifier = Modifier.size(24.dp),
                )
            },
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            shape = RoundedCornerShape(16.dp),
            colors = drawerItemColors(),
        )
    }

    if (showEditor) {
        ShortcutEditorDialog(
            messagesAvailable = messagesAvailable,
            onDismiss = { showEditor = false },
        )
    }
}

/** 顶部账号名片：头像 + 空间名 / 切换提示，右侧是快捷方式编辑入口。 */
@Composable
private fun DrawerHeader(
    avatarUrl: String?,
    title: String,
    subtitle: String,
    editContentDescription: String,
    onHeaderClick: () -> Unit,
    onEditClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 12.dp, top = 20.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(20.dp))
                .clickable(onClick = onHeaderClick)
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!avatarUrl.isNullOrBlank()) {
                AsyncImage(
                    model = rememberCoverImageRequest(avatarUrl, targetPx = 128),
                    contentDescription = title,
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape),
                    contentScale = ContentScale.Crop,
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Filled.Person,
                        contentDescription = title,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                CpText(
                    title,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.height(2.dp))
                CpText(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        IconButton(onClick = onEditClick, modifier = Modifier.size(40.dp)) {
            Icon(
                Icons.Filled.Edit,
                contentDescription = editContentDescription,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

/** 快捷方式分组标题。 */
@Composable
private fun SectionLabel(text: String) {
    CpText(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 12.dp, top = 4.dp, bottom = 6.dp),
    )
}

/**
 * 快捷方式便当格：两列等宽 tonal 卡片，奇数项最后一格留空保持半宽，不拉伸成整行。
 * 与主导航的列表条目在视觉上区分开 —— 这是「快捷动作」区，不是第二排 tab。
 */
@Composable
private fun ShortcutGrid(
    shortcuts: List<RailShortcut>,
    onSelect: (RailShortcut) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        shortcuts.chunked(2).forEach { row ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                row.forEach { shortcut ->
                    Box(Modifier.weight(1f)) {
                        ShortcutCard(shortcut = shortcut, onClick = { onSelect(shortcut) })
                    }
                }
                if (row.size == 1) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun ShortcutCard(shortcut: RailShortcut, onClick: () -> Unit) {
    val labels = cpStrings().navigation
    val label = shortcut.labelOf(labels)
    Surface(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                shortcut.selectedIcon,
                contentDescription = label,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp),
            )
            Spacer(Modifier.width(10.dp))
            CpText(label, style = MaterialTheme.typography.labelLarge)
        }
    }
}

/**
 * 管理快捷入口：勾选即时持久化（[AppModel.setNavShortcuts]），不用再点一次保存。
 * 只列出当前音源能力下可用的项（消息入口要看音源是否支持）。
 */
@Composable
private fun ShortcutEditorDialog(
    messagesAvailable: Boolean,
    onDismiss: () -> Unit,
) {
    val strings = cpStrings()
    val labels = strings.navigation
    val enabledKeys by AppModel.navShortcutsFlow.collectAsState()
    val available = remember(messagesAvailable) {
        NavShortcuts.ALL.mapNotNull { key -> railShortcut(key, messagesAvailable) }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            CpText(labels.editShortcuts, style = MaterialTheme.typography.titleLarge)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                available.forEach { shortcut ->
                    val checked = shortcut.key in enabledKeys
                    val toggle: (Boolean) -> Unit = { isChecked ->
                        val current = enabledKeys.toMutableSet()
                        if (isChecked) current.add(shortcut.key) else current.remove(shortcut.key)
                        // 按 NavShortcuts.ALL 的规范顺序存，去重 / 未知项由 setNavShortcuts 再收敛一次。
                        AppModel.setNavShortcuts(NavShortcuts.ALL.filter { it in current })
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { toggle(!checked) }
                            .padding(vertical = 8.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = checked, onCheckedChange = toggle)
                        Spacer(Modifier.width(12.dp))
                        CpText(shortcut.labelOf(labels), style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                CpText(strings.common.close, fontWeight = FontWeight.Bold)
            }
        },
        shape = RoundedCornerShape(28.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    )
}

/** 抽屉条目配色：与平板宽轨 / 桌面侧栏同一套 secondaryContainer 选中语言。 */
@Composable
private fun drawerItemColors() = NavigationDrawerItemDefaults.colors(
    selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
    selectedIconColor = MaterialTheme.colorScheme.onSecondaryContainer,
    selectedTextColor = MaterialTheme.colorScheme.onSecondaryContainer,
    unselectedContainerColor = Color.Transparent,
    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
)
