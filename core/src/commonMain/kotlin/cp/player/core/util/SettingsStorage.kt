package cp.player.core.util

/**
 * 键值存储抽象（替代 Android SharedPreferences）。
 *
 * 每个平台提供 actual 实现：
 * - Android：SharedPreferences
 * - Desktop：内存 Map + 可选持久化
 *
 * 用于 cookie、最近 Provider ID、缓存元信息等。
 */
interface SettingsStorage {
    fun getString(key: String, default: String? = null): String?
    fun putString(key: String, value: String?)
    fun remove(key: String)
    fun contains(key: String): Boolean
    /** 清空全部（主要用于测试/重置） */
    fun clear()

    /** 返回当前命名空间的全部键值快照（用于备份/导出）。 */
    fun getAll(): Map<String, String> = emptyMap()

    /** 批量写入键值（保留未出现在 [entries] 中的键）。 */
    fun putAll(entries: Map<String, String>) {
        entries.forEach { (k, v) -> putString(k, v) }
    }

    /** 原子替换当前命名空间的全部键值（清空旧键后写入 [entries]）。 */
    fun replaceAll(entries: Map<String, String>) {
        clear()
        putAll(entries)
    }
}

/**
 * 平台提供的默认 [SettingsStorage] 工厂。
 * 由各平台 actual 提供（命名空间隔离通过 [namespace] 参数）。
 */
expect fun defaultSettingsStorage(namespace: String = "cp_player_prefs"): SettingsStorage

/**
 * 枚举当前平台上已落盘的全部 [SettingsStorage] 命名空间名称。
 * 用于全量备份/导出时自动发现动态命名空间（如 `provider_config_<id>`）。
 */
expect fun listSettingsNamespaces(): List<String>