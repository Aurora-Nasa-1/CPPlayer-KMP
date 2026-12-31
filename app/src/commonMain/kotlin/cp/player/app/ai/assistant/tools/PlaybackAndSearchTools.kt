package cp.player.app.ai.assistant.tools

import cp.player.app.AppModel
import cp.player.app.ai.AiSearchEngine
import cp.player.app.repository.SearchType
import cp.player.core.BackendResult
import cp.player.core.ai.*
import cp.player.core.music.StyleTag
import cp.player.core.playback.RepeatMode
import kotlinx.serialization.json.*

/** 播放与队列工具包（支持 Undo 快照）。 */
internal fun buildPlaybackTools(ctx: AssistantToolContext): List<RichAgentTool> = listOf(
    assistantTool("get_playback_state", "获取播放状态与前 30 首队列。", toolSchema {}, ToolCategory.PLAYBACK, ToolRiskLevel.READ, "读取播放与队列") {
        val st = AppModel.playback.state.value
        ctx.registerTrackIds(st.queue.map { it.mediaId })
        okJson("队列共 ${st.queue.size} 首") {
            put("isPlaying", st.isPlaying); put("currentIndex", st.currentIndex); put("positionMs", st.positionMs); put("durationMs", st.durationMs)
            put("repeatMode", st.repeatMode.name); put("shuffle", st.shuffleEnabled); put("volume", st.volume)
            put("quality", st.qualityLevel); put("speed", st.playbackSpeed); put("pitch", st.playbackPitch)
            put("sleepTimerRemainingMs", st.sleepTimerRemainingMs ?: -1L); put("sleepAfterTrack", st.sleepAfterTrack)
            st.currentTrack?.let { t -> putJsonObject("currentTrack") { put("mediaId", ctx.canonicalIdOf(t)); put("name", t.name); put("artist", t.artist); put("isFavorite", st.isFavorite) } }
            putJsonArray("queue") { st.queue.take(30).forEachIndexed { i, q -> add(buildJsonObject { put("index", i); put("mediaId", q.mediaId); put("title", q.title); put("artist", q.artist) }) } }
        }
    },
    assistantTool("control_playback", "播控：play/pause/toggle/next/previous。", toolSchema(listOf("action")) { enumProp("action", "play", "pause", "toggle", "next", "previous") }, ToolCategory.PLAYBACK, ToolRiskLevel.SAFE_WRITE, "控制播放") { args ->
        val action = args.str("action").lowercase(); val pb = AppModel.playback; val prev = pb.state.value.isPlaying
        when (action) {
            "play" -> pb.resume(); "pause" -> pb.pause(); "toggle" -> pb.togglePlayPause()
            "next" -> pb.skipNext(); "previous" -> pb.skipPrevious()
            else -> return@assistantTool errJson("不支持的 action: $action")
        }
        val canUndo = action in setOf("play", "pause", "toggle")
        AgentToolOutput(buildJsonObject { put("ok", true); put("action", action) }.toString(), summary = "已执行：$action",
            undoLabel = if (canUndo) "恢复播放态" else null,
            undoAction = if (canUndo) ({ if (prev) pb.resume() else pb.pause(); Result.success("已恢复") }) else null)
    },
    assistantTool("seek_to", "跳转到指定进度（毫秒）。", toolSchema(listOf("positionMs")) { intProp("positionMs") }, ToolCategory.PLAYBACK, ToolRiskLevel.SAFE_WRITE, "跳转进度") { args ->
        val pb = AppModel.playback; val prev = pb.state.value.positionMs; val t = args.long("positionMs", 0L).coerceAtLeast(0L)
        pb.seekTo(t)
        AgentToolOutput(buildJsonObject { put("seekedToMs", t) }.toString(), summary = "已跳至 ${t / 1000}s",
            undoLabel = "跳回原进度", undoAction = { pb.seekTo(prev); Result.success("已回到 ${prev / 1000}s") })
    },
    assistantTool("play_tracks", "替换队列并播放指定曲目列表。", toolSchema(listOf("mediaIds")) { strArrProp("mediaIds"); intProp("startIndex") }, ToolCategory.PLAYBACK, ToolRiskLevel.SAFE_WRITE, "播放曲目列表") { args ->
        val ids = args.strList("mediaIds"); if (ids.isEmpty()) return@assistantTool errJson("mediaIds 不能为空")
        val pb = AppModel.playback; val old = pb.state.value.queue.map { it.mediaId }; val oldIdx = pb.state.value.currentIndex.coerceAtLeast(0)
        val start = args.int("startIndex", 0, 0, ids.lastIndex); pb.playQueue(ids, start)
        AgentToolOutput(buildJsonObject { put("playingCount", ids.size); put("startIndex", start) }.toString(), summary = "播放 ${ids.size} 首",
            undoLabel = if (old.isNotEmpty()) "恢复原队列" else null,
            undoAction = if (old.isNotEmpty()) ({ pb.setQueue(old, oldIdx); Result.success("已恢复原队列") }) else null)
    },
    assistantTool("add_to_queue", "追加曲目到队尾。", toolSchema(listOf("mediaIds")) { strArrProp("mediaIds") }, ToolCategory.PLAYBACK, ToolRiskLevel.SAFE_WRITE, "加入队列末尾") { args ->
        val ids = args.strList("mediaIds"); if (ids.isEmpty()) return@assistantTool errJson("mediaIds 不能为空")
        ids.forEach { AppModel.playback.addToQueue(it) }; okJson("已追加 ${ids.size} 首") { put("added", ids.size) }
    },
    assistantTool("add_next_to_queue", "插到下一首播放。", toolSchema(listOf("mediaId")) { strProp("mediaId") }, ToolCategory.PLAYBACK, ToolRiskLevel.SAFE_WRITE, "设为下一首播放") { args ->
        val id = args.str("mediaId"); if (id.isEmpty()) return@assistantTool errJson("mediaId 不能为空")
        AppModel.playback.addNextToQueue(id); okJson("已设为下一首播放") { put("mediaId", id) }
    },
    assistantTool("remove_queue_item", "移除队列指定下标（0 起）。", toolSchema(listOf("index")) { intProp("index") }, ToolCategory.PLAYBACK, ToolRiskLevel.SAFE_WRITE, "移除队列曲目") { args ->
        val pb = AppModel.playback; val q = pb.state.value.queue; val idx = args.int("index", -1)
        if (idx !in q.indices) return@assistantTool errJson("下标越界")
        val oldIds = q.map { it.mediaId }; val title = q[idx].title; pb.removeQueueItem(idx)
        AgentToolOutput(buildJsonObject { put("removed", title) }.toString(), summary = "已移出「$title」",
            undoLabel = "恢复队列", undoAction = { pb.setQueue(oldIds, pb.state.value.currentIndex.coerceAtLeast(0)); Result.success("已恢复") })
    },
    assistantTool("move_queue_item", "重排队列顺序（from → to）。", toolSchema(listOf("from", "to")) { intProp("from"); intProp("to") }, ToolCategory.PLAYBACK, ToolRiskLevel.SAFE_WRITE, "重排队列") { args ->
        val pb = AppModel.playback; val size = pb.state.value.queue.size; val from = args.int("from", -1); val to = args.int("to", -1)
        if (from !in 0 until size || to !in 0 until size) return@assistantTool errJson("下标越界")
        pb.moveQueueItem(from, to); okJson("已从 $from 移至 $to") { put("from", from); put("to", to) }
    },
    assistantTool("play_at_index", "跳到队列指定下标播放。", toolSchema(listOf("index")) { intProp("index") }, ToolCategory.PLAYBACK, ToolRiskLevel.SAFE_WRITE, "切换队列曲目") { args ->
        val pb = AppModel.playback; val idx = args.int("index", -1); if (idx !in pb.state.value.queue.indices) return@assistantTool errJson("下标越界")
        pb.playAt(idx); okJson("已切到第 ${idx + 1} 首") { put("index", idx) }
    },
    assistantTool("clear_queue", "清空整个队列并停止（强制确认，可撤销）。", toolSchema {}, ToolCategory.PLAYBACK, ToolRiskLevel.DESTRUCTIVE, "清空播放队列",
        approvalDescriber = { "将清空队列中的 ${AppModel.playback.state.value.queue.size} 首歌曲并停止播放（可撤销）。" }) {
        val pb = AppModel.playback; val oldIds = pb.state.value.queue.map { it.mediaId }; val oldIdx = pb.state.value.currentIndex.coerceAtLeast(0)
        pb.clearQueue()
        AgentToolOutput(buildJsonObject { put("cleared", oldIds.size) }.toString(), summary = "已清空 ${oldIds.size} 首",
            undoLabel = if (oldIds.isNotEmpty()) "恢复旧队列" else null,
            undoAction = if (oldIds.isNotEmpty()) ({ pb.setQueue(oldIds, oldIdx); Result.success("已恢复 ${oldIds.size} 首") }) else null)
    },
    assistantTool("set_repeat_and_shuffle", "设置循环模式（OFF/ALL/ONE）与随机开关。", toolSchema { enumProp("repeatMode", "OFF", "ALL", "ONE"); boolProp("shuffle") }, ToolCategory.PLAYBACK, ToolRiskLevel.SAFE_WRITE, "切换播放模式") { args ->
        val pb = AppModel.playback
        args.strOrNull("repeatMode")?.let { r -> pb.setRepeatMode(runCatching { RepeatMode.valueOf(r.uppercase()) }.getOrNull() ?: return@assistantTool errJson("无效 repeatMode: $r")) }
        if (args.containsKey("shuffle") && pb.state.value.shuffleEnabled != args.bool("shuffle")) pb.toggleShuffle()
        okJson("已更新播放模式") { put("repeatMode", pb.state.value.repeatMode.name); put("shuffle", pb.state.value.shuffleEnabled) }
    },
    assistantTool("set_volume", "设置音量（0.0..1.0）。", toolSchema(listOf("volume")) { numProp("volume") }, ToolCategory.PLAYBACK, ToolRiskLevel.SAFE_WRITE, "调节音量") { args ->
        val pb = AppModel.playback; val old = pb.state.value.volume; val target = args.float("volume", old, 0f, 1f); pb.setVolume(target)
        AgentToolOutput(buildJsonObject { put("volume", target) }.toString(), summary = "音量 ${(target * 100).toInt()}%",
            undoLabel = "恢复原音量", undoAction = { pb.setVolume(old); Result.success("已恢复 ${(old * 100).toInt()}%") })
    },
    assistantTool("set_speed_pitch_quality", "调整倍速/音调（0.5..2.0）或音质。", toolSchema { numProp("speed"); numProp("pitch"); strProp("quality") }, ToolCategory.PLAYBACK, ToolRiskLevel.SAFE_WRITE, "调整倍速/音调/音质") { args ->
        val pb = AppModel.playback; val notes = ArrayList<String>()
        if (args.containsKey("speed")) { val s = args.float("speed", 1f, 0.5f, 2f); pb.setPlaybackSpeed(s); notes += "倍速=${s}x" }
        if (args.containsKey("pitch")) { val p = args.float("pitch", 1f, 0.5f, 2f); pb.setPlaybackPitch(p); notes += "音调=$p" }
        args.strOrNull("quality")?.let { q -> pb.setQuality(q); notes += "音质=$q" }
        okJson(notes.joinToString("，").ifEmpty { "未变更" }) { put("applied", notes.joinToString(", ")) }
    },
    assistantTool("set_sleep_timer", "睡眠定时：>0 分钟，0 播完本曲暂停，-1 取消。", toolSchema(listOf("minutes")) { intProp("minutes") }, ToolCategory.PLAYBACK, ToolRiskLevel.SAFE_WRITE, "设置睡眠定时") { args ->
        val m = args.int("minutes", -1, -1, 480)
        if (m < 0) { AppModel.playback.cancelSleepTimer(); okJson("已取消睡眠定时") { put("cancelled", true) } }
        else { AppModel.playback.setSleepTimer(m); val lbl = if (m == 0) "播完本曲暂停" else "${m} 分钟后暂停"; okJson(lbl) { put("minutes", m) } }
    },
)

