package com.ilyk.agent.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.ClickableText
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ilyk.agent.FileUtils

private sealed class MdBlock {
    data class Code(val lang: String, val content: String) : MdBlock()
    data class Heading(val level: Int, val text: String) : MdBlock()
    data class Quote(val text: String) : MdBlock()
    data class ListItem(val bullet: String, val text: String) : MdBlock()
    data class Table(val headers: List<String>, val rows: List<List<String>>) : MdBlock()
    data class ImageBlock(val alt: String, val url: String) : MdBlock()
    data object Divider : MdBlock()
    data class Paragraph(val text: String) : MdBlock()
}

private fun parseMarkdownBlocks(raw: String): List<MdBlock> {
    val blocks = mutableListOf<MdBlock>()
    val lines = raw.replace("\r\n", "\n").split("\n")
    var i = 0
    val paraBuf = StringBuilder()

    fun flushPara() {
        val s = paraBuf.toString().trim()
        if (s.isNotEmpty()) blocks.add(MdBlock.Paragraph(s))
        paraBuf.clear()
    }

    while (i < lines.size) {
        val line = lines[i]
        val trimmed = line.trim()

        // Fenced code block
        if (trimmed.startsWith("```")) {
            flushPara()
            val lang = trimmed.removePrefix("```").trim()
            val codeBuf = StringBuilder()
            i++
            while (i < lines.size && !lines[i].trim().startsWith("```")) {
                if (codeBuf.isNotEmpty()) codeBuf.append("\n")
                codeBuf.append(lines[i])
                i++
            }
            blocks.add(MdBlock.Code(lang, codeBuf.toString()))
            i++
            continue
        }

        if (trimmed.isEmpty()) {
            flushPara()
            i++
            continue
        }

        // Horizontal rule
        if (Regex("^[-*_]{3,}$").matches(trimmed)) {
            flushPara()
            blocks.add(MdBlock.Divider)
            i++
            continue
        }

        // Standalone Markdown image ![alt](url)
        val imgMatch = Regex("^!\\[([^\\]]*)\\]\\(([^)]+)\\)$").find(trimmed)
        if (imgMatch != null) {
            flushPara()
            blocks.add(MdBlock.ImageBlock(imgMatch.groupValues[1].trim(), imgMatch.groupValues[2].trim()))
            i++
            continue
        }

        // Heading
        val hMatch = Regex("^(#{1,4})\\s+(.+)$").find(trimmed)
        if (hMatch != null) {
            flushPara()
            blocks.add(MdBlock.Heading(hMatch.groupValues[1].length, hMatch.groupValues[2].trim()))
            i++
            continue
        }

        // Blockquote
        if (trimmed.startsWith("> ")) {
            flushPara()
            val qBuf = StringBuilder()
            while (i < lines.size && lines[i].trim().startsWith(">")) {
                if (qBuf.isNotEmpty()) qBuf.append("\n")
                qBuf.append(lines[i].trim().removePrefix(">").trim())
                i++
            }
            blocks.add(MdBlock.Quote(qBuf.toString()))
            continue
        }

        // Markdown Table
        if (trimmed.contains("|") && i + 1 < lines.size && Regex("^\\|?[\\s:-]+\\|[\\s|:-]+$").matches(lines[i + 1].trim())) {
            flushPara()
            fun splitRow(r: String): List<String> = r.trim().trim('|').split("|").map { it.trim() }
            val headers = splitRow(trimmed)
            i += 2
            val rows = mutableListOf<List<String>>()
            while (i < lines.size && lines[i].trim().contains("|") && lines[i].trim().isNotEmpty()) {
                rows.add(splitRow(lines[i]))
                i++
            }
            blocks.add(MdBlock.Table(headers, rows))
            continue
        }

        // Unordered / Ordered list item
        val ulMatch = Regex("^[-*•]\\s+(.+)$").find(trimmed)
        if (ulMatch != null) {
            flushPara()
            blocks.add(MdBlock.ListItem("•", ulMatch.groupValues[1]))
            i++
            continue
        }
        val olMatch = Regex("^(\\d+\\.)\\s+(.+)$").find(trimmed)
        if (olMatch != null) {
            flushPara()
            blocks.add(MdBlock.ListItem(olMatch.groupValues[1], olMatch.groupValues[2]))
            i++
            continue
        }

        if (paraBuf.isNotEmpty()) paraBuf.append("\n")
        paraBuf.append(line)
        i++
    }
    flushPara()
    return blocks
}

