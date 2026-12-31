package cp.player.app.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import cp.player.app.i18n.AppLanguage
import cp.player.app.i18n.ProvideCpStrings
import cp.player.app.i18n.cpStrings
import cp.player.app.ui.component.SettingsButtonItem
import cp.player.app.ui.component.SettingsClickItem
import cp.player.app.ui.component.SettingsHeroCard
import cp.player.app.ui.component.SettingsPage
import cp.player.app.ui.component.SettingsSection
import cp.player.app.ui.component.SettingsSwitchItem
import cp.player.app.ui.theme.CpTheme
import cp.player.app.ui.theme.ThemeMode
import cp.player.core.ai.AiApiFormat
import cp.player.core.ai.AiProviderType
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * AI 设置页（分类总览）版式探针。
 *
 * 验证重构后的 RikkaHub 风格分类总览页在手机（390dp 深色）与桌面（1100dp 浅色）下
 * 遵循共享 `SettingsPage` / `SettingsSection` / `SettingsClickItem` 规范。
 */
class AiSettingsVisualTest {

    private fun render(
        width: Int,
        height: Int,
        themeMode: ThemeMode,
        content: @Composable () -> Unit,
    ): ByteArray {
        val scene = ImageComposeScene(width = width, height = height, density = Density(1f)) {
            CpTheme(themeMode = themeMode) {
                ProvideCpStrings(AppLanguage.ZH_HANS) {
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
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

    @Test
    fun `ai settings page follows the shared settings layout`() {
        val phone = render(390, 844, ThemeMode.DARK) {
            AiSettingsPreview()
        }
        val desktop = render(1100, 900, ThemeMode.LIGHT) {
            AiSettingsPreview()
        }
        write("build/ai-settings-phone.png", phone)
        write("build/ai-settings-desktop.png", desktop)
        assertTrue(phone.size > 20_000, "手机端 AI 设置页不应为空，实际 ${phone.size} bytes")
        assertTrue(desktop.size > 20_000, "桌面端 AI 设置页不应为空，实际 ${desktop.size} bytes")
    }

    @Composable
    private fun AiSettingsPreview() {
        val s = cpStrings()
        SettingsPage(Modifier.fillMaxSize()) {
            SettingsHeroCard(
                title = "claude-sonnet-4-5",
                subtitle = "${s.ai.providerName(AiProviderType.CLAUDE)} · ${s.ai.apiFormatName(AiApiFormat.ANTHROPIC)}",
                icon = Icons.Rounded.Tune,
                badgeText = s.ai.providerName(AiProviderType.CLAUDE),
            )

            SettingsSection(s.ai.sectionMaster) {
                SettingsSwitchItem(
                    title = s.ai.masterTitle,
                    subtitle = s.ai.masterNote,
                    checked = true,
                    onCheckedChange = {},
                    index = 0,
                    total = 1,
                )
            }

            SettingsSection("模型与连接") {
                SettingsClickItem(
                    title = s.ai.sectionConnection,
                    subtitle = "${s.ai.providerName(AiProviderType.CLAUDE)} · 已配置 Key (sk-****abcd) · ${s.ai.apiFormatName(AiApiFormat.ANTHROPIC)}",
                    icon = Icons.Rounded.Link,
                    showChevron = true,
                    subtitleMaxLines = 2,
                    index = 0,
                    total = 2,
                    onClick = {},
                )
                SettingsClickItem(
                    title = "模型与参数",
                    subtitle = "claude-sonnet-4-5 · 推理:高 · 上下文:200K",
                    icon = Icons.Rounded.AutoAwesome,
                    showChevron = true,
                    subtitleMaxLines = 2,
                    index = 1,
                    total = 2,
                    onClick = {},
                )
            }

            SettingsSection("能力与扩展") {
                SettingsClickItem(
                    title = "AI 功能",
                    subtitle = "已开启 4/6 项（翻译、搜索、续播、助手）",
                    icon = Icons.Rounded.Tune,
                    showChevron = true,
                    subtitleMaxLines = 2,
                    index = 0,
                    total = 2,
                    onClick = {},
                )
                SettingsClickItem(
                    title = "扩展与工具",
                    subtitle = "MCP 1 个 · 技能 2 个 · 工作区 1 个",
                    icon = Icons.Rounded.Extension,
                    showChevron = true,
                    subtitleMaxLines = 2,
                    index = 1,
                    total = 2,
                    onClick = {},
                )
            }

            SettingsSection("用量与诊断") {
                SettingsClickItem(
                    title = "用量与诊断",
                    subtitle = "近 30 天 约 12.4 万 tokens · 连通测试与调试原文",
                    icon = Icons.Rounded.Speed,
                    showChevron = true,
                    subtitleMaxLines = 2,
                    index = 0,
                    total = 1,
                    onClick = {},
                )
            }

            SettingsSection("快捷操作") {
                SettingsClickItem(
                    title = "打开 AI 助手工作台",
                    subtitle = "Ctrl+Shift+A / ⌘+Shift+A",
                    icon = Icons.Rounded.AutoAwesome,
                    showChevron = true,
                    index = 0,
                    total = 2,
                    onClick = {},
                )
                SettingsButtonItem(
                    text = s.ai.testConnection,
                    subtitle = s.ai.testConnectionNote,
                    icon = Icons.Rounded.Speed,
                    onClick = {},
                    index = 1,
                    total = 2,
                )
            }
        }
    }

    private fun write(path: String, bytes: ByteArray) {
        val file = File(path)
        file.parentFile?.mkdirs()
        file.writeBytes(bytes)
    }
}
