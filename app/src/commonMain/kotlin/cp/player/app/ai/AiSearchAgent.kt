package cp.player.app.ai

import cp.player.core.ai.AiAgentMessage
import cp.player.core.ai.AiAgentTurnProtocol
import cp.player.core.ai.AiConfig
import cp.player.core.ai.AiConfigManager
import cp.player.core.ai.AiFeatureId
import cp.player.core.ai.AiToolCall
import cp.player.core.ai.AiToolResult
import cp.player.core.music.PlaylistSummary
import cp.player.core.util.PlatformDispatchers
import cp.player.core.util.currentTimeMillis
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * 进阶 AI 找歌微型 Agent：
 * - 统一 [ToolRegistry]：进程内曲库工具（个人库/向量/在线搜索/歌手/专辑/相似/曲风/硬排除）+ 可选外部 MCP HTTP 工具（如 Web 搜索）；
 * - 协议优先走原生 `tool_calls`（支持 OpenAI Responses API → Chat Completions 自动回退，以及 Gemini 原生）；
 * - 若供应商不支持原生 `tools`，自动无缝降级为 JSON 动作协议；
 * - 强制 `mediaId` 白名单防幻觉，超时/出错自动用候选池做 [AiSearchScoring] 兜底排序。
 */
class AiSearchAgent(
    private val searchEngine: AiSearchEngine = AiSearchEngine.shared,
) {
    companion object {
        val shared: AiSearchAgent by lazy { AiSearchAgent() }

        private const val MAX_STEPS = 4
        private const val MAX_TOOL_CALLS = 12
        private const val MAX_CALLS_PER_STEP = 4
        private const val TOTAL_TIMEOUT_MS = 45_000L
        private const val TURN_TIMEOUT_MS = 18_000L
        private const val MAX_MCP_TOOLS = 10

        private val json = Json {
            ignoreUnknownKeys = true
            isLenient = true
        }

        private val SYSTEM_PROMPT = """
你是 CPPlayer 的进阶 AI 找歌 Agent。你可以多轮并行调用工具来规划搜索、排除不符合要求的歌曲、深入相似曲目/歌手/专辑，最终挑选真实可播放的歌曲。

节奏与预算（共 $MAX_STEPS 步，每步最多并行 $MAX_CALLS_PER_STEP 个工具）：
- 第 1 步：并行启动核心检索（如 2-3 个不同关键词的 `search_online` + `search_library`）；若用户明确有否定条件（如“不要说唱”“不要live/翻唱”“不要某个歌手”），可在第 1~2 步尽早调用 `exclude_candidates` 硬排除。
- 第 2~3 步：按缺口补搜、`get_artist_top_songs` / `get_album_detail` / 相似曲目深挖，或继续 `exclude_candidates` 清洗候选。候选质量与数量已足够时可提前收口，不必凑满 $MAX_STEPS 步。
- 最后一步（第 $MAX_STEPS/$MAX_STEPS 步）：**必须**调用 `finish_search` 提交精选列表（通常 8~24 首）与一句简短中文说明，不要再单独调用 `exclude_candidates` 或其他检索工具；如仍有不合规曲目，直接在 `finish_search` 中剔除。

硬性规则：
1. 若用户描述包含否定条件，优先通过 `exclude_candidates` 硬排除；但到了最后一步以 `finish_search` 收口为最高优先级。
2. 复杂的复合需求应并行调用多个工具以提高效率和覆盖面。
3. 若挂载了 `mcp_*` 外部工具（例如 Web 搜索），只在曲库元数据不足（电影/综艺插曲、歌词出处、冷门流派代表作等）时调用它查线索；拿到歌名/歌手线索后**必须**再调 `search_online` 回填为曲库内的可播放曲目。
4. **真实性红线**：`finish_search` 里的 `mediaId` 必须严格来自之前工具返回结果，绝不能编造。
5. `summary` 用简洁自然的中文告诉用户本次筛选思路、已排除条件（如有）或外部线索未收录提示，不要暴露工具名或 `mediaId`。
""".trimIndent()
    }

    suspend fun search(
        query: String,
        playlists: List<PlaylistSummary>,
        config: AiConfig = AiConfigManager.instance.currentConfig,
        includeOnline: Boolean = true,
        history: List<AiSearchTurn> = emptyList(),
        onProgress: ((AiSearchAgentProgress) -> Unit)? = null,
    ): AiSearchResult {
        val cleanQuery = query.trim()
        if (cleanQuery.isEmpty()) return AiSearchResult(query = query)

        val llmReady = config.isFeatureReady(AiFeatureId.AI_SEARCH)
        if (!llmReady) {
            return searchEngine.search(cleanQuery, playlists, config, includeOnline, history)
        }

        val excludedPreviousIds = if (history.isNotEmpty() && containsFreshBatchCue(cleanQuery)) {
            history.flatMapTo(LinkedHashSet()) { it.hitTrackIds }
        } else {
            emptySet()
        }

        return withContext(PlatformDispatchers.IO) {
            val workspace = AiSearchAgentWorkspace(
                query = cleanQuery,
                playlists = playlists,
                config = config,
                includeOnline = includeOnline,
                initialExcludedTrackIds = excludedPreviousIds,
            )
            var usedProtocol: AiAgentTurnProtocol? = null
            var usedJsonFallback = false

            val registry = ToolRegistry()
            buildBuiltInSearchTools(workspace, searchEngine = searchEngine).forEach(registry::register)

            // 可选挂载外部 MCP Streamable HTTP 工具（例如 Web 搜索）
            if (config.hasAiSearchMcpConfig()) {
                onProgress?.invoke(AiSearchAgentProgress(0, MAX_STEPS, "正在连接外部 MCP 工具…"))
                val mcpClient = AiConfigManager.instance.createAiSearchMcpClient(config)
                if (mcpClient != null) {
                    val mcpTools = runCatching { mcpClient.listTools().getOrNull() }.getOrNull().orEmpty()
                    mcpTools.take(MAX_MCP_TOOLS).forEach { def ->
                        registry.register(McpRemoteTool(mcpClient, def))
                    }
                }
            }

            val messages = ArrayList<AiAgentMessage>()
            messages += AiAgentMessage.User(buildInitialUserPrompt(cleanQuery, history, registry.names()))

            var totalCalls = 0
            val modelOverride = config.effectiveModelFor(AiFeatureId.AI_SEARCH)

            withTimeoutOrNull(TOTAL_TIMEOUT_MS) {
                for (step in 1..MAX_STEPS) {
                    onProgress?.invoke(
                        AiSearchAgentProgress(
                            step = step,
                            maxSteps = MAX_STEPS,
                            message = if (step == 1) "正在规划搜索策略…" else "第 $step 步：分析候选并继续筛选…",
                            toolNames = workspace.toolsUsedSnapshot(),
                        ),
                    )

                    val stepSystemPrompt = buildStepSystemPrompt(step, workspace.candidateCount())
                    val turn = if (!usedJsonFallback) {
                        val nativeResult = AiConfigManager.instance.requestAgentTurn(
                            systemPrompt = stepSystemPrompt,
                            messages = messages,
                            tools = registry.specs(),
                            modelOverride = modelOverride,
                            temperatureOverride = 0.2f,
                            timeoutMs = TURN_TIMEOUT_MS,
                            debugFeature = "AI 搜索 Agent 第 $step 步",
                            config = config,
                        )
                        if (nativeResult.isSuccess) {
                            nativeResult.getOrThrow().also { usedProtocol = it.protocol }
                        } else {
                            // 任意工具调用协议失败（如中转站不支持 tools 字段），无感降级 JSON 动作协议
                            usedJsonFallback = true
                            requestJsonActionTurn(messages, registry, modelOverride, config, step, stepSystemPrompt)
                                ?.also { usedProtocol = AiAgentTurnProtocol.JSON_FALLBACK }
                        }
                    } else {
                        requestJsonActionTurn(messages, registry, modelOverride, config, step, stepSystemPrompt)
                            ?.also { usedProtocol = AiAgentTurnProtocol.JSON_FALLBACK }
                    } ?: break

                    val calls = turn.toolCalls.take(MAX_CALLS_PER_STEP)
                    if (calls.isEmpty()) {
                        if (turn.text.isNotBlank() && workspace.finalSummary.isNullOrBlank()) {
                            workspace.finalSummary = turn.text.take(180)
                        }
                        break
                    }

                    messages += AiAgentMessage.Assistant(text = turn.text, toolCalls = calls)

                    val stepCallLabels = calls.map { it.name }.distinct()
                    onProgress?.invoke(
                        AiSearchAgentProgress(
                            step = step,
                            maxSteps = MAX_STEPS,
                            message = "正在执行工具：${stepCallLabels.joinToString("、")}",
                            toolNames = (workspace.toolsUsedSnapshot() + stepCallLabels).distinct(),
                        ),
                    )

                    val remainingBudget = (MAX_TOOL_CALLS - totalCalls).coerceAtLeast(0)
                    val executable = calls.take(remainingBudget)
                    totalCalls += executable.size

                    val toolResults = coroutineScope {
                        executable.map { call ->
                            async {
                                workspace.recordToolUsed(call.name)
                                val tool = registry.get(call.name)
                                val output = if (tool == null) {
                                    "{\"error\":\"未知工具: ${call.name}\"}"
                                } else {
                                    val argsObj = parseArgsObject(call.argumentsJson)
                                    runCatching { tool.execute(argsObj) }.getOrElse { err ->
                                        if (err is CancellationException) throw err
                                        "{\"error\":\"${(err.message ?: "工具执行失败").replace("\"", "'")}\"}"
                                    }
                                }
                                AiToolResult(callId = call.id, name = call.name, content = output)
                            }
                        }.map { it.await() }
                    }

                    messages += AiAgentMessage.Tool(toolResults)
                    if (workspace.finishedSelection != null) break
                    if (totalCalls >= MAX_TOOL_CALLS) break
                }
            }

            buildFinalResult(workspace, config, usedProtocol)
        }
    }

    private suspend fun requestJsonActionTurn(
        messages: List<AiAgentMessage>,
        registry: ToolRegistry,
        modelOverride: String,
        config: AiConfig,
        step: Int,
        systemPrompt: String,
    ): cp.player.core.ai.AiAgentTurnResponse? {
        val toolDocs = registry.specs().joinToString("\n") { spec ->
            "- ${spec.name}: ${spec.description} 参数=${spec.parameters}"
        }
        val transcript = messages.joinToString("\n\n") { msg ->
            when (msg) {
                is AiAgentMessage.User -> "[用户]\n${msg.text}"
                is AiAgentMessage.Assistant -> "[助手]\n${msg.text}\ncalls=${msg.toolCalls.map { "${it.name}(${it.argumentsJson})" }}"
                is AiAgentMessage.Tool -> "[工具结果]\n${msg.results.joinToString("\n") { "${it.name}: ${it.content}" }}"
            }
        }
        val prompt = """
可用工具：
$toolDocs

对话记录：
$transcript

请只输出严格 JSON（不要 markdown 代码围栏）：
{"thought":"简短思考","tool_calls":[{"name":"工具名","arguments":{}}]}
""".trimIndent()
        val raw = AiConfigManager.instance.requestTextChat(
            prompt = prompt,
            systemPrompt = systemPrompt,
            modelOverride = modelOverride,
            temperatureOverride = 0.2f,
            jsonMode = true,
            timeoutMs = TURN_TIMEOUT_MS,
            debugFeature = "AI 搜索 Agent(JSON 回退) 第 $step 步",
            config = config,
        ).getOrNull()?.trim().orEmpty()
        if (raw.isEmpty()) return null
        val cleaned = AiSearchIntentParser.extractJsonObject(AiConfigManager.stripThinkingTags(raw)) ?: return null
        val obj = runCatching { json.parseToJsonElement(cleaned).jsonObject }.getOrNull() ?: return null
        val thought = obj["thought"]?.jsonPrimitive?.contentOrNull.orEmpty()
        val calls = obj["tool_calls"]?.jsonArray.orEmpty().mapIndexedNotNull { idx, el ->
            val item = el as? JsonObject ?: return@mapIndexedNotNull null
            val name = item["name"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
            if (name.isEmpty()) return@mapIndexedNotNull null
            val argsJson = item["arguments"]?.toString() ?: "{}"
            AiToolCall(id = "json_call_${step}_$idx", name = name, argumentsJson = argsJson)
        }
        return cp.player.core.ai.AiAgentTurnResponse(
            text = thought,
            toolCalls = calls,
            protocol = AiAgentTurnProtocol.JSON_FALLBACK,
            rawResponse = raw,
        )
    }

    private suspend fun buildFinalResult(
        workspace: AiSearchAgentWorkspace,
        config: AiConfig,
        protocol: AiAgentTurnProtocol?,
    ): AiSearchResult {
        val picked = workspace.finishedSelection
        val intent = workspace.buildIntentSnapshot()
        val hits: List<AiSearchHit> = if (!picked.isNullOrEmpty()) {
            picked.mapNotNull { (mediaId, reason) ->
                val candidate = workspace.candidateById(mediaId) ?: return@mapNotNull null
                if (candidate.excluded) return@mapNotNull null
                val extraKeywords = candidate.matchedKeywords.toMutableList()
                if (reason.isNotBlank() && reason !in extraKeywords) extraKeywords += reason
                AiSearchHit(
                    track = candidate.track,
                    source = candidate.source,
                    sourceDetail = candidate.detail,
                    score = candidate.lexicalScore.takeIf { it > 0.0 } ?: 10.0,
                    matchedTags = candidate.matchedTags.toList(),
                    matchedArtists = candidate.matchedArtists.toList(),
                    matchedStyles = candidate.matchedStyles.toList(),
                    matchedMoods = candidate.matchedMoods.toList(),
                    matchedKeywords = extraKeywords,
                    semanticSimilarity = candidate.semanticSim.takeIf { it > 0.0 },
                )
            }
        } else {
            val candidates = workspace.snapshotCandidates()
            if (candidates.isEmpty()) {
                return searchEngine.search(
                    query = workspace.query,
                    playlists = workspace.playlists,
                    config = config,
                    includeOnline = workspace.includeOnline,
                )
            }
            AiSearchScoring.scoreLexically(candidates, intent, emptyList(), workspace.query)
            AiSearchScoring.rankHits(candidates, workspace.usedEmbedding, workspace.excludedTrackIds)
        }

        return AiSearchResult(
            query = workspace.query,
            hits = hits,
            intent = intent,
            usedLlm = true,
            usedEmbedding = workspace.usedEmbedding,
            llmConfigured = true,
            embeddingConfigured = config.isFeatureEnabled(AiFeatureId.AI_SEARCH) && config.hasEmbeddingConfig(),
            candidateCount = workspace.candidateCount(),
            searchedAtMs = currentTimeMillis(),
            usedAgent = true,
            agentProtocol = protocol?.label,
            agentSummary = workspace.finalSummary,
            agentToolsUsed = workspace.toolsUsedSnapshot(),
        )
    }

    private fun buildStepSystemPrompt(step: Int, candidateCount: Int): String = buildString {
        append(SYSTEM_PROMPT)
        appendLine()
        appendLine()
        appendLine("[当前进度] 第 $step / $MAX_STEPS 步，当前候选池共 $candidateCount 首。")
        when {
            step >= MAX_STEPS -> append(
                "[收口指令] 这是最后一步，请立即调用 `finish_search` 提交精选列表（通常 8~24 首）与简短中文说明；禁止再调用 `exclude_candidates` 或其他检索工具，未排除的不合规曲目直接在 `finish_search` 中剔除。",
            )
            step == MAX_STEPS - 1 -> append(
                "提示：仅剩最后 1 步用于收口。如候选已足够可直接调用 `finish_search`；如需补搜或 `exclude_candidates`，请在本步一并并行完成。",
            )
        }
    }

    private fun buildInitialUserPrompt(
        query: String,
        history: List<AiSearchTurn>,
        toolNames: List<String>,
    ): String = buildString {
        if (history.isNotEmpty()) {
            appendLine("历史追问上下文：")
            history.takeLast(3).forEachIndexed { idx, turn ->
                appendLine("${idx + 1}. ${turn.query} (曾命中: ${turn.hitSummary.take(4).joinToString("、")})")
            }
            appendLine()
        }
        appendLine("当前找歌需求：$query")
        val hasMcp = toolNames.any { it.startsWith("mcp_") }
        if (hasMcp) {
            appendLine("提示：已挂载外部 MCP 工具（${toolNames.filter { it.startsWith("mcp_") }.joinToString(", ")}），仅在曲库元数据不足时调用它查线索，拿到歌名/歌手后再调 search_online 回填。")
        }
    }

    private fun parseArgsObject(raw: String): JsonObject =
        runCatching { json.parseToJsonElement(raw.ifBlank { "{}" }).jsonObject }
            .getOrElse { JsonObject(emptyMap()) }

    private fun containsFreshBatchCue(query: String): Boolean {
        val lower = query.lowercase()
        return listOf("换一批", "换几首", "再来一批", "换点别的", "different", "another batch").any { lower.contains(it) }
    }
}
