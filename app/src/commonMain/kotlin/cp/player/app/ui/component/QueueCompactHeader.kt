@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package cp.player.app.ui.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Autorenew
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cp.player.app.i18n.cpStrings
import cp.player.core.playback.RepeatMode

/** 矮窗口下搜索框原位替换标题，操作菜单由独立弹窗承载，列表始终保有触控空间。 */
@Composable
internal fun CompactQueueHeader(
    count: Int,
    searchActive: Boolean,
    onToggleSearch: () -> Unit,
    searchField: @Composable (Modifier) -> Unit,
    onClose: (() -> Unit)?,
    menuOpen: Boolean,
    onMenuOpenChange: (Boolean) -> Unit,
    shuffleEnabled: Boolean,
    repeatMode: RepeatMode,
    onShuffle: (() -> Unit)?,
    onRepeat: (() -> Unit)?,
    onContinueListening: (() -> Unit)?,
    isContinuingListening: Boolean,
    autoContinueEnabled: Boolean,
    onToggleAutoContinue: (() -> Unit)?,
    queueActions: List<CpContextMenuItem>,
) {
    val s = cpStrings()
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (searchActive) {
            searchField(Modifier.weight(1f))
        } else {
            BoxWithConstraints(
                modifier = Modifier.weight(1f).padding(start = 4.dp)
                    .semantics(mergeDescendants = true) { heading() },
            ) {
                val readableWidth = maxWidth / LocalDensity.current.fontScale
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CpText(
                        text = if (readableWidth < 140.dp) s.player.queue else s.player.queueUpNext,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = scheme.onSurface,
                        modifier = Modifier.semantics {
                            if (readableWidth < 140.dp) stateDescription = s.player.queueCount(count)
                        },
                    )
                    if (readableWidth >= 140.dp) {
                        CpText(
                            text = s.player.queueCount(count),
                            style = MaterialTheme.typography.labelMedium,
                            color = scheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        if (count > 0 || searchActive) {
            IconButton(
                onClick = onToggleSearch,
                shapes = IconButtonDefaults.shapes(),
                modifier = Modifier.size(CpSpacing.touchTarget),
            ) {
                Icon(
                    imageVector = if (searchActive) Icons.Rounded.Close else Icons.Rounded.Search,
                    contentDescription = if (searchActive) s.common.close else s.player.searchQueue,
                    tint = scheme.onSurfaceVariant,
                )
            }
        }
        Box {
            FilledTonalIconButton(
                onClick = { onMenuOpenChange(true) },
                shapes = IconButtonDefaults.shapes(),
                modifier = Modifier.size(CpSpacing.touchTarget).testTag("queue-actions"),
            ) {
                Icon(Icons.Rounded.MoreHoriz, contentDescription = s.player.more)
            }
            DropdownMenu(
                expanded = menuOpen,
                onDismissRequest = { onMenuOpenChange(false) },
                modifier = Modifier.widthIn(min = 208.dp, max = 320.dp),
                shape = MaterialTheme.shapes.large,
            ) {
                val modes = buildList {
                    if (onShuffle != null) {
                        add(CpContextMenuItem(s.player.shuffle, Icons.Rounded.Shuffle, onShuffle, isSelected = shuffleEnabled))
                    }
                    if (onRepeat != null) {
                        add(
                            CpContextMenuItem(
                                label = when (repeatMode) {
                                    RepeatMode.OFF -> s.player.repeat
                                    RepeatMode.ALL -> s.player.repeatAll
                                    RepeatMode.ONE -> s.player.repeatOne
                                },
                                icon = if (repeatMode == RepeatMode.ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                                onClick = onRepeat,
                                isSelected = repeatMode != RepeatMode.OFF,
                            ),
                        )
                    }
                    if (onToggleAutoContinue != null) {
                        add(
                            CpContextMenuItem(
                                label = s.ai.queueContinueAutoChip,
                                icon = Icons.Rounded.Autorenew,
                                onClick = onToggleAutoContinue,
                                isSelected = autoContinueEnabled,
                            ),
                        )
                    }
                    if (onContinueListening != null) {
                        add(
                            CpContextMenuItem(
                                label = if (isContinuingListening) s.ai.queueContinueLoading else s.ai.queueContinueAction,
                                icon = Icons.Rounded.AutoAwesome,
                                onClick = onContinueListening,
                                enabled = !isContinuingListening,
                            ),
                        )
                    }
                }
                (modes + queueActions).forEachIndexed { index, action ->
                    if (modes.isNotEmpty() && index == modes.size) HorizontalDivider()
                    val color = when {
                        !action.enabled -> scheme.onSurface.copy(alpha = 0.38f)
                        action.danger -> scheme.error
                        action.isSelected -> scheme.primary
                        else -> scheme.onSurface
                    }
                    DropdownMenuItem(
                        text = { CpText(action.label, color = color, maxLines = Int.MAX_VALUE) },
                        leadingIcon = {
                            Icon(requireNotNull(action.icon), contentDescription = null, tint = color)
                        },
                        trailingIcon = if (action.isSelected) {
                            { Icon(Icons.Rounded.Check, contentDescription = null, tint = color) }
                        } else {
                            null
                        },
                        enabled = action.enabled,
                        onClick = {
                            onMenuOpenChange(false)
                            action.onClick()
                        },
                        modifier = Modifier.heightIn(min = CpSpacing.touchTarget),
                    )
                }
            }
        }
        if (onClose != null && !searchActive) {
            IconButton(
                onClick = onClose,
                shapes = IconButtonDefaults.shapes(),
                modifier = Modifier.size(CpSpacing.touchTarget),
            ) {
                Icon(Icons.Rounded.Close, contentDescription = s.common.close, tint = scheme.onSurfaceVariant)
            }
        }
    }
}
