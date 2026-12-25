package cp.player.app.ui.a2ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Surface
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import cp.player.app.i18n.AiStringsZh
import cp.player.app.i18n.AppLanguage
import cp.player.app.i18n.ProvideCpStrings
import cp.player.app.presentation.navigation.AppNavigator
import cp.player.app.presentation.navigation.AppRoute
import cp.player.app.ui.theme.CpTheme
import cp.player.app.ui.theme.ThemeMode
import kotlinx.coroutines.test.runTest
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * A2UI 解析器、流式分帧器、未知组件降级与 Action 安全性压力/模糊测试套件（Fuzz & Stress Test）。
 *
 * 覆盖：
 * 1. 畸形 JSON、类型混淆、非对象根节点、极值数值、深层嵌套、确定性随机突变 Fuzz；
 * 2. 半截流式输出（逐字符/随机 chunk 分片、前缀截断、`<think>` 未闭合/跨片/嵌套、代码围栏、转义引号/花括号）；
 * 3. 未知组件与非法枚举/属性边界降级（钳制区间、缺失子节点引用、循环引用防栈溢出）；
 * 4. Action 安全性与防幻觉校验（白名单路由、未知/危险动作零副作用、伪造 `mediaId` 拦截、EQ 极值与 NaN 防护、dataModel 指针安全）。
 */
class A2uiFuzzAndStressTest {

    private class RecordingNavigator : AppNavigator {
        val pushedRoutes = mutableListOf<AppRoute>()
        override val depth: Int = 1
        override val currentKey: String? = null
        override fun push(route: AppRoute) { pushedRoutes += route }
        override fun pushRoot(route: AppRoute) { pushedRoutes += route }
        override fun replace(route: AppRoute) { pushedRoutes += route }
        override fun replaceAll(route: AppRoute) { pushedRoutes += route }
        override fun pop(): Boolean = false
        override fun popToRoot() {}
    }

    // ======================== 1. 畸形 JSON & Fuzz ========================

    @Test
    fun `parser safely rejects malformed, non-object, unrecognized and mutated json payloads`() {
        val runtime = A2uiRuntime()
        val malformed = listOf(
            "",
            "   \n\t  ",
            "[]",
            "123",
            "\"hello\"",
            "true",
            "null",
            "{",
            "}",
            "{{{{",
            "}}}}",
            "{\"version\":\"1.0\",",
            "{\"a\": [1, 2, 3}",
            "{\"unknownEnvelope\": {\"surfaceId\": \"s1\"}}",
            "{\"createSurface\": \"not-an-object\"}",
            "{\"updateComponents\": 42}",
            "{\"updateComponents\": {\"surfaceId\": \"s1\", \"components\": \"bad\"}}",
            "{\"updateDataModel\": []}",
            "{\"deleteSurface\": {}}",
            "{\"deleteSurface\": {\"surfaceId\": \"does-not-exist\"}}",
            "{\"root\": \"not-an-object\"}",
            "{\"components\": [null, 1, \"x\", []]}",
        )

        for (payload in malformed) {
            runtime.submit(payload)
        }
        assertTrue(runtime.surfaces.isEmpty(), "Malformed payloads must not create renderable surfaces")

        // 确定性随机突变 fuzz：500 条突变 JSON 必须安全处理，绝不能抛 OOM / NPE / CCE / SOE
        val seedPayloads = listOf(
            """{"version":"cp-m3e-a2ui/1.0","createSurface":{"surfaceId":"s1","catalogId":"$A2UI_M3E_CATALOG_ID","scene":"dj_desk"}}""",
            """{"surfaceId":"s2","root":{"id":"root","component":"Column","children":[{"id":"t1","component":"Text","text":"hi \"quoted\" {br}"}]}}""",
            """{"version":"v0.9","updateComponents":{"surfaceId":"s3","components":[{"id":"root","component":"Grid","columns":2,"children":["b1"]},{"id":"b1","component":"Button","label":"Play","action":{"event":{"name":"play_track","context":{"mediaId":"netease://song/1"}}}}]}}""",
            """{"updateDataModel":{"surfaceId":"s1","path":"/eq/preset","value":"vocal"}}""",
        )
        val rng = Random(42_2026)
        val alphabet = "{}[]\":,\\\n\t0123456789abcxyz-nulltruefalse<think></think>```json🎵"
        repeat(500) { iter ->
            val base = seedPayloads[iter % seedPayloads.size]
            val mutated = when (iter % 5) {
                0 -> base.take(rng.nextInt(0, base.length + 1))
                1 -> base.drop(rng.nextInt(0, base.length))
                2 -> {
                    val chars = base.toMutableList()
                    repeat(rng.nextInt(1, 5)) {
                        if (chars.isNotEmpty()) {
                            val idx = rng.nextInt(chars.size)
                            when (rng.nextInt(3)) {
                                0 -> chars.removeAt(idx)
                                1 -> chars[idx] = alphabet[rng.nextInt(alphabet.length)]
                                else -> chars.add(idx, alphabet[rng.nextInt(alphabet.length)])
                            }
                        }
                    }
                    chars.joinToString("")
                }
                3 -> buildString {
                    repeat(rng.nextInt(1, 48)) {
                        append(alphabet[rng.nextInt(alphabet.length)])
                    }
                }
                else -> base.replace("\"", if (rng.nextBoolean()) "'" else "\\\"")
            }
            val r = A2uiRuntime()
            val outcome = runCatching {
                r.feed(mutated)
                r.flush()
            }
            assertTrue(outcome.isSuccess, "Runtime crashed on fuzz case #$iter: ${outcome.exceptionOrNull()} input=${mutated.take(120)}")
        }
    }