/** 搜索与发现工具包。 */
internal fun buildSearchTools(ctx: AssistantToolContext): List<RichAgentTool> {
    var cachedStyles: List<StyleTag>? = null
    fun tracksResult(summary: String, tracks: List<cp.player.core.music.TrackSummary>, limit: Int = 20, extra: JsonObjectBuilder.() -> Unit = {}): AgentToolOutput {
        val slice = tracks.take(limit); ctx.registerTracks(slice)
        return AgentToolOutput(buildJsonObject { extra(); put("count", slice.size); put("tracks", tracksToJsonArray(ctx, slice, limit)) }.toString(),
            summary = summary, verifiedTrackIds = slice.map(ctx::canonicalIdOf))
    }
    return listOf(
        assistantTool("search_library", "搜个人曲库（歌单/本地/缓存/云盘/向量）。", toolSchema(listOf("query")) { strProp("query"); intProp("limit") }, ToolCategory.SEARCH, ToolRiskLevel.READ, "搜索个人曲库") { args ->
            val q = args.str("query"); val limit = args.int("limit", 12, 1, 25)
            val playlists = (AppModel.musicRepository.getCurrentUserPlaylists() as? BackendResult.Success)?.data.orEmpty()
            val res = AiSearchEngine.shared.search(q, playlists, includeOnline = false)
            tracksResult("个人库命中 ${res.hits.take(limit).size} 首", res.hits.map { it.track }, limit) { put("query", q); put("usedEmbedding", res.usedEmbedding) }
        },
        assistantTool("search_online", "在线音源搜索（SONG/ARTIST/ALBUM/PLAYLIST）。", toolSchema(listOf("keyword")) { strProp("keyword"); enumProp("type", "SONG", "ARTIST", "ALBUM", "PLAYLIST"); intProp("limit") }, ToolCategory.SEARCH, ToolRiskLevel.READ, "在线曲库搜索") { args ->
            val kw = args.str("keyword"); if (kw.isEmpty()) return@assistantTool errJson("keyword 不能为空")
            val limit = args.int("limit", 12, 1, 25)
            val st = when (args.str("type").uppercase()) { "ARTIST" -> SearchType.ARTIST; "ALBUM" -> SearchType.ALBUM; "PLAYLIST" -> SearchType.PLAYLIST; else -> SearchType.SONG }
            val data = (AppModel.musicRepository.search(kw, st, limit, 0) as? BackendResult.Success)?.data ?: return@assistantTool errJson("在线搜索失败或不支持")
            when (st) {
                SearchType.ARTIST -> okJson("找到 ${data.artists.take(limit).size} 位歌手") { putJsonArray("artists") { data.artists.take(limit).forEach { add(buildJsonObject { put("artistId", it.id); put("name", it.name) }) } } }
                SearchType.ALBUM -> okJson("找到 ${data.albums.take(limit).size} 张专辑") { putJsonArray("albums") { data.albums.take(limit).forEach { add(buildJsonObject { put("albumId", it.id); put("name", it.name); put("artist", it.artistName.orEmpty()) }) } } }
                SearchType.PLAYLIST -> { val pls = data.playlists.take(limit); ctx.registerPlaylistIds(pls.map { it.resourceId }); okJson("找到 ${pls.size} 个歌单") { putJsonArray("playlists") { pls.forEach { add(buildJsonObject { put("playlistId", it.resourceId); put("name", it.name); put("trackCount", it.trackCount) }) } } } }
                else -> tracksResult("搜索「$kw」命中 ${data.songs.take(limit).size} 首", data.songs, limit) { put("keyword", kw) }
            }
        },
        assistantTool("get_artist_top_songs", "按 artistId 获取歌手热门歌曲。", toolSchema(listOf("artistId")) { strProp("artistId"); intProp("limit") }, ToolCategory.SEARCH, ToolRiskLevel.READ, "查询歌手热门") { args ->
            val tracks = (AppModel.musicRepository.getArtistTopSongs(args.str("artistId")) as? BackendResult.Success)?.data.orEmpty()
            tracksResult("获取 ${tracks.take(args.int("limit", 15, 1, 30)).size} 首热门", tracks, args.int("limit", 15, 1, 30))
        },
        assistantTool("get_album_detail", "按 albumId 获取专辑与曲目列表。", toolSchema(listOf("albumId")) { strProp("albumId") }, ToolCategory.SEARCH, ToolRiskLevel.READ, "查看专辑详情") { args ->
            val d = (AppModel.musicRepository.getAlbumDetail(args.str("albumId")) as? BackendResult.Success)?.data ?: return@assistantTool errJson("获取专辑失败")
            tracksResult("专辑「${d.name}」${d.tracks.size} 首", d.tracks, 25) { put("name", d.name); put("artist", d.artistName.orEmpty()) }
        },
        assistantTool("get_similar_songs", "按 mediaId 获取相似歌曲。", toolSchema(listOf("mediaId")) { strProp("mediaId") }, ToolCategory.SEARCH, ToolRiskLevel.READ, "查找相似歌曲") { args ->
            val tracks = (AppModel.musicRepository.getSimilarSongs(args.str("mediaId")) as? BackendResult.Success)?.data.orEmpty()
            tracksResult("找到 ${tracks.take(15).size} 首相似曲", tracks, 15)
        },
        assistantTool("get_style_tracks", "按曲风名拉取推荐曲目。", toolSchema(listOf("style")) { strProp("style"); intProp("limit") }, ToolCategory.SEARCH, ToolRiskLevel.READ, "按曲风发现歌曲") { args ->
            val name = args.str("style"); val limit = args.int("limit", 15, 1, 25)
            val tags = cachedStyles ?: (AppModel.musicRepository.getStyleTags() as? BackendResult.Success)?.data.orEmpty().also { cachedStyles = it }
            val matched = tags.firstOrNull { it.name.equals(name, true) || it.englishName?.equals(name, true) == true }
                ?: tags.firstOrNull { it.name.contains(name, true) || it.englishName?.contains(name, true) == true }
                ?: return@assistantTool okJson("未匹配曲风") { put("error", "未匹配: $name"); putJsonArray("available") { tags.take(20).forEach { add(it.name) } } }
            val tracks = (AppModel.musicRepository.getStyleTracks(matched.id, limit, null) as? BackendResult.Success)?.data?.tracks.orEmpty()
            tracksResult("曲风「${matched.name}」${tracks.take(limit).size} 首", tracks, limit) { put("style", matched.name) }
        },
        assistantTool("get_daily_recommendations", "获取今日每日推荐。", toolSchema {}, ToolCategory.SEARCH, ToolRiskLevel.READ, "获取每日推荐") {
            val tracks = (AppModel.musicRepository.getRecommendedSongs() as? BackendResult.Success)?.data.orEmpty()
            tracksResult("获取 ${tracks.take(25).size} 首日推", tracks, 25)
        },
        assistantTool("get_personal_fm", "拉取一批私人 FM 歌曲。", toolSchema {}, ToolCategory.SEARCH, ToolRiskLevel.READ, "拉取私人 FM") {
            val tracks = (AppModel.musicRepository.getPersonalFm() as? BackendResult.Success)?.data.orEmpty()
            tracksResult("私人 FM ${tracks.take(15).size} 首", tracks, 15)
        },
    )
}
