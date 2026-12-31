package cp.player.app.platform

import androidx.compose.runtime.Composable

/**
 * 平台 zip 模块选择器。
 * 返回一个触发选择文件的函数；选择完成后回调 [onPicked] 给出 zip 文件绝对路径（取消时为 null）。
 */
@Composable
expect fun rememberZipPicker(onPicked: (zipPath: String?) -> Unit): () -> Unit

/**
 * 平台 zip 模块保存选择器（音源导出用）。
 *
 * 触发系统「保存文件」对话框；用户选定目标后回调 [onWriteTo]，参数是**可写的目标路径**：
 * - Desktop：用户选择的 zip 绝对路径，直接写入（回调可能被切到 IO 线程执行，写入不阻塞 UI）。
 * - Android：cache 下的临时文件路径 —— 回调**同步**把 zip 写进该路径（此调用已在 IO 线程上），
 *   返回 true 表示写入成功，平台层随后把它拷贝到用户通过 SAF 选定的目标并删除临时文件；
 *   返回 false / 抛异常都视为导出失败。
 * 用户取消时回调参数为 null（返回值被忽略）。
 */
@Composable
expect fun rememberZipSaver(fileName: String, onWriteTo: (destPath: String?) -> Boolean): () -> Unit

/**
 * 平台目录选择器。
 *
 * 返回一个触发选择目录的函数；选择完成后回调 [onPicked]：
 * - Desktop：目录绝对路径
 * - Android：SAF 树 URI 字符串（已 takePersistableUriPermission）
 * 取消时为 null。
 */
@Composable
expect fun rememberDirectoryPicker(onPicked: (dirPath: String?) -> Unit): () -> Unit

/**
 * 平台图片选择器。
 *
 * 返回一个触发选择图片的函数；选择完成后回调 [onPicked] 给出可持久读取的本地路径（取消或失败时为 null）。
 */
@Composable
expect fun rememberImagePicker(onPicked: (imagePath: String?) -> Unit): () -> Unit

/**
 * 平台脉冲响应（IR）音频文件选择器（用于 FFT 卷积）。
 *
 * 返回一个触发选择文件的函数；选择完成后回调 [onPicked] 给出可持久读取的本地绝对路径（取消或失败时为 null）。
 */
@Composable
expect fun rememberAudioIrPicker(onPicked: (irPath: String?) -> Unit): () -> Unit

/** 平台文本/JSONL 文件选择器：读取选定文件内容并回调给 [onLoaded]（取消时传 null）。 */
@Composable
expect fun rememberTextFilePicker(onLoaded: (content: String?) -> Unit): () -> Unit

/** 平台文本/JSONL 保存选择器：弹出保存对话框，写入 [provideContent] 返回的内容并回调 [onFinished]。 */
@Composable
expect fun rememberTextFileSaver(
    fileName: String,
    provideContent: () -> String,
    onFinished: (saved: Boolean) -> Unit,
): () -> Unit

/** 平台歌词文件选择器（支持 .lrc / .ttml / .elrc / .srt / .json / .txt）。 */
@Composable
expect fun rememberLyricFilePicker(onLoaded: (content: String?) -> Unit): () -> Unit

/** 平台歌词文件保存选择器：弹出保存对话框，写入 [provideContent] 返回的内容并回调 [onFinished]。 */
@Composable
expect fun rememberLyricFileSaver(
    fileName: String,
    extension: String,
    provideContent: () -> String,
    onFinished: (saved: Boolean) -> Unit,
): () -> Unit

/**
 * 清理平台托管的旧自定义背景缓存文件（如 Android 拷贝到私有目录的副本）；
 * 桌面端直接使用用户原始路径，不删除用户源文件。
 */
expect fun deleteManagedCustomBackgroundFile(path: String?)

/**
 * 平台 Toast/Snackbar 短提示的能力标记（桌面用窗口标题/状态；Android 用 Toast）。
 * 由各平台 actual 实现具体行为。
 */
expect fun sendPlatformToast(message: String)