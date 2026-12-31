package cp.player.app.i18n

/**
 * 设备能力与播放链路页（`DeviceCapabilitiesScreen`）文案。
 *
 * 与 `HealthStrings` 同理：解码器名 / MIME 类型 / 编解码参数本身是技术诊断标识，不作翻译。
 */
interface DeviceCapabilitiesStrings {
    val screenTitle: String
    val entryTitle: String
    val entrySubtitle: String
    val entryBadge: String
    val refreshAction: String
    val loadingLabel: String

    // Hero card
    val heroReadyTitle: String
    val heroHwAccelTitle: String
    val heroSoftwareOnlyTitle: String
    val heroSubtitleAndroid: String
    val heroSubtitleDesktop: String
    val heroMetricFormats: String
    val heroMetricHwDecoders: String
    val heroMetricOutputs: String

    // Playback signal path card
    val signalPathTitle: String
    val signalPathOpenEngine: String
    val signalPathOpenEffects: String
    val nodeSource: String
    val nodeDecoder: String
    val nodeResampler: String
    val nodeDsp: String
    val nodeEngine: String
    val nodeOutput: String
    val resamplerBypass: String
    val resamplerActive: String
    val dspBypass: String
    val decoderUnknown: String
    val modeExclusive: String
    val modeUsbDirect: String
    val modeBitPerfectMixer: String
    val modeSharedMixer: String
    fun peakRiskBanner(peakDb: String, recommendedDb: String): String

    // Audio hardware & output capabilities card
    val hardwareTitle: String
    val labelBackend: String
    val labelSampleRate: String
    fun supportingBufferFrames(frames: Int): String
    val labelPcmFloat: String
    val supportingPcmFloat: String
    val labelLowLatency: String
    fun supportingProAudio(value: String): String
    val labelSpatialAudio: String
    val labelBitPerfectApi: String
    val labelWasapiExclusive: String
    val labelFlickNative: String
    val labelFfmpegExt: String
    val labelPlayerEngine: String
    val yes: String
    val no: String
    val unknownShort: String
    val offloadSectionTitle: String
    val offloadEmpty: String
    val outputRoutesTitle: String
    val outputRoutesEmpty: String
    val outputBadgeActive: String
    val outputBadgeDefault: String
    fun outputBattery(percent: Int): String

    // Format support card
    val formatsTitle: String
    fun formatsSummary(supported: Int, total: Int): String
    val tierHardware: String
    val tierPlatformSw: String
    val tierEngineSw: String
    val tierExtensionSw: String
    val tierUnsupported: String
    val chipOffload: String

    // Decoders inspector card
    val decodersTitle: String
    val filterAll: String
    val filterHardware: String
    val filterSoftware: String
    val filterExtension: String
    val decodersEmptyAll: String
    val decodersEmptyHardwareDesktop: String
    val decodersEmptyHardwareAndroid: String
    val decodersEmptyFilter: String
    fun decoderMaxInstances(count: Int): String
    val showAllDecoders: String
    val collapseDecoders: String
    val badgeHw: String
    val badgeSw: String
    val badgeEngine: String
    val badgeFfmpeg: String

    // Device / Memory / Storage card
    val deviceInfoTitle: String
    val keyManufacturer: String
    val keyModel: String
    val keyBrand: String
    val keyDevice: String
    val keyOsVersion: String
    val keySdkVersion: String
    val keyHardware: String
    val keyAbi: String
    val keyCpuCores: String
    val keyRuntime: String
    val memoryRamLabel: String
    val memoryHeapLabel: String
    val storageUsedLabel: String
    fun sizeOfTotal(avail: String, total: String): String
    val lowRamWarning: String
    val lessThanOnePercent: String

    // Report card
    val reportTitle: String
    val reportDescription: String
    val reportCopy: String
    val reportCopied: String
    val reportPreviewToggleShow: String
    val reportPreviewToggleHide: String
}

