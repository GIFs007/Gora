package com.gora.vpn.data.model

import com.squareup.moshi.JsonClass

enum class AccountProvider(val id: String) {
    CONSUMER("consumer"),
    ZERO_TRUST("zero_trust");

    companion object {
        fun fromId(id: String?): AccountProvider = entries.firstOrNull { it.id == id } ?: CONSUMER
    }
}

@JsonClass(generateAdapter = true)
data class WarpAccountProfile(
    val id: String,
    val displayName: String,
    val provider: AccountProvider = AccountProvider.CONSUMER,
    val team: String? = null,
    val deviceId: String,
    val peerPublicKey: String,
    val defaultEndpoint: String,
    val ipv4: String,
    val ipv6: String,
    val accountType: String = "free",
    val autoConnect: Boolean = false,
    val registeredAtMs: Long = System.currentTimeMillis()
) {
    val isWarpPlus: Boolean
        get() = accountType.equals("unlimited", ignoreCase = true) ||
            accountType.equals("plus", ignoreCase = true) ||
            accountType.equals("team", ignoreCase = true)
}

enum class EndpointSelectionMode(val id: String, val label: String) {
    AUTO("auto", "Automatic"),
    CUSTOM("custom", "Custom");

    companion object {
        fun fromId(id: String?): EndpointSelectionMode = entries.firstOrNull { it.id == id } ?: AUTO
    }
}

enum class TransportPreference(val id: String, val label: String) {
    AUTO("auto", "Auto (H3 → H2)"),
    H3_ONLY("h3", "HTTP/3 only"),
    H2_ONLY("h2", "HTTP/2 only");

    companion object {
        fun fromId(id: String?): TransportPreference = entries.firstOrNull { it.id == id } ?: AUTO
    }
}

enum class DirectDnsMode(val id: String, val label: String) {
    SYSTEM("system", "Current network"),
    DOH("doh", "DoH (HTTPS)"),
    DOT("dot", "DoT (TLS)");

    companion object {
        fun fromId(id: String?): DirectDnsMode = entries.firstOrNull { it.id == id } ?: SYSTEM
    }
}

@JsonClass(generateAdapter = true)
data class ConnectionScene(
    val id: String,
    val name: String,
    val boundProfileId: String? = null,
    val endpointMode: EndpointSelectionMode = EndpointSelectionMode.AUTO,
    val customEndpointV4: String = "162.159.198.2",
    val customEndpointV6: String = "2606:4700:103::2",
    val endpointPort: Int = 443,
    val sni: String = "speed.cloudflare.com",
    val transport: TransportPreference = TransportPreference.AUTO,
    val ipv4Only: Boolean = true,
    val chainType: ChainProxyType = ChainProxyType.NONE,
    val isApplied: Boolean = false
)

enum class ExitRegionMode(val id: String, val label: String) {
    SMART("smart", "Smart (verify exit)"),
    MANUAL("manual", "Manual helper");

    companion object {
        fun fromId(id: String?): ExitRegionMode = entries.firstOrNull { it.id == id } ?: SMART
    }
}

data class ExitCountryOption(
    val code: String,
    val name: String
)

enum class DiagnosticGroup {
    LOCAL_CONFIG,
    TUNNEL_STATE,
    NETWORK_PROBE
}

data class DiagnosticCheckItem(
    val id: String,
    val group: DiagnosticGroup,
    val title: String,
    val status: String,
    val detail: String,
    val isOk: Boolean,
    val isDeep: Boolean = false
)

data class NetworkQualitySample(
    val timestampMs: Long,
    val latencyMs: Int?,
    val rxBytesPerSec: Long,
    val txBytesPerSec: Long
)

data class GeoCountryPreset(
    val code: String,
    val label: String,
    val enabled: Boolean = false,
    val ruleCount: Int = 0
)

/**
 * Pure policy helpers for routing rule validation & bulk paste (FR-RTE-01, FR-RTE-02).
 */
object RoutingRuleValidator {
    const val MAX_RULES_PER_KIND = 4096
    const val MAX_TARGET_BYTES = 253
    private val DOMAIN_REGEX = Regex("^[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?)*$")
    private val CIDR_V4_REGEX = Regex("^(\\d{1,3}\\.){3}\\d{1,3}/([0-9]|[1-2][0-9]|3[0-2])$")
    private val CIDR_V6_REGEX = Regex("^[0-9a-fA-F:]+/([0-9]|[1-9][0-9]|1[0-1][0-9]|12[0-8])$")

