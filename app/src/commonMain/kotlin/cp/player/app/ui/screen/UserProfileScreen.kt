package cp.player.app.ui.screen

import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.CpExpandableText
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.material3.carousel.HorizontalMultiBrowseCarousel
import androidx.compose.material3.carousel.rememberCarouselState
import androidx.compose.ui.draw.clip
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
import cp.player.app.ui.component.CpRouteScaffold
import cp.player.app.ui.component.cpCarouselCaption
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
import cp.player.app.ui.component.desktopCarouselWheelScroll
import cp.player.app.ui.component.PlaylistItem
import cp.player.app.ui.component.SectionHeader
import cp.player.app.ui.component.SmartScrollActionPill
import cp.player.app.ui.component.SongItem
import cp.player.app.ui.component.rememberSmartLazyListState
import cp.player.app.ui.component.smartScrollHighlight
import cp.player.app.ui.component.SongMenuActions
import cp.player.app.ui.component.songShareText
import cp.player.app.ui.component.playlistShareText
import cp.player.app.platform.shareText
import cp.player.app.ui.util.UiEvents
import cp.player.core.music.ProfileBundle
import cp.player.core.music.TrackSummary
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * 用户 / 歌手主页（统一页面）。
 *
 * 用户与歌手个人主页页面：展示资料、热门单曲、专辑与创建的歌单。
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
            onOpenChat = if (uid > 0L && resourceId == uid.toString()) {
                { name -> navigator.push(AppRoute.Chat(uid, name)) }
            } else null,
        )
    }
}

private typealias ProfileUiState = cp.player.app.presentation.userprofile.ProfileUiState

/** 歌手主页默认展开的热门歌曲条数（超出部分折叠，避免把「专辑」推到很下面）。 */
private const val SONG_PREVIEW = 10

private class UserProfileModel : ViewModel() {
    private val presenter = cp.player.app.presentation.userprofile.UserProfilePresenter(
        scope = viewModelScope,
    )

    val state: StateFlow<ProfileUiState> get() = presenter.state

    fun load(uid: String, fallbackName: String?, strings: CpStrings) =
        presenter.load(uid, fallbackName, strings)

    fun reload(uid: String, fallbackName: String?, strings: CpStrings) =
        presenter.reload(uid, fallbackName, strings)
}

