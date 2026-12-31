package cp.player.app.ai.assistant.tools

import cp.player.app.AppModel
import cp.player.app.ui.a2ui.eqPresetGains
import cp.player.core.MusicBackend
import cp.player.core.ai.*
import cp.player.core.model.DownloadStatus
import cp.player.core.playback.EqBand
import cp.player.core.playback.EqualizerConfig
import cp.player.core.playback.MixCurve
import cp.player.core.util.currentTimeMillis
import cp.player.core.util.localDateTimeOf
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.serialization.json.*

/** 音效、DSP、智能混音与音频能力工具包。 */
internal fun buildAudioTools(ctx: AssistantToolContext): List<RichAgentTool> = listOf(
    assistantTool("get_audio_effect_config", "读取音效/EQ/淡入淡出/混音配置。", toolSchema {}, ToolCategory.AUDIO, ToolRiskLevel.READ, "读取音效配置") {
        val eff = AppModel.audioEffect(); val fade = AppModel.fade(); val caps = AppModel.audioEffectCapabilities()
        okJson("EQ=${if (eff.enabled && eff.equalizer.enabled) "开" else "关"}") {
            put("effectEnabled", eff.enabled); put("eqEnabled", eff.equalizer.enabled); put("preampDb", eff.preampDb)
            putJsonArray("eqGainsDb") { eff.equalizer.bands.forEach { add(it.gainDb) } }
            put("fadeEnabled", fade.enabled); put("fadeDurationMs", fade.durationMs); put("smartMixEnabled", fade.smartMixEnabled)
            put("supportsEqualizer", caps.supportsEqualizer)
        }
    },
    assistantTool("set_eq_preset", "应用 EQ 预设（flat/vocal/night/bass/bright）。", toolSchema(listOf("preset")) { enumProp("preset", "flat", "vocal", "night", "bass", "bright") }, ToolCategory.AUDIO, ToolRiskLevel.SAFE_WRITE, "切换 EQ 预设") { args ->
        val preset = args.str("preset").lowercase(); val gains = eqPresetGains(preset) ?: return@assistantTool errJson("未知预设")
        val old = AppModel.audioEffect(); val freqs = EqualizerConfig.DEFAULT_FREQUENCIES_HZ
        AppModel.setAudioEffect(old.copy(enabled = preset != "flat" || old.enabled, equalizer = old.equalizer.copy(enabled = preset != "flat", bands = gains.mapIndexed { i, g -> EqBand(g.coerceIn(-12f, 12f), freqs.getOrElse(i) { 1000f }) })))
        AgentToolOutput(buildJsonObject { put("preset", preset) }.toString(), summary = "已应用 EQ：$preset",
            undoLabel = "恢复原 EQ", undoAction = { AppModel.setAudioEffect(old); Result.success("已恢复 EQ") })
    },
    assistantTool("set_custom_eq_bands", "自定义 5 段 EQ 增益（-12..12dB）。", toolSchema(listOf("gains")) { numArrProp("gains") }, ToolCategory.AUDIO, ToolRiskLevel.SAFE_WRITE, "自定义 EQ 增益") { args ->
        val gains = args.floatList("gains"); if (gains.isEmpty()) return@assistantTool errJson("gains 不能为空")
        val old = AppModel.audioEffect(); val freqs = EqualizerConfig.DEFAULT_FREQUENCIES_HZ
        val bands = gains.take(10).mapIndexed { i, g -> EqBand(g.coerceIn(-12f, 12f), freqs.getOrElse(i) { 1000f }) }
        AppModel.setAudioEffect(old.copy(enabled = true, equalizer = old.equalizer.copy(enabled = true, bands = bands)))
        AgentToolOutput(buildJsonObject { putJsonArray("gains") { bands.forEach { add(it.gainDb) } } }.toString(), summary = "已应用自定义 EQ",
            undoLabel = "恢复原 EQ", undoAction = { AppModel.setAudioEffect(old); Result.success("已恢复 EQ") })
    },
    assistantTool("set_fade_config", "设置淡入淡出与智能混音。", toolSchema { boolProp("enabled"); intProp("durationMs"); boolProp("smartMixEnabled"); strProp("curve") }, ToolCategory.AUDIO, ToolRiskLevel.SAFE_WRITE, "设置淡入淡出/混音") { args ->
        val old = AppModel.fade()
        val next = old.copy(
            enabled = if (args.containsKey("enabled")) args.bool("enabled") else old.enabled,
            durationMs = if (args.containsKey("durationMs")) args.int("durationMs", old.durationMs, 500, 10_000) else old.durationMs,
            smartMixEnabled = if (args.containsKey("smartMixEnabled")) args.bool("smartMixEnabled") else old.smartMixEnabled,
            curve = args.strOrNull("curve")?.let { c -> MixCurve.entries.firstOrNull { it.key.equals(c, true) || it.name.equals(c, true) } } ?: old.curve,
        )
        AppModel.setFade(next)
        AgentToolOutput(buildJsonObject { put("enabled", next.enabled); put("durationMs", next.durationMs) }.toString(),
            summary = "淡入淡出=${if (next.enabled) "${next.durationMs}ms" else "关"}",
            undoLabel = "恢复原配置", undoAction = { AppModel.setFade(old); Result.success("已恢复") })
    },
    assistantTool("get_audio_capabilities", "读取引擎能力与当前音频格式。", toolSchema {}, ToolCategory.AUDIO, ToolRiskLevel.READ, "读取音频引擎能力") {
        val pb = AppModel.playback; val fmt = pb.state.value.formatInfo
        okJson("已读取音频能力") {
            put("supportsSpeed", pb.supportsPlaybackSpeed); put("supportsPitch", pb.supportsPlaybackPitch)
            put("supportsExclusive", pb.supportsExclusiveAudio); put("isUsbDirect", pb.isUsbDirectActive); put("replayGainDb", pb.activeReplayGainDb)
            fmt?.let { putJsonObject("format") { put("codec", it.codecName.orEmpty()); put("sampleRate", it.sampleRate ?: 0); put("bitDepth", it.bitDepth ?: 0); put("bitrate", it.bitrate ?: 0) } }
        }
    },
    assistantTool("reload_audio_engine", "热重载底层音频引擎（需确认）。", toolSchema {}, ToolCategory.AUDIO, ToolRiskLevel.MUTATION, "重载音频引擎") {
        AppModel.playback.reloadEngine(); okJson("已重载音频引擎") { put("reloaded", true) }
    },
)

