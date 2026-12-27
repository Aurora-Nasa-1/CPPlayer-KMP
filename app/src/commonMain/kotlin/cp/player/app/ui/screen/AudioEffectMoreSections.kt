package cp.player.app.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cp.player.app.i18n.CpStrings
import cp.player.app.platform.rememberAudioIrPicker
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.SettingsClickItem
import cp.player.app.ui.component.SettingsDropdownItem
import cp.player.app.ui.component.SettingsDynamicSection
import cp.player.app.ui.component.SettingsNote
import cp.player.app.ui.component.SettingsSegmentedItem
import cp.player.app.ui.component.SettingsSliderItem
import cp.player.app.ui.component.SettingsSwitchItem
import cp.player.core.playback.AudioEffectCapabilities
import cp.player.core.playback.AudioEffectConfig
import cp.player.core.playback.CompressorConfig
import cp.player.core.playback.ConvolverConfig
import cp.player.core.playback.EnhancementConfig
import cp.player.core.playback.LimiterConfig
import cp.player.core.playback.MoogLadderMode
import cp.player.core.playback.ReverbPreset
import cp.player.core.playback.SpatialEffectsConfig
import cp.player.core.playback.SpeakerOutputMode
import cp.player.core.playback.StemEmphasisMode
import cp.player.core.playback.ToneConfig
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 扩展音效控制区块（音色 / 混音拓展 / 专业动态 / 空间环绕 / 进阶音色塑形）。
 *
 * 每个控件严格由 [capabilities] 门控：仅展示当前播放引擎真实执行的效果，不渲染无效控件。
 */
@Composable
internal fun AudioEffectExtraSections(
    s: CpStrings,
    capabilities: AudioEffectCapabilities,
    draft: AudioEffectConfig,
    onDraftChange: (AudioEffectConfig) -> Unit,
    onCommit: (AudioEffectConfig) -> Unit,
) {
    if (capabilities.supportsReverb || capabilities.supportsMonoOutput) {
        MixerExtraSection(
            s = s,
            capabilities = capabilities,
            draft = draft,
            onCommit = onCommit,
        )
    }

    if (capabilities.supportsTone) {
        ToneSection(
            s = s,
            draft = draft,
            onDraftChange = onDraftChange,
            onCommit = onCommit,
        )
    }

    if (capabilities.supportsCompressor || capabilities.supportsLimiter) {
        DynamicsSection(
            s = s,
            capabilities = capabilities,
            draft = draft,
            onDraftChange = onDraftChange,
            onCommit = onCommit,
        )
    }

    if (capabilities.supportsSurround360 ||
        capabilities.supportsPanoramic360 ||
        capabilities.supportsCrossfeed ||
        capabilities.supportsMonoBass ||
        capabilities.supportsUpmixer
    ) {
        SpatialEnhancementSection(
            s = s,
            capabilities = capabilities,
            draft = draft,
            onDraftChange = onDraftChange,
            onCommit = onCommit,
        )
    }

    if (capabilities.supportsConvolver) {
        ConvolverSection(
            s = s,
            draft = draft,
            onDraftChange = onDraftChange,
            onCommit = onCommit,
        )
    }

    if (capabilities.supportsLoudnessContour ||
        capabilities.supportsDynamicEq ||
        capabilities.supportsMoogLadder ||
        capabilities.supportsSpeakerEnhancement ||
        capabilities.supportsStemEmphasis
    ) {
        EnhancementSection(
            s = s,
            capabilities = capabilities,
            draft = draft,
            onDraftChange = onDraftChange,
            onCommit = onCommit,
        )
    }
}

@Composable
private fun MixerExtraSection(
    s: CpStrings,
    capabilities: AudioEffectCapabilities,
    draft: AudioEffectConfig,
    onCommit: (AudioEffectConfig) -> Unit,
) {
    val mixer = draft.mixer
    SettingsDynamicSection(title = s.audioEffect.sectionMixer) {
        if (capabilities.supportsReverb) {
            val presets = ReverbPreset.entries
            val labels = presets.map { reverbPresetName(s, it) }
            val selectedIndex = presets.indexOf(mixer.reverbPreset).coerceAtLeast(0)
            item { index, total ->
                SettingsDropdownItem(
                    title = s.audioEffect.reverbTitle,
                    subtitle = "${labels[selectedIndex]} · ${s.audioEffect.reverbNote}",
                    options = labels,
                    selectedIndex = selectedIndex,
                    onSelect = { chosen ->
                        val nextPreset = presets.getOrElse(chosen) { ReverbPreset.OFF }
                        onCommit(draft.copy(mixer = mixer.copy(reverbPreset = nextPreset)))
                    },
                    index = index,
                    total = total,
                )
            }
        }

        if (capabilities.supportsMonoOutput) {
            item { index, total ->
                SettingsSwitchItem(
                    title = s.audioEffect.monoOutputTitle,
                    subtitle = s.audioEffect.monoOutputNote,
                    checked = mixer.monoOutput,
                    onCheckedChange = { checked ->
                        onCommit(draft.copy(mixer = mixer.copy(monoOutput = checked)))
                    },
                    index = index,
                    total = total,
                )
            }
        }
    }
}

