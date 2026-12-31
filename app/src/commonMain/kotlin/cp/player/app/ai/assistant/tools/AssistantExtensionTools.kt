package cp.player.app.ai.assistant.tools

import cp.player.app.ai.assistant.AssistantSkillManager
import cp.player.core.ai.*
import kotlinx.serialization.json.*

/** 技能加载与 JS 沙箱扩展工具包（按需加载，不增加无关会话的首屏底座税）。 */
internal fun buildSkillTools(
    skillManager: AssistantSkillManager,
    onSkillLoaded: (skillId: String) -> Unit,
): List<RichAgentTool> = listOf(
    assistantTool(
        name = "load_skill",
        description = "按需加载本地 SKILL.md 技能指令与附带资源清单。",
        parameters = toolSchema(required = listOf("id")) {
            strProp("id", "技能 id 或名称")
        },
        category = ToolCategory.SKILL,
        riskLevel = ToolRiskLevel.READ,
        displayLabel = "加载技能",
    ) { args ->
        val id = args.str("id")
        val loaded = skillManager.loadSkillBody(id)
            ?: return@assistantTool errJson("未找到技能：$id。可用：${skillManager.listSkills().joinToString(", ") { it.id }}")
        val (manifest, body) = loaded
        onSkillLoaded(manifest.id)
        AgentToolOutput(
            content = body,
            summary = "已加载技能：${manifest.name}",
        )
    },

    assistantTool(
        name = "read_skill_resource",
        description = "读取已安装技能目录下的参考文档或脚本（如 references/guide.md）。",
        parameters = toolSchema(required = listOf("id", "path")) {
            strProp("id", "技能 id")
            strProp("path", "技能目录内相对路径")
        },
        category = ToolCategory.SKILL,
        riskLevel = ToolRiskLevel.READ,
        displayLabel = "读取技能资料",
    ) { args ->
        val id = args.str("id")
        val rel = args.str("path")
        skillManager.readSkillResource(id, rel).fold(
            onSuccess = { AgentToolOutput(content = it, summary = "已读取 $id/$rel") },
            onFailure = { errJson(it.message ?: "读取失败") },
        )
    },
)

/** JS 沙箱脚本执行工具（独立 QuickJS 实例，纯计算无副作用，严格内存与超时限额）。 */
internal fun buildScriptTools(
    timeoutSecProvider: () -> Int,
): List<RichAgentTool> = listOf(
    assistantTool(
        name = "run_js",
        description = "在隔离 QuickJS 沙箱中执行 JavaScript 计算/JSON 处理/转换/解析。通过 `ctx.input` 读取入参，`return` 返回结果，`console.log` 记录调试信息（无文件/网络/JVM 权限）。",
        parameters = toolSchema(required = listOf("code")) {
            strProp("code", "JS 函数体代码，使用 return 返回结果")
            strProp("input_json", "可选 JSON 字符串，注入到 ctx.input")
            intProp("timeout_sec", "可选超时秒数（1..15）")
        },
        category = ToolCategory.SCRIPT,
        riskLevel = ToolRiskLevel.SAFE_WRITE,
        displayLabel = "运行 JS 沙箱",
    ) { args ->
        if (!AssistantJsSandbox.isAvailable) {
            return@assistantTool errJson("当前运行环境不支持 QuickJS 沙箱")
        }
        val code = args.str("code")
        val inputJson = args.str("input_json").ifBlank { "null" }
        val timeout = args.int("timeout_sec", timeoutSecProvider()).coerceIn(1, 15)
        val res = AssistantJsSandbox.evaluate(code = code, inputJson = inputJson, timeoutSec = timeout)
        if (!res.ok) {
            return@assistantTool AgentToolOutput(
                content = buildJsonObject {
                    put("error", res.error ?: "JS 执行失败")
                    if (res.logs.isNotEmpty()) putJsonArray("logs") { res.logs.forEach { add(it) } }
                }.toString(),
                isError = true,
                summary = "JS 出错：${res.error?.take(40).orEmpty()}",
            )
        }
        val out = buildString {
            if (res.logs.isNotEmpty()) {
                appendLine("[console]")
                res.logs.forEach { appendLine(it) }
            }
            if (res.output.isNotBlank()) {
                if (isNotEmpty()) appendLine("[result]")
                append(res.output)
            } else if (isEmpty()) {
                append("(undefined)")
            }
        }
        AgentToolOutput(
            content = out,
            summary = "JS 完成 · ${res.elapsedMs}ms",
        )
    },
)

/** 将单个远端 MCP 工具包装为统一 `RichAgentTool`，遵守信任只读 Hint 或默认 MUTATION 审批。 */
internal class AssistantMcpRemoteTool(
    private val pool: McpClientPool,
    private val server: McpServerConfig,
    private val def: McpToolDefinition,
) : RichAgentTool {
    override val spec: AiToolSpec = AiToolSpec(
        name = pool.namespacedToolName(server, def.name),
        description = "[MCP:${server.name}] ${def.description.ifBlank { def.name }}",
        parameters = def.inputSchema.ifEmpty {
            buildJsonObject {
                put("type", "object")
                put("properties", buildJsonObject {})
            }
        },
    )
    override val category: ToolCategory = ToolCategory.MCP
    override val riskLevel: ToolRiskLevel =
        if (server.trustReadOnlyHint && def.readOnlyHint) ToolRiskLevel.READ else ToolRiskLevel.MUTATION
    override val displayLabel: String = "${server.name} · ${def.name}"

    override fun describeApproval(args: JsonObject): String =
        "调用外部 MCP 服务「${server.name}」的工具 `${def.name}`"

    override suspend fun execute(args: JsonObject): AgentToolOutput =
        pool.callTool(server, def.name, args).fold(
            onSuccess = { res ->
                AgentToolOutput(
                    content = res.content.ifBlank { "(empty)" },
                    isError = res.isError,
                    summary = if (res.isError) "MCP 返回错误" else "${server.name} 返回结果",
                )
            },
            onFailure = { err ->
                AgentToolOutput(
                    content = buildJsonObject { put("error", err.message ?: "MCP 调用失败") }.toString(),
                    isError = true,
                    summary = "MCP 调用失败",
                )
            },
        )
}
