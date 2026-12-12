package cp.player.app.ui.navigation

/**
 * 侧边导航的次级入口清单（快捷项）。
 *
 * 平板宽轨、手机侧栏、桌面侧栏共用同一份，顺序即展示顺序。主 tab 与
 * 「设置 / 账号」是不可关闭的骨架，不在此处；这里只列可开关的快捷入口。
 *
 * 持久化是一个逗号分隔的 key 串（见 `AppModel.navShortcutsFlow`），
 * [decode] 对未知 key、重复项与空值逐条收敛，老版本存下的值不会炸。
 */
object NavShortcuts {
    /** 「一个都不显示」的持久化哨兵：空串会被当成「从未设置」回落默认值。 */
    const val NONE = "-"

    const val LIKED = "liked"
    const val LOCAL = "local"
    const val RECENT = "recent"
    const val DOWNLOADS = "downloads"
    const val MESSAGES = "messages"
    const val INSIGHTS = "insights"

    /** 全部可选项（设置页按此顺序列出）。 */
    val ALL: List<String> = listOf(LIKED, LOCAL, RECENT, DOWNLOADS, MESSAGES, INSIGHTS)

    /** 默认全部开启。 */
    val DEFAULT: List<String> = ALL

    /** 编码为持久化串；空列表写成 [NONE]，以免与「从未设置」混淆。 */
    fun encode(keys: List<String>): String = sanitize(keys).joinToString(",").ifEmpty { NONE }

    /** 解析持久化串；`null` / 空串回落默认值，未知 key 丢弃，重复项只留第一次。 */
    fun decode(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return DEFAULT
        if (raw.trim() == NONE) return emptyList()
        return sanitize(raw.split(','))
    }

    /** 只保留 [ALL] 中已知的 key，去重且保持传入顺序。 */
    fun sanitize(keys: List<String>): List<String> {
        val known = ALL.toSet()
        return keys.map { it.trim() }
            .filter { it in known }
            .distinct()
    }
}
