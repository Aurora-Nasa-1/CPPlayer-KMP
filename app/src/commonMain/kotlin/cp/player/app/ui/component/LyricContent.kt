package cp.player.app.ui.component

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import cp.player.app.ui.util.DesktopShell
import androidx.compose.ui.text.style.TextMotion
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToLong
import com.mocharealm.accompanist.lyrics.core.model.ISyncedLine
import com.mocharealm.accompanist.lyrics.core.model.SyncedLyrics
import com.mocharealm.accompanist.lyrics.core.model.karaoke.KaraokeAlignment
import com.mocharealm.accompanist.lyrics.core.model.karaoke.KaraokeLine
import com.mocharealm.accompanist.lyrics.core.model.karaoke.KaraokeSyllable
import com.mocharealm.accompanist.lyrics.core.model.synced.SyncedLine
import cp.player.app.LyricsAlignmentMode
import cp.player.app.i18n.cpStrings
import cp.player.app.ui.theme.cpElevatedSurface
import cp.player.app.ui.theme.LocalAppFontFamilies
import cp.player.app.ui.theme.LocalIsDarkTheme
import cp.player.app.ui.theme.withJapaneseTypesetting
import cp.player.core.lyrics.RubySegment
import cp.player.core.lyrics.RubyText
import cp.player.core.playback.LyricAlignment
import cp.player.core.playback.LyricsState
import cp.player.core.playback.PlaybackUiState
import cp.player.core.playback.SyncedLyricLine
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import androidx.compose.ui.graphics.Color

/**
 * 注音（振り仮名）相对正文的字号比例。
 *
 * `accompanist-lyrics-ui` 2.0.1 会为注音单独预留行高（`phoneticHeight`）并计算相邻音节防重叠间距
 * （`phoneticWordGap`），因此采用接近标准日文排版（0.4~0.5）的 0.42 比例，清晰易读且不遮挡上一行。
 */
private const val RubyFontRatio = 0.42f

/** Shared lyric typography; the compact preview retains its user-selected size. */
internal fun TextStyle.lyricLineStyle(fontSize: TextUnit = 28.sp): TextStyle = copy(
    fontSize = fontSize,
    fontWeight = FontWeight.Bold,
    lineHeight = fontSize * (36f / 28f),
    textMotion = TextMotion.Animated,
)

/**
 * 歌词显示组件（KMP 版使用官方 accompanist-lyrics-ui 移植）。
 *
 * @param immersiveEnabled 兼容保留参数（已停用自动放大）。
 * @param onImmersiveChange 沉浸态变化回调。
 */
