package io.github.jcrabapple.hermesinbox.ui.reader

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.ClickableText
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.intellij.markdown.MarkdownElementTypes
import org.intellij.markdown.MarkdownTokenTypes
import org.intellij.markdown.ast.ASTNode
import org.intellij.markdown.ast.getTextInNode
import org.intellij.markdown.flavours.gfm.GFMFlavourDescriptor
import org.intellij.markdown.parser.MarkdownParser

sealed class MarkdownBlock {
    data class Heading(val level: Int, val text: String) : MarkdownBlock()
    data class Paragraph(val spans: List<InlineSpan>) : MarkdownBlock()
    data class CodeBlock(val code: String) : MarkdownBlock()
    data class Quote(val text: String) : MarkdownBlock()
    data class Bullet(val text: String) : MarkdownBlock()
    data object Divider : MarkdownBlock()
}

data class InlineSpan(
    val text: String,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val code: Boolean = false,
    val safeUrl: String? = null,
)

/**
 * Pure-Kotlin CommonMark + GFM AST parser for untrusted cron/agent Markdown bodies.
 *
 * Security invariants:
 * - Zero WebView, zero Html.fromHtml execution.
 * - Inline/block HTML tags are rendered strictly as literal text.
 * - Link clicks allow ONLY `http` and `https` schemes (blocks `javascript:`, `file:`, `content:`,
 *   `intent:`, AND internal `hermesinbox://` routes inside untrusted content).
 */
object SafeMarkdownParser {
    private val flavour = GFMFlavourDescriptor()
    private val ALLOWED_SCHEMES = setOf("http", "https")

    fun sanitizeExternalUrl(raw: String?): String? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        val scheme = trimmed.substringBefore(':', missingDelimiterValue = "").lowercase()
        if (scheme !in ALLOWED_SCHEMES) return null
        val parsed = runCatching { Uri.parse(trimmed) }.getOrNull() ?: return null
        return if (parsed.scheme?.lowercase() in ALLOWED_SCHEMES && !parsed.host.isNullOrBlank()) trimmed else null
    }

    fun parseBlocks(markdown: String): List<MarkdownBlock> {
        if (markdown.isBlank()) return emptyList()
        val tree = MarkdownParser(flavour).buildMarkdownTreeFromString(markdown)
        val out = mutableListOf<MarkdownBlock>()
        for (child in tree.children) {
            when (child.type) {
                MarkdownElementTypes.ATX_1, MarkdownElementTypes.SETEXT_1 ->
                    out.add(MarkdownBlock.Heading(1, stripHeadingMarkers(child.getTextInNode(markdown).toString())))
                MarkdownElementTypes.ATX_2, MarkdownElementTypes.SETEXT_2 ->
                    out.add(MarkdownBlock.Heading(2, stripHeadingMarkers(child.getTextInNode(markdown).toString())))
                MarkdownElementTypes.ATX_3, MarkdownElementTypes.ATX_4,
                MarkdownElementTypes.ATX_5, MarkdownElementTypes.ATX_6 ->
                    out.add(MarkdownBlock.Heading(3, stripHeadingMarkers(child.getTextInNode(markdown).toString())))
                MarkdownElementTypes.CODE_FENCE, MarkdownElementTypes.CODE_BLOCK -> {
                    val raw = child.getTextInNode(markdown).toString()
                    val cleaned = raw.lines()
                        .dropWhile { it.trimStart().startsWith("```") || it.trimStart().startsWith("~~~") }
                        .dropLastWhile { it.trimStart().startsWith("```") || it.trimStart().startsWith("~~~") }
                        .joinToString("\n")
                    out.add(MarkdownBlock.CodeBlock(cleaned))
                }
                MarkdownElementTypes.BLOCK_QUOTE -> {
                    val txt = child.getTextInNode(markdown).toString()
                        .lines().joinToString("\n") { it.trimStart().removePrefix(">").trimStart() }
                    out.add(MarkdownBlock.Quote(txt.trim()))
                }
                MarkdownElementTypes.UNORDERED_LIST, MarkdownElementTypes.ORDERED_LIST -> {
                    for (item in child.children) {
                        if (item.type == MarkdownElementTypes.LIST_ITEM) {
                            val txt = item.getTextInNode(markdown).toString().trim()
                                .replaceFirst(Regex("""^([\-*+]|\d+[.)])\s+"""), "")
                            if (txt.isNotBlank()) out.add(MarkdownBlock.Bullet(txt))
                        }
                    }
                }
                MarkdownTokenTypes.HORIZONTAL_RULE -> out.add(MarkdownBlock.Divider)
                MarkdownElementTypes.HTML_BLOCK -> {
                    // Render untrusted HTML strictly as literal escaped text.
                    out.add(MarkdownBlock.Paragraph(listOf(InlineSpan(child.getTextInNode(markdown).toString().trim()))))
                }
                MarkdownElementTypes.PARAGRAPH -> {
                    val spans = parseInlineSpans(child, markdown)
                    if (spans.isNotEmpty()) out.add(MarkdownBlock.Paragraph(spans))
                }
                else -> {
                    val txt = child.getTextInNode(markdown).toString().trim()
                    if (txt.isNotEmpty()) out.add(MarkdownBlock.Paragraph(listOf(InlineSpan(txt))))
                }
            }
        }
        return out
    }

    private fun stripHeadingMarkers(raw: String): String =
        raw.trim().trimStart('#').trim()

    private fun parseInlineSpans(node: ASTNode, source: String): List<InlineSpan> {
        val out = mutableListOf<InlineSpan>()
        fun walk(n: ASTNode, bold: Boolean, italic: Boolean) {
            when (n.type) {
                MarkdownElementTypes.STRONG -> n.children.forEach {
                    if (it.type != MarkdownTokenTypes.EMPH) walk(it, true, italic)
                }
                MarkdownElementTypes.EMPH -> n.children.forEach {
                    if (it.type != MarkdownTokenTypes.EMPH) walk(it, bold, true)
                }
                MarkdownElementTypes.CODE_SPAN -> {
                    val txt = n.getTextInNode(source).toString().trim('`')
                    out.add(InlineSpan(txt, bold = bold, italic = italic, code = true))
                }
                MarkdownElementTypes.INLINE_LINK -> {
                    val label = n.children.firstOrNull { it.type == MarkdownElementTypes.LINK_TEXT }
                        ?.getTextInNode(source)?.toString()?.trim('[', ']') ?: ""
                    val dest = n.children.firstOrNull { it.type == MarkdownElementTypes.LINK_DESTINATION }
                        ?.getTextInNode(source)?.toString()
                    val safe = sanitizeExternalUrl(dest)
                    out.add(InlineSpan(label.ifBlank { dest.orEmpty() }, bold = bold, italic = italic, safeUrl = safe))
                }
                else -> {
                    if (n.children.isEmpty()) {
                        out.add(InlineSpan(n.getTextInNode(source).toString(), bold = bold, italic = italic))
                    } else {
                        n.children.forEach { walk(it, bold, italic) }
                    }
                }
            }
        }
        walk(node, bold = false, italic = false)
        return out
    }
}

