package cp.player.app.platform

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.setValue
import java.lang.foreign.Arena
import java.lang.foreign.FunctionDescriptor
import java.lang.foreign.Linker
import java.lang.foreign.MemorySegment
import java.lang.foreign.SymbolLookup
import java.lang.foreign.ValueLayout
import java.lang.invoke.MethodHandle
import java.nio.charset.StandardCharsets
import java.util.concurrent.ThreadLocalRandom
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * NVIDIA Reflex `PCLStats` Windows ETW TraceLogging 上报器（遵循 NVIDIA Streamline `pclstats.h`）。
 *
 * NVIDIA App 性能覆盖层（Alt+R）、FrameView 与 PresentMon 均通过订阅 Windows ETW Provider
 * `"PCLStatsTraceLoggingProvider"` (`{0d216f06-82a6-4d49-bc4f-8f38ae56efab}`) 来计算与显示
 * 应用的 **PC 延迟 (PC Latency / PCL)**。
 *
 * 实现完全基于系统自带的 `advapi32.dll`（`EventRegister` / `EventSetInformation` /
 * `EventProviderEnabled` / `EventWriteTransfer` / `EventUnregister`）与 `user32.dll` /
 * `kernel32.dll`，零外部 DLL、零体积增长；未开启任何 ETW 覆盖层监听时，
 * `EventProviderEnabled` 返回 0，不写事件也不唤醒空闲窗口。
 */
internal object WindowsPclStats {

    private const val PROVIDER_NAME = "PCLStatsTraceLoggingProvider"
    private const val PING_MSG_STRING = "PC_Latency_Stats_Ping"

    private const val EVENT_PROVIDER_SET_TRAITS = 2
    private const val WINEVENT_CHANNEL_TRACELOGGING: Byte = 11
    private const val WINEVENT_LEVEL_VERBOSE: Byte = 5
    private const val DESCRIPTOR_TYPE_NONE = 0
    private const val DESCRIPTOR_TYPE_EVENT_METADATA = 1
    private const val DESCRIPTOR_TYPE_PROVIDER_METADATA = 2

    private const val TLG_IN_UINT32: Byte = 8
    private const val TLG_IN_UINT64: Byte = 10

    private const val PING_MIN_INTERVAL_MS = 120L
    private const val PING_MAX_INTERVAL_MS = 260L

    private val lock = Any()
    private val isWindowsHost: Boolean =
        System.getProperty("os.name").orEmpty().contains("windows", ignoreCase = true)

    @Volatile
    private var started = false

    @Volatile
    private var stopRequested = false

    @Volatile
    private var regHandle: Long = 0L

    @Volatile
    private var consumerActive: Boolean = false

    @Volatile
    private var frameRequester: (() -> Unit)? = null

    private val pendingPing = AtomicBoolean(false)

    /**
     * 仅在 ETW 覆盖层监听活跃且窗口位于前台发送 Ping 时递增，用于触发一次轻量 Compose 绘制以真正
     * 消费 `PC_LATENCY_PING` 并完成 DXGI `Present`（未开覆盖层或不在前台时不触发，0 功耗）。
     */
    var pingDrawTick by mutableLongStateOf(0L)
        private set

    private var arena: Arena? = null
    private var eventUnregisterHandle: MethodHandle? = null
    private var eventProviderEnabledHandle: MethodHandle? = null
    private var eventWriteTransferHandle: MethodHandle? = null
    private var getForegroundWindowHandle: MethodHandle? = null
    private var getWindowThreadProcessIdHandle: MethodHandle? = null
    private var postMessageWHandle: MethodHandle? = null

    private var currentPid: Int = 0
    private var pingWindowMsg: Int = 0
    private var pingThread: Thread? = null

    // 预分配 TraceLogging 描述符与载荷槽位（热路径写事件 0 堆分配）
    private var provMetaSeg: MemorySegment = MemorySegment.NULL
    private var provMetaLen: Int = 0
    private var eventDescriptorSeg: MemorySegment = MemorySegment.NULL

    private var initMetaSeg: MemorySegment = MemorySegment.NULL
    private var initMetaLen: Int = 0
    private var shutdownMetaSeg: MemorySegment = MemorySegment.NULL
    private var shutdownMetaLen: Int = 0

    private var inputMetaSeg: MemorySegment = MemorySegment.NULL
    private var inputMetaLen: Int = 0
    private var inputDescsSeg: MemorySegment = MemorySegment.NULL
    private var inputMsgValSeg: MemorySegment = MemorySegment.NULL

