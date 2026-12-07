package cp.player.core.pluginrepo

import cp.player.core.lyricsplugin.PluginManifest
import cp.player.core.provider.MAX_PROVIDER_ICON_BYTES
import cp.player.core.provider.MAX_PROVIDER_SVG_ICON_BYTES
import cp.player.core.provider.ModuleManifest
import cp.player.core.provider.isSafeProviderSvgText
import cp.player.core.util.PlatformContext
import cp.player.core.util.PlatformInfo
import cp.player.core.util.PlatformSupport
import cp.player.core.util.VirtualThreadDispatcher
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.header
import io.ktor.client.request.prepareGet
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.HttpHeaders
import io.ktor.utils.io.readAvailable
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.net.URI
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.zip.ZipFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

class JvmPluginRepositoryIO(private val root: File) : PluginRepositoryIO {
    private val client = HttpClient(OkHttp) {
        followRedirects = false
        engine {
            config {
                followRedirects(false)
                followSslRedirects(false)
                connectTimeout(10, TimeUnit.SECONDS)
                readTimeout(30, TimeUnit.SECONDS)
            }
        }
        install(HttpTimeout) {
            connectTimeoutMillis = 10_000
            socketTimeoutMillis = 30_000
            requestTimeoutMillis = 15 * 60_000
        }
    }

    override suspend fun fetchCatalog(url: String): String = withContext(VirtualThreadDispatcher.dispatcher) {
        val output = ByteArrayOutputStream()
        readResponse(url, PluginRepositoryService.MAX_CATALOG_BYTES.toLong(), output)
        Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(output.toByteArray())).toString()
    }

    override suspend fun cachedCatalog(url: String): String? = withContext(VirtualThreadDispatcher.dispatcher) {
        val file = cacheFile(url)
        if (!file.isFile || file.length() > PluginRepositoryService.MAX_CATALOG_BYTES) null
        else runCatching { file.readText(Charsets.UTF_8) }.getOrNull()
    }

    override suspend fun cacheCatalog(url: String, text: String): Unit = withContext(VirtualThreadDispatcher.dispatcher) {
        val file = cacheFile(url)
        requireNotNull(file.parentFile).mkdirs()
        val temporary = File(file.parentFile, "${file.name}.${UUID.randomUUID()}.tmp")
        try {
            temporary.writeText(text, Charsets.UTF_8)
            Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            temporary.delete()
        }
    }

    private fun cacheFile(url: String) = File(root, "catalogs/${sha256(url.toByteArray())}.json")

    override suspend fun preparePackage(
        plugin: RepositoryPlugin,
        artifact: PluginArtifact,
        onProgress: (PluginInstallPhase, Long) -> Unit,
    ): String = preparePackageWithTotal(plugin, artifact) { phase, downloaded, _ ->
        onProgress(phase, downloaded)
    }

    override suspend fun preparePackageWithTotal(
        plugin: RepositoryPlugin,
        artifact: PluginArtifact,
        onProgress: (PluginInstallPhase, Long, Long?) -> Unit,
    ): String = withContext(VirtualThreadDispatcher.dispatcher) {
        val directory = File(root, "downloads").apply { mkdirs() }
        val file = File(directory, "${UUID.randomUUID()}.zip")
        try {
            var lastProgress = 0L
            file.outputStream().buffered().use { output ->
                readResponse(artifact.url, PluginRepositoryService.MAX_PACKAGE_BYTES, output) { bytes, contentLength ->
                    val effectiveTotal = contentLength?.takeIf { it > 0 } ?: artifact.bytes
                    val now = System.nanoTime()
                    if (now - lastProgress >= 100_000_000 || (effectiveTotal != null && bytes >= effectiveTotal)) {
                        lastProgress = now
                        onProgress(PluginInstallPhase.DOWNLOADING, bytes, effectiveTotal)
                    }
                }
            }
            onProgress(PluginInstallPhase.VERIFYING, file.length(), file.length())
            val context = currentCoroutineContext()
            verifyRepositoryPackage(file, plugin, artifact) { context.ensureActive() }
            file.absolutePath
        } catch (error: Throwable) {
            file.delete()
            throw error
        }
    }

    private suspend fun readResponse(
        initialUrl: String,
        limit: Long,
        output: OutputStream,
        onProgress: (Long, Long?) -> Unit = { _, _ -> },
    ) {
        var url = requireRepositoryHttpsUrl(initialUrl)
        repeat(6) { redirectCount ->
            currentCoroutineContext().ensureActive()
            val redirect = client.prepareGet(url) {
                header(HttpHeaders.UserAgent, "CPPlayer-PluginRepository/1")
                header(HttpHeaders.Accept, "application/json, application/zip, application/octet-stream")
                header(HttpHeaders.AcceptEncoding, "identity")
            }.execute { response ->
                if (response.status.value in setOf(301, 302, 303, 307, 308)) {
                    require(redirectCount < 5) { "Too many download redirects" }
                    val location = response.headers[HttpHeaders.Location] ?: error("Redirect has no destination")
                    requireRepositoryHttpsUrl(URI(url).resolve(location).toString())
                } else {
                    require(response.status.value == 200) { "HTTP ${response.status.value}" }
                    val length = response.headers[HttpHeaders.ContentLength]?.toLongOrNull()
                    require(length == null || length in 0..limit) { "Response exceeds the allowed size" }
                    val channel = response.bodyAsChannel()
                    val buffer = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val count = channel.readAvailable(buffer)
                        if (count < 0) break
                        total += count
                        require(total <= limit) { "Response exceeds the allowed size" }
                        output.write(buffer, 0, count)
                        onProgress(total, length)
                    }
                    null
                }
            }
            if (redirect == null) return
            url = redirect
        }
        error("Too many download redirects")
    }

    override suspend fun discardPackage(path: String) {
        withContext(VirtualThreadDispatcher.dispatcher) {
            val file = File(path).canonicalFile
            val downloads = File(root, "downloads").canonicalFile
            require(file.parentFile == downloads) { "Refusing to remove a non-download file" }
            file.delete()
        }
    }

    override fun close() = client.close()
}

