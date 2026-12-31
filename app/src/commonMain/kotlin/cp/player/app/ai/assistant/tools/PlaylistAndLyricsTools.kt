package cp.player.app.ai.assistant.tools

import cp.player.app.AppModel
import cp.player.core.BackendResult
import cp.player.core.MusicBackend
import cp.player.core.ai.*
import cp.player.core.playback.LyricsState
import kotlinx.serialization.json.*

/** 歌单、收藏、云盘与本地歌单管理。 */
internal fun buildPlaylistTools(ctx: AssistantToolContext): List<RichAgentTool> = listOf(
    assistantTool("list_user_playlists", "列出当前账号全部在线歌单。", toolSchema {}, ToolCategory.PLAYLIST, ToolRiskLevel.READ, "读取用户歌单列表") {
        val list = (AppModel.musicRepository.getCurrentUserPlaylists() as? BackendResult.Success)?.data ?: return@assistantTool errJson("无法获取歌单列表")
        ctx.registerPlaylistIds(list.map { it.resourceId })
        okJson("共 ${list.size} 个歌单") { putJsonArray("playlists") { list.forEach { add(buildJsonObject { put("playlistId", it.resourceId); put("name", it.name); put("trackCount", it.trackCount) }) } } }
    },
    assistantTool("get_playlist_tracks", "分页读取歌单曲目。", toolSchema(listOf("playlistId")) { strProp("playlistId"); intProp("limit"); intProp("offset") }, ToolCategory.PLAYLIST, ToolRiskLevel.READ, "读取歌单曲目") { args ->
        val pid = args.str("playlistId"); val limit = args.int("limit", 30, 1, 100); val offset = args.int("offset", 0, 0, 10_000)
        val page = (AppModel.musicRepository.getPlaylistTracks(pid, limit, offset) as? BackendResult.Success)?.data ?: return@assistantTool errJson("读取歌单失败")
        ctx.registerTracks(page.tracks)
        AgentToolOutput(buildJsonObject { put("playlistId", pid); put("offset", offset); put("hasMore", page.hasMore); put("tracks", tracksToJsonArray(ctx, page.tracks, limit)) }.toString(),
            summary = "已读取 ${page.tracks.size} 首", verifiedTrackIds = page.tracks.map(ctx::canonicalIdOf))
    },
    assistantTool("create_playlist", "创建新在线歌单（返回 playlistId）。", toolSchema(listOf("name")) { strProp("name") }, ToolCategory.PLAYLIST, ToolRiskLevel.MUTATION, "创建在线歌单",
        approvalDescriber = { "将在当前账号下创建新歌单「${it.str("name")}」。" }) { args ->
        val name = args.str("name"); if (name.isEmpty()) return@assistantTool errJson("名称不能为空")
        when (val res = AppModel.musicRepository.createPlaylistResource(name)) {
            is BackendResult.Success -> { ctx.registerPlaylistIds(listOf(res.data)); okJson("已创建「$name」") { put("playlistId", res.data); put("name", name) } }
            is BackendResult.Error -> errJson(res.message)
            is BackendResult.Unsupported -> errJson("不支持创建歌单：${res.message}")
        }
    },
    assistantTool("rename_playlist", "重命名在线歌单。", toolSchema(listOf("playlistId", "newName")) { strProp("playlistId"); strProp("newName") }, ToolCategory.PLAYLIST, ToolRiskLevel.MUTATION, "重命名歌单",
        approvalDescriber = { "将把歌单 ${it.str("playlistId")} 重命名为「${it.str("newName")}」。" }) { args ->
        val pid = args.str("playlistId"); val newName = args.str("newName")
        val oldName = (AppModel.musicRepository.getPlaylistDetail(pid) as? BackendResult.Success)?.data?.summary?.name
        if (!AppModel.musicRepository.renamePlaylist(pid, newName)) return@assistantTool errJson("重命名失败")
        AgentToolOutput(buildJsonObject { put("ok", true); put("newName", newName) }.toString(), summary = "已改名为「$newName」",
            undoLabel = oldName?.let { "改回「$it」" },
            undoAction = oldName?.let { prev -> { if (AppModel.musicRepository.renamePlaylist(pid, prev)) Result.success("已恢复") else Result.failure(IllegalStateException("失败")) } })
    },
    assistantTool("delete_playlist", "删除在线歌单（强制确认）。", toolSchema(listOf("playlistId")) { strProp("playlistId"); strProp("name") }, ToolCategory.PLAYLIST, ToolRiskLevel.DESTRUCTIVE, "删除歌单",
        approvalDescriber = { "将永久删除歌单「${it.strOrNull("name") ?: it.str("playlistId")}」，不可恢复。" }) { args ->
        val pid = args.str("playlistId")
        if (AppModel.musicRepository.deletePlaylist(pid)) okJson("已删除歌单") { put("deleted", true) } else errJson("删除失败")
    },
    assistantTool("add_tracks_to_playlist", "批量向歌单添加歌曲。", toolSchema(listOf("playlistId", "mediaIds")) { strProp("playlistId"); strArrProp("mediaIds") }, ToolCategory.PLAYLIST, ToolRiskLevel.MUTATION, "向歌单添加歌曲",
        approvalDescriber = { "将向歌单 ${it.str("playlistId")} 添加 ${it.strList("mediaIds").size} 首歌曲。" }) { args ->
        val pid = args.str("playlistId"); val ids = args.strList("mediaIds").distinct()
        if (pid.isEmpty() || ids.isEmpty()) return@assistantTool errJson("参数不能为空")
        if (!AppModel.musicRepository.addTracksToPlaylist(pid, ids)) return@assistantTool errJson("添加失败")
        AgentToolOutput(buildJsonObject { put("added", ids.size) }.toString(), summary = "已添加 ${ids.size} 首",
            undoLabel = "撤销添加", undoAction = { if (AppModel.musicRepository.removeTracksFromPlaylist(pid, ids)) Result.success("已撤回") else Result.failure(IllegalStateException("失败")) })
    },
    assistantTool("remove_tracks_from_playlist", "从歌单批量移除歌曲（可撤销）。", toolSchema(listOf("playlistId", "mediaIds")) { strProp("playlistId"); strArrProp("mediaIds") }, ToolCategory.PLAYLIST, ToolRiskLevel.DESTRUCTIVE, "从歌单移除歌曲",
        approvalDescriber = { "将从歌单 ${it.str("playlistId")} 移除 ${it.strList("mediaIds").size} 首歌曲（可撤销）。" }) { args ->
        val pid = args.str("playlistId"); val ids = args.strList("mediaIds").distinct()
        if (!AppModel.musicRepository.removeTracksFromPlaylist(pid, ids)) return@assistantTool errJson("移除失败")
        AgentToolOutput(buildJsonObject { put("removed", ids.size) }.toString(), summary = "已移除 ${ids.size} 首",
            undoLabel = "重新加回", undoAction = { if (AppModel.musicRepository.addTracksToPlaylist(pid, ids)) Result.success("已加回") else Result.failure(IllegalStateException("失败")) })
    },
    assistantTool("subscribe_playlist", "收藏或取消收藏他人歌单。", toolSchema(listOf("playlistId", "subscribe")) { strProp("playlistId"); boolProp("subscribe") }, ToolCategory.PLAYLIST, ToolRiskLevel.MUTATION, "收藏/取消收藏歌单") { args ->
        val sub = args.bool("subscribe", true)
        if (AppModel.musicRepository.subscribePlaylist(args.str("playlistId"), sub)) okJson(if (sub) "已收藏" else "已取消收藏") { put("ok", true) } else errJson("操作失败")
    },
    assistantTool("toggle_favorite", "切换指定或当前曲目喜欢状态。", toolSchema { strProp("mediaId") }, ToolCategory.PLAYLIST, ToolRiskLevel.SAFE_WRITE, "切换喜欢状态") { args ->
        val id = args.strOrNull("mediaId")
        if (id == null) { AppModel.playback.toggleFavorite(); okJson("已切换当前曲喜欢状态") { put("ok", true) } }
        else { AppModel.playback.toggleFavoriteFor(id); okJson("已切换喜欢状态") { put("ok", true) } }
    },
    assistantTool("get_liked_count", "获取已喜欢歌曲数量。", toolSchema {}, ToolCategory.PLAYLIST, ToolRiskLevel.READ, "读取喜欢列表") {
        val ids = AppModel.playback.likedIds.value
        okJson("已喜欢 ${ids.size} 首") { put("count", ids.size); putJsonArray("sampleIds") { ids.take(20).forEach { add(it) } } }
    },
    assistantTool("list_cloud_drive_tracks", "分页读取云盘歌曲。", toolSchema { intProp("limit"); intProp("offset") }, ToolCategory.PLAYLIST, ToolRiskLevel.READ, "读取云盘歌曲") { args ->
        val limit = args.int("limit", 30, 1, 100)
        val page = (AppModel.musicRepository.getCloudDriveTracks(limit, args.int("offset", 0, 0, 5_000)) as? BackendResult.Success)?.data ?: return@assistantTool errJson("读取云盘失败")
        ctx.registerTracks(page.tracks)
        okJson("云盘 ${page.tracks.size} 首") { put("hasMore", page.hasMore); put("tracks", tracksToJsonArray(ctx, page.tracks, limit)) }
    },
    assistantTool("list_local_playlists", "列出本地离线歌单。", toolSchema {}, ToolCategory.PLAYLIST, ToolRiskLevel.READ, "读取本地歌单") {
        val list = runCatching { MusicBackend.instance.localMedia.playlists.snapshot() }.getOrDefault(emptyList())
        okJson("共 ${list.size} 个本地歌单") { putJsonArray("playlists") { list.forEach { add(buildJsonObject { put("id", it.id); put("name", it.name); put("trackCount", it.trackPaths.size) }) } } }
    },
    assistantTool("create_local_playlist", "创建本地离线歌单。", toolSchema(listOf("name")) { strProp("name") }, ToolCategory.PLAYLIST, ToolRiskLevel.MUTATION, "创建本地歌单") { args ->
        val name = args.str("name"); if (name.isEmpty()) return@assistantTool errJson("名称不能为空")
        val c = MusicBackend.instance.localMedia.playlists.createPlaylist(name)
        okJson("已创建本地歌单「${c.name}」") { put("id", c.id); put("name", c.name) }
    },
)

