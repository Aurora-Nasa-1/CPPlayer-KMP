import java.io.File
import java.time.Year
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import dev.nucleusframework.desktop.application.dsl.GraalvmDistribution
import dev.nucleusframework.desktop.application.dsl.NativeImageGarbageCollector
import dev.nucleusframework.desktop.application.dsl.NativeImageOptimization
import dev.nucleusframework.desktop.application.dsl.TargetFormat
import dev.nucleusframework.desktop.application.tasks.AbstractJLinkTask
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose)
    alias(libs.plugins.android.kotlin.multiplatform.library)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.nucleus)
}

compose {
    dependencyCompatibility {
        exclude("io.coil-kt.coil3")
    }
}

// 版本元数据统一源自根 build.gradle.kts；保持 ASCII 以兼容桌面打包工具链。
val appVersionName: String = rootProject.extra["cpAppVersionName"] as String
val appPackageVersion: String = rootProject.extra["cpAppPackageVersion"] as String
val appDescription = "Cross-platform music player (Material 3 Expressive)"

/** jpackage 应用名与镜像目录名；AUR PKGBUILD 与 packageLinuxTarGz 依赖它。 */
val cpPackageName = "CPPlayer"
extra["cpPackageName"] = cpPackageName

/** 纯 JVM 解 `.tar.gz` 并剥掉顶层目录（跳过符号链接，防 tar-slip；供 desktop-runtimes 配置期调用）。 */
extra["cpUntarGz"] = { archive: File, targetDir: File ->
    GzipCompressorInputStream(archive.inputStream().buffered()).use { gz ->
        TarArchiveInputStream(gz).use { tar ->
            var entry = tar.nextEntry
            while (entry != null) {
                val relative = entry.name.substringAfter('/', missingDelimiterValue = "")
                if (relative.isNotEmpty()) {
                    val out = File(targetDir, relative)
                    check(out.canonicalPath.startsWith(targetDir.canonicalPath + File.separator)) {
                        "运行时压缩包里有越界路径：${entry.name}"
                    }
                    if (entry.isDirectory) out.mkdirs() else {
                        out.parentFile.mkdirs()
                        out.outputStream().use { tar.copyTo(it) }
                    }
                }
                entry = tar.nextEntry
            }
        }
    }
}

// 解析 JBR / OpenJ9 运行时并计算桌面 JVM / GC 参数（写入 project.extra）。
apply(from = "gradle/desktop-runtimes.gradle.kts")

private val activeRuntimeHome = extra["cpActiveRuntimeHome"] as File?
private val usingOpenJ9 = extra["cpUsingOpenJ9"] as Boolean
private val isJdk25OrNewer = extra["cpIsJdk25OrNewer"] as Boolean
private val chosenGc = extra["cpChosenGc"] as String
private val enableCompactHeaders = extra["cpEnableCompactHeaders"] as Boolean

@Suppress("UNCHECKED_CAST")
private val desktopCommonJvmArgs = extra["cpDesktopCommonJvmArgs"] as List<String>

if (appDescription.any { it.code > 0x7F }) {
    logger.warn(
        "CPPlayer: nativeDistributions.description 含非 ASCII 字符。" +
            "deb/dmg 可消费，但仍建议保持 ASCII。",
    )
}

group = "cp.player"
version = appVersionName

