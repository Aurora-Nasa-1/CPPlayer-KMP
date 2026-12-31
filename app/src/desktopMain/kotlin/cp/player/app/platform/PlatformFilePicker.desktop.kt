package cp.player.app.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * 桌面端文件与目录选择器。
 *
 * 全部走 [DesktopFileDialog]：Windows 用 Win32 COM `IFileDialog`（Windows 10/11
 * 现代资源管理器界面，选目录用 `FOS_PICKFOLDERS`），其它平台用系统原生选择器命令。
 *
 * ⚠️ 这里**刻意不引用任何 `java.awt` / `javax.swing` 类型**。历史上的实现用
 * AWT `FileDialog` + JBR 反射桥，JBR 不可用时回落到 Swing `JFileChooser`；
 * 后者在 GraalVM 原生镜像里会连崩两次（`ShellFolder.<clinit>` 反射加载
 * `Win32ShellFolderManager2` 失败、`UIManager` 拿不到 `WindowsFileChooserUI`）。
 * 而且 AWT `FileDialog` 弹的是 Win95 风格旧对话框，本来就不满足现代体验。
 * 详见 `app/graalvm/README.md`。
 */

@Composable
actual fun rememberZipPicker(onPicked: (zipPath: String?) -> Unit): () -> Unit =
    remember(onPicked) {
        {
            onPicked(DesktopFileDialog.openZip("选择音源模块 (.zip)"))
        }
    }

@Composable
actual fun rememberZipSaver(fileName: String, onWriteTo: (destPath: String?) -> Boolean): () -> Unit {
    val scope = rememberCoroutineScope()
    return remember(fileName, onWriteTo) {
        {
            val picked = DesktopFileDialog.saveZip("导出音源模块 (.zip)", fileName)
            // 系统保存框不保证补扩展名，缺 .zip 时补上。
            val chosen = picked?.let { if (it.lowercase().endsWith(".zip")) it else "$it.zip" }
            if (chosen != null) {
                // 写 zip 不阻塞 UI 线程；结果经 model 的 message StateFlow 反馈。
                scope.launch(Dispatchers.IO) { onWriteTo(chosen) }
            } else {
                onWriteTo(null)
            }
        }
    }
}

actual fun sendPlatformToast(message: String): Unit = Unit

@Composable
actual fun rememberDirectoryPicker(onPicked: (dirPath: String?) -> Unit): () -> Unit =
    remember(onPicked) {
        {
            onPicked(DesktopFileDialog.pickDirectory("选择目录"))
        }
    }

@Composable
actual fun rememberImagePicker(onPicked: (imagePath: String?) -> Unit): () -> Unit =
    remember(onPicked) {
        {
            onPicked(DesktopFileDialog.openImage("选择背景图片"))
        }
    }

@Composable
actual fun rememberAudioIrPicker(onPicked: (irPath: String?) -> Unit): () -> Unit =
    remember(onPicked) {
        {
            onPicked(DesktopFileDialog.openAudioIr("选择脉冲响应文件"))
        }
    }

@Composable
actual fun rememberTextFilePicker(onLoaded: (content: String?) -> Unit): () -> Unit {
    val scope = rememberCoroutineScope()
    return remember(onLoaded) {
        {
            val picked = DesktopFileDialog.openTextFile("导入听歌记录")
            if (picked == null) {
                onLoaded(null)
            } else {
                scope.launch(Dispatchers.IO) {
                    val content = cp.player.core.util.PlatformSupport.readTextFile(picked)
                    kotlinx.coroutines.withContext(Dispatchers.Main) {
                        onLoaded(content)
                    }
                }
            }
        }
    }
}

@Composable
actual fun rememberTextFileSaver(
    fileName: String,
    provideContent: () -> String,
    onFinished: (saved: Boolean) -> Unit,
): () -> Unit {
    val scope = rememberCoroutineScope()
    return remember(fileName, provideContent, onFinished) {
        {
            val picked = DesktopFileDialog.saveTextFile("导出听歌记录", fileName)
            if (picked == null) {
                onFinished(false)
            } else {
                val chosen = if (picked.lowercase().endsWith(".jsonl") || picked.lowercase().endsWith(".json")) {
                    picked
                } else {
                    "$picked.jsonl"
                }
                scope.launch(Dispatchers.IO) {
                    val ok = cp.player.core.util.PlatformSupport.writeTextFile(chosen, provideContent())
                    kotlinx.coroutines.withContext(Dispatchers.Main) {
                        onFinished(ok)
                    }
                }
            }
        }
    }
}

@Composable
actual fun rememberLyricFilePicker(onLoaded: (content: String?) -> Unit): () -> Unit {
    val scope = rememberCoroutineScope()
    return remember(onLoaded) {
        {
            val picked = DesktopFileDialog.openLyricFile("导入歌词文件")
            if (picked == null) {
                onLoaded(null)
            } else {
                scope.launch(Dispatchers.IO) {
                    val content = cp.player.core.util.PlatformSupport.readTextFile(picked)
                    kotlinx.coroutines.withContext(Dispatchers.Main) {
                        onLoaded(content)
                    }
                }
            }
        }
    }
}

@Composable
actual fun rememberLyricFileSaver(
    fileName: String,
    extension: String,
    provideContent: () -> String,
    onFinished: (saved: Boolean) -> Unit,
): () -> Unit {
    val scope = rememberCoroutineScope()
    return remember(fileName, extension, provideContent, onFinished) {
        {
            val safeExt = extension.removePrefix(".").ifBlank { "lrc" }
            val picked = DesktopFileDialog.saveLyricFile("导出歌词文件", fileName, safeExt)
            if (picked == null) {
                onFinished(false)
            } else {
                val chosen = if (picked.lowercase().endsWith(".$safeExt")) picked else "$picked.$safeExt"
                scope.launch(Dispatchers.IO) {
                    val ok = cp.player.core.util.PlatformSupport.writeTextFile(chosen, provideContent())
                    kotlinx.coroutines.withContext(Dispatchers.Main) {
                        onFinished(ok)
                    }
                }
            }
        }
    }
}

actual fun deleteManagedCustomBackgroundFile(path: String?) = Unit
