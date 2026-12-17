package cp.player.app.ui.screen

import cp.player.app.ui.component.CpText
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.dp
import cp.player.app.ui.navigation.pageModel
import cp.player.app.ui.navigation.RoutePage
import cp.player.app.AppModel
import cp.player.app.i18n.cpStrings
import cp.player.app.platform.shareText
import cp.player.app.presentation.navigation.AppRoute
import cp.player.app.ui.anim.CoverFlight
import cp.player.app.ui.component.AddToLocalPlaylistDialog
import cp.player.app.ui.component.AddToPlaylistSheet
import cp.player.app.ui.component.AiSearchFollowUpBar
import cp.player.app.ui.component.ContentState
import cp.player.app.ui.component.CpConfirmHost
import cp.player.app.ui.component.CpRouteScaffold
import cp.player.app.ui.component.CpSearchField
import cp.player.app.ui.component.CpSpacing
import cp.player.app.ui.component.LazyScrollColumn
import cp.player.app.ui.component.PlaylistItem
import cp.player.app.ui.component.rememberSmartLazyListState
import cp.player.app.ui.component.PlaylistMenuActions
import cp.player.app.ui.component.PlaylistOptionsSheet
import cp.player.app.ui.component.RenamePlaylistDialog
import cp.player.app.ui.component.SectionHeader
import cp.player.app.ui.component.SongDetailInfoDialog
import cp.player.app.ui.component.SongItem
import cp.player.app.ui.component.rememberTrackMenuActions
import cp.player.app.ui.component.SongOptionsSheet
import cp.player.app.ui.component.songShareText
import cp.player.app.ui.component.StateSurface
import cp.player.app.ui.component.playlistShareText
import cp.player.app.ui.component.rememberConfirmState
import cp.player.app.ui.model.DownloadsScreenModel
import cp.player.app.ui.model.LibraryScreenModel
import cp.player.app.ui.model.LibrarySearchScreenModel
import cp.player.app.ui.model.LibraryTrackHit
import cp.player.app.ui.navigation.LocalAppNavigator
import cp.player.app.ui.util.UiEvents
import cp.player.core.media.LocalMediaItem
import cp.player.core.music.PlaylistSummary
import cp.player.core.music.TrackSummary
import cp.player.core.music.isRemote
import cp.player.app.ui.component.CpToggleChip
import cp.player.core.music.StyleTag
import kotlinx.coroutines.launch

/**
 * 曲库检索页：在「我的」范围内找东西（歌单、歌单内歌曲 + 本地音乐）。
 *
 * 与 [SearchScreen] 的分工：那一页搜**在线曲库**（歌曲 / 专辑 / 歌手 / 歌单），
 * 这一页只搜**已经属于我的东西** —— 我的歌单、歌单里的歌曲、已下载 / 导入的本地歌曲。
 * 两者刻意分开：把本地条目混进在线搜索结果会让「搜索结果为空」变得不可信，
 * 而用户找自己歌单时又不想先等一次网络请求。
 *
 * 底部留一个「在在线音乐中搜索」的跳板：本地找不到时一键转在线搜索。
 */
class LibrarySearchScreen(private val initialQuery: String = "") : RoutePage {
    @Composable
    override fun Content() {
        val library = pageModel { LibraryScreenModel() }
        val downloads = pageModel { DownloadsScreenModel() }
        val search = pageModel { LibrarySearchScreenModel() }
        LibrarySearchContent(library, downloads, search, initialQuery)
    }
}

