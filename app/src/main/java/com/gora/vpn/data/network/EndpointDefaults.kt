package com.gora.vpn.data.network

import com.gora.vpn.data.model.EndpointEntry

object EndpointDefaults {

    /**
     * Static JSON remote config URL hosted on Cloudflare Pages or GitHub Pages ($0/month).
     * Override with your own published static JSON URL when deploying your fork.
     */
    const val DEFAULT_REMOTE_CONFIG_URL =
        "https://gora-vpn.pages.dev/endpoints.json"

    /**
     * Curated built-in Cloudflare WARP Anycast endpoints used immediately offline
     * and as fallback whenever remote config is unreachable.
     *
     * Note: These are Cloudflare's public Anycast WireGuard ingress IPs.
     * Free WARP always routes via the nearest Cloudflare PoP (best effort).
     */
    val BUILT_IN_ENDPOINTS: List<EndpointEntry> = listOf(
        // Standard Free Pool
        EndpointEntry("162.159.192.1", 2408, "Anycast A-1", "162.159.192.x", isPremium = false),
        EndpointEntry("162.159.192.1", 500, "Anycast A-2", "162.159.192.x", isPremium = false),
        EndpointEntry("162.159.192.1", 4500, "Anycast A-3", "162.159.192.x", isPremium = false),
        EndpointEntry("162.159.192.6", 2408, "Anycast A-4", "162.159.192.x", isPremium = false),
        EndpointEntry("162.159.192.7", 1701, "Anycast A-5", "162.159.192.x", isPremium = false),
        EndpointEntry("162.159.193.1", 2408, "Anycast B-1", "162.159.193.x", isPremium = false),
        EndpointEntry("162.159.193.10", 500, "Anycast B-2", "162.159.193.x", isPremium = false),
        EndpointEntry("162.159.195.1", 2408, "Anycast C-1", "162.159.195.x", isPremium = false),
        EndpointEntry("162.159.195.1", 4500, "Anycast C-2", "162.159.195.x", isPremium = false),
        EndpointEntry("188.114.96.1", 2408, "Edge D-1", "188.114.96.x", isPremium = false),
        EndpointEntry("188.114.96.3", 500, "Edge D-2", "188.114.96.x", isPremium = false),
        EndpointEntry("188.114.97.1", 2408, "Edge E-1", "188.114.97.x", isPremium = false),

        // Fast / Alternate-Port Pool (unlocked for 3h via rewarded ad or permanently with Gora Pro)
        EndpointEntry("162.159.192.1", 854, "Turbo A-854", "162.159.192.x", isPremium = true),
        EndpointEntry("162.159.192.1", 864, "Turbo A-864", "162.159.192.x", isPremium = true),
        EndpointEntry("162.159.193.5", 890, "Turbo B-890", "162.159.193.x", isPremium = true),
        EndpointEntry("162.159.195.2", 908, "Turbo C-908", "162.159.195.x", isPremium = true),
        EndpointEntry("188.114.96.2", 859, "Turbo D-859", "188.114.96.x", isPremium = true),
        EndpointEntry("188.114.97.3", 878, "Turbo E-878", "188.114.97.x", isPremium = true),
        EndpointEntry("188.114.98.1", 880, "Turbo F-880", "188.114.98.x", isPremium = true),
        EndpointEntry("188.114.98.4", 928, "Turbo F-928", "188.114.98.x", isPremium = true),
        EndpointEntry("188.114.99.1", 942, "Turbo G-942", "188.114.99.x", isPremium = true),
        EndpointEntry("188.114.99.2", 2408, "Turbo G-2408", "188.114.99.x", isPremium = true)
    )

    const val DEFAULT_PEER_PUBLIC_KEY = "bmXOC+F1FxEMF9dyiK2H5/1SUtzH0JuVo51h2wPfgyo="
    const val DEFAULT_FALLBACK_ENDPOINT = "162.159.192.1:2408"

    private val IPV4_PORT_REGEX = Regex(
        "^((25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)\\.){3}" +
            "(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d):(\\d{1,5})$"
    )

    fun parseCustomEndpoint(raw: String): EndpointEntry? {
        val trimmed = raw.trim()
        val match = IPV4_PORT_REGEX.matchEntire(trimmed) ?: return null
        val port = match.groupValues.last().toIntOrNull() ?: return null
        if (port !in 1..65535) return null
        val host = trimmed.substringBefore(':')
        return EndpointEntry(
            host = host,
            port = port,
            label = "Custom",
            cluster = "Custom",
            isPremium = false,
            isCustom = true
        )
    }
}
