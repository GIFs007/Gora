package com.gora.vpn.data.model

import androidx.annotation.StringRes
import com.example.R
import com.squareup.moshi.JsonClass

sealed interface VpnConnectionState {
    data object Disconnected : VpnConnectionState
    data object Registering : VpnConnectionState
    data object Scanning : VpnConnectionState
    data object Connecting : VpnConnectionState
    data class Reconnecting(val attempt: Int) : VpnConnectionState
    data object Connected : VpnConnectionState
    data object Disconnecting : VpnConnectionState
    data class Error(val message: String) : VpnConnectionState

    val isActiveOrTransitioning: Boolean
        get() = this is Registering ||
            this is Scanning ||
            this is Connecting ||
            this is Reconnecting ||
            this is Connected
}

enum class ConnectivityCheckStatus {
    IDLE,
    CHECKING,
    VERIFIED,
    DEGRADED
}

enum class DnsMode(
    val id: String,
    val primaryIpv4: String,
    val secondaryIpv4: String,
    val primaryIpv6: String,
    val secondaryIpv6: String,
    val dohUrl: String,
    val dohHost: String,
    val dotServer: String,
    @StringRes val titleRes: Int,
    @StringRes val descRes: Int
) {
    STANDARD(
        id = "standard",
        primaryIpv4 = "1.1.1.1",
        secondaryIpv4 = "1.0.0.1",
        primaryIpv6 = "2606:4700:4700::1111",
        secondaryIpv6 = "2606:4700:4700::1001",
        dohUrl = "https://cloudflare-dns.com/dns-query",
        dohHost = "cloudflare-dns.com",
        dotServer = "1.1.1.1",
        titleRes = R.string.dns_standard_title,
        descRes = R.string.dns_standard_desc
    ),
    MALWARE(
        id = "malware",
        primaryIpv4 = "1.1.1.2",
        secondaryIpv4 = "1.0.0.2",
        primaryIpv6 = "2606:4700:4700::1112",
        secondaryIpv6 = "2606:4700:4700::1002",
        dohUrl = "https://security.cloudflare-dns.com/dns-query",
        dohHost = "security.cloudflare-dns.com",
        dotServer = "1.1.1.2",
        titleRes = R.string.dns_malware_title,
        descRes = R.string.dns_malware_desc
    ),
    FAMILY(
        id = "family",
        primaryIpv4 = "1.1.1.3",
        secondaryIpv4 = "1.0.0.3",
        primaryIpv6 = "2606:4700:4700::1113",
        secondaryIpv6 = "2606:4700:4700::1003",
        dohUrl = "https://family.cloudflare-dns.com/dns-query",
        dohHost = "family.cloudflare-dns.com",
        dotServer = "1.1.1.3",
        titleRes = R.string.dns_family_title,
        descRes = R.string.dns_family_desc
    );

    companion object {
        fun fromId(id: String?): DnsMode = entries.firstOrNull { it.id == id } ?: STANDARD
    }
}

enum class DnsTransport(val id: String, val label: String) {
    DOH("doh", "DoH (HTTPS)"),
    DOT("dot", "DoT (TLS)");

    companion object {
        fun fromId(id: String?): DnsTransport = entries.firstOrNull { it.id == id } ?: DOH
    }
}

enum class TunnelEngine(val id: String, val label: String) {
    WIREGUARD("wireguard", "WireGuard"),
    MASQUE("masque", "MASQUE (experimental)");

    companion object {
        fun fromId(id: String?): TunnelEngine = entries.firstOrNull { it.id == id } ?: WIREGUARD
    }
}

enum class TunStack(val id: String, val label: String) {
    GVISOR("gvisor", "gVisor"),
    MIXED("mixed", "Mixed"),
    SYSTEM("system", "System");

    companion object {
        fun fromId(id: String?): TunStack = entries.firstOrNull { it.id == id } ?: GVISOR
    }
}

enum class RuleMatchType(val id: String, val label: String) {
    DOMAIN_SUFFIX("domain_suffix", "Domain"),
    IP_CIDR("ip_cidr", "CIDR");