object DeviceCapabilitiesStringsZh : DeviceCapabilitiesStrings {
    override val screenTitle = "设备能力与播放链路"
    override val entryTitle = "设备能力与播放链路"
    override val entrySubtitle = "查看硬件解码器、音频输出规格、Offload 与实时信号路径"
    override val entryBadge = "链路"
    override val refreshAction = "重新检测"
    override val loadingLabel = "正在探测硬件解码与音频输出能力…"

    override val heroReadyTitle = "音频链路就绪"
    override val heroHwAccelTitle = "支持硬件解码加速"
    override val heroSoftwareOnlyTitle = "软件解码链路运行中"
    override val heroSubtitleAndroid = "已实时探测 MediaCodec 硬解、AudioTrack Float、Offload 与当前信号路径"
    override val heroSubtitleDesktop = "桌面端基于 FlickEngine 内置解码器与 FFmpeg 扩展，实时展示输出链路"
    override val heroMetricFormats = "支持格式"
    override val heroMetricHwDecoders = "硬解组件"
    override val heroMetricOutputs = "输出路由"

    override val signalPathTitle = "实时播放链路"
    override val signalPathOpenEngine = "引擎设置"
    override val signalPathOpenEffects = "音效 / DSP"
    override val nodeSource = "音源"
    override val nodeDecoder = "解码器"
    override val nodeResampler = "重采样"
    override val nodeDsp = "DSP 音效"
    override val nodeEngine = "播放引擎"
    override val nodeOutput = "输出设备"
    override val resamplerBypass = "直通（无 SRC）"
    override val resamplerActive = "已重采样（SRC）"
    override val dspBypass = "绕过（直通）"
    override val decoderUnknown = "播放后显示实际匹配解码器"
    override val modeExclusive = "独占直通"
    override val modeUsbDirect = "USB UAC2 直通"
    override val modeBitPerfectMixer = "Bit-Perfect Mixer"
    override val modeSharedMixer = "系统共享混音"
    override fun peakRiskBanner(peakDb: String, recommendedDb: String) =
        "预计峰值 $peakDb，存在削波风险，建议前级调整至 $recommendedDb"

    override val hardwareTitle = "音频硬件与输出能力"
    override val labelBackend = "底层输出栈"
    override val labelSampleRate = "原生采样率"
    override fun supportingBufferFrames(frames: Int) = "缓冲区 $frames 帧"
    override val labelPcmFloat = "PCM Float 输出"
    override val supportingPcmFloat = "32-bit 浮点高精度路径"
    override val labelLowLatency = "低延迟音频"
    override fun supportingProAudio(value: String) = "专业音频：$value"
    override val labelSpatialAudio = "空间音频"
    override val labelBitPerfectApi = "Bit-Perfect API"
    override val labelWasapiExclusive = "WASAPI 独占"
    override val labelFlickNative = "FlickEngine 原生"
    override val labelFfmpegExt = "FFmpeg 扩展解码"
    override val labelPlayerEngine = "播放引擎组件"
    override val yes = "支持"
    override val no = "不支持"
    override val unknownShort = "—"
    override val offloadSectionTitle = "硬件 Offload 卸载支持"
    override val offloadEmpty = "当前平台或设备未声明硬件音频 Offload 格式"
    override val outputRoutesTitle = "已连接输出路由"
    override val outputRoutesEmpty = "暂未检测到可用音频输出设备"
    override val outputBadgeActive = "当前输出"
    override val outputBadgeDefault = "系统默认"
    override fun outputBattery(percent: Int) = "电量 $percent%"

    override val formatsTitle = "格式解码支持矩阵"
    override fun formatsSummary(supported: Int, total: Int) = "$supported / $total 可播放"
    override val tierHardware = "硬件加速"
    override val tierPlatformSw = "系统软解"
    override val tierEngineSw = "引擎内置"
    override val tierExtensionSw = "FFmpeg 扩展"
    override val tierUnsupported = "不支持"
    override val chipOffload = "Offload"

