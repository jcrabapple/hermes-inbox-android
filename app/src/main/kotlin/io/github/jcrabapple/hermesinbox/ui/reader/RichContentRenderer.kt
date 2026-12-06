package io.github.jcrabapple.hermesinbox.ui.reader

import android.annotation.SuppressLint
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import java.io.ByteArrayInputStream
import org.intellij.markdown.flavours.gfm.GFMFlavourDescriptor
import org.intellij.markdown.html.HtmlGenerator
import org.intellij.markdown.parser.MarkdownParser

/**
 * Sanitizes untrusted HTML/CSS while preserving visual styling (email digests, `<style>` blocks,
 * inline `style="..."`, tables, cards, typography, SVG markup) and blocking script execution,
 * external network leaks, and unsafe link schemes.
 */
object SafeHtmlSanitizer {
    private val DANGEROUS_BLOCK_RE = Regex(
        """(?is)<\s*(script|iframe|object|embed|applet|base|form)\b[^>]*>.*?</\s*\1\s*>|<\s*(script|iframe|object|embed|applet|base|meta)\b[^>]*/?>"""
    )
    private val EXTERNAL_LINK_TAG_RE = Regex("""(?is)<\s*link\b[^>]*/?>""")
    private val EVENT_HANDLER_RE = Regex("""(?i)\s+on[a-z0-9_-]+\s*=\s*(?:"[^"]*"|'[^']*'|[^\s>]+)""")
    private val UNSAFE_ATTR_URL_RE = Regex(
        """(?i)(\b(?:href|src|xlink:href|action|formaction)\s*=\s*)(["']?)\s*(?:javascript|vbscript|file|content|intent|hermesinbox|data\s*:\s*text/html)\s*:[^"'\s>]*\2"""
    )
    private val CSS_IMPORT_RE = Regex("""(?is)@import\s+(?:url\([^)]*\)|"[^"]*"|'[^']*')[^;]*;?""")
    private val CSS_EXTERNAL_URL_RE = Regex("""(?i)url\(\s*["']?\s*(?:https?:|//|file:|ftp:)[^)]*\)""")
    private val CSS_EXPRESSION_RE = Regex("""(?i)expression\s*\([^)]*\)""")

    fun sanitize(html: String): String {
        var out = html
        out = DANGEROUS_BLOCK_RE.replace(out, "")
        out = EXTERNAL_LINK_TAG_RE.replace(out, "")
        out = EVENT_HANDLER_RE.replace(out, "")
        out = UNSAFE_ATTR_URL_RE.replace(out, "$1$2#$2")
        out = CSS_IMPORT_RE.replace(out, "")
        out = CSS_EXTERNAL_URL_RE.replace(out, "none")
        out = CSS_EXPRESSION_RE.replace(out, "none")
        return out
    }
}

/**
 * Builds a complete, theme-aware HTML+CSS document from either raw HTML/CSS (such as HTML email
 * digests and HTML/SVG artifacts) or GFM Markdown (tables, task lists, strikethrough, code blocks,
 * nested lists, and inline HTML).
 */
object RichContentBuilder {
    private val flavour = GFMFlavourDescriptor()
    private val HTML_DOC_RE = Regex(
        """(?is)^\s*(?:<!doctype\s+html|<html\b|<head\b|<body\b|<style\b|<svg\b|<table\b|<div\b|<section\b|<article\b|<header\b|<main\b)"""
    )
    private val HEAVY_HTML_RE = Regex(
        """(?is)<\s*(?:style|table|tr|td|th|div|section|article|h1|h2|h3|p|ul|ol|span)\b[^>]*>"""
    )

    fun looksLikeHtml(content: String): Boolean {
        val trimmed = content.trim()
        if (trimmed.isEmpty()) return false
        if (HTML_DOC_RE.containsMatchIn(trimmed)) return true
        // Treat bodies containing multiple structural HTML tags (e.g. email HTML fragments) as HTML
        return HEAVY_HTML_RE.findAll(trimmed).count() >= 3
    }

