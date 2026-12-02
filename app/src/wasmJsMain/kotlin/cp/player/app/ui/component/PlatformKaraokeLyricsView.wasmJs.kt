package cp.player.app.ui.component

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.mocharealm.accompanist.lyrics.core.model.ISyncedLine
import com.mocharealm.accompanist.lyrics.core.model.SyncedLyrics
import com.mocharealm.accompanist.lyrics.core.model.karaoke.KaraokeAlignment
import com.mocharealm.accompanist.lyrics.core.model.karaoke.KaraokeLine
import com.mocharealm.accompanist.lyrics.core.model.karaoke.KaraokeSyllable
import com.mocharealm.accompanist.lyrics.core.model.synced.SyncedLine
import cp.player.app.ui.theme.AppFontFamilies

/**
 * WasmJs 平台纯 Compose 卡拉 OK 歌词视图（直接基于全平台可用的 `lyrics-core` 模型渲染）。
 */
@Composable
internal actual fun PlatformKaraokeLyricsView(
    currentTrackId: String?,
    syncedLyrics: SyncedLyrics,
    currentPositionProvider: () -> Int,
    onLineClicked: (ISyncedLine) -> Unit,
    normalStyle: TextStyle,
    accompanimentStyle: TextStyle,
    phoneticTextStyle: TextStyle,
    textColor: Color,
    focusedPaneStyle: Boolean,
    isDark: Boolean,
    showTranslation: Boolean,
    showPhonetic: Boolean,
    appFonts: AppFontFamilies,
    japaneseLyrics: Boolean,
    latinFamily: FontFamily?,
    modifier: Modifier,
) {
    val listState = rememberLazyListState()
    val lines = syncedLyrics.lines

    LaunchedEffect(currentTrackId) {
        if (currentTrackId != null) {
            runCatching { listState.scrollToItem(0) }
        }
    }

    // 只在「活跃行下标」跨行切换时触发列表状态更新，避免每帧重组整棵列表。
    val activeIndex by remember(lines) {
        derivedStateOf { computeActiveSyncedLineIndex(lines, currentPositionProvider()) }
    }

    LaunchedEffect(activeIndex, currentTrackId) {
        if (activeIndex in lines.indices) {
            val viewportHeight = listState.layoutInfo.viewportSize.height
            val anchorOffset = -(viewportHeight * 0.24f).toInt()
            runCatching {
                listState.animateScrollToItem(index = activeIndex, scrollOffset = anchorOffset)
            }
        }
    }

    val topFadeFraction = if (focusedPaneStyle) 0.10f else 0.08f
    val bottomFadeFraction = if (focusedPaneStyle) 0.14f else 0.45f

    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(vertical = 48.dp, horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                if (size.height > 0f) {
                    drawRect(
                        brush = Brush.verticalGradient(
                            0f to Color.Transparent,
                            topFadeFraction to Color.Black,
                            (1f - bottomFadeFraction).coerceAtLeast(topFadeFraction + 0.01f) to Color.Black,
                            1f to Color.Transparent,
                        ),
                        blendMode = BlendMode.DstIn,
                    )
                }
            },
    ) {
        itemsIndexed(lines) { index, line ->
            WasmLyricLineItem(
                line = line,
                isActive = index == activeIndex,
                currentPositionProvider = currentPositionProvider,
                onClick = { onLineClicked(line) },
                normalStyle = normalStyle,
                accompanimentStyle = accompanimentStyle,
                phoneticTextStyle = phoneticTextStyle,
                textColor = textColor,
                showTranslation = showTranslation,
                showPhonetic = showPhonetic,
            )
        }
    }
}