    @Test
    fun `parser handles type confusion, extreme numbers, special strings and deep nesting`() {
        val runtime = A2uiRuntime()
        val typeConfusionJson = """
            {
              "surfaceId": "conf_s",
              "root": {
                "id": "root",
                "component": "Column",
                "spacing": 123,
                "align": [],
                "justify": {},
                "children": [
                  { "id": "grid1", "component": "Grid", "columns": -99, "children": [null, 42, "", {"id": "sp1", "component": "Spacer", "size": 9999}] },
                  { "id": "grid2", "component": "Grid", "columns": 999, "children": [] },
                  { "id": "card1", "component": "Card", "padding": -25, "variant": 123, "tone": [], "action": "not-an-object", "child": {"id": "txt1", "component": "Text", "text": "<script>alert(1)</script>\u0000\u202E🎵", "maxLines": "bad"} },
                  { "id": "prog1", "component": "ProgressBar", "value": 99.5 },
                  { "id": "prog2", "component": "ProgressBar", "value": -5.0 },
                  { "id": "prog3", "component": "ProgressBar", "value": 1e309 },
                  { "id": "img1", "component": "Image", "size": 1, "url": "javascript:alert(1)" },
                  { "id": "img2", "component": "Image", "size": 99999, "url": null },
                  { "id": "btn1", "component": "Button", "label": "Bad Action", "action": {"event": {"name": "  "}} },
                  { "id": "btn2", "component": "Button", "label": "Arr Action", "action": [1, 2, 3] },
                  { "id": "btn3", "component": "Button", "label": "Direct Label", "child": {"id": "bc", "component": "Text", "text": "Hi"} },
                  { "id": "btn4", "component": "Button", "child": {"id": "bc4", "component": "Text", "text": "Inline Fallback"} },
                  { "id": "bg1", "component": "ButtonGroup", "items": [null, "str", {}, {"label": "Only Label"}] },
                  { "id": "sl1", "component": "Slider", "label": "S", "value": "oops", "min": "a", "max": "b" },
                  { "id": "sw1", "component": "Switch", "label": "W", "checked": "not-bool" },
                  { "id": "tl1", "component": "TrackList", "items": [null, {"durationMs": -100}, {"id": "t1", "title": "T", "durationMs": 9223372036854775807}] },
                  { "id": "eq1", "component": "EqPresetCard", "preset": null, "gains": ["x", 20, -25, null, 3] },
                  { "id": "qp1", "component": "QuickPromptRow", "prompts": [null, {}, {"label": "Ask"}] }
                ]
              }
            }
        """.trimIndent()
        runtime.submit(typeConfusionJson)
        assertNull(runtime.errorText, "Type-confused valid JSON should degrade gracefully without error")
        val surface = runtime.surfaces.single()

        assertEquals(1, (surface.nodes["grid1"] as A2uiNode.GridNode).columns)
        assertEquals(4, (surface.nodes["grid2"] as A2uiNode.GridNode).columns)
        assertEquals(64, (surface.nodes["sp1"] as A2uiNode.SpacerNode).sizeDp)
        assertEquals(0, (surface.nodes["card1"] as A2uiNode.CardNode).paddingDp)
        assertNull((surface.nodes["card1"] as A2uiNode.CardNode).action)
        assertEquals(1f, (surface.nodes["prog1"] as A2uiNode.ProgressBarNode).value)
        assertEquals(0f, (surface.nodes["prog2"] as A2uiNode.ProgressBarNode).value)
        assertTrue((surface.nodes["prog3"] as A2uiNode.ProgressBarNode).value in 0f..1f)
        assertEquals(32, (surface.nodes["img1"] as A2uiNode.ImageNode).sizeDp)
        assertEquals(240, (surface.nodes["img2"] as A2uiNode.ImageNode).sizeDp)
        assertNull((surface.nodes["btn1"] as A2uiNode.ButtonNode).action)
        assertNull((surface.nodes["btn2"] as A2uiNode.ButtonNode).action)
        assertEquals("Direct Label", (surface.nodes["btn3"] as A2uiNode.ButtonNode).label)
        assertEquals("Inline Fallback", (surface.nodes["btn4"] as A2uiNode.ButtonNode).label)
        assertEquals(1, (surface.nodes["bg1"] as A2uiNode.ButtonGroupNode).items.size)
        assertEquals(2, (surface.nodes["tl1"] as A2uiNode.TrackListNode).items.size)
        assertEquals(1, (surface.nodes["qp1"] as A2uiNode.QuickPromptRowNode).prompts.size)

        // 中等深度嵌套（60层）不应崩溃
        val depth = 60
        val deep = buildString {
            append("{\"surfaceId\":\"deep\",\"root\":")
            repeat(depth) { i -> append("{\"id\":\"n$i\",\"component\":\"Column\",\"children\":[") }
            append("{\"id\":\"leaf\",\"component\":\"Text\",\"text\":\"bottom\"}")
            repeat(depth) { append("]}") }
            append("}")
        }
        val deepRuntime = A2uiRuntime()
        deepRuntime.submit(deep)
        assertNull(deepRuntime.errorText)
        assertEquals(depth + 1, deepRuntime.surfaces.single().nodes.size)
    }

