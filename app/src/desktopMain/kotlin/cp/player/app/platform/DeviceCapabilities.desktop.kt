package cp.player.app.platform

import cp.player.core.playback.DesktopHiResEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.lang.management.ManagementFactory

actual suspend fun collectDeviceCapabilities(): DeviceCapabilitiesSnapshot = withContext(Dispatchers.IO) {
    val platform = when (desktopPlatform()) {
        "windows" -> DevicePlatformKind.WINDOWS
        "macos" -> DevicePlatformKind.MACOS
        "linux" -> DevicePlatformKind.LINUX
        else -> DevicePlatformKind.OTHER
    }
    val nativeAvailable = runCatching { DesktopHiResEngine.isAvailable }.getOrDefault(false)
    val ffmpegAvailable = runCatching { DesktopHiResEngine.isFfmpegAvailable() }.getOrDefault(false)

    val backendName = when (platform) {
        DevicePlatformKind.WINDOWS -> "WASAPI (cpal)"
        DevicePlatformKind.MACOS -> "CoreAudio (cpal)"
        DevicePlatformKind.LINUX -> "ALSA / PipeWire (cpal)"
        else -> "cpal"
    }

    val codecs = buildList {
        if (nativeAvailable) {
            add(
                AudioCodecEntry(
                    name = "Symphonia 0.5 (all)",
                    mimeTypes = listOf(
                        "audio/mpeg",
                        "audio/mp4a-latm",
                        "audio/flac",
                        "audio/alac",
                        "audio/vorbis",
                        "audio/wav",
                        "audio/x-aiff",
                        "audio/x-ima-adpcm",
                    ),
                    isHardwareAccelerated = false,
                    source = CodecSource.ENGINE_BUILTIN,
                ),
            )
            add(
                AudioCodecEntry(
                    name = "libopus (opus-sys)",
                    mimeTypes = listOf("audio/opus"),
                    isHardwareAccelerated = false,
                    source = CodecSource.ENGINE_BUILTIN,
                ),
            )
            add(
                AudioCodecEntry(
                    name = "libwavpack (wavpack-sys)",
                    mimeTypes = listOf("audio/wavpack"),
                    isHardwareAccelerated = false,
                    source = CodecSource.ENGINE_BUILTIN,
                ),
            )
            add(
                AudioCodecEntry(
                    name = "FlickEngine DSD (DSF / DFF)",
                    mimeTypes = listOf("audio/dsd"),
                    isHardwareAccelerated = false,
                    source = CodecSource.ENGINE_BUILTIN,
                ),
            )
        }
        if (ffmpegAvailable) {
            add(
                AudioCodecEntry(
                    name = "FFmpeg CLI / Libav Extension",
                    mimeTypes = listOf(
                        "audio/mpeg",
                        "audio/mp4a-latm",
                        "audio/flac",
                        "audio/alac",
                        "audio/vorbis",
                        "audio/opus",
                        "audio/wav",
                        "audio/x-aiff",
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
        }
    }

    val candidates = listOf(
        Triple("MP3", "audio/mpeg", true to true),
        Triple("AAC", "audio/mp4a-latm", true to true),
        Triple("FLAC", "audio/flac", true to true),
        Triple("ALAC", "audio/alac", true to true),
        Triple("WAV", "audio/wav", true to true),
        Triple("Vorbis", "audio/vorbis", true to true),
        Triple("Opus", "audio/opus", true to true),
        Triple("DSD", "audio/dsd", true to false),
        Triple("WavPack", "audio/wavpack", true to true),
        Triple("AIFF", "audio/x-aiff", true to true),
        Triple("APE", "audio/ape", false to true),
        Triple("AC3", "audio/ac3", false to true),
        Triple("DTS", "audio/vnd.dts", false to true),
        Triple("WMA", "audio/x-ms-wma", false to true),
        Triple("IMA-ADPCM", "audio/x-ima-adpcm", true to true),
    )

    val formatSupport = candidates.map { (label, mime, support) ->
        val (builtIn, ext) = support
        val hasEngine = nativeAvailable && builtIn
        val hasFfmpeg = ffmpegAvailable && ext
        val tier = when {
            hasEngine -> DecoderSupportTier.SOFTWARE_ENGINE
            hasFfmpeg -> DecoderSupportTier.SOFTWARE_EXTENSION
            else -> DecoderSupportTier.UNSUPPORTED
        }
        val names = buildList {
            if (hasEngine) add("FlickEngine")
            if (hasFfmpeg) add("FFmpeg")
        }
        FormatSupportEntry(
            label = label,
            mimeType = mime,
            tier = tier,
            isOffloadSupported = false,
            decoderNames = names,
        )
    }

    val osName = System.getProperty("os.name").orEmpty()
    val osVersion = System.getProperty("os.version").orEmpty()
    val osArch = System.getProperty("os.arch").orEmpty()
    val cpuCores = Runtime.getRuntime().availableProcessors()
    val jvmName = System.getProperty("java.vm.name").orEmpty()
    val jvmVersion = System.getProperty("java.version").orEmpty()

    val deviceInfo = buildList {
        add(DeviceInfoEntry("os_version", "$osName $osVersion".trim()))
        add(DeviceInfoEntry("abi", osArch.ifBlank { "unknown" }))
        add(DeviceInfoEntry("cpu_cores", cpuCores.toString()))
        add(DeviceInfoEntry("runtime", "$jvmName $jvmVersion".trim()))
    }

    val memorySummary = collectDesktopMemorySummary()
    val storageSummary = runCatching {
        val home = File(System.getProperty("user.home", "."))
        DeviceStorageSummary(
            availableBytes = home.usableSpace,
            totalBytes = home.totalSpace,
        )
    }.getOrNull()

    DeviceCapabilitiesSnapshot(
        platformKind = platform,
        deviceInfo = deviceInfo,
        audioHardware = AudioHardwareCapabilities(
            nativeBackendName = backendName,
            outputSampleRateHz = null,
            framesPerBuffer = null,
            isLowLatencySupported = null,
            isProAudioSupported = null,
            isPcmFloatSupported = nativeAvailable,
            isSpatialAudioAvailable = null,
            isBitPerfectMixerApiSupported = false,
            isWasapiExclusiveSupported = platform == DevicePlatformKind.WINDOWS && nativeAvailable,
            isNativeFlickAvailable = nativeAvailable,
            isFfmpegAvailable = ffmpegAvailable,
            offloadSupportedFormats = emptyList(),
            playerEngineSummary = if (nativeAvailable) "FlickEngine (Rust Native)" else "Unavailable",
        ),
        formatSupport = formatSupport,
        codecs = codecs,
        memorySummary = memorySummary,
        storageSummary = storageSummary,
    )
}

private fun collectDesktopMemorySummary(): DeviceMemorySummary {
    val rt = Runtime.getRuntime()
    val heapUsed = (rt.totalMemory() - rt.freeMemory()).coerceAtLeast(0L)
    val heapMax = rt.maxMemory().coerceAtLeast(0L)
    val osBean = runCatching {
        ManagementFactory.getOperatingSystemMXBean()
    }.getOrNull()

    // Reflection keeps compilation clean across GraalVM/strict JDK modules
    val (availRam, totalRam) = if (osBean != null) {
        val free = runCatching {
            osBean.javaClass.getMethod("getFreeMemorySize").invoke(osBean) as? Long
        }.getOrNull()
        val total = runCatching {
            osBean.javaClass.getMethod("getTotalMemorySize").invoke(osBean) as? Long
        }.getOrNull()
        if (free != null && total != null && total > 0L) {
            free to total
        } else {
            rt.freeMemory() to rt.maxMemory()
        }
    } else {
        rt.freeMemory() to rt.maxMemory()
    }

    return DeviceMemorySummary(
        availableRamBytes = availRam.coerceAtLeast(0L),
        totalRamBytes = totalRam.coerceAtLeast(0L),
        appHeapUsedBytes = heapUsed,
        appHeapMaxBytes = heapMax,
    )
}
