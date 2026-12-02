package cp.player.app.ui.component

import cp.player.app.ui.theme.isKana

/** 中点、长音符等可以出现在中文歌词里；只有实际假名才用来识别日语。 */
internal fun String.hasLyricKana(): Boolean = any {
    it.isKana() && it.isLetter() && it !in "ーｰゝゞヽヾ"
}