    @Test
    fun `deleteSurface removes only target surface and can be recreated cleanly`() {
        val runtime = A2uiRuntime()
        runtime.submit("""{"createSurface":{"surfaceId":"a","scene":"dj_desk"}}""")
        runtime.submit("""{"createSurface":{"surfaceId":"b","scene":"audio_tuning"}}""")
        assertEquals(2, runtime.surfaces.size)

        runtime.submit("""{"deleteSurface":{"surfaceId":"a"}}""")
        assertEquals(listOf("b"), runtime.surfaces.map { it.id })

        runtime.submit("""{"deleteSurface":{"surfaceId":"nonexistent"}}""")
        assertEquals(listOf("b"), runtime.surfaces.map { it.id })

        runtime.submit("""{"createSurface":{"surfaceId":"a","scene":"search_copilot"}}""")
        assertEquals(2, runtime.surfaces.size)
        assertEquals(A2uiScene.SEARCH_COPILOT, runtime.surfaces.last().scene)
    }

    // ======================== 2. 半截流式输出压力测试 ========================

    @Test
    fun `streaming framer handles 1-byte and random chunks with escaped strings, fences and think blocks`() {
        val track = A2uiTrackRef("netease://song/42", "夜曲 \"Remix\" \\ {live}", "周杰伦", "专辑", null, 226_000)
        val queue = listOf(A2uiTrackRef("netease://song/43", "晴天", "周杰伦", null, null, 269_000))
        val messages = A2uiAgent.djMessages(track, queue, AiStringsZh)
        val framedStream = buildString {
            append("<think>思考一下布局 {\"fake\": true, \"nested\": {\"x\": 1}}</think>\n")
            append("```json\n")
            append(messages.joinToString("\n"))
            append("\n```\n")
            append("<think>收尾未闭合推理 {\"should_ignore\": true}")
        }

        // 基准：一次性解析
        val baseline = A2uiRuntime()
        baseline.registerVerifiedTracks(listOf(track) + queue)
        messages.forEach(baseline::submit)

        // 逐字符 + 多种固定/随机分片尺寸流式喂入
        for (chunkSize in listOf(1, 2, 3, 7, 13, 31, 64)) {
            val streamRuntime = A2uiRuntime()
            streamRuntime.registerVerifiedTracks(listOf(track) + queue)
            var idx = 0
            while (idx < framedStream.length) {
                val end = (idx + chunkSize).coerceAtMost(framedStream.length)
                streamRuntime.feed(framedStream.substring(idx, end))
                idx = end
            }
            streamRuntime.flush()
            streamRuntime.flush() // 双重 flush 幂等性

            assertEquals(baseline.surfaces.size, streamRuntime.surfaces.size, "chunkSize=$chunkSize surface count mismatch")
            assertEquals(
                baseline.surfaces.single().nodes.keys,
                streamRuntime.surfaces.single().nodes.keys,
                "chunkSize=$chunkSize node keys mismatch",
            )
            assertNull(streamRuntime.errorText, "chunkSize=$chunkSize produced error: ${streamRuntime.errorText}")
        }
    }

