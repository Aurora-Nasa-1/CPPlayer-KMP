package cp.player.app.platform

import android.app.ActivityManager
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.MediaCodecList
import android.os.Build
import android.os.Environment
import android.os.StatFs
import cp.player.engine.RustEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

private data class AndroidFormatCandidate(
    val label: String,
    val mimeType: String,
    val offloadEncoding: Int? = null,
    val builtInEngineSupport: Boolean = false,
    val ffmpegSupport: Boolean = false,
)

@Volatile
private var cachedPcmFloatSupport: Boolean? = null

actual suspend fun collectDeviceCapabilities(): DeviceCapabilitiesSnapshot = withContext(Dispatchers.IO) {
    val ctx = ctxOrNull
    val deviceInfo = collectAndroidDeviceInfo()
    val nativeFlickAvailable = runCatching { RustEngine.isAvailable }.getOrDefault(false)
    val ffmpegAvailable = isMedia3FfmpegRendererAvailable()
    val media3Version = readMedia3Version()

    val audioManager = ctx?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    val packageManager = ctx?.packageManager

    val sampleRate = audioManager?.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)?.toIntOrNull()
    val framesPerBuffer = audioManager?.getProperty(AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER)?.toIntOrNull()
    val lowLatency = packageManager?.hasSystemFeature(PackageManager.FEATURE_AUDIO_LOW_LATENCY)
    val proAudio = packageManager?.hasSystemFeature(PackageManager.FEATURE_AUDIO_PRO)
    val pcmFloatSupported = probePcmFloatAudioTrack()
    val spatialAudioAvailable = probeSpatialAudioAvailable(audioManager)
    val offloadFormats = probeOffloadFormats()

    val platformCodecs = collectAndroidAudioCodecs()
    val engineCodecs = if (nativeFlickAvailable) androidFlickBuiltinCodecs() else emptyList()
    val extensionCodecs = if (ffmpegAvailable) androidFfmpegExtensionCodecs() else emptyList()
    val allCodecs = (platformCodecs + engineCodecs + extensionCodecs)

    val formatSupport = buildAndroidFormatSupport(
        platformCodecs = platformCodecs,
        offloadFormats = offloadFormats.toSet(),
        nativeFlickAvailable = nativeFlickAvailable,
        ffmpegAvailable = ffmpegAvailable,
    )

    val memorySummary = collectAndroidMemorySummary(ctx)
    val storageSummary = collectAndroidStorageSummary()

    val backendParts = buildList {
        add("AAudio / AudioTrack")
        if (nativeFlickAvailable) add("Oboe / UAC2")
    }
    val engineSummary = buildList {
        if (!media3Version.isNullOrBlank()) add("Media3 $media3Version")
        if (nativeFlickAvailable) add("FlickEngine Native")
    }.joinToString(" · ")

    DeviceCapabilitiesSnapshot(
        platformKind = DevicePlatformKind.ANDROID,
        deviceInfo = deviceInfo,
        audioHardware = AudioHardwareCapabilities(
            nativeBackendName = backendParts.joinToString(" · "),
            outputSampleRateHz = sampleRate,
            framesPerBuffer = framesPerBuffer,
            isLowLatencySupported = lowLatency,
            isProAudioSupported = proAudio,
            isPcmFloatSupported = pcmFloatSupported,
            isSpatialAudioAvailable = spatialAudioAvailable,
            isBitPerfectMixerApiSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE,
            isWasapiExclusiveSupported = false,
            isNativeFlickAvailable = nativeFlickAvailable,
            isFfmpegAvailable = ffmpegAvailable,
            offloadSupportedFormats = offloadFormats,
            playerEngineSummary = engineSummary,
        ),
        formatSupport = formatSupport,
        codecs = allCodecs,
        memorySummary = memorySummary,
        storageSummary = storageSummary,
    )
}

