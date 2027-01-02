package com.gora.vpn.data.network

import android.content.Context
import android.util.Base64
import com.gora.vpn.data.model.WarpAccount
import com.gora.vpn.data.preferences.GoraPreferences
import java.math.BigInteger
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.Provider
import java.security.KeyStore
import java.security.PrivateKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Date
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.bouncycastle.asn1.x509.SubjectPublicKeyInfo
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import org.json.JSONObject

/**
 * MASQUE identity enrollment (step 3) — the credentials the Rust MASQUE
 * transport needs to authenticate to Cloudflare.
 *
 * Flow, adapted from Usque's enrollment (MIT, see
 * `rust/masque-engine/NOTICE.md`; `crates/usque-core/src/registration.rs`
 * `RegistrationClient::enroll` and `identity.rs` `MasqueKeyPair` — read as
 * reference, no Usque code copied):
 *
 * 1. Generate a P-256 (secp256r1) keypair on-device.
 * 2. PATCH `https://api.cloudflareclient.com/v0a4471/reg/{device_id}` with
 *    Bearer = the existing WARP account token, body
 *    `{"key": base64(SPKI DER), "key_type": "secp256r1",
 *    "tunnel_type": "masque", "name": "Gora Android"}`.
 *    Fallback host: `api.devices.cloudflare.com` (same path).
 *    Headers: `User-Agent: WARP for Android`,
 *    `CF-Client-Version: a-6.35-4471` (Usque's confirmed pairing with
 *    API version v0a4471).
 * 3. The response's `config.peers[0].public_key` is the PEM P-256 public
 *    key of the MASQUE endpoint — the endpoint pin the client must trust.
 *    `config.interface.addresses` carries the assigned tunnel addresses.
 *
 * What is stored: only the P-256 private key (PKCS#8 PEM) + the endpoint
 * pin + assigned addresses + enrollment time, AES-256-GCM encrypted with
 * a key held in the Android Keystore. The private key is never logged and
 * never stored in plain text. There is NO stored certificate: like Usque
 * (`h2.rs` `self_signed_certificate`), the mTLS client certificate is a
 * self-signed cert generated fresh from the stored private key on every
 * MASQUE start (serial 0, empty subject/issuer, 1-day validity), so a
 * stored cert can never go stale — re-enrollment is only needed when the
 * identity is missing or belongs to a different WARP device id.
 *
 * Honest limits: enrollment talks to `api.cloudflareclient.com`, the same
 * host the user's network resets for WARP registration — if that host is
 * reset, enrollment fails and the caller must fall back to WireGuard.
 * Enrollment does NOT re-implement WARP registration; it reuses Gora's
 * existing [WarpAccount] (device id + token).
 */
data class MasqueIdentity(
    val deviceId: String,
    /** PKCS#8 PEM private key (P-256). Encrypted at rest; never log. */
    val privateKeyPkcs8Pem: String,
    /** PEM P-256 public key of the MASQUE endpoint (enrollment pin). */
    val endpointPinSpkiPem: String,
    val assignedIpv4: String,
    val assignedIpv6: String,
    val enrolledAtMs: Long,
)

