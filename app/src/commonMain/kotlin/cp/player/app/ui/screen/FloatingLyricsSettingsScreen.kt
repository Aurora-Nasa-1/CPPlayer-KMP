package cp.player.app.ui.screen

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AlignHorizontalCenter
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cp.player.app.i18n.FloatingLyricsStrings
import cp.player.app.i18n.floatingLyricsStrings
import cp.player.app.lyrics.floating.FloatingLyricsAlignment
import cp.player.app.lyrics.floating.FloatingLyricsColorPreset
import cp.player.app.lyrics.floating.FloatingLyricsConfig
import cp.player.app.lyrics.floating.FloatingLyricsController
import cp.player.app.lyrics.floating.FloatingLyricsPlatformControl
import cp.player.app.lyrics.floating.FloatingLyricsRenderHelper
import cp.player.app.lyrics.floating.FloatingLyricsSecondaryMode
import cp.player.app.lyrics.floating.resolveHighlightColor
import cp.player.app.platform.permissionRevision
import cp.player.app.ui.component.CpRouteScaffold
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.CpTextReveal
import cp.player.app.ui.component.SettingsClickItem
import cp.player.app.ui.component.SettingsDynamicSection
import cp.player.app.ui.component.SettingsHeroCard
import cp.player.app.ui.component.SettingsNote
import cp.player.app.ui.component.SettingsPage
import cp.player.app.ui.component.SettingsSection
import cp.player.app.ui.component.SettingsSegmentedItem
import cp.player.app.ui.component.SettingsSliderItem
import cp.player.app.ui.component.SettingsSwitchItem
import cp.player.app.ui.navigation.LocalAppNavigator
import cp.player.app.ui.navigation.RoutePage
import cp.player.app.ui.util.UiEvents
import cp.player.core.playback.SyncedLyricLine
import kotlin.math.roundToInt

/**
 * 桌面 / 悬浮歌词设置页（桌面端与 Android 共用）。
 *
 * 顶部附带实时效果预览卡片，修改字号、透明度、颜色、对齐、副行或阴影后立即所见即所得。
 */