@Composable
private fun ToneSection(
    s: CpStrings,
    draft: AudioEffectConfig,
    onDraftChange: (AudioEffectConfig) -> Unit,
    onCommit: (AudioEffectConfig) -> Unit,
) {
    val tone = draft.tone
    SettingsDynamicSection(title = s.audioEffect.sectionTone) {
        item { index, total ->
            SettingsSliderItem(
                title = s.audioEffect.toneBassTitle,
                value = tone.bassGainDb,
                onValueChange = { raw ->
                    onDraftChange(draft.copy(tone = draft.tone.copy(bassGainDb = quantizeHalfDb(raw))))
                },
                onValueChangeFinished = { onCommit(draft) },
                valueRange = ToneConfig.GAIN_MIN_DB..ToneConfig.GAIN_MAX_DB,
                valueLabel = formatSignedDb(tone.bassGainDb),
                index = index,
                total = total,
            )
        }
        item { index, total ->
            SettingsSliderItem(
                title = s.audioEffect.toneTrebleTitle,
                value = tone.trebleGainDb,
                onValueChange = { raw ->
                    onDraftChange(draft.copy(tone = draft.tone.copy(trebleGainDb = quantizeHalfDb(raw))))
                },
                onValueChangeFinished = { onCommit(draft) },
                valueRange = ToneConfig.GAIN_MIN_DB..ToneConfig.GAIN_MAX_DB,
                valueLabel = formatSignedDb(tone.trebleGainDb),
                index = index,
                total = total,
            )
        }
    }
    if (tone.anyActive) {
        SectionResetRow(label = s.audioEffect.resetSectionAction) {
            onCommit(draft.copy(tone = ToneConfig()))
        }
    }
    SettingsNote(s.audioEffect.toneNote)
}

@Composable
private fun DynamicsSection(
    s: CpStrings,
    capabilities: AudioEffectCapabilities,
    draft: AudioEffectConfig,
    onDraftChange: (AudioEffectConfig) -> Unit,
    onCommit: (AudioEffectConfig) -> Unit,
) {
    val comp = draft.compressor
    val limiter = draft.limiter
    SettingsDynamicSection(title = s.audioEffect.sectionDynamics) {
        if (capabilities.supportsCompressor) {
            item { index, total ->
                SettingsSwitchItem(
                    title = s.audioEffect.compressorEnabled,
                    subtitle = s.audioEffect.compressorEnabledNote,
                    checked = comp.enabled,
                    onCheckedChange = { checked ->
                        onCommit(draft.copy(compressor = comp.copy(enabled = checked)))
                    },
                    index = index,
                    total = total,
                )
            }
            if (comp.enabled) {
                item { index, total ->
                    SettingsSliderItem(
                        title = s.audioEffect.compressorThreshold,
                        value = comp.thresholdDb,
                        onValueChange = { v ->
                            onDraftChange(draft.copy(compressor = draft.compressor.copy(thresholdDb = v.roundToInt().toFloat())))
                        },
                        onValueChangeFinished = { onCommit(draft) },
                        valueRange = CompressorConfig.THRESHOLD_MIN_DB..CompressorConfig.THRESHOLD_MAX_DB,
                        valueLabel = "${comp.thresholdDb.roundToInt()} dB",
                        index = index,
                        total = total,
                    )
                }
                item { index, total ->
                    SettingsSliderItem(
                        title = s.audioEffect.compressorRatio,
                        value = comp.ratio,
                        onValueChange = { v ->
                            onDraftChange(draft.copy(compressor = draft.compressor.copy(ratio = quantizeHalfStep(v))))
                        },
                        onValueChangeFinished = { onCommit(draft) },
                        valueRange = CompressorConfig.RATIO_MIN..CompressorConfig.RATIO_MAX,
                        valueLabel = "${formatOneDecimal(comp.ratio)}:1",
                        index = index,
                        total = total,
                    )
                }
                item { index, total ->
                    SettingsSliderItem(
                        title = s.audioEffect.compressorAttack,
                        value = comp.attackMs,
                        onValueChange = { v ->
                            onDraftChange(draft.copy(compressor = draft.compressor.copy(attackMs = v.roundToInt().toFloat())))
                        },
                        onValueChangeFinished = { onCommit(draft) },
                        valueRange = CompressorConfig.ATTACK_MIN_MS..CompressorConfig.ATTACK_MAX_MS,
                        valueLabel = "${comp.attackMs.roundToInt()} ms",
                        index = index,
                        total = total,
                    )
                }
                item { index, total ->
                    SettingsSliderItem(
                        title = s.audioEffect.compressorRelease,
                        value = comp.releaseMs,
                        onValueChange = { v ->
                            onDraftChange(draft.copy(compressor = draft.compressor.copy(releaseMs = (v / 5f).roundToInt() * 5f)))
                        },
                        onValueChangeFinished = { onCommit(draft) },
                        valueRange = CompressorConfig.RELEASE_MIN_MS..CompressorConfig.RELEASE_MAX_MS,
                        valueLabel = "${comp.releaseMs.roundToInt()} ms",
                        index = index,
                        total = total,
                    )
                }
                item { index, total ->
                    SettingsSliderItem(
                        title = s.audioEffect.compressorMakeup,
                        value = comp.makeupGainDb,
                        onValueChange = { v ->
                            onDraftChange(draft.copy(compressor = draft.compressor.copy(makeupGainDb = quantizeHalfDb(v))))
                        },
                        onValueChangeFinished = { onCommit(draft) },
                        valueRange = CompressorConfig.MAKEUP_MIN_DB..CompressorConfig.MAKEUP_MAX_DB,
                        valueLabel = formatSignedDb(comp.makeupGainDb),
                        index = index,
                        total = total,
                    )
                }
            }
        }

        if (capabilities.supportsLimiter) {
            item { index, total ->
                SettingsSwitchItem(
                    title = s.audioEffect.limiterEnabled,
                    subtitle = s.audioEffect.limiterEnabledNote,
                    checked = limiter.enabled,
                    onCheckedChange = { checked ->
                        onCommit(draft.copy(limiter = limiter.copy(enabled = checked)))
                    },
                    index = index,
                    total = total,
                )
            }
            if (limiter.enabled) {
                item { index, total ->
                    SettingsSliderItem(
                        title = s.audioEffect.limiterCeiling,
                        value = limiter.ceilingDb,
                        onValueChange = { v ->
                            val quantized = (v * 10f).roundToInt() / 10f
                            onDraftChange(draft.copy(limiter = draft.limiter.copy(ceilingDb = quantized)))
                        },
                        onValueChangeFinished = { onCommit(draft) },
                        valueRange = LimiterConfig.CEILING_MIN_DB..LimiterConfig.CEILING_MAX_DB,
                        valueLabel = "${formatOneDecimal(limiter.ceilingDb)} dB",
                        index = index,
                        total = total,
                    )
                }
                item { index, total ->
                    SettingsSliderItem(
                        title = s.audioEffect.limiterRelease,
                        value = limiter.releaseMs,
                        onValueChange = { v ->
                            onDraftChange(draft.copy(limiter = draft.limiter.copy(releaseMs = (v / 5f).roundToInt() * 5f)))
                        },
                        onValueChangeFinished = { onCommit(draft) },
                        valueRange = LimiterConfig.RELEASE_MIN_MS..LimiterConfig.RELEASE_MAX_MS,
                        valueLabel = "${limiter.releaseMs.roundToInt()} ms",
                        index = index,
                        total = total,
                    )
                }
            }
        }
    }
    if (comp != CompressorConfig() || limiter != LimiterConfig()) {
        SectionResetRow(label = s.audioEffect.resetSectionAction) {
            onCommit(draft.copy(compressor = CompressorConfig(), limiter = LimiterConfig()))
        }
    }
}

