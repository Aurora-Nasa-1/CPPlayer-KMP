package cp.player.core.provider

import kotlinx.serialization.Serializable
import io.ktor.http.Url

/**
 * UI capability labels. SDK method capabilities are mapped here, not treated as old API endpoints.
 * Keep unsupported labels for existing screens, but never advertise them for the current SDK.
 */
object ProviderCapability {
    /** 歌曲与歌单搜索。 */
    const val SEARCH = "search"

    /** 音频播放串流。 */
    const val PLAYBACK = "playback"

    /** DRM 加密流播放（需要宿主平台提供 CDM）。 */
    const val DRM_PLAYBACK = "drmPlayback"

    /** 扫码登录。 */
    const val QR_LOGIN = "qrLogin"

    /** WebView / 网页登录与跳转验证。 */
    const val WEBVIEW_LOGIN = "webviewLogin"

    /** 逐字歌词（YRC / TTML 级）。 */
    const val WORD_SYNCED_LYRICS = "wordSyncedLyrics"

    /** 歌曲评论与楼层回复。 */
    const val COMMENTS = "comments"

    /** 云盘 / 我的音乐。 */
    const val CLOUD_DRIVE = "cloudDrive"

    /** 每日推荐 / 私人 FM。 */
    const val RECOMMEND = "recommend"

    /** 搜索兜底歌词（音源侧 `lyric/new`）。 */
    const val LYRICS_SEARCH = "lyricsSearch"

    /** 排行榜 / 发现榜单。 */
    const val CHARTS = "charts"

    /** 用户歌单（个人创建/收藏）。 */
    const val USER_PLAYLISTS = "userPlaylists"

    /** 歌手主页与作品浏览。 */
    const val ARTIST_EXPLORER = "artistExplorer"

    /** 专辑主页与曲目浏览。 */
    const val ALBUM_EXPLORER = "albumExplorer"

    /** 自定义目录或流派浏览。 */
    const val DIRECTORY_BROWSER = "directoryBrowser"

    /** 社交动态（关注流 / 用户动态 / 转发 / 点赞 / 删除）。 */
    const val SOCIAL_FEED = "socialFeed"

    /** 私信与消息中心。 */
    const val MESSAGES = "messages"

    /** 全部已知能力，供 UI 按稳定顺序展示。 */
    val ALL: List<String> = listOf(
        SEARCH, PLAYBACK, DRM_PLAYBACK, QR_LOGIN, WEBVIEW_LOGIN, WORD_SYNCED_LYRICS, COMMENTS, CLOUD_DRIVE, RECOMMEND,
        LYRICS_SEARCH, CHARTS, USER_PLAYLISTS, ARTIST_EXPLORER, ALBUM_EXPLORER, DIRECTORY_BROWSER,
        SOCIAL_FEED, MESSAGES,
    )

    val SDK_SUPPORTED: Set<String> = setOf(
        SEARCH, PLAYBACK, DRM_PLAYBACK, QR_LOGIN, WEBVIEW_LOGIN, WORD_SYNCED_LYRICS, COMMENTS, CLOUD_DRIVE, RECOMMEND,
        LYRICS_SEARCH, CHARTS, USER_PLAYLISTS, ARTIST_EXPLORER, ALBUM_EXPLORER,
        SOCIAL_FEED, MESSAGES,
    )

