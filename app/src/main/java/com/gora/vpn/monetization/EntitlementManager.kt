package com.gora.vpn.monetization

import com.gora.vpn.security.SecureSecretStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.TimeUnit

data class EntitlementState(
    val removeAds: Boolean = false,
    val licenseId: String = "",
    val codeFingerprint: String = "",
    val activatedAtMs: Long = 0L,
    val verifiedAtMs: Long = 0L,
    val revocationReason: String? = null
)

sealed class ActivationResult {
    data class Activated(val entitlement: EntitlementState) : ActivationResult()
    data class Failed(val error: Ed25519LicenseVerifier.ErrorCode) : ActivationResult()
}

/**
 * Manages the Keystore-sealed Gora Pro ("Remove ads") entitlement (FR-MON-04..08, Appendix C).
 *
 * - Verifies license codes offline via [Ed25519LicenseVerifier].
 * - Never logs or transmits the raw license code.
 * - Optional online revocation check sends ONLY `{fingerprint, deviceHash}` over HTTPS with 5s timeout.
 * - Network failure always preserves the valid offline result.
 */
class EntitlementManager(
    private val secretStore: SecureSecretStore,
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .build()
) {
    private val _state = MutableStateFlow(loadFromStore())
    val state: StateFlow<EntitlementState> = _state.asStateFlow()

    private fun loadFromStore(): EntitlementState {
        val raw = secretStore.getVerified(SecureSecretStore.KEY_ENTITLEMENT) ?: return EntitlementState()
        return runCatching {
            val obj = JSONObject(raw)
            EntitlementState(
                removeAds = obj.optBoolean("remove_ads", false),
                licenseId = obj.optString("license_id", ""),
                codeFingerprint = obj.optString("code_fingerprint", ""),
                activatedAtMs = obj.optLong("activated_at", 0L),
                verifiedAtMs = obj.optLong("verified_at", 0L),
                revocationReason = obj.optString("revocation_reason", "").ifBlank { null }
            )
        }.getOrDefault(EntitlementState())
    }

    private fun saveToStore(entitlement: EntitlementState) {
        val json = JSONObject().apply {
            put("remove_ads", entitlement.removeAds)
            put("license_id", entitlement.licenseId)
            put("source", "license_code")
            put("code_fingerprint", entitlement.codeFingerprint)
            put("activated_at", entitlement.activatedAtMs)
            put("verified_at", entitlement.verifiedAtMs)
            if (!entitlement.revocationReason.isNullOrBlank()) {
                put("revocation_reason", entitlement.revocationReason)
            }
        }.toString()
        secretStore.put(SecureSecretStore.KEY_ENTITLEMENT, json)
        _state.value = entitlement
    }

    suspend fun activateCode(rawCode: String): ActivationResult {
        val verification = Ed25519LicenseVerifier.verify(
            rawCode = rawCode,
            publicKeyBase64 = AppConfig.licensePublicKeyBase64
        )
        return when (verification) {
            is Ed25519LicenseVerifier.Result.Invalid -> ActivationResult.Failed(verification.error)
            is Ed25519LicenseVerifier.Result.Valid -> {
                val now = System.currentTimeMillis()
                val license = verification.license
                val initial = EntitlementState(
                    removeAds = true,
                    licenseId = license.id,
                    codeFingerprint = license.fingerprint,
                    activatedAtMs = now,
                    verifiedAtMs = now
                )
                saveToStore(initial)
                // Optional online validation check (never blocks activation, fails open to offline result)
                val checkUrl = AppConfig.licenseCheckUrl
                if (checkUrl.startsWith("https://", ignoreCase = true)) {
                    verifyOnlineOptional(checkUrl, license.fingerprint, initial)
                }
                ActivationResult.Activated(_state.value)
            }
        }
    }

    private suspend fun verifyOnlineOptional(
        url: String,
        fingerprint: String,
        current: EntitlementState
    ) = withContext(Dispatchers.IO) {
        runCatching {
            val deviceHash = getOrCreateDeviceHash()
            val payload = JSONObject().apply {
                put("fingerprint", fingerprint)
                put("device", deviceHash)
            }.toString()
            val req = Request.Builder()
                .url(url)
                .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use
                val body = resp.body?.string()?.take(1024).orEmpty()
                val obj = JSONObject(body)
                if (obj.has("valid") && !obj.getBoolean("valid")) {
                    val reason = obj.optString("reason", "Revoked")
                    saveToStore(
                        current.copy(
                            removeAds = false,
                            verifiedAtMs = System.currentTimeMillis(),
                            revocationReason = reason
                        )
                    )
                } else if (obj.optBoolean("valid", false)) {
                    saveToStore(current.copy(verifiedAtMs = System.currentTimeMillis(), revocationReason = null))
                }
            }
        }
    }

    private fun getOrCreateDeviceHash(): String {
        val existing = secretStore.getVerified(SecureSecretStore.KEY_INSTALL_ID)
        val installId = if (!existing.isNullOrBlank()) existing else {
            UUID.randomUUID().toString().also {
                secretStore.put(SecureSecretStore.KEY_INSTALL_ID, it)
            }
        }
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("gora-device-v1:$installId".toByteArray(Charsets.UTF_8))
        return digest.take(12).joinToString("") { "%02x".format(it) }
    }

    fun clearActivation() {
        secretStore.delete(SecureSecretStore.KEY_ENTITLEMENT)
        _state.value = EntitlementState()
    }
}
