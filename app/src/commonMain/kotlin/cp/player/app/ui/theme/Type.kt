package cp.player.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** 直接使用当前 Material 3 的基础和强调字阶，字族在 CpTheme 中装配。 */
val AppTypography = Typography()

/** 与页面原有样式名兼容。标准字阶、强调字阶和组件共享同一份 Typography。 */
object CpText {
    val displaySmallEmphasized: TextStyle
        @Composable
        get() = MaterialTheme.typography.displaySmallEmphasized

    val headlineLargeEmphasized: TextStyle
        @Composable
        get() = MaterialTheme.typography.headlineLargeEmphasized

    val headlineMediumEmphasized: TextStyle
        @Composable
        get() = MaterialTheme.typography.headlineMediumEmphasized

    val headlineSmallEmphasized: TextStyle
        @Composable
        get() = MaterialTheme.typography.headlineSmallEmphasized

    val titleLargeEmphasized: TextStyle
        @Composable
        get() = MaterialTheme.typography.titleLargeEmphasized

    val titleMediumEmphasized: TextStyle
        @Composable
        get() = MaterialTheme.typography.titleMediumEmphasized

    val titleSmallEmphasized: TextStyle
        @Composable
        get() = MaterialTheme.typography.titleSmallEmphasized

    val labelLargeEmphasized: TextStyle
        @Composable
        get() = MaterialTheme.typography.labelLargeEmphasized

    val bodyLargeEmphasized: TextStyle
        @Composable
        get() = MaterialTheme.typography.bodyLargeEmphasized

    val bodyMediumEmphasized: TextStyle
        @Composable
        get() = MaterialTheme.typography.bodyMediumEmphasized

    val displayHero: TextStyle
        @Composable
        get() = MaterialTheme.typography.displaySmallEmphasized

    /** Hero 统计大数字（50sp Black）。 */
    val displayMetric: TextStyle
        @Composable
        get() = MaterialTheme.typography.displayMedium.copy(
            fontSize = 50.sp,
            lineHeight = 54.sp,
            fontWeight = FontWeight.Black,
            letterSpacing = (-0.8).sp,
        )

    val headlineLargeBlack: TextStyle
        @Composable
        get() = MaterialTheme.typography.headlineLarge.copy(
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = (-0.4).sp,
        )

    val headlineMediumBold: TextStyle
        @Composable
        get() = MaterialTheme.typography.headlineMedium.copy(
            fontWeight = FontWeight.Bold,
            letterSpacing = (-0.2).sp,
        )

    val headlineSmallExtraBold: TextStyle
        @Composable
        get() = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold)

    val titleLargeBold: TextStyle
        @Composable
        get() = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold)
}

/** 方块字在展示标题里使用零字距，拉丁文字沿用字体本身的宽度和 M3 字距。 */
internal fun String.cpIsCjkScript(): Boolean = any { ch ->
    ch.isHan() || ch.isKana() || ch in '가'..'힣' || ch == 'ー' || ch == 'ｰ'
}

object CpExpTitle {
    private fun TextStyle.forTitle(text: String): TextStyle =
        if (text.cpIsCjkScript()) copy(letterSpacing = 0.sp) else this

    @Composable
    fun hero(text: String): TextStyle = CpText.displaySmallEmphasized.forTitle(text)

    @Composable
    fun section(text: String): TextStyle = CpText.titleLargeEmphasized.forTitle(text)

    @Composable
    fun sectionCompact(text: String): TextStyle = CpText.titleMediumEmphasized.forTitle(text)
}

/**
 * 播放页大字排版标题解析结果（跨平台纯 Kotlin 实现）。
 *
 * 将尾部版本后缀（如 `(Live)` / `（Remix）`）拆为 [version]，
 * 并为纯 CJK 标题生成平衡的两行换行（[boldText]：4→2+2、5→3+2、6→3+3、7→4+3、8..10→5+余）。
 */
data class CpPlayerTitle(val main: String, val version: String = "") {
    private val cleanMain: String = main.filterNot { it.isWhitespace() }
    private val isCjk: Boolean = cleanMain.isNotEmpty() && cleanMain.all { ch ->
        ch.isHan() || ch.isKana() || ch in '\uAC00'..'\uD7A3' || ch == '\u30FC' || ch == '\uFF70'
    }

    val isShortCjk: Boolean get() = cleanMain.length in 1..6 && isCjk
    val isLongCjk: Boolean get() = cleanMain.length > 6 && isCjk

    val boldColumns: Int?
        get() = if (!isCjk) null else when (cleanMain.length) {
            4 -> 2
            5 -> 3
            6 -> 3
            7 -> 4
            in 8..10 -> 5
            else -> null
        }

    val boldText: String
        get() {
            val columns = boldColumns ?: return main
            return cleanMain.take(columns) + "\n" + cleanMain.drop(columns)
        }
}

private val PlayerTitleSuffixRegex = Regex(
    "\\s*[（(]((?:Live|现场版|现场|Remix|伴奏|Instrumental|Acoustic)[^()（）]*)[）)]$",
    RegexOption.IGNORE_CASE,
)

/** 从曲目标题中拆出主标题与常见版本后缀（非版本括号保持完整）。 */
fun parsePlayerTitle(title: String): CpPlayerTitle {
    val suffix = PlayerTitleSuffixRegex.find(title)
    return if (suffix != null && suffix.range.first > 0) {
        CpPlayerTitle(
            main = title.take(suffix.range.first).trim(),
            version = suffix.groupValues[1],
        )
    } else {
        CpPlayerTitle(title)
    }
}

/**
 * 等宽数字（tabular figures）样式。
 *
 * **播放器的刚需**：比例数字下 `0:09` → `0:10` 的宽度会变，进度时间行会肉眼可见地
 * "抽"一下。开启 `tnum` 后每个数字占同样宽度，跳动就消失了。
 *
 * 用法：`CpText(formatTimeMs(ms), style = CpTypography.timecode(MaterialTheme.typography.labelMedium))`
 */
object CpTypography {
    /**
     * 给任意样式开启等宽数字。
     *
     * 用 `fontFeatureSettings` 而不是换字体：只要字体带 `tnum` 特性就生效，
     * 系统默认字体（含 CJK 回退）在 Android 与桌面上都支持。
     */
    fun timecode(base: TextStyle): TextStyle =
        base.copy(fontFeatureSettings = "tnum")
}
