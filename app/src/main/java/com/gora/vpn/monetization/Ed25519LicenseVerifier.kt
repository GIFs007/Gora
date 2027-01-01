package com.gora.vpn.monetization

import com.gora.vpn.security.StrictJsonObjectParser
import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters
import org.bouncycastle.crypto.signers.Ed25519Signer
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Base64

/**
 * Offline Ed25519 license code verifier implementing MY-APP-SPEC.md Appendix C.
 *
 * Format: `GORA1.<payload_b64url>.<signature_b64url>`
 * - Payload JSON (<= 4 KiB): {"v":1,"id":"...","product":"remove_ads","iat":...,"exp":null,"note":"..."}
 * - Signature: Ed25519 (64 bytes) over ASCII bytes of `GORA1.<payload_b64url>`
 * - Never logs raw codes or payloads.
 */
object Ed25519LicenseVerifier {

    private const val PREFIX = "GORA1"
    private const val MAX_CODE_CHARS = 4096
    private const val MAX_PAYLOAD_BYTES = 4096
    private const val REQUIRED_PRODUCT = "remove_ads"
    private const val REQUIRED_VERSION = 1L
    private val ID_REGEX = Regex("^[A-Za-z0-9_-]{1,64}$")

    enum class ErrorCode(val wireCode: String) {
        MALFORMED("malformed"),
        BAD_SIGNATURE("bad_signature"),
        WRONG_PRODUCT("wrong_product"),
        UNSUPPORTED_VERSION("unsupported_version"),
        EXPIRED("expired"),
        TOO_LARGE("too_large"),
        KEY_UNCONFIGURED("key_unconfigured")
    }

    data class VerifiedLicense(
        val id: String,
        val product: String,
        val issuedAtEpochSec: Long?,
        val expiresAtEpochSec: Long?,
        val note: String?,
        val fingerprint: String
    )

    sealed class Result {
        data class Valid(val license: VerifiedLicense) : Result()
        data class Invalid(val error: ErrorCode) : Result()
    }

    fun normalizeCode(raw: String): String =
        raw.filterNot { it.isWhitespace() }

    fun fingerprintHex16(normalizedCode: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(normalizedCode.toByteArray(StandardCharsets.UTF_8))
        return digest.take(8).joinToString("") { "%02x".format(it) }
    }

    fun verify(
        rawCode: String,
        publicKeyBase64: String,
        nowEpochSec: Long = System.currentTimeMillis() / 1000L
    ): Result {
        val normalized = normalizeCode(rawCode)
        if (normalized.isEmpty()) return Result.Invalid(ErrorCode.MALFORMED)
        if (normalized.length > MAX_CODE_CHARS) return Result.Invalid(ErrorCode.TOO_LARGE)

        val pubKeyBytes = decodePublicKey(publicKeyBase64)
            ?: return Result.Invalid(ErrorCode.KEY_UNCONFIGURED)

        val parts = normalized.split('.')
        if (parts.size != 3) return Result.Invalid(ErrorCode.MALFORMED)
        if (parts[0] != PREFIX) return Result.Invalid(ErrorCode.MALFORMED)

        val payloadPart = parts[1]
        val sigPart = parts[2]
        if (payloadPart.isEmpty() || sigPart.isEmpty()) return Result.Invalid(ErrorCode.MALFORMED)
        // Enforce unpadded base64url (reject '=' padding)
        if (payloadPart.contains('=') || sigPart.contains('=')) return Result.Invalid(ErrorCode.MALFORMED)

        val payloadBytes = decodeBase64UrlUnpadded(payloadPart)
            ?: return Result.Invalid(ErrorCode.MALFORMED)
        if (payloadBytes.size > MAX_PAYLOAD_BYTES) return Result.Invalid(ErrorCode.TOO_LARGE)

        val sigBytes = decodeBase64UrlUnpadded(sigPart)
            ?: return Result.Invalid(ErrorCode.MALFORMED)
        if (sigBytes.size != 64) return Result.Invalid(ErrorCode.BAD_SIGNATURE)

        val payloadJson = try {
            String(payloadBytes, StandardCharsets.UTF_8)
        } catch (_: Exception) {
            return Result.Invalid(ErrorCode.MALFORMED)
        }

        val map = try {
            StrictJsonObjectParser.parseObject(payloadJson, MAX_PAYLOAD_BYTES)
        } catch (_: StrictJsonObjectParser.ParseException.TooLarge) {
            return Result.Invalid(ErrorCode.TOO_LARGE)
        } catch (_: Exception) {
            return Result.Invalid(ErrorCode.MALFORMED)
        }

        // Validate schema fields
        val version = map["v"] as? Long ?: return Result.Invalid(ErrorCode.MALFORMED)
        if (version != REQUIRED_VERSION) return Result.Invalid(ErrorCode.UNSUPPORTED_VERSION)

        val product = map["product"] as? String ?: return Result.Invalid(ErrorCode.MALFORMED)
        if (product != REQUIRED_PRODUCT) return Result.Invalid(ErrorCode.WRONG_PRODUCT)

        val id = map["id"] as? String ?: return Result.Invalid(ErrorCode.MALFORMED)
        if (!ID_REGEX.matches(id)) return Result.Invalid(ErrorCode.MALFORMED)

        val iat = when (val raw = map["iat"]) {
            null -> null
            is Long -> raw
            else -> return Result.Invalid(ErrorCode.MALFORMED)
        }

        val exp = when (val raw = map["exp"]) {
            null -> null
            is Long -> raw
            else -> return Result.Invalid(ErrorCode.MALFORMED)
        }

        val note = when (val raw = map["note"]) {
            null -> null
            is String -> raw.take(120)
            else -> return Result.Invalid(ErrorCode.MALFORMED)
        }

        // Cryptographic signature check over ASCII bytes of `GORA1.<payload_b64url>`
        val signedBytes = "$PREFIX.$payloadPart".toByteArray(StandardCharsets.US_ASCII)
        val validSig = try {
            val signer = Ed25519Signer()
            signer.init(false, Ed25519PublicKeyParameters(pubKeyBytes, 0))
            signer.update(signedBytes, 0, signedBytes.size)
            signer.verifySignature(sigBytes)
        } catch (_: Exception) {
            false
        }
        if (!validSig) return Result.Invalid(ErrorCode.BAD_SIGNATURE)

        if (exp != null && exp <= nowEpochSec) {
            return Result.Invalid(ErrorCode.EXPIRED)
        }

        return Result.Valid(
            VerifiedLicense(
                id = id,
                product = product,
                issuedAtEpochSec = iat,
                expiresAtEpochSec = exp,
                note = note,
                fingerprint = fingerprintHex16(normalized)
            )
        )
    }

    private fun decodePublicKey(base64Key: String): ByteArray? {
        val trimmed = base64Key.trim()
        if (trimmed.isEmpty()) return null
        return try {
            val bytes = Base64.getDecoder().decode(trimmed)
            if (bytes.size == 32) bytes else null
        } catch (_: Exception) {
            null
        }
    }

    private fun decodeBase64UrlUnpadded(input: String): ByteArray? {
        return try {
            Base64.getUrlDecoder().decode(input)
        } catch (_: Exception) {
            null
        }
    }
}
