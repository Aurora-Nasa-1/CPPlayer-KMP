package cp.player.app.ai

import cp.player.core.ai.AiConfig
import cp.player.core.music.TrackSummary
import cp.player.core.playback.PlaybackUiState
import cp.player.core.playback.QueueItem
import cp.player.core.playback.RepeatMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AiQueueContinueEngineTest {

    private fun sampleQueue(size: Int = 3): List<QueueItem> = List(size) { idx ->
        QueueItem(
            mediaId = "netease://song/${100 + idx}",
            title = "Song $idx",
            artist = if (idx == 0) "Artist A" else "Artist B",
            album = "Album $idx",
            coverUrl = null,
            durationMs = 200_000L,
        )
    }

    @Test
    fun `shouldAutoContinue 仅在开启开关且顺播至队尾时触发`() {
        val queue = sampleQueue(3)
        val enabledCfg = AiConfig(enabled = true, queueContinueEnabled = true, queueContinueAuto = true)
        val baseState = PlaybackUiState(
            queue = queue,
            currentIndex = 2,
            isPlaying = true,
            repeatMode = RepeatMode.OFF,
            shuffleEnabled = false,
            sourceId = "playlist:1",
        )

        assertTrue(AiQueueContinueEngine.shouldAutoContinue(baseState, enabledCfg))
        assertFalse(AiQueueContinueEngine.shouldAutoContinue(baseState.copy(currentIndex = 1), enabledCfg))
        assertFalse(AiQueueContinueEngine.shouldAutoContinue(baseState.copy(repeatMode = RepeatMode.ALL), enabledCfg))
        assertFalse(AiQueueContinueEngine.shouldAutoContinue(baseState.copy(repeatMode = RepeatMode.ONE), enabledCfg))
        assertFalse(AiQueueContinueEngine.shouldAutoContinue(baseState.copy(sourceId = "personal_fm:DEFAULT:"), enabledCfg))
        assertFalse(AiQueueContinueEngine.shouldAutoContinue(baseState.copy(isPlaying = false), enabledCfg))
        assertFalse(AiQueueContinueEngine.shouldAutoContinue(baseState, enabledCfg, isInListenTogetherRoom = true))
        assertFalse(AiQueueContinueEngine.shouldAutoContinue(baseState, enabledCfg.copy(queueContinueAuto = false)))
        assertFalse(AiQueueContinueEngine.shouldAutoContinue(baseState, enabledCfg.copy(queueContinueEnabled = false)))
        assertFalse(AiQueueContinueEngine.shouldAutoContinue(baseState, enabledCfg.copy(enabled = false)))
    }

    private fun track(id: String, name: String, artist: String) = TrackSummary(
        id = id,
        name = name,
        artist = artist,
        album = null,
        coverUrl = null,
        durationMs = 180_000L,
    )

    @Test
    fun `buildExcludedIds 与 buildContinuationSeeds 去重完整 mediaId 与裸资源 ID`() {
        val queue = sampleQueue(2)
        val current = track(id = "netease://song/101", name = "Song 1", artist = "Artist B")
        val excluded = AiQueueContinueEngine.buildExcludedIds(queue, current)
        assertTrue("netease://song/100" in excluded)
        assertTrue("100" in excluded)
        assertTrue("101" in excluded)

        val recent = listOf(
            track(id = "101", name = "Song 1", artist = "Artist B"),
            track(id = "netease://song/202", name = "Recent Song", artist = "Artist C"),
        )
        val seeds = AiQueueContinueEngine.buildContinuationSeeds(queue, 1, current, recent)
        assertEquals(listOf("101", "100", "202"), seeds.map { it.mediaId.substringAfterLast('/') })
    }

    @Test
    fun `scoreAndOrderFallback 兼顾相似来源权重与单歌手多样性`() {
        val seeds = listOf(ContinueSeed(mediaId = "netease://song/1", title = "Seed", artist = "Jay"))
        val candidates = listOf(
            ContinueCandidate(track("10", "A1", "Jay"), "netease://song/10", ContinueCandidateSource.LOCAL),
            ContinueCandidate(track("11", "A2", "Jay"), "netease://song/11", ContinueCandidateSource.LOCAL),
            ContinueCandidate(track("12", "A3", "Jay"), "netease://song/12", ContinueCandidateSource.LOCAL),
            ContinueCandidate(track("13", "A4", "Jay"), "netease://song/13", ContinueCandidateSource.LOCAL),
            ContinueCandidate(track("20", "Sim1", "JJ Lin"), "netease://song/20", ContinueCandidateSource.SIMILAR),
            ContinueCandidate(track("21", "Daily1", "Eason"), "netease://song/21", ContinueCandidateSource.DAILY),
        )
        val picked = AiQueueContinueEngine.scoreAndOrderFallback(candidates, seeds, limit = 4)
        assertEquals(4, picked.size)
        assertEquals("netease://song/20", picked.first().mediaId)
        assertTrue(picked.count { it.track.artist == "Jay" } <= 2, "同歌手单批应控制不超过 2 首")
    }

    @Test
    fun `parseLlmPickResponse 解析合法与带代码块 JSON 并过滤越界下标`() {
        val raw = """
            <think>先分析一下情绪衔接</think>
            ```json
            {"picks": [2, 0, 99, 2, -1], "reason": "深夜舒缓人声"}
            ```
        """.trimIndent()
        val (picks, reason) = AiQueueContinueEngine.parseLlmPickResponse(raw, candidateCount = 4)
        assertEquals(listOf(2, 0), picks)
        assertEquals("深夜舒缓人声", reason)
    }

    @Test
    fun `buildPrompt 携带歌曲画像线索提升上下文信息密度`() {
        val prompt = AiQueueContinueEngine.buildPrompt(
            seeds = listOf(ContinueSeed("netease://song/1", "夜曲", "周杰伦", "十一月的萧邦", "00年代 · 抒情/R&B")),
            candidates = listOf(
                ContinueCandidate(track("2", "晴天", "周杰伦"), "netease://song/2", ContinueCandidateSource.PLAYLIST, "青春歌单", profileCue = "00年代 · 怀旧/雨天"),
            ),
            targetCount = 3,
        )
        assertTrue(prompt.contains("00年代 · 抒情/R&B"))
        assertTrue(prompt.contains("00年代 · 怀旧/雨天"))
    }
}
