package cp.player.core.playback

/**
 * 纯跨平台 Android 音频焦点策略状态机。
 *
 * 抽离系统 `AudioManager` 细节，使 Media3 与 FlickEngine 共用同一套可单元测试的决策规则：
 * - 支持「忽略焦点（混音共存）」：不申请也不响应系统焦点；
 * - 区分永久失焦、短暂失焦与可降音打断三类事件的动作；
 * - 降音倍率与用户音量解耦：不会污染 UI 音量滑杆或淡入淡出曲线；
 * - 用户显式暂停/停止时清除自动续播与降音残留，避免焦点恢复时误播。
 */
internal class AndroidAudioFocusPolicyStateMachine {

    enum class FocusChangeEvent {
        LOSS,
        LOSS_TRANSIENT,
        LOSS_TRANSIENT_CAN_DUCK,
        GAIN,
    }

    data class FocusReaction(
        val shouldPause: Boolean = false,
        val isPermanentLoss: Boolean = false,
        val shouldResume: Boolean = false,
        val duckGain: Float = 1.0f,
        val volumeChanged: Boolean = false,
    )

    data class ConfigReloadReaction(
        val shouldAbandonSystemFocus: Boolean = false,
        val shouldRequestSystemFocus: Boolean = false,
        val duckGain: Float = 1.0f,
        val volumeChanged: Boolean = false,
    )

    var hasAudioFocus: Boolean = false
        private set

    var pausedByFocusLoss: Boolean = false
        private set

    var isDucked: Boolean = false
        private set

    var currentDuckGain: Float = 1.0f
        private set

    private var activeDuckSource: FocusChangeEvent? = null

    /** 起播/恢复前判断是否需要向系统申请音频焦点。返回 `false` 时可直接开播（已持有焦点或焦点管理已关闭）。 */
    fun shouldRequestSystemFocus(config: AndroidAudioFocusConfig): Boolean {
        if (!config.enabled) return false
        return !hasAudioFocus
    }

    /** 记录向系统申请音频焦点的结果。 */
    fun onFocusRequestResult(granted: Boolean) {
        hasAudioFocus = granted
        if (granted) {
            pausedByFocusLoss = false
        }
    }

    /**
     * 用户显式暂停、停止或硬件拔出暂停。
     * 返回是否因清理降音态而需要刷新输出音量。
     */
    fun onUserPauseOrStop(): Boolean {
        pausedByFocusLoss = false
        hasAudioFocus = false
        return clearDucking()
    }

    /** 释放播放器时重置全部内部状态。 */
    fun reset() {
        pausedByFocusLoss = false
        hasAudioFocus = false
        clearDucking()
    }

    /**
     * 设置页实时修改音频焦点配置后的状态协调。
     */
    fun onConfigChanged(
        config: AndroidAudioFocusConfig,
        isCurrentlyPlaying: Boolean,
    ): ConfigReloadReaction {
        if (!config.enabled) {
            pausedByFocusLoss = false
            val shouldAbandon = hasAudioFocus
            hasAudioFocus = false
            val volChanged = clearDucking()
            return ConfigReloadReaction(
                shouldAbandonSystemFocus = shouldAbandon,
                shouldRequestSystemFocus = false,
                duckGain = 1.0f,
                volumeChanged = volChanged,
            )
        }

        var volChanged = false
        val duckSource = activeDuckSource
        if (isDucked && duckSource != null) {
            val actionForActiveDuck = when (duckSource) {
                FocusChangeEvent.LOSS_TRANSIENT -> config.transientLossAction
                FocusChangeEvent.LOSS_TRANSIENT_CAN_DUCK -> config.duckLossAction
                else -> AudioFocusTransientAction.IGNORE
            }
            if (actionForActiveDuck == AudioFocusTransientAction.DUCK) {
                val targetGain = config.duckGain
                if (currentDuckGain != targetGain) {
                    currentDuckGain = targetGain
                    volChanged = true
                }
            } else {
                volChanged = clearDucking()
            }
        }

        val shouldRequest = isCurrentlyPlaying && !hasAudioFocus
        return ConfigReloadReaction(
            shouldAbandonSystemFocus = false,
            shouldRequestSystemFocus = shouldRequest,
            duckGain = currentDuckGain,
            volumeChanged = volChanged,
        )
    }

