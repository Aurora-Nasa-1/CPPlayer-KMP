package cp.player.app.ui.component

import cp.player.app.i18n.CpStrings
import kotlin.test.Test
import kotlin.test.assertEquals

class PlaylistItemOwnerLabelTest {

    @Test
    fun `owner playlist shows owned label`() {
        assertEquals(
            "我创建的歌单",
            playlistItemOwnerLabel(CpStrings.zh, isOwner = true, isFavorite = false, creatorName = "Me"),
        )
        assertEquals(
            "Your playlist",
            playlistItemOwnerLabel(CpStrings.en, isOwner = true, isFavorite = true, creatorName = "Me"),
        )
    }

    @Test
    fun `favorited non-owner playlist shows favorited label and creator`() {
        assertEquals(
            "已收藏歌单 · 阿猫",
            playlistItemOwnerLabel(CpStrings.zh, isOwner = false, isFavorite = true, creatorName = "阿猫"),
        )
        assertEquals(
            "Favorite playlist · Cat",
            playlistItemOwnerLabel(CpStrings.en, isOwner = false, isFavorite = true, creatorName = "Cat"),
        )
    }

    @Test
    fun `unfavorited public playlist does not show favorited label`() {
        assertEquals(
            "公开歌单 · 阿猫",
            playlistItemOwnerLabel(CpStrings.zh, isOwner = false, isFavorite = false, creatorName = "阿猫"),
        )
        assertEquals(
            "Public playlist · Cat",
            playlistItemOwnerLabel(CpStrings.en, isOwner = false, isFavorite = false, creatorName = "Cat"),
        )
    }

    @Test
    fun `null or blank creator falls back to unknownCreator`() {
        assertEquals(
            "公开歌单 · 未知",
            playlistItemOwnerLabel(CpStrings.zh, isOwner = false, isFavorite = false, creatorName = null),
        )
        assertEquals(
            "已收藏歌单 · 未知",
            playlistItemOwnerLabel(CpStrings.zh, isOwner = false, isFavorite = true, creatorName = "   "),
        )
    }
}
