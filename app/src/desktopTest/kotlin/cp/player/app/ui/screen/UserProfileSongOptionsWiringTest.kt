package cp.player.app.ui.screen

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import cp.player.app.i18n.AppLanguage
import cp.player.app.i18n.CpStrings
import cp.player.app.i18n.ProvideCpStrings
import cp.player.app.presentation.userprofile.ProfileUiState
import cp.player.app.ui.component.CpSpacing
import cp.player.app.ui.component.LocalWindowChromeActive
import cp.player.app.ui.component.SongMenuActions
import cp.player.app.ui.theme.CpTheme
import cp.player.app.ui.theme.ThemeMode
import cp.player.core.music.ProfileBundle
import cp.player.core.music.ProfileRole
import cp.player.core.music.TrackSummary
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 对真实热门歌曲列表执行点击。仅依赖播放服务的页面级宿主保持静态检查。 */
@OptIn(ExperimentalTestApi::class)
class UserProfileSongOptionsWiringTest {

    private val sourceDir by lazy {
        val relative = "src/commonMain/kotlin/cp/player/app/ui/screen"
        generateSequence(File("").absoluteFile) { it.parentFile }
            .flatMap { sequenceOf(it.resolve(relative), it.resolve("app/$relative")) }
            .first { it.resolve("UserProfileScreen.kt").isFile }
    }
    private val source by lazy { sourceDir.resolve("UserProfileScreen.kt").readText() }
    private val sections by lazy { sourceDir.resolve("UserProfileSections.kt").readText() }

    @Test
    fun `热门歌曲的更多按钮把目标交给弹层宿主`() = runComposeUiTest {
        val songs = listOf(
            TrackSummary("first", "第一首", "测试歌手", null, null, 180_000),
            TrackSummary("second", "第二首", "测试歌手", null, null, 222_000),
        )
        val opened = mutableListOf<TrackSummary>()
        var favorites = 0
        var plays = 0
        setContent {
            CompositionLocalProvider(
                LocalWindowChromeActive provides false,
                LocalInspectionMode provides true,
                LocalDensity provides Density(1f),
            ) {
                CpTheme(themeMode = ThemeMode.DARK) {
                    ProvideCpStrings(AppLanguage.ZH_HANS) {
                        val focus = remember { FocusRequester() }
                        LazyColumn(Modifier.width(360.dp)) {
                            userProfileSongsSection(
                                songs = songs, tabSongs = songs, visibleSongs = songs, filteredSongs = songs,
                                hasExtraSongs = false, effectiveSongTab = ArtistSongTab.HOT, songsExpanded = false,
                                isArtistSearchActive = false, isArtistSearching = false,
                                artistSearchQuery = "", artistSearchActiveQuery = "", artistSearchFocusRequester = focus,
                                showSongsFooter = false, totalSongs = songs.size, state = ProfileUiState(loading = false),
                                currentTrackId = null, highlightedItemKey = null, s = CpStrings.zh,
                                onSelectSongTab = {}, onToggleSongsExpanded = {}, onExpandAndLoadAllSongs = {},
                                onToggleArtistSearch = {}, onArtistSearchQueryChange = {}, onArtistSearchEscape = { false },
                                onShufflePlay = {}, onLoadMoreSongs = {}, onLoadAllSongs = {}, onClearSongsLoadMoreError = {},
                                onSongClick = { _, _ -> plays++ },
                                onSongOptionsClick = { opened.add(it) },
                                songMenuActions = { _, _ ->
                                    SongMenuActions(onPlay = { plays++ }, onToggleFavorite = { favorites++ })
                                },
                            )
                        }
                    }
                }
            }
        }
        val more = onAllNodesWithContentDescription(CpStrings.zh.contextMenu.moreActions)
        more.assertCountEquals(2)
        more[1].performClick()
        more[0].performClick()
        assertEquals(songs.reversed(), opened)
        assertEquals(0, plays, "打开菜单不应播放歌曲")
        assertEquals(0, favorites, "打开菜单不应改变收藏状态")
    }

