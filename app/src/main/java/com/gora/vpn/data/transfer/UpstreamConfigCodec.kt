package com.gora.vpn.data.transfer

import com.gora.vpn.data.model.WarpAccount
import com.gora.vpn.security.StrictJsonObjectParser
import org.json.JSONObject

/**
 * Upstream `usque`-compatible `config.json` import/export codec (FR-ACC-05, Appendix B.4).
 *
 * - Import enforces strict JSON object parsing (1 MiB cap, rejects duplicate keys & trailing content,
 *   accepts optional UTF-8 BOM, ignores unknown fields).
 * - Export produces 2-space indented JSON with trailing newline and never includes a license key.
 */
object UpstreamConfigCodec {

    private const val MAX_CONFIG_BYTES = 1_048_576
    private val DEVICE_ID_REGEX = Regex("^[\\x21-\\x7E]{1,256}$")

    data class ImportedConfig(
        val account: WarpAccount,
        val endpointV4: String,
        val endpointV6: String,
        val endpointH2V4: String,
        val endpointH2V6: String,
        val zeroTrustTeam: String?,
        val hasCustomConsumerEndpoint: Boolean
    )

    sealed class ImportResult {
        data class Success(val config: ImportedConfig) : ImportResult()
        data class Error(val reason: String) : ImportResult()
    }

    fun importConfig(rawJson: String, displayName: String = ""): ImportResult {
        val map = try {
            StrictJsonObjectParser.parseObject(rawJson, MAX_CONFIG_BYTES)
        } catch (e: StrictJsonObjectParser.ParseException.TooLarge) {
            return ImportResult.Error("File exceeds 1 MiB limit")
        } catch (e: StrictJsonObjectParser.ParseException.DuplicateKey) {
            return ImportResult.Error("Duplicate key in config.json")
        } catch (e: Exception) {
            return ImportResult.Error("Invalid config.json format")
        }

        val privateKey = (map["private_key"] as? String)?.trim().orEmpty()
        val deviceId = (map["id"] as? String)?.trim().orEmpty()
        val accessToken = (map["access_token"] as? String)?.trim().orEmpty()
        val endpointPubKey = (map["endpoint_pub_key"] as? String)?.trim().orEmpty()
        val ipv4 = (map["ipv4"] as? String)?.trim().orEmpty()
        val ipv6 = (map["ipv6"] as? String)?.trim().orEmpty()
        val endpointV4 = (map["endpoint_v4"] as? String)?.trim().orEmpty()
        val endpointV6 = (map["endpoint_v6"] as? String)?.trim().orEmpty()
        val endpointH2V4 = (map["endpoint_h2_v4"] as? String)?.trim().orEmpty()
        val endpointH2V6 = (map["endpoint_h2_v6"] as? String)?.trim().orEmpty()
        val rawTeam = (map["zero_trust_team"] as? String)?.trim()?.lowercase()
        val team = rawTeam?.takeIf { it.isNotEmpty() }

        if (privateKey.isEmpty() || accessToken.isEmpty() || endpointPubKey.isEmpty()) {
            return ImportResult.Error("Missing required credentials in config.json")
        }
        if (!DEVICE_ID_REGEX.matches(deviceId) || deviceId == "." || deviceId == "..") {
            return ImportResult.Error("Invalid device id in config.json")
        }
        if (ipv4.isEmpty()) {
            return ImportResult.Error("Missing assigned IPv4 address")
        }

        val resolvedEndpoint = when {
            endpointV4.isNotBlank() -> if (endpointV4.contains(':')) endpointV4 else "$endpointV4:2408"
            team != null -> "162.159.197.1:443"
            else -> "162.159.198.2:443"
        }

        val isDefaultConsumerEndpoint = endpointV4.isBlank() ||
            endpointV4 == "162.159.198.2" ||
            endpointV4 == "162.159.198.2:443" ||
            endpointV4 == "162.159.192.1:2408"

        val account = WarpAccount(
            deviceId = deviceId,
            token = accessToken,
            privateKey = privateKey,
            publicKey = "",
            peerPublicKey = endpointPubKey,
            defaultEndpoint = resolvedEndpoint,
            ipv4 = ipv4,
            ipv6 = ipv6,
            accountType = if (team != null) "team" else "free",
            licenseKey = null,
            clientIdBase64 = null
        )

        return ImportResult.Success(
            ImportedConfig(
                account = account,
                endpointV4 = endpointV4,
                endpointV6 = endpointV6,
                endpointH2V4 = endpointH2V4,
                endpointH2V6 = endpointH2V6,
                zeroTrustTeam = team,
                hasCustomConsumerEndpoint = team == null && !isDefaultConsumerEndpoint
            )
        )
    }

    /**
     * Serializes the account in upstream `usque` `config.json` format (no license key).
     * Callers MUST show an explicit plaintext confirmation dialog before invoking this.
     */
    fun exportConfig(
        account: WarpAccount,
        endpointV4: String = "162.159.198.2",
        endpointV6: String = "2606:4700:103::2",
        zeroTrustTeam: String? = null
    ): String {
        val obj = JSONObject().apply {
            put("private_key", account.privateKey)
            put("endpoint_v4", endpointV4)
            put("endpoint_v6", endpointV6)
            put("endpoint_h2_v4", endpointV4)
            put("endpoint_h2_v6", endpointV6)
            put("endpoint_pub_key", account.peerPublicKey)
            put("id", account.deviceId)
            put("access_token", account.token)
            put("ipv4", account.ipv4)
            put("ipv6", account.ipv6)
            if (!zeroTrustTeam.isNullOrBlank()) {
                put("zero_trust_team", zeroTrustTeam.trim().lowercase())
            }
        }
        return obj.toString(2) + "\n"
    }
}
