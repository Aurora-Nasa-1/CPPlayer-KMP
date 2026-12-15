package cp.player.app.update

import cp.player.app.version.AppUpstream
import cp.player.app.version.UpstreamApiStyle
import cp.player.app.version.UpstreamKind
import cp.player.app.version.UpstreamRepository
import cp.player.core.util.SettingsStorage
import cp.player.core.util.defaultSettingsStorage
import cp.player.core.util.stableHash64
import io.ktor.http.Url

/** 自定义更新源 URL 校验失败原因（UI 负责本地化文案）。 */
enum class RepoUrlError {
    EMPTY,
    NOT_HTTPS,
    INVALID_FORMAT,
    UNSUPPORTED_HOST,
}

sealed interface RepoUrlValidation {
    data class Valid(val repository: UpstreamRepository) : RepoUrlValidation
    data class Invalid(val error: RepoUrlError) : RepoUrlValidation
}

/**
 * 应用更新相关持久化偏好的唯一入口。
 *
 * 键全部位于 `app_update_settings` 命名空间（沿用旧版 `auto_update_enabled` 键，
 * 老用户关闭自动更新的选择不会丢）。
 */
object AppUpdateSettings {
    const val NAMESPACE = "app_update_settings"
    const val RELEASES_CACHE_NAMESPACE = "app_update_releases_cache"

    const val KEY_AUTO_UPDATE_ENABLED = "auto_update_enabled"
    const val KEY_CUSTOM_REPO_URL = "custom_repo_url"
    const val KEY_INTEGRITY_STATUS = "integrity_status"
    const val KEY_INTEGRITY_LOCAL_SHA256 = "integrity_local_sha256"
    const val KEY_INTEGRITY_EXPECTED_SHA256 = "integrity_expected_sha256"
    const val KEY_INTEGRITY_CHECKED_AT_MS = "integrity_checked_at_ms"
    const val KEY_INTEGRITY_DETAIL = "integrity_detail"

    /** 完整性不匹配锁存：为 true 时任何路径都不得自动检查更新，直到重新校验通过。 */
    const val KEY_TAMPER_LATCHED = "integrity_tamper_latched"

    /** 记录「自动更新是被完整性校验关掉的」，校验通过后可安全恢复，不覆盖用户手动关闭。 */
    const val KEY_DISABLED_BY_INTEGRITY = "auto_update_disabled_by_integrity"

    fun storage(): SettingsStorage = defaultSettingsStorage(NAMESPACE)

    /**
     * 自动检查更新是否开启。
     *
     * 除了用户偏好，还必须尊重完整性锁存：即使设置文件被恶意改回 `auto_update_enabled=true`，
     * 只要锁存还在就不允许自动检查。
     */
    fun isAutoUpdateEnabled(storage: SettingsStorage = storage()): Boolean {
        if (storage.getString(KEY_TAMPER_LATCHED) == "true") return false
        return storage.getString(KEY_AUTO_UPDATE_ENABLED, "true") != "false"
    }

    fun setAutoUpdateEnabled(enabled: Boolean, storage: SettingsStorage = storage()) {
        storage.putString(KEY_AUTO_UPDATE_ENABLED, if (enabled) "true" else "false")
        if (enabled) {
            storage.remove(KEY_TAMPER_LATCHED)
            storage.remove(KEY_DISABLED_BY_INTEGRITY)
        }
    }

    /** 强制启用自动更新并解除所有完整性锁存（自定义仓库保存 / 校验恢复时使用）。 */
    fun forceEnableAutoUpdate(storage: SettingsStorage = storage()) {
        storage.putString(KEY_AUTO_UPDATE_ENABLED, "true")
        storage.remove(KEY_TAMPER_LATCHED)
        storage.remove(KEY_DISABLED_BY_INTEGRITY)
    }

    /** 完整性不匹配：立即关闭自动检查并锁存。 */
    fun onIntegrityMismatch(storage: SettingsStorage = storage()) {
        if (storage.getString(KEY_AUTO_UPDATE_ENABLED, "true") != "false") {
            storage.putString(KEY_DISABLED_BY_INTEGRITY, "true")
        }
        storage.putString(KEY_AUTO_UPDATE_ENABLED, "false")
        storage.putString(KEY_TAMPER_LATCHED, "true")
    }

