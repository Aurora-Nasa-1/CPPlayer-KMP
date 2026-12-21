import java.io.File
import java.security.MessageDigest

// ---------------------------------------------------------------------------
// 桌面端 JVM 运行时解析（JBR / Semeru OpenJ9）与现代 GC / 堆调优参数。
// 由 app/build.gradle.kts 在配置期 apply，并通过 project.extra 向构建脚本导出结果。
//
// ⚠️ 三条 JBR 硬约束：
//   1. 版本钉死 21（不是 JBR 25）：`:app` 的 desktop jvmTarget 为 JVM_21。
//   2. 来源是 JetBrains 官方 cache-redirector，哈希为实际下载后算出来的实测值。
//   3. 没解析到 JBR 就不设 javaHome（不用默认 JDK 冒充已切换）。
// ---------------------------------------------------------------------------

private val jbrVersion = "21.0.8"
private val jbrBuild = "b1163.62"
private val jbrBaseUrl = "https://cache-redirector.jetbrains.com/intellij-jbr"

// ⚠️ 必须用 `jbrsdk-` 变体（完整 JDK 含 jlink / jpackage）；Linux 侧只有 `.tar.gz`。
private val JbrSha256 = mapOf(
    "windows" to "432d0f9bdc687a6c8e2e13e22be83cdb0d9460b6b15752e84bd97165e13e9f5f",
    "linux" to "482b63da8ac63b8f108878d1bd8a23df15fd78cc9dfd23f3b824fbfe2512c81f",
)

private val hostJbrPlatform: String? = run {
    val os = System.getProperty("os.name").lowercase()
    when {
        os.contains("win") -> "windows"
        os.contains("linux") -> "linux"
        else -> null
    }
}

// Linux 发行版运行时：IBM Semeru OpenJ9 25（最小 jlink 镜像），tag/文件名/sha256 钉死。
private val openJ9Tag = "jdk-25.0.5.0"
private val openJ9Archive = "ibm-semeru-open-jdk_x64_linux_25.0.5.0.tar.gz"
private val openJ9Url =
    "https://github.com/ibmruntimes/semeru25-binaries/releases/download/$openJ9Tag/$openJ9Archive"
private val openJ9Sha256 = "cb52686cd841bb76b55b66dabcbf890a303169158aa4bb10fa61040bf462f9b1"

/** 把 `targetDir` 里唯一的顶层目录拍平到 `targetDir` 本身（解压目录带版本号后缀）。 */
private fun flattenSingleTopDir(targetDir: File) {
    val only = targetDir.listFiles()?.singleOrNull()?.takeIf { it.isDirectory } ?: return
    only.listFiles()?.forEach { it.renameTo(File(targetDir, it.name)) }
    only.delete()
}

@Suppress("UNCHECKED_CAST")
private val untarGz: (File, File) -> Unit = extra["cpUntarGz"] as (File, File) -> Unit

