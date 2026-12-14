package cp.player.app.ui.screen

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.ShowChart
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.ViewQuilt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import cp.player.app.AppModel
import cp.player.app.i18n.CpStrings
import cp.player.app.i18n.cpStrings
import cp.player.app.platform.isAndroidPlatform
import cp.player.app.presentation.navigation.AppRoute
import cp.player.app.ui.component.CpRouteScaffold
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.LegacyModalBottomSheet
import cp.player.app.ui.component.RoundedStarShape
import cp.player.app.ui.component.SettingsClickItem
import cp.player.app.ui.component.SettingsNote
import cp.player.app.ui.component.SettingsNoteEmphasis
import cp.player.app.ui.component.SettingsPage
import cp.player.app.ui.component.SettingsSwitchItem
import cp.player.app.ui.component.TopBarAction
import cp.player.app.ui.component.WavyArcSlider
import cp.player.app.ui.feedback.CpHaptic
import cp.player.app.ui.feedback.LocalCpHaptics
import cp.player.app.ui.navigation.LocalAppNavigator
import cp.player.app.ui.navigation.RoutePage
import cp.player.core.playback.AudioEffectConfig
import cp.player.core.playback.AudioEffectPreset
import cp.player.core.playback.AudioEffectSettings
import cp.player.core.playback.EqualizerConfig
import cp.player.core.playback.EqualizerViewMode
import cp.player.core.playback.EqualizerWidthMode
import cp.player.core.playback.AutoEqParser
import cp.player.core.playback.EqBand
import cp.player.core.playback.EqFilterType
import cp.player.core.playback.FlickPeqMapper
import cp.player.core.playback.LevelingConfig
import cp.player.core.playback.MixerConfig
import cp.player.core.playback.UserEqualizerPreset
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 音效设置页（参数均衡器 / 混音 / 响度均衡）。
 *
 * 界面结构参考 PixelPlayerOSS 的均衡器页并按本仓数据契约重写：预设栏在上、
 * 大圆角主卡承载三视图、下方是效果弧卡行。参考工程是 GPL-3.0，本页只借交互与
 * 布局，代码原创，不复制其源码与文案。
 */
class AudioEffectSettingsScreen : RoutePage {

