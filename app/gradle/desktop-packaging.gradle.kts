import java.io.File
import org.gradle.api.file.RegularFile
import org.gradle.api.tasks.JavaExec
import org.gradle.jvm.toolchain.JavaInstallationMetadata
import org.gradle.jvm.toolchain.JavaLanguageVersion
import org.gradle.jvm.toolchain.JavaLauncher

// ---------------------------------------------------------------------------
// 桌面端打包（jlink / Linux tar.gz / Windows Velopack）、移动端预览运行与开发期 run 家族调优。
// 由 app/build.gradle.kts 在 `nucleus {}` 配置完成后 apply，保持与原脚本一致的任务依赖时序。
// ---------------------------------------------------------------------------

private val appVersionName = rootProject.extra["cpAppVersionName"] as String
private val appPackageVersion = rootProject.extra["cpAppPackageVersion"] as String
private val cpPackageName = extra["cpPackageName"] as String

@Suppress("UNCHECKED_CAST")
private val desktopCommonJvmArgs = extra["cpDesktopCommonJvmArgs"] as List<String>

@Suppress("UNCHECKED_CAST")
private val gcSelectionFlags = extra["cpGcSelectionFlags"] as Set<String>

@Suppress("UNCHECKED_CAST")
private val openJ9GcJvmArgs = extra["cpOpenJ9GcJvmArgs"] as List<String>

@Suppress("UNCHECKED_CAST")
private val desktopRunHeapArgs = extra["cpDesktopRunHeapArgs"] as List<String>

@Suppress("UNCHECKED_CAST")
private val gcJvmArgs = extra["cpGcJvmArgs"] as List<String>

@Suppress("UNCHECKED_CAST")
private val serialGcJvmArgs = extra["cpSerialGcJvmArgs"] as List<String>

private val hostJbrPlatform = extra["cpHostJbrPlatform"] as String?
private val resolvedJbrHome = extra["cpResolvedJbrHome"] as File?
private val resolvedOpenJ9Home = extra["cpResolvedOpenJ9Home"] as File?
private val usingOpenJ9Run = extra["cpUsingOpenJ9Run"] as Boolean
private val isJdk25OrNewer = extra["cpIsJdk25OrNewer"] as Boolean

// ---------------------------------------------------------------------------
// 通用 Linux 分发包（tar.gz）：直接打包 createDistributable 的 Linux 应用镜像。
// ⚠️ 只能在 Linux 宿主上构建；非 Linux 宿主不挂 dependsOn，doFirst 直接报错以杜绝假成功。
// ⚠️ 不要显式设 fileMode / dirMode，保留 POSIX 原生可执行权限位。
// ---------------------------------------------------------------------------
tasks.register<Tar>("packageLinuxTarGz") {
    group = "compose desktop"
    description =
        "把 createDistributable 的 Linux 应用镜像打成 tar.gz（通用 Linux 分发，解压即用）。仅限 Linux 宿主。"
    notCompatibleWithConfigurationCache("打包任务在 doFirst 中检查并注入外部动态库，独立跳过 CC")
    val onLinux = System.getProperty("os.name").lowercase().contains("linux")
    if (onLinux) {
        dependsOn(tasks.named("createDistributable"))
    }
    from(layout.buildDirectory.dir("compose/binaries/main/app/$cpPackageName")) {
        into(cpPackageName)
    }
    archiveFileName.set("$cpPackageName-$appVersionName-linux-x64.tar.gz")
    destinationDirectory.set(layout.buildDirectory.dir("compose/binaries/main/targz"))
    compression = Compression.GZIP
    doFirst {
        check(onLinux) {
            "packageLinuxTarGz 只能在 Linux 宿主上运行：createDistributable 产出的是" +
                "**当前宿主平台**的应用镜像（Windows 上是 .exe + Windows JBR），打成 Linux tar.gz 是错的。"
        }
        val appDir = layout.buildDirectory.dir("compose/binaries/main/app/$cpPackageName").get().asFile
        check(appDir.resolve("bin").isDirectory && appDir.resolve("lib/runtime").isDirectory) {
            "createDistributable 产物布局不符合预期（缺 bin/ 或 lib/runtime/）：${appDir.absolutePath}"
        }
        val nativeDir = project.file("native")
        if (nativeDir.isDirectory) {
            val targets = listOf(
                appDir.resolve("lib"),
                appDir.resolve("lib/app"),
                appDir.resolve("lib/runtime/lib"),
            )
            nativeDir.listFiles()?.filter { it.isFile }?.forEach { f ->
                targets.filter { it.isDirectory }.forEach { targetDir ->
                    val dest = targetDir.resolve(f.name)
                    f.copyTo(dest, overwrite = true)
                    logger.lifecycle("已注入原生动态库至 Linux 安装镜像: ${f.name} -> ${dest.absolutePath}")
                }
            }
        }
        // 引擎库是 Linux 出声的前提；顺带校验 ELF64 x86_64（防止误塞 Android arm64 .so）。
        val flickSo = appDir.resolve("lib/app/librust_lib_flick_player.so")
        check(flickSo.isFile) {
            "Linux 安装镜像里没有 librust_lib_flick_player.so：请先将其放入 app/native/（见 docs/dev/FLICK_ENGINE.md §7.5）。"
        }
        flickSo.inputStream().use { input ->
            val magic = ByteArray(4)
            val machine = ByteArray(2)
            check(input.read(magic) == 4 && magic.contentEquals(byteArrayOf(0x7f, 0x45, 0x4c, 0x46))) {
                "librust_lib_flick_player.so 不是 ELF 文件（别把 Android 的 .so 放进来）"
            }
            input.skip(12)
            val elfType = ByteArray(2)
            check(input.read(elfType) == 2 && elfType.contentEquals(byteArrayOf(0x03, 0x00))) {
                "librust_lib_flick_player.so 不是共享库（e_type 应为 ET_DYN=3）"
            }
            check(input.read(machine) == 2 && machine.contentEquals(byteArrayOf(0x3e, 0x00))) {
                "librust_lib_flick_player.so 不是 x86_64（e_machine 应为 0x3e，别放 Android arm64 的库）"
            }
        }
    }
}

