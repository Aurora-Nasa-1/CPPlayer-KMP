package cp.player.core.lyrics

import cp.player.core.playback.SyncedLyricLine
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong

/**
 * 行级歌词 → 逐字（Karaoke）时间戳的合成器。
 *
 * ## 一句话原理
 * 标准 LRC 只给了「这一行什么时候开始唱」，没给字界。合成器做三件事：
 * 1. **切**：把行文本切成歌唱 token（汉字 / 假名 / 英文词 / 促音 / 长音 / 标点），
 *    并按标点注入气口 —— 见 [tokenize]；
 * 2. **分**：算出每个 token 的时值需求 `demand = onsetMs + releaseMs + weight × vowelUnit`；
 * 3. **配**：把这一行的时长**整数配平**地分下去，保证不越界、不重叠、不出现零长段。
 *
 * ## 与「真逐字」的关系
 * - 原生带 `words` 的行**一律原样保留**（逐行降级，不是整首放弃）；
 * - 重复段落（相似行簇）若存在真逐字行，按比例直接复用其节奏轮廓；
 * - 否则优先使用同段落内邻近真逐字行做局部锚点（见 [calibrateLocalAnchor]），
 *   结合去偏后的滑窗局部语速与全曲语速规划行时长。
 *
 * ## 呈现层不在本文件
 * 三种语言的咬音差异（声母暗区 / 拍等时 / 词尾收势）在 [KaraokeArticulation]；
 * 词表在 [PinyinTimingTable]、[KanjiMoraTable] 与 [EnglishLexiconTable]（均由 `scripts/` 生成）。
 */
/** 异常长时间歌词行的成因。 */
enum class LongLineReason {
    /** 行后接长间奏/过门：到下一行的跨度远大于按字数估算的应唱时长。 */
    INTERLUDE_GAP,

    /** 行带明确 `endTime`，但结束点把间奏/尾奏留白也包进来了。 */
    EXPLICIT_END_STRETCH,

    /** 末行（无下一行时间戳）的明确 `endTime` 延伸到片尾留白。 */
    TRAILING_TAIL,
}

/**
 * 一条「异常长时间歌词」标记。
 *
 * @property lineIndex 歌词行下标（对应输入列表）
 * @property startMs 行开始时间
 * @property spanMs 行窗口（到下一行或明确结束点）跨度
 * @property expectedSingMs 按字数与全曲语速估算的应唱时长
 * @property reason 判定成因
 */
data class LongLineAnomaly(
    val lineIndex: Int,
    val startMs: Long,
    val spanMs: Long,
    val expectedSingMs: Long,
    val reason: LongLineReason,
)

/** 智能逐字合成结果与异常长时间行标记。 */
data class KaraokeSynthesisReport(
    val lines: List<SyncedLyricLine>,
    val anomalies: List<LongLineAnomaly>,
)

object SmartKaraokeLrcSynthesizer {

    /** 一个字形至少要亮这么久（更短的会让高亮看起来在闪）。 */
    private const val MIN_VISIBLE_MS = 80L

    /** 再短的窗口也要给足，否则整行会「挤」在一起。 */
    private const val MIN_SINGING_MS = 300L

    /** 行尾必须给下一行留出的安全距离。 */
    private const val SAFE_TAIL_MS = 120L

    /** 末字延长音的上限（再长就不像拖音，像卡住了）。 */
    private const val MAX_TAIL_MS = 1_200L

    /** 未能估算全曲典型行跨度时的兜底行长。 */
    private const val DEFAULT_LAST_LINE_SPAN_MS = 3_800L

    /** 离群间奏判据：跨度超过邻域中位数的该倍数时不进入语速样本。 */
    private const val INTERLUDE_SPAN_RATIO = 1.8f

    /** 缺少语速样本时的默认单字时长（毫秒）。 */
    private const val DEFAULT_TEMPO_MS = 340f

    /** 异常长时间行判据：窗口跨度须超过应唱时长的该倍数。 */
    private const val ANOMALY_EXPECTED_RATIO = 1.8f

    /** 异常长时间行判据：超出应唱时长的最小绝对量。 */
    private const val ANOMALY_MIN_EXCESS_MS = 1_500L

    /** 无原曲分析时的保守截断：歌唱窗口最多按应唱时长的该倍数收口。 */
    private const val ANOMALY_WINDOW_CAP_RATIO = 1.35f

    /**
     * 可校准的合成参数集（由离线评估工具拟合默认值）。
     */
    internal data class SynthesisTuning(
        val plannedWeight: Float = 0.45f,
        val typicalWeight: Float = 0.90f,
        val anchorWeight: Float = 1.15f,
        val phraseBoundaryWeight: Float = 0.05f,
        val clusterMedianWeight: Float = 0.80f,
        val explicitEndWeight: Float = 4.50f,
        val caesuraStandardMs: Long = CAESURA_STANDARD_MS,
        val caesuraStrongMs: Long = CAESURA_STRONG_MS,
        val caesuraCjkSpaceMs: Long = CAESURA_CJK_SPACE_MS,
        val caesuraWordSpaceMs: Long = CAESURA_WORD_SPACE_MS,
        val caesuraLongSpaceMs: Long = CAESURA_LONG_SPACE_MS,
        val lineStartOffsetMs: Long = 50L,
        val zhOnsetMs: LongArray = KaraokeArticulation.ZH_ONSET_MS,
        val zhFinalWeight: FloatArray = KaraokeArticulation.ZH_FINAL_WEIGHT,
    )

    internal val DEFAULT_TUNING = SynthesisTuning()

    /**
     * 把整首行级歌词升级为逐字歌词。
     *
     * 已经带 `words` 的行原样返回；空白行原样返回；其余结合全曲与局部语速、段落边界、
     * 相似行簇以及已有 `endTime` 合成。异常超长行会保守截断歌唱窗口，避免整行被拖进间奏/片尾留白。
     */
    fun synthesize(lines: List<SyncedLyricLine>): List<SyncedLyricLine> =
        synthesizeWithReport(lines).lines

    /**
     * 合成并返回异常长时间行标记，供原曲能量分析进一步校直歌唱结束点。
     */
    fun synthesizeWithReport(lines: List<SyncedLyricLine>): KaraokeSynthesisReport {
        if (lines.isEmpty()) return KaraokeSynthesisReport(emptyList(), emptyList())
        if (lines.all { it.words.isNotEmpty() }) return KaraokeSynthesisReport(lines, emptyList())
        val context = buildSongContext(lines, DEFAULT_TUNING)
        val anomalies = detectLongLineAnomalies(context, DEFAULT_TUNING)
        val synthesized = synthesizeWithContext(lines, context, DEFAULT_TUNING, emptyMap(), anomalies)
        return KaraokeSynthesisReport(synthesized, anomalies)
    }

    /**
     * 仅检测「异常长时间歌词」行，不执行完整合成。
     *
     * 判据：行窗口（到下一行或明确 `endTime`）显著大于该行按字数与全曲语速估算的应唱时长。
     */
    fun detectLongLineAnomalies(lines: List<SyncedLyricLine>): List<LongLineAnomaly> {
        if (lines.isEmpty() || lines.all { it.words.isNotEmpty() }) return emptyList()
        return detectLongLineAnomalies(buildSongContext(lines, DEFAULT_TUNING), DEFAULT_TUNING)
    }

