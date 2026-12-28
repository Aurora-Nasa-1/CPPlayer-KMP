package cp.player.core.lyrics

import cp.player.core.music.TrackLyrics
import cp.player.core.playback.LyricsParser
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class LyricsParserTest {

    @Test
    fun `ProviderLyricsSource - 格式识别判定正确`() {
        val provider = ProviderLyricsSource()
        val lrcLines = LyricsParser.parseTrackLyrics(TrackLyrics(lrc = "[00:01.00]A"))
        val typedLrcInfo = provider.infoOf(TrackLyrics(lrc = "[00:01.00]A"), lrcLines)
        assertEquals("LRC", typedLrcInfo.format)

        val ttmlInfo = provider.infoOf(TrackLyrics(ttml = "<tt><body/></tt>"), emptyList())
        assertEquals("TTML", ttmlInfo.format)
    }

    @Test
    fun `parseTrackLyrics - 直接解析强类型 TrackLyrics`() {
        val trackLyrics = TrackLyrics(
            lrc = "[00:01.00]Line 1\n[00:02.00]Line 2",
            translation = "[00:01.00]翻译 1\n[00:02.00]翻译 2",
        )
        val lines = LyricsParser.parseTrackLyrics(trackLyrics)
        assertEquals(2, lines.size)
        assertEquals("Line 1", lines[0].text)
        assertEquals("翻译 1", lines[0].translation)
    }

    @Test
    fun `ProviderLyricsSource - 支持从 UnifiedMusicSource 读取`() = runBlocking {
        @Suppress("UNCHECKED_CAST")
        val source = java.lang.reflect.Proxy.newProxyInstance(
            cp.player.core.music.UnifiedMusicSource::class.java.classLoader,
            arrayOf(cp.player.core.music.UnifiedMusicSource::class.java),
        ) { _, method, _ ->
            when (method.name) {
                "getLyrics" -> cp.player.core.BackendResult.Success(
                    TrackLyrics(lrc = "[00:01.00]Hello world")
                )
                else -> cp.player.core.BackendResult.Unsupported("unused")
            }
        } as cp.player.core.music.UnifiedMusicSource
        val provider = ProviderLyricsSource(unifiedSource = source)
        val result = provider.fetch(
            LyricsRequest(
                mediaId = cp.player.core.music.CPMediaId("netease", "song", "123"),
                title = "Hello",
                artist = "World",
                album = "Album",
            )
        )
        assertNotNull(result)
        assertEquals(1, result.lines.size)
        assertEquals("Hello world", result.lines[0].text)
    }

    @Test
    fun `parseTrackLyrics - YRC 配合不规范翻译行仍能完整保留翻译`() {
        val trackLyrics = TrackLyrics(
            yrc = """
                [1000,2000](1000,1000,0)First (2000,1000,0)line
                [12340,2000](12340,1000,0)Second (13340,1000,0)line
                [18500,2000](18500,1000,0)Third (19500,1000,0)line
                [30000,2000](30000,2000,0)Chorus
                [40000,2000](40000,2000,0)Chorus
            """.trimIndent(),
            translation = "\uFEFF" + """
                {"t":0,"c":[{"tx":"作词 : 测试"}]}
                [00:01.00]//
                [00:01.60]第一行翻译
                [00:12:34]第二行冒号百分秒翻译
                [0:18.5]第三行简写翻译
                [00:30.00][00:40.00]副歌多时间戳翻译
            """.trimIndent(),
        )

        val lines = LyricsParser.parseTrackLyrics(trackLyrics, durationMs = 60_000L)
        assertEquals(5, lines.size)
        assertEquals("第一行翻译", lines[0].translation)
        assertEquals("第二行冒号百分秒翻译", lines[1].translation)
        assertEquals("第三行简写翻译", lines[2].translation)
        assertEquals("副歌多时间戳翻译", lines[3].translation)
        assertEquals("副歌多时间戳翻译", lines[4].translation)
    }

    @Test
    fun `混合时间戳仅在时分秒读法超出时长时修复`() {
        val raw = "[00:12:34]甲\n[00:18.50]乙"
        val short = LyricsParser.parseAuxiliaryLrc(raw, durationMs = 60_000L)
        assertEquals(listOf(12_340L to "甲", 18_500L to "乙"), short.map { it.time to it.text })

        val long = LyricsParser.parseAuxiliaryLrc(raw, durationMs = 900_000L)
        assertEquals(listOf(18_500L to "乙", 754_000L to "甲"), long.map { it.time to it.text })
    }

    @Test
    fun `parseTrackLyrics - YRC 无曲目时长且含乱序和异常翻译行时不丢失有效翻译`() {
        val trackLyrics = TrackLyrics(
            yrc = """
                [10000,2000](10000,2000,0)Line A
                [20000,2000](20000,2000,0)Line B
            """.trimIndent(),
            translation = """
                [00:20:50]翻译 B
                [bad-tag]脏行
                [00:10:80]翻译 A
            """.trimIndent(),
        )

        val lines = LyricsParser.parseTrackLyrics(trackLyrics)
        assertEquals(2, lines.size)
        assertEquals("翻译 A", lines[0].translation)
        assertEquals("翻译 B", lines[1].translation)
    }
}
