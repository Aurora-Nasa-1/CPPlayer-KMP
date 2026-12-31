package cp.player.app.ui.screen

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Sort
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cp.player.app.i18n.CpStrings
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.CpToggleChip
import cp.player.app.ui.component.cpPressScale
import cp.player.app.ui.component.cpSwitchThumbContent
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.cpCardSurface
import cp.player.app.ui.theme.cpElevatedSurface
import cp.player.app.ui.theme.cpNestedSurface
import cp.player.core.lyrics.LongLineAnomaly
import cp.player.core.lyrics.LyricSyncCursor
import cp.player.core.lyrics.LyricSyncDraftLine
import cp.player.core.lyrics.LyricSyncEngine
import cp.player.core.lyrics.LyricSyncExportFormat
import cp.player.core.lyrics.LyricSyncGranularity
import cp.player.core.lyrics.LyricSyncWordSource
import cp.player.core.playback.LyricAlignment

/** 实时卡拉 OK 预览卡：以当前平滑播放时钟驱动行高亮与逐字进度扫光。 */
@Composable
internal fun LiveKaraokePreviewCard(
    lines: List<LyricSyncDraftLine>,
    positionProvider: () -> Long,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val timedLines = remember(lines) { lines.filter { it.startMs != null }.sortedBy { it.startMs } }
    val posMs = positionProvider()

    val activeIdx = remember(timedLines, posMs) {
        var idx = -1
        for (i in timedLines.indices) {
            if (timedLines[i].startMs!! <= posMs) idx = i else break
        }
        idx
    }

    val prevLine = timedLines.getOrNull(activeIdx - 1)
    val curLine = timedLines.getOrNull(activeIdx)
    val nextLine = timedLines.getOrNull(activeIdx + 1)

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        color = colors.surfaceContainerLow,
        border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.25f)),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    shape = CircleShape,
                    color = colors.primaryContainer.copy(alpha = 0.7f),
                ) {
                    CpText(
                        text = "LIVE PREVIEW",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = colors.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
                CpText(
                    text = LyricSyncEngine.formatDisplayTime(posMs),
                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                    color = colors.onSurfaceVariant,
                )
            }

            if (timedLines.isEmpty()) {
                CpText(
                    text = "打下时间戳后，这里会实时同步预览逐行 / 逐字效果",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 12.dp),
                )
            } else {
                // 上一句
                CpText(
                    text = prevLine?.text.orEmpty().ifBlank { " " },
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant.copy(alpha = 0.55f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = alignmentOf(prevLine),
                    modifier = Modifier.fillMaxWidth(),
                )

                // 当前句（支持逐字实时扫光色块）
                if (curLine != null) {
                    LiveSweepingLine(
                        line = curLine,
                        posMs = posMs,
                        nextLineStartMs = nextLine?.startMs,
                    )
                    val curTr = curLine.translation
                    if (!curTr.isNullOrBlank()) {
                        CpText(
                            text = curTr,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant.copy(alpha = 0.85f),
                            textAlign = alignmentOf(curLine),
                            modifier = Modifier.fillMaxWidth(),
                            maxLines = 2,
                        )
                    }
                } else {
                    CpText(
                        text = "♪ 前奏 / 等待第一句起唱",
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    )
                }

                // 下一句
                CpText(
                    text = nextLine?.text.orEmpty().ifBlank { " " },
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant.copy(alpha = 0.6f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = alignmentOf(nextLine),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LiveSweepingLine(
    line: LyricSyncDraftLine,
    posMs: Long,
    nextLineStartMs: Long?,
) {
    val colors = MaterialTheme.colorScheme
    val timedWords = line.words.filter { it.beginMs != null }
    val align = when (line.alignment) {
        LyricAlignment.END -> Arrangement.End
        LyricAlignment.START -> Arrangement.Start
        LyricAlignment.UNSPECIFIED -> Arrangement.Start
    }
    if (timedWords.isEmpty()) {
        val start = line.startMs ?: 0L
        val end = line.endMs ?: nextLineStartMs ?: (start + 3_500L)
        val fraction = ((posMs - start).toFloat() / (end - start).coerceAtLeast(1L)).coerceIn(0f, 1f)
        Surface(
            shape = MaterialTheme.shapes.medium,
            color = colors.primaryContainer.copy(alpha = 0.35f),
            modifier = Modifier
                .fillMaxWidth()
                .drawBehind {
                    drawRoundRect(
                        color = colors.primaryContainer,
                        size = Size(size.width * fraction, size.height),
                        cornerRadius = CornerRadius(12.dp.toPx(), 12.dp.toPx()),
                    )
                },
        ) {
            CpText(
                text = line.text,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = colors.onPrimaryContainer,
                textAlign = alignmentOf(line),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            )
        }
    } else {
        val isSmart = line.wordSource == LyricSyncWordSource.SMART
        val activeColor = if (isSmart) colors.tertiaryContainer else colors.primaryContainer
        val activeInk = if (isSmart) colors.onTertiaryContainer else colors.onPrimaryContainer
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = align,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            timedWords.forEachIndexed { idx, w ->
                val wb = w.beginMs ?: return@forEachIndexed
                val we = w.endMs?.takeIf { it > wb }
                    ?: timedWords.getOrNull(idx + 1)?.beginMs?.takeIf { it > wb }
                    ?: line.endMs?.takeIf { it > wb }
                    ?: (wb + 350L)
                val progress = ((posMs - wb).toFloat() / (we - wb).coerceAtLeast(1L)).coerceIn(0f, 1f)
                val isReached = posMs >= wb
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (isReached) activeColor.copy(alpha = 0.28f) else Color.Transparent)
                        .drawBehind {
                            if (progress > 0f) {
                                drawRect(
                                    color = activeColor,
                                    size = Size(size.width * progress, size.height),
                                )
                            }
                        }
                        .padding(horizontal = 3.dp, vertical = 2.dp),
                ) {
                    CpText(
                        text = w.text,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = if (isReached) FontWeight.Bold else FontWeight.Medium,
                        color = if (progress > 0.15f) activeInk else colors.onSurface.copy(alpha = if (isReached) 0.9f else 0.55f),
                    )
                }
            }
        }
    }
}

private fun alignmentOf(line: LyricSyncDraftLine?): TextAlign = when (line?.alignment) {
    LyricAlignment.END -> TextAlign.End
    else -> TextAlign.Start
}

/** 单行打轴时间轴卡片（支持点击行/词跳光标、手打/智能来源着色、异常超长警告与对唱/和声徽章）。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LyricSyncTimelineRow(
    index: Int,
    line: LyricSyncDraftLine,
    isActiveLine: Boolean,
    cursor: LyricSyncCursor,
    granularity: LyricSyncGranularity,
    anomaly: LongLineAnomaly?,
    strings: CpStrings,
    onSelectLine: () -> Unit,
    onSelectWord: (wordIndex: Int) -> Unit,
    onSeekToMs: (Long) -> Unit,
    onSmartFillLine: () -> Unit,
    onClampAnomaly: (LongLineAnomaly) -> Unit,
    onCycleAlignment: () -> Unit,
    onToggleBackground: () -> Unit,
    onClearLineTiming: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val containerColor by animateColorAsState(
        targetValue = when {
            isActiveLine -> colors.primaryContainer.copy(alpha = 0.42f)
            line.isTimed -> cpCardSurface()
            else -> colors.surfaceContainerLowest
        },
        animationSpec = CpMotion.effects(),
        label = "syncRowBg",
    )
    val corner by animateDpAsState(
        targetValue = if (isActiveLine) 22.dp else 16.dp,
        animationSpec = CpMotion.spatialFast(),
        label = "syncRowCorner",
    )
    val border = if (isActiveLine) {
        BorderStroke(1.5.dp, colors.primary)
    } else if (anomaly != null) {
        BorderStroke(1.dp, colors.error.copy(alpha = 0.45f))
    } else {
        BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.18f))
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .cpPressScale(0.99f)
            .clickable(onClick = onSelectLine),
        shape = RoundedCornerShape(corner),
        color = containerColor,
        border = border,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // 顶部元数据行：序号 + 时间胶囊 + 来源/声部标签 + 快捷操作
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                CpText(
                    text = (index + 1).toString().padStart(2, '0'),
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    color = if (isActiveLine) colors.primary else colors.onSurfaceVariant,
                    fontWeight = FontWeight.Bold,
                )

                // 起止时间胶囊（点击可跳转播放试听）
                Surface(
                    shape = CircleShape,
                    color = if (line.isTimed) {
                        if (isActiveLine) colors.primary else colors.secondaryContainer
                    } else {
                        cpNestedSurface()
                    },
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable(enabled = line.startMs != null) {
                            line.startMs?.let { onSeekToMs((it - 500L).coerceAtLeast(0L)) }
                        },
                ) {
                    val st = line.startMs
                    val en = line.endMs
                    val timeLabel = when {
                        st != null && en != null ->
                            "${LyricSyncEngine.formatDisplayTime(st)} → ${LyricSyncEngine.formatDisplayTime(en)}"
                        st != null -> LyricSyncEngine.formatDisplayTime(st)
                        else -> "--:--.--"
                    }
                    CpText(
                        text = timeLabel,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        fontWeight = FontWeight.SemiBold,
                        color = when {
                            line.isTimed && isActiveLine -> colors.onPrimary
                            line.isTimed -> colors.onSecondaryContainer
                            else -> colors.onSurfaceVariant
                        },
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }

                // 逐字来源标签：手打 / 智能
                when (line.wordSource) {
                    LyricSyncWordSource.MANUAL -> if (line.hasAnyWordTiming) {
                        MiniBadge(
                            text = "手打逐字",
                            container = colors.primaryContainer,
                            ink = colors.onPrimaryContainer,
                        )
                    }
                    LyricSyncWordSource.SMART -> MiniBadge(
                        text = "智能逐字",
                        container = colors.tertiaryContainer,
                        ink = colors.onTertiaryContainer,
                    )
                    LyricSyncWordSource.NONE -> Unit
                }

                // 对唱声部切换胶囊
                val alignLabel = when (line.alignment) {
                    LyricAlignment.START -> "v1"
                    LyricAlignment.END -> "v2"
                    LyricAlignment.UNSPECIFIED -> null
                }
                if (alignLabel != null || isActiveLine) {
                    MiniBadge(
                        text = alignLabel ?: "声部",
                        container = if (alignLabel != null) colors.secondaryContainer else cpNestedSurface(),
                        ink = if (alignLabel != null) colors.onSecondaryContainer else colors.onSurfaceVariant,
                        onClick = onCycleAlignment,
                    )
                }

                // 伴唱/和声切换胶囊
                if (line.isBackground || isActiveLine) {
                    MiniBadge(
                        text = "BG",
                        container = if (line.isBackground) colors.tertiaryContainer else cpNestedSurface(),
                        ink = if (line.isBackground) colors.onTertiaryContainer else colors.onSurfaceVariant,
                        onClick = onToggleBackground,
                    )
                }

                Spacer(Modifier.weight(1f))

                if (isActiveLine && line.isTimed) {
                    IconButton(
                        onClick = onSmartFillLine,
                        modifier = Modifier.size(28.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = strings.player.lyricSyncSmartFillLine,
                            tint = colors.tertiary,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    IconButton(
                        onClick = onClearLineTiming,
                        modifier = Modifier.size(28.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Clear,
                            contentDescription = "清除本行时间",
                            tint = colors.onSurfaceVariant,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }

            // 正文 / 词级打轴切片
            if (granularity == LyricSyncGranularity.LINE || line.words.isEmpty()) {
                CpText(
                    text = line.text.ifBlank { "（空行）" },
                    style = if (isActiveLine) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyLarge,
                    fontWeight = if (isActiveLine) FontWeight.Bold else FontWeight.Medium,
                    color = if (line.isTimed || isActiveLine) colors.onSurface else colors.onSurfaceVariant,
                    textAlign = alignmentOf(line),
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    line.words.forEachIndexed { wi, word ->
                        val isCursorWord = isActiveLine && cursor.wordIndex == wi
                        val chipBg = when {
                            isCursorWord -> colors.primary
                            word.source == LyricSyncWordSource.MANUAL && word.isTimed -> colors.primaryContainer
                            word.source == LyricSyncWordSource.SMART && word.isTimed -> colors.tertiaryContainer
                            else -> cpNestedSurface()
                        }
                        val chipInk = when {
                            isCursorWord -> colors.onPrimary
                            word.source == LyricSyncWordSource.MANUAL && word.isTimed -> colors.onPrimaryContainer
                            word.source == LyricSyncWordSource.SMART && word.isTimed -> colors.onTertiaryContainer
                            else -> colors.onSurfaceVariant
                        }
                        Surface(
                            shape = RoundedCornerShape(if (isCursorWord) 12.dp else 8.dp),
                            color = chipBg,
                            border = if (isCursorWord) BorderStroke(1.5.dp, colors.onPrimary.copy(alpha = 0.35f)) else null,
                            modifier = Modifier
                                .clip(RoundedCornerShape(if (isCursorWord) 12.dp else 8.dp))
                                .clickable { onSelectWord(wi) },
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
                            ) {
                                CpText(
                                    text = word.text,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (isCursorWord || word.isTimed) FontWeight.Bold else FontWeight.Normal,
                                    color = chipInk,
                                    maxLines = 1,
                                )
                                val wBegin = word.beginMs
                                if (wBegin != null && (isActiveLine || isCursorWord)) {
                                    CpText(
                                        text = LyricSyncEngine.formatDisplayTime(wBegin).removePrefix("0"),
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 9.sp,
                                        ),
                                        color = chipInk.copy(alpha = 0.78f),
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            val lineTr = line.translation
            if (!lineTr.isNullOrBlank()) {
                CpText(
                    text = lineTr,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant.copy(alpha = 0.8f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            // 异常长时间行提醒（来自 SmartKaraokeLrcSynthesizer.detectLongLineAnomalies）
            if (anomaly != null) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = colors.errorContainer.copy(alpha = 0.55f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.WarningAmber,
                            contentDescription = null,
                            tint = colors.error,
                            modifier = Modifier.size(16.dp),
                        )
                        val spanSec = ((anomaly.spanMs / 100L) / 10f)
                        val expSec = ((anomaly.expectedSingMs / 100L) / 10f)
                        CpText(
                            text = "跨度 ${spanSec}s（预期约 ${expSec}s），可能包含间奏或尾奏留白",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.onErrorContainer,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = { onClampAnomaly(anomaly) },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            modifier = Modifier.height(26.dp),
                        ) {
                            CpText(
                                text = "截断留白",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = colors.error,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MiniBadge(
    text: String,
    container: Color,
    ink: Color,
    onClick: (() -> Unit)? = null,
) {
    Surface(
        shape = CircleShape,
        color = container,
        modifier = if (onClick != null) Modifier.clip(CircleShape).clickable(onClick = onClick) else Modifier,
    ) {
        CpText(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = ink,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
            maxLines = 1,
        )
    }
}

/**
 * 节奏打点控制台（宽屏右侧工作台 / 窄屏底部吸附甲板）。
 */
@Composable
internal fun LyricSyncTapDeck(
    currentTokenLabel: String,
    nextTokenLabel: String?,
    positionMs: Long,
    durationMs: Long,
    isPlaying: Boolean,
    playbackSpeed: Float,
    reactionOffsetMs: Long,
    compact: Boolean,
    strings: CpStrings,
    onTapStamp: () -> Unit,
    onStepBack: () -> Unit,
    onStampEnd: () -> Unit,
    onRelisten: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onNudge: (Long) -> Unit,
    onSpeedSelected: (Float) -> Unit,
    onOffsetSelected: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val speedOptions = remember { listOf(0.5f, 0.75f, 1.0f, 1.25f) }
    val offsetOptions = remember { listOf(0L, -50L, -100L, -150L) }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = if (compact) RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp) else MaterialTheme.shapes.extraLarge,
        color = if (compact) cpElevatedSurface() else cpCardSurface(),
        tonalElevation = if (compact) 4.dp else 0.dp,
        border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.2f)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = if (compact) 16.dp else 18.dp, vertical = if (compact) 12.dp else 16.dp),
            verticalArrangement = Arrangement.spacedBy(if (compact) 10.dp else 12.dp),
        ) {
            // 播放进度条与快退/播放/快进
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                val safeDuration = durationMs.coerceAtLeast(1L)
                Slider(
                    value = (positionMs.toFloat() / safeDuration).coerceIn(0f, 1f),
                    onValueChange = { frac -> onSeekTo((frac * safeDuration).toLong()) },
                    modifier = Modifier.fillMaxWidth().height(26.dp),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    CpText(
                        text = LyricSyncEngine.formatDisplayTime(positionMs),
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = colors.onSurfaceVariant,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        FilledTonalIconButton(
                            onClick = { onSeekTo((positionMs - 2_000L).coerceAtLeast(0L)) },
                            modifier = Modifier.size(34.dp),
                        ) {
                            Icon(Icons.Rounded.FastRewind, contentDescription = "-2s", modifier = Modifier.size(18.dp))
                        }
                        FilledTonalIconButton(
                            onClick = onTogglePlayPause,
                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                containerColor = colors.secondaryContainer,
                                contentColor = colors.onSecondaryContainer,
                            ),
                            modifier = Modifier.size(40.dp),
                        ) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = if (isPlaying) "Pause" else "Play",
                                modifier = Modifier.size(22.dp),
                            )
                        }
                        FilledTonalIconButton(
                            onClick = { onSeekTo((positionMs + 2_000L).coerceAtMost(safeDuration)) },
                            modifier = Modifier.size(34.dp),
                        ) {
                            Icon(Icons.Rounded.FastForward, contentDescription = "+2s", modifier = Modifier.size(18.dp))
                        }
                    }
                    CpText(
                        text = LyricSyncEngine.formatDisplayTime(durationMs),
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = colors.onSurfaceVariant,
                    )
                }
            }

            // 速度与反应补偿芯片（横滑，紧凑不拥挤）
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                speedOptions.forEach { spd ->
                    val label = if (spd == 1.0f) "1.0×" else "${spd}×"
                    CpToggleChip(
                        checked = kotlin.math.abs(playbackSpeed - spd) < 0.02f,
                        onCheckedChange = { onSpeedSelected(spd) },
                        label = label,
                    )
                }
                Spacer(Modifier.width(4.dp))
                offsetOptions.forEach { off ->
                    CpToggleChip(
                        checked = reactionOffsetMs == off,
                        onCheckedChange = { onOffsetSelected(off) },
                        label = if (off == 0L) "0ms" else "${off}ms",
                    )
                }
            }

            // 宽屏显示「即将打点目标」大卡片；窄屏直接融入主按钮
            if (!compact) {
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = cpNestedSurface(),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        CpText(
                            text = "下一打点目标",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.onSurfaceVariant,
                        )
                        CpText(
                            text = currentTokenLabel.ifBlank { "—" },
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = colors.primary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                        )
                        if (!nextTokenLabel.isNullOrBlank()) {
                            CpText(
                                text = "随后：$nextTokenLabel",
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.onSurfaceVariant.copy(alpha = 0.78f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }

            // 主打点行：回退 + 超大 M3E 胶囊打点按钮 + 收尾
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilledTonalButton(
                    onClick = onStepBack,
                    shape = RoundedCornerShape(18.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 14.dp),
                    modifier = Modifier.height(if (compact) 58.dp else 64.dp),
                ) {
                    Icon(Icons.AutoMirrored.Rounded.Backspace, contentDescription = strings.player.lyricSyncBackUndo, modifier = Modifier.size(20.dp))
                }

                Button(
                    onClick = onTapStamp,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.primary,
                        contentColor = colors.onPrimary,
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(if (compact) 60.dp else 68.dp)
                        .cpPressScale(0.95f),
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(Icons.Rounded.TouchApp, contentDescription = null, modifier = Modifier.size(22.dp))
                            CpText(
                                text = if (compact) {
                                    currentTokenLabel.take(12).ifBlank { strings.player.lyricSyncTapStamp }
                                } else {
                                    "${strings.player.lyricSyncTapStamp} / ${strings.player.lyricSyncTapNext}"
                                },
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (!compact) {
                            CpText(
                                text = "Space · 实时记录时间戳",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.onPrimary.copy(alpha = 0.8f),
                            )
                        }
                    }
                }

                FilledTonalButton(
                    onClick = onStampEnd,
                    shape = RoundedCornerShape(18.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 14.dp),
                    modifier = Modifier.height(if (compact) 58.dp else 64.dp),
                ) {
                    CpText(
                        text = strings.player.lyricSyncStampEnd,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }

            // 微调与重听工具栏
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(
                    onClick = onRelisten,
                    shape = CircleShape,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    modifier = Modifier.weight(1f).height(36.dp),
                ) {
                    Icon(Icons.Rounded.Replay, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    CpText(strings.player.lyricSyncRelisten, style = MaterialTheme.typography.labelMedium, maxLines = 1)
                }
                OutlinedButton(
                    onClick = { onNudge(-100L) },
                    shape = CircleShape,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                    modifier = Modifier.height(36.dp),
                ) {
                    CpText("-0.1s", style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace))
                }
                OutlinedButton(
                    onClick = { onNudge(100L) },
                    shape = CircleShape,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                    modifier = Modifier.height(36.dp),
                ) {
                    CpText("+0.1s", style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace))
                }
            }
        }
    }
}