    data class BulkParseResult(
        val validRules: List<RoutingRule>,
        val lineErrors: List<Pair<Int, String>>
    )

    fun isValidDomain(raw: String): Boolean {
        val clean = raw.trim().lowercase().removePrefix("*.")
        if (clean.isEmpty() || clean.toByteArray(Charsets.UTF_8).size > MAX_TARGET_BYTES) return false
        return DOMAIN_REGEX.matches(clean)
    }

    fun isValidCidr(raw: String): Boolean {
        val clean = raw.trim()
        if (CIDR_V4_REGEX.matches(clean)) {
            val ipPart = clean.substringBefore('/')
            return ipPart.split('.').all { it.toIntOrNull()?.let { n -> n in 0..255 } == true }
        }
        return CIDR_V6_REGEX.matches(clean) && clean.contains(':')
    }

    fun parseBulkPaste(
        text: String,
        action: RuleAction,
        existingCountByType: Map<RuleMatchType, Int> = emptyMap()
    ): BulkParseResult {
        val valid = mutableListOf<RoutingRule>()
        val errors = mutableListOf<Pair<Int, String>>()
        val counts = existingCountByType.toMutableMap()

        text.lines().forEachIndexed { idx, rawLine ->
            val lineNum = idx + 1
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#")) return@forEachIndexed

            val type = when {
                isValidCidr(trimmed) -> RuleMatchType.IP_CIDR
                isValidDomain(trimmed) -> RuleMatchType.DOMAIN_SUFFIX
                else -> {
                    errors.add(lineNum to "Invalid domain or CIDR: $trimmed")
                    return@forEachIndexed
                }
            }
            val currentCount = counts[type] ?: 0
            if (currentCount >= MAX_RULES_PER_KIND) {
                errors.add(lineNum to "Limit of $MAX_RULES_PER_KIND ${type.label} rules reached")
                return@forEachIndexed
            }
            counts[type] = currentCount + 1
            val normalized = if (type == RuleMatchType.DOMAIN_SUFFIX) {
                trimmed.lowercase().removePrefix("*.")
            } else trimmed
            valid.add(
                RoutingRule(
                    id = "${type.id}_${action.id}_${normalized.hashCode()}_$lineNum",
                    value = normalized,
                    matchType = type,
                    action = action,
                    enabled = true
                )
            )
        }
        return BulkParseResult(valid, errors)
    }
}

val SUPPORTED_EXIT_COUNTRIES: List<ExitCountryOption> = listOf(
    ExitCountryOption("AUTO", "Automatic (Nearest)"),
    ExitCountryOption("SG", "Singapore"),
    ExitCountryOption("JP", "Japan"),
    ExitCountryOption("HK", "Hong Kong"),
    ExitCountryOption("TW", "Taiwan"),
    ExitCountryOption("KR", "South Korea"),
    ExitCountryOption("TH", "Thailand"),
    ExitCountryOption("MY", "Malaysia"),
    ExitCountryOption("US", "United States"),
    ExitCountryOption("GB", "United Kingdom"),
    ExitCountryOption("DE", "Germany"),
    ExitCountryOption("NL", "Netherlands"),
    ExitCountryOption("FR", "France")
)

val DEFAULT_GEO_COUNTRIES: List<GeoCountryPreset> = listOf(
    GeoCountryPreset("MM", "Myanmar", enabled = false),
    GeoCountryPreset("CN", "China", enabled = false),
    GeoCountryPreset("SG", "Singapore", enabled = false),
    GeoCountryPreset("TH", "Thailand", enabled = false),
    GeoCountryPreset("JP", "Japan", enabled = false),
    GeoCountryPreset("US", "United States", enabled = false)
)

val BUILT_IN_ENDPOINT_PRESETS: List<Pair<String, String>> = listOf(
    "Cloudflare Anycast Primary" to "162.159.198.2:443",
    "Cloudflare WARP Default" to "162.159.192.1:2408",
    "Cloudflare Anycast Alt" to "162.159.193.10:2408",
    "Cloudflare Alt Port 500" to "162.159.192.1:500",
    "Cloudflare Alt Port 1701" to "162.159.192.1:1701",
    "Cloudflare Alt Port 4500" to "162.159.192.1:4500",
    "Cloudflare IPv6 Preset" to "[2606:4700:103::2]:443"
)