@Composable
private fun SpatialEnhancementSection(
    s: CpStrings,
    capabilities: AudioEffectCapabilities,
    draft: AudioEffectConfig,
    onDraftChange: (AudioEffectConfig) -> Unit,
    onCommit: (AudioEffectConfig) -> Unit,
) {
    val spatial = draft.spatial
    SettingsDynamicSection(title = s.audioEffect.sectionSpatialEnhancement) {
        if (capabilities.supportsSurround360) {
            item { index, total ->
                SettingsSwitchItem(
                    title = s.audioEffect.surround360Enabled,
                    subtitle = s.audioEffect.surround360Note,
                    checked = spatial.surround360Enabled,
                    onCheckedChange = { checked ->
                        onCommit(draft.copy(spatial = spatial.copy(surround360Enabled = checked)))
                    },
                    index = index,
                    total = total,
                )
            }
            if (spatial.surround360Enabled) {
                item { index, total ->
                    SettingsSliderItem(
                        title = s.audioEffect.surround360Intensity,
                        value = spatial.surround360Intensity,
                        onValueChange = { v ->
                            onDraftChange(draft.copy(spatial = draft.spatial.copy(surround360Intensity = v.roundToInt().toFloat())))
                        },
                        onValueChangeFinished = { onCommit(draft) },
                        valueRange = SpatialEffectsConfig.INTENSITY_MIN..SpatialEffectsConfig.INTENSITY_MAX,
                        valueLabel = "${spatial.surround360Intensity.roundToInt()}%",
                        index = index,
                        total = total,
                    )
                }
                item { index, total ->
                    SettingsSliderItem(
                        title = s.audioEffect.surround360Rotation,
                        value = spatial.surround360RotationSpeed,
                        onValueChange = { v ->
                            onDraftChange(draft.copy(spatial = draft.spatial.copy(surround360RotationSpeed = v.roundToInt().toFloat())))
                        },
                        onValueChangeFinished = { onCommit(draft) },
                        valueRange = SpatialEffectsConfig.ROTATION_MIN_DEG_S..SpatialEffectsConfig.ROTATION_MAX_DEG_S,
                        valueLabel = "${spatial.surround360RotationSpeed.roundToInt()}°/s",
                        index = index,
                        total = total,
                    )
                }
            }
        }

        if (capabilities.supportsPanoramic360) {
            item { index, total ->
                SettingsSwitchItem(
                    title = s.audioEffect.panoramic360Enabled,
                    subtitle = s.audioEffect.panoramic360Note,
                    checked = spatial.panoramic360Enabled,
                    onCheckedChange = { checked ->
                        onCommit(draft.copy(spatial = spatial.copy(panoramic360Enabled = checked)))
                    },
                    index = index,
                    total = total,
                )
            }
            if (spatial.panoramic360Enabled) {
                item { index, total ->
                    SettingsSliderItem(
                        title = s.audioEffect.panoramic360Intensity,
                        value = spatial.panoramic360Intensity,
                        onValueChange = { v ->
                            onDraftChange(draft.copy(spatial = draft.spatial.copy(panoramic360Intensity = v.roundToInt().toFloat())))
                        },
                        onValueChangeFinished = { onCommit(draft) },
                        valueRange = SpatialEffectsConfig.INTENSITY_MIN..SpatialEffectsConfig.INTENSITY_MAX,
                        valueLabel = "${spatial.panoramic360Intensity.roundToInt()}%",
                        index = index,
                        total = total,
                    )
                }
                item { index, total ->
                    SettingsSliderItem(
                        title = s.audioEffect.panoramic360Azimuth,
                        value = spatial.panoramic360AzimuthDegrees,
                        onValueChange = { v ->
                            onDraftChange(draft.copy(spatial = draft.spatial.copy(panoramic360AzimuthDegrees = v.roundToInt().toFloat())))
                        },
                        onValueChangeFinished = { onCommit(draft) },
                        valueRange = SpatialEffectsConfig.AZIMUTH_MIN_DEG..SpatialEffectsConfig.AZIMUTH_MAX_DEG,
                        valueLabel = "${spatial.panoramic360AzimuthDegrees.roundToInt()}°",
                        index = index,
                        total = total,
                    )
                }
                item { index, total ->
                    SettingsSliderItem(
                        title = s.audioEffect.panoramic360Elevation,
                        value = spatial.panoramic360ElevationDegrees,
                        onValueChange = { v ->
                            onDraftChange(draft.copy(spatial = draft.spatial.copy(panoramic360ElevationDegrees = v.roundToInt().toFloat())))
                        },
                        onValueChangeFinished = { onCommit(draft) },
                        valueRange = SpatialEffectsConfig.ELEVATION_MIN_DEG..SpatialEffectsConfig.ELEVATION_MAX_DEG,
                        valueLabel = "${spatial.panoramic360ElevationDegrees.roundToInt()}°",
                        index = index,
                        total = total,
                    )
                }
            }
        }

        if (capabilities.supportsCrossfeed) {
            item { index, total ->
                SettingsSwitchItem(
                    title = s.audioEffect.crossfeedEnabled,
                    subtitle = s.audioEffect.crossfeedNote,
                    checked = spatial.crossfeedEnabled,
                    onCheckedChange = { checked ->
                        onCommit(draft.copy(spatial = spatial.copy(crossfeedEnabled = checked)))
                    },
                    index = index,
                    total = total,
                )
            }
            if (spatial.crossfeedEnabled) {
                item { index, total ->
                    SettingsSliderItem(
                        title = s.audioEffect.crossfeedLowCut,
                        value = spatial.crossfeedLowCutHz,
                        onValueChange = { v ->
                            val hz = ((v / 10f).roundToInt() * 10f)
                            onDraftChange(draft.copy(spatial = draft.spatial.copy(crossfeedLowCutHz = hz)))
                        },
                        onValueChangeFinished = { onCommit(draft) },
                        valueRange = SpatialEffectsConfig.CROSSFEED_LOW_CUT_MIN_HZ..SpatialEffectsConfig.CROSSFEED_LOW_CUT_MAX_HZ,
                        valueLabel = "${spatial.crossfeedLowCutHz.roundToInt()} Hz",
                        index = index,
                        total = total,
                    )
                }
                item { index, total ->
                    SettingsSliderItem(
                        title = s.audioEffect.crossfeedHighCut,
                        value = spatial.crossfeedHighCutHz,
                        onValueChange = { v ->
                            val hz = ((v / 50f).roundToInt() * 50f)
                            onDraftChange(draft.copy(spatial = draft.spatial.copy(crossfeedHighCutHz = hz)))
                        },
                        onValueChangeFinished = { onCommit(draft) },
                        valueRange = SpatialEffectsConfig.CROSSFEED_HIGH_CUT_MIN_HZ..SpatialEffectsConfig.CROSSFEED_HIGH_CUT_MAX_HZ,
                        valueLabel = "${spatial.crossfeedHighCutHz.roundToInt()} Hz",
                        index = index,
                        total = total,
                    )
                }
                item { index, total ->
                    SettingsSliderItem(
                        title = s.audioEffect.crossfeedAttenuation,
                        value = spatial.crossfeedAttenuationDb,
                        onValueChange = { v ->
                            onDraftChange(draft.copy(spatial = draft.spatial.copy(crossfeedAttenuationDb = quantizeHalfStep(v))))
                        },
                        onValueChangeFinished = { onCommit(draft) },
                        valueRange = SpatialEffectsConfig.CROSSFEED_ATTENUATION_MIN_DB..SpatialEffectsConfig.CROSSFEED_ATTENUATION_MAX_DB,
                        valueLabel = "${formatOneDecimal(spatial.crossfeedAttenuationDb)} dB",
                        index = index,
                        total = total,
                    )
                }
            }
        }

        if (capabilities.supportsMonoBass) {
            item { index, total ->
                SettingsSwitchItem(
                    title = s.audioEffect.monoBassEnabled,
                    subtitle = s.audioEffect.monoBassNote,
                    checked = spatial.monoBassEnabled,
                    onCheckedChange = { checked ->
                        onCommit(draft.copy(spatial = spatial.copy(monoBassEnabled = checked)))
                    },
                    index = index,
                    total = total,
                )
            }
            if (spatial.monoBassEnabled) {
                item { index, total ->
                    SettingsSliderItem(
                        title = s.audioEffect.monoBassCrossover,
                        value = spatial.monoBassCrossoverHz,
                        onValueChange = { v ->
                            val hz = ((v / 5f).roundToInt() * 5f)
                            onDraftChange(draft.copy(spatial = draft.spatial.copy(monoBassCrossoverHz = hz)))
                        },
                        onValueChangeFinished = { onCommit(draft) },
                        valueRange = SpatialEffectsConfig.MONO_BASS_CROSSOVER_MIN_HZ..SpatialEffectsConfig.MONO_BASS_CROSSOVER_MAX_HZ,
                        valueLabel = "${spatial.monoBassCrossoverHz.roundToInt()} Hz",
                        index = index,
                        total = total,
                    )
                }
                item { index, total ->
                    SettingsSliderItem(
                        title = s.audioEffect.monoBassAmount,
                        value = spatial.monoBassAmount,
                        onValueChange = { v ->
                            onDraftChange(draft.copy(spatial = draft.spatial.copy(monoBassAmount = v.roundToInt().toFloat())))
                        },
                        onValueChangeFinished = { onCommit(draft) },
                        valueRange = SpatialEffectsConfig.MONO_BASS_AMOUNT_MIN..SpatialEffectsConfig.MONO_BASS_AMOUNT_MAX,
                        valueLabel = "${spatial.monoBassAmount.roundToInt()}%",
                        index = index,
                        total = total,
                    )
                }
            }
        }

        if (capabilities.supportsUpmixer) {
            item { index, total ->
                SettingsSwitchItem(
                    title = s.audioEffect.upmixerEnabled,
                    subtitle = s.audioEffect.upmixerNote,
                    checked = spatial.upmixerEnabled,
                    onCheckedChange = { checked ->
                        onCommit(draft.copy(spatial = spatial.copy(upmixerEnabled = checked)))
                    },
                    index = index,
                    total = total,
                )
            }
            if (spatial.upmixerEnabled) {
                item { index, total ->
                    SettingsSegmentedItem(
                        title = s.audioEffect.upmixerLayout,
                        options = listOf("3.0", "5.1", "7.1", "9.1"),
                        selectedIndex = spatial.upmixerLayout.coerceIn(0, 3),
                        onSelect = { chosen ->
                            onCommit(draft.copy(spatial = spatial.copy(upmixerLayout = chosen)))
                        },
                        index = index,
                        total = total,
                    )
                }
                item { index, total ->
                    SettingsSliderItem(
                        title = s.audioEffect.upmixerStretch,
                        value = spatial.upmixerStretch,
                        onValueChange = { v ->
                            onDraftChange(draft.copy(spatial = draft.spatial.copy(upmixerStretch = v.roundToInt().toFloat())))
                        },
                        onValueChangeFinished = { onCommit(draft) },
                        valueRange = SpatialEffectsConfig.UPMIXER_STRETCH_MIN..SpatialEffectsConfig.UPMIXER_STRETCH_MAX,
                        valueLabel = "${spatial.upmixerStretch.roundToInt()}%",
                        index = index,
                        total = total,
                    )
                }
                item { index, total ->
                    SettingsSegmentedItem(
                        title = s.audioEffect.upmixerQuality,
                        options = listOf("10ms", "21ms", "41ms", "83ms"),
                        selectedIndex = spatial.upmixerQuality.coerceIn(0, 3),
                        onSelect = { chosen ->
                            onCommit(draft.copy(spatial = spatial.copy(upmixerQuality = chosen)))
                        },
                        index = index,
                        total = total,
                    )
                }
                item { index, total ->
                    SettingsSliderItem(
                        title = s.audioEffect.upmixerMix,
                        value = spatial.upmixerMix,
                        onValueChange = { v ->
                            onDraftChange(draft.copy(spatial = draft.spatial.copy(upmixerMix = v.roundToInt().toFloat())))
                        },
                        onValueChangeFinished = { onCommit(draft) },
                        valueRange = SpatialEffectsConfig.UPMIXER_MIX_MIN..SpatialEffectsConfig.UPMIXER_MIX_MAX,
                        valueLabel = "${spatial.upmixerMix.roundToInt()}%",
                        index = index,
                        total = total,
                    )
                }
            }
        }
    }
    if (spatial != SpatialEffectsConfig()) {
        SectionResetRow(label = s.audioEffect.resetSectionAction) {
            onCommit(draft.copy(spatial = SpatialEffectsConfig()))
        }
    }
}

