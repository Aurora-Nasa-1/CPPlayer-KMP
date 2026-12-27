package cp.player.core.playback

import cp.player.core.util.SettingsStorage
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DesktopFlickEngineTest {

    private class FakeStorage(private val map: MutableMap<String, String> = mutableMapOf()) : SettingsStorage {
        override fun getString(key: String, default: String?): String? = map[key] ?: default
        override fun putString(key: String, value: String?) {
            if (value != null) map[key] = value else map.remove(key)
        }
        override fun contains(key: String): Boolean = map.containsKey(key)
        override fun remove(key: String) { map.remove(key) }
        override fun clear() { map.clear() }
    }

    private val storage = FakeStorage()

    private fun requestedEngine(isVip: Boolean, isBluetooth: Boolean = false) =
        DesktopEngineManager.requestedWindowsEngine(storage, isVip, isBluetooth)

    @Test
    fun `DesktopEngineManager detects flick player engine availability`() {
        val candidates = desktopFlickLibraryCandidates("rust_lib_flick_player.dll")
        assertTrue(candidates.any { it.isFile && it.parentFile.name == "native" && it.parentFile.parentFile.name == "app" })
        if (DesktopHiResEngine.isWindowsHost) {
            assertTrue(DesktopEngineManager.isHiResEngineSupported, "Windows 应能加载工作区的 FlickEngine DLL")
        }
    }

    @Test
    fun `DesktopPlayerEngineType defaults to FLICK_STANDARD when not VIP`() {
        storage.putString(PlaybackSessionSettings.KEY_AUDIO_ENGINE, PlaybackSessionSettings.ENGINE_STANDARD)
        assertEquals(DesktopPlayerEngineType.FLICK_STANDARD, requestedEngine(isVip = false))
    }

    @Test
    fun `exclusive is never implied by the engine key alone`() {
        // 老用户的历史键位（选过「发烧内核」）：独占开关没写过 ⇒ 必须仍是共享。
        storage.putString(PlaybackSessionSettings.KEY_AUDIO_ENGINE, PlaybackSessionSettings.ENGINE_FLICK_HIRES)
        assertEquals(DesktopPlayerEngineType.FLICK_STANDARD, requestedEngine(isVip = true))
    }

    @Test
    fun `VIP with explicit switch requests exclusive`() {
        storage.putString(PlaybackSessionSettings.KEY_WASAPI_EXCLUSIVE, "true")
        assertEquals(DesktopPlayerEngineType.FLICK_EXCLUSIVE, requestedEngine(isVip = true))
    }

    @Test
    fun `non-VIP cannot get exclusive even with the switch on`() {
        storage.putString(PlaybackSessionSettings.KEY_WASAPI_EXCLUSIVE, "true")
        assertEquals(DesktopPlayerEngineType.FLICK_STANDARD, requestedEngine(isVip = false))
    }

    @Test
    fun `Bluetooth respects the option to avoid exclusive output`() {
        storage.putString(PlaybackSessionSettings.KEY_WASAPI_EXCLUSIVE, "true")
        assertEquals(DesktopPlayerEngineType.FLICK_STANDARD, requestedEngine(isVip = true, isBluetooth = true))
        storage.putString(AudioOutputSettings.KEY_BT_AVOID_EXCLUSIVE, "false")
        assertEquals(DesktopPlayerEngineType.FLICK_EXCLUSIVE, requestedEngine(isVip = true, isBluetooth = true))
    }

    @Test
    fun `wasapi exclusive preference defaults to off`() {
        assertFalse(
            PlaybackSessionSettings.wasapiExclusive(storage),
            "缺失键时必须回落为「关」—— 这是「禁止默认独占」的最后一道闸",
        )
        storage.putString(PlaybackSessionSettings.KEY_WASAPI_EXCLUSIVE, "true")
        assertTrue(PlaybackSessionSettings.wasapiExclusive(storage))
        storage.putString(PlaybackSessionSettings.KEY_WASAPI_EXCLUSIVE, "not-a-bool")
        assertFalse(PlaybackSessionSettings.wasapiExclusive(storage))
    }

    @Test
    fun `only a successful native exclusive request can activate exclusive mode`() {
        val requests = mutableListOf<Boolean>()
        val env = mutableListOf<Pair<String, String>>()
        fun applyMode(exclusive: Boolean, success: Boolean) = applyWasapiMode(
            exclusive,
            setNativeMode = {
                requests.add(it)
                success
            },
            setProcessEnv = { key, value -> env.add(key to value) },
        )

        val enabled = applyMode(exclusive = true, success = true)
        assertTrue(enabled.applied && enabled.active)
        assertTrue(env.isEmpty())
        val disabled = applyMode(exclusive = false, success = true)
        assertTrue(disabled.applied && !disabled.active)
        val failed = applyMode(exclusive = true, success = false)
        assertFalse(failed.applied)
        assertFalse(failed.active)
        assertEquals(listOf(true, false, true), requests)
        assertEquals(List(2) { "CP_WASAPI_EXCLUSIVE" to "0" }, env)
    }

    // ---------------------------------------------------------------- 独占缺省回归
    //
    // 真实事故：设置页明明是「共享」，冷启动照样
    // `SUCCESS: Initialized in EXCLUSIVE (Bit-Perfect) hardware mode!`（其它应用全静音）。
    // 三层各有各的「默认值」，漏一处就回到独占 —— 这里钉源码：
    // ① setExclusiveMode 必须无条件把开关下发到 Rust（`std::env::set_var` 是可靠通道）；
    // ② setProcessEnv 的 FFM 兜底不许用 `invokeExact`（调用点返回类型 Object ≠ handle 的 int
    //    ⇒ WrongMethodTypeException 被静默吞掉，环境变量从未写成）；
    // ③ 冷启动必须先请求共享，缺少 JNI 导出时仍要显式写入共享模式。

    private fun findSource(relative: String): File? {
        for (dir in generateSequence(File("").absoluteFile) { it.parentFile }) {
            File(dir, relative).takeIf { it.isFile }?.let { return it }
            File(dir, "core/$relative").takeIf { it.isFile }?.let { return it }
        }
        return null
    }

    private fun readSource(relative: String): String =
        checkNotNull(findSource(relative)) { "找不到 $relative" }.readText()

    private fun functionBody(source: String, signature: String): String =
        source.substringAfter(signature).substringBefore("\n    }")

    @Test
    fun `setExclusiveMode 必须无条件下发 JNI 不许被 isInitialized 挡住`() {
        val src = readSource("src/desktopMain/kotlin/cp/player/core/playback/DesktopHiResEngine.kt")
        val body = functionBody(src, "fun setExclusiveMode(enabled: Boolean): Boolean {")
        assertTrue(body.contains("VipLicenseManager.signedToken()"))
        assertTrue(body.contains("val authorized = runCatching { nativeSetVipLicenseV2(token) }.getOrDefault(false)"))
        assertTrue(body.contains("val exclusive = enabled && authorized"))
        assertTrue(body.contains("applyWasapiMode(exclusive, ::nativeSetExclusiveMode, ::setProcessEnv)"))
        assertTrue(body.contains("_isExclusiveMode = mode.active"))
        assertFalse(
            body.contains("isInitialized"),
            "nativeSetExclusiveMode 不许被 isInitialized 门控：" +
                "冷启动时 setExclusiveMode 先于 initEngine() 执行，被挡掉后 CP_WASAPI_EXCLUSIVE 永远没人写",
        )
    }

    @Test
    fun `setProcessEnv 不许用 invokeExact 且宽串分配不得依赖 JDK 22 的 allocateFrom`() {
        val src = readSource("src/desktopMain/kotlin/cp/player/core/playback/DesktopHiResEngine.kt")
        val body = functionBody(src, "private fun setProcessEnv(key: String, value: String) {")
        assertFalse(
            body.contains("invokeExact("),
            "invokeExact 的调用点描述符会被 Kotlin 编译成 (MemorySegment,MemorySegment)Object，" +
                "与 downcall handle 的 (MemorySegment,MemorySegment)int 不一致 ⇒ WrongMethodTypeException " +
                "被 catch 静默吞掉，环境变量从未写成。用 invokeWithArguments（asType 适配）",
        )
        assertTrue(body.contains("invokeWithArguments"), "FFM 兜底通道必须真的调用 SetEnvironmentVariableW")
        assertTrue(body.contains("allocWideCString"), "宽字符分配走 allocWideCString（JDK 21 可用）")
        val allocBody = functionBody(src, "private fun allocWideCString(")
        assertFalse(
            allocBody.contains("allocateFrom("),
            "Arena.allocateFrom(String, Charset) 是 JDK 22+ API，生产运行时 JBR 21 上是 NoSuchMethodError",
        )
    }

    @Test
    fun `cold start requests shared output before opening the device even with legacy JNI`() {
        val player = readSource("src/desktopMain/kotlin/cp/player/core/playback/DesktopHiResPlatformPlayer.kt")
        assertTrue(player.contains("val isExclusive: Boolean = false"))
        val configure = player.indexOf("DesktopHiResEngine.setExclusiveMode(isExclusive)")
        val initialize = player.indexOf("DesktopHiResEngine.initEngine()")
        assertTrue(configure in 0 until initialize, "打开设备前必须先显式设置输出模式")

        val requests = mutableListOf<Boolean>()
        val env = mutableMapOf<String, String>()
        val result = applyWasapiMode(
            exclusive = requestedEngine(isVip = true) == DesktopPlayerEngineType.FLICK_EXCLUSIVE,
            setNativeMode = {
                requests.add(it)
                throw UnsatisfiedLinkError("legacy JNI")
            },
            setProcessEnv = { key, value -> env[key] = value },
        )
        assertEquals(listOf(false), requests)
        assertFalse(result.applied)
        assertFalse(result.active)
        assertEquals(mapOf("CP_WASAPI_EXCLUSIVE" to "0"), env)

        // 公开仓库只分发预编译库。含原生引擎源码的工作区额外校验 cpal 的独立缺省值。
        findSource("native/flick-player-engine/vendor/cpal/src/host/wasapi/device.rs")?.let { source ->
            val block = source.readText().substringAfter("CP_WASAPI_EXCLUSIVE").substringBefore(";")
            assertTrue(block.contains("unwrap_or(false)"), "CP_WASAPI_EXCLUSIVE 缺失时 cpal 必须回落 shared")
        }
    }

    @Test
    fun `DesktopHiResPlatformPlayer reports correct audio effect capabilities`() {
        // 能力查询只依赖 DLL 的 API 等级，不能为了单元测试打开声卡。
        val caps = DesktopHiResEngine.audioEffectCapabilities
        assertTrue(caps.supportsEqualizer)
        assertTrue(caps.supportsBalance)
        assertTrue(caps.supportsVirtualizer)
        // leveling 跟随引擎能力位（apiLevel ≥ 2 的 DLL 才有 compressor/limiter 导出），
        // 不硬编码 true/false —— 测试环境可能拿到新旧任意一版 DLL。
        assertEquals(DesktopHiResEngine.supportsExtendedFeatures, caps.supportsLeveling)
        assertEquals(DesktopHiResEngine.supportsExtendedFeatures, caps.supportsCompressor)
        assertEquals(DesktopHiResEngine.supportsExtendedFeatures, caps.supportsLimiter)
    }
}
