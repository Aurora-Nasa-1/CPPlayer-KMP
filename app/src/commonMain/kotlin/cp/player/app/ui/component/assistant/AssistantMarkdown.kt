package cp.player.app.ui.component.assistant

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import cp.player.app.ui.util.UiEvents

private sealed interface MdBlock {
    data class Heading(val level: Int, val text: String) : MdBlock
    data class Paragraph(val text: String) : MdBlock
    data class CodeBlock(val language: String, val code: String) : MdBlock
    data class BulletItem(val marker: String, val text: String) : MdBlock
    data class Quote(val text: String) : MdBlock
    data object Divider : MdBlock
}

/** 轻量跨平台纯 Compose Markdown 渲染器（标题 / 列表 / 引用 / 代码块 / 行内样式）。 */
@Composable
internal fun AssistantMarkdown(
    markdown: String,
    modifier: Modifier = Modifier,
) {
    val blocks = remember(markdown) { parseMarkdownBlocks(markdown) }
    val clipboard = LocalClipboardManager.current
    val cs = MaterialTheme.colorScheme
    val typo = MaterialTheme.typography

    SelectionContainer(modifier = modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            blocks.forEach { block ->
                when (block) {
                    is MdBlock.Heading -> {
                        val style = when (block.level) {
                            1 -> typo.titleLarge
                            2 -> typo.titleMedium
                            else -> typo.titleSmall
                        }
                        Text(
                            text = parseInlineMarkdown(block.text, cs.primary, cs.surfaceContainerHighest),
                            style = style.copy(fontWeight = FontWeight.SemiBold),
                            color = cs.onSurface,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                    is MdBlock.Paragraph -> {
                        Text(
                            text = parseInlineMarkdown(block.text, cs.primary, cs.surfaceContainerHighest),
                            style = typo.bodyMedium,
                            color = cs.onSurface,
                        )
                    }
                    is MdBlock.BulletItem -> {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Text(
                                text = block.marker,
                                style = typo.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = cs.primary,
                            )
                            Text(
                                text = parseInlineMarkdown(block.text, cs.primary, cs.surfaceContainerHighest),
                                style = typo.bodyMedium,
                                color = cs.onSurface,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    is MdBlock.Quote -> {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(cs.surfaceContainerHigh.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(3.dp)
                                    .padding(vertical = 2.dp)
                                    .background(cs.primary.copy(alpha = 0.7f), RoundedCornerShape(2.dp)),
                            )
                            Text(
                                text = parseInlineMarkdown(block.text, cs.primary, cs.surfaceContainerHighest),
                                style = typo.bodyMedium.copy(fontStyle = FontStyle.Italic),
                                color = cs.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    is MdBlock.CodeBlock -> {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = cs.surfaceContainerHighest,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(cs.surfaceContainerHigh)
                                        .padding(start = 12.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = block.language.ifBlank { "code" },
                                        style = typo.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                        color = cs.onSurfaceVariant,
                                    )
                                    IconButton(
                                        onClick = {
                                            clipboard.setText(AnnotatedString(block.code))
                                            UiEvents.notify("已复制代码")
                                        },
                                        modifier = Modifier.size(28.dp),
                                    ) {
                                        Icon(
                                            Icons.Rounded.ContentCopy,
                                            contentDescription = "复制代码",
                                            modifier = Modifier.size(14.dp),
                                            tint = cs.onSurfaceVariant,
                                        )
                                    }
                                }
                                Text(
                                    text = block.code,
                                    style = typo.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                    color = cs.onSurface,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState())
                                        .padding(12.dp),
                                )
                            }
                        }
                    }
                    MdBlock.Divider -> HorizontalDivider(
                        color = cs.outlineVariant.copy(alpha = 0.5f),
                        modifier = Modifier.padding(vertical = 4.dp),
                    )
                }
            }
        }
    }
}

private fun parseMarkdownBlocks(raw: String): List<MdBlock> {
    val lines = raw.replace("\r\n", "\n").split('\n')
    val blocks = ArrayList<MdBlock>()
    val para = StringBuilder()
    var inCode = false
    var codeLang = ""
    val codeBuf = StringBuilder()

    fun flushPara() {
        val text = para.toString().trim()
        if (text.isNotEmpty()) blocks += MdBlock.Paragraph(text)
        para.clear()
    }

    for (line in lines) {
        val trimmed = line.trim()
        if (trimmed.startsWith("```")) {
            if (!inCode) {
                flushPara()
                inCode = true
                codeLang = trimmed.removePrefix("```").trim()
                codeBuf.clear()
            } else {
                blocks += MdBlock.CodeBlock(codeLang, codeBuf.toString().trimEnd('\n'))
                inCode = false
                codeLang = ""
            }
            continue
        }
        if (inCode) {
            codeBuf.append(line).append('\n')
            continue
        }
        when {
            trimmed.isEmpty() -> flushPara()
            trimmed == "---" || trimmed == "***" -> {
                flushPara()
                blocks += MdBlock.Divider
            }
            trimmed.startsWith("### ") -> {
                flushPara()
                blocks += MdBlock.Heading(3, trimmed.removePrefix("### ").trim())
            }
            trimmed.startsWith("## ") -> {
                flushPara()
                blocks += MdBlock.Heading(2, trimmed.removePrefix("## ").trim())
            }
            trimmed.startsWith("# ") -> {
                flushPara()
                blocks += MdBlock.Heading(1, trimmed.removePrefix("# ").trim())
            }
            trimmed.startsWith("> ") -> {
                flushPara()
                blocks += MdBlock.Quote(trimmed.removePrefix("> ").trim())
            }
            trimmed.startsWith("- ") || trimmed.startsWith("* ") || trimmed.startsWith("• ") -> {
                flushPara()
                blocks += MdBlock.BulletItem("•", trimmed.drop(2).trim())
            }
            Regex("^\\d+[.)]\\s+.*").matches(trimmed) -> {
                flushPara()
                val marker = trimmed.substringBefore(' ')
                val body = trimmed.substringAfter(' ').trim()
                blocks += MdBlock.BulletItem(marker, body)
            }
            else -> {
                if (para.isNotEmpty()) para.append('\n')
                para.append(line)
            }
        }
    }
    if (inCode) {
        blocks += MdBlock.CodeBlock(codeLang, codeBuf.toString().trimEnd('\n'))
    }
    flushPara()
    return blocks
}

private fun parseInlineMarkdown(
    text: String,
    accent: androidx.compose.ui.graphics.Color,
    codeBg: androidx.compose.ui.graphics.Color,
): AnnotatedString = buildAnnotatedString {
    var i = 0
    while (i < text.length) {
        when {
            text.startsWith("**", i) -> {
                val end = text.indexOf("**", i + 2)
                if (end > i + 2) {
                    withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) {
                        append(text.substring(i + 2, end))
                    }
                    i = end + 2
                } else {
                    append("**"); i += 2
                }
            }
            text[i] == '`' -> {
                val end = text.indexOf('`', i + 1)
                if (end > i + 1) {
                    withStyle(
                        SpanStyle(
                            fontFamily = FontFamily.Monospace,
                            background = codeBg,
                            color = accent,
                        ),
                    ) {
                        append(" ${text.substring(i + 1, end)} ")
                    }
                    i = end + 1
                } else {
                    append('`'); i++
                }
            }
            text[i] == '*' && (i + 1 < text.length && text[i + 1] != ' ') -> {
                val end = text.indexOf('*', i + 1)
                if (end > i + 1) {
                    withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                        append(text.substring(i + 1, end))
                    }
                    i = end + 1
                } else {
                    append('*'); i++
                }
            }
            else -> {
                append(text[i]); i++
            }
        }
    }
}