@Composable
private fun ConvolverSection(
    s: CpStrings,
    draft: AudioEffectConfig,
    onDraftChange: (AudioEffectConfig) -> Unit,
    onCommit: (AudioEffectConfig) -> Unit,
) {
    val convolver = draft.convolver
    val pickIr = rememberAudioIrPicker { pickedPath ->
        if (!pickedPath.isNullOrBlank()) {
            onCommit(
                draft.copy(
                    convolver = draft.convolver.copy(
                        irPath = pickedPath,
                        enabled = true,
                    ),
                ),
            )
        }
    }
    val fileLabel = convolver.irPath
        .trim()
        .takeIf { it.isNotEmpty() }
        ?.substringAfterLast('/')
        ?.substringAfterLast('\\')
        ?: s.audioEffect.convolverIrNone

    SettingsDynamicSection(title = s.audioEffect.sectionConvolver) {
        item { index, total ->
            SettingsSwitchItem(
                title = s.audioEffect.convolverEnabled,
                subtitle = s.audioEffect.convolverNote,
                checked = convolver.enabled,
                onCheckedChange = { checked ->
                    onCommit(draft.copy(convolver = convolver.copy(enabled = checked)))
                },
                index = index,
                total = total,
            )
        }
        item { index, total ->
            SettingsClickItem(
                title = s.audioEffect.convolverIrFile,
                subtitle = fileLabel,
                subtitleMaxLines = 2,
                trailingContent = {
                    if (convolver.irPath.isNotBlank()) {
                        TextButton(
                            onClick = {
                                onCommit(
                                    draft.copy(
                                        convolver = convolver.copy(
                                            irPath = "",
                                            enabled = false,
                                        ),
                                    ),
                                )
                            },
                        ) {
                            CpText(s.audioEffect.convolverClearIr)
                        }
                    } else {
                        TextButton(onClick = pickIr) {
                            CpText(s.audioEffect.convolverLoadIr)
                        }
                    }
                },
                onClick = pickIr,
                index = index,
                total = total,
            )
        }
        if (convolver.enabled) {
            item { index, total ->
                SettingsSliderItem(
                    title = s.audioEffect.convolverMix,
                    value = convolver.mix,
                    onValueChange = { v ->
                        onDraftChange(
                            draft.copy(convolver = draft.convolver.copy(mix = v.roundToInt().toFloat())),
                        )
                    },
                    onValueChangeFinished = { onCommit(draft) },
                    valueRange = ConvolverConfig.MIX_MIN..ConvolverConfig.MIX_MAX,
                    valueLabel = "${convolver.mix.roundToInt()}%",
                    index = index,
                    total = total,
                )
            }
            item { index, total ->
                SettingsSliderItem(
                    title = s.audioEffect.convolverGain,
                    value = convolver.gainDb,
                    onValueChange = { v ->
                        onDraftChange(
                            draft.copy(convolver = draft.convolver.copy(gainDb = quantizeHalfDb(v))),
                        )
                    },
                    onValueChangeFinished = { onCommit(draft) },
                    valueRange = ConvolverConfig.GAIN_MIN_DB..ConvolverConfig.GAIN_MAX_DB,
                    valueLabel = formatSignedDb(convolver.gainDb),
                    index = index,
                    total = total,
                )
            }
            item { index, total ->
                SettingsSwitchItem(
                    title = s.audioEffect.convolverNormalize,
                    subtitle = s.audioEffect.convolverNormalizeNote,
                    checked = convolver.normalize,
                    onCheckedChange = { checked ->
                        onCommit(draft.copy(convolver = convolver.copy(normalize = checked)))
                    },
                    index = index,
                    total = total,
                )
            }
        }
    }
    if (convolver != ConvolverConfig()) {
        SectionResetRow(label = s.audioEffect.resetSectionAction) {
            onCommit(draft.copy(convolver = ConvolverConfig()))
        }
    }
}