class FloatingLyricsSettingsScreen : RoutePage {
    @Composable
    override fun Content() {
        val navigator = LocalAppNavigator.current
        val s = floatingLyricsStrings()
        val config by FloatingLyricsController.configFlow.collectAsState()
        val hasPermission by FloatingLyricsController.hasPermissionFlow.collectAsState()
        val permRev by permissionRevision.collectAsState()
        val isDesktop = FloatingLyricsPlatformControl.isDesktopWindow
        val needsPermission = FloatingLyricsPlatformControl.requiresOverlayPermission

        LaunchedEffect(Unit) {
            FloatingLyricsController.ensureLoaded()
        }
        LaunchedEffect(permRev) {
            FloatingLyricsController.refreshPermission()
        }

        CpRouteScaffold(
            title = s.screenTitle,
            onBack = { navigator.pop() },
        ) { pageModifier ->
            SettingsPage(pageModifier) {
                SettingsHeroCard(
                    title = s.screenTitle,
                    subtitle = if (isDesktop) s.heroSubtitleDesktop else s.heroSubtitleAndroid,
                    icon = Icons.Filled.Lyrics,
                )

                // 实时效果预览
                FloatingLyricsPreviewCard(
                    config = config,
                    s = s,
                )

                // Android 悬浮窗权限引导
                if (needsPermission && !hasPermission) {
                    SettingsSection(s.permissionTitle) {
                        SettingsClickItem(
                            title = s.permissionAction,
                            subtitle = s.permissionSubtitle,
                            index = 0,
                            total = 1,
                            onClick = { FloatingLyricsController.requestOverlayPermission() },
                        )
                    }
                }

                // 1. 基础控制
                SettingsDynamicSection(s.sectionBasic) {
                    item { index, total ->
                        SettingsSwitchItem(
                            title = s.enableTitle,
                            subtitle = if (isDesktop) s.enableSubtitleDesktop else s.enableSubtitleAndroid,
                            checked = config.enabled,
                            onCheckedChange = { enabled ->
                                FloatingLyricsController.setEnabled(enabled)
                            },
                            icon = Icons.Filled.Lyrics,
                            index = index,
                            total = total,
                        )
                    }
                    item { index, total ->
                        SettingsSwitchItem(
                            title = s.lockTitle,
                            subtitle = if (isDesktop) s.lockSubtitleDesktop else s.lockSubtitleAndroid,
                            checked = config.locked,
                            onCheckedChange = FloatingLyricsController::setLocked,
                            icon = Icons.Filled.Lock,
                            index = index,
                            total = total,
                        )
                    }
                    if (isDesktop) {
                        item { index, total ->
                            SettingsSwitchItem(
                                title = s.alwaysOnTopTitle,
                                subtitle = s.alwaysOnTopSubtitle,
                                checked = config.alwaysOnTop,
                                onCheckedChange = FloatingLyricsController::setAlwaysOnTop,
                                icon = Icons.Filled.PushPin,
                                index = index,
                                total = total,
                            )
                        }
                    }
                    item { index, total ->
                        SettingsSwitchItem(
                            title = s.hideWhenPausedTitle,
                            subtitle = s.hideWhenPausedSubtitle,
                            checked = config.hideWhenPaused,
                            onCheckedChange = { hide ->
                                FloatingLyricsController.update { it.copy(hideWhenPaused = hide) }
                            },
                            icon = Icons.Filled.VisibilityOff,
                            index = index,
                            total = total,
                        )
                    }
                    item { index, total ->
                        SettingsClickItem(
                            title = s.resetPositionTitle,
                            subtitle = s.resetPositionSubtitle,
                            icon = Icons.Filled.RestartAlt,
                            index = index,
                            total = total,
                            onClick = {
                                FloatingLyricsController.resetPosition()
                                UiEvents.notify(s.resetPositionDone)
                            },
                        )
                    }
                }

                // 2. 内容与动效
                SettingsDynamicSection(s.sectionContent) {
                    item { index, total ->
                        SettingsSegmentedItem(
                            title = s.secondaryModeTitle,
                            options = listOf(
                                s.secondaryNone,
                                s.secondaryTranslation,
                                s.secondaryRomanization,
                                s.secondaryNextLine,
                            ),
                            selectedIndex = config.secondaryMode.ordinal,
                            onSelect = { idx ->
                                FloatingLyricsSecondaryMode.entries.getOrNull(idx)?.let { mode ->
                                    FloatingLyricsController.update { it.copy(secondaryMode = mode) }
                                }
                            },
                            index = index,
                            total = total,
                        )
                    }
                    item { index, total ->
                        SettingsSwitchItem(
                            title = s.karaokeTitle,
                            subtitle = s.karaokeSubtitle,
                            checked = config.karaokeEnabled,
                            onCheckedChange = { enabled ->
                                FloatingLyricsController.update { it.copy(karaokeEnabled = enabled) }
                            },
                            icon = Icons.Filled.Subtitles,
                            index = index,
                            total = total,
                        )
                    }
                }

                // 3. 外观样式
                SettingsDynamicSection(s.sectionAppearance) {
                    item { index, total ->
                        FloatSettingSlider(
                            title = s.fontSizeTitle,
                            value = config.fontSizeSp,
                            range = FloatingLyricsConfig.MIN_FONT_SIZE_SP..FloatingLyricsConfig.MAX_FONT_SIZE_SP,
                            label = { s.fontSizeValue(it.roundToInt()) },
                            onCommit = { v ->
                                FloatingLyricsController.update { it.copy(fontSizeSp = v.roundToInt().toFloat()) }
                            },
                            index = index,
                            total = total,
                        )
                    }
                    item { index, total ->
                        FloatSettingSlider(
                            title = s.backgroundOpacityTitle,
                            value = config.backgroundOpacity,
                            range = 0f..1f,
                            label = { s.percentValue((it * 100f).roundToInt()) },
                            onCommit = { v ->
                                FloatingLyricsController.update { it.copy(backgroundOpacity = v) }
                            },
                            index = index,
                            total = total,
                        )
                    }
                    item { index, total ->
                        FloatSettingSlider(
                            title = s.textOpacityTitle,
                            value = config.textOpacity,
                            range = FloatingLyricsConfig.MIN_TEXT_OPACITY..1f,
                            label = { s.percentValue((it * 100f).roundToInt()) },
                            onCommit = { v ->
                                FloatingLyricsController.update { it.copy(textOpacity = v) }
                            },
                            index = index,
                            total = total,
                        )
                    }
                    item { index, total ->
                        SettingsSegmentedItem(
                            title = s.alignmentTitle,
                            options = listOf(s.alignStart, s.alignCenter, s.alignEnd),
                            selectedIndex = config.alignment.ordinal,
                            onSelect = { idx ->
                                FloatingLyricsAlignment.entries.getOrNull(idx)?.let { align ->
                                    FloatingLyricsController.update { it.copy(alignment = align) }
                                }
                            },
                            index = index,
                            total = total,
                        )
                    }
                    item { index, total ->
                        ColorPresetRow(
                            title = s.colorPresetTitle,
                            selected = config.colorPreset,
                            s = s,
                            onSelect = { preset ->
                                FloatingLyricsController.update { it.copy(colorPreset = preset) }
                            },
                        )
                    }
                    item { index, total ->
                        SettingsSwitchItem(
                            title = s.shadowTitle,
                            subtitle = s.shadowSubtitle,
                            checked = config.showShadow,
                            onCheckedChange = { shadow ->
                                FloatingLyricsController.update { it.copy(showShadow = shadow) }
                            },
                            icon = Icons.Filled.AlignHorizontalCenter,
                            index = index,
                            total = total,
                        )
                    }
                }

                SettingsNote(if (isDesktop) s.tipUnlockDesktop else s.tipUnlockAndroid)
            }
        }
    }
}

