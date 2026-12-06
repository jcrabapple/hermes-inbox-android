package io.github.jcrabapple.hermesinbox.network

import io.github.jcrabapple.hermesinbox.network.crypto.WebPushCrypto
import io.github.jcrabapple.hermesinbox.network.model.InboxJson
import io.github.jcrabapple.hermesinbox.network.model.ItemsListResponse
import io.github.jcrabapple.hermesinbox.network.model.JobsResponse
import io.github.jcrabapple.hermesinbox.network.model.NotificationsResponse
import io.github.jcrabapple.hermesinbox.network.model.RulesResponse
import io.github.jcrabapple.hermesinbox.network.model.SimulateResponse
import io.github.jcrabapple.hermesinbox.network.model.SummaryResponse
import io.github.jcrabapple.hermesinbox.network.model.SyncResponse
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GoldenContractAndCryptoTest {

    private fun readGolden(name: String): String {
        val stream = javaClass.classLoader?.getResourceAsStream("golden/$name")
        if (stream != null) return stream.bufferedReader().use { it.readText() }
        // Fallback to sibling server repo golden dir when running locally
        val sibling = File("../../../hermes-inbox/tests/golden/$name")
        require(sibling.isFile) { "Missing golden fixture: $name" }
        return sibling.readText()
    }

    @Test
    fun decodesAllServerGoldenFixtures() {
        val summary = InboxJson.decodeFromString(SummaryResponse.serializer(), readGolden("summary.json"))
        assertEquals(3, summary.views.results)
        assertEquals(1, summary.views.activity)
        assertNotNull(summary.notify)

        val jobs = InboxJson.decodeFromString(JobsResponse.serializer(), readGolden("jobs.json"))
        assertEquals(3, jobs.jobs.size)
        val matrixJob = jobs.jobs.first { it.id == "job-matrix-news" }
        assertEquals("explicit", matrixJob.jobClass)
        assertEquals(listOf("matrix"), matrixJob.alsoDeliversTo)
        assertEquals(true, matrixJob.alwaysPushFailures)

        val localJob = jobs.jobs.first { it.id == "job-local-clean" }
        assertEquals("silent", localJob.jobClass)
        assertEquals("failures", localJob.mode)
        assertTrue(localJob.coverageGap)

        val rules = InboxJson.decodeFromString(RulesResponse.serializer(), readGolden("rules.json"))
        assertEquals("critical", rules.global.quietBreakthrough)
        assertEquals("failures", rules.global.defaultMode["silent"])
        assertEquals(2, rules.schedules.size)
        assertNotNull(rules.digestPreview)

        val sync = InboxJson.decodeFromString(SyncResponse.serializer(), readGolden("sync.json"))
        assertTrue(sync.items.size >= 4)
        assertTrue(sync.items.all { it.rev != null && it.lane != null })

        val notifs = InboxJson.decodeFromString(NotificationsResponse.serializer(), readGolden("notifications.json"))
        assertTrue(notifs.events.isNotEmpty())
        assertEquals("alerts_failures", notifs.events.first().channel)

        val results = InboxJson.decodeFromString(ItemsListResponse.serializer(), readGolden("items_results.json"))
        assertEquals(3, results.total)

        val activity = InboxJson.decodeFromString(ItemsListResponse.serializer(), readGolden("items_activity.json"))
        assertEquals(1, activity.total)

        val sim = InboxJson.decodeFromString(SimulateResponse.serializer(), readGolden("simulate.json"))
        assertEquals("held_digest", sim.decision)
        assertEquals("digest", sim.reason)
    }

    @Test
    fun rfc8291BucketPaddedRoundtripAndTamperRedcheck() {
        val keys = WebPushCrypto.generateKeyMaterial()
        val plaintext = """{"v":1,"id":9813,"kind":"run_failed","ch":"alerts_failures","title":"FAILED: Backup"}"""
            .toByteArray(Charsets.UTF_8)
        val encrypted = WebPushCrypto.encryptAes128Gcm(
            plaintext = plaintext,
            subscriberP256dhBase64Url = keys.p256dhBase64Url,
            authSecretBase64Url = keys.authBase64Url,
            bucketPad = true,
        )
        // 86B header + 512B bucket + 16B GCM tag = 614B
        assertEquals(86 + 512 + 16, encrypted.size)

        val decrypted = WebPushCrypto.decryptAes128Gcm(
            body = encrypted,
            privateKeyPkcs8 = keys.privateKeyPkcs8,
            publicKeyUncompressed = keys.publicKeyUncompressed,
            authSecret = keys.authSecret,
        )
        assertEquals(String(plaintext), String(decrypted))

        // REDCHECK: flipping 1 byte MUST fail AEAD verification
        val tampered = encrypted.copyOf()
        tampered[tampered.size - 5] = (tampered[tampered.size - 5].toInt() xor 0x01).toByte()
        var failed = false
        try {
            WebPushCrypto.decryptAes128Gcm(tampered, keys.privateKeyPkcs8, keys.publicKeyUncompressed, keys.authSecret)
        } catch (_: Exception) {
            failed = true
        }
        assertTrue("Tampered ciphertext must fail AEAD check", failed)
    }

    @Test
    fun tickleHmacConstantTimeVerifyAndTamperRedcheck() {
        val keys = WebPushCrypto.generateKeyMaterial()
        val frame = WebPushCrypto.buildTickleHmac(deliveryId = 7741L, authSecret = keys.authSecret)
        assertEquals(49, frame.size)
        assertTrue(WebPushCrypto.isTickleFrame(frame))
        assertEquals(7741L, WebPushCrypto.verifyTickleHmac(frame, keys.authSecret))

        val badTag = frame.copyOf().also { it[48] = (it[48].toInt() xor 0xFF).toByte() }
        assertNull(WebPushCrypto.verifyTickleHmac(badTag, keys.authSecret))

        val otherKeys = WebPushCrypto.generateKeyMaterial()
        assertNull(WebPushCrypto.verifyTickleHmac(frame, otherKeys.authSecret))
        assertFalse(WebPushCrypto.isTickleFrame(ByteArray(10)))
    }
}
