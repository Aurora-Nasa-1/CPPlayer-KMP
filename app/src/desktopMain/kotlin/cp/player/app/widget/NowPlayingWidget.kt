@file:OptIn(dev.nucleusframework.widget.ExperimentalNucleusWidgetApi::class)

package cp.player.app.widget

import androidx.compose.runtime.Composable
import cp.player.app.AppModel
import dev.nucleusframework.application.NucleusApplicationScope
import dev.nucleusframework.widget.ActionCallback
import dev.nucleusframework.widget.ActionParameters
import dev.nucleusframework.widget.Alignment
import dev.nucleusframework.widget.Button
import dev.nucleusframework.widget.Column
import dev.nucleusframework.widget.FontWeight
import dev.nucleusframework.widget.Image
import dev.nucleusframework.widget.ImageProvider
import dev.nucleusframework.widget.ImageSize
import dev.nucleusframework.widget.NucleusWidget
import dev.nucleusframework.widget.NucleusWidgets
import dev.nucleusframework.widget.Row
import dev.nucleusframework.widget.Spacing
import dev.nucleusframework.widget.Text
import dev.nucleusframework.widget.TextSize
import dev.nucleusframework.widget.TextStyle
import dev.nucleusframework.widget.WidgetColor
import dev.nucleusframework.widget.WidgetId
import dev.nucleusframework.widget.WidgetModifier
import dev.nucleusframework.widget.actionRunCallback
import dev.nucleusframework.widget.booleanStateKey
import dev.nucleusframework.widget.currentWidgetState
import dev.nucleusframework.widget.fillMaxSize
import dev.nucleusframework.widget.fillMaxWidth
import dev.nucleusframework.widget.stringStateKey
import dev.nucleusframework.widget.updateWidgetState
import dev.nucleusframework.widget.weight
import dev.nucleusframework.widget.widgets
import java.io.File
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val WIDGET_ID = "now-playing"

private val TitleKey = stringStateKey("np_title")
private val ArtistKey = stringStateKey("np_artist")
private val IsPlayingKey = booleanStateKey("np_playing")
private val CoverUrlKey = stringStateKey("np_cover")

class NowPlayingWidget : NucleusWidget() {

    override suspend fun provideWidget(id: WidgetId) {
        val cover = runCatching {
            val url = AppModel.playback.state.value.currentTrack?.coverUrl
            if (url.isNullOrBlank()) null else WidgetArtwork.load(url)
        }.getOrNull()
        provideContent { NowPlayingContent(cover) }
    }

    companion object {
        const val DEFINITION_ID: String = WIDGET_ID
    }
}

@Composable
private fun NowPlayingContent(cover: ImageProvider?) {
    val state = currentWidgetState()
    val title = state[TitleKey] ?: "未在播放"
    val artist = state[ArtistKey] ?: "CPPlayer"
    val playing = state[IsPlayingKey] ?: false

    Column(
        modifier = WidgetModifier.fillMaxSize(),
        spacing = Spacing.Small,
    ) {
        Row(
            modifier = WidgetModifier.fillMaxWidth(),
            verticalAlignment = Alignment.Vertical.CenterVertically,
        ) {
            if (cover != null) {
                Image(cover, title, size = ImageSize.Medium)
            }
            Column(
                modifier = WidgetModifier.weight(1),
                spacing = Spacing.None,
            ) {
                Text(
                    title,
                    style = TextStyle(fontSize = TextSize.Medium, fontWeight = FontWeight.Bold),
                    maxLines = 1,
                )
                Text(
                    artist,
                    style = TextStyle(fontSize = TextSize.Small, color = WidgetColor.Subtle),
                    maxLines = 1,
                )
            }
        }
        Row(
            modifier = WidgetModifier.fillMaxWidth(),
            spacing = Spacing.Small,
            verticalAlignment = Alignment.Vertical.CenterVertically,
        ) {
            Button("上一曲", actionRunCallback(PreviousTrackWidgetAction))
            Button(
                if (playing) "暂停" else "播放",
                actionRunCallback(PlayPauseWidgetAction),
            )
            Button("下一曲", actionRunCallback(NextTrackWidgetAction))
        }
    }
}

