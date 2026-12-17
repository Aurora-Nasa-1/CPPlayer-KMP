package cp.player.core.insights

import cp.player.core.playback.SyncedLyricLine
import cp.player.core.util.stableHash64
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.math.roundToInt

/** 年度体量分级：用于约束 LLM 语气，避免对轻度收听用户过度煽情。 */
@Serializable
enum class AnnualDataTier {
    /** 轻度记录（< 10 小时且活跃 < 15 天）：保持轻盈、诚实、观察感 */
    LIGHT,

    /** 标准记录：完整展开季节与作息变化 */
    STANDARD,

    /** 深度记录（>= 50 小时或活跃 >= 60 天）：支持编年史转折与反差解读 */
    DEEP,
}

@Serializable
enum class AnnualNarrativeSource {
    AI,
    LOCAL_DETERMINISTIC,
}

/** 年度叙事重读视角（切换不改变事实，仅改变编辑风格与表达重心）。 */
@Serializable
enum class AnnualNarrativeLens(val storageKey: String) {
    /** 深夜音乐电台 DJ：温柔、有画面感、注重情绪流动 */
    RADIO_DJ("radio_dj"),

    /** 毒舌乐评人：幽默调侃听歌执念与反差，犀利不刻薄 */
    SHARP_CRITIC("sharp_critic"),

    /** 冷静声音档案员：极简克制、重结构与听觉质感 */
    ARCHIVIST("archivist");

    companion object {
        fun fromStorage(raw: String?): AnnualNarrativeLens =
            entries.firstOrNull { it.storageKey == raw } ?: RADIO_DJ
    }
}

@Serializable
data class AnnualLyricEcho(
    val mediaId: String,
    val trackName: String,
    val artist: String,
    val quote: String,
    val reflection: String,
)

@Serializable
data class AnnualAiNarrative(
    val year: Int,
    val language: String,
    val lens: AnnualNarrativeLens = AnnualNarrativeLens.RADIO_DJ,
    val source: AnnualNarrativeSource,
    val dataTier: AnnualDataTier,
    val model: String = "",
    val digestHash: String = "",
    val generatedAtMs: Long = 0L,
    val prologueNote: String,
    val rhythmNote: String,
    val habitsNote: String,
    val personaNote: String,
    val finaleLetter: String,
    val lyricEcho: AnnualLyricEcho? = null,
)

data class AnnualTrackTagHint(
    val mediaId: String,
    val trackName: String,
    val styles: List<String> = emptyList(),
    val moods: List<String> = emptyList(),
    val scenes: List<String> = emptyList(),
    val era: String? = null,
)

data class AnnualLyricCandidate(
    val mediaId: String,
    val trackName: String,
    val artist: String,
    val contextLabel: String,
    val lines: List<String>,
)

data class AnnualAiDigest(
    val year: Int,
    val language: String,
    val lens: AnnualNarrativeLens = AnnualNarrativeLens.RADIO_DJ,
    val dataTier: AnnualDataTier,
    val totalHoursText: String,
    val playCount: Int,
    val activeDays: Int,
    val uniqueTracks: Int,
    val uniqueArtists: Int,
    val newDiscoveries: Int,
    val completionPercent: Int,
    val skipPercent: Int,
    val losslessPercent: Int,
    val personaId: ListeningPersonaId,
    val peakHour: Int?,
    val peakMonth: Int?,
    val peakDaySummary: String?,
    val longestStreakDays: Int,
    val firstTrack: String?,
    val latestTrack: String?,
    val latestNightTrack: String?,
    val topTracks: List<String>,
    val topArtists: List<String>,
    val monthlyArc: List<String>,
    val dominantSources: List<String>,
    val trackTags: List<AnnualTrackTagHint>,
    val lyricCandidates: List<AnnualLyricCandidate>,
    val digestHash: String,
)

/**
 * 年度声音编年史：摘要脱敏组装、Tiered Prompt 构建、防幻觉校验与零失落本地确定性叙事引擎。
 */
object AnnualAiNarrativeEngine {

    private val lenientJson = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val creditKeywords = listOf(
        "作词", "作曲", "编曲", "混音", "制作人", "监制", "母带", "录音", "吉他", "贝斯", "鼓",
        "和声", "出品", "版权", "发行", "歌词", "翻译", "纯音乐",
        "lyricist", "composer", "arranger", "producer", "mixed by", "mastered by",
        "written by", "vocals by", "instrumental",
    )

    private val placeholderPhrases = setOf(
        "...", "……", "暂无", "无", "n/a", "none", "null", "unknown", "略",
    )

    /** 过滤出可用于年度歌词题记的干净歌词行（剔除制作人员信息与重复噪声，至多保留 24 行）。 */
    fun extractCleanLyricLines(lines: List<SyncedLyricLine>, maxLines: Int = 24): List<String> {
        if (lines.isEmpty()) return emptyList()
        val seen = HashSet<String>()
        val result = ArrayList<String>(maxLines)
        for (line in lines) {
            if (line.isBackground) continue
            val raw = line.text.trim()
            if (raw.length < 4 || raw.length > 72) continue
            if (isCreditOrNoiseLine(raw)) continue
            val norm = normalizeForLyricMatch(raw)
            if (norm.length < 3 || !seen.add(norm)) continue
            result.add(raw)
            if (result.size >= maxLines) break
        }
        return result
    }

