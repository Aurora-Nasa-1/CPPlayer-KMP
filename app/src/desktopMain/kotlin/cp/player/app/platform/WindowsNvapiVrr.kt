package cp.player.app.platform

import cp.player.core.util.defaultSettingsStorage
import java.io.File
import java.lang.foreign.Arena
import java.lang.foreign.FunctionDescriptor
import java.lang.foreign.Linker
import java.lang.foreign.MemoryLayout
import java.lang.foreign.MemorySegment
import java.lang.foreign.SymbolLookup
import java.lang.foreign.ValueLayout
import java.lang.invoke.MethodHandle
import kotlin.concurrent.thread

/**
 * 通过 FFM 调用 `nvapi64.dll` 将本程序在 NVIDIA 驱动 DRS 中的「监视器技术」设为固定刷新率，
 * 抑制 Compose 事件驱动重绘引起的 VRR 亮度闪烁（写入后下次启动生效；仅跳过开发态 `java.exe`/`javaw.exe`）。
 *
 * ⚠️ 每个 FFM downcall 签名均须在 `app/graalvm/reachability-metadata.json` 的 `foreign.downcalls` 登记；
 * 结构体按 pack 4 布局（NVDRS_SETTING_V1=12320, NVDRS_APPLICATION_V4=20492, NVDRS_PROFILE_V1=4116）。
 */
internal object WindowsNvapiVrr {

    /** 持久化键：`fixed` = 写固定刷新率，`off` = 不干预驱动配置。 */
    private const val KEY_MODE = "desktop_vrr_profile"

    /** 最近一次执行结果，供设置页展示。 */
    @Volatile
    private var lastStatus: String = "尚未尝试"

    /** 是否要写驱动配置。默认写（这正是本功能的目的），用户可在设置里关掉。 */
    enum class Mode(val storage: String, val label: String) {
        FIXED_REFRESH("fixed", "关闭本程序的 VRR（写入 NVIDIA「固定刷新率」）"),
        OFF("off", "不干预（保留 NVIDIA 控制面板里的现有设置）"),
    }

    private val prefs by lazy { defaultSettingsStorage() }

    fun storedMode(): Mode {
        val raw = prefs.getString(KEY_MODE) ?: return Mode.FIXED_REFRESH
        return Mode.entries.firstOrNull { it.storage == raw } ?: Mode.FIXED_REFRESH
    }

    fun storeMode(mode: Mode) {
        prefs.putString(KEY_MODE, mode.storage)
    }

    fun lastStatus(): String = lastStatus

    /**
     * 启动时在后台跑一次，不阻塞 UI（驱动调用是同步的，几十毫秒）。
     *
     * 用守护线程而不是协程：这一步必须在任何 UI 之前就可能失败，且失败不该影响启动。
     */
    fun applyInBackground() {
        thread(isDaemon = true, name = "cpplayer-nvapi-vrr") {
            val status = runCatching { applyNow() }
                .onFailure { it.printStackTrace() }
                .getOrElse { "失败：${it.message ?: it::class.simpleName}" }
            lastStatus = status
            println("[NvapiVrr] $status")
        }
    }

    // ======================== 实现 ========================

    /**
     * `nvapi_QueryInterface` 的函数 ID（见 nvapi_interface.h）。
     *
     * 一律带 `L` 后缀声明成 Long：这些 ID 是 32 位无符号量，`0xD22BDD7E` 这类超过
     * `Int.MAX_VALUE` 的字面量会被 Kotlin 推成 Long，混着写会在调 `api()` 时类型不匹配。
     * 真正下传时再 `.toInt()` 还原成 32 位。
     */
    private const val ID_DRS_CREATE_SESSION = 0x0694D52EL
    private const val ID_DRS_DESTROY_SESSION = 0xDAD9CFF8L
    private const val ID_DRS_LOAD_SETTINGS = 0x375DBD6BL
    private const val ID_DRS_SAVE_SETTINGS = 0xFCBC7E14L
    private const val ID_DRS_FIND_APPLICATION = 0xEEE566B2L
    private const val ID_DRS_FIND_PROFILE_BY_NAME = 0x7E4A9A0BL
    private const val ID_DRS_CREATE_PROFILE = 0xCC176068L
    private const val ID_DRS_CREATE_APPLICATION = 0x4347A9DEL
    private const val ID_DRS_SET_SETTING = 0x577DD202L
    private const val ID_DRS_GET_SETTING = 0x73BF8338L

