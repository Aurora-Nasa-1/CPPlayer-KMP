package cp.player.app.widget

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.rememberWindowState
import cp.player.app.AppTheme
import cp.player.app.AppWindowIcon
import cp.player.app.platform.TaoPrimaryDisplay
import cp.player.app.platform.WindowsWindowCorners
import cp.player.app.platform.desktopPlatform
import cp.player.app.ui.theme.MiniPlayerCoverThemeHost
import cp.player.core.util.defaultSettingsStorage
import dev.nucleusframework.application.DecoratedWindow
import dev.nucleusframework.application.LocalNucleusWindow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop

/**
 * 桌面 M3E 悬浮小组件状态与持久化。
 *
 * 使用独立命名空间 `cp_player_widget`，避免与主窗口 `cp_player_window` 相互覆盖。
 */
object DesktopWidgetState {
    private const val NAMESPACE = "cp_player_widget"
    private const val KEY_VISIBLE = "desktop.widget.visible"
    private const val KEY_PRESET = "desktop.widget.preset"
    private const val KEY_ALWAYS_ON_TOP = "desktop.widget.always_on_top"
    private const val KEY_POS_X = "desktop.widget.pos_x"
    private const val KEY_POS_Y = "desktop.widget.pos_y"

    private val _isVisible = MutableStateFlow(loadBoolean(KEY_VISIBLE, default = false))
    val isVisibleFlow: StateFlow<Boolean> = _isVisible.asStateFlow()
    val isVisible: Boolean
        get() = _isVisible.value

    private val _preset = MutableStateFlow(loadPreset())
    val presetFlow: StateFlow<WidgetSizePreset> = _preset.asStateFlow()

    private val _alwaysOnTop = MutableStateFlow(loadBoolean(KEY_ALWAYS_ON_TOP, default = true))
    val alwaysOnTopFlow: StateFlow<Boolean> = _alwaysOnTop.asStateFlow()

    @Volatile
    private var loadedFromDisk = false

    fun ensureLoaded() {
        if (loadedFromDisk) return
        loadedFromDisk = true
        _isVisible.value = loadBoolean(KEY_VISIBLE, default = false)
        _preset.value = loadPreset()
        _alwaysOnTop.value = loadBoolean(KEY_ALWAYS_ON_TOP, default = true)
    }

    fun setVisible(value: Boolean) {
        _isVisible.value = value
        saveString(KEY_VISIBLE, value.toString())
    }

    fun setPreset(preset: WidgetSizePreset) {
        _preset.value = preset
        saveString(KEY_PRESET, preset.storageKey)
    }

    fun setAlwaysOnTop(value: Boolean) {
        _alwaysOnTop.value = value
        saveString(KEY_ALWAYS_ON_TOP, value.toString())
    }

    internal fun loadPosition(size: DpSize): WindowPosition {
        val rawX = runCatching { storage().getString(KEY_POS_X)?.toFloatOrNull() }.getOrNull()
        val rawY = runCatching { storage().getString(KEY_POS_Y)?.toFloatOrNull() }.getOrNull()
        val work = runCatching { TaoPrimaryDisplay.workAreaDp() }.getOrNull()
        if (rawX != null && rawY != null) {
            if (work == null) return WindowPosition(rawX.dp, rawY.dp)
            val maxX = (work.width.value - size.width.value).coerceAtLeast(0f)
            val maxY = (work.height.value - size.height.value).coerceAtLeast(0f)
            return WindowPosition(rawX.coerceIn(0f, maxX).dp, rawY.coerceIn(0f, maxY).dp)
        }
        return if (work != null) {
            val margin = 24f
            val x = (work.width.value - size.width.value - margin).coerceAtLeast(0f)
            val y = (work.height.value - size.height.value - margin).coerceAtLeast(0f)
            WindowPosition(x.dp, y.dp)
        } else {
            WindowPosition(Alignment.BottomEnd)
        }
    }

