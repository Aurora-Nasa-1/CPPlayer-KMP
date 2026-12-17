package cp.player.app

import androidx.compose.ui.input.key.KeyEvent
import cp.player.core.BackendResult
import cp.player.core.BackendState
import cp.player.core.ImportResult
import cp.player.core.MusicBackend
import cp.player.core.control.LocalServerConfig
import cp.player.core.control.LocalServerConfigStore
import cp.player.core.control.LocalServerStatus
import cp.player.core.control.OutputMode
import cp.player.core.lyricpush.LiveUpdateDisplayMode
import cp.player.core.lyricpush.LiveUpdateSecondaryMode
import cp.player.core.lyricpush.LyricContentMode
import cp.player.core.lyricpush.LyricPushConfig
import cp.player.core.lyricpush.LyricPushConfigStore
import cp.player.core.lyricpush.LyricSecondaryMode
import cp.player.core.lyricpush.OPlusLyricMode
import cp.player.core.lyricpush.XiaomiSuperIslandConfig
import cp.player.core.monitor.HealthMonitor
import cp.player.core.playback.AndroidAudioFocusConfig
import cp.player.core.playback.AndroidAudioFocusSettings
import cp.player.core.playback.AutoPlayCustomType
import cp.player.core.playback.AutoPlayMode
import cp.player.core.playback.FlickEngineSettings
import cp.player.core.playback.FlickEngineToggles
import cp.player.core.playback.PlaybackController
import cp.player.core.playback.PlaybackSessionSettings
import cp.player.core.provider.BackendProvider
import cp.player.core.provider.ProviderCookieStorage
import cp.player.core.util.SettingsStorage
import cp.player.core.util.runCatchingExceptCancellation
import cp.player.app.repository.AuthRepository
import cp.player.app.repository.LoginSessionCheck
import cp.player.app.repository.toLoginSessionCheck
import cp.player.app.repository.MusicRepository
import cp.player.app.repository.MusicRepositoryProvider
import cp.player.app.repository.SocialRepository
import cp.player.app.shortcut.ShortcutAction
import cp.player.app.shortcut.ShortcutBinding
import cp.player.app.shortcut.UNBOUND_SHORTCUT_MARKER
import cp.player.app.ui.theme.AppFontFace
import cp.player.app.ui.theme.FluidBackgroundStyle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlin.concurrent.Volatile
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import cp.player.app.presentation.SocialAvailability
import cp.player.app.presentation.SocialCapabilities
import cp.player.app.presentation.SocialFeature
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 诊断页只读视图类型（转发 [HealthMonitor] 的嵌套类型）。
 *
 * UI 一律 import 这两个别名，不直接 import `core.monitor.*`——
 * 边界规则见 docs/dev/ARCHITECTURE.md §3.2。
 */
typealias HealthLevel = HealthMonitor.HealthLevel
typealias ApiCallRecord = HealthMonitor.ApiCallRecord

/**
 * 应用顶层服务定位器。
 *
 * 唯一依赖的后端类型是 [MusicBackend]。它封装了：
 * - 状态机（[BackendState]）与自动激活
 * - Provider 管理（导入/切换/删除）
 * - 音乐数据访问（直通 + 缓存 + 健康监控）
 * - 本地音乐 / 播放引擎（占位，后续注入）
 *
 * UI 通过 [backendState] 观察瞬态；通过具体方法（如 [importModule]）执行操作，
 * 错误路径通过 [BackendResult]/[ImportResult] 类型安全返回。
 */
object AppModel {

    private val _initialized = MutableStateFlow(false)
    val initialized: StateFlow<Boolean> = _initialized.asStateFlow()

    /** AppModel 内部协程域（资料/收藏刷新等后台任务）。 */
    val modelScope = kotlinx.coroutines.CoroutineScope(
        kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default
    )

    val backend: MusicBackend get() = MusicBackend.instance

    /** 后端状态流（UI 渲染决策用——NoProvider → Setup，Ready → Main）。 */
    val backendState: StateFlow<BackendState> get() = backend.stateFlow

    private val fallbackActiveProviderFlow = MutableStateFlow<BackendProvider?>(null)

    /** 当前活跃 Provider 流（顶部标题/登录页等）。 */
    val activeProviderFlow: StateFlow<BackendProvider?>
        get() = runCatching { backend.activeProviderFlow }.getOrDefault(fallbackActiveProviderFlow)

    private val fallbackSdkSessionChanges = MutableStateFlow(0L)

    /**
     * SDK 会话代际流：每次会话失效（切换音源 / 凭据变化 / 设置变更退休）+1。
     * 社会化能力判定以它作为会话快照的一部分，频繁切换时旧会话的延迟结果不会被当成当前音源的能力。
     */
    val sdkSessionChanges: StateFlow<Long>
        get() = runCatching { backend.sdkSessionChanges }.getOrDefault(fallbackSdkSessionChanges)

    private val _socialCapabilities = MutableStateFlow(SocialCapabilities())
    internal val socialCapabilities: StateFlow<SocialCapabilities> by lazy {
        modelScope.launch {
            combine(
                activeProviderFlow, sourceGeneration, accountGeneration, sdkSessionChanges,
            ) { provider, source, account, sessionRevision ->
                SocialCapabilities(
                    provider = provider,
                    sourceGeneration = source,
                    accountGeneration = account,
                    sessionRevision = sessionRevision,
                )
            }.collectLatest { session ->
                _socialCapabilities.value = session
                if (session.provider == null) return@collectLatest
                val operations = try {
                    backend.activeSdkCapabilities()
                } catch (cancel: kotlinx.coroutines.CancellationException) {
                    // collectLatest 取消本轮时原样抛出；会话创建中途失效抛出的取消不属于本协程取消，
                    // 本协程仍活跃时按查询失败处理（会话代际前进会触发重查），不能静默死掉只剩 Loading。
                    currentCoroutineContext().ensureActive()
                    null
                } catch (error: Exception) {
                    println("SDK capability lookup failed: ${session.provider.id}@${session.provider.version}: ${error::class.simpleName}")
                    null
                }
                currentCoroutineContext().ensureActive()
                // 频繁切换时迟到的旧结果不能盖到新会话上：回写前核对四元快照仍与当前一致。
                if (activeProviderFlow.value !== session.provider ||
                    sourceGeneration.value != session.sourceGeneration ||
                    accountGeneration.value != session.accountGeneration ||
                    sdkSessionChanges.value != session.sessionRevision
                ) return@collectLatest
                _socialCapabilities.value = session.copy(operations = operations, failed = operations == null)
                refreshUnreadMessages()
            }
        }
        _socialCapabilities.asStateFlow()
    }

    internal fun socialAvailability(feature: SocialFeature): SocialAvailability =
        feature.availability(
            activeProviderFlow.value, backendState.value, socialCapabilities.value,
            sourceGeneration.value, accountGeneration.value, sdkSessionChanges.value,
        )

    /**
     * 判断当前活跃音源是否支持某项能力（[cp.player.core.provider.ProviderCapability]）。
     * 若未加载音源或音源未显式声明能力，保守返回 true；若音源声明了能力，以声明为准。
     */
    fun activeProviderSupports(capability: String): Boolean =
        activeProvider()?.isFeatureAvailable(capability) ?: true

    /**
     * 「音源代际」：每次**用户主动**切换音源成功后 +1。
     *
     * 为什么不用 [activeProviderFlow] 当刷新信号：应用启动时后端会自动恢复上次的
     * Provider（null → 实例），它也会发一次 —— 按它刷新会让每个页面的 ScreenModel
     * 在启动时白拉一遍数据。代际计数只由真正的用户动作（[switchOrReport] /
     * 导入自动激活 / 更新自动激活）驱动，`drop(1)` 之后收到的必然是「用户切了源」，
     * 页面据此作废自己的按音源缓存并重新拉取。
     */
    private val _sourceGeneration = MutableStateFlow(0)
    val sourceGeneration: StateFlow<Int> = _sourceGeneration.asStateFlow()

    private fun bumpSourceGeneration() {
        _sourceGeneration.value += 1
        clearUnreadMessages()
    }

    /**
     * 「账号代际」：当前登录账号（uid）**实际发生变化**时 +1 —— 覆盖登录 / 登出 / 多账号切换。
     *
     * 与 [sourceGeneration] 是同一种信号，只是驱动源不同：那个管「换了音源」，
     * 这个管「换了人」。绑定账号的数据（首页日推、侧栏「我的歌单」、收藏夹 …）要
     * 同时订阅两者 —— 只订 [sourceGeneration] 的话，同一个音源下换个账号，
     * 这些数据会继续显示上一个账号的内容。
     *
     * ⚠️ **启动时的那次资料恢复（null → uid）不算变化**。它是进程启动的一部分，
     * 各页面首屏本来就会用正确的 cookie 拉到正确账号的数据；再发一次信号等于让每个
     * 页面白拉一遍（与 [sourceGeneration] 刻意不用 [activeProviderFlow] 是同一个理由）。
     * 靠 [profileResolvedOnce] 把「首次恢复」与「之后真的登录了」区分开：
     * 首次恢复之后才比较 uid。
     */
    private val _accountGeneration = MutableStateFlow(0)
    val accountGeneration: StateFlow<Int> = _accountGeneration.asStateFlow()

    private fun bumpAccountGeneration() { _accountGeneration.value += 1 }

    data class PlaylistChangeEvent(
        val playlistId: Long? = null,
        val resourceId: String? = playlistId?.toString(),
    )

    /**
     * 「歌单代际」：当歌单被创建、删除、收藏、取消收藏，或内部曲目被添加/移除时递增。
     *
     * 驱动媒体库（LibraryScreenModel）、首页侧栏（HomeScreenModel）等各处歌单列表自动刷新，
     * 以及通知歌单详情页（PlaylistDetailScreenModel）感知变动。
     */
    private val _playlistGeneration = MutableStateFlow(0)
    val playlistGeneration: StateFlow<Int> = _playlistGeneration.asStateFlow()

    private val _playlistEvents = MutableSharedFlow<PlaylistChangeEvent>(extraBufferCapacity = 16)
    val playlistEvents: SharedFlow<PlaylistChangeEvent> = _playlistEvents.asSharedFlow()

    fun notifyPlaylistChanged(playlistId: Long? = null) {
        _playlistGeneration.value += 1
        _playlistEvents.tryEmit(PlaylistChangeEvent(playlistId))
    }

    fun notifyPlaylistChanged(resourceId: String) {
        _playlistGeneration.value += 1
        _playlistEvents.tryEmit(PlaylistChangeEvent(resourceId.toLongOrNull(), resourceId))
    }

    /**
     * 「专辑收藏代际」：专辑被收藏 / 取消收藏时递增。
     *
     * 与 [playlistGeneration] 是同一种信号，只是对象不同 —— **刻意不复用歌单那个**：
     * 歌单代际的订阅者（媒体库、首页侧栏、歌单详情）在收藏专辑时**没有任何数据变化**，
     * 复用会让它们白拉一遍网络；而专辑墙确实要重拉 `album/sublist`。
     *
     * 上游没有「这张专辑是否已收藏」的单条查询接口，收藏态只能靠 `album/sublist`
     * 全集本地比对 —— 所以这个信号的语义是「**收藏集合变了**」，不是「某张图变了」。
     * 参数 [albumId] 仅供需要定位单张专辑的订阅者使用，不参与去重。
     */
    private val _albumFavoriteGeneration = MutableStateFlow(0)
    val albumFavoriteGeneration: StateFlow<Int> = _albumFavoriteGeneration.asStateFlow()

    /**
     * 最近一次被收藏 / 取消收藏的专辑 id。
     *
     * 详情页用它判断「这次代际是我自己发的」—— 否则本页刚做完的乐观更新会被
     * 自己触发的刷新再拉一遍（并且可能因网络慢而闪回旧状态）。
     */
    @Volatile
    private var lastChangedAlbumId: Long? = null
    private var lastChangedAlbumResourceId: String? = null

    fun isLastChangedByResource(albumId: String?): Boolean =
        albumId != null && lastChangedAlbumResourceId == albumId

    fun notifyAlbumFavoriteResourceChanged(albumId: String) {
        lastChangedAlbumResourceId = albumId
        lastChangedAlbumId = albumId.toLongOrNull()
        _albumFavoriteGeneration.value += 1
    }

    /** 本次代际变化是否由 [albumId] 这张专辑自己发出（详情页据此跳过重拉）。 */
    fun isLastChangedBySelf(albumId: Long?): Boolean =
        albumId != null && lastChangedAlbumId == albumId

    fun notifyAlbumFavoriteChanged(albumId: Long? = null) {
        // ⚠️ 顺序不能反：`lastChangedAlbumId` 必须在代际自增**之前**写好。
        // StateFlow 的订阅者在 `value += 1` 那一句就可能被打断去读它（Dispatchers.Default
        // 上并发），先自增再赋值会出现「代际已变成新值、但 lastChangedAlbumId 还是上一张」
        // 的窗口 —— 详情页于是把自己发的那次当成别人的，白拉一遍列表。
        lastChangedAlbumId = albumId
        lastChangedAlbumResourceId = albumId?.toString()
        _albumFavoriteGeneration.value += 1
    }

    /**
     * 首次资料恢复是否已经跑完（见 [accountGeneration]）。
     * 只在 Main 之外的 IO 上写，读也只在同一条 IO 链里 —— 加 `@Volatile` 只是为了让
     * 读取方看到最新值，不做复合原子性假设。
     */
    @Volatile
    private var profileResolvedOnce = false

    /** 当前状态快照。 */
    val state: BackendState get() = backend.state

    /** 是否首次运行（无已加载 Provider）。 */
    val isFirstRun: Boolean get() = backend.getAvailableProviders().isEmpty()

    val cookieStorage: ProviderCookieStorage get() = backend.cookieStorage
    /**
     * 全局设置存储。
     *
     * ⚠️ 必须是**单例**。桌面实现构造时把整个 properties 文件读进内存、每次写入**全量回写**，
     * 所以同一个 namespace 上的两个实例会互相覆盖：后写者拿自己的陈旧快照盖掉先写者的改动。
     *
     * 原先写成 `get() = defaultSettingsStorage()` —— 每次访问都新建实例，于是
     * `cp_player_prefs` 上同时有三个写者（这里、`MusicBackend` 注入的那个、
     * `DesktopRenderTuning` 的 lazy 实例），典型症状是
     * 「改完主题 → 去渲染后端页动一下垂直同步 → 主题被回退」。
     *
     * 现在 [cp.player.core.util.defaultSettingsStorage] 自身按 (数据目录, namespace)
     * 返回共享实例，`by lazy` 只是再省掉一次目录探测。
     */
    val settings: SettingsStorage by lazy { cp.player.core.util.defaultSettingsStorage() }

    /** Application-facing repository; keep its in-memory read caches across screen opens. */
    private val musicRepositoryProvider by lazy {
        MusicRepositoryProvider { backend.unifiedSource }
    }
    val musicRepository: MusicRepository get() = musicRepositoryProvider.get()

    /**
     * 后台/最小化到托盘时主动压缩应用级内存缓存，释放非活跃列表/歌单/歌词缓存以配合低堆运行。
     */
    fun trimMemoryForBackground() {
        runCatching { playback.trimInMemoryCaches() }
        runCatching { backend.trimProviderHostCaches() }
        modelScope.launch {
            runCatching { musicRepository.trimReadCachesForLowMemory() }
        }
    }

    /**
     * 私信 / 联系人门面。
     *
     * 每次访问新建 —— 它只是统一音源之上的一层**无状态**映射包装；
     * 像歌单读缓存这样的有状态职责由 [musicRepository] 持有。
     */
    val socialRepository: SocialRepository
        get() {
            val capabilities = _socialCapabilities.value
            return SocialRepository(backend.unifiedSource) { operation ->
                val provider = capabilities.provider
                if (provider != null && operation in capabilities.operations.orEmpty()) {
                    println("SDK operation declared but unsupported: ${provider.id}@${provider.version} $operation")
                }
            }
        }

    val authRepository: AuthRepository
        get() = AuthRepository(backend.unifiedSource, activeProvider()?.defaultCountryCode)

    /**
     * 睡眠定时「播完当前曲目后暂停」的哨兵值。
     *
     * 转发 [PlaybackController.SLEEP_AFTER_TRACK]：UI（SleepTimerDialog）不直接
     * import `core.playback.PlaybackController`，经这里取（ARCHITECTURE.md §3.2）。
     */
    val sleepAfterTrack: Int get() = PlaybackController.SLEEP_AFTER_TRACK

    /** 当前活跃 Provider 唯一 ID（无活跃时返回 "default"）。 */
    fun activeProviderId(): String = runCatching { backend.activeProviderId() }.getOrDefault("default")

    /**
     * 将歌曲 ID 或已有 mediaId 规范化为 [cp.player.core.music.CPMediaId] 字符串（例如 `netease://song/12345`）。
     * 若已包含 `://`（包含本地 `local://audio/...`）则直接返回原串。
     */
    fun toMediaId(idOrMediaId: String, providerId: String? = null): String {
        val provider = providerId?.takeIf { it.isNotBlank() } ?: activeProviderId()
        return cp.player.core.music.CPMediaId.toCanonicalMediaId(idOrMediaId, providerId = provider)
    }

    /**
     * 提取用于音源 API 请求的裸资源 ID（如网易云的数字 ID）。
     * 若传入的是 `netease://song/12345`，则返回 `12345`。
     */
    fun toRawTrackId(idOrMediaId: String): String =
        cp.player.core.music.CPMediaId.toRawResourceId(idOrMediaId)

    /**
     * 将 MV ID 规范化为 `{providerId}://mv/{mvId}`，避免硬编码 `"netease"` 导致其它音源或自定义 ID 音源报错。
     */
    fun toMvMediaId(mvId: Long, providerId: String? = null, trackId: String? = null): String {
        val trackProvider = trackId?.let { cp.player.core.music.CPMediaId.parseOrNull(it)?.providerId }
            ?.takeIf { it.isNotBlank() && it != "local" }
        val provider = providerId?.takeIf { it.isNotBlank() && it != "local" }
            ?: trackProvider
            ?: activeProviderId()
        return "$provider://mv/$mvId"
    }

    /**
     * 判断曲目是否处于收藏集合 [likedIds] 中。
     * [likedIds] 仅存裸资源 ID，而 [cp.player.core.music.TrackSummary.id] 可能是完整 mediaId；
     * 本地曲目（`local://`）不参与云端收藏匹配。
     */
    fun isTrackLiked(idOrMediaId: String, likedIds: Set<String>): Boolean {
        if (idOrMediaId.isBlank() || cp.player.core.music.CPMediaId.isLocal(idOrMediaId)) return false
        val rawId = toRawTrackId(idOrMediaId)
        return rawId.isNotBlank() && rawId in likedIds
    }

    val health: HealthMonitor get() = backend.health

    /** 播放控制器（前端唯一播放入口；UI 只 collect 其 state）。 */
    val playback: PlaybackController get() = backend.playbackController

    /**
     * 一起听（房间生命周期 + 邀请闭环 + 心跳 + **指令同步**）。
     *
     * ### 为什么挂在应用级而不是页面的 ScreenModel
     * 「在房」是**跨页面**状态：用户进房后会去听歌、翻歌单，房间页早就出栈了，
     * 但心跳必须继续 —— 否则会被判定离开。挂在 ScreenModel 上会随页面销毁停掉，
     * 症状是「一离开房间页就掉线」。这里复用 [modelScope]（应用级协程域）。
     *
     * ### 心跳/指令上报的是「裸 id」而不是 mediaId
     * 房间协议里的 `songId` 是**音源内的资源 id**。把 `netease://song/123` 原样上报，
     * 对端 [cp.player.core.music.CPMediaId.parse] 解析出来的 providerId 会是它自己的，
     * 直接错位。所以这里拆出 `resourceId`，并在**音源不一致时干脆不发** ——
     * 宁可不上报，也不要往房间里塞一个别人解析不了的 id。
     *
     * ### 指令同步的接线（切歌 / 播放态 / 进度）
     * 引擎拿到 [playback] 后自己观察状态、自己应用远端指令（切歌 / seek / 暂停），
     * AppModel 只负责两件它才知道的事：mediaId ↔ 裸 songId 的互转。
     * `bareSongIdOf` 在 providerId 或 resourceType 对不上时返回 null ——
     * 引擎据此对「不属于当前音源的内容」整体静默（见引擎侧 KDoc）。
     */
    val listenTogether: cp.player.core.listentogether.ListenTogetherEngine by lazy {
        cp.player.core.listentogether.ListenTogetherEngine(
            backend = cp.player.core.listentogether.SdkListenTogetherBackend(backend.unifiedSource),
            scope = modelScope,
            myUserId = { userProfileFlow.value?.uid ?: 0L },
            heartbeatInfo = {
                val snapshot = playback.state.value
                val track = snapshot.currentTrack
                val parsed = track?.let {
                    runCatching { cp.player.core.music.CPMediaId.parse(it.id) }.getOrNull()
                }
                val current = backend.activeProviderId()
                if (parsed == null || parsed.providerId != current) {
                    null
                } else {
                    cp.player.core.listentogether.HeartbeatInfo(
                        songId = parsed.resourceId,
                        isPlaying = snapshot.isPlaying,
                        progressMs = snapshot.positionMs,
                    )
                }
            },
            playback = backend.playbackController,
            bareSongIdOf = { mediaId ->
                runCatching { cp.player.core.music.CPMediaId.parse(mediaId) }.getOrNull()
                    ?.takeIf {
                        it.providerId == backend.activeProviderId() &&
                            it.resourceType == "song"
                    }
                    ?.resourceId
            },
            mediaIdForSong = { songId -> "${backend.activeProviderId()}://song/$songId" },
        ).also { engine ->
            modelScope.launch {
                backend.unifiedSource.accountChanges.collect { engine.resetSession() }
            }
        }
    }

    val listenTogetherState: StateFlow<cp.player.core.listentogether.ListenTogetherState>
        get() = listenTogether.state

    /**
     * 单曲点击的统一门面：**一起听进行中时，点歌 = 「下一首播放」**（不打断房间
     * 正在播的歌，通过队列同步广播给所有成员）；否则执行默认动作 [defaultPlay]。
     *
     * ### 为什么拦在这里而不是改每个播放引擎调用
     * 房间里点歌的语义从「立即大家一起听这首」变成「把这首排进共享队列」——
     * 立即播放 = GOTO 广播 = 打断所有成员正在听的歌；而队列追加经队列同步
     * REPLACE 广播，轮到它时自然 GOTO。「立即播放」类入口（队列弹层跳播、
     * 播放页控制）不走这里，保持原语义。
     *
     * @param mediaId 点击曲目的 mediaId（调用方已构造好）
     * @param defaultPlay 非一起听时的默认动作（通常是 `playQueue(ids, startIndex)`）
     */
    fun playTrackClicked(mediaId: String, defaultPlay: suspend () -> Unit) {
        val lt = listenTogetherState.value
        if (lt.inRoom && listenTogether.followEnabled && _listenTogetherAddNext.value) {
            modelScope.launch {
                runCatching { playback.addNextToQueue(mediaId) }
                cp.player.app.ui.util.UiEvents.notify(strings().social.together.addedToNextToast)
            }
        } else {
            modelScope.launch { defaultPlay() }
        }
    }

    fun markInitialized() {
        _onboardingDone.value = OnboardingVersionPolicy.resolveAndMigrateOnStartup(
            storage = settings,
            currentVersionName = cp.player.app.version.AppVersion.versionName,
        )
        _initialized.value = true
        cp.player.app.widget.NowPlayingWidgetCoordinator.start()
    }

    fun retryBackendBootstrap() {
        if (backend.state is BackendState.Error) {
            val res = backend.retryActivation()
            if (res is BackendResult.Success) {
                onActiveProviderActivated(syncQuality = true)
            }
        }
        _initialized.value = true
    }

    // ============ 设置（持久化） ============

    private val KEY_THEME_MODE = "theme_mode"
    private val KEY_APP_LANGUAGE = "app_language"

    /**
     * 旧键：只存「动态取色 开 / 关」。已被 [KEY_COLOR_SOURCE] 取代，
     * 但仍保留读取，用于一次性迁移（见 [colorSource]）。
     */
    private val KEY_DYNAMIC_COLOR_LEGACY = "dynamic_color"
    private val KEY_COLOR_SOURCE = "color_source"
    private val KEY_FIXED_COLOR_PRESET = "fixed_color_preset"
    private val KEY_PALETTE_STYLE = "palette_style"
    private val KEY_PLAYER_COVER_SCOPE = "player_cover_scope"
    private val KEY_PURE_BLACK = "pure_black"
    private val KEY_FLUID_BACKGROUND = "fluid_background"
    private val KEY_FLUID_BACKGROUND_STYLE = "fluid_background_style"
    private val KEY_FLUID_BACKGROUND_FPS = "fluid_background_fps"
    private val KEY_FLUID_BACKGROUND_DARK_OVERLAY = "fluid_background_dark_overlay"
    private val KEY_FLUID_BACKGROUND_FOLLOW_PLAYER = "fluid_background_follow_player"
    private val KEY_CUSTOM_BACKGROUND_ENABLED = "custom_background_enabled"
    private val KEY_CUSTOM_BACKGROUND_SCOPE = "custom_background_scope"
    private val KEY_CUSTOM_BACKGROUND_IMAGE_LEGACY = "custom_background_image"
    private val KEY_CUSTOM_BACKGROUND_PLAYER_IMAGE = "custom_background_player_image"
    private val KEY_CUSTOM_BACKGROUND_INTERFACE_IMAGE = "custom_background_interface_image"
    private val KEY_CUSTOM_BACKGROUND_COLOR_EXTRACT = "custom_background_color_extract"
    private val KEY_CUSTOM_BACKGROUND_COLOR_EXTRACT_SCOPE = "custom_background_color_extract_scope"
    private val KEY_CUSTOM_BACKGROUND_SPLIT_TUNING = "custom_background_split_tuning"
    private val KEY_CUSTOM_BACKGROUND_DIM = "custom_background_dim"
    private val KEY_CUSTOM_BACKGROUND_BLUR = "custom_background_blur"
    private val KEY_CUSTOM_BACKGROUND_PLAYER_DIM = "custom_background_player_dim"
    private val KEY_CUSTOM_BACKGROUND_PLAYER_BLUR = "custom_background_player_blur"
    private val KEY_CUSTOM_BACKGROUND_GLASS = "custom_background_glass"
    private val KEY_DESKTOP_PLAYER_VOLUME_VISIBLE = "desktop_player_volume_visible"
    private val KEY_DESKTOP_PLAYER_EXPRESSIVE_STYLE = "desktop_player_expressive_style"
    private val KEY_PLAYBACK_QUALITY = "playback_quality"
    private val KEY_METERED_PLAYBACK_QUALITY = "playback_quality_metered"
    private val KEY_LISTEN_TOGETHER_ADD_NEXT = "listen_together_add_next"

    private val _themeMode = MutableStateFlow(themeMode())
    val themeModeFlow: StateFlow<cp.player.app.ui.theme.ThemeMode> = _themeMode.asStateFlow()

    /**
     * 应用显示语言。
     *
     * ⚠️ 切换语言**不需要重启**：`ProvideCpStrings` 把它写进 `LocalCpStrings`，
     * 而读它的 composable 会被 CompositionLocal 失效驱动重组合。
     * 真正做不到即时切换的是那些**在组合之外就把文案固化进状态**的调用点
     * （例如已经 push 进返回栈的 `StartupScreen("…")`）—— 那种地方要存取值函数 /
     * 枚举，别存现成的字符串。非组合侧需要文案时用 [strings]。
     */
    private val _appLanguage = MutableStateFlow(appLanguage())
    val appLanguageFlow: StateFlow<cp.player.app.i18n.AppLanguage> = _appLanguage.asStateFlow()

    fun appLanguage(): cp.player.app.i18n.AppLanguage =
        cp.player.app.i18n.AppLanguage.ofStorageKey(settings.getString(KEY_APP_LANGUAGE))

    fun setAppLanguage(language: cp.player.app.i18n.AppLanguage) {
        settings.putString(KEY_APP_LANGUAGE, language.storageKey)
        _appLanguage.value = language
    }

    /**
     * **非组合上下文**取文案的唯一入口。
     *
     * 用于 `UiEvents.notify(...)`、MediaSession / 通知文案这类「没有 Composable 作用域、
     * 但必须给用户看一句人话」的地方。每次调用现解析，成本只是一个属性读取，
     * 没必要缓存 —— 缓存反而会在切换语言后返回旧语言的文案。
     */
    fun strings(): cp.player.app.i18n.CpStrings = cp.player.app.i18n.CpStrings.of(appLanguage())

    private val _colorSource = MutableStateFlow(colorSource())
    val colorSourceFlow: StateFlow<cp.player.app.ui.theme.ColorSource> = _colorSource.asStateFlow()

    private val _fixedColorPresetId = MutableStateFlow(fixedColorPresetId())
    val fixedColorPresetIdFlow: StateFlow<String> = _fixedColorPresetId.asStateFlow()

    /**
     * 封面色允许出现在哪些播放器界面。与 [colorSourceFlow] 正交：全局主题仍由后者决定。
     * 默认 FULL —— 大播放器流体背景照旧跟随封面，迷你播放器不吃封面色。
     */
    private val _playerCoverScope = MutableStateFlow(
        cp.player.app.ui.theme.PlayerCoverScope.fromPreference(settings.getString(KEY_PLAYER_COVER_SCOPE)),
    )
    val playerCoverScopeFlow: StateFlow<cp.player.app.ui.theme.PlayerCoverScope> =
        _playerCoverScope.asStateFlow()

    /**
     * 当前封面的种子色。null = 未取到（无封面 / 取色中 / 取色失败），
     * 主题会回退到固定种子色 —— 取色失败绝不该影响可用性。
     */
    private val _coverSeed = MutableStateFlow<androidx.compose.ui.graphics.Color?>(null)
    val coverSeedFlow: StateFlow<androidx.compose.ui.graphics.Color?> = _coverSeed.asStateFlow()

    /**
     * 当前播放曲目封面的 Apple Music 风格流体色盘（4 色，底色在末位）。
     * 是否用于大播放器由 [playerCoverScopeFlow] 决定（默认 FULL，与历史行为一致）；
     * 全局主题是否跟随封面是另一回事，见 [colorSourceFlow]。
     */
    private val _currentCoverFluidPalette = MutableStateFlow<List<androidx.compose.ui.graphics.Color>?>(null)
    val currentCoverFluidPalette: StateFlow<List<androidx.compose.ui.graphics.Color>?> =
        _currentCoverFluidPalette.asStateFlow()

