package cp.player.app.presentation.home

import cp.player.app.AppModel
import cp.player.app.i18n.CpStrings
import cp.player.app.presentation.UiPresenter
import cp.player.core.BackendResult
import cp.player.core.util.runCatchingExceptCancellation
import cp.player.core.music.AlbumSummary
import cp.player.core.music.ArtistSummary
import cp.player.core.music.BannerItem
import cp.player.core.music.MusicResult
import cp.player.core.music.PlaylistSummary
import cp.player.core.music.isRemote
import cp.player.core.music.RankingSummary
import cp.player.core.music.TrackSummary
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.concurrent.Volatile

/**
 * 「发现歌单」区的三种来源。
 *
 * 首页原先把「推荐歌单」和「热门歌单」做成**上下两个内容同构的栅格** ——
 * 同样的卡片、同样的排布，只是数据源不同，在桌面上一眼就是两块重复的版面。
 * 合并成一个区块 + 分段切换后，版面少一半、信息量不变。
 *
 * 只有 [Recommended] 在首屏就拉取，另两个等用户真的切过去再拉（见 [HomePresenter.selectPlaylistSource]）。
 */
enum class PlaylistSource {
    Recommended,
    Hot,
    Premium,
}

/**
 * 「新歌速递」的地区筛选，取值与上游 `top/song` 的 `type` 一一对应。
 */
enum class NewSongRegion(val type: Int) {
    All(0),
    Chinese(7),
    Western(96),
    Japanese(8),
    Korean(16),
}

private const val HOME_SECTION_RETRY_DELAY_MS = 600L

data class HomeUiState(
    val dailySongs: List<TrackSummary> = emptyList(),
    /**
     * 日推首轮请求是否已经落定（拿到结果或已重试完仍为空 / 失败）。
     * UI 用它区分「还没拉完」与「确实 0 首」：加载完成前不显示 0 首，
     * 避免其他区块先回来时首页闪现 0 首日推。
     */
    val dailyLoaded: Boolean = false,
    val banners: List<BannerItem> = emptyList(),
    val rankings: List<RankingSummary> = emptyList(),
    val newAlbums: List<AlbumSummary> = emptyList(),
    val hotArtists: List<ArtistSummary> = emptyList(),
    val newSongs: List<TrackSummary> = emptyList(),
    val recommendedPlaylists: List<PlaylistSummary> = emptyList(),
    val personalizedPlaylists: List<PlaylistSummary> = emptyList(),
    val hotPlaylists: List<PlaylistSummary> = emptyList(),
    val premiumPlaylists: List<PlaylistSummary> = emptyList(),
    val userPlaylists: List<PlaylistSummary> = emptyList(),
    val likedPlaylist: PlaylistSummary? = null,
    val playlistSource: PlaylistSource = PlaylistSource.Recommended,
    val playlistSourceLoading: Boolean = false,
    val newSongRegion: NewSongRegion = NewSongRegion.All,
    val newSongsLoading: Boolean = false,
    val loading: Boolean = true,
    val error: String? = null,
) {
    /** 当前「发现歌单」区块该展示的列表。 */
    val visiblePlaylists: List<PlaylistSummary>
        get() = when (playlistSource) {
            PlaylistSource.Recommended -> (recommendedPlaylists + personalizedPlaylists).distinctBy { it.resourceId }
            PlaylistSource.Hot -> hotPlaylists
            PlaylistSource.Premium -> premiumPlaylists
        }

    /**
     * 侧栏歌单列表：**剔除收藏夹**（`xx喜欢的音乐`）。
     *
     * 侧栏里「我喜欢的音乐」是一个独立入口，收藏夹再以歌单身份出现一次就是同一个目的地
     * 有两个条目。两条判据并用：先按名字（平台命名固定），再按 [likedPlaylist] 的 id
     * 兜底 —— 后者能覆盖名字不落在该后缀上的小众平台。
     */
    val sidebarPlaylists: List<PlaylistSummary>
        get() {
            val likedId = likedPlaylist?.resourceId
            return userPlaylists.filter { it.resourceId != likedId && !isLikedPlaylistName(it.name) }
        }

    /**
     * 所有内容源都空 —— 用来区分「加载完成但确实没有内容」与「有内容」。
     * [error] 非空时不算空：那种情况下页面已经有一条明确的失败提示，再叠一条空态是噪音。
     */
    val isEmptyHome: Boolean
        get() = error == null &&
            dailySongs.isEmpty() &&
            banners.isEmpty() &&
            rankings.isEmpty() &&
            newAlbums.isEmpty() &&
            hotArtists.isEmpty() &&
            newSongs.isEmpty() &&
            visiblePlaylists.isEmpty()

    /**
     * 是否已经拿到过**任何**内容（不看 [error]）。
     *
     * 刷新分流用：有内容 ⇒ 静默刷新（不置 [loading]，旧内容留在原地）；
     * 没内容 ⇒ 首屏加载（全屏加载态）。侧栏实例（loadDiscovery=false）只有
     * 用户歌单一栏，[userPlaylists] 也算在内。
     */
    val hasAnyContent: Boolean
        get() = dailySongs.isNotEmpty() ||
            banners.isNotEmpty() ||
            rankings.isNotEmpty() ||
            newAlbums.isNotEmpty() ||
            hotArtists.isNotEmpty() ||
            newSongs.isNotEmpty() ||
            recommendedPlaylists.isNotEmpty() ||
            personalizedPlaylists.isNotEmpty() ||
            hotPlaylists.isNotEmpty() ||
            premiumPlaylists.isNotEmpty() ||
            userPlaylists.isNotEmpty()
}