    /**
     * 使用外部（原曲能量分析）给出的行结束点提示重新合成：
     * 命中提示的行以 [endHints] 的毫秒值作为实际歌唱结束点，其余行保持默认行为。
     */
    fun synthesizeWithHints(
        lines: List<SyncedLyricLine>,
        endHints: Map<Int, Long>,
    ): List<SyncedLyricLine> {
        if (lines.isEmpty()) return emptyList()
        if (endHints.isEmpty()) return synthesize(lines)
        if (lines.all { it.words.isNotEmpty() }) return lines
        val context = buildSongContext(lines, DEFAULT_TUNING)
        val anomalies = detectLongLineAnomalies(context, DEFAULT_TUNING)
        return synthesizeWithContext(lines, context, DEFAULT_TUNING, endHints, anomalies)
    }

    internal fun synthesize(
        lines: List<SyncedLyricLine>,
        tuning: SynthesisTuning,
    ): List<SyncedLyricLine> {
        if (lines.isEmpty()) return emptyList()
        // 快路径：整首都已经是逐字，什么都不用做
        if (lines.all { it.words.isNotEmpty() }) return lines
        val context = buildSongContext(lines, tuning)
        val anomalies = detectLongLineAnomalies(context, tuning)
        return synthesizeWithContext(lines, context, tuning, emptyMap(), anomalies)
    }

    private fun synthesizeWithContext(
        lines: List<SyncedLyricLine>,
        context: SongContext,
        tuning: SynthesisTuning,
        endHints: Map<Int, Long>,
        anomalies: List<LongLineAnomaly>,
    ): List<SyncedLyricLine> {
        val anomalyByIndex = anomalies.associateBy { it.lineIndex }
        return lines.mapIndexed { index, line ->
            if (line.words.isNotEmpty()) line
            else synthesizeLine(
                index = index,
                line = line,
                next = lines.getOrNull(index + 1),
                context = context,
                tuning = tuning,
                endHintMs = endHints[index],
                anomaly = anomalyByIndex[index],
            )
        }
    }

    // ============ 音节单位 ============

    /**
     * 统计单个 token 的歌唱音节单位数：
     * - 汉字 / 假名 / 长音符 / 促音 计 1 拍单位；
     * - 英文词按音节估算（CMUdict 优先 + 后缀规则）；
     * - 标点计 0。
     */
    internal fun singUnits(token: LyricToken): Int = when (token.kind) {
        TokenKind.HAN, TokenKind.KANA, TokenKind.CHOON, TokenKind.SOKUON -> 1
        TokenKind.LATIN -> PhoneticPriors.estimateEnglishSyllables(token.text)
        TokenKind.PUNCT -> 0
    }

    private fun countWordUnits(words: List<SyncedLyricLine.SyncedWord>, tuning: SynthesisTuning): Int =
        words.sumOf { w ->
            val u = tokenize(w.text, tuning).sumOf { singUnits(it) }
            if (u > 0) u else if (w.text.isNotBlank()) 1 else 0
        }

    // ============ 全曲与局部上下文 ============

    private data class ClusterDonor(
        val index: Int,
        val line: SyncedLyricLine,
        val exactTextMatch: Boolean,
        val editDistance: Int,
    )

    private class SongContext(
        val lines: List<SyncedLyricLine>,
        val tokensPerLine: List<List<LyricToken>>,
        val unitsPerLine: IntArray,
        val density: Float,
        val typicalLineSpanMs: Long,
        val sectionIds: IntArray,
        val sampleRates: Array<Float?>,
        val globalTempo: SongTempo,
        val realRates: Array<Float?>,
        val globalAnchor: Float?,
        val clusterIdOfLine: IntArray,
        val clusterMedianSingMs: Map<Int, Long>,
        val clusterDonors: List<ClusterDonor?>,
    )