    fun sdkLabels(
        capabilities: List<String>?,
        hasWebViewLogin: Boolean = false,
    ): List<String> {
        val declared = capabilities.orEmpty().toSet()
        return buildList {
            if (SEARCH in declared || listOf(
                cp.player.sdk.Capability.SEARCH, cp.player.sdk.Capability.SEARCH_PLAYLISTS,
                cp.player.sdk.Capability.SEARCH_ALBUMS, cp.player.sdk.Capability.SEARCH_ARTISTS,
            ).any { it in declared }) add(SEARCH)
            if (PLAYBACK in declared || cp.player.sdk.Capability.RESOLVE in declared) add(PLAYBACK)
            if (DRM_PLAYBACK in declared || listOf(
                cp.player.sdk.ExtendedCapability.RESOLVEDRM,
                cp.player.sdk.ExtendedCapability.EXCHANGELICENSE,
            ).all { it in declared }) add(DRM_PLAYBACK)
            if (QR_LOGIN in declared || cp.player.sdk.Capability.AUTH_ACTIONS in declared) add(QR_LOGIN)
            if (WEBVIEW_LOGIN in declared || hasWebViewLogin) add(WEBVIEW_LOGIN)
            if (WORD_SYNCED_LYRICS in declared) add(WORD_SYNCED_LYRICS)
            if (COMMENTS in declared || listOf(
                cp.player.sdk.Capability.COMMENTS_LIST,
                cp.player.sdk.Capability.COMMENTS_POST,
            ).all { it in declared }) add(COMMENTS)
            if (CLOUD_DRIVE in declared || cp.player.sdk.Capability.ACCOUNT_CLOUD in declared) add(CLOUD_DRIVE)
            if (RECOMMEND in declared || listOf(
                cp.player.sdk.Capability.RECOMMENDED_SONGS,
                cp.player.sdk.Capability.PERSONAL_FM,
            ).all { it in declared }) add(RECOMMEND)
            if (LYRICS_SEARCH in declared || cp.player.sdk.Capability.LYRICS in declared) add(LYRICS_SEARCH)
            if (CHARTS in declared || cp.player.sdk.Capability.DISCOVERY_RANKINGS in declared) add(CHARTS)
            if (USER_PLAYLISTS in declared || cp.player.sdk.Capability.USER_PLAYLISTS in declared) add(USER_PLAYLISTS)
            if (ARTIST_EXPLORER in declared || listOf(
                cp.player.sdk.Capability.ARTIST, cp.player.sdk.Capability.ARTIST_TRACKS,
                cp.player.sdk.Capability.ARTIST_ALBUMS,
            ).all { it in declared }) add(ARTIST_EXPLORER)
            if (ALBUM_EXPLORER in declared || cp.player.sdk.Capability.ALBUM in declared) add(ALBUM_EXPLORER)
            if (SOCIAL_FEED in declared || listOf(
                cp.player.sdk.ExtendedCapability.GETEVENTS, cp.player.sdk.ExtendedCapability.GETUSEREVENTS,
            ).any { it in declared }) add(SOCIAL_FEED)
            if (MESSAGES in declared || listOf(
                cp.player.sdk.ExtendedCapability.GETUNREADCOUNT,
                cp.player.sdk.ExtendedCapability.GETPRIVATEMESSAGES,
                cp.player.sdk.ExtendedCapability.GETMESSAGEHISTORY,
            ).any { it in declared }) add(MESSAGES)
        }
    }
}


/**
 * 声明式 WebView 登录与 Cookie 采集规则（可选）。
 *
 * 宿主按此规则在受控隔离的 WebView / Chromium 会话中打开 [loginUrl]，
 * 仅通过原生 Cookie API（含 HttpOnly）从 [cookieUrls] 采集登录凭证，
 * 不向页面注入任何音源提供的脚本。
 */