    /** 完整性校验通过：解除锁存；若自动更新是被校验关掉的则恢复，不覆盖用户手动关闭。 */
    fun onIntegrityVerified(storage: SettingsStorage = storage()) {
        storage.remove(KEY_TAMPER_LATCHED)
        if (storage.getString(KEY_DISABLED_BY_INTEGRITY) == "true") {
            storage.putString(KEY_AUTO_UPDATE_ENABLED, "true")
            storage.remove(KEY_DISABLED_BY_INTEGRITY)
        }
    }

    fun clearReleaseCache() {
        try {
            defaultSettingsStorage(RELEASES_CACHE_NAMESPACE).clear()
        } catch (_: Throwable) {
            // 清缓存失败不影响更新源切换。
        }
    }
}

/**
 * 运行期更新源解析与自定义仓库链接管理。
 *
 * 安全约束（对抗恶意链接 / 误填）：
 * - 只接受 `https://`，拒绝 `http://`、`file://`、`javascript:` 等协议；
 * - 拒绝带 userinfo（`https://user:pass@host/...`）、查询串与 fragment 的链接，避免视觉欺骗；
 * - 拒绝 localhost / 私网 IP / 单标签主机名，避免把更新请求指向本机或内网服务；
 * - owner / repo 只允许 `[A-Za-z0-9_.-]` 且禁止 `..`，防止路径穿越与 URL 拼接注入；
 * - 自定义仓库只影响运行期请求，不能改变编译期 [AppUpstream.isOfficialBuild] 信任锚。
 */
object AppUpdateSource {
    private val ownerRegex = Regex("^[A-Za-z0-9](?:[A-Za-z0-9_.-]{0,99})$")
    private val repoRegex = Regex("^[A-Za-z0-9_.-]{1,100}$")
    private val ipv4Regex = Regex("^(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})$")
    private val shorthandRegex = Regex("^[A-Za-z0-9](?:[A-Za-z0-9_.-]{0,99})/[A-Za-z0-9_.-]{1,100}$")

    fun customRepository(storage: SettingsStorage = AppUpdateSettings.storage()): UpstreamRepository? {
        val raw = storage.getString(AppUpdateSettings.KEY_CUSTOM_REPO_URL)?.trim().orEmpty()
        if (raw.isEmpty()) return null
        return (validateCustomRepoUrl(raw) as? RepoUrlValidation.Valid)?.repository
    }

    fun activeRepository(storage: SettingsStorage = AppUpdateSettings.storage()): UpstreamRepository =
        customRepository(storage) ?: AppUpstream.defaultRepository()

    fun isCustomRepoActive(storage: SettingsStorage = AppUpdateSettings.storage()): Boolean =
        customRepository(storage) != null

    /**
     * 保存自定义仓库并启用自动更新。
     *
     * 要求：用户显式选择自定义仓库即视为选择「跟随该仓库更新」，因此同时启用自动更新、
     * 解除旧的完整性锁存并清空旧仓库的发布缓存（避免把官方仓库的 releases 缓存用到新源上）。
     */
    fun saveCustomRepository(
        input: String,
        storage: SettingsStorage = AppUpdateSettings.storage(),
    ): RepoUrlValidation {
        val validation = validateCustomRepoUrl(input)
        if (validation is RepoUrlValidation.Valid) {
            storage.putString(AppUpdateSettings.KEY_CUSTOM_REPO_URL, validation.repository.displayUrl)
            AppUpdateSettings.forceEnableAutoUpdate(storage)
            AppUpdateSettings.clearReleaseCache()
        }
        return validation
    }

    /** 恢复官方默认上游；不强制打开自动更新，重新校验通过后再按原偏好处理。 */
    fun clearCustomRepository(storage: SettingsStorage = AppUpdateSettings.storage()) {
        storage.remove(AppUpdateSettings.KEY_CUSTOM_REPO_URL)
        AppUpdateSettings.clearReleaseCache()
    }

