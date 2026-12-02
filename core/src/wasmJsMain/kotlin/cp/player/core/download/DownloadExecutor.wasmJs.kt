package cp.player.core.download

private class NoopDownloadExecutor : DownloadExecutor {
    override suspend fun download(
        url: String,
        headers: Map<String, String>,
        targetPartPath: String,
        resumeBytes: Long,
        onProgress: suspend (sessionWrittenBytes: Long, totalBytes: Long?) -> Unit,
    ): Long = throw UnsupportedOperationException("Web/Wasm 端暂不支持本地文件下载器")
}

actual fun defaultDownloadExecutor(): DownloadExecutor = NoopDownloadExecutor()
