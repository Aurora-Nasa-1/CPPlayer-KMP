package cp.player.app.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cp.player.app.AppModel
import cp.player.app.i18n.CpStrings
import cp.player.app.i18n.cpStrings
import cp.player.app.i18n.searchLabels
import cp.player.app.platform.shareText
import cp.player.app.presentation.navigation.AppNavigator
import cp.player.app.presentation.navigation.AppRoute
import cp.player.app.repository.HotSearch
import cp.player.app.repository.SearchType
import cp.player.app.ui.anim.CoverFlight
import cp.player.app.ui.component.AddToPlaylistSheet
import cp.player.app.ui.component.AiSearchFollowUpBar
import cp.player.app.ui.component.AlbumItem
import cp.player.app.ui.component.AlbumMenuActions
import cp.player.app.ui.component.AlbumOptionsSheet
import cp.player.app.ui.component.ArtistItem
import cp.player.app.ui.component.ArtistMenuActions
import cp.player.app.ui.component.ArtistOptionsSheet
import cp.player.app.ui.component.ContentState
import cp.player.app.ui.component.CpCardRowSkeleton
import cp.player.app.ui.component.CpConfirmHost
import cp.player.app.ui.component.CpConfirmState
import cp.player.app.ui.component.CpSectionHeaderSkeleton
import cp.player.app.ui.component.CpSkeletonCaption
import cp.player.app.ui.component.CpSongRowSkeleton
import cp.player.app.ui.component.CpSpacing
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.LazyScrollColumn
import cp.player.app.ui.component.LocalContentLayout
import cp.player.app.ui.component.PlaylistItem
import cp.player.app.ui.component.PlaylistMenuActions
import cp.player.app.ui.component.PlaylistOptionsSheet
import cp.player.app.ui.component.SectionHeader
import cp.player.app.ui.component.SmartLazyListHandle
import cp.player.app.ui.component.SongDetailInfoDialog
import cp.player.app.ui.component.SongItem
import cp.player.app.ui.component.SongMenuActions
import cp.player.app.ui.component.SongOptionsSheet
import cp.player.app.ui.component.StateSurface
import cp.player.app.ui.component.albumShareText
import cp.player.app.ui.component.artistShareText
import cp.player.app.ui.component.formatAiHitSemanticBadge
import cp.player.app.ui.component.formatAiHitSupportingText
import cp.player.app.ui.component.formatAiIntentSummary
import cp.player.app.ui.component.legacySegmentShape
import cp.player.app.ui.component.playlistShareText
import cp.player.app.ui.component.smartScrollHighlight
import cp.player.app.ui.component.songShareText
import cp.player.app.ui.component.toTrackSummary
import cp.player.app.ui.component.uniqueLazyKeys
import cp.player.app.ui.model.HomeScreenModel
import cp.player.app.ui.model.SearchScreenModel
import cp.player.app.ui.model.SearchUiState
import cp.player.app.ui.theme.CpShapes
import cp.player.app.ui.theme.CpText as Type
import cp.player.app.ui.theme.LocalSmoothCornersEnabled
import cp.player.app.ui.theme.cpCardSurface
import cp.player.app.ui.util.UiEvents
import cp.player.core.BackendResult
import cp.player.core.media.MediaType
import cp.player.core.music.AlbumSummary
import cp.player.core.music.ArtistSummary
import cp.player.core.music.PlaylistSummary
import cp.player.core.music.TrackSummary
import cp.player.core.music.isRemote
import cp.player.core.util.PlatformDispatchers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 最近搜索默认展示的条数；超出的部分折叠进 `+N` 卡片。 */
private const val HistoryPreviewCount = 9

/** 搜索页页面级底部弹层与二次确认的目标状态容器。 */
internal class SearchSheetState {
    var selectedTrack by mutableStateOf<TrackSummary?>(null)
    var showInfoTarget by mutableStateOf<TrackSummary?>(null)
    var addToPlaylistTrack by mutableStateOf<TrackSummary?>(null)
    var playlistTarget by mutableStateOf<PlaylistSummary?>(null)
    var albumTarget by mutableStateOf<AlbumSummary?>(null)
    var artistTarget by mutableStateOf<ArtistSummary?>(null)
}

/**
 * 搜索页各区块共用的动作协调器（曲目/专辑/歌手/歌单播放、队列、收藏、下载、分享与弹层跳转）。
 */
