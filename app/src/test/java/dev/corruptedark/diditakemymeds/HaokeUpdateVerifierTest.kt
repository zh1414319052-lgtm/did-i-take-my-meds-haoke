/*
 * Did I Take My Meds? is a FOSS app to keep track of medications
 * GPL-3.0-or-later
 */

package dev.corruptedark.diditakemymeds

import com.google.gson.JsonArray
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.Signature
import java.util.Base64

class HaokeUpdateVerifierTest {

    private val testSoftwareId = "0f31822f9a05d427"
    private val testAppId = "dev.corruptedark.diditakemymeds.haoke"
    private val testCertSha = "1111111111111111111111111111111111111111111111111111111111111111"
    private val testApkSha = "2222222222222222222222222222222222222222222222222222222222222222"
    private val testKeyId = "haoke-updates-test-ephemeral"
    private val nowMillis = HaokeUpdateVerifier.parseUtcIsoMillis("2026-12-20T12:00:00.000Z")!!

    private fun hexToBytes(hex: String): ByteArray {
        val out = ByteArray(hex.length / 2)
        for (i in out.indices) {
            out[i] = hex.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
        return out
    }

    private fun generateTestEd25519KeyPair(): Pair<KeyPair, String> {
        val kp = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
        // X.509 SubjectPublicKeyInfo for Ed25519 is 12-byte prefix + 32-byte raw public key
        val x509 = kp.public.encoded
        val rawPub = x509.copyOfRange(x509.size - 32, x509.size)
        return kp to Base64.getEncoder().encodeToString(rawPub)
    }

    private fun signEnvelope(
        kp: KeyPair,
        payloadJson: String,
        keyId: String = testKeyId,
        algorithm: String = "Ed25519"
    ): ByteArray {
        val payloadBytes = payloadJson.toByteArray(Charsets.UTF_8)
        val sig = Signature.getInstance("Ed25519").apply {
            initSign(kp.private)
            update(payloadBytes)
        }.sign()
        val env = JsonObject().apply {
            addProperty("algorithm", algorithm)
            addProperty("keyId", keyId)
            addProperty("payload", Base64.getEncoder().encodeToString(payloadBytes))
            addProperty("signature", Base64.getEncoder().encodeToString(sig))
        }
        return env.toString().toByteArray(Charsets.UTF_8)
    }

    private fun buildConfig(
        pubBase64: String,
        installedVersionCode: Int = 38,
        channel: String = "stable",
        deviceSdk: Int = 35,
        abis: List<String> = listOf("arm64-v8a", "armeabi-v7a")
    ): UpdateClientConfig {
        return UpdateClientConfig(
            softwareId = testSoftwareId,
            applicationId = testAppId,
            channel = channel,
            installedVersionCode = installedVersionCode,
            installedCertSha256 = testCertSha,
            deviceSdkInt = deviceSdk,
            deviceAbis = abis,
            pinnedPublicKeys = mapOf(testKeyId to pubBase64)
        )
    }

    private fun buildPublishedPayload(
        revision: Long = 1L,
        issuedAt: String = "2026-12-20T06:00:00.000Z",
        expiresAt: String = "2026-12-21T06:00:00.000Z",
        applicationId: String = testAppId,
        channel: String = "stable",
        softwareId: String = testSoftwareId,
        versionCode: Int = 39,
        versionName: String = "1.6.6-haoke.3",
        pageUrl: String = "https://haoke.org/software/$testSoftwareId/releases/meds-android-39",
        certSha: String = testCertSha,
        minSdk: Int = 21,
        abis: List<String> = listOf("universal"),
        notesZh: String = "修复若干问题并优化体验。",
        notesEn: String = "Bug fixes and polish."
    ): String {
        val notesObj = JsonObject().apply {
            addProperty("zh", notesZh)
            addProperty("en", notesEn)
        }
        val abisArr = JsonArray().apply { abis.forEach { add(it) } }
        val release = JsonObject().apply {
            addProperty("releaseId", "meds-android-$versionCode")
            addProperty("softwareId", softwareId)
            addProperty("versionCode", versionCode)
            addProperty("versionName", versionName)
            addProperty("publishedAt", "2026-12-20T05:30:00.000Z")
            add("notes", notesObj)
            addProperty("pageUrl", pageUrl)
            addProperty("apkSha256", testApkSha)
            addProperty("certificateSha256", certSha)
            addProperty("sizeBytes", 8_421_300L)
            addProperty("minSdk", minSdk)
            add("abis", abisArr)
        }
        val root = JsonObject().apply {
            addProperty("schemaVersion", 1)
            addProperty("applicationId", applicationId)
            addProperty("channel", channel)
            addProperty("revision", revision)
            addProperty("issuedAt", issuedAt)
            addProperty("expiresAt", expiresAt)
            addProperty("status", "published")
            add("release", release)
        }
        return root.toString()
    }

    @Test
    fun ed25519Rfc8032VectorsPassAndRejectTamper() {
        // RFC 8032 Section 7.1 TEST 1 (empty message)
        val pub1 = hexToBytes("d75a980182b10ab7d54bfed3c964073a0ee172f3daa62325af021a68f707511a")
        val sig1 = hexToBytes(
            "e5564300c360ac729086e2cc806e828a84877f1eb8e5d974d873e06522490155" +
                "5fb8821590a33bacc61e39701cf9b46bd25bf5f0595bbe24655141438e7a100b"
        )
        assertTrue(Ed25519Verifier.verify(pub1, ByteArray(0), sig1))

        val badSig = sig1.copyOf()
        badSig[0] = (badSig[0].toInt() xor 0x01).toByte()
        assertFalse(Ed25519Verifier.verify(pub1, ByteArray(0), badSig))

        // RFC 8032 Section 7.1 TEST 2 (1-byte message 0x72)
        val pub2 = hexToBytes("3d4017c3e843895a92b70aa74d1b7ebc9c982ccf2ec4968cc0cd55f12af4660c")
        val msg2 = hexToBytes("72")
        val sig2 = hexToBytes(
            "92a009a9f0d4cab8720e820b5f642540a2b27b5416503f8fb3762223ebdb69da" +
                "085ac1e43e15996e458f3613d0f11d8c387b2eaeb4302aeeb00d291612bb0c00"
        )
        assertTrue(Ed25519Verifier.verify(pub2, msg2, sig2))
        assertFalse(Ed25519Verifier.verify(pub2, hexToBytes("73"), sig2))
    }

    @Test
    fun verifyValidPublishedAndResignedSameRevision() {
        val (kp, pub) = generateTestEd25519KeyPair()
        val config = buildConfig(pub, installedVersionCode = 38)

        val env1 = signEnvelope(kp, buildPublishedPayload(revision = 1L))
        val res1 = HaokeUpdateVerifier.verifyEnvelope(env1, config, checkpoint = null, nowMillis = nowMillis)
        assertTrue("Expected UpdateAvailable, got $res1", res1 is UpdateVerifyResult.UpdateAvailable)
        val avail = res1 as UpdateVerifyResult.UpdateAvailable
        assertEquals(39, avail.offer.versionCode)
        assertEquals("1.6.6-haoke.3", avail.offer.versionName)
        assertEquals("修复若干问题并优化体验。", avail.offer.releaseNotesZh)

        // Hourly server re-sign at the SAME revision with refreshed issuedAt/expiresAt MUST succeed.
        val envResigned = signEnvelope(
            kp,
            buildPublishedPayload(
                revision = 1L,
                issuedAt = "2026-12-20T11:00:00.000Z",
                expiresAt = "2026-12-21T11:00:00.000Z"
            )
        )
        val res2 = HaokeUpdateVerifier.verifyEnvelope(envResigned, config, checkpoint = avail.checkpoint, nowMillis = nowMillis)
        assertTrue("Expected UpdateAvailable after re-sign, got $res2", res2 is UpdateVerifyResult.UpdateAvailable)

        // Mutating business field at the SAME revision MUST be rejected.
        val envTamperedRev = signEnvelope(
            kp,
            buildPublishedPayload(revision = 1L, versionName = "1.6.6-haoke.3-evil")
        )
        val res3 = HaokeUpdateVerifier.verifyEnvelope(envTamperedRev, config, checkpoint = avail.checkpoint, nowMillis = nowMillis)
        assertEquals(UpdateVerifyResult.Rejected("SAME_REVISION_TAMPER"), res3)
    }

    @Test
    fun verifyNoneAndWithdrawnStates() {
        val (kp, pub) = generateTestEd25519KeyPair()
        val config = buildConfig(pub)

        val nonePayload = JsonObject().apply {
            addProperty("schemaVersion", 1)
            addProperty("applicationId", testAppId)
            addProperty("channel", "stable")
            addProperty("revision", 0)
            addProperty("issuedAt", "2026-12-20T06:00:00.000Z")
            addProperty("expiresAt", "2026-12-21T06:00:00.000Z")
            addProperty("status", "none")
            add("release", JsonNull.INSTANCE)
        }.toString()
        val resNone = HaokeUpdateVerifier.verifyEnvelope(signEnvelope(kp, nonePayload), config, null, nowMillis)
        assertTrue(resNone is UpdateVerifyResult.UpToDate && resNone.status == "none")

        val withdrawnPayload = JsonObject().apply {
            addProperty("schemaVersion", 1)
            addProperty("applicationId", testAppId)
            addProperty("channel", "stable")
            addProperty("revision", 2)
            addProperty("issuedAt", "2026-12-20T06:00:00.000Z")
            addProperty("expiresAt", "2026-12-21T06:00:00.000Z")
            addProperty("status", "withdrawn")
            add("release", JsonNull.INSTANCE)
        }.toString()
        val resW = HaokeUpdateVerifier.verifyEnvelope(signEnvelope(kp, withdrawnPayload), config, null, nowMillis)
        assertTrue(resW is UpdateVerifyResult.UpToDate && resW.status == "withdrawn")
    }

    @Test
    fun rejectSecurityViolationsAndCrossProductConfusion() {
        val (kp, pub) = generateTestEd25519KeyPair()
        val config = buildConfig(pub, installedVersionCode = 38)

        // Wrong keyId
        val wrongKey = signEnvelope(kp, buildPublishedPayload(), keyId = "untrusted-key")
        assertEquals(UpdateVerifyResult.Rejected("UNTRUSTED_KEY"), HaokeUpdateVerifier.verifyEnvelope(wrongKey, config, null, nowMillis))

        // Wrong channel (QA envelope sent to stable client)
        val qaEnv = signEnvelope(kp, buildPublishedPayload(channel = "qa"))
        assertEquals(UpdateVerifyResult.Rejected("IDENTITY_MISMATCH"), HaokeUpdateVerifier.verifyEnvelope(qaEnv, config, null, nowMillis))

        // Cross-product softwareId
        val wrongSoft = signEnvelope(kp, buildPublishedPayload(softwareId = "other-software-id"))
        assertEquals(UpdateVerifyResult.Rejected("SOFTWARE_ID_MISMATCH"), HaokeUpdateVerifier.verifyEnvelope(wrongSoft, config, null, nowMillis))

        // Cross-product release URL
        val wrongUrl = signEnvelope(kp, buildPublishedPayload(pageUrl = "https://haoke.org/software/other-id/releases/r1"))
        assertEquals(UpdateVerifyResult.Rejected("UNTRUSTED_RELEASE_URL"), HaokeUpdateVerifier.verifyEnvelope(wrongUrl, config, null, nowMillis))

        // External non-haoke URL
        val evilUrl = signEnvelope(kp, buildPublishedPayload(pageUrl = "https://evil.example/download.apk"))
        assertEquals(UpdateVerifyResult.Rejected("UNTRUSTED_RELEASE_URL"), HaokeUpdateVerifier.verifyEnvelope(evilUrl, config, null, nowMillis))

        // Wrong signing certificate SHA-256
        val wrongCert = signEnvelope(kp, buildPublishedPayload(certSha = "f".repeat(64)))
        assertEquals(UpdateVerifyResult.Rejected("CERTIFICATE_MISMATCH"), HaokeUpdateVerifier.verifyEnvelope(wrongCert, config, null, nowMillis))

        // Expired
        val expired = signEnvelope(
            kp,
            buildPublishedPayload(issuedAt = "2026-12-18T00:00:00.000Z", expiresAt = "2026-12-19T00:00:00.000Z")
        )
        assertEquals(UpdateVerifyResult.Rejected("EXPIRED"), HaokeUpdateVerifier.verifyEnvelope(expired, config, null, nowMillis))

        // Validity window > 48h
        val tooLong = signEnvelope(
            kp,
            buildPublishedPayload(issuedAt = "2026-12-20T00:00:00.000Z", expiresAt = "2026-12-23T00:00:00.000Z")
        )
        assertEquals(UpdateVerifyResult.Rejected("INVALID_VALIDITY_WINDOW"), HaokeUpdateVerifier.verifyEnvelope(tooLong, config, null, nowMillis))

        // Revision rollback
        val rev1 = signEnvelope(kp, buildPublishedPayload(revision = 1L))
        assertEquals(
            UpdateVerifyResult.Rejected("REVISION_ROLLBACK"),
            HaokeUpdateVerifier.verifyEnvelope(rev1, config, checkpoint = UpdateCheckpoint(2L, "0".repeat(64)), nowMillis = nowMillis)
        )

        // Unsafe HTML in release notes
        val htmlNotes = signEnvelope(kp, buildPublishedPayload(notesZh = "更新 <script>alert(1)</script>"))
        assertEquals(UpdateVerifyResult.Rejected("UNSAFE_RELEASE_NOTES"), HaokeUpdateVerifier.verifyEnvelope(htmlNotes, config, null, nowMillis))
    }

    @Test
    fun incompatibleSdkAbiAndNonNewerVersion() {
        val (kp, pub) = generateTestEd25519KeyPair()
        val config = buildConfig(pub, installedVersionCode = 38, deviceSdk = 26, abis = listOf("armeabi-v7a"))

        val highSdk = signEnvelope(kp, buildPublishedPayload(minSdk = 31))
        val resSdk = HaokeUpdateVerifier.verifyEnvelope(highSdk, config, null, nowMillis)
        assertTrue(resSdk is UpdateVerifyResult.Incompatible && resSdk.reason == "INCOMPATIBLE_MIN_SDK")

        val wrongAbi = signEnvelope(kp, buildPublishedPayload(abis = listOf("arm64-v8a")))
        val resAbi = HaokeUpdateVerifier.verifyEnvelope(wrongAbi, config, null, nowMillis)
        assertTrue(resAbi is UpdateVerifyResult.Incompatible && resAbi.reason == "INCOMPATIBLE_ABI")

        val sameVer = signEnvelope(kp, buildPublishedPayload(versionCode = 38, abis = listOf("universal")))
        val resSame = HaokeUpdateVerifier.verifyEnvelope(sameVer, config, null, nowMillis)
        assertTrue(resSame is UpdateVerifyResult.UpToDate && resSame.status == "published_not_newer")
    }

    @Test
    fun rejectNonCanonicalBase64AndInvalidPayloadPadding() {
        val (_, pub) = generateTestEd25519KeyPair()
        val config = buildConfig(pub)

        // Unpadded base64 payload must be rejected
        val unpadded = """{"algorithm":"Ed25519","keyId":"$testKeyId","payload":"e30","signature":"${"A".repeat(86)}=="}"""
        assertEquals(
            UpdateVerifyResult.Rejected("INVALID_PAYLOAD_B64"),
            HaokeUpdateVerifier.verifyEnvelope(unpadded.toByteArray(Charsets.UTF_8), config, null, nowMillis)
        )

        // Non-canonical trailing bits before '==' ('AB==' has low nibble 0x1 != 0)
        val nonCanonical = """{"algorithm":"Ed25519","keyId":"$testKeyId","payload":"AB==","signature":"${"A".repeat(86)}=="}"""
        assertEquals(
            UpdateVerifyResult.Rejected("INVALID_PAYLOAD_B64"),
            HaokeUpdateVerifier.verifyEnvelope(nonCanonical.toByteArray(Charsets.UTF_8), config, null, nowMillis)
        )
    }
}