@Composable
private fun LibrarySearchContent(
    library: LibraryScreenModel,
    downloads: DownloadsScreenModel,
    search: LibrarySearchScreenModel,
    initialQuery: String,
) {
    val s = cpStrings()
    val navigator = LocalAppNavigator.current
    val scope = rememberCoroutineScope()
    val libraryState by library.state.collectAsState()
    val downloadsState by downloads.state.collectAsState()
    val searchState by search.state.collectAsState()
    var query by remember { mutableStateOf(initialQuery) }
    var aiMode by remember { mutableStateOf(false) }
    var selectedPlaylist by remember { mutableStateOf<PlaylistSummary?>(null) }
    var renameTarget by remember { mutableStateOf<PlaylistSummary?>(null) }
    var deleteTargetSong by remember { mutableStateOf<LocalMediaItem?>(null) }
    var removeTargetSong by remember { mutableStateOf<LocalMediaItem?>(null) }
    var addToCloudPlaylistTrack by remember { mutableStateOf<TrackSummary?>(null) }
    var addToLocalPlaylistPath by remember { mutableStateOf<String?>(null) }
    var showInfoTrack by remember { mutableStateOf<TrackSummary?>(null) }
    var optionsTargetSong by remember { mutableStateOf<LocalMediaItem?>(null) }
    val likedIds by AppModel.playback.likedIds.collectAsState()
    val playbackState by AppModel.playback.state.collectAsState()
    val currentPlayingTrackId = playbackState.currentTrack?.id
    val toggleCloudFav: (String) -> Unit = remember(likedIds) {
        { cloudId: String ->
            scope.launch {
                val cloudFavId = runCatching {
                    cp.player.core.music.CPMediaId.parse(cloudId).resourceId
                }.getOrDefault(cloudId)
                val target = cloudFavId !in likedIds
                AppModel.playback.toggleFavoriteFor(cloudId)
                UiEvents.notify(s.downloads.favoriteCloudDone(target))
            }
        }
    }
    val toggleLocalFav: (String) -> Unit = {
        val now = AppModel.localMedia.favorites.toggle(it)
        UiEvents.notify(if (now) s.downloads.addedToFavorites else s.downloads.removedFromFavorites)
    }
    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val confirm = rememberConfirmState()

    LaunchedEffect(Unit) {
        // 桌面端从「曲库」标题行的放大镜进来时直接可打字；安卓同样受益。
        runCatching { focusRequester.requestFocus() }
        search.loadStyleTags()
    }

    val keyword = query.trim()
    val selectedTag = searchState.selectedTag
    LaunchedEffect(keyword, libraryState.playlists, aiMode) {
        if (aiMode) search.search("", libraryState.playlists)
        else search.search(keyword, libraryState.playlists)
    }
    LaunchedEffect(keyword, aiMode) {
        when {
            !aiMode || keyword.isEmpty() -> search.clearAiSearch()
            keyword != searchState.aiSubmittedQuery -> search.clearAiSearch()
        }
    }
    val playlists = remember(libraryState.playlists, keyword) {
        if (keyword.isEmpty()) emptyList()
        else libraryState.playlists.filter { playlist ->
            playlist.name.contains(keyword, ignoreCase = true) ||
                playlist.creatorName?.contains(keyword, ignoreCase = true) == true
        }
    }
    val tagChips = remember(searchState.styleTags, keyword, selectedTag) {
        if (keyword.isEmpty()) {
            val topLevel = searchState.styleTags.filter { it.parentId.isNullOrBlank() }
            val children = selectedTag?.let { selected ->
                searchState.styleTags.filter { it.parentId == selected.id }
            }.orEmpty()
            (topLevel + children).distinctBy { it.id }.take(48)
        } else {
            searchState.styleTags.filter { tag ->
                tag.name.contains(keyword, ignoreCase = true) ||
                    tag.englishName?.contains(keyword, ignoreCase = true) == true
            }.take(16)
        }
    }
    val localTracks = remember(downloadsState.localAudioItems, keyword, selectedTag) {
        val tagTerms = selectedTag?.let { listOfNotNull(it.name, it.englishName) }
            .orEmpty()
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() }
        downloadsState.localAudioItems.filter { item ->
            val matchesKeyword = keyword.isNotEmpty() && (
                item.title.contains(keyword, ignoreCase = true) ||
                    item.artist?.contains(keyword, ignoreCase = true) == true ||
                    item.album?.contains(keyword, ignoreCase = true) == true
                )
            val genre = item.metadata?.genre?.trim()?.lowercase().orEmpty()
            val matchesTag = selectedTag != null && genre.isNotEmpty() &&
                tagTerms.any { term -> genre.contains(term) || term.contains(genre) }
            matchesKeyword || matchesTag
        }.take(MAX_LOCAL_RESULTS)
    }

    CpRouteScaffold(
        title = s.library.searchLibrary,
        onBack = { navigator.pop() },
    ) { modifier ->
        Column(modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            CpSearchField(
                query = query,
                onQueryChange = { query = it },
                onSubmit = {
                    focusManager.clearFocus()
                    if (aiMode && keyword.isNotEmpty()) {
                        search.searchAi(keyword, libraryState.playlists, searchState.aiIncludeOnline)
                    }
                },
                modifier = Modifier
                    .widthIn(max = CpSpacing.pageMaxWidth)
                    .fillMaxWidth()
                    .padding(horizontal = CpSpacing.pageHorizontal, vertical = 12.dp),
                placeholder = if (aiMode) s.ai.aiSearchHint else s.library.searchLibraryHint,
                focusRequester = focusRequester,
                showSubmitButton = aiMode,
                submitContentDescription = s.ai.aiSearchAction,
            )

            Row(
                modifier = Modifier
                    .widthIn(max = CpSpacing.pageMaxWidth)
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = CpSpacing.pageHorizontal),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CpToggleChip(
                    checked = !aiMode,
                    onCheckedChange = { checked -> if (checked) aiMode = false },
                    label = s.ai.aiSearchModeKeyword,
                )
                CpToggleChip(
                    checked = aiMode,
                    onCheckedChange = { checked -> if (checked) aiMode = true },
                    label = s.ai.aiSearchModeAi,
                )
                if (aiMode) {
                    CpToggleChip(
                        checked = searchState.aiIncludeOnline,
                        onCheckedChange = { includeOnline ->
                            if (aiMode && keyword.isNotEmpty() && keyword == searchState.aiSubmittedQuery) {
                                search.updateAiIncludeOnline(includeOnline, libraryState.playlists)
                            } else {
                                search.setAiIncludeOnline(includeOnline)
                            }
                        },
                        label = s.ai.aiSearchIncludeOnline,
                    )
                }
            }

            if (!aiMode &&
                (searchState.styleTagsLoading || searchState.styleTags.isNotEmpty() || searchState.styleTagsError != null)
            ) {
                Row(
                    modifier = Modifier
                        .widthIn(max = CpSpacing.pageMaxWidth)
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = CpSpacing.pageHorizontal, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    when {
                        searchState.styleTagsLoading && searchState.styleTags.isEmpty() -> {
                            CpText(
                                s.library.searchTagLoading,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        searchState.styleTagsError != null && searchState.styleTags.isEmpty() -> {
                            TextButton(onClick = { search.loadStyleTags(forceRefresh = true) }) {
                                CpText(s.library.searchTagLoadFailed)
                            }
                        }
                        else -> {
                            tagChips.forEach { tag ->
                                CpToggleChip(
                                    checked = selectedTag?.id == tag.id,
                                    onCheckedChange = { checked ->
                                        if (checked) search.selectTag(tag) else search.selectTag(null)
                                    },
                                    label = tag.name,
                                )
                            }
                        }
                    }
                }
            }

            val smartScroll = rememberSmartLazyListState(
                routeKey = "library_search",
                subKey = keyword,
                isContentReady = (keyword.isNotEmpty() || selectedTag != null) &&
                    !searchState.loadingPlaylistTracks && !searchState.tagTracksLoading && !searchState.aiSearching,
            )
            LazyScrollColumn(
                state = smartScroll.listState,
                modifier = Modifier.widthIn(max = CpSpacing.pageMaxWidth).fillMaxSize(),
                contentPadding = PaddingValues(
                    start = CpSpacing.pageHorizontal,
                    end = CpSpacing.pageHorizontal,
                    bottom = 96.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(CpSpacing.listRowGap),
            ) {
                when {
                    aiMode -> {
                        val result = searchState.aiResult
                        when {
                            keyword.isEmpty() -> item {
                                StateSurface {
                                    ContentState(
                                        title = s.ai.aiSearchModeAi,
                                        message = s.ai.aiSearchEmptyNote,
                                    )
                                }
                            }
                            searchState.aiSearching && result == null -> item {
                                StateSurface {
                                    ContentState(title = s.ai.aiSearching, message = null)
                                }
                            }
                            searchState.aiError != null && result == null -> item {
                                StateSurface {
                                    ContentState(
                                        title = s.ai.aiSearchError,
                                        message = searchState.aiError,
                                        error = true,
                                        actionLabel = s.library.retry,
                                        onAction = {
                                            focusManager.clearFocus()
                                            search.retryAiSearch(libraryState.playlists, searchState.aiIncludeOnline)
                                        },
                                    )
                                }
                            }
                            result != null -> {
                                item {
                                    AiSearchFollowUpBar(
                                        turns = searchState.aiTurns,
                                        isSearching = searchState.aiSearching,
                                        onSubmitFollowUp = { followUp ->
                                            search.followUpAi(followUp, libraryState.playlists, searchState.aiIncludeOnline)
                                        },
                                        onResetFollowUp = {
                                            search.resetAiFollowUps(libraryState.playlists, searchState.aiIncludeOnline)
                                        },
                                        modifier = Modifier.padding(top = 8.dp, bottom = 4.dp),
                                    )
                                }
                                item {
                                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        CpText(
                                            text = s.ai.aiSearchStatus(
                                                candidates = result.candidateCount,
                                                llmUsed = result.usedLlm,
                                                llmConfigured = result.llmConfigured,
                                                embeddingUsed = result.usedEmbedding,
                                                embeddingConfigured = result.embeddingConfigured,
                                            ),
                                            style = MaterialTheme.typography.labelLarge,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        val intentSummary = buildList {
                                            if (result.intent.artists.isNotEmpty()) {
                                                add("${s.ai.aiSearchIntentArtists}: ${result.intent.artists.joinToString("、")}")
                                            }
                                            if (result.intent.styles.isNotEmpty()) {
                                                add("${s.ai.aiSearchIntentStyles}: ${result.intent.styles.joinToString("、")}")
                                            }
                                            if (result.intent.moods.isNotEmpty()) {
                                                add("${s.ai.aiSearchIntentMoods}: ${result.intent.moods.joinToString("、")}")
                                            }
                                            if (result.intent.keywords.isNotEmpty()) {
                                                add("${s.ai.aiSearchIntentKeywords}: ${result.intent.keywords.joinToString("、")}")
                                            }
                                        }.joinToString(" · ")
                                        if (intentSummary.isNotBlank()) {
                                            CpText(
                                                text = intentSummary,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                }
                                if (result.hits.isEmpty()) {
                                    item {
                                        StateSurface {
                                            ContentState(title = s.ai.aiSearchNoResults, message = null)
                                        }
                                    }
                                } else {
                                    item {
                                        SectionHeader(
                                            title = s.ai.aiSearchSection,
                                            supportingText = s.ai.aiSearchSectionCount(result.hits.size),
                                            modifier = Modifier.padding(top = 8.dp),
                                        )
                                    }
                                    val provider = AppModel.activeProviderId()
                                    val mediaIds = result.hits.map { AppModel.toMediaId(it.track.id, provider) }
                                    itemsIndexed(
                                        result.hits,
                                        key = { _, hit -> "ai-${hit.track.id}-${hit.source.name}" },
                                    ) { index, hit ->
                                        val play: () -> Unit = {
                                            CoverFlight.play(hit.track.id, hit.track.coverUrl)
                                            scope.launch { AppModel.playback.playQueue(mediaIds, startIndex = index) }
                                        }
                                        val supporting = buildString {
                                            append(s.ai.aiSearchSource(hit.source))
                                            hit.sourceDetail?.takeIf { it.isNotBlank() }?.let { append(" · ").append(it) }
                                            if (hit.track.artist.isNotBlank()) append(" · ").append(hit.track.artist)
                                            if (hit.matchedTags.isNotEmpty()) {
                                                append(" · ").append(s.ai.aiSearchMatchedTags)
                                                append(": ").append(hit.matchedTags.joinToString("/"))
                                            }
                                        }
                                        SongItem(
                                            track = hit.track,
                                            actions = rememberTrackMenuActions(hit.track, onPlay = play),
                                            index = index,
                                            total = result.hits.size,
                                            supportingText = supporting,
                                            onClick = play,
                                        )
                                    }
                                }
                            }
                            else -> item {
                                StateSurface {
                                    ContentState(
                                        title = s.ai.aiSearchModeAi,
                                        message = s.ai.aiSearchReadyNote(keyword),
                                        actionLabel = s.ai.aiSearchAction,
                                        onAction = {
                                            focusManager.clearFocus()
                                            search.searchAi(keyword, libraryState.playlists, searchState.aiIncludeOnline)
                                        },
                                    )
                                }
                            }
                        }
                    }
                    keyword.isEmpty() && selectedTag == null -> item {
                        StateSurface {
                            ContentState(
                                title = s.library.searchLibraryEmpty,
                                message = s.library.searchLibraryEmptyNote,
                            )
                        }
                    }
                    playlists.isEmpty() && localTracks.isEmpty() && searchState.trackHits.isEmpty() &&
                        !searchState.loadingPlaylistTracks && searchState.tagTracks.isEmpty() &&
                        selectedTag == null -> item {
                        StateSurface {
                            ContentState(
                                title = s.library.noSearchResults,
                                actionLabel = s.library.searchOnlineHint(keyword),
                                onAction = { navigator.push(AppRoute.Search(keyword)) },
                            )
                        }
                    }
                    else -> {
                        if (playlists.isNotEmpty()) {
                            item {
                                SectionHeader(
                                    title = s.library.searchPlaylistSection,
                                    supportingText = "${playlists.size}",
                                    modifier = Modifier.padding(top = 8.dp),
                                )
                            }
                            items(playlists, key = { "p-${it.resourceId}" }) { playlist ->
                                val owner = library.isOwner(playlist)
                                val requestDelete: () -> Unit = {
                                    confirm.request(
                                        title = if (owner) s.library.deletePlaylist else s.library.unfavoritePlaylist,
                                        message = if (owner) {
                                            s.library.deletePlaylistMessage(playlist.name)
                                        } else {
                                            s.library.unfavoritePlaylistMessage(playlist.name)
                                        },
                                        confirmLabel = if (owner) s.common.confirm else s.library.unfavoritePlaylist,
                                        destructive = owner,
                                        onConfirm = { library.deleteOrUnsubscribe(playlist) },
                                    )
                                }
                                val menuActions = if (playlist.isRemote) {
                                    PlaylistMenuActions(
                                        isOwner = owner,
                                        isFavorite = true,
                                        onPlay = { library.play(playlist) },
                                        onAddToQueue = { library.play(playlist, addOnly = true) },
                                        onDownload = {
                                            confirm.requestDownloadAll(s, playlist.name, playlist.trackCount) {
                                                library.download(playlist)
                                            }
                                        },
                                        onShare = {
                                            shareText(playlistShareText(playlist.resourceId, playlist.name))
                                        },
                                        // 本页的“取消收藏 / 重命名 / 删除”都要先经过
                                        // CpConfirmHost，桌面右键与手机弹层共用同一份。
                                        onToggleFavorite = if (!owner) {
                                            requestDelete
                                        } else {
                                            null
                                        },
                                        onRename = if (owner) {
                                            { renameTarget = playlist }
                                        } else {
                                            null
                                        },
                                        onDelete = requestDelete,
                                    )
                                } else {
                                    null
                                }
                                PlaylistItem(
                                    playlist = playlist,
                                    isOwner = owner,
                                    onClick = { navigator.push(AppRoute.PlaylistDetail(playlist)) },
                                    onOptionsClick = { selectedPlaylist = playlist },
                                    menuActions = menuActions,
                                    modifier = Modifier.padding(bottom = CpSpacing.playlistRowGap - CpSpacing.listRowGap),
                                )
                            }
                        }
                        if (searchState.trackHits.isNotEmpty()) {
                            item {
                                SectionHeader(
                                    title = s.library.searchPlaylistTracksSection,
                                    supportingText = "${searchState.trackHits.size}",
                                    modifier = Modifier.padding(top = 12.dp),
                                )
                            }
                            itemsIndexed(
                                searchState.trackHits,
                                key = { _, hit -> "pt-${hit.playlist.resourceId}-${hit.track.id}" },
                            ) { index, hit ->
                                PlaylistTrackRow(
                                    hit = hit,
                                    index = index,
                                    total = searchState.trackHits.size,
                                    allTracks = searchState.trackHits.map { it.track },
                                )
                            }
                        }
                        if (searchState.loadingPlaylistTracks && searchState.trackHits.isEmpty() &&
                            playlists.isNotEmpty()
                        ) {
                            item {
                                StateSurface {
                                    ContentState(
                                        title = s.library.searchPlaylistTracksLoading,
                                        message = null,
                                    )
                                }
                            }
                        }
                        if (selectedTag != null) {
                            item {
                                SectionHeader(
                                    title = "${s.library.searchTagSection} · ${selectedTag.name}",
                                    supportingText = if (searchState.tagTracksLoading) "…" else "${searchState.tagTracks.size}",
                                    modifier = Modifier.padding(top = 12.dp),
                                )
                            }
                            when {
                                searchState.tagTracksLoading && searchState.tagTracks.isEmpty() -> item {
                                    StateSurface {
                                        ContentState(title = s.library.searchTagLoading, message = null)
                                    }
                                }
                                searchState.tagTracksError != null && searchState.tagTracks.isEmpty() -> item {
                                    StateSurface {
                                        ContentState(title = s.library.searchTagLoadFailed, message = null)
                                    }
                                }
                                searchState.tagTracks.isEmpty() -> item {
                                    StateSurface {
                                        ContentState(title = s.library.searchTagEmpty, message = null)
                                    }
                                }
                                else -> {
                                    val provider = AppModel.activeProviderId()
                                    val mediaIds = searchState.tagTracks.map { AppModel.toMediaId(it.id, provider) }
                                    itemsIndexed(
                                        searchState.tagTracks,
                                        key = { _, track -> "tag-${track.id}" },
                                    ) { index, track ->
                                        val play: () -> Unit = {
                                            CoverFlight.play(track.id, track.coverUrl)
                                            scope.launch { AppModel.playback.playQueue(mediaIds, startIndex = index) }
                                        }
                                        SongItem(
                                            track = track,
                                            actions = rememberTrackMenuActions(track, onPlay = play),
                                            index = index,
                                            total = searchState.tagTracks.size,
                                            supportingText = track.artist,
                                            onClick = play,
                                        )
                                    }
                                    if (searchState.tagTracksHasMore) {
                                        item {
                                            TextButton(
                                                onClick = { search.loadMoreTagTracks() },
                                                enabled = !searchState.tagTracksLoadingMore,
                                            ) {
                                                CpText(
                                                    if (searchState.tagTracksLoadingMore) s.library.searchTagLoading
                                                    else s.library.searchTagLoadMore,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        if (localTracks.isNotEmpty()) {
                            item {
                                SectionHeader(
                                    title = s.library.searchLocalSection,
                                    supportingText = "${localTracks.size}",
                                    modifier = Modifier.padding(top = 12.dp),
                                )
                            }
                            itemsIndexed(localTracks, key = { _, item -> "l-${item.path}" }) { index, item ->
                                val isVideo = item.mediaType == cp.player.core.media.MediaType.VIDEO
                                val mediaId = if (isVideo) "local://video/${item.path}" else "local://audio/${item.path}"
                                LocalSongRow(
                                    song = item,
                                    isCurrentlyPlaying = currentPlayingTrackId == mediaId,
                                    likedIds = likedIds,
                                    favoritePaths = downloadsState.favoritePaths,
                                    model = downloads,
                                    strings = s,
                                    onPlay = { downloads.playAll(localTracks, index) },
                                    onToggleCloudFav = toggleCloudFav,
                                    onToggleLocalFav = toggleLocalFav,
                                    onAddToCloudPlaylist = { addToCloudPlaylistTrack = it },
                                    onAddToLocalPlaylist = { addToLocalPlaylistPath = it },
                                    onRemoveSong = { removeTargetSong = it },
                                    onDeleteSong = { deleteTargetSong = it },
                                    onShowInfo = { showInfoTrack = it },
                                    onOptionsClick = { optionsTargetSong = it },
                                    index = index,
                                    total = localTracks.size,
                                )
                            }
                        }
                        item {
                            TextButton(
                                onClick = { navigator.push(AppRoute.Search(keyword)) },
                                modifier = Modifier.padding(top = 8.dp),
                            ) {
                                Icon(
                                    Icons.Filled.Search,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                CpText(
                                    s.library.searchOnlineHint(keyword),
                                    modifier = Modifier.padding(start = 6.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // 搜索结果里的「更多」：与曲库列表共用同一套歌单动作（播放 / 队列 / 分享 /
    // 重命名 / 删除或取消收藏），不在这里另写一份。
    selectedPlaylist?.let { playlist ->
        val owner = library.isOwner(playlist)
        val requestDelete: () -> Unit = {
            confirm.request(
                title = if (owner) s.library.deletePlaylist else s.library.unfavoritePlaylist,
                message = if (owner) {
                    s.library.deletePlaylistMessage(playlist.name)
                } else {
                    s.library.unfavoritePlaylistMessage(playlist.name)
                },
                confirmLabel = if (owner) s.common.confirm else s.library.unfavoritePlaylist,
                destructive = owner,
                onConfirm = { library.deleteOrUnsubscribe(playlist) },
            )
        }
        PlaylistOptionsSheet(
            playlistName = playlist.name,
            isOwner = owner,
            onDismiss = { selectedPlaylist = null },
            onPlay = { library.play(playlist) },
            onAddToQueue = { library.play(playlist, addOnly = true) },
            onRefresh = { library.refresh() },
            onDownload = {
                confirm.requestDownloadAll(s, playlist.name, playlist.trackCount) {
                    library.download(playlist)
                }
            },
            onShare = { shareText(playlistShareText(playlist.resourceId, playlist.name)) },
            onDelete = if (owner) {
                { selectedPlaylist = null; requestDelete() }
            } else {
                null
            },
            onRename = if (owner) {
                { selectedPlaylist = null; renameTarget = playlist }
            } else {
                null
            },
            coverUrl = playlist.coverUrl,
            isFavorite = true,
            onToggleFavorite = if (!owner) {
                { selectedPlaylist = null; requestDelete() }
            } else {
                null
            },
        )
    }

    renameTarget?.let { target ->
        RenamePlaylistDialog(
            playlistId = target.resourceId,
            currentName = target.name,
            onDismiss = { renameTarget = null },
            onRenamed = {
                renameTarget = null
                library.refresh()
            },
        )
    }

    addToLocalPlaylistPath?.let { path ->
        AddToLocalPlaylistDialog(
            trackPaths = listOf(path),
            onDismiss = { addToLocalPlaylistPath = null },
        )
    }

    addToCloudPlaylistTrack?.let { track ->
        val cloudId = track.originalMediaId ?: track.id
        AddToPlaylistSheet(
            trackIds = listOf(cloudId),
            onDismiss = { addToCloudPlaylistTrack = null },
        )
    }

    showInfoTrack?.let { track ->
        SongDetailInfoDialog(
            track = track,
            onDismiss = { showInfoTrack = null },
        )
    }

    deleteTargetSong?.let { song ->
        confirm.request(
            title = s.downloads.deleteLocalFile,
            message = s.downloads.deleteLocalFileMessage(song.title),
            confirmLabel = s.downloads.delete,
            destructive = true,
            onConfirm = {
                downloads.deleteLocalFile(song, s)
                deleteTargetSong = null
            },
        )
    }

    removeTargetSong?.let { song ->
        confirm.request(
            title = s.downloads.removeConfirmTitle,
            message = s.downloads.removeConfirmMessage(song.title),
            confirmLabel = s.downloads.removeFromLibrary,
            destructive = false,
            onConfirm = {
                downloads.removeLocalItem(song, s)
                removeTargetSong = null
            },
        )
    }

    optionsTargetSong?.let { song ->
        val isVideo = song.mediaType == cp.player.core.media.MediaType.VIDEO
        // 必须带 path（与各列表行一致）：空资源 ID 会让「歌曲信息」与队列找不到这首。
        val mediaId = if (isVideo) "local://video/${song.path}" else "local://audio/${song.path}"
        val isDownloaded = song.source == cp.player.core.media.LocalMediaOrigin.DOWNLOADED || !song.originalMediaId.isNullOrBlank()
        val cloudMediaId = song.originalMediaId
        val cloudFavId = cloudMediaId?.let { runCatching { cp.player.core.music.CPMediaId.parse(it).resourceId }.getOrDefault(it) }
        val isCloudFav = cloudFavId != null && cloudFavId in likedIds
        val isLocalFav = song.path in downloadsState.favoritePaths
        val isFav = if (isDownloaded && cloudMediaId != null) isCloudFav else isLocalFav
        val trackSummary = remember(song) {
            TrackSummary(
                id = mediaId,
                name = song.title,
                artist = song.artist ?: s.downloads.unknownArtist,
                album = song.album,
                coverUrl = song.coverUri,
                durationMs = song.durationMs,
                originalMediaId = song.originalMediaId,
            )
        }

        SongOptionsSheet(
            songName = song.title,
            artistName = song.artist ?: s.downloads.unknownArtist,
            trackInfo = trackSummary,
            isFavorite = isFav,
            isDownloaded = true,
            onDismiss = { optionsTargetSong = null },
            onPlay = {
                if (isVideo) {
                    navigator.push(AppRoute.VideoPlayer(mediaId, title = song.title))
                } else {
                    downloads.playAll(listOf(song), 0)
                }
            },
            onToggleFavorite = {
                if (isDownloaded && cloudMediaId != null) {
                    toggleCloudFav(cloudMediaId)
                } else {
                    toggleLocalFav(song.path)
                }
            },
            onAddToQueue = {
                if (!isVideo) {
                    scope.launch {
                        AppModel.playback.addToQueue(mediaId)
                        UiEvents.notify(s.library.queuedToPlay)
                    }
                }
            },
            onPlayNext = {
                if (!isVideo) {
                    scope.launch {
                        AppModel.playback.addNextToQueue(mediaId)
                        UiEvents.notify(s.library.playNext)
                    }
                }
            },
            onAddToPlaylist = {
                if (isDownloaded && cloudMediaId != null) {
                    addToCloudPlaylistTrack = trackSummary
                } else {
                    addToLocalPlaylistPath = song.path
                }
            },
            onAddToLocalPlaylist = if (isDownloaded && cloudMediaId != null) {
                { addToLocalPlaylistPath = song.path }
            } else null,
            onDownload = {},
            onShowInfo = {
                showInfoTrack = trackSummary
            },
            onShare = {
                if (!song.originalMediaId.isNullOrBlank()) {
                    val share = songShareText(trackSummary)
                    cp.player.app.platform.shareText(share)
                } else {
                    cp.player.app.platform.shareText(" - ")
                }
            },
            onPlayMv = if (isVideo) {
                { navigator.push(AppRoute.VideoPlayer(mediaId, title = song.title)) }
            } else null,
            coverUrl = song.coverUri,
            onOpenInFileManager = {
                cp.player.app.ui.util.revealInFileManager(song.path, s.downloads)
            },
            onRemoveFromLibrary = {
                removeTargetSong = song
            },
            onDelete = {
                deleteTargetSong = song
            },
            deleteLabel = s.downloads.deleteLocalFile,
        )
    }

    CpConfirmHost(confirm)
}

@Composable
private fun PlaylistTrackRow(
    hit: LibraryTrackHit,
    index: Int,
    total: Int,
    allTracks: List<TrackSummary>,
) {
    val scope = rememberCoroutineScope()
    val track = hit.track
    val provider = AppModel.activeProviderId()
    val mediaIds = allTracks.map { AppModel.toMediaId(it.id, provider) }
    val play: () -> Unit = {
        CoverFlight.play(track.id, track.coverUrl)
        scope.launch { AppModel.playback.playQueue(mediaIds, startIndex = index) }
    }
    SongItem(
        track = track,
        actions = rememberTrackMenuActions(track, onPlay = play),
        index = index,
        total = total,
        supportingText = listOfNotNull(hit.playlist.name, track.artist)
            .filter { it.isNotBlank() }
            .joinToString(" · "),
        onClick = play,
    )
}

/** 本地结果的展示上限：曲库检索是「找东西」，不是浏览；再多的命中交给本地曲库页。 */
private const val MAX_LOCAL_RESULTS = 80
