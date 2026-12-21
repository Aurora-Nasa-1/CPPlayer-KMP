package cp.player.core.recognition

import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable

/**
 * 网易云听歌识曲（`/api/music/audio/match`）返回的单条候选歌曲匹配结果。
 */
@Serializable
data class RecognizedSongMatch(
    val songId: Long,
    val title: String,
    val artist: String,
    val album: String = "",
    val coverUrl: String? = null,
    val durationMs: Long = 0L,
    /** 识别片段在原曲中的起始偏移（毫秒）。 */
    val startTimeMs: Long = 0L,
    /** 匹配置信度 / 分数（上游有返回时保留）。 */
    val score: Double? = null,
)

/**
 * 听歌识曲一次请求的完整返回。
 */
sealed interface AudioRecognitionResult {
    data class Matched(val matches: List<RecognizedSongMatch>) : AudioRecognitionResult
    data object NoMatch : AudioRecognitionResult
    data class Error(val message: String, val httpStatus: Int? = null) : AudioRecognitionResult
}

/**
 * 音频指纹提取器契约（对应网易云 `algorithmCode=shazam_v2` 的 `audioFP` 生成）。
 *
 * `reference/netease-module-rust`（含 `cria`）仅实现了云端 `/api/music/audio/match` 查询，
 * 不包含官方 `afp.wasm` / `shazam_v2` 指纹提取算法。宿主侧通过该接口解耦采集与指纹算法，
 * 后续可按需接入开源 `afp` 实现或外部插件，或直接使用手动传入的 `audioFP` 进行查询。
 */
interface AudioFingerprintExtractor {
    /** 提取算法标识，默认对应网易云 `shazam_v2`。 */
    val algorithmCode: String get() = "shazam_v2"

    /** 当前提取器是否已就绪（false 表示需要用户提供外部指纹或接入 AFP 引擎）。 */
    val isAvailable: Boolean

    /**
     * 将 8kHz 单声道归一化 PCM（范围 `[-1f, 1f]`）转换为可发往 `/audio/match` 的 `audioFP` 字符串。
     * 返回 null 表示无法提取或未实现。
     */
    fun extract(pcm8kMono: FloatArray, durationSec: Float): String?
}

/**
 * 尚未接入 AFP 指纹算法时的默认占位实现。
 */
object UnavailableFingerprintExtractor : AudioFingerprintExtractor {
    override val isAvailable: Boolean = false
    override fun extract(pcm8kMono: FloatArray, durationSec: Float): String? = null
}

/**
 * 录音采集结果。
 */
data class RecordedAudioClip(
    val sampleRateHz: Int,
    val pcmMono: FloatArray,
    val durationSec: Float,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is RecordedAudioClip) return false
        return sampleRateHz == other.sampleRateHz &&
            durationSec == other.durationSec &&
            pcmMono.contentEquals(other.pcmMono)
    }

    override fun hashCode(): Int {
        var result = sampleRateHz
        result = 31 * result + pcmMono.contentHashCode()
        result = 31 * result + durationSec.hashCode()
        return result
    }
}

/**
 * 跨平台麦克风录音采集器。
 *
 * - 桌面端使用 `javax.sound.sampled.TargetDataLine` 采集 8kHz 16-bit 单声道 PCM。
 * - Android 端使用 `android.media.AudioRecord` 采集 8kHz 16-bit 单声道 PCM（需 `RECORD_AUDIO` 权限）。
 */
interface PlatformAudioRecorder {
    /** 当前实时输入振幅（归一化到 `0f..1f`），供 M3E 波形动画驱动。 */
    val amplitude: StateFlow<Float>

    /** 是否正在录音。 */
    val isRecording: StateFlow<Boolean>

    /** 平台录音设备是否可用。 */
    fun isSupported(): Boolean

    /** 开始录制（目标时长默认 6 秒，符合网易云 2..16 秒采样窗口）。 */
    suspend fun record(maxDurationMs: Long = 6_000L): Result<RecordedAudioClip>

    /** 主动提前结束当前录音并返回已采集片段。 */
    fun stop()
}

expect fun createPlatformAudioRecorder(): PlatformAudioRecorder
