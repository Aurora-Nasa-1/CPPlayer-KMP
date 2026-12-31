package cp.player.app.ai.assistant.tools

import cp.player.app.AppModel
import cp.player.app.i18n.AppLanguage
import cp.player.app.i18n.CpStringsZh
import cp.player.app.presentation.navigation.AppRoute
import cp.player.app.ui.screen.searchSettings
import cp.player.app.ui.screen.settingsEntries
import cp.player.app.ui.theme.*
import cp.player.core.BackendResult
import cp.player.core.MusicBackend
import cp.player.core.ai.*
import cp.player.core.control.PushResult
import cp.player.core.monitor.HealthMonitor
import kotlinx.serialization.json.*

private val ROUTE_MAP: Map<String, Pair<String, (String, Int) -> AppRoute>> = mapOf(
    "home" to ("首页（主壳层）" to { _, _ -> AppRoute.Main }),
    "search" to ("搜索（主壳层）" to { q, _ -> AppRoute.Search(q) }),
    "dynamic" to ("动态" to { _, _ -> AppRoute.Dynamic() }),
    "library" to ("音乐库" to { _, _ -> AppRoute.Library() }),
    "library_search" to ("库内搜索" to { q, _ -> AppRoute.LibrarySearch(q) }),
    "import_playlist" to ("导入外部歌单" to { _, _ -> AppRoute.ImportPlaylist }),
    "insights" to ("听歌统计" to { _, i -> AppRoute.Insights(i == 1) }),
    "recent_plays" to ("最近播放" to { _, _ -> AppRoute.RecentPlays() }),
    "downloads" to ("下载管理" to { _, _ -> AppRoute.Downloads() }),
    "local_library" to ("本地曲库(0歌/1专/2艺/3喜)" to { _, i -> AppRoute.LocalLibrary(initialTab = i.coerceIn(0, 3)) }),
    "dislike_list" to ("不感兴趣" to { _, _ -> AppRoute.DislikeList }),
    "messages" to ("消息" to { _, _ -> AppRoute.Messages }),
    "account" to ("账号" to { _, _ -> AppRoute.Account }),
    "settings" to ("设置总览" to { _, _ -> AppRoute.Settings }),
    "appearance_settings" to ("外观设置" to { _, _ -> AppRoute.AppearanceSettings() }),
    "playback_settings" to ("播放设置" to { _, _ -> AppRoute.PlaybackSettings() }),
    "audio_engine_settings" to ("音频引擎" to { _, _ -> AppRoute.AudioEngineSettings }),
    "audio_effect_settings" to ("音效设置" to { _, _ -> AppRoute.AudioEffectSettings }),
    "device_capabilities" to ("设备能力与信号链路" to { _, _ -> AppRoute.DeviceCapabilities }),
    "storage_settings" to ("存储设置" to { _, _ -> AppRoute.StorageSettings }),
    "backup_restore_settings" to ("备份恢复" to { _, _ -> AppRoute.BackupRestoreSettings }),
    "song_cache" to ("歌曲缓存" to { _, _ -> AppRoute.SongCache }),
    "scrobble_settings" to ("播放记录上报" to { _, _ -> AppRoute.ScrobbleSettings }),
    "insights_settings" to ("听歌记录设置" to { _, _ -> AppRoute.InsightsSettings }),
    "mobile_player_settings" to ("移动端播放器设置" to { _, _ -> AppRoute.MobilePlayerSettings() }),
    "ai_settings" to ("AI与A2UI设置" to { _, _ -> AppRoute.AiSettings }),
    "external_access_settings" to ("外部访问" to { _, _ -> AppRoute.ExternalAccessSettings }),
    "lyric_push_settings" to ("歌词投放" to { _, _ -> AppRoute.LyricPushSettings }),
    "standby_settings" to ("后台保活" to { _, _ -> AppRoute.StandbySettings }),
    "message_notify_settings" to ("消息通知" to { _, _ -> AppRoute.MessageNotifySettings }),
    "shortcut_settings" to ("快捷键" to { _, _ -> AppRoute.ShortcutSettings }),
    "render_tuning_settings" to ("渲染调优" to { _, _ -> AppRoute.RenderTuningSettings }),
    "plugin_hub" to ("插件中心" to { _, _ -> AppRoute.PluginHub() }),
    "plugin_repository" to ("插件仓库" to { _, _ -> AppRoute.PluginRepository }),
    "provider_management" to ("音源管理" to { _, i -> AppRoute.ProviderManagement(i.coerceIn(0, 2)) }),
    "lyrics_plugin_settings" to ("歌词插件" to { _, _ -> AppRoute.LyricsPluginSettings }),
    "about" to ("关于" to { _, _ -> AppRoute.About }),
    "health" to ("健康诊断与日志" to { _, _ -> AppRoute.Health }),
    "feature_flags_settings" to ("特性开关(Debug)" to { _, _ -> AppRoute.FeatureFlagsSettings }),
    "player" to ("全屏播放页（根栈）" to { _, _ -> AppRoute.Player }),
    "album_wall" to ("专辑墙（根栈）" to { _, _ -> AppRoute.AlbumWall() }),
    "annual_report" to ("年度报告（根栈）" to { _, i -> AppRoute.AnnualReport(if (i > 2000) i else null) }),
    "listen_together" to ("一起听（根栈）" to { _, _ -> AppRoute.ListenTogether }),
    "personal_fm" to ("私人FM（根栈）" to { _, _ -> AppRoute.PersonalFm }),
    "song_recognition" to ("听歌识曲（根栈）" to { _, _ -> AppRoute.SongRecognition }),
)