@Serializable
data class ProviderWebViewLoginRule(
    /** 登录页入口 URL，仅允许 https://（不含 user/password）。 */
    val loginUrl: String,
    /** 采集 Cookie 的目标 URL 列表；留空时默认取 [loginUrl] 的 origin。 */
    val cookieUrls: List<String> = emptyList(),
    /** 仅保留指定键名的 Cookie；留空表示保留 [cookieUrls] 下的全部 Cookie。 */
    val cookieKeys: List<String> = emptyList(),
    /** 自动判定登录成功必须同时存在的非空 Cookie 键名。 */
    val requiredCookieKeys: List<String> = emptyList(),
    /** 页面跳转到这些 https 前缀之一时立即触发一次 Cookie 抓取/完成判定。 */
    val completionUrlPrefixes: List<String> = emptyList(),
    /**
     * 「扫别人授权登录」时允许向受控 WebView 注入当前已登录会话 Cookie 的 https URL 前缀白名单。
     * 留空时默认不向任何网页注入已登录 Cookie（需显式声明，防钓鱼/误注入）。
     */
    val qrAuthorizeUrlPrefixes: List<String> = emptyList(),
    /** 需从目标页 `window.localStorage` 读取的键名白名单（宿主生成只读提取脚本）。 */
    val localStorageKeys: List<String> = emptyList(),
    /**
     * 可选：音源提供的 JS 凭证提取表达式/脚本（仅在目标 origin 页面上执行）。
     * 返回值须为非空字符串或可序列化为字符串的 JSON；UI 会向用户显式提示将运行音源脚本。
     */
    val cookieScript: String? = null,
    /** 可选的自定义 User-Agent（单行，长度 ≤ 512）。 */
    val userAgent: String? = null,
    /** 登录模式：`"cookie"`（直取）、`"action"`（`webview.url`/`webview.check`）、`"hybrid"`（混合）。 */
    val mode: String = "cookie",
) {
    val resolvedMode: String get() = mode.trim().lowercase().ifEmpty { "cookie" }

    val resolvedCookieUrls: List<String>
        get() = cookieUrls.map { it.trim() }.filter { it.isNotEmpty() }.ifEmpty {
            listOfNotNull(originOfHttpsUrl(loginUrl))
        }

    val resolvedCookieKeys: List<String>
        get() = cookieKeys.map { it.trim() }.filter { it.isNotEmpty() }

    val resolvedRequiredCookieKeys: List<String>
        get() = requiredCookieKeys.map { it.trim() }.filter { it.isNotEmpty() }

    val resolvedCompletionUrlPrefixes: List<String>
        get() = completionUrlPrefixes.map { it.trim() }.filter { it.isNotEmpty() }

    val resolvedQrAuthorizeUrlPrefixes: List<String>
        get() = qrAuthorizeUrlPrefixes.map { it.trim() }.filter { it.isNotEmpty() }

    val resolvedLocalStorageKeys: List<String>
        get() = localStorageKeys.map { it.trim() }.filter { it.isNotEmpty() }

    val resolvedCookieScript: String?
        get() = cookieScript?.trim()?.takeIf { it.isNotEmpty() }

    val resolvedUserAgent: String?
        get() = userAgent?.trim()?.takeIf { it.isNotEmpty() }

    fun validationError(): String? {
        if (!isValidHttpsUrl(loginUrl) || loginUrl.length > MAX_WEBVIEW_URL_LENGTH) {
            return "Provider webviewLogin.loginUrl must be a valid https URL"
        }
        if (cookieUrls.size > MAX_WEBVIEW_RULE_ITEMS) {
            return "Provider webviewLogin.cookieUrls exceeds limit ($MAX_WEBVIEW_RULE_ITEMS)"
        }
        if (cookieUrls.any { !isValidHttpsUrl(it) || it.length > MAX_WEBVIEW_URL_LENGTH }) {
            return "Provider webviewLogin.cookieUrls must contain only valid https URLs"
        }
        if (completionUrlPrefixes.size > MAX_WEBVIEW_RULE_ITEMS) {
            return "Provider webviewLogin.completionUrlPrefixes exceeds limit ($MAX_WEBVIEW_RULE_ITEMS)"
        }
        if (completionUrlPrefixes.any { !isValidHttpsUrl(it) || it.length > MAX_WEBVIEW_URL_LENGTH }) {
            return "Provider webviewLogin.completionUrlPrefixes must contain only valid https URLs"
        }
        if (qrAuthorizeUrlPrefixes.size > MAX_WEBVIEW_RULE_ITEMS) {
            return "Provider webviewLogin.qrAuthorizeUrlPrefixes exceeds limit ($MAX_WEBVIEW_RULE_ITEMS)"
        }
        if (qrAuthorizeUrlPrefixes.any { !isValidHttpsUrl(it) || it.length > MAX_WEBVIEW_URL_LENGTH }) {
            return "Provider webviewLogin.qrAuthorizeUrlPrefixes must contain only valid https URLs"
        }
        if (cookieKeys.size > MAX_WEBVIEW_KEY_ITEMS ||
            requiredCookieKeys.size > MAX_WEBVIEW_KEY_ITEMS ||
            localStorageKeys.size > MAX_WEBVIEW_KEY_ITEMS
        ) {
            return "Provider webviewLogin key list exceeds limit ($MAX_WEBVIEW_KEY_ITEMS)"
        }
        if (cookieKeys.any { !isValidCookieKeyName(it) } || requiredCookieKeys.any { !isValidCookieKeyName(it) }) {
            return "Provider webviewLogin cookie keys must be non-empty header token names"
        }
        if (localStorageKeys.any { it.isBlank() || it.length > 256 || '\n' in it || '\r' in it }) {
            return "Provider webviewLogin.localStorageKeys must contain non-empty keys up to 256 characters"
        }
        val script = cookieScript
        if (script != null && script.length > MAX_WEBVIEW_SCRIPT_LENGTH) {
            return "Provider webviewLogin.cookieScript exceeds limit ($MAX_WEBVIEW_SCRIPT_LENGTH)"
        }
        val ua = userAgent
        if (ua != null && (ua.length > 512 || '\n' in ua || '\r' in ua)) {
            return "Provider webviewLogin.userAgent must be a single line up to 512 characters"
        }
        if (resolvedMode !in ALLOWED_WEBVIEW_MODES) {
            return "Provider webviewLogin.mode must be one of: cookie, action, hybrid"
        }
        return null
    }

    companion object {
        private const val MAX_WEBVIEW_URL_LENGTH = 2048
        private const val MAX_WEBVIEW_RULE_ITEMS = 20
        private const val MAX_WEBVIEW_KEY_ITEMS = 64
        private const val MAX_WEBVIEW_SCRIPT_LENGTH = 8192
        private val ALLOWED_WEBVIEW_MODES = setOf("cookie", "action", "hybrid")
    }
}

