package cp.player.app.ui.component

import androidx.compose.foundation.MarqueeAnimationMode
import androidx.compose.foundation.MarqueeSpacing
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import cp.player.app.ui.theme.LocalAppFontFamilies
import cp.player.app.ui.theme.buildAppStyledText
import cp.player.app.ui.theme.localizedForLanguage

/**
 * 控制下游 [CpText] 是否默认「完整显示」而非单行截断。
 *
 * 当处于完整显示模式时（如详情正文、评论正文、聊天消息正文等）：
 * - [CpText.maxLines] 默认值放开为 [Int.MAX_VALUE]（调用方若显式传参仍可覆盖）；
 * - [CpText.overflow] 默认值变为 [TextOverflow.Clip]；
 * - [CpText.reveal] 默认值变为 [CpTextReveal.None]。
 *
 * 列表摘要 / 标题等场景不在该作用域内，继续保持单行截断（maxLines = 1 + 省略号/悬停浮出）。
 */
val LocalCpTextFullDisplay = compositionLocalOf { false }

/**
 * 为 [content] 树中的所有 [CpText] 提供「完整显示」正文模式。
 */
@Composable
fun ProvideCpTextFullDisplay(
    fullDisplay: Boolean = true,
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(LocalCpTextFullDisplay provides fullDisplay, content = content)
}

/**
 * 文本溢出揭示策略。
 *
 * 决定「文本被截断之后，用户还能不能读到完整内容」。[CpText] 只在**真的溢出**时
 * 才按这个策略挂额外的东西 —— 没截断的文本不挂任何 modifier，零开销。
 */
enum class CpTextReveal {
    /** 不揭示：只按 [CpEllipsisMode] 截断。静态观感与治理前完全一致。 */
    None,

    /**
     * 指针悬停时浮出完整文本。
     *
     * 无指针设备的平台不会派发 hover（触屏手指按下去也不算），天然退化为 [None]。
     */
    Hover,

    /**
     * 溢出即横向滚动（跑马灯）。
     *
     * ⚠️ **只允许用在"焦点位"**（正在播放的歌名、当前详情页标题）。列表里若每行都滚，
     * 一屏十几个动画同时跑既吃帧率又像屏保 —— 所以走 [Auto] 时只有 [CpText.emphasized]
     * 为真才会选中本档，而焦点位在一个界面里天然只有一个，等于自带限流。
     */
    Marquee,

    /** 默认：焦点位（[CpText.emphasized]）→ [Marquee]，其余 → [Hover]。 */
    Auto,
}

/**
 * 省略号落点。
 *
 * 只影响「省略号出现在哪」，**不影响容器宽高、行数、字号** —— 这是「保留原有视觉」
 * 的底线：[Tail] 是治理前的写法，用它就逐像素一致。
 */
enum class CpEllipsisMode {
    /** 尾部省略（治理前的默认写法）。新接入点一律先用这个，视觉零变化。 */
    Tail,

    /** 中间省略：首尾各留一半（`一个很长…的歌单名`）。 */
    Middle,

    /** 保留尾部扩展名（`一个非常非常长的歌….flac`）。没有可信扩展名时退化为 [Tail]。 */
    Filename,
}

/**
 * 单行文本的省略号占几个字符位的估算值。
 *
 * 二分测的是**字符数**，而字符宽度不等宽（中英混排尤甚），所以这里只是个起点；
 * 最终落点由 [fitText] 实测宽度决定。
 */
private const val ELLIPSIS_CHAR = '…'

/** 扩展名最多按几个字符认（`.flac` = 5）。再长多半不是扩展名而是名字里的点号。 */
private const val MAX_EXTENSION_LEN = 6

/**
 * 文本统一入口：在容器尺寸不变的前提下处理文本截断（[CpEllipsisMode]）与交互揭示（[CpTextReveal]）。
 *
 * ⚠️ 溢出检测在 `onTextLayout` 中单向置位（由 `remember` key 重置）以避免无限重组；
 * 截断或揭示策略在检测到溢出的下一帧生效。
 *
 * @param emphasized 为 true 时才允许自动滚动跑马灯（[CpTextReveal.Marquee]）。
 * @param marqueeEnabled 是否允许自动滚动（默认 true；false 时降级为悬停浮出）。
 */