    @Composable
    override fun Content() {
        val navigator = LocalAppNavigator.current
        val s = cpStrings()
        val capabilities = remember { AppModel.audioEffectCapabilities() }
        val supported = capabilities.supportsAny

        val persisted by AppModel.audioEffectFlow.collectAsState()
        val customPresets by AppModel.customPresetsFlow.collectAsState()
        val pinnedPresets by AppModel.pinnedPresetsFlow.collectAsState()
        val viewMode by AppModel.equalizerViewModeFlow.collectAsState()
        val widthMode by AppModel.equalizerWidthModeFlow.collectAsState()

        var draft by remember { mutableStateOf(persisted) }
        var isDraggingSpatial by remember { mutableStateOf(false) }
        var spatialSwitchOn by remember {
            mutableStateOf(persisted.mixer.virtualizerStrength > 0.01f)
        }
        var lastNonZeroVirtualizer by remember {
            mutableStateOf(
                persisted.mixer.virtualizerStrength.takeIf { it > 0.01f }
                    ?: (MixerConfig.VIRTUALIZER_MAX * 0.5f),
            )
        }
        var editingPresetName by remember { mutableStateOf<String?>(null) }
        var showSavedPresetsSheet by remember { mutableStateOf(false) }
        var showManageSheet by remember { mutableStateOf(false) }
        var saveDialogState by remember { mutableStateOf<PresetDialogState?>(null) }

        // 外部状态变更（例如冷启动同步、其他入口修改）同步回页面草稿，同时不打断正在拖拽的弧滑杆。
        LaunchedEffect(persisted) {
            draft = persisted
            if (!isDraggingSpatial) {
                spatialSwitchOn = persisted.mixer.virtualizerStrength > 0.01f
            }
            if (persisted.mixer.virtualizerStrength > 0.01f) {
                lastNonZeroVirtualizer = persisted.mixer.virtualizerStrength
            }
        }

        fun commit(next: AudioEffectConfig) {
            val normalized = next.copy(enabled = next.anyFeatureEnabled)
            draft = normalized
            AppModel.setAudioEffect(normalized)
        }

        fun persistBandChange(bandIndex: Int, gainDb: Float) {
            val current = draft.equalizer
            val target = current.bands.getOrNull(bandIndex) ?: EqBand(gainDb = gainDb)
            val updated = current.bands.replaceAt(bandIndex, target.copy(gainDb = gainDb))
            draft = draft.copy(equalizer = current.copy(bands = updated))
            if (!bandsMatchAnyPreset(updated, customPresets)) {
                editingPresetName = editingPresetName?.takeIf { name ->
                    customPresets.any { it.name == name }
                }
            }
        }

        fun loadBands(bands: List<EqBand>, name: String?, autoEnable: Boolean = false) {
            editingPresetName = name
            val current = draft.equalizer
            val nextEnabled = if (autoEnable) true else current.enabled
            commit(draft.copy(equalizer = current.copy(enabled = nextEnabled, bands = bands)))
        }

        fun persistCustomPresets(presets: List<UserEqualizerPreset>, pinned: List<String>) {
            AppModel.setCustomPresets(presets)
            AppModel.setPinnedPresets(pinned)
        }

        fun upsertCustomPreset(name: String, bands: List<EqBand>) {
            val trimmed = name.trim()
            val nextCustom = customPresets.filterNot { it.name == trimmed } +
                UserEqualizerPreset(trimmed, bands)
            val nextPinned = if (pinnedPresets.contains(trimmed)) {
                pinnedPresets
            } else {
                pinnedPresets + trimmed
            }
            persistCustomPresets(nextCustom, nextPinned)
            editingPresetName = trimmed
        }

        fun deleteCustomPreset(name: String) {
            val nextCustom = customPresets.filterNot { it.name == name }
            val nextPinned = pinnedPresets.filterNot { it == name }
            persistCustomPresets(nextCustom, nextPinned)
            if (editingPresetName == name) {
                editingPresetName = null
                loadBands(AudioEffectPreset.FLAT.bands, null)
            }
        }

        fun renameCustomPreset(oldName: String, newName: String) {
            val trimmed = newName.trim()
            val nextCustom = customPresets.map { preset ->
                if (preset.name == oldName) preset.copy(name = trimmed) else preset
            }
            val nextPinned = pinnedPresets.map { id -> if (id == oldName) trimmed else id }
            persistCustomPresets(nextCustom, nextPinned)
            if (editingPresetName == oldName) editingPresetName = trimmed
        }

        val topBarActions = if (capabilities.supportsEqualizer) {
            listOf(
                TopBarAction(
                    icon = {
                        Icon(
                            imageVector = when (viewMode) {
                                EqualizerViewMode.SLIDERS -> Icons.Filled.GraphicEq
                                EqualizerViewMode.GRAPH -> Icons.Filled.ShowChart
                                EqualizerViewMode.HYBRID -> Icons.Filled.ViewQuilt
                            },
                            contentDescription = s.audioEffect.cycleViewModeAction,
                            modifier = Modifier.size(20.dp),
                        )
                    },
                    onClick = { AppModel.setEqualizerViewMode(viewMode.next()) },
                ),
                TopBarAction(
                    icon = {
                        Icon(
                            imageVector = Icons.Filled.PowerSettingsNew,
                            contentDescription = if (draft.equalizer.enabled) {
                                s.audioEffect.disableEqualizerAction
                            } else {
                                s.audioEffect.enableEqualizerAction
                            },
                            modifier = Modifier.size(20.dp),
                        )
                    },
                    onClick = {
                        val eq = draft.equalizer
                        commit(draft.copy(equalizer = eq.copy(enabled = !eq.enabled)))
                    },
                    selectedContainerColor = MaterialTheme.colorScheme.tertiary,
                    selectedContentColor = MaterialTheme.colorScheme.onTertiary,
                ),
            )
        } else {
            emptyList()
        }

        val eq = draft.equalizer
        val currentPreset = matchingPreset(eq.bands, customPresets)
        val currentPresetLabel = presetLabel(s, currentPreset, editingPresetName)

        val body: @Composable (Modifier) -> Unit = { pageModifier ->
            SettingsPage(pageModifier) {
                if (!supported) {
                    SettingsNote(
                        s.audioEffect.unsupportedNote,
                        emphasis = SettingsNoteEmphasis.ERROR,
                    )
                    if (!isAndroidPlatform()) {
                        SettingsNote(s.audioEffect.kernelNotReadyNote)
                        SettingsClickItem(
                            title = s.audioEffect.kernelNotReadyTitle,
                            subtitle = s.audioEffect.entrySubtitle,
                            index = 0,
                            total = 1,
                            onClick = { navigator.push(AppRoute.AudioEngineSettings) },
                            trailingContent = {
                                CpText(
                                    text = s.audioEffect.viewStatus,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            },
                        )
                    }
                }

                if (capabilities.supportsEqualizer) {
                    EqualizerPresetTabsRow(
                        s = s,
                        currentPreset = currentPreset,
                        editingPresetName = editingPresetName,
                        customPresets = customPresets,
                        pinnedPresets = pinnedPresets,
                        onSelectBuiltin = { preset ->
                            loadBands(
                                bands = preset.bands,
                                name = null,
                                autoEnable = !eq.enabled && preset != AudioEffectPreset.FLAT,
                            )
                        },
                        onSelectCustom = { preset ->
                            loadBands(bands = preset.bands, name = preset.name, autoEnable = !eq.enabled)
                        },
                        onSelectCustomTab = {
                            if (customPresets.isNotEmpty()) {
                                showSavedPresetsSheet = true
                            }
                        },
                        onOpenManage = { showManageSheet = true },
                    )

                    val isModifiedFromFlat = !bandsMatch(EqualizerConfig.DEFAULT_BANDS, eq.bands)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(MaterialTheme.shapes.extraLarge)
                            .background(MaterialTheme.colorScheme.surfaceContainerLow)
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        EqualizerHeader(
                            s = s,
                            label = currentPresetLabel,
                            isCustomOrEditing = currentPreset is PresetSelection.Custom ||
                                editingPresetName != null,
                            hasCustomPresets = customPresets.isNotEmpty(),
                            enabled = eq.enabled,
                            editingPresetName = editingPresetName,
                            onOpenSaved = { showSavedPresetsSheet = true },
                            onSave = {
                                saveDialogState = PresetDialogState.SaveNew(
                                    initialName = presetDialogInitialName(
                                        customPresets = customPresets,
                                        editingPresetName = editingPresetName,
                                    ),
                                )
                            },
                            onUpdate = {
                                editingPresetName?.let { name ->
                                    upsertCustomPreset(name, eq.bands)
                                }
                            },
                            onSaveAs = {
                                saveDialogState = PresetDialogState.SaveNew(
                                    initialName = presetDialogInitialName(
                                        customPresets = customPresets,
                                        editingPresetName = editingPresetName,
                                    ),
                                )
                            },
                            onEnable = {
                                commit(draft.copy(equalizer = eq.copy(enabled = true)))
                            },
                            bandCount = eq.bands.size,
                            isModifiedFromFlat = isModifiedFromFlat,
                            onToggleEnabled = { on ->
                                commit(draft.copy(equalizer = draft.equalizer.copy(enabled = on)))
                            },
                            onResetFlat = {
                                loadBands(AudioEffectPreset.FLAT.bands, null)
                            },
                        )

                        EqualizerViewBody(
                            bands = eq.bands,
                            enabled = eq.enabled,
                            viewMode = viewMode,
                            s = s,
                            onBandGainChange = { bandIndex, gainDb ->
                                persistBandChange(bandIndex, gainDb)
                            },
                            onBandGainChangeFinished = { commit(draft) },
                        )

                        PeqTuningSection(
                            s = s,
                            bands = eq.bands,
                            viewMode = viewMode,
                            widthMode = widthMode,
                            eqEnabled = eq.enabled,
                            engineSupportsFilterTypes = capabilities.supportsFilterTypes,
                            preampSupported = capabilities.supportsPreamp,
                            onWidthModeChange = { AppModel.setEqualizerWidthMode(it) },
                            onApplyPreamp = { db ->
                                commit(draft.copy(preampDb = db))
                            },
                            onDraftBands = { newBands ->
                                draft = draft.copy(
                                    equalizer = draft.equalizer.copy(bands = newBands),
                                )
                            },
                            onCommit = { commit(draft) },
                            onCommitBands = { newBands ->
                                commit(draft.copy(equalizer = draft.equalizer.copy(bands = newBands)))
                            },
                        )
                    }
                }

                if (capabilities.supportsPreamp) {
                    PreampGainCard(
                        s = s,
                        preampDb = draft.preampDb,
                        onValueChange = { db ->
                            draft = draft.copy(preampDb = quantizePreampDb(db))
                        },
                        onValueChangeFinished = { commit(draft) },
                        onReset = { commit(draft.copy(preampDb = 0f)) },
                    )
                }

                if (capabilities.supportsBalance || capabilities.supportsVirtualizer || capabilities.supportsLeveling) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        // 空间感与响度均衡放在同一行，等宽等高对齐。
                        if (capabilities.supportsVirtualizer || capabilities.supportsLeveling) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(IntrinsicSize.Max),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                if (capabilities.supportsVirtualizer) {
                                    val mixer = draft.mixer
                                    EffectArcCard(
                                        title = s.audioEffect.spatialEnabled,
                                        subtitle = s.audioEffect.spatialEnabledNote,
                                        value = mixer.virtualizerStrength,
                                        valueRange = MixerConfig.VIRTUALIZER_MIN..MixerConfig.VIRTUALIZER_MAX,
                                        enabled = spatialSwitchOn,
                                        onEnabledChange = { on ->
                                            isDraggingSpatial = false
                                            spatialSwitchOn = on
                                            val current = draft.mixer
                                            if (on) {
                                                val restored = current.virtualizerStrength.takeIf { it > 0.01f }
                                                    ?: lastNonZeroVirtualizer
                                                commit(
                                                    draft.copy(
                                                        mixer = current.copy(virtualizerStrength = restored),
                                                    ),
                                                )
                                            } else {
                                                if (current.virtualizerStrength > 0.01f) {
                                                    lastNonZeroVirtualizer = current.virtualizerStrength
                                                }
                                                commit(
                                                    draft.copy(
                                                        mixer = current.copy(
                                                            virtualizerStrength = MixerConfig.VIRTUALIZER_MIN,
                                                        ),
                                                    ),
                                                )
                                            }
                                        },
                                        onValueChange = { strength ->
                                            isDraggingSpatial = true
                                            if (strength > 0.01f) {
                                                lastNonZeroVirtualizer = strength
                                            }
                                            draft = draft.copy(
                                                mixer = draft.mixer.copy(virtualizerStrength = strength),
                                            )
                                        },
                                        onValueChangeFinished = {
                                            isDraggingSpatial = false
                                            val finalStrength = draft.mixer.virtualizerStrength
                                            val snapped = if (finalStrength < 0.01f) {
                                                spatialSwitchOn = false
                                                MixerConfig.VIRTUALIZER_MIN
                                            } else {
                                                lastNonZeroVirtualizer = finalStrength
                                                finalStrength
                                            }
                                            commit(
                                                draft.copy(
                                                    mixer = draft.mixer.copy(virtualizerStrength = snapped),
                                                ),
                                            )
                                        },
                                        valueLabel = s.audioEffect.percentLabel(
                                            (mixer.virtualizerStrength * 100f).roundToInt(),
                                        ),
                                        modifier = Modifier.weight(1f).fillMaxHeight(),
                                    )
                                }

                                if (capabilities.supportsLeveling) {
                                    val leveling = draft.leveling
                                    EffectArcCard(
                                        title = s.audioEffect.levelingEnabled,
                                        subtitle = s.audioEffect.levelingTargetNote,
                                        value = leveling.targetLevelDb,
                                        valueRange = LevelingConfig.TARGET_LEVEL_MIN_DB..LevelingConfig.TARGET_LEVEL_MAX_DB,
                                        enabled = leveling.enabled,
                                        onEnabledChange = { on ->
                                            commit(
                                                draft.copy(
                                                    leveling = draft.leveling.copy(enabled = on),
                                                ),
                                            )
                                        },
                                        onValueChange = { db ->
                                            draft = draft.copy(
                                                leveling = draft.leveling.copy(targetLevelDb = db),
                                            )
                                        },
                                        onValueChangeFinished = { commit(draft) },
                                        valueLabel = s.audioEffect.gainLabel(
                                            formatGain(leveling.targetLevelDb),
                                        ),
                                        modifier = Modifier.weight(1f).fillMaxHeight(),
                                    )
                                }
                            }
                        }

                        if (capabilities.supportsLeveling) {
                            val leveling = draft.leveling
                            SettingsSwitchItem(
                                title = s.audioEffect.preventClipping,
                                subtitle = if (leveling.enabled) {
                                    s.audioEffect.preventClippingNote
                                } else {
                                    s.audioEffect.preventClippingRequiresLeveling
                                },
                                checked = leveling.preventClipping,
                                enabled = leveling.enabled,
                                onCheckedChange = { on ->
                                    commit(
                                        draft.copy(
                                            leveling = draft.leveling.copy(preventClipping = on),
                                        ),
                                    )
                                },
                                index = 0,
                                total = 1,
                            )
                        }

                        if (capabilities.supportsBalance) {
                            val mixer = draft.mixer
                            val isBalanced = abs(mixer.balance) < 0.01f
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(MaterialTheme.shapes.extraLarge)
                                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                                    .padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        CpText(
                                            text = s.audioEffect.balance,
                                            style = MaterialTheme.typography.titleMedium,
                                        )
                                        CpText(
                                            text = s.audioEffect.balanceNote,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    if (!isBalanced) {
                                        TextButton(
                                            onClick = {
                                                commit(
                                                    draft.copy(
                                                        mixer = draft.mixer.copy(balance = 0f),
                                                    ),
                                                )
                                            },
                                        ) {
                                            CpText(s.audioEffect.balanceCenter)
                                        }
                                    }
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    CpText(
                                        text = "L",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Slider(
                                        value = mixer.balance,
                                        onValueChange = { value ->
                                            val snapped = if (abs(value) < 0.03f) 0f else value
                                            draft = draft.copy(
                                                mixer = draft.mixer.copy(balance = snapped),
                                            )
                                        },
                                        onValueChangeFinished = { commit(draft) },
                                        valueRange = MixerConfig.BALANCE_MIN..MixerConfig.BALANCE_MAX,
                                        modifier = Modifier.weight(1f),
                                    )
                                    CpText(
                                        text = "R",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                CpText(
                                    text = balanceLabel(s, mixer.balance),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (isBalanced) {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    } else {
                                        MaterialTheme.colorScheme.primary
                                    },
                                    modifier = Modifier.align(Alignment.CenterHorizontally),
                                )
                            }
                        }
                    }
                }

                if (supported) SettingsNote(s.audioEffect.levelingNote)
            }
        }

        if (showSavedPresetsSheet) {
            SavedPresetsSheet(
                s = s,
                presets = customPresets,
                pinnedPresets = pinnedPresets,
                onDismiss = { showSavedPresetsSheet = false },
                onSelect = { preset ->
                    showSavedPresetsSheet = false
                    loadBands(preset.bands, preset.name)
                },
                onTogglePin = { preset ->
                    val nextPinned = if (pinnedPresets.contains(preset.name)) {
                        pinnedPresets.filterNot { it == preset.name }
                    } else {
                        pinnedPresets + preset.name
                    }
                    AppModel.setPinnedPresets(nextPinned)
                },
                onRename = { preset ->
                    saveDialogState = PresetDialogState.Rename(
                        originalName = preset.name,
                        initialName = preset.name,
                    )
                },
                onDelete = { preset -> deleteCustomPreset(preset.name) },
            )
        }

        if (showManageSheet) {
            ManagePresetsDialog(
                s = s,
                customPresets = customPresets,
                pinnedPresets = pinnedPresets,
                onDismiss = { showManageSheet = false },
                onSavePinned = { nextPinned ->
                    showManageSheet = false
                    AppModel.setPinnedPresets(nextPinned)
                },
                onReset = {
                    AppModel.setPinnedPresets(AudioEffectSettings.defaultPinnedPresets())
                },
            )
        }

        saveDialogState?.let { dialogState ->
            PresetNameDialog(
                s = s,
                state = dialogState,
                customPresets = customPresets,
                onDismiss = { saveDialogState = null },
                onConfirm = { name ->
                    when (dialogState) {
                        is PresetDialogState.SaveNew -> {
                            upsertCustomPreset(name, draft.equalizer.bands)
                        }
                        is PresetDialogState.Rename -> {
                            renameCustomPreset(dialogState.originalName, name)
                        }
                    }
                    saveDialogState = null
                },
            )
        }

        CpRouteScaffold(
            title = s.audioEffect.screenTitle,
            onBack = { navigator.pop() },
            topBarActions = topBarActions,
            topBarActionSelected = listOf(false, draft.equalizer.enabled),
        ) { pageModifier -> body(pageModifier) }
    }
}