    private fun buildSongContext(lines: List<SyncedLyricLine>, tuning: SynthesisTuning): SongContext {
        val n = lines.size
        val tokensPerLine = lines.map { line ->
            if (line.text.isBlank()) emptyList() else tokenize(line.text, tuning)
        }
        val unitsPerLine = IntArray(n) { i ->
            tokensPerLine[i].sumOf { singUnits(it) }
        }
        val density = globalDensity(lines, unitsPerLine)

        // 1. 原始跨度与邻域跨度中位数（剔除间奏前必须有局部基线）
        val rawSpans = LongArray(n) { i ->
            val next = lines.getOrNull(i + 1)
            if (next != null && next.time > lines[i].time) next.time - lines[i].time else -1L
        }
        val validRawSpans = rawSpans.filter { it in 400L..30_000L }
        val globalMedianSpan = medianLong(validRawSpans) ?: DEFAULT_LAST_LINE_SPAN_MS

        val localSpanMedians = LongArray(n) { i ->
            val neighbors = mutableListOf<Long>()
            for (j in max(0, i - 5)..min(n - 1, i + 5)) {
                if (j != i && rawSpans[j] in 400L..30_000L && !lines[j].text.isBlank()) {
                    neighbors += rawSpans[j]
                }
            }
            if (neighbors.size >= 2) medianLong(neighbors)!!
            else if (rawSpans[i] in 400L..30_000L) rawSpans[i]
            else globalMedianSpan
        }

        val isInterludeSpan = BooleanArray(n) { i ->
            val sp = rawSpans[i]
            sp <= 0L || sp < 400L || sp > 30_000L || sp > (localSpanMedians[i] * INTERLUDE_SPAN_RATIO).toLong()
        }

        val nonInterludeSpans = (0 until n).mapNotNull { i ->
            if (!isInterludeSpan[i] && !lines[i].text.isBlank() && unitsPerLine[i] > 0) rawSpans[i] else null
        }
        val typicalLineSpanMs = medianLong(nonInterludeSpans)
            ?: medianLong(validRawSpans)
            ?: DEFAULT_LAST_LINE_SPAN_MS

        // 2. 段落分割：行间间隔异常大或空白行作为段落边界
        val sectionIds = IntArray(n)
        var currentSection = 0
        for (i in 0 until n) {
            sectionIds[i] = currentSection
            if (i == n - 1) break
            val cur = lines[i]
            val next = lines[i + 1]
            val localBase = localSpanMedians[i].coerceAtLeast(1_500L)
            val explicitEnd = cur.endTime?.takeIf { it > cur.time && it < next.time }
            val boundary = cur.text.isBlank() || next.text.isBlank() || if (explicitEnd != null) {
                (next.time - explicitEnd) > max(3_000L, (localBase * 1.2f).toLong())
            } else {
                rawSpans[i] > max(6_500L, (localBase * 2.0f).toLong())
            }
            if (boundary) currentSection++
        }

        // 3. 去偏后的逐行单位耗时样本（扣除行末拖音等效拍数，避免把末字延音算进句中语速）
        val sampleRates = Array<Float?>(n) { i ->
            val units = unitsPerLine[i]
            val next = lines.getOrNull(i + 1)
            if (units < 2 || lines[i].text.isBlank() || next == null || next.time <= lines[i].time) {
                return@Array null
            }
            val tokens = tokensPerLine[i]
            val lang = KaraokeArticulation.languageOf(lines[i].text)
            val tailUnits = endHoldProfile(tokens, lang, null).probability * 1.15f
            val effectiveUnits = units + tailUnits
            val explicitEnd = lines[i].endTime?.takeIf { it > lines[i].time && it < next.time }
            if (explicitEnd != null) {
                val singMs = (explicitEnd - lines[i].time).coerceAtLeast(200L)
                singMs.toFloat() / effectiveUnits
            } else if (!isInterludeSpan[i]) {
                val span = rawSpans[i]
                (span - breathFor(span, density)).coerceAtLeast(200L).toFloat() / effectiveUnits
            } else {
                null
            }
        }
        val globalTempo = computeTempoFromSamples(sampleRates.filterNotNull())

        // 4. 真逐字行单位耗时（同样扣除行末拖音等效拍数，与 sampleRates 保持同口径）
        val realRates = Array<Float?>(n) { i ->
            val words = lines[i].words
            if (words.size < 2) return@Array null
            val span = (words.last().endTime - words.first().beginTime).toFloat()
            val units = countWordUnits(words, tuning)
            if (span <= 0f || units < 2) return@Array null
            val tokens = tokensPerLine[i]
            val lang = KaraokeArticulation.languageOf(lines[i].text)
            val tailUnits = if (tokens.isNotEmpty()) endHoldProfile(tokens, lang, null).probability * 1.15f else 0f
            (span / (units + tailUnits)).coerceIn(120f, 900f)
        }
        val allRealRates = realRates.filterNotNull()
        val globalAnchor = if (allRealRates.size >= 3) {
            medianFloat(allRealRates)?.coerceIn(120f, 900f)
        } else {
            null
        }

        // 5. 相似行簇（文本归一化相同或极小编辑距离）
        val normalized = Array(n) { i -> normalizeForCluster(lines[i].text) }
        val clusterIdOfLine = IntArray(n) { -1 }
        val clusterMembers = mutableListOf<MutableList<Int>>()
        val clusterReps = mutableListOf<String>()

        for (i in 0 until n) {
            val norm = normalized[i]
            if (!isClusterableText(norm)) continue
            var matchedCluster = -1
            for (cIdx in clusterReps.indices) {
                if (areSimilarNormalized(norm, clusterReps[cIdx])) {
                    matchedCluster = cIdx
                    break
                }
            }
            if (matchedCluster < 0) {
                matchedCluster = clusterMembers.size
                clusterReps += norm
                clusterMembers += mutableListOf(i)
            } else {
                clusterMembers[matchedCluster] += i
            }
            clusterIdOfLine[i] = matchedCluster
        }

        val clusterMedianSingMs = HashMap<Int, Long>()
        val clusterDonors = MutableList<ClusterDonor?>(n) { null }

        for (cIdx in clusterMembers.indices) {
            val members = clusterMembers[cIdx]
            if (members.size < 2) continue

            val wordDonors = members.filter { lines[it].words.isNotEmpty() }
            if (wordDonors.isNotEmpty()) {
                for (targetIdx in members) {
                    if (lines[targetIdx].words.isNotEmpty()) continue
                    val targetLine = lines[targetIdx]
                    val targetNorm = normalized[targetIdx]
                    val bestDonorIdx = wordDonors.minWithOrNull(
                        compareBy<Int>(
                            { if (lines[it].words.joinToString("") { w -> w.text } == targetLine.text) 0 else 1 },
                            { if (normalized[it] == targetNorm) 0 else 1 },
                            { levenshtein(normalized[it], targetNorm) },
                            { abs(it - targetIdx) },
                        ),
                    )
                    if (bestDonorIdx != null) {
                        val donorLine = lines[bestDonorIdx]
                        val dist = levenshtein(normalized[bestDonorIdx], targetNorm)
                        clusterDonors[targetIdx] = ClusterDonor(
                            index = bestDonorIdx,
                            line = donorLine,
                            exactTextMatch = donorLine.words.joinToString("") { it.text } == targetLine.text,
                            editDistance = dist,
                        )
                    }
                }
            } else {
                // 簇内无真逐字时：用簇内各行歌唱跨度的中位数降低单行噪声
                val cleanSingSpans = members.mapNotNull { m ->
                    val next = lines.getOrNull(m + 1) ?: return@mapNotNull null
                    if (next.time <= lines[m].time) return@mapNotNull null
                    val explicit = lines[m].endTime?.takeIf { it > lines[m].time && it < next.time }
                    if (explicit != null) {
                        (explicit - lines[m].time).coerceAtLeast(MIN_SINGING_MS)
                    } else if (!isInterludeSpan[m]) {
                        val sp = rawSpans[m]
                        (sp - breathFor(sp, density)).coerceAtLeast(MIN_SINGING_MS)
                    } else {
                        null
                    }
                }
                val singSpans = if (cleanSingSpans.isNotEmpty()) {
                    cleanSingSpans
                } else {
                    members.mapNotNull { m ->
                        val sp = rawSpans[m]
                        if (sp >= 400L) (sp - breathFor(sp, density)).coerceAtLeast(MIN_SINGING_MS) else null
                    }
                }
                medianLong(singSpans)?.let { clusterMedianSingMs[cIdx] = it }
            }
        }

        return SongContext(
            lines = lines,
            tokensPerLine = tokensPerLine,
            unitsPerLine = unitsPerLine,
            density = density,
            typicalLineSpanMs = typicalLineSpanMs,
            sectionIds = sectionIds,
            sampleRates = sampleRates,
            globalTempo = globalTempo,
            realRates = realRates,
            globalAnchor = globalAnchor,
            clusterIdOfLine = clusterIdOfLine,
            clusterMedianSingMs = clusterMedianSingMs,
            clusterDonors = clusterDonors,
        )
    }

    /** 滑窗局部语速：取同段落前后各 5 行加权中位数，再与全曲值按 0.7 / 0.3 混合。 */
    private fun localTempoFor(index: Int, context: SongContext): SongTempo {
        val global = context.globalTempo
        val sec = context.sectionIds[index]
        val weighted = ArrayList<Pair<Float, Float>>(11)
        val from = max(0, index - 5)
        val to = min(context.sampleRates.lastIndex, index + 5)
        for (j in from..to) {
            if (context.sectionIds[j] != sec) continue
            val rate = context.sampleRates[j] ?: continue
            val dist = abs(j - index)
            val w = 1f / (1f + 0.35f * dist)
            weighted += rate to w
        }
        if (weighted.size < 2) return global
        val localTyp = weightedQuantile(weighted, 0.50f)?.coerceIn(140f, 900f) ?: return global
        val localUpper = weightedQuantile(weighted, 0.70f)
        val gTyp = global.typicalMs
        val gMax = global.maxMs
        return if (gTyp != null && gMax != null) {
            val blendedTyp = (0.70f * localTyp + 0.30f * gTyp).coerceIn(140f, 900f)
            val blendedMax = if (localUpper != null) {
                val localMax = (localUpper * 1.5f).coerceIn(300f, 900f)
                (0.70f * localMax + 0.30f * gMax).coerceIn(300f, 900f)
            } else {
                gMax
            }
            SongTempo(blendedTyp, blendedMax)
        } else if (weighted.size >= 4 && localUpper != null) {
            SongTempo(localTyp, (localUpper * 1.5f).coerceIn(300f, 900f))
        } else {
            global
        }
    }

    /** 局部真逐字锚点：优先同段落 ±6 行内的真逐字行，否则回退全曲中位数。 */
    private fun localAnchorFor(index: Int, context: SongContext): Float? {
        val lines = context.lines
        val sec = context.sectionIds[index]
        val weighted = ArrayList<Pair<Float, Float>>()
        var maxWordsInAnchor = 0
        val from = max(0, index - 6)
        val to = min(lines.lastIndex, index + 6)
        for (j in from..to) {
            if (context.sectionIds[j] != sec) continue
            val r = context.realRates[j] ?: continue
            val w = 1f / (1f + 0.40f * abs(j - index))
            weighted += r to w
            maxWordsInAnchor = max(maxWordsInAnchor, lines[j].words.size)
        }
        if (weighted.size >= 2 || (weighted.size == 1 && maxWordsInAnchor >= 4)) {
            return weightedQuantile(weighted, 0.50f)?.coerceIn(120f, 900f)
        }
        return context.globalAnchor
    }

    // ============ 异常长时间行标记 ============