// ⚠️ 必须是独立类型，不能写成脚本函数：否则任务动作捕获整个 Script 实例，Configuration Cache 直接失败。
object WindowsNativeAssetStager {
    fun stage(appDir: File, projectDir: File, rootProjectDir: File) {
        val fonts = mapOf(
            "google_sans_flex.ttf" to "src/commonMain/composeResources/font/google_sans_flex.ttf",
            "misans_vf.ttf" to "src/desktopMain/resources/fonts/misans_vf.ttf",
            "noto_sans_jp.ttf" to "src/desktopMain/resources/fonts/noto_sans_jp.ttf",
        )
        val fontDir = appDir.resolve("fonts").also { it.mkdirs() }
        fonts.forEach { (name, path) ->
            val source = File(projectDir, path)
            check(source.isFile && source.length() > 0) { "缺少 Windows 原生版字体：${source.absolutePath}" }
            source.copyTo(fontDir.resolve(name), overwrite = true)
            val duplicate = appDir.resolve("resources/fonts/$name")
            check(!duplicate.exists() || duplicate.delete()) { "无法移除重复字体：$duplicate" }
        }
        val flick = "rust_lib_flick_player.dll"
        val source = listOf(File(projectDir, "native/$flick"), File(rootProjectDir, "native/$flick"))
            .firstOrNull { it.isFile }
        if (source != null) {
            source.copyTo(appDir.resolve(flick), overwrite = true)
            listOf("native", "app", "runtime/bin").forEach { dir ->
                val duplicate = appDir.resolve("$dir/$flick")
                check(!duplicate.exists() || duplicate.delete()) { "无法移除重复音频库：$duplicate" }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Windows 安装包（Velopack）：Setup.exe + *.nupkg + RELEASES。
// ⚠️ 仅限 Windows 宿主；vpk 必须带 `--yes` / `--aumid cp.player.CPPlayer` / `--skipVeloAppCheck`。
// ---------------------------------------------------------------------------
tasks.register<Exec>("packageWindowsVelopack") {
    group = "compose desktop"
    description =
        "把 createDistributable 的 Windows 应用镜像打成 Velopack 安装包（Setup.exe + 更新源）。仅限 Windows 宿主。"
    val onWindows = System.getProperty("os.name").lowercase().contains("win")
    if (onWindows) {
        val nativeTask = tasks.findByName("packageGraalvmNative")
        dependsOn(nativeTask ?: tasks.named("createDistributable"))
    }

    val vpkOverride = (project.findProperty("cp.vpkPath") as String?)?.trim()?.ifBlank { null }
    val appImageDir = layout.buildDirectory.dir("compose/binaries/main/app/$cpPackageName")
    val outputDir = layout.buildDirectory.dir("compose/binaries/main/velopack")
    val icoFile = project.file("desktop-icons/icon.ico")

    // ⚠️ 动作只能引用配置期算好的局部值，不碰 layout / project / script 成员（满足 CC）。
    val projectDirFile = project.layout.projectDirectory.asFile
    val rootProjectDirFile = rootProject.layout.projectDirectory.asFile
    val buildDirFile = layout.buildDirectory.get().asFile
    val packageName = cpPackageName
    val versionName = appVersionName
    val appImageDirFile = buildDirFile.resolve("compose/binaries/main/app/$packageName")
    val graalvmAppDirFile = buildDirFile.resolve("compose/binaries/main/graalvm-app/$packageName")
    val velopackOutDirFile = buildDirFile.resolve("compose/binaries/main/velopack")

    commandLine(
        vpkOverride ?: "vpk", "pack",
        "--yes",
        "--packId", cpPackageName,
        "--packVersion", appPackageVersion,
        "--packTitle", cpPackageName,
        "--packAuthors", "CPPlayer",
        "--packDir", appImageDir.get().asFile.absolutePath,
        "--mainExe", "$cpPackageName.exe",
        "--icon", icoFile.absolutePath,
        "--outputDir", outputDir.get().asFile.absolutePath,
        "--shortcuts", "Desktop,StartMenuRoot",
        "--aumid", "cp.player.CPPlayer",
        "--skipVeloAppCheck",
    )
    outputs.dir(outputDir)

    doFirst {
        check(onWindows) {
            "packageWindowsVelopack 只能在 Windows 宿主上运行：createDistributable 产出的是" +
                "**当前宿主平台**的应用镜像（Linux 上是 ELF + Linux JBR），打成 Windows 安装包是错的。"
        }
        if (vpkOverride != null) {
            check(File(vpkOverride).isFile) {
                "cp.vpkPath 指向的 vpk 不存在：$vpkOverride\n" +
                    "安装：`dotnet tool install --tool-path <目录> vpk`，再把 <目录>/vpk.exe 传进来。"
            }
        }
        check(icoFile.isFile) { "缺图标文件：${icoFile.absolutePath}（先跑 scripts/gen_app_icon.py）" }
        val appDir = appImageDirFile
        val graalvmAppDir = graalvmAppDirFile
        var hasNativeApp = graalvmAppDir.resolve("$packageName.exe").isFile
        if (hasNativeApp) {
            appDir.mkdirs()
            graalvmAppDir.copyRecursively(appDir, overwrite = true)
            logger.lifecycle("已装配 GraalVM Native Image 原生应用镜像: ${graalvmAppDir.absolutePath} -> ${appDir.absolutePath}")
        } else {
            val foundNativeExe = listOf(
                File(buildDirFile, "compose/binaries/main/graalvm-app/$packageName/$packageName.exe"),
                File(buildDirFile, "compose/tmp/main/graalvm/nativeCompile/$packageName.exe"),
                File(buildDirFile, "compose/tmp/main/graalvm/output/$packageName.exe"),
                File(buildDirFile, "nucleus/binaries/main/$packageName.exe"),
                File(buildDirFile, "native/nativeCompile/$packageName.exe"),
            ).firstOrNull { it.isFile }
            if (foundNativeExe != null) {
                hasNativeApp = true
                appDir.mkdirs()
                val destExe = appDir.resolve("$packageName.exe")
                foundNativeExe.copyTo(destExe, overwrite = true)
                logger.lifecycle("已装配 GraalVM Native Image 原生可执行文件: ${foundNativeExe.absolutePath} -> ${destExe.absolutePath}")
            }
        }
        check(appDir.resolve("$packageName.exe").isFile) {
            "未找到主程序 $packageName.exe（路径：${appDir.absolutePath}）。"
        }

        val nativeFiles = listOf(
            File(projectDirFile, "native"),
            File(rootProjectDirFile, "native"),
        ).filter { it.isDirectory }
            .flatMap { it.listFiles()?.filter { f -> f.isFile }?.toList() ?: emptyList() }
            .associateBy { it.name }
            .values
        if (nativeFiles.isNotEmpty()) {
            val targets = listOf(appDir, appDir.resolve("native"), appDir.resolve("app"), appDir.resolve("runtime/bin"))
            nativeFiles.filterNot { hasNativeApp && it.name == "rust_lib_flick_player.dll" }.forEach { f ->
                targets.forEach { targetDir ->
                    targetDir.mkdirs()
                    val dest = targetDir.resolve(f.name)
                    f.copyTo(dest, overwrite = true)
                    logger.lifecycle("已注入原生动态库至安装镜像: ${f.name} -> ${dest.absolutePath}")
                }
            }
        }

        val fontFiles = listOf(
            File(projectDirFile, "src/desktopMain/resources/fonts"),
            File(projectDirFile, "src/commonMain/composeResources/font"),
        ).filter { it.isDirectory }
            .flatMap { it.listFiles()?.filter { f -> f.isFile && (f.name.endsWith(".ttf") || f.name.endsWith(".otf")) }?.toList() ?: emptyList() }
            .associateBy { it.name }
            .values
        if (hasNativeApp) {
            WindowsNativeAssetStager.stage(appDir, projectDirFile, rootProjectDirFile)
        } else if (fontFiles.isNotEmpty()) {
            val fontTargets = listOf(appDir.resolve("fonts"), appDir.resolve("resources/fonts"))
            fontFiles.forEach { fontFile ->
                fontTargets.forEach { targetDir ->
                    targetDir.mkdirs()
                    val dest = targetDir.resolve(fontFile.name)
                    fontFile.copyTo(dest, overwrite = true)
                    logger.lifecycle("已注入内置字体至安装镜像: ${fontFile.name} -> ${dest.absolutePath}")
                }
            }
        }
        velopackOutDirFile.deleteRecursively()
    }

    doLast {
        val out = velopackOutDirFile
        val rawSetup = out.listFiles()?.firstOrNull { it.name.endsWith("-Setup.exe", ignoreCase = true) }
            ?: error("vpk 没产出 Setup.exe：${out.absolutePath}")
        check(out.resolve("RELEASES").isFile) {
            "vpk 没产出 RELEASES 更新清单：${out.absolutePath}"
        }
        // 给 Windows 安装包和便携包文件名带上版本号，避免不同版本共用同名文件（CDN 长缓存友好）。
        // 保留 `-Setup.exe` / `-Portable.zip` 后缀以兼容 AppUpdateChecker 与 desktop-release.yml。
        val versionedSetup = out.resolve("$packageName-$versionName-win-Setup.exe")
        val setup = if (rawSetup.name != versionedSetup.name) {
            rawSetup.copyTo(versionedSetup, overwrite = true)
            rawSetup.delete()
            versionedSetup
        } else {
            rawSetup
        }
        val rawPortable = out.listFiles()?.firstOrNull { it.name.endsWith("-Portable.zip", ignoreCase = true) }
        if (rawPortable != null) {
            val versionedPortable = out.resolve("$packageName-$versionName-win-Portable.zip")
            if (rawPortable.name != versionedPortable.name) {
                rawPortable.copyTo(versionedPortable, overwrite = true)
                rawPortable.delete()
                logger.lifecycle("Velopack 便携包：${versionedPortable.name}（${versionedPortable.length() / 1024 / 1024} MiB）")
            }
        }
        logger.lifecycle("Velopack 产物：${setup.name}（${setup.length() / 1024 / 1024} MiB）in ${out.absolutePath}")
    }
}

tasks.matching { it.name == "packageGraalvmNative" }.configureEach {
    val stagingAppDir = layout.buildDirectory.dir("compose/binaries/main/graalvm-app/$cpPackageName")
    val stagingProjectDir = project.layout.projectDirectory.asFile
    val stagingRootProjectDir = rootProject.layout.projectDirectory.asFile
    doLast {
        val graalvmAppDir = stagingAppDir.get().asFile
        if (graalvmAppDir.isDirectory) {
            WindowsNativeAssetStager.stage(graalvmAppDir, stagingProjectDir, stagingRootProjectDir)
        }
    }
}

// 桌面端手机版界面预览运行任务（desktopRunMobile / runMobile）。
private fun registerMobilePreviewRunTask(name: String, desc: String) {
    tasks.register<JavaExec>(name) {
        group = "compose desktop"
        description = desc
        classpath(tasks.named("desktopMainClasses"), configurations.named("desktopRuntimeClasspath"))
        mainClass.set("cp.player.app.MainMobileKt")
        args("--mobile")
        jvmArgs(desktopCommonJvmArgs)
        jvmArgs("-Dcp.player.mobilePreview=true")
    }
}
registerMobilePreviewRunTask("desktopRunMobile", "以手机版界面（窄屏 / 手机布局）在桌面端运行应用（基于 desktopMain classes 与 runtimeClasspath）")
registerMobilePreviewRunTask("runMobile", "以手机版界面（窄屏 / 手机布局）在桌面端运行应用（别名）")

// 写出桌面端运行时 classpath，供 scripts/launch-desktop-last-build.ps1 绕过 Gradle daemon 直接用 Windows JVM 秒开。
val writeDesktopRuntimeClasspath = tasks.register("writeDesktopRuntimeClasspath") {
    group = "compose desktop"
    description = "写出桌面端运行时 classpath 到 build/desktop-runtime-classpath.txt"
    val runtimeFiles = configurations.named("desktopRuntimeClasspath")
    val outputFile = layout.buildDirectory.file("desktop-runtime-classpath.txt")
    inputs.files(runtimeFiles)
    outputs.file(outputFile)
    doLast {
        val out = outputs.files.singleFile
        out.parentFile.mkdirs()
        out.writeText(inputs.files.files.joinToString("\n") { it.absolutePath }, Charsets.UTF_8)
    }
}

tasks.matching { it.name == "compileKotlinDesktop" }.configureEach {
    finalizedBy(writeDesktopRuntimeClasspath)
}

// 本地开发运行家族：固定 debug 渠道、默认 Shenandoah GC（可通过 -Pcp.gc 覆盖），并与打包产物保持同一运行时（JBR / opt-in OpenJ9）。
// ⚠️ 必须包在 afterEvaluate 里：Nucleus/Compose 插件在其 afterEvaluate 覆盖 run 任务 jvmArgs，后注册才能保留生效。
afterEvaluate {
    val runtimeHomeForRun = if (usingOpenJ9Run) resolvedOpenJ9Home else resolvedJbrHome
    val runOnJbrJava = runtimeHomeForRun
        ?.let { File(it, if (hostJbrPlatform == "windows") "bin/java.exe" else "bin/java") }
        ?.takeIf { it.isFile }
    if (runtimeHomeForRun != null && runOnJbrJava == null) {
        logger.warn("CPPlayer: 运行时目录里找不到 bin/java，desktopRun 家族将退回守护进程 JDK（字体/渲染可能与发行版不一致）")
    }
    val runFamilyTaskNames = setOf(
        "run", "runMobile", "runRelease",
        "desktopRun", "desktopRunMobile", "desktopRunHot",
        "hotRunDesktop", "hotRunDesktopAsync",
    )
    tasks.withType(JavaExec::class.java)
        .matching { it.name in runFamilyTaskNames }
        .configureEach {
            val existing = jvmArgs ?: emptyList()
            val merged = ((if (usingOpenJ9Run) emptyList() else listOf("-XX:+UnlockExperimentalVMOptions")) +
                existing + desktopCommonJvmArgs)
                .filterNot { it.startsWith("-Dcp.player.releaseChannel=") }
                .filterNot { it in gcSelectionFlags || it in openJ9GcJvmArgs }
                .filterNot { it.startsWith("-Xms") || it.startsWith("-Xmx") || it.startsWith("-Xmn") }
                .filterNot { usingOpenJ9Run && it.startsWith("-Xlog:gc") }
                .plus(if (usingOpenJ9Run) openJ9GcJvmArgs else gcJvmArgs)
                .plus(desktopRunHeapArgs)
                .plus(
                    listOf(
                        "-Dcp.player.releaseChannel=debug",
                        "-Dcp.player.isDesktopRun=true",
                        "-Xlog:gc:stdout:time,uptime,level,tags",
                        "-Dskiko.fps.enabled=true",
                    ),
                )
                .filterNot { usingOpenJ9Run && it.startsWith("-Xlog:gc") }
                .distinct()
            setJvmArgs(merged)
        }
    if (runOnJbrJava != null) {
        tasks.withType(JavaExec::class.java)
            .matching { it.name in runFamilyTaskNames }
            .configureEach {
                val task = this
                runCatching {
                    val jbrLauncher = object : JavaLauncher {
                        override fun getExecutablePath(): RegularFile =
                            objects.fileProperty().also { it.set(runOnJbrJava) }.get()

                        override fun getMetadata(): JavaInstallationMetadata =
                            object : JavaInstallationMetadata {
                                override fun getLanguageVersion() = JavaLanguageVersion.of(if (isJdk25OrNewer) 25 else 21)
                                override fun getJavaRuntimeVersion() = if (isJdk25OrNewer) "25" else "21"
                                override fun getJvmVersion() = if (isJdk25OrNewer) "25" else "21"
                                override fun getVendor() = if (usingOpenJ9Run) "IBM" else "JetBrains s.r.o."
                                override fun getInstallationPath() =
                                    layout.projectDirectory.dir(runOnJbrJava.parentFile.parentFile.path)
                                override fun isCurrentJvm() = false
                            }
                    }
                    task.javaLauncher.value(jbrLauncher)
                    task.setExecutable(runOnJbrJava.absolutePath)
                }.onFailure {
                    logger.warn("CPPlayer: 未能把 ${task.name} 指到 JBR（${it.message}）")
                }
            }
    }
}