@Composable
fun CpText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
    color: Color = Color.Unspecified,
    fontWeight: FontWeight? = null,
    maxLines: Int = if (LocalCpTextFullDisplay.current) Int.MAX_VALUE else 1,
    reveal: CpTextReveal = if (LocalCpTextFullDisplay.current) CpTextReveal.None else CpTextReveal.Auto,
    ellipsisMode: CpEllipsisMode = CpEllipsisMode.Tail,
    emphasized: Boolean = false,
    marqueeEnabled: Boolean = true,
    textAlign: TextAlign? = null,
    minLines: Int = 1,
    fontSize: TextUnit? = null,
    onTextLayout: ((TextLayoutResult) -> Unit)? = null,
    overflow: TextOverflow = if (LocalCpTextFullDisplay.current) TextOverflow.Clip else TextOverflow.Ellipsis,
    softWrap: Boolean = true,
    lineHeight: TextUnit = TextUnit.Unspecified,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    fontStyle: FontStyle? = null,
    textDecoration: TextDecoration? = null,
    fontFamily: FontFamily? = null,
    isJapanese: Boolean? = null,
    autoSize: CpTextAutoSize? = null,
) {
    // 字重 / 字号 / 行距等参与测量，颜色不影响宽度 ⇒ 合入样式。
    val merged = when {
        fontWeight != null && fontSize != null -> style.copy(fontWeight = fontWeight, fontSize = fontSize)
        fontWeight != null -> style.copy(fontWeight = fontWeight)
        fontSize != null -> style.copy(fontSize = fontSize)
        else -> style
    }.let { s ->
        var cur = s
        if (fontStyle != null) cur = cur.copy(fontStyle = fontStyle)
        if (fontFamily != null) cur = cur.copy(fontFamily = fontFamily)
        if (letterSpacing != TextUnit.Unspecified) cur = cur.copy(letterSpacing = letterSpacing)
        if (lineHeight != TextUnit.Unspecified) cur = cur.copy(lineHeight = lineHeight)
        if (textDecoration != null) cur = cur.copy(textDecoration = textDecoration)
        cur
    }
    // 含假名或显式指定日文的文本自动补上 `lang=ja` + `palt`（见 JapaneseText.kt）。
    val resolvedStyle = merged.localizedForLanguage(text, isJapanese)
    // 字体按字符脚本逐 run 切换：拉丁 / 数字 → Google Sans Flex，假名 → Noto Sans JP，
    // 汉字 / 全角标点 → MiSans 或 Noto Sans JP（声明与路由见 theme/FontStack.kt）。
    val families = LocalAppFontFamilies.current

    var hasVisualOverflow by remember(text, resolvedStyle, maxLines, autoSize) { mutableStateOf(false) }
    var maxWidthPx by remember(text, resolvedStyle, maxLines, autoSize) { mutableIntStateOf(0) }

    // 外部回调走 rememberUpdatedState：不把它放进 remember 的 key，否则调用方每次重组
    // 传进来的新 lambda 都会重建内部回调（并让下游的 Text 认为回调变了）。
    val externalLayout = rememberUpdatedState(onTextLayout)
    val onLayout = remember(text, resolvedStyle, maxLines, autoSize) {
        { layout: TextLayoutResult ->
            // ⚠️ 单向置位，见本组件 KDoc。宽度从 layoutInput 现取，不再额外测量一遍。
            if (!hasVisualOverflow && layout.hasVisualOverflow) {
                maxWidthPx = layout.layoutInput.constraints.maxWidth
                hasVisualOverflow = true
            }
            val cb = externalLayout.value
            if (cb != null) cb(layout)
        }
    }

    val measurer = rememberTextMeasurer()
    // 智能省略只对**单行**做：多行要按行切分，那属于「本来就该换行」的另一类问题。
    val smartEnabled = hasVisualOverflow && maxLines == 1 &&
        ellipsisMode != CpEllipsisMode.Tail &&
        maxWidthPx > 0 && maxWidthPx != Int.MAX_VALUE
    val shown = remember(measurer, text, resolvedStyle, families, maxWidthPx, ellipsisMode, smartEnabled, isJapanese) {
        if (smartEnabled) {
            // ⚠️ 测量时必须用**切好 run 的**文本：中文字符在 MiSans 与系统回退字体里的
            // 宽度不同，拿纯字符串量出来的宽度对不上真实渲染 ⇒ 省略号落点会偏。
            fitText(measurer, text, resolvedStyle, maxWidthPx, ellipsisMode) {
                buildAppStyledText(it, families, isJapanese = isJapanese)
            }
        } else {
            text
        }
    }
    // 截断之后再切 run：截断是按字符数二分出来的，先切再多段截会破坏 span 边界。
    val styled = remember(shown, families, isJapanese) { buildAppStyledText(shown, families, isJapanese = isJapanese) }

    val effective = when (reveal) {
        CpTextReveal.None -> CpTextReveal.None
        CpTextReveal.Hover -> CpTextReveal.Hover
        // ⚠️ [marqueeEnabled] 为 false 时降级为「悬停浮出」，**不是**关掉揭示：
        // 桌面上仍然能把全文读出来，只是不自动滚 —— 观感更安静，也不白跑动画。
        CpTextReveal.Marquee -> if (marqueeEnabled) CpTextReveal.Marquee else CpTextReveal.Hover
        CpTextReveal.Auto ->
            if (emphasized && marqueeEnabled) CpTextReveal.Marquee else CpTextReveal.Hover
    }

    val marquee = if (hasVisualOverflow && maxLines == 1 && effective == CpTextReveal.Marquee) {
        Modifier.cpMarquee()
    } else {
        Modifier
    }

    if (hasVisualOverflow && effective == CpTextReveal.Hover) {
        CpHoverReveal(fullText = text) {
            CpTextRender(
                text = styled,
                modifier = modifier,
                marquee = marquee,
                style = resolvedStyle,
                color = color,
                maxLines = maxLines,
                minLines = minLines,
                textAlign = textAlign,
                overflow = overflow,
                softWrap = softWrap,
                onTextLayout = onLayout,
                autoSize = autoSize,
            )
        }
    } else {
        CpTextRender(
            text = styled,
            modifier = modifier,
            marquee = marquee,
            style = resolvedStyle,
            color = color,
            maxLines = maxLines,
            minLines = minLines,
            textAlign = textAlign,
            overflow = overflow,
            softWrap = softWrap,
            onTextLayout = onLayout,
            autoSize = autoSize,
        )
    }
}

