package cp.player.core

import cp.player.core.api.AmllTtmlClient
import cp.player.core.util.isNativeLinkageError
import kotlin.concurrent.Volatile
import cp.player.core.api.LyricsSourceMode
import cp.player.core.control.ExternalPusher
import cp.player.core.control.LocalServer
import cp.player.core.control.LocalServerConfig
import cp.player.core.control.LocalServerConfigStore
import cp.player.core.lyricpush.LyricPushConfig
import cp.player.core.control.LocalServerStatus
import cp.player.core.control.PushResult
import cp.player.core.control.PushTrack
import cp.player.core.control.StreamTarget
import cp.player.core.control.createExternalPusher
import cp.player.core.control.createLocalServer
import cp.player.core.control.resolveAdvertisedHost
import cp.player.core.download.MediaDownloadManager
import cp.player.core.download.MediaDownloadManagerImpl
import cp.player.core.integration.IntegrationDescriptorWriter
import cp.player.core.integration.IntegrationPlaybackControl
import cp.player.core.integration.IntegrationProviderInfo
import cp.player.core.integration.IntegrationService
import cp.player.core.integration.createIntegrationDescriptorWriter
import cp.player.core.integration.createIntegrationRoutes
import cp.player.core.local.LocalFavorites
import cp.player.core.local.LocalMediaSource
import cp.player.core.local.LocalPlaylistsStore
import cp.player.core.local.LocalScanSettingsStore
import cp.player.core.local.NoopLocalPlaylistsStore
import cp.player.core.local.ScanProgress
import cp.player.core.local.createLocalMediaSource
import cp.player.core.media.LocalMediaItem
import cp.player.core.monitor.HealthMonitor
import cp.player.core.media.UnifiedMediaResolver
import cp.player.core.media.UnifiedMediaResolverImpl
import cp.player.core.playback.PlaybackController
import cp.player.core.playback.PlaybackControllerImpl
import cp.player.core.playback.SilentOutputPlayer
import cp.player.core.playback.StreamLocalizer
import cp.player.core.playback.createPlatformPlayer
import cp.player.core.playback.createStreamLocalizer
import cp.player.core.playback.video.VideoPlaybackController
import cp.player.core.playback.video.VideoPlaybackControllerImpl
import cp.player.core.playback.video.createPlatformVideoPlayer
import cp.player.core.provider.BackendProvider
import cp.player.core.provider.ModuleManager
import cp.player.core.provider.ProviderCookieStorage
import cp.player.core.provider.ProviderManager
import cp.player.core.provider.formatProviderRevisionMismatchHint
import cp.player.core.provider.hasContractRevisionMismatch
import cp.player.core.pluginrepo.InstalledRepositoryPlugin
import cp.player.core.pluginrepo.PluginInstallOutcome
import cp.player.core.pluginrepo.PluginRepositoryService
import cp.player.core.pluginrepo.PluginRepositorySource
import cp.player.core.pluginrepo.RepositoryPluginKind
import cp.player.core.pluginrepo.createPluginRepositoryIO
import cp.player.core.pluginrepo.currentPluginTarget
import cp.player.core.pluginrepo.compatibility
import cp.player.core.util.PlatformContext
import cp.player.core.util.PlatformDispatchers
import cp.player.core.util.PlatformSupport
import cp.player.core.util.SettingsStorage
import cp.player.core.util.defaultSettingsStorage
import cp.player.core.util.platformSynchronized
import cp.player.core.util.runConcurrentInitTasks
import kotlin.coroutines.ContinuationInterceptor
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

/**
 * CPPlayer 后端统一入口（KMP 版）。
 *
 * 前端唯一依赖的后端门面，统一承接初始化与状态机（[stateFlow]）、Provider 管理、
 * 强类型音乐数据访问（[unifiedSource]）、本地媒体（[localMedia]）、播放控制（[playbackController]）、
 * 下载管理（[downloadManager]）与健康监控（[health]），避免前端直接触碰内部管理器。
 *
 * @see BackendState
 * @see BackendResult
 * @see ImportResult
 */