kotlin {
    compilerOptions {
        freeCompilerArgs.add("-Xexpect-actual-classes")
    }
    android {
        namespace = "cp.player.app.lib"
        // androidx 1.13 系列（material3-a2ui / a2ui-compose）强制 compileSdk ≥ 37.1。
        compileSdk {
            version = release(37) {
                minorApiLevel = 1
            }
        }
        minSdk = 24
        // 必须开启 androidResources，Compose 字体资源才会打进 androidMain AAR/APK。
        androidResources { enable = true }
    }
    jvm("desktop") {
        compilerOptions { jvmTarget.set(JvmTarget.JVM_21) }
        @OptIn(org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi::class)
        mainRun {
            mainClass = "cp.player.app.MainKt"
        }
    }

    tasks.withType<JavaCompile>().configureEach {
        options.release.set(21)
    }

    sourceSets {
        val commonMain = getByName("commonMain") {
            dependencies {
                api(project(":core"))
                implementation(libs.compose.runtime)
                implementation(libs.compose.foundation)
                implementation(libs.compose.ui)
                implementation(libs.material3)
                implementation(libs.compose.material3.adaptive)
                implementation(libs.compose.material3.adaptive.layout)
                implementation(libs.compose.material3.adaptive.navigation)
                implementation(libs.compose.material.icons.extended)
                implementation(libs.compose.components.resources)
                implementation(libs.kotlinx.coroutines.core)
                implementation(libs.kotlinx.serialization.json)
                implementation(libs.kotlinx.datetime)
                implementation(libs.navigation3.ui)
                implementation(libs.navigation3.viewmodel)
                implementation(libs.qrose)
                implementation(libs.coil.compose)
                implementation(libs.coil.svg)
                implementation(libs.ktor.client.core)
                implementation(libs.ktor.client.content.negotiation)
                implementation(libs.ktor.serialization.json)
                implementation(libs.accompanist.lyrics.core)
                implementation(libs.materialkolor)
                implementation(libs.material.color.utilities)
            }
        }
        val jvmMain = create("jvmMain") {
            dependsOn(commonMain)
            dependencies {
                implementation(libs.coil.network.okhttp)
                implementation(libs.accompanist.lyrics.ui)
            }
        }
        getByName("androidMain") {
            dependsOn(jvmMain)
            dependencies {
                implementation(libs.androidx.activity.compose)
                implementation(libs.androidx.core.ktx)
                implementation(libs.androidx.media.compat)
                implementation(libs.androidx.camera.core)
                implementation(libs.androidx.camera.camera2)
                implementation(libs.androidx.camera.lifecycle)
                implementation(libs.androidx.camera.view)
                implementation(libs.mlkit.barcode.scanning)
                implementation(libs.kotlinx.coroutines.android)
                implementation(libs.ktor.client.okhttp)
                implementation(libs.lyricon.provider)
                implementation(libs.superlyric.api)
                implementation(libs.lyric.getter.api)
                implementation(libs.hyper.focus.api)
                implementation(libs.shizuku.api)
                implementation(libs.shizuku.provider)
                implementation(libs.hidden.api.bypass)
                compileOnly(project(":hidden-api"))
            }
        }
        getByName("desktopMain") {
            dependsOn(jvmMain)
            dependencies {
                implementation(libs.nucleus.application)
                implementation(libs.nucleus.window.core)
                implementation(libs.nucleus.window.runtime)
                implementation(libs.nucleus.graalvm.runtime)
                implementation(libs.composenativetray)
                implementation(libs.nucleus.notification.windows)
                implementation(libs.nucleus.notification.linux)
                implementation(libs.kotlinx.coroutines.swing)
                implementation(libs.ktor.client.okhttp)
                implementation(libs.sentry.core)
                implementation(libs.zxing.core)
                implementation(libs.zxing.javase)
                runtimeOnly(files("graalvm/substitutions/icu-substitutions.jar"))
            }
        }
        getByName("desktopTest") {
            dependencies {
                implementation(kotlin("test"))
                implementation(libs.compose.ui.test.junit4)
            }
        }
    }
}

// 离屏界面及封面缓存测试只写入构建目录，避免读取或迁移真实桌面曲库。
tasks.withType<org.gradle.api.tasks.testing.Test>().matching { it.name == "desktopTest" }.configureEach {
    systemProperty("cp.player.dataHome", layout.buildDirectory.dir("test-data/desktop").get().asFile.absolutePath)
}

compose.resources {
    packageOfResClass = "cp.player.app.resources"
}

// ---------------------------------------------------------------------------
// FlickEngine 原生动态库：随 app-image 一起进安装包（仅带当前宿主平台库）。
// ---------------------------------------------------------------------------
val (nativeLibOsDir, nativeLibExt) = when {
    System.getProperty("os.name").lowercase().contains("win") -> "windows" to "dll"
    System.getProperty("os.name").lowercase().contains("mac") -> "macos" to "dylib"
    else -> "linux" to "so"
}
val prepareDesktopAppResources = tasks.register<Sync>("prepareDesktopAppResources") {
    group = "compose desktop"
    description = "把当前平台的 FlickEngine 动态库整理到 build/app-resources（jpackage --app-content 的输入）。"
    into(layout.buildDirectory.dir("app-resources"))
    from(project.file("native")) {
        include("*.$nativeLibExt")
        into(nativeLibOsDir)
    }
}
tasks.matching {
    it.name == "prepareAppResources" ||
        it.name == "prepareSandboxedAppResources" ||
        it.name == "createDistributable" ||
        it.name.startsWith("package")
}.configureEach {
    dependsOn(prepareDesktopAppResources)
}