/** 界面路由与层级感知工具包。 */
internal fun buildNavigationTools(ctx: AssistantToolContext): List<RichAgentTool> = listOf(
    assistantTool("get_route_map", "获取全应用路由 ID 与层级。", toolSchema {}, ToolCategory.NAVIGATION, ToolRiskLevel.READ, "查询应用路由表") {
        okJson("共 ${ROUTE_MAP.size} 条路由") { putJsonArray("routes") { ROUTE_MAP.forEach { (id, v) -> add(buildJsonObject { put("route", id); put("desc", v.first) }) } } }
    },
    assistantTool("get_current_navigation", "查看当前页面与栈深度。", toolSchema {}, ToolCategory.NAVIGATION, ToolRiskLevel.READ, "读取当前路由位置") {
        val nav = ctx.navigatorProvider()
        okJson("当前：${ctx.currentRouteSummaryProvider()}") { put("route", ctx.currentRouteSummaryProvider()); put("depth", nav?.depth ?: 0) }
    },
    assistantTool("navigate_to", "跳转到指定页面路由。", toolSchema(listOf("route")) { strProp("route"); strProp("query"); intProp("intParam") }, ToolCategory.NAVIGATION, ToolRiskLevel.SAFE_WRITE, "跳转应用页面") { args ->
        val nav = ctx.navigatorProvider() ?: return@assistantTool errJson("导航器未就绪")
        val key = args.str("route").lowercase()
        val target = ROUTE_MAP[key]?.second?.invoke(args.str("query"), args.int("intParam", 0)) ?: return@assistantTool errJson("未知路由: $key")
        if (key in setOf("player", "album_wall", "annual_report", "listen_together", "personal_fm", "song_recognition")) nav.pushRoot(target) else nav.push(target)
        okJson("已跳转至 $key") { put("navigated", key) }
    },
    assistantTool("navigate_back", "返回上一页。", toolSchema {}, ToolCategory.NAVIGATION, ToolRiskLevel.SAFE_WRITE, "返回上一页") {
        val ok = ctx.navigatorProvider()?.pop() ?: return@assistantTool errJson("导航器未就绪")
        okJson(if (ok) "已返回" else "已在最外层") { put("popped", ok) }
    },
    assistantTool("open_settings_entry", "跳转至指定设置分组并高亮子项。", toolSchema(listOf("entryId")) { strProp("entryId"); strProp("targetSettingId") }, ToolCategory.NAVIGATION, ToolRiskLevel.SAFE_WRITE, "打开指定设置项") { args ->
        val nav = ctx.navigatorProvider() ?: return@assistantTool errJson("导航器未就绪")
        nav.push(AppRoute.SettingsEntry(args.str("entryId"), args.strOrNull("targetSettingId")))
        okJson("已打开设置：${args.str("entryId")}") { put("ok", true) }
    },
)

private data class SettingSpec(val key: String, val label: String, val type: String, val read: () -> String, val write: (String) -> Result<String>)

private inline fun <reified E : Enum<E>> enumSetting(key: String, label: String, crossinline read: () -> E, crossinline write: (E) -> Unit) = SettingSpec(
    key, label, enumValues<E>().joinToString("|") { it.name }, { read().name },
    { v -> enumValues<E>().firstOrNull { it.name.equals(v, true) }?.let { write(it); Result.success(it.name) } ?: Result.failure(IllegalArgumentException("无效值: $v")) },
)

