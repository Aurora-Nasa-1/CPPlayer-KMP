package cp.player.app.ui.a2ui

import cp.player.app.AppModel
import cp.player.app.i18n.AiStrings
import cp.player.core.BackendResult
import cp.player.core.util.currentTimeMillis
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

internal data class A2uiAgentContext(
    val prompt: String,
    val scene: A2uiScene = A2uiScene.DJ_DESK,
    val nowPlaying: A2uiTrackRef?,
    val queue: List<A2uiTrackRef>,
    val eqEnabled: Boolean = false,
    val currentEqGains: List<Float> = listOf(0f, 0f, 0f, 0f, 0f),
) {
    val allTracks: List<A2uiTrackRef>
        get() = (listOfNotNull(nowPlaying) + queue).distinctBy { it.mediaId }.take(12)

    companion object {
        fun fromCurrentPlayer(
            prompt: String,
            scene: A2uiScene = A2uiScene.DJ_DESK,
        ): A2uiAgentContext {
            val state = AppModel.playback.state.value
            val audioEffect = AppModel.audioEffect()
            val gains = audioEffect.equalizer.bands
                .take(5)
                .map { it.gainDb }
                .ifEmpty { listOf(0f, 0f, 0f, 0f, 0f) }
            return A2uiAgentContext(
                prompt = prompt,
                scene = scene,
                nowPlaying = state.currentTrack?.let(A2uiTrackRef::from),
                queue = state.queue.map(A2uiTrackRef::from).take(12),
                eqEnabled = audioEffect.enabled && audioEffect.equalizer.enabled,
                currentEqGains = gains,
            )
        }
    }
}

internal data class A2uiLocalResult(
    val messages: List<String>,
    val verifiedTracks: List<A2uiTrackRef>,
)

