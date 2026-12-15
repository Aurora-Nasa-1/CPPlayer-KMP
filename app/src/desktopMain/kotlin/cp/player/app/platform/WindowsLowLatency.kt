package cp.player.app.platform

import cp.player.core.util.defaultSettingsStorage
import java.lang.foreign.Arena
import java.lang.foreign.FunctionDescriptor
import java.lang.foreign.Linker
import java.lang.foreign.MemorySegment
import java.lang.foreign.SymbolLookup
import java.lang.foreign.ValueLayout
import java.lang.invoke.MethodHandle
import java.nio.charset.StandardCharsets

/**
 * Windows 桌面端低延迟管线接入（NVIDIA Reflex + AMD Radeon Anti-Lag 2）。
 *
 * 零外部 SDK / Streamline DLL 依赖（零体积增长），全程通过 Java FFM 直连显卡驱动与
 * 进程内已随 Nucleus Tao 加载的 ANGLE `libEGL.dll`：
 * - **NVIDIA Reflex**：经由 `eglGetCurrentDisplay()` → `EGL_DEVICE_EXT` →
 *   `EGL_D3D11_DEVICE_ANGLE` 取回 ANGLE 底层 `ID3D11Device*`，调用 `nvapi64.dll` 的
 *   `NvAPI_D3D_SetSleepMode`、`NvAPI_D3D_Sleep`、`NvAPI_D3D_SetLatencyMarker` 与
 *   `NvAPI_D3D_GetSleepStatus` / `NvAPI_D3D_GetLatency`。
 * - **AMD Radeon Anti-Lag 2**：按 GPUOpen `ffx_antilag2_dx11.h` ABI 绑定已加载的
 *   `amdxx64.dll` 导出函数 `AmdDxExtCreate11` 与 `IAmdDxExtAntiLagApi` COM vtable。
 *
 * ⚠️ 每个 FFM downcall 签名均须在 `app/graalvm/reachability-metadata.json` 的
 * `foreign.downcalls` 登记；结构体严格按 MSVC x64 对齐（NVAPI Reflex 为 pack 8，
 * AMD `APIData_v1` 为 32 字节）。
 */
internal object WindowsLowLatency {

    private const val KEY_MODE = "desktop_low_latency_mode"
    private const val OVERRIDE_MODE = "cp.player.lowLatency"

    enum class Mode(val storage: String, val label: String, val note: String) {
        ENABLED(
            "on",
            "开启（自动匹配 Reflex / Anti-Lag 2）",
            "自动识别当前 GPU 驱动并启用 NVIDIA Reflex 低延迟或 AMD Radeon Anti-Lag 2，空闲静止时不增加功耗。",
        ),
        BOOST(
            "boost",
            "开启 + Boost（最高频率低延迟）",
            "NVIDIA 额外启用 Reflex + Boost（请求最高 GPU 频率）；AMD 同步启用 Radeon Anti-Lag 2。",
        ),
        OFF(
            "off",
            "关闭",
            "完全不调用驱动低延迟同步与帧延迟标记接口。",
        );

        companion object {
            fun fromStorage(raw: String?): Mode =
                entries.firstOrNull { it.storage.equals(raw?.trim(), ignoreCase = true) || it.name.equals(raw?.trim(), ignoreCase = true) }
                    ?: ENABLED
        }
    }

    enum class VendorBackend { NONE, NVIDIA_REFLEX, AMD_ANTI_LAG_2 }

    // ======================== 常量与 ABI 布局（供单元测试复核） ========================

    private const val EGL_DEVICE_EXT = 0x322C
    private const val EGL_D3D11_DEVICE_ANGLE = 0x33A1

    // NVIDIA NVAPI Reflex 函数 ID（nvapi_interface.h）
    private const val ID_D3D_GET_SLEEP_STATUS = 0xAEF96CA1L
    private const val ID_D3D_SET_SLEEP_MODE = 0xAC1CA9E0L
    private const val ID_D3D_SLEEP = 0x852CD1D2L
    private const val ID_D3D_GET_LATENCY = 0x1A587F9CL
    private const val ID_D3D_SET_LATENCY_MARKER = 0xD9984C05L

    // NVIDIA Reflex 结构体尺寸与版本（nvapi.h #pragma pack(push, 8)）
    internal const val NV_SET_SLEEP_MODE_PARAMS_SIZE = 44
    internal const val NV_SET_SLEEP_MODE_PARAMS_VER1 = NV_SET_SLEEP_MODE_PARAMS_SIZE or (1 shl 16)
    internal const val NV_OFF_SLEEP_MODE_LOW_LATENCY = 4L
    internal const val NV_OFF_SLEEP_MODE_BOOST = 5L
    internal const val NV_OFF_SLEEP_MODE_MIN_INTERVAL_US = 8L
    internal const val NV_OFF_SLEEP_MODE_USE_MARKERS = 12L
    internal const val NV_OFF_SLEEP_MODE_USE_MIN_QUEUE = 13L

    internal const val NV_GET_SLEEP_STATUS_PARAMS_SIZE = 136
    internal const val NV_GET_SLEEP_STATUS_PARAMS_VER1 = NV_GET_SLEEP_STATUS_PARAMS_SIZE or (1 shl 16)
    internal const val NV_OFF_STATUS_LOW_LATENCY = 4L
    internal const val NV_OFF_STATUS_FS_VRR = 5L
    internal const val NV_OFF_STATUS_CPL_VSYNC_ON = 6L
    internal const val NV_OFF_STATUS_SLEEP_INTERVAL_US = 8L
    internal const val NV_OFF_STATUS_USE_GAME_SLEEP = 12L

