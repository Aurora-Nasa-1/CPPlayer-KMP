package cp.player.app.platform

import cp.player.core.playback.AudioOutputDevice
import cp.player.core.playback.AudioSignalPath

/** 宿主平台类型（用于设备能力页的能力表述与平台差异控制）。 */
enum class DevicePlatformKind {
    ANDROID,
    WINDOWS,
    MACOS,
    LINUX,
    OTHER,
}

/** 解码器来源分类。 */
enum class CodecSource {
    /** 平台硬件加速解码器（如 Android `c2.qti.*` / `c2.mtk.*` / `OMX.*`）。 */
    PLATFORM_HARDWARE,

    /** 平台软件解码器（如 Android `c2.android.*` / `OMX.google.*`）。 */
    PLATFORM_SOFTWARE,

    /** 播放引擎内置软解（如 FlickEngine 的 Symphonia / libopus / libwavpack / DSD）。 */
    ENGINE_BUILTIN,

    /** FFmpeg 扩展软解（如 Media3 FFmpeg Renderer 或桌面端 FFmpeg）。 */
    FFMPEG_EXTENSION,
}

/** 单个音频格式的支持层级（优先级：硬件 > 平台软解 > 扩展/内置软解 > 不支持）。 */
enum class DecoderSupportTier {
    HARDWARE,
    SOFTWARE_PLATFORM,
    SOFTWARE_ENGINE,
    SOFTWARE_EXTENSION,
    UNSUPPORTED,
}

/** 单个音频解码器的真实能力描述。 */
data class AudioCodecEntry(
    val name: String,
    val mimeTypes: List<String>,
    val isHardwareAccelerated: Boolean,
    val maxSupportedInstances: Int = -1,
    val source: CodecSource,
)

/** 单个常见音频格式在当前设备上的解码支持汇总。 */
data class FormatSupportEntry(
    val label: String,
    val mimeType: String,
    val tier: DecoderSupportTier,
    val isOffloadSupported: Boolean = false,
    val decoderNames: List<String> = emptyList(),
) {
    val isSupported: Boolean get() = tier != DecoderSupportTier.UNSUPPORTED
    val isHardwareAccelerated: Boolean get() = tier == DecoderSupportTier.HARDWARE
}

/** 音频硬件与底层输出栈能力。 */
data class AudioHardwareCapabilities(
    val nativeBackendName: String,
    val outputSampleRateHz: Int? = null,
    val framesPerBuffer: Int? = null,
    val isLowLatencySupported: Boolean? = null,
    val isProAudioSupported: Boolean? = null,
    val isPcmFloatSupported: Boolean? = null,
    val isSpatialAudioAvailable: Boolean? = null,
    val isBitPerfectMixerApiSupported: Boolean = false,
    val isWasapiExclusiveSupported: Boolean = false,
    val isNativeFlickAvailable: Boolean = false,
    val isFfmpegAvailable: Boolean = false,
    val offloadSupportedFormats: List<String> = emptyList(),
    val playerEngineSummary: String = "",
)

/** 设备内存概览。 */
data class DeviceMemorySummary(
    val availableRamBytes: Long,
    val totalRamBytes: Long,
    val appHeapUsedBytes: Long = 0L,
    val appHeapMaxBytes: Long = 0L,
    val isLowRamDevice: Boolean = false,
    val isSystemLowMemory: Boolean = false,
) {
    val ramUsedFraction: Float
        get() = if (totalRamBytes <= 0L) {
            0f
        } else {
            ((totalRamBytes - availableRamBytes).coerceAtLeast(0L).toDouble() / totalRamBytes.toDouble())
                .coerceIn(0.0, 1.0)
                .toFloat()
        }

    val heapUsedFraction: Float
        get() = if (appHeapMaxBytes <= 0L) {
            0f
        } else {
            (appHeapUsedBytes.coerceAtLeast(0L).toDouble() / appHeapMaxBytes.toDouble())
                .coerceIn(0.0, 1.0)
                .toFloat()
        }
}

