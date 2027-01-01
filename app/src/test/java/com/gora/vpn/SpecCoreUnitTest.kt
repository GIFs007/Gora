package com.gora.vpn

import com.gora.vpn.data.model.RoutingRuleValidator
import com.gora.vpn.data.model.RuleAction
import com.gora.vpn.data.model.RuleMatchType
import com.gora.vpn.data.transfer.UpstreamConfigCodec
import com.gora.vpn.monetization.Ed25519LicenseVerifier
import com.gora.vpn.security.StrictJsonObjectParser
import com.gora.vpn.update.UpdateChecker
import org.bouncycastle.crypto.generators.Ed25519KeyPairGenerator
import org.bouncycastle.crypto.params.Ed25519KeyGenerationParameters
import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters
import org.bouncycastle.crypto.signers.Ed25519Signer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.util.Base64

class SpecCoreUnitTest {

    private lateinit var testPrivKey: Ed25519PrivateKeyParameters
    private lateinit var testPubKeyB64: String
    private val fixedNow = 1_800_000_000L

    @Before
    fun setUp() {
        val gen = Ed25519KeyPairGenerator()
        gen.init(Ed25519KeyGenerationParameters(SecureRandom(ByteArray(32) { it.toByte() })))
        val pair = gen.generateKeyPair()
        testPrivKey = pair.private as Ed25519PrivateKeyParameters
        val pubKey = pair.public as Ed25519PublicKeyParameters
        testPubKeyB64 = Base64.getEncoder().encodeToString(pubKey.encoded)
    }

    private fun signCode(
        payloadJson: String,
        prefix: String = "GORA1",
        privKey: Ed25519PrivateKeyParameters = testPrivKey
    ): String {
        val payloadB64 = Base64.getUrlEncoder().withoutPadding()
            .encodeToString(payloadJson.toByteArray(StandardCharsets.UTF_8))
        val signingInput = "$prefix.$payloadB64".toByteArray(StandardCharsets.US_ASCII)
        val signer = Ed25519Signer()
        signer.init(true, privKey)
        signer.update(signingInput, 0, signingInput.size)
        val sig = signer.generateSignature()
        val sigB64 = Base64.getUrlEncoder().withoutPadding().encodeToString(sig)
        return "$prefix.$payloadB64.$sigB64"
    }

    // --- Ed25519LicenseVerifier ---

    @Test
    fun `valid lifetime license passes verification`() {
        val payload = """{"v":1,"id":"ord_123-abc","product":"remove_ads","iat":1700000000,"exp":null,"note":"Supporter"}"""
        val code = signCode(payload)
        val result = Ed25519LicenseVerifier.verify(code, testPubKeyB64, fixedNow)
        assertTrue("Expected valid license, got $result", result is Ed25519LicenseVerifier.Result.Valid)
        val lic = (result as Ed25519LicenseVerifier.Result.Valid).license
        assertEquals("ord_123-abc", lic.id)
        assertEquals("remove_ads", lic.product)
        assertEquals(null, lic.expiresAtEpochSec)
        assertEquals("Supporter", lic.note)
        assertEquals(16, lic.fingerprint.length)
        assertTrue(lic.fingerprint.all { it in '0'..'9' || it in 'a'..'f' })
    }

    @Test
    fun `valid license with future expiry and whitespace passes`() {
        val payload = """{"v":1,"id":"future_1","product":"remove_ads","iat":1790000000,"exp":1900000000}"""
        val code = signCode(payload)
        val wrapped = "  ${code.chunked(24).joinToString("\n")}  "
        val result = Ed25519LicenseVerifier.verify(wrapped, testPubKeyB64, fixedNow)
        assertTrue(result is Ed25519LicenseVerifier.Result.Valid)
        val clean = Ed25519LicenseVerifier.verify(code, testPubKeyB64, fixedNow) as Ed25519LicenseVerifier.Result.Valid
        assertEquals(
            clean.license.fingerprint,
            (result as Ed25519LicenseVerifier.Result.Valid).license.fingerprint
        )
    }

    @Test
    fun `expired license is rejected`() {
        val payload = """{"v":1,"id":"exp_1","product":"remove_ads","iat":1600000000,"exp":1700000000}"""
        val result = Ed25519LicenseVerifier.verify(signCode(payload), testPubKeyB64, fixedNow)
        assertEquals(
            Ed25519LicenseVerifier.Result.Invalid(Ed25519LicenseVerifier.ErrorCode.EXPIRED),
            result
        )
    }

    @Test
    fun `tampered payload fails signature verification`() {
        val payload = """{"v":1,"id":"good_id","product":"remove_ads","exp":null}"""
        val code = signCode(payload)
        val parts = code.split('.')
        val forgedPayload = Base64.getUrlEncoder().withoutPadding()
            .encodeToString("""{"v":1,"id":"evil_id","product":"remove_ads","exp":null}""".toByteArray(StandardCharsets.UTF_8))
        val result = Ed25519LicenseVerifier.verify("${parts[0]}.$forgedPayload.${parts[2]}", testPubKeyB64, fixedNow)
        assertEquals(
            Ed25519LicenseVerifier.Result.Invalid(Ed25519LicenseVerifier.ErrorCode.BAD_SIGNATURE),
            result
        )
    }

