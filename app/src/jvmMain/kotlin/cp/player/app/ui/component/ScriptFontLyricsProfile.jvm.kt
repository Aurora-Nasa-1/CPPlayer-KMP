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
 * 只接**含汉字或假名**的音节（[matches]）。纯拉丁行继续走内置 `LatinProfile`，
 * 此时样式家族就是 Google Sans Flex，不做任何 span。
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
        if (text.isEmpty()) return CjkProfile.prepare(line, group, measurer, style)
        val isJapaneseLine = isJapaneseLyrics || line.syllables.any { it.content.hasLyricKana() }
        val styled = buildAppStyledText(text, families, isJapanese = isJapaneseLine)
        if (styled.spanStyles.isEmpty()) return CjkProfile.prepare(line, group, measurer, style)

        val measureStyle = style.copy(fontFamily = latinFamily)
        val layout = measurer.measure(styled, measureStyle, softWrap = false)
        return CjkProfile.prepare(MeasuredLyricsLine(layout, group), group, measurer, style)
    }
}