// ===== 预设选择模型 =====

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

private fun presetLabel(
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
                    thumbContent = cp.player.app.ui.component.cpSwitchThumbContent(enabled),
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

// ===== 三视图 =====

@Composable
internal fun EqualizerViewBody(
    bands: List<EqBand>,
    enabled: Boolean,
    viewMode: EqualizerViewMode,
    s: CpStrings,
    onBandGainChange: (index: Int, gainDb: Float) -> Unit,
    onBandGainChangeFinished: () -> Unit,
) {
    when (viewMode) {
        EqualizerViewMode.SLIDERS -> {
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val perPage = if (maxWidth >= 520.dp) 10 else 5
                val pageCount = ((bands.size + perPage - 1) / perPage).coerceAtLeast(1)
                if (pageCount == 1) {
                    EqualizerFaderConsole(
                        bands = bands,
                        enabled = enabled,
                        compact = false,
                        onBandGainChange = onBandGainChange,
                        onBandGainChangeFinished = onBandGainChangeFinished,
                    )
                } else {
                    val pagerState = rememberPagerState(initialPage = 0, pageCount = { pageCount })
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        HorizontalPager(state = pagerState, modifier = Modifier.fillMaxWidth()) { page ->
                            val start = page * perPage
                            val pageBands = bands.drop(start).take(perPage)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceEvenly,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                pageBands.forEachIndexed { localIndex, band ->
                                    val globalIndex = start + localIndex
                                    VerticalFaderColumn(
                                        bandIndex = globalIndex,
                                        band = band,
                                        enabled = enabled,
                                        compact = false,
                                        starThumb = true,
                                        onGainChange = { gain ->
                                            onBandGainChange(globalIndex, gain)
                                        },
                                        onGainChangeFinished = onBandGainChangeFinished,
                                    )
                                }
                            }
                        }
                        PageDots(count = pageCount, selected = pagerState.currentPage)
                    }
                }
            }
        }
        EqualizerViewMode.GRAPH -> {
            GraphFaderView(
                bands = bands,
                enabled = enabled,
                onBandGainChange = onBandGainChange,
                onBandGainChangeFinished = onBandGainChangeFinished,
            )
        }
        EqualizerViewMode.HYBRID -> {
            HybridView(
                bands = bands,
                enabled = enabled,
                s = s,
                onBandGainChange = onBandGainChange,
                onBandGainChangeFinished = onBandGainChangeFinished,
            )
        }
    }
}

internal fun slidersPageCount(bandCount: Int): Int = ((bandCount + 4) / 5).coerceAtLeast(1)

internal fun bandsForSlidersPage(bands: List<EqBand>, page: Int): List<EqBand> {
    if (bands.size <= 5) return bands
    val start = slidersPageStart(page, bands.size)
    return bands.drop(start).take(5)
}

internal fun slidersPageStart(page: Int, bandCount: Int): Int =
    if (bandCount <= 5) 0 else page.coerceAtLeast(0) * 5

@Composable
private fun PageDots(count: Int, selected: Int) {
    if (count <= 1) return
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        repeat(count) { index ->
            Box(
                modifier = Modifier
                    .size(if (index == selected) 10.dp else 8.dp)
                    .clip(CircleShape)
                    .background(
                        if (index == selected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        },
                    ),
            )
        }
    }
}

@Composable
private fun GraphFaderView(
    bands: List<EqBand>,
    enabled: Boolean,
    onBandGainChange: (index: Int, gainDb: Float) -> Unit,
    onBandGainChangeFinished: () -> Unit,
) {
    val graphPrimaryColor = MaterialTheme.colorScheme.primary
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .height(290.dp)
            .clip(MaterialTheme.shapes.extraLarge)
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        val count = bands.size.coerceAtLeast(1)
        val columnWidth = maxOf(42.dp, maxWidth / count)
        val contentWidth = columnWidth * count
        Box(
            modifier = Modifier
                .fillMaxSize()
                .horizontalScroll(rememberScrollState()),
        ) {
            Box(modifier = Modifier.width(contentWidth).fillMaxHeight()) {
                Row(modifier = Modifier.fillMaxSize()) {
                    bands.forEachIndexed { index, band ->
                        Box(modifier = Modifier.width(columnWidth).fillMaxSize()) {
                            VerticalFaderColumn(
                                bandIndex = index,
                                band = band,
                                enabled = enabled,
                                compact = true,
                                starThumb = false,
                                onGainChange = { gain -> onBandGainChange(index, gain) },
                                onGainChangeFinished = onBandGainChangeFinished,
                                fillHeight = true,
                            )
                        }
                    }
                }
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(top = GRAPH_GAIN_LABEL_HEIGHT + GRAPH_COLUMN_GAP),
                ) {
                    if (bands.isEmpty()) return@Canvas
                    val primary = if (enabled) {
                        graphPrimaryColor
                    } else {
                        graphPrimaryColor.copy(alpha = 0.4f)
                    }
                    val points = bands.mapIndexed { index, band ->
                        val x = if (bands.size == 1) size.width / 2f else {
                            columnWidth.toPx() * (index.toFloat() + 0.5f)
                        }
                        val y = graphYForGain(band.gainDb, GRAPH_TRACK_HEIGHT.toPx())
                        Offset(x, y)
                    }
                    val fill = Path().apply {
                        moveTo(points.first().x, points.first().y)
                        for (i in 1 until points.size) {
                            val prev = points[i - 1]
                            val curr = points[i]
                            val dx = (curr.x - prev.x) * 0.2f
                            cubicTo(
                                prev.x + dx, prev.y,
                                curr.x - dx, curr.y,
                                curr.x, curr.y,
                            )
                        }
                        lineTo(points.last().x, GRAPH_TRACK_HEIGHT.toPx())
                        lineTo(points.first().x, GRAPH_TRACK_HEIGHT.toPx())
                        close()
                    }
                    drawPath(
                        path = fill,
                        brush = Brush.verticalGradient(
                            colors = listOf(primary.copy(alpha = 0.3f), Color.Transparent),
                            startY = 0f,
                            endY = GRAPH_TRACK_HEIGHT.toPx(),
                        ),
                    )
                    val stroke = Path().apply {
                        moveTo(points.first().x, points.first().y)
                        for (i in 1 until points.size) {
                            val prev = points[i - 1]
                            val curr = points[i]
                            val dx = (curr.x - prev.x) * 0.2f
                            cubicTo(
                                prev.x + dx, prev.y,
                                curr.x - dx, curr.y,
                                curr.x, curr.y,
                            )
                        }
                    }
                    drawPath(path = stroke, color = primary, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round))
                }
            }
        }
    }
}

internal fun graphYForGain(gainDb: Float, heightPx: Float): Float {
    if (heightPx <= 0f) return 0f
    val ratio = ((gainDb - EqBand.EQ_GAIN_MIN_DB) /
        (EqBand.EQ_GAIN_MAX_DB - EqBand.EQ_GAIN_MIN_DB)).coerceIn(0f, 1f)
    return heightPx * (1f - ratio)
}

@Composable
private fun HybridView(
    bands: List<EqBand>,
    enabled: Boolean,
    s: CpStrings,
    onBandGainChange: (index: Int, gainDb: Float) -> Unit,
    onBandGainChangeFinished: () -> Unit,
) {
    val itemsPerPage = 3
    val groups = remember(bands) {
        if (bands.isEmpty()) listOf(emptyList()) else bands.chunked(itemsPerPage)
    }
    var selectedGroup by remember { mutableStateOf(0) }
    val safeGroup = selectedGroup.coerceIn(0, groups.lastIndex.coerceAtLeast(0))

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.extraLarge)
                .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            CpText(
                text = s.audioEffect.frequencyResponseTitle,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary,
            )
            CpText(
                text = s.audioEffect.frequencyResponseNote,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            EqualizerCurveCard(
                bands = bands,
                enabled = enabled,
                modifier = Modifier.fillMaxWidth().height(190.dp),
            )
        }

        if (groups.size > 1) {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                groups.forEachIndexed { idx, group ->
                    val label = when {
                        groups.size == 2 && idx == 0 -> s.audioEffect.hybridBandLowTitle
                        groups.size == 2 && idx == 1 -> s.audioEffect.hybridBandHighTitle
                        group.size == 1 -> formatHzShort(group.first().frequencyHz)
                        else -> "${formatHzShort(group.first().frequencyHz)}–${formatHzShort(group.last().frequencyHz)}"
                    }
                    PresetTabPill(
                        label = label,
                        selected = safeGroup == idx,
                        showStar = false,
                        onClick = { selectedGroup = idx },
                    )
                }
            }
        }

        val groupBands = groups.getOrElse(safeGroup) { emptyList() }
        val startIndex = safeGroup * itemsPerPage
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            groupBands.forEachIndexed { localIndex, band ->
                val globalIndex = startIndex + localIndex
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.medium)
                        .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column(modifier = Modifier.widthIn(min = 52.dp)) {
                        CpText(
                            text = formatHzShort(band.frequencyHz),
                            style = MaterialTheme.typography.labelLarge,
                        )
                        val meta = buildList {
                            if (band.type != EqFilterType.PEAKING) add(band.type.token)
                            band.q?.let { add("${FlickPeqMapper.bandwidthForQ(it)}oct") }
                        }.joinToString(" · ")
                        if (meta.isNotEmpty()) {
                            CpText(
                                text = meta,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                    Slider(
                        value = band.gainDb,
                        onValueChange = { gain -> onBandGainChange(globalIndex, gain) },
                        onValueChangeFinished = onBandGainChangeFinished,
                        valueRange = EqBand.EQ_GAIN_MIN_DB..EqBand.EQ_GAIN_MAX_DB,
                        enabled = enabled && band.type.gainBased,
                        modifier = Modifier.weight(1f),
                    )
                    CpText(
                        text = if (band.type.gainBased) formatGain(band.gainDb) else band.type.token,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = if (abs(band.gainDb) > 0.05f && enabled && band.type.gainBased) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.widthIn(min = 38.dp),
                        textAlign = TextAlign.End,
                    )
                }
            }
        }
    }
}

