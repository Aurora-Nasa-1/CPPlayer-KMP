package cp.player.app

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MediaIdNormalizationTest {

    private fun appSourceFile(relativeFromApp: String): File {
        var dir: File? = File("").absoluteFile
        while (dir != null) {
            File(dir, relativeFromApp).takeIf { it.isFile }?.let { return it }
            File(File(dir, "app"), relativeFromApp).takeIf { it.isFile }?.let { return it }
            dir = dir.parentFile
        }
        error("Cannot locate $relativeFromApp from ${File("").absolutePath}")
    }

    @Test
    fun `toMediaId preserves canonical mediaId without double wrapping`() {
        assertEquals(
            "netease-cloudmusic-rs://song/186016",
            AppModel.toMediaId("netease-cloudmusic-rs://song/186016", "netease-cloudmusic-rs"),
        )
        assertEquals(
            "netease://song/186016",
            AppModel.toMediaId("netease://song/186016", "netease-cloudmusic-rs"),
        )
        assertEquals(
            "netease-cloudmusic-rs://song/186016",
            AppModel.toMediaId("186016", "netease-cloudmusic-rs"),
        )
        assertEquals(
            "local://audio//music/test.flac",
            AppModel.toMediaId("local://audio//music/test.flac", "netease-cloudmusic-rs"),
        )
    }

    @Test
    fun `toMvMediaId respects explicit provider and track provider instead of hardcoding netease`() {
        assertEquals(
            "netease-cloudmusic-rs://mv/999",
            AppModel.toMvMediaId(999L, providerId = "netease-cloudmusic-rs"),
        )
        assertEquals(
            "kugou://mv/888",
            AppModel.toMvMediaId(888L, trackId = "kugou://song/abc"),
        )
        assertEquals(
            "kugou://mv/777",
            AppModel.toMvMediaId(777L, providerId = "kugou", trackId = "netease://song/1"),
        )
    }

    @Test
    fun `isTrackLiked matches both canonical and bare track ids against raw likedIds`() {
        val liked = setOf("186016", "42")
        assertTrue(AppModel.isTrackLiked("netease-cloudmusic-rs://song/186016", liked))
        assertTrue(AppModel.isTrackLiked("186016", liked))
        assertFalse(AppModel.isTrackLiked("netease-cloudmusic-rs://song/999", liked))
        assertFalse(AppModel.isTrackLiked("local://audio//music/186016.mp3", liked))
        assertFalse(AppModel.isTrackLiked("", liked))
    }

    @Test
    fun `album and song screens do not double wrap track mediaIds or hardcode netease mv scheme`() {
        val files = listOf(
            "src/commonMain/kotlin/cp/player/app/ui/screen/AlbumDetailScreen.kt",
            "src/commonMain/kotlin/cp/player/app/ui/screen/UserProfileScreen.kt",
            "src/commonMain/kotlin/cp/player/app/ui/screen/SearchScreen.kt",
            "src/commonMain/kotlin/cp/player/app/ui/screen/LibrarySearchScreen.kt",
            "src/commonMain/kotlin/cp/player/app/presentation/home/HomePresenter.kt",
            "src/commonMain/kotlin/cp/player/app/presentation/library/LibraryPresenter.kt",
        )
        for (path in files) {
            val text = appSourceFile(path).readText()
            assertFalse(
                text.contains("://song/\$") || text.contains("://song/\${"),
                "$path must use AppModel.toMediaId instead of manual ://song/ string interpolation",
            )
            assertFalse(
                text.contains("\"netease://mv/"),
                "$path must use AppModel.toMvMediaId instead of hardcoded netease://mv/",
            )
            assertFalse(
                text.contains("track.id in likedIds") || text.contains("track.id !in likedIds"),
                "$path must use AppModel.isTrackLiked instead of comparing TrackSummary.id directly to likedIds",
            )
        }
    }
}
