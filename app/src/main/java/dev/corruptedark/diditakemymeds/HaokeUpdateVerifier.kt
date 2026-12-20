/*
 * Did I Take My Meds? is a FOSS app to keep track of medications
 * GPL-3.0-or-later
 */

package dev.corruptedark.diditakemymeds

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.JsonPrimitive
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

data class UpdateCheckpoint(
    val revision: Long,
    val payloadSha256: String
)

data class HaokeReleaseOffer(
    val releaseId: String,
    val softwareId: String,
    val versionCode: Int,
    val versionName: String,
    val publishedAt: String,
    val releaseNotesZh: String,
    val releaseNotesEn: String,
    val releasePageUrl: String,
    val artifactSha256: String,
    val artifactSizeBytes: Long,
    val signingCertificateSha256: String,
    val minSdk: Int
)

sealed class UpdateVerifyResult {
    data class UpToDate(val status: String, val checkpoint: UpdateCheckpoint) : UpdateVerifyResult()
    data class Incompatible(val reason: String, val checkpoint: UpdateCheckpoint) : UpdateVerifyResult()
    data class UpdateAvailable(val offer: HaokeReleaseOffer, val checkpoint: UpdateCheckpoint) : UpdateVerifyResult()
    data class Rejected(val reason: String) : UpdateVerifyResult()
}

data class UpdateClientConfig(
    val softwareId: String,
    val applicationId: String,
    val channel: String,
    val installedVersionCode: Int,
    val installedCertSha256: String,
    val deviceSdkInt: Int,
    val deviceAbis: List<String>,
    val pinnedPublicKeys: Map<String, String>
)

/**
 * Verifies signed Haoke Android v1 client-update envelopes strictly following the
 * live Android v1 wire contract:
 * - Ed25519 signature over exact decoded base64 payload bytes
 * - Strict schemaVersion=1, applicationId, channel, softwareId, certificateSha256 binding
 * - 48h max validity window and 5m issuedAt clock-skew tolerance
 * - Monotonic revision with canonical business-field digest (ignoring issuedAt/expiresAt refreshes)
 * - Strict immutable haoke.org release page URL bound to the product's softwareId
 * - Android minSdk and ABI compatibility checks
 */
object HaokeUpdateVerifier {

    const val MAX_ENVELOPE_BYTES = 65_536
    const val MAX_PAYLOAD_BYTES = 32_768
    private const val MAX_VALIDITY_MILLIS = 48L * 60L * 60L * 1000L
    private const val MAX_CLOCK_SKEW_MILLIS = 5L * 60L * 1000L
    private val HEX64_REGEX = Regex("^[0-9a-f]{64}$")
    private val STANDARD_B64_REGEX = Regex("^[A-Za-z0-9+/]+={0,2}$")
    private val RELEASE_PATH_REGEX = Regex("^[A-Za-z0-9._-]+$")
    private val HTML_TAG_REGEX = Regex("<\\s*/?\\s*[A-Za-z][^>]*>")