    internal const val NV_LATENCY_MARKER_PARAMS_SIZE = 88
    internal const val NV_LATENCY_MARKER_PARAMS_VER1 = NV_LATENCY_MARKER_PARAMS_SIZE or (1 shl 16)
    internal const val NV_OFF_MARKER_FRAME_ID = 8L
    internal const val NV_OFF_MARKER_TYPE = 16L

    internal const val NV_LATENCY_RESULT_PARAMS_SIZE = 15400
    internal const val NV_LATENCY_RESULT_PARAMS_VER1 = NV_LATENCY_RESULT_PARAMS_SIZE or (1 shl 16)
    internal const val NV_FRAME_REPORT_OFFSET = 8L
    internal const val NV_FRAME_REPORT_STRIDE = 240L
    internal const val NV_FRAME_REPORT_COUNT = 64
    internal const val NV_OFF_REPORT_FRAME_ID = 0L
    internal const val NV_OFF_REPORT_INPUT_SAMPLE = 8L
    internal const val NV_OFF_REPORT_SIM_START = 16L
    internal const val NV_OFF_REPORT_PRESENT_END = 56L
    internal const val NV_OFF_REPORT_GPU_RENDER_END = 104L
    internal const val NV_OFF_REPORT_GPU_ACTIVE_US = 112L
    internal const val NV_OFF_REPORT_GPU_FRAME_US = 116L

    internal const val NV_MARKER_SIMULATION_START = 0
    internal const val NV_MARKER_SIMULATION_END = 1
    internal const val NV_MARKER_RENDERSUBMIT_START = 2
    internal const val NV_MARKER_RENDERSUBMIT_END = 3
    internal const val NV_MARKER_PRESENT_START = 4
    internal const val NV_MARKER_PRESENT_END = 5
    internal const val NV_MARKER_INPUT_SAMPLE = 6
    internal const val NV_MARKER_PC_LATENCY_PING = 8

    // AMD Radeon Anti-Lag 2 DX11 ABI（ffx_antilag2_dx11.h）
    internal const val AMD_REQUEST_MAGIC = -0x40c7f143a54b2f5aL // 0xbf380ebc5ab4d0a6
    internal const val AMD_API_DATA_V1_SIZE = 32
    internal const val AMD_API_DATA_V1_VERSION = 1
    internal const val AMD_OFF_API_UI_SIZE = 0L
    internal const val AMD_OFF_API_UI_VERSION = 4L
    internal const val AMD_OFF_API_MODE = 8L
    internal const val AMD_OFF_API_CONTROL_STR = 16L
    internal const val AMD_OFF_API_CONTROL_STR_LEN = 24L
    internal const val AMD_OFF_API_MAX_FPS = 28L
    internal const val AMD_MODE_ENABLE = 1
    internal const val AMD_MODE_DISABLE = 2
    internal const val AMD_VTABLE_RELEASE_INDEX = 1L
    internal const val AMD_VTABLE_UPDATE_INDEX = 3L
    internal const val AMD_OSD_CONTROL_STRING = "delag_next_osd_supported_in_dxxp = 1"

    private const val PRESENT_END_MAX_GAP_NS = 250_000_000L
    private const val TELEMETRY_POLL_NS = 1_000_000_000L

    private val prefs by lazy { defaultSettingsStorage() }
    private val isWindowsHost: Boolean =
        System.getProperty("os.name").orEmpty().contains("windows", ignoreCase = true)

    @Volatile
    private var desiredMode: Mode = resolveInitialMode()

    @Volatile
    private var activeVendor: VendorBackend = VendorBackend.NONE

    @Volatile
    private var statusSummaryText: String = if (isWindowsHost) {
        if (desiredMode == Mode.OFF) "已关闭" else "待渲染出帧时绑定驱动"
    } else {
        "跳过：非 Windows 平台"
    }

    @Volatile
    private var telemetrySummaryText: String = "暂无帧时间遥测"

    @Volatile
    private var pcLatencySummaryText: String = if (isWindowsHost) {
        if (desiredMode == Mode.OFF) "已关闭" else "待出帧测量"
    } else {
        "不适用"
    }

    @Volatile
    private var frameRequester: (() -> Unit)? = null

    // ======================== 渲染线程私有热路径状态（0 堆分配） ========================

    private var boundThreadId: Long = -1L
    private var probeFinished = false
    private var shutdownDone = false

    // 共用自动生命周期原生内存（总计 ~16KB，仅首次探测分配一次）
    private var nativeArena: Arena? = null

    // NVIDIA Reflex 运行态
    private var nvD3d11Device: MemorySegment = MemorySegment.NULL
    private var nvSetSleepModeHandle: MethodHandle? = null
    private var nvGetSleepStatusHandle: MethodHandle? = null
    private var nvSleepHandle: MethodHandle? = null
    private var nvSetMarkerHandle: MethodHandle? = null
    private var nvGetLatencyHandle: MethodHandle? = null
    private var nvSleepParamsSeg: MemorySegment = MemorySegment.NULL
    private var nvStatusParamsSeg: MemorySegment = MemorySegment.NULL
    private var nvMarkerParamsSeg: MemorySegment = MemorySegment.NULL
    private var nvLatencyResultSeg: MemorySegment = MemorySegment.NULL
    private var nvAppliedMode: Mode? = null
    private var nvNextFrameId = 1L
    private var nvActiveFrameId = 0L
    private var nvPendingPresentFrameId = 0L
    private var nvLastPresentStartNs = 0L
    private var nvLastFrameSimStartNs = 0L
    private var nvLastPipelineSubmitUs = 0L
    private var nvRenderedFrames = 0L
    private var nvLastTelemetryNs = 0L
    private var nvLoggedFirstTelemetry = false
    private var nvLoggedFirstDriverReport = false

