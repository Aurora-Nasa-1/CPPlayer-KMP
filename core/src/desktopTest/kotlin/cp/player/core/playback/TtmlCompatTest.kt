package cp.player.core.playback

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * TTML 兼容层测试。
 *
 * 用例都取自真实词库里出现过的写法，而不是「理论上可能」的语法：
 * 缺 `end`、裸文本、单位时间、数字实体、`x-translation` / `x-bg`。
 */
class TtmlCompatTest {

    @Test
    fun `缺 end 的 p 由下一行起点补齐`() {
        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml">
              <body><div>
                <p begin="1.0">First line</p>
                <p begin="3.0">Second line</p>
              </div></body>
            </tt>
        """.trimIndent()

        val lines = LyricsParser.parseTtml(ttml)
        assertEquals(2, lines.size)
        assertEquals(1_000L, lines[0].time)
        assertEquals(3_000L, lines[0].endTime)
        assertEquals("First line", lines[0].text)
        assertEquals(3_000L, lines[1].time)
    }

    @Test
    fun `缺 begin 的 p 接在上一条结束时间之后`() {
        val ttml = """
            <tt><body><div>
              <p begin="1.0" end="2.5">First</p>
              <p end="4.0">Second</p>
            </div></body></tt>
        """.trimIndent()

        val lines = LyricsParser.parseTtml(ttml)
        assertEquals(2, lines.size)
        assertEquals(2_500L, lines[1].time)
        assertEquals(4_000L, lines[1].endTime)
    }

    @Test
    fun `纯文本行保留行内空格`() {
        val ttml = """
            <tt><body><div>
              <p begin="0" end="2">hello, world</p>
            </div></body></tt>
        """.trimIndent()

        val lines = LyricsParser.parseTtml(ttml)
        assertEquals(1, lines.size)
        assertEquals("hello, world", lines[0].text)
        assertTrue(lines[0].words.isEmpty(), "整行包成单个 span 时不应误判成逐字歌词")
    }

    @Test
    fun `单位时间按相对偏移解析`() {
        val ttml = """
            <tt><body begin="1s"><div>
              <p begin="1500ms" end="2.5s">Line</p>
            </div></body></tt>
        """.trimIndent()

        val lines = LyricsParser.parseTtml(ttml)
        assertEquals(1, lines.size)
        assertEquals(2_500L, lines[0].time, "body 1s + p 1500ms")
        assertEquals(3_500L, lines[0].endTime, "body 1s + 2.5s")
    }

    @Test
    fun `数字实体与命名实体都只解码一次`() {
        val ttml = """
            <tt><body><div>
              <p begin="0" end="2">It&#39;s &amp; &quot;fine&quot;</p>
            </div></body></tt>
        """.trimIndent()

        val lines = LyricsParser.parseTtml(ttml)
        assertEquals(1, lines.size)
        assertEquals("It's & \"fine\"", lines[0].text)
    }

    @Test
    fun `逐字 span 保留时间与 x-translation`() {
        val ttml = """
            <tt xmlns:ttm="http://www.w3.org/ns/ttml#metadata"><body><div>
              <p begin="1.0" end="2.0">
                <span begin="1.0" end="1.5">Hel</span><span begin="1.5" end="2.0">lo</span>
                <span ttm:role="x-translation" xml:lang="zh-CN">你好</span>
                <span ttm:role="x-bg" begin="1.2" end="1.8">
                  <span begin="1.2" end="1.8">(bg)</span>
                </span>
              </p>
            </div></body></tt>
        """.trimIndent()

        val lines = LyricsParser.parseTtml(ttml)
        assertEquals(1, lines.size)
        assertEquals("Hello", lines[0].text)
        assertEquals("你好", lines[0].translation)
        assertEquals(2, lines[0].words.size)
        assertEquals(1_000L, lines[0].words[0].beginTime)
        assertEquals(2_000L, lines[0].words[1].endTime)
    }

    @Test
    fun `行内罗马音保留原词空格且不参与结束时间推断`() {
        val ttml = """
            <tt xmlns:ttm="http://www.w3.org/ns/ttml#metadata"><body><div>
              <p begin="1.0"><span>hello</span> <span>world</span><span ttm:role="x-roman"><span begin="1.0" end="5.0">he lo</span> <span>wurld</span></span><span ttm:role="x-translation">你好</span></p>
              <p begin="3.0" end="5.0">Next line</p>
            </div></body></tt>
        """.trimIndent()

        val lines = LyricsParser.parseTtml(ttml)
        assertEquals(2, lines.size)
        val first = lines.first()
        assertEquals("hello world", first.text)
        assertEquals("he lo wurld", first.romanization)
        assertEquals("你好", first.translation)
        assertEquals(3_000L, first.endTime)
        assertTrue(first.words.isEmpty())
    }

    @Test
    fun `Apple Music 逐字罗马音保留原有分隔和正文时间`() {
        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:itunes="http://music.apple.com/lyric-ttml-internal">
              <head><metadata><iTunesMetadata><transliterations>
                <transliteration xml:lang="ja-Latn">
                  <text for="L1"><span begin="1.0" end="1.5">ki</span><span begin="1.5" end="2.0">mi</span> <span begin="2.0" end="2.5">e</span></text>
                </transliteration>
              </transliterations></iTunesMetadata></metadata></head>
              <body><div>
                <p begin="1.0" end="2.5" itunes:key="L1"><span begin="1.0" end="1.5">き</span><span begin="1.5" end="2.0">み</span><span begin="2.0" end="2.5">へ</span></p>
              </div></body>
            </tt>
        """.trimIndent()

        val line = LyricsParser.parseTtml(ttml).single()
        assertEquals("きみへ", line.text)
        assertEquals("kimi e", line.romanization)
        assertEquals(listOf(1_000L, 1_500L, 2_000L), line.words.map { it.beginTime })
        assertEquals(2_500L, line.endTime)
    }

