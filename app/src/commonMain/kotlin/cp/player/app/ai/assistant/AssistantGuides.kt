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
            "[ux] 推荐歌曲或EQ方案时用 render_a2ui_card（仅传真实 mediaId）；>=3步任务用 update_todo_plan；有歧义用 ask_user_choice（支持多选/多题/自由输入，会阻塞等待用户回答）。"),
        PackDescriptor("coding", "文件与编程", "目录/读/写/编辑/移动/删除/搜索/大纲/命令",
            "[coding] 先用 list_dir / batch_search / code_outline 定位，再用 read_file 或 read_slices 读取；单文件修改用 edit_file 或 write_file，多处修改用 apply_edits；移动/删除用 move_file / delete_file；运行命令用 run_command 或 run_checks。改完按需验证，简洁汇报改动与结果。"),
        PackDescriptor("script", "JS 沙箱", "QuickJS 隔离运行 JS（JSON处理/计算/转换/解析）",
            "[script] 调用 run_js(code, input_json?) 在受限沙箱执行纯计算（无文件/网络权限，ctx.input 读入参，return 返回结果）。"),
        PackDescriptor("skill", "技能库", "按需加载 SKILL.md 与附带资料",
            "[skill] 调用 load_skill(id) 加载正文，需要附录/脚本时调用 read_skill_resource(id, path)。"),
    )

    private val byId = allPacks.associateBy { it.id }
    fun find(id: String): PackDescriptor? = byId[id.trim().lowercase()]

    /**
     * 稳定前缀 System Prompt（Prefix Cache 友好：不放曲目/进度/当前步骤等高频变化状态）。
     */
    fun buildCompactSystemPrompt(
        mode: AssistantMode,
        persona: AssistantUserProfile,
        contextSnapshot: String,
        loadedPacks: Set<String>,
        includeGuides: Set<String>,
        skillsIndexLine: String = "",
        mcpIndexLine: String = "",
        workspaceAgentsSnippet: String = "",
    ): String = buildString {
        appendLine(persona.effectivePersonaLine())
        val userBlock = persona.toCompactPromptBlock()
        if (userBlock.isNotBlank()) appendLine("已知用户：$userBlock")
        appendLine("能力范围：日常对话、音乐与播放器控制；挂载目录或启用扩展后可读写文件、编写代码、运行命令与调用技能。")
        appendLine("使用规则：需要操作时先调 `load_capability(packs=[...])` 加载对应工具（外部服务传 `mcp:<alias>`）。只引用真实返回的 ID、路径和数值；有明显歧义时用 `ask_user_choice` 确认；发现用户长期偏好时用 `update_user_profile` 记录。")
        appendLine("能力包：${allPacks.joinToString(" | ") { "${it.id}${if (it.id in loadedPacks) "*" else ""}(${it.oneLiner})" }}")
        if (skillsIndexLine.isNotBlank()) appendLine("可用技能（load_skill）：$skillsIndexLine")
        if (mcpIndexLine.isNotBlank()) appendLine("外部 MCP（load_capability 传 mcp:<alias>）：$mcpIndexLine")
        if (workspaceAgentsSnippet.isNotBlank()) {
            appendLine("[工作区规则 AGENTS.md]")
            appendLine(workspaceAgentsSnippet.take(1_600))
        }
        appendLine("模式：${mode.label}")
        if (contextSnapshot.isNotBlank()) appendLine("初始状态：$contextSnapshot")
        includeGuides.forEach { id -> byId[id]?.let { appendLine(it.guide) } }
    }.trimEnd()

    /** 只读问答（Ask）模式稳定前缀。 */
    fun buildAskReadOnlyPrompt(
        persona: AssistantUserProfile,
        skillsIndexLine: String = "",
        mcpIndexLine: String = "",
        hasWorkspace: Boolean = false,
    ): String = buildString {
        appendLine(persona.effectivePersonaLine())
        val userBlock = persona.toCompactPromptBlock()
        if (userBlock.isNotBlank()) appendLine("已知用户：$userBlock")
        appendLine("当前为「问答 / Ask」只读模式：可以回答问题，并在需要时调用只读工具查阅资料、曲库、外部文件骨架/切片或已授权的只读 MCP 工具；禁止任何写入、修改或命令执行。如需实际修改请提示用户切换到「自动」或「Agent」。")
        if (hasWorkspace) appendLine("已挂载工作区：可调 `load_capability(packs=[\"coding\"])` 使用只读浏览、搜索与读取工具。")
        if (skillsIndexLine.isNotBlank()) appendLine("可用技能：$skillsIndexLine")
        if (mcpIndexLine.isNotBlank()) appendLine("外部 MCP：$mcpIndexLine")
    }.trimEnd()

    fun buildInstantChatPrompt(persona: AssistantUserProfile, contextSnapshot: String): String = buildString {
        appendLine(persona.effectivePersonaLine())
        val userBlock = persona.toCompactPromptBlock()
        if (userBlock.isNotBlank()) appendLine("已知用户：$userBlock")
        append("当前为问答模式（无工具权限）；如需操控播放器/歌单/文件请提示切到「自动」或「Agent」。状态：$contextSnapshot")
    }
}
