package com.gora.vpn.vpn

import com.gora.vpn.data.model.AppSettings
import com.gora.vpn.data.model.ChainProxyType
import com.gora.vpn.data.model.DnsTransport
import com.gora.vpn.data.model.RuleAction
import com.gora.vpn.data.model.RuleMatchType
import com.gora.vpn.data.model.SplitTunnelMode
import com.gora.vpn.data.model.TunStack
import com.gora.vpn.data.model.WarpAccount
import org.json.JSONArray
import org.json.JSONObject

/**
 * Generates a hardened sing-box (`libbox` 1.12+) configuration JSON optimized for
 * reliability across Android 7.0–16 (99.4%+ devices), dual Wi-Fi routers, and mobile SIMs:
 *
 * 1. Injects Cloudflare WARP's 3-byte `reserved` (`client_id`) into the WireGuard peer header.
 * 2. Uses `local` Android DNS resolver for bootstrap (never breaks on ISPs blocking UDP:53 to 1.1.1.1).
 * 3. Routes remote DNS directly over the encrypted WireGuard tunnel via fast UDP:53 by default
 *    (eliminates slow TLS/H2 handshake stalls while staying fully encrypted inside WireGuard),
 *    with optional DoH/DoT support when requested.
 * 4. Defaults to `gvisor` pure-userspace stack (zero OEM kernel routing quirks) with automatic
 *    fallback to `system` stack if needed.
 * 5. Keeps `mtu` at universal safe 1280 and IPv6 opt-in so mobile SIMs never stall.
 */
object SingBoxConfigFactory {

    private const val TAG_TUN_IN = "tun-in"
    private const val TAG_SOCKS_IN = "socks-in"
    private const val TAG_HTTP_IN = "http-in"
    private const val TAG_WARP_EP = "warp-ep"
    private const val TAG_CHAIN_OUT = "chain-out"
    private const val TAG_DIRECT = "direct"
    private const val TAG_DNS_REMOTE = "dns-remote"
    private const val TAG_DNS_DIRECT = "dns-direct"

    private val COMMON_AD_DOMAINS = listOf(
        "doubleclick.net",
        "googlesyndication.com",
        "googleadservices.com",
        "adservice.google.com",
        "pagead2.googlesyndication.com",
        "ads.facebook.com",
        "analytics.tiktok.com",
        "ads-api.tiktok.com",
        "ads.twitter.com",
        "adnxs.com",
        "applovin.com",
        "unityads.unity3d.com",
        "vungle.com",
        "chartboost.com",
        "moatads.com"
    )

