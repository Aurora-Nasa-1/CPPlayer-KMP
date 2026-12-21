package cp.player.app.ui.screen

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.ThumbDownOffAlt
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import cp.player.app.AppModel
import cp.player.app.i18n.cpStrings
import cp.player.app.ui.component.ContentState
import cp.player.app.ui.component.CpAppBarStyle
import cp.player.app.ui.component.CpCoverPlaceholder
import cp.player.app.ui.component.CpLoadingIndicator
import cp.player.app.ui.component.CpRouteScaffold
import cp.player.app.ui.component.CpSpacing
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.LazyScrollColumn
import cp.player.app.ui.component.StateSurface
import cp.player.app.ui.component.TopBarAction
import cp.player.app.ui.component.cpScrollViewport
import cp.player.app.ui.component.rememberSmartLazyListState
import cp.player.app.ui.navigation.LocalAppNavigator
import cp.player.app.ui.navigation.RoutePage
import cp.player.app.ui.util.rememberCoverImageRequest
import cp.player.core.BackendResult
import cp.player.core.music.CPMediaId
import cp.player.sdk.Track
import kotlinx.coroutines.launch

/**
 * 不感兴趣歌曲列表页（Material 3 Expressive 风格）。
 *
 * 对应 SDK `accounts.dislikeList`（上游 `dislike_list` / `/api/music/dislike/get`）。
 * 上游接口目前仅提供只读列表，本页用于展示被过滤曲目并支持试听核对。
 */
class DislikeListScreen : RoutePage {

    @Composable
    override fun Content() {
        val navigator = LocalAppNavigator.current
        DislikeListContent(onBack = { navigator.pop() })
    }
}

@Composable
private fun DislikeListContent(onBack: () -> Unit) {
    val s = cpStrings()
    val ins = s.insights
    val scope = rememberCoroutineScope()
    val activeProvider by AppModel.activeProviderFlow.collectAsState()
    val providerId = activeProvider?.id ?: AppModel.activeProviderId()

    var isLoading by remember { mutableStateOf(true) }
    var tracks by remember { mutableStateOf<List<Track>>(emptyList()) }
    var totalCount by remember { mutableStateOf(0L) }
    var unsupported by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    fun load() {
        isLoading = true
        unsupported = false
        errorMessage = null
        scope.launch {
            when (val res = AppModel.musicRepository.getDislikeList(limit = 200, offset = 0)) {
                is BackendResult.Success -> {
                    tracks = res.data.items
                    totalCount = res.data.total ?: res.data.items.size.toLong()
                }
                is BackendResult.Unsupported -> unsupported = true
                is BackendResult.Error -> errorMessage = res.message
            }
            isLoading = false
        }
    }

    LaunchedEffect(providerId) {
        load()
    }

    val smartScroll = rememberSmartLazyListState(
        routeKey = "dislike_list",
        headerCount = 1,
        isContentReady = !isLoading,
    )

    CpRouteScaffold(
        title = ins.dislikeListTitle,
        subtitle = if (totalCount > 0L) ins.dislikeListCount(totalCount.toInt()) else null,
        onBack = onBack,
        appBarStyle = CpAppBarStyle.MediumFlexible,
        topBarActions = listOf(
            TopBarAction(
                icon = { Icon(Icons.Filled.Refresh, contentDescription = ins.dislikeListRefresh) },
                onClick = { if (!isLoading) load() },
            ),
        ),
    ) { pageModifier ->
        Box(pageModifier.fillMaxSize().cpScrollViewport()) {
            LazyScrollColumn(
                state = smartScroll.listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = CpSpacing.pageHorizontal,
                    end = CpSpacing.pageHorizontal,
                    top = CpSpacing.pageTop,
                    bottom = 96.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                // M3E 表达性顶部摘要卡片（extraLarge 圆角 + secondaryContainer 色阶）
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(28.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(20.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            Surface(
                                modifier = Modifier.size(52.dp),
                                shape = RoundedCornerShape(18.dp),
                                color = MaterialTheme.colorScheme.secondary,
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Filled.ThumbDownOffAlt,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSecondary,
                                        modifier = Modifier.size(26.dp),
                                    )
                                }
                            }
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                CpText(
                                    text = if (isLoading) {
                                        ins.dislikeListLoading
                                    } else {
                                        ins.dislikeListCount(tracks.size)
                                    },
                                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                )
                                CpText(
                                    text = ins.dislikeListNote,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.82f),
                                )
                            }
                        }
                    }
                }

                item { Spacer(Modifier.height(12.dp)) }

                when {
                    isLoading && tracks.isEmpty() -> {
                        item {
                            Box(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 48.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                CpLoadingIndicator()
                            }
                        }
                    }

                    unsupported -> {
                        item {
                            StateSurface {
                                ContentState(
                                    title = ins.dislikeListTitle,
                                    message = ins.dislikeListUnsupported,
                                )
                            }
                        }
                    }

                    errorMessage != null -> {
                        item {
                            StateSurface {
                                ContentState(
                                    title = ins.dislikeListFailed,
                                    message = errorMessage.orEmpty(),
                                    error = true,
                                )
                            }
                        }
                    }

                    tracks.isEmpty() -> {
                        item {
                            StateSurface {
                                ContentState(
                                    title = ins.dislikeListEmptyTitle,
                                    message = ins.dislikeListEmptyNote,
                                )
                            }
                        }
                    }

                    else -> {
                        tracks.forEachIndexed { index, track ->
                            val itemShape = expressiveGroupShape(index = index, total = tracks.size)
                            item(key = "${track.id}_$index") {
                                DislikeTrackRow(
                                    track = track,
                                    shape = itemShape,
                                    onPlay = {
                                        scope.launch {
                                            val mediaId = CPMediaId.toCanonicalMediaId(track.id, providerId = providerId)
                                            AppModel.playback.playQueue(listOf(mediaId), startIndex = 0)
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun expressiveGroupShape(index: Int, total: Int): RoundedCornerShape {
    val outer = 24.dp
    val inner = 8.dp
    return when {
        total <= 1 -> RoundedCornerShape(outer)
        index == 0 -> RoundedCornerShape(topStart = outer, topEnd = outer, bottomStart = inner, bottomEnd = inner)
        index == total - 1 -> RoundedCornerShape(topStart = inner, topEnd = inner, bottomStart = outer, bottomEnd = outer)
        else -> RoundedCornerShape(inner)
    }
}

@Composable
private fun DislikeTrackRow(
    track: Track,
    shape: RoundedCornerShape,
    onPlay: () -> Unit,
) {
    val artists = track.artists.joinToString(" / ") { it.name }
    val subtitle = listOfNotNull(
        artists.takeIf { it.isNotBlank() },
        track.album?.takeIf { it.isNotBlank() },
    ).joinToString(" · ")

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .clickable(onClick = onPlay),
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier.size(50.dp).clip(RoundedCornerShape(14.dp)),
                contentAlignment = Alignment.Center,
            ) {
                CpCoverPlaceholder(modifier = Modifier.fillMaxSize())
                if (!track.coverUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = rememberCoverImageRequest(track.coverUrl, targetSizeDp = 50.dp),
                        contentDescription = track.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                CpText(
                    text = track.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (subtitle.isNotBlank()) {
                    CpText(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            FilledTonalIconButton(
                onClick = onPlay,
                shape = CircleShape,
            ) {
                Icon(
                    imageVector = Icons.Filled.PlayArrow,
                    contentDescription = null,
                )
            }
        }
    }
}