    fun verifyEnvelope(
        envelopeBytes: ByteArray,
        config: UpdateClientConfig,
        checkpoint: UpdateCheckpoint?,
        nowMillis: Long = System.currentTimeMillis()
    ): UpdateVerifyResult {
        if (envelopeBytes.isEmpty() || envelopeBytes.size > MAX_ENVELOPE_BYTES) {
            return UpdateVerifyResult.Rejected("ENVELOPE_SIZE")
        }

        val envJson = runCatching {
            JsonParser.parseString(String(envelopeBytes, Charsets.UTF_8)).asJsonObject
        }.getOrNull() ?: return UpdateVerifyResult.Rejected("INVALID_ENVELOPE_JSON")

        val algorithm = envJson.stringOrNull("algorithm") ?: return UpdateVerifyResult.Rejected("MISSING_ALGORITHM")
        if (algorithm != "Ed25519") return UpdateVerifyResult.Rejected("UNSUPPORTED_ALGORITHM")

        val keyId = envJson.stringOrNull("keyId") ?: return UpdateVerifyResult.Rejected("MISSING_KEY_ID")
        val pinnedPubBase64 = config.pinnedPublicKeys[keyId] ?: return UpdateVerifyResult.Rejected("UNTRUSTED_KEY")

        val payloadBase64 = envJson.stringOrNull("payload") ?: return UpdateVerifyResult.Rejected("MISSING_PAYLOAD")
        val sigBase64 = envJson.stringOrNull("signature") ?: return UpdateVerifyResult.Rejected("MISSING_SIGNATURE")

        val pubBytes = decodeBase64Strict(pinnedPubBase64) ?: return UpdateVerifyResult.Rejected("INVALID_PUBLIC_KEY")
        val payloadBytes = decodeBase64Strict(payloadBase64) ?: return UpdateVerifyResult.Rejected("INVALID_PAYLOAD_B64")
        val sigBytes = decodeBase64Strict(sigBase64) ?: return UpdateVerifyResult.Rejected("INVALID_SIG_B64")

        if (payloadBytes.isEmpty() || payloadBytes.size > MAX_PAYLOAD_BYTES || sigBytes.size != 64 || pubBytes.size != 32) {
            return UpdateVerifyResult.Rejected("INVALID_CRYPTO_LENGTH")
        }

        // Verify signature over EXACT decoded payload bytes before interpreting JSON.
        if (!Ed25519Verifier.verify(pubBytes, payloadBytes, sigBytes)) {
            return UpdateVerifyResult.Rejected("INVALID_SIGNATURE")
        }

        val payload = runCatching {
            JsonParser.parseString(String(payloadBytes, Charsets.UTF_8)).asJsonObject
        }.getOrNull() ?: return UpdateVerifyResult.Rejected("INVALID_PAYLOAD_JSON")

        val schemaVersion = payload.intOrNull("schemaVersion") ?: return UpdateVerifyResult.Rejected("MISSING_SCHEMA")
        if (schemaVersion != 1) return UpdateVerifyResult.Rejected("UNKNOWN_SCHEMA")

        val appId = payload.stringOrNull("applicationId") ?: return UpdateVerifyResult.Rejected("MISSING_APP_ID")
        val channel = payload.stringOrNull("channel") ?: return UpdateVerifyResult.Rejected("MISSING_CHANNEL")
        if (appId != config.applicationId || channel != config.channel) {
            return UpdateVerifyResult.Rejected("IDENTITY_MISMATCH")
        }

        val revision = payload.longOrNull("revision") ?: return UpdateVerifyResult.Rejected("MISSING_REVISION")
        if (revision < 0L) return UpdateVerifyResult.Rejected("INVALID_REVISION")

        // Canonical digest over all business fields (excluding periodic re-sign issuedAt/expiresAt).
        val businessDigest = computeBusinessDigest(payload)
        if (checkpoint != null) {
            if (revision < checkpoint.revision) {
                return UpdateVerifyResult.Rejected("REVISION_ROLLBACK")
            }
            if (revision == checkpoint.revision && businessDigest != checkpoint.payloadSha256) {
                return UpdateVerifyResult.Rejected("SAME_REVISION_TAMPER")
            }
        }

        val issuedAt = parseUtcIsoMillis(payload.stringOrNull("issuedAt"))
            ?: return UpdateVerifyResult.Rejected("INVALID_ISSUED_AT")
        val expiresAt = parseUtcIsoMillis(payload.stringOrNull("expiresAt"))
            ?: return UpdateVerifyResult.Rejected("INVALID_EXPIRES_AT")
        if (expiresAt <= issuedAt || (expiresAt - issuedAt) > MAX_VALIDITY_MILLIS) {
            return UpdateVerifyResult.Rejected("INVALID_VALIDITY_WINDOW")
        }
        if (nowMillis < issuedAt - MAX_CLOCK_SKEW_MILLIS) {
            return UpdateVerifyResult.Rejected("NOT_YET_VALID")
        }
        if (nowMillis > expiresAt) {
            return UpdateVerifyResult.Rejected("EXPIRED")
        }

        val status = payload.stringOrNull("status") ?: return UpdateVerifyResult.Rejected("MISSING_STATUS")
        val releaseElem = payload.get("release")
        val newCheckpoint = UpdateCheckpoint(revision, businessDigest)

        if (status == "none") {
            if (revision != 0L) {
                return UpdateVerifyResult.Rejected("INVALID_NONE_REVISION")
            }
            if (releaseElem != null && !releaseElem.isJsonNull) {
                return UpdateVerifyResult.Rejected("NON_NULL_RELEASE_FOR_INACTIVE_STATUS")
            }
            return UpdateVerifyResult.UpToDate(status, newCheckpoint)
        }

        if (status == "withdrawn") {
            if (releaseElem != null && !releaseElem.isJsonNull) {
                return UpdateVerifyResult.Rejected("NON_NULL_RELEASE_FOR_INACTIVE_STATUS")
            }
            return UpdateVerifyResult.UpToDate(status, newCheckpoint)
        }

        if (status != "published") {
            return UpdateVerifyResult.Rejected("UNKNOWN_STATUS")
        }

        if (releaseElem == null || releaseElem.isJsonNull || !releaseElem.isJsonObject) {
            return UpdateVerifyResult.Rejected("MISSING_RELEASE")
        }
        val rel = releaseElem.asJsonObject

        val releaseId = rel.stringOrNull("releaseId")?.takeIf { it.isNotBlank() }
            ?: return UpdateVerifyResult.Rejected("MISSING_RELEASE_ID")
        val softwareId = rel.stringOrNull("softwareId")?.takeIf { it.isNotBlank() }
            ?: return UpdateVerifyResult.Rejected("MISSING_SOFTWARE_ID")
        if (softwareId != config.softwareId) {
            return UpdateVerifyResult.Rejected("SOFTWARE_ID_MISMATCH")
        }

        val versionCode = rel.intOrNull("versionCode") ?: return UpdateVerifyResult.Rejected("MISSING_VERSION_CODE")
        val versionName = rel.stringOrNull("versionName")?.takeIf { it.isNotBlank() }
            ?: return UpdateVerifyResult.Rejected("MISSING_VERSION_NAME")
        if (versionCode <= 0) return UpdateVerifyResult.Rejected("INVALID_VERSION_CODE")

        val publishedAt = rel.stringOrNull("publishedAt") ?: ""
        if (publishedAt.isNotEmpty() && parseUtcIsoMillis(publishedAt) == null) {
            return UpdateVerifyResult.Rejected("INVALID_PUBLISHED_AT")
        }

        val releasePageUrl = (
            rel.stringOrNull("pageUrl")
                ?: rel.stringOrNull("releasePageUrl")
                ?: rel.stringOrNull("versionPageUrl")
            )?.trim() ?: return UpdateVerifyResult.Rejected("MISSING_RELEASE_URL")
        if (!isTrustedReleasePageUrl(releasePageUrl, config.softwareId)) {
            return UpdateVerifyResult.Rejected("UNTRUSTED_RELEASE_URL")
        }

        val artifactSha = (
            rel.stringOrNull("apkSha256")
                ?: rel.stringOrNull("artifactSha256")
                ?: rel.stringOrNull("sha256")
            )?.lowercase(Locale.ROOT) ?: return UpdateVerifyResult.Rejected("MISSING_ARTIFACT_SHA256")
        if (!HEX64_REGEX.matches(artifactSha)) {
            return UpdateVerifyResult.Rejected("INVALID_ARTIFACT_SHA256")
        }

        val artifactSize = rel.longOrNull("sizeBytes") ?: rel.longOrNull("artifactSizeBytes") ?: -1L
        if (artifactSize <= 0L) return UpdateVerifyResult.Rejected("INVALID_ARTIFACT_SIZE")

        val certSha = (
            rel.stringOrNull("certificateSha256")
                ?: rel.stringOrNull("signingCertificateSha256")
            )?.lowercase(Locale.ROOT) ?: return UpdateVerifyResult.Rejected("MISSING_CERT_SHA256")
        if (!HEX64_REGEX.matches(certSha) || certSha != config.installedCertSha256.lowercase(Locale.ROOT)) {
            return UpdateVerifyResult.Rejected("CERTIFICATE_MISMATCH")
        }

        val (notesZh, notesEn) = extractLocalizedNotes(rel)
            ?: return UpdateVerifyResult.Rejected("UNSAFE_RELEASE_NOTES")

        val minSdk = rel.intOrNull("minSdk") ?: rel.intOrNull("minSdkVersion") ?: 21
        if (config.deviceSdkInt < minSdk) {
            return UpdateVerifyResult.Incompatible("INCOMPATIBLE_MIN_SDK", newCheckpoint)
        }

        val abisElem = rel.get("abis") ?: rel.get("supportedAbis")
        if (abisElem != null && abisElem.isJsonArray && abisElem.asJsonArray.size() > 0) {
            val allowedAbis = abisElem.asJsonArray.mapNotNull {
                runCatching { it.asString.trim() }.getOrNull()?.takeIf { s -> s.isNotEmpty() }
            }.toSet()
            if (allowedAbis.isNotEmpty() && !allowedAbis.contains("universal") &&
                config.deviceAbis.none { it in allowedAbis }
            ) {
                return UpdateVerifyResult.Incompatible("INCOMPATIBLE_ABI", newCheckpoint)
            }
        }

        if (versionCode <= config.installedVersionCode) {
            return UpdateVerifyResult.UpToDate("published_not_newer", newCheckpoint)
        }

        val offer = HaokeReleaseOffer(
            releaseId = releaseId,
            softwareId = softwareId,
            versionCode = versionCode,
            versionName = versionName,
            publishedAt = publishedAt,
            releaseNotesZh = notesZh,
            releaseNotesEn = notesEn,
            releasePageUrl = releasePageUrl,
            artifactSha256 = artifactSha,
            artifactSizeBytes = artifactSize,
            signingCertificateSha256 = certSha,
            minSdk = minSdk
        )
        return UpdateVerifyResult.UpdateAvailable(offer, newCheckpoint)
    }

