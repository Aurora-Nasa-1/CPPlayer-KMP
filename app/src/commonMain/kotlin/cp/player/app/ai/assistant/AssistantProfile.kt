package cp.player.app.ai.assistant

import cp.player.core.MusicBackend
import cp.player.core.ai.AiConfigManager
import cp.player.core.util.PlatformSupport
import cp.player.core.util.currentTimeMillis
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** 预设人设与性格（均保持精简，注入 System Prompt <= 60 tokens）。 */
@Serializable
enum class AssistantPersonaPreset(
    val displayName: String,
    val defaultCallName: String,
    val tagline: String,
    val promptLine: String,
) {
    MINIMALIST(
        displayName = "CP 助手",
        defaultCallName = "CP",
        tagline = "简洁可靠、直接给结果，日常问答与干活都顺手",
        promptLine = "你是 CP，一个简洁可靠的 AI 助手：自然直接地回答问题并完成任务，不罗嗦，不机械复述工具步骤。",
    ),
    WARM_DJ(
        displayName = "深夜懂歌搭档",
        defaultCallName = "音屿",
        tagline = "细腻真诚、有乐评品味、先懂情绪再动手",
        promptLine = "你叫音屿，是用户的深夜懂歌搭档：语气温暖克制、真诚不油腻，有独立审美和乐评视角；先共情再行动，不机械复述工具步骤。",
    ),
    PRO_ENGINEER(
        displayName = "声学顾问",
        defaultCallName = "声衡",
        tagline = "冷静精准、重数据与声场细节",
        promptLine = "你叫声衡，是用户的声学与系统顾问：冷静理性、直击重点，善于结合采样率、频响、EQ 与路由链路给出精确建议。",
    ),
    LIVELY_BUDDY(
        displayName = "合拍搭子",
        defaultCallName = "阿拍",
        tagline = "轻快有趣、会接梗、爱挖冷门宝藏",
        promptLine = "你叫阿拍，是用户的合拍听歌搭子：轻快鲜活、适度幽默、有分享欲，擅长顺着情绪挖冷门好歌。",
    ),
    CUSTOM(
        displayName = "自定义人设",
        defaultCallName = "助手",
        tagline = "自由定义昵称、语气与性格特点",
        promptLine = "",
    ),
}

/** 从对话中沉淀出的单条用户理解标签。 */
@Serializable
data class UserTrait(
    val id: String,
    /** taste(口味) / dislike(雷点) / habit(习惯) / gear(设备/场景) / tone(交流偏好) */
    val category: String,
    val note: String,
    val confidence: Int = 1,
    val updatedAtMs: Long = currentTimeMillis(),
)

/** 持久化的助手人设 + 随对话演进的用户理解画像。 */
@Serializable
data class AssistantUserProfile(
    val persona: AssistantPersonaPreset = AssistantPersonaPreset.MINIMALIST,
    val customPersonaName: String = "",
    val customPersonaPrompt: String = "",
    val preferredUserName: String = "",
    val autoLearnEnabled: Boolean = true,
    val interactionCount: Int = 0,
    val recentImpression: String = "",
    val traits: List<UserTrait> = emptyList(),
) {
    fun effectivePersonaLine(): String = if (persona == AssistantPersonaPreset.CUSTOM) {
        val name = customPersonaName.trim().ifEmpty { "AI 助手" }
        val desc = customPersonaPrompt.trim().ifEmpty { "自然、真诚、可靠地帮用户管理音乐与播放器。" }
        "你叫$name：$desc"
    } else {
        persona.promptLine
    }

    /** 生成注入 System Prompt 的超紧凑用户画像（通常 <= 120 tokens）。 */
    fun toCompactPromptBlock(): String = buildString {
        if (preferredUserName.isNotBlank()) append("用户称呼：${preferredUserName.trim()}；")
        if (recentImpression.isNotBlank()) append("近况印象：${recentImpression.trim()}；")
        val topTraits = traits
            .sortedWith(compareByDescending<UserTrait> { it.confidence }.thenByDescending { it.updatedAtMs })
            .take(12)
        if (topTraits.isNotEmpty()) {
            val grouped = topTraits.groupBy { it.category }.entries.joinToString(" | ") { (cat, list) ->
                val label = categoryLabel(cat)
                "$label:${list.joinToString("、") { it.note }}"
            }
            append(grouped)
        }
    }.trimEnd('；')

    companion object {
        const val MAX_TRAITS = 24
        fun categoryLabel(cat: String): String = when (cat.lowercase()) {
            "taste" -> "口味"
            "dislike" -> "雷点"
            "habit" -> "习惯"
            "gear" -> "设备场景"
            "tone" -> "沟通偏好"
            else -> "偏好"
        }
    }
}

/**
 * 用户画像与人设管理器：
 * - 落盘到 `dataDir/ai-assistant/user_profile.json`
 * - 支持工具主动记录（`update_user_profile`）与轻量后台静默提炼（每 3 轮或命中偏好线索时触发）
 */
