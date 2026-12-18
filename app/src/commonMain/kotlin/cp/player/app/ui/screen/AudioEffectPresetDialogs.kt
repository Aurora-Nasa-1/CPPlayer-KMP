package cp.player.app.ui.screen

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import cp.player.app.i18n.CpStrings
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.LegacyModalBottomSheet
import cp.player.app.ui.component.cpSwitchThumbContent
import cp.player.core.playback.AudioEffectPreset
import cp.player.core.playback.AudioEffectSettings
import cp.player.core.playback.EqBand
import cp.player.core.playback.EqualizerConfig
import cp.player.core.playback.UserEqualizerPreset
import kotlin.math.abs

// ===== 预设选择模型与管理弹层 =====

internal sealed interface PresetSelection {
    data class Builtin(val preset: AudioEffectPreset) : PresetSelection
    data class Custom(val preset: UserEqualizerPreset) : PresetSelection
    data object CustomUnnamed : PresetSelection
}

internal sealed interface PresetDialogState {
    val initialName: String

    data class SaveNew(override val initialName: String) : PresetDialogState
    data class Rename(val originalName: String, override val initialName: String) : PresetDialogState
}

internal fun matchingPreset(
    bands: List<EqBand>,
    customPresets: List<UserEqualizerPreset>,
): PresetSelection {
    customPresets.firstOrNull { bandsMatch(it.bands, bands) }?.let { return PresetSelection.Custom(it) }
    AudioEffectPreset.entries.filter { it.isPreset }.firstOrNull { preset ->
        bandsMatch(preset.bands, bands)
    }?.let { return PresetSelection.Builtin(it) }
    return PresetSelection.CustomUnnamed
}

internal fun bandsMatchAnyPreset(
    bands: List<EqBand>,
    customPresets: List<UserEqualizerPreset>,
): Boolean = matchingPreset(bands, customPresets) !is PresetSelection.CustomUnnamed

internal fun bandsMatch(expected: List<EqBand>, actual: List<EqBand>): Boolean =
    expected.size == actual.size && expected.zip(actual).all { (exp, act) ->
        abs(exp.gainDb - act.gainDb) < GAIN_EPSILON &&
            abs(exp.frequencyHz - act.frequencyHz) < FREQ_EPSILON_HZ &&
            exp.type == act.type &&
            qValuesMatch(exp.q, act.q)
    }

private fun qValuesMatch(expected: Float?, actual: Float?): Boolean = when {
    expected == null && actual == null -> true
    expected != null && actual != null -> abs(expected - actual) < 0.01f
    else -> false
}

internal fun presetDialogInitialName(
    customPresets: List<UserEqualizerPreset>,
    editingPresetName: String?,
): String {
    val base = editingPresetName ?: "My preset"
    if (customPresets.none { it.name.equals(base, ignoreCase = true) }) return base
    var suffix = 2
    while (customPresets.any { it.name.equals("$base $suffix", ignoreCase = true) }) suffix++
    return "$base $suffix"
}

internal fun presetNameValidationError(
    s: CpStrings,
    name: String,
    customPresets: List<UserEqualizerPreset>,
    excludeName: String? = null,
): String? {
    val trimmed = name.trim()
    if (trimmed.isEmpty()) return s.audioEffect.presetNameEmptyError
    if (!AudioEffectSettings.isValidPresetName(trimmed)) return s.audioEffect.presetNameInvalidError
    val duplicated = customPresets.any { preset ->
        preset.name.equals(trimmed, ignoreCase = true) && preset.name != excludeName
    }
    return if (duplicated) s.audioEffect.presetNameDuplicateError else null
}

internal fun presetLabel(
    s: CpStrings,
    selection: PresetSelection,
    editingPresetName: String?,
): String = when (selection) {
    is PresetSelection.Builtin -> builtinPresetName(s, selection.preset)
    is PresetSelection.Custom -> selection.preset.name
    PresetSelection.CustomUnnamed -> editingPresetName ?: s.audioEffect.presetCustom
}