/**
 * 是否「收藏夹」歌单 —— 即各音乐平台自动生成的那个「xx喜欢的音乐」。
 *
 * 判据刻意**只看名字后缀**：它是平台固定命名（网易云是「{昵称}喜欢的音乐」），
 * 而 `name.contains("喜欢")` 会把用户自己建的「喜欢的翻唱」也误判进来 ——
 * 那种歌单不是收藏夹，不该被当成「我喜欢的音乐」。
 *
 * 用于两处：① [HomePresenter.pickLikedPlaylist] 挑出收藏夹；
 * ② [HomeUiState.sidebarPlaylists] 把它从侧栏歌单列表里剔除（已有独立入口，不重复出现）。
 */
internal fun isLikedPlaylistName(name: String): Boolean {
    val trimmed = name.trim()
    if (trimmed.endsWith("喜欢的音乐") || trimmed.endsWith("喜欢的歌曲")) return true
    val lower = trimmed.lowercase()
    return lower.endsWith("liked songs") ||
        lower.endsWith("favorite songs") ||
        lower.endsWith("favourite songs") ||
        lower == "likes"
}

/**
 * 首页的框架无关呈现契约。
 */
interface HomeContract : UiPresenter<HomeUiState> {
    val refreshing: StateFlow<Boolean>
    fun playPersonalFm(strings: CpStrings)
    fun isServerPlaylist(playlist: PlaylistSummary): Boolean
    fun isPlaylistOwner(playlist: PlaylistSummary): Boolean
    fun playPlaylist(playlist: PlaylistSummary, strings: CpStrings)
    fun queuePlaylist(playlist: PlaylistSummary, strings: CpStrings)
    fun downloadPlaylist(playlist: PlaylistSummary, strings: CpStrings)
    fun deleteOrUnsubscribePlaylist(playlist: PlaylistSummary, strings: CpStrings)
    fun refresh(force: Boolean = false)
    fun selectPlaylistSource(source: PlaylistSource)
    fun selectNewSongRegion(region: NewSongRegion)
}

/**
 * 首页状态机（框架无关）。
 *
 * @param loadDiscovery 是否加载「发现」内容。桌面侧栏只需要 [HomeUiState.likedPlaylist]
 *   与 [HomeUiState.userPlaylists]，却也会构造一个 HomePresenter；不关掉这条支路的话，
 *   首页那一屏七八个并发请求会被整份重打一遍（侧栏跟着首页一起刷）。侧栏传 `false`，
 *   它只会拉一次用户歌单。
 */
