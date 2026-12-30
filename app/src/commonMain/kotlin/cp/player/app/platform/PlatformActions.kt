package cp.player.app.platform

import androidx.compose.runtime.Composable
import kotlinx.coroutines.flow.Flow

/** 当前是否运行在 Android 平台。 */
expect fun isAndroidPlatform(): Boolean

/** 桌面平台家族标识（`windows` 或 `linux`）。 */
expect fun desktopPlatform(): String

/** Google Sans Flex `ROND` 轴平台默认圆滑度（0–100；Android 16+ 为 100，其余默认 0）。 */
expect fun defaultFontRoundness(): Int

/**
 * 保存 Base64 图片到系统相册（仅 Android 生效，Desktop 恒返回 false）。
 * ⚠️ 返回值表示是否真正写入成功，调用方据此决定是否标记「已自动保存」。
 */
expect fun saveQrCodeToGallery(base64Image: String, fileName: String): Boolean

/** 保存原始图片字节到本地（Desktop 弹另存为框，Android 写入系统相册）。 */
expect fun saveImageToLocal(
    imageBytes: ByteArray,
    fileName: String,
    extension: String,
    dialogTitle: String,
): ImageSaveResult

/** [saveImageToLocal] 的执行结果（需区分取消与失败）。 */
sealed interface ImageSaveResult {
    data class Saved(val location: String?) : ImageSaveResult
    data object Cancelled : ImageSaveResult
    data object Failed : ImageSaveResult
}

/** 通过包名打开目标 App（仅 Android 生效）。 */
expect fun openTargetApp(packageName: String)

/** 检查目标 App 是否已安装（仅 Android 生效，Desktop 恒返回 false）。 */
expect fun isPackageInstalled(packageName: String): Boolean

/** 用系统浏览器打开 URL。 */
expect fun openUrl(url: String)

/** 打开 WebView 或系统浏览器进行登录或验证。 */
expect fun openWebview(url: String, title: String? = null)

/** 受控 WebView 登录会话的工作模式。 */
enum class WebViewLoginMode {
    /** 仅打开网页并通过原生 Cookie API 提取登录凭据。 */
    COOKIE,

    /** 仅展示音源 `webview.url` 返回的登录页，由宿主并行轮询 `webview.check`。 */
    ACTION,

    /** 展示 `webview.url` 返回的登录页，同时在提取到 Cookie 后回传给 `webview.check`。 */
    HYBRID,
}

/** 发起一次受控 WebView 登录的参数（全部 URL 由宿主校验为 https://）。 */
data class WebViewLoginRequest(
    val url: String,
    val title: String,
    val cookieUrls: List<String>,
    val cookieKeys: List<String> = emptyList(),
    val requiredCookieKeys: List<String> = emptyList(),
    val completionUrlPrefixes: List<String> = emptyList(),
    val localStorageKeys: List<String> = emptyList(),
    val cookieScript: String? = null,
    val userAgent: String? = null,
    val mode: WebViewLoginMode = WebViewLoginMode.COOKIE,
    val disclosureHosts: List<String> = emptyList(),
)

/** [launchWebViewLogin] 的执行结果。 */
sealed interface WebViewLoginResult {
    /** 成功从受控 WebView / WebView2 会话中提取到凭证（未做日志打印）。 */
    data class CookiesCaptured(
        val cookie: String,
        val finalUrl: String? = null,
        val localStorage: Map<String, String> = emptyMap(),
        val scriptResult: String? = null,
    ) : WebViewLoginResult

    /** 用户关闭窗口或登录流程被取消。 */
    data object Cancelled : WebViewLoginResult

    /** 当前环境无可用 WebView / Chromium 内核，或启动失败。 */
    data class Unavailable(val reason: String) : WebViewLoginResult
}

/**
 * 启动受控隔离的 WebView / Chromium 登录会话，按声明式规则提取目标域 Cookie（含 HttpOnly）。
 *
 * - Android：使用系统 `WebView` + `CookieManager`（会话结束清理临时状态）；
 * - Desktop：复用已安装的 Edge / Chrome / Chromium / WebView2 独立窗口 + 临时 profile + 本地 loopback CDP。
 */