    private var markerMetaSeg: MemorySegment = MemorySegment.NULL
    private var markerMetaLen: Int = 0
    private var markerDescsSeg: MemorySegment = MemorySegment.NULL
    private var markerValSeg: MemorySegment = MemorySegment.NULL
    private var frameIdValSeg: MemorySegment = MemorySegment.NULL

    private var lifecycleDescsSeg: MemorySegment = MemorySegment.NULL
    private var pidOutSeg: MemorySegment = MemorySegment.NULL

    fun setFrameRequester(requester: (() -> Unit)?) {
        frameRequester = requester
    }

    fun start() {
        if (!isWindowsHost || started) return
        synchronized(lock) {
            if (started) return
            stopRequested = false
            val ok = runCatching { initInternal() }
                .onFailure { println("[PCLStats] 初始化异常：${it.message ?: it::class.simpleName}") }
                .getOrDefault(false)
            if (ok) {
                started = true
                startPingThread()
            }
        }
    }

    fun isConsumerListening(): Boolean = started && consumerActive

    fun consumePendingPing(): Boolean = pendingPing.getAndSet(false)

    /**
     * 向 `PCLStatsTraceLoggingProvider` 发射 `PCLStatsEvent(Marker, FrameID)`。
     * 仅在检测到 ETW 会话订阅时写入，否则立刻返回。
     */
    fun emitMarker(marker: Int, frameId: Long) {
        if (!started || regHandle == 0L) return
        val active = pollConsumerEnabled()
        if (!active) return
        val write = eventWriteTransferHandle ?: return
        markerValSeg.set(ValueLayout.JAVA_INT, 0L, marker)
        frameIdValSeg.set(ValueLayout.JAVA_LONG, 0L, frameId)
        runCatching {
            write.invokeWithArguments(
                regHandle,
                eventDescriptorSeg,
                MemorySegment.NULL,
                MemorySegment.NULL,
                4,
                markerDescsSeg,
            )
        }
    }

    fun shutdown() {
        synchronized(lock) {
            if (!started) return
            stopRequested = true
            started = false
            consumerActive = false
            pingThread?.interrupt()
            pingThread = null

            val h = regHandle
            regHandle = 0L
            if (h != 0L) {
                runCatching {
                    writeNoPayloadEvent(h, shutdownMetaSeg, shutdownMetaLen)
                }
                runCatching {
                    eventUnregisterHandle?.invokeWithArguments(h)
                }
            }
        }
    }

    private fun initInternal(): Boolean {
        val localArena = Arena.ofAuto().also { arena = it }
        val linker = Linker.nativeLinker()

        val advapi32 = SymbolLookup.libraryLookup("advapi32.dll", localArena)
        val user32 = SymbolLookup.libraryLookup("user32.dll", localArena)
        val kernel32 = SymbolLookup.libraryLookup("kernel32.dll", localArena)

        val eventRegister = linker.downcallHandle(
            advapi32.find("EventRegister").orElseThrow(),
            FunctionDescriptor.of(
                ValueLayout.JAVA_INT,
                ValueLayout.ADDRESS,
                ValueLayout.ADDRESS,
                ValueLayout.ADDRESS,
                ValueLayout.ADDRESS,
            ),
        )
        val eventUnregister = linker.downcallHandle(
            advapi32.find("EventUnregister").orElseThrow(),
            FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_LONG),
        )
        val eventSetInformation = linker.downcallHandle(
            advapi32.find("EventSetInformation").orElseThrow(),
            FunctionDescriptor.of(
                ValueLayout.JAVA_INT,
                ValueLayout.JAVA_LONG,
                ValueLayout.JAVA_INT,
                ValueLayout.ADDRESS,
                ValueLayout.JAVA_INT,
            ),
        )
        val eventProviderEnabled = linker.downcallHandle(
            advapi32.find("EventProviderEnabled").orElseThrow(),
            FunctionDescriptor.of(
                ValueLayout.JAVA_BYTE,
                ValueLayout.JAVA_LONG,
                ValueLayout.JAVA_BYTE,
                ValueLayout.JAVA_LONG,
            ),
        )
        val eventWriteTransfer = linker.downcallHandle(
            advapi32.find("EventWriteTransfer").orElseThrow(),
            FunctionDescriptor.of(
                ValueLayout.JAVA_INT,
                ValueLayout.JAVA_LONG,
                ValueLayout.ADDRESS,
                ValueLayout.ADDRESS,
                ValueLayout.ADDRESS,
                ValueLayout.JAVA_INT,
                ValueLayout.ADDRESS,
            ),
        )