    /**
     * 系统壁纸的种子色，用于「跟随封面」但**当前没有曲目封面**时的回退。
     *
     * 与 [coverSeedFlow] 分开而不是合并成一个流，是因为两者的**生命周期完全不同**：
     * 封面每首歌都变，壁纸一个进程只解一次。混在一起会让「壁纸没变」也触发主题重算。
     *
     * Android 恒为 null —— 那边的壁纸色由 Monet 直接给整套方案，不走「种子色」这条路。
     */
    private val _wallpaperSeed = MutableStateFlow<androidx.compose.ui.graphics.Color?>(null)
    val wallpaperSeedFlow: StateFlow<androidx.compose.ui.graphics.Color?> =
        _wallpaperSeed.asStateFlow()

    private val _pureBlack = MutableStateFlow(pureBlack())
    val pureBlackFlow: StateFlow<Boolean> = _pureBlack.asStateFlow()

    fun themeMode(): cp.player.app.ui.theme.ThemeMode =
        runCatching { cp.player.app.ui.theme.ThemeMode.valueOf(settings.getString(KEY_THEME_MODE) ?: "SYSTEM") }
            .getOrDefault(cp.player.app.ui.theme.ThemeMode.SYSTEM)

    fun setThemeMode(mode: cp.player.app.ui.theme.ThemeMode) {
        settings.putString(KEY_THEME_MODE, mode.name)
        _themeMode.value = mode
    }

    /**
     * 取色来源。
     *
     * **默认 FIXED 而不是 PLATFORM**：升级前 `dynamic_color` 默认关（等价于现在的
     * FIXED），若默认改成 PLATFORM，老用户一升级观感就整体变掉。保持「默认不变、
     * 用户显式开启」。
     *
     * 迁移：老键 `dynamic_color == true` ⇒ 认为用户本来就选了「跟随系统」。
     */
    fun colorSource(): cp.player.app.ui.theme.ColorSource {
        settings.getString(KEY_COLOR_SOURCE)?.let { raw ->
            runCatching { cp.player.app.ui.theme.ColorSource.valueOf(raw) }.getOrNull()
                ?.let { return it }
        }
        val legacyDynamic =
            settings.getString(KEY_DYNAMIC_COLOR_LEGACY)?.toBooleanStrictOrNull() ?: false
        return if (legacyDynamic) cp.player.app.ui.theme.ColorSource.PLATFORM
        else cp.player.app.ui.theme.ColorSource.FIXED
    }

    fun setColorSource(source: cp.player.app.ui.theme.ColorSource) {
        settings.putString(KEY_COLOR_SOURCE, source.name)
        _colorSource.value = source
    }

    fun fixedColorPresetId(): String =
        cp.player.app.ui.theme.findFixedThemeColorPreset(settings.getString(KEY_FIXED_COLOR_PRESET)).id

    fun setFixedColorPresetId(id: String) {
        val normalized = cp.player.app.ui.theme.findFixedThemeColorPreset(id).id
        settings.putString(KEY_FIXED_COLOR_PRESET, normalized)
        _fixedColorPresetId.value = normalized
    }

    private val _paletteStyle = MutableStateFlow(paletteStyle())
    val paletteStyleFlow: StateFlow<cp.player.app.ui.theme.CpPaletteStyle> = _paletteStyle.asStateFlow()

    /**
     * 调色风格（参考 PixelPlayerOSS 的 `AlbumArtPaletteStyle`）。
     * 默认 [cp.player.app.ui.theme.CpPaletteStyle.TONAL_SPOT] —— 不选的人与改动前一致；
     * 只影响 materialkolor 生成的方案，平台 Monet 不吃此设置。
     */
    fun paletteStyle(): cp.player.app.ui.theme.CpPaletteStyle =
        runCatching {
            cp.player.app.ui.theme.CpPaletteStyle.valueOf(settings.getString(KEY_PALETTE_STYLE) ?: "")
        }.getOrDefault(cp.player.app.ui.theme.CpPaletteStyle.TONAL_SPOT)

    fun setPaletteStyle(style: cp.player.app.ui.theme.CpPaletteStyle) {
        settings.putString(KEY_PALETTE_STYLE, style.name)
        _paletteStyle.value = style
    }

    fun playerCoverScope(): cp.player.app.ui.theme.PlayerCoverScope =
        cp.player.app.ui.theme.PlayerCoverScope.fromPreference(settings.getString(KEY_PLAYER_COVER_SCOPE))

    fun setPlayerCoverScope(scope: cp.player.app.ui.theme.PlayerCoverScope) {
        settings.putString(KEY_PLAYER_COVER_SCOPE, scope.name)
        _playerCoverScope.value = scope
    }

    fun pureBlack(): Boolean = settings.getString(KEY_PURE_BLACK)?.toBooleanStrictOrNull() ?: false
    fun setPureBlack(enabled: Boolean) {
        settings.putString(KEY_PURE_BLACK, enabled.toString())
        _pureBlack.value = enabled
    }

    // ============ 播放页流体背景（持久化） ============

    private val _fluidBackground = MutableStateFlow(fluidBackground())

    /**
     * 播放页是否使用流体背景（仿 Apple Music 的流动网格渐变）。
     *
     * **默认开**：这是播放页的主视觉，默认关掉等于「做了个没人看得见的功能」。
     * Compose 的 `MeshGradientPainter` 在所有目标平台都能绘制，不需要用户为平台差异操心。
     *
     * 关掉的意义只有一条：**背景在屏期间持续出帧**（见 `cpFluidBackground` 的 KDoc），
     * 低端机 / 想省电的用户需要一个开关。所以这里存的是用户偏好，不是能力探测 ——
     * 「这个平台跑不跑得动」不该在设置层猜。
     */
    val fluidBackgroundFlow: StateFlow<Boolean> = _fluidBackground.asStateFlow()

    fun fluidBackground(): Boolean =
        settings.getString(KEY_FLUID_BACKGROUND)?.toBooleanStrictOrNull() ?: true

    fun setFluidBackground(enabled: Boolean) {
        settings.putString(KEY_FLUID_BACKGROUND, enabled.toString())
        _fluidBackground.value = enabled
    }

    private val _fluidBackgroundStyle = MutableStateFlow(
        FluidBackgroundStyle.fromPreference(settings.getString(KEY_FLUID_BACKGROUND_STYLE)),
    )
    val fluidBackgroundStyleFlow = _fluidBackgroundStyle.asStateFlow()

    fun setFluidBackgroundStyle(style: FluidBackgroundStyle) {
        settings.putString(KEY_FLUID_BACKGROUND_STYLE, style.preference)
        _fluidBackgroundStyle.value = style
    }

    private val _fluidBackgroundDarkOverlay = MutableStateFlow(
        settings.getString(KEY_FLUID_BACKGROUND_DARK_OVERLAY)?.toBooleanStrictOrNull() ?: true,
    )
    val fluidBackgroundDarkOverlayFlow = _fluidBackgroundDarkOverlay.asStateFlow()

    fun setFluidBackgroundDarkOverlay(enabled: Boolean) {
        settings.putString(KEY_FLUID_BACKGROUND_DARK_OVERLAY, enabled.toString())
        _fluidBackgroundDarkOverlay.value = enabled
    }

    /**
     * 流体背景是否跟随播放器取色（封面色盘 / 播放器取色范围）。
     *
     * 默认 `true` = 历史行为。关闭后流体背景**不再吃封面色**：
     * 若已开启「背景图取色（播放器）」，改用背景图提取的流体色板；否则回退主题色板。
     * 该开关只管**流体背景**这一层，播放器控件与封面外晕仍由 [playerCoverScopeFlow] 决定 ——
     * 这样用户可以「只让背景不跟封面」，而不必把整个播放器的取色一起关掉。
     */
    private val _fluidBackgroundFollowPlayer = MutableStateFlow(fluidBackgroundFollowPlayer())

    val fluidBackgroundFollowPlayerFlow: StateFlow<Boolean> = _fluidBackgroundFollowPlayer.asStateFlow()

    fun fluidBackgroundFollowPlayer(): Boolean =
        settings.getString(KEY_FLUID_BACKGROUND_FOLLOW_PLAYER)?.toBooleanStrictOrNull() ?: true

    fun setFluidBackgroundFollowPlayer(enabled: Boolean) {
        settings.putString(KEY_FLUID_BACKGROUND_FOLLOW_PLAYER, enabled.toString())
        _fluidBackgroundFollowPlayer.value = enabled
    }

    private val _desktopPlayerVolumeVisible = MutableStateFlow(
        settings.getString(KEY_DESKTOP_PLAYER_VOLUME_VISIBLE)?.toBooleanStrictOrNull() ?: true,
    )
    val desktopPlayerVolumeVisibleFlow = _desktopPlayerVolumeVisible.asStateFlow()

    fun setDesktopPlayerVolumeVisible(visible: Boolean) {
        settings.putString(KEY_DESKTOP_PLAYER_VOLUME_VISIBLE, visible.toString())
        _desktopPlayerVolumeVisible.value = visible
    }

    private val _desktopPlayerExpressiveStyle = MutableStateFlow(
        settings.getString(KEY_DESKTOP_PLAYER_EXPRESSIVE_STYLE)?.toBooleanStrictOrNull() ?: true,
    )
    val desktopPlayerExpressiveStyleFlow = _desktopPlayerExpressiveStyle.asStateFlow()

    fun setDesktopPlayerExpressiveStyle(expressive: Boolean) {
        settings.putString(KEY_DESKTOP_PLAYER_EXPRESSIVE_STYLE, expressive.toString())
        _desktopPlayerExpressiveStyle.value = expressive
    }

    private val _fluidBackgroundFps = MutableStateFlow(fluidBackgroundFps())
    val fluidBackgroundFpsFlow: StateFlow<Int> = _fluidBackgroundFps.asStateFlow()

    fun fluidBackgroundFps(): Int =
        settings.getString(KEY_FLUID_BACKGROUND_FPS)?.toIntOrNull()
            ?.let(::normalizeFluidBackgroundFps) ?: 30

    fun setFluidBackgroundFps(fps: Int) {
        val normalized = normalizeFluidBackgroundFps(fps)
        settings.putString(KEY_FLUID_BACKGROUND_FPS, normalized.toString())
        _fluidBackgroundFps.value = normalized
    }

    private fun normalizeFluidBackgroundFps(fps: Int): Int =
        when (fps) {
            15, 30, 60 -> fps
            else -> 30
        }

    // ============ 自定义播放器 / 界面背景图片（持久化） ============

    private val _customBackgroundEnabled = MutableStateFlow(customBackgroundEnabled())
    val customBackgroundEnabledFlow: StateFlow<Boolean> = _customBackgroundEnabled.asStateFlow()

    fun customBackgroundEnabled(): Boolean =
        settings.getString(KEY_CUSTOM_BACKGROUND_ENABLED)?.toBooleanStrictOrNull() ?: false

    fun setCustomBackgroundEnabled(enabled: Boolean) {
        settings.putString(KEY_CUSTOM_BACKGROUND_ENABLED, enabled.toString())
        _customBackgroundEnabled.value = enabled
        if (enabled && _customBackgroundScope.value == cp.player.app.ui.theme.CustomBackgroundScope.OFF) {
            setCustomBackgroundScope(cp.player.app.ui.theme.CustomBackgroundScope.DEFAULT)
        }
    }

    private val _customBackgroundScope = MutableStateFlow(customBackgroundScope())
    val customBackgroundScopeFlow: StateFlow<cp.player.app.ui.theme.CustomBackgroundScope> =
        _customBackgroundScope.asStateFlow()

    fun customBackgroundScope(): cp.player.app.ui.theme.CustomBackgroundScope =
        cp.player.app.ui.theme.CustomBackgroundScope.fromPreference(
            settings.getString(KEY_CUSTOM_BACKGROUND_SCOPE),
        )

    fun setCustomBackgroundScope(scope: cp.player.app.ui.theme.CustomBackgroundScope) {
        settings.putString(KEY_CUSTOM_BACKGROUND_SCOPE, scope.name)
        _customBackgroundScope.value = scope
    }

    private val _customBackgroundPlayerImagePath = MutableStateFlow(customBackgroundPlayerImagePath())
    val customBackgroundPlayerImagePathFlow: StateFlow<String?> = _customBackgroundPlayerImagePath.asStateFlow()

    private val _customBackgroundInterfaceImagePath = MutableStateFlow(customBackgroundInterfaceImagePath())
    val customBackgroundInterfaceImagePathFlow: StateFlow<String?> = _customBackgroundInterfaceImagePath.asStateFlow()

    private fun migrateLegacyCustomBackgroundImageIfNeeded() {
        val legacy = settings.getString(KEY_CUSTOM_BACKGROUND_IMAGE_LEGACY)?.takeIf { it.isNotBlank() }
        if (legacy != null) {
            if (!settings.contains(KEY_CUSTOM_BACKGROUND_PLAYER_IMAGE)) {
                settings.putString(KEY_CUSTOM_BACKGROUND_PLAYER_IMAGE, legacy)
            }
            if (!settings.contains(KEY_CUSTOM_BACKGROUND_INTERFACE_IMAGE)) {
                settings.putString(KEY_CUSTOM_BACKGROUND_INTERFACE_IMAGE, legacy)
            }
        }
        if (settings.contains(KEY_CUSTOM_BACKGROUND_IMAGE_LEGACY)) {
            settings.remove(KEY_CUSTOM_BACKGROUND_IMAGE_LEGACY)
        }
    }

    fun customBackgroundPlayerImagePath(): String? {
        migrateLegacyCustomBackgroundImageIfNeeded()
        return settings.getString(KEY_CUSTOM_BACKGROUND_PLAYER_IMAGE)?.takeIf { it.isNotBlank() }
    }

    fun setCustomBackgroundPlayerImagePath(path: String?) {
        val normalized = path?.trim()?.takeIf { it.isNotBlank() }
        val previous = _customBackgroundPlayerImagePath.value
        if (normalized == null) {
            settings.remove(KEY_CUSTOM_BACKGROUND_PLAYER_IMAGE)
        } else {
            settings.putString(KEY_CUSTOM_BACKGROUND_PLAYER_IMAGE, normalized)
        }
        _customBackgroundPlayerImagePath.value = normalized
        if (previous != null && previous != normalized && previous != _customBackgroundInterfaceImagePath.value) {
            cp.player.app.platform.deleteManagedCustomBackgroundFile(previous)
        }
    }

    fun customBackgroundInterfaceImagePath(): String? {
        migrateLegacyCustomBackgroundImageIfNeeded()
        return settings.getString(KEY_CUSTOM_BACKGROUND_INTERFACE_IMAGE)?.takeIf { it.isNotBlank() }
    }

    fun setCustomBackgroundInterfaceImagePath(path: String?) {
        val normalized = path?.trim()?.takeIf { it.isNotBlank() }
        val previous = _customBackgroundInterfaceImagePath.value
        if (normalized == null) {
            settings.remove(KEY_CUSTOM_BACKGROUND_INTERFACE_IMAGE)
        } else {
            settings.putString(KEY_CUSTOM_BACKGROUND_INTERFACE_IMAGE, normalized)
        }
        _customBackgroundInterfaceImagePath.value = normalized
        if (previous != null && previous != normalized && previous != _customBackgroundPlayerImagePath.value) {
            cp.player.app.platform.deleteManagedCustomBackgroundFile(previous)
        }
    }

    private val _customBackgroundColorExtractScope = MutableStateFlow(customBackgroundColorExtractScope())
    val customBackgroundColorExtractScopeFlow: StateFlow<cp.player.app.ui.theme.CustomBackgroundScope> =
        _customBackgroundColorExtractScope.asStateFlow()

    private val _customBackgroundColorExtract = MutableStateFlow(
        _customBackgroundColorExtractScope.value != cp.player.app.ui.theme.CustomBackgroundScope.OFF,
    )
    val customBackgroundColorExtractFlow: StateFlow<Boolean> = _customBackgroundColorExtract.asStateFlow()

    fun customBackgroundColorExtractScope(): cp.player.app.ui.theme.CustomBackgroundScope {
        settings.getString(KEY_CUSTOM_BACKGROUND_COLOR_EXTRACT_SCOPE)?.let { raw ->
            return cp.player.app.ui.theme.CustomBackgroundScope.fromPreference(raw)
        }
        val legacyEnabled = settings.getString(KEY_CUSTOM_BACKGROUND_COLOR_EXTRACT)?.toBooleanStrictOrNull() ?: false
        return if (legacyEnabled) {
            cp.player.app.ui.theme.CustomBackgroundScope.BOTH
        } else {
            cp.player.app.ui.theme.CustomBackgroundScope.OFF
        }
    }

    fun setCustomBackgroundColorExtractScope(scope: cp.player.app.ui.theme.CustomBackgroundScope) {
        settings.putString(KEY_CUSTOM_BACKGROUND_COLOR_EXTRACT_SCOPE, scope.name)
        settings.putString(
            KEY_CUSTOM_BACKGROUND_COLOR_EXTRACT,
            (scope != cp.player.app.ui.theme.CustomBackgroundScope.OFF).toString(),
        )
        _customBackgroundColorExtractScope.value = scope
        _customBackgroundColorExtract.value = scope != cp.player.app.ui.theme.CustomBackgroundScope.OFF
    }

    fun customBackgroundColorExtract(): Boolean =
        _customBackgroundColorExtractScope.value != cp.player.app.ui.theme.CustomBackgroundScope.OFF

    fun setCustomBackgroundColorExtract(enabled: Boolean) {
        setCustomBackgroundColorExtractScope(
            if (enabled) cp.player.app.ui.theme.CustomBackgroundScope.BOTH
            else cp.player.app.ui.theme.CustomBackgroundScope.OFF,
        )
    }

    private val _customBackgroundSplitTuning = MutableStateFlow(customBackgroundSplitTuning())
    val customBackgroundSplitTuningFlow: StateFlow<Boolean> = _customBackgroundSplitTuning.asStateFlow()

    fun customBackgroundSplitTuning(): Boolean =
        settings.getString(KEY_CUSTOM_BACKGROUND_SPLIT_TUNING)?.toBooleanStrictOrNull() ?: false

    fun setCustomBackgroundSplitTuning(enabled: Boolean) {
        if (enabled && !settings.contains(KEY_CUSTOM_BACKGROUND_PLAYER_DIM)) {
            setCustomBackgroundPlayerDim(_customBackgroundDim.value)
        }
        if (enabled && !settings.contains(KEY_CUSTOM_BACKGROUND_PLAYER_BLUR)) {
            setCustomBackgroundPlayerBlur(_customBackgroundBlur.value)
        }
        settings.putString(KEY_CUSTOM_BACKGROUND_SPLIT_TUNING, enabled.toString())
        _customBackgroundSplitTuning.value = enabled
    }

    private val _customBackgroundInterfaceSeed = MutableStateFlow<androidx.compose.ui.graphics.Color?>(null)
    val customBackgroundInterfaceSeedFlow: StateFlow<androidx.compose.ui.graphics.Color?> =
        _customBackgroundInterfaceSeed.asStateFlow()

    private val _customBackgroundPlayerSeed = MutableStateFlow<androidx.compose.ui.graphics.Color?>(null)
    val customBackgroundPlayerSeedFlow: StateFlow<androidx.compose.ui.graphics.Color?> =
        _customBackgroundPlayerSeed.asStateFlow()

    private val _customBackgroundPlayerColorSourcePath = MutableStateFlow<String?>(null)

    /**
     * 「背景图取色（播放器）」实际取样用的图片路径；`null` = 当前没有生效的背景图取色。
     *
     * 与 [customBackgroundPlayerSeedFlow] 同一套「播放器图优先、其次界面图」的解析结果，
     * 供流体背景在「不跟随播放器」时提取 4 色流体色盘（种子色只有一个色相，撑不起色团）。
     */
    val customBackgroundPlayerColorSourcePathFlow: StateFlow<String?> =
        _customBackgroundPlayerColorSourcePath.asStateFlow()

    private val _customBackgroundDim = MutableStateFlow(customBackgroundDim())
    val customBackgroundDimFlow: StateFlow<Float> = _customBackgroundDim.asStateFlow()

    fun customBackgroundDim(): Float =
        (settings.getString(KEY_CUSTOM_BACKGROUND_DIM)?.toFloatOrNull()
            ?: cp.player.app.ui.theme.CustomBackgroundScope.DEFAULT_DIM)
            .coerceIn(0f, 1f)

    /** 拖动滑杆时仅更新内存态实现实时预览，松手后再落盘。 */
    fun previewCustomBackgroundDim(dim: Float) {
        _customBackgroundDim.value = dim.coerceIn(0f, 1f)
    }

    fun setCustomBackgroundDim(dim: Float) {
        val clamped = dim.coerceIn(0f, 1f)
        settings.putString(KEY_CUSTOM_BACKGROUND_DIM, clamped.toString())
        _customBackgroundDim.value = clamped
    }

    private val _customBackgroundBlur = MutableStateFlow(customBackgroundBlur())
    val customBackgroundBlurFlow: StateFlow<Float> = _customBackgroundBlur.asStateFlow()

    fun customBackgroundBlur(): Float =
        (settings.getString(KEY_CUSTOM_BACKGROUND_BLUR)?.toFloatOrNull()
            ?: cp.player.app.ui.theme.CustomBackgroundScope.DEFAULT_BLUR)
            .coerceIn(0f, 1f)

    /** 拖动滑杆时仅更新内存态实现实时预览，松手后再落盘。 */
    fun previewCustomBackgroundBlur(blur: Float) {
        _customBackgroundBlur.value = blur.coerceIn(0f, 1f)
    }

    fun setCustomBackgroundBlur(blur: Float) {
        val clamped = blur.coerceIn(0f, 1f)
        settings.putString(KEY_CUSTOM_BACKGROUND_BLUR, clamped.toString())
        _customBackgroundBlur.value = clamped
    }

    private val _customBackgroundPlayerDim = MutableStateFlow(customBackgroundPlayerDim())
    val customBackgroundPlayerDimFlow: StateFlow<Float> = _customBackgroundPlayerDim.asStateFlow()

    fun customBackgroundPlayerDim(): Float =
        (settings.getString(KEY_CUSTOM_BACKGROUND_PLAYER_DIM)?.toFloatOrNull()
            ?: customBackgroundDim())
            .coerceIn(0f, 1f)

    fun previewCustomBackgroundPlayerDim(dim: Float) {
        _customBackgroundPlayerDim.value = dim.coerceIn(0f, 1f)
    }

    fun setCustomBackgroundPlayerDim(dim: Float) {
        val clamped = dim.coerceIn(0f, 1f)
        settings.putString(KEY_CUSTOM_BACKGROUND_PLAYER_DIM, clamped.toString())
        _customBackgroundPlayerDim.value = clamped
    }

    private val _customBackgroundPlayerBlur = MutableStateFlow(customBackgroundPlayerBlur())
    val customBackgroundPlayerBlurFlow: StateFlow<Float> = _customBackgroundPlayerBlur.asStateFlow()

    fun customBackgroundPlayerBlur(): Float =
        (settings.getString(KEY_CUSTOM_BACKGROUND_PLAYER_BLUR)?.toFloatOrNull()
            ?: customBackgroundBlur())
            .coerceIn(0f, 1f)

    fun previewCustomBackgroundPlayerBlur(blur: Float) {
        _customBackgroundPlayerBlur.value = blur.coerceIn(0f, 1f)
    }

    fun setCustomBackgroundPlayerBlur(blur: Float) {
        val clamped = blur.coerceIn(0f, 1f)
        settings.putString(KEY_CUSTOM_BACKGROUND_PLAYER_BLUR, clamped.toString())
        _customBackgroundPlayerBlur.value = clamped
    }

    private val _customBackgroundGlass = MutableStateFlow(customBackgroundGlass())
    val customBackgroundGlassFlow: StateFlow<Boolean> = _customBackgroundGlass.asStateFlow()

    fun customBackgroundGlass(): Boolean =
        settings.getString(KEY_CUSTOM_BACKGROUND_GLASS)?.toBooleanStrictOrNull() ?: true

    fun setCustomBackgroundGlass(enabled: Boolean) {
        settings.putString(KEY_CUSTOM_BACKGROUND_GLASS, enabled.toString())
        _customBackgroundGlass.value = enabled
    }

    // ============ 保留上次播放（持久化） ============

    private val _keepLastPlayback = MutableStateFlow(keepLastPlayback())

    /**
     * 启动时是否恢复上次的播放队列与进度（默认开，见
     * [PlaybackSessionSettings.DEFAULT_KEEP_LAST_PLAYBACK]）。
     *
     * 开关只在这里读写；**快照的落盘与恢复在播放内核**（`PlaybackControllerImpl`）。
     * 两者共用同一份 [SettingsStorage]（`defaultSettingsStorage()` 的共享实例）与
     * 同一组键常量，所以设置页一改、内核下一次落盘就按新值走，无需任何通知。
     */
    val keepLastPlaybackFlow: StateFlow<Boolean> = _keepLastPlayback.asStateFlow()

    fun keepLastPlayback(): Boolean =
        settings.getString(PlaybackSessionSettings.KEY_KEEP_LAST_PLAYBACK)?.toBooleanStrictOrNull()
            ?: PlaybackSessionSettings.DEFAULT_KEEP_LAST_PLAYBACK

    fun setKeepLastPlayback(enabled: Boolean) {
        settings.putString(PlaybackSessionSettings.KEY_KEEP_LAST_PLAYBACK, enabled.toString())
        // 关掉时立刻清掉已有快照：否则「关掉 → 再打开」之间旧队列一直躺在盘上，
        // 重新打开会恢复到一份早已过期的会话（期间可能换了音源 / 删了歌单）。
        if (!enabled) {
            settings.remove(PlaybackSessionSettings.KEY_LAST_SESSION)
            if (autoPlayMode() == AutoPlayMode.CONTINUE) {
                setAutoPlayMode(AutoPlayMode.OFF)
            }
        }
        _keepLastPlayback.value = enabled
    }

    // ============ 打开软件自动播放（持久化） ============

    private val _autoPlayMode = MutableStateFlow(autoPlayMode())

    /**
     * 打开软件自动播放模式流（关闭 / 继续上次播放 / 每日推荐 / 指定歌单或歌曲）。
     */
    val autoPlayModeFlow: StateFlow<AutoPlayMode> = _autoPlayMode.asStateFlow()

    fun autoPlayMode(): AutoPlayMode =
        PlaybackSessionSettings.autoPlayMode(settings)

    fun setAutoPlayMode(mode: AutoPlayMode) {
        settings.putString(PlaybackSessionSettings.KEY_AUTO_PLAY_MODE, mode.storageKey)
        // 设为「继续上次播放」时，必须保证「保留上次播放」也是开着的，否则无法恢复快照
        if (mode == AutoPlayMode.CONTINUE && !keepLastPlayback()) {
            setKeepLastPlayback(true)
        }
        _autoPlayMode.value = mode
    }

    private val _autoPlayCustomType = MutableStateFlow(autoPlayCustomType())
    val autoPlayCustomTypeFlow: StateFlow<AutoPlayCustomType> = _autoPlayCustomType.asStateFlow()

    fun autoPlayCustomType(): AutoPlayCustomType =
        PlaybackSessionSettings.autoPlayCustomType(settings)

    private val _autoPlayCustomId = MutableStateFlow(autoPlayCustomId())
    val autoPlayCustomIdFlow: StateFlow<String> = _autoPlayCustomId.asStateFlow()

    fun autoPlayCustomId(): String =
        PlaybackSessionSettings.autoPlayCustomId(settings)

    private val _autoPlayCustomTitle = MutableStateFlow(autoPlayCustomTitle())
    val autoPlayCustomTitleFlow: StateFlow<String> = _autoPlayCustomTitle.asStateFlow()

    fun autoPlayCustomTitle(): String =
        PlaybackSessionSettings.autoPlayCustomTitle(settings)

    fun setAutoPlayCustomTarget(type: AutoPlayCustomType, id: String, title: String) {
        settings.putString(PlaybackSessionSettings.KEY_AUTO_PLAY_CUSTOM_TYPE, type.storageKey)
        settings.putString(PlaybackSessionSettings.KEY_AUTO_PLAY_CUSTOM_ID, id)
        settings.putString(PlaybackSessionSettings.KEY_AUTO_PLAY_CUSTOM_TITLE, title)
        _autoPlayCustomType.value = type
        _autoPlayCustomId.value = id
        _autoPlayCustomTitle.value = title
    }

    fun clearAutoPlayCustomTarget() {
        settings.remove(PlaybackSessionSettings.KEY_AUTO_PLAY_CUSTOM_ID)
        settings.remove(PlaybackSessionSettings.KEY_AUTO_PLAY_CUSTOM_TITLE)
        _autoPlayCustomId.value = ""
        _autoPlayCustomTitle.value = ""
    }

    // ============ 启动时自动播放执行逻辑 ============

    @Volatile
    private var startupAutoPlayExecuted = false

    /**
     * 进入主界面且后端就绪时触发一次启动自动播放。
     * 单个进程生命周期内只触发一次。
     */
    fun triggerStartupAutoPlay() {
        if (startupAutoPlayExecuted) return
        startupAutoPlayExecuted = true
        modelScope.launch {
            performStartupAutoPlay()
        }
    }

    private suspend fun performStartupAutoPlay() {
        val mode = autoPlayMode()
        if (mode == AutoPlayMode.OFF) return

        when (mode) {
            AutoPlayMode.OFF -> return

            AutoPlayMode.CONTINUE -> {
                if (playback.state.value.isPlaying) return
                // 若队列恢复尚未完成，等待最多 3 秒让上次会话装载进来
                if (playback.state.value.queue.isEmpty()) {
                    withTimeoutOrNull(3_000L) {
                        playback.state.first { it.queue.isNotEmpty() }
                    }
                }
                if (!playback.state.value.isPlaying && playback.state.value.queue.isNotEmpty()) {
                    playback.togglePlayPause()
                }
            }

            AutoPlayMode.DAILY -> {
                if (playback.state.value.isPlaying) return
                val dailyResult = runCatchingExceptCancellation {
                    musicRepository.getRecommendedSongs()
                }.getOrNull()
                if (playback.state.value.isPlaying) return
                val tracks = (dailyResult as? BackendResult.Success)?.data.orEmpty()
                if (tracks.isNotEmpty()) {
                    val ids = tracks.map { toMediaId(it.id) }
                    playback.playQueue(ids, startIndex = 0)
                }
            }

            AutoPlayMode.CUSTOM -> {
                if (playback.state.value.isPlaying) return
                val type = autoPlayCustomType()
                val id = autoPlayCustomId().trim()
                if (id.isBlank()) return

                when (type) {
                    AutoPlayCustomType.PLAYLIST -> {
                        val detailResult = runCatchingExceptCancellation {
                            musicRepository.getPlaylistDetail(id)
                        }.getOrNull()
                        if (playback.state.value.isPlaying) return
                        val tracks = (detailResult as? BackendResult.Success)?.data?.tracks.orEmpty()
                        if (tracks.isNotEmpty()) {
                            val ids = tracks.map { toMediaId(it.id) }
                            playback.playQueue(ids, startIndex = 0, sourceId = id)
                        }
                    }
                    AutoPlayCustomType.TRACK -> {
                        val mediaId = toMediaId(id)
                        playback.play(mediaId)
                    }
                }
            }
        }
    }

