/*
 * 新增文件（非直接移植），调度语义对齐 Halcyon XiaomiSuperIslandLyricBridge.dispatch。
 * 三档隔离（OFF / STANDARD / ENHANCED）全链路运行在 Dispatchers.IO + Mutex + generation 串行化，
 * 避免主线程阻塞、并发竞态，并保证恢复操作落在 NonCancellable 中。
 * See THIRD_PARTY_LICENSES.md.
 */
package cp.player.app.platform.lyricpush

import android.content.Context
import android.util.Log
import cp.player.core.lyricpush.XiaomiSuperIslandConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * XMSF 隔离调度器：负责「什么时候阻断 / 发布 / 恢复」。
 *
 * | 档位 | 行为 |
 * | --- | --- |
 * | OFF | 若此前有阻断则异步恢复，同时直接发通知 |
 * | STANDARD | IO 加锁阻断 → 发通知 → delay(blockDurationMs) → 若无更新帧则恢复 |
 * | ENHANCED | IO 加锁阻断 → 发通知，播放期保持阻断，暂停 / 关闭 / 切档时才恢复 |
 */
internal class XmsfIsolationController(
    private val context: Context,
    private val scope: CoroutineScope,
) {
    private val networkMutex = Mutex()
    private val stateLock = Any()

    @Volatile
    private var mode = XiaomiSuperIslandConfig.XmsfIsolationMode.OFF

    @Volatile
    private var blockDurationMs = XiaomiSuperIslandConfig.DEFAULT_XMSF_BLOCK_MS.toLong()

    /** 当前是否已成功下发 XMSF 阻断（只在持有 [networkMutex] 时读写）。 */
    @Volatile
    private var blocked = false
    @Volatile
    private var blockedAtEpoch = -1L

    private var dispatchGeneration = 0L
    private var networkJob: Job? = null

    /** 应用新档位；切走增强档或关掉时异步还原 XMSF 网络。 */
    fun applyMode(mode: XiaomiSuperIslandConfig.XmsfIsolationMode, blockDurationMs: Int) {
        val previous = this.mode
        val changed = previous != mode
        this.mode = mode
        this.blockDurationMs = blockDurationMs.coerceAtLeast(0).toLong()
        if (changed) {
            Log.d(
                TAG,
                "isolation mode=$mode binderAlive=${ShizukuPermissions.isBinderAlive()} " +
                    "granted=${ShizukuPermissions.isGranted()} blockMs=$blockDurationMs",
            )
            if (mode == XiaomiSuperIslandConfig.XmsfIsolationMode.OFF ||
                previous == XiaomiSuperIslandConfig.XmsfIsolationMode.ENHANCED
            ) {
                restoreNow()
            }
        }
    }

    fun currentMode(): XiaomiSuperIslandConfig.XmsfIsolationMode = mode

    fun isBlocked(): Boolean = blocked

    /**
     * 在隔离窗口内执行通知发布。
     *
     * - 未开启隔离或未授予 Shizuku 权限时**直接发布**，绝不因为隔离不可用而丢弃歌词。
     * - 阻断失败同样**照常发布**（部分 HyperOS 版本不依赖断网旁路）。
     */
    fun aroundPublish(isActive: () -> Boolean = { true }, publish: () -> Unit) {
        val active = mode
        val duration = blockDurationMs
        val generation = synchronized(stateLock) { ++dispatchGeneration }
        networkJob?.cancel()

        if (active == XiaomiSuperIslandConfig.XmsfIsolationMode.OFF || !ShizukuPermissions.isGranted()) {
            restoreAsync(expectedGeneration = generation)
            publish()
            return
        }

        networkJob = scope.launch(Dispatchers.IO) {
            networkMutex.withLock {
                if (!isCurrent(generation) || !isActive()) return@withLock
                if (!blocked || blockedAtEpoch != XmsfFirewall.cacheEpoch()) {
                    blockLocked()
                }
                if (!isCurrent(generation) || !isActive()) return@withLock
                publish()
                if (active == XiaomiSuperIslandConfig.XmsfIsolationMode.ENHANCED) {
                    return@withLock
                }
                try {
                    delay(duration)
                } catch (_: CancellationException) {
                    // 下一帧已接管恢复窗口。
                }
                if (isCurrent(generation)) {
                    restoreLocked()
                }
            }
        }
    }

    /** 立即异步恢复 XMSF 网络（暂停 / 关闭 / 切档 / 清空歌词 / 进程退出时调用）。 */
    fun restoreNow() {
        val generation = synchronized(stateLock) { ++dispatchGeneration }
        networkJob?.cancel()
        networkJob = null
        if (!blocked) return
        // 使用独立于调用方生命周期的 cleanupScope，避免 AndroidLyricPusher.close()
        // 紧接着 cancel scope 时把恢复任务一起取消，导致 XMSF 留在断网状态。
        cleanupScope.launch {
            networkMutex.withLock {
                if (isCurrent(generation)) {
                    restoreLocked()
                }
            }
        }
    }

    private fun restoreAsync(expectedGeneration: Long) {
        if (!blocked) return
        scope.launch(Dispatchers.IO) {
            networkMutex.withLock {
                if (isCurrent(expectedGeneration)) {
                    restoreLocked()
                }
            }
        }
    }

    private fun isCurrent(generation: Long): Boolean =
        synchronized(stateLock) { generation == dispatchGeneration }

    private suspend fun blockLocked() {
        val ok = withContext(NonCancellable) {
            runCatching { XmsfFirewall.block(context) }
                .onFailure { Log.w(TAG, "block XMSF networking failed", it) }
                .getOrDefault(false)
        }
        blocked = ok
        blockedAtEpoch = if (ok) XmsfFirewall.cacheEpoch() else -1L
        if (!ok) {
            Log.w(TAG, "XMSF bypass unavailable; sending Focus notification directly")
        }
    }

    private suspend fun restoreLocked() {
        if (!blocked) return
        blocked = false
        blockedAtEpoch = -1L
        withContext(NonCancellable) {
            runCatching { XmsfFirewall.restore(context) }
                .onFailure { Log.w(TAG, "restore XMSF networking failed", it) }
        }
    }

    private companion object {
        const val TAG = "XmsfIsolation"
        val cleanupScope = kotlinx.coroutines.CoroutineScope(
            kotlinx.coroutines.SupervisorJob() + Dispatchers.IO,
        )
    }
}
