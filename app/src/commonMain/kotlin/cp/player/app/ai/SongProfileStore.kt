package cp.player.app.ai

import cp.player.app.AppModel
import cp.player.core.ai.AiConfig
import cp.player.core.ai.AiConfigManager
import cp.player.core.ai.AiErrorKind
import cp.player.core.ai.AiException
import cp.player.core.ai.AiFeatureId
import cp.player.core.util.PlatformDispatchers
import cp.player.core.util.PlatformSupport
import cp.player.core.util.currentTimeMillis
import cp.player.core.util.platformSynchronized
import cp.player.core.util.stableHash64
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import kotlin.concurrent.Volatile

/**
 * 可选「歌曲画像」缓存与后台批量生成：
 * 在用户显式开启开关（默认关闭）后，后台分批请 LLM 基于曲名、歌手、专辑、已知标签与歌词摘要
 * 按受控词表补全风格、情绪、场景、语种与年代标签，供向量化文档文本、AI 搜索及「接着听」共用。
 *
 * 保护机制：
 * - 优先画像常驻曲库（本地/歌单/云盘），最后处理瞬态日推；
 * - 支持严格 JSON Schema + `<think>` 剥离；
 * - 遇 429 限流或 402/401 额度/鉴权错误自动进入冷却退避，并限制单日画像上限防预算突发消耗。
 */
@Serializable
data class SongProfile(
    val key: String,
    val styles: List<String> = emptyList(),
    val moods: List<String> = emptyList(),
    val scenes: List<String> = emptyList(),
    val language: String? = null,
    val era: String? = null,
    val summary: String? = null,
    val metaHash: String,
    val model: String = "",
    val updatedAtMs: Long = 0L,
)