expect suspend fun launchWebViewLogin(request: WebViewLoginRequest): WebViewLoginResult

/** 「扫一扫」（相机或图片解码）的结果。 */
sealed interface QrScanCaptureResult {
    data class Scanned(val payload: String) : QrScanCaptureResult
    data object Cancelled : QrScanCaptureResult
    data class Unavailable(val reason: String) : QrScanCaptureResult
}

/** 受控「进入网页等待」授权确认请求（仅针对白名单受信任 https URL 注入当前已登录会话 Cookie）。 */
data class AuthorizedWebWaitRequest(
    val url: String,
    val title: String,
    val cookieUrl: String? = null,
    val initialCookie: String? = null,
    val allowedUrlPrefixes: List<String> = emptyList(),
    val disclosureHosts: List<String> = emptyList(),
)

/** [launchAuthorizedWebWait] 的执行结果。 */
sealed interface AuthorizedWebWaitResult {
    /** 用户在确认页完成操作并关闭 / 点击「已完成」。 */
    data object Completed : AuthorizedWebWaitResult
    /** 用户主动取消等待。 */
    data object Cancelled : AuthorizedWebWaitResult
    /** 当前环境无可用 WebView / 浏览器内核或启动失败。 */
    data class Unavailable(val reason: String) : AuthorizedWebWaitResult
}

/** 当前平台是否支持相机实时扫码（Android 为 true，Desktop 为 false）。 */
expect val supportsCameraQrScan: Boolean

/** 打开应用内相机扫码页（Android 使用 CameraX + ML Kit bundled）。 */
expect suspend fun scanQrCodeWithCamera(): QrScanCaptureResult

/** 从本地图片文件/相册选择图片并解码二维码（Android 用 ML Kit bundled，Desktop 用 ZXing）。 */
expect suspend fun decodeQrCodeFromImageFile(): QrScanCaptureResult

/**
 * 打开受控「网页等待授权」页面。
 *
 * 与普通登录 [launchWebViewLogin] 严格隔离：
 * 仅在 [AuthorizedWebWaitRequest.allowedUrlPrefixes] 允许的受信任 https 域名下注入当前已登录 Cookie，
 * 会话结束立即清理临时 Cookie 与 WebStorage。
 */
expect suspend fun launchAuthorizedWebWait(request: AuthorizedWebWaitRequest): AuthorizedWebWaitResult


/**
 * Download a release asset without opening a browser.
 *
 * @return true when the platform accepted or completed the download.
 */
expect suspend fun downloadUpdate(url: String, fileName: String): Boolean

/** Download, verify when metadata is available, run a confirmed pre-install action, then open the native installer. */
expect suspend fun downloadAndInstallUpdate(
    url: String,
    fileName: String,
    expectedSha256: String?,
    expectedSize: Long?,
    beforeInstall: suspend () -> Boolean,
): Boolean

/**
 * 清空应用图片缓存（Coil 内存 + 磁盘）。
 *
 * @return 是否执行了清理
 */
expect fun clearImageCache(): Boolean

/**
 * 读取图片磁盘缓存的当前占用字节数。
 *
 * 用于存储管理页展示缓存体量、清理前后对比。
 *
 * @return 当前占用字节数；-1 表示不可用（缓存未启用或读取失败）
 */
expect fun imageCacheSizeBytes(): Long

/**
 * 在系统文件管理器中打开目录（桌面端资源管理器 / Finder）。
 *
 * @return 是否成功发起打开
 */
expect fun openInFileManager(path: String): Boolean

/**
 * 申请本地媒体扫描所需的运行时读取权限。
 * Android 端触发系统授权弹窗（READ_MEDIA_AUDIO/VIDEO 或 READ_EXTERNAL_STORAGE），
 * Desktop 端无需权限，为空操作。
 */
expect fun requestMediaScanPermission()

/**
 * 媒体读取权限授予结果的回调钩子（UI 层注册，用于授权后自动重试扫描）。
 * 由平台层在权限授予后调用；默认空实现。
 */
