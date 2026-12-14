package cp.player.app.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import cp.player.app.i18n.AppLanguage
import cp.player.app.i18n.ProvideCpStrings
import cp.player.app.i18n.cpStrings
import cp.player.app.ui.theme.CpTheme
import cp.player.app.ui.theme.ThemeMode
import cp.player.core.playback.AudioEffectPreset
import cp.player.core.playback.EqualizerViewMode
import cp.player.core.playback.UserEqualizerPreset
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * 音效页截图自检：三视图各渲一张，用来肉眼确认星推子、曲线穿球、药丸选中态与弧卡比例。
 * 渲染结果落到 app/build，只用于验收，不进版本库。
 */
class AudioEffectScreenVisualTest {

    private fun render(width: Int, height: Int, content: @Composable () -> Unit): ByteArray {
        val scene = ImageComposeScene(width = width, height = height, density = Density(1f)) {
            CpTheme(themeMode = ThemeMode.DARK) {
                ProvideCpStrings(AppLanguage.ZH_HANS) {
                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        color = MaterialTheme.colorScheme.surface,
                    ) {
                        content()
                    }
                }
            }
        }
        return try {
            scene.render().encodeToData()?.bytes ?: error("PNG encoding failed")
        } finally {
            scene.close()
        }
    }

    private fun writePng(name: String, png: ByteArray) {
        val file = File("app/build/$name")
        file.apply {
            parentFile?.mkdirs()
            writeBytes(png)
        }
        assertTrue(file.exists(), "截图应写入 $name")
    }

    @Test
    fun `renders sliders graph hybrid views for screenshot review`() {
        val rockBands = AudioEffectPreset.ROCK.bands
        val custom = listOf(
            UserEqualizerPreset(
                name = "夜晚跑步",
                bands = AudioEffectPreset.BASS_BOOST.bands,
            ),
        )
        val pinned = AudioEffectSettingsDefaultPinnedForTest + listOf("夜晚跑步")

        val sliders = render(width = 900, height = 760) {
            val s = cpStrings()
            Column(
                modifier = Modifier.fillMaxSize().padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                EqualizerPresetTabsRow(
                    s = s,
                    currentPreset = PresetSelection.Builtin(AudioEffectPreset.ROCK),
                    editingPresetName = null,
                    customPresets = custom,
                    pinnedPresets = pinned,
                    onSelectBuiltin = {},
                    onSelectCustom = {},
                    onOpenManage = {},
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.extraLarge)
                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    EqualizerHeader(
                        s = s,
                        label = "摇滚",
                        isCustomOrEditing = false,
                        hasCustomPresets = true,
                        enabled = true,
                        editingPresetName = null,
                        onOpenSaved = {},
                        onSave = {},
                        onUpdate = {},
                        onSaveAs = {},
                        onEnable = {},
                    )
                    EqualizerViewBody(
                        bands = rockBands,
                        enabled = true,
                        viewMode = EqualizerViewMode.SLIDERS,
                        s = s,
                        onBandGainChange = { _, _ -> },
                        onBandGainChangeFinished = {},
                    )
                }
            }
        }
        writePng("audio-effect-sliders.png", sliders)

        val graph = render(width = 900, height = 760) {
            val s = cpStrings()
            Column(modifier = Modifier.fillMaxSize().padding(20.dp)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.extraLarge)
                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                        .padding(16.dp),
                ) {
                    EqualizerViewBody(
                        bands = rockBands,
                        enabled = true,
                        viewMode = EqualizerViewMode.GRAPH,
                        s = s,
                        onBandGainChange = { _, _ -> },
                        onBandGainChangeFinished = {},
                    )
                }
            }
        }
        writePng("audio-effect-graph.png", graph)

        val hybrid = render(width = 900, height = 900) {
            val s = cpStrings()
            Column(modifier = Modifier.fillMaxSize().padding(20.dp)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(MaterialTheme.shapes.extraLarge)
                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                        .padding(16.dp),
                ) {
                    EqualizerViewBody(
                        bands = rockBands,
                        enabled = true,
                        viewMode = EqualizerViewMode.HYBRID,
                        s = s,
                        onBandGainChange = { _, _ -> },
                        onBandGainChangeFinished = {},
                    )
                }
            }
        }
        writePng("audio-effect-hybrid.png", hybrid)
    }

    /**
     * 前级增益卡片单独渲一张（含「已偏离 0 dB」状态）。
     *
     * 这一页的卡片宽度由页面统一给，脱离页面渲染时用 [Modifier.fillMaxWidth] 撑满测试画布，
     * 只用于核对「标题 / 说明 / 归零按钮 / 两端口径标签 / 当前值」的换行与对齐。
     */
    @Test
    fun `renders preamp gain card for screenshot review`() {
        val png = render(width = 720, height = 220) {
            val s = cpStrings()
            Column(
                modifier = Modifier.fillMaxSize().padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                PreampGainCard(
                    s = s,
                    preampDb = -6f,
                    onValueChange = {},
                    onValueChangeFinished = {},
                    onReset = {},
                )
            }
        }
        writePng("audio-effect-preamp.png", png)
    }
}

private val AudioEffectSettingsDefaultPinnedForTest: List<String> =
    cp.player.core.playback.AudioEffectSettings.defaultPinnedPresets()
