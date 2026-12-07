package cp.player.core.playback

import cp.player.core.util.PlatformContext

/** 落盘时随手记下的曲目展示信息（仅用于管理页展示，不参与播放判定）。 */
data class SongCacheMeta(
    val title: String? = null,
    val artist: String? = null,
)

/**
 * 一条已落盘的歌曲缓存。
 *
 * @property id 文件名。**删除与清理的唯一凭据** —— 它永远可得（来自文件系统），
 *   而 [mediaId] / [title] 等在旧缓存上可能缺失。
 * @property mediaId 音源媒体标识；索引缺失时为 null
 * @property qualityLevel 音质档位（lossless / hires …）；索引缺失时为 null
 * @property bytes 文件字节数
 * @property lastAccessMs 最后访问时间（epoch ms），LRU 淘汰与「清理 N 天未访问」都用它
 */
data class SongCacheEntry(
    val id: String,
    val mediaId: String? = null,
    val qualityLevel: String? = null,
    val title: String? = null,
    val artist: String? = null,
    val bytes: Long = 0L,
    val lastAccessMs: Long = 0L,
) {
    /** 能否一键转为正式下载：需同时具备 `mediaId`（带音源前缀）与音质档位。 */
    val isConvertibleToDownload: Boolean
        get() = !mediaId.isNullOrBlank() && !qualityLevel.isNullOrBlank()

    /** 管理页关键字匹配（大小写不敏感）；空关键字全匹配。 */
    fun matches(keyword: String): Boolean {
        val k = keyword.trim().lowercase()
        if (k.isEmpty()) return true
        return listOfNotNull(title, artist, mediaId, qualityLevel, id)
            .any { it.lowercase().contains(k) }
    }
}

/**
 * 歌曲缓存的占用概览。
 *
 * @property capacityBytes 容量上限；**0 表示该平台不落盘**（安卓 / 测试替身），
 *   管理 UI 据此整块隐藏 —— 而不是显示一个永远是 0 的数字。
 */
data class SongCacheStats(
    val entries: Int = 0,
    val bytes: Long = 0L,
    val capacityBytes: Long = 0L,
) {
    /** 该平台是否真的在落盘。 */
    val supported: Boolean get() = capacityBytes > 0L

    /** 占用比例 0f..1f；不支持时为 0f（调用方无需再判空）。 */
    val usedRatio: Float
        get() = if (capacityBytes <= 0L) 0f
        else (bytes.toDouble() / capacityBytes.toDouble()).toFloat().coerceIn(0f, 1f)
}

/** 缓存目录迁移结果。 */
sealed interface CacheRelocationResult {
    data class Success(val movedFiles: Int, val movedBytes: Long) : CacheRelocationResult
    data class Failure(val message: String) : CacheRelocationResult
    object Unsupported : CacheRelocationResult
    object SameDirectory : CacheRelocationResult
}

/**
 * 边播边落盘：桌面引擎（rodio）对 FLAC over HTTP 的 seek 为空操作，无损流需落地为本地文件以支持拖动。
 *
 * ⚠️ 调用方应先用流地址立刻开播并并行调用 [localize]（不可 await 完再开播），
 * 落盘完成后等用户首次拖动时再切换本地文件以避免换源咔哒声；下载失败须返回 null 而非抛异常。
 * Android（ExoPlayer）无此限制，对应实现为 [NoOpStreamLocalizer]。
 */
interface StreamLocalizer {

    /** 是否值得为这个音质档位付「落盘」的代价。 */
    fun isLocalizing(qualityLevel: String): Boolean = qualityLevel in LOSSLESS_LEVELS

    /**
     * 同步查**已完整**的本地副本；没有则 `null`。
     *
     * 带默认实现返回 `null`：平台没实现缓存（安卓、测试替身）时语义就是「没有副本」，
     * 调用方无需区分「不支持」与「未命中」。
     *
     * ⚠️ 必须是**同步且廉价**的（一次目录查表），它在播放路径上被调用。
     */
    fun cachedPath(cacheKey: String): String? = null

    suspend fun localize(
        url: String,
        cacheKey: String,
        headers: Map<String, String>,
        /** 供管理页展示的曲目信息；null = 不记录（老调用点语义不变）。 */
        meta: SongCacheMeta? = null,
    ): String?

    /**
     * 预加载指定音轨（无损流先落盘，已命中或无需落盘的流直接返回）。
     *
     * 默认实现：若本地已有副本则直接返回，否则调用 [localize] 执行落盘。
     */
    suspend fun preload(
        url: String,
        cacheKey: String,
        headers: Map<String, String>,
        meta: SongCacheMeta? = null,
    ): String? {
        if (cachedPath(cacheKey) != null) return cachedPath(cacheKey)
        return localize(url, cacheKey, headers, meta)
    }

    /**
     * 补充或修复缓存元信息（供缓存命中时补录遗漏的歌名 / 歌手）。
     *
     * 默认空实现：不支持落盘的平台无需记录。
     */
    fun recordMetadata(cacheKey: String, meta: SongCacheMeta?) {}

