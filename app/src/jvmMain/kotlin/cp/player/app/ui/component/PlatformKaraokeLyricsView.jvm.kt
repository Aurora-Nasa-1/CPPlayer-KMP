package cp.player.app.ui.component

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.mocharealm.accompanist.lyrics.core.model.ISyncedLine
import com.mocharealm.accompanist.lyrics.core.model.SyncedLyrics
import com.mocharealm.accompanist.lyrics.ui.composable.list.rememberLyricsLazyListState
import com.mocharealm.accompanist.lyrics.ui.composable.lyrics.KaraokeLyricsView
import com.mocharealm.accompanist.lyrics.ui.composable.lyrics.LyricsFade
import cp.player.app.ui.theme.AppFontFamilies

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
    val listState = rememberLyricsLazyListState()

    // 曲目切换时重置列表滚动至顶部，避免继承上一首歌的滚动偏移
    LaunchedEffect(currentTrackId) {
        if (currentTrackId != null) {
            runCatching { listState.scrollToItem(0) }
        }
    }

    // 逐 run 的字体路由（唯一实例：库按它切分组，每次重组新建会让整份歌词重新测量）。
    val scriptProfiles = remember(appFonts, japaneseLyrics, latinFamily) {
        listOf(ScriptFontLyricsProfile(appFonts, japaneseLyrics, latinFamily))
    }

    KaraokeLyricsView(
        listState = listState,
        lyrics = syncedLyrics,
        currentPosition = currentPositionProvider,
        onLineClicked = onLineClicked,
        onLinePressed = { },
        normalLineTextStyle = normalStyle,
        accompanimentLineTextStyle = accompanimentStyle,
        phoneticTextStyle = phoneticTextStyle,
        textColor = textColor,
        blendMode = if (isDark && !focusedPaneStyle) BlendMode.Plus else BlendMode.SrcOver,
        topFade = if (focusedPaneStyle) LyricsFade.Fraction(0.10f) else LyricsFade.ToAnchor(16.dp),
        bottomFade = LyricsFade.Fraction(if (focusedPaneStyle) 0.14f else 0.50f),
        showTranslation = showTranslation,
        showPhonetic = showPhonetic,
        useBlurEffect = false,
        renderProfiles = scriptProfiles,
        modifier = modifier.fillMaxSize(),
    )
}
