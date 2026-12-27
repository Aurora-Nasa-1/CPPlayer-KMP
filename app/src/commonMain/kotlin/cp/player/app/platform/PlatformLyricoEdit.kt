package cp.player.app.platform

/**
 * Lyrico 外部标签编辑器接入契约（https://replica0110.github.io/Lyrico/guide/external-edit.html）。
 */
const val LYRICO_PACKAGE_RELEASE = "com.lonx.lyrico"
const val LYRICO_PACKAGE_DEBUG = "com.lonx.lyrico.debug"
const val LYRICO_ACTION_EDIT_TAG = "com.lonx.lyrico.action.EDIT_TAG"
const val LYRICO_RELEASE_URL = "https://github.com/Replica0110/Lyrico/releases"
const val LYRICO_EXTERNAL_EDIT_GUIDE_URL = "https://replica0110.github.io/Lyrico/guide/external-edit.html"

/** 调起 Lyrico 外部编辑器的结果。 */
enum class LyricoLaunchResult {
    LAUNCHED,
    NOT_INSTALLED,
    URI_UNAVAILABLE,
    FAILED,
    UNSUPPORTED_PLATFORM,
}

/** Lyrico 外部编辑回调数据（`success == true` 时对应 Activity.RESULT_OK）。 */
data class LyricoEditResult(
    val success: Boolean,
    val targetPath: String?,
    val returnedUri: String?,
)

/** 是否已安装 Lyrico（Release 或 Debug；Desktop 恒 false）。 */
expect fun isLyricoInstalled(): Boolean

/** 获取已安装的 Lyrico 包名（优先正式版，其次 Debug；未安装或非 Android 返回 null）。 */
expect fun installedLyricoPackage(): String?

/**
 * 调起 Lyrico 外部单曲编辑页。
 *
 * @param pathOrUri 目标音频绝对路径或 `content://` URI（须指向本地或已下载音频文件）。
 */
expect fun launchLyricoExternalEdit(pathOrUri: String): LyricoLaunchResult

/** 注册 Lyrico 外部编辑完成回调（由 UI/App 层在收到 RESULT_OK 后刷新标签、歌词、封面）。 */
expect fun setOnLyricoEditResult(callback: ((LyricoEditResult) -> Unit)?)

/**
 * 将歌词文本写入音频文件同目录同名 `.lrc` 边车文件。
 *
 * 仅对可写本地文件路径生效（`content://` 与在线路径返回 false）。
 */
expect fun writeSidecarLyricsFile(audioPath: String, lyricsContent: String): Boolean