@Composable
private fun EqualizerFaderConsole(
    bands: List<EqBand>,
    enabled: Boolean,
    compact: Boolean = false,
    onBandGainChange: (index: Int, gainDb: Float) -> Unit,
    onBandGainChangeFinished: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        bands.forEachIndexed { index, band ->
            VerticalFaderColumn(
                bandIndex = index,
                band = band,
                enabled = enabled,
                compact = compact,
                starThumb = true,
                onGainChange = { gain -> onBandGainChange(index, gain) },
                onGainChangeFinished = onBandGainChangeFinished,
            )
        }
    }
}

@Composable
private fun VerticalFaderColumn(
    bandIndex: Int,
    band: EqBand,
    enabled: Boolean,
    compact: Boolean,
    starThumb: Boolean,
    onGainChange: (Float) -> Unit,
    onGainChangeFinished: () -> Unit,
    fillHeight: Boolean = false,
) {
    val primaryColor = MaterialTheme.colorScheme.primary
    val railColor = MaterialTheme.colorScheme.surfaceContainerHighest
    val isNonZero = abs(band.gainDb) > 0.05f

    val liveGainDb = rememberUpdatedState(band.gainDb)
    val liveOnGainChange = rememberUpdatedState(onGainChange)
    val liveOnGainChangeFinished = rememberUpdatedState(onGainChangeFinished)
    val haptics = LocalCpHaptics.current
    val liveHaptics = rememberUpdatedState(haptics)
    var lastHapticStep by remember(bandIndex) { mutableStateOf(0) }

    val trackHeight = if (fillHeight) GRAPH_TRACK_HEIGHT else if (compact) 150.dp else 200.dp
    // GRAPH 的 16dp 圆球要画在 4dp 轨道之外，所以手势盒按 40dp 宽量、
    // 轨道线只画在盒中央 4dp；若盒子本身就 4dp 宽，圆球会被 clip 裁成竖条。
    val trackWidth = 40.dp
    val thumbSize = if (starThumb) 28.dp else 16.dp
    val density = LocalDensity.current
    val railWidthPx = with(density) { if (starThumb) 8.dp.toPx() else 4.dp.toPx() }
    val thumbRadiusPx = with(density) { thumbSize.toPx() / 2f }
    val centerDotRadiusPx = with(density) { 3.dp.toPx() }
    val starThumbOffsetPx = if (starThumb) {
        val normalizedNow = ((band.gainDb - EqBand.EQ_GAIN_MIN_DB) /
            (EqBand.EQ_GAIN_MAX_DB - EqBand.EQ_GAIN_MIN_DB)).coerceIn(0f, 1f)
        ((1f - normalizedNow) * with(density) { trackHeight.toPx() } - thumbRadiusPx).roundToInt()
    } else {
        0
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(if (starThumb) 8.dp else 4.dp),
        modifier = if (fillHeight) Modifier.fillMaxSize() else Modifier,
    ) {
        if (starThumb) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                CpText(
                    text = formatGainShort(band.gainDb),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
        } else {
            Box(modifier = Modifier.height(GRAPH_GAIN_LABEL_HEIGHT), contentAlignment = Alignment.Center) {
                CpText(
                    text = formatGain(band.gainDb),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isNonZero && enabled) {
                        primaryColor
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                )
            }
        }

        Box(
            modifier = Modifier
                .width(trackWidth)
                .height(trackHeight)
                .clip(CircleShape)
                .pointerInput(bandIndex, enabled, starThumb) {
                    if (!enabled) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        val startY = down.position.y
                        val trackPx = size.height.toFloat()
                        liveOnGainChange.value(faderGainAtY(startY, trackPx))
                        lastHapticStep = faderHapticStep(liveGainDb.value)
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id }
                                ?: break
                            if (!change.pressed) break
                            change.consume()
                            val gain = faderGainAtY(change.position.y, trackPx)
                            liveOnGainChange.value(gain)
                            val step = faderHapticStep(gain)
                            if (step != lastHapticStep) {
                                lastHapticStep = step
                                liveHaptics.value.perform(CpHaptic.Tick)
                            }
                        }
                        liveOnGainChangeFinished.value()
                    }
                },
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val normalized = ((band.gainDb - EqBand.EQ_GAIN_MIN_DB) /
                    (EqBand.EQ_GAIN_MAX_DB - EqBand.EQ_GAIN_MIN_DB)).coerceIn(0f, 1f)
                val thumbY = size.height * (1f - normalized)
                val midY = size.height / 2f
                val active = if (enabled) primaryColor else primaryColor.copy(alpha = 0.4f)
                val railWidth = railWidthPx
                val railRadius = railWidth / 2f
                drawRoundRect(
                    color = railColor,
                    topLeft = Offset((size.width - railWidth) / 2f, 0f),
                    size = Size(railWidth, size.height),
                    cornerRadius = CornerRadius(railRadius, railRadius),
                )
                // 星钮推子按原版画法：填充从轨道底色下方一直画到星钮中心（整条上色），
                // 不从 0dB 中线起算 —— 从中线起算会在星钮下方留一截没接上的小尾巴。
                // 非星钮（GRAPH）只留轨道与圆球，填充线会在球下方留一截突兀短线。
                if (starThumb && thumbY > 1f) {
                    drawRoundRect(
                        color = active,
                        topLeft = Offset((size.width - railWidth) / 2f, 0f),
                        size = Size(railWidth, thumbY),
                        cornerRadius = CornerRadius(railRadius, railRadius),
                    )
                }
                if (!starThumb) {
                    drawCircle(
                        color = active,
                        radius = thumbRadiusPx,
                        center = Offset(size.width / 2f, thumbY),
                    )
                    drawCircle(
                        color = Color.White,
                        radius = centerDotRadiusPx,
                        center = Offset(size.width / 2f, thumbY),
                    )
                }
            }
            if (starThumb) {
                val rotation = starRotationDegrees(band.gainDb)
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .offset {
                            androidx.compose.ui.unit.IntOffset(
                                0,
                                starThumbOffsetPx,
                            )
                        }
                        .size(thumbSize)
                        .rotate(rotation)
                        .clip(RoundedStarShape(sides = 8, curve = 0.1))
                        .background(if (enabled) primaryColor else primaryColor.copy(alpha = 0.4f)),
                )
            }
        }

        CpText(
            text = if (starThumb) formatHz(band.frequencyHz) else formatHzShort(band.frequencyHz),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

internal fun starRotationDegrees(gainDb: Float): Float {
    val ratio = ((gainDb - EqBand.EQ_GAIN_MIN_DB) /
        (EqBand.EQ_GAIN_MAX_DB - EqBand.EQ_GAIN_MIN_DB)).coerceIn(0f, 1f)
    return ratio * 360f
}

internal fun faderHapticStep(gainDb: Float): Int = (gainDb * 2f).roundToInt()


@Composable
internal fun EqualizerCurveCard(
    bands: List<EqBand>,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    highlightedBandIndex: Int? = null,
) {
    val primaryColor = MaterialTheme.colorScheme.primary
    val tertiaryColor = MaterialTheme.colorScheme.tertiary
    val outlineVariant = MaterialTheme.colorScheme.outlineVariant
    val containerBg = MaterialTheme.colorScheme.surfaceContainerLowest
    val disabledAlpha = if (enabled) 1f else 0.45f

    val sampledDb = remember(bands) { samplePeqResponse(bands, CURVE_SAMPLE_COUNT) }
    val markers = remember(bands) {
        bands.map { band ->
            peqFrequencyRatio(band.frequencyHz) to peqResponseDb(bands, band.frequencyHz)
        }
    }

    val measurer = rememberTextMeasurer()
    val tickStyle = MaterialTheme.typography.labelSmall.copy(
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontSize = 9.sp,
    )
    val tickLabels = remember(measurer, tickStyle) {
        FREQUENCY_TICKS.map { (hz, text) -> hz to measurer.measure(text, tickStyle) }
    }

    Box(
        modifier = modifier
            .clip(MaterialTheme.shapes.extraLarge)
            .background(containerBg)
            .border(1.dp, outlineVariant.copy(alpha = 0.5f), MaterialTheme.shapes.extraLarge)
            .padding(12.dp),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val width = size.width
            val height = size.height
            val midY = height / 2f

            tickLabels.forEach { (hz, layout) ->
                val x = peqFrequencyRatio(hz) * width
                drawLine(
                    color = outlineVariant.copy(alpha = 0.16f * disabledAlpha),
                    start = Offset(x, 0f),
                    end = Offset(x, height),
                    strokeWidth = 1.dp.toPx(),
                )
                drawText(
                    textLayoutResult = layout,
                    topLeft = Offset(
                        (x - layout.size.width / 2f)
                            .coerceIn(0f, (width - layout.size.width).coerceAtLeast(0f)),
                        height - layout.size.height,
                    ),
                )
            }

            drawLine(
                color = outlineVariant.copy(alpha = 0.8f * disabledAlpha),
                start = Offset(0f, midY),
                end = Offset(width, midY),
                strokeWidth = 1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()), 0f),
            )
            drawLine(
                color = outlineVariant.copy(alpha = 0.25f * disabledAlpha),
                start = Offset(0f, 0f),
                end = Offset(width, 0f),
                strokeWidth = 1.dp.toPx(),
            )
            drawLine(
                color = outlineVariant.copy(alpha = 0.25f * disabledAlpha),
                start = Offset(0f, height),
                end = Offset(width, height),
                strokeWidth = 1.dp.toPx(),
            )

            if (sampledDb.size < 2) return@Canvas
            val lastIndex = sampledDb.size - 1
            fun xAt(index: Int): Float = width * index / lastIndex
            fun yOfDb(db: Float): Float {
                val ratio = ((db - EqBand.EQ_GAIN_MIN_DB) /
                    (EqBand.EQ_GAIN_MAX_DB - EqBand.EQ_GAIN_MIN_DB)).coerceIn(0f, 1f)
                return height * (1f - ratio)
            }

            val curvePath = Path()
            val fillPath = Path()
            curvePath.moveTo(0f, yOfDb(sampledDb[0]))
            fillPath.moveTo(0f, midY)
            fillPath.lineTo(0f, yOfDb(sampledDb[0]))
            for (i in 1..lastIndex) {
                val x = xAt(i)
                val y = yOfDb(sampledDb[i])
                curvePath.lineTo(x, y)
                fillPath.lineTo(x, y)
            }
            fillPath.lineTo(width, midY)
            fillPath.close()

            drawPath(
                path = fillPath,
                brush = Brush.verticalGradient(
                    colors = listOf(
                        primaryColor.copy(alpha = 0.28f * disabledAlpha),
                        primaryColor.copy(alpha = 0.05f * disabledAlpha),
                    ),
                    startY = 0f,
                    endY = height,
                ),
            )
            drawPath(
                path = curvePath,
                color = if (enabled) primaryColor else primaryColor.copy(alpha = 0.4f),
                style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round),
            )

            markers.forEachIndexed { index, (ratio, db) ->
                val center = Offset(ratio * width, yOfDb(db))
                val isHighlighted = highlightedBandIndex == index
                if (isHighlighted) {
                    drawCircle(
                        color = tertiaryColor.copy(alpha = 0.25f * disabledAlpha),
                        radius = 8.dp.toPx(),
                        center = center,
                    )
                }
                drawCircle(
                    color = containerBg,
                    radius = if (isHighlighted) 5.dp.toPx() else 4.dp.toPx(),
                    center = center,
                )
                drawCircle(
                    color = when {
                        isHighlighted -> tertiaryColor
                        enabled -> primaryColor
                        else -> primaryColor.copy(alpha = 0.5f)
                    },
                    radius = if (isHighlighted) 3.8.dp.toPx() else 3.dp.toPx(),
                    center = center,
                )
            }
        }

        CpText(
            text = "+12 dB",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.align(Alignment.TopStart).background(containerBg),
        )
        CpText(
            text = "0 dB",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.align(Alignment.CenterStart).background(containerBg),
        )
        CpText(
            text = "-12 dB",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.align(Alignment.BottomStart).background(containerBg),
        )
    }
}