@Composable
private fun WasmLyricLineItem(
    line: ISyncedLine,
    isActive: Boolean,
    currentPositionProvider: () -> Int,
    onClick: () -> Unit,
    normalStyle: TextStyle,
    accompanimentStyle: TextStyle,
    phoneticTextStyle: TextStyle,
    textColor: Color,
    showTranslation: Boolean,
    showPhonetic: Boolean,
) {
    val isAccompaniment = line is KaraokeLine.AccompanimentKaraokeLine
    val isEndAligned = when (line) {
        is KaraokeLine.MainKaraokeLine -> line.alignment == KaraokeAlignment.End
        is KaraokeLine.AccompanimentKaraokeLine -> line.alignment == KaraokeAlignment.End
        else -> false
    }
    val horizontalAlignment = if (isEndAligned) Alignment.End else Alignment.Start
    val textAlign = if (isEndAligned) TextAlign.End else TextAlign.Start

    val scale by animateFloatAsState(
        targetValue = if (isActive) 1f else 0.94f,
        animationSpec = tween(durationMillis = 260),
    )
    val baseAlpha by animateFloatAsState(
        targetValue = when {
            isActive -> 1f
            isAccompaniment -> 0.34f
            else -> 0.42f
        },
        animationSpec = tween(durationMillis = 260),
    )

    val syllables: List<KaraokeSyllable> = when (line) {
        is KaraokeLine.MainKaraokeLine -> line.syllables
        is KaraokeLine.AccompanimentKaraokeLine -> line.syllables
        else -> emptyList()
    }
    val translation = when (line) {
        is KaraokeLine.MainKaraokeLine -> line.translation
        is KaraokeLine.AccompanimentKaraokeLine -> line.translation
        is SyncedLine -> line.translation
        else -> null
    }?.takeIf { it.isNotBlank() }

    val phonetic = when (line) {
        is KaraokeLine.MainKaraokeLine -> line.phonetic?.takeIf { it.isNotBlank() }
            ?: syllablesPhonetic(line.syllables)
        is KaraokeLine.AccompanimentKaraokeLine -> line.phonetic?.takeIf { it.isNotBlank() }
            ?: syllablesPhonetic(line.syllables)
        is SyncedLine -> line.phonetic?.takeIf { it.isNotBlank() }
        else -> null
    }

    val lineStyle = (if (isAccompaniment) accompanimentStyle else normalStyle).copy(textAlign = textAlign)
    val interactionSource = remember { MutableInteractionSource() }

    Column(
        horizontalAlignment = horizontalAlignment,
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                transformOrigin = TransformOrigin(if (isEndAligned) 1f else 0f, 0.5f)
            }
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
            .padding(
                start = if (isAccompaniment && !isEndAligned) 16.dp else 4.dp,
                end = if (isAccompaniment && isEndAligned) 16.dp else 4.dp,
                top = 4.dp,
                bottom = 4.dp,
            ),
    ) {
        if (showPhonetic && !phonetic.isNullOrBlank()) {
            CpText(
                text = phonetic,
                style = phoneticTextStyle.copy(textAlign = textAlign),
                color = textColor.copy(alpha = (baseAlpha * 0.78f).coerceIn(0f, 1f)),
            )
        }

        if (isActive && syllables.size > 1) {
            // 仅当前正在唱的这一行按帧读取位置并逐音节着亮，其余几十行零重绘开销。
            val pos = currentPositionProvider()
            val annotated = buildAnnotatedString {
                for (syllable in syllables) {
                    val syllableAlpha = when {
                        pos >= syllable.end -> 1f
                        pos <= syllable.start -> 0.42f
                        else -> {
                            val span = (syllable.end - syllable.start).coerceAtLeast(1)
                            val progress = ((pos - syllable.start).toFloat() / span).coerceIn(0f, 1f)
                            0.42f + 0.58f * progress
                        }
                    }
                    withStyle(SpanStyle(color = textColor.copy(alpha = syllableAlpha))) {
                        append(syllable.content)
                    }
                }
            }
            CpText(
                text = annotated,
                style = lineStyle,
            )
        } else {
            val plain = when (line) {
                is KaraokeLine.MainKaraokeLine -> line.syllables.joinToString("") { it.content }
                is KaraokeLine.AccompanimentKaraokeLine -> line.syllables.joinToString("") { it.content }
                is SyncedLine -> line.content
                else -> ""
            }
            CpText(
                text = plain,
                style = lineStyle,
                color = textColor.copy(alpha = baseAlpha),
            )
        }

        if (showTranslation && translation != null) {
            CpText(
                text = translation,
                style = MaterialTheme.typography.bodyMedium.copy(textAlign = textAlign),
                color = textColor.copy(alpha = if (isActive) 0.78f else 0.34f),
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

private fun syllablesPhonetic(syllables: List<KaraokeSyllable>): String? {
    val joined = buildString {
        for (syllable in syllables) {
            val reading = syllable.phonetic?.takeIf { it.isNotBlank() } ?: continue
            append(syllable.phoneticSeparatorBefore)
            append(reading)
        }
    }.trim()
    return joined.takeIf { it.isNotEmpty() }
}

private fun computeActiveSyncedLineIndex(lines: List<ISyncedLine>, positionMs: Int): Int {
    if (lines.isEmpty()) return -1
    var best = 0
    for (i in lines.indices) {
        if (lines[i].start <= positionMs) {
            best = i
        } else if (lines[i].start > positionMs) {
            break
        }
    }
    return best
}