internal object A2uiAgent {
    fun systemPrompt(context: A2uiAgentContext, strings: AiStrings): String {
        val tracksJson = buildJsonArray {
            context.allTracks.forEach { add(it.toJson()) }
        }
        val sceneGuidance = when (context.scene) {
            A2uiScene.DJ_DESK ->
                "当前场景是【私人 DJ 台】：优先用 HeroBanner 呈现曲目/氛围主题，用 Callout 做乐评解读，附 2~3 张 EqPresetCard 调音建议，并用 TrackList 与 QuickPromptRow 提供下一步互动。"
            A2uiScene.CURATE_PLAYLIST ->
                "当前场景是【情景歌单编排】：用 HeroBanner 命名歌单主题并附标签，用 Callout 说明编排思路，用 TrackList（带批量播放/入队）组织真实曲目，并在 QuickPromptRow 给出延展方向。"
            A2uiScene.AUDIO_TUNING ->
                "当前场景是【AI 声场调音】：用 Callout 解释当前曲风的声学特性，用 Grid(columns=2 或 3) 给出多个可一键应用的 EqPresetCard（每个带 5 段 gains 数组，范围 -12..12 dB），并用 ProgressBar 展示能量/人声/低频分布。"
            A2uiScene.LISTENING_INSIGHTS ->
                "当前场景是【听歌洞察总结】：用 Grid(columns=2) 的 StatMetric 展示关键指标，用 ProgressBar(wavy=true) 展示偏好分布，用 Callout 总结听歌画像，用 TrackList 推荐可直接播放的曲目。"
            A2uiScene.SEARCH_COPILOT ->
                "当前场景是【AI 找歌导览】：结合上下文曲目，用 Callout 概括风格线索，用 TrackList 呈现最匹配的真实曲目，并提供 search_similar 按钮与 QuickPromptRow。"
        }
        return """
            你是 CPPlayer 的 M3 Expressive (M3E) A2UI 界面编排引擎。请根据用户请求与真实播放上下文，输出美观、现代、可直接交互的 M3E 声明式界面。

            输出协议（严格遵守）：
            1. 只输出 JSON（NDJSON 多条消息，或单条 JSON 对象），禁止 Markdown 代码围栏，禁止输出解释正文或推理文本。
            2. 推荐两段式流式输出：
               - 第一条 `createSurface`：{"version":"$A2UI_M3E_PROTOCOL_VERSION","createSurface":{"surfaceId":"s1","catalogId":"$A2UI_M3E_CATALOG_ID","scene":"${context.scene.wireValue}"}}
               - 第二条 `updateComponents`：{"version":"$A2UI_M3E_PROTOCOL_VERSION","updateComponents":{"surfaceId":"s1","root":{"id":"root","component":"Column","spacing":"md","children":[...]}}}
               注：支持树形嵌套写法（`children` 里直接放组件对象），也支持扁平 `id` 引用写法。
            3. 可用 M3E 组件目录：
               - 容器：`Column`、`Row`、`Flow`、`Grid(columns:2..3)`、`Card(variant:tonal|filled|elevated|hero|outlined)`、`Section(title,subtitle,badge,collapsible,children)`、`Divider`、`Spacer`
               - 展示：`HeroBanner(eyebrow,title,subtitle,imageUrl,shapePreset:cookie|clover|sunny|arch|softboom,tone:primary|secondary|tertiary,badges)`、`Callout(title,body,icon,tone,shapePreset)`、`Text(text,variant:hero|headline|title|subtitle|body|bodyEmphasized|caption|label|timecode|quote,tone)`、`StatMetric(value,label,unit,trend,progress,tone)`、`ProgressBar(label,value:0..1,displayValue,wavy:true,tone)`、`Badge(label,icon,tone)`、`Image(url,shapePreset,sizeDp)`
               - 交互与音乐领域：`SplitButton(primaryLabel,primaryIcon,primaryAction,secondaryLabel,secondaryIcon,secondaryAction)`、`Button(label,icon,variant:filled|tonal|outlined|text,fullWidth,action)`、`ButtonGroup(items:[{key,label,icon,action}],bindSelected)`、`EqPresetCard(preset,title,subtitle,gains:[f1,f2,f3,f4,f5])`、`TrackList(title,items:[{mediaId,title,artist,album,coverUrl,durationMs,reason,badge}],showBatchActions:true)`、`TrackItem(...)`、`QuickPromptRow(prompts:[{label,prompt,icon,scene}])`
            4. 按钮/卡片允许发送的事件 `action`：`{"event":{"name":"事件名","context":{...}}}`
               可用事件名：
               - `play_track`（`mediaId`）、`play_tracks`（`mediaIds` 数组）
               - `enqueue_track`（`mediaId`）、`enqueue_all`（`mediaIds` 数组）
               - `search_similar`（`query`）
               - `set_eq_preset`（`preset`: `vocal`|`night`|`flat`|`bass`|`bright`）
               - `apply_custom_eq`（`label`、`gains`: 5 个浮点数 `-12..12`）
               - `send_prompt`（`prompt`、可选 `scene`）
               - `open_route`（`route`: `search`|`library_search`|`audio_effect`|`insights`|`recent_plays`|`album_wall`|`personal_fm`）
            5. 真实性红线：曲目的 `mediaId` 只能从下方提供的真实列表里挑选，绝不允许编造歌曲、歌手、封面或 `mediaId`。没有匹配曲目时，只提供 `search_similar` 按钮。
            6. $sceneGuidance
            7. ${strings.interfaceLanguageDirective}

            当前状态：EQ ${if (context.eqEnabled) "开启" else "关闭"}（增益 ${context.currentEqGains}）
            真实曲目上下文（JSON）：
            $tracksJson
        """.trimIndent()
    }