    companion object {
        fun fromId(id: String?): RuleMatchType = entries.firstOrNull { it.id == id } ?: DOMAIN_SUFFIX
    }
}

enum class RuleAction(val id: String, val label: String) {
    PROXY("proxy", "PROXY"),
    DIRECT("direct", "DIRECT"),
    REJECT("reject", "REJECT");

    companion object {
        fun fromId(id: String?): RuleAction = entries.firstOrNull { it.id == id } ?: DIRECT
    }
}

@JsonClass(generateAdapter = true)
data class RoutingRule(
    val id: String,
    val value: String,
    val matchType: RuleMatchType = RuleMatchType.DOMAIN_SUFFIX,
    val action: RuleAction = RuleAction.DIRECT,
    val enabled: Boolean = true
)

enum class ChainProxyType(val id: String, val label: String) {
    NONE("none", "Off"),
    SOCKS5("socks5", "SOCKS5"),
    HTTP("http", "HTTP");

    companion object {
        fun fromId(id: String?): ChainProxyType = entries.firstOrNull { it.id == id } ?: NONE
    }
}

@JsonClass(generateAdapter = true)
data class ChainProxyConfig(
    val type: ChainProxyType = ChainProxyType.NONE,
    val host: String = "",
    val port: Int = 1080,
    val username: String = "",
    val password: String = ""
) {
    val isActive: Boolean
        get() = type != ChainProxyType.NONE && host.isNotBlank() && port in 1..65535
}

enum class SplitTunnelMode(val id: String, @StringRes val labelRes: Int) {
    OFF("off", R.string.split_mode_off),
    EXCLUDE("exclude", R.string.split_mode_exclude),
    INCLUDE("include", R.string.split_mode_include);

    companion object {
        fun fromId(id: String?): SplitTunnelMode = entries.firstOrNull { it.id == id } ?: OFF
    }
}

enum class AppThemeMode(val id: String, @StringRes val labelRes: Int) {
    SYSTEM("system", R.string.theme_system),
    DARK("dark", R.string.theme_dark),
    LIGHT("light", R.string.theme_light);

    companion object {
        fun fromId(id: String?): AppThemeMode = entries.firstOrNull { it.id == id } ?: DARK
    }
}

/**
 * Accent color (Design update). TEAL is the original default. The
 * accent drives primary / primaryContainer across the whole theme
 * (see GoraTheme) and is persisted in DataStore like themeMode.
 * The palette is muted: teal, slate blue-gray, warm stone gray,
 * muted sage, dark graphite gray, and soft porcelain white.
 * Stored ids are stable ("teal", "slate", …); an id saved by an
 * older version that no longer exists falls back to TEAL.
 */
enum class AccentColor(val id: String, @StringRes val labelRes: Int) {
    TEAL("teal", R.string.accent_teal),
    SLATE("slate", R.string.accent_slate),
    STONE("stone", R.string.accent_stone),
    SAGE("sage", R.string.accent_sage),
    GRAPHITE("graphite", R.string.accent_graphite),
    PORCELAIN("porcelain", R.string.accent_porcelain);

    companion object {
        fun fromId(id: String?): AccentColor = entries.firstOrNull { it.id == id } ?: TEAL
    }
}

enum class AppLanguage(val tag: String, @StringRes val labelRes: Int) {
    SYSTEM("", R.string.lang_system),
    EN("en", R.string.lang_en),
    MY("my", R.string.lang_my);

    companion object {
        fun fromTag(tag: String?): AppLanguage = entries.firstOrNull { it.tag == tag } ?: SYSTEM
    }
}

