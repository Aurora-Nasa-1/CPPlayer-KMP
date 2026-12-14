package cp.player.app.ui.screen

import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.CpExpandableText
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage
import cp.player.app.ui.component.LocalWindowChromeActive
import cp.player.app.ui.component.cpPressScale
import cp.player.app.ui.theme.cpPageSurface
import cp.player.app.ui.util.rememberCoverImageRequest
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import cp.player.app.ui.navigation.pageModel
import androidx.lifecycle.viewModelScope
import cp.player.app.ui.navigation.RoutePage
import cp.player.app.AppModel
import cp.player.app.i18n.CpStrings
import cp.player.app.i18n.cpStrings
import cp.player.app.presentation.navigation.AppRoute
import cp.player.app.ui.anim.CoverFlight
import cp.player.app.ui.component.AddToPlaylistSheet
import cp.player.app.ui.component.AlbumCoverCard
import cp.player.app.ui.component.ArtistAvatar
import cp.player.app.ui.component.ContentState
import cp.player.app.ui.component.CpCoverPlaceholder
import cp.player.app.ui.component.CpLoadingIndicator
import cp.player.app.ui.component.CpRouteScaffold
import cp.player.app.ui.component.CpSearchField
import cp.player.app.ui.component.CpToggleChip
import cp.player.app.ui.component.SongDetailInfoDialog
import cp.player.app.ui.component.SongOptionsSheet
import cp.player.app.ui.navigation.LocalAppNavigator
import cp.player.app.ui.component.CpSpacing
import cp.player.app.ui.component.LazyScrollColumn
import cp.player.app.ui.component.CpCardRowSkeleton
import cp.player.app.ui.component.CpProfileHeroSkeleton
import cp.player.app.ui.component.CpSectionHeaderSkeleton
import cp.player.app.ui.component.CpSkeletonCaption
import cp.player.app.ui.component.CpSongRowSkeleton
import cp.player.app.ui.component.ScrollColumn
import cp.player.app.ui.component.LazyScrollRow
import cp.player.app.ui.component.PlaylistItem
import cp.player.app.ui.component.SectionHeader
import cp.player.app.ui.component.SmartScrollActionPill
import cp.player.app.ui.component.SongItem
import cp.player.app.ui.component.rememberSmartLazyListState
import cp.player.app.ui.component.smartScrollHighlight
import cp.player.app.ui.component.SongMenuActions
import cp.player.app.ui.component.songShareText
import cp.player.app.ui.component.playlistShareText
import cp.player.app.platform.BackHandler
import cp.player.app.platform.shareText
import cp.player.app.ui.util.UiEvents
import cp.player.core.music.ProfileBundle
import cp.player.core.music.ProfileRole
import cp.player.core.music.TrackSummary
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.sp
import cp.player.app.ui.component.CpAutoSizeText
import cp.player.app.ui.theme.CoverFluidPaletteCache
import cp.player.app.ui.theme.CpExpTitle
import cp.player.app.ui.theme.LocalIsDarkTheme
import cp.player.app.ui.theme.cpCardSurface

/**
 * 用户 / 音乐人主页（统一页面）。
 *
 * 身份可叠加：展示资料、热门单曲、专辑与创建的歌单 —— 有数据的分区就显示，
 * 不按「用户还是歌手」二选一。
 */
class UserProfileScreen(
    private val uid: Long,
    private val displayName: String? = null,
    private val resourceId: String = uid.toString(),
) : RoutePage {
    @Composable
    override fun Content() {
        val navigator = LocalAppNavigator.current
        UserProfileContent(
            uid = resourceId,
            displayName = displayName,
            // `pageModel` 是定义在 `RoutePage` 上的**扩展函数**，只有 RoutePage 子类的
            // 成员里才有接收者；顶层的 @Composable 里调用会报 `Unresolved reference`。
            model = pageModel { UserProfileModel() },
            onBack = { navigator.pop() },
            // 私信目标在数据回来前还不知道真实 userId（入口可能是艺人 id）：
            // 这里只先登记入口 id，内容层拿到 bundle 后会换成解析出的真实 userId，
            // 见 UserProfileContent 里的 resolvedChatTarget。
            onOpenChat = if (uid > 0L && resourceId == uid.toString()) {
                { name, targetId -> navigator.push(AppRoute.Chat(targetId, name)) }
            } else null,
        )
    }
}

private typealias ProfileUiState = cp.player.app.presentation.userprofile.ProfileUiState

/** 歌手主页默认展开的热门歌曲条数（超出部分折叠，避免把「专辑」推到很下面）。 */
private const val SONG_PREVIEW = 10
private const val HOT_SONG_COUNT = 50

private enum class ArtistSongTab { ALL, HOT, OTHER }

private class UserProfileModel : ViewModel() {
    private val presenter = cp.player.app.presentation.userprofile.UserProfilePresenter(
        scope = viewModelScope,
    )

    val state: StateFlow<ProfileUiState> get() = presenter.state

    fun load(uid: String, fallbackName: String?, strings: CpStrings) =
        presenter.load(uid, fallbackName, strings)

    fun reload(uid: String, fallbackName: String?, strings: CpStrings) =
        presenter.reload(uid, fallbackName, strings)

    fun loadMoreAlbums(strings: CpStrings) =
        presenter.loadMoreAlbums(strings)

    fun loadAllAlbums(strings: CpStrings) =
        presenter.loadAllAlbums(strings)

    fun clearAlbumsLoadMoreError() =
        presenter.clearAlbumsLoadMoreError()

    fun loadMoreSongs(strings: CpStrings) =
        presenter.loadMoreSongs(strings)

    fun loadAllSongs(strings: CpStrings) =
        presenter.loadAllSongs(strings)

    fun clearSongsLoadMoreError() =
        presenter.clearSongsLoadMoreError()
}

