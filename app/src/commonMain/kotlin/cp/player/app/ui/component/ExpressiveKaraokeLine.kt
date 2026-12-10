package cp.player.app.ui.component

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp as lerpColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cp.player.app.i18n.cpStrings
import cp.player.app.ui.theme.CpMotion
import cp.player.app.ui.theme.containsKana
import cp.player.app.ui.util.LyricOffsetManager
import cp.player.core.lyrics.RubyText
import cp.player.core.playback.LyricsState
import cp.player.core.playback.PlaybackUiState
import cp.player.core.playback.SyncedLyricLine
import kotlinx.coroutines.flow.Flow

/**
 * M3E 播放页上的**单行逐字歌词**（完整动效版）。
 *
 * 这里取代了两处早期实现（经典封面页的 `InlineLyricsPreview`、海报页的
 * `PosterKaraokeLyricsStrip`）：它们各自只做了「整词变亮」或「按字符跳格」，
 * 与全屏歌词页的扫光动效不是一回事，同一个歌手在同一个播放页里能看到三种不同的
 * 逐字节奏。现在只有一个实现：
 *
 * 1. **时钟**：位置走 [SmoothPositionSource]（引擎 200ms 锚点 + 逐帧外推 + 误差渐消），
 *    与全屏歌词页、桌面 seek bar 是同一条时间线；暂停即停帧，不空转。
 * 2. **扫光**：逐**字符**推进，跨字符边界时对那一颗字做颜色插值（[lerpColor]），
 *    所以是「刷过去」而不是「一格一格跳」。拉丁词与 CJK 走同一套：`SyncedWord`
 *    的起点、终点都是真实时间戳。
 * 3. **换行**：`AnimatedContent` 以行起点为 key，旧行轻微上浮淡出、新行自下淡入
 *    （与全屏歌词页的换行节奏同一套 CpMotion 规格）。
 * 4. **次级行**：译文优先，其次同唱行、下一句；没词时退回「加载中 / 无歌词」文案，
 *    与全屏歌词页一致。
 *
 * ⚠️ 逐字模式下本组件**每帧重组一次**（颜色是 span，不是绘制阶段能读的）。
 * 因此它必须是最小的叶子：外面不要包 Weight 之外的布局、不要共享状态给兄弟节点。
 * 没有逐字时间戳的行不启动帧循环 —— 静态歌词不该白烧帧。
 *
 * @param fontSize 正文（当前行）字号；次级行按 0.55 比例派生。
 * @param maxLines 当前行最多行数。1 时按跑马灯揭示长句，>1 时正常折行。
 */