    @Test
    fun `framer handles braces, escaped backslashes before quotes, unicode escapes and stray think tags`() {
        val tricky = """
            </think>
            ```JSON
            {"a":"escaped quote \" and brace } and backslash \\"}
            {"b":"trailing backslash \\","c":"\u007bnot object\u007d"}
            ```
            <think>plan { a: 1
        """.trimIndent()
        val batch = A2uiJsonFramer.drain(tricky)
        assertEquals(2, batch.objects.size, "Expected 2 complete JSON objects, got ${batch.objects}")
        assertTrue(batch.remainder.startsWith("<think>"), "Unclosed <think> tail must be preserved for next chunk, got ${batch.remainder}")

        // 跨 chunk 的未闭合 <think> 且内部含分片花括号：确保不会污染后续真实 JSON
        val runtime = A2uiRuntime()
        runtime.feed("<think>draft ")
        runtime.feed("{\"fake\":")
        runtime.feed("1}</think>\n")
        runtime.feed("""{"surfaceId":"ok","root":{"id":"root","component":"Text","text":"recovered"}}""")
        runtime.flush()
        assertEquals(1, runtime.surfaces.size, "Runtime should recover after chunk-split think block, error=${runtime.errorText}")
        assertEquals("recovered", (runtime.surfaces.single().nodes["root"] as A2uiNode.TextNode).text)
    }

    @Test
    fun `abruptly truncated stream at every prefix never crashes and recovers on next valid message`() {
        val track = A2uiTrackRef("netease://song/99", "截断测试", "歌手", null, null, 180_000)
        val fullMsg = A2uiAgent.djMessages(track, emptyList(), AiStringsZh).last()

        // 取代表性前缀（每步推进 5 字符 + 末尾 20 字符逐个测试）
        val cutPoints = (0 until fullMsg.length step 5).toMutableSet()
        for (i in (fullMsg.length - 20).coerceAtLeast(0) until fullMsg.length) cutPoints += i

        for (cut in cutPoints) {
            val runtime = A2uiRuntime()
            runtime.feed(fullMsg.substring(0, cut))
            runtime.flush()
            // 随后喂入一个合法完整消息必须能够正常恢复并渲染
            runtime.feed("""{"surfaceId":"recover","root":{"id":"root","component":"Text","text":"ok"}}""")
            runtime.flush()
            assertTrue(
                runtime.surfaces.any { it.id == "recover" },
                "Runtime failed to recover after truncated prefix len=$cut",
            )
        }
    }

    // ======================== 3. 未知组件降级与模板/可见性 ========================

