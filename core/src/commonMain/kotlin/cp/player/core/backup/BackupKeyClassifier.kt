package cp.player.core.backup

/**
 * 将 [cp.player.core.util.SettingsStorage] 的命名空间与键分类到 [BackupCategory]。
 *
 * 设计原则：
 * 1. **默认安全**：所有已知敏感键（Cookie / Token / API Key / 密码 / 许可证 / WebDAV 凭据）
 *    统一归入 [BackupCategory.SENSITIVE_DATA]，默认不导出也不覆盖。
 * 2. **零遗漏**：未显式列举的 `cp_player_prefs` 键及动态命名空间（如 `provider_config_<id>`）
 *    自动归入 [BackupCategory.APP_SETTINGS]，未来新增设置无需再改备份清单。
 * 3. **隔离缓存/安装身份**：跳过瞬态缓存命名空间（如 `app_update_releases_cache`）与
 *    设备级安装 ID，避免跨设备恢复后互相冲突。
 */
object BackupKeyClassifier {

    const val DEFAULT_NAMESPACE = "cp_player_prefs"
    const val WEBDAV_NAMESPACE = "cp_webdav_settings"

    /** 不应跨设备备份的纯瞬态缓存命名空间。 */
    private val IGNORED_NAMESPACES = setOf(
        "app_update_releases_cache",
    )

    /** 整包属于敏感数据的命名空间。 */
    private val SENSITIVE_NAMESPACES = setOf(
        "vip_license",
        WEBDAV_NAMESPACE,
    )

    /** 整包属于歌词与 AI 的命名空间。 */
    private val LYRICS_AI_NAMESPACES = setOf(
        "cp_lyric_offsets",
        "cp_ai_settings",
    )

    /** 整包属于 Scrobble 的命名空间。 */
    private val SCROBBLE_NAMESPACES = setOf(
        "scrobble_lastfm",
        "scrobble_hub_queue",
    )

    /** 默认命名空间内属于「最近播放与搜索历史」的键。 */
    private val HISTORY_KEYS = setOf(
        "recent_tracks",
        "search_history",
        "playback_session_v1",
        "playback_queue_v1",
        "playback_session",
        "last_played_track",
    )

    /** 默认命名空间内不应跨设备覆盖的设备身份/瞬态键。 */
    private val IGNORED_DEFAULT_KEYS = setOf(
        "install_identity",
        "install_id",
        "client_integrity_nonce",
    )

    /** 判断某命名空间是否应跳过备份（纯缓存/无意义跨设备数据）。 */
    fun isIgnoredNamespace(namespace: String): Boolean {
        if (namespace.isBlank()) return true
        if (namespace in IGNORED_NAMESPACES) return true
        if (namespace.startsWith("sdk_account_")) return true
        return false
    }

    /** 判断某键值对是否属于敏感凭据。 */
    fun isSensitiveEntry(namespace: String, key: String): Boolean {
        if (namespace in SENSITIVE_NAMESPACES) return true
        val lowerNs = namespace.lowercase()
        val lowerKey = key.lowercase()
        if (lowerNs == "scrobble_lastfm" && (
                lowerKey.contains("session") ||
                    lowerKey.contains("secret") ||
                    lowerKey.contains("key") ||
                    lowerKey.contains("token") ||
                    lowerKey.contains("password")
                )
        ) {
            return true
        }
        if (lowerNs == "cp_ai_settings" && (
                lowerKey.contains("apikey") ||
                    lowerKey.contains("api_key") ||
                    lowerKey.contains("secret") ||
                    lowerKey.contains("token")
                )
        ) {
            return true
        }
        // 默认命名空间与音源自定义配置中按关键词识别敏感键
        return lowerKey.contains("cookie") ||
            lowerKey.contains("access_token") ||
            lowerKey.contains("refresh_token") ||
            lowerKey.contains("auth_token") ||
            lowerKey.contains("local_server_token") ||
            lowerKey.contains("api_key") ||
            lowerKey.contains("apikey") ||
            lowerKey.contains("password") ||
            lowerKey.contains("secret") ||
            lowerKey.contains("credential") ||
            lowerKey.startsWith("qr_login_") ||
            lowerKey.startsWith("account_session_") ||
            lowerKey.startsWith("account_cookie_")
    }

    /** 判断某键值对是否属于设备级应忽略键。 */
    fun isIgnoredEntry(namespace: String, key: String): Boolean {
        if (isIgnoredNamespace(namespace)) return true
        if (namespace == DEFAULT_NAMESPACE && key in IGNORED_DEFAULT_KEYS) return true
        return false
    }

    /** 将给定 `(namespace, key)` 归类到具体的 [BackupCategory]。 */
    fun classifyEntry(namespace: String, key: String): BackupCategory? {
        if (isIgnoredEntry(namespace, key)) return null
        if (isSensitiveEntry(namespace, key)) return BackupCategory.SENSITIVE_DATA
        return when {
            namespace in LYRICS_AI_NAMESPACES -> BackupCategory.LYRICS_AND_AI
            namespace in SCROBBLE_NAMESPACES -> BackupCategory.SCROBBLE_DATA
            namespace == DEFAULT_NAMESPACE && key in HISTORY_KEYS -> BackupCategory.HISTORY_AND_SEARCH
            namespace == DEFAULT_NAMESPACE && key.startsWith("scrobble_") -> BackupCategory.SCROBBLE_DATA
            namespace == DEFAULT_NAMESPACE && key.startsWith("lyric") -> BackupCategory.LYRICS_AND_AI
            namespace == DEFAULT_NAMESPACE && key.startsWith("ai_") -> BackupCategory.LYRICS_AND_AI
            else -> BackupCategory.APP_SETTINGS
        }
    }

    /**
     * 筛选一个命名空间快照中属于 [selectedCategories] 的键值。
     */
    fun filterEntries(
        namespace: String,
        entries: Map<String, String>,
        selectedCategories: Set<BackupCategory>,
        includeSensitive: Boolean,
    ): Map<String, String> {
        if (isIgnoredNamespace(namespace) || entries.isEmpty()) return emptyMap()
        val effectiveCategories = if (includeSensitive) {
            selectedCategories + BackupCategory.SENSITIVE_DATA
        } else {
            selectedCategories - BackupCategory.SENSITIVE_DATA
        }
        val filtered = LinkedHashMap<String, String>()
        entries.forEach { (k, v) ->
            val category = classifyEntry(namespace, k) ?: return@forEach
            if (category in effectiveCategories) {
                filtered[k] = v
            }
        }
        return filtered
    }

    /**
     * 识别可能包含某个分类数据的已知固定命名空间（与 [cp.player.core.util.listSettingsNamespaces] 合并去重）。
     */
    val KNOWN_NAMESPACES: List<String> = listOf(
        DEFAULT_NAMESPACE,
        "cp_player_window",
        "cp_player_lyrics",
        "cp_player_widget",
        "cp_player_cache",
        "cp_ai_settings",
        "cp_lyric_offsets",
        "cp_network_mirror_v1",
        "cp_remote_config_v1",
        "cp_feature_flags_override",
        "plugin_repositories_v1",
        "provider_custom_updates_v1",
        "scrobble_lastfm",
        "scrobble_hub_queue",
        "app_update_settings",
        "app_update_notices",
        "vip_license",
    )
}
