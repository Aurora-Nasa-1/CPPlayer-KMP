package cp.player.app

import android.app.Application
import android.os.Build
import cp.player.app.monitoring.AppMonitoring
import cp.player.app.platform.installAndroidImageCacheLimit
import cp.player.core.MusicBackend
import cp.player.app.platform.lyricpush.HiddenApiExemptions
import cp.player.app.platform.lyricpush.createAndroidLyricPusher
import cp.player.app.version.AppVersion
import cp.player.app.widget.AndroidWidgetBridge
import cp.player.app.widget.NowPlayingWidgetCoordinator
import cp.player.core.provider.typed.QuickJsWarmup
import cp.player.core.util.defaultSettingsStorage
import cp.player.core.util.initKmpAndroidContext
import cp.player.core.util.toPlatformContext
import cp.player.engine.RustEngine

class CPPlayerApplication : Application() {
    val backend: MusicBackend by lazy(LazyThreadSafetyMode.SYNCHRONIZED) {
        initKmpAndroidContext(this)
        MusicBackend.init(
            context = toPlatformContext(),
            settings = defaultSettingsStorage(),
            applicationVersionName = BuildConfig.VERSION_NAME,
            lyricPusherFactory = { createAndroidLyricPusher(toPlatformContext()) },
        )
    }

    @Volatile
    private var appVersionInitialized = false

    internal fun ensureAppVersionInitialized() {
        if (appVersionInitialized) return
        synchronized(this) {
            if (appVersionInitialized) return
            val pkgInfo = runCatching { packageManager.getPackageInfo(packageName, 0) }.getOrNull()
            AppVersion.init(
                versionName = pkgInfo?.versionName ?: BuildConfig.VERSION_NAME,
                versionCode = pkgInfo?.let {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        it.longVersionCode.toInt()
                    } else {
                        @Suppress("DEPRECATION")
                        it.versionCode
                    }
                } ?: BuildConfig.VERSION_CODE,
                gitSha = BuildConfig.GIT_SHA,
                releaseChannel = BuildConfig.RELEASE_CHANNEL,
            )
            appVersionInitialized = true
        }
    }

    override fun onCreate() {
        super.onCreate()
        // 必须最先注入：ensureAppVersionInitialized → AppVersion.init →
        // FeatureFlags.configure / RemoteConfigManager.init 会立刻访问
        // defaultSettingsStorage，晚于此处注入会在启动时抛 IllegalStateException。
        initKmpAndroidContext(this)
        ensureAppVersionInitialized()
        AppMonitoring.init(this)
        // 隐藏 API 豁免是**进程级、非永久**的，必须在主进程入口装一次
        // （ROM 更新 / 进程重建 / Shizuku binder 重建都会让它失效；防火墙调用前还会再装一次）。
        // 未使用超级岛的用户不受影响：这里只放宽本进程的反射策略，不触发任何 IPC。
        HiddenApiExemptions.install()
        // 必须在 backend（可能触发首次图片请求）之前：Coil 单例 factory 首次
        // get() 后固化，晚了 setSafe 直接抛。见 AndroidImageCacheTuning 的说明。
        installAndroidImageCacheLimit()
        AndroidWidgetBridge.install(this)

        // JVM 启动后即刻派发多核并行加载：
        // 1. JNI 原生音频库提前完成 dlopen 与 context 绑定
        RustEngine.preloadAsync(this)
        // 2. JS QuickJS 原生运行库与环境预热
        QuickJsWarmup.warmupAsync()
        // 3. Provider 与后端曲库异步预热（避免主线程 Application.onCreate 阻塞，MainActivity 启动时安全衔接）
        Thread {
            backend
            AppModel.markInitialized()
            NowPlayingWidgetCoordinator.start()
        }.apply {
            isDaemon = true
            name = "Backend-Prewarm"
        }.start()
    }
}