    // AMD Anti-Lag 2 运行态
    private var amdApiObj: MemorySegment = MemorySegment.NULL
    private var amdReleaseHandle: MethodHandle? = null
    private var amdUpdateHandle: MethodHandle? = null
    private var amdApiDataSeg: MemorySegment = MemorySegment.NULL
    private var amdControlStrSeg: MemorySegment = MemorySegment.NULL
    private var amdAppliedEnabled: Boolean? = null
    private var amdNextFrameId = 1L
    private var amdLastFrameSimStartNs = 0L
    private var amdRenderedFrames = 0L

    // ======================== 持久化与外部只读查询 ========================

    private fun resolveInitialMode(): Mode {
        val override = System.getProperty(OVERRIDE_MODE)
        if (!override.isNullOrBlank()) return Mode.fromStorage(override)
        return Mode.fromStorage(prefs.getString(KEY_MODE))
    }

    fun storedMode(): Mode = Mode.fromStorage(prefs.getString(KEY_MODE))

    fun effectiveMode(): Mode = desiredMode

    fun storeMode(mode: Mode) {
        prefs.putString(KEY_MODE, mode.storage)
        desiredMode = mode
        if (mode == Mode.OFF) {
            if (activeVendor == VendorBackend.NONE) {
                statusSummaryText = "已关闭"
                pcLatencySummaryText = "已关闭"
            }
        } else {
            runCatching { frameRequester?.invoke() }
        }
    }

    fun setFrameRequester(requester: (() -> Unit)?) {
        frameRequester = requester
        WindowsPclStats.setFrameRequester(requester)
    }

    fun activeVendor(): VendorBackend = activeVendor

    fun statusSummary(): String = statusSummaryText

    fun telemetrySummary(): String = telemetrySummaryText

    fun pcLatencySummary(): String = pcLatencySummaryText

    fun renderedFrameCount(): Long = when (activeVendor) {
        VendorBackend.NVIDIA_REFLEX -> nvRenderedFrames
        VendorBackend.AMD_ANTI_LAG_2 -> amdRenderedFrames
        VendorBackend.NONE -> 0L
    }

    fun isExternallyOverridden(): Boolean = !System.getProperty(OVERRIDE_MODE).isNullOrBlank()

    // ======================== 渲染帧生命周期钩子 ========================

    /**
     * 每帧 Compose 绘制开始前调用（必须在持有当前 EGL 上下文的渲染线程上）。
     * 关闭或不可用时仅执行两次原始比较，热路径 0 堆分配。
     */
    fun onBeforeFrame() {
        if (!isWindowsHost || shutdownDone) return
        val mode = desiredMode
        if (!probeFinished) {
            if (mode == Mode.OFF) return
            if (!claimOrCheckRenderThread()) return
            probeAndInitialize(mode)
        }
        if (boundThreadId != Thread.currentThread().threadId()) return

        when (activeVendor) {
            VendorBackend.NVIDIA_REFLEX -> beforeFrameNvidia(mode)
            VendorBackend.AMD_ANTI_LAG_2 -> beforeFrameAmd(mode)
            VendorBackend.NONE -> Unit
        }
    }

    /**
     * 每帧 Compose 绘制提交后调用（同一渲染线程）。
     */
    fun onAfterFrame() {
        if (!isWindowsHost || shutdownDone) return
        if (boundThreadId != Thread.currentThread().threadId()) return
        when (activeVendor) {
            VendorBackend.NVIDIA_REFLEX -> afterFrameNvidia()
            VendorBackend.AMD_ANTI_LAG_2 -> afterFrameAmd()
            VendorBackend.NONE -> Unit
        }
    }

    /**
     * 最小化到托盘停止渲染时清理挂起的 Present 尾标记，避免唤醒后误计入停顿时间。
     */
    fun onEnterTray() {
        nvPendingPresentFrameId = 0L
        nvActiveFrameId = 0L
    }

    /**
     * 应用退出时释放驱动状态。
     */
    fun shutdown() {
        shutdownDone = true
        WindowsPclStats.shutdown()
        when (activeVendor) {
            VendorBackend.NVIDIA_REFLEX -> {
                if (nvD3d11Device.address() != 0L) {
                    runCatching { applyNvidiaSleepMode(Mode.OFF) }
                }
            }
            VendorBackend.AMD_ANTI_LAG_2 -> {
                if (amdApiObj.address() != 0L) {
                    runCatching {
                        if (amdAppliedEnabled == true) {
                            applyAmdState(enabled = false)
                        }
                        amdReleaseHandle?.invokeWithArguments(amdApiObj)
                    }
                    amdApiObj = MemorySegment.NULL
                }
            }
            VendorBackend.NONE -> Unit
        }
        activeVendor = VendorBackend.NONE
    }

    // ======================== 探测与初始化（仅首帧执行一次） ========================

    private fun claimOrCheckRenderThread(): Boolean {
        val tid = Thread.currentThread().threadId()
        if (boundThreadId == -1L) {
            boundThreadId = tid
            return true
        }
        return boundThreadId == tid
    }