/** 桌面端键盘快捷键提示条。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LyricSyncShortcutLegend(modifier: Modifier = Modifier) {
    val items = listOf(
        "Space" to "打点",
        "Shift+Space" to "回退",
        "Enter" to "收尾",
        "↑ / ↓" to "切换行",
        "← / →" to "快退/快进",
        "P" to "播放/暂停",
        "R" to "重听",
        "S" to "智能补全本行",
        "Ctrl+Z" to "撤销",
    )
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        items.forEach { (key, desc) ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = cpNestedSurface(),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
                ) {
                    CpText(
                        text = key,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                    )
                }
                CpText(
                    text = desc,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * 准备阶段面板（参考 LySy：粘贴/导入/载入当前歌词 + 逐行结构编辑 + 对唱/和声标注）。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LyricSyncPreparePane(
    lines: List<LyricSyncDraftLine>,
    rawText: String,
    preserveTimestampsOnLoad: Boolean,
    strings: CpStrings,
    onRawTextChange: (String) -> Unit,
    onTogglePreserveTimestamps: (Boolean) -> Unit,
    onParseRawToDraft: () -> Unit,
    onLoadCurrentTrackLyrics: (preserveTimestamps: Boolean) -> Unit,
    onImportFile: () -> Unit,
    onAddLine: () -> Unit,
    onUpdateLineText: (Int, String) -> Unit,
    onUpdateLineTranslation: (Int, String) -> Unit,
    onCycleAlignment: (Int) -> Unit,
    onToggleBackground: (Int) -> Unit,
    onMoveLine: (Int, Int) -> Unit,
    onRemoveLine: (Int) -> Unit,
    onSortByTimestamp: () -> Unit,
    onClearAllTiming: () -> Unit,
    onGoToSync: () -> Unit,
    onTextFocusChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    var showRawEditor by remember(lines.isEmpty()) { mutableStateOf(lines.isEmpty()) }
    val scroll = rememberScrollState()

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(scroll)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 顶部快捷导入操作区
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = cpCardSurface(),
            border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.2f)),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CpText(
                        text = "歌词来源与准备",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    TextButton(onClick = { showRawEditor = !showRawEditor }) {
                        CpText(if (showRawEditor) "收起文本框" else "粘贴 / 编辑原文")
                    }
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilledTonalButton(
                        onClick = { onLoadCurrentTrackLyrics(true) },
                        shape = CircleShape,
                    ) {
                        Icon(Icons.Rounded.LibraryMusic, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        CpText(strings.player.lyricSyncLoadCurrent)
                    }
                    OutlinedButton(
                        onClick = { onLoadCurrentTrackLyrics(false) },
                        shape = CircleShape,
                    ) {
                        CpText(strings.player.lyricSyncLoadCurrentPlain)
                    }
                    OutlinedButton(
                        onClick = onImportFile,
                        shape = CircleShape,
                    ) {
                        Icon(Icons.Rounded.FileOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        CpText(strings.player.lyricSyncImportFile)
                    }
                }

                AnimatedVisibility(visible = showRawEditor) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        CpText(
                            text = "支持纯文本、LRC、ELRC、TTML、SRT、JSON。纯文本行首可用 [v1] 主唱、[v2]/[duet] 对唱、[bg] 和声 标记。",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            listOf("[v1] ", "[duet] ", "[bg] ").forEach { tag ->
                                MiniBadge(
                                    text = "+ $tag",
                                    container = cpNestedSurface(),
                                    ink = colors.onSurface,
                                    onClick = {
                                        val sep = if (rawText.isEmpty() || rawText.endsWith("\n")) "" else "\n"
                                        onRawTextChange("$rawText$sep$tag")
                                    },
                                )
                            }
                        }
                        OutlinedTextField(
                            value = rawText,
                            onValueChange = onRawTextChange,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 160.dp, max = 320.dp)
                                .onFocusChanged { onTextFocusChanged(it.isFocused) },
                            placeholder = { CpText(strings.player.lyricSyncNoLines) },
                            shape = MaterialTheme.shapes.large,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Switch(
                                    checked = preserveTimestampsOnLoad,
                                    onCheckedChange = onTogglePreserveTimestamps,
                                    thumbContent = cpSwitchThumbContent(preserveTimestampsOnLoad),
                                )
                                CpText(
                                    text = "保留已有时间戳",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurfaceVariant,
                                )
                            }
                            Button(
                                onClick = {
                                    onParseRawToDraft()
                                    showRawEditor = false
                                },
                                enabled = rawText.isNotBlank(),
                                shape = CircleShape,
                            ) {
                                CpText("载入并开始打轴")
                            }
                        }
                    }
                }
            }
        }

        // 结构化歌词行列表（可增删改排 + 对唱/和声标注）
        if (lines.isNotEmpty()) {
            Surface(
                shape = MaterialTheme.shapes.extraLarge,
                color = cpCardSurface(),
                border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.2f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CpText(
                            text = "歌词行清单（${lines.size}）",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = onSortByTimestamp, modifier = Modifier.size(34.dp)) {
                            Icon(Icons.Rounded.Sort, contentDescription = "按时间排序", modifier = Modifier.size(18.dp))
                        }
                        IconButton(onClick = onClearAllTiming, modifier = Modifier.size(34.dp)) {
                            Icon(Icons.Rounded.CleaningServices, contentDescription = "清空所有时间戳", modifier = Modifier.size(18.dp))
                        }
                        FilledTonalButton(
                            onClick = onAddLine,
                            shape = CircleShape,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            CpText("加一行", style = MaterialTheme.typography.labelMedium)
                        }
                    }

                    lines.forEachIndexed { idx, line ->
                        Surface(
                            shape = MaterialTheme.shapes.large,
                            color = cpNestedSurface(),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    CpText(
                                        text = (idx + 1).toString().padStart(2, '0'),
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                        color = colors.onSurfaceVariant,
                                    )
                                    MiniBadge(
                                        text = line.startMs?.let { LyricSyncEngine.formatDisplayTime(it) } ?: "--:--.--",
                                        container = if (line.isTimed) colors.primaryContainer else colors.surfaceContainerHighest,
                                        ink = if (line.isTimed) colors.onPrimaryContainer else colors.onSurfaceVariant,
                                    )
                                    MiniBadge(
                                        text = when (line.alignment) {
                                            LyricAlignment.START -> "v1 主唱"
                                            LyricAlignment.END -> "v2 对唱"
                                            LyricAlignment.UNSPECIFIED -> "声部"
                                        },
                                        container = if (line.alignment != LyricAlignment.UNSPECIFIED) colors.secondaryContainer else colors.surfaceContainerHighest,
                                        ink = if (line.alignment != LyricAlignment.UNSPECIFIED) colors.onSecondaryContainer else colors.onSurfaceVariant,
                                        onClick = { onCycleAlignment(idx) },
                                    )
                                    MiniBadge(
                                        text = if (line.isBackground) "和声 BG" else "+BG",
                                        container = if (line.isBackground) colors.tertiaryContainer else colors.surfaceContainerHighest,
                                        ink = if (line.isBackground) colors.onTertiaryContainer else colors.onSurfaceVariant,
                                        onClick = { onToggleBackground(idx) },
                                    )
                                    Spacer(Modifier.weight(1f))
                                    IconButton(
                                        onClick = { if (idx > 0) onMoveLine(idx, idx - 1) },
                                        enabled = idx > 0,
                                        modifier = Modifier.size(26.dp),
                                    ) {
                                        Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = "上移", modifier = Modifier.size(16.dp))
                                    }
                                    IconButton(
                                        onClick = { if (idx < lines.lastIndex) onMoveLine(idx, idx + 1) },
                                        enabled = idx < lines.lastIndex,
                                        modifier = Modifier.size(26.dp),
                                    ) {
                                        Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "下移", modifier = Modifier.size(16.dp))
                                    }
                                    IconButton(
                                        onClick = { onRemoveLine(idx) },
                                        modifier = Modifier.size(26.dp),
                                    ) {
                                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "删除", tint = colors.error, modifier = Modifier.size(16.dp))
                                    }
                                }
                                OutlinedTextField(
                                    value = line.text,
                                    onValueChange = { onUpdateLineText(idx, it) },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth().onFocusChanged { onTextFocusChanged(it.isFocused) },
                                    shape = MaterialTheme.shapes.medium,
                                    label = { CpText("歌词") },
                                )
                                val itemTr = line.translation
                                if (!itemTr.isNullOrBlank()) {
                                    OutlinedTextField(
                                        value = itemTr,
                                        onValueChange = { onUpdateLineTranslation(idx, it) },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth().onFocusChanged { onTextFocusChanged(it.isFocused) },
                                        shape = MaterialTheme.shapes.medium,
                                        label = { CpText("翻译") },
                                    )
                                }
                            }
                        }
                    }

                    Button(
                        onClick = onGoToSync,
                        shape = CircleShape,
                        modifier = Modifier.fillMaxWidth().height(50.dp),
                    ) {
                        Icon(Icons.Rounded.TouchApp, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        CpText("前往打轴工作台", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

/** 预览与导出面板（实时卡拉 OK 预览 + 5 格式切换 + 应用到当前曲目 / 边车 / 导出文件 / 复制）。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LyricSyncExportPane(
    lines: List<LyricSyncDraftLine>,
    exportFormat: LyricSyncExportFormat,
    exportedText: String,
    includeHeaders: Boolean,
    canWriteSidecar: Boolean,
    writeSidecar: Boolean,
    positionProvider: () -> Long,
    isPlaying: Boolean,
    strings: CpStrings,
    onTogglePlayPause: () -> Unit,
    onSelectFormat: (LyricSyncExportFormat) -> Unit,
    onToggleIncludeHeaders: (Boolean) -> Unit,
    onToggleWriteSidecar: (Boolean) -> Unit,
    onSmartFillAll: () -> Unit,
    onApplyToTrack: () -> Unit,
    onExportFile: () -> Unit,
    onCopyText: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val timedCount = lines.count { it.isTimed }
    val manualWordLines = lines.count { it.wordSource == LyricSyncWordSource.MANUAL && it.hasAnyWordTiming }
    val smartWordLines = lines.count { it.wordSource == LyricSyncWordSource.SMART && it.hasAnyWordTiming }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // 顶部实时效果预览
        LiveKaraokePreviewCard(
            lines = lines,
            positionProvider = positionProvider,
        )

        // 统计与快捷操作
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = cpCardSurface(),
            border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.2f)),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        CpText(
                            text = strings.player.lyricSyncProgress(timedCount, lines.size),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        CpText(
                            text = "手打逐字 $manualWordLines 行 · 智能逐字 $smartWordLines 行",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilledTonalIconButton(onClick = onTogglePlayPause) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = if (isPlaying) "Pause" else "Play",
                            )
                        }
                        FilledTonalButton(
                            onClick = onSmartFillAll,
                            shape = CircleShape,
                        ) {
                            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            CpText(strings.player.lyricSyncSmartFillAll)
                        }
                    }
                }

                // 导出格式选择（5 种：ELRC / LRC / TTML / SRT / JSON）
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    LyricSyncExportFormat.entries.forEach { fmt ->
                        CpToggleChip(
                            checked = exportFormat == fmt,
                            onCheckedChange = { onSelectFormat(fmt) },
                            label = fmt.label,
                            badge = ".${fmt.extension}",
                        )
                    }
                }

                if (exportFormat == LyricSyncExportFormat.LRC || exportFormat == LyricSyncExportFormat.ELRC) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        CpText("写入 [ti] / [ar] / [al] 元数据标签", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                        Switch(
                            checked = includeHeaders,
                            onCheckedChange = onToggleIncludeHeaders,
                            thumbContent = cpSwitchThumbContent(includeHeaders),
                        )
                    }
                }

                if (canWriteSidecar) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        CpText(strings.player.lyricSyncWriteSidecar, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                        Switch(
                            checked = writeSidecar,
                            onCheckedChange = onToggleWriteSidecar,
                            thumbContent = cpSwitchThumbContent(writeSidecar),
                        )
                    }
                }

                // 核心操作按钮组
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = onApplyToTrack,
                        enabled = timedCount > 0,
                        shape = CircleShape,
                    ) {
                        Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        CpText(strings.player.lyricSyncApplyToTrack, fontWeight = FontWeight.Bold)
                    }
                    FilledTonalButton(
                        onClick = onExportFile,
                        enabled = timedCount > 0,
                        shape = CircleShape,
                    ) {
                        Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        CpText("${strings.player.lyricSyncExportFile} (.${exportFormat.extension})")
                    }
                    OutlinedButton(
                        onClick = onCopyText,
                        enabled = exportedText.isNotBlank(),
                        shape = CircleShape,
                    ) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        CpText(strings.player.lyricSyncCopyOutput)
                    }
                }
            }
        }

        // 实时代码预览
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = cpNestedSurface(),
            border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.25f)),
            modifier = Modifier.fillMaxWidth(),
        ) {
            SelectionContainer {
                CpText(
                    text = exportedText.ifBlank { "// 暂无已打轴歌词" },
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontFamily = FontFamily.Monospace,
                        lineHeight = 19.sp,
                    ),
                    color = colors.onSurface,
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                )
            }
        }

        Spacer(Modifier.height(24.dp))
    }
}
