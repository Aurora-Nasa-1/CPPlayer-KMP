package cp.player.app

import cp.player.app.platform.DesktopShaderWarmup
import cp.player.core.util.DesktopDataDir
import kotlin.system.exitProcess

/**
 * Velopack 安装/升级/卸载钩子参数；安装器要求进程在 15–30s 内无 UI 退出，超时将报安装未完成。
 * 卸载钩子负责清理数据目录，安装/覆盖升级钩子负责触发有界的无窗口着色器预热。
 * ⚠️ 必须在 `main()` 首行检测并以 `exitProcess(0)` 立即退出。
 */
internal const val VELOPACK_INSTALL_ARG = "--veloapp-install"
internal const val VELOPACK_UPDATED_ARG = "--veloapp-updated"
internal const val VELOPACK_UNINSTALL_ARG = "--veloapp-uninstall"

internal val VelopackHookArgs: Set<String> = setOf(
    VELOPACK_INSTALL_ARG,
    "--veloapp-obsolete",
    VELOPACK_UPDATED_ARG,
    VELOPACK_UNINSTALL_ARG,
)

internal val VelopackShaderWarmupHookArgs: Set<String> = setOf(
    VELOPACK_INSTALL_ARG,
    VELOPACK_UPDATED_ARG,
)

/**
 * 识别出的钩子调用：参数本身 + 紧随其后的版本号（取不到时为空串）。
 *
 * 单独拆出来是因为 [exitIfVelopackHook] 会 `exitProcess`，在测试里没法直接调 ——
 * 而「哪四条参数算钩子、版本号怎么取」恰恰是最容易写错、又最难在真机上复现的部分。
 */
internal data class VelopackHook(val arg: String, val version: String)

/**
 * 若 [args] 里带着 Velopack 钩子参数，返回它；否则返回 null。
 *
 * 按**全等**匹配单个参数，不做前缀/子串匹配：应用自己的参数未来可能出现
 * `--veloapp-*` 之外的形态，子串匹配会误伤。
 */
internal fun velopackHookOf(args: Array<String>): VelopackHook? {
    val index = args.indexOfFirst { it in VelopackHookArgs }
    if (index < 0) return null
    return VelopackHook(args[index], args.getOrNull(index + 1).orEmpty())
}

/**
 * 卸载钩子的数据清理。其它钩子原样返回，不做任何 I/O。
 *
 * 代码与 [exitIfVelopackHook] 分开是为了能在测试里注入替身 —— 后者会 `exitProcess`，
 * 而「只有卸载才清数据」与「清理失败也继续退出」这两条都不能靠真机卸载来验证。
 */
internal fun clearDataForVelopackHook(
    hook: VelopackHook,
    deleteAllData: () -> Boolean = { DesktopDataDir.deleteAllData() },
) {
    if (hook.arg != VELOPACK_UNINSTALL_ARG) return
    val deleted = runCatching(deleteAllData).getOrElse {
        System.err.println("[CPPlayer] Velopack 卸载前清理数据异常：${it.message}")
        false
    }
    if (deleted) {
        println("[CPPlayer] Velopack 卸载前已清除应用数据")
    } else {
        System.err.println("[CPPlayer] Velopack 卸载前未能完全清除应用数据")
    }
}

/**
 * 安装 / 覆盖升级钩子期间的无窗口着色器预热。其它钩子原样返回，避免拖拽旧版本或卸载流程。
 *
 * 与 [clearDataForVelopackHook] 一样拆出来供单测注入替身验证，并吞掉一切异常保证退出码恒为 0。
 */
internal fun warmupShadersForVelopackHook(
    hook: VelopackHook,
    runWarmup: () -> Unit = { DesktopShaderWarmup.spawnBoundedWarmupIfSafe() },
) {
    if (hook.arg !in VelopackShaderWarmupHookArgs) return
    runCatching(runWarmup).onFailure {
        System.err.println("[CPPlayer] Velopack 钩子预热着色器异常（已忽略）：${it.message}")
    }
}

/**
 * 若本次进程是被 Velopack 安装器当成钩子拉起的，立即以 0 退出；否则原样返回。
 *
 * 必须在任何 UI / 初始化之前调用（理由见 [VelopackHookArgs]）。
 *
 * 一处判断，四处受益：装新包、覆盖升级（旧版本 + 新版本各一次）、卸载 ——
 * 少一条都会在对应链路上重现「安装未完成」/「卸载未完成」。
 */
internal fun exitIfVelopackHook(args: Array<String>) {
    val hook = velopackHookOf(args) ?: return
    clearDataForVelopackHook(hook)
    warmupShadersForVelopackHook(hook)
    println("[CPPlayer] Velopack 钩子 ${hook.arg} ${hook.version.ifEmpty { "?" }} → 跳过启动流程，立即退出")
    System.out.flush()
    // 退出码必须是 0：非 0 会被安装器当成这一步失败，照样弹「安装未完成」。
    exitProcess(0)
}
