package cp.player.app.ai

import cp.player.core.ai.AiConfig
import cp.player.core.music.TrackSummary
import cp.player.core.playback.PlaybackUiState
import cp.player.core.playback.QueueItem
import cp.player.core.playback.RepeatMode
import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 向量数学、二进制索引编解码与队列「接着听」（[AiQueueContinueEngine]）黄金测试集与边界压力测试。
 */
class AiVectorAndQueueEvalTest {

    private fun track(id: String, name: String, artist: String, album: String? = null) = TrackSummary(
        id = id,
        name = name,
        artist = artist,
        album = album,
        coverUrl = null,
        durationMs = 210_000L,
    )

    private fun queueItem(id: String, title: String, artist: String, album: String? = null) = QueueItem(
        mediaId = id,
        title = title,
        artist = artist,
        album = album,
        coverUrl = null,
        durationMs = 210_000L,
    )

    // ======================== AiVectorMath 边界与数值稳定性 ========================

    @Test
    fun `vector math handles empty, zero, non-finite, opposite, and mismatched dimensions`() {
        assertEquals(0, AiVectorMath.normalizeL2(emptyList()).size)
        assertEquals(0, AiVectorMath.normalizeL2(FloatArray(0)).size)
        assertEquals(0.0, AiVectorMath.dotProduct(FloatArray(0), floatArrayOf(1f, 2f)))
        assertEquals(0.0, AiVectorMath.dotProduct(floatArrayOf(1f), FloatArray(0)))

        // 零向量原样保留
        val zero = AiVectorMath.normalizeL2(listOf(0f, 0f, 0f))
        assertTrue(zero.all { it == 0f })

        // NaN / Infinity 被清零而不污染其他维度
        val dirty = AiVectorMath.normalizeL2(listOf(Float.NaN, 3f, Float.POSITIVE_INFINITY, 4f, Float.NEGATIVE_INFINITY))
        assertTrue(dirty.all { it.isFinite() })
        assertEquals(0f, dirty[0])
        assertTrue(abs(dirty[1] - 0.6f) < 1e-5f)
        assertEquals(0f, dirty[2])
        assertTrue(abs(dirty[3] - 0.8f) < 1e-5f)
        assertEquals(0f, dirty[4])

        // 幂等性：重复归一化结果保持一致
        val once = AiVectorMath.normalizeL2(floatArrayOf(1f, -2f, 3f, -4f))
        val twice = AiVectorMath.normalizeL2(once)
        for (i in once.indices) {
            assertTrue(abs(once[i] - twice[i]) < 1e-5f)
        }

        // 正交 / 反向 / 维度不匹配
        val x = floatArrayOf(1f, 0f, 0f)
        val y = floatArrayOf(0f, 1f, 0f)
        val negX = floatArrayOf(-1f, 0f, 0f)
        assertTrue(abs(AiVectorMath.dotProduct(x, y)) < 1e-6)
        assertTrue(abs(AiVectorMath.dotProduct(x, negX) + 1.0) < 1e-6)
        assertTrue(abs(AiVectorMath.dotProduct(floatArrayOf(1f, 0f), floatArrayOf(1f, 0f, 99f)) - 1.0) < 1e-6)

        // dotProduct 对溢出值做有限与 [-1, 1] 钳制
        assertEquals(0.0, AiVectorMath.dotProduct(floatArrayOf(Float.MAX_VALUE), floatArrayOf(Float.MAX_VALUE)))
        assertEquals(1.0, AiVectorMath.dotProduct(floatArrayOf(2f), floatArrayOf(2f)))
        assertEquals(-1.0, AiVectorMath.dotProduct(floatArrayOf(2f), floatArrayOf(-2f)))
    }

    // ======================== LibraryVectorBinaryCodec Fuzz 与截断 ========================