    private fun probeAndInitialize(mode: Mode) {
        probeFinished = true
        val arena = nativeArena ?: Arena.ofAuto().also { nativeArena = it }
        val linker = Linker.nativeLinker()

        // 1. 尝试先通过进程内已加载的 ANGLE libEGL.dll 取回当前上下文背后的 ID3D11Device*
        val d3d11Result = queryAngleD3d11Device(arena, linker)

        // 2. 若拿到了 ANGLE ID3D11Device*，先尝试绑定 NVIDIA Reflex（如非 N 卡设备驱动会返回非 OK）
        if (d3d11Result.device.address() != 0L && tryInitNvidiaReflex(arena, d3d11Result.device, mode)) {
            activeVendor = VendorBackend.NVIDIA_REFLEX
            WindowsPclStats.start()
            val boostTag = if (mode == Mode.BOOST) " + Boost" else ""
            statusSummaryText = "NVIDIA Reflex$boostTag 已生效（ANGLE D3D11）"
            pcLatencySummaryText = "待满 90 帧出驱动端到端（首帧起实时追踪中）"
            telemetrySummaryText = "已挂接 Sleep、LatencyMarker 与 ETW PCLStats"
            println("[LowLatency] $statusSummaryText")
            return
        }

        // 3. 尝试绑定 AMD Radeon Anti-Lag 2（检查进程是否已加载 amdxx64.dll）
        if (tryInitAmdAntiLag2(arena, linker, mode)) {
            activeVendor = VendorBackend.AMD_ANTI_LAG_2
            WindowsPclStats.start()
            statusSummaryText = "AMD Radeon Anti-Lag 2 已生效（amdxx64.dll）"
            pcLatencySummaryText = "管线提交追踪中（ETW PCLStats 已就绪）"
            telemetrySummaryText = "每帧注入 Anti-Lag 2 同步点（DX11 扩展直连）"
            println("[LowLatency] $statusSummaryText")
            return
        }

        activeVendor = VendorBackend.NONE
        statusSummaryText = when {
            d3d11Result.device.address() == 0L -> "未启用（${d3d11Result.note}）"
            else -> "未检测到受支持的 NVIDIA Reflex / AMD Anti-Lag 2 驱动"
        }
        telemetrySummaryText = "不可用：当前渲染设备未命中 Reflex / Anti-Lag 2"
        println("[LowLatency] $statusSummaryText")
    }

    private data class AngleD3d11Result(val device: MemorySegment, val note: String)

