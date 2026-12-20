package com.example.chat

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.ChatHapticCue
import com.example.core.performChatHaptic
import com.example.places.LocalPlacesRepository
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.myraColors

private sealed interface MarkdownBlock {
    data class TextBlock(val lines: List<String>) : MarkdownBlock
    data class CodeBlock(val language: String, val code: String) : MarkdownBlock
}

@Composable
fun MarkdownMessageText(
    markdown: String,
    markdownEnabled: Boolean,
    textColor: Color,
    modifier: Modifier = Modifier,
    hapticEnabled: Boolean = true
) {
    if (!markdownEnabled) {
        Text(
            text = markdown,
            style = MaterialTheme.typography.bodyLarge,
            color = textColor,
            modifier = modifier
        )
        return
    }

    val blocks = remember(markdown) { parseMarkdownBlocks(markdown) }
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        blocks.forEach { block ->
            when (block) {
                is MarkdownBlock.CodeBlock -> CodeBlockCard(
                    language = block.language,
                    code = block.code,
                    hapticEnabled = hapticEnabled
                )
                is MarkdownBlock.TextBlock -> {
                    block.lines.forEach { line ->
                        MarkdownLine(line = line, textColor = textColor)
                    }
                }
            }
        }
    }
}

@Composable
private fun MarkdownLine(line: String, textColor: Color) {
    val context = LocalContext.current
    val trimmed = line.trimStart()
    val myra = MaterialTheme.myraColors
    val codeBg = MaterialTheme.colorScheme.primaryContainer
    val accent = myra.accentPrimary
    when {
        trimmed.isBlank() -> Spacer(modifier = Modifier.height(2.dp))
        trimmed.startsWith("### ") -> Text(
            text = buildInlineAnnotated(trimmed.removePrefix("### "), codeBg, accent, context),
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            color = textColor
        )
        trimmed.startsWith("## ") -> Text(
            text = buildInlineAnnotated(trimmed.removePrefix("## "), codeBg, accent, context),
            style = MaterialTheme.typography.titleLarge,
            color = textColor
        )
        trimmed.startsWith("# ") -> Text(
            text = buildInlineAnnotated(trimmed.removePrefix("# "), codeBg, accent, context),
            style = MaterialTheme.typography.headlineMedium,
            color = textColor
        )
        trimmed.startsWith("> ") -> {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .drawBehind {
                        drawLine(
                            color = accent,
                            start = Offset(0f, 0f),
                            end = Offset(0f, size.height),
                            strokeWidth = 3.dp.toPx()
                        )
                    }
                    .padding(start = 10.dp, top = 2.dp, bottom = 2.dp)
            ) {
                Text(
                    text = buildInlineAnnotated(trimmed.removePrefix("> "), codeBg, accent, context),
                    style = MaterialTheme.typography.bodyLarge.copy(fontStyle = FontStyle.Italic),
                    color = textColor.copy(alpha = 0.88f)
                )
            }
        }
        trimmed.startsWith("- ") || trimmed.startsWith("* ") -> {
            Row(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "•",
                    style = MaterialTheme.typography.bodyLarge,
                    color = accent,
                    modifier = Modifier.padding(end = 8.dp)
                )
                Text(
                    text = buildInlineAnnotated(trimmed.drop(2), codeBg, accent, context),
                    style = MaterialTheme.typography.bodyLarge,
                    color = textColor
                )
            }
        }
        else -> {
            val numberedMatch = Regex("^(\\d+\\.)\\s+(.*)$").find(trimmed)
            if (numberedMatch != null) {
                Row(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = numberedMatch.groupValues[1],
                        style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = accent,
                        modifier = Modifier.padding(end = 8.dp)
                    )
                    Text(
                        text = buildInlineAnnotated(numberedMatch.groupValues[2], codeBg, accent, context),
                        style = MaterialTheme.typography.bodyLarge,
                        color = textColor
                    )
                }
            } else {
                Text(
                    text = buildInlineAnnotated(line, codeBg, accent, context),
                    style = MaterialTheme.typography.bodyLarge,
                    color = textColor
                )
            }
        }
    }
}

@Composable
private fun CodeBlockCard(
    language: String,
    code: String,
    hapticEnabled: Boolean
) {
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val view = LocalView.current
    val composeHaptic = LocalHapticFeedback.current
    val myra = MaterialTheme.myraColors

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = myra.codeBlockSurface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(myra.codeBlockHeader)
                    .padding(horizontal = 12.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = language.ifBlank { "code" }.uppercase(),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xFF7DD3FC)
                )
                IconButton(
                    onClick = {
                        performChatHaptic(view, composeHaptic, ChatHapticCue.LIGHT_TAP, hapticEnabled)
                        clipboard.setText(AnnotatedString(code))
                        Toast.makeText(context, "Code copied", Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = "Copy code block",
                        tint = Color(0xFF94A3B8),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(12.dp)
            ) {
                Text(
                    text = code,
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                    color = myra.codeBlockText
                )
            }
        }
    }
}

