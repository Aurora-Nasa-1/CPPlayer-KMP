package cp.player.app.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.CheckBoxOutlineBlank
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import cp.player.app.i18n.CpStrings
import cp.player.app.ui.component.CpAlertDialog
import cp.player.app.ui.component.CpAnchoredMenu
import cp.player.app.ui.component.CpCircularWavyProgressIndeterminate
import cp.player.app.ui.component.CpContextMenuItem
import cp.player.app.ui.component.CpContextMenuSeparator
import cp.player.app.ui.component.CpLoadingIndicator
import cp.player.app.ui.component.CpSearchField
import cp.player.app.ui.component.CpSpacing
import cp.player.app.ui.component.CpSplitButton
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.CpToggleChip
import cp.player.app.ui.component.CpWavyProgressIndeterminate
import cp.player.app.ui.component.LocalContentLayout
import cp.player.app.ui.component.cpPressScale
import cp.player.app.ui.model.DownloadsScreenModel
import cp.player.app.ui.model.DownloadsUiState
import cp.player.app.ui.theme.cpCardSurface
import cp.player.app.ui.theme.cpNestedSurface
import cp.player.core.local.LocalScanSettings

// ============ 顶部工具行与快捷动作 ============

/**
 * 本地库顶部：紧凑统计 + 搜索 / 筛选。
 *
 * 这里不再放概览卡：页面标题已经由路由外壳承担，统计只需要一行文字。
 * 播放 / 随机 / 扫描 / 导入统一收进下方的 [LocalLibraryQuickActions]，
 * 避免首屏出现一张抢走列表焦点的大卡片。
 *
 * 搜索框仍走全应用唯一的 [CpSearchField]，筛选按钮留在框外 —— 塞进 trailingIcon
 * 会和「清除」抢槽位。
 */