    @Test
    fun `tt 前缀根节点也能识别`() {
        val ttml = """
            <tt:tt xmlns:tt="http://www.w3.org/ns/ttml"><tt:body><tt:div>
              <tt:p begin="0" end="1">prefixed</tt:p>
            </tt:div></tt:body></tt:tt>
        """.trimIndent()

        val normalized = TtmlCompat.normalize(ttml)
        assertNotNull(normalized)
        assertTrue(normalized.contains("<tt "))
        assertEquals("prefixed", LyricsParser.parseTtml(ttml).single().text)
    }

    @Test
    fun `数字实体在后处理阶段也能解码`() {
        val lines = listOf(SyncedLyricLine(time = 0, text = "It&#x27;s"))
        assertEquals("It's", TtmlCompat.decodeNumericEntities(lines).single().text)
    }

    @Test
    fun `对唱 ttm_agent 保留左右声部对齐及合唱 group 语义`() {
        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
              <head><metadata>
                <ttm:agent type="person" xml:id="v1"/>
                <ttm:agent type="person" xml:id="v2"/>
                <ttm:agent type="group" xml:id="v1000"/>
              </metadata></head>
              <body><div>
                <p begin="1.0" end="3.0" ttm:agent="v1"><span begin="1.0" end="3.0">Left</span></p>
                <p begin="1.0" end="3.0" ttm:agent="v2"><span begin="1.0" end="3.0">Right</span></p>
                <p begin="4.0" end="6.0" ttm:agent="v1000"><span begin="4.0" end="6.0">Together</span></p>
              </div></body>
            </tt>
        """.trimIndent()

        val lines = LyricsParser.parseTtml(ttml)
        assertEquals(3, lines.size)
        assertEquals(LyricAlignment.START, lines[0].alignment)
        assertEquals("v1", lines[0].agentId)
        assertEquals(LyricAlignment.END, lines[1].alignment)
        assertEquals("v2", lines[1].agentId)
        assertEquals(LyricAlignment.UNSPECIFIED, lines[2].alignment)
        assertEquals("v1000", lines[2].agentId)
    }

    @Test
    fun `div 继承的 ttm_agent 与自定义演唱者 ID 也能区分对唱`() {
        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
              <body>
                <div ttm:agent="male"><p begin="1.0" end="2.0">Line A</p></div>
                <div ttm:agent="female"><p begin="2.0" end="3.0">Line B</p></div>
              </body>
            </tt>
        """.trimIndent()

        val lines = LyricsParser.parseTtml(ttml)
        assertEquals(2, lines.size)
        assertEquals(LyricAlignment.START, lines[0].alignment)
        assertEquals("male", lines[0].agentId)
        assertEquals(LyricAlignment.END, lines[1].alignment)
        assertEquals("female", lines[1].agentId)
    }