        val registerWindowMessageW = linker.downcallHandle(
            user32.find("RegisterWindowMessageW").orElseThrow(),
            FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS),
        )
        val getForegroundWindow = linker.downcallHandle(
            user32.find("GetForegroundWindow").orElseThrow(),
            FunctionDescriptor.of(ValueLayout.ADDRESS),
        )
        val getWindowThreadProcessId = linker.downcallHandle(
            user32.find("GetWindowThreadProcessId").orElseThrow(),
            FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS),
        )
        val postMessageW = linker.downcallHandle(
            user32.find("PostMessageW").orElseThrow(),
            FunctionDescriptor.of(
                ValueLayout.JAVA_INT,
                ValueLayout.ADDRESS,
                ValueLayout.JAVA_INT,
                ValueLayout.JAVA_LONG,
                ValueLayout.JAVA_LONG,
            ),
        )
        val getCurrentProcessId = linker.downcallHandle(
            kernel32.find("GetCurrentProcessId").orElseThrow(),
            FunctionDescriptor.of(ValueLayout.JAVA_INT),
        )

        // GUID {0x0d216f06, 0x82a6, 0x4d49, 0xbc, 0x4f, 0x8f, 0x38, 0xae, 0x56, 0xef, 0xab}
        val guidSeg = localArena.allocate(16L)
        guidSeg.set(ValueLayout.JAVA_INT, 0L, 0x0d216f06)
        guidSeg.set(ValueLayout.JAVA_SHORT, 4L, 0x82a6.toShort())
        guidSeg.set(ValueLayout.JAVA_SHORT, 6L, 0x4d49.toShort())
        val tail = byteArrayOf(
            0xbc.toByte(), 0x4f, 0x8f.toByte(), 0x38, 0xae.toByte(), 0x56, 0xef.toByte(), 0xab.toByte(),
        )
        for (i in tail.indices) {
            guidSeg.set(ValueLayout.JAVA_BYTE, 8L + i, tail[i])
        }

        val regOut = localArena.allocate(ValueLayout.JAVA_LONG)
        val rcReg = eventRegister.invokeWithArguments(
            guidSeg, MemorySegment.NULL, MemorySegment.NULL, regOut,
        ) as Int
        val handle = regOut.get(ValueLayout.JAVA_LONG, 0L)
        if (rcReg != 0 || handle == 0L) {
            println("[PCLStats] EventRegister 失败: rc=$rcReg")
            return false
        }

        val provNameBytes = PROVIDER_NAME.toByteArray(StandardCharsets.UTF_8)
        provMetaLen = 2 + provNameBytes.size + 1
        provMetaSeg = localArena.allocate(provMetaLen.toLong())
        provMetaSeg.set(ValueLayout.JAVA_SHORT, 0L, provMetaLen.toShort())
        MemorySegment.copy(MemorySegment.ofArray(provNameBytes), 0L, provMetaSeg, 2L, provNameBytes.size.toLong())
        provMetaSeg.set(ValueLayout.JAVA_BYTE, 2L + provNameBytes.size, 0)

        val rcInfo = eventSetInformation.invokeWithArguments(
            handle, EVENT_PROVIDER_SET_TRAITS, provMetaSeg, provMetaLen,
        ) as Int
        if (rcInfo != 0) {
            println("[PCLStats] EventSetInformation 失败: rc=$rcInfo")
            runCatching { eventUnregister.invokeWithArguments(handle) }
            return false
        }

        // EVENT_DESCRIPTOR: Id=0, Version=0, Channel=11, Level=5, Opcode=0, Task=0, Keyword=0
        eventDescriptorSeg = localArena.allocate(16L)
        eventDescriptorSeg.set(ValueLayout.JAVA_BYTE, 3L, WINEVENT_CHANNEL_TRACELOGGING)
        eventDescriptorSeg.set(ValueLayout.JAVA_BYTE, 4L, WINEVENT_LEVEL_VERBOSE)

        val initBytes = buildEventMetadata("PCLStatsInit")
        initMetaLen = initBytes.size
        initMetaSeg = allocateByteArray(localArena, initBytes)

        val shutdownBytes = buildEventMetadata("PCLStatsShutdown")
        shutdownMetaLen = shutdownBytes.size
        shutdownMetaSeg = allocateByteArray(localArena, shutdownBytes)

        val inputBytes = buildEventMetadata("PCLStatsInput", arrayOf("MsgId"), byteArrayOf(TLG_IN_UINT32))
        inputMetaLen = inputBytes.size
        inputMetaSeg = allocateByteArray(localArena, inputBytes)

        val markerBytes = buildEventMetadata(
            "PCLStatsEvent",
            arrayOf("Marker", "FrameID"),
            byteArrayOf(TLG_IN_UINT32, TLG_IN_UINT64),
        )
        markerMetaLen = markerBytes.size
        markerMetaSeg = allocateByteArray(localArena, markerBytes)

        // 载荷缓冲区与描述符数组
        inputMsgValSeg = localArena.allocate(ValueLayout.JAVA_INT)
        inputDescsSeg = localArena.allocate(3L * 16L)
        writeDescriptor(inputDescsSeg, 0, provMetaSeg, provMetaLen, DESCRIPTOR_TYPE_PROVIDER_METADATA)
        writeDescriptor(inputDescsSeg, 1, inputMetaSeg, inputMetaLen, DESCRIPTOR_TYPE_EVENT_METADATA)
        writeDescriptor(inputDescsSeg, 2, inputMsgValSeg, 4, DESCRIPTOR_TYPE_NONE)

        markerValSeg = localArena.allocate(ValueLayout.JAVA_INT)
        frameIdValSeg = localArena.allocate(ValueLayout.JAVA_LONG)
        markerDescsSeg = localArena.allocate(4L * 16L)
        writeDescriptor(markerDescsSeg, 0, provMetaSeg, provMetaLen, DESCRIPTOR_TYPE_PROVIDER_METADATA)
        writeDescriptor(markerDescsSeg, 1, markerMetaSeg, markerMetaLen, DESCRIPTOR_TYPE_EVENT_METADATA)
        writeDescriptor(markerDescsSeg, 2, markerValSeg, 4, DESCRIPTOR_TYPE_NONE)
        writeDescriptor(markerDescsSeg, 3, frameIdValSeg, 8, DESCRIPTOR_TYPE_NONE)

        lifecycleDescsSeg = localArena.allocate(2L * 16L)
        writeDescriptor(lifecycleDescsSeg, 0, provMetaSeg, provMetaLen, DESCRIPTOR_TYPE_PROVIDER_METADATA)

        pidOutSeg = localArena.allocate(ValueLayout.JAVA_INT)
        currentPid = getCurrentProcessId.invokeWithArguments() as Int

        val pingMsgWide = (PING_MSG_STRING + "\u0000").toByteArray(Charsets.UTF_16LE)
        val pingMsgNameSeg = allocateByteArray(localArena, pingMsgWide)
        pingWindowMsg = registerWindowMessageW.invokeWithArguments(pingMsgNameSeg) as Int

        regHandle = handle
        eventUnregisterHandle = eventUnregister
        eventProviderEnabledHandle = eventProviderEnabled
        eventWriteTransferHandle = eventWriteTransfer
        getForegroundWindowHandle = getForegroundWindow
        getWindowThreadProcessIdHandle = getWindowThreadProcessId
        postMessageWHandle = postMessageW

        writeNoPayloadEvent(handle, initMetaSeg, initMetaLen)
        val listening = pollConsumerEnabled()
        println("[PCLStats] ETW Provider 已注册 (pid=$currentPid, pingMsg=0x${pingWindowMsg.toString(16)}, 监听活跃=$listening)")
        return true
    }

    private fun startPingThread() {
        pingThread = thread(isDaemon = true, name = "cpplayer-pclstats-ping") {
            while (!stopRequested) {
                val sleepMs = ThreadLocalRandom.current().nextLong(PING_MIN_INTERVAL_MS, PING_MAX_INTERVAL_MS)
                try {
                    Thread.sleep(sleepMs)
                } catch (_: InterruptedException) {
                    if (stopRequested) break
                }
                if (stopRequested) break
                if (!pollConsumerEnabled()) continue

                val hwnd = runCatching { getForegroundWindowHandle?.invokeWithArguments() as? MemorySegment }
                    .getOrNull() ?: continue
                if (hwnd.address() == 0L) continue

                pidOutSeg.set(ValueLayout.JAVA_INT, 0L, 0)
                runCatching { getWindowThreadProcessIdHandle?.invokeWithArguments(hwnd, pidOutSeg) }
                val fgPid = pidOutSeg.get(ValueLayout.JAVA_INT, 0L)
                if (fgPid != currentPid || pingWindowMsg == 0) continue

                // 按 pclstats.h 规范发出 PCLStatsInput 并向窗口队列投递 Ping，同时请求一次轻帧消费该 Ping
                inputMsgValSeg.set(ValueLayout.JAVA_INT, 0L, pingWindowMsg)
                runCatching {
                    eventWriteTransferHandle?.invokeWithArguments(
                        regHandle,
                        eventDescriptorSeg,
                        MemorySegment.NULL,
                        MemorySegment.NULL,
                        3,
                        inputDescsSeg,
                    )
                }
                pendingPing.set(true)
                runCatching {
                    postMessageWHandle?.invokeWithArguments(hwnd, pingWindowMsg, 0L, 0L)
                }
                // Snapshot 状态更新会驱动 Compose 真正进入下一帧 drawFrame -> Present，
                // 避免纯 Tao requestRedraw() 因无脏节点而被跳过导致 Ping 未被消费。
                pingDrawTick = pingDrawTick + 1L
                runCatching { frameRequester?.invoke() }
            }
        }
    }

    private fun pollConsumerEnabled(): Boolean {
        val h = regHandle
        val fn = eventProviderEnabledHandle ?: return false
        if (h == 0L) return false
        val enabled = runCatching {
            (fn.invokeWithArguments(h, WINEVENT_LEVEL_VERBOSE, 0L) as Byte) != 0.toByte()
        }.getOrDefault(false)
        consumerActive = enabled
        return enabled
    }

    private fun writeNoPayloadEvent(handle: Long, metaSeg: MemorySegment, metaLen: Int) {
        val write = eventWriteTransferHandle ?: return
        writeDescriptor(lifecycleDescsSeg, 1, metaSeg, metaLen, DESCRIPTOR_TYPE_EVENT_METADATA)
        runCatching {
            write.invokeWithArguments(
                handle,
                eventDescriptorSeg,
                MemorySegment.NULL,
                MemorySegment.NULL,
                2,
                lifecycleDescsSeg,
            )
        }
    }

    private fun writeDescriptor(
        descs: MemorySegment,
        index: Int,
        ptr: MemorySegment,
        size: Int,
        reservedType: Int,
    ) {
        val off = index.toLong() * 16L
        descs.set(ValueLayout.JAVA_LONG, off, ptr.address())
        descs.set(ValueLayout.JAVA_INT, off + 8L, size)
        descs.set(ValueLayout.JAVA_INT, off + 12L, reservedType)
    }

    private fun allocateByteArray(localArena: Arena, bytes: ByteArray): MemorySegment {
        val seg = localArena.allocate(bytes.size.toLong())
        MemorySegment.copy(MemorySegment.ofArray(bytes), 0L, seg, 0L, bytes.size.toLong())
        return seg
    }

    /**
     * 按 Windows SDK `TraceLoggingProvider.h` `_tlgEventMetadata_t` 紧致编码事件元数据（含 size 前缀）。
     */
    internal fun buildEventMetadata(
        eventName: String,
        fieldNames: Array<String> = emptyArray(),
        fieldInTypes: ByteArray = ByteArray(0),
    ): ByteArray {
        val evBytes = eventName.toByteArray(StandardCharsets.UTF_8)
        var total = 2 + 1 + evBytes.size + 1
        for (name in fieldNames) {
            total += name.toByteArray(StandardCharsets.UTF_8).size + 1 + 1
        }
        val out = ByteArray(total)
        out[0] = (total and 0xFF).toByte()
        out[1] = ((total ushr 8) and 0xFF).toByte()
        var p = 2
        out[p++] = 0 // Tags = 0
        System.arraycopy(evBytes, 0, out, p, evBytes.size)
        p += evBytes.size
        out[p++] = 0
        for (i in fieldNames.indices) {
            val fBytes = fieldNames[i].toByteArray(StandardCharsets.UTF_8)
            System.arraycopy(fBytes, 0, out, p, fBytes.size)
            p += fBytes.size
            out[p++] = 0
            out[p++] = fieldInTypes[i]
        }
        return out
    }
}