expect fun setOnMediaPermissionGranted(callback: (() -> Unit)?)

/**
 * 当前应用是否已在系统电池优化白名单里。
 *
 * Android：读 `PowerManager.isIgnoringBatteryOptimizations`；
 * Desktop：无电池策略概念，恒 true。
 */
expect fun isIgnoringBatteryOptimizations(): Boolean

/**
 * 发起「忽略电池优化」的系统授权弹窗（Android）。
 *
 * 用户在弹窗里点「允许」后，熄屏后台播放才受系统电池策略的完整保护；
 * 部分厂商 ROM（MIUI/HyperOS、HarmonyOS、ColorOS…）即使白名单后仍有
 * 自启动管理，需引导用户另行设置。Desktop 端为空操作。
 */
expect fun requestIgnoreBatteryOptimizations()

/**
 * 应用「激进保活」开关（Android）。
 *
 * ### 它到底做什么
 * 开启时持有 Wi-Fi 高性能锁 + 组播锁，使本机在熄屏 / 退到后台后仍然：
 * 1. **不被 Wi-Fi 省电模式丢包** —— 否则组播发现信标收不到，
 *    「手机在旁边却搜不到」正是这个原因（不是代码问题）；
 * 2. 维持一段在线窗口，让换设备播放 / 设备同步仍可能命中。
 *
 * ### 它**不**做什么（避免误解）
 * 它**不能**让进程免于被系统杀死 —— Android 的 LMK 按 `oomAdj` 淘汰进程，
 * 与「进程有多大 / 用什么语言写」无关（把待机件改写成 JNI 原生进程同样无效）。
 * 真正可靠的常驻只有前台服务；本开关只是把「系统愿意留你多久」往有利方向推。
 *
 * ### 代价
 * 持续持锁会增加耗电，且会阻止 Wi-Fi 进入省电状态。所以**默认关闭**，
 * 必须由用户在设置页显式开启，且设置页必须写明代价。
 *
 * Desktop 端为空操作（桌面没有 Wi-Fi 省电丢包与后台限制这两件事）。
 */
expect fun applyAggressiveStandby(enabled: Boolean)

/**
 * 激进保活**当前是否真的生效**。
 *
 * 与「用户是否打开了开关」是两回事：持锁可能因权限被拒、Wi-Fi 未开启等原因失败。
 * 设置页据此显示「已生效 / 未生效」，而不是只回显开关状态 ——
 * 只回显开关会让用户以为保护已生效，实际什么都没发生。
 */
expect fun isAggressiveStandbyActive(): Boolean

/**
 * 当前活动网络是否按「计费网络」处理（蜂窝数据 / 计费热点）。
 *
 * 用于「移动数据音质」：计费网络下在线播放改用单独设置的音质档位。
 * Desktop 无计费网络概念，恒为 false。
 */
expect fun isNetworkMetered(): Boolean

/**
 * 网络计费状态流：收集时先发射**当前**状态，之后每次变化（WiFi ↔ 蜂窝）各发射一次。
 *
 * 订阅方自行去重（实现侧只保证「变化才发」或「重发同值」，两种都合法）。
 * 流随收集器生命周期：取消收集即注销平台回调。Desktop 恒发射 false 后不再发射。
 */
expect fun networkMeteredChanges(): Flow<Boolean>

/**
 * 当前是否接入了外接或内置实体硬件键盘。
 *
 * Desktop / Wasm 恒为 true；Android 通过 [android.view.InputDevice] 与系统键盘配置检测，
 * 排除仅音量键/电源键等非字母区物理按键，避免普通触屏手机误判。
 */
expect fun isHardwareKeyboardConnected(): Boolean

/**
 * 实体键盘连接状态流：收集时先发射当前状态，之后每次外接键盘插拔 / 蓝牙键盘重连变化时发射一次。
 */
expect fun hardwareKeyboardConnectedChanges(): Flow<Boolean>

/**
 * 从快捷键等全局入口触发一次应用内「返回上一级」。
 *
 * Desktop 转发给 `DesktopBackDispatcher`；Android 转发给已启用回调的
 * `OnBackPressedDispatcher`（根页面无可退时返回 false，不误杀 Activity）。
 */
