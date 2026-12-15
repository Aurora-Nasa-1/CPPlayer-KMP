package cp.player.app.ui.a2ui

import cp.player.app.i18n.AiStringsZh
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class A2uiActionHandlerTest {

    @Test
    fun `media ids are read from flat and nested context shapes`() {
        val flat = mapOf<String, Any?>("mediaId" to "netease://song/1")
        assertEquals(listOf("netease://song/1"), flat.mediaIds("mediaId"))

        val list = mapOf<String, Any?>("mediaIds" to listOf("a", "b", " a "))
        assertEquals(listOf("a", "b"), list.mediaIds("mediaIds"))

        val objects = mapOf<String, Any?>(
            "tracks" to listOf(
                mapOf("id" to "track-1"),
                mapOf("mediaId" to "track-2"),
                mapOf("trackId" to "track-3"),
            ),
        )
        assertEquals(
            listOf("track-1", "track-2", "track-3"),
            objects.mediaIds("tracks"),
        )
    }

    @Test
    fun `blank and unrelated values never produce a media id`() {
        val context = mapOf<String, Any?>(
            "mediaId" to "   ",
            "title" to "不是 id",
            "tracks" to listOf(mapOf("name" to "无 id 的对象")),
        )

        assertTrue(context.mediaIds("mediaId", "tracks").isEmpty())
    }

    @Test
    fun `text values prefer the first non blank key`() {
        val context = mapOf<String, Any?>(
            "query" to " ",
            "q" to "夜雨",
            "preset" to "vocal",
        )

        assertEquals("夜雨", context.textValue("query", "q"))
        assertEquals("vocal", context.textValue("preset"))
        assertNull(context.textValue("missing"))
    }

    @Test
    fun `eq preset covers canonical english and chinese aliases`() {
        assertEquals(listOf(0f, 0f, 0f, 0f, 0f), eqPresetGains("flat"))
        assertEquals(listOf(0f, 0f, 0f, 0f, 0f), eqPresetGains(" 平直 "))
        assertEquals(listOf(-2f, -1f, 3f, 2f, 0f), eqPresetGains("VOCAL"))
        assertEquals(listOf(-2f, -1f, 3f, 2f, 0f), eqPresetGains("人声"))
        assertEquals(listOf(3f, 2f, 0f, -1f, -2f), eqPresetGains("night"))
        assertEquals(listOf(3f, 2f, 0f, -1f, -2f), eqPresetGains("夜间"))
    }

    @Test
    fun `unknown eq preset returns null instead of resetting the sound field`() {
        assertNull(eqPresetGains("cinema"))
        assertNull(eqPresetGains(""))
    }

    @Test
    fun `custom eq gains are clamped and normalized to 5 bands`() {
        val context = mapOf<String, Any?>("gains" to listOf(20, -15.5, 3))
        val parsed = context.floatList("gains")
        assertEquals(listOf(20f, -15.5f, 3f), parsed)
        val normalized = normalizeEqGains(parsed!!)
        assertEquals(5, normalized!!.size)
        assertEquals(12f, normalized.first())
        assertEquals(3f, normalized.last())
    }

    @Test
    fun `real dj surface carries play and eq actions for self built m3e renderer`() {
        val track = A2uiTrackRef(
            mediaId = "netease://song/42",
            title = "测试曲目",
            artist = "测试歌手",
            album = null,
            coverUrl = null,
            durationMs = 120_000,
        )
        val messages = A2uiAgent.djMessages(track, emptyList(), AiStringsZh)
        val update = messages.last()

        assertTrue(update.contains("\"name\":\"play_track\""))
        assertTrue(update.contains("\"mediaId\":\"netease://song/42\""))
        assertTrue(update.contains("\"component\":\"EqPresetCard\""))
        assertTrue(update.contains("\"preset\":\"vocal\""))
    }
}