private fun parseInlineMarkdown(text: String, palette: IlykPalette): AnnotatedString {
    return buildAnnotatedString {
        var i = 0
        val n = text.length
        while (i < n) {
            // Inline code `...`
            if (text[i] == '`') {
                val end = text.indexOf('`', i + 1)
                if (end > i + 1) {
                    pushStyle(
                        SpanStyle(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 13.sp,
                            background = palette.surfaceVariant,
                            color = palette.accent
                        )
                    )
                    append(" ${text.substring(i + 1, end)} ")
                    pop()
                    i = end + 1
                    continue
                }
            }
            // Bold **...**
            if (i + 1 < n && text[i] == '*' && text[i + 1] == '*') {
                val end = text.indexOf("**", i + 2)
                if (end > i + 2) {
                    pushStyle(SpanStyle(fontWeight = FontWeight.Bold))
                    append(text.substring(i + 2, end))
                    pop()
                    i = end + 2
                    continue
                }
            }
            // Strikethrough ~~...~~
            if (i + 1 < n && text[i] == '~' && text[i + 1] == '~') {
                val end = text.indexOf("~~", i + 2)
                if (end > i + 2) {
                    pushStyle(SpanStyle(textDecoration = TextDecoration.LineThrough, color = palette.textMuted))
                    append(text.substring(i + 2, end))
                    pop()
                    i = end + 2
                    continue
                }
            }
            // Link [label](url)
            if (text[i] == '[') {
                val closeBracket = text.indexOf("](", i + 1)
                if (closeBracket > i + 1) {
                    val closeParen = text.indexOf(')', closeBracket + 2)
                    if (closeParen > closeBracket + 2) {
                        val label = text.substring(i + 1, closeBracket)
                        val url = text.substring(closeBracket + 2, closeParen)
                        pushStringAnnotation(tag = "URL", annotation = url)
                        pushStyle(SpanStyle(color = palette.accent, textDecoration = TextDecoration.Underline, fontWeight = FontWeight.Medium))
                        append(label)
                        pop()
                        pop()
                        i = closeParen + 1
                        continue
                    }
                }
            }
            // Italic *...*
            if (text[i] == '*' && (i + 1 < n && text[i + 1] != ' ' && text[i + 1] != '*')) {
                val end = text.indexOf('*', i + 1)
                if (end > i + 1) {
                    pushStyle(SpanStyle(fontStyle = FontStyle.Italic))
                    append(text.substring(i + 1, end))
                    pop()
                    i = end + 1
                    continue
                }
            }
            append(text[i])
            i++
        }
    }
}