    // ======================== 管理面 ========================
    //
    // 这一组**全部带默认实现**：安卓（ExoPlayer 能定位 HTTP FLAC，从不落盘）与测试替身
    // 天然「没有缓存可管」，默认值即正确语义，不必逐个实现空方法。
    // 默认 `capacityBytes = 0` 是「不支持」的判据，管理 UI 据此整块隐藏。

    /** 缓存占用概览。默认全 0（= [SongCacheStats.supported] 为 false）。 */
    fun stats(): SongCacheStats = SongCacheStats()

    /**
     * 已落盘的缓存条目，按最后访问时间**从新到旧**。
     *
     * 默认空列表。实现方请把「读索引 + 列目录」合并成一次调用 ——
     * 它是管理页整页数据的来源，逐条查询会在条目多时产生 N 次目录扫描。
     */
    fun entries(): List<SongCacheEntry> = emptyList()

    /**
     * 按 [mediaId] 找**一条**缓存（播放回退 / 「这首有没有本地副本」）。
     *
     * ⚠️ 刻意独立于 [entries]：后者要列目录、还要给缺元信息的老文件解析音频标签，
     * 放在播放路径上会卡住起播。默认 `null`（不落盘的平台天然没有）。
     */
    fun findByMediaId(mediaId: String): SongCacheEntry? = null

    /** Playback lookup must stay inside the current credential/configuration namespace. */
    fun findByMediaId(mediaId: String, namespace: String): SongCacheEntry? =
        if (namespace.isEmpty()) findByMediaId(mediaId) else null

    /**
     * 按 [SongCacheEntry.id]（文件名）删除单条。
     *
     * @return 是否真的删掉了文件（文件已不存在也算 false，调用方据此刷新而非当作错误）
     */
    fun remove(id: String): Boolean = false

    /** 清空全部缓存，返回删除的条目数。 */
    fun clear(): Int = 0

    /**
     * 删除 [lastAccessMs] 早于 `now - olderThanMs` 的条目，返回删除的条目数。
     *
     * 用它而不是「全清」：无损单曲几十上百 MB，全清一次要重下；
     * 而 LRU 本来就会淘汰冷数据，这里只是把同一策略交到用户手里。
     */
    fun clearOlderThan(olderThanMs: Long): Int = 0

    /**
     * 调整容量上限（字节）。传 `<= 0` 表示恢复平台默认。
     *
     * 实现方**应当**在缩小上限后立刻按 LRU 淘汰到位，否则用户设完看不到变化。
     */
    fun setCapacityBytes(bytes: Long) {}

    /**
     * 按 [SongCacheEntry.id]（文件名）取出该缓存的**完整文件**绝对路径；没有则 `null`。
     *
     * 给「缓存转下载」用：缓存文件本身就是一份完整音频，搬成正式下载即可，
     * 不必再走一遍网络（无损单曲几十 MB，重下纯浪费流量与时间）。
     *
     * 默认 `null`（安卓不落盘 / 测试替身）。实现方**必须**把 [id] 当不可信输入校验
     * （只允许缓存目录的直接子项），否则 `../settings.json` 这种 id 能读到目录之外。
     *
     * 返回的路径可能在被读取前消失（并发清理 / 用户手工删除），调用方按失败处理。
     */
    fun entryPath(id: String): String? = null

    /**
     * 缓存目录的绝对路径；null = 该平台没有磁盘缓存目录。
     *
     * 桌面端「打开目录」用它，用户能直接核对 / 备份那些文件。
     */
    fun cacheDirPath(): String? = null

    /** 是否支持迁移缓存目录（只有支持自定义目录的平台才为 true，如桌面端）。 */
    fun isRelocationSupported(): Boolean = false

    /**
     * 将缓存目录迁移至 [targetDirPath]。
     * 迁移需处理正在播放的文件锁与跨盘拷贝，成功后切换目录并持久化路径。
     */
    suspend fun relocateCacheDir(targetDirPath: String): CacheRelocationResult =
        CacheRelocationResult.Unsupported

    companion object {
        /**
         * 无损档位。
         *
         * 只有这些档位才会拿到 FLAC 流，也才需要「先落盘」。MP3/AAC 档位（`standard` /
         * `exhigh`）本来就能定位，为它们多等一次整曲下载是纯粹的损失。
         */
        val LOSSLESS_LEVELS = setOf("lossless", "hires", "jymaster", "sky")
    }
}

/** 不做任何事：安卓（ExoPlayer 能定位 HTTP FLAC）与测试用它。 */
object NoOpStreamLocalizer : StreamLocalizer {
    override fun isLocalizing(qualityLevel: String): Boolean = false
    override suspend fun localize(
        url: String,
        cacheKey: String,
        headers: Map<String, String>,
        meta: SongCacheMeta?,
    ): String? = null
    // 管理面全部走接口默认值：stats() 的 capacityBytes = 0 ⇒ 管理 UI 整块隐藏。
}

/** 平台默认实现：桌面走真实下载，安卓管理 ExoPlayer 媒体缓存。 */
expect fun createStreamLocalizer(context: PlatformContext = PlatformContext()): StreamLocalizer
