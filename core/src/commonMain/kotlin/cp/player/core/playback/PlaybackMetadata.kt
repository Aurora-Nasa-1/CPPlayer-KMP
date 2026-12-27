package cp.player.core.playback

/**
 * 播放元信息（与播放引擎解耦的跨平台元数据对象）。
 */
data class PlaybackMetadata(
    val id: String = "",
    val title: String,
    val artist: String?,
    val album: String?,
    val coverUrl: String?,
    val durationMs: Long,
    /**
     * 磁盘流缓存的**稳定键**，形如 `<mediaId>@<quality>`。
     *
     * 音乐 CDN 的播放地址带一次性鉴权参数，同一次会话里刷新 token 就会换一条 URL。
     * 若缓存直接以 URL 为键，每次换 token 都会新建一份缓存条目——既浪费空间，
     * 又让「seek 回退到已下载区间」因为换了键而落空。用 mediaId + 音质当键则稳定：
     * 同一首歌同一音质的字节内容不变，换 token 也能命中；而不同音质是不同的文件，
     * 天然被区分开，不会串音。
     *
     * 为 null 时调用方回退为用 URL 当键（本地文件等场景无此问题）。
     */
    val cacheKey: String? = null,
    /**
     * 播放前由音源解析给出的格式提示（采样率 / 位深 / 编码），用于 UAC2 USB 独占在首包解码前
     * 预先协商准确参数，减少按默认采样率错配导致的重绑或回退。
     */
    val formatHint: AudioFormatInfo? = null,
)
