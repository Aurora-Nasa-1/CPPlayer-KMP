package cp.player.core.util

/**
 * 全仓统一的语义化版本号（SemVer）解析与比较工具。
 *
 * 收敛原先分散在 `AppUpdateChecker`、`PluginVersion`、`AppMonitoring`、
 * `DesktopMonitoring` 中的多份版本比较实现；支持可选 `v` / `debug-v` 前缀
 * 及构建元数据（`+build` 不参与比较）。
 */
object SemVer {

    private val coreRegex = Regex("^(\\d+)(?:\\.(\\d+))?(?:\\.(\\d+))?(?:-([0-9A-Za-z.-]+))?(?:\\+[0-9A-Za-z.-]+)?$")
    private val splitPreToken = Regex("^([a-zA-Z]*)(\\d*)$")

    data class Parsed(
        val major: Int,
        val minor: Int,
        val patch: Int,
        val prerelease: String?,
    ) : Comparable<Parsed> {
        override fun compareTo(other: Parsed): Int {
            if (major != other.major) return major.compareTo(other.major)
            if (minor != other.minor) return minor.compareTo(other.minor)
            if (patch != other.patch) return patch.compareTo(other.patch)
            return comparePrerelease(prerelease, other.prerelease)
        }
    }

    /** 规范化原始版本号或 Git Tag（剥离 `debug-v` / `v` 与 `+build` 后缀）。 */
    fun normalize(raw: String): String = raw.trim()
        .removePrefix("debug-v")
        .removePrefix("v")
        .substringBefore('+')
        .trim()

    /** 解析版本号；非法格式返回 `null`。 */
    fun parseOrNull(raw: String): Parsed? {
        val cleaned = normalize(raw)
        val match = coreRegex.matchEntire(cleaned) ?: return null
        val major = match.groupValues[1].toIntOrNull() ?: return null
        val minor = match.groupValues[2].takeIf { it.isNotEmpty() }?.toIntOrNull() ?: 0
        val patch = match.groupValues[3].takeIf { it.isNotEmpty() }?.toIntOrNull() ?: 0
        val pre = match.groupValues[4].takeIf { it.isNotEmpty() }
        return Parsed(major = major, minor = minor, patch = patch, prerelease = pre)
    }

    /**
     * 比较两个版本号或 Tag。
     *
     * 对无法按严格正则解析的历史/宽容输入，退回按 `.` 分段的容错比较以保持向后兼容。
     */
    fun compare(v1: String, v2: String): Int {
        val p1 = parseOrNull(v1)
        val p2 = parseOrNull(v2)
        if (p1 != null && p2 != null) return p1.compareTo(p2)
        return compareLenient(v1, v2)
    }

    /** 判断 [version] 是否落在 `[minInclusive, maxExclusive)` 区间内。 */
    fun isInRange(
        version: String,
        minInclusive: String? = null,
        maxExclusive: String? = null,
        maxInclusive: String? = null,
    ): Boolean {
        if (!minInclusive.isNullOrBlank() && compare(version, minInclusive) < 0) return false
        if (!maxExclusive.isNullOrBlank() && compare(version, maxExclusive) >= 0) return false
        if (!maxInclusive.isNullOrBlank() && compare(version, maxInclusive) > 0) return false
        return true
    }

    private fun compareLenient(v1: String, v2: String): Int {
        fun splitParts(raw: String): Pair<List<Int>, String?> {
            val cleaned = normalize(raw)
            val dash = cleaned.indexOf('-')
            val numeric = if (dash >= 0) cleaned.substring(0, dash) else cleaned
            val pre = if (dash >= 0) cleaned.substring(dash + 1).takeIf { it.isNotEmpty() } else null
            return numeric.split('.').map { it.toIntOrNull() ?: 0 } to pre
        }

        val (n1, pre1) = splitParts(v1)
        val (n2, pre2) = splitParts(v2)
        val maxLen = maxOf(n1.size, n2.size)
        for (i in 0 until maxLen) {
            val a = n1.getOrElse(i) { 0 }
            val b = n2.getOrElse(i) { 0 }
            if (a != b) return a.compareTo(b)
        }
        return comparePrerelease(pre1, pre2)
    }

    private fun comparePrerelease(pre1: String?, pre2: String?): Int {
        if (pre1 == null && pre2 == null) return 0
        if (pre1 != null && pre2 == null) return -1
        if (pre1 == null && pre2 != null) return 1
        val aParts = pre1!!.split('.')
        val bParts = pre2!!.split('.')
        val count = minOf(aParts.size, bParts.size)
        for (i in 0 until count) {
            val a = aParts[i]
            val b = bParts[i]
            if (a == b) continue
            val aNum = a.toIntOrNull()
            val bNum = b.toIntOrNull()
            if (aNum != null && bNum != null) return aNum.compareTo(bNum)
            if (aNum != null) return -1
            if (bNum != null) return 1
            val m1 = splitPreToken.matchEntire(a)
            val m2 = splitPreToken.matchEntire(b)
            if (m1 != null && m2 != null && m1.groupValues[1] == m2.groupValues[1] &&
                m1.groupValues[2].isNotEmpty() && m2.groupValues[2].isNotEmpty()
            ) {
                val n1 = m1.groupValues[2].toIntOrNull() ?: 0
                val n2 = m2.groupValues[2].toIntOrNull() ?: 0
                if (n1 != n2) return n1.compareTo(n2)
            }
            return a.compareTo(b)
        }
        return aParts.size.compareTo(bParts.size)
    }
}
