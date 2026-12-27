package cp.player.core.playback

import cp.player.core.playback.smartmix.CrossfadeBlendProfile
import cp.player.core.playback.smartmix.SmartMixPlan
import cp.player.core.util.SettingsStorage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.concurrent.Volatile

/**
 * 音频平滑过渡与淡入淡出协同组件。
 *
 * 职责：
 * 1. 维护用户真实音量（[userVolume]）作为唯一事实源，防止淡出残值污染用户设置。
 * 2. 管理切歌淡入与曲末淡出斜坡（[FadeRunner]）。
 * 3. 监听播放进度并在曲末（或智能混音计算出的尾奏切出点）触发平滑淡出，且保证单曲内不重复触发。
 * 4. 在启用原生双源交叉淡化时下发时长与曲线并在引擎确认起手后让位。
 */
internal class PlaybackFadeController(
    private val platform: PlatformPlayer,
    private val scope: CoroutineScope,
    private val fadeSettings: SettingsStorage? = null,
) {
    @Volatile
    var userVolume: Float = 1f
        private set

    @Volatile
    var fadeConfig: FadeConfig = fadeSettings?.let { FadeSettings.read(it) } ?: FadeConfig.OFF
        private set

    @Volatile
    var activeSmartMixPlan: SmartMixPlan? = null
        private set

    @Volatile
    private var pendingFadeInPlan: SmartMixPlan? = null

    @Volatile
    private var fadeOutStartedFor: String? = null

    /**
     * 引擎自己能做真交叉淡化（双解码源重叠）时，宿主的音量斜坡必须**完全让位**。
     *
     * 两套机制同时改音量会「淡出两次」，而且引擎那套还会自己起下一个源，
     * 宿主再补一次 fade-in 只会把它压掉。所以这里不是「优先级」而是**互斥**：
     * native 模式下 3. 的曲末淡出、切歌淡入全部 no-op，音量始终等于 [userVolume]。
     *
     * ⚠️ 判据是 [PlatformPlayer.nativeCrossfadeReady] 而不是静态能力位
     * [PlatformPlayer.supportsNativeCrossfade]：
     * 引擎的真交叉淡化要求「本曲剩余时长 ≤ 淡化时长」，而剩余时长来自引擎自报的总长。
     * 总长拿不到（`n_frames` 缺失的网络流）或下一首没排进引擎时，引擎那套**一次都不会触发**；
     * 此时若还让位，就等于「开关开着、两套机制都不跑」—— 用户看到的就是完全不生效。
     * 这种情况下退回宿主的单播放器斜坡，至少听感上是对的（见 [FadeConfig] 的 KDoc）。
     *
     * 用 getter 而不是构造时快照：引擎可能在设置页读能力位之后才完成 init/拿到总长。
     */
    private val useNativeCrossfade: Boolean
        get() = platform.supportsNativeCrossfade && platform.nativeCrossfadeReady

    /**
     * 引擎是否已经**真正起手**双源交叉淡化（收到 crossfading 事件）。
     *
     * 与 [useNativeCrossfade] 的「武装前提」不同：ready 只代表已排下一首、管线允许，
     * 但未知总长 / 解码器 EOF 前引擎可能一直不触发；在那之前宿主保留自己的时长兜底斜坡，
     * 只有本标志为 true 才完全让位，避免两套音量曲线叠加，也避免引擎不触发时完全没有淡出。
     * 每次换曲 / 重新准备 / 关闭淡化都会复位，下一首重新走「兜底 → 事件交接」。
     */
    @Volatile
    private var nativeCrossfadeActive = false

    @Volatile
    private var outputGainMultiplier: Float = 1f

    private fun applyScaledVolume(baseVolume: Float) {
        platform.setVolume((baseVolume * outputGainMultiplier).coerceIn(0f, 1f))
    }

    private fun applyFadeEnvelopeVolume(baseVolume: Float) {
        val clamped = baseVolume.coerceIn(0f, 1f)
        val fadeRatio = if (userVolume > 1e-4f) (clamped / userVolume).coerceIn(0f, 1f) else 1f
        platform.setFadeGain(fadeRatio)
        applyScaledVolume(clamped)
    }

    private fun effectiveBlendProfile(config: FadeConfig, plan: SmartMixPlan?): CrossfadeBlendProfile {
        if (!config.crossfadeEnhanced) return CrossfadeBlendProfile.OFF
        return if (config.smartMixEnabled && plan != null) {
            plan.blendProfile
        } else {
            CrossfadeBlendProfile.STANDARD
        }
    }

    private fun dispatchNativeCrossfadeEnhancement(config: FadeConfig, plan: SmartMixPlan?) {
        val profile = effectiveBlendProfile(config, plan)
        platform.setNativeCrossfadeEnhancement(
            smartMode = config.smartMixEnabled && config.crossfadeEnhanced,
            equalPowerBlend = profile.equalPowerBlend,
            multibandAmount = profile.multibandAmount,
            filterSweepAmount = profile.filterSweepAmount,
            reverbTailAmount = profile.reverbTailAmount,
            dynamicDuckingAmount = profile.dynamicDuckingAmount,
        )
    }

    private val fadeRunner: FadeRunner = FadeRunner(
        scope = scope,
        apply = { v -> applyFadeEnvelopeVolume(v) },
    )

    init {
        if (fadeConfig.enabled) {
            platform.setNativeCrossfade(true, fadeConfig.durationMsClamped.toLong())
            if (fadeConfig.curve != MixCurve.AUTO) {
                platform.setNativeCrossfadeCurve(fadeConfig.curve.nativeCode)
            }
            dispatchNativeCrossfadeEnhancement(fadeConfig, activeSmartMixPlan)
        }
        scope.launch {
            platform.nativeCrossfadeStartedEvents.collect { onNativeCrossfadeStarted() }
        }
    }

    private fun effectiveNativeDurationMs(config: FadeConfig, plan: SmartMixPlan?): Long {
        if (config.smartMixEnabled && plan != null) return plan.nativeDurationMs.toLong()
        return config.durationMsClamped.toLong()
    }

    private fun effectiveNativeCurveCode(config: FadeConfig, plan: SmartMixPlan?): Int {
        if (config.smartMixEnabled && plan != null) return plan.curve.nativeCode
        return if (config.curve == MixCurve.AUTO) MixCurve.EQUAL_POWER.nativeCode else config.curve.nativeCode
    }

    private fun effectiveHostCurve(config: FadeConfig, plan: SmartMixPlan?): FadeCurve.Curve {
        if (config.smartMixEnabled && plan != null) return plan.curve.toFadeCurve()
        return if (config.curve == MixCurve.AUTO) FadeCurve.DEFAULT else config.curve.toFadeCurve()
    }

    fun setOutputGainMultiplier(multiplier: Float) {
        val safe = multiplier.takeIf { it.isFinite() }?.coerceIn(0.05f, 4f) ?: 1f
        outputGainMultiplier = safe
        applyScaledVolume(userVolume)
    }

    fun applyVolumeRamp(durationMs: Long) {
        val clamped = durationMs.coerceIn(0L, 1500L)
        if (clamped <= 0L) {
            applyScaledVolume(userVolume)
            return
        }
        val target = userVolume
        fadeRunner.start(
            from = 0f,
            to = target,
            durationMs = clamped.toInt(),
            curve = FadeCurve.Curve.SQRT,
        )
    }

    fun setUserVolume(volume: Float): Float {
        val v = volume.coerceIn(0f, 1f)
        userVolume = v
        fadeRunner.cancel()
        platform.setFadeGain(1f)
        applyScaledVolume(v)
        return v
    }

    fun setSmartMixPlan(plan: SmartMixPlan?) {
        activeSmartMixPlan = plan
        val cfg = fadeConfig
        if (!cfg.enabled) return
        if (cfg.smartMixEnabled && plan != null) {
            platform.setNativeCrossfade(true, plan.nativeDurationMs.toLong())
            platform.setNativeCrossfadeCurve(plan.curve.nativeCode)
            dispatchNativeCrossfadeEnhancement(cfg, plan)
        } else if (!cfg.smartMixEnabled) {
            platform.setNativeCrossfade(true, cfg.durationMsClamped.toLong())
            platform.setNativeCrossfadeCurve(effectiveNativeCurveCode(cfg, null))
            dispatchNativeCrossfadeEnhancement(cfg, null)
        }
    }

    fun setFade(config: FadeConfig) {
        fadeConfig = config
        fadeSettings?.let { FadeSettings.write(it, config) }
        val plan = if (config.smartMixEnabled) activeSmartMixPlan else null
        // 配置**始终**下发给引擎（含关闭），即便此刻它不会生效。
        platform.setNativeCrossfade(config.enabled, effectiveNativeDurationMs(config, plan))
        if (config.enabled) {
            platform.setNativeCrossfadeCurve(effectiveNativeCurveCode(config, plan))
            dispatchNativeCrossfadeEnhancement(config, plan)
        }
        if (!config.enabled) {
            fadeRunner.cancel()
            nativeCrossfadeActive = false
            pendingFadeInPlan = null
            platform.setFadeGain(1f)
            platform.setVolume(userVolume)
            return
        }
        if (useNativeCrossfade) {
            fadeRunner.cancel()
            platform.setFadeGain(1f)
            platform.setVolume(userVolume)
        }
    }

    fun onTrackPreparing() {
        fadeRunner.cancel()
        fadeOutStartedFor = null
        nativeCrossfadeActive = false
    }

    /**
     * 引擎确认双源淡化真正开始（StateChanged(crossfading)）。
     */
    fun onNativeCrossfadeStarted() {
        if (!useNativeCrossfade) return
        nativeCrossfadeActive = true
        fadeRunner.cancel()
        fadeOutStartedFor = null
        platform.setFadeGain(1f)
        platform.setVolume(userVolume)
    }

    fun onNativeTrackStarted() {
        fadeRunner.cancel()
        fadeOutStartedFor = null
        nativeCrossfadeActive = false
        pendingFadeInPlan = null
        platform.setFadeGain(1f)
        platform.setVolume(userVolume)
    }

    /**
     * 消费上一首自动衔接留下的「下一曲切入偏移」（用于跳过开头静音/空前奏）。
     * 仅在 `smartMixEnabled` 且与 [mediaId] 精确匹配时返回一次并清空，不影响手动点播或断点续播。
     */
    fun consumePendingIntroOffsetMs(mediaId: String): Long? {
        val plan = pendingFadeInPlan ?: return null
        val cfg = fadeConfig
        if (!cfg.enabled || !cfg.smartMixEnabled) return null
        if (plan.nextMediaId != mediaId) return null
        val offset = plan.fadeInStartOffsetMs
        if (offset < 350L) return null
        // 不清空 pendingFadeInPlan，留给接下来的 startFadeIn() 使用时长与曲线。
        return offset
    }

    /**
     * 在显式重新装载或播放音源前预武装淡入静音。
     */
    fun armFadeIn() {
        val cfg = fadeConfig
        if (!cfg.enabled || !cfg.fadeIn) return
        fadeRunner.cancel()
        platform.setVolume(0f)
    }

    fun startFadeIn() {
        if (useNativeCrossfade) return
        val cfg = fadeConfig
        val plan = pendingFadeInPlan
        pendingFadeInPlan = null
        if (!cfg.enabled || !cfg.fadeIn) {
            fadeRunner.cancel()
            platform.setVolume(userVolume)
            return
        }
        val effectiveDuration = if (cfg.smartMixEnabled && plan != null) {
            plan.durationMs
        } else {
            cfg.durationMsClamped
        }
        val curve = effectiveHostCurve(cfg, plan)
        platform.setVolume(0f)
        fadeRunner.start(
            from = 0f,
            to = userVolume,
            durationMs = effectiveDuration,
            curve = curve,
            onFinished = { platform.setFadeGain(1f) },
        )
    }

    fun maybeStartFadeOut(
        pos: Long,
        durationMs: Long?,
        currentMediaId: String?,
        engineReady: Boolean,
        onOutroTrimFinished: (() -> Unit)? = null,
    ) {
        if (useNativeCrossfade && nativeCrossfadeActive) return
        val cfg = fadeConfig
        if (!cfg.enabled || !cfg.fadeOut) return
        if (!engineReady) return
        if (fadeOutStartedFor == currentMediaId) return
        val total = durationMs ?: return
        if (total <= 0L) return

        val plan = if (cfg.smartMixEnabled) {
            activeSmartMixPlan?.takeIf { it.currentMediaId == currentMediaId }
        } else {
            null
        }

        val targetDurationMs = plan?.durationMs?.toLong() ?: cfg.durationMsClamped.toLong()
        val triggerStartMs = plan?.fadeOutStartMs?.coerceIn(0L, (total - 250L).coerceAtLeast(0L))
            ?: (total - targetDurationMs).coerceAtLeast(0L)

        if (pos < triggerStartMs || pos >= total) return

        fadeOutStartedFor = currentMediaId
        if (plan != null) {
            pendingFadeInPlan = plan
        }
        val remaining = (total - pos).coerceAtLeast(1L)
        val effective = remaining.coerceAtMost(targetDurationMs).toInt()
        val shouldTrimTail = plan != null &&
            onOutroTrimFinished != null &&
            remaining - effective >= 1_200L

        fadeRunner.start(
            from = currentPlatformVolume(),
            to = 0f,
            durationMs = effective,
            curve = effectiveHostCurve(cfg, plan),
            onFinished = if (shouldTrimTail) {
                {
                    if (fadeConfig.enabled && fadeConfig.smartMixEnabled && !nativeCrossfadeActive) {
                        onOutroTrimFinished.invoke()
                    }
                }
            } else {
                null
            },
        )
    }

    private fun currentPlatformVolume(): Float =
        runCatching { platform.getVolume() }.getOrNull()?.coerceIn(0f, 1f) ?: userVolume

    fun cancel() {
        fadeRunner.cancel()
        fadeOutStartedFor = null
        pendingFadeInPlan = null
        platform.setFadeGain(1f)
    }
}