    private fun extractLocalizedNotes(rel: JsonObject): Pair<String, String>? {
        val notesElem: JsonElement? = rel.get("notes") ?: rel.get("releaseNotes")
        val (zh, en) = if (notesElem != null && notesElem.isJsonObject) {
            val obj = notesElem.asJsonObject
            val zhRaw = obj.stringOrNull("zh") ?: obj.stringOrNull("zh-CN") ?: ""
            val enRaw = obj.stringOrNull("en") ?: obj.stringOrNull("en-US") ?: zhRaw
            zhRaw.ifBlank { enRaw } to enRaw.ifBlank { zhRaw }
        } else {
            val plain = rel.stringOrNull("notes") ?: rel.stringOrNull("releaseNotes") ?: ""
            val enRaw = rel.stringOrNull("releaseNotesEn") ?: plain
            plain.ifBlank { enRaw } to enRaw.ifBlank { plain }
        }
        if (!isSafePlainText(zh) || !isSafePlainText(en)) return null
        return zh to en
    }

    private fun isSafePlainText(text: String): Boolean {
        for (ch in text) {
            val code = ch.code
            if (code < 0x20 && ch != '\n' && ch != '\r' && ch != '\t') return false
            if (code == 0x7F) return false
        }
        if (HTML_TAG_REGEX.containsMatchIn(text)) return false
        return true
    }