// ---------------------------------------------------------------------------
// Nucleus 3.x 桌面发行版与 GraalVM Native Image 构建配置
// ---------------------------------------------------------------------------
nucleus {
    application {
        mainClass = "cp.player.app.MainKt"
        if (activeRuntimeHome != null) {
            javaHome = activeRuntimeHome.absolutePath
            val vendor = if (usingOpenJ9) "OpenJ9" else "JBR"
            logger.lifecycle("CPPlayer: $vendor runtime = ${activeRuntimeHome.absolutePath}")
        } else {
            logger.lifecycle(
                "CPPlayer: 专用运行时未启用 —— 将使用当前 JDK 打运行时。" +
                    "如需启用：Linux 用 -Pcp.openj9Home=<dir> / -Pcp.openj9Download=true，" +
                    "Windows 用 -Pcp.jbrHome=<dir> / -Pcp.jbrDownload=true。",
            )
        }
        logger.lifecycle(
            "CPPlayer: 桌面端 JVM 调优模式: GC=$chosenGc, effectiveCompactHeaders=$enableCompactHeaders, " +
                "OpenJ9=$usingOpenJ9, JDK25+=$isJdk25OrNewer",
        )
        jvmArgs += desktopCommonJvmArgs
        nativeDistributions {
            // Windows 安装包由 Velopack 从 app-image 打（见 gradle/desktop-packaging.gradle.kts）。
            targetFormats(TargetFormat.Dmg, TargetFormat.Deb)
            appResourcesRootDir.set(layout.dir(prepareDesktopAppResources.map { it.destinationDir }))
            // modules() 仅追加，勿换成 setModules()；增删依赖需重跑 :app:suggestModules 同步。
            modules("java.instrument", "java.management", "jdk.security.auth", "jdk.unsupported", "jdk.httpserver")
            packageName = cpPackageName
            packageVersion = appPackageVersion
            description = appDescription
            vendor = "CPPlayer"
            homepage = "https://github.com/Aurora-Nasa-1/CPPlayer-KMP"
            copyright = "Copyright © ${Year.now()} CPPlayer"
            windows {
                iconFile.set(project.file("desktop-icons/icon.ico"))
            }
            macOS {
                iconFile.set(project.file("desktop-icons/icon.icns"))
                bundleID = "cp.player"
                appCategory = "public.app-category.music"
            }
            linux {
                iconFile.set(project.file("desktop-icons/icon.png"))
                shortcut = true
                appCategory = "Audio"
                debMaintainer = "CPPlayer <noreply@github.com>"
            }
        }
    }
}