@JsonClass(generateAdapter = true)
data class WarpAccount(
    val deviceId: String,
    val token: String,
    val privateKey: String,
    val publicKey: String,
    val peerPublicKey: String,
    val defaultEndpoint: String,
    val ipv4: String,
    val ipv6: String,
    val accountType: String = "free",
    val licenseKey: String? = null,
    val clientIdBase64: String? = null,
    val registeredAtMs: Long = System.currentTimeMillis()
) {
    val isWarpPlus: Boolean
        get() = accountType.equals("unlimited", ignoreCase = true) ||
            accountType.equals("plus", ignoreCase = true) ||
            accountType.equals("team", ignoreCase = true)

    /**
     * Tunnel (TUN) addresses as bare numeric IPs, without any CIDR
     * prefix. Registration stores them with a prefix (`172.16.0.2/32`,
     * `.../128`) and accounts saved by older versions keep that form —
     * but `VpnService.Builder.addAddress()` parses its argument with
     * `InetAddresses.parseNumericAddress()`, which throws
     * `IllegalArgumentException("Not a numeric address: 172.16.0.2/32")`
     * on a CIDR string. That exact crash killed every MASQUE start in
     * v1.0.18 (`MASQUE start threw: Not a numeric address: 172.16.0.2/32`).
     * Always use these two properties — never [ipv4]/[ipv6] directly —
     * for anything parsed as an address. (sing-box is the one consumer
     * that wants CIDR, and `SingBoxConfigFactory` re-adds the prefix
     * itself when it is missing.)
     */
    val plainIpv4: String
        get() = ipv4.substringBefore('/').trim()

    val plainIpv6: String
        get() = ipv6.substringBefore('/').trim()

    /**
     * Extracts Cloudflare WARP's 3-byte `reserved` (`client_id`) array required in
     * WireGuard packet headers. Missing these bytes causes Cloudflare to silently drop
     * packets ("connected, no internet").
     */
    fun reservedBytes(): List<Int> {
        val raw = clientIdBase64?.takeIf { it.isNotBlank() } ?: return listOf(0, 0, 0)
        return runCatching {
            val decoded = android.util.Base64.decode(raw, android.util.Base64.DEFAULT)
            if (decoded.size >= 3) {
                listOf(
                    decoded[0].toInt() and 0xFF,
                    decoded[1].toInt() and 0xFF,
                    decoded[2].toInt() and 0xFF
                )
            } else {
                listOf(0, 0, 0)
            }
        }.getOrDefault(listOf(0, 0, 0))
    }

    /**
     * True only when `client_id` decodes to at least 3 bytes that are not
     * all zero — i.e. the `reserved` bytes the WireGuard header actually
     * needs. A missing, blank, undecodable, or too-short `client_id` makes
     * [reservedBytes] silently return [0, 0, 0], which Cloudflare answers
     * by silently dropping packets ("connected, no internet"). A genuinely
     * all-zero `client_id` is rejected too: it is ~1-in-16M by chance, and
     * re-registering is cheap.
     */
    fun hasValidReservedBytes(): Boolean {
        val raw = clientIdBase64?.takeIf { it.isNotBlank() } ?: return false
        return runCatching {
            val decoded = android.util.Base64.decode(raw, android.util.Base64.DEFAULT)
            decoded.size >= 3 && decoded.take(3).any { it != 0.toByte() }
        }.getOrDefault(false)
    }

    /** Fields a freshly registered account must have for the tunnel to carry traffic. */
    fun missingFields(): List<String> = buildList {
        if (deviceId.isBlank()) add("device id")
        if (token.isBlank()) add("token")
        if (privateKey.isBlank()) add("private key")
        if (publicKey.isBlank()) add("public key")
        if (peerPublicKey.isBlank()) add("peer public key")
        if (defaultEndpoint.isBlank()) add("endpoint")
        if (ipv4.isBlank()) add("IPv4 address")
        if (ipv6.isBlank()) add("IPv6 address")
        if (clientIdBase64.isNullOrBlank()) add("client_id")
    }

    /**
     * True only when the account has every field the tunnel needs,
     * including 3 usable `reserved` bytes. Check this before saving a
     * freshly registered account — never persist a poisoned one.
     */
    fun isValidForTunnel(): Boolean = missingFields().isEmpty() && hasValidReservedBytes()

    /** Human-readable list of what makes this account unusable for the tunnel. */
    fun invalidReasons(): List<String> = buildList {
        addAll(missingFields())
        if (clientIdBase64?.isNotBlank() == true && !hasValidReservedBytes()) {
            add("client_id (reserved bytes)")
        }
    }
}