    /**
     * 把「窗口跨度远大于按字数估算应唱时长」的行标为异常：
     * 这类行要么后接长间奏，要么明确 `endTime` 覆盖了留白，直接按窗口摊时长会把歌词拖进空白段。
     */
    private fun detectLongLineAnomalies(
        context: SongContext,
        tuning: SynthesisTuning,
    ): List<LongLineAnomaly> {
        val lines = context.lines
        val typicalSpan = context.typicalLineSpanMs.coerceAtLeast(1_500L)
        val typicalTempo = context.globalTempo.typicalMs ?: DEFAULT_TEMPO_MS
        val out = ArrayList<LongLineAnomaly>()
        for (i in lines.indices) {
            val line = lines[i]
            if (line.text.isBlank() || line.words.isNotEmpty()) continue
            val units = context.unitsPerLine[i]
            if (units <= 0) continue
            val tokens = context.tokensPerLine[i]
            val lang = KaraokeArticulation.languageOf(line.text)
            val tailUnits = endHoldProfile(tokens, lang, typicalTempo).probability * 1.15f
            val expected = ((units + tailUnits) * typicalTempo).toLong().coerceAtLeast(MIN_SINGING_MS)
            val nextStart = lines.getOrNull(i + 1)?.time?.takeIf { it > line.time }
            val explicitEnd = line.endTime?.takeIf { it > line.time && (nextStart == null || it < nextStart) }
            val span: Long
            val reason: LongLineReason?
            val threshold = max(
                (expected * ANOMALY_EXPECTED_RATIO).toLong(),
                (typicalSpan * INTERLUDE_SPAN_RATIO).toLong(),
            )
            if (explicitEnd != null) {
                span = explicitEnd - line.time
                reason = if (span > threshold && span - expected > ANOMALY_MIN_EXCESS_MS) {
                    if (nextStart == null) LongLineReason.TRAILING_TAIL else LongLineReason.EXPLICIT_END_STRETCH
                } else {
                    null
                }
            } else if (nextStart != null) {
                span = nextStart - line.time
                reason = if (span > threshold && span - expected > ANOMALY_MIN_EXCESS_MS) {
                    LongLineReason.INTERLUDE_GAP
                } else {
                    null
                }
            } else {
                span = typicalSpan
                reason = null
            }
            if (reason != null) {
                out += LongLineAnomaly(
                    lineIndex = i,
                    startMs = line.time,
                    spanMs = span,
                    expectedSingMs = expected,
                    reason = reason,
                )
            }
        }
        return out
    }

    // ============ 单行 ============

    private fun synthesizeLine(
        index: Int,
        line: SyncedLyricLine,
        next: SyncedLyricLine?,
        context: SongContext,
        tuning: SynthesisTuning,
        endHintMs: Long? = null,
        anomaly: LongLineAnomaly? = null,
    ): SyncedLyricLine {
        if (line.text.isBlank()) return line
        val tokens = context.tokensPerLine[index]
        if (tokens.none { it.isPronounced }) return line

        val start = line.time
        val nextStart = next?.time?.takeIf { it > start }
        val hintEnd = endHintMs?.takeIf { it > start && (nextStart == null || it < nextStart) }
        val rawExplicitEnd = line.endTime?.takeIf { it > start && (nextStart == null || it < nextStart) }
        var explicitEnd = hintEnd ?: rawExplicitEnd
        var effectiveEnd = when {
            hintEnd != null -> hintEnd
            nextStart != null -> nextStart
            rawExplicitEnd != null -> rawExplicitEnd
            else -> start + context.typicalLineSpanMs
        }

        val unitCount = context.unitsPerLine[index].coerceAtLeast(1)
        val tempo = localTempoFor(index, context)
        val anchorMsPerUnit = localAnchorFor(index, context)
        val donor = context.clusterDonors[index]

        val language = KaraokeArticulation.languageOf(line.text)
        val endHold = endHoldProfile(tokens, language, tempo.typicalMs)
        val tailUnits = endHold.probability * 1.15f

        // 异常长时间行：窗口远大于应唱时长时保守截断，避免把间奏/片尾留白摊进每个字；
        // 原曲能量分析给出的 endHint 优先，直接作为真实歌唱结束点。
        if (hintEnd == null && anomaly != null) {
            val expectedSingMs = ((unitCount + tailUnits) * (tempo.typicalMs ?: DEFAULT_TEMPO_MS))
                .toLong()
                .coerceAtLeast(MIN_SINGING_MS)
            val cappedEnd = start + (expectedSingMs * ANOMALY_WINDOW_CAP_RATIO).toLong().coerceAtLeast(MIN_SINGING_MS)
            if (cappedEnd < effectiveEnd) {
                effectiveEnd = cappedEnd
                if (explicitEnd != null && explicitEnd > cappedEnd) explicitEnd = cappedEnd
            }
        }
        val span = max(300L, effectiveEnd - start)
        val maxWindow = (span - SAFE_TAIL_MS).coerceAtLeast(120L)

        // 若相似行簇里有完全同文本的真逐字行，直接按本行跨度缩放复用其字时间比例
        if (donor != null && donor.exactTextMatch && donor.line.words.isNotEmpty()) {
            return applyClusterDonorTiming(
                line = line,
                donorLine = donor.line,
                span = span,
                maxWindow = maxWindow,
                nextStart = nextStart,
                explicitEnd = explicitEnd,
                density = context.density,
            )
        }

        // 若有相似行（小编辑距离）真逐字行，可作为强速率锚点；若簇无真逐字，用簇内中位时长
        val clusterId = context.clusterIdOfLine[index]
        val clusterDurationHint = if (donor != null && donor.line.words.isNotEmpty()) {
            val donorSpan = (donor.line.words.last().endTime - min(donor.line.time, donor.line.words.first().beginTime))
                .coerceAtLeast(MIN_SINGING_MS)
            val donorUnits = countWordUnits(donor.line.words, tuning).coerceAtLeast(1)
            (donorSpan.toFloat() * unitCount / donorUnits).toLong()
        } else if (clusterId >= 0) {
            context.clusterMedianSingMs[clusterId]
        } else {
            null
        }

        val explicitSingMs = explicitEnd?.let { (it - start).coerceAtLeast(MIN_SINGING_MS) }
        val durationEstimate = estimateLineDuration(
            span = span,
            unitCount = unitCount,
            tailUnits = tailUnits,
            density = context.density,
            tempo = tempo,
            anchorMsPerUnit = anchorMsPerUnit,
            hasPhraseBoundary = tokens.any { it.pauseAfterMs > 0L },
            clusterDurationMs = clusterDurationHint,
            explicitEndDurationMs = explicitSingMs,
            tuning = tuning,
        )
        val window = durationEstimate.durationMs.coerceIn(min(MIN_SINGING_MS, maxWindow), maxWindow)
        // 纯 LRC 行首时间戳通常早于歌手开口 ~50~84ms；若已有精确 endTime（如 TTML 行级）则不额外右移
        val startOffset = if (explicitEnd == null && tuning.lineStartOffsetMs > 0L &&
            window > unitCount * 60L + tuning.lineStartOffsetMs
        ) {
            tuning.lineStartOffsetMs
        } else {
            0L
        }
        val singingBudget = (window - startOffset).coerceAtLeast(min(MIN_SINGING_MS, maxWindow))

        // 【L1】句中长停顿/呼吸口识别与富余时间分配
        val typicalRate = tempo.typicalMs ?: 340f
        val expectedSingMs = (unitCount * typicalRate).toLong()
        val totalExcess = (singingBudget - expectedSingMs).coerceAtLeast(0L)

        val expandablePauseTokens = tokens.count { it.pauseAfterMs >= tuning.caesuraStandardMs }
        val extraPauseTotal = if (expandablePauseTokens > 0 && totalExcess > 100L) {
            (totalExcess * 0.55f).toLong().coerceIn(0L, expandablePauseTokens * 1000L)
        } else 0L
        val extraPauseEach = if (expandablePauseTokens > 0) extraPauseTotal / expandablePauseTokens else 0L

        // 单一末字延长控制（不再与 articulate 的 lineEndLift 重复加成）
        val remainingExcess = totalExcess - extraPauseTotal
        val tailCap = if (endHold.shortCapped) 100L else MAX_TAIL_MS
        val endLiftMs = (remainingExcess * endHold.probability).toLong().coerceIn(0L, tailCap)
        val coreWindow = (singingBudget - endLiftMs - extraPauseTotal).coerceAtLeast(unitCount * 60L)

        val msPerUnit = (coreWindow.toFloat() / unitCount).coerceAtLeast(50f)
        val rate = (360f / msPerUnit).coerceIn(0.5f, 2.5f)
        var parts = KaraokeArticulation.articulate(
            tokens = tokens,
            language = language,
            rate = rate,
            zhOnsetMs = tuning.zhOnsetMs,
            zhFinalWeight = tuning.zhFinalWeight,
        )

        if (extraPauseEach > 0L) {
            parts = parts.map { part ->
                if (part.pauseMs >= tuning.caesuraStandardMs) part.copy(pauseMs = part.pauseMs + extraPauseEach) else part
            }
        }

        val minVisible = if (rate >= 1.3f) {
            (MIN_VISIBLE_MS / (rate * 0.8f)).toLong().coerceIn(40L, MIN_VISIBLE_MS)
        } else {
            MIN_VISIBLE_MS
        }

        // ---- 预算：气口先扣；声母暗区 + 词尾收势 + 元音弹性共同组成时值需求 ----
        fun fixedMs() = parts.sumOf { it.pauseMs }
        val mins = parts.map { part ->
            if (part.silent || part.weight <= 0f) 0L else minVisible
        }
        var elastic = coreWindow - fixedMs()
        if (elastic < mins.sum()) {
            val target = (coreWindow - mins.sum()).coerceAtLeast(0L)
            val fixed = fixedMs()
            val k = if (fixed > 0) target.toFloat() / fixed else 1f
            parts = parts.map {
                it.copy(pauseMs = (it.pauseMs * k).toLong())
            }
            elastic = coreWindow - fixedMs()
        }

        val demands = computeDemands(parts, elastic.coerceAtLeast(0L))
        val durations = apportion(elastic.coerceAtLeast(0L), demands, mins)

        // ---- 落轴 ----
        val words = ArrayList<SyncedLyricLine.SyncedWord>(parts.size)
        var cursor = start + startOffset
        var lastVoicedWordIndex = -1
        for (i in parts.indices) {
            val part = parts[i]
            val allocated = durations[i]
            when {
                part.silent -> {
                    cursor += allocated
                    if (part.text.isNotBlank()) {
                        val end = max(cursor, start)
                        val begin = max(beginOfLast(words, start), end - 1L)
                        words += SyncedLyricLine.SyncedWord(part.text, begin, max(end, begin))
                    }
                }

                part.weight > 0f -> {
                    // 【L6】首字从起音点开始，【L8】连续音节首尾相接，辅音重/收势长的字已通过 demand 多分到时间
                    val begin = cursor
                    val dur = allocated.coerceAtLeast(1L)
                    val end = begin + dur
                    words += SyncedLyricLine.SyncedWord(part.text, begin, end)
                    lastVoicedWordIndex = words.lastIndex
                    cursor = end
                }

                else -> {
                    cursor += allocated
                    if (part.text.isNotBlank()) {
                        val begin = max(cursor, beginOfLast(words, start))
                        words += SyncedLyricLine.SyncedWord(part.text, begin, begin + 1L)
                    }
                }
            }
            cursor += part.pauseMs
        }

        // 末字延长音：只加在最后一个有声字上，上限钳制在 2200ms 内，防止发呆卡顿
        if (endLiftMs > 0L && lastVoicedWordIndex >= 0) {
            val lastVoiced = words[lastVoicedWordIndex]
            val lastBaseDur = lastVoiced.endTime - lastVoiced.beginTime
            val effectiveTail = min(endLiftMs, (2_200L - lastBaseDur).coerceAtLeast(0L))
            if (effectiveTail > 0L) {
                words[lastVoicedWordIndex] = lastVoiced.copy(endTime = lastVoiced.endTime + effectiveTail)
                for (j in (lastVoicedWordIndex + 1) until words.size) {
                    val w = words[j]
                    words[j] = w.copy(beginTime = w.beginTime + effectiveTail, endTime = w.endTime + effectiveTail)
                }
            }
        }

        // 兜底钳制：末字绝不允许压到下一行头上
        if (nextStart != null && words.isNotEmpty()) {
            clampWordsBefore(words, start, nextStart - 40L)
        }

        val singingEnd = words.lastOrNull()?.endTime ?: line.endTime ?: (start + span)
        return line.copy(words = words, endTime = singingEnd)
    }