class MusicBackend private constructor(
    private val context: PlatformContext,
    private val settings: SettingsStorage,
    private val providerManager: ProviderManager,
    private val moduleManager: ModuleManager,
    private val applicationVersionName: String?,
    lyricPusherFactory: (() -> cp.player.core.lyricpush.LyricPusher)?,
) {

    /** 模块内可见：供兼容层转发。 */
    internal val providerManagerInternal get() = providerManager
    internal val moduleManagerInternal get() = moduleManager

    /**
     * Cookie 存储（按 Provider 隔离账号）。前端登录/登出时直接使用。
     */
    val cookieStorage: ProviderCookieStorage get() = providerManager.cookieStorage

    /**
     * 平台上下文（Android: `Context`；Desktop: 占位对象）。
     *
     * 刻意暴露给应用层：需要在应用数据目录下落盘的模块（听歌记录、
     * 将来的设备同步日志）必须能拿到它去解析目录，否则每个模块都要自己
     * 想办法搞一个 Context —— 那才是「同一个东西三种获取方式」的来源。
     *
     * 只读：上下文在 [Companion.init] 时固定，换掉它等于整个后端失效。
     */
    val platformContext: PlatformContext get() = context
    /** 后端状态流（UI 可观察，初始 [BackendState.Uninitialized]）。 */
    private val _stateFlow = MutableStateFlow<BackendState>(BackendState.Uninitialized)
    val stateFlow: StateFlow<BackendState> = _stateFlow.asStateFlow()

    /** 当前状态快照。 */
    val state: BackendState get() = _stateFlow.value

    // ============ 健康监控 ============

    val health: HealthMonitor get() = HealthMonitor

    // ============ 音乐数据访问（云侧） ============
    //
    // 云侧取数只有一个入口：[unifiedSource]（强类型 UnifiedMusicSource）。
    // 旧的 JSON 门面（MusicApiService / SdkApiProjection）已删除。

    // ============ 本地音乐 ============

    private var localMediaAttached = false

    /**
     * 本地媒体源一次性装配：把真实实现纳入 [unifiedSource]。
     *
     * 守卫：仅允许装配一次；二次装配抛异常，
     * 防止重建 [unifiedSource] 导致 playbackController/download 持有旧实例。
     */
    private fun attachLocalMedia(source: LocalMediaSource) {
        check(!localMediaAttached) { "本地媒体源已装配，不允许二次赋值" }
        localMediaAttached = true
        _unifiedSource = unifiedSourceFor(source)
    }

    private fun unifiedSourceFor(source: LocalMediaSource) =
        cp.player.core.music.UnifiedMusicSourceImpl(
            localMusicSource = source,
            activeProvider = { providerManager.currentProvider ?: state.activeProvider },
            sdkHost = { providerManager.sdkSessions.current() },
            accountContext = cp.player.core.music.MusicSourceAccountContext(
                changes = providerManager.sdkSessions.changes.map { Unit },
                identity = { activeProvider()?.let { cp.player.core.music.MusicSourceIdentity(it.id, sdkAccountNamespace()) } },
            ),
        )

    private fun sdkAccountNamespace(): String {
        val provider = activeProvider()
        return sdkAccountNamespaceFor(provider?.id.orEmpty(), provider)
    }

    private fun sdkAccountNamespaceFor(
        providerId: String,
        resolvedProvider: BackendProvider? = activeProvider()?.takeIf { it.id == providerId }
            ?: providerId.takeIf { it.isNotBlank() && it != "local" }?.let(moduleManager::getProvider),
    ): String {
        if (providerId == "local") return ""
        val account = providerManager.sdkSessions.selectedAccountId
        return cp.player.core.util.cacheKey(
            providerId = providerId,
            method = "stream",
            params = emptyMap(),
            cookie = providerId.takeIf { it.isNotBlank() }?.let { providerManager.cookieStorage.getCookie(it, account) },
            providerConfig = resolvedProvider?.getCustomSettings().orEmpty() + mapOf(
                "__sdkAccount" to account,
            ),
        )
    }

    // ============ 统一音乐源 (统一 MediaId) ============

    private var _unifiedSource: cp.player.core.music.UnifiedMusicSource = unifiedSourceFor(NoopLocalMusicSource)
    
    /**
     * 前端统一数据访问入口。
     * 根据传入的 CPMediaId 自动路由到对应的 Provider 或本地源，并转换数据模型。
     */
    val unifiedSource: cp.player.core.music.UnifiedMusicSource get() = _unifiedSource

    // ============ 本地媒体源（平台 actual，惰性装配） ============

    private val localMediaLazy = lazy {
        createLocalMediaSource(context).also { attachLocalMedia(it) }
    }

    /**
     * 平台本地媒体源（真实实现，由 [createLocalMediaSource] 装配）。
     *
     * 首次访问时构造并交给 [attachLocalMedia]（重建 [unifiedSource]，保证统一路由包含本地源）。
     * 惰性委托默认 SYNCHRONIZED，多线程安全、单例语义。
     *
     * [init] 完成时已显式触发装配（见 [bootstrapLocalStack]），前端可直接使用。
     */
    val localMedia: LocalMediaSource by localMediaLazy

    // ============ 下载管理（前端唯一下载入口） ============

    private val downloadManagerLazy = lazy {
        // 先确保 localMedia 已装配：装配会重建 unifiedSource，
        // 保证下载侧持有的 source 与最终统一路由一致（顺序不可颠倒）。
        localMedia
        MediaDownloadManagerImpl(
            source = unifiedSource,
            settings = settings,
            context = context,
            // 歌曲缓存（无损流落盘那份）交给下载侧做「同音质缓存直接转下载」。
            // 必须是播放器/管理页共用的同一个实例，否则读到的是另一份索引。
            cache = songCache,
            onCompleted = { _, item -> localMedia.addExternalItems(listOf(item)) },
        ).also { manager ->
            // 引擎内部自建 IO 协程域；此处仅在 backendScope 上触发一次持久化任务恢复
            backendScope.launch(PlatformDispatchers.IO) { manager.start() }
        }
    }

    /**
     * 媒体下载管理门面。惰性创建：绑定 [unifiedSource] 取链 + [localMedia] 登记产物。
     *
     * 首次访问时创建并在 [backendScope] 上异步恢复持久化任务（[MediaDownloadManager.start]）。
     * [init] 完成时已显式触发装配（见 [bootstrapLocalStack]），前端可直接观察 [MediaDownloadManager.tasksFlow]。
     */
    val downloadManager: MediaDownloadManager by downloadManagerLazy

    /**
     * 本地媒体 + 下载管理的启动装配（init 末尾调用一次）。
     *
     * 顺序固定：先 [localMedia]（重建 unifiedSource 纳入本地源），
     * 后 [downloadManager]（绑定含本地源的 unifiedSource 并异步恢复下载任务）。
     */
    private fun bootstrapLocalStack() {
        localMedia
        downloadManager
    }

    // ============ 缓存管理（存储管理页） ============

    /**
     * 无损档位的落盘缓存句柄（桌面为真实下载，安卓为空实现）。
     *
     * **由 [MusicBackend] 持有、注入播放控制器**，而不是在 [playbackController] 的
     * lazy 块里现建：管理页要按**同一个实例**读占用、删条目；各建一个的话，
     * 管理页删的与播放器用的会是两份互不知情的缓存。
     *
     * 同样走 lazy：桌面实现构造期会创建 `~/.cpplayer/stream-cache/`，
     * 不在 [init] 里提前落地 —— 测试与「从没放过歌」的会话不该平白多一个目录。
     */
    private val streamLocalizerLazy = lazy { createStreamLocalizer(context) }

    /**
     * AMLL TTML 歌词客户端（惰性创建）。
     *
     * ⚠️ 必须是本类持有的字段，不能内联进 [playbackController] 的构造参数 ——
     * 内联时 [reset] 拿不到引用，它的 Ktor 连接池 / 线程每次重建都泄漏一套。
     * 与 K11 同一类：清理要先被引用到，才谈得上「接入 reset」。
     */
    private val amllClientLazy = lazy { AmllTtmlClient() }

    /** LrcLib 兼容歌词（与 AMLL 同域）：TTML 未命中时提供行级同步词。同样需要显式关闭。 */
    private val lrclibClientLazy = lazy { cp.player.core.api.LrclibLyricsClient() }

    private fun resolveDownloadedAudioPath(mediaId: String): String? {
        val identity = cp.player.core.music.CPMediaId.parseOrNull(mediaId)
        return downloadManager.tasksFlow.value.firstOrNull {
            (it.mediaId == mediaId || (identity != null &&
                it.providerId == identity.providerId && it.mediaId == identity.resourceId)) &&
                it.mediaType == cp.player.core.media.MediaType.AUDIO &&
                it.status == cp.player.core.model.DownloadStatus.COMPLETED &&
                it.localPath != null &&
                cp.player.core.util.PlatformSupport.exists(it.localPath)
        }?.localPath
            ?: localMedia.items().value.firstOrNull {
                it.originalMediaId == mediaId && it.mediaType == cp.player.core.media.MediaType.AUDIO &&
                    cp.player.core.util.PlatformSupport.exists(it.path)
            }?.path
    }

    /** 拉取紧凑音质流地址（用于多模态对齐 / 原曲能量分析等本地分析链路）。 */
    private suspend fun resolveCompactSongUrl(mediaId: String): cp.player.core.music.SongUrl? {
        val levels = listOf("standard", "higher", "exhigh")
        for (level in levels) {
            val result = unifiedSource.getSongUrl(mediaId, level = level)
            val candidate = (result as? BackendResult.Success)?.data
            if (candidate != null && candidate.url.isNotBlank()) {
                return candidate
            }
            if (result is BackendResult.Unsupported) break
        }
        return null
    }

    private val aiKaraokeAlignmentLazy = lazy {
        cp.player.core.ai.AiKaraokeAlignmentService(
            context = context,
            streamLocalizer = streamLocalizerLazy.value,
            downloadedFileResolver = ::resolveDownloadedAudioPath,
            cacheNamespaceForProvider = { providerId -> sdkAccountNamespaceFor(providerId) },
            cacheNamespace = { sdkAccountNamespace() },
            songUrlResolver = ::resolveCompactSongUrl,
        )
    }

    /** 多模态 AI 逐字歌词高精度对齐服务（由 [AiConfigManager] 中心化配置驱动）。 */
    val aiKaraokeAlignment: cp.player.core.ai.AiKaraokeAlignmentService by aiKaraokeAlignmentLazy

    private val karaokeVocalEndLazy = lazy {
        cp.player.core.lyrics.KaraokeVocalEndService(
            context = context,
            streamLocalizer = streamLocalizerLazy.value,
            downloadedFileResolver = ::resolveDownloadedAudioPath,
            cacheNamespaceForProvider = { providerId -> sdkAccountNamespaceFor(providerId) },
            cacheNamespace = { sdkAccountNamespace() },
            songUrlResolver = ::resolveCompactSongUrl,
        )
    }

    /** 智能逐字歌词的「原曲能量校直」服务（针对异常长时间行收口歌唱结束点）。 */
    val karaokeVocalEnd: cp.player.core.lyrics.KaraokeVocalEndService by karaokeVocalEndLazy

    private val aiLyricsTranslationLazy = lazy {
        cp.player.core.ai.AiLyricsTranslationService(
            context = context,
            appLanguageProvider = {
                when (settings.getString("app_language")?.trim()?.lowercase()) {
                    "en" -> "en"
                    else -> "zh-Hans"
                }
            },
        )
    }

    /** AI 歌词翻译服务（由 [AiConfigManager] 中心化配置驱动）。 */
    val aiLyricsTranslation: cp.player.core.ai.AiLyricsTranslationService by aiLyricsTranslationLazy

    /** 年度声音编年史 AI 叙事本地缓存。 */
    val annualAiCache: cp.player.core.insights.AnnualAiCache by lazy {
        cp.player.core.insights.AnnualAiCache {
            "${PlatformSupport.dataDir(context)}/annual-ai-cache"
        }
    }

    /**
     * 为年度总结「真实歌词题记」安全读取指定曲目的干净歌词行（不触发播放副作用，带超时保护）。
     * 优先读本地边车/内嵌歌词，再走统一歌词来源引擎（带 2.5s 超时保护）。
     */
    suspend fun loadCleanLyricsForInsights(
        mediaId: String,
        title: String,
        artist: String,
        album: String? = null,
        durationMs: Long = 0L,
        allowNetworkLookup: Boolean = true,
    ): List<String> = withContext(PlatformDispatchers.IO) {
        if (title.isBlank()) return@withContext emptyList()
        val parsedId = runCatching { cp.player.core.music.CPMediaId.parse(mediaId) }.getOrNull()
        val downloadedPath = resolveDownloadedAudioPath(mediaId)
        val localPath = if (parsedId?.providerId == "local") parsedId.resourceId else downloadedPath
        if (!localPath.isNullOrBlank()) {
            cp.player.core.playback.SidecarLyricLoader.load(localPath)?.first?.let { lines ->
                val clean = cp.player.core.insights.AnnualAiNarrativeEngine.extractCleanLyricLines(lines)
                if (clean.isNotEmpty()) return@withContext clean
            }
            cp.player.core.playback.EmbeddedLyricLoader.load(localPath)?.first?.let { lines ->
                val clean = cp.player.core.insights.AnnualAiNarrativeEngine.extractCleanLyricLines(lines)
                if (clean.isNotEmpty()) return@withContext clean
            }
        }
        if (!allowNetworkLookup || parsedId == null) return@withContext emptyList()
        val lines = kotlinx.coroutines.withTimeoutOrNull(2_500L) {
            val request = cp.player.core.lyrics.LyricsRequest(
                mediaId = parsedId,
                originalMediaId = null,
                title = title,
                artist = artist,
                album = album.orEmpty(),
                durationMs = durationMs,
                isLocal = parsedId.providerId == "local",
                localFilePath = downloadedPath,
            )
            runCatching {
                cp.player.core.lyrics.LyricsEngine(lyricsSourceRegistry).resolve(request)?.lines
            }.getOrNull()
        }.orEmpty()
        cp.player.core.insights.AnnualAiNarrativeEngine.extractCleanLyricLines(lines)
    }

    /** 歌曲缓存（无损流落盘）的管理句柄：占用概览 + 条目列表 + 删除 / 清理。 */
    val songCache: StreamLocalizer by streamLocalizerLazy

    // ============ 播放控制器（前端唯一播放入口） ============

    /** 后端生命周期协程域（[PlaybackController] 内部协程都跑在其上）。 */
    private val backendScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    /**
     * 前端播放控制唯一入口。惰性创建，绑定 [UnifiedMusicSourceImpl] 取源 +
     * 强类型 [unifiedSource] 取歌词/scrobble + 平台 [PlatformPlayer] 实际播放。
     *
     * 前端只应 `backend.playbackController.state.collectAsState()` 渲染，
     * 并通过此对象的方法触发播控——禁止直接访问 [unifiedSource] 用于播放。
     */
    val playbackController: PlaybackController by lazy {
        val platform = SilentOutputPlayer(
            delegate = createPlatformPlayer(context),
            muted = activeOutputConfig.silentLocalOutput,
        ).also { outputGate = it }
        PlaybackControllerImpl(
            platform = platform,
            source = unifiedSource,
            scope = backendScope,
            // 无损档位「边播边落盘」：桌面引擎无法定位 FLAC over HTTP，安卓是空实现。
            // 见 StreamLocalizer 的实测矩阵。实例由本类持有（见 songCache），管理页共用同一个。
            streamLocalizer = streamLocalizerLazy.value,
            // AMLL TTML 歌词（官方词库 API）：磁盘缓存走独立 namespace，与主设置隔离。
            // 实例由本类持有（见 amllClientLazy），[reset] 才能关掉它的连接池。
            amllClient = amllClientLazy.value,
            lyricsSourceMode = {
                LyricsSourceMode.fromKey(settings.getString(LyricsSourceMode.SETTINGS_KEY))
            },
            // 播放模式（随机 / 循环）持久化：启动恢复、变更落盘。
            playbackModeSettings = settings,
            // 歌词源插件（Lyrico Plugin API）：作为 AMLL 与音源之后的最后兜底。
            // 只有用户显式启用插件后才会联网，未启用用户行为不变。
            lyricsPluginService = lyricsPlugins,
            // 统一来源体系：顺序由用户的来源排序决定（取代 lyricsSourceMode 三档）。
            // 装配了它，取词主链路就走 LyricsEngine；上面三件套只在未装配时兜底。
            lyricsSourceRegistry = lyricsSourceRegistry,
            // 淡入淡出：构造期读回用户设置（必须在第一次播放前就位，
            // 否则「启动即自动播放」那首会漏掉淡入）。
            fadeSettings = settings,
            // 歌词对外投放（词幕 / SuperLyric / 超级岛 / 锁屏岛 / 状态栏歌词 …）。
            // 桌面是空实现；Android 上是真实投放，但**所有渠道默认关闭**，
            // 只有用户在设置页显式打开后才会对外写数据。
            lyricPusher = lyricPusherLazy.value,
            cacheNamespace = { sdkAccountNamespace() },
            cacheNamespaceForProvider = { providerId -> sdkAccountNamespaceFor(providerId) },
            downloadedFileResolver = ::resolveDownloadedAudioPath,
            downloadedTrackResolver = { mediaId ->
                val identity = cp.player.core.music.CPMediaId.parseOrNull(mediaId)
                val task = downloadManager.tasksFlow.value.firstOrNull {
                    (it.mediaId == mediaId || (identity != null &&
                        it.providerId == identity.providerId && it.mediaId == identity.resourceId)) &&
                        it.mediaType == cp.player.core.media.MediaType.AUDIO &&
                        it.status == cp.player.core.model.DownloadStatus.COMPLETED
                }
                if (task != null && task.localPath != null && cp.player.core.util.PlatformSupport.exists(task.localPath)) {
                    val localCover = cp.player.core.download.DownloadCompanionFiles.findCoverUri(task.localPath)
                    cp.player.core.music.TrackSummary(
                        id = mediaId,
                        name = task.title,
                        artist = task.artist.orEmpty(),
                        album = task.album,
                        coverUrl = localCover ?: task.coverUrl,
                        durationMs = task.durationMs,
                        originalMediaId = mediaId,
                    )
                } else {
                    localMedia.items().value.firstOrNull {
                        it.originalMediaId == mediaId && it.mediaType == cp.player.core.media.MediaType.AUDIO &&
                            cp.player.core.util.PlatformSupport.exists(it.path)
                    }?.let { item ->
                        cp.player.core.music.TrackSummary(
                            id = mediaId,
                            name = item.title,
                            artist = item.artist ?: "Unknown",
                            album = item.album,
                            coverUrl = item.coverUri,
                            durationMs = item.durationMs,
                            originalMediaId = item.originalMediaId,
                        )
                    }
                }
            },
            aiKaraokeAlignmentService = aiKaraokeAlignmentLazy.value,
            aiLyricsTranslationService = aiLyricsTranslationLazy.value,
            karaokeVocalEndService = karaokeVocalEndLazy.value,
        )
    }

    // ============ 多媒体流解析与视频播控 ============

    /** 统一媒体流解析器（整合本地音频/视频与云端 MV/歌曲）。 */
    val mediaResolver: UnifiedMediaResolver by lazy {
        UnifiedMediaResolverImpl(
            localMediaSource = localMedia,
            musicSource = unifiedSource,
        )
    }

    private val videoControllerLazy: kotlin.Lazy<VideoPlaybackController> = kotlin.lazy {
        val platformVideo = createPlatformVideoPlayer(context)
        VideoPlaybackControllerImpl(
            platformPlayer = platformVideo,
            mediaResolver = mediaResolver,
            scope = backendScope,
            onPlaybackStarted = {
                // 开启视频播放时，自动暂停正在播放的背景音乐
                if (playbackController.state.value.isPlaying) {
                    playbackController.pause()
                }
            },
        )
    }

    /** 前端视频播放控制入口（MV 与本地视频播放）。 */
    val videoController: VideoPlaybackController get() = videoControllerLazy.value

    /**
     * 歌词对外投放入口。
     *
     * 惰性创建：桌面返回空实现，Android 构造各渠道 bridge（构造本身无副作用，
     * 真正对外写数据要等 [applyLyricPushConfig] 把开关打开）。
     */
    private val lyricPusherLazy = lazy { lyricPusherFactory?.invoke() }

    /**
     * 应用歌词投放配置（设置页改动 / 启动恢复）。
     *
     * **不落盘**：持久化由前端（`LyricPushConfigStore`）负责，后端只管生效 ——
     * 与 [applyOutputConfig] 的分工一致。
     */
    fun applyLyricPushConfig(config: LyricPushConfig) {
        runCatching { lyricPusherLazy.value?.applyConfig(config) }
    }

    /**
     * 歌词来源注册表（统一来源体系）。
     *
     * 惰性创建；`sources.json` 落在 `dataDir/lyrics-sources/`。
     * 构造期会做一次从 `lyrics_source_mode` 的迁移（只在 `sources.json` 缺失时发生）。
     */
    val lyricsSourceRegistry: cp.player.core.lyrics.LyricsSourceRegistry by lazy {
        cp.player.core.lyrics.createLyricsSourceRegistry(
            context = context,
            plugins = lyricsPlugins,
            amllClient = amllClientLazy.value,
            lrclibClient = lrclibClientLazy.value,
            legacySettings = settings,
            unifiedSource = unifiedSource,
        )
    }

    /**
     * 歌词源插件服务（前端「设置 → 歌词源插件」管理页使用）。
     *
     * 惰性创建；插件目录落在 [PlatformSupport.dataDir] 下的 `lyrics-plugins/`，
     * 脚本 key/value 缓存单独落在 `lyrics-plugin-cache/`，避免无目录时回退成无界堆内缓存。
     */
    val lyricsPlugins: cp.player.core.lyricsplugin.LyricsPluginService by lazy {
        cp.player.core.lyricsplugin.createLyricsPluginService(
            context = context,
            cacheDir = PlatformSupport.dataDir(context) + "/lyrics-plugin-cache",
        )
    }

    /** 全量备份 / 导出 / 恢复管理器。 */
    val backupManager: cp.player.core.backup.BackupManager by lazy {
        cp.player.core.backup.BackupManager(
            dataDirProvider = { PlatformSupport.dataDir(context) },
        )
    }

    /** WebDAV 云端备份与恢复服务。 */
    val webDavBackupService: cp.player.core.backup.WebDavBackupService by lazy {
        cp.player.core.backup.WebDavBackupService(
            dataDirProvider = { PlatformSupport.dataDir(context) },
            backupManager = backupManager,
        )
    }

    /** 当前应用版本名称（供备份清单与自动备份使用）。 */
    fun appVersionName(): String = applicationVersionName.orEmpty()

    private val pluginRepositoriesLazy = lazy {
        PluginRepositoryService(
            settings = defaultSettingsStorage("plugin_repositories_v1"),
            io = createPluginRepositoryIO(context),
            target = currentPluginTarget(),
            currentAppVersion = applicationVersionName,
            installedPlugins = {
                moduleManager.getAvailableProviders().map {
                    InstalledRepositoryPlugin("provider:${it.id}", it.version, name = it.name)
                } + lyricsPlugins.listSources().map {
                    InstalledRepositoryPlugin("lyrics:${it.id}", it.version, it.versionCode, it.bundled, it.name)
                }
            },
            pendingUpdateExists = moduleManager::hasPendingRepositoryUpdate,
            defaultSources = listOf(PluginRepositorySource(
                PluginRepositoryService.DEFAULT_CATALOG_URL, "CPPlayer Plugins",
            )),
            installPackage = { plugin, zipPath ->
                when (plugin.kind) {
                    RepositoryPluginKind.PROVIDER -> {
                        val previous = moduleManager.getProvider(plugin.id)
                        val incompatibility = plugin.compatibility(
                            currentPluginTarget(),
                            applicationVersionName,
                        ).second
                        check(incompatibility == null) { incompatibility ?: "No compatible plugin package" }
                        // 已安装的 provider 都是进程内 SDK（JNI / JS），运行中无法卸下旧实例，
                        // 因此一律排队到下次启动再替换。旧版可热替换的 HTTP provider 已不存在。
                        if (previous != null) {
                            check(withContext(PlatformDispatchers.IO) { moduleManager.queueRepositoryUpdate(zipPath, plugin.id) }) {
                                "Cannot save the update for the next restart"
                            }
                            PluginInstallOutcome(restartRequired = true)
                        } else {
                            check(activeProviderId() != plugin.id || !playbackController.state.value.isPlaying) {
                                "Pause playback before updating the active provider"
                            }
                            val details = withContext(PlatformDispatchers.IO) { moduleManager.installRepositoryModule(zipPath, plugin.id) }
                                ?: error(moduleManager.lastLoadError ?: "Provider installation failed")
                            var warning: String? = null
                            if (activeProvider() == null || activeProviderId() == plugin.id) {
                                val result = switchProviderInternal(details.provider, save = true)
                                if (result !is BackendResult.Success) {
                                    warning = "Provider installed but activation failed; open provider management to retry"
                                }
                            }
                            PluginInstallOutcome(warning = warning)
                        }
                    }
                    RepositoryPluginKind.LYRICS -> {
                        val existing = lyricsPlugins.listSources().find { it.id == plugin.id }
                        check(existing?.bundled != true) { "Built-in plugins are updated with the application" }
                        val ids = lyricsPlugins.importPluginZip(zipPath)
                        check(ids == listOf(plugin.id)) { "Unexpected lyrics package identity" }
                        if (existing == null) {
                            lyricsPlugins.setEnabled(plugin.id, false)
                            lyricsSourceRegistry.setEnabled(plugin.id, false)
                        }
                        lyricsSourceRegistry.reload()
                        PluginInstallOutcome()
                    }
                }
            },
        )
    }

    val pluginRepositories: PluginRepositoryService get() = pluginRepositoriesLazy.value

    private fun startPluginRepositoryChecks() {
        backendScope.launch {
            delay(60_000)
            while (isActive) {
                try {
                    pluginRepositories.checkIfDue()
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    println("[PluginRepository] ${error.message}")
                }
                delay(60 * 60_000L)
            }
        }
    }

    val pendingPluginUpdateError: String? get() = moduleManager.lastPendingUpdateError

    // ============ 对外集成契约（数据面） ============

    /**
     * 控制线程派发器。
     *
     * 从 [backendScope] **派生**而不是硬编码 [Dispatchers.Main]：队列与播放状态在
     * backendScope 上串行读写，写操作必须回到同一个线程，否则会与 UI 抢状态
     * （症状是偶发跳歌 / 队列错乱且难以复现）。硬编码则让这条规则在
     * 「core 的 desktopTest 没有 coroutines-swing」时不可测。
     */
    private val controlDispatcher: CoroutineDispatcher by lazy {
        backendScope.coroutineContext[ContinuationInterceptor] as? CoroutineDispatcher
            ?: Dispatchers.Main
    }

    /**
     * 对外播控的**收窄**适配。
     *
     * 刻意只映射四个动作：`PlaybackController` 的其它方法（seek / 队列增删改 /
     * `clearQueue`）都不外露 —— 尤其没有非破坏性的 `stop`，映射 `clearQueue`
     * 等于一次远程调用静默销毁用户队列，见 `PlaybackAction.DELIBERATELY_ABSENT`。
     */
    private val integrationPlaybackControl: IntegrationPlaybackControl =
        object : IntegrationPlaybackControl {
            override suspend fun play() = playbackController.resume()
            override suspend fun pause() = playbackController.pause()
            override suspend fun next() = playbackController.skipNext()
            override suspend fun previous() = playbackController.skipPrevious()
            override suspend fun playQueue(mediaIds: List<String>, startIndex: Int) =
                playbackController.playQueue(mediaIds, startIndex)
            override suspend fun addToQueue(mediaId: String) = playbackController.addToQueue(mediaId)
            override suspend fun addNextToQueue(mediaId: String) = playbackController.addNextToQueue(mediaId)
        }

    /**
     * 对外契约的用例层（组合根：`provider.*` → `integration` 的中性类型映射在这里）。
     *
     * 惰性创建：只有真的要起服务（`applyOutputConfig` 且 `enabled`）时才构建，
     * 避免为了「也许有人会来连」就把播放控制器先实例化出来。
     */
    private val integrationService: IntegrationService by lazy {
        IntegrationService(
            source = { unifiedSource },
            playbackState = { playbackController.state },
            playbackControl = { integrationPlaybackControl },
            controlDispatcher = controlDispatcher,
            availableProviders = {
                providersFlow.value.map {
                    IntegrationProviderInfo(
                        id = it.id,
                        name = it.name,
                        version = it.version,
                        type = it.type.name,
                    )
                }
            },
            activeProviderId = { activeProvider()?.id },
            loggedIn = {
                activeProvider()?.let { p -> !cookieStorage.getCookie(p.id).isNullOrBlank() } ?: false
            },
            config = { activeOutputConfig },
        )
    }

    /** 端点描述符写入器（Android 是**有理由的**空实现，不是「以后再说」）。 */
    private val integrationDescriptorWriter: IntegrationDescriptorWriter by lazy {
        createIntegrationDescriptorWriter()
    }

    // ============ 本地服务器输出 + 外部推送 ============

    /** 最近一次应用的输出配置（推送客户端按需读取）。 */
    @Volatile
    private var activeOutputConfig: LocalServerConfig = LocalServerConfig()

    /**
     * 音频输出静音门（[cp.player.core.playback.SilentOutputPlayer]）。
     *
     * 在 [playbackController] 首次创建时装配；此后 [applyOutputConfig]
     * 通过它切换「本机是否出声」，无需重建控制器、不丢队列。
     */
    @Volatile
    private var outputGate: SilentOutputPlayer? = null

    /** 当前输出配置快照。 */
    val outputConfig: LocalServerConfig get() = activeOutputConfig

    @Volatile
    private var localServer: LocalServer? = null

    private val _localServerStatus = MutableStateFlow(LocalServerStatus())

    /** 流输出服务状态（UI 展示监听地址与错误）。 */
    val localServerStatus: StateFlow<LocalServerStatus> = _localServerStatus.asStateFlow()

    private val _lastPushResult = MutableStateFlow<PushResult?>(null)

    /** 最近一次推送结果（UI 展示成败）。 */
    val lastPushResult: StateFlow<PushResult?> = _lastPushResult.asStateFlow()

    private var localServerStatusJob: Job? = null
    private var autoPushJob: Job? = null

    /** 接收端推送客户端。地址每次请求时从 [activeOutputConfig] 读取，配置变更无需重建。 */
    private val pusher: ExternalPusher by lazy { createExternalPusher { activeOutputConfig } }

    /**
     * 应用输出配置。
     *
     * **只在流输出相关字段变化时重建服务**（监听地址在构造期固定，无法热更新）。
     * 接收端地址、自动推送开关这类纯推送侧改动只影响推送行为，
     * 因此编辑接收端 URL 不会反复重启监听端口。
     */
    fun applyOutputConfig(config: LocalServerConfig) {
        val previous = activeOutputConfig
        activeOutputConfig = config

        // 静默输出：本机不出声，音频只从接收端出。可运行时切换，不影响队列。
        outputGate?.setMuted(config.silentLocalOutput)

        val streamChanged = localServer == null ||
            previous.enabled != config.enabled ||
            previous.bindAddress != config.bindAddress ||
            previous.streamPort != config.streamPort ||
            previous.accessToken != config.accessToken

        if (streamChanged) {
            localServerStatusJob?.cancel()
            localServerStatusJob = null
            localServer?.stop()
            localServer = null

            if (config.enabled) {
                // 数据面**始终挂载**、由闸门按请求判定：exposeDataApi 是路由级开关，
                // 改它不该重启端口 —— 所以这里不能按开关决定是否挂路由。
                val server = createLocalServer(
                    config = config,
                    integration = createIntegrationRoutes(integrationService),
                    activeConfig = { activeOutputConfig },
                    resolveStreamUrl = ::resolveStreamTarget,
                )
                localServer = server
                localServerStatusJob = backendScope.launch {
                    server.status.collect { status ->
                        _localServerStatus.value = status
                        // 描述符只在**确认在跑之后**才写：start() 把绑定失败吞进
                        // status.error 而不抛异常，所以「调用过 start()」≠「服务可用」。
                        if (status.running) publishIntegrationDescriptor()
                    }
                }
                server.start()
            } else {
                integrationDescriptorWriter.clear()
                _localServerStatus.value = LocalServerStatus(
                    running = false,
                    bindAddress = config.bindAddress,
                    streamPort = config.streamPort,
                )
            }
        }

        if (config.enabled && config.pushEnabled) startAutoPush() else stopAutoPush()
    }

    /**
     * 手动推送当前曲目（`POST /api/v1/play-url`）。
     * 单曲推送会替换接收端队列，适合"随点随放"。
     */
    suspend fun pushCurrentTrack(): PushResult {
        val track = playbackController.state.value.currentTrack
            ?: return PushResult.Failed("当前没有播放中的曲目")
        return pushTrack(track).also { _lastPushResult.value = it }
    }

    /** 手动推送当前队列（`POST /api/v1/queue`），由接收端负责顺序播放。 */
    suspend fun pushQueue(): PushResult {
        val queue = playbackController.state.value.queue
        if (queue.isEmpty()) return PushResult.Failed("队列为空")
        val tracks = queue.mapNotNull { item ->
            item.mediaId.takeIf { it.isNotBlank() }?.let { mediaId ->
                PushTrack(
                    url = activeOutputConfig.streamUrlFor(mediaId, advertisedHost()),
                    title = item.title,
                    artist = item.artist,
                    durationMs = item.durationMs.takeIf { it > 0 },
                )
            }
        }
        if (tracks.isEmpty()) return PushResult.Failed("队列中没有可推送的曲目")
        val index = playbackController.state.value.currentIndex.coerceIn(0, tracks.lastIndex)
        return pusher.pushQueue(tracks, autoplay = true, startIndex = index)
            .also { _lastPushResult.value = it }
    }

    /** 传输控制转发（play / pause / stop / next / previous）。 */
    suspend fun pushTransport(action: String): PushResult =
        pusher.transport(action).also { _lastPushResult.value = it }

    /** 探测接收端是否在线（`GET /api/health`）。 */
    suspend fun probeReceiver(): PushResult =
        pusher.health().also { _lastPushResult.value = it }

    /** 清空接收端队列。 */
    suspend fun clearReceiverQueue(): PushResult =
        pusher.clearQueue().also { _lastPushResult.value = it }

    // ---- 内部 ----

    /** 广播地址：绑定 0.0.0.0 时不能把 0.0.0.0 当目标地址下发。 */
    private fun advertisedHost(): String = resolveAdvertisedHost(activeOutputConfig.bindAddress)

    /**
     * 写出端点描述符（`~/.cpplayer/integration.json`），让集成方不必手抄地址与令牌。
     *
     * 只在**服务确认在跑之后**调用 —— 否则会留下一个指向不存在服务的描述符，
     * 而集成方只能靠 `pid` 判断进程是否还活着，看到的是一个**活着但没监听**的进程，
     * 比「没有描述符」更难排查。
     */
    private fun publishIntegrationDescriptor() {
        val cfg = activeOutputConfig
        // baseUrl 不带路径：集成方要能直接拼出 /api/v1/...，不做字符串截断
        integrationDescriptorWriter.publish(cfg.baseUrl(advertisedHost()), cfg.accessToken)
    }

    private suspend fun pushTrack(track: cp.player.core.music.TrackSummary): PushResult =
        pusher.playUrl(
            PushTrack(
                url = activeOutputConfig.streamUrlFor(track.id, advertisedHost()),
                title = track.name,
                artist = track.artist,
                album = track.album,
                artworkUrl = track.coverUrl,
                durationMs = track.durationMs.takeIf { it > 0 },
            )
        )

    /**
     * 曲目变化时自动推送，并同步传输状态。
     *
     * 只在 [LocalServerConfig.enabled] 且 [LocalServerConfig.pushEnabled] 时生效。
     * 推送失败不影响本机播放（[ExternalPusher] 不抛异常）。
     */
    private fun startAutoPush() {
        if (autoPushJob?.isActive == true) return
        autoPushJob = backendScope.launch {
            var lastPushedId: String? = null
            var lastPlaying: Boolean? = null
            playbackController.state.collect { st ->
                if (!activeOutputConfig.enabled || !activeOutputConfig.pushEnabled) return@collect
                val track = st.currentTrack
                if (track != null && st.isPlaying && track.id != lastPushedId) {
                    lastPushedId = track.id
                    _lastPushResult.value = pushTrack(track)
                }
                // 只在状态真正翻转时下发，避免每帧重复请求
                val playing = st.isPlaying
                if (lastPlaying != null && lastPlaying != playing) {
                    pusher.transport(if (playing) "play" else "pause")
                }
                lastPlaying = playing
            }
        }
    }

    private fun stopAutoPush() {
        autoPushJob?.cancel()
        autoPushJob = null
    }

    /**
     * 流输出服务的目标解析：mediaId → 上游可播放地址。
     *
     * mediaId 为空时取当前曲目。音质沿用播放控制器当前等级，
     * SDK 返回的显式请求头只由本机中继转发，不下发给接收端。
     */
    private suspend fun resolveStreamTarget(mediaId: String?): StreamTarget? {
        val targetId = mediaId?.takeIf { it.isNotBlank() }
            ?: playbackController.state.value.currentTrack?.id
            ?: return null
        val level = playbackController.state.value.qualityLevel.ifBlank { "exhigh" }
        val songUrl = (unifiedSource.getSongUrl(targetId, level) as? BackendResult.Success)?.data
            ?: return null
        // Encrypted streams cannot be relayed: the receiver has no CDM session
        // and the local server must never expose ciphertext as a playable URL.
        if (songUrl.drm != null) return null
        if (songUrl.url.isBlank()) return null
        return StreamTarget(url = songUrl.url, headers = songUrl.headers.orEmpty())
    }

    // ============ Provider 管理（带状态机错误处理与自动激活） ============

    /** 已加载 Provider 列表（响应式，供 UI 列表页展示）。 */
    val providersFlow: StateFlow<List<BackendProvider>> = moduleManager.providersFlow

    /** 当前活跃 Provider 流（响应式，UI 顶部标题/登录页等用）。 */
    val activeProviderFlow: StateFlow<BackendProvider?> = providerManager.currentProviderFlow

    /** 当前活跃 Provider（便捷快照；变更请使用 [stateFlow] 或 [activeProviderFlow]）。 */
    fun activeProvider(): BackendProvider? = providerManager.currentProvider ?: state.activeProvider

    /** SDK 会话代际流（转发 [ProviderSdkSessions.changes]）：每次会话失效前进，能力判定据此识别迟到结果。 */
    val sdkSessionChanges: kotlinx.coroutines.flow.StateFlow<Long> = providerManager.sdkSessions.changes

    /** Exact capabilities of the current SDK session, without manifest UI aliases. */
    suspend fun activeSdkCapabilities(): List<String>? = providerManager.sdkSessions.current()?.capabilities()?.supported

    /** Confirm a replacement credential in a separate SDK session before making it active. */
    suspend fun verifyProviderCredential(providerId: String, credential: String): BackendResult<cp.player.sdk.AccountSession> =
        try {
            BackendResult.Success(providerManager.sdkSessions.verifyCredential(providerId, credential))
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: cp.player.sdk.ProviderException) {
            if (e.failure.category == cp.player.sdk.FailureCategory.UNSUPPORTED) BackendResult.Unsupported(e.failure.message)
            else BackendResult.Error("Provider ${e.failure.category}", cause = e)
        } catch (e: Exception) {
            BackendResult.Error("Provider credential check failed", cause = e)
        } catch (e: Throwable) {
            if (e.isNativeLinkageError()) {
                val provider = providerManager.currentProvider ?: state.activeProvider
                val mismatch = provider?.hasContractRevisionMismatch() == true
                val message = if (mismatch) {
                    "Provider native library error（${formatProviderRevisionMismatchHint(provider)}）"
                } else {
                    "Provider native library error（可能需要升级音源，请前往「插件中心 → 更新」检查并更新）"
                }
                BackendResult.Error(
                    message = message,
                    cause = e,
                    category = cp.player.sdk.FailureCategory.RUNTIME,
                    reason = if (mismatch) "contract_revision_mismatch" else null,
                    userMessage = message,
                    recoveryAction = cp.player.sdk.RecoveryAction.UPDATE_PROVIDER,
                )
            }
            else throw e
        }

    /** 主动裁剪当前 SDK 会话 Host 中的非热点读缓存，配合托盘/低内存收缩。 */
    fun trimProviderHostCaches() {
        providerManager.sdkSessions.trimHostCaches()
    }

    /** 活跃 Provider 名称（UI 标题用，无活跃时返回占位串）。 */
    fun activeProviderName(): String = providerManager.getCurrentProviderName()

    /** Provider 唯一 ID（设置持久化用，无活跃时返回 "default"）。 */
    fun activeProviderId(): String = providerManager.getCurrentProviderId()

    /**
     * 导入 zip 模块包并**自动激活**（此前无活跃 Provider 时）。
     *
     * 失败时 [lastLoadError] 会被设置；成功时 [stateFlow] 迁移到 [BackendState.Ready]
     * （此前为 [BackendState.NoProvider] 的情况）或保持 [BackendState.Ready] 不变。
     *
     * @param zipPath zip 文件绝对路径
     * @return 导入结果（[ImportResult.Activated] / [ImportResult.Loaded] / [ImportResult.Failed]）
     */
    fun importModule(zipPath: String): ImportResult {
        val details = moduleManager.importModuleDetails(zipPath)
            ?: return ImportResult.Failed(moduleManager.lastLoadError ?: "导入失败")
        val provider = details.provider
        val isUpdate = details.isUpdate
        val replacedId = details.replacedProviderId
        backendScope.launch {
            pluginRepositories.forgetInstall("provider:${provider.id}")
            replacedId?.let { pluginRepositories.forgetInstall("provider:$it") }
        }

        if (details.pendingRestart) {
            return ImportResult.PendingRestart(
                providerId = provider.id,
                providerName = provider.name,
                message = "音源正在使用中，已保存更新包，重启应用后自动生效"
            )
        }

        val active = activeProvider()
        val shouldActivate = active == null ||
            !active.isReady() ||
            (isUpdate && (active.id == provider.id || active.id == replacedId))

        return if (shouldActivate) {
            val result = switchProviderInternal(provider, save = true)
            when (result) {
                is BackendResult.Success -> ImportResult.Activated(provider, isUpdate = isUpdate, replacedProviderId = replacedId)
                is BackendResult.Error -> ImportResult.Failed(result.message)
                is BackendResult.Unsupported -> ImportResult.Failed(result.message)
            }
        } else {
            ImportResult.Loaded(provider, isUpdate = isUpdate, replacedProviderId = replacedId)
        }
    }

    /**
     * 用 zip 模块包**更新**已安装模块（包内 manifest.id 或名称与 [targetId] 一致）。
     *
     * 与 [importModule] 的差异：指定了目标模块，更新的是**活跃** Provider 时
     * 会自动重新激活新实例（旧引用已被替换，不重开的话播放会继续打到旧对象上）。
     */
    fun updateModule(zipPath: String, targetId: String): ImportResult {
        val details = moduleManager.updateModuleDetails(zipPath, targetId)
            ?: return ImportResult.Failed(moduleManager.lastLoadError ?: "更新失败")
        val provider = details.provider
        val replacedId = details.replacedProviderId
        backendScope.launch {
            pluginRepositories.forgetInstall("provider:${provider.id}")
            replacedId?.let { pluginRepositories.forgetInstall("provider:$it") }
        }

        if (details.pendingRestart) {
            return ImportResult.PendingRestart(
                providerId = provider.id,
                providerName = provider.name,
                message = "音源正在使用中，已保存更新包，重启应用后自动生效"
            )
        }

        val active = activeProvider()
        val shouldActivate = active == null ||
            !active.isReady() ||
            active.id == targetId ||
            active.id == provider.id ||
            active.id == replacedId

        return if (shouldActivate) {
            when (val result = switchProviderInternal(provider, save = true)) {
                is BackendResult.Success -> ImportResult.Activated(provider, isUpdate = true, replacedProviderId = replacedId)
                is BackendResult.Error -> ImportResult.Failed(result.message)
                is BackendResult.Unsupported -> ImportResult.Failed(result.message)
            }
        } else {
            ImportResult.Loaded(provider, isUpdate = true, replacedProviderId = replacedId)
        }
    }

    /**
     * 把已安装模块目录打包为 zip 写入 [zipPath]（导出）。失败时错误信息取自
     * [ModuleManager.lastExportError]。
     */
    fun exportModule(providerId: String, zipPath: String): BackendResult<Unit> =
        if (moduleManager.exportModule(providerId, zipPath)) BackendResult.Success(Unit)
        else BackendResult.Error(moduleManager.lastExportError ?: "导出失败: $providerId")

    /**
     * 切换活跃 Provider。
     *
     * @param provider 目标 Provider
     * @return [BackendResult.Success]/[Error]
     */
    fun switchProvider(provider: BackendProvider): BackendResult<Unit> {
        if (!provider.isReady()) return BackendResult.Error("Provider 未就绪，无法切换")
        return switchProviderInternal(provider, save = true)
    }

    /** 按 ID 切换活跃 Provider。 */
    fun switchProviderById(providerId: String): BackendResult<Unit> {
        val provider = moduleManager.getProvider(providerId)
            ?: return BackendResult.Error("未找到 Provider: $providerId")
        return switchProvider(provider)
    }

    /** 尝试激活任意一个已加载且就绪的音源（供错误恢复页重试用）。 */
    fun retryActivation(): BackendResult<Unit> {
        val current = providerManager.currentProvider
        if (current != null && current.isReady()) {
            _stateFlow.value = BackendState.Ready(current)
            return BackendResult.Success(Unit)
        }
        val candidates = moduleManager.getAvailableProviders().filter { it.isReady() }
        if (candidates.isEmpty()) {
            val all = moduleManager.getAvailableProviders()
            if (all.isEmpty()) {
                _stateFlow.value = BackendState.NoProvider
                return BackendResult.Success(Unit)
            }
            val msg = extractProviderError(all.first()) ?: "所有 Provider 都未就绪"
            _stateFlow.value = BackendState.Error(msg)
            return BackendResult.Error(msg)
        }
        val preferredId = providerManager.getLastActiveProviderId()
        val target = candidates.firstOrNull { it.id == preferredId } ?: candidates.first()
        return switchProviderInternal(target, save = true)
    }

    /**
     * 删除 Provider 模块。
     * 若删除的是当前活跃 Provider，会尝试切换到剩余的第一个；
     * 若删除后无 Provider，状态迁移到 [BackendState.NoProvider]。
     */
    fun deleteModule(providerId: String): BackendResult<Unit> {
        val deletingActive = providerId == activeProviderId()
        val ok = moduleManager.deleteModule(providerId)
        if (!ok) return BackendResult.Error("删除模块失败: $providerId")
        val remaining = moduleManager.getAvailableProviders()
        if (deletingActive || remaining.isEmpty()) {
            if (remaining.isEmpty()) {
                providerManager.switchProvider(null, context, save = true)
                _stateFlow.value = BackendState.NoProvider
            } else {
                val fallback = remaining.firstOrNull { it.isReady() } ?: remaining.first()
                val switched = switchProviderInternal(fallback, save = true)
                if (switched !is BackendResult.Success) {
                    // 被删的旧音源已被关闭，不能让 currentProvider 继续悬空指向它。
                    providerManager.switchProvider(null, context, save = false)
                    _stateFlow.value = BackendState.Error(
                        (switched as? BackendResult.Error)?.message ?: "剩余音源均未就绪",
                    )
                }
            }
        }
        return BackendResult.Success(Unit)
    }

    /** List removable non-SDK Provider API V1/V3 module folders for explicit confirmation. */
    fun findLegacyProviderModules(): List<cp.player.core.provider.LegacyProviderModule> =
        moduleManager.findLegacyProviderModules()

    /** Queue an explicitly confirmed cleanup; deletion is deferred until the target app version starts. */
    fun queueLegacyProviderCleanup(ids: Set<String>, targetVersionName: String): BackendResult<Unit> =
        if (moduleManager.queueLegacyProviderCleanup(ids, targetVersionName)) BackendResult.Success(Unit)
        else BackendResult.Error("旧版 Provider 清理未能排队；模块状态可能已变化")

    /** 所有已加载 Provider 的快照。 */
    fun getAvailableProviders(): List<BackendProvider> = moduleManager.getAvailableProviders()

    /** 检查指定 Provider 是否有已暂存、等待重启生效的更新包。 */
    fun hasPendingUpdate(providerId: String): Boolean = moduleManager.hasPendingRepositoryUpdate(providerId)

    /** 最近一次加载/导入错误（用于详细诊断）。 */
    val lastLoadError: String? get() = moduleManager.lastLoadError

    // ============ 音乐数据访问 ============
    //
    // 取数一律经 [unifiedSource]；这里不再提供 JSON 转发方法。

    // ============ 释放 ============

    /** 释放后端单例（主要供测试用）。 */
    fun reset() {
        providerManager.sdkSessions.invalidate()
        CoroutineScope(Dispatchers.Default).launch { providerManager.close() }
        runCatching { stopAutoPush() }
        runCatching { localServerStatusJob?.cancel() }
        runCatching { localServer?.stop() }
        localServer = null
        runCatching { activeProvider()?.retireSessions() }
        // Descriptors retire their sessions; the session owner drains and releases adapters.
        runCatching {
            moduleManager.getAvailableProviders().forEach { p -> runCatching { p.close() } }
        }
        // ⚠️ Android 侧注意（CODE_REVIEW K10）：这会经 PlatformPlayer.release() 释放
        // SharedMedia3Player 的**单例** ExoPlayer —— 若 MediaSessionService 仍存活，
        // 会话将脱钩、通知恒 IDLE。当前 reset() 只在测试路径触发；生产代码不要在
        // 服务存活时调用本方法（桌面无单例问题，不受此限）。
        runCatching { playbackController.release() }
        if (videoControllerLazy.isInitialized()) runCatching { videoController.release() }
        // AMLL 歌词客户端同样持有 Ktor 客户端。仅当真装配过时才关 —— 否则 reset 会反向触发
        // 它的惰性创建（平白多一个请求 + 多一个连接池）。
        if (amllClientLazy.isInitialized()) runCatching { amllClientLazy.value.close() }
        if (lrclibClientLazy.isInitialized()) runCatching { lrclibClientLazy.value.close() }
        if (aiKaraokeAlignmentLazy.isInitialized()) runCatching { aiKaraokeAlignmentLazy.value.close() }
        if (karaokeVocalEndLazy.isInitialized()) runCatching { karaokeVocalEndLazy.value.close() }
        // 歌词投放：true 时会解除渠道注册（词幕 unregister / SuperLyric 反注册 /
        // 收起超级岛与实时活动）。未装配过就不碰，避免反向触发惰性创建。
        if (lyricPusherLazy.isInitialized()) runCatching { lyricPusherLazy.value?.close() }
        // 仅在已装配时关闭下载引擎（避免 reset 反向触发惰性初始化）
        if (downloadManagerLazy.isInitialized()) {
            runCatching { downloadManager.shutdown() }
        }
        if (pluginRepositoriesLazy.isInitialized()) runCatching { pluginRepositories.close() }
        backendScope.cancel()
        _stateFlow.value = BackendState.Uninitialized
        platformSynchronized(COMPA) {
            if (INSTANCE === this) INSTANCE = null
        }
    }

    // ============ 内部 ============

    private fun switchProviderInternal(provider: BackendProvider, save: Boolean): BackendResult<Unit> {
        val previousReady = providerManager.currentProvider?.takeIf { it !== provider && it.isReady() }
        fun clearDisposedCurrentIfNeeded() {
            if (previousReady == null && providerManager.currentProvider?.isReady() == false) {
                providerManager.switchProvider(null, context, save = false)
            }
        }
        return try {
            val ok = providerManager.switchProvider(provider, context, save = save)
            if (!ok) {
                val msg = providerManager.lastSwitchError ?: extractProviderError(provider) ?: "Provider 切换失败"
                if (previousReady != null) {
                    // Ready(old) -> switchProvider 失败保持 Ready(old) 不变，避免整页跳死到 BackendErrorScreen。
                    _stateFlow.value = BackendState.Ready(previousReady)
                } else {
                    clearDisposedCurrentIfNeeded()
                    _stateFlow.value = BackendState.Error(msg)
                }
                return BackendResult.Error(msg)
            }
            if (provider.isReady()) {
                _stateFlow.value = BackendState.Ready(provider)
                BackendResult.Success(Unit)
            } else {
                val msg = extractProviderError(provider) ?: "Provider 服务启动失败"
                if (previousReady != null) {
                    providerManager.switchProvider(previousReady, context, save = false)
                    _stateFlow.value = BackendState.Ready(previousReady)
                } else {
                    clearDisposedCurrentIfNeeded()
                    _stateFlow.value = BackendState.Error(msg)
                }
                BackendResult.Error(msg)
            }
        } catch (e: Throwable) {
            val msg = "切换 Provider 失败: ${e.message}"
            if (previousReady != null) {
                _stateFlow.value = BackendState.Ready(previousReady)
            } else {
                clearDisposedCurrentIfNeeded()
                _stateFlow.value = BackendState.Error(msg)
            }
            BackendResult.Error(msg, cause = e)
        }
    }

    private fun extractProviderError(provider: BackendProvider): String? = provider.loadError

    // ============ 伴生（工厂） ============

    companion object COMPA {
        @Volatile private var INSTANCE: MusicBackend? = null

        /**
         * 初始化后端。
         *
         * 来源：平台 Application.onCreate / JVM main：
         * - Android：`context = toPlatformContext(this)`、`settings = defaultSettingsStorage()`
         * - Desktop：`context = PlatformContext()`、`settings = defaultSettingsStorage()`
         *
         * @param context 平台上下文
         * @param settings 设置存储（cookie / 最近 Provider ID 持久化）
         * @return 初始化后的 [MusicBackend] 单例
         */
        fun init(
            context: PlatformContext,
            settings: SettingsStorage,
            applicationVersionName: String? = null,
            lyricPusherFactory: (() -> cp.player.core.lyricpush.LyricPusher)? = null,
        ): MusicBackend {
            platformSynchronized(COMPA) {
                INSTANCE?.let { return it }
                val cookieStorage = ProviderCookieStorage(settings)
                val providerManager = ProviderManager(settings, cookieStorage)
                val moduleManager = ModuleManager(
                    cp.player.core.util.PlatformSupport.modulesDir(context),
                    context,
                )
                val backend = MusicBackend(
                    context = context,
                    settings = settings,
                    providerManager = providerManager,
                    moduleManager = moduleManager,
                    applicationVersionName = applicationVersionName,
                    lyricPusherFactory = lyricPusherFactory,
                )
                backend._stateFlow.value = BackendState.Initializing

                // 监听 Provider 切换，同步后端状态机
                providerManager.addOnProviderChangedListener { p ->
                    if (p != null) {
                        if (p.isReady()) {
                            backend._stateFlow.value = BackendState.Ready(p)
                        } else {
                            val msg = backend.extractProviderError(p) ?: "Provider 服务未就绪"
                            backend._stateFlow.value = BackendState.Error(msg)
                        }
                    } else if (moduleManager.getAvailableProviders().isEmpty()) {
                        backend._stateFlow.value = BackendState.NoProvider
                    }
                }

                // 多核并发并行加载：音源模块加载 与 本地媒体曲库装配/持久化输出配置读取并发执行
                runConcurrentInitTasks(
                    { moduleManager.init(providerManager, applicationVersionName) },
                    { backend.bootstrapLocalStack() },
                    { backend.activeOutputConfig = LocalServerConfigStore.read(settings) },
                )

                // 初始化完成后计算终态
                backend.stateFromInit()
                INSTANCE = backend
                backend.startPluginRepositoryChecks()
                return backend
            }
        }

        /** 当前实例（init 后可取）。 */
        val instance: MusicBackend get() = INSTANCE ?: error("MusicBackend.init() not called")
    }

    private fun stateFromInit() {
        val current = providerManager.currentProvider
        _stateFlow.value = when {
            // current 已设置且就绪 → Ready
            current != null && current.isReady() -> BackendState.Ready(current)
            // current 已设置但未就绪（如 SDK session 建立失败）→ Error（附具体原因）
            current != null && !current.isReady() ->
                BackendState.Error(extractProviderError(current) ?: "Provider 服务启动失败")
            // 有模块但未激活（init 中所有 provider 都 isReady=false，switchProvider 拒绝）
            moduleManager.getAvailableProviders().isNotEmpty() -> {
                val first = moduleManager.getAvailableProviders().first()
                BackendState.Error(extractProviderError(first) ?: "所有 Provider 都未就绪")
            }
            else -> BackendState.NoProvider
        }
    }
}

// ============ 占位实现 ============

/** 空操作本地媒体源（返回空列表 / 空流）。 */
object NoopLocalMusicSource : LocalMediaSource {
    private val emptyItems = MutableStateFlow<List<LocalMediaItem>>(emptyList())
    private val emptyScanning = MutableStateFlow(false)
    // 装配前不应该有人读写收藏 / 扫描规则；给空文件名的实例，读写都会被 runCatching 吞掉
    override val favorites: LocalFavorites = LocalFavorites("")
    override val playlists: LocalPlaylistsStore = NoopLocalPlaylistsStore
    override val scanSettings: LocalScanSettingsStore = LocalScanSettingsStore("")

    override suspend fun scan(): Flow<ScanProgress> = emptyFlow()
    override suspend fun importFolder(uri: String): Int = 0
    override fun removeItem(item: LocalMediaItem) {}
    override fun items(): StateFlow<List<LocalMediaItem>> = emptyItems
    override val isScanningFlow: StateFlow<Boolean> = emptyScanning
    override fun addExternalItems(items: List<LocalMediaItem>) {}
}