/** 设备存储概览。 */
data class DeviceStorageSummary(
    val availableBytes: Long,
    val totalBytes: Long,
) {
    val usedBytes: Long get() = (totalBytes - availableBytes).coerceAtLeast(0L)
    val usedFraction: Float
        get() = if (totalBytes <= 0L) {
            0f
        } else {
            (usedBytes.toDouble() / totalBytes.toDouble()).coerceIn(0.0, 1.0).toFloat()
        }
}

/** 单条设备基础信息键值（key 为稳定的语义键，由 UI 层做本地化标签映射）。 */
data class DeviceInfoEntry(
    val key: String,
    val value: String,
)

/** 设备能力页完整不可变快照。 */
data class DeviceCapabilitiesSnapshot(
    val platformKind: DevicePlatformKind,
    val deviceInfo: List<DeviceInfoEntry>,
    val audioHardware: AudioHardwareCapabilities,
    val formatSupport: List<FormatSupportEntry>,
    val codecs: List<AudioCodecEntry>,
    val memorySummary: DeviceMemorySummary? = null,
    val storageSummary: DeviceStorageSummary? = null,
) {
    val hardwareDecoderCount: Int
        get() = codecs.count { it.isHardwareAccelerated }

    val supportedFormatCount: Int
        get() = formatSupport.count { it.isSupported }

    val hardwareFormatCount: Int
        get() = formatSupport.count { it.isHardwareAccelerated }

    val softwareDecoderCount: Int
        get() = codecs.count { !it.isHardwareAccelerated && it.source != CodecSource.FFMPEG_EXTENSION }

    val extensionDecoderCount: Int
        get() = codecs.count { it.source == CodecSource.FFMPEG_EXTENSION }
}

/** 采集当前平台的真实设备与音频解码能力快照（在后台线程执行 I/O 与探针）。 */
expect suspend fun collectDeviceCapabilities(): DeviceCapabilitiesSnapshot

/** 归一化音频 MIME 类型（对齐 PixelPlayerOSS `DeviceCapabilitiesViewModel`）。 */
internal fun normalizeAudioMimeType(mimeType: String): String {
    return when (val mime = mimeType.lowercase().substringBefore(";").trim()) {
        "audio/mp3", "audio/x-mp3", "audio/mpeg3" -> "audio/mpeg"
        "audio/x-wav", "audio/wave", "audio/vnd.wave" -> "audio/wav"
        "audio/aac", "audio/x-aac", "audio/m4a", "audio/mp4", "audio/aacp" -> "audio/mp4a-latm"
        "audio/x-flac" -> "audio/flac"
        "audio/ogg", "audio/x-vorbis", "application/ogg" -> "audio/vorbis"
        "audio/x-ms-wma", "audio/wma" -> "audio/x-ms-wma"
        "audio/x-aiff", "audio/aiff", "audio/aif", "audio/x-aifc" -> "audio/x-aiff"
        "audio/ac3", "audio/eac3", "audio/eac3-joc" -> "audio/ac3"
        "audio/vnd.dts", "audio/vnd.dts.hd" -> "audio/vnd.dts"
        "audio/3gpp", "audio/amr" -> "audio/3gpp"
        "audio/amr-wb" -> "audio/amr-wb"
        "audio/evrc", "audio/x-evrc" -> "audio/evrc"
        "audio/qcelp", "audio/x-qcelp" -> "audio/qcelp"
        "audio/x-ima-adpcm", "audio/ima-adpcm" -> "audio/x-ima-adpcm"
        "audio/x-wavpack", "audio/wv" -> "audio/wavpack"
        "audio/x-ape", "audio/monkey" -> "audio/ape"
        "audio/x-dsf", "audio/x-dff", "audio/dsd" -> "audio/dsd"
        else -> mime
    }
}