class MasqueIdentityManager(
    private val context: Context,
    private val preferences: GoraPreferences,
    private val warpApi: WarpApiClient,
) {

    /**
     * Return the stored identity for this WARP account, enrolling a fresh
     * one first when none exists or when the stored one belongs to a
     * different device id. A stored identity is reused across connects —
     * the endpoint pin does not expire and the client certificate is
     * regenerated fresh on every start, so no periodic re-enrollment.
     */
    suspend fun ensureIdentity(account: WarpAccount): Result<MasqueIdentity> {
        runCatching { loadStoredIdentity() }.getOrNull()
            ?.takeIf { it.deviceId == account.deviceId }
            ?.let { return Result.success(it) }
        return enroll(account)
    }

    /** Forget the MASQUE identity (e.g. WARP account cleared/rotated). */
    suspend fun clearIdentity() {
        preferences.clearMasqueIdentity()
    }

    /**
     * Side-effect-free read: true when a stored identity exists for this
     * WARP device id. Never enrolls — safe to call from the UI.
     */
    suspend fun hasCachedIdentity(deviceId: String): Boolean =
        runCatching { loadStoredIdentity() }.getOrNull()?.deviceId == deviceId

    private suspend fun enroll(account: WarpAccount): Result<MasqueIdentity> {
        return runCatching {
            val keyPair = KeyPairGenerator.getInstance("EC").apply {
                initialize(ECGenParameterSpec("secp256r1"))
            }.generateKeyPair()

            val spkiDer = keyPair.public.encoded // X.509 SubjectPublicKeyInfo DER
            val spkiBase64 = Base64.encodeToString(spkiDer, Base64.NO_WRAP)
            val enrolled = warpApi.enrollMasqueIdentity(account, spkiBase64)
                .getOrElse { throw it }

            val identity = MasqueIdentity(
                deviceId = account.deviceId,
                privateKeyPkcs8Pem = pemEncode("PRIVATE KEY", keyPair.private.encoded),
                endpointPinSpkiPem = enrolled.endpointPinPem,
                assignedIpv4 = enrolled.assignedIpv4,
                assignedIpv6 = enrolled.assignedIpv6,
                enrolledAtMs = System.currentTimeMillis(),
            )
            saveStoredIdentity(identity)
            identity
        }
    }

    private suspend fun loadStoredIdentity(): MasqueIdentity? {
        val encrypted = preferences.getMasqueIdentityEncrypted() ?: return null
        val plaintext = decrypt(encrypted) ?: return null
        val json = JSONObject(plaintext)
        return MasqueIdentity(
            deviceId = json.optString("device_id"),
            privateKeyPkcs8Pem = json.optString("private_key_pkcs8_pem"),
            endpointPinSpkiPem = json.optString("endpoint_pin_spki_pem"),
            assignedIpv4 = json.optString("assigned_ipv4"),
            assignedIpv6 = json.optString("assigned_ipv6"),
            enrolledAtMs = json.optLong("enrolled_at_ms", 0L),
        ).takeIf { it.deviceId.isNotBlank() && it.privateKeyPkcs8Pem.isNotBlank() }
    }

    private suspend fun saveStoredIdentity(identity: MasqueIdentity) {
        val json = JSONObject().apply {
            put("device_id", identity.deviceId)
            put("private_key_pkcs8_pem", identity.privateKeyPkcs8Pem)
            put("endpoint_pin_spki_pem", identity.endpointPinSpkiPem)
            put("assigned_ipv4", identity.assignedIpv4)
            put("assigned_ipv6", identity.assignedIpv6)
            put("enrolled_at_ms", identity.enrolledAtMs)
        }.toString()
        preferences.saveMasqueIdentityEncrypted(encrypt(json))
    }

    // ---- Android Keystore AES-256-GCM envelope (private key at rest) ----

    private fun getOrCreateSecretKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        keyStore.getKey(KEYSTORE_ALIAS, null)?.let { return it as SecretKey }
        return KeyGenerator.getInstance("AES", "AndroidKeyStore").apply {
            init(
                android.security.keystore.KeyGenParameterSpec.Builder(
                    KEYSTORE_ALIAS,
                    android.security.keystore.KeyProperties.PURPOSE_ENCRYPT or
                        android.security.keystore.KeyProperties.PURPOSE_DECRYPT,
                )
                    .setBlockModes(android.security.keystore.KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(android.security.keystore.KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build()
            )
        }.generateKey()
    }

    /** Returns Base64(IV || ciphertext). Null only on a crypto failure. */
    private fun encrypt(plaintext: String): String? = runCatching {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey())
        val iv = cipher.iv // 12 bytes, random per encryption
        val ciphertext = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        Base64.encodeToString(iv + ciphertext, Base64.NO_WRAP)
    }.getOrNull()

    private fun decrypt(encoded: String): String? = runCatching {
        val bytes = Base64.decode(encoded, Base64.NO_WRAP)
        require(bytes.size > 12) { "stored MASQUE identity too short" }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.DECRYPT_MODE,
            getOrCreateSecretKey(),
            GCMParameterSpec(128, bytes, 0, 12),
        )
        String(cipher.doFinal(bytes, 12, bytes.size - 12), Charsets.UTF_8)
    }.getOrNull()

    companion object {
        private const val KEYSTORE_ALIAS = "gora_masque_identity"

        /**
         * The BUNDLED BouncyCastle provider (bcprov-jdk18on 1.80).
         * Android ships its own stripped provider under the same name
         * "BC", which has no EC KeyFactory — looking "EC" up from the
         * platform "BC" throws "no such algorithm: EC for provider BC"
         * and killed every MASQUE start in v1.0.19 (the cert is built
         * fresh from the stored key on every start). Always pass this
         * INSTANCE — never the string "BC" — so the bundled provider's
         * EC implementation is used. The instance needs no
         * Security.addProvider registration: KeyFactory.getInstance(..,
         * provider) and JcaContentSignerBuilder.setProvider(provider)
         * use it directly, and registering it globally could shadow
         * the platform providers other code relies on.
         */
        private val bcProvider: Provider = BouncyCastleProvider()

        fun pemEncode(type: String, der: ByteArray): String {
            val base64 = Base64.encodeToString(der, Base64.NO_WRAP)
                .chunked(64).joinToString("\n")
            return "-----BEGIN $type-----\n$base64\n-----END $type-----\n"
        }

        fun pemDecode(pem: String): ByteArray {
            val body = pem.lines()
                .filter { !it.startsWith("-----") && it.isNotBlank() }
                .joinToString("")
            return Base64.decode(body, Base64.DEFAULT)
        }

        /**
         * Build the mTLS client certificate for one MASQUE start from the
         * stored private key — a fresh self-signed cert every time, mirroring
         * Usque `h2.rs` `self_signed_certificate` (serial 0, empty
         * subject/issuer, 1-day validity, SHA256-with-ECDSA). Cloudflare
         * does not issue this certificate; it only needs to match the
         * enrolled P-256 key, while the endpoint pin (stored separately)
         * is what authenticates the server side.
         */
        fun buildClientCertificatePem(identity: MasqueIdentity): String {
            val privateKey = parsePrivateKey(identity.privateKeyPkcs8Pem)
            // Rebuild the public key from the private key (P-256 scalar ->
            // public point) so the cert matches the enrolled key exactly.
            val publicKey = derivePublicKey(privateKey)
            val now = System.currentTimeMillis()
            val notBefore = Date(now - 5 * 60 * 1000L)
            val notAfter = Date(now + 24 * 60 * 60 * 1000L)
            val subject = runCatching { X500Name("") }
                .getOrElse { X500Name("CN=Gora MASQUE") }
            val builder = JcaX509v3CertificateBuilder(
                subject,
                BigInteger.ZERO,
                notBefore,
                notAfter,
                subject,
                SubjectPublicKeyInfo.getInstance(publicKey.encoded),
            )
            val signer = JcaContentSignerBuilder("SHA256withECDSA")
                .setProvider(bcProvider)
                .build(privateKey)
            val holder = builder.build(signer)
            return pemEncode("CERTIFICATE", holder.encoded)
        }

        private fun parsePrivateKey(pem: String): PrivateKey {
            // Parse with the BUNDLED BouncyCastle provider (bcProvider)
            // so the result is a BCECPrivateKey, which derivePublicKey
            // needs below. The platform "BC" has no EC KeyFactory.
            val spec = PKCS8EncodedKeySpec(pemDecode(pem))
            return KeyFactory.getInstance("EC", bcProvider).generatePrivate(spec)
        }

        /**
         * Derive the P-256 public key from a PKCS#8 private key. Uses
         * BouncyCastle's EC math (already a dependency) so no key material
         * is ever reconstructed by hand.
         */
        private fun derivePublicKey(privateKey: PrivateKey): java.security.PublicKey {
            val keyFactory = KeyFactory.getInstance("EC", bcProvider)
            val priv = org.bouncycastle.jcajce.provider.asymmetric.ec.BCECPrivateKey::class.java
                .cast(privateKey)
                ?: throw IllegalStateException("MASQUE private key is not a BC EC key")
            val params = priv.parameters
            val q = params.g.multiply(priv.d)
            val pubSpec = org.bouncycastle.jce.spec.ECPublicKeySpec(q, params)
            return keyFactory.generatePublic(pubSpec)
        }
    }
}
