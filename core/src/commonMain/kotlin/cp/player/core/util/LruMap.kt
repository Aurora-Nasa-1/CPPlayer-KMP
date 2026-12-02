package cp.player.core.util

/**
 * 跨平台有界 LRU 映射缓存。
 *
 * Kotlin 多平台标准库的 [LinkedHashMap] 仅保证插入序且在非 JVM 平台上为 final，
 * 因此通过「访问或更新时先删后插」在 [LinkedHashMap] 上维护访问顺序（表头为最久未用）。
 */
internal class LruMap<K, V>(
    private val maxSize: Int = Int.MAX_VALUE,
) {
    private val map = LinkedHashMap<K, V>()

    val size: Int
        get() = map.size

    operator fun get(key: K): V? {
        val value = map.remove(key) ?: return null
        map[key] = value
        return value
    }

    operator fun set(key: K, value: V) {
        map.remove(key)
        map[key] = value
        trimTo(maxSize)
    }

    fun remove(key: K): V? = map.remove(key)

    fun clear() = map.clear()

    fun trimTo(limit: Int) {
        val bounded = limit.coerceAtLeast(0)
        while (map.size > bounded) {
            val eldest = map.keys.firstOrNull() ?: break
            map.remove(eldest)
        }
    }

    inline fun removeAllValues(predicate: (V) -> Boolean) {
        val iterator = map.entries.iterator()
        while (iterator.hasNext()) {
            if (predicate(iterator.next().value)) {
                iterator.remove()
            }
        }
    }
}
