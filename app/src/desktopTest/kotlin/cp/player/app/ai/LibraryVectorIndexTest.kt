package cp.player.app.ai

import cp.player.core.ai.AiConfig
import cp.player.core.ai.AiErrorKind
import cp.player.core.ai.AiException
import cp.player.core.ai.AiProviderType
import cp.player.core.music.TrackSummary
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.file.Files
import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LibraryVectorIndexTest {

    private val tempDirs = mutableListOf<File>()

    private fun newTempDir(): File = Files.createTempDirectory("cp-vec-test-").toFile().also {
        tempDirs += it
    }

    @AfterTest
    fun cleanup() {
        tempDirs.forEach { it.deleteRecursively() }
        tempDirs.clear()
    }

    @Test
    fun `l2 normalization and dot product match exact cosine similarity`() {
        val a = listOf(3f, 4f, 0f, 12f)
        val b = listOf(1f, 2f, 2f, 4f)
        val normA = AiVectorMath.normalizeL2(a)
        val normB = AiVectorMath.normalizeL2(b)

        val lenA = sqrt(normA.sumOf { (it * it).toDouble() })
        val lenB = sqrt(normB.sumOf { (it * it).toDouble() })
        assertTrue(abs(lenA - 1.0) < 1e-5)
        assertTrue(abs(lenB - 1.0) < 1e-5)

        val dot = AiVectorMath.dotProduct(normA, normB)
        // 手算余弦：(3*1 + 4*2 + 0*2 + 12*4) / (13 * 5) = 59 / 65 ≈ 0.907692
        assertTrue(abs(dot - 59.0 / 65.0) < 1e-5, "Expected 59/65, got $dot")
    }

    @Test
    fun `binary codec round-trips metadata and float arrays and rejects corrupted bytes`() {
        val entries = listOf(
            LibraryVectorIndex.Entry(
                key = "netease://song/101",
                trackId = "101",
                name = "晴天",
                artist = "周杰伦",
                album = "叶惠美",
                coverUrl = "https://example.com/1.jpg",
                durationMs = 269_000L,
                originalMediaId = "netease://song/101",
                source = AiSearchSource.PLAYLIST.name,
                detail = "华语青春回忆",
                tags = listOf("华语", "流行"),
                year = 2003,
                language = "华语",
                era = "00年代",
                profileStyles = listOf("校园民谣", "流行摇滚"),
                profileMoods = listOf("怀旧", "温柔"),
                profileScenes = listOf("雨天", "通勤"),
                lyricsSnippet = "故事的小黄花 从出生那年就飘着",
                textHash = "abcd1234",
                model = "bge-m3",
                endpointNs = "ns1",
                dim = 16,
                vector = AiVectorMath.normalizeL2(FloatArray(16) { (it + 1).toFloat() }),
                updatedAtMs = 1_700_000_000_000L,
            ),
        )
        val encoded = LibraryVectorBinaryCodec.encode(entries)
        val decoded = LibraryVectorBinaryCodec.decode(encoded)
        assertNotNull(decoded)
        assertEquals(entries, decoded)

        assertNull(LibraryVectorBinaryCodec.decode(byteArrayOf(1, 2, 3, 4)))
        val corrupted = encoded.copyOf().also { it[0] = 'X'.code.toByte() }
        assertNull(LibraryVectorBinaryCodec.decode(corrupted))
        assertNull(LibraryVectorBinaryCodec.decode(encoded.copyOf(encoded.size - 8)))
    }

    @Test
    fun `sync skips redundant disk writes when unchanged and rebuilds on e5 prefix switch`() = runTest {
        val dir = newTempDir()
        var activeModel = "text-embedding-3-small"
        var embedCalls = 0
        val sampleTrack = TrackSummary("local://audio/rain.mp3", "雨天", "孙燕姿", "风筝", null, 240_000L)
        val doc = LibraryVectorIndex.Doc(
            track = sampleTrack,
            source = AiSearchSource.LOCAL,
            detail = null,
            tags = setOf("华语流行"),
            year = 2001,
            lyricsSnippet = "窗外下着雨 心情很安静",
        )
        val profileStore = SongProfileStore(dirProvider = { dir.absolutePath })
        val index = LibraryVectorIndex(
            dirProvider = { dir.absolutePath },
            profileStore = profileStore,
            configProvider = {
                AiConfig(
                    enabled = true,
                    provider = AiProviderType.OPENAI,
                    apiKey = "sk-test-12345",
                    aiSearchEnabled = true,
                    embeddingModel = activeModel,
                    songProfilingEnabled = false,
                )
            },
            embedder = { texts, _ ->
                embedCalls++
                Result.success(
                    texts.map { text ->
                        List(24) { idx -> if (idx == 0) 1f else (text.length % (idx + 2)).toFloat() * 0.05f }
                    },
                )
            },
            docsCollector = {
                LibraryVectorIndex.CollectResult(
                    docs = listOf(doc),
                    localKeys = setOf(AiIndexKeys.of(sampleTrack)),
                    remoteKeys = emptySet(),
                    localScanOk = true,
                )
            },
        )

        index.syncOnce()
        assertEquals(1, embedCalls)
        assertEquals(1, index.size())
        val binFile = File(dir, "library-vectors.bin")
        assertTrue(binFile.exists())
        val mtimeAfterFirstSync = binFile.lastModified()
        val sizeAfterFirstSync = binFile.length()
        assertTrue(sizeAfterFirstSync > 0L)

        // 第二次同步内容未变：不应触发 embedder，也不应重写磁盘文件
        Thread.sleep(25)
        index.syncOnce()
        assertEquals(1, embedCalls)
        assertEquals(mtimeAfterFirstSync, binFile.lastModified())

        // 切换到 e5 模型：passagePrefix 导致文档文本与哈希变化，自动重建索引一次
        activeModel = "intfloat/multilingual-e5-large"
        val defaultDoc = AiDocText.build("雨天", "孙燕姿", "风筝", listOf("华语流行"), null, model = "bge-m3")
        val e5Doc = AiDocText.build("雨天", "孙燕姿", "风筝", listOf("华语流行"), null, model = activeModel)
        assertNotEquals(defaultDoc, e5Doc)
        assertTrue(e5Doc.startsWith("passage: "))

        index.syncOnce()
        assertEquals(2, embedCalls)
        assertEquals(1, index.size())
    }

    @Test
    fun `migrates legacy json index to binary and deletes legacy json`() = runTest {
        val dir = newTempDir()
        val legacyFile = File(dir, "library-vectors.json")
        val legacyPayload = LibraryVectorIndex.LegacyIndexFile(
            version = 1,
            entries = listOf(
                LibraryVectorIndex.LegacyEntry(
                    key = "legacy-1",
                    trackId = "legacy-1",
                    name = "夜曲",
                    artist = "周杰伦",
                    source = AiSearchSource.LOCAL.name,
                    textHash = "h1",
                    model = "bge-m3",
                    endpointNs = "ns",
                    dim = 16,
                    vector = List(16) { 2f },
                ),
            ),
        )
        legacyFile.writeText(Json.encodeToString(legacyPayload))

        val index = LibraryVectorIndex(
            dirProvider = { dir.absolutePath },
            profileStore = SongProfileStore(dirProvider = { dir.absolutePath }),
        )
        index.loadIfNeeded()

        assertEquals(1, index.size())
        assertTrue(File(dir, "library-vectors.bin").exists())
        assertFalse(legacyFile.exists(), "Legacy JSON file should be removed after binary migration")

        val hits = index.nearest(FloatArray(16) { 1f }, minSim = 0.9)
        assertEquals(1, hits.size)
        assertTrue(hits[0].similarity > 0.99)
    }

    @Test
    fun `song profiling enriches AiDocText when enabled and stays off by default`() = runTest {
        val dir = newTempDir()
        var llmCalls = 0
        val store = SongProfileStore(
            dirProvider = { dir.absolutePath },
            llmRequester = { _, _, _ ->
                llmCalls++
                Result.success(
                    """
                    {"items":[{"index":0,"styles":["City Pop","复古流行"],"moods":["浪漫","微醺"],"scenes":["夜晚兜风","海边"],"language":"日语","era":"80年代","summary":"轻快复古的都会夜景律动"}]}
                    """.trimIndent(),
                )
            },
        )
        val input = SongProfileStore.ProfileInput(
            key = "track-citypop",
            name = "Plastic Love",
            artist = "竹内まりや",
            album = "Variety",
        )

        // 默认关闭时不消耗任何 LLM token
        val offConfig = AiConfig(enabled = true, apiKey = "sk-test", aiSearchEnabled = true, songProfilingEnabled = false)
        assertEquals(0, store.profilePendingTracks(listOf(input), offConfig))
        assertEquals(0, llmCalls)

        // 显式开启后批量生成画像并持久化，且拼入 AiDocText
        val onConfig = offConfig.copy(songProfilingEnabled = true)
        assertEquals(1, store.profilePendingTracks(listOf(input), onConfig))
        assertEquals(1, llmCalls)
        val profile = store.get(input.key)
        assertNotNull(profile)
        assertEquals(listOf("City Pop", "复古流行"), profile.styles)
        assertEquals("日语", profile.language)

        // 重加载持久化文件验证
        val reloaded = SongProfileStore(dirProvider = { dir.absolutePath })
        assertNotNull(reloaded.get(input.key))

        val docText = AiDocText.build(
            name = input.name,
            artist = input.artist,
            album = input.album,
            tags = emptyList(),
            context = null,
            styles = profile.styles,
            moods = profile.moods,
            scenes = profile.scenes,
            language = profile.language,
            era = profile.era,
            summary = profile.summary,
            lyricsSnippet = AiDocText.cleanLyricsSnippet("[00:12.34] 突然のキスや熱いまなざしで"),
        )
        assertTrue(docText.contains("City Pop"))
        assertTrue(docText.contains("夜晚兜风"))
        assertTrue(docText.contains("日语"))
        assertTrue(docText.contains("突然のキスや熱いまなざしで"))
        assertFalse(docText.contains("00:12.34"))
    }

    @Test
    fun `chorus lyrics prioritization, generic playlist filter, and rate-limit cooldown work`() = runTest {
        val rawLyrics = """
            [ti:测试曲]
            [00:01.00]作词：张三
            [00:02.00]作曲：李四
            [00:10.00]前奏的微风吹过
            [00:30.00]夜空中最亮的星请照亮我前行
            [00:45.00]平凡的路口
            [01:20.00]夜空中最亮的星请照亮我前行
        """.trimIndent()
        val snippet = AiDocText.cleanLyricsSnippet(rawLyrics)
        assertNotNull(snippet)
        assertTrue(snippet.startsWith("夜空中最亮的星请照亮我前行"), "Repeated chorus line should come first: $snippet")
        assertFalse(snippet.contains("作词"))

        val filtered = AiDocText.filterMeaningfulContexts(listOf("我喜欢的音乐", "新建歌单1", "深夜写代码"))
        assertEquals(listOf("深夜写代码"), filtered)

        val dir = newTempDir()
        var calls = 0
        val store = SongProfileStore(
            dirProvider = { dir.absolutePath },
            llmRequester = { _, _, _ ->
                calls++
                Result.failure(AiException(AiErrorKind.RATE_LIMIT, 429, "rate limited"))
            },
        )
        val cfg = AiConfig(enabled = true, apiKey = "sk-test", aiSearchEnabled = true, songProfilingEnabled = true)
        val inputs = listOf(
            SongProfileStore.ProfileInput("k1", "Song 1", "Artist 1"),
            SongProfileStore.ProfileInput("k2", "Song 2", "Artist 2"),
        )
        assertEquals(0, store.profilePendingTracks(inputs, cfg))
        assertTrue(store.isCooldownActive())
        assertEquals(1, calls)
        // 冷却期内再次触发不再消耗请求
        assertEquals(0, store.profilePendingTracks(inputs, cfg))
        assertEquals(1, calls)
    }
}