    private fun isTrustedReleasePageUrl(url: String, softwareId: String): Boolean {
        val prefixes = listOf(
            "https://haoke.org/software/$softwareId/releases/",
            "https://www.haoke.org/software/$softwareId/releases/"
        )
        val matchedPrefix = prefixes.firstOrNull { url.startsWith(it) } ?: return false
        val tail = url.removePrefix(matchedPrefix)
        if (tail.isEmpty() || tail.contains("?") || tail.contains("#") || tail.contains("..")) return false
        return tail.split("/").all { segment -> RELEASE_PATH_REGEX.matches(segment) }
    }

    private fun computeBusinessDigest(payload: JsonObject): String {
        val sb = StringBuilder()
        appendCanonicalJson(payload, sb, excludeTopLevel = setOf("issuedAt", "expiresAt"))
        return sha256Hex(sb.toString().toByteArray(Charsets.UTF_8))
    }

    private fun appendCanonicalJson(
        el: JsonElement?,
        out: StringBuilder,
        excludeTopLevel: Set<String> = emptySet()
    ) {
        when {
            el == null || el.isJsonNull -> out.append("null")
            el.isJsonPrimitive -> {
                val p: JsonPrimitive = el.asJsonPrimitive
                when {
                    p.isBoolean -> out.append(p.asBoolean)
                    p.isNumber -> out.append(p.asBigDecimal.stripTrailingZeros().toPlainString())
                    else -> {
                        out.append('"')
                        for (c in p.asString) {
                            when (c) {
                                '\\' -> out.append("\\\\")
                                '"' -> out.append("\\\"")
                                '\n' -> out.append("\\n")
                                '\r' -> out.append("\\r")
                                '\t' -> out.append("\\t")
                                else -> out.append(c)
                            }
                        }
                        out.append('"')
                    }
                }
            }
            el.isJsonArray -> {
                val arr: JsonArray = el.asJsonArray
                out.append('[')
                for (i in 0 until arr.size()) {
                    if (i > 0) out.append(',')
                    appendCanonicalJson(arr[i], out)
                }
                out.append(']')
            }
            el.isJsonObject -> {
                val obj: JsonObject = el.asJsonObject
                val keys = obj.keySet().filter { it !in excludeTopLevel }.sorted()
                out.append('{')
                keys.forEachIndexed { idx, key ->
                    if (idx > 0) out.append(',')
                    out.append('"').append(key).append("\":")
                    appendCanonicalJson(obj.get(key), out)
                }
                out.append('}')
            }
        }
    }