expect fun dispatchPlatformBack(): Boolean

/**
 * 处理返回键事件。
 * Android 端使用 BackHandler，Desktop 端为空操作。
 *
 * @param enabled 是否启用返回键处理
 * @param onBack 返回键按下时的回调
 */
@Composable
expect fun BackHandler(enabled: Boolean = true, onBack: () -> Unit)

/**
 * 当前运行环境是否支持应用内「预测性手势返回」实时预览。
 *
 * Android 14（API 34）起系统才提供 `OnBackAnimationCallback`（`onBackStarted` /
 * `onBackProgressed` / `onBackCancelled`）；Android 13（API 33）仅有
 * `OnBackInvokedCallback.onBackInvoked()`，无法向应用内回传跟手进度。
 * 桌面端无对应手势，恒为 false。
 */
expect fun isPredictiveBackSupported(): Boolean

/**
 * 「渲染后端」设置页正文。
 *
 * 仅桌面端有意义：Compose Desktop 的绘制由 Skiko 承担，而 Skiko 在 Windows 默认走
 * Direct3D 12，其 `Present` + `DwmFlush` 的出帧节奏会与 VRR / 系统帧节奏控制相互影响
 * （上游 compose-multiplatform#1648）。Android 端渲染完全由系统负责，故实现为空。
 *
 * 宿主见 `cp.player.app.ui.screen.RenderTuningSettingsScreen`，该入口也只在桌面端出现。
 */
@Composable
expect fun PlatformRenderTuningContent()

/**
 * 桌面端「关闭窗口时的行为」设置行（消息通知设置页里）。
 *
 * 仅桌面端有意义：Android 没有「关闭窗口」这个动作（Activity 生命周期由系统管），
 * 「最小化到托盘 / 直接退出」两档都没有对应概念 ⇒ 空实现 ——
 * 与 [PlatformRenderTuningContent] 同一套做法。
 */
@Composable
expect fun PlatformCloseBehaviorSetting(index: Int, total: Int)

/**
 * Shizuku 的可用状态。
 *
 * 超级岛歌词的 XMSF 断网隔离依赖 Shizuku（见 XIAOMI_SUPER_ISLAND_PORTING.md §5）：
 * 只有它能把系统服务 binder 包成「以 shell/root 身份执行」，从而临时切断
 * `com.xiaomi.xmsf` 的网络。桌面端与未装 Shizuku 的设备恒为 [NOT_INSTALLED]。
 */
enum class ShizukuState {
    /** 没装 Shizuku Manager（或桌面端）。 */
    NOT_INSTALLED,

    /** 装了，但 binder 未就绪 / 未授权。 */
    UNAUTHORIZED,

    /** 已授权，隔离可以生效。 */
    READY,
}

/** 读当前 Shizuku 状态（**只检查，不请求**）。 */
expect fun shizukuState(): ShizukuState

/**
 * 显式请求 Shizuku 授权（**唯一会弹窗的入口**，只应由设置页按钮触发）。
 *
 * @param onResult 结果回调，参数是**请求后**重新读到的状态。
 */
expect fun requestShizukuPermission(onResult: (ShizukuState) -> Unit)

/** 平台内存监控信息。 */
data class PlatformMemoryInfo(
    val usedBytes: Long,
    val maxBytes: Long,
    val totalBytes: Long,
    val freeBytes: Long,
)

/** 获取当前平台堆内存占用统计。 */
expect fun platformMemoryInfo(): PlatformMemoryInfo

/** 将系统状态栏与导航栏图标明暗同步到应用当前主题（仅 Android 生效）。 */
@Composable
expect fun SyncSystemBarsEffect(darkTheme: Boolean)

/**
 * 退出高 GPU / 着色器占用页面（如全屏播放页、海报歌词剧场）时的平台清理钩子。
 * 桌面端用于主动收敛 Skia scratch/字体缓存并通知窗口宿主释放空闲 GPU 资源。
 */
expect fun onExitingHeavyVisualScene()