/** 本地曲库、下载与歌曲缓存工具包。 */
internal fun buildLocalAndDownloadTools(ctx: AssistantToolContext): List<RichAgentTool> = listOf(
    assistantTool("list_local_media", "查询本地扫描音频。", toolSchema { strProp("query"); intProp("limit") }, ToolCategory.LOCAL, ToolRiskLevel.READ, "查看本地音乐") { args ->
        val q = args.str("query").lowercase(); val all = runCatching { MusicBackend.instance.localMedia.items().value }.getOrDefault(emptyList())
        val hit = if (q.isEmpty()) all else all.filter { it.title.lowercase().contains(q) || it.artist.orEmpty().lowercase().contains(q) }
        okJson("本地命中 ${hit.size} 首") { put("total", all.size); putJsonArray("items") { hit.take(args.int("limit", 25, 1, 80)).forEach { add(buildJsonObject { put("id", it.path); put("title", it.title); put("artist", it.artist.orEmpty()) }) } } }
    },
    assistantTool("scan_local_library", "触发扫描本地音频目录。", toolSchema {}, ToolCategory.LOCAL, ToolRiskLevel.MUTATION, "扫描本地曲库") {
        runCatching { MusicBackend.instance.localMedia.scan().firstOrNull() }; okJson("已触发扫描") { put("started", true) }
    },
    assistantTool("get_download_tasks", "查看下载任务及状态统计。", toolSchema { intProp("limit") }, ToolCategory.LOCAL, ToolRiskLevel.READ, "查看下载任务") { args ->
        val tasks = runCatching { MusicBackend.instance.downloadManager.tasksFlow.value }.getOrDefault(emptyList())
        okJson("共 ${tasks.size} 个下载任务") {
            put("total", tasks.size); put("active", tasks.count { it.status == DownloadStatus.DOWNLOADING || it.status == DownloadStatus.PENDING })
            put("completed", tasks.count { it.status == DownloadStatus.COMPLETED }); put("failed", tasks.count { it.status == DownloadStatus.FAILED })
            putJsonArray("tasks") { tasks.take(args.int("limit", 25, 1, 80)).forEach { add(buildJsonObject { put("id", it.id); put("title", it.title); put("status", it.status.name) }) } }
        }
    },
    assistantTool("control_download", "控制下载任务。", toolSchema(listOf("action")) { enumProp("action", "pause_all", "resume_all", "cancel_all", "pause", "resume", "cancel", "retry"); strProp("taskId") }, ToolCategory.LOCAL, ToolRiskLevel.MUTATION, "控制下载任务") { args ->
        val dm = MusicBackend.instance.downloadManager; val a = args.str("action").lowercase(); val id = args.strOrNull("taskId")
        when (a) {
            "pause_all" -> dm.pauseAll(); "resume_all" -> dm.resumeAll(); "cancel_all" -> dm.cancelAll()
            "pause" -> id?.let(dm::pause) ?: return@assistantTool errJson("需要 taskId")
            "resume" -> id?.let(dm::resume) ?: return@assistantTool errJson("需要 taskId")
            "cancel" -> id?.let(dm::cancel) ?: return@assistantTool errJson("需要 taskId")
            "retry" -> id?.let(dm::retry) ?: return@assistantTool errJson("需要 taskId")
            else -> return@assistantTool errJson("未知 action")
        }
        okJson("已执行：$a") { put("ok", true) }
    },
    assistantTool("get_song_cache_overview", "查看歌曲缓存占用。", toolSchema {}, ToolCategory.LOCAL, ToolRiskLevel.READ, "查看歌曲缓存") {
        val entries = runCatching { MusicBackend.instance.songCache.entries() }.getOrDefault(emptyList())
        val bytes = entries.sumOf { it.bytes }
        okJson("缓存 ${entries.size} 首 / ${bytes / (1024 * 1024)} MB") { put("count", entries.size); put("bytes", bytes) }
    },
    assistantTool("clear_song_cache", "清空全部歌曲缓存（强制确认）。", toolSchema {}, ToolCategory.LOCAL, ToolRiskLevel.DESTRUCTIVE, "清空歌曲缓存",
        approvalDescriber = { "将清空所有临时歌曲缓存文件（不影响已下载歌曲与歌单）。" }) {
        runCatching { MusicBackend.instance.songCache.clear() }.fold({ okJson("已清空 $it 项缓存") { put("cleared", it) } }, { errJson(it.message ?: "失败") })
    },
)