/** 兼容 MIME 集合（用于格式支持矩阵匹配）。 */
internal fun compatibleAudioMimeTypes(mimeType: String): Set<String> {
    val normalized = normalizeAudioMimeType(mimeType)
    return when (normalized) {
        "audio/mpeg" -> setOf("audio/mpeg", "audio/mp3", "audio/x-mp3", "audio/mpeg3")
        "audio/mp4a-latm" -> setOf("audio/mp4a-latm", "audio/aac", "audio/x-aac", "audio/m4a", "audio/mp4", "audio/aacp")
        "audio/flac" -> setOf("audio/flac", "audio/x-flac")
        "audio/wav" -> setOf("audio/wav", "audio/x-wav", "audio/wave", "audio/vnd.wave", "audio/raw")
        "audio/vorbis" -> setOf("audio/vorbis", "audio/ogg", "audio/x-vorbis", "application/ogg")
        "audio/x-ms-wma" -> setOf("audio/x-ms-wma", "audio/wma")
        "audio/x-aiff" -> setOf("audio/x-aiff", "audio/aiff", "audio/aif", "audio/x-aifc")
        "audio/ac3" -> setOf("audio/ac3", "audio/eac3", "audio/eac3-joc")
        "audio/vnd.dts" -> setOf("audio/vnd.dts", "audio/vnd.dts.hd")
        "audio/3gpp" -> setOf("audio/3gpp", "audio/amr")
        "audio/amr-wb" -> setOf("audio/amr-wb")
        "audio/evrc" -> setOf("audio/evrc", "audio/x-evrc")
        "audio/qcelp" -> setOf("audio/qcelp", "audio/x-qcelp")
        "audio/x-ima-adpcm" -> setOf("audio/x-ima-adpcm", "audio/ima-adpcm", "audio/raw")
        "audio/wavpack" -> setOf("audio/wavpack", "audio/x-wavpack", "audio/wv")
        "audio/ape" -> setOf("audio/ape", "audio/x-ape", "audio/monkey")
        "audio/dsd" -> setOf("audio/dsd", "audio/x-dsf", "audio/x-dff")
        else -> setOf(normalized)
    }
}

/** 启发式判断解码器名称是否可能为硬件加速（用于 Android Q 以下回退判定，参考 PixelPlayerOSS）。 */
internal fun isLikelyHardwareDecoderName(decoderName: String): Boolean {
    val normalized = decoderName.lowercase()
    val knownSoftwareTokens = listOf(
        "omx.google.",
        "c2.android.",
        "ffmpeg",
        "midi",
        "jsyn",
        "libgav1",
        "dav1d",
        "symphonia",
        "libopus",
        "libwavpack",
    )
    if (knownSoftwareTokens.any(normalized::contains)) return false
    return normalized.startsWith("omx.") ||
        normalized.startsWith("c2.") ||
        normalized.contains(".qti.") ||
        normalized.contains(".qcom.") ||
        normalized.contains(".sec.") ||
        normalized.contains(".mtk.") ||
        normalized.contains(".exynos.") ||
        normalized.contains(".dolby.")
}

