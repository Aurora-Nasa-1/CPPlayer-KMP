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
}
