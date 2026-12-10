package cp.player.app.ui.component

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.rememberWindowState
import cp.player.app.AppModel
import cp.player.app.AppTheme
import cp.player.app.AppWindowIcon
import cp.player.app.i18n.cpStrings
import cp.player.core.util.defaultSettingsStorage
import dev.nucleusframework.application.DecoratedWindow
import dev.nucleusframework.window.tao.LocalTaoWindow
import dev.nucleusframework.window.windowDragArea

/**
 * 桌面悬浮歌词（独立置顶副窗）的全局开关与持久化。
 *
 * 刻意做成**默认关闭**的可选功能：它会在其它应用之上常驻一个窗口，是否需要由用户
 * 在托盘菜单「悬浮桌面歌词」里显式打开。状态放在桌面端自己的单例里而不是 commonMain
 * 的 DesktopShell：这是纯桌面能力，Android / wasm 没有对应窗口，不必进跨平台状态。
 *
 * 持久化用独立命名空间的 SettingsStorage，且每次读写都取新实例（读-改-写），
 * 避免与主窗口 `cp_player_window` 那份「构造时全量读入」的长生命周期存储互相覆盖。
 */
object DesktopLyricsOverlay {
    var isVisible by mutableStateOf(false)

    private const val NAMESPACE = "cp_player_lyrics"
    private const val KEY_ENABLED = "desktop.lyrics.enabled"

    fun setEnabled(value: Boolean) {
        isVisible = value
        runCatching {
            defaultSettingsStorage(namespace = NAMESPACE)
                .putString(KEY_ENABLED, value.toString())
        }
    }

    fun loadEnabled(): Boolean = runCatching {
        defaultSettingsStorage(namespace = NAMESPACE)
            .getString(KEY_ENABLED)
            ?.toBooleanStrictOrNull()
    }.getOrNull() ?: false
}

/**
 * 挂在主窗口组合里的宿主：启动时恢复上次开关，开启时弹出独立悬浮歌词窗。
 *
 * 副窗是 Nucleus 的 hosted window（在主窗口组合内再次调用 [DecoratedWindow]），
 * 主窗口隐藏到托盘后副窗仍可留在桌面 —— 这正是悬浮歌词的使用场景。
 */
@Composable
fun DesktopLyricsOverlayHost() {
    LaunchedEffect(Unit) {
        DesktopLyricsOverlay.isVisible = DesktopLyricsOverlay.loadEnabled()
    }
    if (DesktopLyricsOverlay.isVisible) {
        DesktopLyricsWindow(onClose = { DesktopLyricsOverlay.setEnabled(false) })
    }
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun DesktopLyricsWindow(onClose: () -> Unit) {
    val windowState = rememberWindowState(
        size = DpSize(860.dp, 120.dp),
        position = WindowPosition(Alignment.BottomCenter),
    )
    DecoratedWindow(
        onCloseRequest = onClose,
        state = windowState,
        title = "CPPlayer Lyrics",
        icon = AppWindowIcon.painter,
        alwaysOnTop = true,
        resizable = false,
        undecorated = true,
        onKeyEvent = { false },
        minimumSize = DpSize(340.dp, 96.dp),
    ) {
        AppTheme {
            DesktopLyricsBar(onClose = onClose)
        }
    }
}

@Composable
private fun DesktopLyricsBar(onClose: () -> Unit) {
    val taoWindow = checkNotNull(LocalTaoWindow.current) {
        "Desktop lyrics overlay requires a Tao window"
    }
    val playback by AppModel.playback.state.collectAsState()
    val strings = cpStrings()
    val muted = MaterialTheme.colorScheme.onSurfaceVariant

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(
            1.dp,
            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp, vertical = 6.dp),
        ) {
            // 顶行：左侧整条是拖拽手柄（windowDragArea 观察未被消费的按压），
            // 关闭钮必须放在拖拽区外，和 DesktopMiniPlayer 的按钮组同一条约束。
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(22.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .windowDragArea(taoWindow),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Lyrics,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                            tint = muted,
                        )
                        CpText(
                            text = strings.settings.lyricPushFloatingTitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = muted,
                            maxLines = 1,
                        )
                    }
                }
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = "关闭",
                    tint = muted,
                    modifier = Modifier
                        .size(20.dp)
                        .clip(CircleShape)
                        .clickable { onClose() }
                        .padding(3.dp),
                )
            }

            // 复用播放页同一套逐字卡拉OK行：compact 只留当前行，点击在悬浮窗里无跳转。
            ExpressiveKaraokeLine(
                state = playback,
                positionFlow = null,
                initialPositionMs = playback.positionMs,
                showTranslation = true,
                fontSize = 20.sp,
                maxLines = 1,
                compact = true,
                minHeight = 0.dp,
                onClick = {},
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
