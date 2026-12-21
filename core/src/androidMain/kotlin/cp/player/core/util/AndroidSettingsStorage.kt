package cp.player.core.util

import android.content.Context

/**
 * Android [SettingsStorage] 基于 SharedPreferences。
 * [namespace] 用作 SharedPreferences 文件名。
 */
class AndroidSettingsStorage(
    private val context: Context,
    namespace: String = "cp_player_prefs"
) : SettingsStorage {
    private val prefs = context.getSharedPreferences(namespace, Context.MODE_PRIVATE)

    override fun getString(key: String, default: String?): String? = prefs.getString(key, default)
    override fun putString(key: String, value: String?) = prefs.edit().apply {
        if (value == null) remove(key) else putString(key, value)
    }.apply()
    override fun remove(key: String) = prefs.edit().remove(key).apply()
    override fun contains(key: String): Boolean = prefs.contains(key)
    override fun clear() = prefs.edit().clear().apply()
    override fun getAll(): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        prefs.all.forEach { (k, v) ->
            if (v != null) result[k] = v.toString()
        }
        return result
    }
    override fun putAll(entries: Map<String, String>) {
        if (entries.isEmpty()) return
        prefs.edit().apply {
            entries.forEach { (k, v) -> putString(k, v) }
        }.apply()
    }
    override fun replaceAll(entries: Map<String, String>) {
        prefs.edit().apply {
            clear()
            entries.forEach { (k, v) -> putString(k, v) }
        }.apply()
    }
}

/** Android 默认存储工厂：使用应用 Context（由调用方注入）。 */
private var appContext: Context? = null

/** 在 Application.onCreate 中注入应用级 Context，供默认存储使用。 */
fun initKmpAndroidContext(context: Context) {
    if (appContext == null) appContext = context.applicationContext
}

/** 取回已注入的应用级 Context（供 core 的 Android 平台实现访问 ContentResolver）。 */
internal fun kmpAndroidAppContext(): Context? = appContext

actual fun defaultSettingsStorage(namespace: String): SettingsStorage {
    val ctx = appContext ?: error("Call initKmpAndroidContext(context) in Application.onCreate() first")
    return AndroidSettingsStorage(ctx, namespace)
}

actual fun listSettingsNamespaces(): List<String> {
    val ctx = appContext ?: return emptyList()
    val prefsDir = java.io.File(ctx.applicationInfo.dataDir, "shared_prefs")
    if (!prefsDir.isDirectory) return emptyList()
    return prefsDir.listFiles()
        ?.asSequence()
        ?.filter { it.isFile && it.name.endsWith(".xml") }
        ?.map { it.name.removeSuffix(".xml") }
        ?.filter { it.isNotBlank() }
        ?.sorted()
        ?.toList()
        .orEmpty()
}