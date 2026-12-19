package cp.player.app.version

/** 更新源地址风格：GitHub 与 Gitea/Forgejo 的 API/原始文件路径不同。 */
enum class UpstreamApiStyle {
    GITHUB,
    GITEA,
}

/** 更新源来源类型。 */
enum class UpstreamKind {
    /** 官方默认上游（编译期常量与官方仓库完全一致）。 */
    OFFICIAL,

    /** 分支开发者通过 [AppUpstream] 编译期改写的自有上游。 */
    FORK,

    /** 用户在设置里显式填写的自定义仓库链接。 */
    CUSTOM,
}

/**
 * 一个可用的更新源（仓库坐标 + 端点规则）。
 *
 * 所有远端请求都必须从当前 [AppUpdateSource.activeRepository] 派生，
 * 不允许在业务代码里再拼 `github.com` 或 `api.github.com` ——
 * 否则自定义仓库 / 分支上游会只生效一半，校验与更新指向两个不同的服务器。
 */
data class UpstreamRepository(
    val owner: String,
    val repo: String,
    val webBase: String,
    val apiBase: String,
    val rawBase: String,
    val branch: String,
    val style: UpstreamApiStyle,
    val kind: UpstreamKind,
) {
    val ownerRepo: String get() = "$owner/$repo"

    val repoPageUrl: String get() = "$webBase/$owner/$repo"

    val releasePageUrl: String get() = "$repoPageUrl/releases"

    val releasesApiUrl: String get() = when (style) {
        UpstreamApiStyle.GITHUB -> "$apiBase/repos/$owner/$repo/releases"
        UpstreamApiStyle.GITEA -> "$apiBase/repos/$owner/$repo/releases"
    }

    /** 按 tag 查询单条 Release（含 assets 列表，用于读取完整性校验资产）。 */
    fun releaseByTagApiUrl(tag: String): String = "$releasesApiUrl/tags/$tag"

    /** 仓库内原始文件 URL（app-update.json 等）。 */
    fun rawFileUrl(fileName: String): String = when (style) {
        UpstreamApiStyle.GITHUB -> "$rawBase/$owner/$repo/$branch/$fileName"
        UpstreamApiStyle.GITEA -> "$webBase/$owner/$repo/raw/branch/$branch/$fileName"
    }

    val updateManifestUrl: String get() = rawFileUrl("app-update.json")

    /** @deprecated 完整性校验已迁移至 GitHub Release 资产 `app-integrity.json`。 */
    val integrityManifestUrl: String get() = rawFileUrl("app-integrity.json")

    /** 规范化标识，用于缓存隔离与日志；不含 scheme 之外的易变部分。 */
    val canonicalId: String get() = when (style) {
        UpstreamApiStyle.GITHUB -> "$webBase/$owner/$repo@$branch"
        UpstreamApiStyle.GITEA -> "$webBase/$owner/$repo@$branch"
    }

    val displayUrl: String get() = when (style) {
        UpstreamApiStyle.GITHUB -> "$webBase/$owner/$repo"
        UpstreamApiStyle.GITEA -> "$webBase/$owner/$repo"
    }
}

/**
 * 编译期上游接口。
 *
 * ## 分支开发者如何替换上游
 *
 * 只改下面「分支开发者只改这一段」里的 6 个常量，把 `OWNER` / `REPO` 指向你的仓库，
 * 并按你的服务器调整 `WEB_BASE` / `API_BASE` / `RAW_BASE` / `BRANCH`：
 *
 * ```kotlin
 * const val OWNER = "my-fork"
 * const val REPO = "CPPlayer-KMP"
 * ```
 *
 * - 更新检查、更新日志、完整性清单全部自动跟随这些常量；
 * - 由于 [isOfficialBuild] 为 false，客户端会在「关于」与更新弹窗里显示「非官方版本」小字，
 *   但**不会**因为本地哈希与官方仓库不同而弹完整性警告（分支作者只需在自己的仓库发布
 *   匹配的 `app-integrity.json` 即可，不发布也不会误报）；
 * - 若分支仍想复用官方仓库的更新，保持默认常量即可，此时行为与官方版一致。
 *
 * 注意：这 6 个常量是**编译期信任锚**，运行期用户自定义仓库不能修改它们。
 * 普通用户只改运行期偏好，不会把「非官方版」标签洗成官方版。
 */
object AppUpstream {
    const val OFFICIAL_OWNER = "Aurora-Nasa-1"
    const val OFFICIAL_REPO = "CPPlayer-KMP"
    const val OFFICIAL_WEB_BASE = "https://github.com"
    const val OFFICIAL_API_BASE = "https://api.github.com"
    const val OFFICIAL_RAW_BASE = "https://raw.githubusercontent.com"
    const val OFFICIAL_BRANCH = "main"

    // ======================= 分支开发者只改这一段 =======================
    const val OWNER = OFFICIAL_OWNER
    const val REPO = OFFICIAL_REPO
    const val WEB_BASE = OFFICIAL_WEB_BASE
    const val API_BASE = OFFICIAL_API_BASE
    const val RAW_BASE = OFFICIAL_RAW_BASE
    const val BRANCH = OFFICIAL_BRANCH
    // ====================================================================

    /** 当前二进制是否由官方上游默认常量构建。改过上面任意一项即为分支构建。 */
    val isOfficialBuild: Boolean
        get() = OWNER == OFFICIAL_OWNER &&
            REPO == OFFICIAL_REPO &&
            WEB_BASE == OFFICIAL_WEB_BASE &&
            API_BASE == OFFICIAL_API_BASE &&
            RAW_BASE == OFFICIAL_RAW_BASE &&
            BRANCH == OFFICIAL_BRANCH

    /** 官方默认仓库（或分支编译期设定的自有仓库）。 */
    fun defaultRepository(): UpstreamRepository = UpstreamRepository(
        owner = OWNER,
        repo = REPO,
        webBase = WEB_BASE.trimEnd('/'),
        apiBase = API_BASE.trimEnd('/'),
        rawBase = RAW_BASE.trimEnd('/'),
        branch = BRANCH.trim().ifBlank { OFFICIAL_BRANCH },
        style = UpstreamApiStyle.GITHUB,
        kind = if (isOfficialBuild) UpstreamKind.OFFICIAL else UpstreamKind.FORK,
    )
}