    @Test
    fun `unknown components and invalid enums degrade safely without throwing`() {
        val runtime = A2uiRuntime()
        runtime.submit(
            """
            {
              "surfaceId": "deg_s",
              "root": {
                "id": "root",
                "component": "Column",
                "children": [
                  { "id": "u1", "component": "WebView", "text": "不支持网页嵌入" },
                  { "id": "u2", "component": "ScriptTag", "label": "已降级标签" },
                  { "id": "u3", "component": "FutureWidget3D", "title": "标题回退" },
                  { "id": "u4", "component": "EmptyUnknown" },
                  { "id": "t_bad_enum", "component": "Text", "text": "正文", "variant": "h99", "tone": "rainbow" },
                  { "id": "b_bad_enum", "component": "Button", "label": "按钮", "variant": "neon", "size": "xxl", "icon": "rocket_ship" },
                  { "id": "c_bad_enum", "component": "Card", "variant": "glassmorphism", "shape": "hexagon", "child": {"id": "ct", "component": "Text", "text": "in card"} }
                ]
              }
            }
            """.trimIndent(),
        )
        assertNull(runtime.errorText)
        val nodes = runtime.surfaces.single().nodes

        for (id in listOf("u1", "u2", "u3", "u4")) {
            val degraded = nodes[id] as A2uiNode.TextNode
            assertEquals(A2uiTextVariant.BODY, degraded.variant)
            assertEquals(A2uiTone.MUTED, degraded.tone)
        }
        assertEquals("不支持网页嵌入", (nodes["u1"] as A2uiNode.TextNode).text)
        assertEquals("已降级标签", (nodes["u2"] as A2uiNode.TextNode).text)
        assertEquals("标题回退", (nodes["u3"] as A2uiNode.TextNode).text)
        assertEquals("", (nodes["u4"] as A2uiNode.TextNode).text)

        val badText = nodes["t_bad_enum"] as A2uiNode.TextNode
        assertEquals(A2uiTextVariant.BODY, badText.variant)
        assertEquals(A2uiTone.DEFAULT, badText.tone)

        val badBtn = nodes["b_bad_enum"] as A2uiNode.ButtonNode
        assertEquals(A2uiButtonVariant.TONAL, badBtn.variant)
        assertEquals(A2uiButtonSize.MEDIUM, badBtn.size)
        assertNull(badBtn.icon)

        val badCard = nodes["c_bad_enum"] as A2uiNode.CardNode
        assertEquals(A2uiCardVariant.TONAL, badCard.variant)
        assertEquals(A2uiShapeToken.LARGE_INCREASED, badCard.shape)
    }

    @Test
    fun `template interpolation, visibleIf and bool bindings handle missing and edge values`() {
        val surface = A2uiSurfaceState(
            id = "s",
            dataModel = mapOf(
                "/name" to "夜间",
                "/count" to 0,
                "/flag_true" to true,
                "/flag_false" to false,
                "/str_false" to "false",
                "/str_blank" to "   ",
                "/str_ok" to "yes",
            ),
        )
        assertEquals("当前：夜间 / 缺失：", interpolate("当前：\${/name} / 缺失：\${/missing}", surface))
        assertEquals("原样 \${/unclosed", interpolate("原样 \${/unclosed", surface))
        assertEquals("空 \${}", interpolate("空 \${}", surface))
        assertEquals("无占位符", interpolate("无占位符", surface))
        assertEquals("点号：夜间", interpolate("点号：\${name}", surface))

        assertTrue(isNodeVisible(null, surface))
        assertTrue(isNodeVisible("", surface))
        assertTrue(isNodeVisible("/flag_true", surface))
        assertFalse(isNodeVisible("/flag_false", surface))
        assertFalse(isNodeVisible("/missing", surface))
        assertFalse(isNodeVisible("/count", surface))
        assertFalse(isNodeVisible("/str_false", surface))
        assertFalse(isNodeVisible("/str_blank", surface))
        assertTrue(isNodeVisible("/str_ok", surface))

        assertTrue(resolveBoolBinding("/flag_true", surface, default = false))
        assertFalse(resolveBoolBinding("/flag_false", surface, default = true))
        assertTrue(resolveBoolBinding("/missing", surface, default = true))
        assertFalse(resolveBoolBinding("/count", surface, default = true))
    }

    // ======================== 4. Action 安全性与防幻觉 ========================

