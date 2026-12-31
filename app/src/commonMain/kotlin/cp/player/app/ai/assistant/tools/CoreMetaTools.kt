package cp.player.app.ai.assistant.tools

import cp.player.app.AppModel
import cp.player.app.ai.assistant.AssistantGuides
import cp.player.app.ui.a2ui.A2UI_M3E_CATALOG_ID
import cp.player.app.ui.a2ui.A2UI_M3E_PROTOCOL_VERSION
import cp.player.app.ui.a2ui.eqPresetGains
import cp.player.core.MusicBackend
import cp.player.core.ai.*
import cp.player.core.util.currentTimeMillis
import kotlinx.serialization.json.*

/** 核心常驻元工具包（7 个超轻工具：按需加载 + 应用状态 + 画像学习 + 计划/选择/A2UI）。 */
internal fun buildCoreMetaTools(ctx: AssistantToolContext): List<RichAgentTool> = listOf(
    assistantTool(
        name = "load_capability",
        description = "按需加载领域工具包与指南（playback/search/playlist/lyrics/audio/local/insights/navigation/settings/system/ux/coding/script/skill，或 `mcp:<alias>` 挂载外部 MCP 服务）。",
        parameters = toolSchema(required = listOf("packs")) {
            strArrProp("packs")
            boolProp("include_guide")
        },
        category = ToolCategory.CORE,
        riskLevel = ToolRiskLevel.READ,
        displayLabel = "按需加载能力与指南",
    ) { args ->
        val reqPacks = args.strList("packs")
        val includeGuide = args.bool("include_guide", true)
        val loaded = ctx.loadCapabilitiesAsync?.invoke(reqPacks, includeGuide)
            ?: ctx.loadCapabilities(reqPacks, includeGuide)
        if (loaded.isEmpty()) return@assistantTool errJson("可选: ${ctx.allPackIdsProvider().joinToString(", ")} 或 mcp:<alias>")
        val guide = loaded.mapNotNull { AssistantGuides.find(it)?.guide }.joinToString("\n")
        AgentToolOutput(
            buildJsonObject {
                putJsonArray("loaded") { loaded.forEach { add(it) } }
                putJsonObject("tools") { loaded.forEach { p -> putJsonArray(p) { ctx.availableToolsOfPack(p).forEach { add(it) } } } }
                if (guide.isNotEmpty()) put("guide", guide)
            }.toString(),
            summary = "已加载：${loaded.joinToString("、")}",
        )
    },

    assistantTool(
        name = "get_app_context",
        description = "读取活跃音源、当前曲目、播放状态、队列数、当前路由、主题与语言。",
        parameters = toolSchema {},
        category = ToolCategory.CORE,
        riskLevel = ToolRiskLevel.READ,
        displayLabel = "读取应用状态",
    ) {
        val pb = runCatching { AppModel.playback.state.value }.getOrNull()
        val track = pb?.currentTrack?.also { ctx.registerTracks(listOf(it)) }
        okJson("已获取当前状态") {
            put("provider", runCatching { MusicBackend.instance.activeProviderName() }.getOrDefault("unknown"))
            put("loggedIn", runCatching { AppModel.userProfileFlow.value != null }.getOrDefault(false))
            put("route", ctx.currentRouteSummaryProvider())
            put("themeMode", runCatching { AppModel.themeModeFlow.value.name }.getOrDefault("SYSTEM"))
            put("language", runCatching { AppModel.appLanguageFlow.value.name }.getOrDefault("SYSTEM"))
            put("queueSize", pb?.queue?.size ?: 0); put("isPlaying", pb?.isPlaying ?: false)
            put("volume", pb?.volume ?: 1f); put("quality", pb?.qualityLevel.orEmpty())
            track?.let { t ->
                putJsonObject("currentTrack") {
                    put("mediaId", ctx.canonicalIdOf(t)); put("name", t.name); put("artist", t.artist)
                    put("positionMs", pb.positionMs); put("durationMs", pb.durationMs); put("isFavorite", pb.isFavorite)
                }
            }
        }
    },

    assistantTool(
        name = "update_user_profile",
        description = "记住/忘掉用户的长期偏好或更新称呼（随对话更懂用户）。action: remember | forget | set_name。",
        parameters = toolSchema(required = listOf("action", "value")) {
            enumProp("action", "remember", "forget", "set_name")
            enumProp("category", "taste", "dislike", "habit", "gear", "tone")
            strProp("value", "偏好内容（<=30字）或称呼")
        },
        category = ToolCategory.CORE,
        riskLevel = ToolRiskLevel.SAFE_WRITE,
        displayLabel = "更新对你的了解",
    ) { args ->
        val msg = ctx.updateProfile(args.str("action"), args.str("category").ifEmpty { "taste" }, args.str("value"))
        okJson(msg) { put("ok", true); put("message", msg) }
    },

    assistantTool(
        name = "update_todo_plan",
        description = "更新多步任务进度清单卡片。",
        parameters = toolSchema(required = listOf("items")) {
            putJsonObject("items") {
                put("type", "array")
                putJsonObject("items") {
                    put("type", "object")
                    putJsonObject("properties") {
                        strProp("id"); strProp("title"); enumProp("status", "pending", "in_progress", "done", "failed")
                    }
                    putJsonArray("required") { add("id"); add("title"); add("status") }
                }
            }
        },
        category = ToolCategory.UX,
        riskLevel = ToolRiskLevel.SAFE_WRITE,
        displayLabel = "更新任务进度",
    ) { args ->
        val items = (args["items"] as? JsonArray).orEmpty().mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            val id = o.str("id"); val title = o.str("title")
            if (id.isEmpty() || title.isEmpty()) null else AgentPlanItem(id, title, o.str("status").ifEmpty { "pending" })
        }
        AgentToolOutput(buildJsonObject { put("updated", items.size) }.toString(), summary = "已更新 ${items.size} 项任务", planItems = items)
    },

    assistantTool(
        name = "ask_user_choice",
        description = "AI Ask：需求存在歧义或需确认方案时向用户发起阻塞式交互提问（支持单题/多题、单选/多选与自由补充输入），等待用户回答后继续执行。",
        parameters = toolSchema {
            strProp("question", "单题模式的问题")
            strArrProp("options", "单题模式选项（2~5 项）")
            boolProp("multiSelect", "是否允许多选")
            boolProp("allowFreeText", "是否允许自由输入补充（默认 true）")
            putJsonObject("questions") {
                put("type", "array")
                put("description", "可选多题分组（1~3 题）")
                putJsonObject("items") {
                    put("type", "object")
                    putJsonObject("properties") {
                        strProp("id")
                        strProp("question")
                        strArrProp("options")
                        boolProp("multiSelect")
                        boolProp("allowFreeText")
                    }
                    putJsonArray("required") { add("question") }
                }
            }
        },
        category = ToolCategory.UX,
        riskLevel = ToolRiskLevel.READ,
        displayLabel = "向用户提问",
    ) { args ->
        val multiQuestions = (args["questions"] as? JsonArray).orEmpty().take(3).mapIndexedNotNull { idx, el ->
            val o = el as? JsonObject ?: return@mapIndexedNotNull null
            val text = o.str("question").ifBlank { return@mapIndexedNotNull null }
            AgentQuestion(
                id = o.str("id").ifBlank { "q${idx + 1}" },
                question = text,
                options = o.strList("options").take(6),
                multiSelect = o.bool("multiSelect", false),
                allowFreeText = o.bool("allowFreeText", true),
            )
        }
        val prompt = if (multiQuestions.isNotEmpty()) {
            AgentChoicePrompt(
                question = multiQuestions.first().question,
                options = multiQuestions.first().options,
                allowFreeText = multiQuestions.first().allowFreeText,
                multiSelect = multiQuestions.first().multiSelect,
                questions = multiQuestions,
            )
        } else {
            val q = args.str("question")
            val opts = args.strList("options").take(6)
            if (q.isEmpty()) return@assistantTool errJson("question 或 questions 不能为空")
            AgentChoicePrompt(
                question = q,
                options = opts,
                allowFreeText = args.bool("allowFreeText", true),
                multiSelect = args.bool("multiSelect", false),
            )
        }
        AgentToolOutput(
            buildJsonObject { put("shown", true) }.toString(),
            summary = "等待回答：${prompt.question.take(24)}",
            choicePrompt = prompt,
        )
    },

    assistantTool(
        name = "render_a2ui_card",
        description = "内联渲染 M3E 可交互 A2UI 卡片（推荐曲目列表与/或 EQ 预设）。",
        parameters = toolSchema(required = listOf("title")) {
            strProp("title"); strProp("subtitle"); strProp("body"); strArrProp("trackIds"); strArrProp("eqPresets")
        },
        category = ToolCategory.UX,
        riskLevel = ToolRiskLevel.SAFE_WRITE,
        displayLabel = "渲染交互卡片",
    ) { args ->
        val title = args.str("title").ifEmpty { "AI 推荐卡片" }
        val eqPresets = args.strList("eqPresets").map(String::lowercase).filter { eqPresetGains(it) != null }.distinct()
        val queueById = runCatching { AppModel.playback.state.value.queue }.getOrDefault(emptyList()).associateBy { it.mediaId }
        val sid = "ai_card_${currentTimeMillis()}"
        val children = buildJsonArray {
            add(buildJsonObject {
                put("id", "hero"); put("component", "HeroBanner"); put("title", title)
                args.strOrNull("subtitle")?.let { put("subtitle", it) }; put("shapePreset", "cookie"); put("tone", "primary")
            })
            args.strOrNull("body")?.let { b ->
                add(buildJsonObject { put("id", "note"); put("component", "Callout"); put("title", title); put("body", b); put("icon", "auto_awesome"); put("tone", "secondary") })
            }
            if (eqPresets.isNotEmpty()) add(buildJsonObject {
                put("id", "eq"); put("component", "Grid"); put("columns", minOf(eqPresets.size, 3)); put("spacing", "sm")
                putJsonArray("children") {
                    eqPresets.forEach { p ->
                        add(buildJsonObject {
                            put("id", "eq_$p"); put("component", "EqPresetCard"); put("preset", p); put("title", p.replaceFirstChar(Char::uppercase))
                            eqPresetGains(p)?.let { g -> putJsonArray("gains") { g.forEach { add(it) } } }
                        })
                    }
                }
            })
            val items = args.strList("trackIds").take(12).mapNotNull { id ->
                queueById[id]?.let { q -> buildJsonObject { put("mediaId", q.mediaId); put("title", q.title); put("artist", q.artist); q.coverUrl?.let { put("coverUrl", it) }; put("durationMs", q.durationMs) } }
                    ?: if (id in ctx.verifiedTrackIds) buildJsonObject { put("mediaId", id); put("title", id); put("artist", "") } else null
            }
            if (items.isNotEmpty()) add(buildJsonObject { put("id", "tracks"); put("component", "TrackList"); put("title", "曲目列表"); put("showBatchActions", true); putJsonArray("items") { items.forEach { add(it) } } })
        }
        val create = buildJsonObject { put("version", A2UI_M3E_PROTOCOL_VERSION); putJsonObject("createSurface") { put("surfaceId", sid); put("catalogId", A2UI_M3E_CATALOG_ID); put("scene", "dj_desk"); put("rootId", "root") } }.toString()
        val update = buildJsonObject { put("version", A2UI_M3E_PROTOCOL_VERSION); putJsonObject("updateComponents") { put("surfaceId", sid); putJsonObject("root") { put("id", "root"); put("component", "Column"); put("spacing", "md"); put("children", children) } } }.toString()
        AgentToolOutput(buildJsonObject { put("surfaceId", sid) }.toString(), summary = "已渲染卡片：$title", a2uiMessages = listOf(create, update))
    },
)