/** Validate the complete archive before any existing plugin is touched or any entry is executed. */
internal fun verifyRepositoryPackage(
    file: File,
    plugin: RepositoryPlugin,
    artifact: PluginArtifact,
    checkCancellation: () -> Unit = {},
) {
    require(file.length() in 1..PluginRepositoryService.MAX_PACKAGE_BYTES) { "Package exceeds the allowed size" }
    artifact.sha256?.let { expected ->
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                checkCancellation()
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        require(digest.digest().toHex() == expected) { "Package SHA-256 does not match the catalog" }
    }
    val lyrics = plugin.kind == RepositoryPluginKind.LYRICS
    val maxEntries = if (lyrics) 512 else 4096
    val maxEntryBytes = if (lyrics) 16L * 1024 * 1024 else PluginRepositoryService.MAX_PACKAGE_BYTES
    val maxTotalBytes = if (lyrics) 64L * 1024 * 1024 else 512L * 1024 * 1024
    val names = mutableSetOf<String>()
    var total = 0L
    var manifestText: String? = null
    ZipFile(file).use { zip ->
        val entries = zip.entries().asSequence().toList()
        require(entries.size <= maxEntries) { "Too many archive entries" }
        for (entry in entries) {
            checkCancellation()
            val name = entry.name
            requireSafePluginPath(name.trimEnd('/'))
            require(names.add(name.trimEnd('/').lowercase())) { "Duplicate archive path" }
            if (entry.isDirectory) continue
            require(name == "manifest.json" || !name.endsWith("/manifest.json", ignoreCase = true)) {
                "Repository packages must contain exactly one root manifest"
            }
            var written = 0L
            val manifest = if (name == "manifest.json") ByteArrayOutputStream() else null
            zip.getInputStream(entry).buffered().use { input ->
                val buffer = ByteArray(16 * 1024)
                while (true) {
                    checkCancellation()
                    val count = input.read(buffer)
                    if (count < 0) break
                    written += count
                    total += count
                    require(written <= maxEntryBytes && total <= maxTotalBytes) { "Archive expands beyond its size limit" }
                    if (manifest != null) {
                        require(written <= 256 * 1024) { "Manifest is too large" }
                        manifest.write(buffer, 0, count)
                    }
                }
            }
            manifest?.let { manifestText = it.toString(Charsets.UTF_8.name()) }
        }
        val text = manifestText ?: error("Package has no root manifest.json")
        val json = Json { ignoreUnknownKeys = true }
        if (lyrics) {
            val manifest = json.decodeFromString<PluginManifest>(text)
            require(manifest.id == plugin.id && manifest.versionName == plugin.version &&
                manifest.versionCode == plugin.versionCode
            ) { "Lyrics package identity/version does not match the catalog" }
            require(manifest.apiVersion == plugin.apiVersion && manifest.minHostApiVersion == plugin.minHostApiVersion) {
                "Lyrics package API does not match the catalog"
            }
            requireSafePluginPath(manifest.entry)
            require(zip.getEntry(manifest.entry)?.isDirectory == false) { "Lyrics entry script is missing" }
            manifest.includeDirs.forEach(::requireSafePluginPath)
        } else {
            val manifest = json.decodeFromString<ModuleManifest>(text)
            require(manifest.id == plugin.id && manifest.version == plugin.version && manifest.type == artifact.runtime) {
                "Provider package identity/version/runtime does not match the catalog"
            }
            require(manifest.resolvedApiVersion == plugin.apiVersion &&
                manifest.resolvedMinHostApiVersion == plugin.minHostApiVersion
            ) { "Provider package API does not match the catalog" }
            require(manifest.minAppVersion == plugin.minAppVersion) {
                "Provider package minimum CPPlayer version does not match the catalog"
            }
            manifest.minAppVersion?.let {
                require(PluginVersion.isValid(it)) { "Invalid minimum CPPlayer version: $it" }
            }
            require(manifest.isLoadable) { manifest.loadabilityError.orEmpty() }
            requireSafePluginPath(manifest.entryPoint)
            val entry = zip.getEntry(manifest.entryPoint)
            require(entry != null && !entry.isDirectory && entry.size in 0..manifest.maxEntryPointBytes) {
                "SDK entryPoint is missing or exceeds ${manifest.maxEntryPointBytes} bytes"
            }
            manifest.resolvedIcon?.let { iconRef ->
                if (!iconRef.startsWith("https://", ignoreCase = true)) {
                    requireSafePluginPath(iconRef)
                    val iconEntry = zip.getEntry(iconRef)
                    val isSvg = iconRef.endsWith(".svg", ignoreCase = true)
                    val maxIconBytes = if (isSvg) MAX_PROVIDER_SVG_ICON_BYTES else MAX_PROVIDER_ICON_BYTES
                    require(
                        iconEntry != null &&
                            !iconEntry.isDirectory &&
                            iconEntry.size in 1..maxIconBytes,
                    ) {
                        "Provider icon is missing or exceeds $maxIconBytes bytes"
                    }
                    if (isSvg) {
                        val svgBytes = zip.getInputStream(iconEntry).buffered().use { it.readBytes() }
                        require(svgBytes.size in 1..MAX_PROVIDER_SVG_ICON_BYTES) {
                            "Provider SVG icon exceeds $MAX_PROVIDER_SVG_ICON_BYTES bytes"
                        }
                        val svgText = runCatching {
                            svgBytes.decodeToString(throwOnInvalidSequence = true)
                        }.getOrElse {
                            throw IllegalArgumentException("Provider SVG icon must be strict UTF-8", it)
                        }
                        require(isSafeProviderSvgText(svgText)) {
                            "Provider SVG icon must be a safe, self-contained SVG without scripts or external links"
                        }
                    }
                }
            }
        }
    }
}

