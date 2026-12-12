package cp.player.core.playback

/**
 * 解析 AutoEQ 生成的 `ParametricEQ.txt`（Equalizer APO 风格参数均衡文本）。
 *
 * 典型输入：
 * ```
 * Preamp: -6.2 dB
 * Filter 1: ON PK Fc 31 Hz Gain 6.0 dB Q 0.707
 * Filter 2: ON LS Fc 105 Hz Gain -3.2 dB Q 0.707
 * Filter 3: ON HS Fc 8000 Hz Gain 2.0 dB Q 0.707
 * Filter 4: OFF PK Fc 12000 Hz Gain 0.0 dB Q 1.41
 * ```
 *
 * 设计取舍：
 * - **逐行容错**：只把 `Filter N: ...` 行当滤波器；注释、`Preamp`、其它 APO 指令忽略。
 *   单行缺类型 / 频点 / 增益时计为坏行并跳过，不让整个导入失败（文件里常带说明注释）。
 * - **OFF 行跳过**但单独计数，UI 可提示「N 段已禁用未导入」。
 * - 类型缩写走 [EqFilterType.fromToken]，兼容 PK / LS / HS / LP / HP / N 及常见别名。
 * - 解析出的频点 / 增益 / Q 立即夹到 [EqBand] 声明的合法区间，与持久化、映射器同一套范围。
 * - 不做全局前级增益落地：模型里没有独立 preamp 字段，[Result.preampDb] 仅作为建议值
 *   返回给 UI 提示用户（AutoEQ 的负前级是为了给正增益滤波器留余量，避免削顶）。
 */
object AutoEqParser {

    data class Result(
        /** 文件声明的建议前级增益（dB）；没有 Preamp 行时为 null。 */
        val preampDb: Float?,
        /** 成功解析且处于 ON 状态的滤波器（已夹取范围、截断到引擎最大段数）。 */
        val bands: List<EqBand>,
        /** `OFF` 状态被跳过的滤波器行数。 */
        val offCount: Int,
        /** 形如 Filter 行但缺类型 / 频点 / 增益而无法解析的行数。 */
        val malformedCount: Int,
        /** 滤波器数超过 [EqualizerConfig.MAX_BAND_COUNT] 被截断时为 true。 */
        val truncated: Boolean,
    ) {
        val isEmpty: Boolean get() = bands.isEmpty()
    }

    private val preampRegex =
        Regex("""Preamp\s*:\s*([-+]?\d*\.?\d+)\s*dB""", RegexOption.IGNORE_CASE)
    private val filterLineRegex =
        Regex("""^\s*Filter(?:\s+\d+)?\s*:\s*(.*)$""", RegexOption.IGNORE_CASE)
    private val fcRegex =
        Regex("""Fc\s+([-+]?\d*\.?\d+)\s*Hz""", RegexOption.IGNORE_CASE)
    private val gainRegex =
        Regex("""Gain\s+([-+]?\d*\.?\d+)\s*dB""", RegexOption.IGNORE_CASE)
    private val qRegex =
        Regex("""\bQ\s+([-+]?\d*\.?\d+)""", RegexOption.IGNORE_CASE)
    private val whitespaceRegex = Regex("""\s+""")

    fun parse(text: String): Result {
        val preamp = preampRegex.find(text)?.groupValues?.getOrNull(1)?.toFloatOrNull()

        val bands = ArrayList<EqBand>()
        var offCount = 0
        var malformedCount = 0
        var truncated = false

        for (rawLine in text.lineSequence()) {
            val lineMatch = filterLineRegex.find(rawLine) ?: continue
            val rest = lineMatch.groupValues[1].trim()
            if (rest.isEmpty()) continue

            val tokens = rest.split(whitespaceRegex).filter { it.isNotEmpty() }
            val first = tokens.firstOrNull()?.uppercase()
            if (first == "OFF") {
                offCount++
                continue
            }

            // 标准格式是 "ON PK Fc ..."，但不依赖固定位置：在整行 token 里找第一个可识别类型，
            // ON/OFF/Fc/Gain/Hz/dB/数值都不会命中类型别名。
            val type = tokens.firstNotNullOfOrNull { EqFilterType.fromToken(it) }
            val fc = fcRegex.find(rest)?.groupValues?.getOrNull(1)?.toFloatOrNull()
            val gain = gainRegex.find(rest)?.groupValues?.getOrNull(1)?.toFloatOrNull()
            val q = qRegex.find(rest)?.groupValues?.getOrNull(1)?.toFloatOrNull()

            if (type == null || fc == null || gain == null) {
                malformedCount++
                continue
            }

            if (bands.size >= EqualizerConfig.MAX_BAND_COUNT) {
                truncated = true
                continue
            }

            bands += EqBand(
                gainDb = gain.coerceIn(EqBand.EQ_GAIN_MIN_DB, EqBand.EQ_GAIN_MAX_DB),
                frequencyHz = fc.coerceIn(EqBand.EQ_FREQ_MIN_HZ, EqBand.EQ_FREQ_MAX_HZ),
                type = type,
                q = q?.takeIf { it.isFinite() && it > 0f }
                    ?.coerceIn(EqBand.EQ_Q_MIN, EqBand.EQ_Q_MAX),
            )
        }

        return Result(
            preampDb = preamp?.takeIf { it.isFinite() },
            bands = bands,
            offCount = offCount,
            malformedCount = malformedCount,
            truncated = truncated,
        )
    }
}