/** 应用设置检索与安全修改工具包（白名单 + 确认 + 一键撤销）。 */
internal fun buildSettingsTools(ctx: AssistantToolContext): List<RichAgentTool> {
    fun boolSetting(key: String, label: String, read: () -> Boolean, write: (Boolean) -> Unit) = SettingSpec(
        key, label, "true|false", { read().toString() },
        { v -> v.toBooleanStrictOrNull()?.let { write(it); Result.success(it.toString()) } ?: Result.failure(IllegalArgumentException("需 true/false")) },
    )
    fun intSetting(key: String, label: String, range: IntRange, read: () -> Int, write: (Int) -> Unit) = SettingSpec(
        key, label, "${range.first}..${range.last}", { read().toString() },
        { v -> v.toIntOrNull()?.coerceIn(range)?.let { write(it); Result.success(it.toString()) } ?: Result.failure(IllegalArgumentException("需整数")) },
    )

    val editable = listOf(
        enumSetting("theme_mode", "主题模式", { AppModel.themeModeFlow.value }, AppModel::setThemeMode),
        enumSetting("app_language", "界面语言", { AppModel.appLanguageFlow.value }, AppModel::setAppLanguage),
        enumSetting("color_source", "取色来源", { AppModel.colorSourceFlow.value }, AppModel::setColorSource),
        enumSetting("palette_style", "调色板风格", { AppModel.paletteStyleFlow.value }, AppModel::setPaletteStyle),
        boolSetting("pure_black", "OLED 纯黑模式", { AppModel.pureBlackFlow.value }, AppModel::setPureBlack),
        boolSetting("smooth_corners", "平滑连续圆角", { AppModel.smoothCornersFlow.value }, AppModel::setSmoothCorners),
        boolSetting("fluid_background", "流体动态背景", { AppModel.fluidBackgroundFlow.value }, AppModel::setFluidBackground),
        enumSetting("fluid_background_style", "流体背景样式", { AppModel.fluidBackgroundStyleFlow.value }, AppModel::setFluidBackgroundStyle),
        intSetting("fluid_background_fps", "流体背景帧率", 15..120, { AppModel.fluidBackgroundFpsFlow.value }, AppModel::setFluidBackgroundFps),
        boolSetting("desktop_player_spectrum_visible", "桌面播放页频谱", { AppModel.desktopPlayerSpectrumVisibleFlow.value }, AppModel::setDesktopPlayerSpectrumVisible),
        boolSetting("desktop_player_volume_visible", "桌面播放页音量滑杆", { AppModel.desktopPlayerVolumeVisibleFlow.value }, AppModel::setDesktopPlayerVolumeVisible),
        boolSetting("desktop_player_expressive_style", "桌面播放页 Expressive 风格", { AppModel.desktopPlayerExpressiveStyleFlow.value }, AppModel::setDesktopPlayerExpressiveStyle),
        enumSetting("bottom_bar_style", "底栏样式", { AppModel.bottomBarStyleFlow.value }, AppModel::setBottomBarStyle),
        boolSetting("bottom_bar_compact", "底栏紧凑模式", { AppModel.bottomBarCompactFlow.value }, AppModel::setBottomBarCompact),
        intSetting("bottom_bar_corner_radius", "底栏圆角(dp)", 0..40, { AppModel.bottomBarCornerRadiusFlow.value }, AppModel::setBottomBarCornerRadius),
        boolSetting("nav_rail_expanded", "平板导航轨默认展开", { AppModel.navRailExpandedFlow.value }, AppModel::setNavRailExpanded),
        boolSetting("preload_next", "自动预加载下一首", { AppModel.settings.getString("preload_next")?.toBooleanStrictOrNull() ?: true }, AppModel::setPreloadNext),
        boolSetting("smart_karaoke_lrc", "智能逐字歌词合成", { AppModel.playback.isSmartKaraokeLrcEnabled }, AppModel::setSmartKaraokeLrc),
        intSetting("lyric_latency_offset_ms", "歌词延迟补偿(ms)", -1000..2000, { AppModel.settings.getString("lyric_latency_offset_ms")?.toIntOrNull() ?: 0 }, AppModel::setLyricLatencyOffsetMs),
        intSetting("max_safe_volume_percent", "安全音量上限(%)", 10..100, { AppModel.settings.getString("max_safe_volume_percent")?.toIntOrNull() ?: 100 }, AppModel::setMaxSafeVolumePercent),
    )
    val byKey = editable.associateBy { it.key }

    return listOf(
        assistantTool("search_settings", "检索 SettingsRegistry 设置分组与子项。", toolSchema(listOf("query")) { strProp("query") }, ToolCategory.SETTINGS, ToolRiskLevel.READ, "搜索设置项") { args ->
            val m = searchSettings(settingsEntries(true), args.str("query"), CpStringsZh, false, true, false)
            okJson("命中 ${m.targets.size} 项/${m.groups.size} 组") {
                putJsonArray("groups") { m.groups.take(10).forEach { add(buildJsonObject { put("entryId", it.id); put("title", it.titleOf(CpStringsZh)) }) } }
                putJsonArray("items") { m.targets.take(15).forEach { add(buildJsonObject { put("entryId", it.entry.id); put("settingId", it.subItem.id); put("title", it.subItem.titleOf(CpStringsZh)) }) } }
            }
        },
        assistantTool("list_editable_settings", "列出可直改设置键与当前值。", toolSchema {}, ToolCategory.SETTINGS, ToolRiskLevel.READ, "查看可改设置清单") {
            okJson("共 ${editable.size} 项") { putJsonArray("settings") { editable.forEach { add(buildJsonObject { put("key", it.key); put("label", it.label); put("type", it.type); put("value", runCatching(it.read).getOrDefault("?")) }) } } }
        },
        assistantTool("get_setting_value", "读取指定设置值。", toolSchema(listOf("key")) { strProp("key") }, ToolCategory.SETTINGS, ToolRiskLevel.READ, "读取设置值") { args ->
            val item = byKey[args.str("key")] ?: return@assistantTool errJson("不在白名单内")
            okJson("${item.label}=${item.read()}") { put("key", item.key); put("value", item.read()); put("type", item.type) }
        },
        assistantTool("update_setting_value", "修改白名单设置（确认+撤销）。", toolSchema(listOf("key", "value")) { strProp("key"); strProp("value") }, ToolCategory.SETTINGS, ToolRiskLevel.MUTATION, "修改应用设置",
            approvalDescriber = { args -> byKey[args.str("key")]?.let { "将「${it.label}」从 `${runCatching(it.read).getOrDefault("?")}` 改为 `${args.str("value")}`。" } ?: "修改设置 ${args.str("key")}" }) { args ->
            val item = byKey[args.str("key")] ?: return@assistantTool errJson("不支持直改该键，可用 open_settings_entry 跳转")
            val old = runCatching(item.read).getOrNull()
            item.write(args.str("value")).fold(
                { applied -> AgentToolOutput(buildJsonObject { put("ok", true); put("newValue", applied) }.toString(), summary = "${item.label} → $applied",
                    undoLabel = old?.let { "恢复为 $it" }, undoAction = old?.let { p -> { item.write(p).map { "已恢复为 $it" } } }) },
                { errJson(it.message ?: "修改失败") },
            )
        },
        assistantTool("update_ai_config", "调整非敏感 AI 配置（不含 API Key）。", toolSchema {
            numProp("temperature"); boolProp("streamEnabled"); strProp("assistantDefaultMode"); intProp("assistantMaxSteps")
            strProp("assistantPermissionPolicy"); boolProp("lyricsTranslationAuto"); boolProp("queueContinueAuto"); boolProp("a2uiEnabled"); boolProp("aiSearchEnabled")
        }, ToolCategory.SETTINGS, ToolRiskLevel.MUTATION, "调整 AI 设置") { args ->
            val mgr = AiConfigManager.instance; val old = mgr.currentConfig
            mgr.updateConfig(old.copy(
                temperature = if (args.containsKey("temperature")) args.float("temperature", old.temperature, 0f, 1f) else old.temperature,
                streamEnabled = if (args.containsKey("streamEnabled")) args.bool("streamEnabled", old.streamEnabled) else old.streamEnabled,
                aiAssistantDefaultMode = args.strOrNull("assistantDefaultMode")?.uppercase()?.takeIf { it in setOf("AUTO", "CHAT", "AGENT") } ?: old.aiAssistantDefaultMode,
                aiAssistantMaxSteps = if (args.containsKey("assistantMaxSteps")) args.int("assistantMaxSteps", old.aiAssistantMaxSteps, 2, 30) else old.aiAssistantMaxSteps,
                aiAssistantPermissionPolicy = args.strOrNull("assistantPermissionPolicy")?.uppercase()?.takeIf { it in setOf("ASK_MUTATIONS", "ASK_DESTRUCTIVE_ONLY") } ?: old.aiAssistantPermissionPolicy,
                lyricsTranslationAutoTranslate = if (args.containsKey("lyricsTranslationAuto")) args.bool("lyricsTranslationAuto") else old.lyricsTranslationAutoTranslate,
                queueContinueAuto = if (args.containsKey("queueContinueAuto")) args.bool("queueContinueAuto") else old.queueContinueAuto,
                a2uiEnabled = if (args.containsKey("a2uiEnabled")) args.bool("a2uiEnabled") else old.a2uiEnabled,
                aiSearchEnabled = if (args.containsKey("aiSearchEnabled")) args.bool("aiSearchEnabled") else old.aiSearchEnabled,
            ))
            AgentToolOutput(buildJsonObject { put("ok", true) }.toString(), summary = "已更新 AI 配置",
                undoLabel = "恢复原配置", undoAction = { mgr.updateConfig(old); Result.success("已恢复") })
        },
    )
}