private fun requireSafePluginPath(path: String) {
    val reserved = setOf("con", "prn", "aux", "nul") + (1..9).flatMap { listOf("com$it", "lpt$it") }
    require(path.isNotEmpty() && path.length <= 512 && !path.startsWith('/') && '\\' !in path && ':' !in path) {
        "Unsafe archive path"
    }
    require(path.split('/').all {
        it.isNotEmpty() && it != "." && it != ".." && !it.endsWith('.') && !it.endsWith(' ') &&
            it.substringBefore('.').lowercase() !in reserved && it.none { c -> c.code < 32 }
    }) { "Unsafe archive path" }
}

private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
private fun sha256(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).toHex()

actual fun createPluginRepositoryIO(context: PlatformContext): PluginRepositoryIO =
    JvmPluginRepositoryIO(File(PlatformSupport.dataDir(context), "plugin-repository"))

actual fun currentPluginTarget(): PluginTarget {
    val os = System.getProperty("os.name", "").orEmpty().lowercase()
    val arch = if (PlatformInfo.isAndroid) PlatformInfo.supportedAbis.firstOrNull().orEmpty().lowercase()
        else System.getProperty("os.arch", "").orEmpty().lowercase()
    val nativeImage = System.getProperty("org.graalvm.nativeimage.imagecode") != null
    val exports = when {
        PlatformInfo.isAndroid -> setOf("jni")
        nativeImage -> setOf("c-abi-v1")
        else -> setOf("jni", "c-abi-v1")
    }
    return PluginTarget(
        platform = when {
            PlatformInfo.isAndroid -> "android"
            os.contains("win") -> "windows"
            os.contains("mac") -> "macos"
            else -> "linux"
        },
        arch = when (arch) {
            "amd64", "x86_64", "x64" -> "x64"
            "aarch64", "arm64", "arm64-v8a" -> "arm64"
            "arm", "armv7l", "armeabi-v7a" -> "armv7"
            else -> arch
        },
        runtimes = buildSet {
            add("js")
            add("script")
            add("rhino-js")
            if (exports.isNotEmpty()) add("native")
        },
        nativeExports = exports,
        features = buildSet {
            if (PlatformInfo.isAndroid) add("drm.widevine")
        },
        installable = true,
    )
}
