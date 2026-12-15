package cp.player.app.platform

import java.lang.foreign.Arena
import java.lang.foreign.FunctionDescriptor
import java.lang.foreign.Linker
import java.lang.foreign.MemoryLayout
import java.lang.foreign.MemorySegment
import java.lang.foreign.SymbolLookup
import java.lang.foreign.ValueLayout
import java.lang.invoke.MethodHandle

/**
 * 进程内共享的 `nvapi64.dll` 初始化与符号解析协调器。
 *
 * 实测表明 `NvAPI_Unload()` 在驱动层并非引用计数安全：若某一模块用完后顺手卸载，
 * 会直接把同一进程内另一模块（如 Reflex 低延迟）正在使用的 NVAPI 全局状态清掉导致 `-9`。
 * 因此由本协调器统一完成一次 `NvAPI_Initialize()` 并在进程期间保持有效，仅在显式关停时释放。
 */
internal object WindowsNvapiRuntime {

    private const val ID_INITIALIZE = 0x0150E828L
    private const val ID_UNLOAD = 0xD22BDD7EL
    internal const val NVAPI_OK = 0

    private val lock = Any()
    private val runtimeArena: Arena by lazy { Arena.ofAuto() }
    private val linker: Linker by lazy { Linker.nativeLinker() }

    @Volatile
    private var initialized = false

    @Volatile
    private var initAttempted = false

    @Volatile
    private var lastFailure: String? = null

    @Volatile
    private var queryInterfaceHandle: MethodHandle? = null

    @Volatile
    private var unloadHandle: MethodHandle? = null

    /**
     * 确保当前进程已完成 `NvAPI_Initialize()`；成功返回 `true`，失败可通过 [failureReason] 读取原因。
     */
    fun ensureInitialized(): Boolean {
        if (initialized) return true
        return synchronized(lock) {
            if (initialized) return@synchronized true
            if (initAttempted && lastFailure != null) return@synchronized false
            initAttempted = true
            runCatching {
                val nvapi = SymbolLookup.libraryLookup("nvapi64.dll", runtimeArena)
                val querySym = nvapi.find("nvapi_QueryInterface")
                    .orElseThrow { IllegalStateException("nvapi64.dll 缺少 nvapi_QueryInterface") }
                val query = linker.downcallHandle(
                    querySym,
                    FunctionDescriptor.of(ValueLayout.ADDRESS, ValueLayout.JAVA_INT),
                )
                val initPtr = query.invokeWithArguments(ID_INITIALIZE.toInt()) as MemorySegment
                check(initPtr.address() != 0L) { "NvAPI_Initialize 在本机驱动里不存在" }
                val initHandle = linker.downcallHandle(initPtr, FunctionDescriptor.of(ValueLayout.JAVA_INT))
                val status = initHandle.invokeWithArguments() as Int
                if (status != NVAPI_OK) {
                    lastFailure = "NvAPI_Initialize 返回 $status"
                    return@runCatching false
                }
                val unloadPtr = query.invokeWithArguments(ID_UNLOAD.toInt()) as MemorySegment
                if (unloadPtr.address() != 0L) {
                    unloadHandle = linker.downcallHandle(unloadPtr, FunctionDescriptor.of(ValueLayout.JAVA_INT))
                }
                queryInterfaceHandle = query
                lastFailure = null
                initialized = true
                true
            }.getOrElse { err ->
                lastFailure = err.message ?: err::class.simpleName ?: "未知错误"
                false
            }
        }
    }

    fun failureReason(): String? = lastFailure

    /**
     * 通过 `nvapi_QueryInterface(id)` 解析并绑定指定签名的 FFM downcall。
     * 不存在时抛出异常，方便调用方区分「驱动不支持该接口」与其他错误。
     */
    fun resolveApi(
        id: Long,
        name: String,
        returns: MemoryLayout,
        vararg params: MemoryLayout,
    ): MethodHandle {
        check(ensureInitialized()) { lastFailure ?: "NVAPI 未初始化" }
        val query = checkNotNull(queryInterfaceHandle)
        val ptr = query.invokeWithArguments(id.toInt()) as MemorySegment
        check(ptr.address() != 0L) { "$name 在本机驱动里不存在" }
        return linker.downcallHandle(ptr, FunctionDescriptor.of(returns, *params))
    }

    /** 与 [resolveApi] 相同，但接口缺失时返回 `null`。 */
    fun resolveApiOrNull(
        id: Long,
        returns: MemoryLayout,
        vararg params: MemoryLayout,
    ): MethodHandle? = runCatching {
        if (!ensureInitialized()) return@runCatching null
        val query = queryInterfaceHandle ?: return@runCatching null
        val ptr = query.invokeWithArguments(id.toInt()) as MemorySegment
        if (ptr.address() == 0L) return@runCatching null
        linker.downcallHandle(ptr, FunctionDescriptor.of(returns, *params))
    }.getOrNull()

    fun shutdown() {
        synchronized(lock) {
            if (!initialized) return
            initialized = false
            runCatching { unloadHandle?.invokeWithArguments() }
        }
    }
}