    @Test
    fun `wrong product and unsupported version are rejected`() {
        val wrongProd = signCode("""{"v":1,"id":"p1","product":"other_app","exp":null}""")
        assertEquals(
            Ed25519LicenseVerifier.Result.Invalid(Ed25519LicenseVerifier.ErrorCode.WRONG_PRODUCT),
            Ed25519LicenseVerifier.verify(wrongProd, testPubKeyB64, fixedNow)
        )
        val badVer = signCode("""{"v":2,"id":"p2","product":"remove_ads","exp":null}""")
        assertEquals(
            Ed25519LicenseVerifier.Result.Invalid(Ed25519LicenseVerifier.ErrorCode.UNSUPPORTED_VERSION),
            Ed25519LicenseVerifier.verify(badVer, testPubKeyB64, fixedNow)
        )
    }

    @Test
    fun `duplicate key in signed payload is rejected as malformed`() {
        val dupPayload = """{"v":1,"id":"a","id":"b","product":"remove_ads","exp":null}"""
        val result = Ed25519LicenseVerifier.verify(signCode(dupPayload), testPubKeyB64, fixedNow)
        assertEquals(
            Ed25519LicenseVerifier.Result.Invalid(Ed25519LicenseVerifier.ErrorCode.MALFORMED),
            result
        )
    }

    @Test
    fun `padded base64url wrong prefix and unconfigured key are rejected`() {
        val payload = """{"v":1,"id":"x","product":"remove_ads","exp":null}"""
        val code = signCode(payload)
        assertEquals(
            Ed25519LicenseVerifier.Result.Invalid(Ed25519LicenseVerifier.ErrorCode.KEY_UNCONFIGURED),
            Ed25519LicenseVerifier.verify(code, "", fixedNow)
        )
        assertEquals(
            Ed25519LicenseVerifier.Result.Invalid(Ed25519LicenseVerifier.ErrorCode.MALFORMED),
            Ed25519LicenseVerifier.verify("GORA2." + code.substringAfter('.'), testPubKeyB64, fixedNow)
        )
        val parts = code.split('.')
        assertEquals(
            Ed25519LicenseVerifier.Result.Invalid(Ed25519LicenseVerifier.ErrorCode.MALFORMED),
            Ed25519LicenseVerifier.verify("${parts[0]}.${parts[1]}=${parts[2]}", testPubKeyB64, fixedNow)
        )
        assertEquals(
            Ed25519LicenseVerifier.Result.Invalid(Ed25519LicenseVerifier.ErrorCode.MALFORMED),
            Ed25519LicenseVerifier.verify("${parts[0]}.${parts[1]}.${parts[2]}=", testPubKeyB64, fixedNow)
        )
    }

    @Test
    fun `oversized code is rejected`() {
        val huge = "GORA1." + "A".repeat(4200) + ".sig"
        assertEquals(
            Ed25519LicenseVerifier.Result.Invalid(Ed25519LicenseVerifier.ErrorCode.TOO_LARGE),
            Ed25519LicenseVerifier.verify(huge, testPubKeyB64, fixedNow)
        )
    }

    @Test
    fun `invalid id characters rejected`() {
        val badId = signCode("""{"v":1,"id":"bad id!","product":"remove_ads","exp":null}""")
        assertEquals(
            Ed25519LicenseVerifier.Result.Invalid(Ed25519LicenseVerifier.ErrorCode.MALFORMED),
            Ed25519LicenseVerifier.verify(badId, testPubKeyB64, fixedNow)
        )
    }

    // --- StrictJsonObjectParser ---

    @Test
    fun `strict json parser handles bom and rejects invalid structures`() {
        val parsed = StrictJsonObjectParser.parseObject("\uFEFF{\"a\": 1, \"b\": true}")
        assertEquals(1L, parsed["a"])
        assertEquals(true, parsed["b"])

        assertThrowsParse<StrictJsonObjectParser.ParseException.DuplicateKey> {
            StrictJsonObjectParser.parseObject("""{"k":1,"k":2}""")
        }
        assertThrowsParse<StrictJsonObjectParser.ParseException.DuplicateKey> {
            StrictJsonObjectParser.parseObject("""{"nested":{"x":1,"x":2}}""")
        }
        assertThrowsParse<StrictJsonObjectParser.ParseException.Malformed> {
            StrictJsonObjectParser.parseObject("""[1,2,3]""")
        }
        assertThrowsParse<StrictJsonObjectParser.ParseException.Malformed> {
            StrictJsonObjectParser.parseObject("""{"a":1} trailing""")
        }
        assertThrowsParse<StrictJsonObjectParser.ParseException.TooLarge> {
            StrictJsonObjectParser.parseObject("""{"a":"1234567890"}""", maxBytes = 10)
        }
    }