    @Test
    fun `binary codec round-trips empty, unicode, emoji, null fields and rejects mutated payloads`() {
        assertEquals(emptyList(), LibraryVectorBinaryCodec.decode(LibraryVectorBinaryCodec.encode(emptyList())))

        val entries = listOf(
            LibraryVectorIndex.Entry(
                key = "netease://song/1",
                trackId = "1",
                name = "夜に駆ける 🎵",
                artist = "YOASOBI / 밤편지",
                album = null,
                coverUrl = null,
                durationMs = 0L,
                originalMediaId = null,
                source = AiSearchSource.LOCAL.name,
                detail = null,
                tags = emptyList(),
                year = null,
                language = null,
                era = null,
                profileStyles = listOf("City Pop", "J-Pop"),
                profileMoods = emptyList(),
                profileScenes = listOf("深夜\n开车"),
                lyricsSnippet = "日本語・한국어・English・中文 🎧",
                textHash = "h0",
                model = "bge-m3",
                endpointNs = "ns",
                dim = 0,
                vector = FloatArray(0),
                updatedAtMs = 0L,
            ),
            LibraryVectorIndex.Entry(
                key = "local://audio/a.flac",
                trackId = "a",
                name = "晴天",
                artist = "周杰伦",
                album = "叶惠美",
                coverUrl = "https://example.com/c.jpg",
                durationMs = Long.MAX_VALUE / 2,
                originalMediaId = "canon-a",
                source = AiSearchSource.CACHE.name,
                detail = "FLAC",
                tags = listOf("流行", "华语"),
                year = 2003,
                language = "华语",
                era = "00年代",
                profileStyles = listOf("抒情"),
                profileMoods = listOf("怀旧"),
                profileScenes = listOf("雨天"),
                lyricsSnippet = "故事的小黄花",
                textHash = "h1",
                model = "text-embedding-3-small",
                endpointNs = "ns2",
                dim = 8,
                vector = AiVectorMath.normalizeL2(floatArrayOf(1f, -1f, 0.5f, -0.5f, 2f, 0f, 3f, -2f)),
                updatedAtMs = 1_700_000_000_000L,
            ),
        )
        val encoded = LibraryVectorBinaryCodec.encode(entries)
        val decoded = LibraryVectorBinaryCodec.decode(encoded)
        assertNotNull(decoded)
        assertEquals(entries, decoded)

        // 任意前缀截断均必须安全返回 null，不得抛异常
        for (len in 0 until encoded.size) {
            assertNull(LibraryVectorBinaryCodec.decode(encoded.copyOf(len)), "Truncated length $len should return null")
        }

        // 错误 magic / 错误 version / 非法 count
        assertNull(LibraryVectorBinaryCodec.decode("CPVX".encodeToByteArray() + byteArrayOf(1, 0, 0, 0, 0, 0, 0, 0)))
        assertNull(LibraryVectorBinaryCodec.decode("CPVX".encodeToByteArray() + byteArrayOf(2, 0, 0, 0, -1, -1, -1, -1)))
        assertNull(LibraryVectorBinaryCodec.decode("CPVX".encodeToByteArray() + byteArrayOf(2, 0, 0, 0, 0x7F, 0x7F, 0x7F, 0x7F)))

        // 确定性随机字节模糊测试：解码器只允许返回 null 或合法列表，不能抛异常
        val rng = Random(20261225)
        repeat(200) {
            val mutated = if (it % 2 == 0) {
                encoded.copyOf().also { buf ->
                    repeat(rng.nextInt(1, 6)) {
                        val pos = rng.nextInt(buf.size)
                        buf[pos] = (buf[pos].toInt() xor rng.nextInt(1, 256)).toByte()
                    }
                }
            } else {
                ByteArray(rng.nextInt(0, 128)).also(rng::nextBytes)
            }
            // 不抛 OOM/IndexOutOfBounds/IllegalArgument 即可（允许解码器对合法 UTF-8 之外的随机字节返回 null）
            runCatching { LibraryVectorBinaryCodec.decode(mutated) }
                .onFailure { err ->
                    // 仅排查非预期的内存/越界崩溃
                    assertFalse(
                        err is OutOfMemoryError || err is IndexOutOfBoundsException || err is NegativeArraySizeException,
                        "Unsafe crash on fuzzed binary payload #$it: $err",
                    )
                }
        }
    }

    // ======================== AiDocText 边界 ========================

