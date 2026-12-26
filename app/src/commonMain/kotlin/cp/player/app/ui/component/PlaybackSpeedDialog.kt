package cp.player.app.ui.component

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cp.player.app.AppModel
import cp.player.app.i18n.cpStrings
import cp.player.app.ui.theme.cpNestedSurface
import cp.player.core.playback.PlaybackTempoPitch
import cp.player.core.playback.PlaybackTempoPitchConfig
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 播放倍速与变调设置对话框。
 *
 * - 倍速支持连续滑杆（0.50x–2.00x，步进 0.05x）与常用预设胶囊；
 * - 变调支持半音偏移（-12..+12）与「保持原调」开关（关闭后为变速变调）；
 * - 若当前底层音频内核未声明变调能力，则如实提示而非展示无效滑杆。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlaybackSpeedDialog(
    onDismiss: () -> Unit,
) {
    val s = cpStrings()
    val colors = MaterialTheme.colorScheme
    val config by AppModel.tempoPitchFlow.collectAsState()
    val audioEngine by AppModel.audioEngineFlow.collectAsState()
    val supportsSpeed = remember(audioEngine) { AppModel.supportsPlaybackSpeed() }
    val supportsPitch = remember(audioEngine) { AppModel.supportsPlaybackPitch() }

    var speedDraft by remember(config.clampedSpeed) { mutableFloatStateOf(config.clampedSpeed) }
    var semitonesDraft by remember(config.clampedSemitones) { mutableFloatStateOf(config.clampedSemitones) }

    CpAlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Rounded.Speed,
                contentDescription = null,
                tint = colors.primary,
            )
        },
        title = {
            CpText(
                text = s.player.playbackSpeedTitle,
                style = MaterialTheme.typography.headlineSmall,
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // ── 倍速控制区 ──
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CpText(
                        text = s.player.playbackSpeed,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    CpText(
                        text = PlaybackTempoPitch.formatSpeed(speedDraft),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (abs(speedDraft - 1f) < 0.005f) colors.onSurface else colors.primary,
                    )
                }

                if (supportsSpeed) {
                    Slider(
                        value = speedDraft.coerceIn(PlaybackTempoPitchConfig.UI_MIN_SPEED, PlaybackTempoPitchConfig.UI_MAX_SPEED),
                        onValueChange = { raw ->
                            val snapped = (raw * 20f).roundToInt() / 20f
                            speedDraft = snapped
                        },
                        onValueChangeFinished = {
                            AppModel.setPlaybackSpeed(speedDraft)
                        },
                        valueRange = PlaybackTempoPitchConfig.UI_MIN_SPEED..PlaybackTempoPitchConfig.UI_MAX_SPEED,
                    )
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        PlaybackTempoPitchConfig.SPEED_PRESETS.forEach { preset ->
                            CpToggleChip(
                                checked = abs(config.clampedSpeed - preset) < 0.02f,
                                onCheckedChange = {
                                    speedDraft = preset
                                    AppModel.setPlaybackSpeed(preset)
                                },
                                label = PlaybackTempoPitch.formatSpeedPreset(preset),
                                containerColor = cpNestedSurface(),
                            )
                        }
                    }
                } else {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = cpNestedSurface(),
                    ) {
                        CpText(
                            text = s.player.playbackSpeedUnsupported,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                }

                HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.5f))

                // ── 变调控制区 ──
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CpText(
                        text = s.player.playbackPitch,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (supportsPitch) {
                        CpText(
                            text = s.player.playbackPitchSemitonesLabel(
                                PlaybackTempoPitch.formatSemitones(semitonesDraft),
                            ),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (abs(semitonesDraft) < 0.05f) colors.onSurfaceVariant else colors.primary,
                        )
                    }
                }

                if (supportsPitch) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilledTonalIconButton(
                            onClick = {
                                val next = (semitonesDraft.roundToInt() - 1)
                                    .coerceIn(
                                        PlaybackTempoPitchConfig.MIN_SEMITONES.toInt(),
                                        PlaybackTempoPitchConfig.MAX_SEMITONES.toInt(),
                                    ).toFloat()
                                semitonesDraft = next
                                AppModel.setPlaybackPitchSemitones(next)
                            },
                            modifier = Modifier.size(36.dp),
                        ) {
                            Icon(Icons.Rounded.Remove, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                        Slider(
                            value = semitonesDraft,
                            onValueChange = { raw -> semitonesDraft = raw.roundToInt().toFloat() },
                            onValueChangeFinished = { AppModel.setPlaybackPitchSemitones(semitonesDraft) },
                            valueRange = PlaybackTempoPitchConfig.MIN_SEMITONES..PlaybackTempoPitchConfig.MAX_SEMITONES,
                            steps = 23,
                            modifier = Modifier.weight(1f),
                        )
                        FilledTonalIconButton(
                            onClick = {
                                val next = (semitonesDraft.roundToInt() + 1)
                                    .coerceIn(
                                        PlaybackTempoPitchConfig.MIN_SEMITONES.toInt(),
                                        PlaybackTempoPitchConfig.MAX_SEMITONES.toInt(),
                                    ).toFloat()
                                semitonesDraft = next
                                AppModel.setPlaybackPitchSemitones(next)
                            },
                            modifier = Modifier.size(36.dp),
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = cpNestedSurface(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                CpText(
                                    text = s.player.playbackPreservePitch,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                )
                                CpText(
                                    text = s.player.playbackPreservePitchNote,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = config.preservePitch,
                                onCheckedChange = { AppModel.setPlaybackPreservePitch(it) },
                                thumbContent = cpSwitchThumbContent(config.preservePitch),
                            )
                        }
                    }
                } else {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = cpNestedSurface(),
                    ) {
                        CpText(
                            text = s.player.playbackPitchUnsupported,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                }
            }
        },
        dismissButton = {
            TextButton(
                enabled = !config.isDefault,
                onClick = {
                    speedDraft = 1f
                    semitonesDraft = 0f
                    AppModel.resetPlaybackSpeedAndPitch()
                },
            ) {
                Icon(Icons.Rounded.RestartAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                CpText(s.player.playbackPitchReset)
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                CpText(s.common.close)
            }
        },
    )
}