private fun builtinPresetName(s: CpStrings, preset: AudioEffectPreset): String = when (preset) {
    AudioEffectPreset.FLAT -> s.audioEffect.presetFlat
    AudioEffectPreset.POP -> s.audioEffect.presetPop
    AudioEffectPreset.ROCK -> s.audioEffect.presetRock
    AudioEffectPreset.VOCAL -> s.audioEffect.presetVocal
    AudioEffectPreset.BASS_BOOST -> s.audioEffect.presetBassBoost
    AudioEffectPreset.TREBLE_BOOST -> s.audioEffect.presetTrebleBoost
    AudioEffectPreset.HIP_HOP -> s.audioEffect.presetHipHop
    AudioEffectPreset.JAZZ -> s.audioEffect.presetJazz
    AudioEffectPreset.CLASSICAL -> s.audioEffect.presetClassical
    AudioEffectPreset.ELECTRONIC -> s.audioEffect.presetElectronic
    AudioEffectPreset.DANCE -> s.audioEffect.presetDance
    AudioEffectPreset.ACOUSTIC -> s.audioEffect.presetAcoustic
    AudioEffectPreset.CUSTOM -> s.audioEffect.presetCustom
}

// ===== 页签与页眉 =====

@Composable
internal fun EqualizerPresetTabsRow(
    s: CpStrings,
    currentPreset: PresetSelection,
    editingPresetName: String?,
    customPresets: List<UserEqualizerPreset>,
    pinnedPresets: List<String>,
    onSelectBuiltin: (AudioEffectPreset) -> Unit,
    onSelectCustom: (UserEqualizerPreset) -> Unit,
    onOpenManage: () -> Unit,
    onSelectCustomTab: () -> Unit = {},
) {
    val accessible = accessiblePresets(pinnedPresets, customPresets)
    val selectedCustomName = (currentPreset as? PresetSelection.Custom)?.preset?.name ?: editingPresetName
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 4.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        accessible.forEach { item ->
            when (item) {
                is PresetSelection.Builtin -> {
                    val selected = currentPreset == item
                    PresetTabPill(
                        label = builtinPresetName(s, item.preset),
                        selected = selected,
                        showStar = false,
                        onClick = { onSelectBuiltin(item.preset) },
                    )
                }
                is PresetSelection.Custom -> {
                    val selected = selectedCustomName == item.preset.name
                    PresetTabPill(
                        label = item.preset.name,
                        selected = selected,
                        showStar = true,
                        onClick = { onSelectCustom(item.preset) },
                    )
                }
                PresetSelection.CustomUnnamed -> Unit
            }
        }
        val customSelected = currentPreset is PresetSelection.CustomUnnamed
        PresetTabPill(
            label = s.audioEffect.presetCustom,
            selected = customSelected,
            showStar = true,
            onClick = onSelectCustomTab,
        )
        IconButton(onClick = onOpenManage, modifier = Modifier.size(44.dp)) {
            Icon(
                imageVector = Icons.Filled.Edit,
                contentDescription = s.audioEffect.managePresetsAction,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
internal fun PresetTabPill(
    label: String,
    selected: Boolean,
    showStar: Boolean,
    onClick: () -> Unit,
) {
    val bg by animateFloatAsState(
        targetValue = if (selected) 1f else 0f,
        label = "presetTabSelected",
    )
    val baseBg = MaterialTheme.colorScheme.surfaceContainerLowest
    val selectedBg = MaterialTheme.colorScheme.primary
    val mixedBg = lerpColor(baseBg, selectedBg, bg)
    val fg = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(mixedBg)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CpText(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = fg,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
        )
        if (showStar) {
            Spacer(Modifier.width(4.dp))
            Icon(
                imageVector = Icons.Filled.Star,
                contentDescription = null,
                tint = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(11.dp),
            )
        }
    }
}

private fun lerpColor(start: Color, end: Color, fraction: Float): Color {
    val f = fraction.coerceIn(0f, 1f)
    return Color(
        red = start.red + (end.red - start.red) * f,
        green = start.green + (end.green - start.green) * f,
        blue = start.blue + (end.blue - start.blue) * f,
        alpha = start.alpha + (end.alpha - start.alpha) * f,
    )
}

@Composable
internal fun EqualizerHeader(
    s: CpStrings,
    label: String,
    isCustomOrEditing: Boolean,
    hasCustomPresets: Boolean,
    enabled: Boolean,
    editingPresetName: String?,
    onOpenSaved: () -> Unit,
    onSave: () -> Unit,
    onUpdate: () -> Unit,
    onSaveAs: () -> Unit,
    onEnable: () -> Unit,
    bandCount: Int = EqualizerConfig.EQ_BAND_COUNT,
    isModifiedFromFlat: Boolean = false,
    onToggleEnabled: ((Boolean) -> Unit)? = null,
    onResetFlat: (() -> Unit)? = null,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.secondaryContainer)
                    .clickable(enabled = hasCustomPresets) { onOpenSaved() }
                    .padding(horizontal = 14.dp, vertical = 8.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CpText(
                        text = label,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                    if (hasCustomPresets) {
                        Spacer(Modifier.width(4.dp))
                        Icon(
                            imageVector = Icons.Filled.ExpandMore,
                            contentDescription = s.audioEffect.savedPresetsTitle,
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                }
            }
            CpText(
                text = if (enabled) {
                    "$bandCount"
                } else {
                    s.audioEffect.equalizerStatusOff(label)
                },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                modifier = Modifier.weight(1f),
            )
            if (isModifiedFromFlat && onResetFlat != null) {
                IconButton(
                    onClick = onResetFlat,
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.RestartAlt,
                        contentDescription = s.audioEffect.resetFlat,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            if (onToggleEnabled != null) {
                Switch(
                    checked = enabled,
                    onCheckedChange = onToggleEnabled,
                    thumbContent = cpSwitchThumbContent(enabled),
                )
            }
        }

        if (!enabled && onToggleEnabled == null) {
            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                TextButton(onClick = onEnable) {
                    CpText(s.audioEffect.enableEqualizerAction)
                }
            }
        } else if (enabled && (isCustomOrEditing || isModifiedFromFlat)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (editingPresetName != null) {
                    PresetActionPill(
                        text = s.audioEffect.updatePresetAction,
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        onClick = onUpdate,
                    )
                    PresetActionPill(
                        text = s.audioEffect.savePresetAsNewAction,
                        containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                        onClick = onSaveAs,
                    )
                } else {
                    PresetActionPill(
                        text = s.audioEffect.savePresetAction,
                        containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                        onClick = onSave,
                    )
                }
            }
        }
    }
}

@Composable
private fun PresetActionPill(
    text: String,
    containerColor: Color,
    contentColor: Color,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(containerColor)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        CpText(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            color = contentColor,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

// ===== 预设管理弹层 =====

@Composable
internal fun SavedPresetsSheet(
    s: CpStrings,
    presets: List<UserEqualizerPreset>,
    pinnedPresets: List<String>,
    onDismiss: () -> Unit,
    onSelect: (UserEqualizerPreset) -> Unit,
    onTogglePin: (UserEqualizerPreset) -> Unit,
    onRename: (UserEqualizerPreset) -> Unit,
    onDelete: (UserEqualizerPreset) -> Unit,
) {
    var pendingDelete by remember { mutableStateOf<UserEqualizerPreset?>(null) }
    LegacyModalBottomSheet(onDismissRequest = onDismiss, skipPartiallyExpanded = true) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CpText(
                text = s.audioEffect.savedPresetsTitle,
                style = MaterialTheme.typography.titleLarge,
            )
            CpText(
                text = s.audioEffect.selectSavedPresetHint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (presets.isEmpty()) {
                CpText(
                    text = s.audioEffect.savedPresetsEmpty,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 16.dp),
                )
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(360.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    presets.forEach { preset ->
                        val pinned = pinnedPresets.contains(preset.name)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(MaterialTheme.shapes.large)
                                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                                .clickable { onSelect(preset) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primaryContainer),
                                contentAlignment = Alignment.Center,
                            ) {
                                CpText(
                                    text = preset.name.trim().take(1).uppercase(),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                            }
                            CpText(
                                text = preset.name,
                                style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                            )
                            IconButton(
                                onClick = { onTogglePin(preset) },
                                modifier = Modifier.size(40.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Star,
                                    contentDescription = if (pinned) {
                                        s.audioEffect.unpinPresetAction
                                    } else {
                                        s.audioEffect.pinPresetAction
                                    },
                                    tint = if (pinned) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                                    },
                                )
                            }
                            IconButton(onClick = { onRename(preset) }, modifier = Modifier.size(40.dp)) {
                                Icon(
                                    imageVector = Icons.Filled.Edit,
                                    contentDescription = s.audioEffect.renamePresetAction,
                                )
                            }
                            IconButton(
                                onClick = { pendingDelete = preset },
                                modifier = Modifier.size(40.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Delete,
                                    contentDescription = s.audioEffect.deletePresetAction,
                                    tint = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    pendingDelete?.let { preset ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { CpText(s.audioEffect.deletePresetAction) },
            text = { CpText(s.audioEffect.deletePresetConfirmMessage) },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingDelete = null
                        onDelete(preset)
                    },
                ) {
                    CpText(
                        text = s.audioEffect.deletePresetAction,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) {
                    CpText(s.common.dismiss)
                }
            },
        )
    }
}

@Composable
internal fun ManagePresetsDialog(
    s: CpStrings,
    customPresets: List<UserEqualizerPreset>,
    pinnedPresets: List<String>,
    onDismiss: () -> Unit,
    onSavePinned: (List<String>) -> Unit,
    onReset: () -> Unit,
) {
    var draftPinned by remember(pinnedPresets, customPresets) {
        mutableStateOf(accessibleDraftOrder(pinnedPresets, customPresets))
    }
    var draftPinnedVisible by remember(pinnedPresets, customPresets) {
        mutableStateOf(pinnedPresets.toSet())
    }
    var showResetConfirm by remember { mutableStateOf(false) }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .widthIn(max = 520.dp)
                .clip(MaterialTheme.shapes.extraLarge)
                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CpText(
                    text = s.audioEffect.editPresetsTitle,
                    style = MaterialTheme.typography.titleLarge,
                )
                TextButton(onClick = { showResetConfirm = true }) {
                    CpText(s.audioEffect.resetPresetsAction)
                }
            }
            CpText(
                text = s.audioEffect.reorderPresetsHint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(380.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                draftPinned.forEachIndexed { index, item ->
                    val label = when (item) {
                        is PresetSelection.Builtin -> builtinPresetName(s, item.preset)
                        is PresetSelection.Custom -> item.preset.name
                        PresetSelection.CustomUnnamed -> s.audioEffect.presetCustom
                    }
                    val id = selectionId(item)
                    val visible = draftPinnedVisible.contains(id)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(MaterialTheme.shapes.large)
                            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        IconButton(
                            onClick = {
                                if (index > 0) {
                                    draftPinned = draftPinned.swap(index, index - 1)
                                }
                            },
                            enabled = index > 0,
                            modifier = Modifier.size(38.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.KeyboardArrowUp,
                                contentDescription = s.audioEffect.movePresetUpAction,
                            )
                        }
                        IconButton(
                            onClick = {
                                if (index < draftPinned.lastIndex) {
                                    draftPinned = draftPinned.swap(index, index + 1)
                                }
                            },
                            enabled = index < draftPinned.lastIndex,
                            modifier = Modifier.size(38.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.KeyboardArrowDown,
                                contentDescription = s.audioEffect.movePresetDownAction,
                            )
                        }
                        CpText(
                            text = label,
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                        )
                        IconButton(
                            onClick = {
                                draftPinnedVisible = if (visible) {
                                    draftPinnedVisible - id
                                } else {
                                    draftPinnedVisible + id
                                }
                            },
                            modifier = Modifier.size(40.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Star,
                                contentDescription = if (visible) {
                                    s.audioEffect.hidePresetAction
                                } else {
                                    s.audioEffect.showPresetAction
                                },
                                tint = if (visible) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                                },
                            )
                        }
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(onClick = onDismiss) { CpText(s.common.dismiss) }
                Spacer(Modifier.width(8.dp))
                TextButton(
                    onClick = {
                        val nextPinned = draftPinned
                            .filter { draftPinnedVisible.contains(selectionId(it)) }
                            .map { selectionId(it) }
                        onSavePinned(nextPinned)
                    },
                ) {
                    CpText(s.audioEffect.doneAction)
                }
            }
        }
    }

    if (showResetConfirm) {
        AlertDialog(
            onDismissRequest = { showResetConfirm = false },
            title = { CpText(s.audioEffect.resetPresetsAction) },
            text = { CpText(s.audioEffect.resetPresetsMessage) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showResetConfirm = false
                        onReset()
                        val resetOrder = accessibleDraftOrder(
                            AudioEffectSettings.defaultPinnedPresets(),
                            customPresets,
                        )
                        draftPinned = resetOrder
                        draftPinnedVisible = resetOrder.map { selectionId(it) }.toSet()
                    },
                ) {
                    CpText(s.common.confirm)
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetConfirm = false }) {
                    CpText(s.common.dismiss)
                }
            },
        )
    }
}