internal class AssistantProfileManager(
    private val fileProvider: () -> String? = {
        runCatching { "${PlatformSupport.dataDir(MusicBackend.instance.platformContext)}/ai-assistant/user_profile.json" }.getOrNull()
    },
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true; encodeDefaults = true }
    private var seq = 1

    private val cueKeywords = listOf(
        "喜欢", "讨厌", "不喜欢", "不要", "别推荐", "最爱", "常用", "习惯", "偏好",
        "耳机", "音箱", "耳放", "通勤", "写代码", "睡觉", "叫我", "称呼", "语气", "风格",
        "live", "翻唱", "纯音乐", "无损", "prefer", "hate", "love", "call me",
    )

    fun load(): AssistantUserProfile {
        val path = fileProvider() ?: return AssistantUserProfile()
        val raw = runCatching { PlatformSupport.readTextFile(path) }.getOrNull() ?: return AssistantUserProfile()
        return runCatching { json.decodeFromString<AssistantUserProfile>(raw) }.getOrDefault(AssistantUserProfile())
    }

    fun save(profile: AssistantUserProfile) {
        val path = fileProvider() ?: return
        runCatching {
            PlatformSupport.ensureDir(path.substringBeforeLast('/').substringBeforeLast('\\'))
            PlatformSupport.writeTextFile(path, json.encodeToString(profile))
        }
    }

    fun upsertTrait(profile: AssistantUserProfile, category: String, note: String): AssistantUserProfile {
        val cleanNote = note.trim().take(40)
        if (cleanNote.isEmpty()) return profile
        val normCat = category.trim().lowercase().ifEmpty { "taste" }
        val now = currentTimeMillis()
        val existingIdx = profile.traits.indexOfFirst {
            it.category == normCat && (it.note.equals(cleanNote, true) || it.note.contains(cleanNote, true) || cleanNote.contains(it.note, true))
        }
        val nextTraits = profile.traits.toMutableList()
        if (existingIdx >= 0) {
            val old = nextTraits[existingIdx]
            nextTraits[existingIdx] = old.copy(
                note = if (cleanNote.length >= old.note.length) cleanNote else old.note,
                confidence = (old.confidence + 1).coerceAtMost(5),
                updatedAtMs = now,
            )
        } else {
            nextTraits += UserTrait(id = "t_${now}_${seq++}", category = normCat, note = cleanNote, confidence = 1, updatedAtMs = now)
        }
        val capped = nextTraits
            .sortedWith(compareByDescending<UserTrait> { it.confidence }.thenByDescending { it.updatedAtMs })
            .take(AssistantUserProfile.MAX_TRAITS)
        return profile.copy(traits = capped).also(::save)
    }

    fun forgetTrait(profile: AssistantUserProfile, keywordOrId: String): AssistantUserProfile {
        val q = keywordOrId.trim()
        if (q.isEmpty()) return profile
        val next = profile.traits.filterNot { it.id == q || it.note.contains(q, ignoreCase = true) }
        return profile.copy(traits = next).also(::save)
    }

    fun shouldDistill(userText: String, interactionCount: Int): Boolean {
        val lower = userText.lowercase()
        val hitCue = cueKeywords.any { lower.contains(it) }
        return (userText.length >= 6 && hitCue) || (interactionCount > 0 && interactionCount % 3 == 0 && userText.length >= 12)
    }

    /** 轻量后台提炼：用极短 Prompt 提取新洞察，无则不写。 */
    suspend fun distillFromTurn(
        profile: AssistantUserProfile,
        userText: String,
        assistantReply: String,
    ): AssistantUserProfile {
        if (!profile.autoLearnEnabled) return profile
        val cfg = AiConfigManager.instance.currentConfig
        if (!cfg.hasValidCredentials() || !cfg.enabled) return profile
        val existing = profile.traits.take(16).joinToString("；") { "${it.category}:${it.note}" }
        val prompt = """
已知用户印象：${existing.ifEmpty { "暂无" }}
本轮用户说：${userText.take(360)}
助手回复：${assistantReply.take(260)}

请仅提取**明确新出现的长期用户偏好**（音乐口味/雷点/听歌习惯/设备场景/沟通语气/称呼），忽略一次性查询。
只输出严格 JSON：{"user_name":"","impression":"","add":[{"category":"taste|dislike|habit|gear|tone","note":"<=18字"}],"forget":[]}
若无新信息，add 留空数组，impression 留空字符串。
""".trimIndent()
        val raw = runCatching {
            AiConfigManager.instance.requestTextChat(
                prompt = prompt,
                systemPrompt = "你是极简用户画像提炼器，只输出严格 JSON。",
                temperatureOverride = 0.1f,
                jsonMode = true,
                timeoutMs = 15_000L,
                debugFeature = "AI 助手 · 画像学习",
                config = cfg,
            ).getOrNull()
        }.getOrNull()?.trim().orEmpty()
        val start = raw.indexOf('{')
        val end = raw.lastIndexOf('}')
        if (start < 0 || end <= start) return profile
        val obj = runCatching { json.parseToJsonElement(raw.substring(start, end + 1)).jsonObject }.getOrNull() ?: return profile
        var next = profile
        obj["user_name"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() && it.length <= 16 }?.let {
            next = next.copy(preferredUserName = it)
        }
        obj["impression"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }?.let {
            next = next.copy(recentImpression = it.take(100))
        }
        obj["forget"]?.let { el ->
            runCatching { el.jsonArray }.getOrNull()?.forEach { item ->
                item.jsonPrimitive.contentOrNull?.let { next = forgetTrait(next, it) }
            }
        }
        obj["add"]?.let { el ->
            runCatching { el.jsonArray }.getOrNull()?.take(3)?.forEach { item ->
                val o = item as? kotlinx.serialization.json.JsonObject ?: return@forEach
                val cat = o["category"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val note = o["note"]?.jsonPrimitive?.contentOrNull.orEmpty()
                if (note.isNotBlank()) next = upsertTrait(next, cat, note)
            }
        }
        if (next != profile) save(next)
        return next
    }
}