@Composable
private fun UserProfileContent(
    uid: String,
    displayName: String?,
    model: UserProfileModel,
    onBack: () -> Unit,
    onOpenChat: ((String) -> Unit)?,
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

    LaunchedEffect(uid, sourceGeneration, accountGeneration, playlistGeneration) {
        model.reload(uid, displayName, strings = s)
    }

    val bundle = state.bundle
    val songs = bundle?.songs.orEmpty()
    val mediaIds = remember(songs, provider) { songs.map { AppModel.toMediaId(it.id, provider) } }
    val isMe = me?.resourceId == uid
    // 热门歌曲最多 50 首，默认全展开会把下面的「专辑」推到很远的滚动位置。
    var songsExpanded by androidx.compose.runtime.saveable.rememberSaveable(uid) { mutableStateOf(false) }
    val visibleSongs = if (songsExpanded) songs else songs.take(SONG_PREVIEW)
    val profileItemKeys = remember(bundle, visibleSongs, songsExpanded) {
        if (bundle == null) emptyList()
        else buildList {
            add("hero")
            if (bundle.isArtist && bundle.albums.isNotEmpty()) {
                add("albums-header")
                add("albums-row")
            }
            if (bundle.isArtist && songs.isNotEmpty()) {
                add("songs-header")
                visibleSongs.forEach { add("song-${it.id}") }
                if (songs.size > SONG_PREVIEW) add("songs-toggle")
            }
            if (!bundle.isArtist && bundle.playlists.isNotEmpty()) {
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
                item {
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
                                onOpenChat = onOpenChat,
                            )
                        }
                    }
                }

                // 歌手主页优先展示专辑横向轮播，紧承人物英雄图
                if (bundle.isArtist && bundle.albums.isNotEmpty()) {
                    item {
                        SectionHeader(
                            title = s.account.albumsSection,
                            supportingText = s.account.albumCount(bundle.albums.size),
                            modifier = Modifier.padding(
                                start = CpSpacing.pageHorizontal,
                                end = CpSpacing.pageHorizontal,
                                top = 8.dp,
                            ),
                        )
                    }
                    item {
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
                        if (bundle.albums.size >= 3) {
                            @OptIn(ExperimentalMaterial3Api::class)
                            val carouselState = rememberCarouselState { bundle.albums.size }
                            val tileShape = RoundedCornerShape(24.dp)
                            @OptIn(ExperimentalMaterial3Api::class)
                            HorizontalMultiBrowseCarousel(
                                state = carouselState,
                                preferredItemWidth = 172.dp,
                                itemSpacing = 12.dp,
                                contentPadding = PaddingValues(horizontal = CpSpacing.pageHorizontal),
                                // 桌面滚轮兜底：轮播原生只吃水平滚轮分量，纯垂直滚轮会被外层
                                // 纵向列表消费，于是悬停在专辑上滚轮只会上下滚页面、轮播不动。
                                // 这里在 Final 阶段接管页面已经滚到顶/底的剩余滚轮（见 desktopCarouselWheelScroll）。
                                modifier = Modifier.fillMaxWidth().height(222.dp)
                                    .desktopCarouselWheelScroll(
                                        onScrollLeft = {
                                            val target = (carouselState.currentItem - 1).coerceAtLeast(0)
                                            if (target != carouselState.currentItem) {
                                                scope.launch { carouselState.animateScrollToItem(target) }
                                            }
                                        },
                                        onScrollRight = {
                                            val target = (carouselState.currentItem + 1).coerceAtMost(bundle.albums.lastIndex)
                                            if (target != carouselState.currentItem) {
                                                scope.launch { carouselState.animateScrollToItem(target) }
                                            }
                                        },
                                        canScrollForward = { carouselState.currentItem < bundle.albums.lastIndex },
                                        canScrollBackward = { carouselState.currentItem > 0 },
                                    ),
                            ) { idx ->
                                val album = bundle.albums[idx]
                                Column(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .clickable {
                                            navigator.push(AppRoute.AlbumDetail(album.id, album))
                                        },
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(172.dp)
                                            .maskClip(tileShape)
                                            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                                    ) {
                                        CpCoverPlaceholder(
                                            modifier = Modifier.fillMaxSize(),
                                            corner = 0.dp,
                                            animated = false,
                                        )
                                        if (!album.coverUrl.isNullOrBlank()) {
                                            AsyncImage(
                                                model = rememberCoverImageRequest(album.coverUrl, targetPx = 512),
                                                contentDescription = album.name,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize(),
                                            )
                                        }
                                        FilledTonalIconButton(
                                            onClick = { playAlbum(album) },
                                            colors = IconButtonDefaults.filledTonalIconButtonColors(
                                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.88f),
                                                contentColor = MaterialTheme.colorScheme.onSurface,
                                            ),
                                            modifier = Modifier
                                                .align(Alignment.BottomEnd)
                                                .padding(8.dp)
                                                .size(34.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.PlayArrow,
                                                contentDescription = s.library.playAll,
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                    }
                                    CpText(
                                        text = album.name,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        modifier = Modifier.cpCarouselCaption(carouselItemDrawInfo),
                                    )
                                }
                            }
                        } else {
                            LazyScrollRow(
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                contentPadding = PaddingValues(horizontal = CpSpacing.pageHorizontal),
                            ) {
                                items(bundle.albums.size, key = { "album-${bundle.albums[it].resourceId}" }) { index ->
                                    val album = bundle.albums[index]
                                    AlbumCoverCard(
                                        album = album,
                                        onClick = { navigator.push(AppRoute.AlbumDetail(album.id, album)) },
                                        onPlayClick = { playAlbum(album) },
                                    )
                                }
                            }
                        }
                    }
                }

                if (bundle.isArtist && songs.isNotEmpty()) {
                    item {
                        SectionHeader(
                            title = s.account.topSongs,
                            supportingText = s.account.songCount(songs.size),
                            modifier = Modifier.padding(
                                start = CpSpacing.pageHorizontal,
                                end = CpSpacing.pageHorizontal,
                                top = 12.dp,
                            ),
                            action = {
                                Surface(
                                    onClick = {
                                        val shuffled = mediaIds.shuffled()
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
                            },
                        )
                    }
                    items(visibleSongs.size, key = { "song-${visibleSongs[it].id}" }) { index ->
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
                                    AppModel.playback.playQueue(mediaIds, index)
                                }
                            },
                            onOptionsClick = { songOptionsTarget = track },
                            actions = SongMenuActions(
                                onPlay = {
                                    CoverFlight.play(track.id, track.coverUrl)
                                    scope.launch { AppModel.playback.playQueue(mediaIds, index) }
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
                    if (songs.size > SONG_PREVIEW) {
                        item {
                            TextButton(
                                onClick = { songsExpanded = !songsExpanded },
                                modifier = Modifier.fillMaxWidth().padding(horizontal = CpSpacing.pageHorizontal),
                            ) {
                                CpText(if (songsExpanded) s.player.collapse else s.account.expandAllSongs(songs.size))
                            }
                        }
                    }
                }

                if (!bundle.isArtist && bundle.playlists.isNotEmpty()) {
                    item {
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

                if (bundle.isArtist && bundle.albums.isEmpty() && songs.isEmpty()) {
                    item {
                        ContentState(
                            title = s.account.artistEmptyTitle,
                            message = state.error ?: s.account.artistEmptyNote,
                        )
                    }
                }
                if (!bundle.isArtist && bundle.playlists.isEmpty()) {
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
                    val index = songs.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
                    AppModel.playback.playQueue(mediaIds, index)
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
 * M3E 歌手沉浸式英雄区：通栏大图渐隐融入页面底色，左下角锚定大字歌手名与精炼统计胶囊。
 * 无头像时回落色调渐变容器 + onSurface 文本，避免图上白字失效。
 */
@Composable
private fun ArtistEditorialHero(
    bundle: ProfileBundle,
    fullBleed: Boolean,
) {
    val s = cpStrings()
    val colors = MaterialTheme.colorScheme
    val pageBg = cpPageSurface()
    val hasCover = !bundle.avatarUrl.isNullOrBlank()
    val heroHeight = if (fullBleed) 324.dp else 256.dp
    val scrimBrush = remember(pageBg) {
        Brush.verticalGradient(
            0.0f to Color.Transparent,
            0.40f to Color.Transparent,
            0.76f to pageBg.copy(alpha = 0.72f),
            1.0f to pageBg,
        )
    }
    val fallbackBrush = remember(colors.primaryContainer, colors.tertiaryContainer, pageBg) {
        Brush.verticalGradient(
            0.0f to colors.primaryContainer,
            0.55f to colors.tertiaryContainer.copy(alpha = 0.65f),
            1.0f to pageBg,
        )
    }

    Column(Modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (fullBleed) {
                        Modifier.height(heroHeight)
                    } else {
                        Modifier
                            .padding(horizontal = CpSpacing.pageHorizontal, vertical = 4.dp)
                            .height(heroHeight)
                            .clip(MaterialTheme.shapes.extraLarge)
                    },
                )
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
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (bundle.primaryCount > 0) {
                        Surface(
                            shape = CircleShape,
                            color = colors.surfaceContainerHigh.copy(alpha = 0.78f),
                        ) {
                            CpText(
                                text = "${bundle.primaryCount} ${s.account.statAlbums}",
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }
                    }
                    if (bundle.followeds > 0) {
                        Surface(
                            shape = CircleShape,
                            color = colors.surfaceContainerHigh.copy(alpha = 0.78f),
                        ) {
                            CpText(
                                text = "${bundle.followeds} ${s.account.statFollowers}",
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }
                    }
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
            if (bundle.isArtist) {
                ProfileStat(bundle.primaryCount, s.account.statAlbums)
                ProfileStat(bundle.followeds, s.account.statFollowers)
            } else {
                ProfileStat(bundle.primaryCount, s.account.statPlaylists)
                ProfileStat(bundle.follows, s.account.statFollowing)
                ProfileStat(bundle.followeds, s.account.statFollowers)
            }
        }
        // 自己的主页发不了私信给自己 —— 这个按钮必须消失，而不是点了报错。
        if (!isMe && !bundle.isArtist && onOpenChat != null) {
            Spacer(Modifier.height(8.dp))
            TextButton(onClick = { onOpenChat(bundle.nickname) }) {
                Icon(Icons.Filled.Email, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                CpText(s.account.sendMessage)
            }
        }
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