/** 歌词、翻译与元数据工具包。 */
internal fun buildLyricsTools(ctx: AssistantToolContext): List<RichAgentTool> = listOf(
    assistantTool("get_current_lyrics", "读取当前曲目同步歌词。", toolSchema { intProp("maxLines") }, ToolCategory.LYRICS, ToolRiskLevel.READ, "读取当前歌词") { args ->
        val st = AppModel.playback.state.value; val lines = (st.lyrics as? LyricsState.Success)?.lines.orEmpty()
        val max = args.int("maxLines", 80, 1, 200)
        okJson("读取 ${minOf(lines.size, max)} 行歌词") {
            put("track", st.currentTrack?.name.orEmpty()); put("totalLines", lines.size)
            put("text", lines.take(max).joinToString("\n") { "[${it.time / 1000}s] ${it.text}${it.translation?.takeIf(String::isNotBlank)?.let { t -> " | $t" }.orEmpty()}" })
        }
    },
    assistantTool("fetch_track_lyrics", "安全读取指定曲目歌词。", toolSchema(listOf("mediaId", "title", "artist")) { strProp("mediaId"); strProp("title"); strProp("artist"); strProp("album") }, ToolCategory.LYRICS, ToolRiskLevel.READ, "获取曲目歌词") { args ->
        val lines = MusicBackend.instance.loadCleanLyricsForInsights(args.str("mediaId"), args.str("title"), args.str("artist"), args.strOrNull("album"))
        okJson("读取 ${lines.size} 行") { put("count", lines.size); put("text", lines.take(100).joinToString("\n")) }
    },
    assistantTool("refresh_lyrics", "重新拉取当前歌词。", toolSchema {}, ToolCategory.LYRICS, ToolRiskLevel.SAFE_WRITE, "刷新当前歌词") {
        AppModel.playback.refreshLyrics(); okJson("已刷新歌词") { put("ok", true) }
    },
    assistantTool("translate_current_lyrics_ai", "AI 逐行翻译当前歌词。", toolSchema { strProp("targetLanguage"); boolProp("force") }, ToolCategory.LYRICS, ToolRiskLevel.MUTATION, "AI 翻译当前歌词") { args ->
        AppModel.playback.translateCurrentLyricsWithAi(args.bool("force", true), args.strOrNull("targetLanguage"))
            .fold({ okJson("已写入 $it 行译文") { put("translatedLines", it) } }, { errJson(it.message ?: "翻译失败") })
    },
    assistantTool("update_track_metadata", "原地更新当前播放曲目元数据/自定义歌词。", toolSchema(listOf("mediaId")) { strProp("mediaId"); strProp("title"); strProp("artist"); strProp("album"); strProp("overrideLyrics") }, ToolCategory.LYRICS, ToolRiskLevel.MUTATION, "修改曲目元数据") { args ->
        val mid = args.str("mediaId")
        val cur = AppModel.playback.state.value.currentTrack?.takeIf { ctx.canonicalIdOf(it) == mid || it.id == mid }
            ?: return@assistantTool errJson("目前仅支持原地更新当前播放曲目")
        val upd = cur.copy(name = args.strOrNull("title") ?: cur.name, artist = args.strOrNull("artist") ?: cur.artist, album = args.strOrNull("album") ?: cur.album)
        AppModel.playback.updateTrackMetadata(mid, upd, args.strOrNull("overrideLyrics"))
        AgentToolOutput(buildJsonObject { put("ok", true); put("name", upd.name) }.toString(), summary = "已更新：${upd.name}",
            undoLabel = "恢复原元数据", undoAction = { AppModel.playback.updateTrackMetadata(mid, cur, null); Result.success("已恢复") })
    },
)
