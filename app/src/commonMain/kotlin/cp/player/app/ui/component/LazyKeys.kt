package cp.player.app.ui.component

/**
 * 为 Lazy 列表生成稳定且**绝对唯一**的 item key：
 * - 无重复时原样保留 [keyOf] 的返回值，确保 `animateItem()`、智能滚动高亮与位置恢复零影响；
 * - 出现重复 key（例如上游/第三方音源返回多条占位 ID `wy:0`、或最近播放里同一首歌出现多次）时，
 *   仅对第 2 条及以后的重复项追加 `#1`、`#2` 后缀，杜绝 Compose 抛出
 *   `IllegalArgumentException: Key "..." was already used.`。
 */
internal fun <T> uniqueLazyKeys(items: List<T>, keyOf: (T) -> String): List<String> {
    if (items.isEmpty()) return emptyList()
    val counts = HashMap<String, Int>(items.size)
    return List(items.size) { index ->
        val base = keyOf(items[index])
        val seen = counts[base] ?: 0
        counts[base] = seen + 1
        if (seen == 0) base else "$base#$seen"
    }
}