    internal fun savePosition(position: WindowPosition) {
        if (position !is WindowPosition.Absolute) return
        saveString(KEY_POS_X, position.x.value.toString())
        saveString(KEY_POS_Y, position.y.value.toString())
    }

    private fun storage() = defaultSettingsStorage(namespace = NAMESPACE)

    private fun loadBoolean(key: String, default: Boolean): Boolean = runCatching {
        storage().getString(key)?.toBooleanStrictOrNull()
    }.getOrNull() ?: default

    private fun loadPreset(): WidgetSizePreset = runCatching {
        WidgetSizePreset.fromStorageKey(storage().getString(KEY_PRESET))
    }.getOrDefault(WidgetSizePreset.CONTROL_CARD)

    private fun saveString(key: String, value: String) {
        runCatching { storage().putString(key, value) }
    }
}

internal fun WidgetSizePreset.desktopDpSize(): DpSize = when (this) {
    WidgetSizePreset.COMPACT_BAR -> DpSize(404.dp, 112.dp)
    WidgetSizePreset.CONTROL_CARD -> DpSize(376.dp, 220.dp)
    WidgetSizePreset.SQUARE_TILE -> DpSize(228.dp, 228.dp)
}

/**
 * 桌面 M3E 悬浮小组件宿主。
 *
 * 挂载在 `DecoratedWindow` 主窗口同级组合内：主窗口隐藏到托盘后，小组件窗口仍可独立留驻桌面。
 */
@Composable
fun DesktopNowPlayingWidgetHost(
    onShowMainWindow: () -> Unit,
) {
    LaunchedEffect(Unit) {
        DesktopWidgetState.ensureLoaded()
        NowPlayingWidgetCoordinator.start()
    }
    val visible by DesktopWidgetState.isVisibleFlow.collectAsState()
    if (visible) {
        DesktopNowPlayingWidgetWindow(
            onShowMainWindow = onShowMainWindow,
            onClose = { DesktopWidgetState.setVisible(false) },
        )
    }
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun DesktopNowPlayingWidgetWindow(
    onShowMainWindow: () -> Unit,
    onClose: () -> Unit,
) {
    val preset by DesktopWidgetState.presetFlow.collectAsState()
    val alwaysOnTop by DesktopWidgetState.alwaysOnTopFlow.collectAsState()
    val targetSize = remember(preset) { preset.desktopDpSize() }
    val initialPos = remember { DesktopWidgetState.loadPosition(targetSize) }
    val windowState = rememberWindowState(
        size = targetSize,
        position = initialPos,
    )

    DecoratedWindow(
        onCloseRequest = onClose,
        state = windowState,
        title = "CPPlayer Widget",
        icon = AppWindowIcon.painter,
        alwaysOnTop = alwaysOnTop,
        resizable = false,
        undecorated = true,
        onKeyEvent = { false },
        minimumSize = targetSize,
    ) {
        val nucleusWindow = LocalNucleusWindow.current
        LaunchedEffect(targetSize, nucleusWindow) {
            windowState.size = targetSize
            runCatching { nucleusWindow?.setMinimumSize(targetSize) }
        }
        LaunchedEffect(Unit) {
            if (desktopPlatform() != "windows") return@LaunchedEffect
            repeat(12) {
                WindowsWindowCorners.applyRoundCorners(force = true)
                delay(120L)
            }
        }
        LaunchedEffect(Unit) {
            snapshotFlow { windowState.position }
                .drop(1)
                .distinctUntilChanged()
                .collectLatest { pos ->
                    delay(400L)
                    DesktopWidgetState.savePosition(pos)
                }
        }

        AppTheme {
            MiniPlayerCoverThemeHost {
                DesktopWidgetContent(
                    preset = preset,
                    alwaysOnTop = alwaysOnTop,
                    onCyclePreset = { DesktopWidgetState.setPreset(preset.next()) },
                    onTogglePin = { DesktopWidgetState.setAlwaysOnTop(!alwaysOnTop) },
                    onOpenMainWindow = onShowMainWindow,
                    onClose = onClose,
                )
            }
        }
    }
}