/**
 * [AnnotatedString] 版 [CpText]：保留原有样式注解并叠加字体栈与揭示治理。
 */
@Composable
fun CpText(
    text: AnnotatedString,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
    color: Color = Color.Unspecified,
    fontWeight: FontWeight? = null,
    maxLines: Int = if (LocalCpTextFullDisplay.current) Int.MAX_VALUE else 1,
    reveal: CpTextReveal = if (LocalCpTextFullDisplay.current) CpTextReveal.None else CpTextReveal.Auto,
    ellipsisMode: CpEllipsisMode = CpEllipsisMode.Tail,
    emphasized: Boolean = false,
    marqueeEnabled: Boolean = true,
    textAlign: TextAlign? = null,
    minLines: Int = 1,
    fontSize: TextUnit? = null,
    onTextLayout: ((TextLayoutResult) -> Unit)? = null,
    overflow: TextOverflow = if (LocalCpTextFullDisplay.current) TextOverflow.Clip else TextOverflow.Ellipsis,
    softWrap: Boolean = true,
    lineHeight: TextUnit = TextUnit.Unspecified,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    fontStyle: FontStyle? = null,
    textDecoration: TextDecoration? = null,
    fontFamily: FontFamily? = null,
    inlineContent: Map<String, InlineTextContent> = mapOf(),
    isJapanese: Boolean? = null,
    autoSize: CpTextAutoSize? = null,
) {
    val rawText = text.text
    val merged = when {
        fontWeight != null && fontSize != null -> style.copy(fontWeight = fontWeight, fontSize = fontSize)
        fontWeight != null -> style.copy(fontWeight = fontWeight)
        fontSize != null -> style.copy(fontSize = fontSize)
        else -> style
    }.let { s ->
        var cur = s
        if (fontStyle != null) cur = cur.copy(fontStyle = fontStyle)
        if (fontFamily != null) cur = cur.copy(fontFamily = fontFamily)
        if (letterSpacing != TextUnit.Unspecified) cur = cur.copy(letterSpacing = letterSpacing)
        if (lineHeight != TextUnit.Unspecified) cur = cur.copy(lineHeight = lineHeight)
        if (textDecoration != null) cur = cur.copy(textDecoration = textDecoration)
        cur
    }
    val resolvedStyle = merged.localizedForLanguage(rawText, isJapanese)
    val families = LocalAppFontFamilies.current

    // Karaoke color updates do not change glyph metrics. Resetting overflow for each
    // highlight would detach/restart basicMarquee on every playback update.
    val layoutSpans = remember(text) {
        text.spanStyles.mapNotNull { span ->
            val metrics = span.item.copy(color = Color.Unspecified, background = Color.Unspecified)
            if (metrics == SpanStyle()) null
            else AnnotatedString.Range(metrics, span.start, span.end, span.tag)
        }
    }
    var hasVisualOverflow by remember(rawText, layoutSpans, text.paragraphStyles, resolvedStyle, maxLines, autoSize) {
        mutableStateOf(false)
    }

    val externalLayout = rememberUpdatedState(onTextLayout)
    val onLayout = remember(rawText, layoutSpans, text.paragraphStyles, resolvedStyle, maxLines, autoSize) {
        { layout: TextLayoutResult ->
            if (!hasVisualOverflow && layout.hasVisualOverflow) {
                hasVisualOverflow = true
            }
            val cb = externalLayout.value
            if (cb != null) cb(layout)
        }
    }

    val styled = remember(text, families, isJapanese) { buildAppStyledText(text, families, isJapanese = isJapanese) }

    val effective = when (reveal) {
        CpTextReveal.None -> CpTextReveal.None
        CpTextReveal.Hover -> CpTextReveal.Hover
        CpTextReveal.Marquee -> if (marqueeEnabled) CpTextReveal.Marquee else CpTextReveal.Hover
        CpTextReveal.Auto -> if (emphasized && marqueeEnabled) CpTextReveal.Marquee else CpTextReveal.Hover
    }

    val marquee = if (hasVisualOverflow && maxLines == 1 && effective == CpTextReveal.Marquee) {
        Modifier.cpMarquee()
    } else {
        Modifier
    }

    if (hasVisualOverflow && effective == CpTextReveal.Hover) {
        CpHoverReveal(fullText = rawText) {
            CpTextRender(
                text = styled,
                modifier = modifier,
                marquee = marquee,
                style = resolvedStyle,
                color = color,
                maxLines = maxLines,
                minLines = minLines,
                textAlign = textAlign,
                overflow = overflow,
                softWrap = softWrap,
                inlineContent = inlineContent,
                onTextLayout = onLayout,
                autoSize = autoSize,
            )
        }
    } else {
        CpTextRender(
            text = styled,
            modifier = modifier,
            marquee = marquee,
            style = resolvedStyle,
            color = color,
            maxLines = maxLines,
            minLines = minLines,
            textAlign = textAlign,
            overflow = overflow,
            softWrap = softWrap,
            inlineContent = inlineContent,
            onTextLayout = onLayout,
            autoSize = autoSize,
        )
    }
}