@Composable
internal fun LocalLibraryToolbar(
    state: DownloadsUiState,
    model: DownloadsScreenModel,
    strings: CpStrings,
    albumCount: Int,
    onScan: () -> Unit,
    onImport: () -> Unit,
) {
    val s = strings.downloads
    val short = LocalContentLayout.current?.short == true
    val losslessCount = remember(state.localAudioItems) {
        state.localAudioItems.count { it.isLossless }
    }

    Column(
        Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (state.localItems.isNotEmpty() && !short) {
            Row(
                Modifier.widthIn(max = CpSpacing.pageMaxWidth).fillMaxWidth()
                    .padding(horizontal = LocalContentLayout.current?.sidePadding ?: CpSpacing.pageHorizontal, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CpText(
                    buildString {
                        append(s.localSongCount(state.localAudioItems.size))
                        if (albumCount > 0) append(" · ").append(s.albumCount(albumCount))
                        if (losslessCount > 0) append(" · ").append(s.losslessCount(losslessCount))
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                )
            }
        } else if (state.localItems.isEmpty()) {
            Row(
                Modifier.widthIn(max = CpSpacing.pageMaxWidth).fillMaxWidth()
                    .padding(horizontal = LocalContentLayout.current?.sidePadding ?: CpSpacing.pageHorizontal, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                FilledTonalButton(
                    onClick = onScan,
                    enabled = !state.scanning,
                    shape = MaterialTheme.shapes.large,
                    modifier = Modifier.weight(1f).cpPressScale(),
                ) {
                    if (state.scanning) {
                        CpLoadingIndicator(
                            Modifier.size(18.dp),
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                        Spacer(Modifier.width(8.dp))
                        CpText(
                            state.scanProgress?.let { s.scanningFound(it.scanned) } ?: s.scanning,
                            maxLines = 2,
                        )
                    } else {
                        Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        CpText(s.scanDevice, maxLines = 2)
                    }
                }
                FilledTonalButton(
                    onClick = onImport,
                    enabled = !state.importing,
                    shape = MaterialTheme.shapes.large,
                    modifier = Modifier.weight(1f).cpPressScale(),
                ) {
                    if (state.importing) {
                        CpLoadingIndicator(
                            Modifier.size(18.dp),
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                        Spacer(Modifier.width(8.dp))
                        CpText(s.importing, maxLines = 2)
                    } else {
                        Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        CpText(s.importFolder, maxLines = 2)
                    }
                }
            }
        }

        if (state.scanning) {
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.widthIn(max = CpSpacing.pageMaxWidth).fillMaxWidth()
                    .padding(horizontal = LocalContentLayout.current?.sidePadding ?: CpSpacing.pageHorizontal, vertical = 4.dp),
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CpCircularWavyProgressIndeterminate(
                            modifier = Modifier.size(16.dp),
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(Modifier.width(10.dp))
                        CpText(
                            state.scanProgress?.let { s.scanningFound(it.scanned) } ?: s.scanning,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    CpWavyProgressIndeterminate(
                        modifier = Modifier.fillMaxWidth().height(4.dp),
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }

        if (state.localItems.isNotEmpty()) {
            Row(
                Modifier.widthIn(max = CpSpacing.pageMaxWidth).fillMaxWidth()
                    .padding(horizontal = LocalContentLayout.current?.sidePadding ?: CpSpacing.pageHorizontal, vertical = if (short) 2.dp else 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CpSearchField(
                    query = state.libraryQuery,
                    onQueryChange = { model.setLibraryQuery(it) },
                    onSubmit = {},
                    modifier = Modifier.weight(1f),
                    placeholder = s.librarySearchHint,
                    textStyle = MaterialTheme.typography.bodyMedium,
                )
                LibraryFilterMenu(state = state, model = model, strings = strings)
            }
        }
    }
}

/** 快捷动作的视觉层级：播放类是主动作，扫描 / 导入 / 浏览曲库是工具动作。 */
internal enum class LocalQuickActionEmphasis { PRIMARY, UTILITY }

/** 本地曲库的一颗快捷动作。 */
internal data class LocalLibraryQuickAction(
    val label: String,
    val icon: ImageVector,
    val onClick: () -> Unit,
    val enabled: Boolean = true,
    val loading: Boolean = false,
    val emphasis: LocalQuickActionEmphasis = LocalQuickActionEmphasis.PRIMARY,
)

/** 优先给主播放键足够的文字宽度，窄屏维护操作可收为图标，字号过大时改为第二行。 */
@Composable
internal fun LocalLibraryQuickActions(
    actions: List<LocalLibraryQuickAction>,
    modifier: Modifier = Modifier,
    compactNarrow: Boolean = false,
) {
    if (actions.isEmpty()) return
    val primaryActions = actions.filter { it.emphasis == LocalQuickActionEmphasis.PRIMARY }
    val utilityActions = actions.filter { it.emphasis == LocalQuickActionEmphasis.UTILITY }
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val room = maxWidth / scale
        val playRoom = maxWidth - 56.dp * utilityActions.size
        val compactFits = compactNarrow && playRoom >= 216.dp * scale
        val iconStrip = compactNarrow && !compactFits && playRoom >= 128.dp &&
            LocalContentLayout.current?.short == true
        val stackTools = room < 264.dp
        if (room >= 720.dp) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                LocalPlaybackSplit(primaryActions, Modifier.width(340.dp * scale))
                if (primaryActions.isNotEmpty() && utilityActions.isNotEmpty()) {
                    Spacer(Modifier.weight(1f))
                }
                utilityActions.forEach { action ->
                    LocalUtilityAction(action)
                }
            }
        } else if (compactFits || iconStrip) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                LocalPlaybackSplit(
                    primaryActions,
                    Modifier.weight(1f),
                    height = 48.dp,
                    compact = true,
                    iconOnly = iconStrip,
                )
                utilityActions.forEach { action ->
                    LocalCompactUtilityAction(action)
                }
            }
        } else {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                LocalPlaybackSplit(primaryActions, Modifier.fillMaxWidth())
                if (stackTools) {
                    utilityActions.forEach { action ->
                        LocalUtilityAction(action, modifier = Modifier.fillMaxWidth(), fillWidth = true)
                    }
                } else if (utilityActions.isNotEmpty()) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        utilityActions.forEach { action ->
                            LocalUtilityAction(
                                action,
                                modifier = Modifier.weight(1f),
                                fillWidth = true,
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * 播放 / 随机合并成一颗 Expressive split button。
 *
 * 这是全应用已经建立的「播放对」语言（本地歌单 / 文件夹 / 专辑 / 艺术家详情都这样）：
 * 左半是主角，右半是固定宽度的随机键。按压时两半按 M3E 的连通形状各自撑开 / 收窄，
 * 比两颗并排按钮更有动作感，也让首屏只有一个视觉焦点。
 */
@Composable
private fun LocalPlaybackSplit(
    actions: List<LocalLibraryQuickAction>,
    modifier: Modifier,
    height: Dp = 56.dp,
    compact: Boolean = false,
    iconOnly: Boolean = false,
) {
    val play = actions.getOrNull(0) ?: return
    val shuffle = actions.getOrNull(1)
    val leading: @Composable RowScope.() -> Unit = {
        if (iconOnly && !play.loading) {
            Icon(play.icon, contentDescription = play.label)
        } else {
            PlaybackGlyph(play, iconSize = if (compact) 20.dp else 22.dp)
            Spacer(Modifier.width(if (compact) 8.dp else 10.dp))
            CpText(
                play.label,
                style = if (compact) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
            )
        }
    }
    if (shuffle == null) {
        FilledTonalButton(
            onClick = play.onClick,
            enabled = play.enabled,
            shape = MaterialTheme.shapes.large,
            modifier = modifier.height(height).cpPressScale(),
            content = leading,
        )
        return
    }
    CpSplitButton(
        onLeadingClick = play.onClick,
        leadingContent = leading,
        onTrailingClick = shuffle.onClick,
        trailingContent = {
            if (shuffle.loading) {
                CpLoadingIndicator(
                    Modifier.size(if (compact) 18.dp else 20.dp),
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            } else {
                Icon(
                    shuffle.icon,
                    contentDescription = shuffle.label,
                    modifier = Modifier.size(if (compact) 18.dp else 20.dp),
                )
            }
        },
        enabled = play.enabled && shuffle.enabled,
        trailingWidth = if (compact) 64.dp else 76.dp,
        modifier = modifier.height(height),
    )
}

@Composable
private fun PlaybackGlyph(action: LocalLibraryQuickAction, iconSize: Dp) {
    if (action.loading) {
        CpLoadingIndicator(
            Modifier.size(iconSize),
            color = MaterialTheme.colorScheme.onPrimaryContainer,
        )
    } else {
        Icon(
            action.icon,
            contentDescription = null,
            modifier = Modifier.size(iconSize),
        )
    }
}

/** 独立维护操作使用 48dp 触控区，字号放大后可以换行。 */
@Composable
private fun LocalUtilityAction(
    action: LocalLibraryQuickAction,
    modifier: Modifier = Modifier,
    fillWidth: Boolean = false,
) {
    val contentColor = if (action.enabled) {
        MaterialTheme.colorScheme.onSurfaceVariant
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
    }
    val content: @Composable RowScope.() -> Unit = {
        if (action.loading) {
            CpLoadingIndicator(
                Modifier.size(18.dp),
                color = contentColor,
            )
        } else {
            Icon(
                action.icon,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = contentColor,
            )
        }
        CpText(
            action.label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Medium,
            color = contentColor,
            maxLines = 2,
        )
    }
    val rowModifier = if (fillWidth) {
        Modifier.fillMaxWidth().padding(horizontal = 16.dp)
    } else {
        Modifier.padding(horizontal = 16.dp)
    }
    Surface(
        onClick = action.onClick,
        enabled = action.enabled,
        shape = CircleShape,
        color = cpCardSurface(),
        modifier = modifier.heightIn(min = CpSpacing.touchTarget).cpPressScale(),
    ) {
        Row(
            rowModifier.padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            content = content,
        )
    }
}

/**
 * 窄屏独立本地库专用的图标工具键。
 *
 * 独立本地库页在手机上还要给六个分类标签、搜索框和歌曲列表让位，工具动作再占一整行
 * 就会把首屏挤没。这里收成 48dp 方键，和左侧 split button 同高，四个入口保持单行。
 */
@Composable
private fun LocalCompactUtilityAction(action: LocalLibraryQuickAction) {
    val contentColor = if (action.enabled) {
        MaterialTheme.colorScheme.onSurfaceVariant
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
    }
    Surface(
        onClick = action.onClick,
        enabled = action.enabled,
        shape = CircleShape,
        color = cpCardSurface(),
        modifier = Modifier.size(48.dp).cpPressScale(),
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            if (action.loading) {
                CpLoadingIndicator(Modifier.size(18.dp), color = contentColor)
            } else {
                Icon(
                    action.icon,
                    contentDescription = action.label,
                    modifier = Modifier.size(20.dp),
                    tint = contentColor,
                )
            }
        }
    }
}

@Composable
private fun LibraryFilterMenu(
    state: DownloadsUiState,
    model: DownloadsScreenModel,
    strings: CpStrings,
) {
    var expanded by remember { mutableStateOf(false) }
    var showScanSettings by remember { mutableStateOf(false) }
    val filter = state.libraryFilter
    val badge = filter.activeCount + state.scanSettings.activeRuleCount

    val filterMenuItems = buildList {
        fun addFilterToggle(label: String, checked: Boolean, onToggle: () -> Unit) {
            add(
                CpContextMenuItem(
                    label = label,
                    icon = if (checked) Icons.Filled.CheckBox else Icons.Filled.CheckBoxOutlineBlank,
                    isSelected = checked,
                    dismissOnClick = false,
                    onClick = onToggle,
                ),
            )
        }
        addFilterToggle(strings.downloads.losslessOnly, filter.losslessOnly) {
            model.toggleLibraryFilter { it.copy(losslessOnly = !it.losslessOnly) }
        }
        addFilterToggle(strings.downloads.duplicatesOnly, filter.duplicatesOnly) {
            model.toggleLibraryFilter { it.copy(duplicatesOnly = !it.duplicatesOnly) }
        }
        addFilterToggle(strings.downloads.missingCoverOnly, filter.missingCoverOnly) {
            model.toggleLibraryFilter { it.copy(missingCoverOnly = !it.missingCoverOnly) }
        }
        addFilterToggle(strings.downloads.missingTagsOnly, filter.missingTagsOnly) {
            model.toggleLibraryFilter { it.copy(missingTagsOnly = !it.missingTagsOnly) }
        }
        if (!filter.isDefault) {
            add(CpContextMenuSeparator)
            add(
                CpContextMenuItem(
                    label = strings.downloads.clearFilters,
                    onClick = { model.clearLibraryFilter() },
                ),
            )
        }
        add(CpContextMenuSeparator)
        add(
            CpContextMenuItem(
                label = buildString {
                    append(strings.downloads.scanSettings)
                    if (state.scanSettings.activeRuleCount > 0) {
                        append(" · ")
                        append(strings.downloads.scanRuleCount(state.scanSettings.activeRuleCount))
                    }
                },
                onClick = { showScanSettings = true },
            ),
        )
    }

    CpAnchoredMenu(
        expanded = expanded,
        onDismiss = { expanded = false },
        items = filterMenuItems,
    ) {
        Box {
            IconButton(onClick = { expanded = true }) {
                Icon(Icons.Filled.FilterList, contentDescription = strings.downloads.filterAndScanSettings)
                if (badge > 0) {
                    // 角标画在**右下**而不是右上：右侧紧邻搜索框，右上角那 8dp
                    // 会被输入框的圆角吃掉一半，看起来像落错了位置。
                    Box(
                        Modifier.align(Alignment.BottomEnd)
                            .padding(end = 10.dp, bottom = 10.dp)
                            .size(8.dp).clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary),
                    )
                }
            }
        }
    }

    if (showScanSettings) {
        ScanSettingsDialog(
            current = state.scanSettings,
            strings = strings,
            onDismiss = { showScanSettings = false },
            onConfirm = {
                model.updateScanSettings(it)
                showScanSettings = false
            },
        )
    }
}

@Composable
private fun ScanSettingsDialog(
    current: LocalScanSettings,
    strings: CpStrings,
    onDismiss: () -> Unit,
    onConfirm: (LocalScanSettings) -> Unit,
) {
    var minDuration by remember { mutableStateOf(current.minDurationSeconds.toString()) }
    var filterVideo by remember { mutableStateOf(current.filterVideoFiles) }
    var excludeUnreadable by remember { mutableStateOf(current.excludeUnreadableAudio) }
    var excludeDuplicates by remember { mutableStateOf(current.excludeDuplicates) }
    var excludeText by remember { mutableStateOf(current.excludeFolders.joinToString("\n")) }
    // 输入框是唯一事实来源：预设只是替它填值，所以选中态由当前文本反推
    val presetSeconds = listOf(0, LocalScanSettings.SHORT_AUDIO_SECONDS, 30)

    CpAlertDialog(
        onDismissRequest = onDismiss,
        title = { CpText(strings.downloads.scanSettings) },
        text = {
            // 规则一多（时长 + 预设 + 三个开关 + 排除目录）在窄屏上会顶出对话框，
            // 内容区必须能滚 —— AlertDialog 的 text 槽位本身不滚动。
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                CpText(
                    strings.downloads.scanSettingsNote,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = minDuration,
                    onValueChange = { minDuration = it.filter(Char::isDigit).take(4) },
                    label = { CpText(strings.downloads.minimumDuration) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                // 常用阈值一键选：打字改「0 / 5 / 30」是最常做的一次编辑
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    presetSeconds.forEach { seconds ->
                        CpToggleChip(
                            checked = (minDuration.toIntOrNull() ?: 0) == seconds,
                            onCheckedChange = { minDuration = seconds.toString() },
                            label = if (seconds == 0) {
                                strings.downloads.durationUnlimited
                            } else {
                                strings.downloads.durationSeconds(seconds)
                            },
                            containerColor = cpNestedSurface(),
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = filterVideo, onCheckedChange = { filterVideo = it })
                    Spacer(Modifier.width(4.dp))
                    CpText(strings.downloads.skipVideoFiles)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = excludeUnreadable,
                        onCheckedChange = { excludeUnreadable = it },
                    )
                    Spacer(Modifier.width(4.dp))
                    CpText(
                        strings.downloads.excludeUnreadableAudio,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = excludeDuplicates,
                        onCheckedChange = { excludeDuplicates = it },
                    )
                    Spacer(Modifier.width(4.dp))
                    CpText(
                        strings.downloads.excludeDuplicates,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                OutlinedTextField(
                    value = excludeText,
                    onValueChange = { excludeText = it },
                    label = { CpText(strings.downloads.excludedFolders) },
                    placeholder = { CpText("/storage/emulated/0/Music/Recordings") },
                    minLines = 3,
                    maxLines = 6,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onConfirm(
                        LocalScanSettings(
                            minDurationSeconds = minDuration.toIntOrNull()?.coerceAtLeast(0) ?: 0,
                            filterVideoFiles = filterVideo,
                            excludeFolders = excludeText.split('\n')
                                .map { it.trim() }
                                .filter { it.isNotEmpty() },
                            includeOnlyFolders = current.includeOnlyFolders,
                            excludeUnreadableAudio = excludeUnreadable,
                            excludeDuplicates = excludeDuplicates,
                        ),
                    )
                },
            ) { CpText(strings.downloads.save) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { CpText(strings.common.dismiss) }
        },
    )
}

// ============ 子页 Tab ============

@Composable
internal fun LocalLibrarySubTabs(
    selected: Int,
    songCount: Int,
    albumCount: Int,
    artistCount: Int,
    favoriteCount: Int,
    playlistCount: Int,
    folderCount: Int,
    strings: CpStrings,
    onSelect: (Int) -> Unit,
) {
    val s = strings.downloads
    val items = listOf(
        Triple(s.tabSongs, songCount, Icons.Filled.MusicNote),
        Triple(s.tabAlbums, albumCount, Icons.Filled.Album),
        Triple(s.tabArtists, artistCount, Icons.Filled.Person),
        Triple(s.tabLocalFavorites, favoriteCount, Icons.Filled.Favorite),
        Triple(s.tabLocalPlaylists, playlistCount, Icons.AutoMirrored.Filled.QueueMusic),
        Triple(s.tabFolders, folderCount, Icons.Filled.FolderOpen),
    )
    val list = rememberLazyListState()
    val width = list.layoutInfo.viewportSize.width
    val short = LocalContentLayout.current?.short == true
    LaunchedEffect(selected, width, LocalDensity.current.fontScale) {
        if (selected !in items.indices || width == 0) return@LaunchedEffect
        val view = list.layoutInfo
        val current = view.visibleItemsInfo.firstOrNull { it.index == selected }
        if (current == null || current.offset < view.viewportStartOffset ||
            current.offset + current.size > view.viewportEndOffset
        ) {
            list.scrollToItem(selected)
        }
    }
    LazyRow(
        modifier = Modifier.widthIn(max = CpSpacing.pageMaxWidth).fillMaxWidth(),
        state = list,
        contentPadding = PaddingValues(horizontal = LocalContentLayout.current?.sidePadding ?: CpSpacing.pageHorizontal, vertical = if (short) 2.dp else 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items(items.size) { index ->
            val (label, count, icon) = items[index]
            CpToggleChip(
                checked = selected == index,
                onCheckedChange = { if (it) onSelect(index) },
                label = label,
                icon = icon,
                badge = if (count > 0) "$count" else null,
            )
        }
    }
}