// ===== 效果弧卡与 PEQ 参数微调 =====

@Composable
private fun EffectArcCard(
    title: String,
    subtitle: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    enabled: Boolean,
    onEnabledChange: (Boolean) -> Unit,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    valueLabel: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .widthIn(min = 140.dp)
            .clip(MaterialTheme.shapes.extraLarge)
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier.size(120.dp),
            contentAlignment = Alignment.Center,
        ) {
            WavyArcSlider(
                value = value,
                onValueChange = onValueChange,
                modifier = Modifier.fillMaxSize(),
                enabled = enabled,
                valueRange = valueRange,
                activeTrackColor = if (enabled) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                },
                inactiveTrackColor = MaterialTheme.colorScheme.surfaceVariant,
                thumbColor = if (enabled) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                trackThickness = 4.dp,
                thumbSize = 16.dp,
                waveAmplitude = 2.dp,
                waveLength = 20.dp,
                onValueChangeFinished = onValueChangeFinished,
            )
            CpText(
                text = valueLabel,
                style = MaterialTheme.typography.titleMedium,
                color = if (enabled) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                textAlign = TextAlign.Center,
            )
        }
        Switch(
            checked = enabled,
            onCheckedChange = onEnabledChange,
            thumbContent = cp.player.app.ui.component.cpSwitchThumbContent(enabled),
        )
        CpText(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            color = MaterialTheme.colorScheme.onSurface,
        )
        CpText(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            maxLines = 2,
        )
    }
}

/**
 * 前级增益卡片（整条效果链的输入级）。
 *
 * ### 为什么是一个独立滑杆，而不是塞进「响度均衡」那张弧卡
 *
 * - 弧卡是**带开关**的（`enabled` 决定整块是否生效）；前级没有开关语义 —— `0 dB`
 *   就是直通，多一个开关只会多一种"开着但等于没开"的状态；
 * - 前级的用途是**给 PEQ 的正增益留余量**，和 EQ 绑在一起看才讲得通，所以它在
 *   均衡器卡片之后、混音/响度均衡之前；
 * - 它作用在链首（见 [cp.player.core.playback.AudioEffectConfig.preampDb]），
 *   与「目标响度」那种压限器电平不是一回事，放同一张卡里必然被理解成同一个旋钮。
 *
 * ### 归零按钮
 *
 * 只有偏离 0 dB 时才出现：全默认时它就是个没有任何作用的按钮。
 */
