package cp.player.core.network

import cp.player.core.util.SettingsStorage
import cp.player.core.util.defaultSettingsStorage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 网络源模式：更新检查、插件仓库索引、云控配置的统一源开关。
 *
 * - [GITHUB]：默认，直连官方 GitHub / GitHub Pages / jsDelivr；
 * - [MIRROR]：优先使用镜像源（如 EdgeOne / 自建 CDN 域名），失败时自动回退到 GitHub。
 */
enum class NetworkMirrorMode(val storageKey: String) {
    GITHUB("github"),
    MIRROR("mirror"),
    ;

    companion object {
        fun fromStorageKey(raw: String?): NetworkMirrorMode =
            entries.firstOrNull { it.storageKey.equals(raw?.trim(), ignoreCase = true) } ?: GITHUB
    }
}

data class MirrorSourceState(
    val mode: NetworkMirrorMode = NetworkMirrorMode.GITHUB,
    val promptShown: Boolean = false,
) {
    val activeBaseUrl: String
        get() = MirrorSourceConfig.DEFAULT_MIRROR_BASE_URL

    val isMirrorEnabled: Boolean
        get() = mode == NetworkMirrorMode.MIRROR
}

/**
 * 国内/海外网络镜像源配置中心（跨平台单例）。
 *
 * 统一托管：
 * - 云控：`{base}/remote-config/v1/config.json`
 * - 更新静态索引：`{base}/app/releases-index.json`
 * - 更新公告清单：`{base}/app/app-update.json`
 * - 插件仓库索引：`{base}/plugins/v2/index.json`
 *
 * 安全原则：
 * - 仅允许内置官方镜像源（不支持用户自定义镜像地址）；
 * - 镜像只加速传输，**不改变**官方构建身份、RSA-SHA256 云控验签与 SHA-256 资产校验；
 * - 任何镜像源请求失败都会自动回退到官方 GitHub 链路。
 */
object MirrorSourceConfig {
    const val STORAGE_NAMESPACE = "cp_network_mirror_v1"
    const val KEY_MODE = "mirror_mode"
    const val KEY_CN_PROMPT_SHOWN = "cn_mirror_prompt_shown"

    /**
     * 内置官方镜像根域名（部署 EdgeOne 国际版或自有 CDN 后只需替换此常量）。
     */
    const val DEFAULT_MIRROR_BASE_URL = "https://cdn.aurora-nasa.shop"

    private val _state = MutableStateFlow(MirrorSourceState())
    val state: StateFlow<MirrorSourceState> = _state.asStateFlow()

    private var cachedStorage: SettingsStorage? = null
    private var loadedFromStorage: Boolean = false

    private fun resolveStorage(storage: SettingsStorage?): SettingsStorage =
        storage ?: cachedStorage ?: defaultSettingsStorage(STORAGE_NAMESPACE).also { cachedStorage = it }

    private fun ensureLoaded(storage: SettingsStorage? = null): SettingsStorage {
        val resolved = resolveStorage(storage)
        if (!loadedFromStorage || storage != null) {
            val mode = NetworkMirrorMode.fromStorageKey(resolved.getString(KEY_MODE))
            val promptShown = resolved.getString(KEY_CN_PROMPT_SHOWN) == "true"
            _state.value = MirrorSourceState(
                mode = mode,
                promptShown = promptShown,
            )
            if (storage == null) {
                loadedFromStorage = true
            }
        }
        return resolved
    }

    fun mode(storage: SettingsStorage? = null): NetworkMirrorMode {
        ensureLoaded(storage)
        return _state.value.mode
    }

    fun isMirrorEnabled(storage: SettingsStorage? = null): Boolean =
        mode(storage) == NetworkMirrorMode.MIRROR

    fun setMode(mode: NetworkMirrorMode, storage: SettingsStorage? = null) {
        val resolved = ensureLoaded(storage)
        resolved.putString(KEY_MODE, mode.storageKey)
        _state.value = _state.value.copy(mode = mode)
    }

    fun activeBaseUrl(storage: SettingsStorage? = null): String {
        ensureLoaded(storage)
        return DEFAULT_MIRROR_BASE_URL
    }

    fun isChinaPromptShown(storage: SettingsStorage? = null): Boolean {
        ensureLoaded(storage)
        return _state.value.promptShown
    }

    fun markChinaPromptShown(storage: SettingsStorage? = null) {
        val resolved = ensureLoaded(storage)
        resolved.putString(KEY_CN_PROMPT_SHOWN, "true")
        _state.value = _state.value.copy(promptShown = true)
    }

    /** 构造云控端点列表：MIRROR 模式将镜像置顶并保留 GitHub 兜底链。 */
    fun remoteConfigEndpoints(
        githubEndpoints: List<String>,
        storage: SettingsStorage? = null,
        cacheBustToken: Long? = null,
    ): List<String> {
        ensureLoaded(storage)
        if (_state.value.mode != NetworkMirrorMode.MIRROR) return githubEndpoints
        val mirrorUrl = withCacheBust("${_state.value.activeBaseUrl}/remote-config/v1/config.json", cacheBustToken)
        return (listOf(mirrorUrl) + githubEndpoints).distinct()
    }

    /** 构造官方插件仓库索引回退链。 */
    fun pluginCatalogUrls(
        officialUrl: String,
        fallbackV1Url: String,
        storage: SettingsStorage? = null,
        cacheBustToken: Long? = null,
    ): List<String> {
        ensureLoaded(storage)
        val githubChain = listOf(officialUrl, fallbackV1Url).distinct()
        if (_state.value.mode != NetworkMirrorMode.MIRROR) return githubChain
        val mirrorUrl = withCacheBust("${_state.value.activeBaseUrl}/plugins/v2/index.json", cacheBustToken)
        return (listOf(mirrorUrl) + githubChain).distinct()
    }

    /** 静态 Release 列表镜像 URL（MIRROR 模式优先请求，替代 `api.github.com`）。 */
    fun appReleasesIndexUrl(
        storage: SettingsStorage? = null,
        cacheBustToken: Long? = null,
    ): String {
        ensureLoaded(storage)
        return withCacheBust("${_state.value.activeBaseUrl}/app/releases-index.json", cacheBustToken)
    }

    /** 静态更新公告清单镜像 URL。 */
    fun appUpdateManifestUrl(
        storage: SettingsStorage? = null,
        cacheBustToken: Long? = null,
    ): String {
        ensureLoaded(storage)
        return withCacheBust("${_state.value.activeBaseUrl}/app/app-update.json", cacheBustToken)
    }

    internal fun withCacheBust(url: String, cacheBustToken: Long?): String {
        if (cacheBustToken == null) return url
        val separator = if ('?' in url) '&' else '?'
        return "$url${separator}t=$cacheBustToken"
    }
}