/**
 * 声明式音源自定义设置项规范。
 */
@Serializable
data class ProviderSettingItemSchema(
    val key: String,
    val label: String,
    /** 输入类型: "string", "password", "switch", "select" */
    val type: String,
    val placeholder: String? = null,
    val default: String? = null,
    val options: List<ProviderSettingOption>? = null,
    val required: Boolean = false,
    val description: String? = null
) : cp.player.core.util.JavaSerializable

@Serializable
data class ProviderSettingOption(
    val label: String,
    val value: String
) : cp.player.core.util.JavaSerializable

/**
 * Retained host/catalog compatibility number, not the SDK contract major.
 * A compatible number never enables retired v1/v3 protocols; [PROVIDER_SDK_CONTRACT] is required.
 */
const val HOST_PROVIDER_API_VERSION: Int = 3

/** The only installable music-provider contract. Its major is unrelated to old API versions. */
const val PROVIDER_SDK_CONTRACT: String = "kmp-sdk-v1"

/**
 * 当前宿主实现的 `kmp-sdk-v1` 修订号。
 *
 * 主版本 `contract` 只表达「是不是同一套契约」；修订号表达「按哪一版语义编译的」。
 * 修订号只增不改：新增字段、新增能力、收紧校验都必须进位，宿主接受
 * `contractRevision <= PROVIDER_SDK_CONTRACT_REVISION` 的包，并拒绝更高修订号
 * （提示升级应用），避免用旧代码执行新语义。
 */
const val PROVIDER_SDK_CONTRACT_REVISION: Int = 5

/**
 * 判断音源声明的契约修订号是否与当前宿主不一致。
 * 主版本仍为 `kmp-sdk-v1` 时，旧修订音源在宿主升级后可能因接口或语义变化而调用失败。
 */
fun BackendProvider.hasContractRevisionMismatch(): Boolean =
    contract == PROVIDER_SDK_CONTRACT && contractRevision != PROVIDER_SDK_CONTRACT_REVISION

/**
 * 契约修订号不一致时返回的升级提示，并指向插件中心更新页。
 */
fun formatProviderRevisionMismatchHint(provider: BackendProvider): String =
    "音源「${provider.name}」契约修订 (${provider.contractRevision}) 与当前宿主 ($PROVIDER_SDK_CONTRACT_REVISION) 不一致，" +
        "可能需要升级音源，请前往「插件中心 → 更新」检查并更新"