@Composable
internal fun ExpressiveKaraokeLine(
    state: PlaybackUiState,
    positionFlow: Flow<Long>?,
    initialPositionMs: Long,
    showTranslation: Boolean,
    fontSize: TextUnit,
    maxLines: Int = 1,
    compact: Boolean = false,
    minHeight: Dp = 64.dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val s = cpStrings()
    val colors = MaterialTheme.colorScheme
    val trackId = state.currentTrack?.id
    val offset = remember(trackId) { trackId?.let(LyricOffsetManager::getOffset) ?: 0L }
    val lines = (state.lyrics as? LyricsState.Success)?.lines.orEmpty()
    val hasWordTimings = remember(lines) { lines.any { !it.isBackground && it.words.isNotEmpty() } }
    val isJapaneseLyrics = remember(lines) { lines.any { it.text.containsKana() } }

    // 权威位置：只在 positionFlow 变化时重组（200ms 一次），逐帧推进交给下面的帧循环。
    val enginePosMs = positionFlow?.let { flow ->
        flow.collectAsState(initial = initialPositionMs).value
    } ?: state.positionMs

    val positionSource = remember(trackId) { SmoothPositionSource() }
    val livePosMs = remember(trackId) { mutableLongStateOf(enginePosMs + offset) }

    LaunchedEffect(positionSource, enginePosMs, state.isPlaying, offset) {
        positionSource.update(enginePosMs + offset, state.isPlaying)
        livePosMs.longValue = positionSource.currentMs()
    }
    // 只有「在播 + 真的有逐字时间戳」才逐帧外推：静态行靠引擎采样已经足够。
    LaunchedEffect(positionSource, state.isPlaying, hasWordTimings) {
        if (!state.isPlaying || !hasWordTimings) return@LaunchedEffect
        while (true) {
            withFrameNanos { livePosMs.longValue = positionSource.currentMs() }
        }
    }

    val position = livePosMs.longValue
    val activeIndex = activeIndexAt(lines, position)
    val activeLine = lines.getOrNull(activeIndex)

    val fallbackLabel = when (val lyrics = state.lyrics) {
        LyricsState.Loading -> s.player.lyricsLoading
        LyricsState.NoLyrics -> s.player.lyricsEmpty
        is LyricsState.Error -> s.player.lyricsError(lyrics.message)
        else -> s.player.lyricsIdle
    }

    val bright = colors.onSurface
    val dim = colors.onSurface.copy(alpha = 0.34f)

    // 次级行：译文 → 同唱行 → 下一句。同唱行（对唱/二重唱）优先于下一句，
    // 否则副歌里两个人的词会互相顶掉。
    val translation = activeLine?.translation?.takeIf { showTranslation && it.isNotBlank() }
    val simultaneousText = remember(lines, activeIndex, position) {
        if (activeLine == null) {
            null
        } else {
            lines.withIndex().firstOrNull { (i, other) ->
                i != activeIndex && !other.isBackground && other.time <= position &&
                    (other.endTime?.let { position < it } ?: (other.time == activeLine.time))
            }?.value?.let { RubyText.strip(it.text) }?.takeIf(String::isNotBlank)
        }
    }
    val nextLineText = remember(lines, activeIndex) {
        lines.drop((activeIndex + 1).coerceAtLeast(0))
            .firstOrNull { !it.isBackground }
            ?.let { RubyText.strip(it.text) }
            ?.takeIf(String::isNotBlank)
    }
    val secondaryText = translation ?: simultaneousText ?: nextLineText.orEmpty()
    val isSecondaryJapanese = translation == null && (isJapaneseLyrics || secondaryText.containsKana())
    val isLineJapanese = isJapaneseLyrics || activeLine?.text?.containsKana() == true

    Column(
        modifier
            .fillMaxWidth()
            .heightIn(min = if (compact) CpSpacing.touchTarget else minHeight)
            .clickable(role = Role.Button, onClickLabel = s.player.lyricsExpand, onClick = onClick)
            .padding(vertical = if (compact) 4.dp else 6.dp),
        verticalArrangement = Arrangement.spacedBy(if (compact) 4.dp else 5.dp),
    ) {
        // 换行过渡以「行」本身为 key：同一行里的逐字推进不会重启动画。
        // ⚠️ 扫光必须在 content lambda **内部**按 targetState 重建 —— 若把外层的
        // annotated 闭包捕获进来，退场中的旧行会改显示新行的词（两行同样的字互相叠着淡出）。
        // ⚠️ 动画规格要在 @Composable 作用域里取（`transitionSpec` 不是 composable lambda）。
        val enterFade = CpMotion.effects<Float>()
        val exitFade = CpMotion.effectsFast<Float>()
        val enterSlide = CpMotion.spatial<IntOffset>()
        val exitSlide = CpMotion.spatialFast<IntOffset>()
        AnimatedContent(
            targetState = activeLine,
            transitionSpec = {
                (fadeIn(enterFade) + slideInVertically(enterSlide) { h -> h * 2 / 5 }) togetherWith
                    (fadeOut(exitFade) + slideOutVertically(exitSlide) { h -> -h / 3 })
            },
            label = "expressiveKaraokeLine",
        ) { line ->
            val lineText = line?.let { RubyText.strip(it.text) }?.takeIf(String::isNotBlank)
                ?: fallbackLabel
            val annotated = buildAnnotatedString {
                append(lineText)
                if (line != null && line.words.isNotEmpty()) {
                    addStyle(SpanStyle(color = dim), 0, length)
                    sweepWords(lineText, line.words, position, dim, bright)
                }
            }
            CpText(
                annotated,
                modifier = Modifier.fillMaxWidth().testTag("player-current-lyric"),
                style = MaterialTheme.typography.titleLarge.copy(
                    fontSize = fontSize,
                    lineHeight = fontSize * 1.32f,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.sp,
                ),
                color = if (line != null) bright else colors.onSurfaceVariant,
                maxLines = maxLines,
                reveal = if (maxLines == 1) CpTextReveal.Marquee else CpTextReveal.None,
                isJapanese = isLineJapanese,
            )
        }
        if (!compact && secondaryText.isNotBlank()) {
            CpText(
                secondaryText,
                modifier = Modifier.fillMaxWidth().testTag("player-secondary-lyric"),
                style = MaterialTheme.typography.bodySmall.copy(fontSize = fontSize * 0.62f),
                color = colors.onSurfaceVariant.copy(alpha = 0.78f),
                maxLines = 1,
                reveal = CpTextReveal.Marquee,
                isJapanese = isSecondaryJapanese,
            )
        }
    }
}