/** 跑马灯左右边缘的渐隐宽度；窄容器下按宽度的 25% 封顶，避免吞掉正文。 */
private val MARQUEE_EDGE_FADE_WIDTH = 10.dp
private const val MARQUEE_EDGE_FADE_MAX_FRACTION = 0.25f

/**
 * 统一跑马灯配置：在 [basicMarquee] 外层叠加左右边缘小渐隐。
 */
private fun Modifier.cpMarquee(): Modifier = this
    .marqueeEdgeFade()
    .basicMarquee(
        iterations = Int.MAX_VALUE,
        // Immediately 而不是 WhileFocused：桌面端没有「焦点在这个文本上」这回事，
        // 用 WhileFocused 会一直不滚 —— 那就等于没治理。
        animationMode = MarqueeAnimationMode.Immediately,
        // ⚠️ 参数名是 repeatDelayMillis（两轮之间的停顿），1.12 起不再有 delayMillis
        // —— javap `MarqueeDefaults` 只导出 RepeatDelayMillis 可证。
        repeatDelayMillis = 1_200,
        spacing = MarqueeSpacing.fractionOfContainer(0.25f),
        velocity = 30.dp,
    )

/**
 * 为跑马灯文字的左右边缘叠加透明渐隐遮罩。
 *
 * 必须挂在 [basicMarquee] **之前**：这样拿到的 `size.width` 才是容器可见宽度，
 * 而不是跑马灯给内部 `Text` 下发的无限宽约束。用离屏层 + [BlendMode.DstIn]
 * 直接扣文字 alpha，不依赖背景色（流体背景、玻璃底、深浅主题、桌面小组件都适用）。
 */
