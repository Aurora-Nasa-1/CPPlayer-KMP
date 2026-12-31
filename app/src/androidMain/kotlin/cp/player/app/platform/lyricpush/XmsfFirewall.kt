/*
 * Ported from Halcyon — Apache-2.0.
 * Upstream reference: app/src/main/java/com/ella/music/player/ShizukuXmsfNetworkHelper.kt
 * Changes:
 *   - 保留 binder 缓存清理（Shizuku 重启 / 失败时自动失效，避免持有死 binder）；
 *   - 增加 `SystemServiceHelper.getTransactionCode` + 手工 `Parcel` 作为最后兜底；
 *   - 严守「不关闭共享 OEM_DENY_CHAIN」原则，restore 只把 XMSF UID 还原为 RULE_DEFAULT。
 *   - 播放路径绝不主动弹 Shizuku 授权框（只检查 `ShizukuPermissions.isGranted()`）。
 * See THIRD_PARTY_LICENSES.md.
 */
package cp.player.app.platform.lyricpush

import android.content.Context
import android.net.IConnectivityManager
import android.os.IBinder
import android.os.INetworkManagementService
import android.os.Parcel
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import rikka.shizuku.ShizukuBinderWrapper
import rikka.shizuku.SystemServiceHelper
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap

/**
 * 通过 Shizuku 临时切断 / 恢复 `com.xiaomi.xmsf` 的网络。
 *
 * ### 为什么必须优先走 compileOnly boot-classpath 接口（而不是只靠反射 `TRANSACTION_*`）
 * Android 16 / HyperOS 3 在反射侧省略了 `IConnectivityManager` 的隐藏方法与部分 `TRANSACTION_*`
 * 常量；只用 `SystemServiceHelper.getTransactionCode` 会直接拿不到事务号而静默失败，
 * 表现为「明明装了并授权了 Shizuku，联网状态下超级岛还是不显示」。
 *
 * 通过 `:hidden-api`（`compileOnly`，运行时不进 APK）直接调用 boot classpath 上的
 * `IConnectivityManager.Stub.asInterface(ShizukuBinderWrapper(...))` 与
 * `INetworkManagementService.Stub.asInterface(ShizukuBinderWrapper(...))`，
 * 由系统自身的 `Stub$Proxy` 携带真实事务号发往 Shizuku，再依次回退到反射代理与手工 Parcel。
 */
internal object XmsfFirewall {

    private const val TAG = "XmsfFirewall"

    /** 要被隔离的包：小米系统框架（XMSF）。 */
    const val XMSF_PACKAGE = "com.xiaomi.xmsf"

    /** OEM deny chain：`OEM_DENY_3`。 */
    const val OEM_DENY_CHAIN = 9
    const val RULE_DEFAULT = 0
    const val RULE_ALLOW = 1
    const val RULE_DENY = 2

    private const val MAX_RETRIES = 2
    private const val RETRY_DELAY_MS = 500L

    private data class ServiceBackend(
        val serviceName: String,
        val stubClassName: String,
        val iface: String,
        val setUidRule: String,
        val setChainEnabled: String,
        val label: String,
    )

    private val backends = listOf(
        ServiceBackend(
            serviceName = Context.CONNECTIVITY_SERVICE,
            stubClassName = "android.net.IConnectivityManager\$Stub",
            iface = "android.net.IConnectivityManager",
            setUidRule = "setUidFirewallRule",
            setChainEnabled = "setFirewallChainEnabled",
            label = "ConnectivityManager",
        ),
        ServiceBackend(
            serviceName = "network_management",
            stubClassName = "android.os.INetworkManagementService\$Stub",
            iface = "android.os.INetworkManagementService",
            setUidRule = "setFirewallUidRule",
            setChainEnabled = "setFirewallChainEnabled",
            label = "NetworkManagementService",
        ),
    )

    private val cacheLock = Any()
    private val cacheEpochCounter = java.util.concurrent.atomic.AtomicLong(0L)
    @Volatile
    private var cachedConnectivityManager: IConnectivityManager? = null
    @Volatile
    private var cachedNetworkManagementService: INetworkManagementService? = null
    private val wrappedServices = ConcurrentHashMap<String, Any>()