    override val decodersTitle = "解码器清单"
    override val filterAll = "全部"
    override val filterHardware = "硬解"
    override val filterSoftware = "软解"
    override val filterExtension = "扩展"
    override val decodersEmptyAll = "未检测到可用音频解码器"
    override val decodersEmptyHardwareDesktop = "桌面端音频播放统一走 FlickEngine（Symphonia / libopus / libwavpack）及 FFmpeg 软解，无 MediaCodec 硬解组件。"
    override val decodersEmptyHardwareAndroid = "当前设备未向 MediaCodecList 暴露独立的音频硬件解码器。"
    override val decodersEmptyFilter = "当前筛选条件下没有匹配的解码器"
    override fun decoderMaxInstances(count: Int) = "最多 $count 实例"
    override val showAllDecoders = "展开全部"
    override val collapseDecoders = "收起列表"
    override val badgeHw = "硬解"
    override val badgeSw = "软解"
    override val badgeEngine = "内置"
    override val badgeFfmpeg = "FFmpeg"

    override val deviceInfoTitle = "设备、内存与存储"
    override val keyManufacturer = "制造商"
    override val keyModel = "型号"
    override val keyBrand = "品牌"
    override val keyDevice = "代号"
    override val keyOsVersion = "系统版本"
    override val keySdkVersion = "API 级别"
    override val keyHardware = "硬件平台"
    override val keyAbi = "架构 / ABI"
    override val keyCpuCores = "CPU 核心"
    override val keyRuntime = "运行时"
    override val memoryRamLabel = "系统内存占用"
    override val memoryHeapLabel = "应用堆内存"
    override val storageUsedLabel = "存储空间占用"
    override fun sizeOfTotal(avail: String, total: String) = "可用 $avail / 共 $total"
    override val lowRamWarning = "系统当前标记为低内存设备"
    override val lessThanOnePercent = "<1%"

    override val reportTitle = "能力与链路报告"
    override val reportDescription = "将设备硬解清单、输出规格与当前实时信号路径导出为纯文本，便于排障反馈。"
    override val reportCopy = "复制报告"
    override val reportCopied = "设备能力报告已复制到剪贴板"
    override val reportPreviewToggleShow = "展开文本预览"
    override val reportPreviewToggleHide = "收起文本预览"
}

object DeviceCapabilitiesStringsEn : DeviceCapabilitiesStrings {
    override val screenTitle = "Device Capabilities & Chain"
    override val entryTitle = "Device capabilities & chain"
    override val entrySubtitle = "Inspect hardware decoders, output specs, offload, and live signal path"
    override val entryBadge = "Chain"
    override val refreshAction = "Refresh"
    override val loadingLabel = "Probing hardware decoders and audio output capabilities…"

    override val heroReadyTitle = "Audio pipeline ready"
    override val heroHwAccelTitle = "Hardware decoding available"
    override val heroSoftwareOnlyTitle = "Software decoding pipeline"
    override val heroSubtitleAndroid = "Live probe of MediaCodec HW decoders, PCM Float, offload, and active signal path"
    override val heroSubtitleDesktop = "Desktop uses FlickEngine built-in decoders and FFmpeg extension with live routing"
    override val heroMetricFormats = "Formats"
    override val heroMetricHwDecoders = "HW Decoders"
    override val heroMetricOutputs = "Outputs"

    override val signalPathTitle = "Live playback chain"
    override val signalPathOpenEngine = "Engine"
    override val signalPathOpenEffects = "Audio FX"
    override val nodeSource = "Source"
    override val nodeDecoder = "Decoder"
    override val nodeResampler = "Resampler"
    override val nodeDsp = "DSP"
    override val nodeEngine = "Engine"
    override val nodeOutput = "Output"
    override val resamplerBypass = "Bypass (no SRC)"
    override val resamplerActive = "Resampled (SRC)"
    override val dspBypass = "Bypass"
    override val decoderUnknown = "Shown once playback starts"
    override val modeExclusive = "Exclusive"
    override val modeUsbDirect = "USB UAC2 Direct"
    override val modeBitPerfectMixer = "Bit-Perfect Mixer"
    override val modeSharedMixer = "Shared Mixer"
    override fun peakRiskBanner(peakDb: String, recommendedDb: String) =
        "Estimated peak $peakDb may clip; consider setting preamp to $recommendedDb"