@Composable
internal fun PreampGainCard(
    s: CpStrings,
    preampDb: Float,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    onReset: () -> Unit,
) {
    val isBypassed = abs(preampDb) <= AudioEffectConfig.PREAMP_AUDIBLE_DB
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.extraLarge)
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                CpText(
                    text = s.audioEffect.preampTitle,
                    style = MaterialTheme.typography.titleMedium,
                )
                CpText(
                    text = s.audioEffect.preampNote,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (!isBypassed) {
                TextButton(onClick = onReset) {
                    CpText(s.audioEffect.preampResetAction)
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CpText(
                text = formatGainShort(AudioEffectConfig.PREAMP_MIN_DB),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Slider(
                value = preampDb,
                onValueChange = onValueChange,
                onValueChangeFinished = onValueChangeFinished,
                valueRange = AudioEffectConfig.PREAMP_MIN_DB..AudioEffectConfig.PREAMP_MAX_DB,
                modifier = Modifier.weight(1f),
            )
            CpText(
                text = formatGainShort(AudioEffectConfig.PREAMP_MAX_DB),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        CpText(
            text = s.audioEffect.gainLabel(formatGain(preampDb)),
            style = MaterialTheme.typography.labelMedium,
            color = if (isBypassed) {
                MaterialTheme.colorScheme.onSurfaceVariant
            } else {
                MaterialTheme.colorScheme.primary
            },
            modifier = Modifier.align(Alignment.CenterHorizontally),
        )
    }
}

/**
 * 前级增益量化：夹到合法区间、按 [AudioEffectConfig.PREAMP_STEP_DB] 吸附，并在
 * ±半步以内归零。
 *
 * 归零是为了让「拖回中间」真的回到 0 dB：浮点滑杆停在 +0.3 dB 时，用户看到的是
 * 一个几乎没意义的数字，而 `anyFeatureEnabled` 会因此挂着一条效果链。
 */
internal fun quantizePreampDb(db: Float): Float {
    if (!db.isFinite()) return 0f
    val step = AudioEffectConfig.PREAMP_STEP_DB
    val clamped = db.coerceIn(AudioEffectConfig.PREAMP_MIN_DB, AudioEffectConfig.PREAMP_MAX_DB)
    val snapped = (clamped / step).roundToInt() * step
    return if (abs(snapped) < step / 2f) 0f else snapped
}

private fun quantizeQ(q: Float): Float = (q * 100f).roundToInt() / 100f

private fun formatQ(q: Float): String = formatTwoDecimals(quantizeQ(q))

private fun formatBw(bw: Float): String = formatTwoDecimals(bw)

private fun formatTwoDecimals(value: Float): String {
    val scaled = (value * 100f).roundToInt()
    val whole = scaled / 100
    val frac = abs(scaled % 100)
    return "$whole.${frac.toString().padStart(2, '0')}"
}

/** 新增频段时挑一个与现有频点至少差 1 Hz 的候选频率（优先默认 5 段频点，再几何展开）。 */
private fun nextFreeFreq(bands: List<EqBand>): Float {
    val existing = bands.map { it.frequencyHz }
    val candidates = buildList {
        addAll(EqualizerConfig.DEFAULT_FREQUENCIES_HZ)
        var up = 80f
        while (up < 19000f) {
            add(up)
            up *= 1.5f
        }
        var down = 12000f
        while (down > 40f) {
            add(down)
            down /= 1.5f
        }
    }
    return candidates.firstOrNull { candidate ->
        existing.none { abs(it - candidate) < 1f }
    } ?: 1000f
}

private fun filterTypeName(s: CpStrings, type: EqFilterType): String = when (type) {
    EqFilterType.PEAKING -> s.audioEffect.typePeaking
    EqFilterType.LOW_SHELF -> s.audioEffect.typeLowShelf
    EqFilterType.HIGH_SHELF -> s.audioEffect.typeHighShelf
    EqFilterType.LOW_PASS -> s.audioEffect.typeLowPass
    EqFilterType.HIGH_PASS -> s.audioEffect.typeHighPass
    EqFilterType.NOTCH -> s.audioEffect.typeNotch
}

/** 快捷 BW 档位（倍频程）：覆盖窄修、标准、宽广三类常见听感。 */
private val BW_QUICK_PRESETS = listOf(0.5f, 1.0f, 1.5f, 2.0f)

/**
 * 统一 PEQ 参数微调区（折叠时简洁，展开后覆盖频点 / BW / Q / 滤波器类型 / 增减段 / AutoEQ）：
 * 1. 顶部快捷条提供 `BW (oct)` / `Q 值` 单位切换、全局 BW 预设（一键统一各段或恢复自动）以及增减段/导入；
 * 2. 若当前视图不含真实响应曲线（`SLIDERS`/`GRAPH`），内嵌一张实时 [EqualizerCurveCard] 预览改 BW/滤波的曲线变化；
 * 3. 下方通过频段药丸切换焦点段，用单一紧凑编辑卡完成该段频点（对数刻度）、增益、BW/Q 与滤波器类型调整。
 */
@Composable
private fun PeqTuningSection(
    s: CpStrings,
    bands: List<EqBand>,
    viewMode: EqualizerViewMode,
    widthMode: EqualizerWidthMode,
    eqEnabled: Boolean,
    engineSupportsFilterTypes: Boolean,
    preampSupported: Boolean,
    onWidthModeChange: (EqualizerWidthMode) -> Unit,
    onApplyPreamp: (Float) -> Unit,
    onDraftBands: (List<EqBand>) -> Unit,
    onCommit: () -> Unit,
    onCommitBands: (List<EqBand>) -> Unit,
) {
    val expanded by AppModel.advancedPeqModeFlow.collectAsState()
    var selectedBandIndex by remember { mutableStateOf(0) }
    var showImportDialog by remember { mutableStateOf(false) }
    var importText by remember { mutableStateOf("") }
    var importMessage by remember { mutableStateOf<String?>(null) }
    var importMessageIsError by remember { mutableStateOf(false) }

    val safeIndex = selectedBandIndex.coerceIn(0, bands.lastIndex.coerceAtLeast(0))
    val autoQs = remember(bands) { computeAutoQs(bands) }
    val widthSummary = remember(bands, widthMode) {
        val explicitQs = bands.mapNotNull { it.q }
        if (explicitQs.isEmpty()) {
            "${s.audioEffect.bwShortLabel} ${s.audioEffect.bwAutoResetAction}"
        } else if (explicitQs.size == bands.size && explicitQs.all { abs(it - explicitQs.first()) < 0.02f }) {
            val q = explicitQs.first()
            if (widthMode == EqualizerWidthMode.BW) {
                "${s.audioEffect.bwShortLabel} ${formatBw(FlickPeqMapper.bandwidthForQ(q))} oct"
            } else {
                "${s.audioEffect.qLabel} ${formatQ(q)}"
            }
        } else {
            if (widthMode == EqualizerWidthMode.BW) {
                "${s.audioEffect.bwShortLabel} ${s.audioEffect.presetCustom}"
            } else {
                "${s.audioEffect.qLabel} ${s.audioEffect.presetCustom}"
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.medium)
                .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                .clickable { AppModel.setAdvancedPeqMode(!expanded) }
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                CpText(
                    text = s.audioEffect.peqTuningTitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Medium,
                )
                CpText(
                    text = if (expanded) {
                        s.audioEffect.peqTuningNote
                    } else {
                        s.audioEffect.bandsSummary(bands.size, widthSummary)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.secondaryContainer)
                    .padding(horizontal = 10.dp, vertical = 4.dp),
            ) {
                CpText(
                    text = widthSummary,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    maxLines = 1,
                )
            }
            Icon(
                imageVector = if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
        }

        if (expanded) {
            if (!engineSupportsFilterTypes) {
                SettingsNote(
                    s.audioEffect.filterTypesUnsupportedNote,
                    emphasis = SettingsNoteEmphasis.ERROR,
                )
            }

            // 单位切换 + 增减频段 / 导入 AutoEQ
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                WidthModeSwitch(
                    s = s,
                    mode = widthMode,
                    onModeChange = onWidthModeChange,
                )
                TextButton(
                    enabled = bands.size < EqualizerConfig.MAX_BAND_COUNT,
                    onClick = {
                        if (bands.size < EqualizerConfig.MAX_BAND_COUNT) {
                            val next = bands + EqBand(frequencyHz = nextFreeFreq(bands), gainDb = 0f)
                            selectedBandIndex = next.lastIndex
                            onCommitBands(next)
                        }
                    },
                ) {
                    Icon(
                        imageVector = Icons.Filled.Add,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    CpText("${s.audioEffect.addBandAction} (${bands.size}/${EqualizerConfig.MAX_BAND_COUNT})")
                }
                TextButton(
                    onClick = {
                        importMessage = null
                        importMessageIsError = false
                        importText = ""
                        showImportDialog = true
                    },
                ) { CpText(s.audioEffect.importAutoEqAction) }
            }

            // 统一 BW / Q 快捷调节行
            val allAuto = bands.all { it.q == null }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                CpText(
                    text = s.audioEffect.bwGlobalLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(end = 2.dp),
                )
                CompactFilterChip(
                    label = s.audioEffect.bwAutoResetAction,
                    selected = allAuto,
                    onClick = {
                        onCommitBands(bands.map { it.copy(q = null) })
                    },
                )
                BW_QUICK_PRESETS.forEach { bwOct ->
                    val targetQ = FlickPeqMapper.qFromBandwidth(bwOct)
                    val matched = !allAuto && bands.isNotEmpty() && bands.all { band ->
                        band.q?.let { abs(it - targetQ) < 0.02f } == true
                    }
                    val chipLabel = if (widthMode == EqualizerWidthMode.BW) {
                        "${round1(bwOct)} oct"
                    } else {
                        "Q ${formatQ(targetQ)}"
                    }
                    CompactFilterChip(
                        label = chipLabel,
                        selected = matched,
                        onClick = {
                            onCommitBands(bands.map { it.copy(q = targetQ) })
                        },
                    )
                }
            }

            importMessage?.let { message ->
                CpText(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (importMessageIsError) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }

            if (viewMode != EqualizerViewMode.HYBRID) {
                EqualizerCurveCard(
                    bands = bands,
                    enabled = eqEnabled,
                    highlightedBandIndex = safeIndex,
                    modifier = Modifier.fillMaxWidth().height(150.dp),
                )
            }

            // 频段选择器
            if (bands.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    bands.forEachIndexed { index, band ->
                        val isSelected = index == safeIndex
                        val modified = abs(band.gainDb) > 0.05f ||
                            band.q != null ||
                            band.type != EqFilterType.PEAKING
                        BandSelectorPill(
                            label = "#${index + 1} ${formatHzShort(band.frequencyHz)}",
                            selected = isSelected,
                            hasBadge = modified,
                            onClick = { selectedBandIndex = index },
                        )
                    }
                }

                val targetBand = bands[safeIndex]
                FocusedBandEditorCard(
                    s = s,
                    index = safeIndex,
                    band = targetBand,
                    autoQ = autoQs.getOrElse(safeIndex) { 1f },
                    widthMode = widthMode,
                    canDelete = bands.size > 1,
                    engineSupportsFilterTypes = engineSupportsFilterTypes,
                    onDraftChange = { updated -> onDraftBands(bands.replaceAt(safeIndex, updated)) },
                    onChangeFinished = onCommit,
                    onCommitChange = { updated -> onCommitBands(bands.replaceAt(safeIndex, updated)) },
                    onDelete = {
                        val next = bands.filterIndexed { i, _ -> i != safeIndex }
                        selectedBandIndex = safeIndex.coerceAtMost(next.lastIndex.coerceAtLeast(0))
                        onCommitBands(next)
                    },
                )
            }
        }
    }

    if (showImportDialog) {
        AlertDialog(
            onDismissRequest = { showImportDialog = false },
            title = { CpText(s.audioEffect.importAutoEqTitle) },
            text = {
                OutlinedTextField(
                    value = importText,
                    onValueChange = { importText = it },
                    label = { CpText(s.audioEffect.importAutoEqPasteHint) },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 6,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val result = AutoEqParser.parse(importText)
                    val parsed = result.bands
                    if (parsed.isEmpty()) {
                        importMessage = s.audioEffect.importAutoEqEmpty
                        importMessageIsError = true
                        showImportDialog = false
                    } else {
                        val (usable, skippedUnsupported) = if (engineSupportsFilterTypes) {
                            parsed to 0
                        } else {
                            val peakingOnly = parsed.filter { it.type == EqFilterType.PEAKING }
                            peakingOnly to (parsed.size - peakingOnly.size)
                        }
                        if (usable.isEmpty()) {
                            importMessage =
                                s.audioEffect.importAutoEqOnlyUnsupported(skippedUnsupported)
                            importMessageIsError = true
                            showImportDialog = false
                        } else {
                            selectedBandIndex = 0
                            // 前级先落地：AutoEQ 文件自带的 Preamp 就是给这些正增益留余量的，
                            // 只导曲线不导前级，等于把"会削波"的一半抄了回来。
                            // 能力位为 false 时（旧 DLL）只能像以前那样当建议值提示，
                            // 绝不写一个引擎根本不认识的字段去骗自己。
                            val appliedPreamp = result.preampDb
                                ?.takeIf { preampSupported }
                                ?.let(::quantizePreampDb)
                            if (appliedPreamp != null) onApplyPreamp(appliedPreamp)
                            onCommitBands(usable.take(EqualizerConfig.MAX_BAND_COUNT))
                            val message = buildString {
                                append(s.audioEffect.importAutoEqSuccess(usable.size))
                                if (skippedUnsupported > 0) {
                                    append(s.audioEffect.importAutoEqSkipped(skippedUnsupported))
                                }
                                result.preampDb?.let { preamp ->
                                    append(" ")
                                    append(
                                        if (appliedPreamp != null) {
                                            s.audioEffect.importAutoEqPreampApplied(
                                                formatGain(appliedPreamp),
                                            )
                                        } else {
                                            s.audioEffect.importAutoEqPreamp(formatGain(preamp))
                                        },
                                    )
                                }
                            }
                            importMessage = message
                            importMessageIsError = false
                            importText = ""
                            showImportDialog = false
                        }
                    }
                }) { CpText(s.audioEffect.importAutoEqApply) }
            },
            dismissButton = {
                TextButton(onClick = { showImportDialog = false }) {
                    CpText(s.audioEffect.importAutoEqCancel)
                }
            },
        )
    }
}

@Composable
private fun WidthModeSwitch(
    s: CpStrings,
    mode: EqualizerWidthMode,
    onModeChange: (EqualizerWidthMode) -> Unit,
) {
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        EqualizerWidthMode.entries.forEach { entry ->
            val selected = mode == entry
            val text = when (entry) {
                EqualizerWidthMode.BW -> s.audioEffect.widthModeBw
                EqualizerWidthMode.Q -> s.audioEffect.widthModeQ
            }
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(
                        if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
                    )
                    .clickable { onModeChange(entry) }
                    .padding(horizontal = 10.dp, vertical = 5.dp),
            ) {
                CpText(
                    text = text,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    color = if (selected) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
        }
    }
}

@Composable
private fun CompactFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(
                if (selected) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainerLowest
                },
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 6.dp),
    ) {
        CpText(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) {
                MaterialTheme.colorScheme.onPrimaryContainer
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            maxLines = 1,
        )
    }
}