object PlayPauseWidgetAction : ActionCallback {
    override suspend fun onAction(id: WidgetId, parameters: ActionParameters) {
        val wasPlaying = runCatching { AppModel.playback.state.value.isPlaying }.getOrNull() ?: false
        runCatching { AppModel.playback.togglePlayPause() }
        updateWidgetState(id) { state -> state[IsPlayingKey] = !wasPlaying }
    }
}

object NextTrackWidgetAction : ActionCallback {
    override suspend fun onAction(id: WidgetId, parameters: ActionParameters) {
        runCatching { AppModel.playback.skipNext() }
    }
}

object PreviousTrackWidgetAction : ActionCallback {
    override suspend fun onAction(id: WidgetId, parameters: ActionParameters) {
        runCatching { AppModel.playback.skipPrevious() }
    }
}

private data class WidgetSnapshot(
    val trackId: String?,
    val playing: Boolean,
    val title: String?,
    val artist: String?,
    val coverUrl: String?,
)

object NowPlayingWidgetBridge {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @Volatile
    private var collecting = false

    fun start() {
        if (collecting) return
        collecting = true
        scope.launch {
            val controller = runCatching { AppModel.playback }.getOrNull() ?: return@launch
            controller.state
                .map { ui ->
                    val track = ui.currentTrack
                    WidgetSnapshot(
                        trackId = track?.id,
                        playing = ui.isPlaying,
                        title = track?.name,
                        artist = track?.artist,
                        coverUrl = track?.coverUrl,
                    )
                }
                .distinctUntilChanged()
                .collect { snapshot -> push(snapshot) }
        }
    }

    private suspend fun push(snapshot: WidgetSnapshot) {
        val pins = NucleusWidgets.pinnedWidgets()
        if (pins.isEmpty()) return

        val title = snapshot.title?.takeIf { it.isNotBlank() } ?: "未在播放"
        val artist = snapshot.artist?.takeIf { it.isNotBlank() } ?: "CPPlayer"
        val coverUrl = snapshot.coverUrl?.takeIf { it.isNotBlank() }

        for (pinned in pins) {
            if (pinned.definitionId != NowPlayingWidget.DEFINITION_ID || !pinned.isActive) continue
            val id = pinned.id
            runCatching {
                updateWidgetState(id) { state ->
                    state[TitleKey] = title
                    state[ArtistKey] = artist
                    state[IsPlayingKey] = snapshot.playing
                    if (coverUrl != null) state[CoverUrlKey] = coverUrl
                }
                NowPlayingWidget().update(id)
            }
        }
    }
}

fun NucleusApplicationScope.installNowPlayingWidget() {
    widgets {
        widget(NowPlayingWidget.DEFINITION_ID) { NowPlayingWidget() }
    }
    NowPlayingWidgetBridge.start()
}

internal object WidgetArtwork {

    suspend fun load(url: String): ImageProvider? = withContext(Dispatchers.IO) {
        runCatching {
            val bytes: ByteArray
            val mime: String
            if (url.startsWith("http://", ignoreCase = true) ||
                url.startsWith("https://", ignoreCase = true)
            ) {
                val connection = (URL(url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 4000
                    readTimeout = 6000
                    instanceFollowRedirects = true
                }
                try {
                    connection.inputStream.use { bytes = it.readBytes() }
                    mime = connection.contentType
                        ?.substringBefore(';')
                        ?.trim()
                        ?.takeIf { it.isNotBlank() }
                        ?: guessMime(url)
                } finally {
                    connection.disconnect()
                }
            } else {
                val file = if (url.startsWith("file:", ignoreCase = true)) File(URI(url)) else File(url)
                if (!file.exists()) return@runCatching null
                bytes = file.readBytes()
                mime = guessMime(url)
            }
            if (bytes.isEmpty()) null else ImageProvider(bytes, mime)
        }.getOrNull()
    }

    private fun guessMime(url: String): String = when {
        url.contains(".png", ignoreCase = true) -> "image/png"
        url.contains(".webp", ignoreCase = true) -> "image/webp"
        url.contains(".gif", ignoreCase = true) -> "image/gif"
        url.contains(".bmp", ignoreCase = true) -> "image/bmp"
        else -> "image/jpeg"
    }
}