@Suppress("DEPRECATION")
@Composable
fun MarkdownBlockItem(
    block: MarkdownBlock,
    onOpenUrl: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    when (block) {
        is MarkdownBlock.Heading -> {
            val style = when (block.level) {
                1 -> MaterialTheme.typography.titleLarge
                2 -> MaterialTheme.typography.titleMedium
                else -> MaterialTheme.typography.titleSmall
            }
            Text(
                text = block.text,
                style = style,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp),
            )
        }
        is MarkdownBlock.Paragraph -> {
            val linkColor = MaterialTheme.colorScheme.primary
            val codeBg = MaterialTheme.colorScheme.surfaceContainerHigh
            val annotated: AnnotatedString = buildAnnotatedString {
                for (span in block.spans) {
                    val start = length
                    append(span.text)
                    val end = length
                    if (span.bold) addStyle(SpanStyle(fontWeight = FontWeight.SemiBold), start, end)
                    if (span.italic) addStyle(SpanStyle(fontStyle = FontStyle.Italic), start, end)
                    if (span.code) addStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = codeBg), start, end)
                    if (span.safeUrl != null) {
                        addStyle(SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline), start, end)
                        addStringAnnotation(tag = "URL", annotation = span.safeUrl, start = start, end = end)
                    }
                }
            }
            ClickableText(
                text = annotated,
                style = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                modifier = modifier.fillMaxWidth().padding(vertical = 3.dp),
                onClick = { offset ->
                    annotated.getStringAnnotations(tag = "URL", start = offset, end = offset)
                        .firstOrNull()?.let { onOpenUrl(it.item) }
                },
            )
        }
        is MarkdownBlock.CodeBlock -> {
            Column(
                modifier = modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .horizontalScroll(rememberScrollState())
                    .padding(12.dp),
            ) {
                Text(
                    text = block.code,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
        is MarkdownBlock.Quote -> {
            Column(
                modifier = modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 10.dp),
            ) {
                Text(
                    text = block.text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        is MarkdownBlock.Bullet -> {
            Column(
                verticalArrangement = Arrangement.Center,
                modifier = modifier.fillMaxWidth().padding(start = 10.dp, top = 2.dp, bottom = 2.dp),
            ) {
                Text(
                    text = "•  ${block.text}",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
        MarkdownBlock.Divider -> HorizontalDivider(
            modifier = modifier.padding(vertical = 8.dp),
            color = MaterialTheme.colorScheme.outlineVariant,
        )
    }
}