    fun buildDocument(
        rawBody: String,
        darkTheme: Boolean,
        forceLightPaper: Boolean = false,
        forceHtml: Boolean = false,
    ): String {
        val isHtml = forceHtml || looksLikeHtml(rawBody)
        val rawHtml = if (isHtml) {
            rawBody
        } else {
            val tree = MarkdownParser(flavour).buildMarkdownTreeFromString(rawBody)
            HtmlGenerator(rawBody, tree, flavour).generateHtml()
        }
        val clean = SafeHtmlSanitizer.sanitize(rawHtml)

        val useDark = darkTheme && !forceLightPaper
        val bg = if (useDark) "#12151E" else "#FFFFFF"
        val fg = if (useDark) "#EAECEF" else "#14171F"
        val muted = if (useDark) "#A7B0C0" else "#474E5C"
        val surface = if (useDark) "#1A1E2C" else "#F4F2ED"
        val surfaceHi = if (useDark) "#222738" else "#EAE7E0"
        val border = if (useDark) "#353C52" else "#C8CCD4"
        val link = if (useDark) "#8FB4FF" else "#244C99"
        val scheme = if (useDark) "dark" else "light"

        val baseCss = """
            <style id="hermes-inbox-base">
              :root { color-scheme: $scheme; }
              html, body {
                margin: 0;
                padding: 0;
                background: $bg;
                color: $fg;
                font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif;
                font-size: 15px;
                line-height: 1.55;
                word-wrap: break-word;
                overflow-wrap: anywhere;
              }
              body { padding: 4px 0 12px 0; }
              a { color: $link; text-decoration: underline; }
              h1, h2, h3, h4 { color: $fg; line-height: 1.3; margin: 1em 0 0.45em 0; }
              h1 { font-size: 1.32em; }
              h2 { font-size: 1.18em; }
              h3 { font-size: 1.05em; }
              p { margin: 0.55em 0; }
              ul, ol { padding-left: 1.35em; margin: 0.5em 0; }
              li { margin: 0.25em 0; }
              blockquote {
                margin: 0.7em 0;
                padding: 0.5em 0.85em;
                border-left: 3px solid $link;
                background: $surface;
                color: $muted;
                border-radius: 0 6px 6px 0;
              }
              pre {
                background: $surfaceHi;
                color: $fg;
                padding: 10px 12px;
                border-radius: 8px;
                overflow-x: auto;
                font-family: ui-monospace, "JetBrains Mono", monospace;
                font-size: 12.5px;
                line-height: 1.45;
                font-variant-numeric: tabular-nums;
              }
              code {
                background: $surfaceHi;
                padding: 1px 5px;
                border-radius: 4px;
                font-family: ui-monospace, "JetBrains Mono", monospace;
                font-size: 0.9em;
                font-variant-numeric: tabular-nums;
              }
              pre code { background: transparent; padding: 0; font-size: inherit; }
              table {
                border-collapse: collapse;
                width: 100%;
                max-width: 100%;
                margin: 0.75em 0;
                font-size: 13.5px;
                display: block;
                overflow-x: auto;
              }
              th, td {
                border: 1px solid $border;
                padding: 6px 8px;
                text-align: left;
                vertical-align: top;
              }
              th { background: $surface; font-weight: 600; }
              hr { border: 0; border-top: 1px solid $border; margin: 1em 0; }
              img, svg { max-width: 100%; height: auto; }
            </style>
        """.trimIndent()

        // If the sanitized content is already a full HTML document, inject our low-specificity base CSS
        // right before </head> (or at the start of <html>) so the document's own <style> rules win!
        val lower = clean.lowercase()
        val headClose = lower.indexOf("</head>")
        if (headClose >= 0) {
            // Insert BEFORE author <style> if <head> exists, so author CSS overrides defaults cleanly.
            val headOpenEnd = lower.indexOf('>', lower.indexOf("<head"))
            return if (headOpenEnd in 0 until headClose) {
                clean.substring(0, headOpenEnd + 1) + "\n" + baseCss + "\n" + clean.substring(headOpenEnd + 1)
            } else {
                clean.substring(0, headClose) + "\n" + baseCss + "\n" + clean.substring(headClose)
            }
        }
        return """<!DOCTYPE html>
<html>
<head>
<meta charset="utf-8" />
<meta name="viewport" content="width=device-width, initial-scale=1.0" />
$baseCss
</head>
<body>
$clean
</body>
</html>"""
    }
}

/**
 * Sandboxed zero-JS, zero-cookie, network-blocked WebView for rendering HTML, CSS, SVG, and GFM Markdown.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun RichHtmlWebView(
    htmlDocument: String,
    backgroundColorArgb: Int,
    onOpenUrl: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val emptyResponse = remember {
        { WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0))) }
    }

    AndroidView(
        modifier = modifier.fillMaxWidth(),
        factory = { ctx ->
            runCatching { CookieManager.getInstance().setAcceptCookie(false) }
            WebView(ctx).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                )
                setBackgroundColor(backgroundColorArgb)
                isVerticalScrollBarEnabled = false
                settings.apply {
                    javaScriptEnabled = false
                    allowFileAccess = false
                    allowContentAccess = false
                    domStorageEnabled = false
                    databaseEnabled = false
                    blockNetworkLoads = true
                    blockNetworkImage = true
                    loadsImagesAutomatically = true
                    cacheMode = WebSettings.LOAD_NO_CACHE
                    mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    useWideViewPort = false
                    loadWithOverviewMode = true
                    builtInZoomControls = false
                    displayZoomControls = false
                }
                webViewClient = object : WebViewClient() {
                    override fun shouldInterceptRequest(
                        view: WebView?,
                        request: WebResourceRequest?,
                    ): WebResourceResponse {
                        // Block every subresource network fetch (tracking pixels, external CSS/fonts).
                        return emptyResponse()
                    }

                    override fun shouldOverrideUrlLoading(
                        view: WebView?,
                        request: WebResourceRequest?,
                    ): Boolean {
                        val url = request?.url?.toString()
                        val safe = SafeMarkdownParser.sanitizeExternalUrl(url)
                        if (safe != null) {
                            onOpenUrl(safe)
                        }
                        // Always return true so the sandboxed WebView never navigates away.
                        return true
                    }
                }
            }
        },
        update = { webView ->
            webView.setBackgroundColor(backgroundColorArgb)
            val prevTag = webView.tag as? Int
            val nextHash = htmlDocument.hashCode()
            if (prevTag != nextHash) {
                webView.tag = nextHash
                webView.loadDataWithBaseURL(
                    "https://hermes-inbox.local/",
                    htmlDocument,
                    "text/html",
                    "utf-8",
                    null,
                )
            }
        },
    )
}
