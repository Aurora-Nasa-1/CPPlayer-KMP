package cp.player.core.util

/**
 * 读取本地媒体文件或平台内容 URI（如 Android SAF `content://`）的字节内容。
 *
 * 用于多模态 AI 音频分析等场景。若文件不存在、超出 [maxBytes] 上限或平台不支持，
 * 返回 `null` 而非抛出异常。
 */
expect fun readLocalMediaBytes(
    context: PlatformContext,
    pathOrUri: String,
    maxBytes: Int,
): ByteArray?