    /** Current binder cache epoch; increments whenever [resetCache] runs. */
    fun cacheEpoch(): Long = cacheEpochCounter.get()

    /** XMSF 的 uid；取不到（未装 / 查询失败）返回 null。 */
    fun xmsfUid(context: Context): Int? = runCatching {
        context.packageManager.getPackageUid(XMSF_PACKAGE, 0)
    }.getOrNull()

    /** 清空所有 wrapped binder 缓存（Shizuku 重启 / 断开 / 调用失败时调用）。 */
    fun resetCache() {
        synchronized(cacheLock) {
            cachedConnectivityManager = null
            cachedNetworkManagementService = null
        }
        wrappedServices.clear()
        cacheEpochCounter.incrementAndGet()
    }

    /** 阻断 XMSF 联网（必须在 IO / 非主线程调用）。 */
    suspend fun block(context: Context): Boolean = setXmsfNetworkingEnabled(context, enabled = false)

    /**
     * 恢复 XMSF 联网（必须在 IO / 非主线程调用）。
     *
     * ⚠️ **不要关闭整条 chain**：它可能被系统或其它应用共用，只还原 XMSF UID 规则为 [RULE_DEFAULT]。
     */
    suspend fun restore(context: Context): Boolean = setXmsfNetworkingEnabled(context, enabled = true)

    suspend fun setXmsfNetworkingEnabled(context: Context, enabled: Boolean): Boolean {
        val appContext = context.applicationContext
        val uid = xmsfUid(appContext) ?: run {
            Log.w(TAG, "XMSF package not found; cannot ${if (enabled) "restore" else "block"}")
            return false
        }
        if (!ShizukuPermissions.isGranted()) {
            Log.w(
                TAG,
                "Shizuku unavailable or not granted (binderAlive=${ShizukuPermissions.isBinderAlive()})",
            )
            return false
        }

        // 隐藏 API 豁免是进程级的，特权调用前确保已安装。
        HiddenApiExemptions.install()

        return withContext(Dispatchers.IO) {
            var lastFailure: Throwable? = null
            repeat(MAX_RETRIES) { attempt ->
                try {
                    val pathUsed = applyFirewallRule(uid, enabled)
                    Log.d(
                        TAG,
                        "XMSF networking ${if (enabled) "restored" else "blocked"} for uid=$uid via $pathUsed",
                    )
                    return@withContext true
                } catch (error: Throwable) {
                    lastFailure = error
                    resetCache()
                    if (attempt + 1 < MAX_RETRIES) delay(RETRY_DELAY_MS)
                }
            }
            Log.w(TAG, "No compatible XMSF firewall backend for uid=$uid", lastFailure)
            false
        }
    }

    private fun applyFirewallRule(uid: Int, enabled: Boolean): String {
        val failures = mutableListOf<String>()
        val modernRule = if (enabled) RULE_DEFAULT else RULE_DENY

        // Tier 1: boot-classpath IConnectivityManager (works on Android 16 / HyperOS 3).
        try {
            val cm = connectivityManager()
            if (!enabled) {
                runCatching { cm.setFirewallChainEnabled(OEM_DENY_CHAIN, true) }
                    .onFailure { Log.d(TAG, "Typed connectivity setFirewallChainEnabled failed: ${it.message}") }
            }
            cm.setUidFirewallRule(OEM_DENY_CHAIN, uid, modernRule)
            return "typed-connectivity"
        } catch (error: Throwable) {
            failures += "typed-connectivity: ${error.javaClass.simpleName}: ${error.message}"
            Log.w(TAG, "Typed connectivity firewall path failed; trying typed network_management", error)
        }

        // Tier 2: boot-classpath INetworkManagementService.
        try {
            val nms = networkManagementService()
            if (!enabled) {
                runCatching { nms.setFirewallChainEnabled(OEM_DENY_CHAIN, true) }
                    .onFailure { Log.d(TAG, "Typed nms setFirewallChainEnabled failed: ${it.message}") }
            }
            nms.setUidFirewallRule(OEM_DENY_CHAIN, uid, modernRule)
            return "typed-nms"
        } catch (error: Throwable) {
            failures += "typed-nms: ${error.javaClass.simpleName}: ${error.message}"
            Log.w(TAG, "Typed network_management firewall path failed; trying reflection", error)
        }

        // Tier 3: reflection on wrapped Stub proxies (modern + legacy signatures).
        for (backend in backends) {
            try {
                applyFirewallRuleByReflection(getWrappedService(backend), uid, enabled)
                return "reflect-${backend.serviceName}"
            } catch (error: Throwable) {
                failures += "reflect-${backend.serviceName}: ${error.javaClass.simpleName}: ${error.message}"
            }
        }

        // Tier 4: manual Parcel with SystemServiceHelper.getTransactionCode fallback.
        for (backend in backends) {
            if (!enabled) {
                runCatching {
                    callTransaction(backend.serviceName, backend.iface, backend.setChainEnabled, listOf(OEM_DENY_CHAIN, true))
                }
            }
            val ok = runCatching {
                callTransaction(backend.serviceName, backend.iface, backend.setUidRule, listOf(OEM_DENY_CHAIN, uid, modernRule))
            }.getOrDefault(false)
            if (ok) return "parcel-${backend.serviceName}"
            failures += "parcel-${backend.serviceName}: failed"
        }

        error("All firewall backends failed: ${failures.joinToString(" | ")}")
    }