@Composable
private fun EnhancementSection(
    s: CpStrings,
    capabilities: AudioEffectCapabilities,
    draft: AudioEffectConfig,
    onDraftChange: (AudioEffectConfig) -> Unit,
    onCommit: (AudioEffectConfig) -> Unit,
) {
    val enh = draft.enhancement
    SettingsDynamicSection(title = s.audioEffect.sectionEnhancement) {
        if (capabilities.supportsLoudnessContour) {
            item { index, total ->
                SettingsSwitchItem(
                    title = s.audioEffect.loudnessContourEnabled,
                    subtitle = s.audioEffect.loudnessContourNote,
                    checked = enh.loudnessContourEnabled,
                    onCheckedChange = { checked ->
                        onCommit(draft.copy(enhancement = enh.copy(loudnessContourEnabled = checked)))
                    },
                    index = index,
                    total = total,
                )
            }
            if (enh.loudnessContourEnabled) {
                item { index, total ->
                    SettingsSliderItem(
                        title = s.audioEffect.loudnessContourPercent,
                        value = enh.loudnessContourPercent,
                        onValueChange = { v ->
                            onDraftChange(draft.copy(enhancement = draft.enhancement.copy(loudnessContourPercent = v.roundToInt().toFloat())))
                        },
                        onValueChangeFinished = { onCommit(draft) },
                        valueRange = EnhancementConfig.PERCENT_MIN..EnhancementConfig.PERCENT_MAX,
                        valueLabel = "${enh.loudnessContourPercent.roundToInt()}%",
                        index = index,
                        total = total,
                    )
                }
                item { index, total ->
                    SettingsSwitchItem(
                        title = s.audioEffect.loudnessContourDynamic,
                        subtitle = s.audioEffect.loudnessContourDynamicNote,
                        checked = enh.loudnessContourDynamic,
                        onCheckedChange = { checked ->
                            onCommit(draft.copy(enhancement = enh.copy(loudnessContourDynamic = checked)))
                        },
                        index = index,
                        total = total,
                    )
                }
                item { index, total ->
                    SettingsSwitchItem(
                        title = s.audioEffect.loudnessContourFadeAware,
                        subtitle = s.audioEffect.loudnessContourFadeAwareNote,
                        checked = enh.loudnessContourFadeAware,
                        onCheckedChange = { checked ->
                            onCommit(draft.copy(enhancement = enh.copy(loudnessContourFadeAware = checked)))
                        },
                        index = index,
                        total = total,
                    )
                }
            }
        }

        if (capabilities.supportsDynamicEq) {
            item { index, total ->
                SettingsSwitchItem(
                    title = s.audioEffect.dynamicEqEnabled,
                    subtitle = s.audioEffect.dynamicEqNote,
                    checked = enh.dynamicEqEnabled,
                    onCheckedChange = { checked ->
                        onCommit(draft.copy(enhancement = enh.copy(dynamicEqEnabled = checked)))
                    },
                    index = index,
                    total = total,
                )
            }
            if (enh.dynamicEqEnabled) {
                item { index, total ->
                    SettingsSliderItem(
                        title = s.audioEffect.dynamicEqIntensity,
                        value = enh.dynamicEqIntensity,
                        onValueChange = { v ->
                            onDraftChange(draft.copy(enhancement = draft.enhancement.copy(dynamicEqIntensity = v.roundToInt().toFloat())))
                        },
                        onValueChangeFinished = { onCommit(draft) },
                        valueRange = EnhancementConfig.PERCENT_MIN..EnhancementConfig.PERCENT_MAX,
                        valueLabel = "${enh.dynamicEqIntensity.roundToInt()}%",
                        index = index,
                        total = total,
                    )
                }
                item { index, total ->
                    SettingsSliderItem(
                        title = s.audioEffect.deEsserAmount,
                        value = enh.deEsserAmount,
                        onValueChange = { v ->
                            onDraftChange(draft.copy(enhancement = draft.enhancement.copy(deEsserAmount = v.roundToInt().toFloat())))
                        },
                        onValueChangeFinished = { onCommit(draft) },
                        valueRange = EnhancementConfig.PERCENT_MIN..EnhancementConfig.PERCENT_MAX,
                        valueLabel = "${enh.deEsserAmount.roundToInt()}%",
                        index = index,
                        total = total,
                    )
                }
                item { index, total ->
                    SettingsSliderItem(
                        title = s.audioEffect.deEsserFrequency,
                        value = enh.deEsserFrequencyHz,
                        onValueChange = { v ->
                            val hz = ((v / 50f).roundToInt() * 50f)
                            onDraftChange(draft.copy(enhancement = draft.enhancement.copy(deEsserFrequencyHz = hz)))
                        },
                        onValueChangeFinished = { onCommit(draft) },
                        valueRange = EnhancementConfig.DE_ESSER_FREQ_MIN_HZ..EnhancementConfig.DE_ESSER_FREQ_MAX_HZ,
                        valueLabel = "${enh.deEsserFrequencyHz.roundToInt()} Hz",
                        index = index,
                        total = total,
                    )
                }
            }
        }

        if (capabilities.supportsMoogLadder) {
            item { index, total ->
                SettingsSwitchItem(
                    title = s.audioEffect.moogLadderEnabled,
                    subtitle = s.audioEffect.moogLadderNote,
                    checked = enh.moogLadderEnabled,
                    onCheckedChange = { checked ->
                        onCommit(draft.copy(enhancement = enh.copy(moogLadderEnabled = checked)))
                    },
                    index = index,
                    total = total,
                )
            }
            if (enh.moogLadderEnabled) {
                val modes = MoogLadderMode.entries
                val modeLabels = modes.map { moogModeName(s, it) }
                val selectedModeIndex = modes.indexOf(enh.moogLadderMode).coerceAtLeast(0)
                item { index, total ->
                    SettingsDropdownItem(
                        title = s.audioEffect.moogLadderMode,
                        options = modeLabels,
                        selectedIndex = selectedModeIndex,
                        onSelect = { chosen ->
                            val nextMode = modes.getOrElse(chosen) { MoogLadderMode.LOW_PASS_24 }
                            onCommit(draft.copy(enhancement = enh.copy(moogLadderMode = nextMode)))
                        },
                        index = index,
                        total = total,
                    )
                }
                item { index, total ->
                    SettingsSliderItem(
                        title = s.audioEffect.moogLadderCutoff,
                        value = enh.moogLadderCutoffHz,
                        onValueChange = { v ->
                            val hz = ((v / 20f).roundToInt() * 20f).coerceIn(
                                EnhancementConfig.MOOG_CUTOFF_MIN_HZ,
                                EnhancementConfig.MOOG_CUTOFF_MAX_HZ,
                            )
                            onDraftChange(draft.copy(enhancement = draft.enhancement.copy(moogLadderCutoffHz = hz)))
                        },
                        onValueChangeFinished = { onCommit(draft) },
                        valueRange = EnhancementConfig.MOOG_CUTOFF_MIN_HZ..EnhancementConfig.MOOG_CUTOFF_MAX_HZ,
                        valueLabel = formatHzCompact(enh.moogLadderCutoffHz),
                        index = index,
                        total = total,
                    )
                }
                item { index, total ->
                    SettingsSliderItem(
                        title = s.audioEffect.moogLadderResonance,
                        value = enh.moogLadderResonance,
                        onValueChange = { v ->
                            onDraftChange(draft.copy(enhancement = draft.enhancement.copy(moogLadderResonance = v.roundToInt().toFloat())))
                        },
                        onValueChangeFinished = { onCommit(draft) },
                        valueRange = EnhancementConfig.PERCENT_MIN..EnhancementConfig.PERCENT_MAX,
                        valueLabel = "${enh.moogLadderResonance.roundToInt()}%",
                        index = index,
                        total = total,
                    )
                }
                item { index, total ->
                    SettingsSliderItem(
                        title = s.audioEffect.moogLadderDrive,
                        value = enh.moogLadderDriveDb,
                        onValueChange = { v ->
                            onDraftChange(draft.copy(enhancement = draft.enhancement.copy(moogLadderDriveDb = quantizeHalfStep(v))))
                        },
                        onValueChangeFinished = { onCommit(draft) },
                        valueRange = EnhancementConfig.MOOG_DRIVE_MIN_DB..EnhancementConfig.MOOG_DRIVE_MAX_DB,
                        valueLabel = "${formatOneDecimal(enh.moogLadderDriveDb)} dB",
                        index = index,
                        total = total,
                    )
                }
                item { index, total ->
                    SettingsSliderItem(
                        title = s.audioEffect.moogLadderMix,
                        value = enh.moogLadderMix,
                        onValueChange = { v ->
                            onDraftChange(draft.copy(enhancement = draft.enhancement.copy(moogLadderMix = v.roundToInt().toFloat())))
                        },
                        onValueChangeFinished = { onCommit(draft) },
                        valueRange = EnhancementConfig.PERCENT_MIN..EnhancementConfig.PERCENT_MAX,
                        valueLabel = "${enh.moogLadderMix.roundToInt()}%",
                        index = index,
                        total = total,
                    )
                }
            }
        }

        if (capabilities.supportsSpeakerEnhancement) {
            item { index, total ->
                SettingsSwitchItem(
                    title = s.audioEffect.speakerOutputEnabled,
                    subtitle = s.audioEffect.speakerOutputNote,
                    checked = enh.speakerOutputEnabled,
                    onCheckedChange = { checked ->
                        onCommit(draft.copy(enhancement = enh.copy(speakerOutputEnabled = checked)))
                    },
                    index = index,
                    total = total,
                )
            }
            if (enh.speakerOutputEnabled) {
                val modes = SpeakerOutputMode.entries
                val labels = modes.map { speakerModeName(s, it) }
                val selectedIdx = modes.indexOf(enh.speakerOutputMode).coerceAtLeast(0)
                item { index, total ->
                    SettingsSegmentedItem(
                        title = s.audioEffect.speakerOutputMode,
                        options = labels,
                        selectedIndex = selectedIdx,
                        onSelect = { chosen ->
                            val nextMode = modes.getOrElse(chosen) { SpeakerOutputMode.ELASTICITY }
                            onCommit(draft.copy(enhancement = enh.copy(speakerOutputMode = nextMode)))
                        },
                        index = index,
                        total = total,
                    )
                }
                item { index, total ->
                    SettingsSliderItem(
                        title = s.audioEffect.speakerOutputStrength,
                        value = enh.speakerOutputStrength,
                        onValueChange = { v ->
                            onDraftChange(draft.copy(enhancement = draft.enhancement.copy(speakerOutputStrength = v.roundToInt().toFloat())))
                        },
                        onValueChangeFinished = { onCommit(draft) },
                        valueRange = EnhancementConfig.PERCENT_MIN..EnhancementConfig.PERCENT_MAX,
                        valueLabel = "${enh.speakerOutputStrength.roundToInt()}%",
                        index = index,
                        total = total,
                    )
                }
            }
        }

        if (capabilities.supportsStemEmphasis) {
            item { index, total ->
                SettingsSwitchItem(
                    title = s.audioEffect.stemEmphasisEnabled,
                    subtitle = s.audioEffect.stemEmphasisNote,
                    checked = enh.stemEmphasisEnabled,
                    onCheckedChange = { checked ->
                        onCommit(draft.copy(enhancement = enh.copy(stemEmphasisEnabled = checked)))
                    },
                    index = index,
                    total = total,
                )
            }
            if (enh.stemEmphasisEnabled) {
                val modes = StemEmphasisMode.entries
                val labels = modes.map { stemModeName(s, it) }
                val selectedIdx = modes.indexOf(enh.stemEmphasisMode).coerceAtLeast(0)
                item { index, total ->
                    SettingsSegmentedItem(
                        title = s.audioEffect.stemEmphasisMode,
                        options = labels,
                        selectedIndex = selectedIdx,
                        onSelect = { chosen ->
                            val nextMode = modes.getOrElse(chosen) { StemEmphasisMode.VOCALS }
                            onCommit(draft.copy(enhancement = enh.copy(stemEmphasisMode = nextMode)))
                        },
                        index = index,
                        total = total,
                    )
                }
                item { index, total ->
                    SettingsSliderItem(
                        title = s.audioEffect.stemEmphasisStrength,
                        value = enh.stemEmphasisStrength,
                        onValueChange = { v ->
                            onDraftChange(draft.copy(enhancement = draft.enhancement.copy(stemEmphasisStrength = v.roundToInt().toFloat())))
                        },
                        onValueChangeFinished = { onCommit(draft) },
                        valueRange = EnhancementConfig.PERCENT_MIN..EnhancementConfig.PERCENT_MAX,
                        valueLabel = "${enh.stemEmphasisStrength.roundToInt()}%",
                        index = index,
                        total = total,
                    )
                }
            }
        }
    }
    if (enh != EnhancementConfig()) {
        SectionResetRow(label = s.audioEffect.resetSectionAction) {
            onCommit(draft.copy(enhancement = EnhancementConfig()))
        }
    }
}