    // ============ 下一首歌曲预加载（持久化） ============

    private val _preloadNext = MutableStateFlow(preloadNext())

    /**
     * 是否开启下一首歌曲后台预加载（默认开启）。
     */
    val preloadNextFlow: StateFlow<Boolean> = _preloadNext.asStateFlow()

    fun preloadNext(): Boolean =
        settings.getString(PlaybackSessionSettings.KEY_PRELOAD_NEXT)?.toBooleanStrictOrNull()
            ?: PlaybackSessionSettings.DEFAULT_PRELOAD_NEXT

    fun setPreloadNext(enabled: Boolean) {
        settings.putString(PlaybackSessionSettings.KEY_PRELOAD_NEXT, enabled.toString())
        _preloadNext.value = enabled
        playback.setPreloadNext(enabled)
    }

    // ============ 一起听：添加歌曲时添加到下一首播放（持久化） ============

    private val _listenTogetherAddNext = MutableStateFlow(listenTogetherAddNext())

    /**
     * 一起听进行中点歌/添加歌曲时，是否默认添加到下一首播放（默认开启）。
     *
     * 开启时：点歌 = `playback.addNextToQueue(mediaId)` 并弹出 Toast 提示；
     * 关闭时：点歌 = 执行默认播放逻辑（直接播放，广播切歌打断房间）。
     */
    val listenTogetherAddNextFlow: StateFlow<Boolean> = _listenTogetherAddNext.asStateFlow()

    fun listenTogetherAddNext(): Boolean =
        settings.getString(KEY_LISTEN_TOGETHER_ADD_NEXT)?.toBooleanStrictOrNull() ?: true

    fun setListenTogetherAddNext(enabled: Boolean) {
        settings.putString(KEY_LISTEN_TOGETHER_ADD_NEXT, enabled.toString())
        _listenTogetherAddNext.value = enabled
    }

    // ============ 播放内核 / 输出引擎（持久化） ============

    private val _audioEngine = MutableStateFlow(audioEngine())
    val audioEngineFlow: StateFlow<String> = _audioEngine.asStateFlow()

    fun audioEngine(): String =
        settings.getString(PlaybackSessionSettings.KEY_AUDIO_ENGINE)
            ?: PlaybackSessionSettings.ENGINE_STANDARD

    fun setAudioEngine(engine: String) {
        settings.putString(PlaybackSessionSettings.KEY_AUDIO_ENGINE, engine)
        _audioEngine.value = engine
        runCatching { playback.reloadEngine() }
    }

    // ============ WASAPI 硬件独占（桌面，VIP，默认关） ============
    //
    // 「用哪个内核」在桌面端没得选（只有 FlickEngine），真正要用户点头的是
    // 「要不要抢走声卡」。因此它有自己的键与开关，默认关 —— 理由见
    // `PlaybackSessionSettings.KEY_WASAPI_EXCLUSIVE`。
    //
    // VIP 门禁写在两层：UI（未激活时弹卡密框、不改值）+ 引擎管理器
    // （`resolveDesiredEngine` 里非 VIP 一律回落共享）。这里不重复判断，
    // 因为卡密可能在本次会话中途失效/激活，判在最后一刻才准。

    private val _wasapiExclusive = MutableStateFlow(PlaybackSessionSettings.wasapiExclusive(settings))

    /** 独占开关当前值（设置页渲染用）。 */
    val wasapiExclusiveFlow: StateFlow<Boolean> = _wasapiExclusive.asStateFlow()

    /** 切换独占模式并**立刻**重建引擎（独占/共享必须重新打开设备才生效）。 */
    fun setWasapiExclusive(enabled: Boolean) {
        settings.putString(PlaybackSessionSettings.KEY_WASAPI_EXCLUSIVE, enabled.toString())
        _wasapiExclusive.value = enabled
        runCatching { playback.reloadEngine() }
    }

    // ============ Android USB DAC 独占 & 3 秒重连恢复（持久化） ============

    private val _androidUsbExclusive = MutableStateFlow(PlaybackSessionSettings.androidUsbExclusive(settings))

    /** Android UAC2 USB 硬件独占开关（默认 false，默认走 AAudio）。 */
    val androidUsbExclusiveFlow: StateFlow<Boolean> = _androidUsbExclusive.asStateFlow()

    fun setAndroidUsbExclusive(enabled: Boolean) {
        settings.putString(PlaybackSessionSettings.KEY_ANDROID_USB_EXCLUSIVE, enabled.toString())
        _androidUsbExclusive.value = enabled
        runCatching { playback.reloadOutputRouting() }
    }

    private val _androidUsbAutoResume = MutableStateFlow(PlaybackSessionSettings.androidUsbAutoResume(settings))

    /** Android USB 断开后 3 秒内重连自动恢复播放开关（跨引擎、跨独占生效）。 */
    val androidUsbAutoResumeFlow: StateFlow<Boolean> = _androidUsbAutoResume.asStateFlow()

    fun setAndroidUsbAutoResume(enabled: Boolean) {
        settings.putString(PlaybackSessionSettings.KEY_ANDROID_USB_AUTO_RESUME, enabled.toString())
        _androidUsbAutoResume.value = enabled
    }

    // ============ Android 音频焦点策略（持久化，Media3 与 FlickEngine 通用） ============

    private val _androidAudioFocus = MutableStateFlow(AndroidAudioFocusSettings.read(settings))

    /** Android 音频焦点策略配置（设置页渲染用）。 */
    val androidAudioFocusFlow: StateFlow<AndroidAudioFocusConfig> = _androidAudioFocus.asStateFlow()

    fun setAndroidAudioFocus(config: AndroidAudioFocusConfig) {
        val normalized = config.copy(duckVolumePercent = config.clampedDuckVolumePercent)
        AndroidAudioFocusSettings.write(settings, normalized)
        _androidAudioFocus.value = normalized
        runCatching { playback.reloadAudioFocusPolicy() }
    }

    // ============ Flick 引擎硬件选项（持久化） ============

    private val _flickDsdMode = MutableStateFlow(FlickEngineSettings.dsdMode(settings))

    /** DSD 输出模式（0=PCM 抽取 / 1=DoP / 2=Native / 3=Auto）。 */
    val flickDsdModeFlow: StateFlow<Int> = _flickDsdMode.asStateFlow()

    fun setFlickDsdMode(mode: Int) {
        val clamped = mode.coerceIn(FlickEngineSettings.DSD_MODE_PCM, FlickEngineSettings.DSD_MODE_AUTO)
        settings.putString(FlickEngineSettings.KEY_DSD_MODE, clamped.toString())
        FlickEngineToggles.applyDsdMode(clamped)
        _flickDsdMode.value = clamped
    }

    /**
     * 启动时把引擎硬件选项同步进运行时快照（DSD 模式等）。
     */
    fun syncFlickEngineToggles() {
        FlickEngineToggles.applyFrom(settings)
        _flickDsdMode.value = FlickEngineToggles.dsdMode
    }

    // ============ 音效（持久化，Android 生效 / 桌面明示不支持） ============
    //
    // 这里只做三件事：
    // ① 读盘得到初值（键与编码在 `AudioEffectSettings`，与后端共用同一份常量）；
    // ② 把改变后的配置**同时**落盘与下发播放控制器；
    // ③ 暴露能力位供设置页决定是否禁用控件。
    //
    // ⚠️ 能力位**不在启动时缓存**：它是平台相关的常量，但订阅它要碰平台播放器
    // （Android 侧首次读会促使 ExoPlayer 申请音频会话）。用 `StateFlow` 惰性暴露、
    // 只在设置页真正渲染时读一次即可。

    private val _audioEffect =
        MutableStateFlow(cp.player.core.playback.AudioEffectSettings.read(settings))

    /** 当前音效配置（设置页渲染用）。 */
    val audioEffectFlow: StateFlow<cp.player.core.playback.AudioEffectConfig> =
        _audioEffect.asStateFlow()

    /** 当前音效配置快照。 */
    fun audioEffect(): cp.player.core.playback.AudioEffectConfig = _audioEffect.value

    /**
     * 音效能力（平台相关）。
     *
     * 读它会**触达平台播放器**（Android 侧会申请音频会话），
     * 所以只应由音效设置页调用 —— 别放进启动路径。
     */
    fun audioEffectCapabilities(): cp.player.core.playback.AudioEffectCapabilities =
        runCatching { playback.audioEffectCapabilities }
            .getOrDefault(cp.player.core.playback.AudioEffectCapabilities.NONE)

    /**
     * 覆盖式保存音效配置：先落盘、再下发、最后更新流。
     *
     * ### 顺序为什么是「盘 → 引擎 → 流」
     * - 先落盘：即使下发失败（平台不支持 / effect 被回收），用户的选择也不丢；
     * - 再下发：引擎拿到的永远是最新的一份；
     * - 最后更新流：UI 永远在看到新值的同时，盘上已经有一份了。
     *
     * 反过来的话，UI 会先变、用户在极短窗口里杀掉进程就丢设置。
     */
    fun setAudioEffect(config: cp.player.core.playback.AudioEffectConfig) {
        cp.player.core.playback.AudioEffectSettings.write(settings, config)
        runCatching { playback.setAudioEffect(config) }
        _audioEffect.value = config
    }

    /**
     * 启动时把持久化的音效配置同步给播放控制器。
     *
     * 与 [syncPlaybackQuality] 同一类：设置页不在监听链路上时（冷启动直接播放），
     * 引擎也必须按用户上次的设置走。
     */
    fun syncAudioEffect() {
        runCatching { playback.setAudioEffect(_audioEffect.value) }
    }

    private val _customPresets = MutableStateFlow(
        cp.player.core.playback.AudioEffectSettings.readCustomPresets(settings),
    )

    /** 用户命名预设库（均衡器页读写，键与编码在 [cp.player.core.playback.AudioEffectSettings]）。 */
    val customPresetsFlow: StateFlow<List<cp.player.core.playback.UserEqualizerPreset>> =
        _customPresets.asStateFlow()

    /** 覆盖保存命名预设库：先落盘再更新流，与 [setAudioEffect] 同一顺序。 */
    fun setCustomPresets(presets: List<cp.player.core.playback.UserEqualizerPreset>) {
        cp.player.core.playback.AudioEffectSettings.writeCustomPresets(settings, presets)
        _customPresets.value =
            cp.player.core.playback.AudioEffectSettings.readCustomPresets(settings)
    }

    private val _pinnedPresets = MutableStateFlow(
        cp.player.core.playback.AudioEffectSettings.readPinnedPresets(settings),
    )

    /** 钉选在预设栏显示的预设顺序（内置 id 或命名预设名）。 */
    val pinnedPresetsFlow: StateFlow<List<String>> = _pinnedPresets.asStateFlow()

    fun setPinnedPresets(pinned: List<String>) {
        cp.player.core.playback.AudioEffectSettings.writePinnedPresets(settings, pinned)
        _pinnedPresets.value = pinned
    }

    private val _equalizerViewMode = MutableStateFlow(
        cp.player.core.playback.AudioEffectSettings.readViewMode(settings),
    )

    /** 均衡器三视图偏好（纯展示，不下发引擎）。 */
    val equalizerViewModeFlow: StateFlow<cp.player.core.playback.EqualizerViewMode> =
        _equalizerViewMode.asStateFlow()

    fun setEqualizerViewMode(mode: cp.player.core.playback.EqualizerViewMode) {
        cp.player.core.playback.AudioEffectSettings.writeViewMode(settings, mode)
        _equalizerViewMode.value = mode
    }

    private val _advancedPeqMode = MutableStateFlow(
        cp.player.core.playback.AudioEffectSettings.readAdvancedPeqMode(settings),
    )

    /** 高级 PEQ 编辑模式（滤波器类型 / Q / 增减段 / AutoEQ 导入）是否展开。 */
    val advancedPeqModeFlow: StateFlow<Boolean> = _advancedPeqMode.asStateFlow()

    fun setAdvancedPeqMode(enabled: Boolean) {
        cp.player.core.playback.AudioEffectSettings.writeAdvancedPeqMode(settings, enabled)
        _advancedPeqMode.value = enabled
    }

    private val _equalizerWidthMode = MutableStateFlow(
        cp.player.core.playback.AudioEffectSettings.readWidthMode(settings),
    )

    /** PEQ 带宽调参单位偏好（BW 倍频程 / Q 值，纯展示切换，不下发引擎）。 */
    val equalizerWidthModeFlow: StateFlow<cp.player.core.playback.EqualizerWidthMode> =
        _equalizerWidthMode.asStateFlow()

    fun setEqualizerWidthMode(mode: cp.player.core.playback.EqualizerWidthMode) {
        cp.player.core.playback.AudioEffectSettings.writeWidthMode(settings, mode)
        _equalizerWidthMode.value = mode
    }

    // ============ 淡入淡出 ============

    private val _fade = MutableStateFlow(cp.player.core.playback.FadeSettings.read(settings))

    /** 当前淡入淡出配置（设置页渲染用）。 */
    val fadeFlow: StateFlow<cp.player.core.playback.FadeConfig> = _fade.asStateFlow()

    /** 当前淡入淡出配置快照。 */
    fun fade(): cp.player.core.playback.FadeConfig = _fade.value

    /**
     * 覆盖式保存淡入淡出配置：先落盘、再下发、最后更新流（顺序理由同 [setAudioEffect]）。
     *
     * 与音效不同的是**这里没有能力位要判**：淡入淡出只改音量，
     * 而「改音量」是所有平台都有的能力（[PlaybackController.setVolume] 是抽象成员，
     * 两端都实现了）。所以桌面端也能用，不需要像 PEQ 那样明示不支持。
     */
    fun setFade(config: cp.player.core.playback.FadeConfig) {
        cp.player.core.playback.FadeSettings.write(settings, config)
        runCatching { playback.setFade(config) }
        _fade.value = config
    }

    /**
     * 启动时把持久化的淡入淡出配置同步给播放控制器。
     *
     * 与 [syncAudioEffect] 同一类：冷启动直接播放时，引擎也必须按用户上次的设置走。
     * （控制器自己也会在构造期读一次盘；这里再同步一次是为了覆盖
     * 「控制器先于设置页创建、而设置页又改过值」的时序。）
     */
    fun syncFade() {
        runCatching { playback.setFade(_fade.value) }
    }

    // ============ 字体圆滑度（持久化，Google Sans Flex 的 ROND 轴） ============

    private const val KEY_FONT_ROUNDNESS = "font_roundness"

    private val _fontRoundness = MutableStateFlow(fontRoundness())

    /**
     * 用户自定义的字体圆滑度（0–100）。
     *
     * **null 表示「未自定义」**，渲染时回退到 [cp.player.app.platform.defaultFontRoundness]
     * （Android 16+ = 100，其余平台 = 0）。存 null 而不是把平台默认值写死进盘：
     * 平台默认是系统观感的一部分，将来调整判据时老用户应当自动跟上。
     */
    val fontRoundnessFlow: StateFlow<Int?> = _fontRoundness.asStateFlow()

    fun fontRoundness(): Int? =
        settings.getString(KEY_FONT_ROUNDNESS)?.toIntOrNull()?.coerceIn(0, 100)

    /** 当前**生效**的圆滑度：自定义值优先，未自定义时取平台默认。 */
    fun effectiveFontRoundness(): Int = fontRoundness() ?: cp.player.app.platform.defaultFontRoundness()

    /** 设置字体圆滑度；传 null 恢复「跟随平台默认」。 */
    fun setFontRoundness(value: Int?) {
        if (value == null) {
            settings.remove(KEY_FONT_ROUNDNESS)
        } else {
            settings.putString(KEY_FONT_ROUNDNESS, value.coerceIn(0, 100).toString())
        }
        _fontRoundness.value = value
    }

    // ============ 字体独立开关（持久化） ============

    private const val KEY_FONT_GOOGLE_SANS_ENABLED = "font_google_sans_flex_enabled"
    private const val KEY_FONT_NOTO_SANS_JP_ENABLED = "font_noto_sans_jp_enabled"
    private const val KEY_FONT_MISANS_ENABLED = "font_misans_enabled"

    private fun loadFontFaceEnabled(): Map<AppFontFace, Boolean> = mapOf(
        AppFontFace.GOOGLE_SANS_FLEX to (settings.getString(KEY_FONT_GOOGLE_SANS_ENABLED)?.toBooleanStrictOrNull() ?: true),
        AppFontFace.NOTO_SANS_JP to (settings.getString(KEY_FONT_NOTO_SANS_JP_ENABLED)?.toBooleanStrictOrNull() ?: true),
        AppFontFace.MISANS to (settings.getString(KEY_FONT_MISANS_ENABLED)?.toBooleanStrictOrNull() ?: true),
    )

    private val _fontFaceEnabled = MutableStateFlow(loadFontFaceEnabled())

    /**
     * 各款字体的独立开关状态（默认全部开启）。
     *
     * 顺序对应 [AppFontFace.priority]。关闭某款字体时，该脚本的文字将回退到系统字体渲染。
     */
    val fontFaceEnabledFlow: StateFlow<Map<AppFontFace, Boolean>> = _fontFaceEnabled.asStateFlow()

    fun isFontFaceEnabled(face: AppFontFace): Boolean =
        _fontFaceEnabled.value[face] ?: true

    fun setFontFaceEnabled(face: AppFontFace, enabled: Boolean) {
        val key = when (face) {
            AppFontFace.GOOGLE_SANS_FLEX -> KEY_FONT_GOOGLE_SANS_ENABLED
            AppFontFace.NOTO_SANS_JP -> KEY_FONT_NOTO_SANS_JP_ENABLED
            AppFontFace.MISANS -> KEY_FONT_MISANS_ENABLED
        }
        settings.putString(key, enabled.toString())
        _fontFaceEnabled.value = _fontFaceEnabled.value + (face to enabled)
    }

    // ============ 底部导航栏（持久化） ============

    private const val KEY_BOTTOM_BAR_AUTO_HIDE = "bottom_bar_auto_hide"

    private val _bottomBarAutoHide = MutableStateFlow(
        settings.getString(KEY_BOTTOM_BAR_AUTO_HIDE)?.toBooleanStrictOrNull() ?: false
    )

    /**
     * 窄屏（手机）底部导航栏是否**随内容上滑自动隐藏**（默认关）。
     *
     * 生效范围是整个窄屏布局的底栏（Android 手机 / 窄窗口）；桌面宽屏有侧栏，
     * 本来就没有底栏。实现见 [cp.player.app.ui.component.BottomBarHideState]。
     */
    val bottomBarAutoHideFlow: StateFlow<Boolean> = _bottomBarAutoHide.asStateFlow()

    fun setBottomBarAutoHide(enabled: Boolean) {
        settings.putString(KEY_BOTTOM_BAR_AUTO_HIDE, enabled.toString())
        _bottomBarAutoHide.value = enabled
    }

    // ============ 底部导航栏外观（持久化，PixelPlayerOSS 同款三件套） ============

    private const val KEY_BOTTOM_BAR_STYLE = "bottom_bar_style"
    private const val KEY_BOTTOM_BAR_COMPACT = "bottom_bar_compact"
    private const val KEY_BOTTOM_BAR_CORNER_RADIUS = "bottom_bar_corner_radius"

    private val _bottomBarStyle = MutableStateFlow(
        cp.player.app.ui.theme.BottomBarStyle.fromPreference(
            settings.getString(KEY_BOTTOM_BAR_STYLE)
        )
    )

    /**
     * 手机底栏样式：悬浮胶囊（默认，参考 PixelPlayerOSS 的 `DEFAULT`）或全宽贴边。
     *
     * 只影响窄屏底栏（[cp.player.app.ui.screen] 的 `AppNavigationBar`）；
     * 平板走 rail、桌面宽屏走侧栏，本来就没有底栏。
     */
    val bottomBarStyleFlow: StateFlow<cp.player.app.ui.theme.BottomBarStyle> =
        _bottomBarStyle.asStateFlow()

    fun setBottomBarStyle(style: cp.player.app.ui.theme.BottomBarStyle) {
        settings.putString(KEY_BOTTOM_BAR_STYLE, style.preference)
        _bottomBarStyle.value = style
    }

    private val _bottomBarCompact = MutableStateFlow(
        settings.getString(KEY_BOTTOM_BAR_COMPACT)?.toBooleanStrictOrNull() ?: false
    )

    /** 底栏紧凑模式：只显示图标并压低高度（72dp → 58dp）。 */
    val bottomBarCompactFlow: StateFlow<Boolean> = _bottomBarCompact.asStateFlow()

    fun setBottomBarCompact(enabled: Boolean) {
        settings.putString(KEY_BOTTOM_BAR_COMPACT, enabled.toString())
        _bottomBarCompact.value = enabled
    }

    private val _bottomBarCornerRadius = MutableStateFlow(
        cp.player.app.ui.theme.sanitizeBottomBarCornerRadius(
            settings.getString(KEY_BOTTOM_BAR_CORNER_RADIUS)?.toIntOrNull() ?: 32
        )
    )

    /** 悬浮底栏的圆角半径（dp，0–60，默认 32）；全宽样式下不生效。 */
    val bottomBarCornerRadiusFlow: StateFlow<Int> = _bottomBarCornerRadius.asStateFlow()

    fun setBottomBarCornerRadius(radius: Int) {
        val sanitized = cp.player.app.ui.theme.sanitizeBottomBarCornerRadius(radius)
        settings.putString(KEY_BOTTOM_BAR_CORNER_RADIUS, sanitized.toString())
        _bottomBarCornerRadius.value = sanitized
    }

    // ============ 平板 / 手机侧边导航（持久化） ============

    private const val KEY_NAV_RAIL_EXPANDED = "nav_rail_expanded"

    private val _navRailExpanded = MutableStateFlow(
        settings.getString(KEY_NAV_RAIL_EXPANDED)?.toBooleanStrictOrNull() ?: false
    )

    /**
     * 平板宽导航轨是否展开（默认收起，首屏优先给内容区）。
     *
     * 只作用于中 / 大屏的常驻导航轨；手机底栏与手机侧边抽屉不受影响。
     * 桌面宽屏侧栏有自己的一份折叠状态（`MainScreen` 的 `sidebarCollapsed`）。
     */
    val navRailExpandedFlow: StateFlow<Boolean> = _navRailExpanded.asStateFlow()

    fun setNavRailExpanded(expanded: Boolean) {
        settings.putString(KEY_NAV_RAIL_EXPANDED, expanded.toString())
        _navRailExpanded.value = expanded
    }

    private const val KEY_NAV_SHORTCUTS = "nav_shortcuts"

    private val _navShortcuts = MutableStateFlow(
        cp.player.app.ui.navigation.NavShortcuts.decode(settings.getString(KEY_NAV_SHORTCUTS))
    )

    /**
     * 侧边导航里可开关的次级入口（平板宽轨 / 手机侧栏 / 桌面侧栏共用一份）。
     *
     * 顺序即展示顺序；主 tab 与设置、账号不可关闭，不在此列表。
     */
    val navShortcutsFlow: StateFlow<List<String>> = _navShortcuts.asStateFlow()

    fun setNavShortcuts(keys: List<String>) {
        val sanitized = cp.player.app.ui.navigation.NavShortcuts.sanitize(keys)
        settings.putString(KEY_NAV_SHORTCUTS, cp.player.app.ui.navigation.NavShortcuts.encode(sanitized))
        _navShortcuts.value = sanitized
    }

    // ============ 预测性手势返回（持久化） ============

    private const val KEY_PREDICTIVE_BACK_ENABLED = "predictive_back_enabled"

    private val _predictiveBackEnabled = MutableStateFlow(
        settings.getString(KEY_PREDICTIVE_BACK_ENABLED)?.toBooleanStrictOrNull() ?: true
    )

    /**
     * Android 预测性手势返回开关（默认开）。
     *
     * 开启后从屏幕边缘侧滑返回时实时预览上一级界面；关闭时仅在手势确认返回后
     * 执行常规退场动画。
     */
    val predictiveBackEnabledFlow: StateFlow<Boolean> = _predictiveBackEnabled.asStateFlow()

    fun predictiveBackEnabled(): Boolean = _predictiveBackEnabled.value

    fun setPredictiveBackEnabled(enabled: Boolean) {
        settings.putString(KEY_PREDICTIVE_BACK_ENABLED, enabled.toString())
        _predictiveBackEnabled.value = enabled
    }

    // ============ 返回页面位置保留与智能预测（持久化） ============

    private const val KEY_REMEMBER_PAGE_SCROLL_POSITION = "nav_remember_scroll_position"
    private const val KEY_SMART_RETURN_PREDICTION = "nav_smart_return_prediction"

    private val _rememberPageScrollPosition = MutableStateFlow(
        settings.getString(KEY_REMEMBER_PAGE_SCROLL_POSITION)?.toBooleanStrictOrNull() ?: true
    )

    /**
     * 返回上一级、前进或切换桌面面板时是否保留页面上次浏览位置（默认开）。
     */
    val rememberPageScrollPositionFlow: StateFlow<Boolean> = _rememberPageScrollPosition.asStateFlow()

    fun rememberPageScrollPosition(): Boolean = _rememberPageScrollPosition.value

    fun setRememberPageScrollPosition(enabled: Boolean) {
        settings.putString(KEY_REMEMBER_PAGE_SCROLL_POSITION, enabled.toString())
        _rememberPageScrollPosition.value = enabled
        if (!enabled) {
            cp.player.app.presentation.navigation.NavigationAnchorStore.clearAll()
        }
    }

    private val _smartReturnPrediction = MutableStateFlow(
        settings.getString(KEY_SMART_RETURN_PREDICTION)?.toBooleanStrictOrNull() ?: true
    )

    /**
     * 是否启用智能返回意图预测（默认开）。
     *
     * 开启后结合离开动作、同源播放切歌、列表增删对齐与重进长列表时的「续看胶囊」
     * 做上下文判断；关闭时仅做常规精确锚点恢复。
     */
    val smartReturnPredictionFlow: StateFlow<Boolean> = _smartReturnPrediction.asStateFlow()

    fun smartReturnPrediction(): Boolean = _smartReturnPrediction.value

    fun setSmartReturnPrediction(enabled: Boolean) {
        settings.putString(KEY_SMART_RETURN_PREDICTION, enabled.toString())
        _smartReturnPrediction.value = enabled
    }

    // ============ 桌面端歌单点击行为（持久化） ============

    private const val KEY_DESKTOP_PLAYLIST_DOUBLE_CLICK = "desktop_playlist_double_click"

    private val _desktopPlaylistDoubleClick = MutableStateFlow(
        settings.getString(KEY_DESKTOP_PLAYLIST_DOUBLE_CLICK)?.toBooleanStrictOrNull() ?: false
    )

    /**
     * 桌面端歌单曲目是否采用「单击选中焦点框、双击播放」（默认关：单击直接播放且不留焦点框）。
     */
    val desktopPlaylistDoubleClickFlow: StateFlow<Boolean> = _desktopPlaylistDoubleClick.asStateFlow()

    fun setDesktopPlaylistDoubleClick(enabled: Boolean) {
        settings.putString(KEY_DESKTOP_PLAYLIST_DOUBLE_CLICK, enabled.toString())
        _desktopPlaylistDoubleClick.value = enabled
    }

    private var anchorStoreConfigured = false

    fun ensureAnchorStoreConfigured() {
        if (!anchorStoreConfigured) {
            anchorStoreConfigured = true
            cp.player.app.presentation.navigation.NavigationAnchorStore.configureStorage(settings)
        }
    }

    // ============ 主导航入口（持久化） ============

    private const val KEY_DYNAMIC_REPLACES_SEARCH = "nav_dynamic_replaces_search"
    private const val KEY_HIDE_DYNAMIC_ENTRY = "nav_hide_dynamic_entry"
    private const val KEY_HIDE_MESSAGES_ENTRY = "nav_hide_messages_entry"

    private val _dynamicReplacesSearch = MutableStateFlow(
        settings.getString(KEY_DYNAMIC_REPLACES_SEARCH)?.toBooleanStrictOrNull() ?: false
    )

    /**
     * 「动态」是否占用主 tab 中「搜索」的位置（默认关）。
     *
     * 打开后第 2 个 tab 变成动态，搜索移到顶栏动作位（仍是同一条 `SearchScreen` 路由，
     * 因此搜索历史、建议、结果类型切换全部照旧）。关掉即恢复「首页 / 搜索 / 我的」。
     */
    val dynamicReplacesSearchFlow: StateFlow<Boolean> = _dynamicReplacesSearch.asStateFlow()

    fun dynamicReplacesSearch(): Boolean = _dynamicReplacesSearch.value

    fun setDynamicReplacesSearch(enabled: Boolean) {
        settings.putString(KEY_DYNAMIC_REPLACES_SEARCH, enabled.toString())
        _dynamicReplacesSearch.value = enabled
    }

    private val _hideDynamicEntry = MutableStateFlow(
        settings.getString(KEY_HIDE_DYNAMIC_ENTRY)?.toBooleanStrictOrNull() ?: false
    )

    /**
     * 是否隐藏所有「动态」入口（默认关）。
     *
     * 隐藏只影响入口，不动数据：音源仍支持时从设置页仍可打开动态页，
     * 关掉开关后入口原样回来。
     */
    val hideDynamicEntryFlow: StateFlow<Boolean> = _hideDynamicEntry.asStateFlow()

    fun hideDynamicEntry(): Boolean = _hideDynamicEntry.value

    fun setHideDynamicEntry(enabled: Boolean) {
        settings.putString(KEY_HIDE_DYNAMIC_ENTRY, enabled.toString())
        _hideDynamicEntry.value = enabled
    }

    private val _hideMessagesEntry = MutableStateFlow(
        settings.getString(KEY_HIDE_MESSAGES_ENTRY)?.toBooleanStrictOrNull() ?: false
    )

    /** 是否隐藏顶栏 / 侧栏 / 底栏的「消息」入口（默认关）。 */
    val hideMessagesEntryFlow: StateFlow<Boolean> = _hideMessagesEntry.asStateFlow()

    fun hideMessagesEntry(): Boolean = _hideMessagesEntry.value

    fun setHideMessagesEntry(enabled: Boolean) {
        settings.putString(KEY_HIDE_MESSAGES_ENTRY, enabled.toString())
        _hideMessagesEntry.value = enabled
        if (enabled) clearUnreadMessages() else refreshUnreadMessages()
    }