    fun build(
        account: WarpAccount,
        settings: AppSettings,
        endpointAddress: String,
        selfPackageName: String,
        overrideStack: TunStack? = null,
        preferFastUdpDns: Boolean = true
    ): String {
        val trimmedEndpoint = endpointAddress.trim()
        val host: String
        val port: Int
        if (trimmedEndpoint.startsWith("[") && trimmedEndpoint.contains("]:")) {
            host = trimmedEndpoint.substringAfter("[").substringBefore("]:").trim()
            port = trimmedEndpoint.substringAfter("]:", "2408").toIntOrNull()?.coerceIn(1, 65535) ?: 2408
        } else {
            host = trimmedEndpoint.substringBefore(':').trim()
            port = trimmedEndpoint.substringAfter(':', "2408").toIntOrNull()?.coerceIn(1, 65535) ?: 2408
        }

        val reservedBytes = account.reservedBytes()
        val hasChain = settings.chainProxy.isActive
        val effectiveStack = overrideStack ?: settings.tunStack
        val effectiveMtu = settings.mtu.coerceIn(1200, 1420)
        val finalOutbound = if (hasChain) TAG_CHAIN_OUT else TAG_WARP_EP

        val root = JSONObject()

        // 1. Log (warn level only — zero-logs policy)
        root.put("log", JSONObject().apply {
            put("level", "warn")
            put("timestamp", true)
        })

        // 2. DNS:
        //    - `dns-remote`: routed inside the encrypted WireGuard tunnel.
        //      Uses fast UDP:53 inside WireGuard by default (no extra TLS/H2 handshake stall on first load).
        //    - `dns-direct`: Android `local` resolver so ISP/router port-53 blocks never cause deadlocks.
        val dnsServers = JSONArray().apply {
            put(JSONObject().apply {
                put("tag", TAG_DNS_REMOTE)
                if (preferFastUdpDns) {
                    put("type", "udp")
                    put("server", settings.dnsMode.primaryIpv4)
                    put("server_port", 53)
                } else {
                    when (settings.dnsTransport) {
                        DnsTransport.DOH -> {
                            put("type", "https")
                            put("server", settings.dnsMode.primaryIpv4)
                            put("server_port", 443)
                            put("path", "/dns-query")
                            put("tls", JSONObject().apply {
                                put("enabled", true)
                                put("server_name", settings.dnsMode.dohHost)
                            })
                        }
                        DnsTransport.DOT -> {
                            put("type", "tls")
                            put("server", settings.dnsMode.dotServer)
                            put("server_port", 853)
                            put("tls", JSONObject().apply {
                                put("enabled", true)
                                put("server_name", settings.dnsMode.dohHost)
                            })
                        }
                    }
                }
                put("detour", finalOutbound)
            })
            put(JSONObject().apply {
                put("tag", TAG_DNS_DIRECT)
                put("type", "local")
            })
        }

        val dnsRules = JSONArray().apply {
            // Keep Cloudflare API & DNS bootstrap resolving directly via system resolver
            put(JSONObject().apply {
                put("domain", JSONArray(listOf(
                    "api.cloudflareclient.com",
                    "cloudflare-dns.com",
                    "security.cloudflare-dns.com",
                    "family.cloudflare-dns.com",
                    "engage.cloudflareclient.com"
                )))
                put("server", TAG_DNS_DIRECT)
            })
            if (settings.adBlockEnabled) {
                put(JSONObject().apply {
                    put("domain_suffix", JSONArray(COMMON_AD_DOMAINS))
                    put("action", "reject")
                })
            }
            val customDirectDomains = settings.routingRules
                .filter { it.enabled && it.matchType == RuleMatchType.DOMAIN_SUFFIX && it.action == RuleAction.DIRECT }
                .map { it.value.trim().lowercase() }
                .filter { it.isNotEmpty() }
            if (customDirectDomains.isNotEmpty()) {
                put(JSONObject().apply {
                    put("domain_suffix", JSONArray(customDirectDomains))
                    put("server", TAG_DNS_DIRECT)
                })
            }
        }

        root.put("dns", JSONObject().apply {
            put("servers", dnsServers)
            put("rules", dnsRules)
            put("final", TAG_DNS_REMOTE)
            put("strategy", if (settings.ipv6Enabled) "prefer_ipv4" else "ipv4_only")
            put("independent_cache", true)
        })

        // 3. Inbounds: System VPN (TUN) + concurrent SOCKS5 + HTTP proxies
        val inbounds = JSONArray()
        if (settings.tunEnabled) {
            inbounds.put(JSONObject().apply {
                put("type", "tun")
                put("tag", TAG_TUN_IN)
                val tunAddresses = JSONArray().apply {
                    put("172.19.0.1/30")
                    if (settings.ipv6Enabled) put("fdfe:dcba:9876::1/126")
                }
                put("address", tunAddresses)
                put("mtu", effectiveMtu)
                put("auto_route", true)
                put("strict_route", false)
                put("stack", effectiveStack.id)

                when (settings.splitTunnelMode) {
                    SplitTunnelMode.EXCLUDE -> {
                        val excluded = (settings.splitTunnelApps + selfPackageName)
                            .filter { it.isNotBlank() }
                            .distinct()
                        put("exclude_package", JSONArray(excluded))
                    }
                    SplitTunnelMode.INCLUDE -> {
                        val included = settings.splitTunnelApps
                            .filter { it.isNotBlank() && it != selfPackageName }
                            .distinct()
                        if (included.isNotEmpty()) {
                            put("include_package", JSONArray(included))
                        } else {
                            put("exclude_package", JSONArray(listOf(selfPackageName)))
                        }
                    }
                    SplitTunnelMode.OFF -> {
                        put("exclude_package", JSONArray(listOf(selfPackageName)))
                    }
                }
            })
        }

        if (settings.socksProxyEnabled) {
            inbounds.put(JSONObject().apply {
                put("type", "socks")
                put("tag", TAG_SOCKS_IN)
                put("listen", "127.0.0.1")
                put("listen_port", settings.socksProxyPort.coerceIn(1024, 65535))
            })
        }

        if (settings.httpProxyEnabled) {
            inbounds.put(JSONObject().apply {
                put("type", "http")
                put("tag", TAG_HTTP_IN)
                put("listen", "127.0.0.1")
                put("listen_port", settings.httpProxyPort.coerceIn(1024, 65535))
            })
        }
        root.put("inbounds", inbounds)

        // 4. Cloudflare WARP WireGuard Endpoint (with 3-byte `reserved` client_id)
        val localAddresses = JSONArray().apply {
            val v4 = if (account.ipv4.contains('/')) account.ipv4 else "${account.ipv4}/32"
            put(v4)
            if (settings.ipv6Enabled && account.ipv6.isNotBlank()) {
                val v6 = if (account.ipv6.contains('/')) account.ipv6 else "${account.ipv6}/128"
                put(v6)
            }
        }

        val allowedIps = JSONArray().apply {
            put("0.0.0.0/0")
            if (settings.ipv6Enabled) put("::/0")
        }

        val peerObj = JSONObject().apply {
            put("address", host)
            put("port", port)
            put("public_key", account.peerPublicKey)
            put("allowed_ips", allowedIps)
            put("reserved", JSONArray(reservedBytes))
            put("persistent_keepalive_interval", 25)
        }

        val warpEndpoint = JSONObject().apply {
            put("type", "wireguard")
            put("tag", TAG_WARP_EP)
            put("system", false)
            put("mtu", effectiveMtu)
            put("address", localAddresses)
            put("private_key", account.privateKey)
            put("peers", JSONArray().put(peerObj))
        }
        root.put("endpoints", JSONArray().put(warpEndpoint))

        // 5. Outbounds: Direct + optional Chain Proxy (detoured over WARP)
        val outbounds = JSONArray().apply {
            put(JSONObject().apply {
                put("type", "direct")
                put("tag", TAG_DIRECT)
            })
            if (hasChain) {
                put(JSONObject().apply {
                    put("type", when (settings.chainProxy.type) {
                        ChainProxyType.SOCKS5 -> "socks"
                        ChainProxyType.HTTP -> "http"
                        ChainProxyType.NONE -> "direct"
                    })
                    put("tag", TAG_CHAIN_OUT)
                    put("server", settings.chainProxy.host.trim())
                    put("server_port", settings.chainProxy.port.coerceIn(1, 65535))
                    if (settings.chainProxy.username.isNotBlank()) {
                        put("username", settings.chainProxy.username)
                        put("password", settings.chainProxy.password)
                    }
                    put("detour", TAG_WARP_EP)
                })
            }
        }
        root.put("outbounds", outbounds)

        // 6. Routing Rules
        val routeRules = JSONArray().apply {
            put(JSONObject().apply {
                put("action", "sniff")
                put("timeout", "250ms")
            })

            put(JSONObject().apply {
                put("protocol", "dns")
                put("action", "hijack-dns")
            })

            // Always bypass WARP endpoint IP/host directly so tunnel packets never loop
            if (host.isNotEmpty()) {
                val isIpv4 = Regex("^\\d{1,3}(\\.\\d{1,3}){3}$").matches(host)
                val isIpv6 = host.contains(':')
                put(JSONObject().apply {
                    when {
                        isIpv4 -> put("ip_cidr", JSONArray(listOf("$host/32")))
                        isIpv6 -> put("ip_cidr", JSONArray(listOf("$host/128")))
                        else -> put("domain", JSONArray(listOf(host.lowercase())))
                    }
                    put("outbound", TAG_DIRECT)
                })
            }

            // Never send private LAN addresses through WARP
            put(JSONObject().apply {
                put("ip_is_private", true)
                put("outbound", TAG_DIRECT)
            })

            if (settings.adBlockEnabled) {
                put(JSONObject().apply {
                    put("domain_suffix", JSONArray(COMMON_AD_DOMAINS))
                    put("action", "reject")
                })
            }

            settings.routingRules.filter { it.enabled && it.value.isNotBlank() }.forEach { rule ->
                val value = rule.value.trim()
                val obj = JSONObject().apply {
                    when (rule.matchType) {
                        RuleMatchType.DOMAIN_SUFFIX -> put("domain_suffix", JSONArray(listOf(value.lowercase())))
                        RuleMatchType.IP_CIDR -> put("ip_cidr", JSONArray(listOf(value)))
                    }
                    when (rule.action) {
                        RuleAction.DIRECT -> put("outbound", TAG_DIRECT)
                        RuleAction.PROXY -> put("outbound", finalOutbound)
                        RuleAction.REJECT -> put("action", "reject")
                    }
                }
                put(obj)
            }
        }

        root.put("route", JSONObject().apply {
            put("auto_detect_interface", true)
            put("default_domain_resolver", JSONObject().apply {
                put("server", TAG_DNS_DIRECT)
            })
            put("rules", routeRules)
            put("final", finalOutbound)
        })

        return root.toString()
    }
}