nucleus {
    application {
        mainClass = "cp.player.app.MainKt"
        graalvm {
            isEnabled.set(System.getProperty("os.name").startsWith("Windows", ignoreCase = true))
            imageName.set(cpPackageName)
            toolchain {
                distribution.set(GraalvmDistribution.ORACLE)
                version.set("25i3")
            }
            mlProfileInference.set(true)
            metadataRepository {
                enabled.set(true)
                version.set("1.1.4")
            }
            headless.set(false)
            autoIncludeResources.set(true)
            if (findProperty("cp.graalvm.buildReport") == "true") {
                buildArgs.addAll("--emit", "build-report")
            }
            detectOrphanProjectClasses.set(true)
            maxHeapSize.set("120m")
            val pgoProfile = layout.projectDirectory.file("graalvm/pgo/default.iprof")
            pgo {
                enabled.set(true)
                profile.set(pgoProfile)
            }
            garbageCollector.set(NativeImageGarbageCollector.SERIAL)
            val pgoInstrumenting: Boolean =
                (findProperty("nucleus.graalvm.pgo") as String?)?.equals("instrument", ignoreCase = true) == true ||
                    gradle.startParameter.taskNames.any {
                        val name = it.substringAfterLast(':')
                        name == "runWithPgoInstrument" || name.endsWith("WithPgoInstrument")
                    }
            val explicitOptimization =
                ((findProperty("cp.graalvm.optimization") ?: findProperty("nucleus.graalvm.optimization")) as String?)?.trim()
            if (!explicitOptimization.isNullOrEmpty()) {
                val opt = when (explicitOptimization.uppercase()) {
                    "0", "O0", "NONE" -> NativeImageOptimization.NONE
                    "1", "O1", "LEVEL_1" -> NativeImageOptimization.LEVEL_1
                    "2", "O2", "LEVEL_2" -> NativeImageOptimization.LEVEL_2
                    "3", "O3", "LEVEL_3" -> NativeImageOptimization.LEVEL_3
                    "B", "OB", "QUICK", "QUICK_BUILD" -> NativeImageOptimization.QUICK_BUILD
                    "S", "OS", "SIZE" -> NativeImageOptimization.SIZE
                    else -> throw GradleException("未知的 Native Image 优化级别: '$explicitOptimization'，可选: O0, O1, O2, O3, Ob, Os")
                }
                optimization.set(opt)
            } else if (pgoInstrumenting) {
                optimization.set(NativeImageOptimization.LEVEL_2)
            } else {
                optimization.set(NativeImageOptimization.LEVEL_3)
            }
            val appVersionCode = rootProject.extra["cpAppVersionCode"] as Int
            val appReleaseChannel = rootProject.extra["cpAppReleaseChannel"] as String
            val gitSha = rootProject.extra["cpGitSha"] as String
            buildArgs.addAll(
                "-H:+UnlockExperimentalVMOptions",
                "-H:ExcludeResources=(.*/)?(google_sans_flex|misans_vf|noto_sans_jp)[.]ttf",
                "-H:+CompactingOldGen",
                "-H:StackSize=524288",
                "-R:MaxNewSize=24m",
                "-R:InitialCollectionPolicy=Adaptive2",
                "-H:+UseCompressedReferences",
                "-H:+AddAllCharsets",
                "--initialize-at-run-time=kotlin.coroutines.intrinsics.CoroutineSingletons,kotlinx.coroutines.internal.FastServiceLoader,kotlinx.coroutines.EventLoopImplBase,io.ktor.utils.io.jvm.javaio.Pollers,cp.player.core.playback.flick.FlickNativeEngine,cp.player.core.playback.DesktopHiResEngine,cp.player.core.provider.typed.QuickJsWarmup,dev.nucleusframework.composenativetray,dev.nucleusframework.notification,org.jetbrains.skiko,org.jetbrains.skia,org.jetbrains.skia.impl,com.sun.jna.platform.win32,sun.font",
                "--no-fallback",
                "-H:+ReportExceptionStackTraces",
                "--enable-native-access=ALL-UNNAMED",
                "-R:-UsePerfData",
                // -D 在 native-image 仅作用于构建期，需配合 --initialize-at-build-time 写入 BuildInfo。
                "-Dcp.player.versionName=$appVersionName",
                "-Dcp.player.versionCode=$appVersionCode",
                "-Dcp.player.releaseChannel=$appReleaseChannel",
                "-Dcp.player.gitSha=$gitSha",
                "--initialize-at-build-time=cp.player.app.BuildInfo",
            )
            if (pgoInstrumenting) {
                buildArgs.addAll(
                    "-J-Xmx12g",
                    "-H:NumberOfThreads=1",
                    "-H:DeadlockWatchdogInterval=0",
                    "-H:-DeadlockWatchdogExitOnTimeout",
                    "-H:ProfilingPackagePrefixes=cp.player,dev.nucleusframework,androidx.compose,org.jetbrains.skia,org.jetbrains.skiko,kotlinx.coroutines",
                )
            }
        }
    }
}

// jlink 镜像深度压缩与符号裁剪（modules 55.6MB → 25.3MB）。
tasks.withType<AbstractJLinkTask>().configureEach {
    freeArgs.addAll("--compress=zip-6", "--strip-debug", "--no-header-files", "--no-man-pages")
}

// 打包任务（Linux tar.gz / Windows Velopack）、桌面端预览与 run 家族调优。
apply(from = "gradle/desktop-packaging.gradle.kts")
