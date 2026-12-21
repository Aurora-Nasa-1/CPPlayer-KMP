package cp.player.core.recognition

import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/**
 * 将 AFP 明文压缩（zlib level 6）、PKCS#7 填充并用 AES-128-ECB 加密。
 */
expect fun encryptAfpPlaintext(plain: ByteArray): ByteArray

/**
 * 网易云 `shazam_v2` 音频指纹提取器（纯 Kotlin，无需 WebAssembly 或外部二进制）。
 *
 * 自动按服务端时长桶 `{2, 3, 4, 6, 9, 12, 15}` 选择合适的 `duration` 参数与裁剪/补零长度。
 */
class NeteaseShazamV2Extractor : AudioFingerprintExtractor {
    override val algorithmCode: String = NeteaseAudioMatchClient.DEFAULT_ALGORITHM_CODE
    override val isAvailable: Boolean = true

    override fun extract(pcm8kMono: FloatArray, durationSec: Float): String? {
        return extractAdaptive(pcm8kMono, NeteaseAfpCore.SAMPLE_RATE)?.audioFp
    }

    /**
     * 自适应提取音频指纹，同时返回应当提交给 `/api/music/audio/match` 的整数 `duration` 桶。
     */
    @OptIn(ExperimentalEncodingApi::class)
    fun extractAdaptive(
        pcm: FloatArray,
        sampleRate: Int,
        offsetSec: Double = 0.0,
    ): AdaptiveFingerprintResult? {
        if (sampleRate <= 0 || pcm.isEmpty() || offsetSec.isNaN() || offsetSec.isInfinite() || offsetSec < 0.0) {
            return null
        }
        val availableSec = (pcm.size.toDouble() / sampleRate.toDouble()) - offsetSec
        val plan = NeteaseAfpCore.chooseAdaptivePlan(availableSec) ?: return null
        val targetSamples = (plan.usedSeconds * NeteaseAfpCore.SAMPLE_RATE).toInt()
        val resampled = NeteaseAfpCore.resampleTo8k(pcm, sampleRate, offsetSec, targetSamples)
        val plain = NeteaseAfpCore.buildPlaintextFromPcm(resampled) ?: return null
        val encrypted = encryptAfpPlaintext(plain)
        if (encrypted.size <= 64) return null
        return AdaptiveFingerprintResult(
            audioFp = Base64.encode(encrypted),
            formDurationSec = plan.formDuration.toFloat(),
            usedSeconds = plan.usedSeconds.toFloat(),
            action = plan.action,
        )
    }

    data class AdaptiveFingerprintResult(
        val audioFp: String,
        val formDurationSec: Float,
        val usedSeconds: Float,
        val action: String,
    )
}