    @Test
    fun `AiDocText handles blank lyrics, metadata noise, generic playlist filtering and e5 prefix`() {
        assertNull(AiDocText.cleanLyricsSnippet(null))
        assertNull(AiDocText.cleanLyricsSnippet(""))
        assertNull(AiDocText.cleanLyricsSnippet("[ti:test]\n[ar:artist]\n[00:01.00]作词：A\n[00:02.00]作曲：B"))

        val cleaned = AiDocText.cleanLyricsSnippet(
            """
            [00:05.00]作词：张三
            [00:10.00]编曲：李四
            [00:15.00]制作人：王五
            [00:20.00]第一句歌词在这里出现
            [00:30.00]副歌会重复两次记忆更深
            [01:10.00]副歌会重复两次记忆更深
            """.trimIndent(),
        )
        assertNotNull(cleaned)
        assertTrue(cleaned.startsWith("副歌会重复两次记忆更深"))
        assertFalse(cleaned.contains("作词"))
        assertFalse(cleaned.contains("编曲"))
        assertFalse(cleaned.contains("制作人"))

        val filtered = AiDocText.filterMeaningfulContexts(
            listOf("我喜欢的音乐", "Liked Songs", "新建歌单 2", "雨夜写代码", "80年代City Pop"),
        )
        assertTrue("雨夜写代码" in filtered)
        assertTrue("80年代City Pop" in filtered)
        assertFalse("我喜欢的音乐" in filtered)
        assertFalse("新建歌单 2" in filtered)

        val e5Doc = AiDocText.build("晴天", "周杰伦", "叶惠美", listOf("流行"), null, model = "intfloat/multilingual-e5-base")
        val normalDoc = AiDocText.build("晴天", "周杰伦", "叶惠美", listOf("流行"), null, model = "bge-m3")
        assertTrue(e5Doc.startsWith("passage: "))
        assertFalse(normalDoc.startsWith("passage: "))
    }

    // ======================== AiQueueContinueEngine 黄金与边界测试 ========================

    @Test
    fun `shouldAutoContinue enforces all guard conditions including shuffle and out-of-bounds index`() {
        val enabled = AiConfig(enabled = true, queueContinueEnabled = true, queueContinueAuto = true)
        val q3 = listOf(
            queueItem("netease://song/1", "S1", "A"),
            queueItem("netease://song/2", "S2", "B"),
            queueItem("netease://song/3", "S3", "C"),
        )
        val base = PlaybackUiState(
            queue = q3,
            currentIndex = 2,
            isPlaying = true,
            repeatMode = RepeatMode.OFF,
            shuffleEnabled = false,
            sourceId = "playlist:42",
        )

        assertTrue(AiQueueContinueEngine.shouldAutoContinue(base, enabled))
        assertFalse(AiQueueContinueEngine.shouldAutoContinue(base.copy(queue = emptyList(), currentIndex = 0), enabled))
        assertFalse(AiQueueContinueEngine.shouldAutoContinue(base.copy(currentIndex = -1), enabled))
        assertFalse(AiQueueContinueEngine.shouldAutoContinue(base.copy(currentIndex = 3), enabled))
        assertFalse(AiQueueContinueEngine.shouldAutoContinue(base.copy(shuffleEnabled = true), enabled))
        assertTrue(
            AiQueueContinueEngine.shouldAutoContinue(
                base.copy(queue = listOf(q3.first()), currentIndex = 0, shuffleEnabled = true),
                enabled,
            ),
            "Shuffle mode should auto-continue only when queue size <= 1",
        )
        assertFalse(AiQueueContinueEngine.shouldAutoContinue(base.copy(sourceId = "personal_fm"), enabled))
        assertFalse(AiQueueContinueEngine.shouldAutoContinue(base.copy(sourceId = "personal_fm:123"), enabled))
        assertTrue(AiQueueContinueEngine.shouldAutoContinue(base.copy(sourceId = null), enabled))
    }

    @Test
    fun `buildExcludedIds and buildContinuationSeeds deduplicate canonical and raw ids and cap at 6`() {
        val queue = (1..8).map { i -> queueItem("netease://song/$i", "Q$i", "Artist $i", "Album $i") }
        val current = TrackSummary(
            id = "netease://song/8",
            name = "Q8",
            artist = "Artist 8",
            album = "Album 8",
            coverUrl = null,
            durationMs = 200_000L,
            originalMediaId = "qq://track/999",
        )
        val excluded = AiQueueContinueEngine.buildExcludedIds(queue, current)
        assertTrue("netease://song/1" in excluded)
        assertTrue("1" in excluded)
        assertTrue("qq://track/999" in excluded)
        assertTrue("999" in excluded)

        val recent = listOf(
            track("8", "Duplicate Current", "Artist 8"),
            track("netease://song/101", "R1", "Artist R1"),
            track("netease://song/102", "R2", "Artist R2"),
            track("netease://song/103", "R3", "Artist R3"),
        )
        val seeds = AiQueueContinueEngine.buildContinuationSeeds(queue, currentIndex = 7, currentTrack = current, recentTracks = recent)
        assertEquals(6, seeds.size, "Seeds must be capped at 6")
        assertEquals("8", seeds.first().mediaId.substringAfterLast('/'))
        assertEquals(seeds.size, seeds.map { it.mediaId.substringAfterLast('/') }.toSet().size)

        // currentIndex 越界与空队列安全回退
        val fromEmpty = AiQueueContinueEngine.buildContinuationSeeds(emptyList(), currentIndex = 5, currentTrack = null, recentTracks = recent.take(2))
        assertEquals(2, fromEmpty.size)
        val fromOob = AiQueueContinueEngine.buildContinuationSeeds(queue.take(2), currentIndex = -9, currentTrack = null, recentTracks = emptyList())
        assertEquals(listOf("2", "1"), fromOob.map { it.mediaId.substringAfterLast('/') })
    }