    // ============ 封面飞行动画（持久化） ============

    private const val KEY_COVER_FLIGHT_ANIMATION = "cover_flight_animation"

    private val _coverFlightAnimation = MutableStateFlow(
        settings.getString(KEY_COVER_FLIGHT_ANIMATION)?.toBooleanStrictOrNull() ?: true
    )

    /**
     * 点击封面时是否播放「封面飞行」共享元素动画（默认开）。
     *
     * 这条动画把被点的封面从列表位**飞向**落点：歌曲 → MiniPlayer 封面，
     * 歌单 → 详情页头部。它是跨越大半个屏幕的大面积位移，也是「点击后画面自己动起来」
     * 这一类动效里最显眼的一个；关掉后点击只保留页面自身的转场。
     *
     * 默认**开**：与加入开关之前的行为一致，老用户升级后观感不变。
     *
     * 消费点在 [cp.player.app.ui.anim.CoverFlight.start] —— 它在**每次起飞前**读一次
     * （经 [coverFlightAnimation]，读的是内存态不是磁盘），所以切换即时生效、不用重启。
     */
    val coverFlightAnimationFlow: StateFlow<Boolean> = _coverFlightAnimation.asStateFlow()

    /**
     * 当前是否启用封面飞行动画。
     *
     * 给非 Compose 侧（[cp.player.app.ui.anim.CoverFlight] 的点击回调）同步读取用；
     * UI 侧一律 collect [coverFlightAnimationFlow]。
     */
    fun coverFlightAnimation(): Boolean = _coverFlightAnimation.value

    fun setCoverFlightAnimation(enabled: Boolean) {
        settings.putString(KEY_COVER_FLIGHT_ANIMATION, enabled.toString())
        _coverFlightAnimation.value = enabled
    }

    // ============ 歌曲列表显示专辑名（持久化） ============

    private const val KEY_SHOW_SONG_ALBUM = "show_song_album"

    private val _showSongAlbum = MutableStateFlow(
        settings.getString(KEY_SHOW_SONG_ALBUM)?.toBooleanStrictOrNull() ?: false
    )

    /**
     * 歌曲列表项中是否显示所属专辑名（默认关）。
     *
     * 开启后在歌曲项副标题显示「歌手 · 专辑」，关闭时仅显示「歌手」。
     */
    val showSongAlbumFlow: StateFlow<Boolean> = _showSongAlbum.asStateFlow()

    fun showSongAlbum(): Boolean = _showSongAlbum.value

    fun setShowSongAlbum(enabled: Boolean) {
        settings.putString(KEY_SHOW_SONG_ALBUM, enabled.toString())
        _showSongAlbum.value = enabled
    }

    // ============ 歌单快速字母滚动条（持久化） ============

    private const val KEY_PLAYLIST_FAST_SCROLLBAR = "playlist_fast_scrollbar"

    private val _playlistFastScrollbar = MutableStateFlow(
        settings.getString(KEY_PLAYLIST_FAST_SCROLLBAR)?.toBooleanStrictOrNull()
            ?: cp.player.app.platform.isAndroidPlatform()
    )

    /**
     * 歌单长列表（≥24 首）右侧是否启用快速字母滚动条。
     *
     * 默认在移动端开启、桌面端关闭（桌面端默认保留标准侧边滚动条）；
     * 开启后在桌面端会替代标准侧边滚动条，避免双条重叠。
     */
    val playlistFastScrollbarFlow: StateFlow<Boolean> = _playlistFastScrollbar.asStateFlow()

    fun playlistFastScrollbar(): Boolean = _playlistFastScrollbar.value

    fun setPlaylistFastScrollbar(enabled: Boolean) {
        settings.putString(KEY_PLAYLIST_FAST_SCROLLBAR, enabled.toString())
        _playlistFastScrollbar.value = enabled
    }

    // ============ 歌曲列表左右滑动快捷操作（持久化，仅限平板 / 安卓） ============

    private const val KEY_SONG_ITEM_SWIPE_ACTIONS = "song_item_swipe_actions"

    private val _songItemSwipeActions = MutableStateFlow(
        settings.getString(KEY_SONG_ITEM_SWIPE_ACTIONS)?.toBooleanStrictOrNull() ?: true
    )

    /**
     * 歌曲列表项是否启用左右滑动快捷操作（默认开启，仅在 Android / 平板布局生效）。
     *
     * 向右滑动触发「下一首播放」，向左滑动触发「添加到队列」。
     */
    val songItemSwipeActionsFlow: StateFlow<Boolean> = _songItemSwipeActions.asStateFlow()

    fun songItemSwipeActions(): Boolean = _songItemSwipeActions.value

    fun setSongItemSwipeActions(enabled: Boolean) {
        settings.putString(KEY_SONG_ITEM_SWIPE_ACTIONS, enabled.toString())
        _songItemSwipeActions.value = enabled
    }

    // ============ 底部迷你播放器歌词显示（持久化） ============

    private const val KEY_SHOW_MINI_PLAYER_LYRICS = "show_mini_player_lyrics"

    private val _showMiniPlayerLyrics = MutableStateFlow(
        settings.getString(KEY_SHOW_MINI_PLAYER_LYRICS)?.toBooleanStrictOrNull() ?: true
    )

    /** 底部迷你播放器是否显示当前歌词；关闭时固定显示歌手。 */
    val showMiniPlayerLyricsFlow: StateFlow<Boolean> = _showMiniPlayerLyrics.asStateFlow()

    fun setShowMiniPlayerLyrics(enabled: Boolean) {
        settings.putString(KEY_SHOW_MINI_PLAYER_LYRICS, enabled.toString())
        _showMiniPlayerLyrics.value = enabled
    }

    // ============ 底部迷你播放器悬浮样式（持久化） ============

    private const val KEY_MINI_PLAYER_FLOATING = "mini_player_floating"

    private val _miniPlayerFloating = MutableStateFlow(
        settings.getString(KEY_MINI_PLAYER_FLOATING)?.toBooleanStrictOrNull() ?: true
    )

    /** 底部迷你播放器是否以悬浮卡片呈现（桌面端与手机端生效；平板保持悬浮小窗）。 */
    val miniPlayerFloatingFlow: StateFlow<Boolean> = _miniPlayerFloating.asStateFlow()

    fun miniPlayerFloating(): Boolean = _miniPlayerFloating.value

    fun setMiniPlayerFloating(floating: Boolean) {
        settings.putString(KEY_MINI_PLAYER_FLOATING, floating.toString())
        _miniPlayerFloating.value = floating
    }

    // ============ 日文汉字注音假名（振假名）设置 ============

    private const val KEY_SHOW_RUBY_LYRICS = "show_ruby_lyrics"

    private val _showRubyLyrics = MutableStateFlow(
        settings.getString(KEY_SHOW_RUBY_LYRICS)?.toBooleanStrictOrNull() ?: true
    )

    /**
     * 歌词中是否在日文汉字上方显示小字注音假名（振假名，默认开启）。
     *
     * 关闭时剥离歌词中的注音标记，仅显示纯净正文。
     */
    val showRubyLyricsFlow: StateFlow<Boolean> = _showRubyLyrics.asStateFlow()

    fun showRubyLyrics(): Boolean = _showRubyLyrics.value

    fun setShowRubyLyrics(enabled: Boolean) {
        settings.putString(KEY_SHOW_RUBY_LYRICS, enabled.toString())
        _showRubyLyrics.value = enabled
    }

    // ============ 手机端播放界面样式（简约 / M3E 表现力）与布局微调（持久化） ============

    private const val KEY_MOBILE_PLAYER_COVER_SCALE = "mobile_player_cover_scale"
    private const val KEY_MOBILE_PLAYER_COVER_CORNER = "mobile_player_cover_corner"
    private const val KEY_MOBILE_PLAYER_COVER_ELEVATION = "mobile_player_cover_elevation"
    private const val KEY_MOBILE_PLAYER_AMBIENT_GLOW = "mobile_player_ambient_glow"
    private const val KEY_MOBILE_PLAYER_WAVY_SEEKBAR = "mobile_player_wavy_seekbar"
    private const val KEY_MOBILE_PLAYER_LYRICS_LINES = "mobile_player_lyrics_lines"
    private const val KEY_MOBILE_PLAYER_LYRICS_FONT_SIZE = "mobile_player_lyrics_font_size"
    private const val KEY_MOBILE_PLAYER_LYRICS_ALIGN = "mobile_player_lyrics_align"
    private const val KEY_MOBILE_PLAYER_KARAOKE = "mobile_player_karaoke"
    private const val KEY_MOBILE_PLAYER_SHOW_TRANSLATION = "mobile_player_show_translation"
    private const val KEY_MOBILE_PLAYER_CONTROLS_SIZE = "mobile_player_controls_size"
    private const val KEY_MOBILE_PLAYER_LYRICS_IMMERSIVE = "mobile_player_lyrics_immersive"
    private const val KEY_MOBILE_PLAYER_IMMERSIVE_TIMEOUT = "mobile_player_immersive_timeout"
    private const val KEY_MOBILE_PLAYER_POSTER_MODE = "mobile_player_poster_mode"
    private const val KEY_MOBILE_PLAYER_STYLE = "mobile_player_style"
    private const val KEY_MOBILE_PLAYER_THREE_PANE = "mobile_player_three_pane"
    private const val KEY_MOBILE_PLAYER_COVER_SHAPE_MODE = "mobile_player_cover_shape_mode"
    private const val KEY_MOBILE_PLAYER_COVER_SHAPE_INDEX = "mobile_player_cover_shape_index"

    private fun loadMobilePlayerCustomConfig(): cp.player.app.ui.model.MobilePlayerCustomConfig {
        val resolvedStyle = cp.player.app.ui.model.MobilePlayerStyle.fromStorageKey(
            key = settings.getString(KEY_MOBILE_PLAYER_STYLE),
        )
        return cp.player.app.ui.model.MobilePlayerCustomConfig(
            style = resolvedStyle,
            threePaneEnabled = settings.getString(KEY_MOBILE_PLAYER_THREE_PANE)?.toBooleanStrictOrNull() ?: false,
            coverScale = settings.getString(KEY_MOBILE_PLAYER_COVER_SCALE)?.toFloatOrNull() ?: 0.72f,
            coverCornerDp = settings.getString(KEY_MOBILE_PLAYER_COVER_CORNER)?.toIntOrNull() ?: 24,
            coverElevationDp = settings.getString(KEY_MOBILE_PLAYER_COVER_ELEVATION)?.toIntOrNull() ?: 16,
            ambientGlow = settings.getString(KEY_MOBILE_PLAYER_AMBIENT_GLOW)?.toBooleanStrictOrNull() ?: true,
            useWavySeekBar = settings.getString(KEY_MOBILE_PLAYER_WAVY_SEEKBAR)?.toBooleanStrictOrNull() ?: true,
            lyricsLines = settings.getString(KEY_MOBILE_PLAYER_LYRICS_LINES)?.toIntOrNull() ?: 2,
            lyricsFontSizeSp = settings.getString(KEY_MOBILE_PLAYER_LYRICS_FONT_SIZE)?.toIntOrNull() ?: 17,
            lyricsAlignStart = settings.getString(KEY_MOBILE_PLAYER_LYRICS_ALIGN)?.toBooleanStrictOrNull() ?: false,
            karaokeEnabled = settings.getString(KEY_MOBILE_PLAYER_KARAOKE)?.toBooleanStrictOrNull() ?: true,
            showTranslation = settings.getString(KEY_MOBILE_PLAYER_SHOW_TRANSLATION)?.toBooleanStrictOrNull() ?: true,
            controlsScale = settings.getString(KEY_MOBILE_PLAYER_CONTROLS_SIZE)?.toFloatOrNull() ?: 1.0f,
            lyricsImmersiveEnabled = settings.getString(KEY_MOBILE_PLAYER_LYRICS_IMMERSIVE)?.toBooleanStrictOrNull() ?: true,
            lyricsImmersiveTimeoutSeconds = settings.getString(KEY_MOBILE_PLAYER_IMMERSIVE_TIMEOUT)?.toIntOrNull()?.coerceIn(2, 15) ?: 4,
            posterMode = settings.getString(KEY_MOBILE_PLAYER_POSTER_MODE)?.toBooleanStrictOrNull() ?: false,
            coverShapeMode = cp.player.app.ui.model.CoverShapeMode.fromStorageKey(
                settings.getString(KEY_MOBILE_PLAYER_COVER_SHAPE_MODE),
            ),
            coverFixedShapeIndex = settings.getString(KEY_MOBILE_PLAYER_COVER_SHAPE_INDEX)?.toIntOrNull()?.coerceIn(0, 6) ?: 1,
        )
    }

    private val _mobilePlayerCustomConfig = MutableStateFlow(loadMobilePlayerCustomConfig())
    val mobilePlayerCustomConfigFlow: StateFlow<cp.player.app.ui.model.MobilePlayerCustomConfig> =
        _mobilePlayerCustomConfig.asStateFlow()

    fun mobilePlayerCustomConfig(): cp.player.app.ui.model.MobilePlayerCustomConfig = _mobilePlayerCustomConfig.value

    fun updateMobilePlayerCustomConfig(transform: (cp.player.app.ui.model.MobilePlayerCustomConfig) -> cp.player.app.ui.model.MobilePlayerCustomConfig) {
        val updated = transform(_mobilePlayerCustomConfig.value)
        settings.putString(KEY_MOBILE_PLAYER_COVER_SCALE, updated.coverScale.toString())
        settings.putString(KEY_MOBILE_PLAYER_COVER_CORNER, updated.coverCornerDp.toString())
        settings.putString(KEY_MOBILE_PLAYER_COVER_ELEVATION, updated.coverElevationDp.toString())
        settings.putString(KEY_MOBILE_PLAYER_AMBIENT_GLOW, updated.ambientGlow.toString())
        settings.putString(KEY_MOBILE_PLAYER_WAVY_SEEKBAR, updated.useWavySeekBar.toString())
        settings.putString(KEY_MOBILE_PLAYER_LYRICS_LINES, updated.lyricsLines.toString())
        settings.putString(KEY_MOBILE_PLAYER_LYRICS_FONT_SIZE, updated.lyricsFontSizeSp.toString())
        settings.putString(KEY_MOBILE_PLAYER_LYRICS_ALIGN, updated.lyricsAlignStart.toString())
        settings.putString(KEY_MOBILE_PLAYER_KARAOKE, updated.karaokeEnabled.toString())
        settings.putString(KEY_MOBILE_PLAYER_SHOW_TRANSLATION, updated.showTranslation.toString())
        settings.putString(KEY_MOBILE_PLAYER_CONTROLS_SIZE, updated.controlsScale.toString())
        settings.putString(KEY_MOBILE_PLAYER_LYRICS_IMMERSIVE, updated.lyricsImmersiveEnabled.toString())
        settings.putString(KEY_MOBILE_PLAYER_IMMERSIVE_TIMEOUT, updated.lyricsImmersiveTimeoutSeconds.toString())
        settings.putString(KEY_MOBILE_PLAYER_POSTER_MODE, updated.posterMode.toString())
        settings.putString(KEY_MOBILE_PLAYER_STYLE, updated.style.storageKey)
        settings.putString(KEY_MOBILE_PLAYER_THREE_PANE, updated.threePaneEnabled.toString())
        settings.putString(KEY_MOBILE_PLAYER_COVER_SHAPE_MODE, updated.coverShapeMode.storageKey)
        settings.putString(KEY_MOBILE_PLAYER_COVER_SHAPE_INDEX, updated.coverFixedShapeIndex.toString())
        _mobilePlayerCustomConfig.value = updated
    }

    fun setMobilePlayerStyle(style: cp.player.app.ui.model.MobilePlayerStyle) {
        updateMobilePlayerCustomConfig {
            it.copy(style = style)
        }
    }

    fun resetMobilePlayerCustomConfig() {
        updateMobilePlayerCustomConfig { cp.player.app.ui.model.MobilePlayerCustomConfig() }
    }

    // ============ 歌词智能分词设置 ============

    private const val KEY_LYRICS_WORD_SEGMENTATION = "lyrics_word_segmentation"

    private val _lyricsWordSegmentation = MutableStateFlow(
        settings.getString(KEY_LYRICS_WORD_SEGMENTATION)?.toBooleanStrictOrNull() ?: true
    )

    /**
     * 歌词是否按语言分词切分排版（例如日语文节分词折行，默认开启）。
     *
     * 关闭时跳过语言分词，按原始单行整句排版。
     */
    val lyricsWordSegmentationFlow: StateFlow<Boolean> = _lyricsWordSegmentation.asStateFlow()

    fun lyricsWordSegmentation(): Boolean = _lyricsWordSegmentation.value

    fun setLyricsWordSegmentation(enabled: Boolean) {
        settings.putString(KEY_LYRICS_WORD_SEGMENTATION, enabled.toString())
        _lyricsWordSegmentation.value = enabled
    }

    // ============ 行级歌词智能逐字 (Beta) ============

    private const val KEY_SMART_KARAOKE_LRC = "smart_karaoke_lrc_enabled"

    private val _smartKaraokeLrc = MutableStateFlow(
        settings.getString(KEY_SMART_KARAOKE_LRC)?.toBooleanStrictOrNull() ?: false
    )

    /**
     * 无逐字歌词的标准 LRC 是否开启智能逐字合成 (Beta)。默认关闭。
     */
    val smartKaraokeLrcFlow: StateFlow<Boolean> = _smartKaraokeLrc.asStateFlow()

    fun smartKaraokeLrc(): Boolean = _smartKaraokeLrc.value

    fun setSmartKaraokeLrc(enabled: Boolean) {
        settings.putString(KEY_SMART_KARAOKE_LRC, enabled.toString())
        _smartKaraokeLrc.value = enabled
        playback.setSmartKaraokeLrcEnabled(enabled)
    }

    /** 启动时把持久化的智能逐字歌词开关同步给播放控制器。 */
    fun syncSmartKaraokeLrc() {
        runCatching { playback.setSmartKaraokeLrcEnabled(smartKaraokeLrc()) }
    }

    // ============ 首次使用引导（持久化） ============

    private val _onboardingDone = MutableStateFlow(
        OnboardingVersionPolicy.isOnboardingDone(settings)
    )

    /** 是否已完成首次使用引导。[App] 用它决定起始页是引导还是主界面。 */
    val onboardingDoneFlow: StateFlow<Boolean> = _onboardingDone.asStateFlow()

    fun setOnboardingDone(done: Boolean = true) {
        OnboardingVersionPolicy.markOnboardingDone(
            storage = settings,
            done = done,
            currentVersionName = cp.player.app.version.AppVersion.versionName,
        )
        _onboardingDone.value = done
    }

    // ============ 音源隔离（持久化） ============

    private const val KEY_ISOLATION_SWITCH_ACCOUNT = "isolation_switch_account"

    private val _isolationSwitchAccount = MutableStateFlow(
        settings.getString(KEY_ISOLATION_SWITCH_ACCOUNT)?.toBooleanStrictOrNull() ?: true
    )

    /**
     * 切换音源时是否**同步切换到该音源自己的账号**（默认开）。
     *
     * Cookie 本来就是按音源分开存的（`cookie_<providerId>`），所以「隔离」只需要在
     * 切换的那一刻把资料重新拉一遍 —— 关掉它则表示切换后保留上一个音源的资料展示。
     */
    val isolationSwitchAccountFlow: StateFlow<Boolean> = _isolationSwitchAccount.asStateFlow()

    fun isolationSwitchAccount(): Boolean = _isolationSwitchAccount.value

    fun setIsolationSwitchAccount(enabled: Boolean) {
        settings.putString(KEY_ISOLATION_SWITCH_ACCOUNT, enabled.toString())
        _isolationSwitchAccount.value = enabled
    }

    private var coverColorTrackingStarted = false

    /**
     * 启动封面取色（幂等）：跟随当前曲目的封面变化更新 [coverSeedFlow]。
     *
     * 成本控制四层，缺一层都会卡（「压缩不卡顿」的落点）：
     * - **门控**：种子色只在来源是 [cp.player.app.ui.theme.ColorSource.COVER] 或
     *   [playerCoverScopeFlow] 允许迷你/大播放器取色时解码；流体色盘只在后者允许大播放器时解码。
     *   当来源非 COVER 且范围关闭时跳过解码，避免每换一首歌白白量化封面。
     * - **触发**：只在封面 URL **变化**时走一遍，并按 URL 命中
     *   [cp.player.app.ui.theme.CoverSeedCache]；同一首歌来回切不重算。
     * - **解码**：Coil 只解 [cp.player.app.ui.theme.CoverSampleSizePx]（112px）的缩略图，
     *   走它自己的内存 / 磁盘缓存，**不额外下载**。
     * - **线程**：解码 + 量化全程在 [Dispatchers.Default]（[modelScope]）上，
     *   绝不占用 `backendScope`（Main / 桌面 EDT）—— 那会直接卡出帧。
     *
     * 与 [colorSourceFlow] / [playerCoverScopeFlow] `combine` 而不是各自 collect：
     * 来源从 FIXED 切到 COVER、或范围切换为允许某个播放器时，必须**立刻**按当前曲目补一次取色
     * —— 此时封面 URL 并没有变化，只监听播放状态收不到事件。
     *
     * 同时负责**预热系统壁纸种子**（[wallpaperSeedFlow]）：那是「跟随封面但没在播放」
     * 的回退色。壁纸要读文件 + 解码（几十到几百毫秒），所以只能在这里的后台协程做，
     * 绝不能放进 `CpTheme` 的 composition —— 那会直接卡住首帧。
     */
    fun startCoverColorTracking() {
        if (coverColorTrackingStarted) return
        coverColorTrackingStarted = true
        modelScope.launch {
            combine(playback.state, colorSourceFlow, playerCoverScopeFlow) { st, source, scope ->
                // 全局主题（COVER）或迷你/大播放器局部配色需要种子色时才解码；
                // 折算成 null 顺手清掉上一次的种子色，避免关掉后旧配色残留。
                if (source == cp.player.app.ui.theme.ColorSource.COVER ||
                    scope.appliesToMini() ||
                    scope.appliesToFull()
                ) {
                    st.currentTrack?.coverUrl
                } else null
            }
                .distinctUntilChanged()
                // collectLatest：切歌时**取消**上一次还在跑的下载/解码。
                // 原先用 collect 是串行排队的 —— 快速连切 5 首就要等前 4 次解码跑完，
                // 用户看到的主题色是好几首之前的。dedup 也一并交给 distinctUntilChanged，
                // 不再需要跨 collect 共享的 `lastUrl` 可变状态。
                .collectLatest { url ->
                    if (url.isNullOrBlank()) {
                        _coverSeed.value = null
                        return@collectLatest
                    }
                    _coverSeed.value = resolveCoverSeed(url)
                }
        }
        modelScope.launch {
            // 大播放器色盘与全局主题来源无关，只由「播放器取色范围」决定：
            // 默认 FULL 保持历史行为；关闭时清空色盘并跳过解码。
            combine(playback.state, playerCoverScopeFlow) { st, scope ->
                if (scope.appliesToFull()) st.currentTrack?.coverUrl else null
            }
                .distinctUntilChanged()
                .collectLatest { url ->
                    if (url.isNullOrBlank()) {
                        _currentCoverFluidPalette.value = null
                        return@collectLatest
                    }
                    _currentCoverFluidPalette.value = resolveCoverFluidPalette(url)
                }
        }
        modelScope.launch {
            // 一个进程只尝试一次：壁纸在运行中不会变，失败（没有壁纸 / 是动态壁纸）
            // 也不该在用户每次切来源时重试一遍解码。
            var attempted = false
            colorSourceFlow.collect { source ->
                if (source != cp.player.app.ui.theme.ColorSource.COVER || attempted) return@collect
                attempted = true
                _wallpaperSeed.value =
                    runCatching { cp.player.app.ui.theme.platformWallpaperSeed() }.getOrNull()
            }
        }
        modelScope.launch {
            combine(
                customBackgroundEnabledFlow,
                customBackgroundScopeFlow,
                customBackgroundInterfaceImagePathFlow,
                customBackgroundPlayerImagePathFlow,
                customBackgroundColorExtractScopeFlow,
            ) { enabled, scope, interfacePath, playerPath, extractScope ->
                if (!enabled || !extractScope.appliesToInterface()) {
                    null
                } else {
                    val activeInterface = interfacePath?.takeIf { scope.appliesToInterface() && it.isNotBlank() }
                    val activePlayer = playerPath?.takeIf { scope.appliesToPlayer() && it.isNotBlank() }
                    activeInterface ?: activePlayer
                }
            }
                .distinctUntilChanged()
                .collectLatest { path ->
                    _customBackgroundInterfaceSeed.value = path?.let {
                        cp.player.app.ui.component.CustomBackgroundSeedCache.getOrExtract(it)
                    }
                }
        }
        modelScope.launch {
            combine(
                customBackgroundEnabledFlow,
                customBackgroundScopeFlow,
                customBackgroundPlayerImagePathFlow,
                customBackgroundInterfaceImagePathFlow,
                customBackgroundColorExtractScopeFlow,
            ) { enabled, scope, playerPath, interfacePath, extractScope ->
                if (!enabled || !extractScope.appliesToPlayer()) {
                    null
                } else {
                    val activePlayer = playerPath?.takeIf { scope.appliesToPlayer() && it.isNotBlank() }
                    val activeInterface = interfacePath?.takeIf { scope.appliesToInterface() && it.isNotBlank() }
                    activePlayer ?: activeInterface
                }
            }
                .distinctUntilChanged()
                .collectLatest { path ->
                    _customBackgroundPlayerColorSourcePath.value = path
                    _customBackgroundPlayerSeed.value = path?.let {
                        cp.player.app.ui.component.CustomBackgroundSeedCache.getOrExtract(it)
                    }
                }
        }
    }

    /** 取封面流体色盘：先查缓存，未命中才解码 + 提取。任何异常都退化为 null。 */
    private suspend fun resolveCoverFluidPalette(url: String): List<androidx.compose.ui.graphics.Color>? {
        cp.player.app.ui.theme.CoverFluidPaletteCache.get(url, dark = true)?.let { return it }
        val bitmap = runCatching {
            cp.player.app.ui.theme.loadCoverBitmap(
                url,
                cp.player.app.ui.theme.CoverSampleSizePx,
            )
        }.getOrNull()
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        if (bitmap == null) return null
        val darkPalette = runCatching {
            cp.player.app.ui.theme.extractCoverFluidPalette(bitmap, dark = true)
        }.getOrNull()
        val lightPalette = runCatching {
            cp.player.app.ui.theme.extractCoverFluidPalette(bitmap, dark = false)
        }.getOrNull()
        if (darkPalette != null) {
            cp.player.app.ui.theme.CoverFluidPaletteCache.put(url, dark = true, darkPalette)
        }
        if (lightPalette != null) {
            cp.player.app.ui.theme.CoverFluidPaletteCache.put(url, dark = false, lightPalette)
        }
        return darkPalette
    }

    /** 取封面种子色：先查缓存，未命中才解码 + 量化。任何异常都退化为 null。 */
    private suspend fun resolveCoverSeed(url: String): androidx.compose.ui.graphics.Color? {
        cp.player.app.ui.theme.CoverSeedCache.get(url)?.let { return it }
        val bitmap = runCatching {
            cp.player.app.ui.theme.loadCoverBitmap(
                url,
                cp.player.app.ui.theme.CoverSampleSizePx,
            )
        }.getOrNull()
        // `loadCoverBitmap` 内部的 runCatching 会把 CancellationException 也吞掉
        // （Coil 被取消时返回 null 而不是抛出）。若本次已被 collectLatest 取消，
        // 不主动停就会把「上一首的 null」写回 _coverSeed，覆盖掉新曲目的种子色。
        kotlinx.coroutines.currentCoroutineContext().ensureActive()
        if (bitmap == null) return null
        val seed = runCatching { cp.player.app.ui.theme.extractSeedColor(bitmap) }.getOrNull()
            ?: return null
        cp.player.app.ui.theme.CoverSeedCache.put(url, seed)
        return seed
    }

    // ============ 播放音质（持久化） ============
    //
    // 两套档位，按当前网络二选一生效：
    // - 默认音质（WiFi / 非计费网络）—— `playbackQuality()`；
    // - 移动数据音质（蜂窝 / 计费热点，仅 Android 有意义）—— `meteredPlaybackQuality()`。
    // 生效值由 `effectivePlaybackQuality()` 解析；网络类型变化时
    // App.kt 订阅 `networkMeteredChanges()` 调 `onNetworkMeteredChanged()` 重同步。
    // `setQuality` 只作用于**后续加载**的曲目，切换网络不打断正在播的歌。

    /**
     * 可选在线音质等级（**只有落盘用的 level**，不含展示名）。
     *
     * ⚠️ 这里刻意**不存**展示名：以前是 `level to "标准"` 的二元组，但 `AppModel` 是
     * `object`，构造这行代码时还没有语言状态 ⇒ 英文界面下拉里会并排出现中文词。
     * 展示名统一查 `QualityStrings.labelOf(level)`（见 `i18n` 包），
     * 两处（设置页下拉 / 缓存明细行）用同一份词表。
     */
    val qualityLevels: List<String> = listOf("standard", "exhigh", "lossless", "hires")

    /**
     * 前端展示用的音质项。
     * [key] 为音源上游参数，[targetQuality] 为映射的软件原生等级，[customLabel] 为音源自定义名称（若有）。
     */
    data class DisplayQualityOption(
        val key: String,
        val targetQuality: String,
        val customLabel: String? = null,
    )

    /**
     * 获取当前活跃音源可用的音质选项列表。
     * 若当前音源声明了 qualityOptions，转换为 [DisplayQualityOption] 列表；
     * 若未声明，回退到系统默认的 4 档原生音质。
     */
    fun currentQualityOptions(): List<DisplayQualityOption> {
        val options = activeProvider()?.qualityOptions
        if (!options.isNullOrEmpty()) {
            return options.map {
                DisplayQualityOption(
                    key = it.key,
                    targetQuality = it.targetQuality,
                    customLabel = it.label,
                )
            }
        }
        return qualityLevels.map {
            DisplayQualityOption(
                key = it,
                targetQuality = it,
                customLabel = null,
            )
        }
    }

    private val _playbackQuality = MutableStateFlow(playbackQuality())
    val playbackQualityFlow: StateFlow<String> = _playbackQuality.asStateFlow()

    fun playbackQuality(): String = settings.getString(KEY_PLAYBACK_QUALITY) ?: "exhigh"

    /** 设置在线播放音质并立即同步到播放控制器（作用于后续加载的曲目）。 */
    fun setPlaybackQuality(level: String) {
        settings.putString(KEY_PLAYBACK_QUALITY, level)
        _playbackQuality.value = level
        runCatching { playback.setQuality(effectivePlaybackQuality()) }
    }