@JsonClass(generateAdapter = true)
data class EndpointEntry(
    val host: String,
    val port: Int,
    val label: String,
    val cluster: String,
    val isPremium: Boolean = false,
    val isCustom: Boolean = false,
    val latencyMs: Int? = null,
    val lastTestedMs: Long? = null
) {
    val address: String get() = "$host:$port"
}

@JsonClass(generateAdapter = true)
data class RemoteConfig(
    val version: Int = 1,
    val recommendedMtu: Int = 1280,
    val notice: String? = null,
    val endpoints: List<EndpointEntry> = emptyList()
)

data class TraceInfo(
    val ip: String = "",
    val countryCode: String = "",
    val colo: String = "",
    val warpStatus: String = "off",
    val fetchedAtMs: Long = 0L
)

enum class ActiveNetworkType {
    NONE,
    WIFI,
    MOBILE,
    OTHER
}

data class ThroughputSample(
    val rxBytesPerSec: Long,
    val txBytesPerSec: Long
)

data class VpnStats(
    val connectedSinceMs: Long = 0L,
    val rxBytes: Long = 0L,
    val txBytes: Long = 0L,
    val rxRateBytesPerSec: Long = 0L,
    val txRateBytesPerSec: Long = 0L,
    val activeEndpoint: String = "",
    val latencyMs: Int? = null,
    val trace: TraceInfo? = null,
    val networkType: ActiveNetworkType = ActiveNetworkType.NONE,
    val connectivityCheck: ConnectivityCheckStatus = ConnectivityCheckStatus.IDLE,
    val history: List<ThroughputSample> = emptyList(),
    val tunActive: Boolean = false,
    val activeInterfaceName: String = "",
    val coreVersion: String = ""
)

data class AppSettings(
    val dnsMode: DnsMode = DnsMode.STANDARD,
    val dnsTransport: DnsTransport = DnsTransport.DOH,
    val adBlockEnabled: Boolean = true,
    val tunEnabled: Boolean = true,
    val tunnelEngine: TunnelEngine = TunnelEngine.WIREGUARD,
    val tunStack: TunStack = TunStack.GVISOR,
    val socksProxyEnabled: Boolean = true,
    val socksProxyPort: Int = 10808,
    val httpProxyEnabled: Boolean = true,
    val httpProxyPort: Int = 10809,
    val killSwitchEnabled: Boolean = false,
    val splitTunnelMode: SplitTunnelMode = SplitTunnelMode.OFF,
    val splitTunnelApps: Set<String> = emptySet(),
    val ipv6Enabled: Boolean = false, // Disabled by default for max compatibility on mobile SIMs lacking IPv6
    val mtu: Int = 1280,
    val autoConnectOnBoot: Boolean = false,
    val autoConnectUntrustedWifi: Boolean = false,
    val selectedEndpoint: String = AUTO_ENDPOINT,
    val themeMode: AppThemeMode = AppThemeMode.DARK,
    val accentColor: AccentColor = AccentColor.TEAL,
    val language: AppLanguage = AppLanguage.SYSTEM,
    val premiumUnlockUntilMs: Long = 0L,
    val isProActive: Boolean = false,
    val lastScanTimeMs: Long = 0L,
    val scanCooldownUntilMs: Long = 0L,
    val remoteConfigSynced: Boolean = false,
    val routingRules: List<RoutingRule> = DEFAULT_ROUTING_RULES,
    val chainProxy: ChainProxyConfig = ChainProxyConfig()
) {
    val isPremiumPoolUnlocked: Boolean
        get() = isProActive || System.currentTimeMillis() < premiumUnlockUntilMs

    companion object {
        const val AUTO_ENDPOINT = "auto"

        val DEFAULT_ROUTING_RULES = listOf(
            RoutingRule("local_192", "192.168.0.0/16", RuleMatchType.IP_CIDR, RuleAction.DIRECT),
            RoutingRule("local_10", "10.0.0.0/8", RuleMatchType.IP_CIDR, RuleAction.DIRECT),
            RoutingRule("local_172", "172.16.0.0/12", RuleMatchType.IP_CIDR, RuleAction.DIRECT)
        )
    }
}

data class InstalledAppInfo(
    val packageName: String,
    val label: String,
    val isSystemApp: Boolean
)