/** 命中当前行：先找「时间窗真正覆盖现在」的行，再退回「最近一个已开始的行」。 */
private fun activeIndexAt(lines: List<SyncedLyricLine>, positionMs: Long): Int {
    if (lines.isEmpty()) return -1
    val exact = lines.indexOfFirst { line ->
        !line.isBackground && line.time <= positionMs && (line.endTime?.let { positionMs < it } ?: false)
    }
    if (exact >= 0) return exact
    return lines.indexOfLast { !it.isBackground && it.time <= positionMs }
}

/**
 * 按词级时间戳把已唱部分扫亮。
 *
 * ## 为什么是「按字符」而不是「按词」
 *
 * YRC / TTML 的 `SyncedWord` 粒度既可能是一个英文词，也可能是整句 CJK（无逐字时）。
 * 只按词上色的话，中文长句会「啪」地整段亮起；按字符线性插值则给出连续的扫光，
 * 一粒字的宽度只有几 dp，肉眼已经分辨不出台阶。
 *
 * ## 定位
 *
 * 优先用游标 `startsWith`（词序列通常就是正文的子序列，O(n) 且不会错位）；
 * 对不上（注音标记、空格被 strip 掉等）才退回 `indexOf` 搜索。两个都失败就跳过该词，
 * 绝不「大概对齐」。
 */
private fun AnnotatedString.Builder.sweepWords(
    text: String,
    words: List<SyncedLyricLine.SyncedWord>,
    positionMs: Long,
    dim: Color,
    bright: Color,
) {
    var cursor = 0
    words.forEach { word ->
        val wordText = RubyText.strip(word.text)
        if (wordText.isEmpty()) return@forEach
        val start = when {
            text.startsWith(wordText, cursor) -> cursor
            else -> text.indexOf(wordText, cursor)
        }
        if (start < 0) return@forEach
        val end = start + wordText.length
        cursor = end
        val duration = (word.endTime - word.beginTime).coerceAtLeast(1L)
        when {
            positionMs >= word.endTime -> addStyle(SpanStyle(color = bright), start, end)
            positionMs > word.beginTime -> {
                val fraction = ((positionMs - word.beginTime).toFloat() / duration).coerceIn(0f, 1f)
                val charCount = wordText.length
                if (charCount <= 1) {
                    addStyle(SpanStyle(color = lerpColor(dim, bright, fraction)), start, end)
                } else {
                    val scaled = fraction * charCount
                    val litChars = scaled.toInt().coerceIn(0, charCount)
                    if (litChars > 0) addStyle(SpanStyle(color = bright), start, start + litChars)
                    if (litChars < charCount) {
                        val charFraction = (scaled - litChars).coerceIn(0f, 1f)
                        addStyle(
                            SpanStyle(color = lerpColor(dim, bright, charFraction)),
                            start + litChars,
                            start + litChars + 1,
                        )
                    }
                }
            }
        }
    }
}