/** 听歌洞察与年度报告工具包。 */
internal fun buildInsightsTools(ctx: AssistantToolContext): List<RichAgentTool> = listOf(
    assistantTool("get_listening_summary", "获取今日/累计/连续天数与 Top 歌手曲目。", toolSchema {}, ToolCategory.INSIGHTS, ToolRiskLevel.READ, "读取听歌概览") {
        val s = AppModel.insightsSummaryFlow.value
        okJson("累计 ${s.totalMs / 60_000} 分钟") {
            put("todayMin", s.todayMs / 60_000); put("totalMin", s.totalMs / 60_000); put("streakDays", s.currentStreak)
            putJsonArray("topArtists") { s.topArtists.take(10).forEach { add(buildJsonObject { put("name", it.label); put("count", it.count); put("min", it.playedMs / 60_000) }) } }
            putJsonArray("topTracks") { s.topTracks.take(10).forEach { add(buildJsonObject { put("title", it.label); put("subtitle", it.subtitle); put("count", it.count) }) } }
        }
    },
    assistantTool("get_annual_report_snapshot", "获取指定年份年度报告聚合数据。", toolSchema { intProp("year") }, ToolCategory.INSIGHTS, ToolRiskLevel.READ, "读取年度报告") { args ->
        val year = args.int("year", localDateTimeOf(currentTimeMillis()).year, 2020, 2035)
        val r = runCatching { AppModel.annualReportFor(year) }.getOrNull() ?: return@assistantTool errJson("暂无 $year 数据")
        okJson("${year} 年数据已读取") { put("year", year); put("totalMin", r.totalMs / 60_000); put("plays", r.playCount); put("uniqueTracks", r.uniqueTrackCount); put("uniqueArtists", r.uniqueArtistCount) }
    },
)