    @Test
    fun `同时起唱的缺 end 对唱行不会被另一位演唱者过早截断`() {
        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
              <body><div>
                <p begin="1.0" ttm:agent="v1">First singer</p>
                <p begin="1.2" end="3.0" ttm:agent="v2">Second singer</p>
                <p begin="4.0" end="5.0" ttm:agent="v1">First again</p>
              </div></body>
            </tt>
        """.trimIndent()

        val lines = LyricsParser.parseTtml(ttml)
        assertEquals(3, lines.size)
        assertEquals(4_000L, lines[0].endTime)
    }

    @Test
    fun `x-bg 伴唱保留词级时间与嵌套翻译且支持裸文本`() {
        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
              <body><div>
                <p begin="1.0" end="3.0" ttm:agent="v2">
                  <span begin="1.0" end="2.0">Lead</span>
                  <span ttm:role="x-bg" begin="1.5" end="2.8">
                    <span begin="1.5" end="2.0">(ooh</span> <span begin="2.0" end="2.8">yeah)</span>
                    <span ttm:role="x-translation">（哦耶）</span>
                  </span>
                </p>
                <p begin="4.0" end="6.0">
                  <span begin="4.0" end="5.0">Main</span>
                  <span ttm:role="x-bg" begin="4.5" end="5.8">(bare bg)</span>
                </p>
              </div></body>
            </tt>
        """.trimIndent()

        val lines = LyricsParser.parseTtml(ttml)
        assertEquals(2, lines.size)
        val firstBg = lines[0].accompaniments.single()
        assertTrue(firstBg.isBackground)
        assertEquals("(ooh yeah)", firstBg.text)
        assertEquals("（哦耶）", firstBg.translation)
        assertEquals(LyricAlignment.END, firstBg.alignment)
        assertEquals(2, firstBg.words.size)
        assertEquals(firstBg.text, firstBg.words.joinToString("") { it.text })
        assertEquals(listOf(1_500L to 2_000L, 2_000L to 2_800L), firstBg.words.map { it.beginTime to it.endTime })

        val secondBg = lines[1].accompaniments.single()
        assertTrue(secondBg.isBackground)
        assertEquals("(bare bg)", secondBg.text)
        assertTrue(secondBg.words.isEmpty())
    }

    @Test
    fun `同一时刻的多条伴唱各自保留全角括号和注释`() {
        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
              <body><div><p begin="1.0" end="3.0">
                <span begin="1.0" end="2.0">A</span>
                <span ttm:role="x-bg" begin="1.5" end="2.8">
                  <span begin="1.5" end="2.0">（B）</span>
                  <span ttm:role="x-roman">罗马音</span>
                </span>
                <span ttm:role="x-bg" begin="1.5" end="2.8">C</span>
              </p></div></body>
            </tt>
        """.trimIndent()

        val backing = LyricsParser.parseTtml(ttml).single().accompaniments
        assertEquals(listOf("（B）", "C"), backing.map { it.text })
        assertEquals("（B）", backing.first().words.single().text)
        assertEquals(listOf("罗马音", null), backing.map { it.romanization })
    }

    @Test
    fun `br 换行标签保留词间空格而不粘连`() {
        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml"><body><div>
              <p begin="1.0" end="3.0"><span begin="1.0" end="2.0">First</span><br/><span begin="2.0" end="3.0">Second</span></p>
            </div></body></tt>
        """.trimIndent()

        val line = LyricsParser.parseTtml(ttml).single()
        assertEquals("First Second", line.text)
    }

    @Test
    fun `AMLL 常见 type_other 的 v2 仍识别为右声部而非合唱组`() {
        val ttml = """
            <tt xmlns="http://www.w3.org/ns/ttml" xmlns:ttm="http://www.w3.org/ns/ttml#metadata">
              <head><metadata>
                <ttm:agent type="person" xml:id="v1"/>
                <ttm:agent type="other" xml:id="v2"/>
              </metadata></head>
              <body><div>
                <p begin="1.0" end="3.0" ttm:agent="v1"><span begin="1.0" end="3.0">Line 1</span></p>
                <p begin="3.0" end="5.0" ttm:agent="v2"><span begin="3.0" end="5.0">Line 2</span></p>
              </div></body>
            </tt>
        """.trimIndent()

        val lines = LyricsParser.parseTtml(ttml)
        assertEquals(2, lines.size)
        assertEquals(LyricAlignment.START, lines[0].alignment)
        assertEquals("v1", lines[0].agentId)
        assertEquals(LyricAlignment.END, lines[1].alignment)
        assertEquals("v2", lines[1].agentId)
    }
}