    override val hardwareTitle = "Audio hardware & output"
    override val labelBackend = "Output stack"
    override val labelSampleRate = "Native sample rate"
    override fun supportingBufferFrames(frames: Int) = "$frames frames/buffer"
    override val labelPcmFloat = "PCM Float output"
    override val supportingPcmFloat = "32-bit float precision path"
    override val labelLowLatency = "Low latency audio"
    override fun supportingProAudio(value: String) = "Pro audio: $value"
    override val labelSpatialAudio = "Spatial audio"
    override val labelBitPerfectApi = "Bit-Perfect API"
    override val labelWasapiExclusive = "WASAPI Exclusive"
    override val labelFlickNative = "FlickEngine Native"
    override val labelFfmpegExt = "FFmpeg Extension"
    override val labelPlayerEngine = "Player engine"
    override val yes = "Yes"
    override val no = "No"
    override val unknownShort = "—"
    override val offloadSectionTitle = "Hardware offload support"
    override val offloadEmpty = "No hardware audio offload formats reported on this device"
    override val outputRoutesTitle = "Connected output routes"
    override val outputRoutesEmpty = "No active audio output routes detected"
    override val outputBadgeActive = "Active"
    override val outputBadgeDefault = "Default"
    override fun outputBattery(percent: Int) = "Battery $percent%"

    override val formatsTitle = "Format support matrix"
    override fun formatsSummary(supported: Int, total: Int) = "$supported / $total playable"
    override val tierHardware = "Hardware"
    override val tierPlatformSw = "Platform SW"
    override val tierEngineSw = "Engine"
    override val tierExtensionSw = "FFmpeg Ext"
    override val tierUnsupported = "Unsupported"
    override val chipOffload = "Offload"

    override val decodersTitle = "Decoders"
    override val filterAll = "All"
    override val filterHardware = "HW"
    override val filterSoftware = "SW"
    override val filterExtension = "Ext"
    override val decodersEmptyAll = "No audio decoders reported"
    override val decodersEmptyHardwareDesktop = "Desktop audio decoding runs on FlickEngine (Symphonia / libopus / libwavpack) and FFmpeg without MediaCodec HW decoders."
    override val decodersEmptyHardwareAndroid = "No dedicated hardware audio decoders exposed by MediaCodecList."
    override val decodersEmptyFilter = "No decoders match this filter"
    override fun decoderMaxInstances(count: Int) = "Max $count instances"
    override val showAllDecoders = "Show all"
    override val collapseDecoders = "Collapse"
    override val badgeHw = "HW"
    override val badgeSw = "SW"
    override val badgeEngine = "Engine"
    override val badgeFfmpeg = "FFmpeg"

    override val deviceInfoTitle = "Device, memory & storage"
    override val keyManufacturer = "Manufacturer"
    override val keyModel = "Model"
    override val keyBrand = "Brand"
    override val keyDevice = "Device"
    override val keyOsVersion = "OS Version"
    override val keySdkVersion = "API Level"
    override val keyHardware = "Hardware"
    override val keyAbi = "ABI / Arch"
    override val keyCpuCores = "CPU Cores"
    override val keyRuntime = "Runtime"
    override val memoryRamLabel = "System RAM used"
    override val memoryHeapLabel = "App heap used"
    override val storageUsedLabel = "Storage used"
    override fun sizeOfTotal(avail: String, total: String) = "$avail free / $total total"
    override val lowRamWarning = "System reports a low-RAM device"
    override val lessThanOnePercent = "<1%"

    override val reportTitle = "Capability report"
    override val reportDescription = "Copy a plain-text snapshot of decoders, output specs, and the live signal path for troubleshooting."
    override val reportCopy = "Copy report"
    override val reportCopied = "Device capabilities report copied to clipboard"
    override val reportPreviewToggleShow = "Show text preview"
    override val reportPreviewToggleHide = "Hide text preview"
}
