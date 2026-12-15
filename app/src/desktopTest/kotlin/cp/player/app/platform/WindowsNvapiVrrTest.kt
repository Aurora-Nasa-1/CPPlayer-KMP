package cp.player.app.platform

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WindowsNvapiVrrTest {

    @Test
    fun `isDevJvmLauncherExe matches java and javaw only`() {
        assertTrue(WindowsNvapiVrr.isDevJvmLauncherExe(null))
        assertTrue(WindowsNvapiVrr.isDevJvmLauncherExe(""))
        assertTrue(WindowsNvapiVrr.isDevJvmLauncherExe("""E:\java\bin\java.exe"""))
        assertTrue(WindowsNvapiVrr.isDevJvmLauncherExe("""E:\project\CPPlayer-KMP\.openj9\windows-x64\bin\javaw.exe"""))
        assertTrue(WindowsNvapiVrr.isDevJvmLauncherExe("/usr/lib/jvm/java/bin/java"))

        assertFalse(WindowsNvapiVrr.isDevJvmLauncherExe("""C:\Users\VOS-User\AppData\Local\CPPlayer\current\CPPlayer.exe"""))
        assertFalse(WindowsNvapiVrr.isDevJvmLauncherExe("""E:\project\CPPlayer-KMP\app\build\compose\binaries\main\app\CPPlayer\CPPlayer.exe"""))
    }

    @Test
    fun `velopackStubExePath resolves sibling launcher when running under current directory`() {
        val root = Files.createTempDirectory("cpplayer-velopack-test")
        try {
            val currentDir = Files.createDirectories(root.resolve("current"))
            val appExe = Files.createFile(currentDir.resolve("CPPlayer.exe")).toFile()
            val stubExe = Files.createFile(root.resolve("CPPlayer.exe")).toFile()

            assertEquals(stubExe.absolutePath, WindowsNvapiVrr.velopackStubExePath(appExe.absolutePath))

            // 非 current 目录不返回上层同名文件
            val otherDir = Files.createDirectories(root.resolve("other"))
            val otherExe = Files.createFile(otherDir.resolve("CPPlayer.exe")).toFile()
            assertNull(WindowsNvapiVrr.velopackStubExePath(otherExe.absolutePath))

            // 上层启动器不存在时返回 null
            assertTrue(stubExe.delete())
            assertNull(WindowsNvapiVrr.velopackStubExePath(appExe.absolutePath))
        } finally {
            root.toFile().deleteRecursively()
        }
    }
}
