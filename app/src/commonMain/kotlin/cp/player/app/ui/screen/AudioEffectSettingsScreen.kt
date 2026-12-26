package cp.player.app.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.ShowChart
import androidx.compose.material.icons.filled.ViewQuilt
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import cp.player.app.AppModel
import cp.player.app.i18n.CpStrings
import cp.player.app.i18n.cpStrings
import cp.player.app.platform.isAndroidPlatform
import cp.player.app.presentation.navigation.AppRoute
import cp.player.app.ui.component.CpRouteScaffold
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.SettingsClickItem
import cp.player.app.ui.component.SettingsNote
import cp.player.app.ui.component.SettingsNoteEmphasis
import cp.player.app.ui.component.SettingsPage
import cp.player.app.ui.component.SettingsSwitchItem
import cp.player.app.ui.component.TopBarAction
import cp.player.app.ui.component.WavyArcSlider
import cp.player.app.ui.component.cpSwitchThumbContent
import cp.player.app.ui.navigation.LocalAppNavigator
import cp.player.app.ui.navigation.RoutePage
import cp.player.core.playback.AudioEffectConfig
import cp.player.core.playback.AudioEffectPreset
import cp.player.core.playback.AudioEffectSettings
import cp.player.core.playback.EqBand
import cp.player.core.playback.EqualizerConfig
import cp.player.core.playback.EqualizerViewMode
import cp.player.core.playback.LevelingConfig
import cp.player.core.playback.MixerConfig
import cp.player.core.playback.UserEqualizerPreset
import kotlin.math.abs
import kotlin.math.roundToInt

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
        // 能力位随当前播放引擎变化：切换引擎后必须重新读取，不能只在首次进入页面时记住一次。
        val enginePref by AppModel.audioEngineFlow.collectAsState()
        val capabilities = remember(enginePref) { AppModel.audioEffectCapabilities() }
        val supported = capabilities.supportsAny

        val persisted by AppModel.audioEffectFlow.collectAsState()
        val customPresets by AppModel.customPresetsFlow.collectAsState()
        val pinnedPresets by AppModel.pinnedPresetsFlow.collectAsState()
        val viewMode by AppModel.equalizerViewModeFlow.collectAsState()
        val widthMode by AppModel.equalizerWidthModeFlow.collectAsState()

        var draft by remember { mutableStateOf(persisted) }
        var isDraggingSpatial by remember { mutableStateOf(false) }
        val useStereoWidthArc = capabilities.supportsStereoWidth
        fun isSpatialActive(mixer: MixerConfig): Boolean = if (useStereoWidthArc) {
            abs(mixer.stereoWidth - MixerConfig.DEFAULT_STEREO_WIDTH) > 0.01f ||
                mixer.virtualizerStrength > 0.01f
        } else {
            mixer.virtualizerStrength > 0.01f
        }
        fun effectiveStereoWidth(mixer: MixerConfig): Float =
            if (abs(mixer.stereoWidth - MixerConfig.DEFAULT_STEREO_WIDTH) > 0.01f) {
                mixer.stereoWidth
            } else if (mixer.virtualizerStrength > 0.01f) {
                1f + mixer.virtualizerStrength * 0.5f
            } else {
                MixerConfig.DEFAULT_STEREO_WIDTH
            }
        var spatialSwitchOn by remember {
            mutableStateOf(isSpatialActive(persisted.mixer))
        }
        var lastNonZeroVirtualizer by remember {
            mutableStateOf(
                persisted.mixer.virtualizerStrength.takeIf { it > 0.01f }
                    ?: (MixerConfig.VIRTUALIZER_MAX * 0.5f),
            )
        }
        var lastNonDefaultStereoWidth by remember {
            mutableStateOf(
                effectiveStereoWidth(persisted.mixer)
                    .takeIf { abs(it - MixerConfig.DEFAULT_STEREO_WIDTH) > 0.01f }
                    ?: 1.35f,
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
                spatialSwitchOn = isSpatialActive(persisted.mixer)
            }
            if (persisted.mixer.virtualizerStrength > 0.01f) {
                lastNonZeroVirtualizer = persisted.mixer.virtualizerStrength
            }
            val effWidth = effectiveStereoWidth(persisted.mixer)
            if (abs(effWidth - MixerConfig.DEFAULT_STEREO_WIDTH) > 0.01f) {
                lastNonDefaultStereoWidth = effWidth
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
                    val initialized by AppModel.initialized.collectAsState()
                    val headroom = remember(draft, initialized) {
                        val rgDb = if (initialized) {
                            runCatching { AppModel.playback.activeReplayGainDb }.getOrDefault(0f)
                        } else {
                            0f
                        }
                        cp.player.core.playback.AudioHeadroomEstimator.estimate(draft, rgDb)
                    }
                    PreampGainCard(
                        s = s,
                        preampDb = draft.preampDb,
                        headroom = headroom,
                        onValueChange = { db ->
                            draft = draft.copy(preampDb = quantizePreampDb(db))
                        },
                        onValueChangeFinished = { commit(draft) },
                        onApplyRecommended = { recDb ->
                            commit(draft.copy(preampDb = quantizePreampDb(recDb)))
                        },
                        onReset = { commit(draft.copy(preampDb = 0f)) },
                    )
                }

                if (capabilities.supportsBalance ||
                    capabilities.supportsVirtualizer ||
                    capabilities.supportsStereoWidth ||
                    capabilities.supportsLeveling
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        // 空间感（立体声宽度）与响度均衡放在同一行，等宽等高对齐。
                        if (capabilities.supportsVirtualizer ||
                            capabilities.supportsStereoWidth ||
                            capabilities.supportsLeveling
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(IntrinsicSize.Max),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                if (capabilities.supportsStereoWidth) {
                                    val mixer = draft.mixer
                                    val displayWidth = effectiveStereoWidth(mixer)
                                    EffectArcCard(
                                        title = s.audioEffect.stereoWidthTitle,
                                        subtitle = s.audioEffect.stereoWidthNote,
                                        value = displayWidth,
                                        valueRange = MixerConfig.STEREO_WIDTH_MIN..MixerConfig.STEREO_WIDTH_MAX,
                                        enabled = spatialSwitchOn,
                                        onEnabledChange = { on ->
                                            isDraggingSpatial = false
                                            spatialSwitchOn = on
                                            val current = draft.mixer
                                            if (on) {
                                                val restored = effectiveStereoWidth(current)
                                                    .takeIf { abs(it - MixerConfig.DEFAULT_STEREO_WIDTH) > 0.01f }
                                                    ?: lastNonDefaultStereoWidth
                                                commit(
                                                    draft.copy(
                                                        mixer = current.copy(
                                                            stereoWidth = restored,
                                                            virtualizerStrength = 0f,
                                                        ),
                                                    ),
                                                )
                                            } else {
                                                val currentEff = effectiveStereoWidth(current)
                                                if (abs(currentEff - MixerConfig.DEFAULT_STEREO_WIDTH) > 0.01f) {
                                                    lastNonDefaultStereoWidth = currentEff
                                                }
                                                commit(
                                                    draft.copy(
                                                        mixer = current.copy(
                                                            stereoWidth = MixerConfig.DEFAULT_STEREO_WIDTH,
                                                            virtualizerStrength = 0f,
                                                        ),
                                                    ),
                                                )
                                            }
                                        },
                                        onValueChange = { rawWidth ->
                                            isDraggingSpatial = true
                                            val snapped = (rawWidth * 20f).roundToInt() / 20f
                                            if (abs(snapped - MixerConfig.DEFAULT_STEREO_WIDTH) > 0.01f) {
                                                lastNonDefaultStereoWidth = snapped
                                            }
                                            draft = draft.copy(
                                                mixer = draft.mixer.copy(
                                                    stereoWidth = snapped,
                                                    virtualizerStrength = 0f,
                                                ),
                                            )
                                        },
                                        onValueChangeFinished = {
                                            isDraggingSpatial = false
                                            val finalWidth = draft.mixer.stereoWidth
                                            val snapped = if (abs(finalWidth - MixerConfig.DEFAULT_STEREO_WIDTH) < 0.02f) {
                                                spatialSwitchOn = false
                                                MixerConfig.DEFAULT_STEREO_WIDTH
                                            } else {
                                                lastNonDefaultStereoWidth = finalWidth
                                                finalWidth
                                            }
                                            commit(
                                                draft.copy(
                                                    mixer = draft.mixer.copy(
                                                        stereoWidth = snapped,
                                                        virtualizerStrength = 0f,
                                                    ),
                                                ),
                                            )
                                        },
                                        valueLabel = s.audioEffect.percentLabel(
                                            (displayWidth * 100f).roundToInt(),
                                        ),
                                        modifier = Modifier.weight(1f).fillMaxHeight(),
                                    )
                                } else if (capabilities.supportsVirtualizer) {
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

                if (supported) {
                    AudioEffectExtraSections(
                        s = s,
                        capabilities = capabilities,
                        draft = draft,
                        onDraftChange = { draft = it },
                        onCommit = ::commit,
                    )
                    SettingsNote(s.audioEffect.levelingNote)
                }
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

// 预设页签/弹层见 AudioEffectPresetDialogs.kt，均衡器视图见 AudioEffectEqViews.kt
// ===== 效果弧卡 =====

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
    headroom: cp.player.core.playback.HeadroomEstimate = cp.player.core.playback.HeadroomEstimate.SAFE,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    onApplyRecommended: (Float) -> Unit = {},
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
        if (headroom.clippingRisk) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                CpText(
                    text = s.engine.signalPathPeakWarning(
                        formatGain(headroom.estimatedPeakDb),
                        formatGain(headroom.recommendedPreampDb),
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { onApplyRecommended(headroom.recommendedPreampDb) }) {
                    CpText(s.engine.preampAutoSafeAction(formatGain(headroom.recommendedPreampDb)))
                }
            }
        } else if (headroom.maxEqBoostDb > 0.2f) {
            CpText(
                text = s.engine.preampHeadroomOk(formatGain(headroom.maxEqBoostDb)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

// PEQ 参数微调区见 AudioEffectPeqEditor.kt，数学/响应计算见 AudioEffectEqMath.kt

private fun balanceLabel(s: CpStrings, balance: Float): String {
    val percent = (abs(balance) * 100f).roundToInt()
    return when {
        percent < 1 -> s.audioEffect.balanceCenter
        balance < 0f -> "${s.audioEffect.balanceLeft} $percent%"
        else -> "${s.audioEffect.balanceRight} $percent%"
    }
}