    /**
     * 计算每个分段的「时值需求」：`demand_i = onsetMs_i + releaseMs_i + weight_i * vowelUnit`。
     *
     * 其中 `vowelUnit` 由可用弹性预算反推，使所有分段的 `demand` 之和恰好等于 [elastic]。
     * 当极短跨度导致辅音基准和过大时，按比例缩放辅音部分以保留元音弹性区分度。
     */
    private fun computeDemands(parts: List<ArticulatedToken>, elastic: Long): List<Float> {
        var weightSum = 0.0
        var consonantSum = 0L
        for (p in parts) {
            if (p.weight > 0f) {
                weightSum += p.weight
                if (!p.silent) {
                    consonantSum += (p.onsetMs + p.releaseMs).coerceAtLeast(0L)
                }
            }
        }
        if (weightSum <= 0.0 || elastic <= 0L) {
            return List(parts.size) { 0f }
        }
        val maxConsonantBudget = elastic * 0.55f
        val consonantScale = if (consonantSum > maxConsonantBudget && consonantSum > 0L) {
            maxConsonantBudget / consonantSum.toFloat()
        } else {
            1f
        }
        val effectiveConsonant = consonantSum * consonantScale
        val vowelUnit = ((elastic.toFloat() - effectiveConsonant) / weightSum.toFloat()).coerceAtLeast(0f)
        return parts.map { p ->
            if (p.weight <= 0f) {
                0f
            } else {
                val cons = if (p.silent) 0f else (p.onsetMs + p.releaseMs).coerceAtLeast(0L) * consonantScale
                cons + p.weight * vowelUnit
            }
        }
    }