    /** `VRR_APP_OVERRIDE_ID`：逐程序的「G-SYNC」覆盖（NvApiDriverSettings.h）。 */
    private const val VRR_APP_OVERRIDE_ID = 0x10A879CF

    /** `VRR_APP_OVERRIDE_FIXED_REFRESH`：NVIDIA 控制面板里的「固定刷新率」。 */
    private const val VRR_APP_OVERRIDE_FIXED_REFRESH = 4

    /** `NVDRS_DWORD_TYPE`。 */
    private const val NVDRS_DWORD_TYPE = 0

    /** `NvAPI_UnicodeString` = `NvU16[2048]`。 */
    private const val USTR = 4096

    private const val SETTING_SIZE = 24 + USTR + 4100 * 2
    private const val APPLICATION_SIZE = 8 + USTR * 4 + 4 + USTR
    private const val PROFILE_SIZE = USTR + 20

    private const val OFF_SETTING_ID = 4100
    private const val OFF_TYPE = 4104
    private const val OFF_CURRENT_PREDEFINED = 4112
    private const val OFF_CURRENT_VALUE = 8220

    private const val NVAPI_OK = 0

    /**
     * 同步执行一次 NVAPI 写入（Windows 非开发 `java.exe`/`javaw.exe` 进程且开启 [Mode.FIXED_REFRESH] 时真正调驱动）。
     * 用于无窗口预热进程等需要确保进程退出前落盘的场景。
     */
    internal fun applyNowSync(): String = runCatching { applyNow() }
        .getOrElse { "失败：${it.message ?: it::class.simpleName}" }
        .also { lastStatus = it }

    private fun isWindows(): Boolean =
        System.getProperty("os.name").orEmpty().startsWith("Windows")

    /** GraalVM Native Image 才会设置这个属性（`imagecode=build|runtime`）。 */
    private fun isNativeImage(): Boolean =
        System.getProperty("org.graalvm.nativeimage.imagecode") != null

    /**
     * 判断可执行文件路径是否属于通用 JVM 启动器（`java.exe` / `javaw.exe`）。
     * 开发态通过 Gradle / 脚本拉起时进程是通用 JVM，不能给 `java.exe` 写全局驱动配置；
     * 而打包后的 `CPPlayer.exe`（无论是 GraalVM Native Image 还是 jpackage）均应写入。
     */
    internal fun isDevJvmLauncherExe(exePath: String?): Boolean {
        val fileName = exePath
            ?.substringAfterLast('\\')
            ?.substringAfterLast('/')
            ?.trim()
            ?.lowercase()
            ?: return true
        if (fileName.isEmpty()) return true
        return fileName == "java.exe" || fileName == "javaw.exe" || fileName == "java" || fileName == "javaw"
    }

    /**
     * Velopack 安装布局下实际进程位于 `...\current\CPPlayer.exe`，而安装目录顶层还有同名的启动器桩
     * `...\CPPlayer.exe`。若检测到该布局且上层启动器文件存在，则返回其完整路径以便一并挂到同一 DRS Profile，
     * 避免用户在 NVIDIA 控制面板里手动选中顶层 exe 时看不到已生效的「固定刷新率」。
     */
    internal fun velopackStubExePath(
        exePath: String,
        isRegularFile: (File) -> Boolean = { it.isFile },
    ): String? {
        val exeFile = File(exePath)
        val currentDir = exeFile.parentFile ?: return null
        if (!currentDir.name.equals("current", ignoreCase = true)) return null
        val rootDir = currentDir.parentFile ?: return null
        val stub = File(rootDir, exeFile.name)
        return if (isRegularFile(stub)) stub.absolutePath else null
    }