@Composable
private fun SectionResetRow(label: String, onReset: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(end = 4.dp),
        horizontalArrangement = Arrangement.End,
    ) {
        TextButton(onClick = onReset) {
            CpText(label)
        }
    }
}

private fun reverbPresetName(s: CpStrings, preset: ReverbPreset): String = when (preset) {
    ReverbPreset.OFF -> s.audioEffect.reverbOff
    ReverbPreset.STUDIO -> s.audioEffect.reverbStudio
    ReverbPreset.SMALL_ROOM -> s.audioEffect.reverbSmallRoom
    ReverbPreset.MEDIUM_ROOM -> s.audioEffect.reverbMediumRoom
    ReverbPreset.LARGE_ROOM -> s.audioEffect.reverbLargeRoom
    ReverbPreset.HALL -> s.audioEffect.reverbHall
    ReverbPreset.CHURCH -> s.audioEffect.reverbChurch
    ReverbPreset.PLATE -> s.audioEffect.reverbPlate
}

private fun moogModeName(s: CpStrings, mode: MoogLadderMode): String = when (mode) {
    MoogLadderMode.LOW_PASS_24 -> s.audioEffect.moogModeLp24
    MoogLadderMode.LOW_PASS_12 -> s.audioEffect.moogModeLp12
    MoogLadderMode.HIGH_PASS_24 -> s.audioEffect.moogModeHp24
    MoogLadderMode.BAND_PASS_12 -> s.audioEffect.moogModeBp12
    MoogLadderMode.NOTCH -> s.audioEffect.moogModeNotch
}