private fun collectAndroidDeviceInfo(): List<DeviceInfoEntry> = buildList {
    add(DeviceInfoEntry("manufacturer", Build.MANUFACTURER.replaceFirstChar { it.uppercase() }))
    add(DeviceInfoEntry("model", Build.MODEL))
    add(DeviceInfoEntry("brand", Build.BRAND.replaceFirstChar { it.uppercase() }))
    add(DeviceInfoEntry("device", Build.DEVICE))
    add(DeviceInfoEntry("os_version", "Android ${Build.VERSION.RELEASE}"))
    add(DeviceInfoEntry("sdk_version", Build.VERSION.SDK_INT.toString()))
    add(DeviceInfoEntry("hardware", Build.HARDWARE))
    val abis = Build.SUPPORTED_ABIS?.takeIf { it.isNotEmpty() }?.joinToString(", ")
    if (!abis.isNullOrBlank()) {
        add(DeviceInfoEntry("abi", abis))
    }
}

private fun collectAndroidAudioCodecs(): List<AudioCodecEntry> {
    val codecInfos = runCatching {
        MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos
    }.getOrNull() ?: return emptyList()

    val isSamsung = Build.MANUFACTURER.lowercase(Locale.US) == "samsung"
    val codecs = mutableListOf<AudioCodecEntry>()

    for (info in codecInfos) {
        if (info.isEncoder) continue
        val audioTypes = info.supportedTypes.filter { it.startsWith("audio/") }
        if (audioTypes.isEmpty()) continue
        val normalizedTypes = audioTypes.map(::normalizeAudioMimeType).distinct()

        val isHardware = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            (info.isHardwareAccelerated && !info.isSoftwareOnly) ||
                (isSamsung && info.name.startsWith("c2.sec."))
        } else {
            (isSamsung && info.name.startsWith("c2.sec.")) || isLikelyHardwareDecoderName(info.name)
        }

        val maxInstances = runCatching {
            info.getCapabilitiesForType(audioTypes.first()).maxSupportedInstances
        }.getOrDefault(-1)

        codecs += AudioCodecEntry(
            name = info.name,
            mimeTypes = normalizedTypes,
            isHardwareAccelerated = isHardware,
            maxSupportedInstances = maxInstances,
            source = if (isHardware) CodecSource.PLATFORM_HARDWARE else CodecSource.PLATFORM_SOFTWARE,
        )
    }

    return codecs.sortedWith(
        compareByDescending<AudioCodecEntry> { it.isHardwareAccelerated }
            .thenBy { it.name.lowercase(Locale.US) },
    )
}

private fun androidFlickBuiltinCodecs(): List<AudioCodecEntry> = listOf(
    AudioCodecEntry(
        name = "FlickEngine · Symphonia",
        mimeTypes = listOf("audio/mpeg", "audio/mp4a-latm", "audio/flac", "audio/alac", "audio/vorbis", "audio/wav", "audio/x-aiff"),
        isHardwareAccelerated = false,
        source = CodecSource.ENGINE_BUILTIN,
    ),
    AudioCodecEntry(
        name = "FlickEngine · libopus",
        mimeTypes = listOf("audio/opus"),
        isHardwareAccelerated = false,
        source = CodecSource.ENGINE_BUILTIN,
    ),
    AudioCodecEntry(
        name = "FlickEngine · libwavpack",
        mimeTypes = listOf("audio/wavpack"),
        isHardwareAccelerated = false,
        source = CodecSource.ENGINE_BUILTIN,
    ),
    AudioCodecEntry(
        name = "FlickEngine · DSD (DSF/DFF)",
        mimeTypes = listOf("audio/dsd"),
        isHardwareAccelerated = false,
        source = CodecSource.ENGINE_BUILTIN,
    ),
)

private fun androidFfmpegExtensionCodecs(): List<AudioCodecEntry> = listOf(
    AudioCodecEntry(
        name = "Media3 · FFmpegAudioRenderer",
        mimeTypes = listOf(
            "audio/flac",
            "audio/alac",
            "audio/opus",
            "audio/vorbis",
            "audio/ape",
            "audio/x-ms-wma",
            "audio/ac3",
            "audio/vnd.dts",
            "audio/wavpack",
        ),
        isHardwareAccelerated = false,
        source = CodecSource.FFMPEG_EXTENSION,
    ),
)

