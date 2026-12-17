package cp.player.core.lyrics

import cp.player.core.playback.LyricsParser
import cp.player.core.playback.SyncedLyricLine
import cp.player.core.playback.SyncedLyricLine.SyncedWord
import java.io.File
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * 逐字歌词合成器的离线评估与参数校准工具（P5）。
 *
 * ## 功能
 * 1. 从本地目录（`.ttml` / `.yrc` / `.krc` / `.lrc`）或内置多语种真逐字基准语料加载歌曲；
 * 2. 抹掉 `words`（可选保留或抹掉行级 `endTime`）后重新用 [SmartKaraokeLrcSynthesizer] 合成；
 * 3. 计算字起点 `MAE`、中位数误差、`<100ms` 命中率、`<200ms` 命中率；
 * 4. 通过多轮坐标网格搜索拟合：
 *    - `estimateLineDuration` 融合权重（planned / typical / anchor / phraseBoundary / clusterMedian / explicitEnd）
 *    - `ZH_ONSET_MS` 声母暗区基准
 *    - `ZH_FINAL_WEIGHT` 韵母弹性权重
 *    - `CAESURA_*_MS` 行内气口毫秒数
 *    - `lineStartOffsetMs` 行首起音偏移
 *
 * ## 本地真词库运行方式
 * ```powershell
 * pwsh -File scripts/wsl-gradle.ps1 :core:desktopTest --tests "cp.player.core.lyrics.KaraokeOfflineCalibrator" -Dkaraoke.eval.dir=/path/to/ttml_or_yrc
 * ```
 */
class KaraokeOfflineCalibrator {

    data class EvalMetrics(
        val sampleCount: Int,
        val maeMs: Double,
        val medianErrorMs: Double,
        val hit100Rate: Double,
        val hit200Rate: Double,
    ) {
        fun formatted(label: String): String =
            "$label: n=$sampleCount, MAE=${"%.1f".format(maeMs)}ms, " +
                "Median=${"%.1f".format(medianErrorMs)}ms, " +
                "<100ms=${"%.1f".format(hit100Rate * 100)}%, " +
                "<200ms=${"%.1f".format(hit200Rate * 100)}%"
    }

    data class SongDataset(
        val name: String,
        val lines: List<SyncedLyricLine>,
        val keepAnchorLines: Int = 0,
        val stripLineEndTime: Boolean = true,
        val lrcInputLines: List<SyncedLyricLine>? = null,
        val bucket: String = "mixed",
    )

    @Test
    fun `evaluate and calibrate on word-level benchmark corpus`() {
        val externalDir = System.getProperty("karaoke.eval.dir")?.takeIf { it.isNotBlank() }
        val songs = if (externalDir != null) {
            loadSongsFromDirectory(File(externalDir)).ifEmpty { builtinBenchmarkCorpus() }
        } else {
            builtinBenchmarkCorpus()
        }

        val baseline = evaluate(songs, SmartKaraokeLrcSynthesizer.DEFAULT_TUNING)
        val fitted = calibrate(songs, SmartKaraokeLrcSynthesizer.DEFAULT_TUNING)
        val calibrated = evaluate(songs, fitted)

        println("── 离线逐字评估 (${songs.size} 首) ──")
        val byBucket = songs.groupBy { it.bucket }
        if (byBucket.size > 1) {
            for ((b, group) in byBucket) {
                println("  " + evaluate(group, SmartKaraokeLrcSynthesizer.DEFAULT_TUNING).formatted("bucket=$b (${group.size}首)"))
            }
        } else {
            for (song in songs.take(10)) {
                println("  " + evaluate(listOf(song), SmartKaraokeLrcSynthesizer.DEFAULT_TUNING).formatted(song.name))
            }
        }
        println(baseline.formatted("当前默认参数"))
        println(calibrated.formatted("网格拟合参数"))
        if (songs.any { it.lrcInputLines != null }) {
            val lrcOffsets = collectLrcEntryOffsets(songs)
            if (lrcOffsets.isNotEmpty()) {
                val sortedOff = lrcOffsets.sorted()
                println(
                    "网易云 LRC 行首 vs AMLL 真首字偏移: n=${sortedOff.size}, " +
                        "p25=${sortedOff[sortedOff.size / 4]}ms, " +
                        "median=${sortedOff[sortedOff.size / 2]}ms, " +
                        "p75=${sortedOff[sortedOff.size * 3 / 4]}ms",
                )
            }
            println(evaluate(songs, SmartKaraokeLrcSynthesizer.DEFAULT_TUNING, alignLineStart = true).formatted("剥离行首LRC偏差(默认)"))
            println(evaluate(songs, fitted, alignLineStart = true).formatted("剥离行首LRC偏差(拟合)"))
        }
        println(
            "拟合融合权重: planned=${fitted.plannedWeight}, typical=${fitted.typicalWeight}, " +
                "anchor=${fitted.anchorWeight}, phrase=${fitted.phraseBoundaryWeight}, " +
                "cluster=${fitted.clusterMedianWeight}, explicitEnd=${fitted.explicitEndWeight}",
        )
        println(
            "拟合细节参数: lineStartOffset=${fitted.lineStartOffsetMs}ms, " +
                "caesura=(std=${fitted.caesuraStandardMs}, strong=${fitted.caesuraStrongMs}, " +
                "cjk=${fitted.caesuraCjkSpaceMs}, word=${fitted.caesuraWordSpaceMs}), " +
                "zhOnset=${fitted.zhOnsetMs.joinToString(",")}, " +
                "zhFinal=${fitted.zhFinalWeight.joinToString(",") { "%.2f".format(it) }}",
        )

        assertTrue(baseline.sampleCount > 100, "应产出足够多的词起点样本")
        if (externalDir == null) {
            assertTrue(baseline.maeMs < 260.0, "基准 MAE 应控制在合理范围（实际 ${baseline.maeMs}ms）")
            assertTrue(baseline.medianErrorMs < 220.0, "基准中位数误差应控制在合理范围（实际 ${baseline.medianErrorMs}ms）")
            assertTrue(baseline.hit200Rate >= 0.45, "<200ms 命中率应 >= 45%（实际 ${baseline.hit200Rate}）")
        }
        assertTrue(calibrated.maeMs <= baseline.maeMs + 5.0, "校准后不应明显劣化")
    }