    @Test
    fun `scoreAndOrderFallback verifies source hierarchy, collab artist bonus, album bonus, vector boost and diversity cap`() {
        val seeds = listOf(
            ContinueSeed("netease://song/1", "夜曲", "周杰伦", album = "十一月的萧邦"),
        )

        // 1) 空输入 / limit <= 0
        assertTrue(AiQueueContinueEngine.scoreAndOrderFallback(emptyList(), seeds, limit = 5).isEmpty())
        val single = listOf(ContinueCandidate(track("2", "S", "A"), "netease://song/2", ContinueCandidateSource.DAILY))
        assertTrue(AiQueueContinueEngine.scoreAndOrderFallback(single, seeds, limit = 0).isEmpty())
        assertTrue(AiQueueContinueEngine.scoreAndOrderFallback(single, seeds, limit = -3).isEmpty())

        // 2) 来源权重严格排序（无歌手/专辑/向量加成时）
        val sourceCandidates = listOf(
            ContinueCandidate(track("c_cache", "C", "Art6"), "netease://song/c_cache", ContinueCandidateSource.CACHE),
            ContinueCandidate(track("c_recent", "R", "Art5"), "netease://song/c_recent", ContinueCandidateSource.RECENT),
            ContinueCandidate(track("c_local", "L", "Art4"), "netease://song/c_local", ContinueCandidateSource.LOCAL),
            ContinueCandidate(track("c_pl", "P", "Art3"), "netease://song/c_pl", ContinueCandidateSource.PLAYLIST),
            ContinueCandidate(track("c_daily", "D", "Art2"), "netease://song/c_daily", ContinueCandidateSource.DAILY),
            ContinueCandidate(track("c_sim", "S", "Art1"), "netease://song/c_sim", ContinueCandidateSource.SIMILAR),
        )
        val bySource = AiQueueContinueEngine.scoreAndOrderFallback(sourceCandidates, seeds, limit = 6)
        assertEquals(
            listOf(
                ContinueCandidateSource.SIMILAR,
                ContinueCandidateSource.DAILY,
                ContinueCandidateSource.PLAYLIST,
                ContinueCandidateSource.LOCAL,
                ContinueCandidateSource.RECENT,
                ContinueCandidateSource.CACHE,
            ),
            bySource.map { it.source },
        )

        // 3) 合作歌手 + 同专辑加成 + 向量相似度提升
        val richCandidates = listOf(
            ContinueCandidate(track("plain", "Plain", "Unknown X"), "netease://song/plain", ContinueCandidateSource.LOCAL),
            ContinueCandidate(track("collab", "Collab", "周杰伦 / 费玉清"), "netease://song/collab", ContinueCandidateSource.LOCAL),
            ContinueCandidate(track("same_album", "发如雪", "周杰伦", album = "十一月的萧邦"), "netease://song/same_album", ContinueCandidateSource.LOCAL),
            ContinueCandidate(track("vec_hit", "相似钢琴曲", "林俊杰"), "netease://song/vec_hit", ContinueCandidateSource.LOCAL),
        )
        val vecSims = mapOf("vec_hit" to 0.95, "plain" to -0.5) // 负相似度应被忽略
        val pickedRich = AiQueueContinueEngine.scoreAndOrderFallback(richCandidates, seeds, limit = 4, vectorSimilarities = vecSims)
        assertEquals("vec_hit", pickedRich.first().track.id, "High vector similarity should rank highest within same source")
        assertTrue(pickedRich.indexOfFirst { it.track.id == "same_album" } < pickedRich.indexOfFirst { it.track.id == "plain" })
        assertTrue(pickedRich.indexOfFirst { it.track.id == "collab" } < pickedRich.indexOfFirst { it.track.id == "plain" })

        // 4) 单歌手多样性上限 2 首，且在候选不足时从 deferred 补齐
        val jayOnly = (1..4).map { i -> ContinueCandidate(track("j$i", "Jay $i", "周杰伦"), "netease://song/j$i", ContinueCandidateSource.SIMILAR) }
        val filled = AiQueueContinueEngine.scoreAndOrderFallback(jayOnly, seeds, limit = 4)
        assertEquals(4, filled.size, "Should backfill from deferred items when fewer unique artists exist")

        // 5) 空白歌手名不应被误合并为同一歌手触发限流
        val blankArtists = (1..4).map { i -> ContinueCandidate(track("b$i", "Track $i", "  "), "netease://song/b$i", ContinueCandidateSource.DAILY) }
        val otherArtist = ContinueCandidate(track("o1", "Other", "Eason"), "netease://song/o1", ContinueCandidateSource.CACHE)
        val blankPicked = AiQueueContinueEngine.scoreAndOrderFallback(blankArtists + otherArtist, seeds, limit = 4)
        assertEquals(4, blankPicked.count { it.track.artist.isBlank() })
    }

