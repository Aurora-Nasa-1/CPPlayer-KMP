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
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class A2uiRuntimeTest {

    @Test
    fun framer_strips_thinking_and_markdown_fences_while_preserving_partial() {
        val input = """
            <think>让我先构思一下布局 {fake: true}</think>
            ```json
            {"version":"cp-m3e-a2ui/1.0","createSurface":{"surfaceId":"s","catalogId":"cpplayer://a2ui/m3e/v1"}}
            {"value":"brace } inside string",
             "nested":{"ok":true}}
            ```
            {"partial":true
        """.trimIndent()

        val batch = A2uiJsonFramer.drain(input)

        assertEquals(2, batch.objects.size)
        assertTrue(batch.objects[1].contains("brace } inside string"))
        assertTrue(batch.remainder.startsWith("{\"partial\":true"))
    }

    @Test
    fun parser_accepts_both_nested_m3e_and_legacy_v09_flat_components() {
        val track = A2uiTrackRef(
            mediaId = "netease://song/123",
            title = "真实曲目",
            artist = "真实歌手",
            album = "真实专辑",
            coverUrl = null,
            durationMs = 245_000,
        )
        val djMessages = A2uiAgent.djMessages(track, listOf(track), AiStringsZh)
        val runtime = A2uiRuntime()
        runtime.registerVerifiedTracks(listOf(track))
        djMessages.forEach(runtime::submit)

        assertEquals(1, runtime.surfaces.size)
        val djSurface = runtime.surfaces.single()
        assertTrue(djSurface.nodes.values.any { it is A2uiNode.HeroBannerNode })
        assertTrue(djSurface.nodes.values.any { it is A2uiNode.ButtonGroupNode })
        assertTrue(djSurface.nodes.values.none { it is A2uiNode.SplitButtonNode || it is A2uiNode.QuickPromptRowNode })

        // 同时兼容标准 v0.9 扁平邻接表输出
        val legacyFlat = """
            {"version":"v0.9","createSurface":{"surfaceId":"legacy_s","catalogId":"$A2UI_CATALOG_ID"}}
            {"version":"v0.9","updateComponents":{"surfaceId":"legacy_s","components":[
                {"id":"root","component":"Column","children":["t1","b1"]},
                {"id":"t1","component":"Text","text":"旧协议标题","variant":"h3"},
                {"id":"b1","component":"Button","label":"播放","variant":"primary","action":{"event":{"name":"play_track","context":{"mediaId":"netease://song/123"}}}}
            ]}}
        """.trimIndent()
        runtime.feed(legacyFlat)
        runtime.flush()

        assertEquals(2, runtime.surfaces.size)
        val legacySurface = runtime.surfaces.last()
        val heading = legacySurface.nodes["t1"] as A2uiNode.TextNode
        val button = legacySurface.nodes["b1"] as A2uiNode.ButtonNode
        assertEquals(A2uiTextVariant.TITLE, heading.variant)
        assertEquals(A2uiButtonVariant.FILLED, button.variant)
        assertNull(runtime.errorText)
    }

    @Test
    fun data_model_updates_and_template_interpolation_work_reactively() {
        val runtime = A2uiRuntime()
        runtime.submit(
            """
            {
              "surfaceId": "data_s",
              "dataModel": { "/eq/preset": "night", "/section/extra/expanded": false },
              "root": {
                "id": "root",
                "component": "Column",
                "children": [
                  { "id": "lbl", "component": "Text", "text": "当前声场：${'$'}{/eq/preset}" },
                  { "id": "eq1", "component": "EqPresetCard", "preset": "night", "title": "夜间" }
                ]
              }
            }
            """.trimIndent(),
        )

        val surface = runtime.surfaces.single()
        val labelNode = surface.nodes["lbl"] as A2uiNode.TextNode
        assertEquals("当前声场：night", interpolate(labelNode.text, surface))

        runtime.updateData("data_s", "/eq/preset", "vocal")
        val updated = runtime.surfaces.single()
        assertEquals("当前声场：vocal", interpolate(labelNode.text, updated))
    }

    @Test
    fun m3e_surface_renders_offscreen_across_components() {
        val track = A2uiTrackRef(
            mediaId = "netease://song/789",
            title = "离屏绘制曲目",
            artist = "离屏歌手",
            album = "离屏专辑",
            coverUrl = null,
            durationMs = 210_000,
        )
        val queue = listOf(
            A2uiTrackRef("netease://song/790", "第二首", "歌手 B", "专辑 B", null, 180_000),
            A2uiTrackRef("netease://song/791", "第三首", "歌手 C", null, null, 200_000),
        )
        val runtime = A2uiRuntime()
        runtime.registerVerifiedTracks(listOf(track) + queue)
        A2uiAgent.djMessages(track, queue, AiStringsZh).forEach(runtime::submit)
        val handler = A2uiActionHandler(
            navigator = NoopNavigator,
            runtime = runtime,
            onPrompt = { _, _ -> },
            performHaptic = {},
        )

        val scene = ImageComposeScene(width = 900, height = 1200, density = Density(1f)) {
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
            repeat(4) { frame ->
                scene.render(frame * 16_666_667L)
            }
            val png = scene.render(4 * 16_666_667L).encodeToData()?.bytes
            assertNotNull(png)
            assertTrue(png.isNotEmpty())
        } finally {
            scene.close()
        }
    }

    private object NoopNavigator : AppNavigator {
        override val depth: Int = 1
        override val currentKey: String? = null
        override fun push(route: AppRoute) {}
        override fun pushRoot(route: AppRoute) {}
        override fun replace(route: AppRoute) {}
        override fun replaceAll(route: AppRoute) {}
        override fun pop(): Boolean = false
        override fun popToRoot() {}
    }
}