    fun djMessages(
        track: A2uiTrackRef,
        queue: List<A2uiTrackRef>,
        strings: AiStrings,
    ): List<String> {
        val surfaceId = "cp_dj_${currentTimeMillis()}_${track.mediaId.hashCode().toUInt()}"
        val upcoming = queue.filterNot { it.mediaId == track.mediaId }.take(4)

        val heroMeta = listOfNotNull(
            track.album?.takeIf { it.isNotBlank() },
            formatDuration(track.durationMs).ifBlank { null },
        )
        val rootChildren = buildJsonArray {
            add(buildJsonObject {
                put("id", "dj_hero")
                put("component", "HeroBanner")
                put("eyebrow", strings.djDeskTitle)
                put("title", track.title)
                put("subtitle", listOfNotNull(track.artist, heroMeta.joinToString(" · ").ifBlank { null }).joinToString(" · "))
                track.coverUrl?.takeIf { it.isNotBlank() }?.let { put("imageUrl", it) }
                put("shapePreset", "cookie")
                put("tone", "primary")
                putJsonArray("badges") {
                    add(strings.djNowPlayingFallback)
                    if (upcoming.isNotEmpty()) add("${upcoming.size} ${strings.djQueueTitle}")
                }
            })

            add(buildJsonObject {
                put("id", "dj_primary_split")
                put("component", "SplitButton")
                put("primaryLabel", strings.djPlayNow)
                put("primaryIcon", "play")
                putJsonObject("primaryAction") {
                    putJsonObject("event") {
                        put("name", "play_track")
                        putJsonObject("context") { put("mediaId", track.mediaId) }
                    }
                }
                put("secondaryLabel", strings.djPlayNext)
                put("secondaryIcon", "queue")
                putJsonObject("secondaryAction") {
                    putJsonObject("event") {
                        put("name", "enqueue_track")
                        putJsonObject("context") { put("mediaId", track.mediaId) }
                    }
                }
            })

            add(buildJsonObject {
                put("id", "dj_quick_prompts")
                put("component", "QuickPromptRow")
                putJsonArray("prompts") {
                    add(promptChip(strings.djAskAi, strings.djAskAiPrompt(track.title, track.artist), "auto_awesome", A2uiScene.DJ_DESK))
                    add(promptChip(strings.djFindSimilar, strings.djFindSimilarPrompt(track.title, track.artist), "search", A2uiScene.SEARCH_COPILOT))
                    add(promptChip(strings.djSceneTuneAction, strings.djTunePrompt(track.title, track.artist), "tune", A2uiScene.AUDIO_TUNING))
                    add(promptChip(strings.djSceneCurateAction, strings.djCuratePrompt(track.title, track.artist), "music", A2uiScene.CURATE_PLAYLIST))
                }
            })

            add(buildJsonObject {
                put("id", "dj_eq_section")
                put("component", "Section")
                put("title", strings.djSoundTitle)
                put("badge", "5-Band EQ")
                putJsonArray("children") {
                    add(buildJsonObject {
                        put("id", "dj_eq_grid")
                        put("component", "Grid")
                        put("columns", 3)
                        put("spacing", "sm")
                        putJsonArray("children") {
                            add(eqCard("eq_vocal", "vocal", strings.djEqVocal, "+3dB Mid"))
                            add(eqCard("eq_night", "night", strings.djEqNight, "Warm Low"))
                            add(eqCard("eq_flat", "flat", strings.djEqFlat, "0dB Ref"))
                        }
                    })
                }
            })

            if (upcoming.isNotEmpty()) {
                add(buildJsonObject {
                    put("id", "dj_queue_list")
                    put("component", "TrackList")
                    put("title", strings.djQueueTitle)
                    put("showBatchActions", true)
                    put("playAllLabel", strings.djPlayAll)
                    put("enqueueAllLabel", strings.djEnqueueAll)
                    putJsonArray("items") {
                        upcoming.forEach { item -> add(item.toJson()) }
                    }
                })
            }
        }

        return envelopeMessages(
            surfaceId = surfaceId,
            scene = A2uiScene.DJ_DESK,
            rootChildren = rootChildren,
            initialData = mapOf("/eq/preset" to "flat"),
        )
    }

    suspend fun localSurface(context: A2uiAgentContext, strings: AiStrings): A2uiLocalResult {
        val searchQuery = context.nowPlaying?.let { "${it.artist} ${context.prompt}" } ?: context.prompt
        val searched = runCatching {
            val result = AppModel.musicRepository.search(searchQuery, type = 1)
            (result as? BackendResult.Success)?.data?.songs.orEmpty()
        }.getOrDefault(emptyList())

        val candidateTracks = if (searched.isNotEmpty()) {
            searched.take(6).map(A2uiTrackRef::from)
        } else {
            context.queue.take(6)
        }
        val verified = (listOfNotNull(context.nowPlaying) + candidateTracks + context.queue)
            .distinctBy { it.mediaId }

        val surfaceId = "cp_local_${context.scene.wireValue}_${currentTimeMillis()}"
        val rootChildren = when (context.scene) {
            A2uiScene.AUDIO_TUNING -> buildLocalAudioTuningChildren(context, strings)
            A2uiScene.LISTENING_INSIGHTS -> buildLocalInsightsChildren(context, candidateTracks, strings)
            else -> buildLocalRecommendationChildren(context, candidateTracks, searched.isNotEmpty(), strings)
        }

        val messages = envelopeMessages(
            surfaceId = surfaceId,
            scene = context.scene,
            rootChildren = rootChildren,
            initialData = mapOf("/eq/preset" to if (context.eqEnabled) "custom" else "flat"),
        )
        return A2uiLocalResult(messages = messages, verifiedTracks = verified)
    }