    private fun applyClusterDonorTiming(
        line: SyncedLyricLine,
        donorLine: SyncedLyricLine,
        span: Long,
        maxWindow: Long,
        nextStart: Long?,
        explicitEnd: Long?,
        density: Float,
    ): SyncedLyricLine {
        val start = line.time
        val donorWords = donorLine.words
        val donorStart = min(donorLine.time, donorWords.first().beginTime)
        val donorEnd = donorWords.last().endTime
        val donorSingSpan = (donorEnd - donorStart).coerceAtLeast(100L)

        val targetSingSpan = when {
            explicitEnd != null -> (explicitEnd - start).coerceIn(min(MIN_SINGING_MS, maxWindow), maxWindow)
            nextStart != null -> {
                val allow = (span - breathFor(span, density)).coerceIn(min(MIN_SINGING_MS, maxWindow), maxWindow)
                if (allow > donorSingSpan * 1.45f) {
                    min(allow, (donorSingSpan * 1.25f).toLong()).coerceIn(min(MIN_SINGING_MS, maxWindow), maxWindow)
                } else {
                    allow
                }
            }
            else -> donorSingSpan.coerceIn(min(MIN_SINGING_MS, maxWindow), maxWindow)
        }

        val scaled = ArrayList<SyncedLyricLine.SyncedWord>(donorWords.size)
        var cursor = start
        for (w in donorWords) {
            val relB = ((w.beginTime - donorStart).toDouble() / donorSingSpan).coerceIn(0.0, 1.0)
            val relE = ((w.endTime - donorStart).toDouble() / donorSingSpan).coerceIn(relB, 1.0)
            val b = max(cursor, start + (relB * targetSingSpan).roundToLong())
            val e = max(b + 1L, start + (relE * targetSingSpan).roundToLong())
            scaled += SyncedLyricLine.SyncedWord(w.text, b, e)
            cursor = e
        }
        if (nextStart != null && scaled.isNotEmpty()) {
            clampWordsBefore(scaled, start, nextStart - 40L)
        }
        val singingEnd = scaled.lastOrNull()?.endTime ?: line.endTime ?: (start + span)
        return line.copy(words = scaled, endTime = singingEnd)
    }

    private fun clampWordsBefore(words: MutableList<SyncedLyricLine.SyncedWord>, start: Long, limit: Long) {
        val last = words.last()
        if (last.endTime > limit && limit > start) {
            if (last.beginTime >= limit) {
                val totalSpan = (limit - start).coerceAtLeast(words.size.toLong())
                var c = start
                val oldTotal = (last.endTime - start).coerceAtLeast(1L)
                for (i in words.indices) {
                    val w = words[i]
                    val wDur = maxOf(1L, (w.endTime - w.beginTime) * totalSpan / oldTotal)
                    words[i] = w.copy(beginTime = c, endTime = c + wDur)
                    c += wDur
                }
            } else {
                words[words.lastIndex] = last.copy(endTime = max(last.beginTime + 1L, limit))
            }
        }
    }

    private fun beginOfLast(words: List<SyncedLyricLine.SyncedWord>, fallback: Long): Long =
        words.lastOrNull()?.endTime ?: fallback

    // ============ 末字拖音概率 ============

    private data class EndHoldProfile(val probability: Float, val shortCapped: Boolean)

    private val JA_OPEN_KANA = setOf(
        'あ', 'か', 'が', 'さ', 'ざ', 'た', 'だ', 'な', 'は', 'ば', 'ぱ', 'ま', 'や', 'ら', 'わ', 'ぁ', 'ゃ',
        'お', 'こ', 'ご', 'そ', 'ぞ', 'と', 'ど', 'の', 'ほ', 'ぼ', 'ぽ', 'も', 'よ', 'ろ', 'を', 'ぉ', 'ょ',
        'ア', 'カ', 'ガ', 'サ', 'ザ', 'タ', 'ダ', 'ナ', 'ハ', 'バ', 'パ', 'マ', 'ヤ', 'ラ', 'ワ', 'ァ', 'ャ',
        'オ', 'コ', 'ゴ', 'ソ', 'ゾ', 'ト', 'ド', 'ノ', 'ホ', 'ボ', 'ポ', 'モ', 'ヨ', 'ロ', 'ヲ', 'ォ', 'ョ',
    )

    private val JA_MID_KANA = setOf(
        'え', 'け', 'げ', 'せ', 'ぜ', 'て', 'で', 'ね', 'へ', 'べ', 'ぺ', 'め', 'れ', 'ぇ',
        'エ', 'ケ', 'ゲ', 'セ', 'ゼ', 'テ', 'デ', 'ネ', 'ヘ', 'ベ', 'ペ', 'メ', 'レ', 'ェ',
    )

    private val JA_CLOSED_KANA = setOf(
        'い', 'き', 'ぎ', 'し', 'じ', 'ち', 'ぢ', 'に', 'ひ', 'び', 'ぴ', 'み', 'り', 'ぃ',
        'う', 'く', 'ぐ', 'す', 'ず', 'つ', 'づ', 'ぬ', 'ふ', 'ぶ', 'ぷ', 'む', 'ゆ', 'る', 'ぅ', 'ゅ',
        'イ', 'キ', 'ギ', 'シ', 'ジ', 'チ', 'ヂ', 'ニ', 'ヒ', 'ビ', 'ピ', 'ミ', 'リ', 'ィ',
        'ウ', 'ク', 'グ', 'ス', 'ズ', 'ツ', 'ヅ', 'ヌ', 'フ', 'ブ', 'プ', 'ム', 'ユ', 'ル', 'ゥ', 'ュ',
    )

    private fun endHoldProfile(
        tokens: List<LyricToken>,
        language: KaraokeLanguage,
        typicalMs: Float?,
    ): EndHoldProfile {
        val last = tokens.lastOrNull { it.isPronounced } ?: return EndHoldProfile(0f, true)
        val hasElongationPunct = last.text.any { it == '…' || it == '~' || it == '～' }

        var (prob, shortCapped) = when (last.kind) {
            TokenKind.SOKUON -> 0.0f to true
            TokenKind.CHOON -> 0.88f to false
            TokenKind.HAN -> {
                if (language != KaraokeLanguage.JA) {
                    val ch = last.text.first()
                    when {
                        KaraokeArticulation.isChineseWeakWord(ch) || PinyinTimingTable.tone(ch) == 0 ->
                            0.08f to true
                        else -> when (PinyinTimingTable.finalClass(ch)) {
                            0 -> 0.82f to false // a/ia/ua 开口韵
                            7 -> 0.76f to false // ang/eng/ing/ong 开口鼻韵
                            1 -> 0.62f to false // o/uo/e/ie 中元音
                            4, 5 -> 0.52f to false // 双元音
                            6 -> 0.42f to false // 前鼻音
                            else -> 0.14f to true // i/ü/u 闭口音
                        }
                    }
                } else {
                    0.48f to false
                }
            }
            TokenKind.KANA -> {
                val k = last.text.lastOrNull { PhoneticPriors.isJapaneseKana(it) }
                when (k) {
                    'ん', 'ン' -> 0.38f to false
                    in JA_OPEN_KANA -> 0.74f to false
                    in JA_MID_KANA -> 0.52f to false
                    in JA_CLOSED_KANA -> 0.16f to true
                    else -> 0.45f to false
                }
            }
            TokenKind.LATIN -> {
                when {
                    PhoneticPriors.isSustainEnglishWord(last.text) -> 0.86f to false
                    PhoneticPriors.isWeakEnglishFunctionWord(last.text) -> 0.08f to true
                    else -> {
                        val cmuCoda = PhoneticPriors.englishCodaMs(last.text)
                        if (cmuCoda != null) {
                            when (cmuCoda) {
                                0L -> 0.72f to false
                                15L -> 0.56f to false
                                30L -> 0.36f to false
                                else -> 0.16f to true
                            }
                        } else {
                            val clean = PhoneticPriors.cleanEnglishWord(last.text)
                            val tail = clean.lastOrNull()
                            when {
                                tail == null -> 0.25f to false
                                tail in "aeiouyw" -> 0.66f to false
                                tail in "mnlr" -> 0.52f to false
                                tail in "ptkcqx" -> 0.16f to true
                                else -> 0.35f to false
                            }
                        }
                    }
                }
            }
            TokenKind.PUNCT -> 0.0f to true
        }

        if (!shortCapped) {
            if (hasElongationPunct) prob = (prob + 0.12f).coerceAtMost(0.95f)
            val tempoFactor = when {
                typicalMs == null -> 1.0f
                typicalMs >= 460f -> 1.10f
                typicalMs <= 260f -> 0.80f
                else -> 1.0f
            }
            prob = (prob * tempoFactor).coerceIn(0f, 0.95f)
        }
        return EndHoldProfile(prob, shortCapped)
    }

