package io.github.jcrabapple.hermesinbox.network.security

import java.io.IOException
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response

object SecretRedactor {
    private val TOKEN_RE = Regex("""(?i)(Bearer\s+[A-Za-z0-9._\-~+/]+=*|hi_[A-Za-z0-9._\-]+_[A-Za-z0-9._\-]+|hp_[A-Za-z0-9._\-]+)""")

    fun redact(text: String): String = TOKEN_RE.replace(text, "<redacted>")
}

class SecurityPolicyException(rawMessage: String, cause: Throwable? = null) :
    IOException(SecretRedactor.redact(rawMessage), cause)

class CloudflareAccessRequiredException(val location: String) :
    IOException("Cloudflare Access authentication required (redirected to $location)")

/**
 * Enforces HTTPS-by-default and post-DNS Tailscale/LAN cleartext guard.
 *
 * - HTTPS is always allowed.
 * - HTTP is blocked unless `allowInsecureTailscaleLan = true` AND both the URL host and
 *   resolved TCP peer IP fall inside RFC1918 (`10/8`, `172.16/12`, `192.168/16`) or
 *   Tailscale CGNAT (`100.64.0.0/10`).
 * - Loopback (`127/8`, `::1`, `localhost`) cleartext is allowed ONLY when `allowLoopbackCleartext = true`
 *   (debug/test harnesses).
 * - `CF-Access-Client-Id` / `CF-Access-Client-Secret` headers are stripped/blocked on non-HTTPS requests.
 * - `followRedirects(false)` + `followSslRedirects(false)` prevent leaking Bearer tokens on 302s.
 */
object TailscaleLanSecurityPolicy {
    private val IPV4_RE = Regex("""^(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})$""")

    fun validateUrl(
        rawUrl: String,
        allowInsecureTailscaleLan: Boolean = false,
        allowLoopbackCleartext: Boolean = false,
    ) {
        val httpUrl = rawUrl.toHttpUrlOrNull()
            ?: throw SecurityPolicyException("Malformed endpoint URL: $rawUrl")
        if (httpUrl.username.isNotEmpty() || httpUrl.password.isNotEmpty()) {
            throw SecurityPolicyException("URL userinfo credentials are forbidden: ${httpUrl.host}")
        }
        if (httpUrl.isHttps) return

        val host = httpUrl.host.removeSurrounding("[", "]")
        if (allowLoopbackCleartext && isLoopback(host)) return

        if (!allowInsecureTailscaleLan) {
            throw SecurityPolicyException("Cleartext HTTP is blocked for '$host' (HTTPS required)")
        }

        val ipv4 = parseIpv4(host)
        if (ipv4 != null) {
            if (!isRfc1918(ipv4) && !isTailscaleCgnat(ipv4)) {
                throw SecurityPolicyException("Cleartext HTTP forbidden for public IPv4 '$host'")
            }
            return
        }
        if (host.contains(':')) {
            throw SecurityPolicyException("Cleartext HTTP forbidden for IPv6 literal '$host'")
        }
        if (!isLocalOrTailscaleHostname(host)) {
            throw SecurityPolicyException("Cleartext HTTP blocked for public hostname '$host'")
        }
    }

    fun validateResolvedAddress(
        address: InetAddress,
        allowInsecureTailscaleLan: Boolean,
        allowLoopbackCleartext: Boolean = false,
    ) {
        if (allowLoopbackCleartext && address.isLoopbackAddress) return
        if (!allowInsecureTailscaleLan) {
            throw SecurityPolicyException("Cleartext HTTP blocked post-DNS to ${address.hostAddress}")
        }
        val ok = when (address) {
            is Inet4Address -> isRfc1918(address.address) || isTailscaleCgnat(address.address)
            is Inet6Address -> false
            else -> false
        }
        if (!ok) {
            throw SecurityPolicyException(
                "Cleartext HTTP refused post-DNS: ${address.hostAddress} is outside RFC1918 and 100.64.0.0/10"
            )
        }
    }

