package cp.player.core.playback

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import cp.player.core.monitor.AppLog
import cp.player.core.util.SettingsStorage
import cp.player.core.util.defaultSettingsStorage

/**
 * Android 端统一音频焦点控制器，同时服务于 [Media3PlatformPlayer] 与 [cp.player.core.playback.flick.FlickPlatformPlayer]。
 *
 * 通过禁用 ExoPlayer 内置焦点托管并统一收口至本控制器，保证两种内核在「标准 / 严格暂停 / 不自动续播 /
 * 伴音降音 / 忽略焦点 / 自定义规则」下的行为完全一致，且降音倍率不污染用户音量或淡入淡出曲线。
 */
internal class AndroidAudioFocusController(
    context: Context,
    private val storage: SettingsStorage = defaultSettingsStorage(),
    private val mainHandler: Handler = Handler(Looper.getMainLooper()),
    private val isActivelyPlaying: () -> Boolean,
    private val onPauseByFocus: (permanent: Boolean) -> Unit,
    private val onResumeByFocus: () -> Unit,
    private val onDuckGainChanged: (Float) -> Unit,
) {
    companion object {
        private const val TAG = "AndroidAudioFocus"
    }

    private val audioManager = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val lock = Any()
    private val stateMachine = AndroidAudioFocusPolicyStateMachine()
    private var audioFocusRequest: AudioFocusRequest? = null

    val currentDuckGain: Float
        get() = synchronized(lock) { stateMachine.currentDuckGain }

    private val audioFocusChangeListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        val event = when (focusChange) {
            AudioManager.AUDIOFOCUS_LOSS -> AndroidAudioFocusPolicyStateMachine.FocusChangeEvent.LOSS
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT ->
                AndroidAudioFocusPolicyStateMachine.FocusChangeEvent.LOSS_TRANSIENT
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK ->
                AndroidAudioFocusPolicyStateMachine.FocusChangeEvent.LOSS_TRANSIENT_CAN_DUCK
            AudioManager.AUDIOFOCUS_GAIN -> AndroidAudioFocusPolicyStateMachine.FocusChangeEvent.GAIN
            else -> return@OnAudioFocusChangeListener
        }
        val config = AndroidAudioFocusSettings.read(storage)
        val playing = isActivelyPlaying()
        val reaction = synchronized(lock) {
            stateMachine.onFocusChange(
                event = event,
                config = config,
                isCurrentlyPlaying = playing,
            )
        }
        Log.d(
            TAG,
            "onAudioFocusChange($focusChange, preset=${config.preset}, playing=$playing) -> $reaction",
        )
        AppLog.i(
            AppLog.Category.AUDIO,
            TAG,
            "onAudioFocusChange($focusChange, preset=${config.preset}, playing=$playing) -> pause=${reaction.shouldPause}, resume=${reaction.shouldResume}, perm=${reaction.isPermanentLoss}",
        )
        if (reaction.volumeChanged) {
            dispatchOnMain { onDuckGainChanged(reaction.duckGain) }
        }
        if (reaction.shouldPause) {
            dispatchOnMain { onPauseByFocus(reaction.isPermanentLoss) }
        } else if (reaction.shouldResume) {
            dispatchOnMain { onResumeByFocus() }
        }
    }

    /**
     * 起播或恢复前按当前用户策略申请音频焦点。
     *
     * 若用户启用了「忽略音频焦点 / 混音共存」，直接返回 `true` 且不打断其他应用。
     */
    fun requestAudioFocus(): Boolean {
        val config = AndroidAudioFocusSettings.read(storage)
        val shouldRequest = synchronized(lock) {
            stateMachine.shouldRequestSystemFocus(config)
        }
        if (!shouldRequest) return true

        val am = audioManager ?: return true
        val res = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build(),
                )
                .setOnAudioFocusChangeListener(audioFocusChangeListener, mainHandler)
                .setAcceptsDelayedFocusGain(false)
                // 始终将 CAN_DUCK 交由监听器按用户配置裁决（暂停/降音比例/忽略），
                // 避免系统层静默降音导致「严格暂停」或「忽略焦点」失效。
                .setWillPauseWhenDucked(true)
                .build()
            synchronized(lock) {
                audioFocusRequest = req
            }
            am.requestAudioFocus(req)
        } else {
            @Suppress("DEPRECATION")
            am.requestAudioFocus(
                audioFocusChangeListener,
                AudioManager.STREAM_MUSIC,
                AudioManager.AUDIOFOCUS_GAIN,
            )
        }

        val granted = (res == AudioManager.AUDIOFOCUS_REQUEST_GRANTED)
        synchronized(lock) {
            stateMachine.onFocusRequestResult(granted)
            if (!granted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                audioFocusRequest = null
            }
        }
        if (!granted) {
            Log.w(TAG, "requestAudioFocus denied/failed: result=$res")
            AppLog.w(AppLog.Category.AUDIO, TAG, "requestAudioFocus denied/failed: result=$res")
        } else {
            Log.i(TAG, "requestAudioFocus granted")
            AppLog.i(AppLog.Category.AUDIO, TAG, "requestAudioFocus granted")
        }
        return granted
    }

    /** 用户显式暂停、停止或硬件拔出暂停时归还音频焦点并恢复降音倍率。 */
    fun onUserPauseOrStop() {
        val volChanged = synchronized(lock) {
            stateMachine.onUserPauseOrStop()
        }
        abandonSystemAudioFocus()
        if (volChanged) {
            dispatchOnMain { onDuckGainChanged(1.0f) }
        }
    }

    /** 用户在设置页更改音频焦点规则后立即生效。 */
    fun reloadConfig() {
        val config = AndroidAudioFocusSettings.read(storage)
        val playing = isActivelyPlaying()
        val reaction = synchronized(lock) {
            stateMachine.onConfigChanged(config, isCurrentlyPlaying = playing)
        }
        if (reaction.shouldAbandonSystemFocus) {
            abandonSystemAudioFocus()
        }
        if (reaction.volumeChanged) {
            dispatchOnMain { onDuckGainChanged(reaction.duckGain) }
        }
        if (reaction.shouldRequestSystemFocus) {
            requestAudioFocus()
        }
    }

    /** 释放播放器时彻底放弃焦点并复位内部状态。 */
    fun release() {
        synchronized(lock) {
            stateMachine.reset()
        }
        abandonSystemAudioFocus()
    }

    private fun abandonSystemAudioFocus() {
        val am = audioManager ?: return
        val req = synchronized(lock) {
            audioFocusRequest.also { audioFocusRequest = null }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            req?.let { runCatching { am.abandonAudioFocusRequest(it) } }
        } else {
            @Suppress("DEPRECATION")
            runCatching { am.abandonAudioFocus(audioFocusChangeListener) }
        }
    }

    private fun dispatchOnMain(block: () -> Unit) {
        if (Looper.myLooper() == mainHandler.looper) {
            block()
        } else {
            mainHandler.post(block)
        }
    }
}