    private inline fun <reified T : Throwable> assertThrowsParse(block: () -> Unit) {
        var caught: Throwable? = null
        try {
            block()
        } catch (t: Throwable) {
            caught = t
        }
        assertTrue("Expected ${T::class.java.simpleName}, got $caught", caught is T)
    }

    // --- UpstreamConfigCodec (import) ---

    @Test
    fun `upstream config import accepts bom unknown fields and detects custom endpoint`() {
        val json = "\uFEFF" + """
            {
              "private_key": "priv123",
              "id": "dev-001",
              "access_token": "tok-abc",
              "endpoint_pub_key": "pub-xyz",
              "ipv4": "172.16.0.2",
              "ipv6": "2606:4700:110::2",
              "endpoint_v4": "162.159.193.10",
              "unknown_future_field": 42
            }
        """.trimIndent()
        val res = UpstreamConfigCodec.importConfig(json)
        assertTrue(res is UpstreamConfigCodec.ImportResult.Success)
        val cfg = (res as UpstreamConfigCodec.ImportResult.Success).config
        assertEquals("dev-001", cfg.account.deviceId)
        assertEquals("162.159.193.10:2408", cfg.account.defaultEndpoint)
        assertTrue(cfg.hasCustomConsumerEndpoint)
        assertEquals(null, cfg.zeroTrustTeam)
    }

    @Test
    fun `upstream config import handles zero trust team and rejects bad inputs`() {
        val ztJson = """
            {
              "private_key": "priv",
              "id": "zt-1",
              "access_token": "tok",
              "endpoint_pub_key": "pub",
              "ipv4": "172.16.0.2",
              "zero_trust_team": "AcmeCorp"
            }
        """.trimIndent()
        val res = UpstreamConfigCodec.importConfig(ztJson) as UpstreamConfigCodec.ImportResult.Success
        assertEquals("acmecorp", res.config.zeroTrustTeam)
        assertEquals("team", res.config.account.accountType)
        assertFalse(res.config.hasCustomConsumerEndpoint)

        val dotId = ztJson.replace("zt-1", "..")
        assertTrue(UpstreamConfigCodec.importConfig(dotId) is UpstreamConfigCodec.ImportResult.Error)

        val missingIpv4 = ztJson.replace("\"ipv4\": \"172.16.0.2\",", "")
        assertTrue(UpstreamConfigCodec.importConfig(missingIpv4) is UpstreamConfigCodec.ImportResult.Error)

        val dup = """{"id":"a","id":"b","private_key":"p","access_token":"t","endpoint_pub_key":"e","ipv4":"172.16.0.2"}"""
        assertTrue(UpstreamConfigCodec.importConfig(dup) is UpstreamConfigCodec.ImportResult.Error)
    }

    // --- RoutingRuleValidator ---

    @Test
    fun `routing rule validator handles domains cidrs and bulk paste`() {
        assertTrue(RoutingRuleValidator.isValidDomain("example.com"))
        assertTrue(RoutingRuleValidator.isValidDomain("*.Sub.Example.COM"))
        assertFalse(RoutingRuleValidator.isValidDomain("not a domain!"))

        assertTrue(RoutingRuleValidator.isValidCidr("10.0.0.0/8"))
        assertTrue(RoutingRuleValidator.isValidCidr("2606:4700::/32"))
        assertFalse(RoutingRuleValidator.isValidCidr("256.0.0.1/24"))
        assertFalse(RoutingRuleValidator.isValidCidr("1.1.1.1/33"))

        val bulk = """
            # comment line
            *.Example.com

            192.168.1.0/24
            bad entry !!!
        """.trimIndent()
        val parsed = RoutingRuleValidator.parseBulkPaste(bulk, RuleAction.DIRECT)
        assertEquals(2, parsed.validRules.size)
        assertEquals("example.com", parsed.validRules[0].value)
        assertEquals(RuleMatchType.DOMAIN_SUFFIX, parsed.validRules[0].matchType)
        assertEquals("192.168.1.0/24", parsed.validRules[1].value)
        assertEquals(RuleMatchType.IP_CIDR, parsed.validRules[1].matchType)
        assertEquals(1, parsed.lineErrors.size)
        assertEquals(5, parsed.lineErrors[0].first)
    }

    // --- UpdateChecker.compareSemver ---

    @Test
    fun `semver comparison handles standard versions`() {
        assertEquals(0, UpdateChecker.compareSemver("1.2.3", "1.2.3"))
        assertEquals(0, UpdateChecker.compareSemver("1.0", "1.0.0"))
        assertTrue(UpdateChecker.compareSemver("1.2.4", "1.2.3") > 0)
        assertTrue(UpdateChecker.compareSemver("2.0.0", "1.9.9") > 0)
        assertTrue(UpdateChecker.compareSemver("1.1.0", "1.2.0") < 0)
        assertEquals(0, UpdateChecker.compareSemver("1.2.3-beta.1", "1.2.3"))
    }
}
