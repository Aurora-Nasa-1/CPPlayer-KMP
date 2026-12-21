package cp.player.app.ui.component

import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import com.mocharealm.accompanist.lyrics.core.model.karaoke.KaraokeSyllable
import com.mocharealm.accompanist.lyrics.ui.preparation.MeasuredLyricsLine
import com.mocharealm.accompanist.lyrics.ui.profile.CjkProfile
import com.mocharealm.accompanist.lyrics.ui.profile.DefaultLyricsProfile
import com.mocharealm.accompanist.lyrics.ui.profile.ProfileGroupEffects
import com.mocharealm.accompanist.lyrics.ui.profile.ProfileTextUnit
import cp.player.app.ui.theme.AppFontFamilies
import cp.player.app.ui.theme.TextScript
import cp.player.app.ui.theme.appScript
import cp.player.app.ui.theme.buildAppStyledText

/**
 * 歌词的**逐 run 字体路由**，交给歌词库当 `renderProfiles` 用。
 *
 * 只接**含汉字或假名**的音节（[matches]）。纯拉丁音节继续落到库内置的
 * `FallbackProfile`，此时它拿到的 `style` 就是 `normalStyle` —— 因此
 * `LyricContent` 必须把 `normalStyle.fontFamily` 设成拉丁家族（Google Sans Flex），
 * 不能设成歌曲级的 CJK 家族，否则英文行会整行变成 Noto Sans JP / MiSans。
 */
class ScriptFontLyricsProfile(
    families: AppFontFamilies,
    private val isJapaneseLyrics: Boolean = false,
    private val latinFamily: FontFamily? = null,
) : DefaultLyricsProfile() {
    private val families = AppFontFamilies(
        japanese = families.japanese ?: FontFamily.SansSerif,
        misans = families.misans ?: FontFamily.SansSerif,
    )

    override fun matches(syllable: KaraokeSyllable): Boolean =
        syllable.content.any {
            it.appScript() == TextScript.JAPANESE || it.appScript() == TextScript.CJK
        }

    override fun groups(syllables: List<KaraokeSyllable>): List<List<KaraokeSyllable>> =
        CjkProfile.groups(syllables)

    override fun effects(
        units: List<ProfileTextUnit>,
        accompaniment: Boolean,
    ): ProfileGroupEffects = CjkProfile.effects(units, accompaniment)

    override fun wrap(
        units: List<ProfileTextUnit>,
        measurer: TextMeasurer,
        maxWidth: Float,
    ): List<List<ProfileTextUnit>> = CjkProfile.wrap(units, measurer, maxWidth)

    override fun prepare(
        line: MeasuredLyricsLine,
        group: List<KaraokeSyllable>,
        measurer: TextMeasurer,
        style: TextStyle,
    ): List<ProfileTextUnit> {
        val text = group.joinToString("") { it.content }
        // 抹掉 style 里的 CJK 家族：拉丁 run 不套 span，必须继承 Google Sans Flex。
        val measureStyle = style.copy(fontFamily = latinFamily)
        if (text.isEmpty()) return CjkProfile.prepare(line, group, measurer, measureStyle)
        val isJapaneseLine = isJapaneseLyrics || line.syllables.any { it.content.hasLyricKana() }
        val styled = buildAppStyledText(text, families, isJapanese = isJapaneseLine)
        if (styled.spanStyles.isEmpty()) {
            return CjkProfile.prepare(line, group, measurer, measureStyle)
        }

        val layout = measurer.measure(styled, measureStyle, softWrap = false)
        return CjkProfile.prepare(MeasuredLyricsLine(layout, group), group, measurer, measureStyle)
    }
}