@Composable
private fun FloatingLyricsPreviewCard(
    config: FloatingLyricsConfig,
    s: FloatingLyricsStrings,
) {
    val highlight = config.colorPreset
        .resolveHighlightColor(MaterialTheme.colorScheme.primary)
        .copy(alpha = config.textOpacity)
    val dim = Color.White.copy(alpha = 0.56f * config.textOpacity)
    val secondaryColor = Color.White.copy(alpha = 0.80f * config.textOpacity)
    val shadow = if (config.showShadow) {
        Shadow(
            color = Color.Black.copy(alpha = 0.85f),
            offset = Offset(0f, 2f),
            blurRadius = 6f,
        )
    } else {
        null
    }
    val textAlign = when (config.alignment) {
        FloatingLyricsAlignment.START -> TextAlign.Start
        FloatingLyricsAlignment.CENTER -> TextAlign.Center
        FloatingLyricsAlignment.END -> TextAlign.End
    }
    val horizontalAlign = when (config.alignment) {
        FloatingLyricsAlignment.START -> Alignment.Start
        FloatingLyricsAlignment.CENTER -> Alignment.CenterHorizontally
        FloatingLyricsAlignment.END -> Alignment.End
    }

    val samplePrimary = s.previewSamplePrimary
    val sampleWords = remember(samplePrimary) {
        val len = samplePrimary.length.coerceAtLeast(1)
        listOf(
            SyncedLyricLine.SyncedWord(
                text = samplePrimary,
                beginTime = 0L,
                endTime = len * 200L,
            ),
        )
    }
    val sampleAnnotated = remember(samplePrimary, sampleWords, highlight, dim, config.karaokeEnabled) {
        FloatingLyricsRenderHelper.buildKaraokeAnnotatedString(
            text = samplePrimary,
            words = sampleWords,
            positionMs = (samplePrimary.length * 116L),
            dim = dim,
            bright = highlight,
            karaokeEnabled = config.karaokeEnabled,
        )
    }

    val secondary = when (config.secondaryMode) {
        FloatingLyricsSecondaryMode.NONE -> ""
        FloatingLyricsSecondaryMode.TRANSLATION -> s.previewSampleTranslation
        FloatingLyricsSecondaryMode.ROMANIZATION -> s.previewSampleRomanization
        FloatingLyricsSecondaryMode.NEXT_LINE -> s.previewSampleNextLine
    }

    // 模拟桌面/壁纸渐变背景，方便直观评估透明度与阴影对比度。
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 120.dp)
                .background(
                    Brush.linearGradient(
                        colors = listOf(
                            Color(0xFF1E293B),
                            Color(0xFF334155),
                            Color(0xFF475569),
                        ),
                    ),
                )
                .padding(horizontal = 16.dp, vertical = 18.dp),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                color = if (config.backgroundOpacity <= 0.01f) {
                    Color.Transparent
                } else {
                    Color(0xFF101216).copy(alpha = config.backgroundOpacity)
                },
                border = if (config.backgroundOpacity > 0.05f) {
                    BorderStroke(1.dp, Color.White.copy(alpha = 0.14f))
                } else {
                    null
                },
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalAlignment = horizontalAlign,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    CpText(
                        text = sampleAnnotated,
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontSize = config.fontSizeSp.coerceIn(14f, 32f).sp,
                            lineHeight = config.fontSizeSp.coerceIn(14f, 32f).sp * 1.25f,
                            fontWeight = FontWeight.Bold,
                            textAlign = textAlign,
                            shadow = shadow,
                        ),
                        color = highlight,
                        maxLines = 1,
                        reveal = CpTextReveal.Marquee,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (secondary.isNotEmpty()) {
                        CpText(
                            text = secondary,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontSize = (config.fontSizeSp.coerceIn(14f, 32f) * 0.62f).coerceAtLeast(11f).sp,
                                textAlign = textAlign,
                                shadow = shadow,
                            ),
                            color = secondaryColor,
                            maxLines = 1,
                            reveal = CpTextReveal.Marquee,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FloatSettingSlider(
    title: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    label: (Float) -> String,
    onCommit: (Float) -> Unit,
    index: Int,
    total: Int,
) {
    var local by remember(value) { mutableFloatStateOf(value) }
    SettingsSliderItem(
        title = title,
        value = local,
        onValueChange = { local = it },
        valueRange = range,
        onValueChangeFinished = { onCommit(local) },
        valueLabel = label(local),
        index = index,
        total = total,
    )
}

@Composable
private fun ColorPresetRow(
    title: String,
    selected: FloatingLyricsColorPreset,
    s: FloatingLyricsStrings,
    onSelect: (FloatingLyricsColorPreset) -> Unit,
) {
    val themePrimary = MaterialTheme.colorScheme.primary
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        CpText(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FloatingLyricsColorPreset.entries.forEach { preset ->
                val color = preset.resolveHighlightColor(themePrimary)
                val isSelected = preset == selected
                val label = when (preset) {
                    FloatingLyricsColorPreset.THEME -> s.colorTheme
                    FloatingLyricsColorPreset.WHITE -> s.colorWhite
                    FloatingLyricsColorPreset.WARM -> s.colorWarm
                    FloatingLyricsColorPreset.MINT -> s.colorMint
                    FloatingLyricsColorPreset.ROSE -> s.colorRose
                    FloatingLyricsColorPreset.AMBER -> s.colorAmber
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onSelect(preset) }
                        .padding(vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Surface(
                        modifier = Modifier.size(28.dp),
                        shape = CircleShape,
                        color = color,
                        border = BorderStroke(
                            width = if (isSelected) 2.dp else 1.dp,
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.onSurface
                            } else {
                                MaterialTheme.colorScheme.outlineVariant
                            },
                        ),
                    ) {
                        if (isSelected) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Filled.Check,
                                    contentDescription = null,
                                    tint = Color(0xFF111827),
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                    CpText(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                    )
                }
            }
        }
    }
}
