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
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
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
 * Luminance-aware dark-mode CSS adapter for light-authored HTML emails & digests (zero JS).
 *
 * Email digests commonly declare inline dark text colors (e.g. `color:#1a1a1a`, `color:#444`)
 * and light backgrounds/dividers (`#fff`, `#f5f5f5`, `#eee`) assuming a white canvas.
 * When rendering on a dark theme, this adapter remaps low-contrast neutral text, light surfaces,
 * and light dividers onto the dark palette while preserving saturated brand accents (like `#ff6600`)
 * and leaving already-dark HTML documents untouched.
 */
object DarkModeHtmlAdapter {
    private val ALREADY_DARK_RE = Regex("""(?i)prefers-color-scheme\s*:\s*dark""")
    private val BODY_STYLE_RE = Regex("""(?is)<body\b[^>]*\bstyle\s*=\s*(["'])(.*?)\1""")
    private val STYLE_ATTR_RE = Regex("""(?is)(\bstyle\s*=\s*)(["'])(.*?)\2""")
    private val STYLE_BLOCK_RE = Regex("""(?is)(<style\b[^>]*>)(.*?)(</style>)""")
    private val CSS_DECL_RE = Regex("""(?i)(?<![a-z0-9-])(color|background-color|background|border-color|border-top-color|border-bottom-color|border-left-color|border-right-color|border-top|border-bottom|border-left|border-right|border)\s*:\s*([^;}{"']+)""")
    private val COLOR_TOKEN_RE = Regex(
        """(?i)(#[0-9a-f]{3,6}\b|rgba?\(\s*\d+\s*,\s*\d+\s*,\s*\d+(?:\s*,\s*[\d.]+)?\s*\)|\b(?:black|white|gray|grey|dimgray|dimgrey|darkgray|darkgrey|silver|lightgray|lightgrey|gainsboro|whitesmoke|ivory|snow|ghostwhite|aliceblue|navy|darkslategray|darkslategrey)\b)"""
    )
    private val RGB_RE = Regex("""(?i)rgba?\(\s*(\d+)\s*,\s*(\d+)\s*,\s*(\d+)(?:\s*,\s*([\d.]+))?\s*\)""")

    private val NAMED_COLORS = mapOf(
        "black" to Triple(0, 0, 0),
        "white" to Triple(255, 255, 255),
        "gray" to Triple(128, 128, 128),
        "grey" to Triple(128, 128, 128),
        "dimgray" to Triple(105, 105, 105),
        "dimgrey" to Triple(105, 105, 105),
        "darkgray" to Triple(169, 169, 169),
        "darkgrey" to Triple(169, 169, 169),
        "silver" to Triple(192, 192, 192),
        "lightgray" to Triple(211, 211, 211),
        "lightgrey" to Triple(211, 211, 211),
        "gainsboro" to Triple(220, 220, 220),
        "whitesmoke" to Triple(245, 245, 245),
        "ivory" to Triple(255, 255, 240),
        "snow" to Triple(255, 250, 250),
        "ghostwhite" to Triple(248, 248, 255),
        "aliceblue" to Triple(240, 248, 255),
        "navy" to Triple(0, 0, 128),
        "darkslategray" to Triple(47, 79, 79),
        "darkslategrey" to Triple(47, 79, 79),
    )

    fun adapt(html: String): String {
        if (isAlreadyDarkAuthored(html)) return html
        var out = STYLE_BLOCK_RE.replace(html) { m ->
            m.groupValues[1] + adaptCssBlock(m.groupValues[2]) + m.groupValues[3]
        }
        out = STYLE_ATTR_RE.replace(out) { m ->
            m.groupValues[1] + m.groupValues[2] + adaptCssBlock(m.groupValues[3]) + m.groupValues[2]
        }
        return out
    }

    private fun isAlreadyDarkAuthored(html: String): Boolean {
        if (ALREADY_DARK_RE.containsMatchIn(html)) return true
        val bodyStyle = BODY_STYLE_RE.find(html)?.groupValues?.get(2) ?: return false
        val bgDecl = CSS_DECL_RE.findAll(bodyStyle)
            .firstOrNull { it.groupValues[1].lowercase(Locale.US) in setOf("background", "background-color") }
            ?: return false
        val token = COLOR_TOKEN_RE.find(bgDecl.groupValues[2])?.value ?: return false
        val rgb = parseColor(token) ?: return false
        return relativeLuminance(rgb.first, rgb.second, rgb.third) < 0.20
    }

