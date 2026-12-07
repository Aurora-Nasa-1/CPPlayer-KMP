package cp.player.app.platform

/**
 * 分享文本（如歌单链接）。
 * Android 端唤起系统分享面板；Desktop 端复制到剪贴板并提示。
 *
 * @param text 要分享的文本内容
 */
expect fun shareText(text: String)

/**
 * [shareImage] 的结果。
 *
 * 分享渠道因平台而异：Android 端拉起系统分享面板，桌面端将图片写入系统剪贴板。
 */
sealed interface ImageShareResult {
    /** 已完成分享动作；[copiedToClipboard] 为 true 表示已写入系统剪贴板。 */
    data class Shared(val copiedToClipboard: Boolean) : ImageShareResult

    /** 当前平台不支持或已取消。 */
    data object Unsupported : ImageShareResult

    /** 写入或拉起系统分享失败。 */
    data object Failed : ImageShareResult
}

/**
 * 分享图片（如词境海报 PNG）。
 *
 * - Android：写入缓存并通过 FileProvider 调起系统 `ACTION_SEND` 分享面板；
 * - Desktop：将图片写入系统剪贴板（Windows 同时写 `CF_DIB` 与 `PNG`），可直接粘贴分享；
 * - Wasm：当前返回 [ImageShareResult.Unsupported]。
 *
 * @param imageBytes 图片原始字节（PNG / JPEG）
 * @param fileName 建议文件名（不含扩展名）
 * @param extension 扩展名（不含点，默认 "png"）
 * @param shareText 可选随图附带的分享文案
 * @param chooserTitle 系统分享面板标题（仅 Android）
 */
expect fun shareImage(
    imageBytes: ByteArray,
    fileName: String,
    extension: String = "png",
    shareText: String? = null,
    chooserTitle: String? = null,
): ImageShareResult