/** 将设备能力与实时播放链路整理为可复制/分享的纯文本诊断报告。 */
fun formatDeviceCapabilitiesReport(
    snapshot: DeviceCapabilitiesSnapshot,
    signalPath: AudioSignalPath,
    outputRoutes: List<AudioOutputDevice>,
): String = buildString {
    appendLine("=== CPPlayer Device Capabilities & Playback Chain ===")
    appendLine("Platform: ${snapshot.platformKind.name}")
    if (snapshot.deviceInfo.isNotEmpty()) {
        appendLine()
        appendLine("[Device]")
        snapshot.deviceInfo.forEach { appendLine("  ${it.key}: ${it.value}") }
    }
    appendLine()
    appendLine("[Active Signal Path]")
    appendLine("  Quality: ${signalPath.quality.name}")
    appendLine("  Engine: ${signalPath.engineName.ifBlank { "unknown" }}")
    val srcParts = buildList {
        signalPath.sourceCodec?.let { add(it) }
        signalPath.sourceBitDepth?.let { add("${it}-bit") }
        signalPath.sourceSampleRateHz?.let { add("${it} Hz") }
        signalPath.sourceChannels?.let { add("${it} ch") }
        signalPath.sourceBitrateKbps?.let { add("${it} kbps") }
    }
    appendLine("  Source: ${srcParts.joinToString(" · ").ifBlank { "N/A" }}")
    val outParts = buildList {
        signalPath.outputDeviceName?.let { add(it) }
        signalPath.outputBitDepth?.let { add("${it}-bit") }
        signalPath.outputSampleRateHz?.let { add("${it} Hz") }
        if (signalPath.isResampled) add("SRC")
        if (signalPath.isExclusive) add("Exclusive")
        if (signalPath.isUsbDirect) add("USB Direct")
        if (signalPath.isBitPerfectMixer) add("Bit-Perfect Mixer")
    }
    appendLine("  Output: ${outParts.joinToString(" · ").ifBlank { "N/A" }}")
    signalPath.bluetoothCodec?.let { appendLine("  Bluetooth Codec: ${it.summaryLabel}") }
    appendLine("  DSP: ${if (signalPath.activeDspNodes.isEmpty()) "Bypass" else signalPath.activeDspNodes.joinToString(" -> ")}")
    signalPath.replayGainDb?.let { appendLine("  ReplayGain: ${it} dB") }

    val hw = snapshot.audioHardware
    appendLine()
    appendLine("[Audio Hardware]")
    appendLine("  Backend: ${hw.nativeBackendName}")
    hw.outputSampleRateHz?.let { appendLine("  Native Sample Rate: $it Hz") }
    hw.framesPerBuffer?.let { appendLine("  Frames Per Buffer: $it") }
    hw.isPcmFloatSupported?.let { appendLine("  PCM_FLOAT: $it") }
    hw.isLowLatencySupported?.let { appendLine("  Low Latency: $it") }
    hw.isProAudioSupported?.let { appendLine("  Pro Audio: $it") }
    hw.isSpatialAudioAvailable?.let { appendLine("  Spatial Audio: $it") }
    appendLine("  Bit-Perfect Mixer API: ${hw.isBitPerfectMixerApiSupported}")
    appendLine("  WASAPI Exclusive: ${hw.isWasapiExclusiveSupported}")
    appendLine("  FlickEngine Native: ${hw.isNativeFlickAvailable}")
    appendLine("  FFmpeg Extension: ${hw.isFfmpegAvailable}")
    if (hw.playerEngineSummary.isNotBlank()) {
        appendLine("  Player Engine: ${hw.playerEngineSummary}")
    }
    appendLine(
        "  Offload Formats: ${if (hw.offloadSupportedFormats.isEmpty()) "None" else hw.offloadSupportedFormats.joinToString(", ")}",
    )

    appendLine()
    appendLine("[Output Routes (${outputRoutes.size})]")
    if (outputRoutes.isEmpty()) {
        appendLine("  (none detected)")
    } else {
        outputRoutes.forEach { dev ->
            val flags = buildList {
                if (dev.isActive) add("active")
                if (dev.isDefault) add("default")
                dev.bluetoothCodec?.let { add(it.summaryLabel) }
                if (dev.supportedSampleRates.isNotEmpty()) {
                    add("max ${dev.supportedSampleRates.maxOrNull()} Hz")
                }
            }
            val suffix = if (flags.isNotEmpty()) " (${flags.joinToString(", ")})" else ""
            appendLine("  - ${dev.name} [${dev.type.name}]$suffix")
        }
    }

    appendLine()
    appendLine("[Formats (${snapshot.supportedFormatCount}/${snapshot.formatSupport.size} supported, ${snapshot.hardwareFormatCount} HW)]")
    snapshot.formatSupport.forEach { fmt ->
        val offload = if (fmt.isOffloadSupported) " +Offload" else ""
        val decs = if (fmt.decoderNames.isNotEmpty()) " -> ${fmt.decoderNames.take(3).joinToString(", ")}" else ""
        appendLine("  - ${fmt.label}: ${fmt.tier.name}$offload$decs")
    }

    appendLine()
    appendLine("[Decoders (${snapshot.codecs.size} total, ${snapshot.hardwareDecoderCount} HW)]")
    snapshot.codecs.forEach { codec ->
        val tag = when (codec.source) {
            CodecSource.PLATFORM_HARDWARE -> "HW"
            CodecSource.PLATFORM_SOFTWARE -> "SW"
            CodecSource.ENGINE_BUILTIN -> "ENGINE"
            CodecSource.FFMPEG_EXTENSION -> "FFMPEG"
        }
        val inst = if (codec.maxSupportedInstances > 0) " (max ${codec.maxSupportedInstances})" else ""
        appendLine("  - [$tag] ${codec.name}$inst: ${codec.mimeTypes.joinToString(", ")}")
    }
}