    private fun adaptCssBlock(css: String): String {
        return CSS_DECL_RE.replace(css) { m ->
            val prop = m.groupValues[1]
            val propLower = prop.lowercase(Locale.US)
            val value = m.groupValues[2]
            val adapted = COLOR_TOKEN_RE.replace(value) { cm ->
                val raw = cm.value
                val parsed = parseColor(raw) ?: return@replace raw
                val (r, g, b) = parsed
                val alpha = parseAlpha(raw)
                when {
                    propLower == "color" -> remapForeground(r, g, b, alpha) ?: raw
                    propLower.startsWith("background") -> remapBackground(r, g, b, alpha) ?: raw
                    propLower.startsWith("border") -> remapBorder(r, g, b, alpha) ?: raw
                    else -> raw
                }
            }
            "$prop:$adapted"
        }
    }

    private fun remapForeground(r: Int, g: Int, b: Int, alpha: Double?): String? {
        val lum = relativeLuminance(r, g, b)
        if (lum >= 0.40) return null
        val (h, s, _) = rgbToHsl(r, g, b)
        if (s < 0.25) {
            // Preserve visual hierarchy: #000/#1a1a1a -> bright primary, #444 -> body, #666/#888 -> muted
            val targetHex = when {
                lum < 0.03 -> "#EAECEF"
                lum < 0.08 -> "#CED5E0"
                lum < 0.16 -> "#AAB4C4"
                else -> "#98A4B8"
            }
            return applyAlpha(targetHex, alpha)
        }
        // Saturated dark link/accent text: preserve hue, lift lightness for readability on dark canvas
        val lifted = hslToRgb(h, min(0.85, max(s, 0.50)), 0.72)
        return formatRgb(lifted.first, lifted.second, lifted.third, alpha)
    }

    private fun remapBackground(r: Int, g: Int, b: Int, alpha: Double?): String? {
        val lum = relativeLuminance(r, g, b)
        if (lum < 0.55) return null
        val (h, s, _) = rgbToHsl(r, g, b)
        if (s < 0.25) {
            val targetHex = when {
                lum > 0.92 -> "#12151E"
                lum > 0.80 -> "#1A1E2C"
                else -> "#222738"
            }
            return applyAlpha(targetHex, alpha)
        }
        // Light pastel callout box -> dark tinted surface keeping the same hue
        val darkTint = hslToRgb(h, min(s, 0.45), 0.18)
        return formatRgb(darkTint.first, darkTint.second, darkTint.third, alpha)
    }

    private fun remapBorder(r: Int, g: Int, b: Int, alpha: Double?): String? {
        val lum = relativeLuminance(r, g, b)
        val (_, s, _) = rgbToHsl(r, g, b)
        // Preserve saturated accent borders (e.g. HN's #ff6600)
        if (s >= 0.22) return null
        if (lum > 0.60) return applyAlpha("#2B3245", alpha)
        if (lum < 0.08) return applyAlpha("#3B4358", alpha)
        return null
    }

    internal fun parseColor(token: String): Triple<Int, Int, Int>? {
        val t = token.trim().lowercase(Locale.US)
        NAMED_COLORS[t]?.let { return it }
        if (t.startsWith("#")) {
            val hex = t.substring(1)
            return when (hex.length) {
                3 -> Triple(
                    hex.substring(0, 1).repeat(2).toInt(16),
                    hex.substring(1, 2).repeat(2).toInt(16),
                    hex.substring(2, 3).repeat(2).toInt(16),
                )
                6 -> Triple(
                    hex.substring(0, 2).toInt(16),
                    hex.substring(2, 4).toInt(16),
                    hex.substring(4, 6).toInt(16),
                )
                else -> null
            }
        }
        val m = RGB_RE.matchEntire(t) ?: return null
        return Triple(
            m.groupValues[1].toInt().coerceIn(0, 255),
            m.groupValues[2].toInt().coerceIn(0, 255),
            m.groupValues[3].toInt().coerceIn(0, 255),
        )
    }

    private fun parseAlpha(token: String): Double? {
        val m = RGB_RE.matchEntire(token.trim()) ?: return null
        val a = m.groupValues[4]
        return if (a.isNotBlank()) a.toDoubleOrNull()?.coerceIn(0.0, 1.0) else null
    }

    private fun applyAlpha(hex: String, alpha: Double?): String {
        if (alpha == null || alpha >= 0.999) return hex
        val rgb = parseColor(hex) ?: return hex
        return String.format(Locale.US, "rgba(%d,%d,%d,%.2f)", rgb.first, rgb.second, rgb.third, alpha)
    }

