package cp.player.app.integrity

import java.io.File
import java.security.MessageDigest

private const val FINGERPRINT_DOMAIN = "cp-player-client-v1\n"

/**
 * 桌面端本地客户端指纹。
 *
 * 算法与云端清单约定：
 * 1. 收集客户端代码文件集合（相对路径 + 文件内容）；
 * 2. 按相对路径字典序排序；
 * 3. 对 `cp-player-client-v1\n` + 每条 `相对路径\n文件sha256\n` 计算整体 SHA-256。
 *
 * 只纳入应用自身的代码/资源文件，不纳入用户数据目录、日志与可变配置。
 */
actual fun computeLocalClientSha256(): String? = runCatching {
    when (val plan = collectFingerprintPlan()) {
        is FingerprintPlan.Rooted -> hashRooted(plan.root, plan.files)
        is FingerprintPlan.Labeled -> hashLabeled(plan.entries)
        null -> null
    }
}.getOrNull()

private sealed interface FingerprintPlan {
    data class Rooted(val root: File, val files: List<File>) : FingerprintPlan
    data class Labeled(val entries: List<Pair<String, File>>) : FingerprintPlan
}

private fun collectFingerprintPlan(): FingerprintPlan? {
    val isNativeImage = !System.getProperty("org.graalvm.nativeimage.imagecode").isNullOrBlank()
    if (isNativeImage) {
        val exe = currentExecutable() ?: return null
        val root = exe.parentFile?.takeIf { it.isDirectory } ?: return null
        val files = regularFilesUnder(root)
        return if (files.isEmpty()) null else FingerprintPlan.Rooted(root, files)
    }

    val classpath = System.getProperty("java.class.path")
        .orEmpty()
        .split(File.pathSeparator)
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .map { File(it) }
        .filter { it.exists() }
        .distinctBy { it.canonicalPath }

    if (classpath.isEmpty()) {
        val exe = currentExecutable() ?: return null
        val root = exe.parentFile?.takeIf { it.isDirectory } ?: return null
        val files = regularFilesUnder(root)
        return if (files.isEmpty()) null else FingerprintPlan.Rooted(root, files)
    }

    // jpackage 打包布局：classpath 全部是同一目录（lib/app）下的 jar 文件。
    // 此时对整个 app 目录做摘要，才能覆盖原生动态库、资源与 .cfg，而不只是 jar。
    val allFiles = classpath.all { it.isFile }
    val parents = classpath.mapNotNull { it.parentFile?.canonicalFile }.distinct()
    if (allFiles && parents.size == 1) {
        val appDir = parents.single()
        val files = regularFilesUnder(appDir)
        if (files.isNotEmpty()) return FingerprintPlan.Rooted(appDir, files)
    }

    // 本地开发/未打包运行：按 classpath 条目逐个摘要（每个文件一个稳定标签）。
    val labeled = mutableListOf<Pair<String, File>>()
    classpath.forEach { entry ->
        if (entry.isFile) {
            labeled += "file:${entry.name}" to entry
        } else if (entry.isDirectory) {
            regularFilesUnder(entry).forEach { child ->
                val rel = child.relativeTo(entry).invariantSeparatorsPath
                labeled += "dir:${entry.name}/$rel" to child
            }
        }
    }
    return if (labeled.isEmpty()) null else FingerprintPlan.Labeled(labeled)
}

private fun regularFilesUnder(root: File): List<File> =
    root.walkTopDown()
        .filter { it.isFile }
        .filterNot { it.name.equals(".DS_Store", ignoreCase = true) }
        .toList()

private fun currentExecutable(): File? =
    ProcessHandle.current().info().command().orElse(null)?.let(::File)?.takeIf { it.isFile }

private fun hashRooted(root: File, files: List<File>): String? {
    val entries = files.map { file ->
        file.relativeTo(root).invariantSeparatorsPath to file
    }.sortedBy { it.first }
    if (entries.isEmpty()) return null
    return hashEntries(entries.map { (label, file) -> label to sha256FileHex(file) })
}

private fun hashLabeled(entries: List<Pair<String, File>>): String? {
    if (entries.isEmpty()) return null
    val hashed = entries.map { (label, file) -> label to sha256FileHex(file) }
        .sortedWith(compareBy({ it.first }, { it.second }))
    return hashEntries(hashed)
}

private fun hashEntries(entries: List<Pair<String, String>>): String {
    val digest = MessageDigest.getInstance("SHA-256")
    digest.update(FINGERPRINT_DOMAIN.toByteArray(Charsets.UTF_8))
    for ((relative, fileHash) in entries) {
        digest.update(relative.toByteArray(Charsets.UTF_8))
        digest.update('\n'.code.toByte())
        digest.update(fileHash.toByteArray(Charsets.UTF_8))
        digest.update('\n'.code.toByte())
    }
    return digest.digest().toHexLower()
}

private fun sha256FileHex(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        while (true) {
            val read = input.read(buffer)
            if (read <= 0) break
            digest.update(buffer, 0, read)
        }
    }
    return digest.digest().toHexLower()
}

private fun ByteArray.toHexLower(): String {
    val chars = CharArray(size * 2)
    val digits = "0123456789abcdef"
    for (i in indices) {
        val v = this[i].toInt() and 0xFF
        chars[i * 2] = digits[v ushr 4]
        chars[i * 2 + 1] = digits[v and 0x0F]
    }
    return chars.concatToString()
}
