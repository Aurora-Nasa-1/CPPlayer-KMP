package cp.player.app.platform.floatinglyrics

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.content.ContextCompat
import cp.player.app.lyrics.floating.FloatingLyricsConfig
import cp.player.app.platform.ctxOrNull
import cp.player.core.lyricpush.LyricPushFrame
import cp.player.core.util.defaultSettingsStorage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Android 悬浮歌词桥接层：维护跨组件共享的最新歌词帧与配置，
 * 并负责权限检测、系统授权页跳转与前台服务启停。
 */
internal object AndroidFloatingLyricsBridge {
    private const val TAG = "FloatingLyricsBridge"
    private const val KEY_POS_X = "android.lyrics.pos_x"
    private const val KEY_POS_Y = "android.lyrics.pos_y"

    private val _config = MutableStateFlow(FloatingLyricsConfig())
    val configFlow: StateFlow<FloatingLyricsConfig> = _config.asStateFlow()

    private val _frame = MutableStateFlow<LyricPushFrame?>(null)
    val frameFlow: StateFlow<LyricPushFrame?> = _frame.asStateFlow()

    private val _resetPositionToken = MutableStateFlow(0L)
    val resetPositionToken: StateFlow<Long> = _resetPositionToken.asStateFlow()

    @Volatile
    private var contextRef: Context? = null

    val isEnabled: Boolean
        get() = _config.value.enabled

    fun attachContext(context: Context) {
        contextRef = context.applicationContext
    }

    private fun appContext(): Context? = contextRef ?: ctxOrNull?.applicationContext

    fun hasOverlayPermission(context: Context? = appContext()): Boolean {
        val ctx = context ?: return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            runCatching { Settings.canDrawOverlays(ctx) }.getOrDefault(false)
        } else {
            true
        }
    }

    fun requestOverlayPermission(context: Context? = appContext()) {
        val ctx = context ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:${ctx.packageName}"),
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val started = runCatching { ctx.startActivity(intent); true }.getOrDefault(false)
            if (!started) {
                runCatching {
                    ctx.startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                            data = Uri.parse("package:${ctx.packageName}")
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        },
                    )
                }
            }
        }
    }

    fun onFrame(frame: LyricPushFrame) {
        _frame.value = frame
    }

    fun applyConfig(config: FloatingLyricsConfig) {
        val clean = config.sanitized()
        _config.value = clean
        val ctx = appContext() ?: return
        if (clean.enabled && hasOverlayPermission(ctx)) {
            startService(ctx)
        } else {
            stopService(ctx)
        }
    }

    fun resetPosition() {
        runCatching {
            val s = defaultSettingsStorage(namespace = FloatingLyricsConfig.NAMESPACE)
            s.remove(KEY_POS_X)
            s.remove(KEY_POS_Y)
        }
        _resetPositionToken.value += 1L
    }

    fun loadPosition(): Pair<Int, Int>? = runCatching {
        val s = defaultSettingsStorage(namespace = FloatingLyricsConfig.NAMESPACE)
        val x = s.getString(KEY_POS_X)?.toIntOrNull()
        val y = s.getString(KEY_POS_Y)?.toIntOrNull()
        if (x != null && y != null) x to y else null
    }.getOrNull()

    fun savePosition(x: Int, y: Int) {
        runCatching {
            val s = defaultSettingsStorage(namespace = FloatingLyricsConfig.NAMESPACE)
            s.putString(KEY_POS_X, x.toString())
            s.putString(KEY_POS_Y, y.toString())
        }
    }

    fun startService(context: Context) {
        val intent = Intent(context, AndroidFloatingLyricsService::class.java).apply {
            action = AndroidFloatingLyricsService.ACTION_START
        }
        runCatching {
            ContextCompat.startForegroundService(context, intent)
        }.onFailure {
            Log.w(TAG, "Unable to start AndroidFloatingLyricsService", it)
        }
    }

    fun stopService(context: Context) {
        runCatching {
            context.stopService(Intent(context, AndroidFloatingLyricsService::class.java))
        }.onFailure {
            Log.w(TAG, "Unable to stop AndroidFloatingLyricsService", it)
        }
    }
}