    fun validateCustomRepoUrl(input: String): RepoUrlValidation {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return RepoUrlValidation.Invalid(RepoUrlError.EMPTY)
        if (trimmed.length > 512) return RepoUrlValidation.Invalid(RepoUrlError.INVALID_FORMAT)

        var candidate = trimmed
        if (!candidate.contains("://")) {
            if (!shorthandRegex.matches(candidate) || candidate.contains("..")) {
                return RepoUrlValidation.Invalid(RepoUrlError.INVALID_FORMAT)
            }
            candidate = "https://github.com/$candidate"
        }

        val parsed = runCatching { Url(candidate) }.getOrNull()
            ?: return RepoUrlValidation.Invalid(RepoUrlError.INVALID_FORMAT)
        if (!parsed.protocol.name.equals("https", ignoreCase = true)) {
            return RepoUrlValidation.Invalid(RepoUrlError.NOT_HTTPS)
        }
        if (!parsed.user.isNullOrEmpty() || !parsed.password.isNullOrEmpty()) {
            return RepoUrlValidation.Invalid(RepoUrlError.INVALID_FORMAT)
        }
        if (!parsed.fragment.isEmpty() || parsed.parameters.isEmpty().not()) {
            return RepoUrlValidation.Invalid(RepoUrlError.INVALID_FORMAT)
        }

        val host = parsed.host.lowercase()
        if (host.isBlank() || isUnsafeHost(host)) {
            return RepoUrlValidation.Invalid(RepoUrlError.UNSUPPORTED_HOST)
        }

        val segments = parsed.rawSegments.filter { it.isNotBlank() }
        if (segments.size != 2) return RepoUrlValidation.Invalid(RepoUrlError.INVALID_FORMAT)
        val owner = segments[0].trim()
        val repo = segments[1].removeSuffix(".git").trim()
        if (!ownerRegex.matches(owner) || owner.contains("..") ||
            !repoRegex.matches(repo) || repo.contains("..") || repo == "." || repo == ".."
        ) {
            return RepoUrlValidation.Invalid(RepoUrlError.INVALID_FORMAT)
        }

        val port = parsed.specifiedPort
        val origin = buildString {
            append("https://").append(host)
            if (port != 0 && port != 443) append(':').append(port)
        }

        val repository = if (host == "github.com" || host == "www.github.com") {
            UpstreamRepository(
                owner = owner,
                repo = repo,
                webBase = "https://github.com",
                apiBase = "https://api.github.com",
                rawBase = "https://raw.githubusercontent.com",
                branch = "main",
                style = UpstreamApiStyle.GITHUB,
                kind = UpstreamKind.CUSTOM,
            )
        } else {
            // 自建源按 Gitea/Forgejo 兼容接口推导（releases API 字段与 GitHub 基本一致）。
            UpstreamRepository(
                owner = owner,
                repo = repo,
                webBase = origin,
                apiBase = "$origin/api/v1",
                rawBase = origin,
                branch = "main",
                style = UpstreamApiStyle.GITEA,
                kind = UpstreamKind.CUSTOM,
            )
        }
        return RepoUrlValidation.Valid(repository)
    }

    /** 拒绝 localhost / 私网 IPv4 / IPv6 字面量 / 单标签主机名。 */
    internal fun isUnsafeHost(host: String): Boolean {
        if (host == "localhost" || host.endsWith(".localhost") || host.endsWith(".local")) return true
        if (host.startsWith("[") || host.contains(":")) return true // IPv6 字面量一律拒绝
        val v4 = ipv4Regex.matchEntire(host)
        if (v4 != null) {
            val octets = v4.groupValues.drop(1).mapNotNull { it.toIntOrNull() }
            if (octets.size != 4 || octets.any { it !in 0..255 }) return true
            val a = octets[0]
            val b = octets[1]
            return a == 0 || a == 10 || a == 127 ||
                (a == 169 && b == 254) ||
                (a == 172 && b in 16..31) ||
                (a == 192 && b == 168) ||
                (a == 100 && b in 64..127) ||
                a >= 224
        }
        // 全数字但不像合法 IPv4 的主机名也拒绝
        if (host.all { it.isDigit() || it == '.' }) return true
        return !host.contains('.')
    }

    /** 每个仓库独立的发布缓存键后缀，防止切换上游后读到旧仓库缓存。 */
    fun cacheKeySuffix(repository: UpstreamRepository): String =
        stableHash64(repository.canonicalId)
}