    fun isLoopback(host: String): Boolean {
        val c = host.removeSurrounding("[", "]").lowercase()
        if (c == "localhost" || c == "::1" || c == "0:0:0:0:0:0:0:1") return true
        val b = parseIpv4(c) ?: return false
        return (b[0].toInt() and 0xFF) == 127
    }

    internal fun parseIpv4(host: String): ByteArray? {
        val m = IPV4_RE.matchEntire(host.trim()) ?: return null
        val out = ByteArray(4)
        for (i in 0..3) {
            val v = m.groupValues[i + 1].toIntOrNull() ?: return null
            if (v !in 0..255) return null
            out[i] = v.toByte()
        }
        return out
    }

    private fun isRfc1918(b: ByteArray): Boolean {
        val b0 = b[0].toInt() and 0xFF
        val b1 = b[1].toInt() and 0xFF
        return b0 == 10 || (b0 == 172 && (b1 and 0xF0) == 16) || (b0 == 192 && b1 == 168)
    }

    private fun isTailscaleCgnat(b: ByteArray): Boolean {
        val b0 = b[0].toInt() and 0xFF
        val b1 = b[1].toInt() and 0xFF
        return b0 == 100 && (b1 and 0xC0) == 64
    }

    private fun isLocalOrTailscaleHostname(host: String): Boolean {
        val low = host.lowercase().trimEnd('.')
        if (low.isEmpty() || low == "localhost") return false
        return low.endsWith(".local") ||
            low.endsWith(".lan") ||
            low.endsWith(".home.arpa") ||
            low.endsWith(".ts.net") ||
            !low.contains('.')
    }
}

/**
 * Post-DNS cleartext + CF-Access header guard. Runs on every OkHttpClient instance.
 */
class TailscaleLanSecurityInterceptor(
    private val allowInsecureTailscaleLan: Boolean = false,
    private val allowLoopbackCleartext: Boolean = false,
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        var request = chain.request()
        if (!request.isHttps) {
            TailscaleLanSecurityPolicy.validateUrl(
                rawUrl = request.url.toString(),
                allowInsecureTailscaleLan = allowInsecureTailscaleLan,
                allowLoopbackCleartext = allowLoopbackCleartext,
            )
            val peer = chain.connection()?.socket()?.inetAddress
            if (peer != null) {
                TailscaleLanSecurityPolicy.validateResolvedAddress(
                    address = peer,
                    allowInsecureTailscaleLan = allowInsecureTailscaleLan,
                    allowLoopbackCleartext = allowLoopbackCleartext,
                )
            }
            // Never transmit Cloudflare Access service-token headers over cleartext HTTP.
            if (request.header("CF-Access-Client-Id") != null || request.header("CF-Access-Client-Secret") != null) {
                request = request.newBuilder()
                    .removeHeader("CF-Access-Client-Id")
                    .removeHeader("CF-Access-Client-Secret")
                    .build()
            }
        }
        val response = chain.proceed(request)
        if (response.code in 301..308) {
            val loc = response.header("Location").orEmpty()
            if (loc.contains("cloudflareaccess.com", ignoreCase = true) || loc.contains("/cdn-cgi/access/", ignoreCase = true)) {
                response.close()
                throw CloudflareAccessRequiredException(loc)
            }
        }
        return response
    }
}

/**
 * Helper to create hardened OkHttpClient instances with no redirects and post-DNS IP checks.
 */
fun buildHardenedOkHttpClient(
    allowInsecureTailscaleLan: Boolean = false,
    allowLoopbackCleartext: Boolean = false,
    dns: Dns = Dns.SYSTEM,
): OkHttpClient {
    val guard = TailscaleLanSecurityInterceptor(
        allowInsecureTailscaleLan = allowInsecureTailscaleLan,
        allowLoopbackCleartext = allowLoopbackCleartext,
    )
    return OkHttpClient.Builder()
        .dns(dns)
        .followRedirects(false)
        .followSslRedirects(false)
        .addInterceptor(guard)
        .addNetworkInterceptor(guard)
        .build()
}
