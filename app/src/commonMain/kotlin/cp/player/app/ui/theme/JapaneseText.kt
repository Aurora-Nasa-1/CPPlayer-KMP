package cp.player.app.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.intl.LocaleList

/**
 * 日语的排版语言标签。
 *
 * 这就是 HTML 里 `lang="ja"` 的等价物：`TextStyle.localeList` 会被带到排版引擎
 * （Android 的 `StaticLayout` / 桌面 Skia 的段落样式）里，影响**断行与标点规则**
 * （禁则处理：`、。」` 不出现在行首，`（「` 不出现在行尾）。
 *
 * ⚠️ 它**不负责选字体**。字体由 [buildAppStyledText] 按脚本路由
 * （假名 → Noto Sans JP，汉字 → 本段语言的 CJK 字体）；两件事必须一起做：
 * 只给 locale 的话，汉字仍可能用中文字体渲染（同码位不同写法）。
 */
private val JapaneseLocaleList = LocaleList("ja-JP, ja")

/** 日语 OpenType 特性：`palt`（假名比例排版，非 1:1 全角网格填充）。 */
private const val JapaneseFeatures = "palt"

/**
 * 这段文本是不是日语。
 *
 * 判据：**含平假名或片假名**（含小假名、长音符与假名语音扩展，见 [isKana]）。
 * - 中文不用假名（零星借用整段仍按中文排版，所以只认假名区段）；
 * - 韩文 / 拉丁文本自然为 false。
 *
 * ⚠️ 这是**段落级**判定：整段任一处有假名就按日语处理。别改成逐句 / 逐字判断 ——
 * 那样同一行里的汉字会一会儿日式一会儿中式。
 */
fun String.containsKana(): Boolean = any { it.isKana() }

/**
 * 按文本语言补上「语言标签 + 假名比例排版特性」。
 *
 * 只对**含假名**或显式指定日文的文本生效；其余原样返回（返回的是同一个实例，`remember` 的 key 稳定）。
 *
 * ⚠️ 这里**不换字体**（改造前会换）。字体是逐 run 的事情，见 [buildAppStyledText]：
 * 一行里「Tokyo 東京」的拉丁与汉字本来就该用不同字体，而 `TextStyle` 只能装一个家族。
 */
fun TextStyle.forTextLanguage(text: String, isJapanese: Boolean? = null): TextStyle {
    val isJa = isJapanese ?: text.containsKana()
    return if (isJa) withJapaneseLocale() else this
}

/**
 * 只打日语的语言标签与 OpenType 特性，**不动字体**。
 */
private fun TextStyle.withJapaneseLocale(): TextStyle {
    val existingFeatures = fontFeatureSettings
    val features = when {
        existingFeatures.isNullOrBlank() -> JapaneseFeatures
        existingFeatures.contains(JapaneseFeatures) -> existingFeatures
        else -> "$existingFeatures, $JapaneseFeatures"
    }
    return copy(localeList = JapaneseLocaleList, fontFeatureSettings = features)
}

/**
 * 只打日语排版：`lang=ja-JP` + `palt`，**不换字体**。
 *
 * 字体需要逐 run 路由（同一句里的拉丁与假名本就是两家字体）时用这个，
 * 交给 `buildAppStyledText` 的 span 决定家族。
 */
fun TextStyle.withJapaneseTypesetting(): TextStyle = withJapaneseLocale()

/**
 * [forTextLanguage] 的 Composable 包装。
 *
 * 用 `remember` 钉住结果 —— 文本与样式没变时返回**同一个** `TextStyle` 实例，
 * 下游（`Text` 的测量缓存、`remember(style)`）不会因为每次重组新建对象而失效。
 */
@Composable
fun TextStyle.localizedForLanguage(text: String, isJapanese: Boolean? = null): TextStyle =
    remember(this, text, isJapanese) { forTextLanguage(text, isJapanese) }