@Composable
private fun BandSelectorPill(
    label: String,
    selected: Boolean,
    hasBadge: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(
                if (selected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.surfaceContainerLowest
                },
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (hasBadge) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(
                        if (selected) {
                            MaterialTheme.colorScheme.onPrimary
                        } else {
                            MaterialTheme.colorScheme.primary
                        },
                    ),
            )
        }
        CpText(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) {
                MaterialTheme.colorScheme.onPrimary
            } else {
                MaterialTheme.colorScheme.onSurface
            },
            maxLines = 1,
        )
    }
}

@Composable
private fun FocusedBandEditorCard(
    s: CpStrings,
    index: Int,
    band: EqBand,
    autoQ: Float,
    widthMode: EqualizerWidthMode,
    canDelete: Boolean,
    engineSupportsFilterTypes: Boolean,
    onDraftChange: (EqBand) -> Unit,
    onChangeFinished: () -> Unit,
    onCommitChange: (EqBand) -> Unit,
    onDelete: () -> Unit,
) {
    var typeMenuOpen by remember { mutableStateOf(false) }
    val effectiveQ = (band.q ?: autoQ).coerceIn(EqBand.EQ_Q_MIN, EqBand.EQ_Q_MAX)
    val effectiveBw = FlickPeqMapper.bandwidthForQ(effectiveQ)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.large)
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CpText(
                text = s.audioEffect.bandTitle(index),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Box {
                CompactFilterChip(
                    label = filterTypeName(s, band.type),
                    selected = band.type != EqFilterType.PEAKING,
                    onClick = { typeMenuOpen = true },
                )
                DropdownMenu(
                    expanded = typeMenuOpen,
                    onDismissRequest = { typeMenuOpen = false },
                ) {
                    EqFilterType.entries.forEach { type ->
                        val enabled = engineSupportsFilterTypes || type == EqFilterType.PEAKING
                        DropdownMenuItem(
                            text = { CpText(filterTypeName(s, type)) },
                            enabled = enabled,
                            onClick = {
                                typeMenuOpen = false
                                onCommitChange(band.copy(type = type))
                            },
                        )
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            if (canDelete) {
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Delete,
                        contentDescription = s.audioEffect.deleteBandAction,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }

        // 频率（对数刻度：每个倍频程宽度一致，顺手又精确）
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CpText(
                text = s.audioEffect.bandFrequency,
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.widthIn(min = 56.dp),
            )
            Slider(
                value = peqFrequencyRatio(band.frequencyHz),
                onValueChange = { ratio ->
                    onDraftChange(band.copy(frequencyHz = peqFrequencyFromRatio(ratio)))
                },
                onValueChangeFinished = onChangeFinished,
                valueRange = 0f..1f,
                modifier = Modifier.weight(1f),
            )
            CpText(
                text = formatHz(band.frequencyHz),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.widthIn(min = 68.dp),
                textAlign = TextAlign.End,
            )
        }

        // 增益
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CpText(
                text = s.audioEffect.bandGain,
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.widthIn(min = 56.dp),
            )
            Slider(
                value = band.gainDb,
                onValueChange = { gain -> onDraftChange(band.copy(gainDb = quantizeGainDb(gain))) },
                onValueChangeFinished = onChangeFinished,
                valueRange = EqBand.EQ_GAIN_MIN_DB..EqBand.EQ_GAIN_MAX_DB,
                enabled = band.type.gainBased,
                modifier = Modifier.weight(1f),
            )
            CpText(
                text = if (band.type.gainBased) {
                    s.audioEffect.gainLabel(formatGain(band.gainDb))
                } else {
                    band.type.token
                },
                style = MaterialTheme.typography.labelMedium,
                color = if (band.type.gainBased) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.outline
                },
                modifier = Modifier.widthIn(min = 68.dp),
                textAlign = TextAlign.End,
            )
        }
        if (!band.type.gainBased) {
            CpText(
                text = s.audioEffect.filterGainNotApplicable,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        // 带宽 BW / Q
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CpText(
                text = if (widthMode == EqualizerWidthMode.BW) {
                    s.audioEffect.bwShortLabel
                } else {
                    s.audioEffect.qLabel
                },
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.widthIn(min = 56.dp),
            )
            if (widthMode == EqualizerWidthMode.BW) {
                Slider(
                    value = effectiveBw.coerceIn(
                        FlickPeqMapper.USER_MIN_BANDWIDTH_OCT,
                        FlickPeqMapper.USER_MAX_BANDWIDTH_OCT,
                    ),
                    onValueChange = { bw ->
                        onDraftChange(band.copy(q = FlickPeqMapper.qFromBandwidth(bw)))
                    },
                    onValueChangeFinished = onChangeFinished,
                    valueRange = FlickPeqMapper.USER_MIN_BANDWIDTH_OCT..FlickPeqMapper.USER_MAX_BANDWIDTH_OCT,
                    modifier = Modifier.weight(1f),
                )
            } else {
                Slider(
                    value = peqQRatio(effectiveQ),
                    onValueChange = { ratio ->
                        onDraftChange(band.copy(q = quantizeQ(peqQFromRatio(ratio))))
                    },
                    onValueChangeFinished = onChangeFinished,
                    valueRange = 0f..1f,
                    modifier = Modifier.weight(1f),
                )
            }
            Column(
                modifier = Modifier.widthIn(min = 68.dp),
                horizontalAlignment = Alignment.End,
            ) {
                val primaryReadout = if (widthMode == EqualizerWidthMode.BW) {
                    val bwText = "${formatBw(effectiveBw)} oct"
                    if (band.q == null) s.audioEffect.qAutoValue(bwText) else bwText
                } else {
                    val qText = formatQ(effectiveQ)
                    if (band.q == null) s.audioEffect.qAutoValue(qText) else qText
                }
                val secondaryReadout = if (widthMode == EqualizerWidthMode.BW) {
                    "Q ${formatQ(effectiveQ)}"
                } else {
                    "${formatBw(effectiveBw)} oct"
                }
                CpText(
                    text = primaryReadout,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (band.q != null) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    textAlign = TextAlign.End,
                )
                CpText(
                    text = secondaryReadout,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.End,
                )
            }
        }

        if (band.q != null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(onClick = { onCommitChange(band.copy(q = null)) }) {
                    CpText(
                        if (widthMode == EqualizerWidthMode.BW) {
                            s.audioEffect.bwAutoResetAction
                        } else {
                            s.audioEffect.qAutoResetAction
                        },
                    )
                }
            }
        }
    }
}

// ===== 预设管理弹层 =====