    private fun buildLocalAudioTuningChildren(
        context: A2uiAgentContext,
        strings: AiStrings,
    ): JsonArray = buildJsonArray {
        val trackLabel = context.nowPlaying?.let { "${it.title} · ${it.artist}" } ?: strings.djNowPlayingFallback
        add(buildJsonObject {
            put("id", "tune_hero")
            put("component", "HeroBanner")
            put("eyebrow", strings.djSceneTuneAction)
            put("title", strings.djSynthTitle(context.prompt))
            put("subtitle", trackLabel)
            context.nowPlaying?.coverUrl?.let { put("imageUrl", it) }
            put("shapePreset", "sunny")
            put("tone", "tertiary")
        })
        add(buildJsonObject {
            put("id", "tune_callout")
            put("component", "Callout")
            put("title", strings.djSoundTitle)
            put("body", strings.djSynthTuningIntro)
            put("icon", "equalizer")
            put("tone", "primary")
        })
        add(buildJsonObject {
            put("id", "tune_grid")
            put("component", "Grid")
            put("columns", 2)
            put("spacing", "sm")
            putJsonArray("children") {
                add(eqCard("eq_vocal", "vocal", strings.djEqVocal, "-2 / -1 / +3 / +2 / 0 dB"))
                add(eqCard("eq_night", "night", strings.djEqNight, "+3 / +2 / 0 / -1 / -2 dB"))
                add(eqCard("eq_bass", "bass", strings.djEqBass, "+6 / +4 / +1 / 0 / -1 dB"))
                add(eqCard("eq_bright", "bright", strings.djEqBright, "-1 / 0 / +1 / +3 / +4 dB"))
            }
        })
        add(buildJsonObject {
            put("id", "tune_open_eq")
            put("component", "Button")
            put("label", strings.djOpenAudioEffects)
            put("icon", "tune")
            put("variant", "tonal")
            put("fullWidth", true)
            putJsonObject("action") {
                putJsonObject("event") {
                    put("name", "open_route")
                    putJsonObject("context") { put("route", "audio_effect") }
                }
            }
        })
    }

    private fun buildLocalInsightsChildren(
        context: A2uiAgentContext,
        tracks: List<A2uiTrackRef>,
        strings: AiStrings,
    ): JsonArray = buildJsonArray {
        add(buildJsonObject {
            put("id", "ins_hero")
            put("component", "HeroBanner")
            put("eyebrow", strings.djSceneInsightsAction)
            put("title", strings.djSynthTitle(context.prompt))
            put("subtitle", context.nowPlaying?.let { "${it.title} · ${it.artist}" } ?: strings.djSynthContextIntro)
            context.nowPlaying?.coverUrl?.let { put("imageUrl", it) }
            put("shapePreset", "clover")
            put("tone", "secondary")
        })
        add(buildJsonObject {
            put("id", "ins_metrics")
            put("component", "Grid")
            put("columns", 2)
            put("spacing", "sm")
            putJsonArray("children") {
                add(buildJsonObject {
                    put("id", "m_queue")
                    put("component", "StatMetric")
                    put("value", context.queue.size.toString())
                    put("label", strings.djQueueTitle)
                    put("progress", (context.queue.size / 20f).coerceIn(0.08f, 1f))
                    put("tone", "primary")
                })
                add(buildJsonObject {
                    put("id", "m_candidates")
                    put("component", "StatMetric")
                    put("value", tracks.size.toString())
                    put("label", strings.djSynthRecommendedTitle)
                    put("progress", (tracks.size / 6f).coerceIn(0.08f, 1f))
                    put("tone", "tertiary")
                })
            }
        })
        if (tracks.isNotEmpty()) {
            add(buildJsonObject {
                put("id", "ins_tracks")
                put("component", "TrackList")
                put("title", strings.djSynthRecommendedTitle)
                put("showBatchActions", true)
                put("playAllLabel", strings.djPlayAll)
                put("enqueueAllLabel", strings.djEnqueueAll)
                putJsonArray("items") {
                    tracks.forEach { add(it.toJson()) }
                }
            })
        }
        add(buildJsonObject {
            put("id", "ins_open_page")
            put("component", "Button")
            put("label", strings.djOpenInsightsPage)
            put("icon", "insights")
            put("variant", "tonal")
            put("fullWidth", true)
            putJsonObject("action") {
                putJsonObject("event") {
                    put("name", "open_route")
                    putJsonObject("context") { put("route", "insights") }
                }
            }
        })
    }