    private fun isCreditOrNoiseLine(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.startsWith("[") && trimmed.endsWith("]")) return true
        val lower = trimmed.lowercase()
        if (trimmed.contains(":") || trimmed.contains("：")) {
            val prefix = lower.substringBefore(':').substringBefore('：').trim()
            if (creditKeywords.any { prefix.contains(it) }) return true
        }
        return creditKeywords.any { lower == it || lower.startsWith("$it ") }
    }

    fun classifyDataTier(report: AnnualReportData): AnnualDataTier {
        val totalHours = report.totalMs / 3_600_000.0
        return when {
            totalHours < 10.0 && report.activeDays < 15 -> AnnualDataTier.LIGHT
            totalHours >= 50.0 || report.activeDays >= 60 -> AnnualDataTier.DEEP
            else -> AnnualDataTier.STANDARD
        }
    }

    /** 将 [AnnualReportData] 与可选本地标签/歌词组装成 < 1.5KB 的脱敏摘要。 */
    fun buildDigest(
        report: AnnualReportData,
        language: String,
        lens: AnnualNarrativeLens = AnnualNarrativeLens.RADIO_DJ,
        trackTags: List<AnnualTrackTagHint> = emptyList(),
        lyricCandidates: List<AnnualLyricCandidate> = emptyList(),
    ): AnnualAiDigest {
        val isEn = language.startsWith("en", ignoreCase = true)
        val normLang = if (isEn) "en" else "zh"
        val tier = classifyDataTier(report)
        val safePlays = report.playCount.coerceAtLeast(1)
        val completionPct = ((report.completedCount * 100.0) / safePlays).roundToInt().coerceIn(0, 100)
        val skipPct = ((report.skippedCount * 100.0) / safePlays).roundToInt().coerceIn(0, 100)
        val losslessPct = if (report.totalMs > 0L) {
            ((report.losslessMs * 100.0) / report.totalMs).roundToInt().coerceIn(0, 100)
        } else {
            0
        }
        val hoursText = formatHoursDecimal(report.totalMs)

        val topTrackLines = report.topTracks.take(5).mapIndexed { idx, t ->
            val streak = if (t.maxConsecutivePlays > 1) ", streak=${t.maxConsecutivePlays}" else ""
            "#${idx + 1}《${t.name}》- ${t.artist} (${formatHoursDecimal(t.playedMs)}h, ${t.playCount}x$streak)"
        }
        val topArtistLines = report.topArtists.take(5).mapIndexed { idx, a ->
            "#${idx + 1} ${a.name} (${a.sharePercent}%, ${a.uniqueTrackCount} tracks)"
        }
        val monthlyArc = report.monthly
            .filter { it.playedMs > 0L }
            .map { pt ->
                val top = pt.topTrackName?.let { ", top=《$it》" }.orEmpty()
                "M${pt.month}: ${formatHoursDecimal(pt.playedMs)}h (${pt.playCount}x$top)"
            }
        val totalSourceMs = report.sourceShares.sumOf { it.playedMs }.coerceAtLeast(1L)
        val sources = report.sourceShares.take(3).map { src ->
            val pct = ((src.playedMs * 100.0) / totalSourceMs).roundToInt().coerceIn(0, 100)
            "${src.sourceType}:$pct%"
        }
        val peakDaySummary = report.peakDay?.let { pd ->
            val top = pd.topTrackName?.let { ", top=《$it》(${pd.topTrackCount}x)" }.orEmpty()
            "${pd.dateKey} (${formatHoursDecimal(pd.playedMs)}h, ${pd.playCount}x$top)"
        }
        val firstTrack = report.firstPlay?.let { "《${it.name}》-${it.artist} @ ${it.dateKey} ${pad2(it.hour)}:${pad2(it.minute)}" }
        val latestTrack = report.latestPlay?.let { "《${it.name}》-${it.artist} @ ${it.dateKey}" }
        val latestNightTrack = report.latestNightPlay?.let { "《${it.name}》-${it.artist} @ ${it.dateKey} ${pad2(it.hour)}:${pad2(it.minute)}" }

        val cleanTags = trackTags
            .filter { it.styles.isNotEmpty() || it.moods.isNotEmpty() || it.scenes.isNotEmpty() || !it.era.isNullOrBlank() }
            .take(5)
        val cleanLyrics = lyricCandidates
            .filter { it.lines.isNotEmpty() }
            .take(2)
            .map { it.copy(lines = it.lines.take(24)) }

        val fingerprintSource = buildString {
            append(report.year).append('|').append(normLang).append('|').append(lens.storageKey).append('|')
            append(report.totalMs / 60_000L).append('|').append(report.playCount).append('|')
            append(report.uniqueTrackCount).append('|').append(report.activeDays).append('|')
            append(report.persona.id.name).append('|')
            append(report.topTracks.firstOrNull()?.mediaId.orEmpty()).append('|')
            append(report.topArtists.firstOrNull()?.name.orEmpty()).append('|')
            append(report.peakMonth ?: -1).append('|').append(report.peakHour ?: -1).append('|')
            cleanTags.forEach { append(it.mediaId).append(it.styles.joinToString(",")).append(it.moods.joinToString(",")) }
            cleanLyrics.forEach { append(it.mediaId).append('#').append(it.lines.size).append(';') }
        }
        val digestHash = stableHash64(fingerprintSource)

        return AnnualAiDigest(
            year = report.year,
            language = normLang,
            lens = lens,
            dataTier = tier,
            totalHoursText = hoursText,
            playCount = report.playCount,
            activeDays = report.activeDays,
            uniqueTracks = report.uniqueTrackCount,
            uniqueArtists = report.uniqueArtistCount,
            newDiscoveries = report.newDiscoveryCount,
            completionPercent = completionPct,
            skipPercent = skipPct,
            losslessPercent = losslessPct,
            personaId = report.persona.id,
            peakHour = report.peakHour,
            peakMonth = report.peakMonth,
            peakDaySummary = peakDaySummary,
            longestStreakDays = report.longestStreak.days,
            firstTrack = firstTrack,
            latestTrack = latestTrack,
            latestNightTrack = latestNightTrack,
            topTracks = topTrackLines,
            topArtists = topArtistLines,
            monthlyArc = monthlyArc,
            dominantSources = sources,
            trackTags = cleanTags,
            lyricCandidates = cleanLyrics,
            digestHash = digestHash,
        )
    }

    /** 构建用于中心化 LLM 请求的 System Prompt 与 User Prompt。 */
    fun buildPrompts(digest: AnnualAiDigest): Pair<String, String> {
        val isEn = digest.language == "en"
        val toneRule = when (digest.dataTier) {
            AnnualDataTier.LIGHT -> if (isEn) {
                "Data tier is LIGHT (<10h and <15 days). Keep the tone light, warm, honest, and observational. NEVER exaggerate into epic life metaphors."
            } else {
                "数据体量为轻度（不足10小时且活跃不足15天）：务必保持轻盈、坦诚、有观察感的语气，把重点放在“初见线索”和具体曲目上，严禁空洞煽情或夸大成“跨越山海的史诗”。"
            }
            AnnualDataTier.STANDARD -> if (isEn) {
                "Data tier is STANDARD. Connect concrete months, hours, and tracks naturally with restrained editorial elegance."
            } else {
                "数据体量为标准：用温柔克制的音乐杂志编辑口吻，把具体月份、时段与曲目变化自然串联成线索，不堆砌形容词。"
            }
            AnnualDataTier.DEEP -> if (isEn) {
                "Data tier is DEEP. Highlight turning points across months, circadian habits, and sonic contrasts with vivid specificity."
            } else {
                "数据体量为深度：重点捕捉月度转折、昼夜作息反差与曲风/执念线索，写出让听众觉得“被看穿”的真实细节。"
            }
        }
        val lensRule = when (digest.lens) {
            AnnualNarrativeLens.RADIO_DJ -> if (isEn) {
                "Editorial persona: Late-Night Radio DJ — warm, atmospheric, observant, unhurried, attentive to mood and night air."
            } else {
                "编辑视角：深夜音乐电台 DJ — 温柔、有画面感、善用时段与旋律情绪串讲，但克制不矫情。"
            }
            AnnualNarrativeLens.SHARP_CRITIC -> if (isEn) {
                "Editorial persona: Witty Music Critic — affectionate roast of loop obsessions, skip rates, or odd listening shifts; clever and candid, never mean."
            } else {
                "编辑视角：毒舌乐评人 — 善意吐槽ta的单曲循环执念、高跳过率或作息反差，一针见血、风趣俏皮，绝不恶意贬低。"
            }
            AnnualNarrativeLens.ARCHIVIST -> if (isEn) {
                "Editorial persona: Cool Sound Archivist — minimalist, crisp cataloger's notes; avoid exclamation marks and sentimentality, focus on structure and sonic texture."
            } else {
                "编辑视角：冷静声音档案员 — 极简、克制、如展览目录或建筑笔记般的短句，少用感叹号，聚焦结构、比例与听觉质感。"
            }
        }

        val systemPrompt = if (isEn) {
            """
You are writing personalized chapter liner notes for a listener's ${digest.year} Year in Music.
Hard rules:
1. $lensRule
2. $toneRule
3. FACT-GROUNDING: Use ONLY facts, track names, artists, dates, and numbers present in the digest. Never invent songs, events, or numbers.
4. NO CLICHES: Avoid generic filler like "music healed your soul" or "you sailed through an ocean of melodies". Every note must cite at least one concrete detail from the digest.
5. LYRIC ECHO: Only output `lyricEcho` if `lyricCandidates` is non-empty. `lyricEcho.quote` MUST be copied verbatim from one candidate's `lines`, and `lyricEcho.mediaId` must match that candidate. If unsure or `lyricCandidates` is empty, set `lyricEcho` to null.
6. Output ONLY a valid JSON object matching this exact schema (concise English, no markdown outside JSON):
{
  "prologueNote": "1-2 sentences (<= 180 chars) about how the year started and overall scale",
  "rhythmNote": "1-2 sentences (<= 180 chars) connecting monthly shifts, peak day/month, or circadian peak hour",
  "habitsNote": "1-2 sentences (<= 180 chars) interpreting completion/skip ratio, lossless share, source preference, or latest night play",
  "personaNote": "1-2 sentences (<= 180 chars) explaining why the sonic persona fits this listener",
  "finaleLetter": "2-3 sentences (<= 300 chars) as a closing note carrying this year's taste forward",
  "lyricEcho": {
    "mediaId": "exact candidate mediaId",
    "quote": "exact verbatim line from candidate lines",
    "reflection": "1 short sentence (<= 100 chars) tying this lyric to the listener's habit"
  }
}
            """.trimIndent()
        } else {
            """
你正在为听众撰写 ${digest.year} 年度听歌报告的章节旁白与年度短笺。
必须严格遵守以下原则：
1. $lensRule
2. $toneRule
3. 事实锚定（严禁编造）：只允许使用摘要中真实出现的歌名、歌手、月份、日期和数字，绝不虚构未出现的歌曲或经历。
4. 拒绝假大空鸡汤：禁止出现“音乐海洋”“治愈心灵的港湾”等放之四海而皆准的套话；每段旁白都必须落到摘要里的具体细节（某首歌、某个月、某类作息或收听习惯）。
5. 真实歌词题记（lyricEcho）：仅当摘要里提供了 `lyricCandidates` 时才输出；其中的 `quote` 必须**逐字原样摘自**候选歌词 `lines` 中的某一句，`mediaId` 必须与该候选完全一致。若没有提供候选或无合适句子，请将 `lyricEcho` 设为 null。
6. 只输出合法 JSON 对象，不要附加额外解释：
{
  "prologueNote": "1-2 句（<= 85 字），结合首播时刻与全年体量定下开篇基调",
  "rhythmNote": "1-2 句（<= 85 字），串联月度曲线起伏、巅峰日/月或昼夜作息节律",
  "habitsNote": "1-2 句（<= 85 字），解读完播与跳过反差、音源偏好、无损比例或最晚深夜时刻",
  "personaNote": "1-2 句（<= 85 字），阐释为什么年度声音人格恰好概括了ta这一年的听歌状态",
  "finaleLetter": "2-3 句（<= 140 字），写给听众的年度收尾短笺，承接下一年",
  "lyricEcho": {
    "mediaId": "候选中的原样 mediaId",
    "quote": "逐字摘自候选 lines 的真实歌词原句",
    "reflection": "1 句短评（<= 45 字），把这句词和ta的循环/深夜听歌习惯联系起来"
  }
}
            """.trimIndent()
        }

        val userPrompt = buildString {
            appendLine("=== LISTENING DIGEST (${digest.year}) ===")
            appendLine("tier=${digest.dataTier.name}, totalHours=${digest.totalHoursText}h, plays=${digest.playCount}, activeDays=${digest.activeDays}, uniqueTracks=${digest.uniqueTracks}, uniqueArtists=${digest.uniqueArtists}, newDiscoveries=${digest.newDiscoveries}")
            appendLine("completion=${digest.completionPercent}%, skip=${digest.skipPercent}%, lossless=${digest.losslessPercent}%, persona=${digest.personaId.name}")
            digest.peakHour?.let { appendLine("peakHour=${pad2(it)}:00") }
            digest.peakMonth?.let { appendLine("peakMonth=$it") }
            digest.peakDaySummary?.let { appendLine("peakDay=$it") }
            if (digest.longestStreakDays > 0) appendLine("longestStreakDays=${digest.longestStreakDays}")
            digest.firstTrack?.let { appendLine("firstTrack=$it") }
            digest.latestTrack?.let { appendLine("latestTrack=$it") }
            digest.latestNightTrack?.let { appendLine("latestNightTrack=$it") }
            if (digest.topTracks.isNotEmpty()) appendLine("topTracks=${digest.topTracks.joinToString(" | ")}")
            if (digest.topArtists.isNotEmpty()) appendLine("topArtists=${digest.topArtists.joinToString(" | ")}")
            if (digest.monthlyArc.isNotEmpty()) appendLine("monthlyArc=${digest.monthlyArc.joinToString(" | ")}")
            if (digest.dominantSources.isNotEmpty()) appendLine("sources=${digest.dominantSources.joinToString(", ")}")
            if (digest.trackTags.isNotEmpty()) {
                appendLine("trackTags:")
                digest.trackTags.forEach { hint ->
                    val parts = listOfNotNull(
                        hint.styles.takeIf { it.isNotEmpty() }?.joinToString("/"),
                        hint.moods.takeIf { it.isNotEmpty() }?.joinToString("/"),
                        hint.scenes.takeIf { it.isNotEmpty() }?.joinToString("/"),
                        hint.era,
                    ).joinToString(" · ")
                    appendLine("- 《${hint.trackName}》: $parts")
                }
            }
            if (digest.lyricCandidates.isNotEmpty()) {
                appendLine("lyricCandidates:")
                digest.lyricCandidates.forEach { cand ->
                    appendLine("- mediaId=\"${cand.mediaId}\" track=\"《${cand.trackName}》- ${cand.artist}\" (${cand.contextLabel}):")
                    cand.lines.forEach { line -> appendLine("  * $line") }
                }
            } else {
                appendLine("lyricCandidates: [] (must return lyricEcho: null)")
            }
        }
        return systemPrompt to userPrompt
    }

    /**
     * 解析并严格校验 LLM 返回的 JSON。
     *
     * 防幻觉与部分降级规则：
     * - 无效或缺失的字段回填 [fallback] 的对应真实本地文案；
     * - 若可用字段不足 2 项或 JSON 无法解析，返回 null（由上层无缝使用完整本地叙事）；
     * - `lyricEcho` 必须通过候选 `mediaId`（或唯一曲名）+ 原文子串校验，否则剥除或回退。
     */
    fun parseAndValidate(
        rawResponse: String,
        digest: AnnualAiDigest,
        fallback: AnnualAiNarrative,
        model: String,
        generatedAtMs: Long,
    ): AnnualAiNarrative? {
        val jsonText = extractJsonObject(rawResponse) ?: return null
        val obj = runCatching { lenientJson.parseToJsonElement(jsonText).jsonObject }.getOrNull()
            ?: return null

        val rawPrologue = cleanNarrativeField(obj.str("prologueNote"), maxChars = if (digest.language == "en") 220 else 130)
        val rawRhythm = cleanNarrativeField(obj.str("rhythmNote"), maxChars = if (digest.language == "en") 220 else 130)
        val rawHabits = cleanNarrativeField(obj.str("habitsNote"), maxChars = if (digest.language == "en") 220 else 130)
        val rawPersona = cleanNarrativeField(obj.str("personaNote"), maxChars = if (digest.language == "en") 220 else 130)
        val rawFinale = cleanNarrativeField(obj.str("finaleLetter"), maxChars = if (digest.language == "en") 360 else 210)

        val validCount = listOf(rawPrologue, rawRhythm, rawHabits, rawPersona, rawFinale).count { it != null }
        if (validCount < 2) return null

        val validatedEcho = validateLyricEcho(obj["lyricEcho"] as? JsonObject, digest) ?: fallback.lyricEcho

        return AnnualAiNarrative(
            year = digest.year,
            language = digest.language,
            lens = digest.lens,
            source = AnnualNarrativeSource.AI,
            dataTier = digest.dataTier,
            model = model.trim(),
            digestHash = digest.digestHash,
            generatedAtMs = generatedAtMs,
            prologueNote = rawPrologue ?: fallback.prologueNote,
            rhythmNote = rawRhythm ?: fallback.rhythmNote,
            habitsNote = rawHabits ?: fallback.habitsNote,
            personaNote = rawPersona ?: fallback.personaNote,
            finaleLetter = rawFinale ?: fallback.finaleLetter,
            lyricEcho = validatedEcho,
        )
    }

    internal fun validateLyricEcho(
        obj: JsonObject?,
        digest: AnnualAiDigest,
    ): AnnualLyricEcho? {
        if (obj == null || digest.lyricCandidates.isEmpty()) return null
        val rawMediaId = obj.str("mediaId").orEmpty().trim()
        val rawQuote = obj.str("quote").orEmpty().trim()
        if (rawQuote.isBlank()) return null

        val candidate = digest.lyricCandidates.firstOrNull { it.mediaId == rawMediaId }
            ?: digest.lyricCandidates.singleOrNull()
            ?: return null

        val matchedOriginalQuote = matchVerbatimLyric(rawQuote, candidate.lines) ?: return null
        val reflection = cleanNarrativeField(
            obj.str("reflection"),
            maxChars = if (digest.language == "en") 120 else 68,
        ) ?: candidate.contextLabel

        return AnnualLyricEcho(
            mediaId = candidate.mediaId,
            trackName = candidate.trackName,
            artist = candidate.artist,
            quote = matchedOriginalQuote,
            reflection = reflection,
        )
    }

    internal fun matchVerbatimLyric(rawQuote: String, candidateLines: List<String>): String? {
        val normQuote = normalizeForLyricMatch(rawQuote)
        if (normQuote.length < 3) return null

        // 1. 精确单行或包含于单行
        for (line in candidateLines) {
            val normLine = normalizeForLyricMatch(line)
            if (normLine == normQuote || (normQuote.length >= 5 && normLine.contains(normQuote))) {
                return line
            }
            if (normLine.length >= 5 && normQuote.contains(normLine)) {
                return line
            }
        }
        // 2. 相邻两行拼合匹配（防止模型摘了一对连续歌词）
        for (i in 0 until candidateLines.size - 1) {
            val combinedOriginal = "${candidateLines[i]} / ${candidateLines[i + 1]}"
            val combinedNorm = normalizeForLyricMatch(candidateLines[i] + candidateLines[i + 1])
            if (combinedNorm == normQuote || (normQuote.length >= 8 && combinedNorm.contains(normQuote))) {
                return combinedOriginal
            }
        }
        return null
    }

    /** 零失落本地确定性叙事：按当前视角（电台 DJ / 毒舌乐评 / 档案员）产出同样言之有物的真实洞察。 */
    fun buildDeterministicNarrative(
        report: AnnualReportData,
        digest: AnnualAiDigest,
        generatedAtMs: Long = 0L,
    ): AnnualAiNarrative {
        val isEn = digest.language == "en"
        val topTrack = report.topTracks.firstOrNull()
        val topArtist = report.topArtists.firstOrNull()
        val first = report.firstPlay
        val night = report.latestNightPlay
        val pm = report.peakMonth
        val ph = report.peakHour

        val prologueNote = when (digest.lens) {
            AnnualNarrativeLens.RADIO_DJ -> if (isEn) {
                buildString {
                    if (first != null) append("Your ${report.year} soundtrack began on ${first.dateKey} with “${first.name}”. ")
                    when (digest.dataTier) {
                        AnnualDataTier.LIGHT ->
                            append("Across ${report.activeDays} active days you gathered ${report.uniqueTrackCount} distinct tracks—every early favorite leaves a clear clue.")
                        AnnualDataTier.STANDARD ->
                            append("Over ${digest.totalHoursText} hours and ${report.activeDays} days, ${report.uniqueTrackCount} songs quietly mapped your year.")
                        AnnualDataTier.DEEP ->
                            append("${digest.totalHoursText} hours across ${report.activeDays} active days turned ${report.uniqueTrackCount} tracks into an unmistakable personal archive.")
                    }
                }
            } else {
                buildString {
                    if (first != null) append("${report.year} 年的第一声从 ${first.dateKey} 的《${first.name}》响起。")
                    when (digest.dataTier) {
                        AnnualDataTier.LIGHT ->
                            append("在已记录的 ${report.activeDays} 天里共听过 ${report.uniqueTrackCount} 首作品，虽然篇幅还轻，但偏好已经初露端倪。")
                        AnnualDataTier.STANDARD ->
                            append("这 ${digest.totalHoursText} 小时与 ${report.activeDays} 个听歌日，把 ${report.uniqueTrackCount} 首旋律折进了这一年的记忆里。")
                        AnnualDataTier.DEEP ->
                            append("累计 ${digest.totalHoursText} 小时、跨越 ${report.activeDays} 天的高频陪伴，让 ${report.uniqueTrackCount} 首曲目长成了你的声音年鉴。")
                    }
                }
            }
            AnnualNarrativeLens.SHARP_CRITIC -> if (isEn) {
                val loopPart = topTrack?.let { "“${it.name}” alone took ${it.playCount} plays—subtle is not the word. " }.orEmpty()
                "${digest.totalHoursText} hours across ${report.uniqueTrackCount} tracks in ${report.year}. $loopPart"
            } else {
                val loopPart = topTrack?.let { "光是一首《${it.name}》就刷了 ${it.playCount} 遍，专一得毫不掩饰。" }.orEmpty()
                "${report.year} 年一共听了 ${digest.totalHoursText} 小时、${report.uniqueTrackCount} 首歌。$loopPart"
            }
            AnnualNarrativeLens.ARCHIVIST -> if (isEn) {
                "Archive ${report.year}: ${digest.totalHoursText}h logged across ${report.activeDays} days, ${report.uniqueTrackCount} unique tracks, ${report.uniqueArtistCount} artists."
            } else {
                "${report.year} 年声音档案：累计 ${digest.totalHoursText} 小时，活跃 ${report.activeDays} 日，收录 ${report.uniqueTrackCount} 首曲目与 ${report.uniqueArtistCount} 位音乐人。"
            }
        }

        val rhythmNote = when (digest.lens) {
            AnnualNarrativeLens.RADIO_DJ -> if (isEn) {
                buildString {
                    if (pm != null) {
                        val topM = report.monthly.firstOrNull { it.month == pm }?.topTrackName?.let { " around “$it”" }.orEmpty()
                        append("Month $pm carried the heaviest rotation$topM. ")
                    }
                    if (ph != null) {
                        append("Your ears lit up most around ${pad2(ph)}:00")
                        if (report.longestStreak.days >= 3) append(", anchored by a ${report.longestStreak.days}-day listening streak.")
                        else append(".")
                    } else if (report.longestStreak.days >= 3) {
                        append("Your longest unbroken run lasted ${report.longestStreak.days} days.")
                    }
                }.ifBlank { "Your listening rhythm shifted smoothly across the year." }
            } else {
                buildString {
                    if (pm != null) {
                        val topM = report.monthly.firstOrNull { it.month == pm }?.topTrackName?.let { "，当时循环最多的是《$it》" }.orEmpty()
                        append("${pm} 月是你聆听最浓密的一段时光$topM。")
                    }
                    if (ph != null) {
                        append("全天最常按下播放的时刻落在 ${pad2(ph)}:00 前后")
                        if (report.longestStreak.days >= 3) append("，最长连续不断听歌达 ${report.longestStreak.days} 天。")
                        else append("。")
                    } else if (report.longestStreak.days >= 3) {
                        append("这一年你曾连续 ${report.longestStreak.days} 天都有旋律相伴。")
                    }
                }.ifBlank { "这一年的聆听节律在四季与昼夜之间自然起伏。" }
            }
            AnnualNarrativeLens.SHARP_CRITIC -> if (isEn) {
                val monthBit = pm?.let { "Month $it was practically a marathon, " } ?: ""
                val hourBit = ph?.let { "and ${pad2(it)}:00 was clearly your danger hour for hitting replay." } ?: "with clear seasonal mood swings."
                "$monthBit$hourBit"
            } else {
                val monthBit = pm?.let { "${it} 月的听歌曲线几乎拉满，" } ?: ""
                val hourBit = ph?.let { "每天 ${pad2(it)}:00 则是你最容易一首接一首停不下来的高危时段。" } ?: "四季的听歌热情起伏相当直白。"
                "$monthBit$hourBit"
            }
            AnnualNarrativeLens.ARCHIVIST -> if (isEn) {
                val pMonth = pm?.let { "Peak month: M$it." } ?: ""
                val pHour = ph?.let { " Peak hour: ${pad2(it)}:00." } ?: ""
                val streak = if (report.longestStreak.days >= 2) " Longest streak: ${report.longestStreak.days} days." else ""
                "$pMonth$pHour$streak".trim().ifBlank { "Uniform distribution across months." }
            } else {
                val pMonth = pm?.let { "峰值月份为 ${it} 月" } ?: "月度分布平稳"
                val pHour = ph?.let { "，主频时段 ${pad2(it)}:00" } ?: ""
                val streak = if (report.longestStreak.days >= 2) "，最长连续记录 ${report.longestStreak.days} 天" else ""
                "$pMonth$pHour$streak。"
            }
        }

        val habitsNote = when (digest.lens) {
            AnnualNarrativeLens.RADIO_DJ -> if (isEn) {
                buildString {
                    append("${digest.completionPercent}% of plays finished cleanly vs. ${digest.skipPercent}% skipped. ")
                    if (digest.losslessPercent >= 40) append("${digest.losslessPercent}% of your listening ran in lossless or Hi-Res quality. ")
                    if (night != null) append("The latest midnight session stayed up to ${pad2(night.hour)}:${pad2(night.minute)} with “${night.name}”.")
                }.trim()
            } else {
                buildString {
                    append("整年完播率 ${digest.completionPercent}%、跳过率 ${digest.skipPercent}%")
                    if (digest.completionPercent >= 75) append("，遇到合拍的歌很少中途切走。") else append("，遇到不合心意的歌也很果断。")
                    if (digest.losslessPercent >= 40) append("无损 / Hi-Res 占到 ${digest.losslessPercent}%，你对细节颇有要求。")
                    else if (night != null) append("最晚一次戴上耳机停在 ${night.dateKey} ${pad2(night.hour)}:${pad2(night.minute)} 的《${night.name}》。")
                }
            }
            AnnualNarrativeLens.SHARP_CRITIC -> if (isEn) {
                val skipVerdict = if (digest.skipPercent >= 25) "${digest.skipPercent}% skip rate—you have zero patience for a slow intro." else "Only ${digest.skipPercent}% skipped; remarkably polite to your queue."
                val nightVerdict = night?.let { " Also, listening to “${it.name}” at ${pad2(it.hour)}:${pad2(it.minute)}? Sleep was clearly optional." }.orEmpty()
                "$skipVerdict$nightVerdict"
            } else {
                val skipVerdict = if (digest.skipPercent >= 25) "跳过率 ${digest.skipPercent}%，前奏稍微慢半拍就难逃切歌命运。" else "完播率高达 ${digest.completionPercent}%，你对歌单的耐心远超大多数人。"
                val nightVerdict = night?.let { "顺带一提，${night.dateKey} ${pad2(it.hour)}:${pad2(it.minute)} 还在听《${it.name}》，睡眠显然排在第二位。" }.orEmpty()
                "$skipVerdict$nightVerdict"
            }
            AnnualNarrativeLens.ARCHIVIST -> if (isEn) {
                "Completion ${digest.completionPercent}% · Skip ${digest.skipPercent}% · Lossless ${digest.losslessPercent}%."
            } else {
                "完播率 ${digest.completionPercent}%，跳过率 ${digest.skipPercent}%，无损规格占比 ${digest.losslessPercent}%。"
            }
        }

        val personaNote = when (digest.lens) {
            AnnualNarrativeLens.RADIO_DJ -> if (isEn) {
                val radar = report.persona.radar
                val topAxis = listOf(
                    "night-owl depth" to radar.nocturnal,
                    "curious discovery" to radar.exploration,
                    "loyal replay" to radar.loyalty,
                    "full-track immersion" to radar.immersion,
                ).maxByOrNull { it.second }?.first ?: "balanced rhythm"
                val artistPart = topArtist?.let { "Led by ${it.name} (${it.sharePercent}% share), your " } ?: "Your "
                "${artistPart}strongest trait this year is $topAxis."
            } else {
                val radar = report.persona.radar
                val topAxis = listOf(
                    "夜行深度" to radar.nocturnal,
                    "探索广度" to radar.exploration,
                    "专一执念" to radar.loyalty,
                    "沉浸完整度" to radar.immersion,
                ).maxByOrNull { it.second }?.first ?: "均衡节律"
                val artistPart = topArtist?.let { "在 ${it.name}（占比 ${it.sharePercent}%）的领衔下，" } ?: ""
                "${artistPart}你今年最鲜明的底色是「$topAxis」。"
            }
            AnnualNarrativeLens.SHARP_CRITIC -> if (isEn) {
                topArtist?.let {
                    "${it.name} claimed ${it.sharePercent}% of your year—that's less a casual favorite and more a standing subscription."
                } ?: "Balanced enough to keep the algorithm guessing."
            } else {
                topArtist?.let {
                    "${it.name} 一个人拿走了你全年 ${it.sharePercent}% 的耳朵时间，与其说是喜欢，不如说是全年包场。"
                } ?: "曲风和歌手分布很平均，推荐算法大概也猜不透你下一秒想听什么。"
            }
            AnnualNarrativeLens.ARCHIVIST -> if (isEn) {
                val artistPart = topArtist?.let { "Primary artist: ${it.name} (${it.sharePercent}%)." } ?: ""
                "Classification: ${report.persona.id.name.lowercase().replace('_', ' ')}. $artistPart".trim()
            } else {
                val artistPart = topArtist?.let { "核心音乐人 ${it.name}（${it.sharePercent}%）构成年度重心。" } ?: ""
                "四维模型判定主轴稳定。$artistPart".trim()
            }
        }

        val finaleLetter = when (digest.lens) {
            AnnualNarrativeLens.RADIO_DJ -> if (isEn) {
                buildString {
                    if (topTrack != null && topArtist != null) {
                        append("In ${report.year}, “${topTrack.name}” and ${topArtist.name} stayed closest to your routine, alongside ${report.newDiscoveryCount} newly discovered tracks. ")
                    } else {
                        append("In ${report.year}, ${report.newDiscoveryCount} new tracks entered your world. ")
                    }
                    append(
                        when (digest.dataTier) {
                            AnnualDataTier.LIGHT -> "Keep this compact archive as a starting point—there is plenty of room for next year's favorites."
                            AnnualDataTier.STANDARD -> "Save these echoes into a playlist, and let the next year begin from the moods you kept."
                            AnnualDataTier.DEEP -> "Every replay and late-night pause has already been bound into ${report.year}; carry the best resonance into the year ahead."
                        },
                    )
                }
            } else {
                buildString {
                    if (topTrack != null && topArtist != null) {
                        append("${report.year} 年里，${topArtist.name} 与《${topTrack.name}》陪你走过了最多时刻，同时你还邂逅了 ${report.newDiscoveryCount} 首新歌。")
                    } else {
                        append("${report.year} 年里，你一共邂逅了 ${report.newDiscoveryCount} 首新歌。")
                    }
                    append(
                        when (digest.dataTier) {
                            AnnualDataTier.LIGHT -> "把这份轻盈的声音档案先存好，下一年的热爱还有很长的篇幅。"
                            AnnualDataTier.STANDARD -> "不妨把这些高频旋律收进歌单，让下一年的第一首歌从今年的余韵里继续。"
                            AnnualDataTier.DEEP -> "那些深夜循环与巅峰时刻都已稳稳装订在 ${report.year}，带着这份品味继续听见下一年吧。"
                        },
                    )
                }
            }
            AnnualNarrativeLens.SHARP_CRITIC -> if (isEn) {
                val trackRef = topTrack?.let { "“${it.name}”" } ?: "your top replays"
                "Verdict for ${report.year}: you wore out $trackRef, discovered ${report.newDiscoveryCount} fresh tracks, and refused to settle. Spin the Next Chapter Mix below so ${report.year + 1} doesn't just copy-paste your old queue."
            } else {
                val trackRef = topTrack?.let { "《${it.name}》" } ?: "几首循环曲"
                "${report.year} 年终审判：把${trackRef}盘出了包浆，也顺手挖了 ${report.newDiscoveryCount} 首新宝藏。点一下旁边的跨年续章歌单，别让 ${report.year + 1} 年的播放列表只是今年复制粘贴。"
            }
            AnnualNarrativeLens.ARCHIVIST -> if (isEn) {
                "Entry ${report.year} closed: ${report.newDiscoveryCount} new discoveries recorded across ${report.uniqueAlbumCount} albums. Proceed to the Next Chapter Mix for ${report.year + 1}."
            } else {
                "${report.year} 年度索引归档完毕：新增 ${report.newDiscoveryCount} 首曲目，涉猎 ${report.uniqueAlbumCount} 张专辑。可基于本年指纹生成 ${report.year + 1} 续章歌单。"
            }
        }

        val lyricEcho = pickDeterministicLyricEcho(digest)

        return AnnualAiNarrative(
            year = report.year,
            language = digest.language,
            lens = digest.lens,
            source = AnnualNarrativeSource.LOCAL_DETERMINISTIC,
            dataTier = digest.dataTier,
            model = "",
            digestHash = digest.digestHash,
            generatedAtMs = generatedAtMs,
            prologueNote = prologueNote,
            rhythmNote = rhythmNote,
            habitsNote = habitsNote,
            personaNote = personaNote,
            finaleLetter = finaleLetter,
            lyricEcho = lyricEcho,
        )
    }

    internal fun pickDeterministicLyricEcho(digest: AnnualAiDigest): AnnualLyricEcho? {
        val candidate = digest.lyricCandidates.firstOrNull { it.lines.isNotEmpty() } ?: return null
        // 优先挑选中段且长度适中的句子，避开首尾常见重复或过短句
        val pool = candidate.lines
        val preferred = pool
            .drop((pool.size / 4).coerceAtMost((pool.size - 1).coerceAtLeast(0)))
            .firstOrNull { it.length in 8..36 }
            ?: pool.firstOrNull { it.length >= 6 }
            ?: pool.first()
        return AnnualLyricEcho(
            mediaId = candidate.mediaId,
            trackName = candidate.trackName,
            artist = candidate.artist,
            quote = preferred,
            reflection = candidate.contextLabel,
        )
    }

    internal fun normalizeForLyricMatch(raw: String): String = buildString(raw.length) {
        for (ch in raw.lowercase()) {
            if (ch.isLetterOrDigit() || ch.code in 0x4E00..0x9FFF || ch.code in 0x3040..0x30FF || ch.code in 0xAC00..0xD7AF) {
                append(ch)
            }
        }
    }

    private fun extractJsonObject(raw: String): String? {
        val trimmed = raw.trim()
        val fenceStripped = if (trimmed.startsWith("```")) {
            trimmed.substringAfter('\n', trimmed)
                .substringBeforeLast("```")
                .trim()
        } else {
            trimmed
        }
        val start = fenceStripped.indexOf('{')
        val end = fenceStripped.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        return fenceStripped.substring(start, end + 1)
    }

    private fun cleanNarrativeField(raw: String?, maxChars: Int): String? {
        val cleaned = raw?.replace("\r", " ")?.replace("\n", " ")?.replace(Regex("\\s+"), " ")?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: return null
        if (cleaned.lowercase() in placeholderPhrases) return null
        if (cleaned.length < 6) return null
        return if (cleaned.length <= maxChars) cleaned else cleaned.take(maxChars - 1).trimEnd() + "…"
    }

    private fun JsonObject.str(key: String): String? =
        (this[key]?.jsonPrimitive)?.contentOrNull

    private fun formatHoursDecimal(ms: Long): String {
        val tenths = ((ms * 10.0) / 3_600_000.0).roundToInt().coerceAtLeast(0)
        val whole = tenths / 10
        val frac = tenths % 10
        return if (frac == 0) whole.toString() else "$whole.$frac"
    }

    private fun pad2(v: Int): String = if (v < 10) "0$v" else v.toString()
}