    /**
     * 处理系统下发的音频焦点变化事件。
     */
    fun onFocusChange(
        event: FocusChangeEvent,
        config: AndroidAudioFocusConfig,
        isCurrentlyPlaying: Boolean,
    ): FocusReaction {
        if (!config.enabled) {
            return FocusReaction(duckGain = currentDuckGain)
        }

        return when (event) {
            FocusChangeEvent.LOSS -> {
                hasAudioFocus = false
                pausedByFocusLoss = false
                val volChanged = clearDucking()
                when (config.permanentLossAction) {
                    AudioFocusPermanentAction.PAUSE -> FocusReaction(
                        shouldPause = isCurrentlyPlaying || volChanged,
                        isPermanentLoss = true,
                        duckGain = 1.0f,
                        volumeChanged = volChanged,
                    )
                    AudioFocusPermanentAction.IGNORE -> FocusReaction(
                        shouldPause = false,
                        isPermanentLoss = false,
                        duckGain = 1.0f,
                        volumeChanged = volChanged,
                    )
                }
            }

            FocusChangeEvent.LOSS_TRANSIENT -> {
                handleTransient(
                    event = event,
                    action = config.transientLossAction,
                    targetDuckGain = config.duckGain,
                    isCurrentlyPlaying = isCurrentlyPlaying,
                )
            }

            FocusChangeEvent.LOSS_TRANSIENT_CAN_DUCK -> {
                handleTransient(
                    event = event,
                    action = config.duckLossAction,
                    targetDuckGain = config.duckGain,
                    isCurrentlyPlaying = isCurrentlyPlaying,
                )
            }

            FocusChangeEvent.GAIN -> {
                hasAudioFocus = true
                val shouldResume = pausedByFocusLoss
                pausedByFocusLoss = false
                val volChanged = clearDucking()
                FocusReaction(
                    shouldResume = shouldResume,
                    duckGain = 1.0f,
                    volumeChanged = volChanged,
                )
            }
        }
    }

    private fun handleTransient(
        event: FocusChangeEvent,
        action: AudioFocusTransientAction,
        targetDuckGain: Float,
        isCurrentlyPlaying: Boolean,
    ): FocusReaction {
        return when (action) {
            AudioFocusTransientAction.PAUSE_AND_RESUME -> {
                hasAudioFocus = false
                val wasDucked = clearDucking()
                if (isCurrentlyPlaying || wasDucked) {
                    pausedByFocusLoss = true
                    FocusReaction(
                        shouldPause = true,
                        isPermanentLoss = false,
                        duckGain = 1.0f,
                        volumeChanged = wasDucked,
                    )
                } else {
                    FocusReaction(duckGain = 1.0f, volumeChanged = false)
                }
            }

            AudioFocusTransientAction.PAUSE_ONLY -> {
                hasAudioFocus = false
                pausedByFocusLoss = false
                val wasDucked = clearDucking()
                FocusReaction(
                    shouldPause = isCurrentlyPlaying || wasDucked,
                    isPermanentLoss = true,
                    duckGain = 1.0f,
                    volumeChanged = wasDucked,
                )
            }

            AudioFocusTransientAction.DUCK -> {
                // 保持当前持有焦点标记，避免降音期间切歌重复抢占，但仍保留监听以在 GAIN 时恢复音量。
                pausedByFocusLoss = false
                if (isCurrentlyPlaying || isDucked) {
                    isDucked = true
                    activeDuckSource = event
                    val changed = currentDuckGain != targetDuckGain
                    currentDuckGain = targetDuckGain
                    FocusReaction(
                        duckGain = currentDuckGain,
                        volumeChanged = changed,
                    )
                } else {
                    FocusReaction(duckGain = currentDuckGain)
                }
            }

            AudioFocusTransientAction.IGNORE -> {
                pausedByFocusLoss = false
                val volChanged = clearDucking()
                FocusReaction(
                    duckGain = 1.0f,
                    volumeChanged = volChanged,
                )
            }
        }
    }

    private fun clearDucking(): Boolean {
        val wasDucked = isDucked || currentDuckGain != 1.0f
        isDucked = false
        activeDuckSource = null
        currentDuckGain = 1.0f
        return wasDucked
    }
}