    private fun formatRgb(r: Int, g: Int, b: Int, alpha: Double?): String {
        return if (alpha != null && alpha < 0.999) {
            String.format(Locale.US, "rgba(%d,%d,%d,%.2f)", r, g, b, alpha)
        } else {
            String.format(Locale.US, "#%02X%02X%02X", r, g, b)
        }
    }

    private fun relativeLuminance(r: Int, g: Int, b: Int): Double {
        fun lin(c: Int): Double {
            val v = c / 255.0
            return if (v <= 0.03928) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * lin(r) + 0.7152 * lin(g) + 0.0722 * lin(b)
    }

    private fun rgbToHsl(r: Int, g: Int, b: Int): Triple<Double, Double, Double> {
        val rf = r / 255.0
        val gf = g / 255.0
        val bf = b / 255.0
        val maxC = max(rf, max(gf, bf))
        val minC = min(rf, min(gf, bf))
        val l = (maxC + minC) / 2.0
        if (maxC == minC) return Triple(0.0, 0.0, l)
        val d = maxC - minC
        val s = if (l > 0.5) d / (2.0 - maxC - minC) else d / (maxC + minC)
        val h = when (maxC) {
            rf -> ((gf - bf) / d + (if (gf < bf) 6.0 else 0.0)) / 6.0
            gf -> ((bf - rf) / d + 2.0) / 6.0
            else -> ((rf - gf) / d + 4.0) / 6.0
        }
        return Triple(h, s, l)
    }

    private fun hslToRgb(h: Double, s: Double, l: Double): Triple<Int, Int, Int> {
        if (s == 0.0) {
            val v = (l * 255.0).roundToInt().coerceIn(0, 255)
            return Triple(v, v, v)
        }
        val q = if (l < 0.5) l * (1.0 + s) else l + s - l * s
        val p = 2.0 * l - q
        fun hue2rgb(tIn: Double): Double {
            var t = tIn
            if (t < 0.0) t += 1.0
            if (t > 1.0) t -= 1.0
            return when {
                t < 1.0 / 6.0 -> p + (q - p) * 6.0 * t
                t < 1.0 / 2.0 -> q
                t < 2.0 / 3.0 -> p + (q - p) * (2.0 / 3.0 - t) * 6.0
                else -> p
            }
        }
        return Triple(
            (hue2rgb(h + 1.0 / 3.0) * 255.0).roundToInt().coerceIn(0, 255),
            (hue2rgb(h) * 255.0).roundToInt().coerceIn(0, 255),
            (hue2rgb(h - 1.0 / 3.0) * 255.0).roundToInt().coerceIn(0, 255),
        )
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
        val sanitized = SafeHtmlSanitizer.sanitize(rawHtml)

        val useDark = darkTheme && !forceLightPaper
        val clean = if (isHtml && useDark) DarkModeHtmlAdapter.adapt(sanitized) else sanitized

        val bg = if (useDark) "#12151E" else "#FFFFFF"
        val fg = if (useDark) "#EAECEF" else "#14171F"
        val muted = if (useDark) "#A7B0C0" else "#474E5C"
        val surface = if (useDark) "#1A1E2C" else "#F4F2ED"
        val surfaceHi = if (useDark) "#222738" else "#EAE7E0"
        val border = if (useDark) "#353C52" else "#C8CCD4"
        val link = if (useDark) "#8FB4FF" else "#244C99"
        val scheme = if (useDark) "dark" else "light"

        // Markdown tables get clean grid borders & horizontal scroll; raw HTML (like email digests)
        // frequently uses <table> for borderless layout so we avoid forcing cell borders on raw HTML.
        val tableCss = if (isHtml) {
            """
              table {
                border-collapse: collapse;
                max-width: 100%;
              }
              th, td {
                text-align: left;
                vertical-align: top;
              }
            """.trimIndent()
        } else {
            """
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
            """.trimIndent()
        }

        val baseCss = """
            <style id="hermes-inbox-base">
              :root { color-scheme: $scheme; }
              * { box-sizing: border-box; }
              html, body {
                margin: 0;
                padding: 0;
                background: $bg;
                color: $fg;
                font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif;
                font-size: 15px;
                line-height: 1.55;
                word-wrap: break-word;
                overflow-wrap: break-word;
              }
              body { padding: ${if (isHtml) "6px 4px 14px 4px" else "4px 0 12px 0"}; }
              a { color: $link; text-decoration: underline; }
              h1, h2, h3, h4 { color: $fg; line-height: 1.3; margin: 0.9em 0 0.45em 0; }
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
              $tableCss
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