@Composable
fun LyricContent(
    state: PlaybackUiState,
    positionFlow: Flow<Long>? = null,
    initialPositionMs: Long = state.positionMs,
    showTranslation: Boolean = true,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(vertical = 60.dp, horizontal = 8.dp),
    /** 无歌词时的换源入口（跳「歌词来源」页）。null = 不显示入口。 */
    onChangeSource: (() -> Unit)? = null,
    immersiveEnabled: Boolean = false,
    lineFontSize: TextUnit = 28.sp,
    focusedPaneStyle: Boolean = false,
    onImmersiveChange: ((Boolean) -> Unit)? = null,
) {
    val lyricState = state.lyrics
    val lines = (lyricState as? LyricsState.Success)?.lines.orEmpty()
    val s = cpStrings()

    if (lines.isEmpty()) {
        val label = when (lyricState) {
            LyricsState.Loading -> s.player.lyricsLoading
            LyricsState.NoLyrics -> s.player.lyricsEmpty
            is LyricsState.Error -> s.player.lyricsError(lyricState.message)
            else -> s.player.lyricsIdle
        }

        // 「没词」是用户最想换源或亲手打轴的时刻：用完整的 M3E 空状态承接。
        if (lyricState is LyricsState.NoLyrics) {
            val nav = cp.player.app.ui.navigation.LocalAppNavigator.current
            Box(modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
                ) {
                    CpEmptyState(
                        title = label,
                        message = s.playback.lyricsSourceNote,
                        icon = Icons.Filled.MusicNote,
                        actionLabel = onChangeSource?.let { s.lyricsPlugin.changeSourceAction },
                        onAction = onChangeSource,
                    )
                    if (state.currentTrack != null) {
                        androidx.compose.material3.FilledTonalButton(
                            onClick = { nav.pushRoot(cp.player.app.presentation.navigation.AppRoute.LyricSyncStudio) },
                            shape = androidx.compose.foundation.shape.CircleShape,
                        ) {
                            CpText(s.player.lyricSyncEmptyAction)
                        }
                    }
                }
            }
            return
        }

        Box(modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CpText(
                    label,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
        return
    }

    val appFonts = LocalAppFontFamilies.current
    val japaneseLyrics = remember(lines) { lines.any { RubyText.strip(it.text).hasLyricKana() } }
    // 用户是否开启日文注音假名开关、罗马音开关、自定义歌词对齐方式
    val showRubySetting by cp.player.app.AppModel.showRubyLyricsFlow.collectAsState()
    val showRomanizationSetting by cp.player.app.AppModel.showRomanizationLyricsFlow.collectAsState()
    val alignmentMode by cp.player.app.AppModel.lyricsAlignmentModeFlow.collectAsState()
    val wordSegmentation by cp.player.app.AppModel.lyricsWordSegmentationFlow.collectAsState()
    val rawHasRuby = remember(lines) {
        lines.any { line ->
            RubyText.hasRuby(line.text) || line.accompaniments.any { RubyText.hasRuby(it.text) }
        }
    }
    val hasRuby = rawHasRuby && showRubySetting
    val rawHasRomanization = remember(lines) {
        lines.any { line ->
            !line.romanization.isNullOrBlank() || line.accompaniments.any { !it.romanization.isNullOrBlank() }
        }
    }
    val hasRomanization = rawHasRomanization && showRomanizationSetting

    val syncedLyrics = remember(lines, hasRuby, rawHasRuby, hasRomanization, alignmentMode) {
        val iLines = lines.map { l ->
            l.toUiSyncedLine(
                hasRuby = hasRuby,
                rawHasRuby = rawHasRuby,
                showRomanization = hasRomanization,
                alignmentMode = alignmentMode,
            )
        }
        SyncedLyrics(lines = iLines)
    }

    val currentTrackId = state.currentTrack?.id
    // ⚠️ 逐字（Karaoke）动画的帧率**完全由这个位置源决定**。这里有两件事要同时做对，
    // 缺一件就只剩 5 Hz：
    //
    // ① **位置要平滑**：见 [SmoothPositionSource]。
    // ② **位置要被 Compose 观察到**：见下方 [smoothPosition] 与那段 ticker。
    //
    // 以 currentTrackId 为 key，曲目切换时立即建立全新时钟源，彻底重置旧曲外推状态。
    val startingPosition = if (positionFlow != null) initialPositionMs else state.positionMs
    val positionSource = remember(currentTrackId, positionFlow) { SmoothPositionSource() }
    val smoothPosition = remember(positionSource) { mutableLongStateOf(startingPosition) }
    val playbackPosition = key(currentTrackId, positionFlow) {
        positionFlow?.collectAsState(initial = initialPositionMs) ?: rememberUpdatedState(state.positionMs)
    }
    val isPlaying = rememberUpdatedState(state.isPlaying)

    // Observe backend samples outside composition; publish paused seeks even without a frame ticker.
    LaunchedEffect(positionSource) {
        snapshotFlow { playbackPosition.value to isPlaying.value }.collect { (position, playing) ->
            positionSource.update(position, playing)
            if (!playing) smoothPosition.longValue = position
        }
    }

    // 播放中逐帧把外推位置写进 [smoothPosition]。
    //
    // ⚠️ 写成「每帧写 State」而不是「每帧重组」：这个 State **只在 provider 的 lambda
    // 里被读**，而 lambda 在**绘制阶段**执行 ⇒ 每帧只触发**重绘**，不触发重组。
    // 反过来若让 Composable 自己读它，就是每帧重组整棵歌词子树（含文本测量），
    // 代价高一个数量级。
    //
    // 用 `withFrameNanos`（逐帧时钟）而不是 `delay(16)`：后者与显示刷新率不同步，
    // 会稳定丢 / 叠帧，反而更抖。
    // 窗口隐藏到托盘后不再逐帧外推：`withFrameNanos` 每帧都会让窗口请求新帧，
    // 看不见的窗口没必要维持这个循环。恢复可见时 effect 重启，位置会立刻刷新。
    LaunchedEffect(positionSource, state.isPlaying, DesktopShell.isWindowHidden) {
        if (!state.isPlaying || DesktopShell.isWindowHidden) return@LaunchedEffect
        while (true) {
            withFrameNanos { smoothPosition.longValue = positionSource.currentMs() }
        }
    }

    // ⚠️ 歌词字体路由策略：
    // - 所有行（含普通行：lyrics-ui 2.0.1 在准备阶段会把 SyncedLine 转成单音节 KaraokeLine）
    //   都进 lyrics-ui 的 profile 分派：含汉字/假名的音节由 [ScriptFontLyricsProfile] 切 span
    //   （日文 → Noto Sans JP，中文 → MiSans，同句拉丁 → Google Sans Flex）；纯拉丁音节
    //   落到库内置 FallbackProfile，**原样沿用 normalStyle / accompanimentStyle 的 fontFamily**。
    // - 因此 normalStyle / accompanimentStyle 的 fontFamily 必须是拉丁家族（Google Sans Flex），
    //   绝不能按整首歌的语言换成 Noto Sans JP / MiSans：那会让日文 / 中文歌里的英文行
    //   （或只夹了一句中日文的英文歌）整首英文都变成 CJK 字体。
    // - 中日文由 profile 的逐 run span 负责，不需要在行级样式上绑 CJK 家族。
    val currentTextStyle = MaterialTheme.typography.headlineMedium
    val normalStyle = remember(currentTextStyle, japaneseLyrics, wordSegmentation, lineFontSize) {
        currentTextStyle.lyricLineStyle(lineFontSize)
            .forLyricLanguage(japaneseLyrics, wordSegmentation)
    }

    val accompanimentStyle = remember(currentTextStyle, japaneseLyrics, wordSegmentation, lineFontSize) {
        currentTextStyle.copy(
            fontSize = lineFontSize * (20f / 28f),
            fontWeight = FontWeight.Bold,
            textMotion = TextMotion.Animated,
        ).forLyricLanguage(japaneseLyrics, wordSegmentation)
    }

    // 注音（振り仮名）的字号：正文的 0.42 倍，由库预留行高并画在音节正上方。
    // 没有注音时这一档仍是「行级罗马音」的字号（正文的一半），两者不要混用同一个值。
    val basePhoneticStyle = MaterialTheme.typography.bodyMedium
    val phoneticTextStyle = remember(
        basePhoneticStyle, hasRuby, hasRomanization, japaneseLyrics, wordSegmentation, appFonts, lineFontSize,
    ) {
        val useRubyMetrics = hasRuby && !hasRomanization
        val size = if (useRubyMetrics) RubyFontRatio else 0.5f
        val base = basePhoneticStyle.copy(
            fontSize = lineFontSize * size,
            lineHeight = lineFontSize * (if (useRubyMetrics) 0.50f else 0.7f),
            fontWeight = if (useRubyMetrics) FontWeight.Medium else basePhoneticStyle.fontWeight,
            letterSpacing = if (useRubyMetrics) 0.sp else basePhoneticStyle.letterSpacing,
        ).forLyricLanguage(japaneseLyrics, wordSegmentation)
        if (useRubyMetrics && japaneseLyrics && appFonts.japanese != null) {
            base.copy(fontFamily = appFonts.japanese)
        } else {
            base
        }
    }

    // 逐 run 的字体路由（唯一实例：库按它切分组，每次重组新建会让整份歌词重新测量）。
    // 注入 japaneseLyrics，使分词后的单个日文汉字词/音节均能准确路由到 Noto Sans JP。
    val latinFamily = currentTextStyle.fontFamily

    val lyricOffsetMs = if (!currentTrackId.isNullOrBlank()) {
        cp.player.app.ui.util.LyricOffsetManager.getOffset(currentTrackId)
    } else 0L
    var showOffsetDialog by remember { mutableStateOf(false) }

    // 读 [smoothPosition] 而不是直接读 positionSource：只有读 State 才能在绘制阶段
    // 登记观察，让库每帧重绘。同时叠加当前歌曲的歌词偏移量。见 [smoothPosition] 的注释。
    val currentPositionProvider = remember(smoothPosition, lyricOffsetMs) {
        { (smoothPosition.longValue + lyricOffsetMs).toInt() }
    }

    val isDark = LocalIsDarkTheme.current

    Box(modifier.fillMaxSize()) {
        PlatformKaraokeLyricsView(
            currentTrackId = currentTrackId,
            syncedLyrics = syncedLyrics,
            currentPositionProvider = currentPositionProvider,
            onLineClicked = { line -> onSeek((line.start.toLong() - lyricOffsetMs).coerceAtLeast(0L)) },
            normalStyle = normalStyle,
            accompanimentStyle = accompanimentStyle,
            phoneticTextStyle = phoneticTextStyle,
            textColor = if (focusedPaneStyle && isDark) Color.White else MaterialTheme.colorScheme.onSurface,
            focusedPaneStyle = focusedPaneStyle,
            isDark = isDark,
            showTranslation = showTranslation,
            showPhonetic = hasRuby || hasRomanization,
            appFonts = appFonts,
            japaneseLyrics = japaneseLyrics,
            latinFamily = latinFamily,
            modifier = Modifier.fillMaxSize(),
        )

        // 若当前曲目设置了歌词偏移，在右上角提供轻量提示胶囊
        if (lyricOffsetMs != 0L) {
            androidx.compose.material3.Surface(
                onClick = { showOffsetDialog = true },
                shape = MaterialTheme.shapes.small,
                color = cpElevatedSurface().copy(alpha = 0.85f),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 16.dp, end = 16.dp),
            ) {
                androidx.compose.foundation.layout.Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(4.dp),
                ) {
                    androidx.compose.material3.Icon(
                        androidx.compose.material.icons.Icons.Filled.MusicNote,
                        contentDescription = null,
                        modifier = Modifier.size(12.dp),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    CpText(
                        text = s.player.lyricOffsetBadge(lyricOffsetMs),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }

    val curTrack = state.currentTrack
    if (showOffsetDialog && curTrack != null) {
        LyricOffsetDialog(
            track = curTrack,
            onDismiss = { showOffsetDialog = false },
        )
    }
}

/**
 * 按整首歌词的**语言**补上排版标签，**不动字体**。
 *
 * 字体是逐 run 的事：交给 [ScriptFontLyricsProfile] 在歌词库内部按脚本切 span，
 * 同一句里的 `Tokyo 東京` 才能是两家字体。这里只做 `TextStyle` 装得下的那一件事 ——
 * 语言标签与 OpenType 特性：
 *
 * - 日语（开关打开时）→ `lang=ja-JP` + `palt`（禁则处理与假名比例排版）
 * - 其余 → 原样
 *
 * ⚠️ 这里**不要**再 `copy(fontFamily = …)`。改造前是整行换家族的，后果是日语歌词里的
 * 英文、数字、ASCII 标点全部落到 Noto Sans JP 的字形（`buildAppStyledText` 里
 * `TextScript.LATIN` 的语义是「沿用样式的默认家族」）—— 那正是本次要修的 bug。
 *
 * 注音（`phoneticTextStyle`）也走这里：假名的注音串本身含假名，会命中
 * `containsKana` 拿到 `palt`；它的字体同样由 span 路由。
 */
private fun LyricAlignment.toKaraokeAlignment(): KaraokeAlignment = when (this) {
    LyricAlignment.START -> KaraokeAlignment.Start
    LyricAlignment.END -> KaraokeAlignment.End
    LyricAlignment.UNSPECIFIED -> KaraokeAlignment.Unspecified
}

private fun resolveUiAlignment(
    lineAlignment: LyricAlignment,
    mode: LyricsAlignmentMode,
): KaraokeAlignment = when (mode) {
    LyricsAlignmentMode.START -> KaraokeAlignment.Start
    LyricsAlignmentMode.END -> KaraokeAlignment.End
    LyricsAlignmentMode.AUTO -> lineAlignment.toKaraokeAlignment()
}

private fun SyncedLyricLine.toUiAccompanimentLine(
    parentAlignment: LyricAlignment,
    hasRuby: Boolean,
    rawHasRuby: Boolean,
    showRomanization: Boolean,
    alignmentMode: LyricsAlignmentMode,
): KaraokeLine.AccompanimentKaraokeLine {
    val st = time.toInt()
    val en = (endTime ?: (time + 5000L)).toInt()
    val safeEnd = maxOf(en, st + 1)
    val effectiveAlignment = if (alignment != LyricAlignment.UNSPECIFIED) alignment else parentAlignment
    val uiAlignment = resolveUiAlignment(effectiveAlignment, alignmentMode)
    val segments = if (hasRuby) RubyText.parse(text) else emptyList()
    val ruby = segments.any { it.reading != null }
    val phoneticText = if (showRomanization) romanization.orEmpty() else ""
    val syllables = when {
        ruby -> rubySyllables(segments, st, safeEnd, words)
        words.isNotEmpty() -> formatSyllablesWithSpacing(words, text, rawHasRuby)
        else -> listOf(
            KaraokeSyllable(
                content = if (rawHasRuby) RubyText.strip(text) else text,
                start = st,
                end = safeEnd,
                phonetic = "",
            )
        )
    }
    return KaraokeLine.AccompanimentKaraokeLine(
        syllables = syllables,
        translation = translation ?: "",
        alignment = uiAlignment,
        start = st,
        end = safeEnd,
        phonetic = phoneticText,
    )
}

private fun SyncedLyricLine.toUiSyncedLine(
    hasRuby: Boolean,
    rawHasRuby: Boolean,
    showRomanization: Boolean,
    alignmentMode: LyricsAlignmentMode,
): ISyncedLine {
    val st = time.toInt()
    val en = (endTime ?: (time + 5000L)).toInt()
    val safeEnd = maxOf(en, st + 1)
    val uiAlignment = resolveUiAlignment(alignment, alignmentMode)
    val requiresMainLineForAlignment = alignmentMode == LyricsAlignmentMode.END ||
        (alignmentMode == LyricsAlignmentMode.AUTO && alignment != LyricAlignment.UNSPECIFIED)
    val uiAccompaniments = accompaniments.map { bg ->
        bg.toUiAccompanimentLine(
            parentAlignment = alignment,
            hasRuby = hasRuby,
            rawHasRuby = rawHasRuby,
            showRomanization = showRomanization,
            alignmentMode = alignmentMode,
        )
    }
    val segments = if (hasRuby) RubyText.parse(text) else emptyList()
    val ruby = segments.any { it.reading != null }
    val phoneticText = if (showRomanization) romanization.orEmpty() else ""
    return when {
        // ① 有注音且开关开启：逐段切成音节，读音挂在音节上（库把它画在音节正上方）。
        ruby -> KaraokeLine.MainKaraokeLine(
            syllables = rubySyllables(segments, st, safeEnd, words),
            translation = translation ?: "",
            alignment = uiAlignment,
            start = st,
            end = safeEnd,
            phonetic = phoneticText,
            accompanimentLines = uiAccompaniments
        )
        // ② 有逐字时间：沿用原来的逐字渲染，若开启罗马音开关则显示行级罗马音。
        words.isNotEmpty() -> KaraokeLine.MainKaraokeLine(
            syllables = formatSyllablesWithSpacing(words, text, rawHasRuby),
            translation = translation ?: "",
            alignment = uiAlignment,
            start = st,
            end = safeEnd,
            phonetic = phoneticText,
            accompanimentLines = uiAccompaniments
        )
        // ③ 带右对齐/对唱对齐或伴唱轨的非逐字行：用单音节瞬间点亮承载 alignment / accompanimentLines。
        requiresMainLineForAlignment || uiAccompaniments.isNotEmpty() -> KaraokeLine.MainKaraokeLine(
            syllables = listOf(
                KaraokeSyllable(
                    content = if (rawHasRuby) RubyText.strip(text) else text,
                    start = st,
                    end = (st + 1).coerceAtMost(safeEnd),
                    phonetic = "",
                )
            ),
            translation = translation ?: "",
            alignment = uiAlignment,
            start = st,
            end = safeEnd,
            phonetic = phoneticText,
            accompanimentLines = uiAccompaniments
        )
        // ④ 普通行：若关闭注音开关但歌词含注音标记，剥离标记显示纯正文，并透传罗马音。
        else -> SyncedLine(
            content = if (rawHasRuby) RubyText.strip(text) else text,
            translation = translation ?: "",
            start = st,
            end = en,
            phonetic = phoneticText,
        )
    }
}

private fun TextStyle.forLyricLanguage(
    japanese: Boolean,
    wordSegmentation: Boolean,
): TextStyle =
    if (japanese && wordSegmentation) withJapaneseTypesetting() else this

/**
 * 为逐字音节构建 [KaraokeSyllable] 列表，并确保英文/拉丁词间空格不丢失。
 *
 * AMLL / Apple Music TTML 等格式中，词间空格可能作为单独的 XML 节点或者保留在整行文本中。
 * 若 syllables 之间缺少空格，渲染器会直接将单词粘连（如 "See you again" 变成 "Seeyouagain"）。
 * 此处根据词自身尾随空格、整行文本 [lineText] 的空格分布以及词界进行自动对齐与补偿。
 */
private fun formatSyllablesWithSpacing(
    words: List<SyncedLyricLine.SyncedWord>,
    lineText: String,
    rawHasRuby: Boolean,
): List<KaraokeSyllable> {
    if (words.isEmpty()) return emptyList()
    val strippedWords = if (rawHasRuby) {
        RubyText.stripParts(words.map { it.text })
    } else {
        words.map { it.text }
    }
    val fullLine = (if (rawHasRuby) RubyText.strip(lineText) else lineText).trim()
    var searchCursor = 0

    return words.mapIndexedNotNull { index, w ->
        val wst = w.beginTime.toInt()
        val wen = w.endTime.toInt().coerceAtLeast(wst)
        var text = strippedWords[index]
        if (text.isBlank()) return@mapIndexedNotNull null

        // 若不是行尾最后一词，且当前词末尾尚未携带空格：
        if (index < words.lastIndex && !text.endsWith(" ")) {
            val trimmed = text.trim()
            val pos = fullLine.indexOf(trimmed, searchCursor)
            if (pos >= 0) {
                val afterPos = pos + trimmed.length
                searchCursor = afterPos
                if (afterPos < fullLine.length && fullLine[afterPos] == ' ') {
                    text = "$text "
                }
            } else {
                // 词末与下一词首若均为字母/数字（如英文词），自动补偿词间空格
                val nextText = strippedWords[index + 1].trimStart()
                val lastChar = text.lastOrNull()
                val nextFirstChar = nextText.firstOrNull()
                if (lastChar != null && nextFirstChar != null &&
                    ((lastChar in 'a'..'z' || lastChar in 'A'..'Z' || lastChar in '0'..'9') &&
                     (nextFirstChar in 'a'..'z' || nextFirstChar in 'A'..'Z' || nextFirstChar in '0'..'9'))
                ) {
                    text = "$text "
                }
            }
        }

        KaraokeSyllable(
            content = text,
            start = wst,
            end = wen,
            phonetic = "",
        )
    }
}

/**
 * 把注音分段切成逐字音节，并给每段算起止时间。
 *
 * ## 为什么注音行要走「逐音节」而不是行级文本
 *
 * 库把 `KaraokeSyllable.phonetic` 画在**该音节正上方**（见 `SyllableLayout.phoneticLayoutResult`
 * 的绘制偏移），这正是假名注音要的位置；行级 `phonetic` 则画在整行下方，是罗马音的槽位。
 * 所以注音必须落到音节上。
 *
 * ## 时间怎么来
 *
 * - 词级时间戳**可用**时（`words` 拼起来与去掉标记后的正文完全一致）按词内线性插值 ——
 *   逐字高亮与注音的位置都对得上；
 * - 否则按**字数均分**整行时长。注音歌词多半是普通 LRC（没有逐字时间），
 *   这时均分已经是最合理的近似，而且比「整行同一时刻亮起」更像逐字。
 *
 * ⚠️ 不能直接拿 `words` 当分段：注音标记会占字符位，词边界与去标记后的正文对不上，
 * 硬拼会错位。对不上就整行均分，绝不「大概对齐」。
 */
private fun rubySyllables(
    segments: List<RubySegment>,
    lineStart: Int,
    lineEnd: Int,
    words: List<SyncedLyricLine.SyncedWord>,
): List<KaraokeSyllable> {
    val visible = segments.filter { it.base.isNotEmpty() }
    val total = visible.sumOf { it.base.length }
    if (total == 0) return emptyList()
    // 行 endTime 是「焦点窗口」（到下一行起唱），不是「扫光结束」。
    // 逐字行必须用最后一个字的 endTime 收尾，否则注音音节会在演唱空隙里继续高亮。
    val timingEnd = words.lastOrNull()?.endTime?.toInt() ?: lineEnd
    val span = (timingEnd - lineStart).coerceAtLeast(1)

    val strippedWords = if (words.isNotEmpty()) RubyText.stripParts(words.map { it.text }) else emptyList()
    val useWords = words.isNotEmpty() &&
        strippedWords.joinToString("") == visible.joinToString("") { it.base }

    fun timeAt(offset: Int): Int {
        if (!useWords) return lineStart + span * offset / total
        var acc = 0
        for (i in words.indices) {
            val len = strippedWords[i].length
            if (len > 0 && offset < acc + len) {
                val w = words[i]
                val frac = (offset - acc).toFloat() / len
                return (w.beginTime + (w.endTime - w.beginTime) * frac).toInt()
            }
            acc += len
        }
        return timingEnd
    }

    var acc = 0
    return visible.map { seg ->
        val start = timeAt(acc)
        acc += seg.base.length
        val end = timeAt(acc).coerceAtLeast(start)
        KaraokeSyllable(
            content = seg.base,
            start = start,
            end = end,
            phonetic = seg.reading ?: "",
        )
    }
}

/**
 * 把「每 200 ms 才刷新一次的权威位置」外推成「每次读取都前进的平滑位置」。
 *
 * 这是一个**纯计算**的位置源：不持有 Compose 状态、不触发重组。库每帧调用
 * [currentMs] 时，它用「最新权威采样值 + 自该采样起经过的墙钟时间」现算。
 *
 * ## 为什么重锚点不能「硬跳」（本次修复的核心）
 *
 * 旧实现每次收到新采样就把锚点硬重置到采样值。但采样值是引擎在**轮询时刻**测的，
 * 锚点却要到「跨线程分发 → UI 重组」之后（晚 4~20 ms 且抖动）才生效——
 * 新锚点通常落后于已外推的值几~十几毫秒。[currentMs] 的单调不减约束把这回拉
 * 变成**停顿**：逐帧重绘没问题，但位置值每 200 ms 顿一下，逐字高亮「一格一格」。
 *
 * 现在的接法（音视频时钟同步的标准做法——**误差渐消**）：
 * - 锚点照常更新，但把「旧时间线此刻应有的值 − 新锚点」记为补偿量叠加在输出上，
 *   按指数衰减（时间常数 [DecayTauMs]）在 ~1 s 内归零。输出曲线**连续**
 *   （值与速率都连续，锚点生效的那一帧输出与不更新锚点时一致），
 *   代价只是速率在周期内波动 < ±10 %，肉眼无感；
 * - 偏差超过 [HardJumpThresholdMs]（seek / 换曲 / 长卡顿）仍立即跟随，
 *   恢复播放、首次采样同样立即跟随。
 *
 * ## 其余设计要点
 *
 * - **暂停即停**：`isPlaying = false` 时不外推，位置钉在权威值上。
 * - **单调不减**：外推值永不小于已返回过的值；权威值回退（seek）才允许跟随下降。
 * - 外推上限 [MaxExtrapolationMs]：引擎卡顿迟迟没有新采样时宁可短暂停住，
 *   也不让歌词跑在声音前面太多。
 * - 时间基准用单调钟（[nowNanos]，默认 [System.nanoTime]），不受系统时钟调整影响；
 *   可注入假时钟以便测试。
 *
 * 为什么**外推本身**必须是纯计算（而不是「一边外推一边把结果写回自己」）：
 * 1. 若让 Composable 直接读外推状态，整个歌词子树会**每帧重组**；而歌词本来只需要重绘。
 *    （所以 `LyricContent` 里是把外推结果**发布**到一个 State，且**只**在 provider 的
 *    lambda 里读它 —— 那是在绘制阶段执行，于是每帧只重绘、不重组。）
 * 2. 外推是**单向**的：只由 [update] 收权威值、只由 [currentMs] 出外推值，
 *    两者不互写，就没有「轮询边界上位置倒退再前进」的竞争。
 */
internal class SmoothPositionSource(
    /** 单调时钟读数（纳秒）。测试注入假时钟；生产用 [cp.player.core.util.monotonicTimeNanos]。 */
    private val nowNanos: () -> Long = { cp.player.core.util.monotonicTimeNanos() },
) {

    /** 最近一次权威采样值（毫秒）。 */
    private var authoritativeMs: Long = 0L

    /** 采到 [authoritativeMs] 时的单调时钟读数（纳秒）；0 表示尚未采过。 */
    private var sampledAtNanos: Long = 0L

    /** 是否处于播放态 —— 只有播放态才外推。 */
    private var playing: Boolean = false

    /** 已对外返回过的最大值，用于保证单调不减。 */
    private var lastReturnedMs: Long = Long.MIN_VALUE

    /**
     * 渐消补偿（毫秒，Double 以免每帧取整产生台阶）：叠加在「锚点外推值」上，
     * 按指数衰减到 0。收敛性：每个采样周期（~200 ms）误差衰减 e^(-200/300) ≈ 0.51，
     * 稳态误差 ≈ 2× 单周期链路抖动（~±10 ms），不发散。
     */
    private var correctionMs: Double = 0.0

    /**
     * 收录一次权威采样，或同步播放 / 暂停状态。
     *
     * 同一个值重复调用（重组但位置没变）不会重置时间基准 —— 否则外推会被
     * 频繁的重组不断「归零」，进度条就永远走不动。
     */
    fun update(positionMs: Long, isPlaying: Boolean) {
        val positionChanged = positionMs != authoritativeMs
        val resuming = isPlaying && !playing
        if (sampledAtNanos != 0L && !positionChanged && !resuming && playing == isPlaying) return

        // 与「当前应输出的值」比较（含补偿），才是与输出连续性一致的语义。
        val bigJump = sampledAtNanos != 0L && positionChanged &&
            kotlin.math.abs(positionMs - rawExtrapolatedMs()) > HardJumpThresholdMs

        if (resuming || bigJump || sampledAtNanos == 0L) {
            // 恢复播放 / 大偏差（seek、换曲、长卡顿）/ 首次采样：立即跟随。
            correctionMs = 0.0
            authoritativeMs = positionMs
            sampledAtNanos = nowNanos()
            // 权威值回退（seek / 换曲）时放弃单调约束，允许跟随下降。
            if (positionMs < lastReturnedMs) lastReturnedMs = Long.MIN_VALUE
        } else if (positionChanged) {
            if (playing) {
                // 播放中的常规小步进：让输出**连续**地滑向新锚点。
                // 补偿 = 「旧时间线此刻应有的值」− 新锚点（含自上帧起的推进量）。
                // ⚠️ 不能用上一帧的输出当基准：update 与下一次读取几乎同刻发生
                // （elapsed≈0），那会让输出恰好停在上一帧的值上 —— 每 200ms 停一帧。
                // 用 rawExtrapolatedMs() 后，本帧（elapsed≈0）的输出与不更新锚点时
                // 完全一致，值与速率都连续，误差交给指数衰减去消。
                // clamp 只是防御；正常误差 ≤ 阈值才走到这里。
                correctionMs = (rawExtrapolatedMs() - positionMs)
                    .coerceIn(-HardJumpThresholdMs, HardJumpThresholdMs)
            }
            authoritativeMs = positionMs
            sampledAtNanos = nowNanos()
        }
        playing = isPlaying
    }

    /** 当前平滑位置（毫秒）。库每帧调用。 */
    fun currentMs(): Long {
        val smooth = rawExtrapolatedMs().roundToLong().coerceAtLeast(lastReturnedMs)
        lastReturnedMs = smooth
        return smooth
    }

    /**
     * 当前外推值（未取整、未做单调钳制）：
     * 暂停/未采样时钉在「max(权威值, 已返回值)」上；播放中为
     * `权威值 + 经过时间(钳到 [MaxExtrapolationMs]) + 渐消补偿`。
     */
    private fun rawExtrapolatedMs(): Double {
        if (!playing || sampledAtNanos == 0L) {
            return maxOf(authoritativeMs, lastReturnedMs).toDouble()
        }
        val elapsedMs = (nowNanos() - sampledAtNanos) / 1_000_000.0
        val clamped = elapsedMs.coerceIn(0.0, MaxExtrapolationMs.toDouble())
        val correction = correctionMs * kotlin.math.exp(-clamped / DecayTauMs)
        return authoritativeMs + clamped + correction
    }

    private companion object {
        /** 外推上限：200ms 轮询周期 + 100ms 余量。 */
        const val MaxExtrapolationMs = 300L

        /** 超过该偏差视为 seek / 换曲级跳变，立即跟随、不做渐消。 */
        const val HardJumpThresholdMs = 250.0

        /** 渐消时间常数：每 200ms 采样周期误差衰减约一半。 */
        const val DecayTauMs = 300.0
    }
}

@Composable
internal expect fun PlatformKaraokeLyricsView(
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
    appFonts: cp.player.app.ui.theme.AppFontFamilies,
    japaneseLyrics: Boolean,
    latinFamily: FontFamily?,
    modifier: Modifier,
)