    private val _meteredPlaybackQuality = MutableStateFlow(meteredPlaybackQuality())
    val meteredPlaybackQualityFlow: StateFlow<String> = _meteredPlaybackQuality.asStateFlow()

    /** 移动数据（计费网络：蜂窝 / 热点）下的音质档位。默认「标准」省流量。 */
    fun meteredPlaybackQuality(): String =
        settings.getString(KEY_METERED_PLAYBACK_QUALITY) ?: "standard"

    /** 设置移动数据音质；若当前正在计费网络，立即同步到播放控制器。 */
    fun setMeteredPlaybackQuality(level: String) {
        settings.putString(KEY_METERED_PLAYBACK_QUALITY, level)
        _meteredPlaybackQuality.value = level
        runCatching { playback.setQuality(effectivePlaybackQuality()) }
    }

    /**
     * 当前网络是否按计费网络处理（蜂窝 / 热点）。
     * 初始值由 App.kt 订阅 `networkMeteredChanges()` 的首发射纠正。
     */
    private val _networkMetered = MutableStateFlow(false)

    /** 按当前网络类型解析生效音质：计费网络用移动数据音质，其余用默认音质。 */
    fun effectivePlaybackQuality(): String =
        if (_networkMetered.value) meteredPlaybackQuality() else playbackQuality()

    /** 网络计费状态变化回调：更新内部状态，并把生效音质同步给播放控制器。 */
    fun onNetworkMeteredChanged(metered: Boolean) {
        if (_networkMetered.value == metered) return
        _networkMetered.value = metered
        syncPlaybackQuality()
    }

    /** 启动时把持久化音质同步给播放控制器。 */
    fun syncPlaybackQuality() {
        runCatching { playback.setQuality(effectivePlaybackQuality()) }
    }

    // ============ 歌词来源（持久化，对齐旧版三档模式） ============

    private val _lyricsSourceMode =
        MutableStateFlow(cp.player.core.api.LyricsSourceMode.fromKey(settings.getString(cp.player.core.api.LyricsSourceMode.SETTINGS_KEY)))
    val lyricsSourceModeFlow: StateFlow<cp.player.core.api.LyricsSourceMode> = _lyricsSourceMode.asStateFlow()

    fun lyricsSourceMode(): cp.player.core.api.LyricsSourceMode =
        cp.player.core.api.LyricsSourceMode.fromKey(settings.getString(cp.player.core.api.LyricsSourceMode.SETTINGS_KEY))

    /** 修改歌词来源模式。取词时现读，对下一次刷新歌词生效。 */
    fun setLyricsSourceMode(mode: cp.player.core.api.LyricsSourceMode) {
        settings.putString(cp.player.core.api.LyricsSourceMode.SETTINGS_KEY, mode.key)
        _lyricsSourceMode.value = mode
    }

    /**
     * 歌词来源注册表（统一来源体系）。
     *
     * 取代 [lyricsSourceMode] 成为**取词顺序的唯一事实源**：内置三源（边车 / AMLL / 音源）
     * 与第三方插件在同一个可排序列表里。旧模式键只在首次迁移时被读一次。
     */
    val lyricsSources: cp.player.core.lyrics.LyricsSourceRegistry
        get() = backend.lyricsSourceRegistry

    // ============ 桌面快捷键（持久化，桌面端消费） ============
    //
    // 动作清单与默认键位全部声明在 `cp.player.app.shortcut.ShortcutAction`，这里只管三件事：
    // ① 把用户改过的绑定落盘（键名 `shortcut_<actionId>`）；
    // ② 把「生效绑定」暴露成流，供设置页渲染；
    // ③ 给窗口级按键回调做一次「事件 → 动作」匹配。
    //
    // 三种存储状态必须分清（理由见 `UNBOUND_SHORTCUT_MARKER` 的 KDoc）：
    // - 没有记录   → 走 `defaultBinding`（将来调默认键位，这类用户跟着变）；
    // - `unbound`  → 用户明确解绑，**不再**回落到默认；
    // - 其它字符串 → 解析出的自定义绑定，解析失败才回落到默认。

    private const val KEY_SHORTCUT_PREFIX = "shortcut_"
    private const val KEY_KEYBOARD_SHORTCUTS_ENABLED = "keyboard_shortcuts_enabled"

    private val _keyboardShortcutsEnabled = MutableStateFlow(
        settings.getString(KEY_KEYBOARD_SHORTCUTS_ENABLED)?.toBooleanStrictOrNull() ?: true,
    )
    val keyboardShortcutsEnabledFlow: StateFlow<Boolean> = _keyboardShortcutsEnabled.asStateFlow()

    fun isKeyboardShortcutsEnabled(): Boolean = _keyboardShortcutsEnabled.value

    fun setKeyboardShortcutsEnabled(enabled: Boolean) {
        settings.putString(KEY_KEYBOARD_SHORTCUTS_ENABLED, enabled.toString())
        _keyboardShortcutsEnabled.value = enabled
    }

    /** 生效绑定（action id → 绑定；值为 null 表示该动作已解绑）。 */
    private val _shortcutBindings = MutableStateFlow(resolveShortcutBindings())
    val shortcutBindingsFlow: StateFlow<Map<String, ShortcutBinding?>> = _shortcutBindings.asStateFlow()

    private fun resolveShortcutBindings(): Map<String, ShortcutBinding?> =
        ShortcutAction.entries.associate { action -> action.id to shortcutBinding(action) }

    /** 某个动作当前生效的绑定；null 表示未绑定。 */
    fun shortcutBinding(action: ShortcutAction): ShortcutBinding? {
        val fallback = action.defaultBindingFor()
        val raw = settings.getString(KEY_SHORTCUT_PREFIX + action.id)
            ?: return fallback
        if (raw == UNBOUND_SHORTCUT_MARKER) return null
        return ShortcutBinding.parse(raw) ?: fallback
    }

    fun setShortcutBinding(action: ShortcutAction, binding: ShortcutBinding) {
        settings.putString(KEY_SHORTCUT_PREFIX + action.id, binding.serialize())
        _shortcutBindings.value = resolveShortcutBindings()
    }

    /** 解绑（**不是**恢复默认：用户按「清除绑定」是想关掉它，不该把它又变回来）。 */
    fun unbindShortcut(action: ShortcutAction) {
        settings.putString(KEY_SHORTCUT_PREFIX + action.id, UNBOUND_SHORTCUT_MARKER)
        _shortcutBindings.value = resolveShortcutBindings()
    }

    /** 单个动作恢复默认键位。 */
    fun resetShortcut(action: ShortcutAction) {
        settings.remove(KEY_SHORTCUT_PREFIX + action.id)
        _shortcutBindings.value = resolveShortcutBindings()
    }

    /** 全部动作恢复默认键位。 */
    fun resetAllShortcuts() {
        ShortcutAction.entries.forEach { settings.remove(KEY_SHORTCUT_PREFIX + it.id) }
        _shortcutBindings.value = resolveShortcutBindings()
    }

    /**
     * 把一次按键事件匹配成动作；无命中返回 null。
     *
     * 全等匹配（见 [ShortcutBinding.matches]）⇒ 不需要像旧的硬编码 `when` 那样
     * 靠「把更长的组合排在前面」来防止 `Ctrl+Shift+←` 被 `Ctrl+←` 抢走。
     * 多个动作绑到同一个组合时取**声明顺序靠前**的那个（设置页会把冲突标出来）。
     */
    fun matchShortcut(event: KeyEvent): ShortcutAction? {
        val bindings = _shortcutBindings.value
        return ShortcutAction.entries.firstOrNull { action ->
            bindings[action.id]?.matches(event) == true
        }
    }

    // ============ 本地服务器输出 + 外部推送（持久化） ============

    private val _localServerConfig = MutableStateFlow(LocalServerConfigStore.read(settings))

    /** 输出配置流（设置页开关 / 端口 / 接收端地址绑定）。 */
    val localServerConfigFlow: StateFlow<LocalServerConfig> = _localServerConfig.asStateFlow()

    /** 流输出服务状态（监听地址 / 启动错误），由后端转发。 */
    val localServerStatus: StateFlow<LocalServerStatus> get() = backend.localServerStatus

    /** 最近一次推送结果（UI 展示成败）。 */
    val lastPushResult: StateFlow<cp.player.core.control.PushResult?> get() = backend.lastPushResult

    /** 当前配置快照。 */
    fun localServerConfig(): LocalServerConfig = _localServerConfig.value

    /**
     * 启用/停用本地服务器输出。
     *
     * 首次启用时自动生成访问令牌——一旦监听在 `0.0.0.0`，没有令牌等于把
     * 本机音频流暴露给同网段任何人。
     */
    fun setLocalServerEnabled(enabled: Boolean) {
        val current = _localServerConfig.value
        val token = if (enabled && current.accessToken.isBlank()) {
            LocalServerConfigStore.ensureToken(settings)
        } else {
            current.accessToken
        }
        updateLocalServer(current.copy(enabled = enabled, accessToken = token))
    }

    /** 设置音频输出目标：本机声卡 / 只做服务器（本机静音）。 */
    fun setOutputMode(mode: OutputMode) {
        updateLocalServer(_localServerConfig.value.copy(outputMode = mode))
    }

    /** 设置流输出绑定地址（[LocalServerConfig.BIND_LOOPBACK] 或 [LocalServerConfig.BIND_ALL]）。 */
    fun setLocalServerBind(address: String) {
        if (address !in LocalServerConfig.BIND_OPTIONS) return
        updateLocalServer(_localServerConfig.value.copy(bindAddress = address))
    }

    /** 设置流输出端口（非法值回退默认）。 */
    fun setLocalServerStreamPort(port: Int) {
        updateLocalServer(
            _localServerConfig.value.copy(
                streamPort = LocalServerConfig.normalizePort(port, LocalServerConfig.DEFAULT_STREAM_PORT),
            )
        )
    }

    /** 设置接收端基地址（如 `http://127.0.0.1:8420`）。 */
    fun setReceiverBaseUrl(url: String) {
        updateLocalServer(_localServerConfig.value.copy(receiverBaseUrl = url.trim()))
    }

    /** 曲目变化时是否自动推送到接收端。 */
    fun setPushEnabled(enabled: Boolean) {
        updateLocalServer(_localServerConfig.value.copy(pushEnabled = enabled))
    }

    /** 是否开放媒体面（`/stream`）。默认开，关掉后接收端拉流会得到 403。 */
    fun setExposeStream(enabled: Boolean) {
        updateLocalServer(_localServerConfig.value.copy(exposeStream = enabled))
    }

    /**
     * 是否开放数据面（`/api/v1/...`）。**默认关**，因为它扩大了攻击面。
     *
     * 打开时顺带**确保令牌存在**：非回环绑定下没有令牌 = 数据面全部 401，
     * 而用户看到的只是「明明打开了却连不上」，很难联想到要去重新生成令牌。
     * 与 [setLocalServerEnabled] 同一处理。
     */
    fun setExposeDataApi(enabled: Boolean) {
        val current = _localServerConfig.value
        val token = if (enabled && current.accessToken.isBlank()) {
            LocalServerConfigStore.ensureToken(settings)
        } else {
            current.accessToken
        }
        updateLocalServer(current.copy(exposeDataApi = enabled, accessToken = token))
    }

    /**
     * 是否允许远程播控写操作（`/api/v1/playback/...`）。**默认关**。
     *
     * ⚠️ 端点本身尚未实现（Phase 3）。开关先落配置，是为了让「用户可以预先决定
     * 要不要开放播控」这件事与实现解耦；在端点落地前打开它**不会**有任何效果。
     */
    fun setAllowRemoteControl(enabled: Boolean) {
        updateLocalServer(_localServerConfig.value.copy(allowRemoteControl = enabled))
    }

    /** 重新生成访问令牌，返回新值。 */
    fun regenerateLocalServerToken(): String {
        val token = LocalServerConfigStore.regenerateToken(settings)
        updateLocalServer(_localServerConfig.value.copy(accessToken = token))
        return token
    }

    /**
     * 按持久化配置恢复（应用启动时调用，幂等）。
     *
     * 关闭状态不做任何事，因此不会占用端口。
     */
    fun restoreLocalServer() {
        val config = _localServerConfig.value
        if (config.enabled) runCatching { backend.applyOutputConfig(config) }
    }

    // ============ 歌词投放（词幕 / SuperLyric / 超级岛 / 锁屏岛 …） ============

    private val _lyricPushConfig = MutableStateFlow(LyricPushConfigStore.read(settings))

    /** 歌词投放配置流（设置页所有开关读它）。 */
    val lyricPushConfigFlow: StateFlow<LyricPushConfig> = _lyricPushConfig.asStateFlow()

    /** 当前配置快照（非 Compose 调用方用）。 */
    fun lyricPushConfig(): LyricPushConfig = _lyricPushConfig.value

    /**
     * 按持久化配置恢复投放（应用启动时调用）。
     *
     * 全关时不做任何事 —— 这同时是「不引入任何多余 IPC / 通知」的保证：
     * 未启用任何渠道的用户，投放入口连频道注册都不会发生。
     */
    fun restoreLyricPush() {
        val config = _lyricPushConfig.value
        if (config.anyEnabled) runCatching { backend.applyLyricPushConfig(config) }
    }

    fun setLyriconEnabled(enabled: Boolean) =
        updateLyricPush(_lyricPushConfig.value.copy(lyriconEnabled = enabled))

    fun setLyriconSecondary(mode: LyricSecondaryMode) =
        updateLyricPush(_lyricPushConfig.value.copy(lyriconSecondary = mode))

    fun setSuperLyricEnabled(enabled: Boolean) =
        updateLyricPush(_lyricPushConfig.value.copy(superLyricEnabled = enabled))

    fun setSuperLyricSecondary(mode: LyricSecondaryMode) =
        updateLyricPush(_lyricPushConfig.value.copy(superLyricSecondary = mode))

    fun setLyricGetterEnabled(enabled: Boolean) =
        updateLyricPush(_lyricPushConfig.value.copy(lyricGetterEnabled = enabled))

    fun setXiaomiSuperIslandEnabled(enabled: Boolean) =
        updateLyricPush(_lyricPushConfig.value.copy(xiaomiSuperIslandEnabled = enabled))

    /** 超级岛外观：整份替换（`sanitized()` 由 store 落盘时统一做）。 */
    fun setXiaomiSuperIsland(config: XiaomiSuperIslandConfig) =
        updateLyricPush(_lyricPushConfig.value.copy(xiaomiSuperIsland = config))

    fun setColorOsEnabled(enabled: Boolean) =
        updateLyricPush(_lyricPushConfig.value.copy(colorOsEnabled = enabled))

    fun setColorOsMode(mode: OPlusLyricMode) =
        updateLyricPush(_lyricPushConfig.value.copy(colorOsMode = mode))

    fun setStatusBarLyricEnabled(enabled: Boolean) =
        updateLyricPush(_lyricPushConfig.value.copy(statusBarLyricEnabled = enabled))

    fun setStatusBarSecondary(mode: LyricSecondaryMode) =
        updateLyricPush(_lyricPushConfig.value.copy(statusBarSecondary = mode))

    fun setHeadsUpLyricEnabled(enabled: Boolean) =
        updateLyricPush(_lyricPushConfig.value.copy(headsUpLyricEnabled = enabled))

    fun setLiveUpdateEnabled(enabled: Boolean) =
        updateLyricPush(_lyricPushConfig.value.copy(liveUpdateEnabled = enabled))

    fun setLiveUpdateContent(mode: LyricContentMode) =
        updateLyricPush(_lyricPushConfig.value.copy(liveUpdateContent = mode))

    fun setLiveUpdateDisplay(mode: LiveUpdateDisplayMode) =
        updateLyricPush(_lyricPushConfig.value.copy(liveUpdateDisplay = mode))

    fun setLiveUpdateSecondary(mode: LiveUpdateSecondaryMode) =
        updateLyricPush(_lyricPushConfig.value.copy(liveUpdateSecondary = mode))

    fun setMediaNotificationLyricEnabled(enabled: Boolean) =
        updateLyricPush(_lyricPushConfig.value.copy(mediaNotificationLyricEnabled = enabled))

    fun setMediaNotificationSecondary(mode: LyricSecondaryMode) =
        updateLyricPush(_lyricPushConfig.value.copy(mediaNotificationSecondary = mode))

    /** 写盘 + 更新流 + 应用到后端。 */
    private fun updateLyricPush(config: LyricPushConfig) {
        LyricPushConfigStore.write(settings, config)
        _lyricPushConfig.value = config
        runCatching { backend.applyLyricPushConfig(config) }
    }

    // ---- 推送动作（供设置页手动触发） ----

    /** 探测接收端是否在线。 */
    fun probeReceiver(onResult: (cp.player.core.control.PushResult) -> Unit) {
        modelScope.launch { onResult(backend.probeReceiver()) }
    }

    /** 手动推送当前曲目。 */
    fun pushCurrentTrack(onResult: (cp.player.core.control.PushResult) -> Unit) {
        modelScope.launch { onResult(backend.pushCurrentTrack()) }
    }

    /** 手动推送当前队列。 */
    fun pushQueueToReceiver(onResult: (cp.player.core.control.PushResult) -> Unit) {
        modelScope.launch { onResult(backend.pushQueue()) }
    }

    /** 写盘 + 更新流 + 应用到后端。 */
    private fun updateLocalServer(config: LocalServerConfig) {
        LocalServerConfigStore.write(settings, config)
        _localServerConfig.value = config
        runCatching { backend.applyOutputConfig(config) }
    }

    // ============ 下载与本地媒体（转发后端门面） ============

    /** 媒体下载管理门面（前端唯一下载入口）。 */
    val downloads get() = backend.downloadManager

    /** 本地媒体源（扫描 / 导入 / 下载产物登记）。 */
    val localMedia get() = backend.localMedia

    // ============ 本地模式（一个音源都没导入时的「勉强可用」态） ============
    //
    // 音源插件是可选的：本机曲库（扫描 / 导入 / 下载产物）不依赖任何音源即可播放。
    // 但此前的路径把它做成了硬阻塞 —— 无音源时引导页不许进主界面，`startDestination`
    // 又会把已跑过引导的用户反复弹回引导页。这里是 UI 侧统一判据：
    // 首页 / 搜索 / 播放页据此退化到本地数据，而不是甩一片请求失败的红字。
    //
    // ⚠️ 与 `isFirstRun`（`getAvailableProviders().isEmpty()`）不同：那个是「**从未导入过**
    // 任何音源文件」，即使已经全部删除；这里看的是**当前有没有可用音源**——启动恢复后
    // 会由 NoProvider 迁移到 Ready，本地模式据此自动退出。

    /** 当前是否处于本地模式（没有任何音源，只能播本机媒体）。 */
    val isLocalOnlyFlow: StateFlow<Boolean> by lazy {
        backend.activeProviderFlow
            .map { it == null }
            .distinctUntilChanged()
            .stateIn(scope = modelScope, started = kotlinx.coroutines.flow.SharingStarted.Eagerly, initialValue = backend.activeProviderFlow.value == null)
    }

    /** 本地模式下的 mediaId → 文件路径；非本地 mediaId 返回 null。 */
    fun localPathOfMediaId(mediaId: String?): String? {
        if (mediaId.isNullOrBlank()) return null
        val parsed = runCatching { cp.player.core.music.CPMediaId.parse(mediaId) }.getOrNull()
            ?: return null
        if (parsed.providerId != "local") return null
        return parsed.resourceId
    }

    /**
     * 当前曲目的「红心」状态，**本地曲按路径查本地收藏**（其余同播放页原逻辑）。
     *
     * 播放页的 `PlaybackState.isFavorite` 只反映音源的 `likeSong`；本地曲没有在线 id，
     * 恒为 false —— 点红心毫无反应。这里把两套合并成一个流，UI 只读它即可。
     */
    val currentFavoriteFlow: StateFlow<Boolean> by lazy {
        combine(
            playback.state,
            runCatching { localMedia.favorites.paths }.getOrElse { kotlinx.coroutines.flow.flowOf(emptySet()) },
        ) { st, paths ->
            val id = st.currentTrack?.id
            val localPath = localPathOfMediaId(id)
            if (localPath != null) localPath in paths else st.isFavorite
        }.stateIn(scope = modelScope, started = kotlinx.coroutines.flow.SharingStarted.Eagerly, initialValue = playback.state.value.isFavorite)
    }

    /**
     * 切换某条 mediaId 的红心：**本地曲写本地收藏，其余走音源**。
     *
     * 本地分支顺手发一条提示（音源分支由播放控制器自己提示）。
     */
    fun toggleFavoriteOf(mediaId: String?) {
        val localPath = localPathOfMediaId(mediaId)
        if (localPath != null) {
            val now = runCatching { localMedia.favorites.toggle(localPath) }.getOrDefault(false)
            cp.player.app.ui.util.UiEvents.notify(if (now) "已收藏" else "已取消收藏")
            return
        }
        if (mediaId.isNullOrBlank()) return
        modelScope.launch { playback.toggleFavoriteFor(mediaId) }
    }

    // ============ 下载目录（持久化，key 与 DownloadConfig 保持一致） ============

    /** SettingsStorage key：自定义下载根目录（与 [cp.player.core.download.DownloadConfig.KEY_DOWNLOAD_ROOT_DIR] 同值）。 */
    val KEY_DOWNLOAD_DIR: String = cp.player.core.download.DownloadConfig.KEY_DOWNLOAD_ROOT_DIR

    /** 下载管理器的配置实例（优先经 DownloadConfig 读写；装配异常时为 null）。 */
    private val downloadConfig: cp.player.core.download.DownloadConfig?
        get() = runCatching { downloads as? cp.player.core.download.MediaDownloadManagerImpl }
            .getOrNull()?.config

    private val _downloadDir = MutableStateFlow(downloadDir())
    val downloadDirFlow: StateFlow<String> = _downloadDir.asStateFlow()

    /** 当前下载目录（自定义优先，缺省平台默认下载目录）。 */
    fun downloadDir(): String =
        settings.getString(KEY_DOWNLOAD_DIR)?.takeIf { it.isNotBlank() }
            ?: downloadConfig?.rootDir
            ?: ""

    /** 更新下载根目录（经 DownloadConfig 写入，仅对后续下载生效）。 */
    fun setDownloadDir(path: String) {
        val cfg = downloadConfig
        if (cfg != null) cfg.setRootDir(path.takeIf { it.isNotBlank() })
        else settings.putString(KEY_DOWNLOAD_DIR, path)
        _downloadDir.value = downloadDir()
    }

    // ============ 下载封装（mediaId 解析 + 入队 + 提示） ============

    /** 把裸 id 解析为完整 mediaId（已含 scheme 时原样返回）。 */
    private fun resolveDownloadMediaId(id: String): String =
        if (id.contains("://")) id else "${activeProviderId()}://song/$id"

    /** 该 id（裸 id 或完整 mediaId）对应媒体是否已下载完成。 */
    fun isDownloaded(mediaId: String): Boolean =
        runCatching { downloads.isDownloaded(resolveDownloadMediaId(mediaId)) }.getOrDefault(false)

    /** 取消下载任务。 */
    fun cancelDownload(id: String) {
        runCatching { downloads.cancel(id) }
    }

    /** 下载单首歌曲（解析 mediaId/title/artist/coverUrl，AUDIO 入队）并提示「已加入下载」。 */
    fun downloadTrack(track: cp.player.core.music.TrackSummary, level: String = playbackQuality()) {
        modelScope.launch(cp.player.core.util.PlatformDispatchers.IO) {
            val task = runCatchingExceptCancellation {
                downloads.enqueue(
                    mediaId = resolveDownloadMediaId(track.id),
                    title = track.name,
                    artist = track.artist,
                    coverUrl = track.coverUrl,
                    mediaType = cp.player.core.media.MediaType.AUDIO,
                    level = level,
                    album = track.album,
                    durationMs = track.durationMs,
                )
            }.getOrNull()
            // 命中同音质缓存时 enqueue 会直接返回一个「已完成、来自缓存」的任务：
            // 这时说「已加入下载」会让人以为还在后台排队，得说清它已经好了。
            cp.player.app.platform.sendPlatformToast(
                when {
                    task == null -> "加入下载失败"
                    task.fromCache -> "已从歌曲缓存转为下载"
                    else -> "已加入下载"
                }
            )
        }
    }

    /** 批量入队下载（歌单「全部下载」用），完成后 toast 报告入队数量。 */
    fun downloadTracks(tracks: List<cp.player.core.music.TrackSummary>, level: String = playbackQuality()) {
        if (tracks.isEmpty()) {
            cp.player.app.platform.sendPlatformToast("没有可下载的歌曲")
            return
        }
        modelScope.launch(cp.player.core.util.PlatformDispatchers.IO) {
            var count = 0
            var fromCache = 0
            tracks.forEach { track ->
                val task = runCatchingExceptCancellation {
                    downloads.enqueue(
                        mediaId = resolveDownloadMediaId(track.id),
                        title = track.name,
                        artist = track.artist,
                        coverUrl = track.coverUrl,
                        mediaType = cp.player.core.media.MediaType.AUDIO,
                        level = level,
                        album = track.album,
                        durationMs = track.durationMs,
                    )
                }.getOrNull()
                if (task != null) {
                    count++
                    // 命中同音质缓存的那些已经直接落地了，单独报一句，
                    // 否则用户会以为这 N 首都在排队等网络。
                    if (task.fromCache) fromCache++
                }
            }
            val message = if (fromCache > 0) "已加入 $count 首下载（$fromCache 首来自缓存）" else "已加入 $count 首下载"
            cp.player.app.platform.sendPlatformToast(message)
            cp.player.app.ui.util.UiEvents.notify(message)
        }
    }

    // ============ 当前用户资料 ============

    data class UserProfile(
        val uid: Long,
        val nickname: String,
        val avatarUrl: String,
        val resourceId: String = uid.toString(),
        val accountType: String? = null,
        val expiresAtEpochMs: Long? = null,
    )

    private val _userProfile = MutableStateFlow<UserProfile?>(null)
    val userProfileFlow: StateFlow<UserProfile?> = _userProfile.asStateFlow()

    private var profileRefreshJob: kotlinx.coroutines.Job? = null

    /** 在途的未读数刷新（见 [refreshUnreadMessages]）。 */
    private var unreadRefreshJob: kotlinx.coroutines.Job? = null


    /**
     * 从本地持久化的 [cp.player.app.auth.AccountStore] 恢复当前音源的已保存账号资料。
     * 用于冷启动、弱网或离线时秒级恢复身份，避免界面闪烁或误显示「未登录」。
     */
    fun getCachedUserProfile(): UserProfile? {
        val pId = activeProvider()?.id ?: activeProviderId()
        val activeUid = cp.player.app.auth.AccountStore.activeUid(pId) ?: return null
        val saved = cp.player.app.auth.AccountStore.list(pId).firstOrNull { it.uid == activeUid } ?: return null
        return UserProfile(
            uid = saved.uid.toLongOrNull() ?: 0L,
            resourceId = saved.uid,
            nickname = saved.nickname,
            avatarUrl = saved.avatarUrl,
            accountType = saved.accountType,
            expiresAtEpochMs = saved.expiresAtEpochMs,
        )
    }

    /**
     * 拉取当前登录用户资料（uid/昵称/头像），并顺带刷新收藏列表。
     * 弱网/离线时自动保留缓存资料；仅在明确登出或鉴权彻底失效时清空资料。可在 App 启动、登录成功、登出后调用。
     */
    fun refreshUserProfile() {
        profileRefreshJob?.cancel()
        if (activeProvider() == null) {
            unreadRefreshJob?.cancel()
            unreadRefreshJob = null
            _userProfile.value = null
            _unreadMessages.value = 0
            syncMessageWatch()
            return
        }
        // 弱网离线优化：不清空既有资料，若当前尚未加载资料则先从 AccountStore 恢复缓存，
        // 确保离线或弱网启动时不会闪烁或显示「未登录」。
        if (_userProfile.value == null) {
            _userProfile.value = getCachedUserProfile()
        }
        profileRefreshJob = modelScope.launch(cp.player.core.util.PlatformDispatchers.IO) {
            refreshUserProfileAwait()
        }
    }