internal class SearchActions(
    private val scope: CoroutineScope,
    private val provider: String,
    private val isRemoteSource: Boolean,
    private val hasUserProfile: Boolean,
    private val toMediaId: (String) -> String,
    private val likedIds: Set<String>,
    private val favoriteAlbumIds: Set<String>,
    private val onAlbumFavoriteChanged: (String, Boolean) -> Unit,
    private val userPlaylistIds: Set<String>,
    private val navigator: AppNavigator,
    val strings: CpStrings,
    private val confirm: CpConfirmState,
    private val playlistActions: HomeScreenModel,
    val sheets: SearchSheetState,
) {
    fun isLiked(trackId: String): Boolean = AppModel.isTrackLiked(trackId, likedIds)

    fun isPlaylistOwner(playlist: PlaylistSummary): Boolean =
        hasUserProfile &&
            playlist.resourceId.isNotBlank() &&
            playlist.resourceId in userPlaylistIds &&
            playlistActions.isPlaylistOwner(playlist)

    fun isPlaylistFavorite(playlist: PlaylistSummary): Boolean =
        hasUserProfile &&
            playlist.resourceId.isNotBlank() &&
            playlist.resourceId in userPlaylistIds &&
            !playlistActions.isPlaylistOwner(playlist)

    fun mediaIdOf(trackId: String): String = toMediaId(trackId)

    fun playFromQueue(track: TrackSummary, queueIds: List<String>, index: Int) {
        CoverFlight.play(track.id, track.coverUrl)
        AppModel.playTrackClicked(toMediaId(track.id)) {
            AppModel.playback.playQueue(queueIds, index)
        }
    }

    fun playSingleTrack(track: TrackSummary) {
        CoverFlight.play(track.id, track.coverUrl)
        scope.launch { AppModel.playback.playQueue(listOf(toMediaId(track.id)), startIndex = 0) }
    }

    fun toggleTrackFavorite(track: TrackSummary) {
        scope.launch {
            val target = !isLiked(track.id)
            val mediaId = toMediaId(track.id)
            if (mediaId.startsWith("local://")) AppModel.toggleFavoriteOf(mediaId)
            else AppModel.playback.toggleFavoriteFor(mediaId)
            UiEvents.notify(if (target) "已收藏" else "已取消收藏")
        }
    }

    fun addTrackToQueue(track: TrackSummary) {
        scope.launch { AppModel.playback.addToQueue(toMediaId(track.id)) }
        UiEvents.notify("已加入播放队列")
    }

    fun playTrackNext(track: TrackSummary) {
        scope.launch { AppModel.playback.addNextToQueue(toMediaId(track.id)) }
        UiEvents.notify("将在下一首播放")
    }

    fun playTrackMv(track: TrackSummary): (() -> Unit)? = track.mvId?.takeIf { it > 0 }?.let { mvId ->
        {
            navigator.push(
                AppRoute.VideoPlayer(AppModel.toMvMediaId(mvId, provider, track.id), title = "${track.name} - MV"),
            )
        }
    }

    fun songMenuActions(track: TrackSummary, queueIds: List<String>, index: Int): SongMenuActions = SongMenuActions(
        onPlay = {
            CoverFlight.play(track.id, track.coverUrl)
            scope.launch { AppModel.playback.playQueue(queueIds, index) }
        },
        onPlayMv = playTrackMv(track),
        isFavorite = isLiked(track.id),
        onToggleFavorite = { toggleTrackFavorite(track) },
        onAddToQueue = { addTrackToQueue(track) },
        onPlayNext = { playTrackNext(track) },
        isDownloaded = AppModel.isDownloaded(track.id),
        onDownload = { AppModel.downloadTrack(track) },
        onAddToPlaylist = { sheets.addToPlaylistTrack = track },
        onShare = { shareText(songShareText(track)) },
    )

    private fun enqueueResolved(
        resolveTracks: suspend () -> Pair<List<TrackSummary>, Boolean>,
        emptyMessage: String,
        failedMessage: String,
        onResolved: suspend (List<TrackSummary>) -> Unit,
    ) {
        scope.launch {
            val (tracks, loaded) = resolveTracks()
            if (tracks.isEmpty()) UiEvents.notify(if (loaded) emptyMessage else failedMessage)
            else onResolved(tracks)
        }
    }

    private suspend fun playTrackList(tracks: List<TrackSummary>, fallbackCover: String?, sourceId: String? = null) {
        CoverFlight.play(tracks.first().id, fallbackCover ?: tracks.first().coverUrl)
        AppModel.playback.playQueue(tracks.map { toMediaId(it.id) }, startIndex = 0, sourceId = sourceId)
    }

    private suspend fun addTracksNext(tracks: List<TrackSummary>, toast: String) {
        tracks.asReversed().forEach { AppModel.playback.addNextToQueue(toMediaId(it.id)) }
        UiEvents.notify(toast)
    }

    private suspend fun addTracksToQueue(tracks: List<TrackSummary>, toast: String) {
        tracks.forEach { AppModel.playback.addToQueue(toMediaId(it.id)) }
        UiEvents.notify(toast)
    }

    fun albumMenuActions(album: AlbumSummary): AlbumMenuActions {
        val isAlbumFavorite = album.resourceId in favoriteAlbumIds
        val resolveAlbumTracks: suspend () -> Pair<List<TrackSummary>, Boolean> = {
            if (isRemoteSource) {
                val res = withContext(PlatformDispatchers.IO) {
                    runCatching { AppModel.musicRepository.getAlbumDetail(album.resourceId) }.getOrNull()
                }
                (res as? BackendResult.Success)?.data?.tracks.orEmpty() to (res is BackendResult.Success)
            } else {
                AppModel.localMedia.items().value
                    .filter { it.mediaType == MediaType.AUDIO && it.album == album.name }
                    .map { it.toTrackSummary(strings.downloads.unknownArtist) } to true
            }
        }
        val validArtistId = album.artistId?.takeIf { it > 0L }
        val validArtistResId = album.artistResourceId?.takeIf { it.isNotBlank() && it != "0" } ?: validArtistId?.toString()
        val toggleFavorite: (Boolean) -> Unit = { target ->
            scope.launch {
                val ok = withContext(PlatformDispatchers.IO) {
                    runCatching { AppModel.musicRepository.subscribeAlbum(album.resourceId, target) }.getOrDefault(false)
                }
                if (ok) {
                    onAlbumFavoriteChanged(album.resourceId, target)
                    UiEvents.notify(strings.album.favoriteAlbumDone(target))
                } else {
                    UiEvents.notify(strings.album.favoriteAlbumFailed)
                }
            }
        }
        val emptyMsg = strings.contextMenu.emptyAlbumTracks
        val failMsg = strings.contextMenu.albumLoadFailed
        return AlbumMenuActions(
            isFavorite = isAlbumFavorite,
            onPlay = { enqueueResolved(resolveAlbumTracks, emptyMsg, failMsg) { playTrackList(it, album.coverUrl, album.resourceId) } },
            onPlayNext = { enqueueResolved(resolveAlbumTracks, emptyMsg, failMsg) { addTracksNext(it, strings.contextMenu.albumPlayNext(album.name)) } },
            onAddToQueue = { enqueueResolved(resolveAlbumTracks, emptyMsg, failMsg) { addTracksToQueue(it, strings.contextMenu.albumQueued(album.name)) } },
            onDownload = if (isRemoteSource) {
                {
                    confirm.requestDownloadAll(strings, album.name, album.trackCount) {
                        enqueueResolved(resolveAlbumTracks, emptyMsg, failMsg) { AppModel.downloadTracks(it) }
                    }
                }
            } else null,
            onOpenArtist = if (isRemoteSource && validArtistResId != null) {
                { navigator.push(AppRoute.UserProfile(uid = validArtistId ?: 0L, displayName = album.artistName, resourceId = validArtistResId)) }
            } else null,
            onToggleFavorite = if (isRemoteSource) {
                {
                    when {
                        !hasUserProfile -> UiEvents.notify(strings.album.favoriteAlbumNeedLogin)
                        isAlbumFavorite -> confirm.request(
                            title = strings.album.unfavoriteAlbumAction,
                            message = strings.album.unfavoriteAlbumMessage(album.name),
                            confirmLabel = strings.album.unfavoriteAlbumAction,
                            destructive = false,
                            onConfirm = { toggleFavorite(false) },
                        )
                        else -> toggleFavorite(true)
                    }
                }
            } else null,
            onShare = if (isRemoteSource) ({ shareText(albumShareText(album.resourceId, album.name)) }) else null,
        )
    }

    fun artistMenuActions(artist: ArtistSummary): ArtistMenuActions {
        val resolveArtistTracks: suspend () -> Pair<List<TrackSummary>, Boolean> = {
            if (isRemoteSource) {
                val res = withContext(PlatformDispatchers.IO) {
                    runCatching { AppModel.musicRepository.getArtistTopSongs(artist.resourceId) }.getOrNull()
                }
                (res as? BackendResult.Success)?.data.orEmpty() to (res is BackendResult.Success)
            } else {
                AppModel.localMedia.items().value
                    .filter { it.mediaType == MediaType.AUDIO && it.artist == artist.name }
                    .map { it.toTrackSummary(strings.downloads.unknownArtist) } to true
            }
        }
        val emptyMsg = strings.contextMenu.emptyArtistTopSongs
        val failMsg = strings.contextMenu.artistLoadFailed
        return ArtistMenuActions(
            onPlay = { enqueueResolved(resolveArtistTracks, emptyMsg, failMsg) { playTrackList(it, artist.avatarUrl) } },
            onPlayNext = { enqueueResolved(resolveArtistTracks, emptyMsg, failMsg) { addTracksNext(it, strings.contextMenu.artistPlayNext(artist.name)) } },
            onAddToQueue = { enqueueResolved(resolveArtistTracks, emptyMsg, failMsg) { addTracksToQueue(it, strings.contextMenu.artistQueued(artist.name)) } },
            onDownload = if (isRemoteSource) {
                {
                    enqueueResolved(resolveArtistTracks, emptyMsg, failMsg) { tracks ->
                        confirm.requestDownloadAll(strings, artist.name, tracks.size) { AppModel.downloadTracks(tracks) }
                    }
                }
            } else null,
            onOpenProfile = if (isRemoteSource) ({ navigator.push(AppRoute.UserProfile(artist.id, artist.name, artist.resourceId)) }) else null,
            onShare = if (isRemoteSource) ({ shareText(artistShareText(artist.resourceId, artist.name)) }) else null,
        )
    }

    fun playlistMenuActions(playlist: PlaylistSummary): PlaylistMenuActions = PlaylistMenuActions(
        isOwner = isPlaylistOwner(playlist),
        isFavorite = isPlaylistFavorite(playlist),
        onPlay = {
            playlistActions.playPlaylist(playlist, strings)
            sheets.playlistTarget = null
        },
        onAddToQueue = {
            playlistActions.queuePlaylist(playlist, strings)
            sheets.playlistTarget = null
        },
        onDownload = {
            confirm.requestDownloadAll(strings, playlist.name, playlist.trackCount) {
                playlistActions.downloadPlaylist(playlist, strings)
            }
            sheets.playlistTarget = null
        },
        onShare = { shareText(playlistShareText(playlist.resourceId, playlist.name)) },
    )

    fun openAlbum(album: AlbumSummary) = navigator.push(AppRoute.AlbumDetail(album.id, album))

    fun openPlaylist(playlist: PlaylistSummary) = navigator.push(AppRoute.PlaylistDetail(playlist))

    fun openArtist(artist: ArtistSummary) = navigator.push(AppRoute.UserProfile(artist.id, artist.name, artist.resourceId))

    fun requestClearHistory(count: Int, onConfirm: () -> Unit) {
        confirm.request(
            title = strings.searchLabels.clearHistory,
            message = strings.searchLabels.confirmClear(count),
            confirmLabel = strings.playlistImport.clear,
            onConfirm = onConfirm,
        )
    }
}

