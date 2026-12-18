package cp.player.app.ui.screen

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import cp.player.app.AppModel
import cp.player.app.i18n.CpStrings
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.SettingsNote
import cp.player.app.ui.component.SettingsNoteEmphasis
import cp.player.core.playback.AutoEqParser
import cp.player.core.playback.EqBand
import cp.player.core.playback.EqFilterType
import cp.player.core.playback.EqualizerConfig
import cp.player.core.playback.EqualizerViewMode
import cp.player.core.playback.EqualizerWidthMode
import cp.player.core.playback.FlickPeqMapper
import kotlin.math.abs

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
internal fun PeqTuningSection(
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