    // ============ 时长规划 ============

    private data class DurationSignal(val durationMs: Long, val weight: Float)

    private data class DurationEstimate(val durationMs: Long)

    private fun estimateLineDuration(
        span: Long,
        unitCount: Int,
        tailUnits: Float,
        density: Float,
        tempo: SongTempo,
        anchorMsPerUnit: Float?,
        hasPhraseBoundary: Boolean,
        clusterDurationMs: Long?,
        explicitEndDurationMs: Long?,
        tuning: SynthesisTuning,
    ): DurationEstimate {
        val planned = planLineDuration(span, unitCount, density, tempo)
        val signals = mutableListOf(
            DurationSignal(
                durationMs = planned,
                weight = if (tempo.typicalMs != null) tuning.plannedWeight else tuning.plannedWeight * 0.65f,
            ),
        )

        tempo.typicalMs?.let { typical ->
            signals += DurationSignal(
                durationMs = ((unitCount + tailUnits) * typical).toLong(),
                weight = tuning.typicalWeight,
            )
        }
        anchorMsPerUnit?.let { anchor ->
            signals += DurationSignal(
                durationMs = ((unitCount + tailUnits) * anchor).toLong(),
                weight = tuning.anchorWeight,
            )
        }
        if (hasPhraseBoundary) {
            signals += DurationSignal(
                durationMs = (span - breathFor(span, density)).coerceAtLeast(MIN_SINGING_MS),
                weight = tuning.phraseBoundaryWeight,
            )
        }
        clusterDurationMs?.let { clusterMs ->
            signals += DurationSignal(
                durationMs = clusterMs.coerceAtLeast(MIN_SINGING_MS),
                weight = tuning.clusterMedianWeight,
            )
        }
        explicitEndDurationMs?.let { explicitMs ->
            signals += DurationSignal(
                durationMs = explicitMs.coerceAtLeast(MIN_SINGING_MS),
                weight = tuning.explicitEndWeight,
            )
        }

        val weightSum = signals.sumOf { it.weight.toDouble() }.toFloat().coerceAtLeast(0.01f)
        val duration = signals.sumOf { it.durationMs.toDouble() * it.weight } / weightSum
        return DurationEstimate(durationMs = duration.toLong().coerceAtLeast(MIN_SINGING_MS))
    }

    private fun planLineDuration(
        span: Long,
        unitCount: Int,
        density: Float,
        tempo: SongTempo,
    ): Long {
        if (tempo.typicalMs == null || tempo.maxMs == null) {
            return legacySingingDuration(span, unitCount, density)
        }
        val breath = breathFor(span, density)
        val allow = max(120L, span - breath)
        val cap = (unitCount * tempo.maxMs).toLong()
        return min(allow, cap).coerceAtLeast(min(MIN_SINGING_MS, allow))
    }

    /** 行间换气：按跨度比例取，短行少喘、长行多喘，快歌（【L4】）适当压窄气口避免挤占歌唱。 */
    private fun breathFor(span: Long, density: Float = 2.5f): Long {
        val factor = if (density >= 3.6f) 0.045f else 0.07f
        val minB = if (density >= 3.6f) 80L else 150L
        val maxB = if (density >= 3.6f) 220L else 450L
        return (span * factor).toLong().coerceIn(minB, maxB)
    }

    private fun legacySingingDuration(span: Long, unitCount: Int, density: Float): Long {
        if (unitCount <= 4) {
            val cap = max(2_200L, unitCount * 700L + 1_200L)
            return min(max(400L, span - 400L), cap)
        }
        if (unitCount >= 12) {
            val breath = if (span <= 3_500L) 160L else 250L
            return max(600L, span - breath)
        }
        return when {
            span <= 2_000L -> max(300L, span - 180L)
            span <= 7_000L -> {
                val baseBreath = when {
                    span <= 3_800L -> 280L
                    span <= 5_400L -> 360L
                    else -> 460L
                }
                val fastFactor = (density - 3f).coerceIn(-1f, 1f) * 0.15f
                val breath = (baseBreath * (1f - fastFactor)).toLong().coerceIn(200L, 550L)
                max(500L, span - breath)
            }
            span <= 9_000L ->
                if (unitCount >= 8) span - 550L
                else min(span - 800L, max(4_000L, unitCount * 560L + 1_300L))
            else -> min(span - 1_500L, max(4_500L, unitCount * 600L + 1_600L))
        }
    }

    private fun computeTempoFromSamples(samples: List<Float>): SongTempo {
        if (samples.size < 5) return SongTempo(null, null)
        val sorted = samples.sorted()
        val typical = sorted[(sorted.size * 0.50f).toInt().coerceIn(0, sorted.size - 1)]
        val upper = sorted[(sorted.size * 0.70f).toInt().coerceIn(0, sorted.size - 1)]
        return SongTempo(
            typicalMs = typical.coerceIn(140f, 900f),
            maxMs = (upper * 1.5f).coerceIn(300f, 900f),
        )
    }

    /** 语速统计；字段为 `null` 表示样本不足，不要拿它做判断。 */
    private data class SongTempo(val typicalMs: Float?, val maxMs: Float?)

    private fun apportion(total: Long, weights: List<Float>, mins: List<Long>): LongArray {
        val n = weights.size
        val out = LongArray(n)
        if (n == 0) return out
        val reserved = mins.sum()
        if (total <= reserved) {
            val scale = if (reserved > 0L) total.toDouble() / reserved else 0.0
            var assigned = 0L
            for (i in 0 until n) {
                out[i] = floor(mins[i] * scale).toLong()
                assigned += out[i]
            }
            var rest = total - assigned
            var i = 0
            while (rest > 0 && n > 0) {
                out[i % n]++
                rest--
                i++
            }
            return out
        }
        val free = total - reserved
        var weightSum = 0.0
        for (w in weights) if (w > 0f) weightSum += w
        if (weightSum <= 0.0) {
            for (i in 0 until n) out[i] = mins[i]
            return out
        }

        val fraction = DoubleArray(n) { -1.0 }
        var assigned = 0L
        for (i in 0 until n) {
            if (weights[i] <= 0f) {
                out[i] = mins[i]
                continue
            }
            val exact = free.toDouble() * weights[i] / weightSum
            val whole = floor(exact).toLong()
            out[i] = mins[i] + whole
            fraction[i] = exact - whole
            assigned += whole
        }
        var rest = free - assigned
        while (rest > 0) {
            var best = -1
            var bestFraction = -1.0
            for (i in 0 until n) {
                if (fraction[i] > bestFraction) {
                    bestFraction = fraction[i]
                    best = i
                }
            }
            if (best < 0) break
            out[best]++
            fraction[best] = -1.0
            rest--
        }
        return out
    }

    // ============ 全曲统计与相似行簇工具 ============

    private fun globalDensity(lines: List<SyncedLyricLine>, unitsPerLine: IntArray): Float {
        if (lines.isEmpty()) return 2.5f
        val total = unitsPerLine.sum()
        val first = lines.first().time
        val last = lines.last().time.coerceAtLeast(first + 10_000L)
        return total.toFloat() / ((last - first) / 1000f).coerceAtLeast(1f)
    }

    private fun medianLong(values: List<Long>): Long? {
        if (values.isEmpty()) return null
        val sorted = values.sorted()
        return sorted[sorted.size / 2]
    }