@Serializable
data class ModuleManifest(
    val id: String,
    val name: String,
    val version: String,
    val type: String, // "js", "script", "jni" or "native"
    val entryPoint: String,
    /**
     * Catalog metadata only. Omission does not select a legacy runtime.
     */
    val apiVersion: Int? = null,
    /**
     * 本插件**要求宿主至少**达到的 API 版本（缺省 = 1）。
     *
     * 宿主拒绝加载 `minHostApiVersion > HOST_PROVIDER_API_VERSION` 的包，
     * 并提示「请升级应用」—— 否则会以旧代码执行新契约，失败点难以定位。
     */
    val minHostApiVersion: Int? = null,
    /** Minimum CPPlayer version required by this provider, independent of its host API version. */
    val minAppVersion: String? = null,
    /**
     * Optional display label. It never selects a transport or response parser.
     */
    val apiVersionTag: String? = null,
    /**
     * UI labels (search/playback) or SDK method names, used for installation metadata.
     * Runtime dispatch is gated by MusicProvider.capabilities(), not by this declaration.
     */
    val capabilities: List<String>? = null,
    /** 检查更新 URL（可选），指向返回最新版本信息的 JSON 端点 */
    val updateUrl: String? = null,
    /**
     * 音源作者提供的反馈/问题上报页（可选，仅允许 https）。
     * 诊断页「打开音源反馈页」使用；空串等价于未声明。
     */
    val supportUrl: String? = null,
    /**
     * 音源图标（可选）。
     * 可声明包内相对图片路径（如 `"icon.svg"`、`"assets/icon.png"`，支持 SVG/PNG/WebP/JPEG/GIF/BMP），
     * 或 `https://` 图片地址；空串等价于未声明。
     */
    val icon: String? = null,
    /**
     * Native package ABI labels. Omission allows the current platform.
     */
    val supportedAbis: List<String>? = null,
    /**
     * 目标 App 的 Android 包名（可选）。
     * 用于登录页"打开目标 App"按钮，通过 Intent 跳转到音源对应的官方 App。
     * 例如网易云音乐为 "com.netease.cloudmusic"。
     * 仅 Android 端生效，Desktop 端忽略。
     */
    val targetAppPackage: String? = null,
    /**
     * Reserved legacy metadata. The current SDK has no authentication workflow; the loader ignores it.
     */
    val loginMethods: List<String>? = null,
    /**
     * 声明式 WebView 登录与 Cookie 提取规则（可选）。
     * 零改动 `kmp-sdk-v1` wire 协议；宿主据此开启隔离的 WebView / Chromium 登录会话。
     */
    val webviewLogin: ProviderWebViewLoginRule? = null,
    /**
     * Provider-declared calling-country code for phone login and captcha send.
     *
     * When present, the host hides the country-code input and uses this value for
     * every phone action. 1..4 ASCII digits, without '+'. Blank is equivalent to absent.
     * The NetEase provider declares "86" because its web login is fixed to that region.
     */
    val defaultCountryCode: String? = null,
    /**
     * @deprecated 压缩包内声明并校验自身 zip 的 sha256 逻辑自相矛盾且无法实现
     *
     * （修改 manifest.json 写入哈希后重新打包必然改变 zip 的 sha256）。
     * 整包完整性校验应由外部发布渠道（如更新服务清单、分发源）在包外进行；
     * 宿主在导入时不对此字段进行自校验。本字段保留仅为兼容旧 manifest 反序列化。
     * 新包无需声明此字段。
     */
    @Deprecated("压缩包内校验自身 sha256 无法实现，已废弃且宿主不再校验")
    val sha256: String? = null,
    /**
     * Required contract selector. Only [PROVIDER_SDK_CONTRACT] can be installed.
     * Null, standard, netease-legacy and unknown majors are rejected, never guessed.
     */
    val contract: String? = null,
    /**
     * 本包编译所依据的 `kmp-sdk-v1` 修订号（缺省 = 1）。
     *
     * 只在需要表达「本包用到了某修订才有的字段或语义」时声明。宿主拒绝
     * `contractRevision > PROVIDER_SDK_CONTRACT_REVISION` 的包，并提示升级应用。
     */
    val contractRevision: Int? = null,
    /** Exact HTTP origins available to a kmp-sdk-v1 session. Empty denies HTTP. */
    val sdkOrigins: List<String> = emptyList(),
    /**
     * 声明式音源设置界面配置项（可选）。
     * 宿主可根据此配置自动渲染设置表单，并持久化用户配置。
     */
    val settingsSchema: List<ProviderSettingItemSchema>? = null,
    /**
     * 音源自定义音质选项及其向软件原生音质映射列表（可选）。
     * 声明后前端根据此列表渲染当前音源档位并实现跨音源自动保持与平滑映射。
     */
    val qualityOptions: List<ProviderQualityOption>? = null,
    /** 可选的多档封面尺寸解析与缓存键清洗规则，缺省由宿主自动按域名/本地降采样处理。 */
    val imageResize: ProviderImageResizeRule? = null,
    /** Optional custom adapter class; omitted when entryPoint is a native SDK library. */
    val nativeFactoryClass: String? = null,
) {
    /**
     * 已解析的 API 版本（缺省 1）。
     *
     * ⚠️ 不写成 `val apiVersion: Int = 1` 的默认参数：序列化时缺省字段会**被写回**，
     * 于是一个「什么都没声明」的老包打包往返一次就凭空多出 `"apiVersion": 1`，
     * 与用户的原始包不再逐字节一致（sha256 校验因此会莫名其妙地失败）。
     */
    val resolvedApiVersion: Int get() = apiVersion ?: 1

    /** 已解析的宿主最低要求（缺省 1）。 */
    val resolvedMinHostApiVersion: Int get() = minHostApiVersion ?: 1

    /** 已解析的契约修订号（缺省 1）；必须 ≤ [PROVIDER_SDK_CONTRACT_REVISION]。 */
    val resolvedContractRevision: Int get() = contractRevision ?: 1

    /**
     * 已解析的接口代际标签：去空白之后仍非空才算声明。
     *
     * 为什么要掐掉空串：`"apiVersionTag": ""` 这类值在 UI 上会渲染成一个
     * 只有分隔点的空角标（`· API 版本: ·`），看起来像宿主漏读字段。
     * 空串应当与「没声明」等价。
     */
    val resolvedApiVersionTag: String?
        get() = apiVersionTag?.trim()?.takeIf { it.isNotEmpty() }

    /** Trimmed provider country code; blank is equivalent to absent. */
    val resolvedDefaultCountryCode: String?
        get() = defaultCountryCode?.trim()?.takeIf { it.isNotEmpty() }

    /** Trimmed feedback page URL; only https is accepted by [loadabilityError]. */
    val resolvedSupportUrl: String?
        get() = supportUrl?.trim()?.takeIf { it.isNotEmpty() }

    /** Trimmed provider icon reference (package-relative image path or https URL). */
    val resolvedIcon: String?
        get() = icon?.trim()?.takeIf { it.isNotEmpty() }

    /**
     * Contract, runtime, identity, entry path and host-version validation.
     */
    val isLoadable: Boolean get() = loadabilityError == null

    /** Validate before touching an installed module or executing any provider code. */
    val loadabilityError: String?
        get() = when {
            !Regex("[a-z0-9][a-z0-9._-]{0,127}").matches(id) || ".." in id || id == "local" ->
                "Invalid provider ID"
            contract != PROVIDER_SDK_CONTRACT ->
                "Legacy Provider v1/v3 is retired; rebuild with provider-sdk-kmp ($PROVIDER_SDK_CONTRACT)"
            type !in setOf("js", "script", "jni", "native") ->
                "Unsupported SDK provider type: $type"
            isNative && nativeFactoryClass != null &&
                !Regex("[A-Za-z_$][A-Za-z0-9_$]*(\\.[A-Za-z_$][A-Za-z0-9_$]*)+").matches(nativeFactoryClass) ->
                "Invalid native SDK adapter class name"
            resolvedDefaultCountryCode?.let { !Regex("[0-9]{1,4}").matches(it) } == true ->
                "Invalid provider defaultCountryCode"
            resolvedSupportUrl?.let { !isValidHttpsUrl(it) } == true ->
                "Provider supportUrl must be an https URL"
            resolvedIcon?.let { !isValidProviderIconRef(it) } == true ->
                "Provider icon must be an https URL or a safe relative image path inside the package"
            webviewLogin?.validationError() != null ->
                webviewLogin.validationError()
            !isSafePackageRelativePath(entryPoint) ->
                "Provider entryPoint must be a relative path inside the package"
            resolvedApiVersion < 1 || resolvedMinHostApiVersion < 1 ->
                "Invalid provider API version"
            resolvedContractRevision < 1 ->
                "Invalid provider contractRevision"
            resolvedContractRevision > PROVIDER_SDK_CONTRACT_REVISION ->
                "Provider requires contract revision $resolvedContractRevision " +
                    "(supported: $PROVIDER_SDK_CONTRACT_REVISION); update the application"
            resolvedMinHostApiVersion > HOST_PROVIDER_API_VERSION ->
                "Provider requires host API $resolvedMinHostApiVersion (supported: $HOST_PROVIDER_API_VERSION)"
            else -> null
        }

    val isNative: Boolean get() = type == "jni" || type == "native"

    val maxEntryPointBytes: Long get() = if (isNative) 64L * 1024 * 1024 else 1024L * 1024

    /**
     * Only currently implemented SDK capabilities can become UI labels.
     */
    val knownCapabilities: List<String>
        get() = ProviderCapability.sdkLabels(
            capabilities = capabilities,
            hasWebViewLogin = webviewLogin != null ||
                loginMethods?.any { it.trim().equals("webview", ignoreCase = true) } == true,
        )

    /** 是否声称支持 [capability]（见 [ProviderCapability]）。 */
    fun supports(capability: String): Boolean = capability in knownCapabilities

    /**
     * No legacy permissive fallback: omitted metadata does not advertise unsupported features.
     */
    fun isFeatureAvailable(capability: String): Boolean =
        supports(capability)
}

