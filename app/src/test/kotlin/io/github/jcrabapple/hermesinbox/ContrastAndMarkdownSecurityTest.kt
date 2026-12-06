package io.github.jcrabapple.hermesinbox

import android.net.Uri
import androidx.compose.ui.graphics.Color
import io.github.jcrabapple.hermesinbox.network.model.PushPayloadDto
import io.github.jcrabapple.hermesinbox.network.model.PushPayloadJobDto
import io.github.jcrabapple.hermesinbox.push.InboxNotificationPoster
import io.github.jcrabapple.hermesinbox.ui.reader.MarkdownBlock
import io.github.jcrabapple.hermesinbox.ui.reader.RichContentBuilder
import io.github.jcrabapple.hermesinbox.ui.reader.SafeHtmlSanitizer
import io.github.jcrabapple.hermesinbox.ui.reader.SafeMarkdownParser
import io.github.jcrabapple.hermesinbox.ui.theme.DarkColorScheme
import io.github.jcrabapple.hermesinbox.ui.theme.DarkExtendedColors
import io.github.jcrabapple.hermesinbox.ui.theme.LightColorScheme
import io.github.jcrabapple.hermesinbox.ui.theme.LightExtendedColors
import io.github.jcrabapple.hermesinbox.ui.theme.TabularMonoStyle
import kotlin.math.pow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ContrastAndMarkdownSecurityTest {

    private fun luminance(c: Color): Double {
        fun lin(v: Float): Double {
            val d = v.toDouble()
            return if (d <= 0.03928) d / 12.92 else ((d + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * lin(c.red) + 0.7152 * lin(c.green) + 0.0722 * lin(c.blue)
    }

    private fun contrastRatio(fg: Color, bg: Color): Double {
        val l1 = luminance(fg)
        val l2 = luminance(bg)
        val hi = maxOf(l1, l2)
        val lo = minOf(l1, l2)
        return (hi + 0.05) / (lo + 0.05)
    }

    @Test
    fun ui03_wcagContrastPassesForDarkAndLightPalettes() {
        val checks = listOf(
            // Dark palette
            Triple("dark onBackground/background", DarkColorScheme.onBackground to DarkColorScheme.background, 7.0),
            Triple("dark onSurface/surface", DarkColorScheme.onSurface to DarkColorScheme.surface, 7.0),
            Triple("dark onSurface/surfaceContainer", DarkColorScheme.onSurface to DarkColorScheme.surfaceContainer, 7.0),
            Triple("dark onSurfaceVariant/surfaceContainer", DarkColorScheme.onSurfaceVariant to DarkColorScheme.surfaceContainer, 4.5),
            Triple("dark primary/surfaceContainer", DarkColorScheme.primary to DarkColorScheme.surfaceContainer, 4.5),
            Triple("dark onPrimary/primary", DarkColorScheme.onPrimary to DarkColorScheme.primary, 4.5),
            Triple("dark ok/okContainer", DarkExtendedColors.ok to DarkExtendedColors.okContainer, 4.5),
            Triple("dark warn/warnContainer", DarkExtendedColors.warn to DarkExtendedColors.warnContainer, 4.5),
            Triple("dark error/errorContainer", DarkExtendedColors.error to DarkExtendedColors.errorContainer, 4.5),
            Triple("dark diffAdded", DarkExtendedColors.diffAddedText to DarkExtendedColors.diffAddedBg, 4.5),
            Triple("dark diffRemoved", DarkExtendedColors.diffRemovedText to DarkExtendedColors.diffRemovedBg, 4.5),
            Triple("dark hairline/surface", DarkExtendedColors.hairline to DarkColorScheme.surface, 3.0),
            // Light palette
            Triple("light onBackground/background", LightColorScheme.onBackground to LightColorScheme.background, 7.0),
            Triple("light onSurface/surface", LightColorScheme.onSurface to LightColorScheme.surface, 7.0),
            Triple("light onSurface/surfaceContainer", LightColorScheme.onSurface to LightColorScheme.surfaceContainer, 7.0),
            Triple("light onSurfaceVariant/surfaceContainer", LightColorScheme.onSurfaceVariant to LightColorScheme.surfaceContainer, 4.5),
            Triple("light primary/surfaceContainer", LightColorScheme.primary to LightColorScheme.surfaceContainer, 4.5),
            Triple("light onPrimary/primary", LightColorScheme.onPrimary to LightColorScheme.primary, 4.5),
            Triple("light ok/okContainer", LightExtendedColors.ok to LightExtendedColors.okContainer, 4.5),
            Triple("light warn/warnContainer", LightExtendedColors.warn to LightExtendedColors.warnContainer, 4.5),
            Triple("light error/errorContainer", LightExtendedColors.error to LightExtendedColors.errorContainer, 4.5),
            Triple("light diffAdded", LightExtendedColors.diffAddedText to LightExtendedColors.diffAddedBg, 4.5),
            Triple("light diffRemoved", LightExtendedColors.diffRemovedText to LightExtendedColors.diffRemovedBg, 4.5),
            Triple("light hairline/surface", LightExtendedColors.hairline to LightColorScheme.surface, 3.0),
        )
        for ((name, pair, minRatio) in checks) {
            val ratio = contrastRatio(pair.first, pair.second)
            assertTrue("$name contrast %.2f < %.1f".format(ratio, minRatio), ratio >= minRatio)
        }
        assertEquals("tnum", TabularMonoStyle.fontFeatureSettings)
    }

    @Test
    fun shd06_markdownBlocksUntrustedSchemesAndHtmlExecution() {
        assertNull(SafeMarkdownParser.sanitizeExternalUrl("javascript:alert(1)"))
        assertNull(SafeMarkdownParser.sanitizeExternalUrl("file:///etc/passwd"))
        assertNull(SafeMarkdownParser.sanitizeExternalUrl("hermesinbox://item/42"))
        assertNull(SafeMarkdownParser.sanitizeExternalUrl("intent://foo"))
        assertEquals("https://example.com/report", SafeMarkdownParser.sanitizeExternalUrl("https://example.com/report"))

        val md = """
            # Report
            <script>alert(1)</script>
            [bad](javascript:alert(1)) [internal](hermesinbox://item/1) [good](https://example.com/ok)
        """.trimIndent()
        val blocks = SafeMarkdownParser.parseBlocks(md)
        val links = blocks.filterIsInstance<MarkdownBlock.Paragraph>()
            .flatMap { it.spans }
            .mapNotNull { it.safeUrl }
        assertEquals(listOf("https://example.com/ok"), links)
    }

    @Test
    fun shd01_shd02_distinctDeepLinkUrisAndRouting() {
        val u1 = InboxNotificationPoster.buildDeepLinkUri(
            PushPayloadDto(id = 1, kind = "ok", title = "A", item = 101L)
        )
        val u2 = InboxNotificationPoster.buildDeepLinkUri(
            PushPayloadDto(id = 2, kind = "ok", title = "B", item = 102L)
        )
        assertNotEquals(u1, u2)
        assertEquals(DeepLinkTarget.OpenItem(101L), parseDeepLink(u1))

        val uJob = InboxNotificationPoster.buildDeepLinkUri(
            PushPayloadDto(id = 3, kind = "job_overdue", title = "Late", job = PushPayloadJobDto("default", "job-1", "J1"))
        )
        assertEquals(DeepLinkTarget.OpenJob("default", "job-1"), parseDeepLink(uJob))

        val uPair = Uri.parse("hermesinbox://pair?url=https%3A%2F%2Finbox.example.com&code=hp_abc123")
        assertEquals(DeepLinkTarget.OpenPair("https://inbox.example.com", "hp_abc123"), parseDeepLink(uPair))
    }

    @Test
    fun richHtmlCssAndGfmMarkdownSanitizerPreservesStylingAndStripsThreats() {
        // GFM Markdown table -> HTML <table> with Instrument Deck CSS
        val md = """
            # Weekly Digest

            | Job | Status |
            | --- | --- |
            | Backup | OK |

            ~~old~~ and [Safe](https://example.com)
        """.trimIndent()
        val mdDoc = RichContentBuilder.buildDocument(md, darkTheme = true)
        assertTrue(mdDoc.contains("<table>"))
        assertTrue(mdDoc.contains("<th>Job</th>"))
        assertTrue(mdDoc.contains("hermes-inbox-base"))

        // Styled HTML/CSS email preserves <style> & inline style while stripping <script>, on*, @import, url(https), javascript:, hermesinbox://
        val emailHtml = """
            <!DOCTYPE html>
            <html>
            <head>
              <style>
                @import url("https://evil.test/track.css");
                .card { background: url(https://evil.test/px.png); border-radius: 8px; padding: 12px; }
              </style>
              <script>alert("xss")</script>
            </head>
            <body>
              <div class="card" onclick="steal()" style="color: #222222">
                <a href="javascript:alert(1)">Bad</a>
                <a href="hermesinbox://item/99">Internal</a>
                <a href="https://example.com/news">Good</a>
              </div>
            </body>
            </html>
        """.trimIndent()
        assertTrue(RichContentBuilder.looksLikeHtml(emailHtml))
        val clean = SafeHtmlSanitizer.sanitize(emailHtml)
        assertTrue(clean.contains("border-radius: 8px"))
        assertTrue(clean.contains("color: #222222"))
        assertTrue(clean.contains("https://example.com/news"))
        assertTrue(!clean.contains("<script", ignoreCase = true))
        assertTrue(!clean.contains("onclick=", ignoreCase = true))
        assertTrue(!clean.contains("javascript:", ignoreCase = true))
        assertTrue(!clean.contains("hermesinbox://", ignoreCase = true))
        assertTrue(!clean.contains("@import", ignoreCase = true))
        assertTrue(!clean.contains("evil.test", ignoreCase = true))

        val doc = RichContentBuilder.buildDocument(emailHtml, darkTheme = true)
        assertTrue(doc.contains("hermes-inbox-base"))
        assertTrue(doc.contains("border-radius: 8px"))
    }

    @Test
    fun darkModeHtmlAdapterRemapsLightEmailColorsAndKeepsLayoutTablesBorderless() {
        val hnEmail = """
            <!DOCTYPE html>
            <html>
            <head><meta charset="utf-8"><title>Weekly HN Report</title></head>
            <body style="max-width:640px;margin:0 auto;padding:20px;color:#1a1a1a;">
              <h2 style="color:#1a1a1a;border-bottom:2px solid #ff6600;padding-bottom:8px;">Weekly HN</h2>
              <table style="width:100%;border-collapse:collapse;">
                <tr>
                  <td style="padding:12px 0; border-bottom:1px solid #eee;">
                    <div style="color:#666;">AI/ML</div>
                    <a href="https://example.com/hn" style="color:#1a1a1a;text-decoration:none;">Story Title</a>
                    <div style="color:#444;">Story summary</div>
                  </td>
                </tr>
              </table>
            </body>
            </html>
        """.trimIndent()

        val darkDoc = RichContentBuilder.buildDocument(hnEmail, darkTheme = true, forceLightPaper = false, forceHtml = true)
        // Dark text colors (#1a1a1a, #444, #666) must be lifted to legible light colors on dark canvas
        assertTrue(!darkDoc.contains("color:#1a1a1a", ignoreCase = true))
        assertTrue(darkDoc.contains("color:#EAECEF", ignoreCase = true))
        assertTrue(darkDoc.contains("color:#CED5E0", ignoreCase = true))
        assertTrue(darkDoc.contains("color:#AAB4C4", ignoreCase = true))
        // Saturated HN orange accent border stays intact; light #eee divider adapts to dark hairline
        assertTrue(darkDoc.contains("#ff6600", ignoreCase = true))
        assertTrue(!darkDoc.contains("#eee", ignoreCase = true))
        assertTrue(darkDoc.contains("#2B3245", ignoreCase = true))
        // Raw HTML layout tables must NOT receive forced 1px grid box borders
        assertTrue(!darkDoc.contains("border: 1px solid #353C52"))

        // Light paper toggle preserves original author colors untouched
        val lightDoc = RichContentBuilder.buildDocument(hnEmail, darkTheme = true, forceLightPaper = true, forceHtml = true)
        assertTrue(lightDoc.contains("color:#1a1a1a", ignoreCase = true))
        assertTrue(lightDoc.contains("border-bottom:1px solid #eee", ignoreCase = true))
    }
}