private fun androidFormatCandidates(): List<AndroidFormatCandidate> = buildList {
    add(AndroidFormatCandidate("MP3", "audio/mpeg", AudioFormat.ENCODING_MP3, builtInEngineSupport = true, ffmpegSupport = true))
    add(AndroidFormatCandidate("AAC", "audio/mp4a-latm", AudioFormat.ENCODING_AAC_LC, builtInEngineSupport = true, ffmpegSupport = true))
    add(AndroidFormatCandidate("FLAC", "audio/flac", null, builtInEngineSupport = true, ffmpegSupport = true))
    add(AndroidFormatCandidate("ALAC", "audio/alac", null, builtInEngineSupport = true, ffmpegSupport = true))
    add(AndroidFormatCandidate("WAV", "audio/wav", AudioFormat.ENCODING_PCM_16BIT, builtInEngineSupport = true, ffmpegSupport = true))
    add(AndroidFormatCandidate("Vorbis", "audio/vorbis", null, builtInEngineSupport = true, ffmpegSupport = true))
    add(
        AndroidFormatCandidate(
            label = "Opus",
            mimeType = "audio/opus",
            offloadEncoding = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) AudioFormat.ENCODING_OPUS else null,
            builtInEngineSupport = true,
            ffmpegSupport = true,
        ),
    )
    add(AndroidFormatCandidate("DSD", "audio/dsd", null, builtInEngineSupport = true, ffmpegSupport = false))
    add(AndroidFormatCandidate("WavPack", "audio/wavpack", null, builtInEngineSupport = true, ffmpegSupport = true))
    add(AndroidFormatCandidate("APE", "audio/ape", null, builtInEngineSupport = false, ffmpegSupport = true))
    add(AndroidFormatCandidate("AIFF", "audio/x-aiff", null, builtInEngineSupport = true, ffmpegSupport = true))
    add(AndroidFormatCandidate("AC3", "audio/ac3", null, builtInEngineSupport = false, ffmpegSupport = true))
    add(AndroidFormatCandidate("DTS", "audio/vnd.dts", null, builtInEngineSupport = false, ffmpegSupport = true))
    add(AndroidFormatCandidate("WMA", "audio/x-ms-wma", null, builtInEngineSupport = false, ffmpegSupport = true))
    add(AndroidFormatCandidate("AMR-NB", "audio/3gpp", null, builtInEngineSupport = false, ffmpegSupport = true))
    add(AndroidFormatCandidate("AMR-WB", "audio/amr-wb", null, builtInEngineSupport = false, ffmpegSupport = true))
}

private fun buildAndroidFormatSupport(
    platformCodecs: List<AudioCodecEntry>,
    offloadFormats: Set<String>,
    nativeFlickAvailable: Boolean,
    ffmpegAvailable: Boolean,
): List<FormatSupportEntry> = androidFormatCandidates().map { candidate ->
    val accepted = compatibleAudioMimeTypes(candidate.mimeType).map(::normalizeAudioMimeType).toSet()
    val matchingPlatform = platformCodecs.filter { codec ->
        codec.mimeTypes.any { it in accepted }
    }
    val hasHardware = matchingPlatform.any { it.isHardwareAccelerated }
    val hasPlatformSw = matchingPlatform.any { !it.isHardwareAccelerated }
    val hasEngine = nativeFlickAvailable && candidate.builtInEngineSupport
    val hasFfmpeg = ffmpegAvailable && candidate.ffmpegSupport

    val tier = when {
        hasHardware -> DecoderSupportTier.HARDWARE
        hasPlatformSw -> DecoderSupportTier.SOFTWARE_PLATFORM
        hasEngine -> DecoderSupportTier.SOFTWARE_ENGINE
        hasFfmpeg -> DecoderSupportTier.SOFTWARE_EXTENSION
        else -> DecoderSupportTier.UNSUPPORTED
    }

    val decoderNames = buildList {
        matchingPlatform.sortedByDescending { it.isHardwareAccelerated }.forEach { add(it.name) }
        if (hasEngine) add("FlickEngine")
        if (hasFfmpeg) add("FFmpeg")
    }

    FormatSupportEntry(
        label = candidate.label,
        mimeType = candidate.mimeType,
        tier = tier,
        isOffloadSupported = candidate.label in offloadFormats,
        decoderNames = decoderNames,
    )
}