@Composable
private fun UserProfileContent(
    uid: String,
    displayName: String?,
    model: UserProfileModel,
    onBack: () -> Unit,
    onOpenChat: ((String, Long) -> Unit)?,
) {
    val state by model.state.collectAsState()
    val navigator = LocalAppNavigator.current
    val s = cpStrings()
    val me by AppModel.userProfileFlow.collectAsState()
    val playbackState by AppModel.playback.state.collectAsState()
    val currentTrackId = playbackState.currentTrack?.id
    val likedIds by AppModel.playback.likedIds.collectAsState()
    val sourceGeneration by AppModel.sourceGeneration.collectAsState()
    val accountGeneration by AppModel.accountGeneration.collectAsState()
    val playlistGeneration by AppModel.playlistGeneration.collectAsState()
    val scope = rememberCoroutineScope()
    val provider = AppModel.activeProviderId()

    // 歌单列表每行右侧的「更多」动作来源。本页不是有自己 ScreenModel 的复杂页面，
    // 借 HomeScreenModel 现成的歌单动作（播放 / 队列 / 下载 / 分享 / 删除或取消收藏）：
    // 与侧栏、歌单详情页共用「先取详情再拿曲目」的那条取数路径。
    // ⚠️ 不能用 `remember { HomeScreenModel(...) }`：Voyager 的 ScreenModel 只有在
    // `pageModel` 托管时才会被 dispose，直接 remember 会让它的
    // viewModelScope 永久留在全局表里。这里用页面自己的 scope 托管纯 Presenter。
    val playlistActions = remember(scope) {
        cp.player.app.presentation.home.HomePresenter(
            scope = scope,
            loadDiscovery = false,
            notify = UiEvents::notify,
        )
    }
    var playlistOptionsTarget by remember {
        mutableStateOf<cp.player.core.music.PlaylistSummary?>(null)
    }
    // 「删除歌单 / 取消收藏」的二次确认：锚定菜单与底部弹层两个入口共用一份。
    val confirm = cp.player.app.ui.component.rememberConfirmState()

    // 热门歌曲行尾「更多」的目标 + 它的二级弹层目标。
    //
    // ⚠️ 二级弹层的目标（加歌单 / 歌曲信息）必须由**本层**持有：SongOptionsSheet 的
    // 动作是「先回调、再自行 onDismiss」，宿主一关就被卸载，状态放弹层里会被一起丢掉
    // （同一坑见 RecentPlaysScreen 的同名注释）。
    var songOptionsTarget by remember { mutableStateOf<TrackSummary?>(null) }
    var addToPlaylistTrack by remember { mutableStateOf<TrackSummary?>(null) }
    var showInfoTarget by remember { mutableStateOf<TrackSummary?>(null) }

    var lastEnvKey by androidx.compose.runtime.saveable.rememberSaveable(uid) { mutableStateOf<String?>(null) }
    LaunchedEffect(uid, sourceGeneration, accountGeneration, playlistGeneration) {
        val currentEnvKey = "$sourceGeneration|$accountGeneration|$playlistGeneration"
        if (lastEnvKey == null) {
            lastEnvKey = currentEnvKey
            model.load(uid, displayName, strings = s)
        } else if (lastEnvKey != currentEnvKey) {
            lastEnvKey = currentEnvKey
            model.reload(uid, displayName, strings = s)
        } else {
            model.load(uid, displayName, strings = s)
        }
    }

    val bundle = state.bundle
    val songs = bundle?.songs.orEmpty()
    val hasExtraSongs = songs.size > HOT_SONG_COUNT || state.songsHasMore
    val totalAlbums = bundle?.let { maxOf(it.albumCount, it.albums.size) } ?: 0
    val totalSongs = bundle?.let { maxOf(it.songCount, songs.size) } ?: songs.size
    // 自我判定不能只比打开的 id：从艺人页解析到的账号 id 若就是「我」，
    // 同样是自己；反之打开自己的 userId 也要能认出。任一侧 id 撞上 me 即本人。
    val isMe = bundle?.let { resolved ->
        me?.resourceId == uid ||
            me?.resourceId == resolved.resolvedUserResourceId ||
            me?.resourceId == resolved.resolvedArtistResourceId
    } ?: (me?.resourceId == uid)
    // 私信按钮的真实目标 id：优先解析出的 userId，解析不出就用入口 id。
    // 入口 id 非数字（canonical 形态）时 onOpenChat 本就为 null，这里给 0L 兜底不导航。
    val resolvedChatTarget = bundle?.resolvedUserResourceId?.toLongOrNull() ?: uid.toLongOrNull() ?: 0L
    // 热门歌曲默认折叠前 10 首，避免把专辑和其它歌曲推到太远；切到「热门之外」时直接展开对应曲目。
    var songsExpanded by androidx.compose.runtime.saveable.rememberSaveable(uid) { mutableStateOf(false) }
    var songTab by androidx.compose.runtime.saveable.rememberSaveable(uid) { mutableStateOf(ArtistSongTab.ALL) }
    val effectiveSongTab = if (hasExtraSongs) songTab else ArtistSongTab.HOT
    var artistSearchQuery by androidx.compose.runtime.saveable.rememberSaveable(uid) { mutableStateOf("") }
    var isArtistSearchActive by androidx.compose.runtime.saveable.rememberSaveable(uid) { mutableStateOf(false) }
    val artistSearchFocusRequester = remember { FocusRequester() }
    val artistSearchActiveQuery = artistSearchQuery.trim()
    val isArtistSearching = artistSearchActiveQuery.isNotEmpty()
    val tabSongs = remember(songs, effectiveSongTab) {
        when (effectiveSongTab) {
            ArtistSongTab.HOT -> songs.take(HOT_SONG_COUNT)
            ArtistSongTab.OTHER -> songs.drop(HOT_SONG_COUNT)
            ArtistSongTab.ALL -> songs
        }
    }
    val filteredSongs = remember(tabSongs, artistSearchActiveQuery) {
        if (artistSearchActiveQuery.isEmpty()) {
            tabSongs
        } else {
            tabSongs.filter { track ->
                track.name.contains(artistSearchActiveQuery, ignoreCase = true) ||
                    track.artist.contains(artistSearchActiveQuery, ignoreCase = true) ||
                    track.album?.contains(artistSearchActiveQuery, ignoreCase = true) == true
            }
        }
    }
    val visibleSongs = when {
        isArtistSearching -> filteredSongs
        effectiveSongTab == ArtistSongTab.OTHER -> tabSongs
        songsExpanded -> tabSongs
        else -> tabSongs.take(SONG_PREVIEW)
    }
    val playSongs = if (isArtistSearching) filteredSongs else tabSongs
    val playMediaIds = remember(playSongs, provider) {
        playSongs.map { AppModel.toMediaId(it.id, provider) }
    }
    LaunchedEffect(effectiveSongTab, songs.size, state.songsHasMore, state.fetchingMoreSongs, state.songsLoadMoreError) {
        if (effectiveSongTab == ArtistSongTab.OTHER &&
            songs.size <= HOT_SONG_COUNT &&
            state.songsHasMore &&
            !state.fetchingMoreSongs &&
            state.songsLoadMoreError == null
        ) {
            model.loadMoreSongs(s)
        }
    }
    LaunchedEffect(
        isArtistSearching,
        artistSearchActiveQuery,
        effectiveSongTab,
        state.songsHasMore,
        state.fetchingMoreSongs,
        state.fetchingAllSongs,
        state.songsLoadMoreError,
    ) {
        if (isArtistSearching &&
            effectiveSongTab != ArtistSongTab.HOT &&
            state.songsHasMore &&
            !state.fetchingMoreSongs &&
            !state.fetchingAllSongs &&
            state.songsLoadMoreError == null
        ) {
            model.loadAllSongs(s)
        }
    }
    val toggleArtistSearch: () -> Unit = {
        isArtistSearchActive = !isArtistSearchActive
        if (!isArtistSearchActive) artistSearchQuery = ""
    }
    BackHandler(enabled = isArtistSearchActive) {
        isArtistSearchActive = false
        artistSearchQuery = ""
    }
    LaunchedEffect(isArtistSearchActive) {
        if (isArtistSearchActive) {
            try {
                artistSearchFocusRequester.requestFocus()
            } catch (_: Exception) {
            }
        }
    }
    val showSongsFooter = songs.isNotEmpty() && (
        (!isArtistSearching && effectiveSongTab != ArtistSongTab.OTHER && tabSongs.size > SONG_PREVIEW) ||
            (effectiveSongTab != ArtistSongTab.HOT &&
                (songsExpanded || isArtistSearching || effectiveSongTab == ArtistSongTab.OTHER) &&
                (state.fetchingMoreSongs || state.fetchingAllSongs || state.songsLoadMoreError != null || state.songsHasMore))
        )
    val profileItemKeys = remember(
        bundle,
        hasExtraSongs,
        effectiveSongTab,
        tabSongs,
        visibleSongs,
        songsExpanded,
        isArtistSearchActive,
        isArtistSearching,
        filteredSongs,
        showSongsFooter,
        state.fetchingMoreSongs,
        state.fetchingAllSongs,
        state.songsLoadMoreError,
    ) {
        if (bundle == null) emptyList()
        else buildList {
            add("hero")
            if (bundle.albums.isNotEmpty()) {
                add("albums-header")
                add("albums-row")
            }
            if (songs.isNotEmpty()) {
                add("songs-header")
                if (hasExtraSongs) add("songs-tabs")
                if (isArtistSearchActive) add("artist-songs-search-bar")
                if (isArtistSearching && filteredSongs.isEmpty()) add("artist-songs-search-empty")
                if (!isArtistSearching && effectiveSongTab == ArtistSongTab.OTHER && tabSongs.isEmpty()) {
                    add("songs-other-state")
                }
                visibleSongs.forEach { add("song-${it.id}") }
                if (showSongsFooter) add("songs-footer")
            }
            if (bundle.playlists.isNotEmpty()) {
                add("playlists-header")
                bundle.playlists.forEach { add("pl-${it.resourceId}") }
            }
        }
    }
    val smartScroll = rememberSmartLazyListState(
        routeKey = "profile:$uid",
        itemKeys = profileItemKeys,
        isContentReady = !state.loading && bundle != null,
    )
    val useImmersiveArtistShell = bundle?.isArtist == true && !LocalWindowChromeActive.current
    // 专辑行统一走 LazyScrollRow：HorizontalMultiBrowseCarousel 在桌面只靠
    // desktopCarouselWheelScroll 的 Final 兜底接管滚轮，页面还能上下滚时轮播
    // 永远抢不到事件，看起来就是「无法横向滚动」；窄屏还会把固定宽卡片压进单屏。
    // LazyScrollRow 有原生横向拖拽、滚轮接力和底部滚动条，桌面/手机共用同一条路。

    val pageContent: @Composable (Modifier) -> Unit = { pageModifier ->
        when {
            state.loading && bundle == null -> ScrollColumn(
                modifier = pageModifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = CpSpacing.pageHorizontal,
                    end = CpSpacing.pageHorizontal,
                    bottom = CpSpacing.formBottomInset,
                ),
                verticalArrangement = Arrangement.spacedBy(CpSpacing.listRowGap),
            ) {
                CpSkeletonCaption(s.account.profileLoadingNote)
                CpProfileHeroSkeleton()
                Spacer(Modifier.height(8.dp))
                CpSectionHeaderSkeleton(titleWidth = 90.dp, subtitleWidth = 70.dp)
                CpSongRowSkeleton(rows = 6)
                Spacer(Modifier.height(8.dp))
                CpSectionHeaderSkeleton(titleWidth = 72.dp, subtitleWidth = 44.dp)
                CpCardRowSkeleton(rows = 3, thumbSize = 60.dp)
            }
            bundle == null -> ContentState(
                title = s.account.profileNotOpened,
                message = state.error,
                error = true,
                actionLabel = s.library.retry,
                onAction = { model.reload(uid, displayName, strings = s) },
            )
            else -> Box(
                pageModifier.fillMaxSize().then(
                    if (!cp.player.app.ui.component.LocalCustomInterfaceBackgroundActive.current) {
                        Modifier.background(
                            Brush.verticalGradient(
                                0f to MaterialTheme.colorScheme.primary.copy(
                                    alpha = if (cp.player.app.ui.theme.LocalIsDarkTheme.current) 0.12f else 0.06f,
                                ),
                                0.42f to Color.Transparent,
                            ),
                        )
                    } else {
                        Modifier
                    },
                ),
            ) {
                LazyScrollColumn(
                    state = smartScroll.listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        bottom = CpSpacing.formBottomInset,
                    ),
                    verticalArrangement = Arrangement.spacedBy(CpSpacing.listRowGap),
                ) {
                item(key = "hero") {
                    if (bundle.isArtist) {
                        ArtistEditorialHero(
                            bundle = bundle,
                            fullBleed = useImmersiveArtistShell,
                        )
                    } else {
                        Box(Modifier.padding(horizontal = CpSpacing.pageHorizontal)) {
                            ProfileHero(
                                bundle = bundle,
                                isMe = isMe,
                                onOpenChat = onOpenChat?.let { chat ->
                                    // 把解析出的真实 userId 一并传下去：入口是艺人 id 时
                                    // 用路由 id 发私信必然发错人。
                                    { name ->
                                        if (resolvedChatTarget > 0L) chat(name, resolvedChatTarget)
                                    }
                                },
                            )
                        }
                    }
                }

                // 有专辑数据就展示专辑横向轮播，紧承人物英雄图；超过 50 张时支持滑到底继续加载或一键加载全部
                if (bundle.albums.isNotEmpty()) {
                    item(key = "albums-header") {
                        SectionHeader(
                            title = s.account.albumsSection,
                            supportingText = if (state.albumsHasMore) {
                                s.account.loadedOfTotalAlbums(bundle.albums.size, totalAlbums)
                            } else {
                                s.account.albumCount(bundle.albums.size)
                            },
                            modifier = Modifier.padding(
                                start = CpSpacing.pageHorizontal,
                                end = CpSpacing.pageHorizontal,
                                top = 8.dp,
                            ),
                            action = if (state.albumsHasMore || state.fetchingAllAlbums) {
                                {
                                    if (state.fetchingAllAlbums || state.fetchingMoreAlbums) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            CpLoadingIndicator(Modifier.size(18.dp))
                                            CpText(
                                                s.account.loadingMore,
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    } else {
                                        TextButton(onClick = { model.loadAllAlbums(s) }) {
                                            CpText(s.account.loadAllAlbums)
                                        }
                                    }
                                }
                            } else null,
                        )
                    }
                    item(key = "albums-row") {
                        val playAlbum: (cp.player.core.music.AlbumSummary) -> Unit = { album ->
                            scope.launch {
                                val res = kotlinx.coroutines.withContext(cp.player.core.util.PlatformDispatchers.IO) {
                                    runCatching { AppModel.musicRepository.getAlbumDetail(album.resourceId) }.getOrNull()
                                }
                                val tracks = (res as? cp.player.core.BackendResult.Success)?.data?.tracks.orEmpty()
                                if (tracks.isEmpty()) {
                                    UiEvents.notify(s.playlistSheet.noTracksFound)
                                } else {
                                    val ids = tracks.map { AppModel.toMediaId(it.id, provider) }
                                    AppModel.playback.playQueue(ids, startIndex = 0)
                                }
                            }
                        }
                        LazyScrollRow(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            contentPadding = PaddingValues(horizontal = CpSpacing.pageHorizontal),
                        ) {
                            items(
                                bundle.albums.size,
                                key = { "album-${bundle.albums[it].resourceId.ifBlank { bundle.albums[it].id }}" },
                            ) { index ->
                                if (index >= bundle.albums.size - 5 &&
                                    state.albumsHasMore &&
                                    !state.fetchingMoreAlbums &&
                                    state.albumsLoadMoreError == null
                                ) {
                                    LaunchedEffect(index, bundle.albums.size) {
                                        model.loadMoreAlbums(s)
                                    }
                                }
                                val album = bundle.albums[index]
                                AlbumCoverCard(
                                    album = album,
                                    onClick = { navigator.push(AppRoute.AlbumDetail(album.id, album)) },
                                    onPlayClick = { playAlbum(album) },
                                )
                            }
                            if (state.fetchingMoreAlbums || state.albumsLoadMoreError != null || state.albumsHasMore) {
                                item(key = "albums-load-more") {
                                    Surface(
                                        onClick = {
                                            when {
                                                state.albumsLoadMoreError != null -> {
                                                    model.clearAlbumsLoadMoreError()
                                                    model.loadMoreAlbums(s)
                                                }
                                                !state.fetchingMoreAlbums && state.albumsHasMore -> {
                                                    model.loadMoreAlbums(s)
                                                }
                                            }
                                        },
                                        enabled = !state.fetchingMoreAlbums,
                                        shape = MaterialTheme.shapes.extraLarge,
                                        color = cpCardSurface(),
                                        modifier = Modifier.size(160.dp),
                                    ) {
                                        Column(
                                            modifier = Modifier.fillMaxSize().padding(14.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.Center,
                                        ) {
                                            when {
                                                state.fetchingMoreAlbums -> {
                                                    CpLoadingIndicator(Modifier.size(28.dp))
                                                    Spacer(Modifier.height(10.dp))
                                                    CpText(
                                                        s.account.loadingMore,
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        textAlign = TextAlign.Center,
                                                    )
                                                }
                                                state.albumsLoadMoreError != null -> {
                                                    CpText(
                                                        s.library.loadFailedRetry,
                                                        style = MaterialTheme.typography.bodyMedium,
                                                        fontWeight = FontWeight.Medium,
                                                        textAlign = TextAlign.Center,
                                                    )
                                                    Spacer(Modifier.height(4.dp))
                                                    CpText(
                                                        state.albumsLoadMoreError.orEmpty(),
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        maxLines = 2,
                                                        textAlign = TextAlign.Center,
                                                    )
                                                }
                                                else -> {
                                                    Icon(
                                                        imageVector = Icons.Rounded.Add,
                                                        contentDescription = s.account.loadMoreAlbums,
                                                        tint = MaterialTheme.colorScheme.primary,
                                                        modifier = Modifier.size(28.dp),
                                                    )
                                                    Spacer(Modifier.height(8.dp))
                                                    CpText(
                                                        s.account.loadMoreAlbums,
                                                        style = MaterialTheme.typography.labelLarge,
                                                        color = MaterialTheme.colorScheme.primary,
                                                        textAlign = TextAlign.Center,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                if (songs.isNotEmpty()) {
                    item(key = "songs-header") {
                        val songsTitle = when {
                            !hasExtraSongs || effectiveSongTab == ArtistSongTab.HOT -> s.account.topSongs
                            effectiveSongTab == ArtistSongTab.OTHER -> s.account.otherSongsSection
                            else -> s.account.allSongsSection
                        }
                        val songsSupporting = when {
                            isArtistSearching -> "${filteredSongs.size} / ${tabSongs.size}"
                            effectiveSongTab == ArtistSongTab.HOT -> s.account.songCount(tabSongs.size)
                            state.songsHasMore -> if (effectiveSongTab == ArtistSongTab.OTHER) {
                                s.account.loadedOfTotalSongs(
                                    tabSongs.size,
                                    (totalSongs - HOT_SONG_COUNT).coerceAtLeast(tabSongs.size),
                                )
                            } else {
                                s.account.loadedOfTotalSongs(songs.size, totalSongs)
                            }
                            else -> s.account.songCount(tabSongs.size)
                        }
                        SectionHeader(
                            title = songsTitle,
                            supportingText = songsSupporting,
                            modifier = Modifier.padding(
                                start = CpSpacing.pageHorizontal,
                                end = CpSpacing.pageHorizontal,
                                top = 12.dp,
                            ),
                            action = {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    if (hasExtraSongs && effectiveSongTab != ArtistSongTab.HOT && state.songsHasMore) {
                                        if (state.fetchingAllSongs) {
                                            CpLoadingIndicator(Modifier.size(20.dp))
                                        } else {
                                            TextButton(
                                                onClick = {
                                                    songsExpanded = true
                                                    model.loadAllSongs(s)
                                                },
                                            ) {
                                                CpText(s.account.loadAllSongs)
                                            }
                                        }
                                    }
                                    Surface(
                                        onClick = toggleArtistSearch,
                                        modifier = Modifier.size(44.dp).cpPressScale(pressedScale = 0.90f),
                                        shape = CircleShape,
                                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                        contentColor = if (isArtistSearchActive) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        },
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                imageVector = if (isArtistSearchActive) {
                                                    Icons.Filled.Close
                                                } else {
                                                    Icons.Filled.Search
                                                },
                                                contentDescription = if (isArtistSearchActive) {
                                                    s.common.close
                                                } else {
                                                    s.common.search
                                                },
                                                modifier = Modifier.size(20.dp),
                                            )
                                        }
                                    }
                                    Surface(
                                        onClick = {
                                            val shuffled = playMediaIds.shuffled()
                                            if (shuffled.isNotEmpty()) {
                                                scope.launch {
                                                    AppModel.playback.playQueue(shuffled, startIndex = 0)
                                                }
                                            }
                                        },
                                        modifier = Modifier.size(44.dp).cpPressScale(pressedScale = 0.90f),
                                        shape = CircleShape,
                                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                        contentColor = MaterialTheme.colorScheme.onSurface,
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                imageVector = Icons.Rounded.Shuffle,
                                                contentDescription = s.player.shuffle,
                                                modifier = Modifier.size(20.dp),
                                            )
                                        }
                                    }
                                }
                            },
                        )
                    }
                    if (hasExtraSongs) {
                        item(key = "songs-tabs") {
                            val otherBadge = when {
                                totalSongs > HOT_SONG_COUNT -> (totalSongs - HOT_SONG_COUNT).toString()
                                songs.size > HOT_SONG_COUNT -> (songs.size - HOT_SONG_COUNT).toString()
                                else -> null
                            }
                            FlowRow(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = CpSpacing.pageHorizontal),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                CpToggleChip(
                                    checked = effectiveSongTab == ArtistSongTab.ALL,
                                    onCheckedChange = { if (it) songTab = ArtistSongTab.ALL },
                                    label = s.account.songTabAll,
                                    badge = totalSongs.takeIf { it > 0 }?.toString(),
                                )
                                CpToggleChip(
                                    checked = effectiveSongTab == ArtistSongTab.HOT,
                                    onCheckedChange = { if (it) songTab = ArtistSongTab.HOT },
                                    label = s.account.songTabHot,
                                    badge = minOf(HOT_SONG_COUNT, songs.size).toString(),
                                )
                                CpToggleChip(
                                    checked = effectiveSongTab == ArtistSongTab.OTHER,
                                    onCheckedChange = { if (it) songTab = ArtistSongTab.OTHER },
                                    label = s.account.songTabOther,
                                    badge = otherBadge,
                                )
                            }
                        }
                    }
                    if (isArtistSearchActive) {
                        item(key = "artist-songs-search-bar") {
                            CpSearchField(
                                query = artistSearchQuery,
                                onQueryChange = { artistSearchQuery = it },
                                onSubmit = {},
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(
                                        start = CpSpacing.pageHorizontal,
                                        end = CpSpacing.pageHorizontal,
                                        top = 4.dp,
                                        bottom = 4.dp,
                                    ),
                                placeholder = s.account.artistSongSearchHint,
                                focusRequester = artistSearchFocusRequester,
                                onEscape = {
                                    if (artistSearchQuery.isBlank()) {
                                        isArtistSearchActive = false
                                    }
                                    artistSearchQuery = ""
                                    true
                                },
                            )
                        }
                    }
                    if (isArtistSearching && filteredSongs.isEmpty()) {
                        item(key = "artist-songs-search-empty") {
                            ContentState(
                                title = s.album.emptyTracks,
                                message = if (state.fetchingMoreSongs || state.fetchingAllSongs) {
                                    s.account.loadingMore
                                } else {
                                    s.album.noSearchMatch(artistSearchActiveQuery)
                                },
                                loading = state.fetchingMoreSongs || state.fetchingAllSongs,
                            )
                        }
                    }
                    if (!isArtistSearching && effectiveSongTab == ArtistSongTab.OTHER && tabSongs.isEmpty()) {
                        item(key = "songs-other-state") {
                            when {
                                state.fetchingMoreSongs || state.fetchingAllSongs -> {
                                    ContentState(
                                        title = s.account.loadingOtherSongs,
                                        loading = true,
                                    )
                                }
                                state.songsLoadMoreError != null -> {
                                    ContentState(
                                        title = s.library.loadFailedRetry,
                                        message = state.songsLoadMoreError,
                                        error = true,
                                        actionLabel = s.library.retry,
                                        onAction = {
                                            model.clearSongsLoadMoreError()
                                            model.loadMoreSongs(s)
                                        },
                                    )
                                }
                                else -> {
                                    ContentState(title = s.account.noOtherSongs)
                                }
                            }
                        }
                    }
                    items(visibleSongs.size, key = { "song-${visibleSongs[it].id}" }) { index ->
                        val shouldAutoLoadMoreSongs = effectiveSongTab != ArtistSongTab.HOT &&
                            (songsExpanded || isArtistSearching || effectiveSongTab == ArtistSongTab.OTHER)
                        if (shouldAutoLoadMoreSongs &&
                            index >= visibleSongs.size - 5 &&
                            state.songsHasMore &&
                            !state.fetchingMoreSongs &&
                            state.songsLoadMoreError == null
                        ) {
                            LaunchedEffect(index, visibleSongs.size, effectiveSongTab) {
                                model.loadMoreSongs(s)
                            }
                        }
                        val track = visibleSongs[index]
                        val songKey = "song-${track.id}"
                        SongItem(
                            track = track,
                            index = index,
                            total = visibleSongs.size,
                            isCurrentlyPlaying = track.id == currentTrackId,
                            modifier = Modifier
                                .padding(horizontal = CpSpacing.pageHorizontal)
                                .animateItem()
                                .smartScrollHighlight(smartScroll.highlightedItemKey == songKey),
                            onClick = {
                                smartScroll.markOpenedPlayer(songKey)
                                CoverFlight.play(track.id, track.coverUrl)
                                AppModel.playTrackClicked(AppModel.toMediaId(track.id, provider)) {
                                    AppModel.playback.playQueue(playMediaIds, index)
                                }
                            },
                            onOptionsClick = { songOptionsTarget = track },
                            actions = SongMenuActions(
                                onPlay = {
                                    CoverFlight.play(track.id, track.coverUrl)
                                    scope.launch { AppModel.playback.playQueue(playMediaIds, index) }
                                },
                                onPlayMv = track.mvId?.takeIf { it > 0 }?.let { mvId ->
                                    { navigator.push(AppRoute.VideoPlayer(AppModel.toMvMediaId(mvId, provider, track.id), title = "${track.name} - MV")) }
                                },
                                isFavorite = AppModel.isTrackLiked(track.id, likedIds),
                                onToggleFavorite = {
                                    val trackMediaId = AppModel.toMediaId(track.id, provider)
                                    scope.launch {
                                        val target = !AppModel.isTrackLiked(track.id, likedIds)
                                        AppModel.playback.toggleFavoriteFor(trackMediaId)
                                        UiEvents.notify(if (target) s.album.liked else s.album.unliked)
                                    }
                                },
                                onAddToQueue = {
                                    val trackMediaId = AppModel.toMediaId(track.id, provider)
                                    scope.launch { AppModel.playback.addToQueue(trackMediaId) }
                                    UiEvents.notify(s.library.queuedToPlay)
                                },
                                onPlayNext = {
                                    val trackMediaId = AppModel.toMediaId(track.id, provider)
                                    scope.launch { AppModel.playback.addNextToQueue(trackMediaId) }
                                    UiEvents.notify(s.library.playNext)
                                },
                                isDownloaded = AppModel.isDownloaded(track.id),
                                onDownload = { AppModel.downloadTrack(track) },
                                onAddToPlaylist = { addToPlaylistTrack = track },
                                onShowInfo = { showInfoTarget = track },
                                onShare = { shareText(songShareText(track)) },
                            ),
                        )
                    }
                    if (showSongsFooter) {
                        item(key = "songs-footer") {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = CpSpacing.pageHorizontal),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                val showPagingControls = effectiveSongTab != ArtistSongTab.HOT &&
                                    (songsExpanded || isArtistSearching || effectiveSongTab == ArtistSongTab.OTHER)
                                if (showPagingControls) {
                                    when {
                                        state.fetchingMoreSongs || state.fetchingAllSongs -> {
                                            Row(
                                                modifier = Modifier.padding(vertical = 8.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            ) {
                                                CpLoadingIndicator(Modifier.size(22.dp))
                                                CpText(
                                                    s.account.loadingMore,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                            }
                                        }
                                        state.songsLoadMoreError != null -> {
                                            Surface(
                                                onClick = {
                                                    model.clearSongsLoadMoreError()
                                                    model.loadMoreSongs(s)
                                                },
                                                shape = MaterialTheme.shapes.large,
                                                color = cpCardSurface(),
                                                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                            ) {
                                                Column(
                                                    Modifier.fillMaxWidth().padding(14.dp),
                                                    horizontalAlignment = Alignment.CenterHorizontally,
                                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                                ) {
                                                    CpText(
                                                        s.library.loadFailedRetry,
                                                        style = MaterialTheme.typography.bodyMedium,
                                                        color = MaterialTheme.colorScheme.onSurface,
                                                    )
                                                    CpText(
                                                        state.songsLoadMoreError.orEmpty(),
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    )
                                                }
                                            }
                                        }
                                        state.songsHasMore && !isArtistSearching -> {
                                            Row(
                                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                TextButton(onClick = { model.loadMoreSongs(s) }) {
                                                    CpText(s.account.loadMoreSongs)
                                                }
                                                TextButton(onClick = { model.loadAllSongs(s) }) {
                                                    CpText(s.account.loadAllSongs)
                                                }
                                            }
                                        }
                                    }
                                }
                                if (!isArtistSearching && effectiveSongTab != ArtistSongTab.OTHER && tabSongs.size > SONG_PREVIEW) {
                                    TextButton(
                                        onClick = { songsExpanded = !songsExpanded },
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        val toggleText = when {
                                            songsExpanded -> s.player.collapse
                                            effectiveSongTab == ArtistSongTab.ALL && state.songsHasMore ->
                                                s.account.expandAllSongsWithMore(songs.size, totalSongs)
                                            else -> s.account.expandAllSongs(tabSongs.size)
                                        }
                                        CpText(toggleText)
                                    }
                                }
                            }
                        }
                    }
                }

                if (bundle.playlists.isNotEmpty()) {
                    item(key = "playlists-header") {
                        SectionHeader(
                            title = s.account.playlistsSection,
                            supportingText = s.account.playlistCount(bundle.playlists.size),
                            modifier = Modifier.padding(
                                start = CpSpacing.pageHorizontal,
                                end = CpSpacing.pageHorizontal,
                                top = 12.dp,
                            ),
                        )
                    }
                    items(bundle.playlists.size, key = { "pl-${bundle.playlists[it].resourceId}" }) { index ->
                        val playlist = bundle.playlists[index]
                        val owner = playlistActions.isPlaylistOwner(playlist)
                        val askDelete: () -> Unit = {
                            confirm.request(
                                title = if (owner) s.library.deletePlaylist else s.library.unfavoritePlaylist,
                                message = if (owner) {
                                    s.library.deletePlaylistMessage(playlist.name)
                                } else {
                                    s.library.unfavoritePlaylistMessage(playlist.name)
                                },
                                confirmLabel = if (owner) s.common.confirm else s.library.unfavoritePlaylist,
                                destructive = owner,
                                onConfirm = { playlistActions.deleteOrUnsubscribePlaylist(playlist, s) },
                            )
                        }
                        val menuActions = if (playlistActions.isServerPlaylist(playlist)) {
                            cp.player.app.ui.component.PlaylistMenuActions(
                                isOwner = owner,
                                isFavorite = true,
                                onPlay = { playlistActions.playPlaylist(playlist, s) },
                                onAddToQueue = { playlistActions.queuePlaylist(playlist, s) },
                                onDownload = {
                                    confirm.requestDownloadAll(s, playlist.name, playlist.trackCount) {
                                        playlistActions.downloadPlaylist(playlist, s)
                                    }
                                },
                                onShare = { shareText(playlistShareText(playlist.resourceId, playlist.name)) },
                                onToggleFavorite = if (!owner) askDelete else null,
                                onDelete = if (owner) askDelete else null,
                            )
                        } else {
                            null
                        }
                        Box(
                            Modifier
                                .animateItem()
                                .padding(horizontal = CpSpacing.pageHorizontal),
                        ) {
                            PlaylistItem(
                                playlist = playlist,
                                isOwner = isMe,
                                modifier = Modifier
                                    .padding(vertical = 1.dp)
                                    .smartScrollHighlight(smartScroll.highlightedItemKey == "pl-${playlist.resourceId}"),
                                onClick = {
                                    smartScroll.markNavigateForward("pl-${playlist.resourceId}")
                                    navigator.push(AppRoute.PlaylistDetail(playlist))
                                },
                                onOptionsClick = { playlistOptionsTarget = playlist },
                                menuActions = menuActions,
                            )
                        }
                    }
                }

                if (bundle.isArtist && bundle.albums.isEmpty() && songs.isEmpty() && bundle.playlists.isEmpty()) {
                    item {
                        ContentState(
                            title = s.account.artistEmptyTitle,
                            message = state.error ?: s.account.artistEmptyNote,
                        )
                    }
                }
                if (bundle.isUser && bundle.playlists.isEmpty() && bundle.albums.isEmpty() && songs.isEmpty()) {
                    item {
                        ContentState(
                            title = s.account.noPublicPlaylists,
                            message = state.error,
                        )
                    }
                }
            }
            SmartScrollActionPill(
                pill = smartScroll.activePill,
                onAction = smartScroll::triggerPill,
                onDismiss = smartScroll::dismissPill,
            )
            }
        }
    }

    if (useImmersiveArtistShell) {
        Box(Modifier.fillMaxSize().background(cpPageSurface())) {
            pageContent(Modifier)
            Surface(
                onClick = onBack,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .windowInsetsPadding(WindowInsets.statusBars)
                    .padding(start = 16.dp, top = 10.dp)
                    .size(44.dp)
                    .cpPressScale(pressedScale = 0.90f),
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.74f),
                contentColor = MaterialTheme.colorScheme.onSurface,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = s.common.back,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
        }
    } else {
        CpRouteScaffold(
            title = bundle?.nickname ?: displayName ?: s.account.profileFallbackTitle,
            onBack = onBack,
        ) { pageModifier ->
            pageContent(pageModifier)
        }
    }

    // 歌单「更多」：桌面端弹锚定菜单（与右键、侧栏、歌单详情页同一份 items），
    // 非桌面（触屏 / 无窗口 chrome 的宽屏平板）回落到底部弹层 —— 与搜索页一致。
    playlistOptionsTarget?.let { playlist ->
        val owner = playlistActions.isPlaylistOwner(playlist)
        // 两个入口（锚定菜单 / 底部弹层）共用同一个确认请求，文案只写一处。
        val askDelete: () -> Unit = {
            confirm.request(
                title = if (owner) s.library.deletePlaylist else s.library.unfavoritePlaylist,
                message = if (owner) {
                    s.library.deletePlaylistMessage(playlist.name)
                } else {
                    s.library.unfavoritePlaylistMessage(playlist.name)
                },
                // 与侧栏 / 歌单详情页同一条规则：删除用通用「确定」，取消收藏直接点出动作。
                confirmLabel = if (owner) s.common.confirm else s.library.unfavoritePlaylist,
                destructive = owner,
                onConfirm = { playlistActions.deleteOrUnsubscribePlaylist(playlist, s) },
            )
        }
        // 桌面端的「更多 / 右键」已经由 PlaylistItem 内部的锚定菜单处理，
        // 这里只负责触屏形态的底部弹层。
        cp.player.app.ui.component.PlaylistOptionsSheet(
            playlistName = playlist.name,
            isOwner = owner,
            onDismiss = { playlistOptionsTarget = null },
            onPlay = {
                playlistActions.playPlaylist(playlist, s)
                playlistOptionsTarget = null
            },
            onAddToQueue = {
                playlistActions.queuePlaylist(playlist, s)
                playlistOptionsTarget = null
            },
            onDownload = {
                confirm.requestDownloadAll(s, playlist.name, playlist.trackCount) {
                    playlistActions.downloadPlaylist(playlist, s)
                }
                playlistOptionsTarget = null
            },
            onDelete = if (owner) askDelete else null,
            isFavorite = true,
            onToggleFavorite = if (!owner) askDelete else null,
            onShare = { shareText(playlistShareText(playlist.resourceId, playlist.name)) },
            coverUrl = playlist.coverUrl,
        )
    }

    // 热门歌曲行尾「更多」弹层（手机 / 触屏形态）。
    //
    // 桌面端（窗口 chrome 接管）实际走的是 `SongItem` 内部的锚定菜单（`CpAnchoredMenu`，
    // 与右键同一份 items），那时 onOptionsClick **根本不会被回调**；因此这里无需再按
    // `LocalWindowChromeActive` 分流 —— 只有「没有锚定菜单」的形态才会走到这里。
    songOptionsTarget?.let { track ->
        val trackMediaId = AppModel.toMediaId(track.id, provider)
        SongOptionsSheet(
            songName = track.name,
            artistName = track.artist,
            coverUrl = track.coverUrl,
            trackInfo = track,
            isFavorite = AppModel.isTrackLiked(track.id, likedIds),
            isDownloaded = AppModel.isDownloaded(track.id),
            onDismiss = { songOptionsTarget = null },
            onPlay = {
                CoverFlight.play(track.id, track.coverUrl)
                // 与行内点击走**同一条**播放动线：一起听「跟随」开启时点「播放」是
                // 「下一首播放」，直接 playQueue 会绕过那个语义。
                AppModel.playTrackClicked(trackMediaId) {
                    val index = playSongs.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
                    AppModel.playback.playQueue(playMediaIds, index)
                }
            },
            onToggleFavorite = {
                scope.launch {
                    val target = !AppModel.isTrackLiked(track.id, likedIds)
                    AppModel.playback.toggleFavoriteFor(trackMediaId)
                    UiEvents.notify(if (target) s.album.liked else s.album.unliked)
                }
            },
            onAddToQueue = {
                scope.launch { AppModel.playback.addToQueue(trackMediaId) }
                UiEvents.notify(s.library.queuedToPlay)
            },
            onPlayNext = {
                scope.launch { AppModel.playback.addNextToQueue(trackMediaId) }
                UiEvents.notify(s.library.playNext)
            },
            onAddToPlaylist = { addToPlaylistTrack = track },
            onDownload = { AppModel.downloadTrack(track) },
            onShowInfo = { showInfoTarget = track },
            onShare = { shareText(songShareText(track)) },
            onPlayMv = track.mvId?.takeIf { it > 0 }?.let { mvId ->
                { navigator.push(AppRoute.VideoPlayer(AppModel.toMvMediaId(mvId, provider, track.id), title = "${track.name} - MV")) }
            },
        )
    }

    addToPlaylistTrack?.let { track ->
        AddToPlaylistSheet(trackId = track.id, onDismiss = { addToPlaylistTrack = null })
    }

    showInfoTarget?.let { track ->
        SongDetailInfoDialog(track = track, onDismiss = { showInfoTarget = null })
    }

    cp.player.app.ui.component.CpConfirmHost(confirm)
}

/**
 * M3E 音乐人沉浸式英雄区（移动端）：通栏大图渐隐融入页面底色，左下角锚定大字艺名与精炼统计胶囊。
 *
 * 桌面端（`fullBleed = false`）走方形头像布局：头像是方图，塞进通栏横幅只能靠
 * `ContentScale.Crop` 把左右裁掉一大半（宽度常是高度的数倍），人脸基本被切完。
 * 故桌面端改为左边方图、右边艺名与统计胶囊，通栏只留底色，不再吃头像图本身。
 * 无头像时回落色调渐变容器 + onSurface 文本，避免图上白字失效。
 *
 * 双重身份（同时是用户）时在统计旁显示「用户 · 音乐人」标签，
 * 且身份计数都出现：艺人侧专辑数、用户侧歌单数与关注数。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ArtistEditorialHero(
    bundle: ProfileBundle,
    fullBleed: Boolean,
) {
    val s = cpStrings()
    val colors = MaterialTheme.colorScheme
    val pageBg = cpPageSurface()
    val hasCover = !bundle.avatarUrl.isNullOrBlank()
    val heroHeight = 324.dp
    val heroShape = MaterialTheme.shapes.extraLarge
    val fallbackBrush = remember(colors.primaryContainer, colors.tertiaryContainer, pageBg) {
        Brush.verticalGradient(
            0.0f to colors.primaryContainer,
            0.55f to colors.tertiaryContainer.copy(alpha = 0.65f),
            1.0f to pageBg,
        )
    }
    val scrimBrush = remember(pageBg) {
        Brush.verticalGradient(
            0.0f to Color.Transparent,
            0.40f to Color.Transparent,
            0.76f to pageBg.copy(alpha = 0.72f),
            1.0f to pageBg,
        )
    }
    val avatarSize = 196.dp
    val heroStats: @Composable () -> Unit = {
        // 桌面面板是 primaryContainer 渐变底，胶囊用卡片面色（cpCardSurface）+ 内容色文字；
        // 移动端压在头像大图上，仍走半透明 surfaceContainerHigh，二者不能混用（见参数说明）。
        val pillColor = if (fullBleed) colors.surfaceContainerHigh.copy(alpha = 0.78f) else cpCardSurface()
        val pillTextColor = if (fullBleed) colors.onSurfaceVariant else colors.onPrimaryContainer.copy(alpha = 0.82f)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            if (bundle.isArtist) {
                Surface(
                    shape = CircleShape,
                    color = pillColor,
                ) {
                    CpText(
                        text = "${bundle.albumCount} ${s.account.statAlbums}",
                        style = MaterialTheme.typography.labelMedium,
                        color = pillTextColor,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }
            if (bundle.isUser) {
                Surface(
                    shape = CircleShape,
                    color = pillColor,
                ) {
                    CpText(
                        text = "${bundle.playlistCount} ${s.account.statPlaylists}",
                        style = MaterialTheme.typography.labelMedium,
                        color = pillTextColor,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
                Surface(
                    shape = CircleShape,
                    color = pillColor,
                ) {
                    CpText(
                        text = "${bundle.follows} ${s.account.statFollowing}",
                        style = MaterialTheme.typography.labelMedium,
                        color = pillTextColor,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }
            if (bundle.followeds > 0) {
                Surface(
                    shape = CircleShape,
                    color = pillColor,
                ) {
                    CpText(
                        text = "${bundle.followeds} ${s.account.statFollowers}",
                        style = MaterialTheme.typography.labelMedium,
                        color = pillTextColor,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }
            ProfileRoleLabel(
                bundle,
                s.account.roleUserAndArtist,
                s.account.roleUser,
                s.account.roleArtist,
                containerColorOverride = pillColor,
                textColorOverride = pillTextColor,
            )
        }
    }

    Column(Modifier.fillMaxWidth()) {
        if (fullBleed) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(heroHeight)
                    .background(fallbackBrush),
            ) {
                if (hasCover) {
                    AsyncImage(
                        model = rememberCoverImageRequest(bundle.avatarUrl, targetPx = 1024),
                        contentDescription = bundle.nickname,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                    Box(Modifier.fillMaxSize().background(scrimBrush))
                }
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .padding(horizontal = CpSpacing.pageHorizontal, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CpText(
                        text = bundle.nickname.ifBlank { s.account.unknownUser },
                        style = MaterialTheme.typography.displaySmall,
                        fontWeight = FontWeight.ExtraBold,
                        color = colors.onSurface,
                        maxLines = 2,
                    )
                    heroStats()
                }
            }
        } else {
            // 桌面（fullBleed = false）：方形头像 + 右侧身份区。
            // 早先头像 Box 直接贴面板左缘、占满整高，读起来像一张被拉伸的海报边条；
            // 现在头像缩进面板 20dp、28dp 圆角 + 头像取色辉光 + 顶部一道高光边，
            // 与专辑 / 歌单详情页的封面处理（PlaylistHeaderParts / AlbumHeaderParts）同款语言。
            val isDark = LocalIsDarkTheme.current
            val ambientTint = remember(bundle.avatarUrl, isDark, colors.primary) {
                bundle.avatarUrl?.takeIf { it.isNotBlank() }?.let {
                    CoverFluidPaletteCache.get(it, isDark)?.firstOrNull()
                } ?: colors.primary
            }
            val highlightBorder = remember(isDark) {
                Brush.verticalGradient(
                    listOf(
                        Color.White.copy(alpha = if (isDark) 0.18f else 0.50f),
                        Color.White.copy(alpha = if (isDark) 0.03f else 0.12f),
                    ),
                )
            }
            val onContainer = colors.onPrimaryContainer
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = CpSpacing.pageHorizontal, vertical = 4.dp)
                    .clip(heroShape)
                    .background(fallbackBrush),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .padding(start = 20.dp, top = 20.dp, bottom = 20.dp)
                        .drawBehind {
                            val center = Offset(size.width / 2f, size.height * 0.52f)
                            val radius = size.maxDimension * 0.92f
                            drawCircle(
                                brush = Brush.radialGradient(
                                    0f to ambientTint.copy(alpha = if (isDark) 0.22f else 0.12f),
                                    0.6f to ambientTint.copy(alpha = if (isDark) 0.07f else 0.04f),
                                    1f to Color.Transparent,
                                    center = center,
                                    radius = radius,
                                ),
                                radius = radius,
                                center = center,
                            )
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Surface(
                        modifier = Modifier
                            .size(avatarSize)
                            .border(1.dp, highlightBorder, heroShape),
                        shape = heroShape,
                        color = colors.surfaceContainerHigh,
                        shadowElevation = 6.dp,
                    ) {
                        Box(Modifier.fillMaxSize()) {
                            CpCoverPlaceholder(
                                modifier = Modifier.fillMaxSize(),
                                corner = 28.dp,
                                animated = false,
                            )
                            if (hasCover) {
                                AsyncImage(
                                    model = rememberCoverImageRequest(bundle.avatarUrl, targetPx = 1024),
                                    contentDescription = bundle.nickname,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        }
                    }
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 24.dp, end = 20.dp, top = 20.dp, bottom = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    // 艺名：桌面用 CpExpTitle.hero（36/38sp 的编辑式大标题）+ 自动缩字兜底，
                    // 长名字在窄栏里自动缩到 16sp 而不是被省略号切掉；颜色取面板内容色，
                    // 不用 onSurface —— 面板是 primaryContainer 渐变（见 AlbumTitle 同款注释）。
                    val artistName = bundle.nickname.ifBlank { s.account.unknownUser }
                    CpAutoSizeText(
                        text = artistName,
                        style = CpExpTitle.hero(artistName),
                        color = onContainer,
                        maxLines = 2,
                        minFontSize = 16.sp,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(onContainer.copy(alpha = 0.14f))
                    )
                    heroStats()
                }
            }
        }
        bundle.signature?.takeIf { it.isNotBlank() }?.let { signature ->
            CpExpandableText(
                text = signature.trim(),
                collapsedMaxLines = 3,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = CpSpacing.pageHorizontal, vertical = 6.dp),
            )
        }
    }
}

/** 头部：大头像 + 昵称 + 签名 + 统计 + 私信入口。 */
@Composable
private fun ProfileHero(
    bundle: ProfileBundle,
    isMe: Boolean,
    onOpenChat: ((String) -> Unit)?,
) {
    val s = cpStrings()
    Column(
        Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        ArtistAvatar(url = bundle.avatarUrl, size = 112.dp)
        Spacer(Modifier.height(14.dp))
        CpText(
            bundle.nickname.ifBlank { s.account.unknownUser },
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            maxLines = 2,
        )
        ProfileRoleLabel(bundle, s.account.roleUserAndArtist, s.account.roleUser, s.account.roleArtist, centered = true)
        bundle.signature?.takeIf { it.isNotBlank() }?.let { signature ->
            Spacer(Modifier.height(8.dp))
            // 签名是用户自己写的一句话（可能是多行），4 行之外应当能展开；
            // 直接截断会让「他到底写了什么」永远缺失。
            CpExpandableText(
                text = signature.trim(),
                collapsedMaxLines = 4,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 24.dp),
            )
        }
        Spacer(Modifier.height(16.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            // 统计按身份叠加：音乐人侧（专辑）与用户侧（歌单 / 关注）可同时出现。
            if (bundle.isArtist) {
                ProfileStat(bundle.albumCount, s.account.statAlbums)
            }
            if (bundle.isUser) {
                ProfileStat(bundle.playlistCount, s.account.statPlaylists)
                ProfileStat(bundle.follows, s.account.statFollowing)
            }
            ProfileStat(bundle.followeds, s.account.statFollowers)
        }
        // 自己的主页发不了私信给自己 —— 这个按钮必须消失，而不是点了报错。
        // 私信跟随用户身份：有账号资料就能私信（哪怕同时也是音乐人），纯艺人目录没有会话入口。
        if (!isMe && bundle.isUser && onOpenChat != null) {
            Spacer(Modifier.height(8.dp))
            TextButton(onClick = { onOpenChat(bundle.nickname) }) {
                Icon(Icons.Filled.Email, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                CpText(s.account.sendMessage)
            }
        }
    }
}

/**
 * 身份标签：双重身份显示「用户 · 音乐人」，单一身份显示对应词，无身份（兜底）不显示。
 * 英雄区里跟在统计胶囊同一行，普通资料头里居中于昵称下方。
 */
@Composable
private fun ProfileRoleLabel(
    bundle: ProfileBundle,
    bothLabel: String,
    userLabel: String,
    artistLabel: String,
    centered: Boolean = false,
    containerColorOverride: Color? = null,
    textColorOverride: Color? = null,
) {
    val label = when {
        bundle.isUser && bundle.isArtist -> bothLabel
        bundle.isUser -> userLabel
        bundle.isArtist -> artistLabel
        else -> return
    }
    val colors = MaterialTheme.colorScheme
    if (centered) Spacer(Modifier.height(8.dp))
    Surface(
        shape = CircleShape,
        color = containerColorOverride
            ?: colors.surfaceContainerHigh.copy(alpha = if (centered) 1f else 0.78f),
    ) {
        CpText(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = textColorOverride ?: colors.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun ProfileStat(count: Int, label: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        CpText(
            count.toString(),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
        )
        CpText(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