/** 历史、风格、热搜标题各占一个列表项，保证恢复时能正确定位。 */
internal fun searchDiscoveryHeaderCount(history: Boolean, hot: Boolean): Int =
    (if (history) 1 else 0) + 1 + (if (hot) 1 else 0)

internal fun LazyListScope.searchDiscoveryItems(
    history: List<String>,
    hotSearches: List<HotSearch>,
    historyExpanded: Boolean,
    compactGenre: Boolean,
    onSelectKeyword: (String) -> Unit,
    onHistoryExpandedChange: (Boolean) -> Unit,
    onRequestClearHistory: () -> Unit,
) {
    if (history.isNotEmpty()) {
        item(key = "history") {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                DiscoveryHeading(cpStrings().searchLabels.recent, onClear = onRequestClearHistory)
                SearchHistoryFlow(
                    history = history,
                    expanded = historyExpanded,
                    onSearch = onSelectKeyword,
                    onExpand = { onHistoryExpandedChange(true) },
                    onCollapse = { onHistoryExpandedChange(false) },
                )
            }
        }
    }
    item(key = "genres") {
        val gap = LocalContentLayout.current?.sectionGap ?: if (compactGenre) 20.dp else 24.dp
        Column(
            Modifier.fillMaxWidth().padding(top = if (history.isNotEmpty()) gap else 4.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            DiscoveryHeading(cpStrings().searchLabels.genres)
            HomeGenreExploreCards(onSelectGenre = onSelectKeyword, compact = compactGenre)
        }
    }
    if (hotSearches.isNotEmpty()) {
        item(key = "trending-title") {
            DiscoveryHeading(
                title = cpStrings().searchLabels.trending,
                modifier = Modifier.padding(top = LocalContentLayout.current?.sectionGap ?: 20.dp, bottom = 10.dp),
            )
        }
        itemsIndexed(hotSearches, key = { index, hot -> "hot:$index:${hot.keyword}" }) { index, hot ->
            val colors = MaterialTheme.colorScheme
            val first = index < 3
            Surface(
                onClick = { onSelectKeyword(hot.keyword) },
                modifier = Modifier.fillMaxWidth(),
                shape = legacySegmentShape(index, hotSearches.size, smooth = LocalSmoothCornersEnabled.current),
                color = cpCardSurface(),
            ) {
                Row(
                    modifier = Modifier.heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        shape = if (first) MaterialTheme.shapes.medium else CpShapes.full,
                        color = if (first) colors.primaryContainer else colors.surfaceContainer,
                        contentColor = if (first) colors.onPrimaryContainer else colors.onSurfaceVariant,
                    ) {
                        Box(
                            Modifier.widthIn(min = 36.dp).heightIn(min = 36.dp).padding(4.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            CpText((index + 1).toString(), style = Type.titleSmallEmphasized)
                        }
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        CpText(hot.keyword, style = Type.titleMediumEmphasized, color = colors.onSurface, maxLines = 2)
                        if (hot.description.isNotBlank()) {
                            CpText(
                                hot.description,
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.onSurfaceVariant,
                                maxLines = 2,
                            )
                        }
                    }
                    Icon(Icons.AutoMirrored.Filled.TrendingUp, null, tint = colors.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun DiscoveryHeading(title: String, modifier: Modifier = Modifier, onClear: (() -> Unit)? = null) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        CpText(
            title,
            modifier = Modifier.weight(1f),
            style = Type.titleLargeEmphasized,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
        )
        if (onClear != null) TextButton(onClick = onClear) { CpText(cpStrings().playlistImport.clear) }
    }
}

@Composable
internal fun SearchQueryAction(query: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.largeIncreased,
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(Icons.Filled.Search, contentDescription = null)
            CpText(cpStrings().searchLabels.searchFor(query), style = Type.titleMediumEmphasized, maxLines = 2)
        }
    }
}

@Composable
private fun SearchStatus(content: @Composable () -> Unit) {
    StateSurface(
        Modifier.widthIn(max = CpSpacing.formMaxWidth)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = LocalContentLayout.current?.sidePadding ?: CpSpacing.pageHorizontal, vertical = 8.dp),
        content = content,
    )
}

@Composable
private fun SearchSkeletonColumn(content: LazyListScope.() -> Unit) {
    LazyScrollColumn(
        Modifier.widthIn(max = SearchPageMaxWidth).fillMaxSize(),
        contentPadding = PaddingValues(
            start = LocalContentLayout.current?.sidePadding ?: CpSpacing.pageHorizontal,
            end = LocalContentLayout.current?.sidePadding ?: CpSpacing.pageHorizontal,
            top = CpSpacing.listRowGap,
            bottom = CpSpacing.formBottomInset,
        ),
        verticalArrangement = Arrangement.spacedBy(CpSpacing.listRowGap),
        content = content,
    )
}

@Composable
private fun SearchErrorSurface(title: String, message: String?, onRetry: () -> Unit) {
    SearchStatus {
        ContentState(title = title, message = message, error = true, actionLabel = cpStrings().library.retry, onAction = onRetry)
    }
}

/** AI 语义搜索模式的内容区（骨架、错误、引导、追问栏与命中曲目列表）。 */
@Composable
internal fun SearchAiContent(
    state: SearchUiState,
    model: SearchScreenModel,
    actions: SearchActions,
    onClearFocus: () -> Unit,
) {
    val labels = actions.strings.searchLabels
    val ai = actions.strings.ai
    val aiResult = state.aiResult
    when {
        state.aiSearching && aiResult == null -> SearchSkeletonColumn {
            val caption = state.aiProgress?.let { p ->
                "${labels.deep} (${p.step}/${p.maxSteps}) · ${p.message}"
            } ?: if (state.aiDeepMode) "${labels.deep}…" else ai.aiSearching
            item { CpSkeletonCaption(caption) }
            item { CpSongRowSkeleton(rows = 8) }
        }
        state.aiError != null && aiResult == null -> SearchErrorSurface(
            title = ai.aiSearchError,
            message = state.aiError,
            onRetry = { model.retryAiSearch() },
        )
        aiResult == null -> SearchStatus {
            val trimmedAiQuery = state.query.trim()
            if (trimmedAiQuery.isNotEmpty()) {
                ContentState(
                    title = ai.aiSearchModeAi,
                    message = actions.strings.ai.aiSearchReadyNote(trimmedAiQuery),
                    actionLabel = actions.strings.ai.aiSearchAction,
                    onAction = {
                        onClearFocus()
                        model.searchAi(trimmedAiQuery)
                    },
                )
            } else {
                ContentState(
                    title = ai.aiSearchModeAi,
                    message = ai.aiSearchEmptyNote,
                )
            }
        }
        else -> {
            val queueIds = aiResult.hits.map { actions.mediaIdOf(it.track.id) }
            LazyScrollColumn(
                Modifier.widthIn(max = SearchPageMaxWidth).fillMaxSize(),
                contentPadding = PaddingValues(
                    start = LocalContentLayout.current?.sidePadding ?: CpSpacing.pageHorizontal,
                    end = LocalContentLayout.current?.sidePadding ?: CpSpacing.pageHorizontal,
                    top = CpSpacing.listRowGap,
                    bottom = 32.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(CpSpacing.listRowGap),
            ) {
                item {
                    AiSearchFollowUpBar(
                        turns = state.aiTurns,
                        isSearching = state.aiSearching,
                        onSubmitFollowUp = { model.followUpAi(it) },
                        onResetFollowUp = { model.resetAiFollowUps() },
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                if (aiResult.hits.isEmpty()) {
                    item {
                        StateSurface(Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
                            ContentState(title = ai.aiSearchNoResults, message = labels.refine)
                        }
                    }
                } else {
                    item {
                        val intentSummary = formatAiIntentSummary(aiResult.intent, actions.strings.ai)
                        Column {
                            SectionHeader(
                                title = if (aiResult.usedAgent) labels.deep else ai.aiSearchModeAi,
                                supportingText = buildString {
                                    append(labels.count(aiResult.hits.size))
                                    if (aiResult.usedAgent && !aiResult.agentProtocol.isNullOrBlank()) {
                                        append(" · ${aiResult.agentProtocol}")
                                    }
                                    if (aiResult.usedEmbedding) append(" · ").append(labels.semantic)
                                    if (aiResult.usedLlm && !aiResult.usedAgent) append(" · ").append(labels.intent)
                                    if (aiResult.fromCache) append(" · ").append(labels.cached)
                                },
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 12.dp),
                            )
                            if (!aiResult.agentSummary.isNullOrBlank()) {
                                CpText(
                                    text = aiResult.agentSummary,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                )
                            }
                            if (aiResult.agentToolsUsed.isNotEmpty()) {
                                CpText(
                                    text = "${labels.tools} · ${aiResult.agentToolsUsed.joinToString(" · ")}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.outline,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                )
                            }
                            if (intentSummary.isNotBlank()) {
                                CpText(
                                    text = intentSummary,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }
                    val aiHitKeys = uniqueLazyKeys(aiResult.hits) { hit ->
                        hit.track.originalMediaId?.takeIf { it.isNotBlank() } ?: hit.track.id
                    }
                    itemsIndexed(
                        aiResult.hits,
                        key = { index, _ -> aiHitKeys[index] },
                    ) { index, hit ->
                        val track = hit.track
                        SongItem(
                            track = track,
                            index = index,
                            total = aiResult.hits.size,
                            supportingText = formatAiHitSupportingText(hit, actions.strings.ai),
                            supportingBadge = formatAiHitSemanticBadge(hit, actions.strings.ai),
                            modifier = Modifier.animateItem(),
                            onClick = { actions.playFromQueue(track, queueIds, index) },
                            onOptionsClick = { actions.sheets.selectedTrack = track },
                            actions = actions.songMenuActions(track, queueIds, index),
                        )
                    }
                }
            }
        }
    }
}

/** 关键词搜索模式的内容区（类型化骨架、错误、发现页与歌曲/专辑/歌单/歌手结果列表）。 */
@Composable
internal fun SearchKeywordContent(
    state: SearchUiState,
    model: SearchScreenModel,
    isRemoteSource: Boolean,
    compactGenre: Boolean,
    historyExpanded: Boolean,
    onHistoryExpandedChange: (Boolean) -> Unit,
    historySmartScroll: SmartLazyListHandle,
    resultSmartScroll: SmartLazyListHandle,
    resultItemKeys: List<String>,
    actions: SearchActions,
) {
    when {
        // 骨架按当前搜索类型摆：歌曲是行骨架、专辑/歌单是封面栅格、歌手是圆头像行。
        state.loading -> SearchSkeletonColumn {
            item { CpSkeletonCaption(actions.strings.searchLabels.searching) }
            item {
                CpSectionHeaderSkeleton(
                    titleWidth = 96.dp,
                    subtitleWidth = 44.dp,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 12.dp),
                )
            }
            item {
                when (state.searchType) {
                    // 歌曲 / 专辑 / 歌手同属 `LegacyListItem` 分段行（52dp 封面/头像）；歌单保持独立大卡片（60dp 封面）。
                    SearchType.SONG -> CpSongRowSkeleton(rows = 8)
                    SearchType.ALBUM -> CpCardRowSkeleton(rows = 6, thumbSize = 52.dp, segmented = true)
                    SearchType.ARTIST -> CpCardRowSkeleton(rows = 6, thumbSize = 52.dp, circular = true, segmented = true)
                    else -> CpCardRowSkeleton(rows = 6, thumbSize = 60.dp)
                }
            }
        }
        state.error != null -> SearchErrorSurface(
            title = actions.strings.searchLabels.failed,
            message = state.error,
            onRetry = { model.search() },
        )
        state.result == null -> {
            // 不走 cpScrollViewport 的 28dp 顶部圆角：搜索框已在列表上方占位，圆角裁剪会切出「内容装进卡片」的边界。
            LazyScrollColumn(
                Modifier.widthIn(max = SearchPageMaxWidth).fillMaxSize(),
                state = historySmartScroll.listState,
                contentPadding = PaddingValues(
                    start = LocalContentLayout.current?.sidePadding ?: CpSpacing.pageHorizontal,
                    end = LocalContentLayout.current?.sidePadding ?: CpSpacing.pageHorizontal,
                    top = CpSpacing.listRowGap,
                    bottom = CpSpacing.formBottomInset,
                ),
                verticalArrangement = Arrangement.spacedBy(CpSpacing.listRowGap),
            ) {
                if (state.query.isBlank()) {
                    searchDiscoveryItems(
                        history = state.searchHistory,
                        hotSearches = state.hotSearches,
                        historyExpanded = historyExpanded,
                        compactGenre = compactGenre,
                        onSelectKeyword = { model.search(it) },
                        onHistoryExpandedChange = onHistoryExpandedChange,
                        onRequestClearHistory = { actions.requestClearHistory(state.searchHistory.size, model::clearHistory) },
                    )
                } else {
                    item(key = "submit") {
                        SearchQueryAction(state.query.trim(), onClick = { model.search() })
                    }
                }
            }
        }
        else -> {
            val result = state.result!!
            val count = when (state.searchType) {
                SearchType.SONG -> result.songs.size
                SearchType.ALBUM -> result.albums.size
                SearchType.PLAYLIST -> result.playlists.size
                else -> result.artists.size
            }
            if (count == 0) {
                SearchStatus {
                    ContentState(
                        title = actions.strings.searchLabels.empty,
                        message = actions.strings.searchLabels.retryHint,
                    )
                }
            } else {
                val songQueueIds = if (state.searchType == SearchType.SONG) result.songs.map { actions.mediaIdOf(it.id) } else emptyList()
                LazyScrollColumn(
                    // `widthIn` 必须写在 `fillMaxSize` 之前；否则结果列表会比上方搜索框宽出一圈。
                    Modifier.widthIn(max = SearchPageMaxWidth).fillMaxSize(),
                    state = resultSmartScroll.listState,
                    contentPadding = PaddingValues(
                        start = LocalContentLayout.current?.sidePadding ?: CpSpacing.pageHorizontal,
                        end = LocalContentLayout.current?.sidePadding ?: CpSpacing.pageHorizontal,
                        bottom = 32.dp,
                    ),
                    // 歌单卡片比歌曲裸行多一层边界，行距用 4dp；歌曲 / 专辑 / 歌手结果保持全应用统一的 2dp。
                    verticalArrangement = Arrangement.spacedBy(
                        if (state.searchType == SearchType.PLAYLIST) CpSpacing.playlistRowGap else CpSpacing.listRowGap,
                    ),
                ) {
                    item {
                        SectionHeader(
                            title = if (!isRemoteSource) actions.strings.searchLabels.localResults else actions.strings.searchLabels.results,
                            supportingText = actions.strings.searchLabels.count(count),
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 12.dp),
                        )
                    }
                    when (state.searchType) {
                        SearchType.SONG -> {
                            itemsIndexed(result.songs, key = { index, _ -> resultItemKeys[index] }) { index, track ->
                                val songKey = resultItemKeys[index]
                                SongItem(
                                    track = track,
                                    index = index,
                                    total = result.songs.size,
                                    // 重新搜索时结果整体换一批：没有 animateItem 的话每一行都是原地闪现。
                                    modifier = Modifier.animateItem().smartScrollHighlight(resultSmartScroll.highlightedItemKey == songKey),
                                    onClick = {
                                        resultSmartScroll.markOpenedPlayer(songKey)
                                        actions.playFromQueue(track, songQueueIds, index)
                                    },
                                    onOptionsClick = { actions.sheets.selectedTrack = track },
                                    // 桌面端右键菜单：动作集合与 SongOptionsSheet 对齐
                                    actions = actions.songMenuActions(track, songQueueIds, index),
                                )
                            }
                        }
                        SearchType.ALBUM -> {
                            itemsIndexed(result.albums, key = { index, _ -> resultItemKeys[index] }) { index, album ->
                                val albumKey = resultItemKeys[index]
                                AlbumItem(
                                    album = album,
                                    index = index,
                                    total = result.albums.size,
                                    modifier = Modifier.animateItem().smartScrollHighlight(resultSmartScroll.highlightedItemKey == albumKey),
                                    onClick = {
                                        resultSmartScroll.markNavigateForward(albumKey)
                                        actions.openAlbum(album)
                                    },
                                    onOptionsClick = { actions.sheets.albumTarget = album },
                                    actions = actions.albumMenuActions(album),
                                )
                            }
                        }
                        SearchType.PLAYLIST -> {
                            itemsIndexed(result.playlists, key = { index, _ -> resultItemKeys[index] }) { index, playlist ->
                                val playlistKey = resultItemKeys[index]
                                val isOwner = actions.isPlaylistOwner(playlist)
                                val isFavorite = actions.isPlaylistFavorite(playlist)
                                PlaylistItem(
                                    playlist = playlist,
                                    isOwner = isOwner,
                                    isFavorite = isFavorite,
                                    modifier = Modifier.smartScrollHighlight(resultSmartScroll.highlightedItemKey == playlistKey),
                                    onClick = {
                                        resultSmartScroll.markNavigateForward(playlistKey)
                                        actions.openPlaylist(playlist)
                                    },
                                    // 搜索结果可能包含自建、已收藏和未收藏的公开歌单；按账号歌单集实时判定，避免全部显示「已收藏歌单」。
                                    onOptionsClick = { actions.sheets.playlistTarget = playlist },
                                    menuActions = if (playlist.isRemote) actions.playlistMenuActions(playlist) else null,
                                )
                            }
                        }
                        SearchType.ARTIST -> {
                            itemsIndexed(result.artists, key = { index, _ -> resultItemKeys[index] }) { index, artist ->
                                val artistKey = resultItemKeys[index]
                                ArtistItem(
                                    artist = artist,
                                    index = index,
                                    total = result.artists.size,
                                    subtitle = actions.strings.playlistSheet.artistFallback,
                                    modifier = Modifier.animateItem().smartScrollHighlight(resultSmartScroll.highlightedItemKey == artistKey),
                                    onClick = {
                                        resultSmartScroll.markNavigateForward(artistKey)
                                        actions.openArtist(artist)
                                    },
                                    onOptionsClick = { actions.sheets.artistTarget = artist },
                                    actions = actions.artistMenuActions(artist),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 搜索页挂载的全部页面级底部弹层与二次确认宿主（曲目/歌单/专辑/歌手更多菜单、歌曲信息、加入歌单）。 */
@Composable
internal fun SearchModalSheets(
    sheets: SearchSheetState,
    confirm: CpConfirmState,
    actions: SearchActions,
) {
    sheets.selectedTrack?.let { track ->
        SongOptionsSheet(
            songName = track.name,
            artistName = track.artist,
            coverUrl = track.coverUrl,
            trackInfo = track,
            isFavorite = actions.isLiked(track.id),
            isDownloaded = AppModel.isDownloaded(track.id),
            onDismiss = { sheets.selectedTrack = null },
            onPlay = { actions.playSingleTrack(track) },
            onToggleFavorite = { actions.toggleTrackFavorite(track) },
            onAddToQueue = { actions.addTrackToQueue(track) },
            onPlayNext = { actions.playTrackNext(track) },
            onAddToPlaylist = { sheets.addToPlaylistTrack = track },
            onDownload = { AppModel.downloadTrack(track) },
            onShowInfo = { sheets.showInfoTarget = track },
            onPlayMv = actions.playTrackMv(track),
        )
    }

    sheets.showInfoTarget?.let { track ->
        SongDetailInfoDialog(track = track, onDismiss = { sheets.showInfoTarget = null })
    }

    sheets.addToPlaylistTrack?.let { track ->
        AddToPlaylistSheet(trackId = track.id, onDismiss = { sheets.addToPlaylistTrack = null })
    }

    // 歌单「更多」：桌面端由 PlaylistItem 内部锚定菜单处理，这里只负责非桌面（触屏 / 宽屏平板）的底部弹层。
    sheets.playlistTarget?.let { playlist ->
        val menuActions = actions.playlistMenuActions(playlist)
        PlaylistOptionsSheet(
            playlistName = playlist.name,
            isOwner = menuActions.isOwner,
            isFavorite = menuActions.isFavorite,
            onDismiss = { sheets.playlistTarget = null },
            onPlay = { menuActions.onPlay?.invoke() },
            onAddToQueue = { menuActions.onAddToQueue?.invoke() },
            onDownload = menuActions.onDownload,
            onShare = menuActions.onShare,
            coverUrl = playlist.coverUrl,
        )
    }

    sheets.albumTarget?.let { album ->
        AlbumOptionsSheet(
            album = album,
            onDismiss = { sheets.albumTarget = null },
            actions = actions.albumMenuActions(album),
        )
    }

    sheets.artistTarget?.let { artist ->
        ArtistOptionsSheet(
            artist = artist,
            subtitle = actions.strings.playlistSheet.artistFallback,
            onDismiss = { sheets.artistTarget = null },
            actions = actions.artistMenuActions(artist),
        )
    }

    CpConfirmHost(confirm)
}

/**
 * 最近搜索的流式卡片布局。
 *
 * 默认只铺 [HistoryPreviewCount] 条，剩余记录收进 `+N` 卡片；展开后显示全部并给出
 * 「收起」。独立成 internal composable 是为了让离屏版式探针能直接渲染真实布局，
 * 而不是在测试里复制一份宽度规则。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SearchHistoryFlow(
    history: List<String>,
    expanded: Boolean,
    onSearch: (String) -> Unit,
    onExpand: () -> Unit,
    onCollapse: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shown = if (expanded) history else history.take(HistoryPreviewCount)
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        shown.forEach { keyword -> SearchHistoryCard(keyword = keyword, onClick = { onSearch(keyword) }) }
        if (!expanded && history.size > HistoryPreviewCount) {
            SearchHistoryMoreCard(label = "+${history.size - HistoryPreviewCount}", onClick = onExpand)
        }
        if (expanded && history.size > HistoryPreviewCount) {
            SearchHistoryMoreCard(label = cpStrings().searchLabels.collapse, onClick = onCollapse)
        }
    }
}

/**
 * 一条最近搜索。短词用胶囊、长词用更大的圆角卡 —— 形状本身携带「这条有多长」，
 * 比一排等宽行更容易扫读。宽度上限 208dp，长关键词只截断显示，不撑破 FlowRow。
 */
@Composable
private fun SearchHistoryCard(keyword: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = Modifier.widthIn(max = 300.dp),
        shape = CpShapes.full,
        color = cpCardSurface(),
    ) {
        Row(
            modifier = Modifier.heightIn(min = CpSpacing.touchTarget).padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Filled.History,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
            CpText(keyword, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        }
    }
}

@Composable
private fun SearchHistoryMoreCard(label: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = CpShapes.full,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    ) {
        Box(
            Modifier.heightIn(min = CpSpacing.touchTarget).padding(horizontal = 16.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            CpText(label, style = Type.labelLargeEmphasized)
        }
    }
}