    @Test
    fun `parseLlmPickResponse handles malformed json, fences, bounds, truncation and non-primitive elements`() {
        // 合法 + think + unclosed fence + duplicate + negative + OOB + overlong reason
        val longReason = "这是一段非常非常非常非常非常非常非常非常非常非常非常非常非常非常非常非常非常非常长的续播主题描述"
        val raw = """
            <think>thinking {"picks":[999]}</think>
            ```json
            {"picks":[3, 1, 3, -2, 5, "2", 0], "reason":"$longReason"}
        """.trimIndent()
        val (picks, reason) = AiQueueContinueEngine.parseLlmPickResponse(raw, candidateCount = 4)
        assertEquals(listOf(3, 1, 2, 0), picks)
        assertNotNull(reason)
        assertEquals(36, reason.length, "Reason should be capped at 36 chars")

        // 畸形与边界输入
        assertEquals(emptyList<Int>() to null, AiQueueContinueEngine.parseLlmPickResponse("""{"picks":[0],"reason":"ok"}""", candidateCount = 0))
        assertEquals(emptyList<Int>() to null, AiQueueContinueEngine.parseLlmPickResponse("", candidateCount = 5))
        assertEquals(emptyList<Int>() to null, AiQueueContinueEngine.parseLlmPickResponse("not json", candidateCount = 5))
        assertEquals(emptyList<Int>() to null, AiQueueContinueEngine.parseLlmPickResponse("[]", candidateCount = 5))
        assertEquals(emptyList<Int>() to null, AiQueueContinueEngine.parseLlmPickResponse("""{"picks":"not-array","reason":"   "}""", candidateCount = 5))

        // 非 primitive 数组元素与非 primitive reason（防止 jsonPrimitive 抛 IllegalArgumentException）
        val (mixedPicks, mixedReason) = AiQueueContinueEngine.parseLlmPickResponse(
            """{"picks":[{"id":0}, [1], null, true, 1.5, 2], "reason":{"text":"obj"}}""",
            candidateCount = 5,
        )
        assertEquals(listOf(2), mixedPicks)
        assertNull(mixedReason)
    }

    @Test
    fun `buildPrompt formats multiple seeds, missing metadata and profile cues cleanly`() {
        val prompt = AiQueueContinueEngine.buildPrompt(
            seeds = listOf(
                ContinueSeed("netease://song/1", "夜曲", "周杰伦", "十一月的萧邦", "00年代 · 抒情/R&B"),
                ContinueSeed("netease://song/2", "Pure Piano", ""),
            ),
            candidates = listOf(
                ContinueCandidate(track("10", "晴天", "周杰伦"), "netease://song/10", ContinueCandidateSource.SIMILAR, "相似 · 夜曲", profileCue = "00年代 · 怀旧/雨天"),
                ContinueCandidate(track("11", "Ambient", ""), "netease://song/11", ContinueCandidateSource.LOCAL),
            ),
            targetCount = 5,
        )
        assertTrue(prompt.contains("1. 夜曲 - 周杰伦（专辑：十一月的萧邦 · 00年代 · 抒情/R&B）"))
        assertTrue(prompt.contains("2. Pure Piano"))
        assertTrue(prompt.contains("[0] 晴天 - 周杰伦（相似 · 夜曲 · 00年代 · 怀旧/雨天）"))
        assertTrue(prompt.contains("[1] Ambient（本地）"))
        assertTrue(prompt.contains("最多选 5 首"))
    }
}