    private fun queryAngleD3d11Device(arena: Arena, linker: Linker): AngleD3d11Result = runCatching {
        val kernel32 = SymbolLookup.libraryLookup("kernel32", arena)
        val getModuleHandle = linker.downcallHandle(
            kernel32.find("GetModuleHandleA").orElseThrow(),
            FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.ADDRESS),
        )
        val getProcAddress = linker.downcallHandle(
            kernel32.find("GetProcAddress").orElseThrow(),
            FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.ADDRESS),
        )

        val eglModule = getModuleHandle.invokeWithArguments(
            arena.allocateFrom("libEGL.dll", StandardCharsets.US_ASCII),
        ) as MemorySegment
        if (eglModule.address() == 0L) {
            return@runCatching AngleD3d11Result(MemorySegment.NULL, "进程未加载 libEGL.dll（非 ANGLE 路径）")
        }

        val fnGetDisp = getProcAddress.invokeWithArguments(
            eglModule, arena.allocateFrom("eglGetCurrentDisplay", StandardCharsets.US_ASCII),
        ) as MemorySegment
        val fnQueryDisp = getProcAddress.invokeWithArguments(
            eglModule, arena.allocateFrom("eglQueryDisplayAttribEXT", StandardCharsets.US_ASCII),
        ) as MemorySegment
        val fnQueryDev = getProcAddress.invokeWithArguments(
            eglModule, arena.allocateFrom("eglQueryDeviceAttribEXT", StandardCharsets.US_ASCII),
        ) as MemorySegment

        if (fnGetDisp.address() == 0L || fnQueryDisp.address() == 0L || fnQueryDev.address() == 0L) {
            return@runCatching AngleD3d11Result(MemorySegment.NULL, "libEGL.dll 缺少 ANGLE 设备查询扩展")
        }

        val eglGetCurrentDisplay = linker.downcallHandle(fnGetDisp, FunctionDescriptor.of(ValueLayout.ADDRESS))
        val eglQueryDisplayAttribEXT = linker.downcallHandle(
            fnQueryDisp,
            FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT, ValueLayout.ADDRESS),
        )
        val eglQueryDeviceAttribEXT = linker.downcallHandle(
            fnQueryDev,
            FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.JAVA_INT, ValueLayout.ADDRESS),
        )

        val dpy = eglGetCurrentDisplay.invokeWithArguments() as MemorySegment
        if (dpy.address() == 0L) {
            return@runCatching AngleD3d11Result(MemorySegment.NULL, "当前线程未绑定 EGLDisplay")
        }

        val ptrOut = arena.allocate(ValueLayout.ADDRESS)
        val ok1 = eglQueryDisplayAttribEXT.invokeWithArguments(dpy, EGL_DEVICE_EXT, ptrOut) as Int
        val eglDev = ptrOut.get(ValueLayout.ADDRESS, 0)
        if (ok1 == 0 || eglDev.address() == 0L) {
            return@runCatching AngleD3d11Result(MemorySegment.NULL, "EGL_DEVICE_EXT 查询失败")
        }

        ptrOut.set(ValueLayout.ADDRESS, 0, MemorySegment.NULL)
        val ok2 = eglQueryDeviceAttribEXT.invokeWithArguments(eglDev, EGL_D3D11_DEVICE_ANGLE, ptrOut) as Int
        val d3dDev = ptrOut.get(ValueLayout.ADDRESS, 0)
        if (ok2 == 0 || d3dDev.address() == 0L) {
            return@runCatching AngleD3d11Result(MemorySegment.NULL, "EGL_D3D11_DEVICE_ANGLE 查询失败")
        }
        AngleD3d11Result(d3dDev, "OK")
    }.getOrElse { err ->
        AngleD3d11Result(MemorySegment.NULL, err.message ?: err::class.simpleName ?: "EGL 探测异常")
    }

    // ======================== NVIDIA Reflex 实现 ========================

    private fun tryInitNvidiaReflex(arena: Arena, d3dDevice: MemorySegment, mode: Mode): Boolean = runCatching {
        if (!WindowsNvapiRuntime.ensureInitialized()) return@runCatching false

        val setSleepMode = WindowsNvapiRuntime.resolveApiOrNull(
            ID_D3D_SET_SLEEP_MODE, ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS,
        ) ?: return@runCatching false
        val sleep = WindowsNvapiRuntime.resolveApiOrNull(
            ID_D3D_SLEEP, ValueLayout.JAVA_INT, ValueLayout.ADDRESS,
        ) ?: return@runCatching false
        val setMarker = WindowsNvapiRuntime.resolveApiOrNull(
            ID_D3D_SET_LATENCY_MARKER, ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS,
        ) ?: return@runCatching false
        val getSleepStatus = WindowsNvapiRuntime.resolveApiOrNull(
            ID_D3D_GET_SLEEP_STATUS, ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS,
        )
        val getLatency = WindowsNvapiRuntime.resolveApiOrNull(
            ID_D3D_GET_LATENCY, ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS,
        )

        val sleepSeg = arena.allocate(NV_SET_SLEEP_MODE_PARAMS_SIZE.toLong())
        val statusSeg = arena.allocate(NV_GET_SLEEP_STATUS_PARAMS_SIZE.toLong())
        val markerSeg = arena.allocate(NV_LATENCY_MARKER_PARAMS_SIZE.toLong())
        val latencySeg = arena.allocate(NV_LATENCY_RESULT_PARAMS_SIZE.toLong())

        fillSleepModeParams(
            seg = sleepSeg,
            lowLatency = mode != Mode.OFF,
            boost = mode == Mode.BOOST,
        )
        val rc = setSleepMode.invokeWithArguments(d3dDevice, sleepSeg) as Int
        if (rc != WindowsNvapiRuntime.NVAPI_OK) {
            return@runCatching false
        }

        nvD3d11Device = d3dDevice
        nvSetSleepModeHandle = setSleepMode
        nvSleepHandle = sleep
        nvSetMarkerHandle = setMarker
        nvGetSleepStatusHandle = getSleepStatus
        nvGetLatencyHandle = getLatency
        nvSleepParamsSeg = sleepSeg
        nvStatusParamsSeg = statusSeg
        nvMarkerParamsSeg = markerSeg
        nvLatencyResultSeg = latencySeg
        nvAppliedMode = mode
        true
    }.getOrDefault(false)

    private fun beforeFrameNvidia(mode: Mode) {
        if (nvAppliedMode != mode) {
            if (!applyNvidiaSleepMode(mode)) return
        }
        val nowNs = System.nanoTime()
        if (shouldRecordPresentEnd(nvPendingPresentFrameId, nvLastPresentStartNs, nowNs)) {
            emitNvidiaMarker(nvPendingPresentFrameId, NV_MARKER_PRESENT_END)
            WindowsPclStats.emitMarker(NV_MARKER_PRESENT_END, nvPendingPresentFrameId)
        }
        nvPendingPresentFrameId = 0L

        if (mode == Mode.OFF) {
            nvActiveFrameId = 0L
            return
        }

        val sleepRc = runCatching { nvSleepHandle?.invokeWithArguments(nvD3d11Device) as? Int }.getOrNull()
        if (sleepRc != WindowsNvapiRuntime.NVAPI_OK) {
            disableNvidiaOnError("NvAPI_D3D_Sleep 返回 $sleepRc")
            return
        }

        val fid = nvNextFrameId++
        nvActiveFrameId = fid
        nvLastFrameSimStartNs = System.nanoTime()
        if (WindowsPclStats.consumePendingPing()) {
            emitNvidiaMarker(fid, NV_MARKER_PC_LATENCY_PING)
            WindowsPclStats.emitMarker(NV_MARKER_PC_LATENCY_PING, fid)
        }
        emitNvidiaMarker(fid, NV_MARKER_SIMULATION_START)
        WindowsPclStats.emitMarker(NV_MARKER_SIMULATION_START, fid)
        emitNvidiaMarker(fid, NV_MARKER_INPUT_SAMPLE)
        emitNvidiaMarker(fid, NV_MARKER_SIMULATION_END)
        WindowsPclStats.emitMarker(NV_MARKER_SIMULATION_END, fid)
        emitNvidiaMarker(fid, NV_MARKER_RENDERSUBMIT_START)
        WindowsPclStats.emitMarker(NV_MARKER_RENDERSUBMIT_START, fid)
    }

    private fun afterFrameNvidia() {
        val fid = nvActiveFrameId
        if (fid <= 0L) return
        nvActiveFrameId = 0L

        emitNvidiaMarker(fid, NV_MARKER_RENDERSUBMIT_END)
        WindowsPclStats.emitMarker(NV_MARKER_RENDERSUBMIT_END, fid)
        emitNvidiaMarker(fid, NV_MARKER_PRESENT_START)
        WindowsPclStats.emitMarker(NV_MARKER_PRESENT_START, fid)

        nvPendingPresentFrameId = fid
        val nowNs = System.nanoTime()
        nvLastPresentStartNs = nowNs
        nvRenderedFrames++
        if (nvLastFrameSimStartNs > 0L) {
            nvLastPipelineSubmitUs = ((nowNs - nvLastFrameSimStartNs) / 1000L).coerceAtLeast(1L)
        }

        if (nowNs - nvLastTelemetryNs >= TELEMETRY_POLL_NS || nvRenderedFrames <= 2L || (!nvLoggedFirstDriverReport && nvRenderedFrames >= 90L)) {
            nvLastTelemetryNs = nowNs
            pollNvidiaTelemetry()
        }
    }

    private fun applyNvidiaSleepMode(mode: Mode): Boolean {
        val handle = nvSetSleepModeHandle ?: return false
        fillSleepModeParams(
            seg = nvSleepParamsSeg,
            lowLatency = mode != Mode.OFF,
            boost = mode == Mode.BOOST,
        )
        val rc = runCatching { handle.invokeWithArguments(nvD3d11Device, nvSleepParamsSeg) as Int }.getOrElse { -1 }
        if (rc != WindowsNvapiRuntime.NVAPI_OK) {
            disableNvidiaOnError("NvAPI_D3D_SetSleepMode 返回 $rc")
            return false
        }
        nvAppliedMode = mode
        statusSummaryText = when (mode) {
            Mode.ENABLED -> "NVIDIA Reflex 已生效（ANGLE D3D11）"
            Mode.BOOST -> "NVIDIA Reflex + Boost 已生效（ANGLE D3D11）"
            Mode.OFF -> "NVIDIA Reflex 已关闭（保留句柄待开启）"
        }
        return true
    }

    private fun emitNvidiaMarker(frameId: Long, markerType: Int) {
        val handle = nvSetMarkerHandle ?: return
        fillLatencyMarkerParams(nvMarkerParamsSeg, frameId, markerType)
        runCatching { handle.invokeWithArguments(nvD3d11Device, nvMarkerParamsSeg) }
    }

    private fun pollNvidiaTelemetry() {
        val statusPart = nvGetSleepStatusHandle?.let { handle ->
            runCatching {
                nvStatusParamsSeg.fill(0)
                nvStatusParamsSeg.set(ValueLayout.JAVA_INT, 0L, NV_GET_SLEEP_STATUS_PARAMS_VER1)
                val rc = handle.invokeWithArguments(nvD3d11Device, nvStatusParamsSeg) as Int
                if (rc != WindowsNvapiRuntime.NVAPI_OK) return@let null
                val ll = nvStatusParamsSeg.get(ValueLayout.JAVA_BYTE, NV_OFF_STATUS_LOW_LATENCY).toInt() and 0xFF
                val sleepActive = nvStatusParamsSeg.get(ValueLayout.JAVA_BYTE, NV_OFF_STATUS_USE_GAME_SLEEP).toInt() and 0xFF
                val sleepUs = nvStatusParamsSeg.get(ValueLayout.JAVA_INT, NV_OFF_STATUS_SLEEP_INTERVAL_US)
                "驱动低延迟=$ll | Sleep调用=$sleepActive | 睡眠=${sleepUs}μs"
            }.getOrNull()
        }

        val sample = nvGetLatencyHandle?.let { handle ->
            runCatching {
                nvLatencyResultSeg.fill(0)
                nvLatencyResultSeg.set(ValueLayout.JAVA_INT, 0L, NV_LATENCY_RESULT_PARAMS_VER1)
                val rc = handle.invokeWithArguments(nvD3d11Device, nvLatencyResultSeg) as Int
                if (rc != WindowsNvapiRuntime.NVAPI_OK) return@let null
                parseLatestLatencySample(nvLatencyResultSeg)
            }.getOrNull()
        }

        val pclEtWTag = if (WindowsPclStats.isConsumerListening()) "ETW监听=活跃" else "ETW监听=就绪"
        pcLatencySummaryText = when {
            sample != null && sample.pcLatencyUs > 0L ->
                "${"%.2f".format(sample.pcLatencyUs / 1000.0)} ms（驱动端到端 · GPU ${"%.2f".format(sample.gpuActiveUs / 1000.0)} ms）"
            nvLastPipelineSubmitUs > 0L ->
                "管线提交 ${"%.2f".format(nvLastPipelineSubmitUs / 1000.0)} ms（已出 $nvRenderedFrames 帧，满90帧出驱动端到端）"
            else -> "等待出帧测量"
        }

        val latencyPart = sample?.let {
            "GPU渲染=${it.gpuActiveUs}μs | 帧间隔=${"%.1f".format(it.gpuFrameUs / 1000.0)}ms"
        }

        telemetrySummaryText = listOfNotNull(statusPart, latencyPart, pclEtWTag)
            .joinToString(" · ")
            .ifEmpty { "Reflex 已挂载 · $pclEtWTag" }

        if (!nvLoggedFirstTelemetry) {
            nvLoggedFirstTelemetry = true
            println("[LowLatency] 首次遥测: $pcLatencySummaryText | $telemetrySummaryText")
        }
        if (!nvLoggedFirstDriverReport && sample != null && sample.pcLatencyUs > 0L) {
            nvLoggedFirstDriverReport = true
            println("[LowLatency] 驱动端到端延迟就绪: $pcLatencySummaryText | $telemetrySummaryText")
        }
    }

    private fun disableNvidiaOnError(reason: String) {
        activeVendor = VendorBackend.NONE
        nvActiveFrameId = 0L
        nvPendingPresentFrameId = 0L
        statusSummaryText = "NVIDIA Reflex 已停用（$reason）"
        println("[LowLatency] $statusSummaryText")
    }

    // ======================== AMD Radeon Anti-Lag 2 实现 ========================

    private fun tryInitAmdAntiLag2(arena: Arena, linker: Linker, mode: Mode): Boolean = runCatching {
        val kernel32 = SymbolLookup.libraryLookup("kernel32", arena)
        val getModuleHandle = linker.downcallHandle(
            kernel32.find("GetModuleHandleA").orElseThrow(),
            FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.ADDRESS),
        )
        val getProcAddress = linker.downcallHandle(
            kernel32.find("GetProcAddress").orElseThrow(),
            FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.ADDRESS),
        )

        val amdModule = getModuleHandle.invokeWithArguments(
            arena.allocateFrom("amdxx64.dll", StandardCharsets.US_ASCII),
        ) as MemorySegment
        if (amdModule.address() == 0L) return@runCatching false

        val fnCreate = getProcAddress.invokeWithArguments(
            amdModule, arena.allocateFrom("AmdDxExtCreate11", StandardCharsets.US_ASCII),
        ) as MemorySegment
        if (fnCreate.address() == 0L) return@runCatching false

        val createHandle = linker.downcallHandle(
            fnCreate,
            FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS),
        )

        val ppApi = arena.allocate(ValueLayout.ADDRESS)
        ppApi.set(ValueLayout.JAVA_LONG, 0L, AMD_REQUEST_MAGIC)

        val hr = createHandle.invokeWithArguments(MemorySegment.NULL, ppApi) as Int
        val apiPtr = ppApi.get(ValueLayout.ADDRESS, 0L)
        if (hr != 0 || apiPtr.address() == 0L) return@runCatching false

        // 读取 COM 接口首指针上的 vtable 指针，再取 Release(slot 1) 与 UpdateAntiLagStateDx11(slot 3)
        val vtablePtr = apiPtr.reinterpret(ValueLayout.ADDRESS.byteSize(), arena, null)
            .get(ValueLayout.ADDRESS, 0L)
        if (vtablePtr.address() == 0L) return@runCatching false

        val vtable = vtablePtr.reinterpret(4L * ValueLayout.ADDRESS.byteSize(), arena, null)
        val releaseFn = vtable.get(ValueLayout.ADDRESS, AMD_VTABLE_RELEASE_INDEX * ValueLayout.ADDRESS.byteSize())
        val updateFn = vtable.get(ValueLayout.ADDRESS, AMD_VTABLE_UPDATE_INDEX * ValueLayout.ADDRESS.byteSize())
        if (releaseFn.address() == 0L || updateFn.address() == 0L) return@runCatching false

        val releaseHandle = linker.downcallHandle(
            releaseFn,
            FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS),
        )
        val updateHandle = linker.downcallHandle(
            updateFn,
            FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS),
        )

        val dataSeg = arena.allocate(AMD_API_DATA_V1_SIZE.toLong())
        val ctrlStrSeg = arena.allocateFrom(AMD_OSD_CONTROL_STRING, StandardCharsets.US_ASCII)

        // 官方 Initialize() 规范：先以 eMode=2 (disabled) 握手一次，非 S_OK 则立即 Release
        fillAmdApiData(dataSeg, enabled = false, controlStr = MemorySegment.NULL, controlStrLen = 0)
        val initHr = updateHandle.invokeWithArguments(apiPtr, dataSeg) as Int
        if (initHr != 0) {
            runCatching { releaseHandle.invokeWithArguments(apiPtr) }
            return@runCatching false
        }

        amdApiObj = apiPtr
        amdReleaseHandle = releaseHandle
        amdUpdateHandle = updateHandle
        amdApiDataSeg = dataSeg
        amdControlStrSeg = ctrlStrSeg
        amdAppliedEnabled = false

        if (mode != Mode.OFF) {
            applyAmdState(enabled = true)
        }
        true
    }.getOrDefault(false)

    private fun beforeFrameAmd(mode: Mode) {
        val targetEnabled = mode != Mode.OFF
        if (amdAppliedEnabled != targetEnabled) {
            if (!applyAmdState(targetEnabled)) return
        }
        if (!targetEnabled) return
        val hr = runCatching {
            amdUpdateHandle?.invokeWithArguments(amdApiObj, MemorySegment.NULL) as? Int
        }.getOrNull()
        if (hr != 0 && hr != 1) { // S_OK(0) / S_FALSE(1) 均按官方头文件视为成功
            activeVendor = VendorBackend.NONE
            statusSummaryText = "AMD Anti-Lag 2 已停用（Update 返回 $hr）"
            println("[LowLatency] $statusSummaryText")
            return
        }
        amdLastFrameSimStartNs = System.nanoTime()
        val fid = amdNextFrameId++
        if (WindowsPclStats.consumePendingPing()) {
            WindowsPclStats.emitMarker(NV_MARKER_PC_LATENCY_PING, fid)
        }
        WindowsPclStats.emitMarker(NV_MARKER_SIMULATION_START, fid)
        WindowsPclStats.emitMarker(NV_MARKER_SIMULATION_END, fid)
        WindowsPclStats.emitMarker(NV_MARKER_RENDERSUBMIT_START, fid)
    }

    private fun afterFrameAmd() {
        if (desiredMode == Mode.OFF) return
        val fid = (amdNextFrameId - 1L).coerceAtLeast(1L)
        WindowsPclStats.emitMarker(NV_MARKER_RENDERSUBMIT_END, fid)
        WindowsPclStats.emitMarker(NV_MARKER_PRESENT_START, fid)
        amdRenderedFrames++
        if (amdLastFrameSimStartNs > 0L) {
            val submitUs = ((System.nanoTime() - amdLastFrameSimStartNs) / 1000L).coerceAtLeast(1L)
            pcLatencySummaryText = "管线提交 ${"%.2f".format(submitUs / 1000.0)} ms（已出 $amdRenderedFrames 帧 · Anti-Lag 2）"
            val etwTag = if (WindowsPclStats.isConsumerListening()) "ETW监听=活跃" else "ETW监听=就绪"
            telemetrySummaryText = "Anti-Lag 2 同步活跃 · $etwTag"
        }
        WindowsPclStats.emitMarker(NV_MARKER_PRESENT_END, fid)
    }

    private fun applyAmdState(enabled: Boolean): Boolean {
        val handle = amdUpdateHandle ?: return false
        fillAmdApiData(
            seg = amdApiDataSeg,
            enabled = enabled,
            controlStr = amdControlStrSeg,
            controlStrLen = AMD_OSD_CONTROL_STRING.length,
        )
        val hr = runCatching { handle.invokeWithArguments(amdApiObj, amdApiDataSeg) as Int }.getOrElse { -1 }
        if (hr != 0 && hr != 1) {
            activeVendor = VendorBackend.NONE
            statusSummaryText = "AMD Anti-Lag 2 状态切换失败（hr=$hr）"
            return false
        }
        amdAppliedEnabled = enabled
        statusSummaryText = if (enabled) {
            "AMD Radeon Anti-Lag 2 已生效（amdxx64.dll）"
        } else {
            "AMD Radeon Anti-Lag 2 已暂停"
        }
        return true
    }

    // ======================== 纯逻辑与结构体布局助手（可单元测试） ========================

    internal data class LatencySample(
        val frameId: Long,
        val pcLatencyUs: Long,
        val gpuActiveUs: Int,
        val gpuFrameUs: Int,
    )

    internal fun shouldRecordPresentEnd(
        pendingFrameId: Long,
        lastPresentStartNs: Long,
        nowNs: Long,
    ): Boolean {
        if (pendingFrameId <= 0L) return false
        val delta = nowNs - lastPresentStartNs
        return delta in 0L..PRESENT_END_MAX_GAP_NS
    }

    internal fun fillSleepModeParams(
        seg: MemorySegment,
        lowLatency: Boolean,
        boost: Boolean,
        minimumIntervalUs: Int = 0,
    ) {
        seg.fill(0)
        seg.set(ValueLayout.JAVA_INT, 0L, NV_SET_SLEEP_MODE_PARAMS_VER1)
        seg.set(ValueLayout.JAVA_BYTE, NV_OFF_SLEEP_MODE_LOW_LATENCY, if (lowLatency) 1 else 0)
        seg.set(ValueLayout.JAVA_BYTE, NV_OFF_SLEEP_MODE_BOOST, if (lowLatency && boost) 1 else 0)
        seg.set(ValueLayout.JAVA_INT, NV_OFF_SLEEP_MODE_MIN_INTERVAL_US, minimumIntervalUs)
        seg.set(ValueLayout.JAVA_BYTE, NV_OFF_SLEEP_MODE_USE_MARKERS, if (lowLatency) 1 else 0)
        seg.set(ValueLayout.JAVA_BYTE, NV_OFF_SLEEP_MODE_USE_MIN_QUEUE, if (lowLatency) 1 else 0)
    }

    internal fun fillLatencyMarkerParams(
        seg: MemorySegment,
        frameId: Long,
        markerType: Int,
    ) {
        seg.fill(0)
        seg.set(ValueLayout.JAVA_INT, 0L, NV_LATENCY_MARKER_PARAMS_VER1)
        seg.set(ValueLayout.JAVA_LONG, NV_OFF_MARKER_FRAME_ID, frameId)
        seg.set(ValueLayout.JAVA_INT, NV_OFF_MARKER_TYPE, markerType)
    }

    internal fun parseLatestLatencySample(seg: MemorySegment): LatencySample? {
        for (i in (NV_FRAME_REPORT_COUNT - 1) downTo 0) {
            val base = NV_FRAME_REPORT_OFFSET + i.toLong() * NV_FRAME_REPORT_STRIDE
            val fid = seg.get(ValueLayout.JAVA_LONG, base + NV_OFF_REPORT_FRAME_ID)
            if (fid <= 0L) continue
            val inputSample = seg.get(ValueLayout.JAVA_LONG, base + NV_OFF_REPORT_INPUT_SAMPLE)
            val simStart = seg.get(ValueLayout.JAVA_LONG, base + NV_OFF_REPORT_SIM_START)
            val presentEnd = seg.get(ValueLayout.JAVA_LONG, base + NV_OFF_REPORT_PRESENT_END)
            val gpuEnd = seg.get(ValueLayout.JAVA_LONG, base + NV_OFF_REPORT_GPU_RENDER_END)
            if (simStart == 0L && presentEnd == 0L && gpuEnd == 0L) continue
            val startTs = if (inputSample > 0L) inputSample else simStart
            val endTs = when {
                presentEnd > startTs -> presentEnd
                gpuEnd > startTs -> gpuEnd
                else -> 0L
            }
            val pcLatencyUs = if (startTs > 0L && endTs > startTs && (endTs - startTs) < 5_000_000L) {
                endTs - startTs
            } else {
                0L
            }
            val gpuActiveUs = seg.get(ValueLayout.JAVA_INT, base + NV_OFF_REPORT_GPU_ACTIVE_US)
            val gpuFrameUs = seg.get(ValueLayout.JAVA_INT, base + NV_OFF_REPORT_GPU_FRAME_US)
            return LatencySample(fid, pcLatencyUs, gpuActiveUs, gpuFrameUs)
        }
        return null
    }

    internal fun fillAmdApiData(
        seg: MemorySegment,
        enabled: Boolean,
        controlStr: MemorySegment,
        controlStrLen: Int,
        maxFps: Int = 0,
    ) {
        seg.fill(0)
        seg.set(ValueLayout.JAVA_INT, AMD_OFF_API_UI_SIZE, AMD_API_DATA_V1_SIZE)
        seg.set(ValueLayout.JAVA_INT, AMD_OFF_API_UI_VERSION, AMD_API_DATA_V1_VERSION)
        seg.set(ValueLayout.JAVA_INT, AMD_OFF_API_MODE, if (enabled) AMD_MODE_ENABLE else AMD_MODE_DISABLE)
        seg.set(ValueLayout.ADDRESS, AMD_OFF_API_CONTROL_STR, controlStr)
        seg.set(ValueLayout.JAVA_INT, AMD_OFF_API_CONTROL_STR_LEN, controlStrLen)
        seg.set(ValueLayout.JAVA_INT, AMD_OFF_API_MAX_FPS, maxFps)
    }
}
