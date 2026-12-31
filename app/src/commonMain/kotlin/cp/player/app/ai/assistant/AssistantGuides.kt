package cp.player.app.ai.assistant

/** 精简首屏 System Prompt + 按需加载能力包与领域指南（保持首轮 Token 极低）。 */
internal object AssistantGuides {
    data class PackDescriptor(val id: String, val title: String, val oneLiner: String, val guide: String)

    val allPacks: List<PackDescriptor> = listOf(
        PackDescriptor("playback", "播放与队列", "播控/跳转/队列增删排/循环随机/音量倍速音质/定时",
            "[playback] 查状态用 get_playback_state；播控用 control_playback；批量替换播放用 play_tracks；下一首用 add_next_to_queue；clear_queue 会确认；sleep_timer 传 0=播完本曲暂停，-1=取消。"),
        PackDescriptor("search", "搜索与发现", "个人库/在线搜歌/歌手/专辑/相似/曲风/日推/FM",
            "[search] 先查个人库 search_library，全网用 search_online(SONG|ARTIST|ALBUM|PLAYLIST)；拿 artistId/albumId 再查热门/详情；禁止编造 mediaId。"),
        PackDescriptor("playlist", "歌单与收藏", "在线歌单CRUD/加删歌/收藏/云盘/本地歌单",
            "[playlist] 先 list_user_playlists 拿真实 playlistId；建歌单流程：搜歌→create_playlist→add_tracks_to_playlist；删除/批量移除会内联确认；本地歌单用 list_local_playlists / create_local_playlist。"),
        PackDescriptor("lyrics", "歌词与元数据", "读歌词/刷新/AI翻译/原地改元数据",
            "[lyrics] 当前歌词 get_current_lyrics，其他曲 fetch_track_lyrics；translate_current_lyrics_ai 触发翻译；update_track_metadata 不中断播放。"),
        PackDescriptor("audio", "音效与输出", "EQ预设与5段自定义/淡入淡出/混音/音频能力/重载引擎",
            "[audio] 先 get_audio_effect_config / get_audio_capabilities 再改；EQ 预设 flat/vocal/night/bass/bright，增益 -12..12dB。"),
        PackDescriptor("local", "本地与下载", "本地曲库/扫描/下载任务控制/歌曲缓存统计与清理",
            "[local] list_local_media / scan_local_library；get_download_tasks / control_download；get_song_cache_overview / clear_song_cache(强制确认)。"),
        PackDescriptor("insights", "听歌统计", "今日/累计/连续天数/Top榜/年度报告数据",
            "[insights] get_listening_summary 看概览与 Top，get_annual_report_snapshot(year) 看年度聚合，只引用真实数字。"),
        PackDescriptor("navigation", "界面与路由", "全应用45+路由层级/当前栈/跳转/返回/直达设置子项",
            "[navigation] 主壳层(保留侧栏/底栏): home/search/dynamic/library/library_search/import_playlist/insights/recent_plays/downloads/local_library/dislike_list/messages/account/settings及各设置页；根栈(全屏): player/album_wall/annual_report/listen_together/personal_fm/song_recognition。不确定先 get_route_map / get_current_navigation。"),
        PackDescriptor("settings", "应用设置", "检索SettingsRegistry/读写20项白名单设置/调AI参数",
            "[settings] 先 search_settings 或 list_editable_settings 确认 key，再 get_setting_value，最后 update_setting_value（确认+可撤销）；非白名单用 open_settings_entry 跳过去。"),
        PackDescriptor("system", "音源与诊断", "音源列表/切换/歌词插件/诊断/AI用量/外部推送",
            "[system] 排障按 get_health_diagnostics→get_provider_capabilities；switch_provider 会重建会话；get_ai_usage_stats 查用量。"),
        PackDescriptor("ux", "富交互卡片", "内联A2UI歌单与EQ卡/计划清单/选择题",
            "[ux] 推荐歌曲或EQ方案时用 render_a2ui_card（仅传真实 mediaId）；>=3步任务用 update_todo_plan；有歧义用 ask_user_choice。"),
    )

    private val byId = allPacks.associateBy { it.id }
    fun find(id: String): PackDescriptor? = byId[id.trim().lowercase()]

    fun buildCompactSystemPrompt(
        mode: AssistantMode,
        persona: AssistantUserProfile,
        contextSnapshot: String,
        loadedPacks: Set<String>,
        includeGuides: Set<String>,
    ): String = buildString {
        appendLine(persona.effectivePersonaLine())
        val userBlock = persona.toCompactPromptBlock()
        if (userBlock.isNotBlank()) appendLine("已知用户：$userBlock")
        appendLine("协作规则：涉及软件操作前先调 `load_capability(packs=[...])` 按需加载工具和指南；不编造 ID/数值；用户表露出长期喜好/雷点/习惯/设备/称呼时顺手调 `update_user_profile` 记住。")
        appendLine("能力包：${allPacks.joinToString(" | ") { "${it.id}${if (it.id in loadedPacks) "*" else ""}(${it.oneLiner})" }}")
        appendLine("模式：${mode.label} | 状态：$contextSnapshot")
        includeGuides.forEach { id -> byId[id]?.let { appendLine(it.guide) } }
    }.trimEnd()

    fun buildInstantChatPrompt(persona: AssistantUserProfile, contextSnapshot: String): String = buildString {
        appendLine(persona.effectivePersonaLine())
        val userBlock = persona.toCompactPromptBlock()
        if (userBlock.isNotBlank()) appendLine("已知用户：$userBlock")
        append("当前为即时问答模式（无工具权限）；如需操控播放器/歌单/设置请提示切到「自动」或「Agent」。状态：$contextSnapshot")
    }
}