    private fun connectivityManager(): IConnectivityManager {
        cachedConnectivityManager?.let { return it }
        return synchronized(cacheLock) {
            cachedConnectivityManager ?: run {
                val originalBinder = SystemServiceHelper.getSystemService(Context.CONNECTIVITY_SERVICE)
                    ?: error("connectivity binder is null")
                val original = IConnectivityManager.Stub.asInterface(originalBinder)
                    ?: error("ConnectivityManager unavailable")
                val wrapped = IConnectivityManager.Stub.asInterface(ShizukuBinderWrapper(original.asBinder()))
                    ?: error("ConnectivityManager wrapper unavailable")
                cachedConnectivityManager = wrapped
                wrapped
            }
        }
    }

    private fun networkManagementService(): INetworkManagementService {
        cachedNetworkManagementService?.let { return it }
        return synchronized(cacheLock) {
            cachedNetworkManagementService ?: run {
                val originalBinder = SystemServiceHelper.getSystemService("network_management")
                    ?: error("network_management binder is null")
                val original = INetworkManagementService.Stub.asInterface(originalBinder)
                    ?: error("NetworkManagementService unavailable")
                val wrapped = INetworkManagementService.Stub.asInterface(ShizukuBinderWrapper(original.asBinder()))
                    ?: error("NetworkManagementService wrapper unavailable")
                cachedNetworkManagementService = wrapped
                wrapped
            }
        }
    }

    private fun applyFirewallRuleByReflection(service: Any, uid: Int, enabled: Boolean) {
        val failures = mutableListOf<String>()
        if (!enabled) {
            runCatching { callMethod(service, listOf("setFirewallChainEnabled"), OEM_DENY_CHAIN, true) }
                .onFailure { failures += "chain: ${it.message}" }
        }

        val modernRule = if (enabled) RULE_DEFAULT else RULE_DENY
        val modernAttempts = listOf<() -> Unit>(
            { callMethod(service, listOf("setUidFirewallRule", "setFirewallUidRule"), OEM_DENY_CHAIN, uid, modernRule) },
            { callMethod(service, listOf("setUidFirewallRules", "setFirewallUidRules"), OEM_DENY_CHAIN, intArrayOf(uid), intArrayOf(modernRule)) },
        )
        if (runAttempts(modernAttempts, failures)) return

        if (!enabled) {
            runCatching { callMethod(service, listOf("setFirewallEnabled"), true) }
                .onFailure { failures += "legacy chain: ${it.message}" }
        }
        val legacyRule = if (enabled) RULE_ALLOW else RULE_DENY
        val legacyAttempts = listOf<() -> Unit>(
            { callMethod(service, listOf("setUidFirewallRule", "setFirewallUidRule"), uid, enabled) },
            { callMethod(service, listOf("setUidFirewallRule", "setFirewallUidRule"), uid, legacyRule) },
            { callMethod(service, listOf("setUidFirewallRules", "setFirewallUidRules"), intArrayOf(uid), intArrayOf(legacyRule)) },
        )
        if (runAttempts(legacyAttempts, failures)) return
        error("No compatible firewall method on ${service.javaClass.name}: ${failures.joinToString(" | ")}")
    }