/** 音源、插件、诊断、AI 用量与外部推送工具包。 */
internal fun buildSystemTools(ctx: AssistantToolContext): List<RichAgentTool> = listOf(
    assistantTool("list_providers", "列出已安装音源与活跃音源。", toolSchema {}, ToolCategory.SYSTEM, ToolRiskLevel.READ, "查看已安装音源") {
        val b = MusicBackend.instance; val active = b.activeProviderId(); val list = b.getAvailableProviders()
        okJson("共 ${list.size} 个音源") { put("activeId", active); putJsonArray("providers") { list.forEach { add(buildJsonObject { put("id", it.id); put("name", it.name); put("ready", it.isReady()); put("active", it.id == active) }) } } }
    },
    assistantTool("get_provider_capabilities", "获取当前音源能力列表。", toolSchema {}, ToolCategory.SYSTEM, ToolRiskLevel.READ, "读取音源能力") {
        val caps = MusicBackend.instance.activeSdkCapabilities().orEmpty()
        okJson("支持 ${caps.size} 项能力") { putJsonArray("capabilities") { caps.forEach { add(it) } } }
    },
    assistantTool("switch_provider", "切换活跃音源（需确认）。", toolSchema(listOf("providerId")) { strProp("providerId") }, ToolCategory.SYSTEM, ToolRiskLevel.MUTATION, "切换活跃音源") { args ->
        val b = MusicBackend.instance; val old = b.activeProviderId(); val target = args.str("providerId")
        when (val res = b.switchProviderById(target)) {
            is BackendResult.Success -> AgentToolOutput(buildJsonObject { put("switchedTo", target) }.toString(), summary = "已切到 $target",
                undoLabel = "切回 $old", undoAction = { b.switchProviderById(old); Result.success("已切回 $old") })
            is BackendResult.Error -> errJson(res.message)
            is BackendResult.Unsupported -> errJson(res.message)
        }
    },
    assistantTool("list_lyrics_plugins", "查看歌词源插件。", toolSchema {}, ToolCategory.SYSTEM, ToolRiskLevel.READ, "查看歌词插件") {
        val list = runCatching { MusicBackend.instance.lyricsPlugins.listSources() }.getOrDefault(emptyList())
        okJson("共 ${list.size} 个歌词源") { putJsonArray("plugins") { list.forEach { add(buildJsonObject { put("id", it.id); put("name", it.name); put("enabled", it.enabled) }) } } }
    },
    assistantTool("get_health_diagnostics", "读取健康诊断与近期调用记录。", toolSchema { intProp("limit") }, ToolCategory.SYSTEM, ToolRiskLevel.READ, "读取健康诊断") { args ->
        val level = HealthMonitor.overallLevelFlow.value.name; val records = HealthMonitor.getRecentRecords(limit = args.int("limit", 15, 1, 50))
        okJson("健康：$level") { put("level", level); putJsonArray("records") { records.forEach { add(buildJsonObject { put("op", it.operation); put("ok", it.success); put("ms", it.durationMs); it.errorMessage?.takeIf(String::isNotBlank)?.let { e -> put("err", e.take(140)) } }) } } }
    },
    assistantTool("get_ai_usage_stats", "查看近 30 天 AI Token 用量。", toolSchema {}, ToolCategory.SYSTEM, ToolRiskLevel.READ, "查看 AI 用量") {
        val s = AiConfigManager.instance.usage.snapshot.value
        okJson("已读取用量") { put("windowTokens", s.windowTokens); put("windowRequests", s.windowRequests); put("budget", AiConfigManager.instance.currentConfig.tokenBudget) }
    },
    assistantTool("push_to_external_receiver", "推送当前曲目或队列到外部接收端。", toolSchema(listOf("target")) { enumProp("target", "current_track", "queue") }, ToolCategory.SYSTEM, ToolRiskLevel.SAFE_WRITE, "推送到外部接收端") { args ->
        val res = if (args.str("target").lowercase() == "queue") MusicBackend.instance.pushQueue() else MusicBackend.instance.pushCurrentTrack()
        okJson("推送：${res.isSuccess}") { put("ok", res.isSuccess); put("message", when (res) { is PushResult.Ok -> res.body; is PushResult.Failed -> res.message }) }
    },
)