    @Test
    fun `热门歌曲的更多按钮不再就地切换收藏`() {
        // 点击覆盖列表回调。再检查实际页面接收回调时只写入目标，没有在同一操作里执行收藏或提示。
        val callback = Regex("""onSongOptionsClick\s*=\s*\{([^}]*)}""").find(source)?.groupValues?.get(1)
        assertEquals("songOptionsTarget = it", callback?.trim())
        val row = sections.substringAfter("val track = visibleSongs[index]").substringBefore("if (showSongsFooter)")
        assertTrue("onSongOptionsClick(track)" in row)
        assertFalse("toggleFavoriteFor" in row)
        assertFalse("UiEvents.notify" in row)
    }

    /** 页面级必须真的挂上弹层宿主 + 两个二级弹层的目标持有者。 */
    @Test
    fun `页面挂载歌曲动作弹层与二级弹层目标`() {
        assertTrue(
            "songOptionsTarget by remember { mutableStateOf<TrackSummary?>(null) }" in source,
            "缺少 songOptionsTarget 状态：弹层不会出现",
        )
        val sheet = source.substringAfter("songOptionsTarget?.let { track ->").substringBefore("addToPlaylistTrack?.let")
        assertTrue("SongOptionsSheet(" in sheet && "trackInfo = track" in sheet, "弹层必须收到点击的曲目")
        assertTrue("onAddToPlaylist = { addToPlaylistTrack = track }" in sheet)
        assertTrue("onShowInfo = { showInfoTarget = track }" in sheet)
        assertTrue("AddToPlaylistSheet(trackId = track.id" in source, "「歌单」二级弹层的目标没有落点")
        assertTrue("SongDetailInfoDialog(track = track" in source, "「歌曲信息」二级弹层的目标没有落点")
    }


    @Test
    fun `桌面端音乐人头像用方形框不再通栏裁剪`() = runComposeUiTest {
        val artist = ProfileBundle(
            uid = 1L, roles = setOf(ProfileRole.ARTIST), nickname = "长名字测试音乐人和巡演乐队",
            avatarUrl = "file:///cpplayer-preview/artist.png", signature = null, follows = 0, followeds = 100,
        )
        val mobile = artist.copy(nickname = "手机预览")
        setContent {
            CompositionLocalProvider(LocalInspectionMode provides true, LocalDensity provides Density(1f)) {
                CpTheme(themeMode = ThemeMode.LIGHT) {
                    ProvideCpStrings(AppLanguage.ZH_HANS) {
                        Column {
                            CompositionLocalProvider(LocalWindowChromeActive provides true) {
                                Box(Modifier.width(900.dp)) { ArtistEditorialHero(artist, fullBleed = false) }
                            }
                            CompositionLocalProvider(LocalWindowChromeActive provides false) {
                                Box(Modifier.width(360.dp)) { ArtistEditorialHero(mobile, fullBleed = true) }
                            }
                        }
                    }
                }
            }
        }
        val avatar = onNodeWithContentDescription(artist.nickname, useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        val title = onNodeWithText(artist.nickname, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val banner = onNodeWithContentDescription(mobile.nickname, useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        assertEquals(196f, avatar.width, 0.01f)
        assertEquals(196f, avatar.height, 0.01f)
        assertEquals(CpSpacing.pageHorizontal.value + 20f, avatar.left, 0.01f)
        assertTrue(avatar.top >= 20f && avatar.right <= title.left, "头像 $avatar 与艺名 $title 需要分栏留白")
        assertEquals(360f, banner.width, 0.01f)
        assertEquals(324f, banner.height, 0.01f)
        // 占位图圆角、字体策略和上层对沉浸式分支的选择不暴露给语义树。
        val hero = sections.substringAfter("fun ArtistEditorialHero(").substringBefore("fun ArtistHeroStatStrip(")
        assertTrue("corner = 28.dp" in hero)
        assertTrue("CpExpTitle.hero(artistName)" in hero && "CpAutoSizeText(" in hero)
        assertTrue("fullBleed = useImmersiveArtistShell" in source)
        assertTrue("bundle?.isArtist == true && !LocalWindowChromeActive.current" in source)
    }
}