private fun speakerModeName(s: CpStrings, mode: SpeakerOutputMode): String = when (mode) {
    SpeakerOutputMode.ELASTICITY -> s.audioEffect.speakerModeElasticity
    SpeakerOutputMode.POWERFUL -> s.audioEffect.speakerModePowerful
    SpeakerOutputMode.WIDE -> s.audioEffect.speakerModeWide
}

private fun stemModeName(s: CpStrings, mode: StemEmphasisMode): String = when (mode) {
    StemEmphasisMode.VOCALS -> s.audioEffect.stemModeVocals
    StemEmphasisMode.INSTRUMENTAL -> s.audioEffect.stemModeInstrumental
}

private fun quantizeHalfStep(value: Float): Float = (value * 2f).roundToInt() / 2f

internal fun quantizeHalfDb(value: Float): Float {
    val snapped = quantizeHalfStep(value)
    return if (abs(snapped) < 0.25f) 0f else snapped
}

private fun formatSignedDb(value: Float): String {
    val rounded = (value * 10f).roundToInt() / 10f
    return when {
        abs(rounded) < 0.05f -> "0.0 dB"
        rounded > 0f -> "+${formatOneDecimal(rounded)} dB"
        else -> "${formatOneDecimal(rounded)} dB"
    }
}

private fun formatOneDecimal(value: Float): String {
    val tenths = (value * 10f).roundToInt()
    val sign = if (tenths < 0) "-" else ""
    val absTenths = abs(tenths)
    return "$sign${absTenths / 10}.${absTenths % 10}"
}

private fun formatHzCompact(hz: Float): String = if (hz >= 1_000f) {
    val k = (hz / 100f).roundToInt() / 10f
    "${formatOneDecimal(k)} kHz"
} else {
    "${hz.roundToInt()} Hz"
}