    private fun applyNow(): String {
        if (!isWindows()) return "跳过：非 Windows"
        val exe = currentExePath() ?: return "跳过：拿不到本进程的 exe 路径"
        if (!isNativeImage() && isDevJvmLauncherExe(exe)) {
            val exeName = exe.substringAfterLast('\\').substringAfterLast('/')
            return "跳过：开发运行（进程是 $exeName，不该给它建驱动配置）"
        }
        when (storedMode()) {
            Mode.OFF -> return "已关闭写入（设置里选了「不干预」）"
            Mode.FIXED_REFRESH -> Unit
        }

        return Arena.ofConfined().use { arena ->
            if (!WindowsNvapiRuntime.ensureInitialized()) {
                val reason = WindowsNvapiRuntime.failureReason().orEmpty()
                return@use if (reason.contains("nvapi64.dll", ignoreCase = true) || reason.contains("libraryLookup", ignoreCase = true)) {
                    "跳过：加载不了 nvapi64.dll（不是 NVIDIA 平台？）"
                } else {
                    "跳过：NVAPI 初始化失败（$reason）"
                }
            }

            fun api(id: Long, name: String, returns: MemoryLayout, vararg params: MemoryLayout): MethodHandle =
                WindowsNvapiRuntime.resolveApi(id, name, returns, *params)

            val createSession = api(
                ID_DRS_CREATE_SESSION, "NvAPI_DRS_CreateSession",
                ValueLayout.JAVA_INT, ValueLayout.ADDRESS,
            )
            val destroySession = api(
                ID_DRS_DESTROY_SESSION, "NvAPI_DRS_DestroySession",
                ValueLayout.JAVA_INT, ValueLayout.ADDRESS,
            )
            val loadSettings = api(
                ID_DRS_LOAD_SETTINGS, "NvAPI_DRS_LoadSettings",
                ValueLayout.JAVA_INT, ValueLayout.ADDRESS,
            )
            val saveSettings = api(
                ID_DRS_SAVE_SETTINGS, "NvAPI_DRS_SaveSettings",
                ValueLayout.JAVA_INT, ValueLayout.ADDRESS,
            )
            val findApplication = api(
                ID_DRS_FIND_APPLICATION, "NvAPI_DRS_FindApplicationByName",
                ValueLayout.JAVA_INT,
                ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.ADDRESS,
            )
            val findProfileByName = api(
                ID_DRS_FIND_PROFILE_BY_NAME, "NvAPI_DRS_FindProfileByName",
                ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.ADDRESS,
            )
            val createProfile = api(
                ID_DRS_CREATE_PROFILE, "NvAPI_DRS_CreateProfile",
                ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.ADDRESS,
            )
            val createApplication = api(
                ID_DRS_CREATE_APPLICATION, "NvAPI_DRS_CreateApplication",
                ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.ADDRESS,
            )
            val getSetting = api(
                ID_DRS_GET_SETTING, "NvAPI_DRS_GetSetting",
                ValueLayout.JAVA_INT,
                ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.JAVA_INT, ValueLayout.ADDRESS,
            )
            val setSetting = api(
                ID_DRS_SET_SETTING, "NvAPI_DRS_SetSetting",
                ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.ADDRESS,
            )

            fun findAppProfile(session: MemorySegment, targetExe: String): MemorySegment? {
                val appName = arena.allocate(USTR.toLong())
                putWide(appName, targetExe)
                val profileOut = arena.allocate(ValueLayout.ADDRESS)
                val appInfo = arena.allocate(APPLICATION_SIZE.toLong())
                appInfo.set(ValueLayout.JAVA_INT, 0, nvapiVersion(APPLICATION_SIZE, 4))
                val rc = findApplication.invokeWithArguments(session, appName, profileOut, appInfo) as Int
                if (rc != NVAPI_OK) return null
                val handle = profileOut.get(ValueLayout.ADDRESS, 0)
                return handle.takeIf { it.address() != 0L }
            }

            fun attachAppToProfile(session: MemorySegment, profile: MemorySegment, targetExe: String): Int {
                val app = arena.allocate(APPLICATION_SIZE.toLong())
                app.set(ValueLayout.JAVA_INT, 0, nvapiVersion(APPLICATION_SIZE, 4))
                val appName = arena.allocate(USTR.toLong())
                putWide(appName, targetExe)
                app.asSlice(8, USTR.toLong()).copyFrom(appName)
                val friendly = arena.allocate(USTR.toLong())
                putWide(friendly, targetExe.substringAfterLast('\\').substringAfterLast('/'))
                app.asSlice(8L + USTR, USTR.toLong()).copyFrom(friendly)
                return createApplication.invokeWithArguments(session, profile, app) as Int
            }

            val sessionOut = arena.allocate(ValueLayout.ADDRESS)
            var result = createSession.invokeWithArguments(sessionOut) as Int
            if (result != NVAPI_OK) {
                return@use "失败：DRS_CreateSession 返回 $result（需要管理员权限？）"
            }
            val session = sessionOut.get(ValueLayout.ADDRESS, 0)

            try {
                result = loadSettings.invokeWithArguments(session) as Int
                if (result != NVAPI_OK) return@use "失败：DRS_LoadSettings 返回 $result"

                var dirty = false
                var profile = findAppProfile(session, exe)
                if (profile == null) {
                    // 先复用已有的 CPPlayer Profile（比如从旧版本目录/便携版路径升级过来），
                    // 避免 DRS_CreateProfile 因同名 Profile 已存在而返回 NVAPI_PROFILE_NAME_IN_USE (-163)。
                    val profileName = arena.allocate(USTR.toLong())
                    putWide(profileName, "CPPlayer")
                    val profileOut = arena.allocate(ValueLayout.ADDRESS)
                    result = findProfileByName.invokeWithArguments(session, profileName, profileOut) as Int
                    val existing = if (result == NVAPI_OK) {
                        profileOut.get(ValueLayout.ADDRESS, 0).takeIf { it.address() != 0L }
                    } else {
                        null
                    }
                    profile = if (existing != null) {
                        existing
                    } else {
                        val newProfile = arena.allocate(PROFILE_SIZE.toLong())
                        newProfile.set(ValueLayout.JAVA_INT, 0, nvapiVersion(PROFILE_SIZE, 1))
                        newProfile.asSlice(4, USTR.toLong()).copyFrom(profileName)
                        result = createProfile.invokeWithArguments(session, newProfile, profileOut) as Int
                        if (result != NVAPI_OK) return@use "失败：DRS_CreateProfile 返回 $result"
                        profileOut.get(ValueLayout.ADDRESS, 0)
                    }

                    result = attachAppToProfile(session, profile, exe)
                    if (result != NVAPI_OK) return@use "失败：DRS_CreateApplication 返回 $result"
                    dirty = true
                }

                // 若当前在 Velopack 的 current\ 目录运行，同时把顶层启动器 CPPlayer.exe 挂到同一 Profile。
                val stubExe = velopackStubExePath(exe)
                if (stubExe != null && findAppProfile(session, stubExe) == null) {
                    if (attachAppToProfile(session, profile, stubExe) == NVAPI_OK) {
                        dirty = true
                    }
                }

                // 已经是我们想要的值（且是用户值而非预定义值）就不写，避免每次启动都改驱动库。
                val current = arena.allocate(SETTING_SIZE.toLong())
                current.set(ValueLayout.JAVA_INT, 0, nvapiVersion(SETTING_SIZE, 1))
                result = getSetting.invokeWithArguments(
                    session, profile, VRR_APP_OVERRIDE_ID, current,
                ) as Int
                val alreadyFixedRefresh = result == NVAPI_OK &&
                    current.get(ValueLayout.JAVA_INT, OFF_CURRENT_VALUE.toLong()) == VRR_APP_OVERRIDE_FIXED_REFRESH &&
                    current.get(ValueLayout.JAVA_INT, OFF_CURRENT_PREDEFINED.toLong()) == 0
                if (alreadyFixedRefresh) {
                    if (!dirty) {
                        return@use "已生效：本程序的 VRR 已是「固定刷新率」"
                    }
                    result = saveSettings.invokeWithArguments(session) as Int
                    if (result != NVAPI_OK) {
                        return@use "失败：DRS_SaveSettings 返回 $result（多半是权限不足，可手动在 " +
                            "NVIDIA 控制面板把本程序的「监视器技术」设为「固定刷新率」）"
                    }
                    return@use "已生效：已关联当前程序路径，VRR 为「固定刷新率」"
                }

                val setting = arena.allocate(SETTING_SIZE.toLong())
                setting.set(ValueLayout.JAVA_INT, 0, nvapiVersion(SETTING_SIZE, 1))
                setting.set(ValueLayout.JAVA_INT, OFF_SETTING_ID.toLong(), VRR_APP_OVERRIDE_ID)
                setting.set(ValueLayout.JAVA_INT, OFF_TYPE.toLong(), NVDRS_DWORD_TYPE)
                setting.set(
                    ValueLayout.JAVA_INT, OFF_CURRENT_VALUE.toLong(), VRR_APP_OVERRIDE_FIXED_REFRESH,
                )
                result = setSetting.invokeWithArguments(session, profile, setting) as Int
                if (result != NVAPI_OK) return@use "失败：DRS_SetSetting 返回 $result"

                result = saveSettings.invokeWithArguments(session) as Int
                if (result != NVAPI_OK) {
                    return@use "失败：DRS_SaveSettings 返回 $result（多半是权限不足，可手动在 " +
                        "NVIDIA 控制面板把本程序的「监视器技术」设为「固定刷新率」）"
                }

                val verify = arena.allocate(SETTING_SIZE.toLong())
                verify.set(ValueLayout.JAVA_INT, 0, nvapiVersion(SETTING_SIZE, 1))
                result = getSetting.invokeWithArguments(
                    session, profile, VRR_APP_OVERRIDE_ID, verify,
                ) as Int
                val stored = verify.get(ValueLayout.JAVA_INT, OFF_CURRENT_VALUE.toLong())
                if (result != NVAPI_OK || stored != VRR_APP_OVERRIDE_FIXED_REFRESH) {
                    "已写入但回读不一致（读回 $stored）"
                } else {
                    "已写入：本程序下次启动起为「固定刷新率」"
                }
            } finally {
                runCatching { destroySession.invokeWithArguments(session) }
            }
        }
    }