    @Test
    fun `action handler enforces route allowlist, blocks unknown actions and guards anti-hallucination`() = runTest {
        val realTrack = A2uiTrackRef("netease://song/100", "真实歌曲", "真实歌手", null, null, 200_000)
        val runtime = A2uiRuntime()
        runtime.registerVerifiedTracks(listOf(realTrack))
        runtime.submit("""{"createSurface":{"surfaceId":"sec","scene":"dj_desk"}}""")

        val navigator = RecordingNavigator()
        var promptCalls = 0
        var haptics = 0
        val handler = A2uiActionHandler(
            navigator = navigator,
            runtime = runtime,
            onPrompt = { _, _ -> promptCalls++ },
            performHaptic = { haptics++ },
        )

        // 1) 未知或危险动作名：零导航、零 prompt、零触觉反馈
        val dangerousNames = listOf(
            "", "   ", "exec", "shell", "eval", "javascript:alert(1)",
            "open_url", "delete_file", "reset_settings", "play_track;drop",
        )
        for (name in dangerousNames) {
            handler.handle(A2uiClientAction("sec", "n1", name, mapOf("url" to "https://evil.com")), AiStringsZh)
        }
        assertTrue(navigator.pushedRoutes.isEmpty())
        assertEquals(0, promptCalls)
        assertEquals(0, haptics)

        // 2) open_route 白名单校验：危险路径/URL 全部拦截
        val maliciousRoutes = listOf(
            "https://evil.com",
            "http://127.0.0.1:8080/admin",
            "file:///etc/passwd",
            "content://com.android.providers/secret",
            "cpplayer://internal/debug",
            "../ai_settings",
            "search\nadmin",
            "",
            "   ",
        )
        for (target in maliciousRoutes) {
            handler.handle(A2uiClientAction("sec", "n2", "open_route", mapOf("route" to target)), AiStringsZh)
        }
        assertTrue(navigator.pushedRoutes.isEmpty(), "Malicious routes must be blocked: ${navigator.pushedRoutes}")
        assertEquals(0, haptics)

        // 合法白名单路由放行
        handler.handle(A2uiClientAction("sec", "n3", "open_route", mapOf("route" to "search", "query" to "夜曲")), AiStringsZh)
        assertEquals(1, navigator.pushedRoutes.size)
        assertEquals(AppRoute.Search("夜曲"), navigator.pushedRoutes.first())
        navigator.pushedRoutes.clear()

        // 3) 防幻觉：当存在已校验曲目索引时，伪造 mediaId 不直接播放，回退至搜索（或标题匹配失败时静默）
        handler.handle(
            A2uiClientAction(
                surfaceId = "sec",
                sourceComponentId = "n4",
                name = "play_track",
                context = mapOf("mediaId" to "netease://song/999999999", "title" to "不存在的幻觉歌", "artist" to "幻觉歌手"),
            ),
            AiStringsZh,
        )
        assertEquals(1, navigator.pushedRoutes.size)
        assertTrue(navigator.pushedRoutes.first() is AppRoute.Search)

        // 4) send_prompt 空白忽略
        handler.handle(A2uiClientAction("sec", "n5", "send_prompt", mapOf("prompt" to "   ")), AiStringsZh)
        assertEquals(0, promptCalls)
        handler.handle(A2uiClientAction("sec", "n6", "send_prompt", mapOf("prompt" to "推荐夜间歌", "scene" to "unknown_scene")), AiStringsZh)
        assertEquals(1, promptCalls)

        // 5) 未知 EQ 预设与非法 gains 数组不触发触觉或状态污染
        val hapticsBeforeEq = haptics
        handler.handle(A2uiClientAction("sec", "n7", "set_eq_preset", mapOf("preset" to "unknown_cinema")), AiStringsZh)
        handler.handle(A2uiClientAction("sec", "n8", "apply_custom_eq", mapOf("gains" to emptyList<Float>())), AiStringsZh)
        handler.handle(A2uiClientAction("sec", "n9", "apply_custom_eq", mapOf("gains" to listOf("abc", null))), AiStringsZh)
        assertEquals(hapticsBeforeEq, haptics)

        // 6) update_data 与指针规整
        handler.handle(A2uiClientAction("sec", "n10", "update_data", mapOf("path" to "ui.expanded", "value" to true)), AiStringsZh)
        assertEquals(true, runtime.surfaces.single().dataModel["/ui/expanded"])
        handler.handle(A2uiClientAction("sec", "n11", "update_data", mapOf("path" to "  ")), AiStringsZh)
    }

    @Test
    fun `normalizeEqGains clamps extremes and floatList rejects non-numeric garbage`() {
        assertNull(normalizeEqGains(emptyList()))
        val clamped = normalizeEqGains(listOf(-999f, 999f))
        assertNotNull(clamped)
        assertEquals(5, clamped.size)
        assertEquals(-12f, clamped.first())
        assertEquals(12f, clamped.last())

        val single = normalizeEqGains(listOf(4f))
        assertEquals(listOf(4f, 4f, 4f, 4f, 4f), single)

        val gainsCtx = mapOf<String, Any?>("gains" to listOf("not-a-num", null, emptyMap<String, Any>()))
        assertNull(gainsCtx.floatList("gains"))

        val mixedCtx = mapOf<String, Any?>("gains" to listOf("2.5", -15, 30.0, "bad"))
        assertEquals(listOf(2.5f, -15f, 30f), mixedCtx.floatList("gains"))

        assertEquals("/", normalizePointer(""))
        assertEquals("/", normalizePointer("   "))
        assertEquals("/", normalizePointer("/"))
        assertEquals("/a/b/c", normalizePointer("a.b.c"))
        assertEquals("/already/pointer", normalizePointer("/already/pointer"))
    }

