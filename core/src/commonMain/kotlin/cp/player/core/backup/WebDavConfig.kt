package cp.player.core.backup

import cp.player.core.util.SecretCipher
import cp.player.core.util.SettingsStorage
import cp.player.core.util.defaultSecretCipher
import cp.player.core.util.defaultSettingsStorage
import cp.player.core.util.readSecret
import cp.player.core.util.sealSecret
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * WebDAV 备份配置（密码通过 [SecretCipher] 加密落盘）。
 */
@Serializable
data class WebDavConfig(
    val enabled: Boolean = false,
    val serverUrl: String = "",
    val username: String = "",
    val password: String = "",
    val remoteDir: String = DEFAULT_REMOTE_DIR,
    val autoBackupEnabled: Boolean = false,
    val autoBackupIntervalHours: Int = 24,
    val maxBackupsToKeep: Int = 10,
    val includeSensitive: Boolean = false,
    val defaultCategories: Set<BackupCategory> = BackupCategory.DEFAULT_SELECTION,
    val lastBackupAtMs: Long = 0L,
    val lastBackupStatus: String = "",
    val lastBackupError: String = "",
    val lastRestoreAtMs: Long = 0L,
) {
    /** 服务器地址与目录是否已基本填写完整。 */
    val isConfigured: Boolean
        get() = serverUrl.trim().isNotBlank()

    companion object {
        const val DEFAULT_REMOTE_DIR = "/CPPlayer/backups"
        const val NAMESPACE = BackupKeyClassifier.WEBDAV_NAMESPACE
    }
}

/** 云端 WebDAV 文件/备份条目。 */
data class WebDavRemoteFile(
    val name: String,
    val href: String,
    val sizeBytes: Long,
    val lastModified: String = "",
    val isDirectory: Boolean = false,
) {
    val isBackupArchive: Boolean
        get() = !isDirectory && (
            name.endsWith(".zip", ignoreCase = true) ||
                name.endsWith(".cpbackup", ignoreCase = true)
            )
}

/** WebDAV 配置持久化存储（密码使用平台 [SecretCipher] 加密）。 */
class WebDavConfigStore(
    private val storage: SettingsStorage = defaultSettingsStorage(WebDavConfig.NAMESPACE),
    private val cipher: SecretCipher = defaultSecretCipher(),
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun load(): WebDavConfig {
        val raw = storage.getString(KEY_CONFIG_JSON)
        val base = if (!raw.isNullOrBlank()) {
            runCatching { json.decodeFromString<WebDavConfig>(raw) }.getOrDefault(WebDavConfig())
        } else {
            WebDavConfig()
        }
        val storedPassword = storage.getString(KEY_PASSWORD)
        val decrypted = cipher.readSecret(storedPassword)
        return base.copy(password = decrypted)
    }

    fun save(config: WebDavConfig) {
        val normalized = config.copy(
            serverUrl = WebDavUrlUtils.normalizeServerUrl(config.serverUrl),
            remoteDir = WebDavUrlUtils.normalizeRemoteDir(config.remoteDir),
            password = "", // 密码单独加密存放，绝不写入明文 JSON
        )
        storage.putString(KEY_CONFIG_JSON, json.encodeToString(normalized))
        if (config.password.isEmpty()) {
            storage.remove(KEY_PASSWORD)
        } else {
            storage.putString(KEY_PASSWORD, cipher.sealSecret(config.password))
        }
    }

    fun updateLastBackup(atMs: Long, status: String, error: String = "") {
        val current = load()
        save(current.copy(lastBackupAtMs = atMs, lastBackupStatus = status, lastBackupError = error))
    }

    fun updateLastRestore(atMs: Long) {
        val current = load()
        save(current.copy(lastRestoreAtMs = atMs))
    }

    private companion object {
        const val KEY_CONFIG_JSON = "config_json"
        const val KEY_PASSWORD = "password_sealed"
    }
}

/** WebDAV URL 与路径规范化工具。 */
object WebDavUrlUtils {
    fun normalizeServerUrl(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        return trimmed.trimEnd('/')
    }

    fun normalizeRemoteDir(raw: String): String {
        val trimmed = raw.trim().replace('\\', '/')
        if (trimmed.isEmpty() || trimmed == "/") return "/"
        val segments = trimmed.split('/').filter { it.isNotBlank() && it != "." }
        if (segments.any { it == ".." }) return WebDavConfig.DEFAULT_REMOTE_DIR
        return "/" + segments.joinToString("/")
    }

    fun joinUrl(serverUrl: String, remotePath: String, trailingSlash: Boolean = false): String {
        val base = normalizeServerUrl(serverUrl)
        val segments = remotePath.replace('\\', '/').split('/').filter { it.isNotBlank() }
        val encoded = segments.joinToString("/") { encodePathSegment(it) }
        val full = if (encoded.isEmpty()) base else "$base/$encoded"
        return if (trailingSlash && !full.endsWith('/')) "$full/" else full
    }

    fun fileNameFromHref(href: String): String {
        val withoutQuery = href.substringBefore('?').substringBefore('#').trimEnd('/')
        val last = withoutQuery.substringAfterLast('/')
        return decodePercent(last)
    }

    fun encodePathSegment(segment: String): String {
        val bytes = segment.encodeToByteArray()
        val out = StringBuilder(bytes.size)
        for (b in bytes) {
            val c = b.toInt() and 0xFF
            val unreserved = (c in 'A'.code..'Z'.code) ||
                (c in 'a'.code..'z'.code) ||
                (c in '0'.code..'9'.code) ||
                c == '-'.code || c == '_'.code || c == '.'.code || c == '~'.code
            if (unreserved) {
                out.append(c.toChar())
            } else {
                out.append('%')
                out.append(HEX[c ushr 4])
                out.append(HEX[c and 0x0F])
            }
        }
        return out.toString()
    }

    fun decodePercent(input: String): String {
        if (!input.contains('%')) return input
        val out = ArrayList<Byte>(input.length)
        var i = 0
        while (i < input.length) {
            val ch = input[i]
            if (ch == '%' && i + 2 < input.length) {
                val hi = input[i + 1].digitToIntOrNull(16)
                val lo = input[i + 2].digitToIntOrNull(16)
                if (hi != null && lo != null) {
                    out.add(((hi shl 4) or lo).toByte())
                    i += 3
                    continue
                }
            }
            ch.toString().encodeToByteArray().forEach { out.add(it) }
            i++
        }
        return out.toByteArray().decodeToString()
    }

    private const val HEX = "0123456789ABCDEF"
}