    private fun runAttempts(attempts: List<() -> Unit>, failures: MutableList<String>): Boolean {
        for (attempt in attempts) {
            try {
                attempt()
                return true
            } catch (error: Throwable) {
                failures += error.message ?: error.javaClass.name
            }
        }
        return false
    }

    private fun getWrappedService(backend: ServiceBackend): Any =
        wrappedServices[backend.serviceName] ?: synchronized(cacheLock) {
            wrappedServices[backend.serviceName] ?: run {
                val binder = SystemServiceHelper.getSystemService(backend.serviceName)
                    ?: error("${backend.serviceName} binder is null")
                val stub = Class.forName(backend.stubClassName)
                val asInterface = stub.getMethod("asInterface", IBinder::class.java)
                val original = asInterface.invoke(null, binder) ?: error("${backend.label} unavailable")
                val originalBinder = original.javaClass.getMethod("asBinder").invoke(original) as? IBinder
                    ?: error("${backend.label} binder unavailable")
                val wrapped = asInterface.invoke(null, ShizukuBinderWrapper(originalBinder))
                    ?: error("${backend.label} wrapper unavailable")
                wrappedServices[backend.serviceName] = wrapped
                wrapped
            }
        }

    private fun callMethod(target: Any, names: List<String>, vararg args: Any) {
        val methods = names.flatMap { name ->
            target.javaClass.methods.filter { it.name == name && it.parameterCount == args.size }
        }
        if (methods.isEmpty()) error("Missing ${names.joinToString()}(${args.size})")
        var lastFailure: Throwable? = null
        for (method in methods) {
            try {
                invokeAdapted(target, method, args)
                return
            } catch (error: Throwable) {
                lastFailure = error
            }
        }
        throw lastFailure ?: NoSuchMethodException(names.joinToString())
    }

    private fun invokeAdapted(target: Any, method: Method, args: Array<out Any>) {
        method.isAccessible = true
        val adapted = Array(args.size) { index ->
            val expected = method.parameterTypes[index]
            val value = args[index]
            when {
                expected == Int::class.javaPrimitiveType -> when (value) {
                    is Boolean -> if (value) 1 else 0
                    is Number -> value.toInt()
                    else -> error("Unsupported int argument")
                }
                expected == Boolean::class.javaPrimitiveType -> when (value) {
                    is Boolean -> value
                    is Number -> value.toInt() != 0
                    else -> error("Unsupported boolean argument")
                }
                expected == IntArray::class.java && value is IntArray -> value
                expected.isInstance(value) -> value
                else -> error("Argument does not match ${expected.name}")
            }
        }
        try {
            method.invoke(target, *adapted)
        } catch (error: InvocationTargetException) {
            throw error.targetException ?: error
        }
    }

    private fun callTransaction(service: String, iface: String, method: String, args: List<Any>): Boolean {
        val binder = runCatching { SystemServiceHelper.getSystemService(service) }.getOrNull() ?: return false
        @Suppress("DEPRECATION")
        val code = runCatching { SystemServiceHelper.getTransactionCode(iface, method) }.getOrNull() ?: return false

        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        return try {
            data.writeInterfaceToken(iface)
            for (arg in args) {
                when (arg) {
                    is Int -> data.writeInt(arg)
                    is Boolean -> data.writeInt(if (arg) 1 else 0)
                    else -> return false
                }
            }
            ShizukuBinderWrapper(binder).transact(code, data, reply, 0)
            reply.readException()
            true
        } catch (t: Throwable) {
            Log.d(TAG, "parcel $service.$method failed: ${t.javaClass.simpleName}: ${t.message}")
            false
        } finally {
            runCatching { data.recycle() }
            runCatching { reply.recycle() }
        }
    }
}
