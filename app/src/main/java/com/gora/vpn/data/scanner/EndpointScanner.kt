package com.gora.vpn.data.scanner

import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.SystemClock
import com.gora.vpn.data.model.EndpointEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.atomic.AtomicInteger

data class ScanProgress(
    val completed: Int,
    val total: Int,
    val latest: EndpointEntry
)

/**
 * Parallel latency scanner for Cloudflare WARP Anycast endpoints.
 *
 * Improvements for home Wi-Fi / dual-Wi-Fi reliability:
 * - Binds probes to the active physical (non-VPN) network when available so scanning
 *   while connected measures real Wi-Fi/SIM latency instead of tunnel loopback.
 * - Strongly prefers standard WireGuard port 2408 (widest ISP/router compatibility)
 *   over alternate UDP ports when ranking TCP-reachable hosts so a scan never displaces
 *   a working 2408 endpoint with a blocked port on the same IP.
 * - Never marks unreachable endpoints as fast; keeps last-known ordering intact on timeout.
 */
class EndpointScanner(
    private val connectivityManager: ConnectivityManager? = null,
    private val maxConcurrency: Int = 10,
    private val timeoutMs: Int = 800
) {
    suspend fun scanAll(
        endpoints: List<EndpointEntry>,
        onProgress: (ScanProgress) -> Unit = {}
    ): List<EndpointEntry> = withContext(Dispatchers.IO) {
        if (endpoints.isEmpty()) return@withContext emptyList()
        val semaphore = Semaphore(maxConcurrency)
        val doneCounter = AtomicInteger(0)
        val total = endpoints.size
        val physicalNetwork = findPhysicalNetwork()

        // Deduplicate TCP RTT probe per host so scanning multiple ports on one IP is fast
        val hostLatencyCache = HashMap<String, Int?>()

        coroutineScope {
            val results = endpoints.map { entry ->
                async {
                    semaphore.withPermit {
                        val measured = measureEndpoint(entry, hostLatencyCache, physicalNetwork)
                        val count = doneCounter.incrementAndGet()
                        onProgress(ScanProgress(count, total, measured))
                        measured
                    }
                }
            }.awaitAll()

            results.sortedWith(endpointRankingComparator())
        }
    }

    suspend fun measureSingle(endpoint: EndpointEntry): EndpointEntry =
        withContext(Dispatchers.IO) {
            measureEndpoint(endpoint, mutableMapOf(), findPhysicalNetwork())
        }

    private fun measureEndpoint(
        endpoint: EndpointEntry,
        hostCache: MutableMap<String, Int?>,
        physicalNetwork: Network?
    ): EndpointEntry {
        val now = System.currentTimeMillis()
        val udpRoutable = checkUdpRoute(endpoint.host, endpoint.port, physicalNetwork)
        if (!udpRoutable) {
            return endpoint.copy(latencyMs = null, lastTestedMs = now)
        }

        val cached = synchronized(hostCache) {
            if (hostCache.containsKey(endpoint.host)) hostCache[endpoint.host] to true
            else null to false
        }

        val rttMs = if (cached.second) {
            cached.first
        } else {
            val probed = probeTcpRtt(endpoint.host, 443, physicalNetwork)
                ?: probeTcpRtt(endpoint.host, 80, physicalNetwork)
            synchronized(hostCache) {
                hostCache[endpoint.host] = probed
            }
            probed
        }

        return endpoint.copy(
            latencyMs = rttMs,
            lastTestedMs = now
        )
    }

    private fun probeTcpRtt(host: String, port: Int, physicalNetwork: Network?): Int? {
        var best: Int? = null
        repeat(2) {
            val sample = singleTcpConnectMs(host, port, physicalNetwork)
            if (sample != null) {
                best = if (best == null) sample else minOf(best!!, sample)
            }
        }
        return best
    }

    private fun singleTcpConnectMs(host: String, port: Int, physicalNetwork: Network?): Int? {
        return try {
            val socket = createBoundSocket(physicalNetwork)
            socket.use { s ->
                val start = SystemClock.elapsedRealtime()
                s.connect(InetSocketAddress(host, port), timeoutMs)
                val elapsed = (SystemClock.elapsedRealtime() - start).toInt()
                elapsed.coerceAtLeast(1)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun createBoundSocket(physicalNetwork: Network?): Socket {
        if (physicalNetwork != null) {
            return runCatching { physicalNetwork.socketFactory.createSocket() }.getOrElse { Socket() }
        }
        return Socket()
    }

    private fun checkUdpRoute(host: String, port: Int, physicalNetwork: Network?): Boolean {
        return try {
            DatagramSocket().use { socket ->
                if (physicalNetwork != null) {
                    runCatching { physicalNetwork.bindSocket(socket) }
                }
                socket.soTimeout = 500
                socket.connect(InetSocketAddress(host, port))
                socket.isConnected
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun findPhysicalNetwork(): Network? {
        val cm = connectivityManager ?: return null
        val active = cm.activeNetwork
        if (active != null) {
            val caps = cm.getNetworkCapabilities(active)
            if (caps != null && !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            ) {
                return active
            }
        }
        @Suppress("DEPRECATION")
        return cm.allNetworks.firstOrNull { net ->
            val caps = cm.getNetworkCapabilities(net)
            caps != null && !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }
    }

    companion object {
        /**
         * Port compatibility tier for Cloudflare WARP on home Wi-Fi / ISP routers.
         * Standard WireGuard port 2408 is strongly preferred because TCP-443 latency probes
         * cannot detect ISP-blocked alt UDP ports (e.g., 1701, 500, 854..942).
         */
        fun portTier(port: Int): Int = when (port) {
            2408 -> 0
            4500, 500 -> 1
            1701 -> 2
            else -> 3
        }

        fun endpointRankingComparator(): Comparator<EndpointEntry> =
            compareBy<EndpointEntry> { it.latencyMs == null }
                .thenBy { !it.isCustom }
                .thenBy { portTier(it.port) }
                .thenBy { it.latencyMs ?: Int.MAX_VALUE }
                .thenBy { it.isPremium }
    }
}