/** Allowed vector & raster image extensions for package-relative provider icons. */
val PROVIDER_ICON_EXTENSIONS: Set<String> = setOf("svg", "png", "webp", "jpg", "jpeg", "gif", "bmp")

/** Maximum byte size for a package-relative raster provider icon file (2 MiB). */
const val MAX_PROVIDER_ICON_BYTES: Long = 2L * 1024 * 1024

/** Maximum byte size for a package-relative SVG provider icon file (256 KiB). */
const val MAX_PROVIDER_SVG_ICON_BYTES: Long = 256L * 1024

private val SVG_ROOT_PATTERN = Regex("<svg\\b", RegexOption.IGNORE_CASE)
private val SVG_FORBIDDEN_PATTERNS = listOf(
    Regex("<\\s*(script|foreignObject)\\b", RegexOption.IGNORE_CASE),
    Regex("<!\\s*(DOCTYPE|ENTITY)\\b", RegexOption.IGNORE_CASE),
    Regex("\\bon[a-z]+\\s*=", RegexOption.IGNORE_CASE),
    Regex("(javascript|vbscript)\\s*:", RegexOption.IGNORE_CASE),
    Regex("(xlink:href|href)\\s*=\\s*[\"']\\s*https?://", RegexOption.IGNORE_CASE),
    Regex("url\\(\\s*[\"']?\\s*https?://", RegexOption.IGNORE_CASE),
)