@Composable
private fun SavedPresetsSheet(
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
private fun ManagePresetsDialog(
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
                        draftPinned = accessibleDraftOrder(
                            AudioEffectSettings.defaultPinnedPresets(),
                            customPresets,
                        )
                        draftPinnedVisible = accessibleDraftOrder(
                            AudioEffectSettings.defaultPinnedPresets(),
                            customPresets,
                        ).map { selectionId(it) }.toSet()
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
private fun PresetNameDialog(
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

// ===== 辅助计算与常量 =====

private const val GAIN_EPSILON = 0.05f
private const val FREQ_EPSILON_HZ = 1f

private fun List<EqBand>.replaceAt(index: Int, band: EqBand): List<EqBand> =
    mapIndexed { i, existing -> if (i == index) band else existing }

private const val CURVE_SAMPLE_COUNT = 128

/** GRAPH 视图几何常量：推子列与穿球曲线共用同一组坐标，改这里两边同步变，不会漂。 */
private val GRAPH_TRACK_HEIGHT = 218.dp
private val GRAPH_GAIN_LABEL_HEIGHT = 18.dp
private val GRAPH_COLUMN_GAP = 4.dp

internal const val PEQ_CURVE_Q = 1f

private const val PEQ_SAMPLE_RATE = 48000f

private val FREQUENCY_TICKS = listOf(100f to "100 Hz", 1000f to "1 kHz", 10000f to "10 kHz")

internal fun peqFrequencyRatio(hz: Float): Float {
    val lo = log10(EqBand.EQ_FREQ_MIN_HZ)
    val hi = log10(EqBand.EQ_FREQ_MAX_HZ)
    val clamped = hz.coerceIn(EqBand.EQ_FREQ_MIN_HZ, EqBand.EQ_FREQ_MAX_HZ)
    return ((log10(clamped) - lo) / (hi - lo)).coerceIn(0f, 1f)
}

internal fun peqFrequencyFromRatio(ratio: Float): Float {
    val lo = log10(EqBand.EQ_FREQ_MIN_HZ)
    val hi = log10(EqBand.EQ_FREQ_MAX_HZ)
    val t = ratio.coerceIn(0f, 1f)
    return 10f.pow(lo + (hi - lo) * t)
        .roundToInt()
        .toFloat()
        .coerceIn(EqBand.EQ_FREQ_MIN_HZ, EqBand.EQ_FREQ_MAX_HZ)
}

internal fun peqQRatio(q: Float): Float {
    val lo = ln(EqBand.EQ_Q_MIN)
    val hi = ln(EqBand.EQ_Q_MAX)
    val clamped = q.coerceIn(EqBand.EQ_Q_MIN, EqBand.EQ_Q_MAX)
    return ((ln(clamped) - lo) / (hi - lo)).coerceIn(0f, 1f)
}

internal fun peqQFromRatio(ratio: Float): Float {
    val lo = ln(EqBand.EQ_Q_MIN)
    val hi = ln(EqBand.EQ_Q_MAX)
    val t = ratio.coerceIn(0f, 1f)
    return kotlin.math.exp(lo + (hi - lo) * t).coerceIn(EqBand.EQ_Q_MIN, EqBand.EQ_Q_MAX)
}

private fun computeAutoQs(bands: List<EqBand>): FloatArray {
    if (bands.isEmpty()) return FloatArray(0)
    val sortedFreqs = bands.map { it.frequencyHz.coerceIn(EqBand.EQ_FREQ_MIN_HZ, EqBand.EQ_FREQ_MAX_HZ) }.sorted()
    return FloatArray(bands.size) { i ->
        val freq = bands[i].frequencyHz.coerceIn(EqBand.EQ_FREQ_MIN_HZ, EqBand.EQ_FREQ_MAX_HZ)
        val pos = sortedFreqs.indexOf(freq).coerceIn(0, sortedFreqs.lastIndex)
        FlickPeqMapper.qForBand(sortedFreqs, pos)
    }
}

internal fun peakingBandResponseDb(
    hz: Float,
    centerHz: Float,
    gainDb: Float,
    q: Float = PEQ_CURVE_Q,
    sampleRate: Float = PEQ_SAMPLE_RATE,
): Float = bandResponseDb(
    hz = hz,
    band = EqBand(gainDb = gainDb, frequencyHz = centerHz, type = EqFilterType.PEAKING, q = q),
    effectiveQ = q,
    sampleRate = sampleRate,
)

internal fun bandResponseDb(
    hz: Float,
    band: EqBand,
    effectiveQ: Float,
    sampleRate: Float = PEQ_SAMPLE_RATE,
): Float {
    if (band.type.gainBased && abs(band.gainDb) < 1e-3f) return 0f
    val f0 = band.frequencyHz.coerceIn(EqBand.EQ_FREQ_MIN_HZ, EqBand.EQ_FREQ_MAX_HZ)
        .coerceAtMost(sampleRate / 2f - 1f)
    val q = effectiveQ.coerceIn(EqBand.EQ_Q_MIN, EqBand.EQ_Q_MAX)
    val w0 = 2f * PI.toFloat() * f0 / sampleRate
    val cosW0 = cos(w0)
    val sinW0 = sin(w0)
    val alpha = sinW0 / (2f * q)

    val b0: Float
    val b1: Float
    val b2: Float
    val a0: Float
    val a1: Float
    val a2: Float

    when (band.type) {
        EqFilterType.PEAKING -> {
            val a = 10f.pow(band.gainDb / 40f)
            b0 = 1f + alpha * a
            b1 = -2f * cosW0
            b2 = 1f - alpha * a
            a0 = 1f + alpha / a
            a1 = -2f * cosW0
            a2 = 1f - alpha / a
        }
        EqFilterType.LOW_SHELF -> {
            val a = 10f.pow(band.gainDb / 40f)
            val twoSqrtAAlpha = 2f * sqrt(a) * alpha
            b0 = a * ((a + 1f) - (a - 1f) * cosW0 + twoSqrtAAlpha)
            b1 = 2f * a * ((a - 1f) - (a + 1f) * cosW0)
            b2 = a * ((a + 1f) - (a - 1f) * cosW0 - twoSqrtAAlpha)
            a0 = (a + 1f) + (a - 1f) * cosW0 + twoSqrtAAlpha
            a1 = -2f * ((a - 1f) + (a + 1f) * cosW0)
            a2 = (a + 1f) + (a - 1f) * cosW0 - twoSqrtAAlpha
        }
        EqFilterType.HIGH_SHELF -> {
            val a = 10f.pow(band.gainDb / 40f)
            val twoSqrtAAlpha = 2f * sqrt(a) * alpha
            b0 = a * ((a + 1f) + (a - 1f) * cosW0 + twoSqrtAAlpha)
            b1 = -2f * a * ((a - 1f) + (a + 1f) * cosW0)
            b2 = a * ((a + 1f) + (a - 1f) * cosW0 - twoSqrtAAlpha)
            a0 = (a + 1f) - (a - 1f) * cosW0 + twoSqrtAAlpha
            a1 = 2f * ((a - 1f) - (a + 1f) * cosW0)
            a2 = (a + 1f) - (a - 1f) * cosW0 - twoSqrtAAlpha
        }
        EqFilterType.LOW_PASS -> {
            b0 = (1f - cosW0) / 2f
            b1 = 1f - cosW0
            b2 = (1f - cosW0) / 2f
            a0 = 1f + alpha
            a1 = -2f * cosW0
            a2 = 1f - alpha
        }
        EqFilterType.HIGH_PASS -> {
            b0 = (1f + cosW0) / 2f
            b1 = -(1f + cosW0)
            b2 = (1f + cosW0) / 2f
            a0 = 1f + alpha
            a1 = -2f * cosW0
            a2 = 1f - alpha
        }
        EqFilterType.NOTCH -> {
            b0 = 1f
            b1 = -2f * cosW0
            b2 = 1f
            a0 = 1f + alpha
            a1 = -2f * cosW0
            a2 = 1f - alpha
        }
    }

    val w = 2f * PI.toFloat() * hz / sampleRate
    val cosW = cos(w)
    val sinW = sin(w)
    val cos2W = cos(2f * w)
    val sin2W = sin(2f * w)

    val numRe = b0 + b1 * cosW + b2 * cos2W
    val numIm = -(b1 * sinW + b2 * sin2W)
    val denRe = a0 + a1 * cosW + a2 * cos2W
    val denIm = -(a1 * sinW + a2 * sin2W)
    val num = numRe * numRe + numIm * numIm
    val den = denRe * denRe + denIm * denIm
    if (den <= 1e-12f || num <= 1e-12f) return EqBand.EQ_GAIN_MIN_DB
    return 10f * log10(num / den)
}

internal fun peqResponseDb(bands: List<EqBand>, hz: Float): Float {
    val autoQs = computeAutoQs(bands)
    var sum = 0f
    bands.forEachIndexed { index, band ->
        sum += bandResponseDb(hz, band, band.q ?: autoQs[index])
    }
    return sum
}

internal fun samplePeqResponse(bands: List<EqBand>, count: Int): FloatArray {
    if (count <= 0) return FloatArray(0)
    val autoQs = computeAutoQs(bands)
    fun responseAt(hz: Float): Float {
        var sum = 0f
        bands.forEachIndexed { index, band ->
            sum += bandResponseDb(hz, band, band.q ?: autoQs[index])
        }
        return sum
    }
    if (count == 1) {
        return floatArrayOf(
            responseAt(sqrt(EqBand.EQ_FREQ_MIN_HZ * EqBand.EQ_FREQ_MAX_HZ)),
        )
    }
    val lo = log10(EqBand.EQ_FREQ_MIN_HZ)
    val hi = log10(EqBand.EQ_FREQ_MAX_HZ)
    return FloatArray(count) { index ->
        val t = index / (count - 1).toFloat()
        responseAt(10f.pow(lo + (hi - lo) * t))
    }
}

internal fun faderGainFromDrag(startGainDb: Float, accumulatedPx: Float, trackPx: Float): Float {
    if (trackPx <= 0f) return quantizeGainDb(startGainDb)
    val spanDb = EqBand.EQ_GAIN_MAX_DB - EqBand.EQ_GAIN_MIN_DB
    return quantizeGainDb(startGainDb - accumulatedPx / trackPx * spanDb)
}

internal fun faderGainAtY(y: Float, trackPx: Float): Float {
    if (trackPx <= 0f) return 0f
    val spanDb = EqBand.EQ_GAIN_MAX_DB - EqBand.EQ_GAIN_MIN_DB
    val ratio = 1f - (y / trackPx).coerceIn(0f, 1f)
    return quantizeGainDb(EqBand.EQ_GAIN_MIN_DB + ratio * spanDb)
}

internal fun quantizeGainDb(db: Float): Float {
    val clamped = db.coerceIn(EqBand.EQ_GAIN_MIN_DB, EqBand.EQ_GAIN_MAX_DB)
    return (clamped * 10f).roundToInt() / 10f
}

private fun formatHzNumber(hz: Float): String =
    if (hz >= 1000f) {
        val k = hz / 1000f
        if (abs(k - k.roundToInt()) < 0.05f) "${k.roundToInt()}" else round1(k)
    } else {
        "${hz.roundToInt()}"
    }

private fun formatHz(hz: Float): String =
    if (hz >= 1000f) "${formatHzNumber(hz)} kHz" else "${formatHzNumber(hz)} Hz"

private fun formatHzShort(hz: Float): String =
    if (hz >= 1000f) "${formatHzNumber(hz)}k" else formatHzNumber(hz)

private fun formatGain(db: Float): String {
    val tenths = (db * 10f).roundToInt()
    val sign = if (tenths > 0) "+" else ""
    return "$sign${round1(db)}"
}

private fun formatGainShort(db: Float): String {
    val rounded = db.roundToInt()
    return if (rounded > 0) "+$rounded" else "$rounded"
}

private fun round1(value: Float): String {
    val scaled = (value * 10f).roundToInt()
    val whole = scaled / 10
    val frac = abs(scaled % 10)
    return "$whole.$frac"
}

private fun balanceLabel(s: CpStrings, balance: Float): String {
    val percent = (abs(balance) * 100f).roundToInt()
    return when {
        percent < 1 -> s.audioEffect.balanceCenter
        balance < 0f -> "${s.audioEffect.balanceLeft} $percent%"
        else -> "${s.audioEffect.balanceRight} $percent%"
    }
}