private fun Modifier.marqueeEdgeFade(
    edgeWidth: Dp = MARQUEE_EDGE_FADE_WIDTH,
): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithCache {
        val fadePx = minOf(edgeWidth.toPx(), size.width * MARQUEE_EDGE_FADE_MAX_FRACTION)
        if (fadePx <= 0f || size.height <= 0f) {
            return@drawWithCache onDrawWithContent { drawContent() }
        }
        val leftFade = Brush.horizontalGradient(
            0f to Color.Transparent,
            1f to Color.Black,
            startX = 0f,
            endX = fadePx,
        )
        val rightStartX = size.width - fadePx
        val rightFade = Brush.horizontalGradient(
            0f to Color.Black,
            1f to Color.Transparent,
            startX = rightStartX,
            endX = size.width,
        )
        val edgeSize = Size(fadePx, size.height)
        val rightTopLeft = Offset(rightStartX, 0f)
        onDrawWithContent {
            drawContent()
            drawRect(
                brush = leftFade,
                topLeft = Offset.Zero,
                size = edgeSize,
                blendMode = BlendMode.DstIn,
            )
            drawRect(
                brush = rightFade,
                topLeft = rightTopLeft,
                size = edgeSize,
                blendMode = BlendMode.DstIn,
            )
        }
    }

/**
 * [CpText] 两个重载共用的渲染层。
 *
 * 只有 [autoSize] 非空时才额外包一层 [BoxWithConstraints]：普通文本必须保持
 * 「`Modifier` 直接挂在 `Text` 上」的原有布局路径，多一个 Box 就可能改变尺寸或对齐。
 *
 * [marquee] 刻意和 [modifier] 分开：它挂在内部 `Text` 上，这样 [BoxWithConstraints]
 * 拿到的仍是容器真实约束。否则跑马灯会把测量约束改成无限宽，缩字直接失效。
 */
@Composable
private fun CpTextRender(
    text: AnnotatedString,
    modifier: Modifier,
    marquee: Modifier,
    style: TextStyle,
    color: Color,
    maxLines: Int,
    minLines: Int,
    textAlign: TextAlign?,
    overflow: TextOverflow,
    softWrap: Boolean,
    inlineContent: Map<String, InlineTextContent> = emptyMap(),
    autoSize: CpTextAutoSize? = null,
    onTextLayout: (TextLayoutResult) -> Unit,
) {
    if (autoSize == null) {
        Text(
            text = text,
            modifier = modifier.then(marquee),
            style = style,
            color = color,
            maxLines = maxLines,
            minLines = minLines,
            textAlign = textAlign,
            overflow = overflow,
            softWrap = softWrap,
            inlineContent = inlineContent,
            onTextLayout = onTextLayout,
        )
        return
    }

    BoxWithConstraints(modifier = modifier) {
        val fittedStyle = rememberCpTextAutoSizeStyle(
            text = text,
            style = style,
            maxLines = maxLines,
            softWrap = softWrap,
            autoSize = autoSize,
            constraints = constraints,
        )
        Text(
            text = text,
            // 固定宽度 / weight 槽位里让文本占满，textAlign 才有意义；
            // 纯 wrap-content 场景保持按内容宽度布局，避免挤掉同行兄弟。
            modifier = (if (constraints.minWidth > 0) Modifier.fillMaxWidth() else Modifier)
                .then(marquee),
            style = fittedStyle,
            color = color,
            maxLines = maxLines,
            minLines = minLines,
            textAlign = textAlign,
            overflow = overflow,
            softWrap = softWrap,
            inlineContent = inlineContent,
            onTextLayout = onTextLayout,
        )
    }
}