    private fun buildLocalRecommendationChildren(
        context: A2uiAgentContext,
        tracks: List<A2uiTrackRef>,
        usedSearch: Boolean,
        strings: AiStrings,
    ): JsonArray = buildJsonArray {
        add(buildJsonObject {
            put("id", "synth_hero")
            put("component", "HeroBanner")
            put("eyebrow", strings.djAiSectionTitle)
            put("title", strings.djSynthTitle(context.prompt))
            put("subtitle", if (usedSearch) strings.djSynthSearchedIntro else strings.djSynthContextIntro)
            context.nowPlaying?.coverUrl?.let { put("imageUrl", it) }
            put("shapePreset", "cookie")
            put("tone", "primary")
        })

        context.nowPlaying?.let { now ->
            add(buildJsonObject {
                put("id", "synth_now")
                put("component", "TrackItem")
                put("mediaId", now.mediaId)
                put("title", now.title)
                put("artist", now.artist)
                now.album?.let { put("album", it) }
                now.coverUrl?.let { put("coverUrl", it) }
                put("durationMs", now.durationMs)
                put("badge", strings.djSynthNowTitle)
                put("compact", true)
            })
        }

        if (tracks.isNotEmpty()) {
            add(buildJsonObject {
                put("id", "synth_tracks")
                put("component", "TrackList")
                put("title", strings.djSynthRecommendedTitle)
                put("showBatchActions", true)
                put("playAllLabel", strings.djPlayAll)
                put("enqueueAllLabel", strings.djEnqueueAll)
                putJsonArray("items") {
                    tracks.forEach { add(it.toJson()) }
                }
            })
        } else {
            add(buildJsonObject {
                put("id", "synth_empty")
                put("component", "Callout")
                put("title", strings.djSynthRecommendedTitle)
                put("body", strings.djSynthEmptyTracks)
                put("icon", "search")
                put("tone", "secondary")
            })
            add(buildJsonObject {
                put("id", "synth_search_btn")
                put("component", "Button")
                put("label", strings.djSynthSearchAction)
                put("icon", "search")
                put("variant", "filled")
                put("fullWidth", true)
                putJsonObject("action") {
                    putJsonObject("event") {
                        put("name", "search_similar")
                        putJsonObject("context") { put("query", context.prompt) }
                    }
                }
            })
        }
    }

    private fun promptChip(
        label: String,
        prompt: String,
        icon: String,
        scene: A2uiScene,
    ): JsonObject = buildJsonObject {
        put("label", label)
        put("prompt", prompt)
        put("icon", icon)
        put("scene", scene.wireValue)
    }

    private fun eqCard(
        id: String,
        preset: String,
        title: String,
        subtitle: String,
    ): JsonObject = buildJsonObject {
        put("id", id)
        put("component", "EqPresetCard")
        put("preset", preset)
        put("title", title)
        put("subtitle", subtitle)
        eqPresetGains(preset)?.let { gains ->
            putJsonArray("gains") { gains.forEach { add(it) } }
        }
    }

    private fun envelopeMessages(
        surfaceId: String,
        scene: A2uiScene,
        rootChildren: JsonArray,
        initialData: Map<String, Any?> = emptyMap(),
    ): List<String> {
        val create = buildJsonObject {
            put("version", A2UI_M3E_PROTOCOL_VERSION)
            putJsonObject("createSurface") {
                put("surfaceId", surfaceId)
                put("catalogId", A2UI_M3E_CATALOG_ID)
                put("scene", scene.wireValue)
                put("rootId", "root")
            }
        }.toString()
        val update = buildJsonObject {
            put("version", A2UI_M3E_PROTOCOL_VERSION)
            putJsonObject("updateComponents") {
                put("surfaceId", surfaceId)
                putJsonObject("root") {
                    put("id", "root")
                    put("component", "Column")
                    put("spacing", "md")
                    put("children", rootChildren)
                }
            }
        }.toString()
        if (initialData.isEmpty()) return listOf(create, update)
        val dataUpdate = buildJsonObject {
            put("version", A2UI_M3E_PROTOCOL_VERSION)
            putJsonObject("updateDataModel") {
                put("surfaceId", surfaceId)
                put("path", "/")
                putJsonObject("value") {
                    initialData.forEach { (k, v) ->
                        when (v) {
                            is String -> put(k, v)
                            is Boolean -> put(k, v)
                            is Number -> put(k, v)
                        }
                    }
                }
            }
        }.toString()
        return listOf(create, dataUpdate, update)
    }
}

private fun formatDuration(durationMs: Long): String {
    if (durationMs <= 0L) return ""
    val totalSeconds = durationMs / 1_000
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return "$minutes:${seconds.toString().padStart(2, '0')}"
}