private fun List<PresetSelection>.swap(first: Int, second: Int): List<PresetSelection> {
    val next = toMutableList()
    val tmp = next[first]
    next[first] = next[second]
    next[second] = tmp
    return next
}

@Composable
internal fun PresetNameDialog(
    s: CpStrings,
    state: PresetDialogState,
    customPresets: List<UserEqualizerPreset>,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var text by remember(state) { mutableStateOf(state.initialName) }
    val excludeName = (state as? PresetDialogState.Rename)?.originalName
    val error = presetNameValidationError(s, text, customPresets, excludeName)
    val title = when (state) {
        is PresetDialogState.SaveNew -> s.audioEffect.savePresetTitle
        is PresetDialogState.Rename -> s.audioEffect.renamePresetTitle
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { CpText(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { CpText(s.audioEffect.presetNameLabel) },
                    singleLine = true,
                    isError = error != null && text.isNotEmpty(),
                )
                if (error != null && text.isNotEmpty()) {
                    CpText(
                        text = error,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { if (error == null) onConfirm(text.trim()) },
                enabled = error == null,
            ) {
                CpText(s.common.save)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { CpText(s.common.dismiss) }
        },
    )
}

internal fun accessiblePresets(
    pinnedIds: List<String>,
    customPresets: List<UserEqualizerPreset>,
): List<PresetSelection> {
    val customByName = customPresets.associateBy { it.name }
    val builtinsById = AudioEffectPreset.entries.filter { it.isPreset }.associateBy { it.id }
    val seen = mutableSetOf<String>()
    val result = mutableListOf<PresetSelection>()
    pinnedIds.forEach { id ->
        if (!seen.add(id)) return@forEach
        customByName[id]?.let { result += PresetSelection.Custom(it) }
            ?: builtinsById[id]?.let { result += PresetSelection.Builtin(it) }
    }
    return result
}

internal fun accessibleDraftOrder(
    pinnedIds: List<String>,
    customPresets: List<UserEqualizerPreset>,
): List<PresetSelection> {
    val ordered = accessiblePresets(pinnedIds, customPresets).toMutableList()
    val knownIds = ordered.map { selectionId(it) }.toSet()
    AudioEffectPreset.entries.filter { it.isPreset }.forEach { preset ->
        if (preset.id !in knownIds) ordered += PresetSelection.Builtin(preset)
    }
    customPresets.forEach { preset ->
        if (preset.name !in knownIds) ordered += PresetSelection.Custom(preset)
    }
    return ordered
}

internal fun selectionId(selection: PresetSelection): String = when (selection) {
    is PresetSelection.Builtin -> selection.preset.id
    is PresetSelection.Custom -> selection.preset.name
    PresetSelection.CustomUnnamed -> AudioEffectPreset.CUSTOM.id
}
