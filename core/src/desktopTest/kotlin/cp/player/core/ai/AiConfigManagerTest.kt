package cp.player.core.ai

import cp.player.core.util.SettingsStorage
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AiConfigManagerTest {

    private class InMemorySettingsStorage : SettingsStorage {
        private val map = mutableMapOf<String, String>()
        override fun getString(key: String, default: String?): String? = map[key] ?: default
        override fun putString(key: String, value: String?) {
            if (value == null) map.remove(key) else map[key] = value
        }
        override fun remove(key: String) { map.remove(key) }
        override fun contains(key: String): Boolean = map.containsKey(key)
        override fun clear() { map.clear() }
    }

    @Test
    fun testMaskedApiKey() {
        val emptyConfig = AiConfig(apiKey = "")
        assertEquals("", emptyConfig.maskedApiKey())

        val shortConfig = AiConfig(apiKey = "1234567")
        assertEquals("****", shortConfig.maskedApiKey())

        val normalConfig = AiConfig(apiKey = "sk-proj-1234567890abcdef")
        val masked = normalConfig.maskedApiKey()
        assertTrue(masked.startsWith("sk-"))
        assertTrue(masked.endsWith("cdef"))
        assertTrue(masked.contains("****"))
        assertFalse(masked.contains("1234567890"))
    }

    @Test
    fun testNormalizedBaseUri() {
        val configWithSlash = AiConfig(baseUri = "https://api.deepseek.com/v1///")
        assertEquals("https://api.deepseek.com/v1", configWithSlash.normalizedBaseUri())

        val configClean = AiConfig(baseUri = "http://localhost:11434/v1")
        assertEquals("http://localhost:11434/v1", configClean.normalizedBaseUri())
    }

    @Test
    fun testPresetModelsIntegrity() {
        for (provider in AiProviderType.entries) {
            assertTrue(provider.presetModels.isNotEmpty(), "Provider ${provider.name} 必须包含预设模型列表")
            assertTrue(provider.presetModels.contains(provider.defaultModel), "Provider ${provider.name} 的预设列表中必须包含 defaultModel")
        }
    }

    @Test
    fun testProviderPresetSwitching() {
        val storage = InMemorySettingsStorage()
        val manager = AiConfigManager(storage = storage)

        manager.selectProviderPreset(AiProviderType.DEEPSEEK)
        val deepseekConfig = manager.currentConfig
        assertEquals(AiProviderType.DEEPSEEK, deepseekConfig.provider)
        assertEquals("https://api.deepseek.com/v1", deepseekConfig.baseUri)
        assertEquals("deepseek-chat", deepseekConfig.model)

        manager.selectProviderPreset(AiProviderType.GEMINI)
        val geminiConfig = manager.currentConfig
        assertEquals(AiProviderType.GEMINI, geminiConfig.provider)
        assertEquals("gemini-1.5-flash", geminiConfig.model)
    }

    @Test
    fun testFetchAvailableModelsFallback() = runTest {
        val storage = InMemorySettingsStorage()
        val manager = AiConfigManager(storage = storage)

        // 未配置真实端点时，获取模型应优雅回退至当前 provider 的 presetModels
        val result = manager.fetchAvailableModels()
        assertTrue(result.isSuccess)
        val models = result.getOrThrow()
        assertTrue(models.isNotEmpty())
        assertEquals(manager.currentConfig.provider.presetModels, models)
    }

    @Test
    fun testGenerationTestWithoutKeyFailsInsteadOfSimulating() = runTest {
        val storage = InMemorySettingsStorage()
        val manager = AiConfigManager(storage = storage)

        val config = AiConfig(
            apiKey = "",
            offlineSimulation = true,
            model = "deepseek-chat",
        )

        val result = manager.runGenerationTest(
            prompt = "夜间沉浸音乐风格测试",
            config = config,
        )

        assertTrue(result.isFailure)
    }

    @Test
    fun testCentralizedFeatureSwitchesAndModelOverride() {
        val storage = InMemorySettingsStorage()
        val manager = AiConfigManager(storage = storage)

        // 默认情况下：中心总开关开，逐字对齐默认关，凭证未配置
        assertFalse(manager.currentConfig.karaokeAlignmentEnabled)
        assertEquals(AiFeatureStatus.DISABLED_BY_FEATURE, manager.currentConfig.featureStatus(AiFeatureId.KARAOKE_ALIGNMENT))

        // 开启逐字对齐，但尚未填写 API Key -> NOT_CONFIGURED
        manager.setFeatureEnabled(AiFeatureId.KARAOKE_ALIGNMENT, true)
        assertTrue(manager.currentConfig.karaokeAlignmentEnabled)
        assertEquals(AiFeatureStatus.NOT_CONFIGURED, manager.currentConfig.featureStatus(AiFeatureId.KARAOKE_ALIGNMENT))

        // 填入集中式凭证后 -> READY，且未填专用模型时复用全局模型
        manager.selectProviderPreset(AiProviderType.GEMINI)
        manager.updateConfig(manager.currentConfig.copy(apiKey = "AIzaTestKey12345"))
        assertEquals(AiFeatureStatus.READY, manager.currentConfig.featureStatus(AiFeatureId.KARAOKE_ALIGNMENT))
        assertEquals("gemini-1.5-flash", manager.currentConfig.effectiveModelFor(AiFeatureId.KARAOKE_ALIGNMENT))

        // 单独指定多模态模型覆写 -> 仅影响对应功能，不影响全局主模型
        manager.updateConfig(manager.currentConfig.copy(karaokeAlignmentModel = "gemini-2.5-flash"))
        assertEquals("gemini-2.5-flash", manager.currentConfig.effectiveModelFor(AiFeatureId.KARAOKE_ALIGNMENT))
        assertEquals("gemini-1.5-flash", manager.currentConfig.effectiveModelFor(AiFeatureId.A2UI_DJ_DESK))

        // 持久化重载验证
        val reloaded = AiConfigManager(storage = storage)
        assertTrue(reloaded.currentConfig.karaokeAlignmentEnabled)
        assertEquals("gemini-2.5-flash", reloaded.currentConfig.karaokeAlignmentModel)

        // 关闭中心总开关 -> 所有 AI 功能统一暂停
        reloaded.updateConfig(reloaded.currentConfig.copy(enabled = false))
        assertFalse(reloaded.currentConfig.isFeatureEnabled(AiFeatureId.KARAOKE_ALIGNMENT))
        assertFalse(reloaded.currentConfig.isFeatureEnabled(AiFeatureId.A2UI_DJ_DESK))
        assertEquals(AiFeatureStatus.DISABLED_BY_MASTER, reloaded.currentConfig.featureStatus(AiFeatureId.KARAOKE_ALIGNMENT))
    }

    @Test
    fun testQueueContinueConfigAndPersistence() {
        val storage = InMemorySettingsStorage()
        val manager = AiConfigManager(storage = storage)

        assertTrue(manager.currentConfig.queueContinueEnabled)
        assertFalse(manager.currentConfig.queueContinueAuto)
        assertEquals("", manager.currentConfig.queueContinueModel)
        assertEquals(AiFeatureStatus.NOT_CONFIGURED, manager.currentConfig.featureStatus(AiFeatureId.QUEUE_CONTINUE))

        manager.selectProviderPreset(AiProviderType.OPENAI)
        manager.updateConfig(
            manager.currentConfig.copy(
                apiKey = "sk-test-12345678",
                queueContinueAuto = true,
                queueContinueModel = "gpt-4o",
            ),
        )
        assertEquals(AiFeatureStatus.READY, manager.currentConfig.featureStatus(AiFeatureId.QUEUE_CONTINUE))
        assertEquals("gpt-4o", manager.currentConfig.effectiveModelFor(AiFeatureId.QUEUE_CONTINUE))

        val reloaded = AiConfigManager(storage = storage)
        assertTrue(reloaded.currentConfig.queueContinueEnabled)
        assertTrue(reloaded.currentConfig.queueContinueAuto)
        assertEquals("gpt-4o", reloaded.currentConfig.queueContinueModel)

        reloaded.setFeatureEnabled(AiFeatureId.QUEUE_CONTINUE, false)
        assertFalse(reloaded.currentConfig.isFeatureEnabled(AiFeatureId.QUEUE_CONTINUE))
        assertEquals(AiFeatureStatus.DISABLED_BY_FEATURE, reloaded.currentConfig.featureStatus(AiFeatureId.QUEUE_CONTINUE))
    }

    @Test
    fun testMultimodalAudioPayloadBuilders() {
        val manager = AiConfigManager(storage = InMemorySettingsStorage())

        val openAiPayload = manager.buildOpenAiMultimodalAudioPayload(
            model = "gpt-4o-audio-preview",
            prompt = "align lyrics",
            systemPrompt = "sys",
            audioBase64 = "AQID",
            audioFormat = "audio/mpeg",
            temperature = 0.1f,
            jsonMode = true,
        )
        assertEquals("gpt-4o-audio-preview", openAiPayload["model"].toString().trim('"'))
        assertTrue(openAiPayload.toString().contains("\"input_audio\""))
        assertTrue(openAiPayload.toString().contains("\"mp3\""))
        assertTrue(openAiPayload.toString().contains("\"json_object\""))

        val geminiNative = manager.buildGeminiNativeAudioPayload(
            prompt = "align lyrics",
            systemPrompt = "sys",
            audioBase64 = "AQID",
            mimeType = "audio/mpeg",
            temperature = 0.1f,
            jsonMode = true,
        )
        assertTrue(geminiNative.toString().contains("\"inline_data\""))
        assertTrue(geminiNative.toString().contains("\"application/json\""))

        assertTrue(manager.isNativeGeminiEndpoint(AiProviderType.GEMINI, "https://generativelanguage.googleapis.com/v1beta"))
        assertFalse(manager.isNativeGeminiEndpoint(AiProviderType.GEMINI, "https://generativelanguage.googleapis.com/v1beta/openai"))
    }

    @Test
    fun testDebugLoggingConfigAndRingBuffer() {
        AiDebugLog.clear()
        val storage = InMemorySettingsStorage()
        val manager = AiConfigManager(storage = storage)
        assertFalse(manager.currentConfig.debugLogging)

        manager.updateConfig(manager.currentConfig.copy(debugLogging = true))
        val reloaded = AiConfigManager(storage = storage)
        assertTrue(reloaded.currentConfig.debugLogging)

        AiDebugLog.record(
            feature = "测试",
            model = "gemini-2.5-flash",
            endpoint = "https://example.com",
            rawResponse = "{\"ok\":true}",
            success = true,
            elapsedMs = 42L,
        )
        assertEquals(1, AiDebugLog.entriesFlow.value.size)
        assertEquals("{\"ok\":true}", AiDebugLog.entriesFlow.value.first().rawResponse)
        AiDebugLog.clear()
    }

    @Test
    fun testLyricsTranslationConfigPersistenceAndFeatureStatus() {
        val storage = InMemorySettingsStorage()
        val manager = AiConfigManager(storage = storage)

        assertTrue(manager.currentConfig.lyricsTranslationEnabled)
        assertFalse(manager.currentConfig.lyricsTranslationAutoTranslate)
        assertEquals("auto", manager.currentConfig.lyricsTranslationTargetLanguage)
        assertEquals(AiFeatureStatus.NOT_CONFIGURED, manager.currentConfig.featureStatus(AiFeatureId.LYRICS_TRANSLATION))

        manager.selectProviderPreset(AiProviderType.DEEPSEEK)
        manager.updateConfig(
            manager.currentConfig.copy(
                apiKey = "sk-test-12345678",
                lyricsTranslationAutoTranslate = true,
                lyricsTranslationTargetLanguage = "en",
                lyricsTranslationModel = "deepseek-reasoner",
            ),
        )
        assertEquals(AiFeatureStatus.READY, manager.currentConfig.featureStatus(AiFeatureId.LYRICS_TRANSLATION))
        assertEquals("deepseek-reasoner", manager.currentConfig.effectiveModelFor(AiFeatureId.LYRICS_TRANSLATION))

        val reloaded = AiConfigManager(storage = storage)
        assertTrue(reloaded.currentConfig.lyricsTranslationAutoTranslate)
        assertEquals("en", reloaded.currentConfig.lyricsTranslationTargetLanguage)
        assertEquals("deepseek-reasoner", reloaded.currentConfig.lyricsTranslationModel)

        reloaded.setFeatureEnabled(AiFeatureId.LYRICS_TRANSLATION, false)
        assertFalse(reloaded.currentConfig.isFeatureEnabled(AiFeatureId.LYRICS_TRANSLATION))
        assertEquals(AiFeatureStatus.DISABLED_BY_FEATURE, reloaded.currentConfig.featureStatus(AiFeatureId.LYRICS_TRANSLATION))
    }

    @Test
    fun testSongProfilingDefaultOffAndPersistence() {
        val storage = InMemorySettingsStorage()
        val manager = AiConfigManager(storage = storage)

        assertFalse(manager.currentConfig.songProfilingEnabled)

        manager.updateConfig(manager.currentConfig.copy(songProfilingEnabled = true, embeddingDimensions = 512))
        val reloaded = AiConfigManager(storage = storage)
        assertTrue(reloaded.currentConfig.songProfilingEnabled)
        assertEquals(512, reloaded.currentConfig.embeddingDimensions)
    }

    @Test
    fun testStructuredSchemaAndReasoningModelPayloads() {
        val manager = AiConfigManager(storage = InMemorySettingsStorage())
        val schema = buildJsonObject {
            put("type", "object")
        }

        assertTrue(AiConfigManager.isReasoningModel("deepseek-reasoner"))
        assertTrue(AiConfigManager.isReasoningModel("o3-mini"))
        assertFalse(AiConfigManager.isReasoningModel("gpt-4o-mini"))
        assertFalse(AiConfigManager.isReasoningModel("gemini-2.5-flash"))

        val reasoningPayload = manager.buildOpenAiTextChatPayload(
            model = "deepseek-reasoner",
            prompt = "hi",
            systemPrompt = "sys",
            temperature = 0.7f,
            jsonMode = true,
            jsonSchema = schema,
            schemaName = "intent",
        )
        assertFalse(reasoningPayload.containsKey("temperature"), "Reasoning models should omit temperature")
        assertTrue(reasoningPayload.toString().contains("\"json_schema\""))

        val geminiPayload = manager.buildGeminiNativeTextChatPayload(
            prompt = "hi",
            systemPrompt = "sys",
            temperature = 0.2f,
            jsonMode = true,
            jsonSchema = schema,
            model = "gemini-2.5-flash",
        )
        assertTrue(geminiPayload.toString().contains("\"responseSchema\""))

        val cleaned = AiConfigManager.stripThinkingTags("<think>internal thought</think>\n{\"ok\":true}")
        assertEquals("{\"ok\":true}", cleaned)
    }

    @Test
    fun testAnnualInsightsConfigAndPersistence() {
        val storage = InMemorySettingsStorage()
        val manager = AiConfigManager(storage = storage)

        assertTrue(manager.currentConfig.annualInsightsEnabled)
        assertEquals("", manager.currentConfig.annualInsightsModel)
        assertEquals(AiFeatureStatus.NOT_CONFIGURED, manager.currentConfig.featureStatus(AiFeatureId.ANNUAL_INSIGHTS))

        manager.selectProviderPreset(AiProviderType.DEEPSEEK)
        manager.updateConfig(
            manager.currentConfig.copy(
                apiKey = "sk-annual-12345678",
                annualInsightsModel = "deepseek-chat",
            ),
        )
        assertEquals(AiFeatureStatus.READY, manager.currentConfig.featureStatus(AiFeatureId.ANNUAL_INSIGHTS))
        assertEquals("deepseek-chat", manager.currentConfig.effectiveModelFor(AiFeatureId.ANNUAL_INSIGHTS))

        val reloaded = AiConfigManager(storage = storage)
        assertTrue(reloaded.currentConfig.annualInsightsEnabled)
        assertEquals("deepseek-chat", reloaded.currentConfig.annualInsightsModel)

        reloaded.setFeatureEnabled(AiFeatureId.ANNUAL_INSIGHTS, false)
        assertFalse(reloaded.currentConfig.isFeatureEnabled(AiFeatureId.ANNUAL_INSIGHTS))
        assertEquals(AiFeatureStatus.DISABLED_BY_FEATURE, reloaded.currentConfig.featureStatus(AiFeatureId.ANNUAL_INSIGHTS))
    }

    @Test
    fun testClaudeProviderUrlNormalizationAndApiFormatPersistence() {
        val storage = InMemorySettingsStorage()
        val manager = AiConfigManager(storage = storage)

        manager.selectProviderPreset(AiProviderType.CLAUDE)
        assertEquals(AiProviderType.CLAUDE, manager.currentConfig.provider)
        assertEquals(AiApiFormat.AUTO, manager.currentConfig.apiFormat)
        assertEquals(AiApiFormat.ANTHROPIC, manager.currentConfig.effectiveApiFormat())
        assertTrue(manager.currentConfig.isClaudeNative())
        assertFalse(manager.currentConfig.isGeminiNative())

        // Anthropic URL 归一化：兼容有无 /v1、/anthropic 与 /v1/messages
        assertEquals("https://api.anthropic.com/v1/messages", anthropicMessagesUrl("https://api.anthropic.com"))
        assertEquals("https://api.anthropic.com/v1/messages", anthropicMessagesUrl("https://api.anthropic.com/v1"))
        assertEquals("https://api.anthropic.com/v1/messages", anthropicMessagesUrl("https://api.anthropic.com/v1/messages"))
        assertEquals("https://relay.example.com/anthropic/v1/messages", anthropicMessagesUrl("https://relay.example.com/anthropic"))
        assertEquals("https://relay.example.com/anthropic/v1/models", anthropicModelsUrl("https://relay.example.com/anthropic/v1"))

        // 自定义端点手动切换为 Anthropic Messages 协议并验证持久化
        manager.selectProviderPreset(AiProviderType.CUSTOM)
        manager.updateConfig(
            manager.currentConfig.copy(
                baseUri = "https://my-proxy.example.com",
                apiFormat = AiApiFormat.ANTHROPIC,
            ),
        )
        assertTrue(manager.currentConfig.isClaudeNative())

        val reloaded = AiConfigManager(storage = storage)
        assertEquals(AiApiFormat.ANTHROPIC, reloaded.currentConfig.apiFormat)
        assertTrue(reloaded.currentConfig.isClaudeNative())

        // URL 自动识别 Claude 中转
        assertEquals(
            AiApiFormat.ANTHROPIC,
            inferApiFormat(AiProviderType.CUSTOM, "https://relay.example.com/anthropic/v1"),
        )
        assertEquals(
            AiApiFormat.ANTHROPIC,
            inferApiFormat(AiProviderType.CUSTOM, "https://api.anthropic.com"),
        )
    }

    @Test
    fun testAnthropicPayloadBuilderParserAndUsage() {
        val tool = AiToolSpec(
            name = "search_tracks",
            description = "搜索曲目",
            parameters = buildJsonObject {
                put("type", "object")
                put("properties", buildJsonObject {})
            },
        )
        val payload = AiAgentProtocol.buildAnthropicMessagesPayload(
            model = "claude-sonnet-4-5",
            systemPrompt = "你是一个音乐助手",
            messages = listOf(
                AiAgentMessage.User("帮我找歌"),
                AiAgentMessage.Assistant(
                    text = "我来搜索",
                    toolCalls = listOf(AiToolCall(id = "toolu_1", name = "search_tracks", argumentsJson = """{"q":"周杰伦"}""")),
                ),
                AiAgentMessage.Tool(
                    listOf(AiToolResult(callId = "toolu_1", name = "search_tracks", content = """{"hits":1}""")),
                ),
                AiAgentMessage.User("只要纯音乐"),
            ),
            tools = listOf(tool),
            temperature = 0.5f,
            maxTokens = 2048,
        )
        assertEquals("claude-sonnet-4-5", payload["model"].toString().trim('"'))
        assertEquals("2048", payload["max_tokens"].toString())
        assertTrue(payload.containsKey("system"))
        assertTrue(payload.toString().contains("\"input_schema\""))
        assertTrue(payload.toString().contains("\"tool_use\""))
        assertTrue(payload.toString().contains("\"tool_result\""))
        // 连续的 tool_result + user 应被合并为同一条 user 消息以满足 Anthropic 交替角色要求
        val msgs = payload["messages"] as kotlinx.serialization.json.JsonArray
        assertEquals(3, msgs.size)

        val responseJson = """
            {
              "id": "msg_01",
              "content": [
                {"type": "thinking", "thinking": "先查曲库"},
                {"type": "text", "text": "正在查询…"},
                {"type": "tool_use", "id": "toolu_2", "name": "search_tracks", "input": {"q": "夜曲"}}
              ],
              "usage": {
                "input_tokens": 120,
                "output_tokens": 45,
                "cache_read_input_tokens": 30
              }
            }
        """.trimIndent()
        val parsed = AiAgentProtocol.parseAnthropicMessagesOutput(responseJson)
        assertEquals(AiAgentTurnProtocol.ANTHROPIC_MESSAGES, parsed.protocol)
        assertEquals("正在查询…", parsed.text)
        assertEquals("先查曲库", parsed.reasoningText)
        assertEquals(1, parsed.toolCalls.size)
        assertEquals("toolu_2", parsed.toolCalls.first().id)
        assertEquals("search_tracks", parsed.toolCalls.first().name)
        assertEquals(195L, AiUsageTracker.parseUsageTokens(responseJson))
    }

    @Test
    fun testCustomPresetsMultiModelsContextAndReasoningEffort() {
        val storage = InMemorySettingsStorage()
        val manager = AiConfigManager(storage = storage)

        // 创建并激活自定义预设（含 Responses API、多个模型、自定义上下文与推理强度）
        val preset = AiProviderPreset(
            id = "relay_1",
            name = "我的中转站",
            provider = AiProviderType.CUSTOM,
            apiFormat = AiApiFormat.OPENAI,
            baseUri = "https://relay.example.com/v1",
            apiKey = "sk-relay-secret-9999",
            model = "gpt-5",
            models = listOf("gpt-5", "gpt-5-mini"),
            useResponsesApi = true,
            maxContextTokens = 200_000,
            reasoningEffort = AiReasoningEffort.HIGH,
        )
        manager.saveCustomPreset(preset, activate = true)

        assertEquals("relay_1", manager.currentConfig.activePresetId)
        assertTrue(manager.currentConfig.openAiResponsesApiEnabled)
        assertEquals(200_000, manager.currentConfig.maxContextTokens)
        assertEquals(AiReasoningEffort.HIGH, manager.currentConfig.reasoningEffort)
        assertEquals(listOf("gpt-5", "gpt-5-mini"), manager.currentConfig.customModels)

        // 手动批量添加多模型应自动同步回当前激活的自定义预设
        val added = manager.addCustomModels("claude-sonnet-4-5, deepseek-reasoner\ngpt-5")
        assertEquals(listOf("claude-sonnet-4-5", "deepseek-reasoner"), added)
        assertTrue(manager.currentConfig.customModels.contains("claude-sonnet-4-5"))

        // 推理强度修改也自动同步并持久化
        manager.setReasoningEffort(AiReasoningEffort.XHIGH)
        val reloaded = AiConfigManager(storage = storage)
        assertEquals("relay_1", reloaded.currentConfig.activePresetId)
        assertEquals(1, reloaded.currentConfig.customPresets.size)
        val reloadedPreset = reloaded.currentConfig.activeCustomPreset()!!
        assertEquals(AiReasoningEffort.XHIGH, reloadedPreset.reasoningEffort)
        assertEquals(200_000, reloadedPreset.maxContextTokens)
        assertTrue(reloadedPreset.useResponsesApi)
        assertEquals("sk-relay-secret-9999", reloadedPreset.apiKey)
        assertTrue(reloadedPreset.models.contains("deepseek-reasoner"))

        // 校验跨协议推理强度载荷映射
        val responsesPayload = AiAgentProtocol.buildOpenAiResponsesPayload(
            model = "gpt-5",
            systemPrompt = null,
            messages = listOf(AiAgentMessage.User("hi")),
            tools = emptyList(),
            temperature = 0.7f,
            reasoningEffort = AiReasoningEffort.HIGH,
        )
        assertTrue(responsesPayload.toString().contains("\"effort\":\"high\""))

        val chatPayload = AiAgentProtocol.buildOpenAiChatToolsPayload(
            model = "o3-mini",
            systemPrompt = null,
            messages = listOf(AiAgentMessage.User("hi")),
            tools = emptyList(),
            temperature = 0.7f,
            reasoningEffort = AiReasoningEffort.LOW,
        )
        assertEquals("low", chatPayload["reasoning_effort"].toString().trim('"'))

        val claudePayload = AiAgentProtocol.buildAnthropicMessagesPayload(
            model = "claude-sonnet-4-5",
            systemPrompt = null,
            messages = listOf(AiAgentMessage.User("hi")),
            tools = emptyList(),
            temperature = 0.5f,
            maxTokens = 4096,
            reasoningEffort = AiReasoningEffort.HIGH,
        )
        assertTrue(claudePayload.toString().contains("\"thinking\""))
        assertTrue(claudePayload.toString().contains("\"budget_tokens\":16384"))
        assertFalse(claudePayload.containsKey("temperature"), "Claude 启用 thinking 时不应传 temperature")
        assertTrue(claudePayload["max_tokens"].toString().toInt() > 16384)

        val geminiPayload = AiAgentProtocol.buildGeminiNativeToolsPayload(
            model = "gemini-2.5-pro",
            systemPrompt = null,
            messages = listOf(AiAgentMessage.User("hi")),
            tools = emptyList(),
            temperature = 0.3f,
            reasoningEffort = AiReasoningEffort.OFF,
        )
        assertTrue(geminiPayload.toString().contains("\"thinkingBudget\":0"))

        // 删除预设清理激活状态
        reloaded.deleteCustomPreset("relay_1")
        assertEquals("", reloaded.currentConfig.activePresetId)
        assertTrue(reloaded.currentConfig.customPresets.isEmpty())
    }
}