/** Validate that an inline/local SVG icon is self-contained and free of active scripts or external fetches. */
fun isSafeProviderSvgText(svgText: String): Boolean {
    val trimmed = svgText.trim()
    if (trimmed.isEmpty() || !SVG_ROOT_PATTERN.containsMatchIn(trimmed)) return false
    return SVG_FORBIDDEN_PATTERNS.none { it.containsMatchIn(trimmed) }
}

internal fun isSafePackageRelativePath(path: String): Boolean =
    path.isNotBlank() &&
        !path.startsWith("/") &&
        '\\' !in path &&
        ':' !in path &&
        path.split('/').none { it.isEmpty() || it == "." || it == ".." }

private fun isValidHttpsUrl(url: String): Boolean = runCatching {
    val parsed = Url(url)
    parsed.protocol.name == "https" && parsed.host.isNotBlank() &&
        parsed.user == null && parsed.password == null
}.getOrDefault(false)

private fun originOfHttpsUrl(url: String): String? = runCatching {
    val parsed = Url(url)
    if (parsed.protocol.name != "https" || parsed.host.isBlank()) return@runCatching null
    val defaultPort = parsed.protocol.defaultPort
    if (parsed.specifiedPort == defaultPort || parsed.specifiedPort <= 0) {
        "https://${parsed.host}"
    } else {
        "https://${parsed.host}:${parsed.specifiedPort}"
    }
}.getOrNull()

private val COOKIE_KEY_PATTERN = Regex("[!#$%&'*+\\-.^_`|~0-9A-Za-z]{1,128}")

private fun isValidCookieKeyName(name: String): Boolean =
    COOKIE_KEY_PATTERN.matches(name.trim())

private fun isValidProviderIconRef(value: String): Boolean {
    if (value.length > 1024) return false
    if ("://" in value || value.startsWith("data:", ignoreCase = true)) {
        return isValidHttpsUrl(value)
    }
    if (!isSafePackageRelativePath(value)) return false
    val ext = value.substringAfterLast('/', value).substringAfterLast('.', "").lowercase()
    return ext in PROVIDER_ICON_EXTENSIONS
}