/**
 * 参考 PixelPlayerOSS `HiFiCapabilityChecker`：两阶段探测设备是否真实支持 `ENCODING_PCM_FLOAT` 输出。
 */
private fun probePcmFloatAudioTrack(): Boolean {
    cachedPcmFloatSupport?.let { return it }
    val result = runCatching {
        val minBuf = AudioTrack.getMinBufferSize(
            44_100,
            AudioFormat.CHANNEL_OUT_STEREO,
            AudioFormat.ENCODING_PCM_FLOAT,
        )
        if (minBuf <= 0 || minBuf == AudioTrack.ERROR || minBuf == AudioTrack.ERROR_BAD_VALUE) {
            return@runCatching false
        }
        val track = AudioTrack.Builder()
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                    .setSampleRate(44_100)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                    .build(),
            )
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build(),
            )
            .setBufferSizeInBytes(minBuf)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        val ok = track.state == AudioTrack.STATE_INITIALIZED
        track.release()
        ok
    }.getOrDefault(false)
    cachedPcmFloatSupport = result
    return result
}

private fun probeSpatialAudioAvailable(audioManager: AudioManager?): Boolean? {
    if (audioManager == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.S_V2) return null
    return runCatching {
        val spatializer = audioManager.spatializer
        spatializer.isAvailable && spatializer.isEnabled
    }.getOrNull()
}

private fun probeOffloadFormats(): List<String> {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return emptyList()
    val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
        .build()
    return androidFormatCandidates().mapNotNull { candidate ->
        val encoding = candidate.offloadEncoding ?: return@mapNotNull null
        val supported = runCatching {
            val format = AudioFormat.Builder()
                .setEncoding(encoding)
                .setSampleRate(44_100)
                .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                .build()
            AudioManager.isOffloadedPlaybackSupported(format, attributes)
        }.getOrDefault(false)
        if (supported) candidate.label else null
    }
}

private fun collectAndroidMemorySummary(ctx: Context?): DeviceMemorySummary {
    val rt = Runtime.getRuntime()
    val heapUsed = (rt.totalMemory() - rt.freeMemory()).coerceAtLeast(0L)
    val heapMax = rt.maxMemory().coerceAtLeast(0L)
    val am = ctx?.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
    if (am != null) {
        val info = ActivityManager.MemoryInfo()
        am.getMemoryInfo(info)
        return DeviceMemorySummary(
            availableRamBytes = info.availMem,
            totalRamBytes = info.totalMem,
            appHeapUsedBytes = heapUsed,
            appHeapMaxBytes = heapMax,
            isLowRamDevice = am.isLowRamDevice,
            isSystemLowMemory = info.lowMemory,
        )
    }
    return DeviceMemorySummary(
        availableRamBytes = rt.freeMemory(),
        totalRamBytes = rt.maxMemory(),
        appHeapUsedBytes = heapUsed,
        appHeapMaxBytes = heapMax,
    )
}

private fun collectAndroidStorageSummary(): DeviceStorageSummary? = runCatching {
    val stat = StatFs(Environment.getExternalStorageDirectory().path)
    DeviceStorageSummary(
        availableBytes = stat.availableBytes,
        totalBytes = stat.totalBytes,
    )
}.getOrNull()

private fun isMedia3FfmpegRendererAvailable(): Boolean = runCatching {
    Class.forName("androidx.media3.decoder.ffmpeg.FfmpegAudioRenderer")
    true
}.getOrDefault(false)

private fun readMedia3Version(): String? = runCatching {
    val cls = Class.forName("androidx.media3.common.MediaLibraryInfo")
    cls.getField("VERSION").get(null) as? String
}.getOrNull()