    private fun medianFloat(values: List<Float>): Float? {
        if (values.isEmpty()) return null
        val sorted = values.sorted()
        return sorted[sorted.size / 2]
    }

    private fun weightedQuantile(samples: List<Pair<Float, Float>>, quantile: Float): Float? {
        if (samples.isEmpty()) return null
        val sorted = samples.sortedBy { it.first }
        val totalWeight = sorted.sumOf { it.second.toDouble() }
        if (totalWeight <= 0.0) return sorted[sorted.size / 2].first
        val target = totalWeight * quantile.coerceIn(0f, 1f)
        var acc = 0.0
        for ((value, weight) in sorted) {
            acc += weight
            if (acc >= target) return value
        }
        return sorted.last().first
    }

    private fun normalizeForCluster(text: String): String = buildString(text.length) {
        for (c in text) {
            val lc = c.lowercaseChar()
            if (lc.isLetterOrDigit() || isCjkLyricChar(lc)) {
                append(lc)
            }
        }
    }

    private fun isClusterableText(norm: String): Boolean {
        if (norm.length >= 4) return true
        return norm.length >= 2 && norm.any { isCjkLyricChar(it) }
    }

    private fun areSimilarNormalized(a: String, b: String): Boolean {
        if (a == b) return true
        val maxLen = max(a.length, b.length)
        if (maxLen < 6) return false
        val maxDist = max(1, maxLen / 8)
        if (abs(a.length - b.length) > maxDist) return false
        return levenshtein(a, b) <= maxDist
    }

    private fun levenshtein(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        var prev = IntArray(b.length + 1) { it }
        var curr = IntArray(b.length + 1)
        for (i in a.indices) {
            curr[0] = i + 1
            for (j in b.indices) {
                val cost = if (a[i] == b[j]) 0 else 1
                curr[j + 1] = min(
                    min(curr[j] + 1, prev[j + 1] + 1),
                    prev[j] + cost,
                )
            }
            val tmp = prev
            prev = curr
            curr = tmp
        }
        return prev[b.length]
    }

    // ============ 切分 ============

    /** 标准行内气口（逗号/顿号/分号/冒号/斜杠/竖线）。 */
    private val CAESURA_STANDARD_PUNCT = setOf('，', ',', '、', '；', ';', '：', ':', '|', '/')

    /** 强气口（省略号/破折号；波浪号 `~`/`～` 统一走 [TokenKind.CHOON]）。 */
    private val CAESURA_STRONG_PUNCT = setOf('…', '—', '－', '-')

    private const val CAESURA_STANDARD_MS = 180L
    private const val CAESURA_STRONG_MS = 240L
    private const val CAESURA_CJK_SPACE_MS = 120L
    private const val CAESURA_WORD_SPACE_MS = 20L
    private const val CAESURA_LONG_SPACE_MS = 170L

    internal fun tokenize(text: String): List<LyricToken> = tokenize(text, DEFAULT_TUNING)

    private fun tokenize(text: String, tuning: SynthesisTuning): List<LyricToken> {
        val out = mutableListOf<LyricToken>()
        val pending = StringBuilder()
        var i = 0
        val len = text.length

        fun emit(token: LyricToken) {
            if (pending.isEmpty()) {
                out += token
            } else {
                out += token.copy(text = pending.toString() + token.text)
                pending.clear()
            }
        }

        fun attachToPrevious(char: Char, pauseMs: Long = 0L) {
            if (out.isEmpty()) {
                emit(LyricToken(char.toString(), TokenKind.PUNCT, pauseMs))
                return
            }
            val last = out.removeAt(out.lastIndex)
            out += last.copy(
                text = last.text + char,
                pauseAfterMs = max(last.pauseAfterMs, pauseMs),
            )
        }

        while (i < len) {
            val c = text[i]
            when {
                c.isWhitespace() -> {
                    val from = i
                    while (i < len && text[i].isWhitespace()) i++
                    val spaces = text.substring(from, i)
                    if (out.isEmpty()) {
                        pending.append(spaces)
                    } else {
                        val last = out.removeAt(out.lastIndex)
                        val previousCjk = last.text.any { isCjkLyricChar(it) }
                        val nextChar = text.getOrNull(i)
                        val nextCjk = nextChar != null && isCjkLyricChar(nextChar)
                        val pauseMs = when {
                            spaces.length >= 2 -> tuning.caesuraLongSpaceMs + (spaces.length - 2) * 45L
                            previousCjk || nextCjk -> tuning.caesuraCjkSpaceMs
                            nextChar != null -> tuning.caesuraWordSpaceMs
                            else -> 0L
                        }
                        out += last.copy(
                            text = last.text + spaces,
                            pauseAfterMs = max(last.pauseAfterMs, pauseMs),
                        )
                    }
                }

                c.isLetterOrDigit() && c.code < 0x3000 -> {
                    val from = i
                    while (i < len && text[i].code < 0x3000 &&
                        (text[i].isLetterOrDigit() || text[i] == '\'' || text[i] == '’')
                    ) {
                        i++
                    }
                    emit(LyricToken(text.substring(from, i), TokenKind.LATIN))
                }

                c == 'っ' || c == 'ッ' -> {
                    emit(LyricToken(c.toString(), TokenKind.SOKUON))
                    i++
                }

                c == 'ー' || c == '~' || c == '～' -> {
                    emit(LyricToken(c.toString(), TokenKind.CHOON))
                    i++
                }

                PhoneticPriors.isJapaneseKana(c) -> {
                    if (i + 1 < len && PhoneticPriors.isSmallKana(text[i + 1])) {
                        emit(LyricToken(text.substring(i, i + 2), TokenKind.KANA))
                        i += 2
                    } else {
                        emit(LyricToken(c.toString(), TokenKind.KANA))
                        i++
                    }
                }

                (c in '\u4E00'..'\u9FFF') || (c in '\u3400'..'\u4DBF') || (c in '\uAC00'..'\uD7A3') -> {
                    emit(LyricToken(c.toString(), TokenKind.HAN))
                    i++
                }

                c in CAESURA_STRONG_PUNCT -> {
                    attachToPrevious(c, tuning.caesuraStrongMs)
                    i++
                }

                c in CAESURA_STANDARD_PUNCT -> {
                    attachToPrevious(c, tuning.caesuraStandardMs)
                    i++
                }

                else -> {
                    attachToPrevious(c)
                    i++
                }
            }
        }
        if (pending.isNotEmpty()) out += LyricToken(pending.toString(), TokenKind.PUNCT)
        return out
    }

    private fun isCjkLyricChar(c: Char): Boolean =
        c in '\u4E00'..'\u9FFF' || c in '\u3400'..'\u4DBF' ||
            c in '\uAC00'..'\uD7A3' || PhoneticPriors.isJapaneseKana(c)
}

/** 歌唱 token 的类别：决定时间怎么算，不影响渲染。 */
internal enum class TokenKind {
    /** 汉字（含韩文汉字） */
    HAN,

    /** 假名（拗音已合并） */
    KANA,

    /** 拉丁字母 / 数字词 */
    LATIN,

    /** 促音 っ / ッ：占一拍但静默 */
    SOKUON,

    /** 长音符 ー / ~ / ～：占一拍且是延音 */
    CHOON,

    /** 标点等不发音的字符（贴在上一字末尾） */
    PUNCT,
}

/**
 * 一个歌唱 token。
 *
 * @param pauseAfterMs 该 token 之后的气口（标点注入），会把字形与下一字拉开一道暗缝。
 */
internal data class LyricToken(
    val text: String,
    val kind: TokenKind,
    val pauseAfterMs: Long = 0L,
) {
    val isPronounced: Boolean get() = kind != TokenKind.PUNCT
}
