package cp.player.app.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import cp.player.app.AppModel
import cp.player.app.i18n.cpStrings
import cp.player.app.ui.component.CommentPane
import cp.player.app.ui.component.CpAppBarStyle
import cp.player.app.ui.component.CpCoverPlaceholder
import cp.player.app.ui.component.CpRouteScaffold
import cp.player.app.ui.component.CpSmoothCornerShape
import cp.player.app.ui.component.CpText
import cp.player.app.ui.model.CommentScreenModel
import cp.player.app.ui.navigation.LocalAppNavigator
import cp.player.app.ui.navigation.RoutePage
import cp.player.app.ui.navigation.pageModel
import cp.player.app.ui.theme.CpText as CpTextStyles
import cp.player.app.ui.theme.cpCardSurface
import cp.player.app.ui.util.DesktopRouteTitle
import cp.player.app.ui.util.rememberCoverImageRequest

/**
 * 评论页（路由整页形态）。
 *
 * 列表 / 楼层 / 回复输入条全部在共享组件 [CommentPane] 里 —— 桌面评论弹层复用同一份，
 * 本类负责路由外壳与页面顶部的曲目/主题刊头，让大屏与移动端的评论页都具备 M3E 表现力。
 */
class CommentScreen(val id: String, val type: String = "music") : RoutePage {
    @Composable
    override fun Content() {
        val model = pageModel { CommentScreenModel(id, type) }
        val commentState by model.state.collectAsState()
        val navigator = LocalAppNavigator.current
        val s = cpStrings()
        val playbackState by AppModel.playback.state.collectAsState()
        val currentTrack = playbackState.currentTrack
        val matchedTrack = currentTrack?.takeIf { type == "music" && it.id == id }
        val desktopTitle = if (matchedTrack != null) {
            "${matchedTrack.name} - ${matchedTrack.artist}"
        } else {
            s.social.comment.title
        }
        val totalLabel = commentState.totalCount.takeIf { it > 0L }?.let { s.social.comment.totalCount(it) }
        val titleText = matchedTrack?.name ?: s.social.comment.title
        val subtitleText = listOfNotNull(
            matchedTrack?.artist?.takeIf { it.isNotBlank() },
            totalLabel,
        ).joinToString(" · ").takeIf { it.isNotBlank() }
        DesktopRouteTitle(desktopTitle)

        CpRouteScaffold(
            title = titleText,
            subtitle = subtitleText,
            appBarStyle = CpAppBarStyle.Small,
            onBack = { navigator.pop() },
        ) { pageModifier ->
            Box(
                modifier = pageModifier.fillMaxSize(),
                contentAlignment = Alignment.TopCenter,
            ) {
                CommentPane(
                    model = model,
                    modifier = Modifier.widthIn(max = 860.dp).fillMaxSize(),
                    headerContent = matchedTrack?.let { track ->
                        {
                            val headerShape = remember { CpSmoothCornerShape(22.dp) }
                            val coverShape = remember { CpSmoothCornerShape(14.dp) }
                            Surface(
                                shape = headerShape,
                                color = cpCardSurface(),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 6.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Box(
                                        modifier = Modifier.size(48.dp).clip(coverShape),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        CpCoverPlaceholder(Modifier.fillMaxSize(), corner = 14.dp)
                                        if (!track.coverUrl.isNullOrBlank()) {
                                            AsyncImage(
                                                model = rememberCoverImageRequest(track.coverUrl, targetSizeDp = 48.dp),
                                                contentDescription = null,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize(),
                                            )
                                        }
                                    }
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(2.dp),
                                    ) {
                                        CpText(
                                            text = track.name,
                                            style = CpTextStyles.titleMediumEmphasized,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                        )
                                        CpText(
                                            text = track.artist,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }
                        }
                    },
                )
            }
        }
    }
}