    @Test
    fun `fuzzed action payloads never crash action handler`() = runTest {
        val runtime = A2uiRuntime()
        runtime.registerVerifiedTracks(
            listOf(A2uiTrackRef("netease://song/verified_0", "Verified", "Artist", null, null, 200_000)),
        )
        runtime.submit("""{"createSurface":{"surfaceId":"fuzz_s","scene":"dj_desk"}}""")
        val handler = A2uiActionHandler(
            navigator = RecordingNavigator(),
            runtime = runtime,
            onPrompt = { _, _ -> },
            performHaptic = {},
        )
        val actions = listOf("play_track", "play_tracks", "enqueue_track", "enqueue_all", "search_similar", "set_eq_preset", "apply_custom_eq", "send_prompt", "open_route", "update_data", "unknown_op")
        val weirdValues: List<Any?> = listOf(null, "", "   ", "flat", "vocal", "search", "../evil", 0, -1, 1e20, Float.NaN, true, emptyList<Any>(), listOf(null, "a", 1, mapOf("id" to "x")), mapOf("nested" to "v"))
        val rng = Random(9999)
        repeat(150) { i ->
            val ctx = buildMap<String, Any?> {
                repeat(rng.nextInt(0, 5)) {
                    val key = listOf("mediaId", "mediaIds", "tracks", "query", "preset", "gains", "prompt", "scene", "route", "path", "value")[rng.nextInt(11)]
                    put(key, weirdValues[rng.nextInt(weirdValues.size)])
                }
            }
            val result = runCatching {
                handler.handle(A2uiClientAction("fuzz_s", "c$i", actions[rng.nextInt(actions.size)], ctx), AiStringsZh)
            }
            assertTrue(result.isSuccess, "Action fuzz #$i crashed: ${result.exceptionOrNull()} ctx=$ctx")
        }
    }

    // ======================== 5. 离屏渲染压力测试（循环引用 & 降级节点） ========================

    @Test
    fun `offscreen renderer survives cyclic node graphs, missing children and degraded unknown nodes`() {
        val runtime = A2uiRuntime()
        runtime.submit(
            """
            {
              "version": "v0.9",
              "updateComponents": {
                "surfaceId": "cycle_s",
                "components": [
                  { "id": "root", "component": "Column", "children": ["a", "missing_child", "unknown_x", "grid_odd"] },
                  { "id": "a", "component": "Column", "children": ["b"] },
                  { "id": "b", "component": "Card", "children": ["a"] },
                  { "id": "unknown_x", "component": "HologramView", "text": "未知组件降级文本" },
                  { "id": "grid_odd", "component": "Grid", "columns": 3, "children": ["g1", "missing_g2"] },
                  { "id": "g1", "component": "StatMetric", "value": "42", "label": "BPM" }
                ]
              }
            }
            """.trimIndent(),
        )
        val handler = A2uiActionHandler(
            navigator = RecordingNavigator(),
            runtime = runtime,
            onPrompt = { _, _ -> },
            performHaptic = {},
        )

        val scene = ImageComposeScene(width = 600, height = 800, density = Density(1f)) {
            CpTheme(themeMode = ThemeMode.DARK) {
                ProvideCpStrings(AppLanguage.ZH_HANS) {
                    Surface(modifier = Modifier.fillMaxSize()) {
                        A2uiSurfaceHost(
                            runtime = runtime,
                            actionHandler = handler,
                            modifier = Modifier.fillMaxWidth(),
                            expressiveMotion = false,
                        )
                    }
                }
            }
        }
        try {
            repeat(3) { frame -> scene.render(frame * 16_666_667L) }
            val png = scene.render(3 * 16_666_667L).encodeToData()?.bytes
            assertNotNull(png)
            assertTrue(png.isNotEmpty())
        } finally {
            scene.close()
        }
    }
}