    /** `MAKE_NVAPI_VERSION`：低 16 位是结构体字节数，高 16 位是版本号。 */
    private fun nvapiVersion(size: Int, version: Int): Int = (size and 0xFFFF) or (version shl 16)

    private fun putWide(dst: MemorySegment, text: String) {
        val raw = text.toByteArray(Charsets.UTF_16LE)
        dst.asSlice(0, raw.size.toLong()).copyFrom(MemorySegment.ofArray(raw))
    }

    /**
     * 本进程 exe 的完整路径（驱动按这个路径认领程序）。
     *
     * 用 `GetModuleFileNameW` 而不是 `ProcessHandle.info().command()`：后者在原生镜像里
     * 未必实现，而且别的写法可能拿到启动器路径。`current` 这类目录联接由驱动自己做归一化
     * （实测写入后 `FindApplicationByName` 能按同一路径找回）。
     */
    internal fun currentExePath(): String? = runCatching {
        Arena.ofConfined().use { arena ->
            val linker = Linker.nativeLinker()
            val kernel32 = SymbolLookup.libraryLookup("kernel32", arena)
            val getModuleFileName = downcall(
                linker, kernel32, "GetModuleFileNameW", ValueLayout.JAVA_INT,
                ValueLayout.ADDRESS, ValueLayout.ADDRESS, ValueLayout.JAVA_INT,
            )
            val buffer = arena.allocate(1024L * 2)
            // ⚠️ 第一个参数是 hModule（NULL 表示当前进程）。这里描述符写的是 ADDRESS，
            // 就必须传 `MemorySegment.NULL`：传 `0L` 在 JVM 上抛 WrongMethodTypeException，
            // 在原生镜像里则可能被静默当成 0 传下去 —— 两种都不该出现。
            val len = getModuleFileName.invokeWithArguments(MemorySegment.NULL, buffer, 1024) as Int
            if (len <= 0) return@use null
            val bytes = ByteArray(len * 2)
            MemorySegment.copy(buffer, 0L, MemorySegment.ofArray(bytes), 0L, bytes.size.toLong())
            String(bytes, Charsets.UTF_16LE)
        }
    }.getOrNull()

    private fun downcall(
        linker: Linker,
        library: SymbolLookup,
        name: String,
        returns: MemoryLayout,
        vararg parameters: MemoryLayout,
    ): MethodHandle = linker.downcallHandle(
        library.find(name).orElseThrow { IllegalStateException("缺少符号 $name") },
        FunctionDescriptor.of(returns, *parameters),
    )
}