class SongProfileStore(
    private val dirProvider: () -> String = {
        "${PlatformSupport.dataDir(AppModel.backend.platformContext)}/$DIR_NAME"
    },
    private val nowMsProvider: () -> Long = { currentTimeMillis() },
    private val llmRequester: suspend (prompt: String, systemPrompt: String, config: AiConfig) -> Result<String> = { prompt, systemPrompt, config ->
        AiConfigManager.instance.requestTextChat(
            prompt = prompt,
            systemPrompt = systemPrompt,
            modelOverride = config.effectiveModelFor(AiFeatureId.AI_SEARCH),
            temperatureOverride = PROFILE_TEMPERATURE,
            jsonMode = true,
            jsonSchema = SONG_PROFILE_SCHEMA,
            schemaName = "song_profiles_batch",
            timeoutMs = LLM_TIMEOUT_MS,
            debugFeature = "AI 歌曲画像",
            config = config,
        )
    },
) {
    companion object {
        val shared: SongProfileStore by lazy { SongProfileStore() }

        private const val DIR_NAME = "ai-search"
        private const val PROFILE_FILE = "song-profiles.json"
        private const val FILE_VERSION = 1
        private const val BATCH_SIZE = 12
        private const val MAX_TRACKS_PER_SYNC = 36
        private const val MAX_DAILY_PROFILED = 120
        private const val BATCH_DELAY_MS = 350L
        private const val RATE_LIMIT_COOLDOWN_MS = 10 * 60_000L
        private const val QUOTA_COOLDOWN_MS = 30 * 60_000L
        private const val DAY_MS = 86_400_000L
        private const val LLM_TIMEOUT_MS = 20_000L
        private const val PROFILE_TEMPERATURE = 0.2f

        private val ALLOWED_LANGUAGES = setOf("华语", "粤语", "英语", "日语", "韩语", "纯音乐", "其他")
        private val ALLOWED_ERAS = setOf("60年代", "70年代", "80年代", "90年代", "00年代", "10年代", "20年代")

        internal val SONG_PROFILE_SCHEMA: JsonObject = buildJsonObject {
            put("type", "object")
            put("properties", buildJsonObject {
                put("items", buildJsonObject {
                    put("type", "array")
                    put("items", buildJsonObject {
                        put("type", "object")
                        put("properties", buildJsonObject {
                            put("index", buildJsonObject { put("type", "integer") })
                            put("styles", buildJsonObject {
                                put("type", "array")
                                put("items", buildJsonObject { put("type", "string") })
                            })
                            put("moods", buildJsonObject {
                                put("type", "array")
                                put("items", buildJsonObject { put("type", "string") })
                            })
                            put("scenes", buildJsonObject {
                                put("type", "array")
                                put("items", buildJsonObject { put("type", "string") })
                            })
                            put("language", buildJsonObject { put("type", "string") })
                            put("era", buildJsonObject { put("type", "string") })
                            put("summary", buildJsonObject { put("type", "string") })
                        })
                        put("required", buildJsonArray {
                            add(JsonPrimitive("index"))
                            add(JsonPrimitive("styles"))
                            add(JsonPrimitive("moods"))
                            add(JsonPrimitive("scenes"))
                            add(JsonPrimitive("language"))
                            add(JsonPrimitive("era"))
                            add(JsonPrimitive("summary"))
                        })
                        put("additionalProperties", false)
                    })
                })
            })
            put("required", buildJsonArray { add(JsonPrimitive("items")) })
            put("additionalProperties", false)
        }

        fun metaHashOf(
            name: String,
            artist: String,
            album: String?,
            tags: Collection<String>,
            year: Int?,
            lyricsSnippet: String?,
        ): String = stableHash64(
            listOf(
                name.trim(),
                artist.trim(),
                album?.trim().orEmpty(),
                tags.map { it.trim() }.filter { it.isNotEmpty() }.sorted().joinToString(","),
                year?.toString().orEmpty(),
                lyricsSnippet?.trim().orEmpty(),
            ).joinToString("|"),
        )
    }

    data class ProfileInput(
        val key: String,
        val name: String,
        val artist: String,
        val album: String? = null,
        val tags: Set<String> = emptySet(),
        val context: String? = null,
        val year: Int? = null,
        val lyricsSnippet: String? = null,
        val priority: Int = 5,
    ) {
        val metaHash: String = metaHashOf(name, artist, album, tags, year, lyricsSnippet)
    }

    @Serializable
    private data class ProfileFile(
        val version: Int = FILE_VERSION,
        val profiles: List<SongProfile> = emptyList(),
    )

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }
    private val lock = Any()
    private val mutex = Mutex()
    private var profiles = LinkedHashMap<String, SongProfile>()
    private var loaded = false
    private var dirty = false
    private var cooldownUntilMs = 0L
    private var dailyDayIndex = -1L
    private var dailyCount = 0

    @Volatile
    private var profiling = false

    private fun filePath(): String = "${dirProvider()}/$PROFILE_FILE"

    fun get(key: String): SongProfile? {
        loadIfNeeded()
        return platformSynchronized(lock) { profiles[key] }
    }

    fun snapshot(): Map<String, SongProfile> {
        loadIfNeeded()
        return platformSynchronized(lock) { LinkedHashMap(profiles) }
    }

    fun size(): Int {
        loadIfNeeded()
        return platformSynchronized(lock) { profiles.size }
    }

    fun isProfiling(): Boolean = profiling

    fun isCooldownActive(): Boolean = nowMsProvider() < platformSynchronized(lock) { cooldownUntilMs }

    /** 格式化单曲画像为紧凑单行提示（供「接着听」与调试面板复用）。 */
    fun formatCompactCue(key: String): String? {
        val p = get(key) ?: return null
        val parts = buildList {
            p.era?.takeIf { it.isNotBlank() }?.let(::add)
            p.language?.takeIf { it.isNotBlank() }?.let(::add)
            if (p.styles.isNotEmpty()) add(p.styles.take(2).joinToString("/"))
            val moodScene = (p.moods + p.scenes).distinct().take(2)
            if (moodScene.isNotEmpty()) add(moodScene.joinToString("/"))
        }
        return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
    }

    /** 仅用于测试或显式注入画像缓存。 */
    internal fun putAllForTest(items: List<SongProfile>) {
        platformSynchronized(lock) {
            loaded = true
            items.forEach { profiles[it.key] = it }
            dirty = true
        }
    }

    fun clear() {
        platformSynchronized(lock) {
            profiles.clear()
            loaded = false
            dirty = false
            cooldownUntilMs = 0L
            dailyCount = 0
        }
        try { PlatformSupport.deleteRecursively(filePath()) } catch (_: Exception) {}
    }

    /**
     * 当且仅当开关开启、对话模型就绪且不在限流冷却期内时，分批为未画像或元数据已变更的曲目生成画像。
     * 按 [ProfileInput.priority] 优先处理本地/歌单/云盘等常驻曲库，并受单日上限保护。
     */
    suspend fun profilePendingTracks(
        inputs: List<ProfileInput>,
        config: AiConfig,
        maxTracksPerRun: Int = MAX_TRACKS_PER_SYNC,
    ): Int = withContext(PlatformDispatchers.IO) {
        if (!config.songProfilingEnabled || !config.isFeatureReady(AiFeatureId.AI_SEARCH)) {
            return@withContext 0
        }
        if (AiConfigManager.instance.usage.isOverBudget(config.tokenBudget)) {
            return@withContext 0
        }
        mutex.withLock {
            val now = nowMsProvider()
            val todayIdx = now / DAY_MS
            loadIfNeeded()
            val budgetRemaining = platformSynchronized(lock) {
                if (now < cooldownUntilMs) return@platformSynchronized 0
                if (dailyDayIndex != todayIdx) {
                    dailyDayIndex = todayIdx
                    dailyCount = 0
                }
                (MAX_DAILY_PROFILED - dailyCount).coerceAtLeast(0)
            }
            if (budgetRemaining <= 0) return@withLock 0

            val limit = minOf(maxTracksPerRun, budgetRemaining)
            val pending = platformSynchronized(lock) {
                inputs.asSequence()
                    .filter { item ->
                        val existing = profiles[item.key]
                        existing == null || existing.metaHash != item.metaHash
                    }
                    .sortedBy { it.priority }
                    .take(limit)
                    .toList()
            }
            if (pending.isEmpty()) return@withLock 0

            profiling = true
            var updated = 0
            try {
                val model = config.effectiveModelFor(AiFeatureId.AI_SEARCH)
                for (batch in pending.chunked(BATCH_SIZE)) {
                    val prompt = buildBatchPrompt(batch)
                    val res = try {
                        llmRequester(prompt, SYSTEM_PROMPT, config)
                    } catch (e: Throwable) {
                        Result.failure(e)
                    }
                    val err = res.exceptionOrNull()
                    if (err != null) {
                        val kind = (err as? AiException)?.kind
                        if (kind == AiErrorKind.RATE_LIMIT) {
                            platformSynchronized(lock) { cooldownUntilMs = nowMsProvider() + RATE_LIMIT_COOLDOWN_MS }
                            break
                        } else if (kind == AiErrorKind.QUOTA || kind == AiErrorKind.AUTH) {
                            platformSynchronized(lock) { cooldownUntilMs = nowMsProvider() + QUOTA_COOLDOWN_MS }
                            break
                        }
                        continue
                    }
                    val raw = res.getOrNull()?.trim().orEmpty()
                    if (raw.isEmpty()) continue
                    val parsed = parseBatchResponse(raw, batch, model)
                    if (parsed.isNotEmpty()) {
                        platformSynchronized(lock) {
                            for (profile in parsed) {
                                profiles[profile.key] = profile
                            }
                            dailyCount += parsed.size
                            dirty = true
                        }
                        updated += parsed.size
                        flushIfDirty()
                    }
                    delay(BATCH_DELAY_MS)
                }
            } finally {
                flushIfDirty()
                profiling = false
            }
            updated
        }
    }

    internal fun parseBatchResponse(
        raw: String,
        batch: List<ProfileInput>,
        model: String,
        nowMs: Long = nowMsProvider(),
    ): List<SongProfile> {
        val cleanedRaw = AiConfigManager.stripThinkingTags(raw)
        val jsonText = extractJsonPayload(cleanedRaw) ?: return emptyList()
        val element = runCatching { json.parseToJsonElement(jsonText) }.getOrNull() ?: return emptyList()
        val items: List<JsonObject> = when (element) {
            is JsonArray -> element.mapNotNull { it as? JsonObject }
            is JsonObject -> {
                val nested = element["items"] ?: element["songs"] ?: element["profiles"]
                (nested as? JsonArray)?.mapNotNull { it as? JsonObject } ?: listOf(element)
            }
            else -> emptyList()
        }
        if (items.isEmpty()) return emptyList()

        val result = ArrayList<SongProfile>(items.size)
        for ((fallbackIdx, obj) in items.withIndex()) {
            val idx = (obj["index"] as? JsonPrimitive)?.intOrNull ?: fallbackIdx
            val input = batch.getOrNull(idx) ?: continue
            val styles = readStringList(obj, "styles", limit = 4)
            val moods = readStringList(obj, "moods", limit = 4)
            val scenes = readStringList(obj, "scenes", limit = 4)
            val language = normalizeControlledLanguage(readString(obj, "language"))
            val era = normalizeControlledEra(readString(obj, "era"))
            val summary = readString(obj, "summary")?.take(48)
            if (styles.isEmpty() && moods.isEmpty() && scenes.isEmpty() && language == null && era == null) {
                continue
            }
            result += SongProfile(
                key = input.key,
                styles = styles,
                moods = moods,
                scenes = scenes,
                language = language,
                era = era,
                summary = summary,
                metaHash = input.metaHash,
                model = model,
                updatedAtMs = nowMs,
            )
        }
        return result
    }

    private fun normalizeControlledLanguage(raw: String?): String? {
        val v = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (v in ALLOWED_LANGUAGES) return v
        val lower = v.lowercase()
        return when {
            "华语" in v || "国语" in v || "普通话" in v || "中文" in v || "mandarin" in lower -> "华语"
            "粤语" in v || "广东" in v || "cantonese" in lower -> "粤语"
            "英语" in v || "英文" in v || "english" in lower -> "英语"
            "日语" in v || "日文" in v || "japanese" in lower -> "日语"
            "韩语" in v || "韩文" in v || "korean" in lower -> "韩语"
            "纯音乐" in v || "器乐" in v || "instrumental" in lower -> "纯音乐"
            else -> v
        }
    }

    private fun normalizeControlledEra(raw: String?): String? {
        val v = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (v in ALLOWED_ERAS) return v
        val lower = v.lowercase()
        return when {
            "196" in lower || "60" in lower -> "60年代"
            "197" in lower || "70" in lower -> "70年代"
            "198" in lower || "80" in lower -> "80年代"
            "199" in lower || "90" in lower -> "90年代"
            "200" in lower || "00" in lower -> "00年代"
            "201" in lower || "10" in lower -> "10年代"
            "202" in lower || "20" in lower -> "20年代"
            else -> null
        }
    }

    private fun buildBatchPrompt(batch: List<ProfileInput>): String = buildString {
        appendLine("请为以下 ${batch.size} 首歌曲生成受控词表画像标签：")
        batch.forEachIndexed { index, item ->
            append(index).append(". ").append(item.name.trim())
            if (item.artist.isNotBlank()) append(" - ").append(item.artist.trim())
            item.album?.trim()?.takeIf { it.isNotEmpty() }?.let { append(" | 专辑:").append(it) }
            if (item.tags.isNotEmpty()) append(" | 标签:").append(item.tags.joinToString("/"))
            item.year?.let { append(" | 年份:").append(it) }
            item.context?.trim()?.takeIf { it.isNotEmpty() }?.let { append(" | 歌单主题:").append(it) }
            item.lyricsSnippet?.trim()?.takeIf { it.isNotEmpty() }?.let { append(" | 歌词:").append(it.take(80)) }
            appendLine()
        }
    }

    private fun loadIfNeeded() {
        if (loaded) return
        platformSynchronized(lock) {
            if (loaded) return
            val text = runCatching { PlatformSupport.readTextFile(filePath()) }.getOrNull()
            if (!text.isNullOrBlank()) {
                val parsed = runCatching { json.decodeFromString<ProfileFile>(text) }.getOrNull()
                if (parsed != null) {
                    profiles = LinkedHashMap()
                    for (item in parsed.profiles) {
                        if (item.key.isNotBlank()) {
                            profiles[item.key] = item
                        }
                    }
                }
            }
            loaded = true
            dirty = false
        }
    }

    private fun flushIfDirty() {
        val snapshot = platformSynchronized(lock) {
            if (!dirty) return
            dirty = false
            ProfileFile(version = FILE_VERSION, profiles = profiles.values.toList())
        }
        val text = runCatching { json.encodeToString(snapshot) }.getOrNull() ?: return
        val path = filePath()
        val tmp = "$path.tmp"
        val atomic = PlatformSupport.writeTextFile(tmp, text) && PlatformSupport.moveFile(tmp, path)
        if (!atomic) {
            PlatformSupport.writeTextFile(path, text)
        }
    }

    private fun readStringList(obj: JsonObject, key: String, limit: Int): List<String> {
        val array = obj[key] as? JsonArray ?: return emptyList()
        return array.mapNotNull { element ->
            (element as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
        }.distinct().take(limit)
    }

    private fun readString(obj: JsonObject, key: String): String? =
        (obj[key] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() && !it.equals("null", true) }

    private fun extractJsonPayload(raw: String): String? {
        val objStart = raw.indexOf('{')
        val arrStart = raw.indexOf('[')
        val start = when {
            objStart < 0 && arrStart < 0 -> return null
            objStart < 0 -> arrStart
            arrStart < 0 -> objStart
            else -> minOf(objStart, arrStart)
        }
        val closing = if (raw[start] == '[') ']' else '}'
        val end = raw.lastIndexOf(closing)
        if (end <= start) return null
        return raw.substring(start, end + 1)
    }
}

private const val SYSTEM_PROMPT = """你是音乐曲库画像标注器。根据曲名、歌手、专辑、已知标签与歌词片段，输出严格 JSON（不要解释）：
{"items":[{"index":0,"styles":[],"moods":[],"scenes":[],"language":"","era":"","summary":""}]}
受控词表规则：
1. language 只能取：华语、粤语、英语、日语、韩语、纯音乐、其他、或空串 ""（不确定就留空，严禁猜测）。
2. era 只能取：60年代、70年代、80年代、90年代、00年代、10年代、20年代、或空串 ""（无把握留空，勿编造年份）。
3. styles 给 1~3 个词，优先使用标准中文名：流行、抒情、民谣、摇滚、电子、说唱、R&B、爵士、古典、轻音乐、古风、二次元、Lo-Fi、City Pop、金属、朋克、舞曲、迪斯科、蓝调、雷鬼、氛围。
4. moods（如 温柔/治愈/伤感/怀旧/欢快/燃/安静/浪漫/慵懒）与 scenes（如 深夜/雨天/写代码/学习/通勤/跑步/健身/车载/咖啡馆/睡前）各给 1~3 个词；不确定的曲目留空数组，不要硬编。
5. summary 为 12 字以内听感短评。"""