/**
 * 把 [text] 按 [mode] 缩到能塞进 [maxWidthPx] 的最长形态。
 *
 * 二分的是**字符数**：[ellipsize] 的输出长度随 `keep` 单调不减 ⇒ 宽度单调不减 ⇒
 * 二分有效（中英混排下个别字符宽度不同，但单调性不受影响）。
 *
 * ⚠️ **收敛性**：本函数在 [CpText] 里只在 `overflow == true` 时调用，而 `overflow`
 * 单向置位；结果又用 `remember` 缓存 ⇒ 一组 (文本, 样式, 宽度, 模式) 最多算一次，
 * 不会「测量 → 改写 → 再测量」震荡。
 *
 * ⚠️ 兜底：二分结果仍然塞不下（估算字符位与实际宽度偏差过大）时**返回原文**，
 * 让 [Text] 自己截 —— 绝不递归再算。
 *
 * @return 缩短后的文本；原本就放得下时原样返回。
 * @param annotate 把候选文本包成真正要渲染的 `AnnotatedString`（按脚本切字体 run）。
 *   默认不包 —— 纯字符串测量在「整段只有拉丁」时与带 run 的结果一致。
 */
fun fitText(
    measurer: TextMeasurer,
    text: String,
    style: TextStyle,
    maxWidthPx: Int,
    mode: CpEllipsisMode,
    annotate: (String) -> AnnotatedString = { AnnotatedString(it) },
): String {
    if (text.isBlank()) return text
    if (measurer.measure(annotate(text), style, maxLines = 1).size.width <= maxWidthPx) return text

    var lo = 0
    var hi = text.length
    while (lo < hi) {
        val mid = (lo + hi + 1) / 2
        val width = measurer.measure(annotate(ellipsize(text, mid, mode)), style, maxLines = 1).size.width
        if (width <= maxWidthPx) lo = mid else hi = mid - 1
    }
    val result = ellipsize(text, lo, mode)
    return result.takeIf {
        measurer.measure(annotate(it), style, maxLines = 1).size.width <= maxWidthPx
    } ?: text
}

/**
 * 取 [text] 的前 [keep] 个字符位（含省略号本身）并按 [mode] 组装。
 *
 * `keep >= text.length` 时原样返回 —— 二分的上界依赖这个性质。
 *
 * @param keep 结果允许占用的**字符数上限**（省略号算 1 位）。
 */
internal fun ellipsize(text: String, keep: Int, mode: CpEllipsisMode): String {
    if (keep >= text.length) return text
    val basis = keep - 1 // 留给省略号
    if (basis <= 0) return ELLIPSIS_CHAR.toString()
    return when (mode) {
        CpEllipsisMode.Tail -> text.take(basis) + ELLIPSIS_CHAR
        CpEllipsisMode.Middle -> {
            val head = basis - basis / 2 // 头部多留一个字符：开头通常比结尾更能辨认
            text.take(head) + ELLIPSIS_CHAR + text.takeLast(basis - head)
        }
        CpEllipsisMode.Filename -> {
            val ext = extensionOf(text)
            if (ext.isEmpty()) {
                text.take(basis) + ELLIPSIS_CHAR
            } else {
                val body = basis - ext.length
                if (body <= 0) ELLIPSIS_CHAR.toString() + ext
                else text.take(body) + ELLIPSIS_CHAR + ext
            }
        }
    }
}

/**
 * 取 [text] 尾部的扩展名（含点号），没有则空串。
 *
 * 判据刻意保守：点号必须落在**最后一段路径之后**（`/a.b/c` 里的 `.b` 不算），
 * 且长度 ≤ [MAX_EXTENSION_LEN]（`2026.10.06 现场版` 里的 `.10` 不是扩展名，
 * 但 `…….flac` 是）。判不出来的退回空串，由调用方退化成普通尾截 —— 宁可
 * 少保留一个扩展名，也别把歌名截成 `一个很长的….10.06 现场`。
 */
private fun extensionOf(text: String): String {
    val nameStart = maxOf(text.lastIndexOf('/'), text.lastIndexOf('\\')) + 1
    val dot = text.lastIndexOf('.')
    if (dot <= nameStart) return ""
    val ext = text.substring(dot)
    return if (ext.length <= MAX_EXTENSION_LEN) ext else ""
}
