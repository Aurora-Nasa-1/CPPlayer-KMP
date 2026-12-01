package cp.player.core.util

import kotlinx.browser.window

private class WebSettingsStorage(private val namespace: String) : SettingsStorage {
    private val memoryFallback = HashMap<String, String>()

    private fun fullKey(key: String): String = "$namespace:$key"

    override fun getString(key: String, default: String?): String? =
        runCatching { window.localStorage.getItem(fullKey(key)) }
            .getOrElse { memoryFallback[fullKey(key)] }
            ?: default

    override fun putString(key: String, value: String?) {
        val k = fullKey(key)
        if (value == null) {
            remove(key)
            return
        }
        memoryFallback[k] = value
        runCatching { window.localStorage.setItem(k, value) }
    }

    override fun remove(key: String) {
        val k = fullKey(key)
        memoryFallback.remove(k)
        runCatching { window.localStorage.removeItem(k) }
    }

    override fun contains(key: String): Boolean {
        val k = fullKey(key)
        return runCatching { window.localStorage.getItem(k) != null }
            .getOrElse { k in memoryFallback }
    }

    override fun clear() {
        val prefix = "$namespace:"
        memoryFallback.keys.removeAll { it.startsWith(prefix) }
        runCatching {
            val storage = window.localStorage
            val toRemove = buildList {
                for (i in 0 until storage.length) {
                    val k = storage.key(i)
                    if (k != null && k.startsWith(prefix)) add(k)
                }
            }
            toRemove.forEach { storage.removeItem(it) }
        }
    }
}

actual fun defaultSettingsStorage(namespace: String): SettingsStorage = WebSettingsStorage(namespace)