    companion object {

        @JvmStatic
        fun main(args: Array<String>) {
            val dir = args.firstOrNull()?.let(::File)
            val songs = if (dir != null && dir.exists()) {
                loadSongsFromDirectory(dir)
            } else {
                builtinBenchmarkCorpus()
            }
            if (songs.isEmpty()) {
                println("未加载到有效真逐字歌曲")
                return
            }
            val base = evaluate(songs, SmartKaraokeLrcSynthesizer.DEFAULT_TUNING)
            val fitted = calibrate(songs, SmartKaraokeLrcSynthesizer.DEFAULT_TUNING)
            val after = evaluate(songs, fitted)
            println(base.formatted("Baseline"))
            println(after.formatted("Calibrated"))
            println("Fitted tuning = $fitted")
        }

        fun loadSongsFromDirectory(dir: File): List<SongDataset> {
            if (!dir.exists()) return emptyList()
            val paired = mutableListOf<SongDataset>()
            // 1. 优先识别成对目录：<dir>/<songId>/(amll.ttml + netease.lrc)
            dir.listFiles()?.filter { it.isDirectory }?.sortedBy { it.name }?.forEach { sub ->
                val ttmlFile = File(sub, "amll.ttml")
                val lrcFile = File(sub, "netease.lrc")
                if (ttmlFile.isFile && lrcFile.isFile) {
                    val truth = runCatching { LyricsParser.parseTtml(ttmlFile.readText()) }.getOrNull()
                    val lrc = runCatching { LyricsParser.parseLrc(lrcFile.readText()) }.getOrNull()
                    val metaFile = File(sub, "meta.json")
                    val bucket = if (metaFile.isFile) {
                        Regex(""""bucket"\s*:\s*"([^"]+)"""").find(metaFile.readText())?.groupValues?.getOrNull(1)
                            ?: "mixed"
                    } else {
                        "mixed"
                    }
                    if (truth != null && lrc != null &&
                        truth.count { it.words.size >= 2 } >= 4 &&
                        lrc.count { it.text.isNotBlank() } >= 4
                    ) {
                        paired += SongDataset(
                            name = sub.name,
                            lines = truth,
                            lrcInputLines = lrc.map { it.copy(words = emptyList(), endTime = null) },
                            bucket = bucket,
                        )
                    }
                }
            }
            if (paired.isNotEmpty()) return paired

            // 2. 回退：扫描单文件 TTML / YRC / KRC
            val exts = setOf("ttml", "yrc", "krc", "lrc")
            return dir.walkTopDown()
                .filter { it.isFile && it.extension.lowercase() in exts }
                .mapNotNull { file ->
                    val parsed = runCatching { LyricsParser.parseText(file.readText()) }.getOrNull()
                        ?: return@mapNotNull null
                    val wordLines = parsed.count { it.words.size >= 2 }
                    if (wordLines < 4) return@mapNotNull null
                    SongDataset(file.name, parsed, keepAnchorLines = 0, stripLineEndTime = true)
                }
                .toList()
        }

        internal fun evaluate(
            songs: List<SongDataset>,
            tuning: SmartKaraokeLrcSynthesizer.SynthesisTuning,
            alignLineStart: Boolean = false,
        ): EvalMetrics {
            val errors = ArrayList<Long>(2048)
            for (song in songs) {
                val truthLines = song.lines
                val lrcInput = song.lrcInputLines
                if (lrcInput != null) {
                    val predicted = SmartKaraokeLrcSynthesizer.synthesize(lrcInput, tuning)
                    val matchedPairs = matchLrcLinesToTruth(predicted, truthLines)
                    for ((predLine, gtLine) in matchedPairs) {
                        if (gtLine.words.isEmpty() || predLine.words.isEmpty()) continue
                        val shift = if (alignLineStart) {
                            gtLine.words.first().beginTime - predLine.words.first().beginTime
                        } else {
                            0L
                        }
                        errors += compareWordStartsByCharOffset(gtLine.words, predLine.words, shift)
                    }
                } else {
                    val stripped = truthLines.mapIndexed { idx, line ->
                        val keepAnchor = idx < song.keepAnchorLines
                        if (keepAnchor) {
                            line
                        } else {
                            line.copy(
                                words = emptyList(),
                                endTime = if (song.stripLineEndTime) null else line.endTime,
                            )
                        }
                    }
                    val predicted = SmartKaraokeLrcSynthesizer.synthesize(stripped, tuning)
                    for (i in truthLines.indices) {
                        if (i < song.keepAnchorLines) continue
                        val gtWords = truthLines[i].words
                        val predWords = predicted[i].words
                        if (gtWords.isEmpty() || predWords.isEmpty()) continue
                        errors += compareWordStartsByCharOffset(gtWords, predWords, 0L)
                    }
                }
            }
            if (errors.isEmpty()) return EvalMetrics(0, 0.0, 0.0, 0.0, 0.0)
            val sorted = errors.sorted()
            val mae = errors.sum().toDouble() / errors.size
            val median = sorted[sorted.size / 2].toDouble()
            val hit100 = errors.count { it <= 100L }.toDouble() / errors.size
            val hit200 = errors.count { it <= 200L }.toDouble() / errors.size
            return EvalMetrics(errors.size, mae, median, hit100, hit200)
        }

        private fun collectLrcEntryOffsets(songs: List<SongDataset>): List<Long> {
            val out = ArrayList<Long>(1024)
            for (song in songs) {
                val lrc = song.lrcInputLines ?: continue
                val matched = matchLrcLinesToTruth(lrc, song.lines)
                for ((lrcLine, gtLine) in matched) {
                    val gtFirst = gtLine.words.firstOrNull()?.beginTime ?: continue
                    out += (gtFirst - lrcLine.time)
                }
            }
            return out
        }

        private fun normalizeLineForMatch(text: String): String = buildString(text.length) {
            for (c in text) {
                val lc = c.lowercaseChar()
                if (lc.isLetterOrDigit() || lc in '\u4E00'..'\u9FFF' ||
                    lc in '\u3040'..'\u30FF' || lc in '\uAC00'..'\uD7A3'
                ) {
                    append(lc)
                }
            }
        }

        private fun matchLrcLinesToTruth(
            predicted: List<SyncedLyricLine>,
            truthLines: List<SyncedLyricLine>,
        ): List<Pair<SyncedLyricLine, SyncedLyricLine>> {
            val truthNorms = truthLines.map { normalizeLineForMatch(it.text) }
            val matched = ArrayList<Pair<SyncedLyricLine, SyncedLyricLine>>(predicted.size)
            val usedTruth = BooleanArray(truthLines.size)
            for (pred in predicted) {
                val pNorm = normalizeLineForMatch(pred.text)
                if (pNorm.length < 2) continue
                var bestIdx = -1
                var bestDelta = Long.MAX_VALUE
                for (j in truthLines.indices) {
                    if (usedTruth[j]) continue
                    if (truthLines[j].words.isEmpty()) continue
                    if (truthNorms[j] != pNorm) continue
                    val delta = abs(truthLines[j].time - pred.time)
                    if (delta <= 2_500L && delta < bestDelta) {
                        bestDelta = delta
                        bestIdx = j
                    }
                }
                if (bestIdx >= 0) {
                    usedTruth[bestIdx] = true
                    matched += pred to truthLines[bestIdx]
                }
            }
            return matched
        }

        /** 按非空白字符偏移对齐两个分词列表，返回每个真逐字词起点的绝对误差（ms）。 */
        private fun compareWordStartsByCharOffset(
            gtWords: List<SyncedWord>,
            predWords: List<SyncedWord>,
            predShiftMs: Long = 0L,
        ): List<Long> {
            // 构建 pred 的 (nonWsStartOffset, nonWsEndOffset, beginTime, endTime)
            data class Span(val start: Int, val end: Int, val beginMs: Long, val endMs: Long)

            val predSpans = ArrayList<Span>(predWords.size)
            var pOff = 0
            for (pw in predWords) {
                val len = pw.text.count { !it.isWhitespace() }
                predSpans += Span(pOff, pOff + max(1, len), pw.beginTime + predShiftMs, pw.endTime + predShiftMs)
                pOff += len
            }

            val errors = ArrayList<Long>(gtWords.size)
            var gOff = 0
            for (gw in gtWords) {
                val len = gw.text.count { !it.isWhitespace() }
                if (len == 0) continue
                val match = predSpans.firstOrNull { gOff in it.start until it.end }
                    ?: predSpans.minByOrNull { abs(it.start - gOff) }
                if (match != null) {
                    errors += abs(match.beginMs - gw.beginTime)
                }
                gOff += len
            }
            return errors
        }

        /**
         * 坐标下降网格拟合：依次校准融合权重、气口、声母暗区、韵母权重与行首偏移。
         */
        internal fun calibrate(
            songs: List<SongDataset>,
            initial: SmartKaraokeLrcSynthesizer.SynthesisTuning,
        ): SmartKaraokeLrcSynthesizer.SynthesisTuning {
            var best = initial
            var bestScore = score(evaluate(songs, best))

            fun tryTuning(candidate: SmartKaraokeLrcSynthesizer.SynthesisTuning) {
                val m = evaluate(songs, candidate)
                val s = score(m)
                if (s < bestScore) {
                    best = candidate
                    bestScore = s
                }
            }

            // 1. 拟合 L254-L273 融合权重（2 轮坐标搜索）
            repeat(2) {
                for (w in listOf(0.25f, 0.45f, 0.65f, 0.85f, 1.15f, 1.45f)) {
                    tryTuning(best.copy(plannedWeight = w))
                }
                for (w in listOf(0.35f, 0.65f, 0.85f, 1.05f, 1.25f)) {
                    tryTuning(best.copy(typicalWeight = w))
                }
                for (w in listOf(0.80f, 1.00f, 1.15f, 1.40f, 1.80f)) {
                    tryTuning(best.copy(anchorWeight = w))
                }
                for (w in listOf(0.05f, 0.15f, 0.25f, 0.40f)) {
                    tryTuning(best.copy(phraseBoundaryWeight = w))
                }
                for (w in listOf(0.60f, 0.80f, 1.00f, 1.20f, 1.50f)) {
                    tryTuning(best.copy(clusterMedianWeight = w))
                }
                for (w in listOf(2.0f, 3.0f, 4.5f)) {
                    tryTuning(best.copy(explicitEndWeight = w))
                }
            }

            // 2. 校准行首偏移与气口毫秒数
            for (offset in listOf(0L, 20L, 40L, 60L, 80L, 100L, 130L, 160L)) {
                tryTuning(best.copy(lineStartOffsetMs = offset))
            }
            for (std in listOf(100L, 130L, 150L, 180L, 220L)) {
                tryTuning(best.copy(caesuraStandardMs = std))
            }
            for (wordGap in listOf(20L, 35L, 50L)) {
                tryTuning(best.copy(caesuraWordSpaceMs = wordGap))
            }
            for (cjkGap in listOf(60L, 90L, 120L)) {
                tryTuning(best.copy(caesuraCjkSpaceMs = cjkGap))
            }

            // 3. 校准 ZH_ONSET_MS 缩放与 ZH_FINAL_WEIGHT 对比度
            for (scale in listOf(0.6f, 0.8f, 1.0f, 1.2f)) {
                val scaledOnsets = LongArray(KaraokeArticulation.ZH_ONSET_MS.size) { i ->
                    (KaraokeArticulation.ZH_ONSET_MS[i] * scale).toLong()
                }
                tryTuning(best.copy(zhOnsetMs = scaledOnsets))
            }
            for (contrast in listOf(0.6f, 0.8f, 1.0f, 1.25f)) {
                val adjustedFinals = FloatArray(KaraokeArticulation.ZH_FINAL_WEIGHT.size) { i ->
                    1f + (KaraokeArticulation.ZH_FINAL_WEIGHT[i] - 1f) * contrast
                }
                tryTuning(best.copy(zhFinalWeight = adjustedFinals))
            }
            return best
        }

        private fun score(m: EvalMetrics): Double =
            m.maeMs + 0.5 * m.medianErrorMs - 80.0 * m.hit100Rate - 60.0 * m.hit200Rate

        // ============ 内置真逐字基准语料（覆盖抒情/快歌/英文/日文/混合/重复副歌/带endTime） ============

        internal fun builtinBenchmarkCorpus(): List<SongDataset> = listOf(
            buildChineseBalladSong(),
            buildChineseRapSong(),
            buildEnglishPopSong(),
            buildJapaneseAnimeSong(),
            buildMixedWithEndTimeSong(),
        )

        private fun buildChineseBalladSong(): SongDataset {
            // 模拟真实抒情慢歌：带气口、声母送气差异、句末开口拖音、14秒过门、重复副歌
            val lines = mutableListOf<SyncedLyricLine>()
            lines += makeZhLine(10_000L, "海风吹过你的脸庞", listOf(380, 390, 420, 370, 360, 260, 410, 950))
            lines += makeZhLine(14_200L, "带走了一整个夏天", listOf(390, 410, 270, 360, 400, 390, 440, 880))
            lines += makeZhLine(18_400L, "海风吹过你的脸庞", listOf(380, 400, 420, 360, 350, 270, 400, 940))
            lines += makeTokenLine(
                22_600L,
                listOf("我" to 350L, "还" to 320L, "在" to 340L, "路" to 410L, "口，" to 820L, "等" to 380L, "你" to 360L, "啊" to 1020L),
            )
            // 长过门行（跨度 14s，但只唱 ~3.5s）
            lines += makeZhLine(27_000L, "我们说好的永远", listOf(330, 310, 430, 460, 270, 420, 1180))
            lines += makeZhLine(41_000L, "时间带走所有遗憾", listOf(380, 400, 390, 420, 370, 380, 410, 760))
            lines += makeZhLine(45_200L, "只剩下雨声轻轻落", listOf(370, 400, 380, 340, 410, 420, 430, 780))
            lines += makeZhLine(49_400L, "在耳边慢慢散去", listOf(280, 380, 410, 420, 410, 430, 520))
            return SongDataset("zh_ballad", lines)
        }

        private fun buildChineseRapSong(): SongDataset {
            val lines = listOf(
                makeZhLine(5_000L, "快使用双截棍哼哼哈兮", List(10) { i -> if (i == 9) 340L else 210L }),
                makeZhLine(7_500L, "习武之人切记仁者无敌", List(10) { i -> if (i == 9) 320L else 210L }),
                makeZhLine(10_000L, "是谁在练太极风生水起", List(10) { i -> if (i == 9) 350L else 210L }),
                makeZhLine(12_500L, "快使用双截棍哼哼哈兮", List(10) { i -> if (i == 9) 340L else 210L }),
                // 过门行
                makeZhLine(15_000L, "如果我有轻功飞檐走壁", List(10) { i -> if (i == 9) 360L else 215L }),
                makeZhLine(21_000L, "为人耿直不屈一身正气", List(10) { i -> if (i == 9) 350L else 210L }),
            )
            return SongDataset("zh_rap", lines)
        }

        private fun buildEnglishPopSong(): SongDataset {
            // 英文歌：含多音节词与重复副歌
            val l0 = makeTokenLine(
                0L,
                listOf("I " to 280L, "want " to 360L, "it " to 240L, "that " to 320L, "way" to 920L),
            )
            val l1 = makeTokenLine(
                2_600L,
                listOf("tell " to 380L, "me " to 310L, "why" to 880L),
            )
            val l2 = makeTokenLine(
                4_600L,
                listOf("ba" to 330L, "by " to 280L, "you " to 310L, "are " to 220L, "my " to 280L, "fo" to 250L, "re" to 420L, "ver " to 290L, "dream" to 860L),
            )
            val l3 = makeTokenLine(
                8_200L,
                listOf("tell " to 370L, "me " to 300L, "why" to 900L),
            )
            val l4 = makeTokenLine(
                10_200L,
                listOf("beautiful " to 940L, "memories " to 920L, "never " to 640L, "fade " to 450L, "away" to 960L),
            )
            val l5 = makeTokenLine(
                14_600L,
                listOf("I " to 270L, "want " to 350L, "it " to 230L, "that " to 310L, "way" to 950L),
            )
            return SongDataset("en_pop", listOf(l0, l1, l2, l3, l4, l5))
        }

        private fun buildJapaneseAnimeSong(): SongDataset {
            val l0 = makeTokenLine(
                1_000L,
                listOf("涙" to 880L, "が" to 290L, "溢" to 590L, "れ" to 310L, "た" to 720L),
            )
            val l1 = makeTokenLine(
                4_200L,
                listOf("君" to 620L, "の" to 300L, "声" to 640L, "が" to 300L, "き" to 310L, "こ" to 310L, "え" to 310L, "る" to 460L),
            )
            val l2 = makeTokenLine(
                8_000L,
                listOf("が" to 310L, "っ" to 300L, "こ" to 310L, "う" to 310L, "の" to 300L, "帰" to 650L, "り" to 310L, "道" to 720L),
            )
            val l3 = makeTokenLine(
                12_000L,
                listOf("ず" to 310L, "っ" to 300L, "と" to 310L, "ー" to 420L, "続" to 640L, "い" to 300L, "て" to 310L, "る" to 520L),
            )
            val l4 = makeTokenLine(
                15_800L,
                listOf("忘" to 640L, "れ" to 310L, "な" to 310L, "い" to 310L, "よ" to 880L),
            )
            return SongDataset("ja_anime", listOf(l0, l1, l2, l3, l4))
        }

        private fun buildMixedWithEndTimeSong(): SongDataset {
            // 带真实 endTime 的 TTML 风格混合歌，且前两句作真逐字锚点
            val lines = listOf(
                makeTokenLine(
                    1_000L,
                    listOf("我" to 260L, "的" to 190L, "forever " to 820L, "dream" to 720L),
                ),
                makeTokenLine(
                    3_400L,
                    listOf("在" to 240L, "夜" to 300L, "色" to 300L, "里" to 290L, "shine" to 680L),
                ),
                makeTokenLine(
                    5_800L,
                    listOf("say " to 320L, "good" to 280L, "bye " to 360L, "的" to 190L, "夜" to 310L, "晚" to 540L),
                    explicitEnd = 7_800L,
                ),
                makeTokenLine(
                    11_000L,
                    listOf("再" to 290L, "也" to 240L, "回" to 310L, "不" to 260L, "去" to 310L, "了" to 220L),
                    explicitEnd = 12_630L,
                ),
                makeTokenLine(
                    16_000L,
                    listOf("oh " to 640L, "baby " to 620L, "stay" to 860L),
                    explicitEnd = 18_120L,
                ),
            )
            return SongDataset("mixed_end_time", lines, keepAnchorLines = 2, stripLineEndTime = false)
        }

        private fun makeZhLine(
            start: Long,
            text: String,
            durs: List<Long>,
            pauseIdx: Int = -1,
            pauseMs: Long = 0L,
        ): SyncedLyricLine {
            val words = ArrayList<SyncedWord>(text.length)
            var t = start
            for (i in text.indices) {
                val d = durs[i]
                words += SyncedWord(text[i].toString(), t, t + d)
                t += d
                if (i == pauseIdx) t += pauseMs
            }
            return SyncedLyricLine(time = start, endTime = words.last().endTime, text = text, words = words)
        }

        private fun makeTokenLine(
            start: Long,
            pieces: List<Pair<String, Long>>,
            explicitEnd: Long? = null,
        ): SyncedLyricLine {
            val words = ArrayList<SyncedWord>(pieces.size)
            var t = start
            for ((txt, dur) in pieces) {
                words += SyncedWord(txt, t, t + dur)
                t += dur
            }
            val end = explicitEnd ?: words.last().endTime
            return SyncedLyricLine(
                time = start,
                endTime = end,
                text = pieces.joinToString("") { it.first },
                words = words,
            )
        }
    }
}