private fun sha256Of(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buf = ByteArray(1 shl 16)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            digest.update(buf, 0, n)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

/** 先下临时文件并严格校验 SHA-256，校验失败立即删包抛错，避免半截包污染缓存目录。 */
private fun downloadVerifiedArchive(
    url: String,
    archive: File,
    expectedSha256: String,
    label: String,
    mismatchHint: String,
) {
    archive.parentFile.mkdirs()
    logger.lifecycle("CPPlayer: 下载 $label → $url")
    uri(url).toURL().openStream().use { input ->
        archive.outputStream().use { output -> input.copyTo(output) }
    }
    val actual = sha256Of(archive)
    check(actual == expectedSha256) {
        archive.delete()
        "$label sha256 不匹配 —— 已删除下载文件，不要使用它。\n" +
            "  期望：$expectedSha256\n  实得：$actual\n  来源：$url\n$mismatchHint"
    }
}

private fun readReleaseField(home: File, key: String): String? =
    home.resolve("release").takeIf { it.isFile }?.readLines()
        ?.firstOrNull { it.startsWith("$key=\"") }
        ?.substringAfter('"')
        ?.substringBefore('"')

private fun isOpenJ9Home(home: File): Boolean {
    if (!home.resolve("release").isFile) return false
    val implementor = readReleaseField(home, "IMPLEMENTOR").orEmpty()
    val modules = readReleaseField(home, "MODULES").orEmpty()
    return implementor.contains("IBM", ignoreCase = true) ||
        modules.split(' ').any { it.startsWith("openj9.") }
}

private fun resolveJbrHome(): File? {
    val prop = (findProperty("cp.jbrHome") as String?)?.takeIf { it.isNotBlank() }
    val env = System.getenv("CP_JBR_HOME")?.takeIf { it.isNotBlank() }
    val useJdk25 = ((findProperty("cp.jdk25") ?: rootProject.findProperty("cp.jdk25")) as String?) == "true"
    val jdk25Candidates = if (useJdk25) {
        listOfNotNull(
            rootProject.layout.projectDirectory.dir("dist-jbr/windows-x64").asFile,
            File("E:/java"),
            System.getenv("JAVA_HOME")?.let(::File),
        ).filter { it.resolve("release").exists() }
    } else {
        emptyList()
    }
    val inRepo = hostJbrPlatform
        ?.let { rootProject.layout.projectDirectory.dir(".jbr/$it-x64").asFile }
        ?.takeIf { it.resolve("release").exists() }
    return (listOfNotNull(prop?.let(::File), env?.let(::File)) + jdk25Candidates + listOfNotNull(inRepo))
        .firstOrNull { it.resolve("release").exists() }
}

private fun resolveOpenJ9Home(): File? {
    if (hostJbrPlatform != "linux") return null
    val inRepo = rootProject.layout.projectDirectory.dir(".openj9/linux-x64").asFile
    val prop = (findProperty("cp.openj9Home") as String?)?.takeIf { it.isNotBlank() }
    // gradle.properties 默认值等价 inRepo；不能用 File(it).canonicalPath 判等（daemon CWD 不是项目根）。
    val explicitProp = prop?.takeIf { it != ".openj9/linux-x64" }
    val propFile = prop?.let { p ->
        val f = File(p)
        if (f.isAbsolute) f else rootProject.layout.projectDirectory.file(p).asFile
    }
    val env = System.getenv("CP_OPENJ9_HOME")?.takeIf { it.isNotBlank() }
    val candidates = listOfNotNull(propFile, env?.let(::File)) + listOf(inRepo)
    val chosen = candidates.firstOrNull(::isOpenJ9Home)
    if ((explicitProp != null || env != null) && chosen == null) {
        throw GradleException(
            "cp.openj9Home / CP_OPENJ9_HOME 指向的目录不是 OpenJ9 运行时：" +
                candidates.joinToString { it.absolutePath } +
                "。请指向 Semeru OpenJ9 JDK 根目录（含 release 且 IMPLEMENTOR=IBM）。",
        )
    }
    return chosen
}

private fun ensureOpenJ9Downloaded(): File {
    require(hostJbrPlatform == "linux") { "OpenJ9 运行时只用于 Linux 发版。" }
    val targetDir = rootProject.layout.projectDirectory.dir(".openj9/linux-x64").asFile
    if (isOpenJ9Home(targetDir)) return targetDir
    val archive = File(targetDir.parentFile, "openj9-linux-x64.part.tar.gz")
    downloadVerifiedArchive(
        url = openJ9Url,
        archive = archive,
        expectedSha256 = openJ9Sha256,
        label = "Semeru OpenJ9 $openJ9Tag",
        mismatchHint = "若确认是新包，请重新取官方 .sha256.txt 并更新 openJ9Sha256。",
    )
    targetDir.deleteRecursively()
    targetDir.mkdirs()
    untarGz(archive, targetDir)
    archive.delete()
    check(isOpenJ9Home(targetDir)) {
        "OpenJ9 解压后校验失败（release / IMPLEMENTOR 不对）：${targetDir.absolutePath}"
    }
    listOf("bin/java", "bin/jlink", "bin/jpackage", "lib/modules").forEach { rel ->
        check(targetDir.resolve(rel).exists()) {
            "OpenJ9 运行时缺 $rel（tar 解包可能漏掉符号链接）：${targetDir.absolutePath}"
        }
    }
    return targetDir
}

private fun ensureJbrDownloaded(): File {
    val platform = requireNotNull(hostJbrPlatform) {
        "JBR 目前只支持 Windows / Linux（本仓库 desktop 产物是 Msi / Deb）。"
    }
    val targetDir = rootProject.layout.projectDirectory.dir(".jbr/$platform-x64").asFile
    if (targetDir.resolve("release").exists()) return targetDir

    val ext = if (platform == "windows") "zip" else "tar.gz"
    val url = "$jbrBaseUrl/jbrsdk-$jbrVersion-$platform-x64-$jbrBuild.$ext"
    val archive = File(targetDir.parentFile, "jbr-$platform.part.$ext")
    downloadVerifiedArchive(
        url = url,
        archive = archive,
        expectedSha256 = requireNotNull(JbrSha256[platform]),
        label = "JBR $jbrVersion-$jbrBuild ($platform-x64)",
        mismatchHint = "若确认是该版本的新包，请重新计算并更新 JbrSha256。",
    )
    targetDir.deleteRecursively()
    targetDir.mkdirs()
    if (platform == "windows") {
        project.copy { from(project.zipTree(archive)); into(targetDir) }
        flattenSingleTopDir(targetDir)
    } else {
        untarGz(archive, targetDir)
    }
    archive.delete()
    check(targetDir.resolve("release").exists()) {
        "JBR 解压后找不到 `release` 文件（目录布局不对）：${targetDir.absolutePath}"
    }
    return targetDir
}

private var resolvedJbrHome: File? = resolveJbrHome()
if (resolvedJbrHome == null && (findProperty("cp.jbrDownload") as String?) == "true") {
    resolvedJbrHome = ensureJbrDownloaded()
}

private var resolvedOpenJ9Home: File? = resolveOpenJ9Home()
if (resolvedOpenJ9Home == null && (findProperty("cp.openj9Download") as String?) == "true") {
    resolvedOpenJ9Home = ensureOpenJ9Downloaded()
}

private val activeRuntimeHome: File? = resolvedOpenJ9Home ?: resolvedJbrHome
private val usingOpenJ9: Boolean = resolvedOpenJ9Home?.let(::isOpenJ9Home) == true
private val usingOpenJ9Run: Boolean = usingOpenJ9 &&
    ((findProperty("cp.openj9Run") ?: rootProject.findProperty("cp.openj9Run")) as String?) == "true"

private val isJdk25OrNewer: Boolean = runCatching {
    val text = activeRuntimeHome?.resolve("release")?.takeIf { it.isFile }?.readText()
    if (text != null && (text.contains("JAVA_VERSION=\"25") || text.contains("JAVA_RUNTIME_VERSION=\"25"))) {
        return@runCatching true
    }
    val major = (System.getProperty("java.version") ?: "").substringBefore('.').substringBefore('-').toIntOrNull() ?: 0
    major >= 25 || ((findProperty("cp.jdk25") ?: rootProject.findProperty("cp.jdk25")) as String?) == "true"
}.getOrDefault(false)

/** 把 `cp.gc` 取值映射成 JVM 参数（未知取值立即报错，避免静默落回默认 GC）。 */
private fun gcJvmArgsFor(raw: String): List<String> = when (raw.lowercase()) {
    "shenandoah", "gen-shenandoah", "generational-shenandoah" -> listOf(
        "-XX:+UnlockExperimentalVMOptions",
        "-XX:+UseShenandoahGC",
        "-XX:ShenandoahGCMode=generational",
        "-XX:+ShenandoahUncommit",
        "-XX:ShenandoahUncommitDelay=30000",
        "-XX:+UseStringDeduplication",
    )
    "shenandoah-iu" -> listOf(
        "-XX:+UnlockExperimentalVMOptions",
        "-XX:+UseShenandoahGC",
        "-XX:ShenandoahGCMode=iu",
        "-XX:+ShenandoahUncommit",
        "-XX:ShenandoahUncommitDelay=60000",
        "-XX:+UseStringDeduplication",
    )
    "zgc" -> buildList {
        add("-XX:+UseZGC")
        val major = (System.getProperty("java.version") ?: "").substringBefore('.').substringBefore('-').toIntOrNull() ?: 0
        if (!isJdk25OrNewer && major in 21..23) add("-XX:+ZGenerational")
        add("-XX:ZAllocationSpikeTolerance=5")
        add("-XX:+UseStringDeduplication")
    }
    "g1", "g1gc", "default" -> listOf(
        "-XX:+UseG1GC",
        "-XX:SoftMaxHeapSize=192m",
        "-XX:MinHeapFreeRatio=10",
        "-XX:MaxHeapFreeRatio=30",
        "-XX:G1PeriodicGCInterval=60000",
        "-XX:+UseStringDeduplication",
    )
    "serial", "serialgc" -> listOf("-XX:+UseSerialGC")
    else -> throw GradleException(
        "cp.gc 不支持的取值：'$raw'。可选：shenandoah（默认）/ shenandoah-iu / zgc / g1 / serial",
    )
}

private val appVersionName = rootProject.extra["cpAppVersionName"] as String
private val appVersionCode = rootProject.extra["cpAppVersionCode"] as Int
private val appReleaseChannel = rootProject.extra["cpAppReleaseChannel"] as String
private val gitSha = rootProject.extra["cpGitSha"] as String

private val chosenGc: String =
    ((rootProject.findProperty("cp.gc") ?: findProperty("cp.gc")) as String?)?.lowercase() ?: "shenandoah"
private val gcJvmArgs: List<String> = gcJvmArgsFor(chosenGc)
private val gcSelectionFlags: Set<String> = setOf(
    "-XX:+UseShenandoahGC",
    "-XX:ShenandoahGCMode=generational",
    "-XX:ShenandoahGCMode=iu",
    "-XX:+ShenandoahUncommit",
    "-XX:ShenandoahUncommitDelay=30000",
    "-XX:ShenandoahUncommitDelay=60000",
    "-XX:+UseZGC",
    "-XX:ZAllocationSpikeTolerance=5",
    "-XX:+ZGenerational",
    "-XX:+UseG1GC",
    "-XX:SoftMaxHeapSize=192m",
    "-XX:MinHeapFreeRatio=10",
    "-XX:MaxHeapFreeRatio=30",
    "-XX:G1PeriodicGCInterval=60000",
    "-XX:+UseStringDeduplication",
    "-XX:+UseSerialGC",
)

private val enableCompactHeaders: Boolean = !usingOpenJ9 && (
    ((rootProject.findProperty("cp.compactHeaders") ?: findProperty("cp.compactHeaders")) as String?) == "true" ||
        isJdk25OrNewer
    )
private val compactHeadersArgs: List<String> = if (enableCompactHeaders) {
    if (isJdk25OrNewer) listOf("-XX:+UseCompactObjectHeaders")
    else listOf("-XX:+UnlockExperimentalVMOptions", "-XX:+UseCompactObjectHeaders")
} else {
    emptyList()
}

private val openJ9GcJvmArgs: List<String> = listOf(
    "-Xgcpolicy:gencon",
    "-Xgc:concurrentScavenge",
    "-Xtune:virtualized",
    "-Xsoftmx:192m",
    "-Xmn32m",
)
private val previewJvmArgs: List<String> = if (isJdk25OrNewer && !usingOpenJ9) listOf("--enable-preview") else emptyList()

private val desktopCommonJvmArgs = (listOf(
    "--enable-native-access=ALL-UNNAMED",
    "-Xms64m",
    "-Xmx256m",
    "-Xss512k",
    "-Dcp.player.versionName=$appVersionName",
    "-Dcp.player.versionCode=$appVersionCode",
    "-Dcp.player.releaseChannel=$appReleaseChannel",
    "-Dcp.player.gitSha=$gitSha",
) + previewJvmArgs + (if (usingOpenJ9) openJ9GcJvmArgs else gcJvmArgs) + compactHeadersArgs).distinct()

private val desktopRunHeapArgs = listOf("-Xms64m", "-Xmx256m")

extra["cpHostJbrPlatform"] = hostJbrPlatform
extra["cpResolvedJbrHome"] = resolvedJbrHome
extra["cpResolvedOpenJ9Home"] = resolvedOpenJ9Home
extra["cpActiveRuntimeHome"] = activeRuntimeHome
extra["cpUsingOpenJ9"] = usingOpenJ9
extra["cpUsingOpenJ9Run"] = usingOpenJ9Run
extra["cpIsJdk25OrNewer"] = isJdk25OrNewer
extra["cpChosenGc"] = chosenGc
extra["cpEnableCompactHeaders"] = enableCompactHeaders
extra["cpDesktopCommonJvmArgs"] = desktopCommonJvmArgs
extra["cpGcSelectionFlags"] = gcSelectionFlags
extra["cpOpenJ9GcJvmArgs"] = openJ9GcJvmArgs
extra["cpDesktopRunHeapArgs"] = desktopRunHeapArgs
extra["cpGcJvmArgs"] = gcJvmArgs
extra["cpSerialGcJvmArgs"] = gcJvmArgsFor("serial")