    private fun decodeBase64Strict(value: String): ByteArray? {
        if (value.isEmpty() || value.length % 4 != 0) return null
        if (!STANDARD_B64_REGEX.matches(value)) return null
        val pad = when {
            value.endsWith("==") -> 2
            value.endsWith("=") -> 1
            else -> 0
        }
        val outLen = (value.length / 4) * 3 - pad
        if (outLen < 0) return null
        val out = ByteArray(outLen)
        var outIdx = 0
        var i = 0
        while (i < value.length) {
            val c0 = base64CharValue(value[i])
            val c1 = base64CharValue(value[i + 1])
            val isLast = (i + 4 == value.length)
            val c2 = if (isLast && value[i + 2] == '=') -1 else base64CharValue(value[i + 2])
            val c3 = if (isLast && value[i + 3] == '=') -1 else base64CharValue(value[i + 3])
            if (c0 < 0 || c1 < 0) return null
            if (!isLast && (c2 < 0 || c3 < 0)) return null
            if (isLast && c2 == -1 && c3 != -1) return null
            if (c2 < -1 || c3 < -1) return null

            val b0 = (c0 shl 2) or (c1 ushr 4)
            out[outIdx++] = b0.toByte()
            if (c2 >= 0) {
                val b1 = ((c1 and 0x0F) shl 4) or (c2 ushr 2)
                out[outIdx++] = b1.toByte()
                if (c3 >= 0) {
                    val b2 = ((c2 and 0x03) shl 6) or c3
                    out[outIdx++] = b2.toByte()
                } else if ((c2 and 0x03) != 0) {
                    // Reject non-canonical trailing bits before single '='
                    return null
                }
            } else if ((c1 and 0x0F) != 0) {
                // Reject non-canonical trailing bits before '=='
                return null
            }
            i += 4
        }
        return out
    }

    private fun base64CharValue(c: Char): Int {
        return when (c) {
            in 'A'..'Z' -> c - 'A'
            in 'a'..'z' -> c - 'a' + 26
            in '0'..'9' -> c - '0' + 52
            '+' -> 62
            '/' -> 63
            else -> -2
        }
    }

    private fun sha256Hex(bytes: ByteArray): String {
        val hash = MessageDigest.getInstance("SHA-256").digest(bytes)
        val sb = StringBuilder(64)
        hash.forEach { b -> sb.append(String.format(Locale.ROOT, "%02x", b.toInt() and 0xFF)) }
        return sb.toString()
    }

    internal fun parseUtcIsoMillis(iso: String?): Long? {
        if (iso.isNullOrBlank()) return null
        val patterns = listOf(
            "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
            "yyyy-MM-dd'T'HH:mm:ss'Z'"
        )
        for (pattern in patterns) {
            val parsed = runCatching {
                SimpleDateFormat(pattern, Locale.ROOT).apply {
                    timeZone = TimeZone.getTimeZone("UTC")
                    isLenient = false
                }.parse(iso)?.time
            }.getOrNull()
            if (parsed != null) return parsed
        }
        return null
    }

    private fun JsonObject.stringOrNull(key: String): String? {
        val el = get(key) ?: return null
        if (el.isJsonNull || !el.isJsonPrimitive) return null
        return runCatching { el.asString }.getOrNull()
    }

    private fun JsonObject.intOrNull(key: String): Int? {
        val el = get(key) ?: return null
        if (el.isJsonNull || !el.isJsonPrimitive) return null
        return runCatching { el.asInt }.getOrNull()
    }

    private fun JsonObject.longOrNull(key: String): Long? {
        val el = get(key) ?: return null
        if (el.isJsonNull || !el.isJsonPrimitive) return null
        return runCatching { el.asLong }.getOrNull()
    }
}