    /**
     * [refreshUserProfile] 的可挂起版本：登录/登出流程需要**拿到这次拉取的结果**
     * （多账号管理要把 uid/昵称/头像连同 cookie 一起存起来），所以把「取资料」拆出来。
     *
     * 离线或弱网时返回已缓存资料；未登录（或服务端明确无会话）时返回 null。
     */
    suspend fun refreshUserProfileAwait(): UserProfile? {
        val provider = activeProvider()
        if (provider == null) {
            unreadRefreshJob?.cancel()
            unreadRefreshJob = null
            val previousUid = _userProfile.value?.resourceId
            _userProfile.value = null
            if (profileResolvedOnce && previousUid != null) bumpAccountGeneration()
            profileResolvedOnce = true
            _unreadMessages.value = 0
            syncMessageWatch()
            return null
        }
        val generation = sourceGeneration.value
        val credentialRevision = cookieStorage.revision(provider.id, "default")
        var accountCheck: LoginSessionCheck = LoginSessionCheck.Unavailable
        val profile = try {
            when (val result = backend.unifiedSource.getCurrentAccount()) {
                is BackendResult.Success -> result.data
                    .also { accountCheck = if (it.loggedIn) LoginSessionCheck.LoggedIn else LoginSessionCheck.LoggedOut }
                    .takeIf { it.loggedIn }
                    ?.let { session ->
                        val uid = session.userId ?: return@let null
                        UserProfile(
                            uid = uid.toLongOrNull() ?: 0L,
                            resourceId = uid,
                            nickname = session.nickname.orEmpty(),
                            avatarUrl = session.avatarUrl.orEmpty(),
                            accountType = session.accountType,
                            expiresAtEpochMs = session.expiresAtEpochMs,
                        )
                    }
                is BackendResult.Error -> {
                    accountCheck = result.toLoginSessionCheck()
                    null
                }
                is BackendResult.Unsupported -> null
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }

        currentCoroutineContext().ensureActive()
        if (activeProvider() !== provider || sourceGeneration.value != generation ||
            cookieStorage.revision(provider.id, "default") != credentialRevision) return null
        if (accountCheck == LoginSessionCheck.LoggedOut) {
            cp.player.app.auth.AccountStore.setActive(provider.id, null)
        } else if (accountCheck == LoginSessionCheck.LoggedIn && profile != null) {
            cp.player.app.auth.AccountStore.updateCachedProfile(
                providerId = provider.id,
                uid = profile.resourceId,
                nickname = profile.nickname,
                avatarUrl = profile.avatarUrl,
                accountType = profile.accountType,
                expiresAtEpochMs = profile.expiresAtEpochMs,
            )
        }
        val finalProfile = when (accountCheck) {
            LoginSessionCheck.NetworkError -> _userProfile.value ?: getCachedUserProfile()
            LoginSessionCheck.Unavailable -> _userProfile.value
            else -> profile
        }
        publishUserProfile(finalProfile, refreshUnread = accountCheck == LoginSessionCheck.LoggedIn)
        return finalProfile
    }

    internal suspend fun publishVerifiedAccount(profile: UserProfile) {
        profileRefreshJob?.cancel()
        publishUserProfile(profile, refreshUnread = true)
    }

    internal suspend fun publishSignedOutAccount(providerId: String) {
        profileRefreshJob?.cancel()
        cp.player.app.auth.AccountStore.setActive(providerId, null)
        publishUserProfile(null, refreshUnread = false)
    }

    private suspend fun publishUserProfile(finalProfile: UserProfile?, refreshUnread: Boolean) {
        val previousUid = _userProfile.value?.resourceId
        _userProfile.value = finalProfile
        // 换人了 ⇒ 发一次账号代际（见 [accountGeneration]）。首次恢复不算：
        // 那一刻各页面首屏还在用同一份 cookie 拉数据，多发一次就是白拉一遍。
        if (profileResolvedOnce && previousUid != finalProfile?.resourceId) bumpAccountGeneration()
        profileResolvedOnce = true
        // 未读私信数同样绑定账号：登出 / 切号后角标必须跟着变，否则会留着上一个账号的数字。
        if (finalProfile != null) {
            if (refreshUnread) refreshUnreadMessages()
        } else {
            clearUnreadMessages()
        }
        // 私信轮询同样绑定账号（未登录时必须停）。
        syncMessageWatch()
        runCatchingExceptCancellation { playback.refreshFavorites() }
    }

    /**
     * 未读私信数（侧栏 / 顶栏角标）。
     *
     * 由 [refreshUnreadMessages] 主动拉取，**不做轮询** —— 这个值只在「应用启动 / 登录成功 /
     * 打开消息页」这几个时点有意义，后台定时打 `pl/count` 只是白白占连接。
     */
    private val _unreadMessages = MutableStateFlow(0)
    val unreadMessagesFlow: StateFlow<Int> = _unreadMessages.asStateFlow()

    fun refreshUnreadMessages() {
        // 取消在途的旧请求：切号/登出瞬间，上一个账号的慢响应不能覆盖新状态
        // （与 refreshUserProfile 的 profileRefreshJob 同一模式）。
        unreadRefreshJob?.cancel()
        val provider = activeProvider() ?: return
        val generation = sourceGeneration.value
        val uid = userProfileFlow.value?.uid ?: return
        if (hideMessagesEntry() ||
            socialAvailability(SocialFeature.Unread) != SocialAvailability.Available ||
            socialAvailability(SocialFeature.Inbox) != SocialAvailability.Available
        ) return
        unreadRefreshJob = modelScope.launch {
            val count = kotlinx.coroutines.withContext(cp.player.core.util.PlatformDispatchers.IO) {
                runCatching { socialRepository.getUnreadCount() }.getOrDefault(0)
            }
            if (activeProvider() === provider && sourceGeneration.value == generation &&
                userProfileFlow.value?.uid == uid && !hideMessagesEntry()
            ) _unreadMessages.value = count
        }
    }

    fun clearUnreadMessages() {
        unreadRefreshJob?.cancel()
        _unreadMessages.value = 0
    }

    // ============ 私信新消息通知（本地轮询 → 系统通知） ============

    /**
     * 通知偏好（订阅表 / 提醒游标 / 首次引导标志）。
     *
     * ⚠️ 用 `by lazy` 而不是 `get()` —— 与 [settings] 同一个理由：桌面实现每次写入
     * **全量回写**整个文件，同 namespace 上多个实例会互相覆盖。
     */
    val messageNotifyPrefs: cp.player.app.notify.MessageNotifyPrefs by lazy {
        cp.player.app.notify.MessageNotifyPrefs(settings)
    }

    /**
     * 私信轮询服务。
     *
     * 挂在应用级 [modelScope]（不绑 Compose）—— 「有没有人给我发消息」这件事
     * 不该因为用户切到别的页面就停掉。**默认不启动**：见 [syncMessageWatch] 的三条闸门。
     */
    private val messageWatch: cp.player.app.notify.MessageWatchService by lazy {
        cp.player.app.notify.MessageWatchService(
            prefs = messageNotifyPrefs,
            providerId = { activeProviderId() },
            // 未登录就没有私信可谈 —— 也顺手挡住「登出瞬间旧账号的慢响应」。
            isReady = { userProfileFlow.value != null },
            fetchContacts = {
                when (val result = socialRepository.getContacts()) {
                    is cp.player.core.BackendResult.Success -> result.data
                    else -> emptyList()
                }
            },
            post = { cp.player.app.platform.postMessageNotification(it) },
        )
    }

    /**
     * 按当前状态起停轮询。**这是唯一的开关点** —— 登录态 / 总开关 / 订阅数
     * 任何一处变化都要调它，否则会出现「关掉了还在轮询」或「开了却不响」。
     *
     * 三条闸门缺一不可：
     * 1. 已登录（没账号谈不上私信）；
     * 2. 总开关开着（默认 false ⇒ 默认零请求）；
     * 3. 该音源至少有一个订阅（没有目标就不该占连接）。
     */
    fun syncMessageWatch() {
        messageWatch.sync(modelScope)
    }

    /** 该联系人是否已开启新消息通知（当前音源下）。 */
    fun isMessageNotifySubscribed(uid: Long): Boolean =
        messageNotifyPrefs.isSubscribed(activeProviderId(), uid)

    /** 当前音源下**全部**已开启推送的 uid（消息列表一次读回，避免逐行查询）。 */
    fun messageNotifySubscribedUids(): Set<Long> =
        messageNotifyPrefs.subscribedUids(activeProviderId())

    fun messageNotifySubscribedCount(): Int =
        messageNotifyPrefs.subscribedCount(activeProviderId())

    fun messageNotifyGuideDone(): Boolean = messageNotifyPrefs.isGuideDone()

    fun markMessageNotifyGuideDone() = messageNotifyPrefs.setGuideDone()

    fun messageNotifyMasterEnabled(): Boolean = messageNotifyPrefs.isMasterEnabled()

    fun setMessageNotifyMasterEnabled(enabled: Boolean) {
        messageWatch.setMasterEnabled(enabled)
        syncMessageWatch()
        if (enabled) messageWatch.tickNow(modelScope)
    }

    /**
     * 切换某人的新消息通知。
     *
     * 首次开启某人时**自动把总开关带上**：用户点的是「开启这个人的通知」，
     * 如果因为总开关关着而毫无反应，他只会认为功能坏了。
     *
     * @return 切换后的状态
     */
    fun toggleMessageNotify(uid: Long, enabled: Boolean = !isMessageNotifySubscribed(uid)): Boolean {
        messageWatch.setSubscription(activeProviderId(), uid, enabled)
        syncMessageWatch()
        // 立刻跑一轮：用户刚开开关，马上看到效果才像「生效了」（否则最多等 45s）。
        if (enabled) messageWatch.tickNow(modelScope)
        return enabled
    }

    /**
     * 告诉轮询「用户此刻正开着谁的会话」。
     *
     * 开着的时候不弹这个人的通知（他已经看见了）。由 `ChatContent` 在进出组合时设置；
     * 传 null 表示离开。
     */
    fun setActiveChatPeer(uid: Long?) {
        messageWatch.activePeerUid = uid
    }

    /**
     * 通知被点击 → 待打开的会话。
     *
     * 走一条 Flow 而不是直接导航：点击可能发生在**进程刚被拉起、UI 还没组合**的时候
     * （Android 冷启动）。存成状态，`App.kt` 组合起来后自然会消费到。
     */
    private val _pendingMessageOpen = MutableStateFlow<MessageOpenRequest?>(null)
    val pendingMessageOpenFlow: StateFlow<MessageOpenRequest?> = _pendingMessageOpen.asStateFlow()

    fun onMessageNotificationClicked(providerId: String, peerUid: Long, title: String) {
        _pendingMessageOpen.value = MessageOpenRequest(providerId, peerUid, title)
    }

    fun consumePendingMessageOpen() {
        _pendingMessageOpen.value = null
    }

    /** 「点通知要打开的会话」。 */
    data class MessageOpenRequest(
        val providerId: String,
        val peerUid: Long,
        val title: String,
    )

    /**
     * 清空当前用户资料 + **全部绑定账号的本地数据**（登出 / 移除当前账号后调用）。
     *
     * ### 为什么不能只清 _userProfile
     * 只把资料置空的话，界面上「像是已注销」，但下列数据仍是上一个账号的：
     * 最近播放、搜索历史、听歌习惯、播放队列与「保留上次播放」快照、接口缓存。
     * 其中播放队列与快照会在**下次启动**时被自动恢复，于是「注销后重启仍是登录态
     * 的那套数据」—— 这正是「显示已注销但本地没退干净」的观感来源。
     *
     * ### 在途请求必须先取消
     * profileRefreshJob / unreadRefreshJob 跑在 IO 上，登出瞬间它们手里还握着
     * **旧 cookie 的那次请求**；不取消的话，慢响应回来会把旧 uid 写回 _userProfile
     * 并再 bump 一次账号代际 —— 界面表现为「刚注销，昵称又冒出来了」。
     */
    suspend fun clearUserProfile() {
        // 1) 先掐掉在途请求，再谈清状态 —— 顺序反了就会被慢响应写回。
        profileRefreshJob?.cancel()
        profileRefreshJob = null
        unreadRefreshJob?.cancel()
        unreadRefreshJob = null

        val wasLoggedIn = _userProfile.value != null
        _userProfile.value = null
        // 从「有账号」变成「没账号」同样是一次账号代际：绑定账号的数据必须清掉重拉，
        // 否则侧栏会留着上一个账号的歌单（见 [accountGeneration]）。
        if (profileResolvedOnce && wasLoggedIn) bumpAccountGeneration()
        _unreadMessages.value = 0
        // 登出即停轮询（订阅关系保留 —— 用户回来还想收）。
        syncMessageWatch()

        // 2) 本地持久化的账号数据：最近播放 / 搜索历史 / 听歌习惯。
        clearRecentTracks()
        clearSearchHistory()
        runCatching { clearListeningRecords() }

        // 3) 播放现场：队列 + 「保留上次播放」快照。不清的话重启会把这些恢复出来。
        // 清队列必须属于登出完成屏障：若丢到 Default 上 fire-and-forget，
        // 新会话可能先开始播放，之后迟到的清理会把新队列也停掉。
        try {
            withContext(NonCancellable + Dispatchers.Default) { playback.clearQueue() }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            // 账号清理不因播放器异常而失败；但不吞协程取消。
        }

        // 4) 收藏集合（内存）。
        modelScope.launch { runCatching { playback.refreshFavorites() } }
    }

    /** 清空「最近播放」：内存列表与持久化键一起清（登出时调用）。 */
    fun clearRecentTracks() {
        _recentTracks.value = emptyList()
        runCatching { settings.remove(KEY_RECENT_TRACKS) }
    }

    /**
     * 清空搜索历史（持久化键 search_history）。
     *
     * 键是**全局单例**而不是按账号存的（见 SearchPresenter），所以换号后
     * 新用户会直接看到上一个账号的搜索词 —— 登出必须清掉。
     */
    fun clearSearchHistory() {
        runCatching { settings.remove(KEY_SEARCH_HISTORY) }
    }

    // ============ 最近播放（持久化） ============

    private val KEY_RECENT_TRACKS = "recent_tracks"
    private val RECENT_LIMIT = cp.player.app.recent.RECENT_TRACKS_LIMIT

    /**
     * 搜索历史键。必须与 `SearchPresenter` 里的 `SEARCH_HISTORY_KEY` 保持**同一个字面量** ——
     * 那边是私有常量，登出清理走 [clearSearchHistory] 时要用同一个键才删得掉。
     */
    private val KEY_SEARCH_HISTORY = "search_history"

    private val _recentTracks = MutableStateFlow(loadRecentTracks())
    val recentTracksFlow: StateFlow<List<cp.player.core.music.TrackSummary>> = _recentTracks.asStateFlow()

    private var historyRecorderStarted = false

    /** 启动播放历史记录（幂等）：监听当前曲目变化，去重后前移并持久化。 */
    fun startHistoryRecorder() {
        if (historyRecorderStarted) return
        historyRecorderStarted = true
        modelScope.launch {
            var lastRecordedId: String? = null
            playback.state.collect { st ->
                val queueMediaId = st.queue.getOrNull(st.currentIndex)?.mediaId
                val resolved = cp.player.app.recent.resolveRecentTrackToRecord(st.currentTrack, queueMediaId)
                if (resolved != null && st.isPlaying && resolved.id != lastRecordedId) {
                    lastRecordedId = resolved.id
                    recordRecentTrack(resolved)
                }
            }
        }
    }

    private var fmLoaderStarted = false

    private val _queueContinueLoading = MutableStateFlow(false)
    val queueContinueLoadingFlow: StateFlow<Boolean> = _queueContinueLoading.asStateFlow()

    private var queueContinueWatcherStarted = false
    private val queueContinueMutex = kotlinx.coroutines.sync.Mutex()

    internal fun personalFmSource(mode: String, subMode: String): String =
        "personal_fm:$mode:$subMode:${cp.player.core.util.currentTimeMillis()}"

    /** 启动私人 FM 队列自动补充机制：当队列来自私人 FM 且剩余曲目数不足时，自动预取追加。 */
    fun startFmAutoLoader() {
        if (fmLoaderStarted) return
        fmLoaderStarted = true
        modelScope.launch {
            var lastAttempt: Pair<String, String>? = null
            playback.state.collect { st ->
                val sourceId = st.sourceId
                if (sourceId == null || (sourceId != "personal_fm" && !sourceId.startsWith("personal_fm:"))) {
                    lastAttempt = null
                    return@collect
                }
                val currentId = st.queue.getOrNull(st.currentIndex)?.mediaId ?: return@collect
                if (st.queue.size - st.currentIndex - 1 > 3) return@collect
                val attempt = sourceId to currentId
                if (lastAttempt == attempt) return@collect
                lastAttempt = attempt
                val parts = sourceId.split(':')
                val provider = activeProviderId()
                if (cp.player.core.music.CPMediaId.parseOrNull(currentId)?.providerId != provider) return@collect
                val uid = cp.player.app.auth.AccountStore.activeUid(provider)
                val result = musicRepository.getPersonalFmBatch(
                    targetSize = 6,
                    maxRequests = 4,
                    mode = parts.getOrElse(1) { "DEFAULT" },
                    subMode = parts.getOrElse(2) { "" },
                    excludedIds = st.queue.map { it.mediaId }.toSet(),
                )
                if (result !is cp.player.core.BackendResult.Success) return@collect
                for (song in result.data) {
                    if (playback.state.value.sourceId != sourceId || activeProviderId() != provider ||
                        cp.player.app.auth.AccountStore.activeUid(provider) != uid
                    ) break
                    playback.addToQueue(toMediaId(song.id, provider))
                }
            }
        }
    }

    /**
     * 启动 AI 队列「接着听」队尾自动续播监听（幂等）。
     * 当开启「队尾自动续播」且非循环/非私人 FM/非一起听、顺序播到队尾时自动追加续播曲目。
     */
    fun startQueueContinueWatcher() {
        if (queueContinueWatcherStarted) return
        queueContinueWatcherStarted = true
        modelScope.launch {
            var lastAttempt: Pair<String, Int>? = null
            playback.state.collect { st ->
                val config = cp.player.core.ai.AiConfigManager.instance.currentConfig
                val inRoom = listenTogetherState.value.inRoom
                if (!cp.player.app.ai.AiQueueContinueEngine.shouldAutoContinue(st, config, inRoom)) {
                    if (st.queue.isEmpty() || !config.queueContinueAuto) {
                        lastAttempt = null
                    }
                    return@collect
                }
                val currentId = st.queue.getOrNull(st.currentIndex)?.mediaId ?: return@collect
                val attempt = currentId to st.queue.size
                if (lastAttempt == attempt) return@collect
                lastAttempt = attempt
                modelScope.launch {
                    continueListeningInternal(isAuto = true, autoPlayIfEmpty = false)
                }
            }
        }
    }

    /** 手动触发一次 AI 队列「接着听」智能续播（队列为空时自动起播，非空时追加至队尾）。 */
    fun continueListeningWithAi(autoPlayIfEmpty: Boolean = true) {
        val config = cp.player.core.ai.AiConfigManager.instance.currentConfig
        if (!config.isFeatureEnabled(cp.player.core.ai.AiFeatureId.QUEUE_CONTINUE)) {
            cp.player.app.ui.util.UiEvents.notify(strings().ai.queueContinueDisabled)
            return
        }
        modelScope.launch {
            continueListeningInternal(isAuto = false, autoPlayIfEmpty = autoPlayIfEmpty)
        }
    }

    /** 切换「队尾自动续播」开关并持久化。 */
    fun toggleQueueContinueAuto() {
        val manager = cp.player.core.ai.AiConfigManager.instance
        val current = manager.currentConfig
        manager.updateConfig(current.copy(queueContinueAuto = !current.queueContinueAuto))
    }

    private suspend fun continueListeningInternal(
        isAuto: Boolean,
        autoPlayIfEmpty: Boolean,
    ) {
        queueContinueMutex.withLock {
            val config = cp.player.core.ai.AiConfigManager.instance.currentConfig
            if (isAuto && !cp.player.app.ai.AiQueueContinueEngine.shouldAutoContinue(
                    playback.state.value,
                    config,
                    listenTogetherState.value.inRoom,
                )
            ) {
                return
            }
            _queueContinueLoading.value = true
            try {
                val snapshot = playback.state.value
                val provider = activeProviderId()
                val uid = cp.player.app.auth.AccountStore.activeUid(provider)
                val result = runCatching {
                    cp.player.app.ai.AiQueueContinueEngine.shared.generateContinuation(
                        queue = snapshot.queue,
                        currentIndex = snapshot.currentIndex,
                        currentTrack = snapshot.currentTrack,
                        config = config,
                    )
                }.getOrElse {
                    if (!isAuto) {
                        cp.player.app.ui.util.UiEvents.notify(strings().ai.queueContinueFailed)
                    }
                    return
                }
                if (result.mediaIds.isEmpty()) {
                    if (!isAuto) {
                        cp.player.app.ui.util.UiEvents.notify(strings().ai.queueContinueEmpty)
                    }
                    return
                }
                if (activeProviderId() != provider || cp.player.app.auth.AccountStore.activeUid(provider) != uid) {
                    return
                }
                val latestQueueEmpty = playback.state.value.queue.isEmpty()
                if (latestQueueEmpty) {
                    if (autoPlayIfEmpty) {
                        playback.playQueue(result.mediaIds, startIndex = 0, sourceId = "ai_continue")
                    } else {
                        return
                    }
                } else {
                    for (mediaId in result.mediaIds) {
                        if (activeProviderId() != provider ||
                            cp.player.app.auth.AccountStore.activeUid(provider) != uid
                        ) break
                        playback.addToQueue(mediaId)
                    }
                }
                if (!isAuto) {
                    cp.player.app.ui.util.UiEvents.notify(
                        strings().ai.queueContinueAddedToast(result.mediaIds.size, result.reason),
                    )
                }
            } finally {
                _queueContinueLoading.value = false
            }
        }
    }

    private fun recordRecentTrack(track: cp.player.core.music.TrackSummary) {
        // update 为原子 CAS，避免与 enrich 回写的读改写窗口互覆
        var recorded: List<cp.player.core.music.TrackSummary>? = null
        _recentTracks.update { list ->
            cp.player.app.recent.mergeRecentTrack(list, track, RECENT_LIMIT).also {
                recorded = it
            }
        }
        recorded?.let { saveRecentTracks(it) }
    }

    private fun saveRecentTracks(tracks: List<cp.player.core.music.TrackSummary>) {
        runCatching {
            val array = kotlinx.serialization.json.buildJsonArray {
                tracks.forEach { t ->
                    add(kotlinx.serialization.json.buildJsonObject {
                        put("id", kotlinx.serialization.json.JsonPrimitive(t.id))
                        put("name", kotlinx.serialization.json.JsonPrimitive(t.name))
                        put("artist", kotlinx.serialization.json.JsonPrimitive(t.artist))
                        put("album", kotlinx.serialization.json.JsonPrimitive(t.album ?: ""))
                        put("coverUrl", kotlinx.serialization.json.JsonPrimitive(t.coverUrl ?: ""))
                        put("durationMs", kotlinx.serialization.json.JsonPrimitive(t.durationMs))
                        if (!t.originalMediaId.isNullOrBlank()) {
                            put("originalMediaId", kotlinx.serialization.json.JsonPrimitive(t.originalMediaId))
                        }
                    })
                }
            }
            settings.putString(KEY_RECENT_TRACKS, array.toString())
        }
    }

    private fun loadRecentTracks(): List<cp.player.core.music.TrackSummary> {
        return runCatching {
            val raw = settings.getString(KEY_RECENT_TRACKS) ?: return emptyList()
            val array = kotlinx.serialization.json.Json.parseToJsonElement(raw)
                as? kotlinx.serialization.json.JsonArray ?: return emptyList()
            array.mapNotNull { el ->
                val obj = el as? kotlinx.serialization.json.JsonObject ?: return@mapNotNull null
                fun str(key: String) =
                    (obj[key] as? kotlinx.serialization.json.JsonPrimitive)?.content ?: ""
                val id = str("id")
                if (id.isBlank()) return@mapNotNull null
                cp.player.core.music.TrackSummary(
                    id = id,
                    name = str("name"),
                    artist = str("artist"),
                    album = str("album").ifBlank { null },
                    coverUrl = str("coverUrl").ifBlank { null },
                    durationMs = (obj["durationMs"] as? kotlinx.serialization.json.JsonPrimitive)
                        ?.let { runCatching { it.content.toLong() }.getOrNull() } ?: 0L,
                    originalMediaId = str("originalMediaId").ifBlank { null },
                )
            }.take(RECENT_LIMIT)
        }.getOrDefault(emptyList())
    }

    // ============ 最近播放数据补齐（修复历史数据缺失字段） ============

    private var recentEnrichStarted = false

    /**
     * 启动最近播放数据补齐（幂等）：对缺失封面等字段的历史条目，
     * 按当前 provider 批量拉取歌曲详情回填并重新持久化。
     */
    fun startRecentTracksEnrich() {
        if (recentEnrichStarted) return
        recentEnrichStarted = true
        modelScope.launch(cp.player.core.util.PlatformDispatchers.IO) {
            runCatching {
                val current = _recentTracks.value
                if (current.isEmpty()) return@runCatching
                val providerId = activeProviderId()
                // 每条记录对应的可查询 mediaId（旧数据可能只存了裸 id）
                val withMediaIds = current.map { t ->
                    t to if (t.id.contains("://")) t.id else "$providerId://song/${t.id}"
                }
                val toFetch = withMediaIds.filter { (t, mid) ->
                    t.coverUrl.isNullOrBlank() && !mid.startsWith("local://")
                }
                if (toFetch.isEmpty()) return@runCatching
                val result = backend.unifiedSource.getTrackDetails(toFetch.map { it.second })
                val details = (result as? cp.player.core.BackendResult.Success)?.data
                    ?: return@runCatching
                if (details.isEmpty()) return@runCatching
                // mediaId → 详情；裸 id 的旧条目按「音源 + 资源 id」建索引。
                // 不能只用裸 id：两个音源可以有相同的数字 id，混用会把封面补到别的歌上。
                val byMediaId = details.associateBy { it.id }
                val byProviderRawId = details.associateBy { detail ->
                    val detailProvider = cp.player.core.music.CPMediaId.parseOrNull(detail.id)?.providerId
                        ?: providerId
                    detailProvider to cp.player.core.music.CPMediaId.toRawResourceId(detail.id)
                }
                // 以「最新」列表为基线按 id 合并，仅回填缺失字段，
                // 保留挂起期间 historyRecorder 新写入的条目与顺序（避免旧快照整体覆盖）
                var mergedList: List<cp.player.core.music.TrackSummary>? = null
                var changed = false
                _recentTracks.update { latest ->
                    val merged = latest.map { t ->
                        val mediaId = if (t.id.contains("://")) t.id else "$providerId://song/${t.id}"
                        val trackProvider = cp.player.app.recent.recentTrackProviderId(t, providerId)
                        val rawId = cp.player.core.music.CPMediaId.toRawResourceId(t.id)
                        val fresh = byMediaId[mediaId] ?: byProviderRawId[trackProvider to rawId]
                        ?: return@map t
                        if (fresh.coverUrl.isNullOrBlank()) return@map t
                        // 仅回填缺失字段（幂等：字段已有时保持原值）
                        t.copy(
                            coverUrl = t.coverUrl?.takeIf { it.isNotBlank() } ?: fresh.coverUrl,
                            album = t.album ?: fresh.album,
                            artist = t.artist.ifBlank { fresh.artist },
                            durationMs = t.durationMs.takeIf { it > 0 } ?: fresh.durationMs,
                        ).also { if (it != t) changed = true }
                    }
                    mergedList = merged
                    merged
                }
                if (changed) {
                    mergedList?.let { saveRecentTracks(it) }
                    _coverEnrichTrigger.tryEmit(null)
                }
            }
        }
    }

    // ============ 听歌习惯（本地采集 + 聚合） ============
    //
    // 与上面的「最近播放」是**两套并行**的记录，刻意不合并：
    // - 最近播放只关心「听过哪些曲目」，一条曲目一条、需要按曲目去重前移；
    // - 听歌习惯要的是**时长与完成度**，同一曲目播 N 次就是 N 条。
    // 把两者塞进一个采集器必然互相带偏（去重逻辑会把时长记录吃掉）。

    /** 记录落盘目录来自后端持有的平台上下文（Android: filesDir；桌面: ~/.cpplayer）。 */
    private val insightsStore: cp.player.core.insights.InsightsStore by lazy {
        cp.player.core.insights.InsightsStore(
            cp.player.core.insights.InsightsStore.directoryUnder(
                cp.player.core.util.PlatformSupport.dataDir(backend.platformContext),
            ),
        )
    }

    /** 听歌打卡与外部同步中心（Last.fm 等平台通用底层）。 */
    val scrobbleHub: cp.player.core.scrobble.ScrobbleHub by lazy {
        cp.player.core.scrobble.ScrobbleHub()
    }

    private val _listeningRecords = MutableStateFlow<List<cp.player.core.insights.PlayRecord>>(emptyList())

    /** 全部原始听歌记录（升序）。习惯页的「最近」明细与日聚合都由它派生。 */
    val listeningRecordsFlow: StateFlow<List<cp.player.core.insights.PlayRecord>> =
        _listeningRecords.asStateFlow()

    private val listeningMetaMutex = kotlinx.coroutines.sync.Mutex()
    private val listeningTrackMetaCache = HashMap<String, cp.player.core.insights.InsightsTrackMeta>()
    private val attemptedCoverLookupKeys = HashSet<String>()
    private val brokenCoverUrls = HashSet<String>()
    private val attemptedBrokenRefreshKeys = HashSet<String>()
    private val forceRefreshMediaIds = HashSet<String>()

    @Volatile
    private var listeningMetaSnapshot: Map<String, cp.player.core.insights.InsightsTrackMeta> = emptyMap()

    @Volatile
    private var listeningCoverEnricherStarted = false

    private val _coverEnrichTrigger = MutableSharedFlow<Int?>(extraBufferCapacity = 8)

    private val _insightsSummary = MutableStateFlow(cp.player.core.insights.InsightsSummary())

    /** 概览 / 习惯两个 tab 的全部派生指标。 */
    val insightsSummaryFlow: StateFlow<cp.player.core.insights.InsightsSummary> =
        _insightsSummary.asStateFlow()

    private val _dailyInsights = MutableStateFlow<List<cp.player.core.insights.DailyAgg>>(emptyList())

    /** 日历墙的日聚合（升序）。 */
    val dailyInsightsFlow: StateFlow<List<cp.player.core.insights.DailyAgg>> = _dailyInsights.asStateFlow()

    private var listeningRecorderStarted = false

    /** 单次状态回调最多计入的时长。进程被挂起（Android Doze）后恢复时，两次回调可能隔很久。 */
    private val maxTickMs = 2_000L

    private const val KEY_DEVICE_ID = "device_id"
    private const val KEY_AGGRESSIVE_STANDBY = "standby_aggressive"
    private const val KEY_HEATMAP_GREEN = "insights_heatmap_green"
    private const val KEY_LISTENING_RECORDING_ENABLED = "insights_recording_enabled"
    private const val KEY_LISTENING_INCOGNITO = "insights_incognito"
    private const val KEY_LISTENING_MIN_RECORD_SEC = "insights_min_record_sec"
    private const val KEY_ANNUAL_PROMPT_MODE = "insights_annual_prompt_mode"
    private const val KEY_ANNUAL_PROMPTED_YEAR = "insights_annual_prompted_year"
    private const val KEY_ANNUAL_DISMISSED_BANNER_YEAR = "insights_annual_dismissed_banner_year"
    private const val KEY_ANNUAL_AI_NOTES_HIDDEN = "insights_annual_ai_notes_hidden"
    private const val KEY_ANNUAL_NARRATIVE_LENS = "insights_annual_narrative_lens"

    private val _listeningRecordingEnabled = MutableStateFlow(
        settings.getString(KEY_LISTENING_RECORDING_ENABLED)?.toBooleanStrictOrNull() ?: true,
    )
    val listeningRecordingEnabledFlow: StateFlow<Boolean> = _listeningRecordingEnabled.asStateFlow()

    private val _listeningIncognito = MutableStateFlow(
        settings.getString(KEY_LISTENING_INCOGNITO)?.toBooleanStrictOrNull() ?: false,
    )
    val listeningIncognitoFlow: StateFlow<Boolean> = _listeningIncognito.asStateFlow()

    private val _listeningMinRecordSeconds = MutableStateFlow(
        settings.getString(KEY_LISTENING_MIN_RECORD_SEC)?.toIntOrNull()?.coerceIn(1, 60) ?: 5,
    )
    val listeningMinRecordSecondsFlow: StateFlow<Int> = _listeningMinRecordSeconds.asStateFlow()

    private val _annualPromptMode = MutableStateFlow(
        cp.player.core.insights.AnnualPromptMode.fromStorage(
            settings.getString(KEY_ANNUAL_PROMPT_MODE),
        ),
    )
    val annualPromptModeFlow: StateFlow<cp.player.core.insights.AnnualPromptMode> =
        _annualPromptMode.asStateFlow()

    private val _annualPromptedYear = MutableStateFlow(
        settings.getString(KEY_ANNUAL_PROMPTED_YEAR)?.toIntOrNull(),
    )
    private val _annualDismissedBannerYear = MutableStateFlow(
        settings.getString(KEY_ANNUAL_DISMISSED_BANNER_YEAR)?.toIntOrNull(),
    )

    private val _availableReportYears = MutableStateFlow<List<Int>>(emptyList())
    val availableReportYearsFlow: StateFlow<List<Int>> = _availableReportYears.asStateFlow()

    private val _annualHomeBannerYear = MutableStateFlow<Int?>(null)
    val annualHomeBannerYearFlow: StateFlow<Int?> = _annualHomeBannerYear.asStateFlow()

    private val _annualPendingPopupYear = MutableStateFlow<Int?>(null)
    val annualPendingPopupYearFlow: StateFlow<Int?> = _annualPendingPopupYear.asStateFlow()

    private val _annualAiNotesHidden = MutableStateFlow(
        settings.getString(KEY_ANNUAL_AI_NOTES_HIDDEN)?.toBooleanStrictOrNull() ?: false,
    )
    val annualAiNotesHiddenFlow: StateFlow<Boolean> = _annualAiNotesHidden.asStateFlow()

    private val _annualNarrativeLens = MutableStateFlow(
        cp.player.core.insights.AnnualNarrativeLens.fromStorage(
            settings.getString(KEY_ANNUAL_NARRATIVE_LENS),
        ),
    )
    val annualNarrativeLensFlow: StateFlow<cp.player.core.insights.AnnualNarrativeLens> =
        _annualNarrativeLens.asStateFlow()

    /**
     * 一次「在途」收听会话。
     *
     * 可变字段刻意都收在这里而不是散在上面的采集协程里：会话只有
     * 「开一条 / 累加 / 关一条」三个动作，状态散落会让「暂停不关会话」这条规则
     * 在三个分支里各写一遍。
     */
    private class ListeningSession(
        val mediaId: String,
        val name: String,
        var artist: String,
        var album: String?,
        var albumId: String?,
        var coverUrl: String?,
        var artists: List<String>,
        val provider: String,
        val sourceType: String?,
        var qualityLabel: String?,
        var playbackSpeed: Float,
        val startedAt: Long,
        var durationMs: Long,
    ) {
        var playedMs: Long = 0L

        /** 上次累加墙钟增量时的时刻。 */
        var lastTick: Long = startedAt

        /** 引擎报告过的最新位置，用于判定「是否播到尾部」与单曲循环回绕。 */
        var lastPositionMs: Long = 0L

        /** 上次观测到的红心状态（用于联动外部平台喜爱同步）。 */
        var lastFavorite: Boolean = false
        var favoriteObserved: Boolean = false
    }

    /** 「今天」的日期键（本地时区）。UI 与聚合共用，避免两处各取一次时钟导致跨零点不一致。 */
    fun todayKey(): String = cp.player.core.insights.Insights.dateKeyOf(
        cp.player.core.util.currentTimeMillis(),
    )

    /**
     * 启动听歌采集（幂等）。
     *
     * 会话判定（何时关一条记录）只有三种：**换曲 / 队列清空 / 进程退出**。
     * 暂停**不关**会话 —— 用户暂停后接着听同一首是常态，关掉会记成两条并把完成度算错。
     */
    fun startListeningRecorder() {
        if (listeningRecorderStarted) return
        listeningRecorderStarted = true
        modelScope.launch(cp.player.core.util.PlatformDispatchers.IO) {
            // 先把历史与曲目元数据缓存读进内存，让习惯页与年度总结首帧就有封面与统计。
            val loaded = runCatching { insightsStore.loadAll().records }.getOrNull()
            if (loaded != null) {
                val localFileExists: (String) -> Boolean = { path ->
                    cp.player.core.util.PlatformSupport.exists(path)
                }
                val diskMeta = runCatching { insightsStore.loadTrackMetaCache() }.getOrDefault(emptyMap())
                val enriched = listeningMetaMutex.withLock {
                    listeningTrackMetaCache.clear()
                    listeningTrackMetaCache.putAll(diskMeta)
                    val cleanedDirty = cp.player.app.insights.ListeningCoverEnricher.sanitizeMetaCache(
                        listeningTrackMetaCache,
                        localFileExists,
                        brokenCoverUrls,
                    )
                    val localMeta = collectListeningLocalMetaLocked(loaded, brokenCoverUrls)
                    val mergedDirty = cp.player.app.insights.ListeningCoverEnricher.mergeMeta(
                        listeningTrackMetaCache,
                        localMeta,
                        overwriteCover = true,
                    )
                    val snapshot = listeningTrackMetaCache.toMap()
                    listeningMetaSnapshot = snapshot
                    if (cleanedDirty || mergedDirty) {
                        runCatching { insightsStore.saveTrackMetaCache(snapshot) }
                    }
                    val stripped = stripInvalidLocalCovers(loaded, localFileExists, brokenCoverUrls)
                    cp.player.core.insights.Insights.applyTrackMeta(
                        stripped,
                        snapshot,
                        preferMetaCover = true,
                    )
                }
                _listeningRecords.value = enriched
            }
            recomputeInsights()
            startListeningCoverEnricher()
            _coverEnrichTrigger.tryEmit(null)

            // 启动时尝试同步一次离线打卡待办队列
            runCatching { scrobbleHub.flushPendingQueue() }

            var session: ListeningSession? = null
            try {
                playback.state.collect { st ->
                    session = advanceSession(session, st)
                }
            } finally {
                // 进程退出（组合被 dispose ⇒ 协程取消）前尽力把在途会话落盘，
                // 否则「听到一半关掉应用」这一次会完全丢失。
                session?.let { closeSession(it) }
            }
        }
    }

    /**
     * 推进会话状态机（纯状态变换，不碰 IO）。
     *
     * ⚠️ 时长用**墙钟增量**累加，不用 `positionMs` 差：`seekTo` 会让 position 跳变，
     * 用差值会把一次拖动算成几十分钟收听。
     */
    private fun advanceSession(
        current: ListeningSession?,
        st: cp.player.core.playback.PlaybackUiState,
    ): ListeningSession? {
        val recordingAllowed = _listeningRecordingEnabled.value && !_listeningIncognito.value
        val track = st.currentTrack
        val now = cp.player.core.util.currentTimeMillis()

        if (track == null || !recordingAllowed) {
            current?.let { closeSession(it, reachedTail = false) }
            return null
        }

        var session = current
        val loopRestarted = session != null &&
            session.mediaId == track.id &&
            st.isPlaying &&
            cp.player.core.insights.Insights.detectLoopRestart(
                lastPositionMs = session.lastPositionMs,
                currentPositionMs = st.positionMs,
                durationMs = session.durationMs,
            )

        if (session == null || session.mediaId != track.id || loopRestarted) {
            current?.let { closeSession(it, reachedTail = loopRestarted || reachedTailOf(st)) }
            val isLocal = (providerIdOf(track.id) == "local")
            val dur = track.durationMs.takeIf { it > 0 } ?: st.durationMs
            session = ListeningSession(
                mediaId = track.id,
                name = track.name,
                artist = track.artist,
                album = track.album,
                albumId = track.albumResourceId,
                coverUrl = track.coverUrl,
                artists = track.artists.map { it.name.trim() }.filter { it.isNotEmpty() }.distinct(),
                provider = providerIdOf(track.id),
                sourceType = normalizeSourceType(st.sourceId, isLocal),
                qualityLabel = st.sourceQualityLabel?.takeIf { it.isNotBlank() } ?: st.qualityLevel,
                playbackSpeed = st.playbackSpeed.takeIf { it > 0f } ?: 1f,
                startedAt = now,
                durationMs = dur,
            )
            // 通知外部打卡服务（起播与 Now Playing 广播）
            scrobbleHub.onTrackChanged(
                mediaId = track.id,
                title = track.name,
                artist = track.artist,
                album = track.album,
                durationMs = dur,
                isLocal = isLocal,
            )
        } else {
            // 曲目详情或封面可能在起播后数百毫秒才回填，随播放状态补齐。
            if (session.coverUrl.isNullOrBlank() && !track.coverUrl.isNullOrBlank()) {
                session.coverUrl = track.coverUrl
            }
            if (session.album.isNullOrBlank() && !track.album.isNullOrBlank()) {
                session.album = track.album
            }
            if (session.albumId.isNullOrBlank() && !track.albumResourceId.isNullOrBlank()) {
                session.albumId = track.albumResourceId
            }
            if (session.artists.isEmpty() && track.artists.isNotEmpty()) {
                session.artists = track.artists.map { it.name.trim() }.filter { it.isNotEmpty() }.distinct()
            }
            if (session.artist.isBlank() && track.artist.isNotBlank()) {
                session.artist = track.artist
            }
            val latestQuality = st.sourceQualityLabel?.takeIf { it.isNotBlank() } ?: st.qualityLevel
            if (!latestQuality.isNullOrBlank()) session.qualityLabel = latestQuality
            if (st.playbackSpeed > 0f) session.playbackSpeed = st.playbackSpeed
        }

        if (st.isPlaying) {
            // clamp：进程被挂起后恢复时，两次回调的间隔可能是分钟级，
            // 不夹住会把「应用在后台睡了 10 分钟」算成 10 分钟收听。
            session.playedMs += (now - session.lastTick).coerceIn(0L, maxTickMs)
        }
        session.lastTick = now
        if (st.positionMs > 0) session.lastPositionMs = st.positionMs
        if (st.durationMs > 0) session.durationMs = st.durationMs

        // 高频推进外部打卡服务进度追踪（判定是否达到打卡门槛：50% 或 4 分钟）
        scrobbleHub.onPlaybackProgress(
            isPlaying = st.isPlaying,
            positionMs = st.positionMs,
            durationMs = session.durationMs,
        )

        // 外部平台红心喜爱同步联动（当用户收藏/取消收藏时）
        if (!session.favoriteObserved) {
            session.favoriteObserved = true
            session.lastFavorite = st.isFavorite
        } else if (session.lastFavorite != st.isFavorite) {
            session.lastFavorite = st.isFavorite
            scrobbleHub.onFavoriteChanged(
                track = cp.player.core.scrobble.ScrobbleTrack(
                    title = track.name,
                    artist = track.artist,
                    album = track.album,
                    durationSec = (session.durationMs / 1000L).toInt(),
                    timestampSec = session.startedAt / 1000L,
                    mediaId = track.id,
                    isLocal = (session.provider == "local"),
                ),
                isFavorite = st.isFavorite,
            )
        }

        return session
    }

    /** 曲目已播到尾部（引擎自然结束）的判据：位置到达时长末尾 1 秒内。 */
    private fun reachedTailOf(st: cp.player.core.playback.PlaybackUiState): Boolean =
        st.durationMs > 0 && st.positionMs >= st.durationMs - 1_000L

    private fun providerIdOf(mediaId: String): String =
        runCatching { cp.player.core.music.CPMediaId.parse(mediaId).providerId }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: activeProviderId().orEmpty()

    private fun normalizeSourceType(sourceId: String?, isLocal: Boolean): String {
        if (isLocal) return "local"
        val raw = sourceId?.trim().orEmpty()
        return when {
            raw.startsWith("personal_fm") -> "personal_fm"
            raw.startsWith("daily") || raw.contains("daily") -> "daily"
            raw.startsWith("playlist") -> "playlist"
            raw.startsWith("album") -> "album"
            raw.startsWith("search") -> "search"
            raw.startsWith("listen_together") -> "listen_together"
            raw.isNotEmpty() -> raw.substringBefore(':')
            else -> "library"
        }
    }

    /** 关闭会话并落盘。多条路径都可能关同一个会话（换曲 / 清空 / 取消），本方法只被调用一次。 */
    private fun closeSession(session: ListeningSession, reachedTail: Boolean = false) {
        // 通知外部打卡服务（保底检查或清除会话）
        scrobbleHub.onTrackEnded(reachedEnd = reachedTail)

        // 低于用户配置的有效门槛不收：过滤误触播放与快速切歌。
        val minMs = (_listeningMinRecordSeconds.value * 1000L).coerceAtLeast(1_000L)
        if (session.playedMs < minMs) return

        val (completed, skipped) = cp.player.core.insights.Insights.classify(
            playedMs = session.playedMs,
            durationMs = session.durationMs,
            reachedTail = reachedTail,
        )
        val rawRecord = cp.player.core.insights.PlayRecord(
            id = newRecordId(session.startedAt),
            mediaId = session.mediaId,
            name = session.name,
            artist = session.artist,
            provider = session.provider,
            startedAt = session.startedAt,
            playedMs = session.playedMs,
            durationMs = session.durationMs,
            completed = completed,
            skipped = skipped,
            deviceId = deviceId(),
            album = session.album,
            albumId = session.albumId,
            coverUrl = session.coverUrl,
            artists = session.artists,
            sourceType = session.sourceType,
            qualityLabel = session.qualityLabel,
            playbackSpeed = session.playbackSpeed,
            endedAt = cp.player.core.util.currentTimeMillis(),
        )
        val cachedMeta = listeningMetaSnapshot[rawRecord.mediaId]
        val record = if (cachedMeta != null) {
            cp.player.core.insights.Insights.applyTrackMeta(rawRecord, cachedMeta)
        } else {
            rawRecord
        }
        val written = runCatching { insightsStore.append(record) }.getOrDefault(false)
        _insightsWriteError.value = if (written) null else "听歌记录写入失败，这次收听可能没有计入统计"
        _listeningRecords.update { it + record }
        recomputeInsights()
        val observedMeta = cp.player.core.insights.Insights.extractTrackMeta(record)
        if (observedMeta != null || record.coverUrl.isNullOrBlank()) {
            _coverEnrichTrigger.tryEmit(null)
        }
    }

    /**
     * 触发一次听歌历史封面与专辑元数据补齐（可用于进入年度总结页或切换年份时优先拉取）。
     */
    fun ensureListeningCoversEnriched(priorityYear: Int? = null) {
        startListeningCoverEnricher()
        _coverEnrichTrigger.tryEmit(priorityYear)
    }

    /**
     * 当 UI 渲染某条记录的封面失败（如过期签名 URL 或已被清理的本地文件）时调用，
     * 清理失效缓存并尝试通过当前活跃音源重新拉取新封面。
     */
    fun reportBrokenListeningCover(mediaId: String?, failedCoverUrl: String?) {
        val url = failedCoverUrl?.trim()?.takeIf { it.isNotEmpty() } ?: return
        startListeningCoverEnricher()
        modelScope.launch(cp.player.core.util.PlatformDispatchers.IO) {
            val localFileExists: (String) -> Boolean = { path ->
                cp.player.core.util.PlatformSupport.exists(path)
            }
            val currentRecords = _listeningRecords.value
            val isDeadLocalFile = url.startsWith("file:", ignoreCase = true) &&
                !cp.player.app.insights.ListeningCoverEnricher.isLocalFileUriValid(url, localFileExists)

            val shouldTrigger = listeningMetaMutex.withLock {
                brokenCoverUrls.add(url)
                val targetIds = buildSet {
                    mediaId?.takeIf { it.isNotBlank() }?.let(::add)
                    listeningTrackMetaCache.forEach { (id, meta) ->
                        if (meta.coverUrl == url) add(id)
                    }
                    currentRecords.forEach { rec ->
                        if (rec.coverUrl == url) add(rec.mediaId)
                    }
                }
                val newTargets = targetIds.filter { recId ->
                    attemptedBrokenRefreshKeys.add("$recId|$url")
                }
                if (isDeadLocalFile) {
                    val dirty = cp.player.app.insights.ListeningCoverEnricher.sanitizeMetaCache(
                        listeningTrackMetaCache,
                        localFileExists,
                        brokenCoverUrls,
                    )
                    if (dirty) {
                        val snap = listeningTrackMetaCache.toMap()
                        listeningMetaSnapshot = snap
                        runCatching { insightsStore.saveTrackMetaCache(snap) }
                    }
                }
                if (newTargets.isNotEmpty()) {
                    val rawTargets = newTargets.map { cp.player.core.music.CPMediaId.toRawResourceId(it) }.toSet()
                    attemptedCoverLookupKeys.removeAll { key ->
                        val qid = key.substringAfter(':', "").substringAfter(':', "")
                        qid in newTargets || cp.player.core.music.CPMediaId.toRawResourceId(qid) in rawTargets
                    }
                    forceRefreshMediaIds.addAll(newTargets)
                    true
                } else {
                    false
                }
            }

            if (isDeadLocalFile) {
                var updated = false
                _listeningRecords.update { list ->
                    val stripped = stripInvalidLocalCovers(list, localFileExists, setOf(url))
                    if (stripped !== list) updated = true
                    stripped
                }
                if (updated) recomputeInsights()
            }
            if (shouldTrigger) {
                _coverEnrichTrigger.tryEmit(null)
            }
        }
    }

    private fun startListeningCoverEnricher() {
        if (listeningCoverEnricherStarted) return
        listeningCoverEnricherStarted = true
        modelScope.launch(cp.player.core.util.PlatformDispatchers.IO) {
            kotlinx.coroutines.flow.merge(
                activeProviderFlow.map { null as Int? },
                sdkSessionChanges.map { null as Int? },
                _coverEnrichTrigger,
            ).collectLatest { priorityYear ->
                runCatchingExceptCancellation {
                    enrichListeningCoversPass(priorityYear)
                }
            }
        }
        // 本地曲库扫描或下载任务列表更新后（防抖 1.2s）补扫一次本地封面
        modelScope.launch(cp.player.core.util.PlatformDispatchers.IO) {
            val localFlow = runCatching { localMedia.items().drop(1).map { Unit } }
                .getOrElse { kotlinx.coroutines.flow.emptyFlow() }
            val downloadFlow = runCatching { backend.downloadManager.tasksFlow.drop(1).map { Unit } }
                .getOrElse { kotlinx.coroutines.flow.emptyFlow() }
            kotlinx.coroutines.flow.merge(localFlow, downloadFlow).collectLatest {
                kotlinx.coroutines.delay(1_200L)
                _coverEnrichTrigger.tryEmit(null)
            }
        }
    }

    private fun stripInvalidLocalCovers(
        records: List<cp.player.core.insights.PlayRecord>,
        localFileExists: (String) -> Boolean,
        brokenUrls: Set<String>,
    ): List<cp.player.core.insights.PlayRecord> {
        if (records.isEmpty()) return records
        var changed = false
        val updated = records.map { r ->
            val cover = r.coverUrl
            val shouldStrip = !cover.isNullOrBlank() && (
                (cover.startsWith("file:", ignoreCase = true) &&
                    !cp.player.app.insights.ListeningCoverEnricher.isLocalFileUriValid(cover, localFileExists)) ||
                    (cover in brokenUrls && listeningMetaSnapshot[r.mediaId]?.coverUrl == null)
                )
            if (shouldStrip) {
                changed = true
                r.copy(coverUrl = null)
            } else {
                r
            }
        }
        return if (changed) updated else records
    }

    private fun collectListeningLocalMetaLocked(
        records: List<cp.player.core.insights.PlayRecord>,
        brokenUrls: Set<String> = emptySet(),
    ): Map<String, cp.player.core.insights.InsightsTrackMeta> {
        val downloads = runCatching { backend.downloadManager.tasksFlow.value }.getOrDefault(emptyList())
        val localItems = runCatching { localMedia.items().value }.getOrDefault(emptyList())
        return cp.player.app.insights.ListeningCoverEnricher.collectLocalMeta(
            records = records,
            recentTracks = _recentTracks.value,
            localItems = localItems,
            downloads = downloads,
            localFileExists = { path -> cp.player.core.util.PlatformSupport.exists(path) },
            brokenCoverUrls = brokenUrls,
        )
    }

    private suspend fun enrichListeningCoversPass(priorityYear: Int?) {
        val currentRecords = _listeningRecords.value
        if (currentRecords.isEmpty()) return

        val localFileExists: (String) -> Boolean = { path ->
            cp.player.core.util.PlatformSupport.exists(path)
        }

        // 1. 先从本地曲库 / 下载 / 最近播放 / 已有新记录里免费补齐，不走网络，并清理失效本地缓存路径
        val (localSnapshot, brokenSnapshot, forceSnapshot) = listeningMetaMutex.withLock {
            if (listeningTrackMetaCache.isEmpty()) {
                listeningTrackMetaCache.putAll(
                    runCatching { insightsStore.loadTrackMetaCache() }.getOrDefault(emptyMap()),
                )
            }
            val cleanedDirty = cp.player.app.insights.ListeningCoverEnricher.sanitizeMetaCache(
                listeningTrackMetaCache,
                localFileExists,
                brokenCoverUrls,
            )
            val localMeta = collectListeningLocalMetaLocked(currentRecords, brokenCoverUrls)
            val mergedDirty = cp.player.app.insights.ListeningCoverEnricher.mergeMeta(
                listeningTrackMetaCache,
                localMeta,
                overwriteCover = true,
            )
            val snap = listeningTrackMetaCache.toMap()
            listeningMetaSnapshot = snap
            if (cleanedDirty || mergedDirty) {
                runCatching { insightsStore.saveTrackMetaCache(snap) }
            }
            Triple(snap, brokenCoverUrls.toHashSet(), forceRefreshMediaIds.toHashSet())
        }
        var appliedAny = false
        _listeningRecords.update { list ->
            val stripped = stripInvalidLocalCovers(list, localFileExists, brokenSnapshot)
            val next = cp.player.core.insights.Insights.applyTrackMeta(
                stripped,
                localSnapshot,
                preferMetaCover = true,
            )
            if (next !== list) appliedAny = true
            next
        }
        if (appliedAny) recomputeInsights()

        // 2. 再按当前活跃音源批量补齐仍然缺少或待刷新封面的云端曲目（高权重曲目优先，首批即覆盖年度总结主角）
        val providerId = activeProviderId().takeIf { it.isNotBlank() && it != "local" } ?: return
        val sessionRev = sdkSessionChanges.value
        val sessionPrefix = "$providerId:$sessionRev:"
        val attemptedForSession = listeningMetaMutex.withLock {
            attemptedCoverLookupKeys
                .asSequence()
                .filter { it.startsWith(sessionPrefix) }
                .map { it.removePrefix(sessionPrefix) }
                .toHashSet()
        }

        val latestRecords = _listeningRecords.value
        val targets = cp.player.app.insights.ListeningCoverEnricher.planRemoteLookupTargets(
            records = latestRecords,
            activeProviderId = providerId,
            priorityYear = priorityYear ?: defaultAnnualReportYear(),
            alreadyAttemptedQueryIds = attemptedForSession,
            localFileExists = localFileExists,
            brokenCoverUrls = brokenSnapshot,
            forceRefreshMediaIds = forceSnapshot,
        )
        if (targets.isEmpty()) return

        var cacheDirty = false
        try {
            for (batch in targets.chunked(cp.player.app.insights.ListeningCoverEnricher.FETCH_BATCH_SIZE)) {
                currentCoroutineContext().ensureActive()
                if (activeProviderId() != providerId || sdkSessionChanges.value != sessionRev) break

                val result = runCatchingExceptCancellation {
                    backend.unifiedSource.getTrackOutcomes(batch.map { it.queryMediaId })
                }.getOrNull() ?: continue

                when (result) {
                    is BackendResult.Success -> {
                        val outcomes = result.data
                        val fetchedTracks = outcomes.mapNotNull { it.track }
                        val resolved = cp.player.app.insights.ListeningCoverEnricher.mapFetchedTracksToRecordMeta(
                            targets = batch,
                            tracks = fetchedTracks,
                            activeProviderId = providerId,
                            brokenCoverUrls = brokenSnapshot,
                        )
                        val terminalQueryIds = outcomes
                            .filter { outcome ->
                                outcome.track != null ||
                                    outcome.error == cp.player.sdk.FailureCategory.NOT_FOUND ||
                                    outcome.error == cp.player.sdk.FailureCategory.UNSUPPORTED ||
                                    outcome.error == "InvalidId"
                            }
                            .mapTo(HashSet()) { it.mediaId }
                        val snapshot = listeningMetaMutex.withLock {
                            terminalQueryIds.forEach { qid ->
                                attemptedCoverLookupKeys.add("$sessionPrefix$qid")
                            }
                            batch.forEach { t ->
                                if (t.queryMediaId in terminalQueryIds || t.recordMediaIds.any { it in resolved }) {
                                    forceRefreshMediaIds.removeAll(t.recordMediaIds.toSet())
                                }
                            }
                            if (cp.player.app.insights.ListeningCoverEnricher.mergeMeta(
                                    listeningTrackMetaCache,
                                    resolved,
                                    overwriteCover = true,
                                )
                            ) {
                                cacheDirty = true
                            }
                            listeningTrackMetaCache.toMap().also { listeningMetaSnapshot = it }
                        }
                        if (resolved.isNotEmpty()) {
                            var updated = false
                            _listeningRecords.update { list ->
                                val next = cp.player.core.insights.Insights.applyTrackMeta(
                                    list,
                                    snapshot,
                                    preferMetaCover = true,
                                )
                                if (next !== list) updated = true
                                next
                            }
                            if (updated) recomputeInsights()
                        }
                    }
                    is BackendResult.Unsupported -> {
                        listeningMetaMutex.withLock {
                            batch.forEach { attemptedCoverLookupKeys.add("$sessionPrefix${it.queryMediaId}") }
                        }
                    }
                    is BackendResult.Error -> {
                        // 临时网络或未就绪错误不拉黑，允许后续再次打开年度总结时重试
                    }
                }
            }
        } finally {
            if (cacheDirty) {
                withContext(NonCancellable) {
                    val finalSnapshot = listeningMetaMutex.withLock { listeningTrackMetaCache.toMap() }
                    runCatching { insightsStore.saveTrackMetaCache(finalSnapshot) }
                }
            }
        }
    }

    /**
     * 记录 id。
     *
     * 只用「开始时刻 + 随机数」而不是 UUID：两者碰撞概率都可忽略，而这一个不需要
     * 引入实验性的 `kotlin.uuid`，也不需要追加依赖。同步阶段它是去重主键，仅此而已。
     */
    private fun newRecordId(startedAt: Long): String =
        "$startedAt-${kotlin.random.Random.nextInt(0, Int.MAX_VALUE)}"

    /** 本机设备标识（统一委托 [InstallIdentity] 首次即生成落盘，不退回固定 `"local"`）。 */
    private fun deviceId(): String = cp.player.core.flags.InstallIdentity.getOrCreate(settings)

    private fun recomputeInsights() {
        val records = _listeningRecords.value
        val today = todayKey()
        _dailyInsights.value = cp.player.core.insights.Insights.aggregate(records)
        _insightsSummary.value = cp.player.core.insights.Insights.summarize(records, today)
        _availableReportYears.value = cp.player.core.insights.Insights.availableYears(records)
        recomputeAnnualTriggers()
    }

    /** 刷新当前年度总结的首页横幅与一次性弹窗时机状态。 */
    fun recomputeAnnualTriggers() {
        val now = cp.player.core.util.currentTimeMillis()
        val dt = cp.player.core.util.localDateTimeOf(now)
        val targetYear = cp.player.core.insights.AnnualReportEngine.targetReportYear(
            year = dt.year,
            month = dt.month,
            day = dt.day,
        )
        val report = annualReportFor(targetYear)
        val (showBanner, showPopup) = cp.player.core.insights.AnnualReportEngine.evaluateTrigger(
            mode = _annualPromptMode.value,
            nowMillis = now,
            report = report,
            promptedYear = _annualPromptedYear.value,
            dismissedBannerYear = _annualDismissedBannerYear.value,
        )
        _annualHomeBannerYear.value = if (showBanner) report.year else null
        _annualPendingPopupYear.value = if (showPopup) report.year else null
        if (report.hasEnoughData && (showBanner || showPopup)) {
            val lang = if (strings().insights === cp.player.app.i18n.InsightStringsEn) "en" else "zh"
            cp.player.app.insights.AnnualAiNarrativeService.shared.prewarmIfEligible(
                report = report,
                language = lang,
                lens = _annualNarrativeLens.value,
            )
        }
    }

    /** 生成指定年份的年度总结数据（纯计算，随内存记录自动最新）。 */
    fun annualReportFor(year: Int): cp.player.core.insights.AnnualReportData =
        cp.player.core.insights.AnnualReportEngine.generate(_listeningRecords.value, year)

    /** 默认目标年度（年末/元旦前两周指向上一年或本年）。 */
    fun defaultAnnualReportYear(): Int {
        val dt = cp.player.core.util.localDateTimeOf(cp.player.core.util.currentTimeMillis())
        val target = cp.player.core.insights.AnnualReportEngine.targetReportYear(dt.year, dt.month, dt.day)
        val years = _availableReportYears.value
        return when {
            target in years -> target
            years.isNotEmpty() -> years.first()
            else -> target
        }
    }

    fun setListeningRecordingEnabled(enabled: Boolean) {
        settings.putString(KEY_LISTENING_RECORDING_ENABLED, enabled.toString())
        _listeningRecordingEnabled.value = enabled
    }

    fun setListeningIncognito(enabled: Boolean) {
        settings.putString(KEY_LISTENING_INCOGNITO, enabled.toString())
        _listeningIncognito.value = enabled
    }

    fun setListeningMinRecordSeconds(seconds: Int) {
        val clamped = seconds.coerceIn(1, 60)
        settings.putString(KEY_LISTENING_MIN_RECORD_SEC, clamped.toString())
        _listeningMinRecordSeconds.value = clamped
    }

    fun setAnnualPromptMode(mode: cp.player.core.insights.AnnualPromptMode) {
        settings.putString(KEY_ANNUAL_PROMPT_MODE, mode.storageKey)
        _annualPromptMode.value = mode
        recomputeAnnualTriggers()
    }

    fun setAnnualAiNotesHidden(hidden: Boolean) {
        settings.putString(KEY_ANNUAL_AI_NOTES_HIDDEN, hidden.toString())
        _annualAiNotesHidden.value = hidden
    }

    fun setAnnualNarrativeLens(lens: cp.player.core.insights.AnnualNarrativeLens) {
        settings.putString(KEY_ANNUAL_NARRATIVE_LENS, lens.storageKey)
        _annualNarrativeLens.value = lens
    }

    fun markAnnualPrompted(year: Int) {
        settings.putString(KEY_ANNUAL_PROMPTED_YEAR, year.toString())
        _annualPromptedYear.value = year
        recomputeAnnualTriggers()
    }

    fun dismissAnnualBanner(year: Int) {
        settings.putString(KEY_ANNUAL_DISMISSED_BANNER_YEAR, year.toString())
        _annualDismissedBannerYear.value = year
        recomputeAnnualTriggers()
    }

    /** 重置年度弹窗与横幅关闭标记，允许立即再次体验开场提示时机。 */
    fun resetAnnualPromptTiming() {
        settings.remove(KEY_ANNUAL_PROMPTED_YEAR)
        settings.remove(KEY_ANNUAL_DISMISSED_BANNER_YEAR)
        _annualPromptedYear.value = null
        _annualDismissedBannerYear.value = null
        recomputeAnnualTriggers()
    }

    /** 导出全部听歌记录为 JSONL 文本。 */
    fun exportListeningRecordsJsonl(): String =
        insightsStore.exportJsonLines(_listeningRecords.value)

    /** 导入 JSONL 听歌记录（按 id 去重合并并落盘），返回 `(新增条数, 跳过坏行数)`。 */
    fun importListeningRecordsJsonl(content: String): Pair<Int, Int> {
        val parsed = insightsStore.parseJsonLines(content)
        val now = cp.player.core.util.currentTimeMillis()
        val valid = cp.player.core.sync.SyncMerge.sanitize(parsed.records, now)
        val missing = cp.player.core.sync.SyncMerge.missing(_listeningRecords.value, valid)
        if (missing.isEmpty()) return 0 to parsed.skippedLines
        val enrichedMissing = cp.player.core.insights.Insights.applyTrackMeta(missing, listeningMetaSnapshot)
        val written = runCatching { insightsStore.appendAll(enrichedMissing) }.getOrDefault(0)
        _listeningRecords.update { (it + enrichedMissing).sortedBy { r -> r.startedAt } }
        recomputeInsights()
        _coverEnrichTrigger.tryEmit(null)
        return written to parsed.skippedLines
    }

    /** 按年份清理听歌记录（不可逆）。 */
    fun clearListeningYear(year: Int): Boolean {
        _listeningRecords.update { list ->
            list.filterNot { cp.player.core.insights.Insights.yearOf(it.startedAt) == year }
        }
        recomputeInsights()
        return runCatching { insightsStore.clearYear(year) }.getOrDefault(false)
    }

    /** 清空全部听歌记录（不可逆）。UI 必须先经二次确认。 */
    fun clearListeningRecords(): Boolean {
        listeningMetaSnapshot = emptyMap()
        modelScope.launch(cp.player.core.util.PlatformDispatchers.IO) {
            listeningMetaMutex.withLock {
                listeningTrackMetaCache.clear()
                attemptedCoverLookupKeys.clear()
                brokenCoverUrls.clear()
                attemptedBrokenRefreshKeys.clear()
                forceRefreshMediaIds.clear()
            }
        }
        _listeningRecords.value = emptyList()
        recomputeInsights()
        return runCatching { insightsStore.clear() }.getOrDefault(false)
    }

    private val _insightsWriteError = MutableStateFlow<String?>(null)

    /**
     * 最近一次听歌记录写入失败的原因；null 表示正常。
     *
     * 写盘失败**不能**打断播放（收尾路径上抛异常会把播放流程带崩），但也不能静默 ——
     * 静默吞掉的表现是「统计数字莫名其妙不涨」，用户只会以为功能坏了。
     * 由习惯页读它显示一条提示。
     */
    val insightsWriteErrorFlow: StateFlow<String?> = _insightsWriteError.asStateFlow()

    // ============ 激进保活（Android） ============

    private val _aggressiveStandby = MutableStateFlow(
        settings.getString(KEY_AGGRESSIVE_STANDBY)?.toBooleanStrictOrNull() ?: false,
    )

    /**
     * 是否启用激进保活。
     *
     * 默认关。开启后由平台侧持有 Wi-Fi / 组播锁，并在退到后台后维持一段在线窗口，
     * 让设备发现（换设备播放）在本机不处于前台时仍可能命中。
     * **代价是耗电**，所以必须由用户显式开启，且设置页要如实写明代价。
     */
    val aggressiveStandbyFlow: StateFlow<Boolean> = _aggressiveStandby.asStateFlow()

    fun setAggressiveStandby(enabled: Boolean) {
        settings.putString(KEY_AGGRESSIVE_STANDBY, enabled.toString())
        _aggressiveStandby.value = enabled
        cp.player.app.platform.applyAggressiveStandby(enabled)
    }

    /** 恢复持久化的保活设置（启动时调用一次）。 */
    fun restoreAggressiveStandby() = cp.player.app.platform.applyAggressiveStandby(_aggressiveStandby.value)

    // ============ 日历墙配色 ============

    private val _heatmapGreen = MutableStateFlow(
        settings.getString(KEY_HEATMAP_GREEN)?.toBooleanStrictOrNull() ?: false,
    )

    /**
     * 日历墙是否使用 GitHub 经典绿。
     *
     * 默认 false —— 跟随主题取色。默认成绿会让日历墙成为全应用唯一
     * 「不跟着封面取色变」的地方（设置页图标曾因同类问题改过一轮）。
     */
    val heatmapGreenFlow: StateFlow<Boolean> = _heatmapGreen.asStateFlow()

    fun setHeatmapGreen(enabled: Boolean) {
        settings.putString(KEY_HEATMAP_GREEN, enabled.toString())
        _heatmapGreen.value = enabled
    }

    // ============ 局域网设备发现 ============

    private const val KEY_DEVICE_NAME = "device_name"

    /**
     * 本机设备身份（首次访问时生成并**立即落盘**）。
     *
     * ⚠️ deviceId 必须在首次生成时就写入：它是设备表的去重键、将来的同步游标键 ——
     * 每次启动都重新生成的话，对端会把同一台机器当成不断出现的新设备。
     */
    private val _deviceIdentity: cp.player.core.sync.DeviceIdentity by lazy {
        val deviceId = cp.player.core.flags.InstallIdentity.getOrCreate(settings)
        val name = settings.getString(KEY_DEVICE_NAME)?.takeIf { it.isNotBlank() }
            ?: cp.player.core.sync.defaultDeviceName()
                .also { settings.putString(KEY_DEVICE_NAME, it) }

        cp.player.core.sync.DeviceIdentity(
            deviceId = deviceId,
            name = name,
            platform = cp.player.core.sync.currentPlatformLabel(),
            appVersion = cp.player.app.version.AppVersion.fullVersion,
        )
    }

    /** 本机设备身份（名称、平台、版本）。设备页展示与信标广播都用它。 */
    val deviceIdentity: cp.player.core.sync.DeviceIdentity get() = _deviceIdentity

    private val _deviceDiscovery: cp.player.core.sync.SyncDiscovery by lazy {
        cp.player.core.sync.createSyncDiscovery(
            identity = _deviceIdentity,
            // 信标广播的端口 = 对端将来访问本机同步接口用的端口（复用 LocalServer 的端口）。
            resolveStreamPort = { localServerConfig().streamPort },
        )
    }

    /** 已发现的局域网设备（最新出现的排最前；含刚掉线的，按 lastSeenAt 现算在线与否）。 */
    val discoveredPeersFlow: StateFlow<List<cp.player.core.sync.PeerState>> get() = _deviceDiscovery.peers

    /** 发现层是否正在监听。 */
    val deviceDiscoveryRunningFlow: StateFlow<Boolean> get() = _deviceDiscovery.running

    /** 发现层启动失败原因；null 表示正常。 */
    val deviceDiscoveryErrorFlow: StateFlow<String?> get() = _deviceDiscovery.lastError

    /**
     * 发现层诊断计数。「搜不到设备」的三种真因（本机收不到任何包 / 收到了
     * 但不是 CPPlayer 的包 / 只收到自己的回环）在设备列表上都表现为同一个
     * 空白 —— 这组数字就是用来把它们区分开的，读法见 [DiscoveryStats]。
     */
    val deviceDiscoveryStatsFlow: StateFlow<cp.player.core.sync.DiscoveryStats>
        get() = _deviceDiscovery.stats

    // ---- 在局域网中可见 ----

    private const val KEY_LAN_VISIBLE = "lan_visible"

    private val _lanVisible = MutableStateFlow(
        settings.getString(KEY_LAN_VISIBLE)?.toBooleanStrictOrNull() ?: true,
    )

    /**
     * 是否在局域网中可见（持续广播信标并监听同网段的信标）。
     *
     * 默认**开**。曾按「最小暴露面」默认关，但实测暴露了一个更伤可用性的问题：
     * 「应用开着」和「停留在设备页」被当成了两件事 —— 用户手机明明一直开着
     * CPPlayer，电脑那边却永远搜不到，只能得到一个空白列表和一句「去打开设置页」。
     * 发现信标只有 ~200 字节、3 秒一发，耗电与暴露面都可忽略；而「可见」是
     * 无感同步与转移的**前提** —— 两台设备互相看不见，后面所有功能都不存在。
     */
    val lanVisibleFlow: StateFlow<Boolean> = _lanVisible.asStateFlow()

    fun setLanVisible(visible: Boolean) {
        settings.putString(KEY_LAN_VISIBLE, visible.toString())
        _lanVisible.value = visible
        if (visible) startDeviceDiscovery() else _deviceDiscovery.stop()
    }

    /**
     * 恢复局域网可见性（启动时调用）。
     *
     * 默认开 ⇒ 应用一启动就在局域网中可见、可被发现 —— 这就是「入口不明确」
     * 的最终答案：**没有入口**。用户不需要先翻到某个页面，两台设备只要都在
     * 运行 CPPlayer 就能互相看见。
     */
    fun restoreLanVisibility() {
        if (_lanVisible.value) startDeviceDiscovery()
    }

    /** 开始设备发现（幂等）。正常路径由 [restoreLanVisibility] / [setLanVisible] 驱动。 */
    fun startDeviceDiscovery() { _deviceDiscovery.start() }

    /**
     * 停止设备发现。
     *
     * ⚠️ 「在局域网中可见」开着时这里是**空操作**：自动同步与转移都依赖
     * 发现层持续在线 —— 关闭设备页不等于用户想让本机从局域网里消失
     * （页面关闭即停的旧策略正是「手机开着、电脑搜不到」的直接原因）。
     * 真正下线的路径是 [setLanVisible]（false），那会直接停掉发现层。
     */
    fun stopDeviceDiscovery() {
        if (!_lanVisible.value) _deviceDiscovery.stop()
    }
    // ============ 局域网同步（听歌记录） ============

    private const val KEY_LAN_SYNC = "lan_sync_enabled"

    /** 自动同步的节奏。60s：对个人设备而言开销可忽略，且能让「刚打开另一台」很快被感知。 */
    private const val SYNC_INTERVAL_MS = 60_000L

    /** 单次同步最多接收的记录数。同步面未认证，这是防灌水的第二道闸（第一道是字段校验）。 */
    private const val SYNC_MAX_INGEST = 5_000

    /** 局域网同步的运行状态（给设备页展示）。 */
    data class LanSyncState(
        val serverRunning: Boolean = false,
        val error: String? = null,
        val lastSyncAt: Long? = null,
        val lastSyncSummary: String = "",
    )

    private val _lanSyncEnabled = MutableStateFlow(
        settings.getString(KEY_LAN_SYNC)?.toBooleanStrictOrNull() ?: false,
    )

    /**
     * 是否开启局域网同步。
     *
     * ⚠️ **默认关，且必须如实告知代价**：开启后本机会在局域网监听一个未认证的
     * 同步端口，同网段任何设备都能读写本机的**听歌记录**（能读写的仅此一项 ——
     * 不含账号、凭据、歌单、收藏）。之所以仍按用户要求做成「无感」，
     * 是因为逐台输配对码就是把「入口不明确」换成另一种摩擦；配对（方案 §3.3）
     * 落地后应替换成令牌鉴权。
     */
    val lanSyncEnabledFlow: StateFlow<Boolean> = _lanSyncEnabled.asStateFlow()

    private val _lanSyncState = MutableStateFlow(LanSyncState())

    /** 同步服务与最近一次交换的结果。 */
    val lanSyncStateFlow: StateFlow<LanSyncState> = _lanSyncState.asStateFlow()

    private var syncServer: cp.player.core.sync.SyncTransport.Server? = null
    private var syncLoopJob: kotlinx.coroutines.Job? = null

    fun setLanSyncEnabled(enabled: Boolean) {
        settings.putString(KEY_LAN_SYNC, enabled.toString())
        _lanSyncEnabled.value = enabled
        if (enabled) startLanSync() else stopLanSync()
    }

    /**
     * 恢复持久化的同步开关（启动时调用）。
     *
     * **开启时这里就是「启动时自动尝试同步」的入口**：服务端开始监听、
     * 发现层开始跑、同步循环先立刻交换一次再进入定时轮询。
     */
    fun restoreLanSync() {
        if (_lanSyncEnabled.value) startLanSync()
    }

    // ============ 无缝转移播放 ============

    /**
     * 一次转移的**状态**（不是文案）。
     *
     * ### 为什么不能只发一个字符串
     *
     * 旧版这里发的是成品中文串，UI 靠 `msg.startsWith("转移失败")` 决定配色 ——
     * **状态与文案耦死了**：文案一改（翻译 / 改措辞），那个判断静默失配，
     * 失败提示会显示成普通信息色，且**没有任何编译或测试能发现**。
     *
     * 所以这里只发「发生了什么」，`textOf(strings)` 在渲染那一刻才组出文案。
     * 判成败看 [HandoffState.failed]，与用哪个语言无关。
     */
    sealed interface HandoffState {
        /** 本机没有正在播放的曲目，无从转移。 */
        data object NoTrack : HandoffState

        /** 正在转移中。 */
        data class Starting(val deviceName: String) : HandoffState

        /** 转移成功：本机已暂停、进度保留。 */
        data class Done(val deviceName: String) : HandoffState

        /** 转移失败；本机继续播放。 [reason] 是协议层给的原因，可能为空。 */
        data class Failed(val reason: String?) : HandoffState

        /** 本机是目标端，接管了对端的播放。 */
        data class TakenOver(val fromName: String, val trackName: String) : HandoffState

        /** 接管失败。 */
        data class TakeOverFailed(val fromName: String, val reason: String) : HandoffState

        /** 失败态 —— UI 据此上错误色。 */
        val failed: Boolean
            get() = this is Failed || this is TakeOverFailed || this is NoTrack

        /** 组出给用户看的文案（两种语言共用同一套判据）。 */
        fun textOf(strings: cp.player.app.i18n.CpStrings): String = when (this) {
            is NoTrack -> strings.standby.handoffNoTrack
            is Starting -> strings.standby.handoffStarting(deviceName)
            is Done -> strings.standby.handoffDone(deviceName)
            is Failed -> strings.standby.handoffFailed(
                reason?.takeIf { it.isNotBlank() } ?: strings.standby.noResponse,
            )
            is TakenOver -> strings.standby.handoffTakenOver(fromName, trackName)
            is TakeOverFailed -> strings.standby.handoffTakeOverFailed(fromName, reason)
        }
    }

    /** 最近一次转移的状态；`null` = 还没发起过。给设备页与设备选择弹层展示。 */
    private val _handoffState = MutableStateFlow<HandoffState?>(null)
    val handoffStateFlow: StateFlow<HandoffState?> = _handoffState.asStateFlow()
    private val handoffSending = MutableStateFlow(false)

    /**
     * 把本机当前播放**无缝转移**到目标设备。
     *
     * ### 铁律：收到 READY（`accepted=true`）之前绝不动本机播放
     * 目标端是「真的出声了」才应答的 —— 先停再起会留下一段谁都不响的空窗。
     * 超时 / 拒绝 / 无响应时本机**什么都不做**，只提示失败；用户听感零损失。
     * 成功后本机只是**暂停**（保留进度与队列），随时可以一键接着放。
     *
     * ⚠️ 目标端必须开着「自动同步」（同步服务在监听）且已登录同一音源，
     * 否则它无法解析曲目 —— 这会表现为明确的失败提示，而不是静音。
     */
    fun handoffTo(address: String, deviceName: String) {
        val st = playback.state.value
        val track = st.currentTrack
        if (track == null) {
            _handoffState.value = HandoffState.NoTrack
            return
        }
        val wasPlaying = st.isPlaying
        val positionMs = st.positionMs
        // 队列一起带走：目标端重建后「下一首/上一首」在那边照样能用。
        // currentIndex 越界（乱序/随机模式下的边缘态）时按单首转移降级。
        val queue = st.queue.map {
            cp.player.core.sync.HandoffTrack(
                mediaId = it.mediaId,
                title = it.title,
                artist = it.artist,
                album = it.album,
                coverUrl = it.coverUrl,
                durationMs = it.durationMs,
            )
        }
        val queueIndex = st.currentIndex
            .takeIf { queue.isNotEmpty() && it in queue.indices && queue[it].mediaId == track.id }
            ?: -1
        if (!handoffSending.compareAndSet(expect = false, update = true)) return
        _handoffState.value = HandoffState.Starting(deviceName)
        modelScope.launch(kotlinx.coroutines.Dispatchers.Main) {
            try {
                val result = kotlinx.coroutines.withContext(cp.player.core.util.PlatformDispatchers.IO) {
                    cp.player.core.sync.SyncTransport.handoff(
                        address,
                        cp.player.core.sync.HandoffRequest(
                            fromDeviceId = deviceIdentity.deviceId,
                            fromName = deviceIdentity.name,
                            mediaId = track.id,
                            trackName = track.name,
                            artist = track.artist,
                            positionMs = positionMs,
                            wasPlaying = wasPlaying,
                            sentAt = cp.player.core.util.currentTimeMillis(),
                            queue = queue,
                            queueIndex = queueIndex,
                            startTimeoutMs = cp.player.core.sync.HANDOFF_MAX_START_TIMEOUT_MS,
                        ),
                    )
                }
                if (result?.accepted == true) {
                    val current = playback.state.value
                    if (wasPlaying && current.currentTrack?.id == track.id && current.isPlaying) {
                        playback.pause()
                    }
                    _handoffState.value = HandoffState.Done(deviceName)
                } else {
                    _handoffState.value = HandoffState.Failed(result?.message)
                }
            } finally {
                handoffSending.value = false
            }
        }
    }

    /**
     * 接管对端推来的播放（目标端，suspend —— 应答前要等真的出声）。
     *
     * 播控线程约定与 `IntegrationService` 相同：写操作必须回
     * `Dispatchers.Main`（Android 主线程 / 桌面 EDT）。
     * READY 由播放控制器确认。曲名已经显示时，引擎可能还没有收到音频。
     */
    private suspend fun receiveHandoff(req: cp.player.core.sync.HandoffRequest): cp.player.core.sync.HandoffResult {
        val result = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
            val queueIndex = req.queueIndex.takeIf { req.queue.getOrNull(it)?.mediaId == req.mediaId }
            val accepted = kotlinx.coroutines.withTimeoutOrNull(req.startTimeoutMs) {
                playback.takeOverQueue(
                    mediaIds = if (queueIndex != null) req.queue.map { it.mediaId } else listOf(req.mediaId),
                    startIndex = queueIndex ?: 0,
                    positionMs = req.positionMs,
                    playWhenReady = req.wasPlaying,
                )
            }
            when (accepted) {
                true -> cp.player.core.sync.HandoffResult(accepted = true)
                false -> cp.player.core.sync.HandoffResult(message = "本机未能接管该曲目")
                null -> cp.player.core.sync.HandoffResult(message = "本机播放未能在时限内启动")
            }
        }
        val from = req.fromName.ifBlank { req.fromDeviceId.take(8) }
        _handoffState.value = if (result.accepted) {
            HandoffState.TakenOver(from, req.trackName)
        } else {
            // 失败原因来自对端（可能是它不认识的旧版本说法的中文），原样透出。
            HandoffState.TakeOverFailed(req.fromName.ifBlank { from }, result.message.orEmpty())
        }
        return result
    }