@Composable
fun MarkdownTextView(
    markdown: String,
    modifier: Modifier = Modifier,
    onPreviewHtml: ((String) -> Unit)? = null,
    onClickImage: ((String) -> Unit)? = null
) {
    val palette = LocalIlykPalette.current
    val context = LocalContext.current
    val blocks = remember(markdown) { parseMarkdownBlocks(markdown) }

    SelectionContainer {
        Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            blocks.forEach { block ->
                when (block) {
                    is MdBlock.ImageBlock -> {
                        AsyncChatImage(
                            src = block.url,
                            contentDescription = block.alt.ifBlank { "图片" },
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .border(1.dp, palette.border, RoundedCornerShape(10.dp))
                                .clickable { onClickImage?.invoke(block.url) }
                        )
                    }

                    is MdBlock.Heading -> {
                        val size = when (block.level) {
                            1 -> 19.sp
                            2 -> 17.sp
                            3 -> 15.5.sp
                            else -> 14.5.sp
                        }
                        Text(
                            text = parseInlineMarkdown(block.text, palette),
                            fontSize = size,
                            fontWeight = FontWeight.Bold,
                            color = palette.textPrimary,
                            lineHeight = (size.value * 1.35f).sp
                        )
                    }

                    is MdBlock.Paragraph -> {
                        val ann = remember(block.text, palette.isDark) { parseInlineMarkdown(block.text, palette) }
                        ClickableText(
                            text = ann,
                            style = TextStyle(color = palette.textPrimary, fontSize = 14.5.sp, lineHeight = 22.sp),
                            onClick = { offset ->
                                ann.getStringAnnotations("URL", offset, offset).firstOrNull()?.let { a ->
                                    try {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(a.item)))
                                    } catch (_: Exception) {}
                                }
                            }
                        )
                    }

                    is MdBlock.ListItem -> {
                        val ann = remember(block.text, palette.isDark) { parseInlineMarkdown(block.text, palette) }
                        Row(modifier = Modifier.fillMaxWidth().padding(start = 4.dp)) {
                            Text(
                                text = block.bullet,
                                color = palette.accent,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                modifier = Modifier.width(if (block.bullet.length > 2) 26.dp else 18.dp)
                            )
                            ClickableText(
                                text = ann,
                                style = TextStyle(color = palette.textPrimary, fontSize = 14.5.sp, lineHeight = 21.sp),
                                modifier = Modifier.weight(1f),
                                onClick = { offset ->
                                    ann.getStringAnnotations("URL", offset, offset).firstOrNull()?.let { a ->
                                        try {
                                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(a.item)))
                                        } catch (_: Exception) {}
                                    }
                                }
                            )
                        }
                    }

                    is MdBlock.Quote -> {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(palette.thinkBg)
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(3.dp)
                                    .height(36.dp)
                                    .background(palette.accent)
                            )
                            Text(
                                text = parseInlineMarkdown(block.text, palette),
                                color = palette.textSecondary,
                                fontSize = 13.5.sp,
                                lineHeight = 20.sp,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                            )
                        }
                    }

                    is MdBlock.Divider -> {
                        HorizontalDivider(color = palette.border, thickness = 1.dp)
                    }

                    is MdBlock.Table -> {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .clip(RoundedCornerShape(8.dp))
                                .border(1.dp, palette.border, RoundedCornerShape(8.dp))
                        ) {
                            Row(modifier = Modifier.background(palette.surfaceVariant)) {
                                block.headers.forEach { h ->
                                    Text(
                                        text = h,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 12.5.sp,
                                        color = palette.textPrimary,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp).width(120.dp)
                                    )
                                }
                            }
                            block.rows.forEach { row ->
                                HorizontalDivider(color = palette.border)
                                Row {
                                    row.forEach { cell ->
                                        Text(
                                            text = cell,
                                            fontSize = 12.5.sp,
                                            color = palette.textSecondary,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp).width(120.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    is MdBlock.Code -> {
                        val isHtml = block.lang.equals("html", true) || block.lang.equals("htm", true) || block.lang.equals("svg", true)
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(palette.codeBg)
                                .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(10.dp))
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(palette.codeHeader)
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = block.lang.ifBlank { "code" }.uppercase(),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color(0xFFB5AEC2),
                                    modifier = Modifier.weight(1f)
                                )
                                if (isHtml && onPreviewHtml != null) {
                                    CodeActionChip("预览") { onPreviewHtml(block.content) }
                                    Spacer(Modifier.width(6.dp))
                                }
                                CodeActionChip("复制") { FileUtils.copyToClipboard(context, block.content) }
                                Spacer(Modifier.width(6.dp))
                                CodeActionChip("保存") {
                                    val ext = FileUtils.CODE_EXT_MAP[block.lang.lowercase()] ?: "txt"
                                    FileUtils.saveTextToDownloads(context, "code-${System.currentTimeMillis()}.$ext", block.content)
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState())
                                    .padding(12.dp)
                            ) {
                                Text(
                                    text = block.content,
                                    color = palette.codeText,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 12.5.sp,
                                    lineHeight = 18.sp
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CodeActionChip(label: String, onClick: () -> Unit) {
    Text(
        text = label,
        fontSize = 11.sp,
        color = Color(0xFFE6E1EC),
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .border(1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 3.dp)
    )
}