private fun parseMarkdownBlocks(input: String): List<MarkdownBlock> {
    val lines = input.lines()
    val blocks = mutableListOf<MarkdownBlock>()
    val currentText = mutableListOf<String>()
    val currentCode = mutableListOf<String>()
    var inCode = false
    var codeLang = ""

    fun flushText() {
        if (currentText.isNotEmpty()) {
            blocks.add(MarkdownBlock.TextBlock(currentText.toList()))
            currentText.clear()
        }
    }

    lines.forEach { rawLine ->
        val trimmed = rawLine.trimStart()
        if (trimmed.startsWith("```")) {
            if (!inCode) {
                flushText()
                inCode = true
                codeLang = trimmed.removePrefix("```").trim()
            } else {
                blocks.add(MarkdownBlock.CodeBlock(codeLang, currentCode.joinToString("\n")))
                currentCode.clear()
                codeLang = ""
                inCode = false
            }
        } else if (inCode) {
            currentCode.add(rawLine)
        } else {
            currentText.add(rawLine)
        }
    }

    if (inCode) {
        blocks.add(MarkdownBlock.CodeBlock(codeLang, currentCode.joinToString("\n")))
    }
    flushText()
    return blocks
}

private fun openSafeExternalLink(context: Context, rawUrl: String) {
    val safeUrl = LocalPlacesRepository.sanitizeHttpUrl(rawUrl)
    if (safeUrl.isBlank()) {
        Toast.makeText(context, "Invalid or unsupported link.", Toast.LENGTH_SHORT).show()
        return
    }
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(safeUrl)))
    }.onFailure {
        Toast.makeText(context, "Could not open link on this device.", Toast.LENGTH_SHORT).show()
    }
}

private fun buildInlineAnnotated(
    text: String,
    codeBg: Color,
    codeFg: Color,
    context: Context
): AnnotatedString {
    val linkStyles = TextLinkStyles(
        style = SpanStyle(
            color = codeFg,
            textDecoration = TextDecoration.Underline,
            fontWeight = FontWeight.Medium
        )
    )
    return buildAnnotatedString {
        var i = 0
        while (i < text.length) {
            when {
                // Markdown link: [Label](https://example.com)
                text[i] == '[' -> {
                    val closeBracket = text.indexOf(']', i + 1)
                    if (closeBracket > i + 1 && closeBracket + 1 < text.length && text[closeBracket + 1] == '(') {
                        val closeParen = text.indexOf(')', closeBracket + 2)
                        if (closeParen > closeBracket + 2) {
                            val label = text.substring(i + 1, closeBracket)
                            val rawUrl = text.substring(closeBracket + 2, closeParen).trim()
                            val safeUrl = LocalPlacesRepository.sanitizeHttpUrl(rawUrl)
                            if (safeUrl.isNotBlank()) {
                                pushLink(
                                    LinkAnnotation.Url(
                                        url = safeUrl,
                                        styles = linkStyles,
                                        linkInteractionListener = { openSafeExternalLink(context, safeUrl) }
                                    )
                                )
                                append(label)
                                pop()
                            } else {
                                append(label)
                            }
                            i = closeParen + 1
                            continue
                        }
                    }
                    append('[')
                    i++
                }
                // Bare http:// or https:// URL
                text.startsWith("https://", i) || text.startsWith("http://", i) -> {
                    var end = i
                    while (end < text.length && !text[end].isWhitespace() && text[end] != ')' && text[end] != ']' && text[end] != '<' && text[end] != '>') {
                        end++
                    }
                    val rawCandidate = text.substring(i, end).trimEnd('.', ',', ';', ':', '!', '?')
                    val trailing = text.substring(i + rawCandidate.length, end)
                    val safeUrl = LocalPlacesRepository.sanitizeHttpUrl(rawCandidate)
                    if (safeUrl.isNotBlank()) {
                        pushLink(
                            LinkAnnotation.Url(
                                url = safeUrl,
                                styles = linkStyles,
                                linkInteractionListener = { openSafeExternalLink(context, safeUrl) }
                            )
                        )
                        append(rawCandidate)
                        pop()
                    } else {
                        append(rawCandidate)
                    }
                    append(trailing)
                    i = end
                }
                text.startsWith("**", i) -> {
                    val end = text.indexOf("**", i + 2)
                    if (end > i + 2) {
                        val content = text.substring(i + 2, end)
                        pushStyle(SpanStyle(fontWeight = FontWeight.Bold))
                        append(content)
                        pop()
                        i = end + 2
                    } else {
                        append("**")
                        i += 2
                    }
                }
                text[i] == '`' -> {
                    val end = text.indexOf('`', i + 1)
                    if (end > i + 1) {
                        val content = text.substring(i + 1, end)
                        pushStyle(
                            SpanStyle(
                                fontFamily = FontFamily.Monospace,
                                background = codeBg.copy(alpha = 0.7f),
                                color = codeFg
                            )
                        )
                        append(" $content ")
                        pop()
                        i = end + 1
                    } else {
                        append('`')
                        i++
                    }
                }
                text[i] == '*' && (i + 1 < text.length && text[i + 1] != ' ') -> {
                    val end = text.indexOf('*', i + 1)
                    if (end > i + 1) {
                        val content = text.substring(i + 1, end)
                        pushStyle(SpanStyle(fontStyle = FontStyle.Italic))
                        append(content)
                        pop()
                        i = end + 1
                    } else {
                        append('*')
                        i++
                    }
                }
                else -> {
                    append(text[i])
                    i++
                }
            }
        }
    }
}