    private fun startLanSync() {
        if (syncServer == null) {
            val server = cp.player.core.sync.SyncTransport.Server(
                snapshotProvider = {
                    cp.player.core.sync.SyncSnapshot(
                        deviceId = deviceIdentity.deviceId,
                        name = deviceIdentity.name,
                        records = _listeningRecords.value,
                    )
                },
                onIncoming = { snapshot -> ingestRemote(snapshot) },
                onHandoff = { req -> receiveHandoff(req) },
                onStateChanged = { running, err ->
                    _lanSyncState.value = _lanSyncState.value.copy(serverRunning = running, error = err)
                },
            )
            server.start()
            syncServer = server
        }
        // 没有发现层就拿不到对端 IP —— 同步依赖它，这里顺手确保它在跑。
        startDeviceDiscovery()
        if (syncLoopJob == null) {
            syncLoopJob = modelScope.launch(cp.player.core.util.PlatformDispatchers.IO) {
                // 先立刻交换一次：这就是「启动时自动尝试同步」。
                syncWithOnlinePeers()
                while (true) {
                    kotlinx.coroutines.delay(SYNC_INTERVAL_MS)
                    syncWithOnlinePeers()
                }
            }
        }
    }

    private fun stopLanSync() {
        syncLoopJob?.cancel()
        syncLoopJob = null
        syncServer?.stop()
        syncServer = null
        _lanSyncState.value = _lanSyncState.value.copy(serverRunning = false)
    }