class HomePresenter(
    override val scope: CoroutineScope,
    private val loadDiscovery: Boolean = true,
    private val notify: (String) -> Unit = {},
) : HomeContract {
    private val _state = MutableStateFlow(HomeUiState(loading = loadDiscovery))
    override val state: StateFlow<HomeUiState> = _state.asStateFlow()

    /**
     * 是否有刷新请求在途（与 [HomeUiState.loading] 分开：后者为 true 时整页会被
     * 全屏加载态顶掉，只在首屏无内容时才置位；这里驱动的是下拉刷新指示器，
     * 已有内容的刷新是**静默**的 —— 旧内容留在原地，拉完一次性替换）。
     */
    private val _refreshing = MutableStateFlow(false)
    override val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    /**
     * 地区 → 已拉取的新歌速递。来回切地区时直接复用，避免每切一次都闪一遍加载态。
     * 只在主线程读写（[scope] 与 `MusicBackend.backendScope` 同为 Main），
     * 因此不需要额外同步。
     */
    private val newSongsByRegion = mutableMapOf<NewSongRegion, List<TrackSummary>>()

    /**
     * 在途的刷新协程与刷新世代。
     *
     * 刷新有四个来路：首屏 [init]、下拉刷新、切源的 [AppModel.sourceGeneration]、
     * 换账号的 [AppModel.accountGeneration]。它们可能并发，而 `_state.value = next`
     * 是「谁后到谁覆盖」—— 不取消旧协程就会出现「切源 / 切号后旧请求的慢响应
     * 把新结果盖回去」。世代号负责丢弃过期结果。
     */
    private var refreshJob: Job? = null
    @Volatile
    private var refreshGen = 0

    /** 上一次见过的资料 uid（见 init 里的资料订阅）；只在主线程读写。 */
    private var lastProfileUid: String? = AppModel.userProfileFlow.value?.resourceId

    init {
        if (!loadDiscovery) {
            val cachedUser = runCatching { AppModel.musicRepository.peekCurrentUserPlaylists() }.getOrNull()
            if (cachedUser != null) {
                _state.value = _state.value.copy(
                    userPlaylists = cachedUser.value,
                    likedPlaylist = pickLikedPlaylist(cachedUser.value),
                    loading = false,
                )
            }
            if (cachedUser == null || !cachedUser.isFresh) {
                refresh(force = false)
            }
        } else {
            refresh(force = false)
        }
        // 音源切换后首页所有数据（日推 / 榜单 / 歌单 …）都属于旧音源：作废按音源
        // 的内存缓存并强制重拉。侧栏那个 loadDiscovery=false 的实例同样走这里，
        // 用户歌单（侧栏「我的歌单」）因此自动跟着换源刷新。
        // 订阅的是 sourceGeneration 而不是 activeProviderFlow：后者在启动恢复 Provider
        // 时也会发射，会造成启动时白拉一遍（见 AppModel.sourceGeneration 的 KDoc）。
        scope.launch {
            AppModel.sourceGeneration.drop(1).collect {
                newSongsByRegion.clear()
                // 不让前一个音源的公开/个性化区块在新请求期间混在新 Provider 页面里；
                // 用户歌单先按新音源的缓存秒开（无缓存则为空），随后强制重拉替换。
                _state.value = seededState()
                refresh(force = true)
            }
        }
        // 账号代际（登录 / 登出 / 切号）：日推是账号个性化的，用户歌单（侧栏「我的歌单」）
        // 更是直接按账号取 —— 同一个音源下换个账号不刷新的话，侧栏会一直挂着上一个账号
        // 的歌单，点「我喜欢的音乐」还会进到别人的收藏夹。
        // ⚠️ 订阅的是 accountGeneration 而不是 userProfileFlow：后者在**启动时恢复资料**
        // 也会发一次（null → 资料），按它刷新就是每个页面首屏白拉一遍；账号代际只由
        // 真正的账号变化驱动，理由见 AppModel.accountGeneration 的 KDoc。
        scope.launch {
            AppModel.accountGeneration.drop(1).collect {
                newSongsByRegion.clear()
                // 日推、歌单和个性化内容都可能与账号绑定，切号后不展示前一个账户快照。
                _state.value = seededState()
                refresh(force = true)
            }
        }
        // 订阅歌单代际：用户创建/删除/收藏歌单或增删曲目时，自动刷新侧栏与首页歌单列表
        scope.launch {
            AppModel.playlistGeneration.drop(1).collect {
                refresh(force = true)
            }
        }
        // 切源时资料是异步拉回来的：同步置入的缓存资料为空时，sourceGeneration 那轮
        // 刷新可能先以「未登录」收尾成空列表；随后资料到位但 uid 未变（或资料接口
        // 不支持、保持为空又被后来单独登录补上）时 accountGeneration 不发信号，
        // 侧栏就一直空着。这里以「资料 uid 变化且歌单仍为空」补一轮强制刷新
        // （会取消在途轮次，不叠请求）。
        scope.launch {
            AppModel.userProfileFlow.drop(1).collect { profile ->
                val uid = profile?.resourceId
                if (!uid.isNullOrBlank() && uid != lastProfileUid) {
                    lastProfileUid = uid
                    if (_state.value.userPlaylists.isEmpty()) refresh(force = true)
                }
            }
        }
    }

    /**
     * 切源 / 切号瞬间的占位状态：先用仓库 SWR 缓存里**新身份**的歌单秒开，
     * 再由 [refresh] 拉新数据替换。缓存按 provider/account/session 分键，
     * 拿到的只会是新音源、当前账号的列表，不会把旧身份的歌单混进来。
     */
    private fun seededState(loading: Boolean = loadDiscovery): HomeUiState {
        val base = HomeUiState(loading = loading)
        val cached = runCatching { AppModel.musicRepository.peekCurrentUserPlaylists() }.getOrNull() ?: return base
        return base.copy(
            userPlaylists = cached.value,
            likedPlaylist = pickLikedPlaylist(cached.value),
        )
    }

    /** 播放私人 FM：按批次连续拉取，补足一组可听队列；本地模式下自动回退为随机播放本地曲库。 */
    override fun playPersonalFm(strings: CpStrings) {
        scope.launch {
            if (AppModel.activeProvider() == null) {
                val localItems = AppModel.localMedia.items().value
                    .filter { it.mediaType == cp.player.core.media.MediaType.AUDIO }
                if (localItems.isEmpty()) {
                    notify(strings.library.localLibraryEmpty)
                    return@launch
                }
                AppModel.playback.playQueue(
                    localItems.shuffled().map { "local://audio/${it.path}" },
                    startIndex = 0,
                    sourceId = "local_shuffle",
                )
                return@launch
            }
            val result = withContext(cp.player.core.util.PlatformDispatchers.IO) {
                safe { AppModel.musicRepository.getPersonalFmBatch(targetSize = 18) }
            }
            val songs = (result as? BackendResult.Success)?.data.orEmpty()
            if (songs.isEmpty()) {
                notify(strings.library.personalFmUnavailable)
                return@launch
            }
            val provider = AppModel.activeProviderId()
            AppModel.playback.playQueue(
                songs.map { AppModel.toMediaId(it.id, provider) },
                startIndex = 0,
                sourceId = "personal_fm"
            )
        }
    }

    // ======================== 歌单操作 ========================
    //
    // 三处消费者：
    //  ① 桌面侧栏 —— 它不是 Screen，没有属于自己的 ScreenModel，动作就落在侧栏
    //     自己那个实例（`DesktopSidebar` 里的 `remember { HomeScreenModel(loadDiscovery = false) }`）上。
    //     放进这里而不是新开一个模型，还有一个实际好处：删除 / 取消收藏之后
    //     直接 [refresh] 就能让**侧栏自己**跟着更新（这正是「操作完列表要对」的诉求）。
    //  ② 「我喜欢的音乐」入口（MainScreen 的 likedPlaylist 面板）。
    //  ③ 本轮修复的**搜索页 / 用户主页**歌单列表 —— 它们此前 `onOptionsClick = {}`，
    //     更多按钮点了没反应；两页都没有自己的 ScreenModel，各自 `remember` 一个本模型
    //     即可拿到同一套动作，不必再抄一遍取数 / 提示 / 刷新逻辑。

    /**
     * 该歌单能不能走服务端动作（播放 / 队列 / 下载 / 分享 / 收藏 / 删除）。
     *
     * 本地虚拟歌单（如「下载的歌」「本地歌曲」）是客户端拼出来的，id ≤ 0：
     * 其 id 交给上游只会拿到空结果或报错。侧栏、歌单详情页、「我喜欢的音乐」
     * 与搜索 / 主页的更多菜单**都**按这条判据决定要不要出菜单 —— 判据写在这里
     * 而不是各页各写一个 `isLocalPlaylist`，就是为了别再漂。
     */
    override fun isServerPlaylist(playlist: PlaylistSummary): Boolean = playlist.isRemote

    /** 当前账号是否拥有该歌单 —— 决定菜单里是「删除歌单」还是「取消收藏」。 */
    override fun isPlaylistOwner(playlist: PlaylistSummary): Boolean {
        val nickname = AppModel.userProfileFlow.value?.nickname
        return !nickname.isNullOrBlank() && playlist.creatorName == nickname
    }

    /**
     * 取一次歌单详情再把曲目交给 [block]。
     *
     * 侧栏只有 [PlaylistSummary]（id / 名称 / 封面 / 曲目数），而播放、加队列、下载
     * 都要媒体 id —— 三个动作共用这一条取数路径与同一套失败提示。
     * 拿不到曲目时**不调** [block]，[block] 里因此不必再判空。
     */
    private fun withPlaylistTracks(
        playlist: PlaylistSummary,
        strings: CpStrings,
        block: suspend (List<TrackSummary>) -> Unit,
    ) {
        // `isServerPlaylist` 而不是内联 `id <= 0`：判据与「要不要出菜单」共用一条。
        if (!isServerPlaylist(playlist)) return
        scope.launch {
            val result = withContext(cp.player.core.util.PlatformDispatchers.IO) {
                safe { AppModel.musicRepository.getPlaylistDetail(playlist.resourceId) }
            }
            val detail = (result as? BackendResult.Success)?.data
            val tracks = detail?.tracks.orEmpty()
            if (tracks.isEmpty()) {
                notify(
                    if (detail != null) {
                        strings.library.emptyPlaylist(playlist.name)
                    } else {
                        strings.library.playlistDetailLoadFailed
                    }
                )
                return@launch
            }
            block(tracks)
        }
    }

    /** 播放整个歌单（从第一首起）。 */
    override fun playPlaylist(playlist: PlaylistSummary, strings: CpStrings) = withPlaylistTracks(playlist, strings) { tracks ->
        val provider = AppModel.activeProviderId()
        AppModel.playback.playQueue(
            tracks.map { AppModel.toMediaId(it.id, provider) },
            startIndex = 0,
            sourceId = playlist.resourceId,
        )
    }

    /** 把整个歌单追加到播放队列尾部（不动当前播放）。 */
    override fun queuePlaylist(playlist: PlaylistSummary, strings: CpStrings) = withPlaylistTracks(playlist, strings) { tracks ->
        val provider = AppModel.activeProviderId()
        tracks.forEach { AppModel.playback.addToQueue(AppModel.toMediaId(it.id, provider)) }
        notify(strings.library.playlistQueued(playlist.name))
    }

    /** 下载整个歌单（复用 [AppModel.downloadTracks] 的批量入队与提示）。 */
    override fun downloadPlaylist(playlist: PlaylistSummary, strings: CpStrings) = withPlaylistTracks(playlist, strings) { tracks ->
        AppModel.downloadTracks(tracks)
    }

    /**
     * 自己建的 ⇒ 删除歌单；收藏来的 ⇒ 取消收藏。成功后刷新列表
     * （侧栏「我的歌单」与「查看全部 N 个歌单」的计数都要跟着变）。
     */
    override fun deleteOrUnsubscribePlaylist(playlist: PlaylistSummary, strings: CpStrings) {
        val owner = isPlaylistOwner(playlist)
        scope.launch {
            val ok = withContext(cp.player.core.util.PlatformDispatchers.IO) {
                runCatching {
                    if (owner) AppModel.musicRepository.deletePlaylist(playlist.resourceId)
                    else AppModel.musicRepository.unsubscribePlaylist(playlist.resourceId)
                }.getOrDefault(false)
            }
            notify(
                if (ok) {
                    if (owner) {
                        strings.library.playlistDeleted(playlist.name)
                    } else {
                        strings.library.playlistUnsubscribed(playlist.name)
                    }
                } else {
                    strings.library.operationFailed
                }
            )
            if (ok) refresh(force = true)
        }
    }

    /**
     * 拉取首页数据。
     *
     * @param force 强制刷新（音源切换 / 用户显式刷新）：绕过「加载中」去重守卫，
     *   且无视按地区的内存缓存。
     *
     * 已有内容时是**静默**刷新：不置 [HomeUiState.loading]（否则整页被全屏加载态顶掉、
     * 滚动位置丢失），旧内容留在原地，拉完一次性替换 —— 下拉刷新的进度反馈由
     * [refreshing] 驱动。全屏加载态只留给首屏（页面还没有任何内容可显示）。
     */
    override fun refresh(force: Boolean) {
        // 已有内容时不做「刷新即清空」：切回首页不该先闪一屏骨架。
        if (!force && _state.value.loading && _state.value.dailySongs.isNotEmpty()) return
        // 取消上一轮在途刷新并领到新的世代号：后到的旧音源结果不会覆盖新结果。
        refreshJob?.cancel()
        val gen = ++refreshGen
        val silent = _state.value.hasAnyContent
        refreshJob = scope.launch {
            _refreshing.value = true
            try {
                if (!silent) _state.value = _state.value.copy(loading = true, error = null)
                val next = withContext(cp.player.core.util.PlatformDispatchers.IO) {
                    if (loadDiscovery) loadDiscoveryHome(gen) else loadUserLibraryOnly(gen)
                }
                // 已被更新的刷新取代（或本协程刚被取消）—— 丢弃过期结果，别覆盖新数据。
                if (gen != refreshGen) return@launch
                // 首屏拿到的「全部」新歌速递顺手进缓存：这样用户点开地区筛选再切回「全部」
                // 时不会重新请求、也不会闪一遍加载态。写在这里而不是 loadDiscoveryHome 内部，
                // 是因为那边跑在 IO 线程，而这张表只在主线程读写。
                _state.value.takeIf { it.newSongRegion == NewSongRegion.All }
                    ?.newSongs?.takeIf { it.isNotEmpty() }
                    ?.let { newSongsByRegion[NewSongRegion.All] = it }
                _state.update { it.copy(loading = false, error = next.error) }
            } finally {
                // 只有仍是最新一轮才复位指示器，否则会把新一轮刚打开的 refreshing 提前关掉。
                if (gen == refreshGen) _refreshing.value = false
            }
        }
    }

    /**
     * 切换「发现歌单」来源。首次切到某个来源时才真正发请求，之后走内存缓存。
     */
    override fun selectPlaylistSource(source: PlaylistSource) {
        if (_state.value.playlistSource == source) return
        _state.value = _state.value.copy(playlistSource = source)
        // 推荐歌单已由首屏并发请求覆盖；热门/精品每次切回时仍需经过仓库 SWR，
        // 否则本地 StateFlow 会绕过 TTL，让旧列表永久留在页面内。
        if (source == PlaylistSource.Recommended) return

        val cached = when (source) {
            PlaylistSource.Hot -> runCatching { AppModel.musicRepository.peekTopPlaylists(30) }.getOrNull()
            PlaylistSource.Premium -> runCatching { AppModel.musicRepository.peekHighQualityPlaylists(limit = 30) }.getOrNull()
            PlaylistSource.Recommended -> null
        }
        if (cached != null) {
            _state.update { current ->
                current.copy(
                    playlistSourceLoading = false,
                    hotPlaylists = if (source == PlaylistSource.Hot) cached.value else current.hotPlaylists,
                    premiumPlaylists = if (source == PlaylistSource.Premium) cached.value else current.premiumPlaylists,
                )
            }
            if (cached.isFresh) return
        }

        scope.launch {
            val gen = refreshGen
            val sourceGen = AppModel.sourceGeneration.value
            val accountGen = AppModel.accountGeneration.value
            if (cached == null) {
                _state.value = _state.value.copy(playlistSourceLoading = true)
            }
            val result = withContext(cp.player.core.util.PlatformDispatchers.IO) {
                safe {
                    when (source) {
                        PlaylistSource.Hot -> AppModel.musicRepository.getTopPlaylists(
                            limit = 30,
                            onRefresh = { refreshed ->
                                applyCachedRefresh(gen, sourceGen, accountGen, refreshed) { state, items ->
                                    state.copy(hotPlaylists = items)
                                }
                            },
                        )
                        PlaylistSource.Premium -> AppModel.musicRepository.getHighQualityPlaylists(
                            limit = 30,
                            onRefresh = { refreshed ->
                                applyCachedRefresh(gen, sourceGen, accountGen, refreshed) { state, items ->
                                    state.copy(premiumPlaylists = items)
                                }
                            },
                        )
                        // Recommended 在首屏已拉过，走到这里说明上游返回了空列表 —— 不再重试。
                        PlaylistSource.Recommended -> BackendResult.Success(emptyList())
                    }
                }
            }
            val items = (result as? BackendResult.Success)?.data.orEmpty()
            // 切源会经 refresh() 递增世代号 —— 命中说明这批结果属于旧音源，丢弃。
            if (!isRefreshCurrent(gen, sourceGen, accountGen)) return@launch
            // 切换可能发生在请求在途期间：按当前 state 合并，别用发起时的快照覆盖回去。
            _state.update { current ->
                current.copy(
                    playlistSourceLoading = if (current.playlistSource == source) false else current.playlistSourceLoading,
                    hotPlaylists = if (source == PlaylistSource.Hot) items else current.hotPlaylists,
                    premiumPlaylists = if (source == PlaylistSource.Premium) items else current.premiumPlaylists,
                )
            }
        }
    }

    /** 切换新歌速递的地区。已拉过的地区直接复用。 */
    override fun selectNewSongRegion(region: NewSongRegion) {
        if (_state.value.newSongRegion == region) return
        _state.value = _state.value.copy(newSongRegion = region)
        val cached = newSongsByRegion[region]
        cached?.let { _state.value = _state.value.copy(newSongs = it, newSongsLoading = false) }
        scope.launch {
            val gen = refreshGen
            val sourceGen = AppModel.sourceGeneration.value
            val accountGen = AppModel.accountGeneration.value
            if (cached == null) _state.value = _state.value.copy(newSongsLoading = true)
            val result = withContext(cp.player.core.util.PlatformDispatchers.IO) {
                safe {
                    AppModel.musicRepository.getNewSongsByRegion(
                        region.type,
                        limit = 20,
                        onRefresh = { refreshed ->
                            applyCachedRefresh(gen, sourceGen, accountGen, refreshed) { state, items ->
                                if (state.newSongRegion == region) state.copy(newSongs = items) else state
                            }
                        },
                    )
                }
            }
            val items = (result as? BackendResult.Success)?.data.orEmpty()
            if (items.isNotEmpty()) newSongsByRegion[region] = items
            // 切源会经 refresh() 递增世代号 —— 命中说明这批结果属于旧音源，丢弃。
            if (!isRefreshCurrent(gen, sourceGen, accountGen)) return@launch
            // 用户在请求在途期间又切了地区：结果只写回对应的那个地区，且仅在仍选中它时上屏。
            if (_state.value.newSongRegion == region) {
                _state.value = _state.value.copy(newSongs = items, newSongsLoading = false)
            }
        }
    }

    // ======================== 加载 ========================

    private suspend fun loadUserLibraryOnly(gen: Int): HomeUiState {
        if (AppModel.activeProvider() == null) return HomeUiState(loading = false)
        val sourceGen = AppModel.sourceGeneration.value
        val accountGen = AppModel.accountGeneration.value
        val userResult = safe {
            AppModel.musicRepository.getCurrentUserPlaylists(onRefresh = { refreshed ->
                applyCachedRefresh(gen, sourceGen, accountGen, refreshed) { state, items ->
                    state.copy(userPlaylists = items, likedPlaylist = pickLikedPlaylist(items))
                }
            })
        }
        applyLoadResult(gen, sourceGen, accountGen, userResult) { state, result ->
            // 拉取失败时保留上一份可用列表：切源瞬间身份未就绪等瞬时错误不该把侧栏清空
            // 后再无恢复触发（错误仍经 error 回写状态，页面失败提示不受影响）。
            val user = (result as? BackendResult.Success<List<PlaylistSummary>>)?.data
            if (user == null) state else state.copy(userPlaylists = user, likedPlaylist = pickLikedPlaylist(user))
        }
        return _state.value.copy(error = userResult.errorOrNull())
    }

    private suspend fun loadDiscoveryHome(gen: Int): HomeUiState {
        if (AppModel.activeProvider() == null) {
            // 本地模式没有在线日推：标记首轮已落定，UI 不长期停在「加载中」占位。
            _state.update { if (it.dailyLoaded) it else it.copy(dailyLoaded = true) }
            return HomeUiState(loading = false)
        }
        val sourceGen = AppModel.sourceGeneration.value
        val accountGen = AppModel.accountGeneration.value

        return coroutineScope {
            // Each request publishes its section as soon as it completes. A slow banner or artist
            // endpoint can no longer keep already cached daily songs hidden behind the skeleton.
            val daily = async {
                val fetch: suspend () -> MusicResult<List<TrackSummary>> = {
                    safe {
                        AppModel.musicRepository.getRecommendedSongs(onRefresh = { refreshed ->
                            applyCachedRefresh(gen, sourceGen, accountGen, refreshed) { state, items ->
                                if (items.isEmpty()) state else state.copy(dailySongs = items, dailyLoaded = true)
                            }
                        })
                    }
                }
                val result = fetchWithRetry(gen, sourceGen, accountGen, fetch)
                applyLoadResult(gen, sourceGen, accountGen, result) { state, loaded ->
                    val items = loaded.nonEmptyDataOrNull()
                    state.copy(
                        dailyLoaded = true,
                        dailySongs = items ?: state.dailySongs,
                    )
                }
                result
            }
            val recommended = async {
                val fetch: suspend () -> MusicResult<List<PlaylistSummary>> = {
                    safe {
                        AppModel.musicRepository.getRecommendedPlaylists(onRefresh = { refreshed ->
                            applyCachedRefresh(gen, sourceGen, accountGen, refreshed) { state, items ->
                                if (items.isEmpty()) state else state.copy(recommendedPlaylists = items)
                            }
                        })
                    }
                }
                val result = fetchWithRetry(gen, sourceGen, accountGen, fetch)
                applyLoadResult(gen, sourceGen, accountGen, result) { state, loaded ->
                    val items = loaded.nonEmptyDataOrNull()
                    if (items == null) state else state.copy(recommendedPlaylists = items)
                }
                result
            }
            val personalized = async {
                val fetch: suspend () -> MusicResult<List<PlaylistSummary>> = {
                    safe {
                        AppModel.musicRepository.getPersonalizedPlaylists(30, onRefresh = { refreshed ->
                            applyCachedRefresh(gen, sourceGen, accountGen, refreshed) { state, items ->
                                if (items.isEmpty()) state else state.copy(personalizedPlaylists = items)
                            }
                        })
                    }
                }
                val result = fetchWithRetry(gen, sourceGen, accountGen, fetch)
                applyLoadResult(gen, sourceGen, accountGen, result) { state, loaded ->
                    val items = loaded.nonEmptyDataOrNull()
                    if (items == null) state else state.copy(personalizedPlaylists = items)
                }
                result
            }
            val banners = async {
                val fetch: suspend () -> MusicResult<List<BannerItem>> = {
                    safe {
                        AppModel.musicRepository.getBanners(onRefresh = { refreshed ->
                            applyCachedRefresh(gen, sourceGen, accountGen, refreshed) { state, items ->
                                if (items.isEmpty()) state else state.copy(banners = items)
                            }
                        })
                    }
                }
                val result = fetchWithRetry(gen, sourceGen, accountGen, fetch)
                applyLoadResult(gen, sourceGen, accountGen, result) { state, loaded ->
                    val items = loaded.nonEmptyDataOrNull()
                    if (items == null) state else state.copy(banners = items)
                }
                result
            }
            val rankings = async {
                val fetch: suspend () -> MusicResult<List<RankingSummary>> = {
                    safe {
                        AppModel.musicRepository.getRankings(onRefresh = { refreshed ->
                            applyCachedRefresh(gen, sourceGen, accountGen, refreshed) { state, items ->
                                if (items.isEmpty()) state else state.copy(rankings = items)
                            }
                        })
                    }
                }
                val result = fetchWithRetry(gen, sourceGen, accountGen, fetch)
                applyLoadResult(gen, sourceGen, accountGen, result) { state, loaded ->
                    val items = loaded.nonEmptyDataOrNull()
                    if (items == null) state else state.copy(rankings = items)
                }
                result
            }
            val albums = async {
                val fetch: suspend () -> MusicResult<List<AlbumSummary>> = {
                    safe {
                        AppModel.musicRepository.getNewAlbums(limit = 24, onRefresh = { refreshed ->
                            applyCachedRefresh(gen, sourceGen, accountGen, refreshed) { state, items ->
                                if (items.isEmpty()) state else state.copy(newAlbums = items)
                            }
                        })
                    }
                }
                val result = fetchWithRetry(gen, sourceGen, accountGen, fetch)
                applyLoadResult(gen, sourceGen, accountGen, result) { state, loaded ->
                    val items = loaded.nonEmptyDataOrNull()
                    if (items == null) state else state.copy(newAlbums = items)
                }
                result
            }
            val artists = async {
                val fetch: suspend () -> MusicResult<List<ArtistSummary>> = {
                    safe {
                        AppModel.musicRepository.getHotArtists(limit = 18, onRefresh = { refreshed ->
                            applyCachedRefresh(gen, sourceGen, accountGen, refreshed) { state, items ->
                                if (items.isEmpty()) state else state.copy(hotArtists = items)
                            }
                        })
                    }
                }
                val result = fetchWithRetry(gen, sourceGen, accountGen, fetch)
                applyLoadResult(gen, sourceGen, accountGen, result) { state, loaded ->
                    val items = loaded.nonEmptyDataOrNull()
                    if (items == null) state else state.copy(hotArtists = items)
                }
                result
            }
            val newSongs = async {
                val fetch: suspend () -> MusicResult<List<TrackSummary>> = {
                    safe {
                        AppModel.musicRepository.getNewSongsByRegion(
                            NewSongRegion.All.type, limit = 20, onRefresh = { refreshed ->
                                applyCachedRefresh(gen, sourceGen, accountGen, refreshed) { state, items ->
                                    if (state.newSongRegion == NewSongRegion.All && items.isNotEmpty()) {
                                        state.copy(newSongs = items)
                                    } else {
                                        state
                                    }
                                }
                            },
                        )
                    }
                }
                val result = fetchWithRetry(gen, sourceGen, accountGen, fetch)
                applyLoadResult(gen, sourceGen, accountGen, result) { state, loaded ->
                    val items = loaded.nonEmptyDataOrNull()
                    if (state.newSongRegion == NewSongRegion.All && items != null) {
                        state.copy(newSongs = items)
                    } else {
                        state
                    }
                }
                result
            }
            val user = async {
                val fetch: suspend () -> MusicResult<List<PlaylistSummary>> = {
                    safe {
                        AppModel.musicRepository.getCurrentUserPlaylists(onRefresh = { refreshed ->
                            applyCachedRefresh(gen, sourceGen, accountGen, refreshed) { state, items ->
                                state.copy(userPlaylists = items, likedPlaylist = pickLikedPlaylist(items))
                            }
                        })
                    }
                }
                val result = fetchWithRetry(gen, sourceGen, accountGen, fetch)
                applyLoadResult(gen, sourceGen, accountGen, result) { state, loaded ->
                    val items = (loaded as? BackendResult.Success<List<PlaylistSummary>>)?.data
                    if (items == null) state else state.copy(userPlaylists = items, likedPlaylist = pickLikedPlaylist(items))
                }
                result
            }

            val dailyResult = daily.await()
            val userResult = user.await()
            recommended.await()
            personalized.await()
            banners.await()
            rankings.await()
            albums.await()
            artists.await()
            newSongs.await()
            val hasAnyCachedContent = _state.value.hasAnyContent

            // 有任何区块可展示时不把单项失败升级成整页错误；否则保留日推/用户歌单的首要失败提示。
            val error = if (hasAnyCachedContent) null else (dailyResult.errorOrNull() ?: userResult.errorOrNull())
            // 保留当轮已上屏的区块：并发分支写回后 `_state` 才是完整快照，不要用
            // 进入函数前的旧副本整体覆盖，否则会出现「只加载了一部分」的页面。
            _state.value.copy(error = error)
        }
    }

    /**
     * 首页各区块的一次重试：空列表（上游瞬时未就绪 / 会话恢复竞态）与可重试错误重试一次；
     * 能力不支持、鉴权失败、明确不可重试的错误不重试。
     */
    private suspend fun <T> fetchWithRetry(
        gen: Int,
        sourceGen: Int,
        accountGen: Int,
        fetch: suspend () -> MusicResult<T>,
    ): MusicResult<T> {
        val first = fetch()
        if (!first.shouldRetryHomeRequest() || !isRefreshCurrent(gen, sourceGen, accountGen)) return first
        delay(HOME_SECTION_RETRY_DELAY_MS)
        if (!isRefreshCurrent(gen, sourceGen, accountGen)) return first
        return fetch()
    }

    private fun isRefreshCurrent(gen: Int, sourceGen: Int, accountGen: Int): Boolean =
        gen == refreshGen && sourceGen == AppModel.sourceGeneration.value && accountGen == AppModel.accountGeneration.value

    private fun <T> applyLoadResult(
        gen: Int,
        sourceGen: Int,
        accountGen: Int,
        result: MusicResult<T>,
        transform: (HomeUiState, MusicResult<T>) -> HomeUiState,
    ) {
        if (isRefreshCurrent(gen, sourceGen, accountGen)) {
            _state.update { transform(it, result) }
        }
    }

    private fun <T : Any> applyCachedRefresh(
        gen: Int,
        sourceGen: Int,
        accountGen: Int,
        result: MusicResult<T>,
        transform: (HomeUiState, T) -> HomeUiState,
    ) {
        val data = (result as? BackendResult.Success)?.data ?: return
        // 后台换新拿到空列表时保留当前已展示的数据：瞬时空响应不能把首页区块清空。
        if (data is Collection<*> && data.isEmpty()) return
        if (isRefreshCurrent(gen, sourceGen, accountGen)) {
            _state.update { transform(it, data) }
        }
    }

    /**
     * 挑出收藏夹歌单：先按 [isLikedPlaylistName] 精确匹配，匹配不到再退回宽松的
     * `contains("喜欢")` —— 有些平台把它叫「我的收藏」之类，宽松匹配是保底，
     * 顺序不能反（宽松在前会把「喜欢的翻唱」误当成收藏夹）。
     */
    private fun pickLikedPlaylist(playlists: List<PlaylistSummary>): PlaylistSummary? =
        playlists.firstOrNull { isLikedPlaylistName(it.name) }
            ?: playlists.firstOrNull {
                it.name.contains("喜欢", ignoreCase = true) || it.name.contains("Like", ignoreCase = true)
            }

    /**
     * 把会抛异常的仓库调用收敛成 [MusicResult]。
     *
     * 并发拉取时任何一个源抛异常都会取消整个 `coroutineScope`，连带把已经拿到的数据一起丢掉 ——
     * 所以每个分支都必须自己兜住异常。
     */
    private suspend fun <T> safe(block: suspend () -> MusicResult<T>): MusicResult<T> =
        runCatchingExceptCancellation { block() }.getOrElse { BackendResult.Error(it.message ?: "", cause = it) }

    private fun <T> MusicResult<List<T>>.nonEmptyDataOrNull(): List<T>? =
        (this as? BackendResult.Success)?.data?.takeIf { it.isNotEmpty() }

    /**
     * 首页请求是否值得再拉一次：空列表（上游瞬时未就绪 / 会话恢复竞态）与可重试错误重试一次；
     * 能力不支持、鉴权失败、明确不可重试的错误不重试。
     */
    private fun MusicResult<*>.shouldRetryHomeRequest(): Boolean = when (this) {
        is BackendResult.Success -> (data as? Collection<*>)?.isEmpty() == true
        is BackendResult.Error -> retryable != false &&
            category !in setOf("Unsupported", "Authentication", "NotFound")
        is BackendResult.Unsupported -> false
    }

    private fun MusicResult<*>.errorOrNull(): String? = when (this) {
        is BackendResult.Error -> message
        is BackendResult.Unsupported -> message
        is BackendResult.Success -> null
    }
}