    /** 与当前所有在线设备各交换一次（双向：先拉并合并，再把并集推回去）。 */
    fun syncNow() {
        modelScope.launch(cp.player.core.util.PlatformDispatchers.IO) { syncWithOnlinePeers() }
    }

    private suspend fun syncWithOnlinePeers() {
        val now = cp.player.core.util.currentTimeMillis()
        val online = cp.player.core.sync.Peers.online(_deviceDiscovery.peers.value, now)
        if (online.isEmpty()) {
            _lanSyncState.value = _lanSyncState.value
                .copy(lastSyncAt = now, lastSyncSummary = "没有在线设备")
            return
        }

        var contacted = 0
        var received = 0
        var pushed = 0
        val collected = ArrayList<cp.player.core.insights.PlayRecord>()

        online.forEach { peer ->
            val snapshot = cp.player.core.sync.SyncTransport.pull(peer.address) ?: return@forEach
            contacted++
            val mine = _listeningRecords.value
            val theirs = cp.player.core.sync.SyncMerge.sanitize(snapshot.records, now)
            // 推**并集**而不是只推自己的新增：对端按 id 去重后，缺的正好是它没有的
            // —— 一来一回两边都齐，这才是「无论谁新谁旧、交替使用」都成立的合并。
            val union = cp.player.core.sync.SyncMerge.merge(mine, theirs)
            pushed += cp.player.core.sync.SyncTransport.push(
                peer.address,
                cp.player.core.sync.SyncSnapshot(
                    deviceId = deviceIdentity.deviceId,
                    name = deviceIdentity.name,
                    records = union,
                ),
            )
            collected.addAll(cp.player.core.sync.SyncMerge.missing(mine, union))
        }

        val incoming = collected.take(SYNC_MAX_INGEST)
        if (incoming.isNotEmpty()) {
            val enrichedIncoming = cp.player.core.insights.Insights.applyTrackMeta(incoming, listeningMetaSnapshot)
            var ok = 0
            enrichedIncoming.forEach { r ->
                if (runCatching { insightsStore.append(r) }.getOrDefault(false)) ok++
            }
            received = ok
            _listeningRecords.update { it + enrichedIncoming }
            recomputeInsights()
            _coverEnrichTrigger.tryEmit(null)
        }

        _lanSyncState.value = _lanSyncState.value.copy(
            lastSyncAt = now,
            lastSyncSummary = "联系 $contacted 台 · 收到 $received 条 · 推送 $pushed 条",
        )
    }

    /**
     * 收下对端推来的记录：校验 → 去重 → 只把**本机没有的**落盘。
     *
     * 返回实际接受的条数（给应答里的 `accepted`，让对端能判断交换是否真的发生了）。
     * 落盘失败的那几条**仍然计入内存与统计** —— 磁盘问题不该让这次同步白做，
     * 但 [insightsWriteErrorFlow] 会亮出来。
     */
    private fun ingestRemote(snapshot: cp.player.core.sync.SyncSnapshot): Int {
        val now = cp.player.core.util.currentTimeMillis()
        val valid = cp.player.core.sync.SyncMerge.sanitize(snapshot.records, now)
        val missing = cp.player.core.sync.SyncMerge.missing(_listeningRecords.value, valid)
            .take(SYNC_MAX_INGEST)
        if (missing.isEmpty()) return 0

        val enrichedMissing = cp.player.core.insights.Insights.applyTrackMeta(missing, listeningMetaSnapshot)
        var accepted = 0
        enrichedMissing.forEach { r ->
            if (runCatching { insightsStore.append(r) }.getOrDefault(false)) accepted++
        }
        _insightsWriteError.value = if (accepted == enrichedMissing.size) null else "部分听歌记录写入失败"
        _listeningRecords.update { it + enrichedMissing }
        recomputeInsights()
        _coverEnrichTrigger.tryEmit(null)
        return accepted
    }


    // ============ Provider 管理（封装 [MusicBackend] 并返回类型安全结果） ============

    fun availableProviders(): List<BackendProvider> = backend.getAvailableProviders()

    private fun onActiveProviderActivated(syncQuality: Boolean = true) {
        bumpSourceGeneration()
        if (syncQuality) syncPlaybackQuality()
        val active = activeProvider()
        if (active == null) {
            profileRefreshJob?.cancel()
            profileRefreshJob = null
            unreadRefreshJob?.cancel()
            unreadRefreshJob = null
            _userProfile.value = null
            _unreadMessages.value = 0
            syncMessageWatch()
            modelScope.launch { runCatching { playback.refreshFavorites() } }
            return
        }
        if (isolationSwitchAccount()) {
            // 切换瞬间立即切换为新音源自己的本地账号快照（未登录时置 null），
            // 防止新音源离线/不支持会话接口时把上一个音源的账号资料继续留在界面上。
            profileRefreshJob?.cancel()
            profileRefreshJob = null
            unreadRefreshJob?.cancel()
            unreadRefreshJob = null
            _userProfile.value = getCachedUserProfile()
            _unreadMessages.value = 0
            syncMessageWatch()
            refreshUserProfile()
        }
    }

    /** Repository installation already switched the backend; refresh UI caches without switching twice. */
    internal fun onRepositoryProviderInstalled(providerId: String) {
        if (activeProviderId() != providerId || activeProvider()?.isReady() != true) return
        onActiveProviderActivated(syncQuality = true)
    }

    fun activeProvider(): BackendProvider? = runCatching { backend.activeProvider() }.getOrNull()

    fun onProviderConfigurationChanged(providerId: String) {
        if (activeProviderId() != providerId) return
        onActiveProviderActivated(syncQuality = false)
    }

    fun switchProvider(provider: BackendProvider): BackendResult<Unit> {
        val result = backend.switchProvider(provider)
        if (result is BackendResult.Success) {
            onActiveProviderActivated(syncQuality = true)
        }
        return result
    }

    /** 切换 Provider，返回是否成功（便捷版，错误信息存入 [lastSwitchError]）。 */
    var lastSwitchError: String? = null
        private set

    fun switchOrReport(provider: BackendProvider): Boolean {
        val result = backend.switchProvider(provider)
        lastSwitchError = (result as? BackendResult.Error)?.message
            ?: (result as? BackendResult.Unsupported)?.message
        if (result.isSuccess) {
            onActiveProviderActivated(syncQuality = true)
        }
        return result.isSuccess
    }

    fun migrateProviderData(oldId: String?, newId: String) {
        if (oldId.isNullOrBlank() || oldId == newId) return
        runCatching {
            val oldCookie = cookieStorage.getCookie(oldId)
            if (!oldCookie.isNullOrEmpty() && cookieStorage.getCookie(newId).isNullOrEmpty()) {
                cookieStorage.saveCookie(newId, oldCookie)
            }
            val oldAccounts = settings.getString("saved_accounts_$oldId")
            if (!oldAccounts.isNullOrEmpty() && settings.getString("saved_accounts_$newId").isNullOrEmpty()) {
                settings.putString("saved_accounts_$newId", oldAccounts)
            }
            val oldActiveUid = settings.getString("active_account_$oldId")
            if (!oldActiveUid.isNullOrEmpty() && settings.getString("active_account_$newId").isNullOrEmpty()) {
                settings.putString("active_account_$newId", oldActiveUid)
            }
        }
    }

    /** 导入模块，自动检查同名/同 ID 自动更新，此前无活跃或更新当前活跃时自动激活，返回 [ImportResult]。 */
    fun importModule(zipPath: String): ImportResult {
        val result = backend.importModule(zipPath)
        when (result) {
            is ImportResult.Activated -> {
                migrateProviderData(result.replacedProviderId, result.provider.id)
                onActiveProviderActivated(syncQuality = true)
            }
            is ImportResult.Loaded -> {
                migrateProviderData(result.replacedProviderId, result.provider.id)
            }
            is ImportResult.PendingRestart -> Unit
            is ImportResult.Failed -> Unit
        }
        return result
    }

    /**
     * 用 zip 包更新已安装模块（支持包内 manifest.id 或名称匹配目标音源），
     * 更新活跃 Provider 时自动重新激活新实例，返回 [ImportResult]。
     */
    fun updateModule(zipPath: String, targetId: String): ImportResult {
        val result = backend.updateModule(zipPath, targetId)
        when (result) {
            is ImportResult.Activated -> {
                migrateProviderData(result.replacedProviderId, result.provider.id)
                onActiveProviderActivated(syncQuality = true)
            }
            is ImportResult.Loaded -> {
                migrateProviderData(result.replacedProviderId, result.provider.id)
            }
            is ImportResult.PendingRestart -> Unit
            is ImportResult.Failed -> Unit
        }
        return result
    }

    /** 导出模块目录为 zip 文件（用于分享 / 备份音源模块），返回 [BackendResult]。 */
    fun exportModule(providerId: String, zipPath: String): BackendResult<Unit> =
        backend.exportModule(providerId, zipPath)

    /** 删除模块，返回 [BackendResult]。 */
    fun deleteProvider(id: String): BackendResult<Unit> {
        val wasActive = activeProviderId() == id
        val result = backend.deleteModule(id)
        if (result is BackendResult.Success && wasActive) {
            onActiveProviderActivated(syncQuality = true)
        }
        return result
    }

    /** 旧版非 SDK Provider API V1/V3 的待清理列表；仅用于确认弹窗展示。 */
    fun legacyProviderModulesToRemove(): List<cp.player.core.provider.LegacyProviderModule> =
        backend.findLegacyProviderModules()

    /** 保存用户确认的清理请求；目标版本真正启动后才删除仍匹配的旧模块目录。 */
    fun scheduleLegacyProviderCleanup(ids: Set<String>, targetVersionName: String): BackendResult<Unit> =
        backend.queueLegacyProviderCleanup(ids, targetVersionName)

    val lastLoadError: String? get() = backend.lastLoadError
}
