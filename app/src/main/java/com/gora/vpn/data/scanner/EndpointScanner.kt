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
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.net.PortUnreachableException
import java.net.Socket
import java.net.SocketTimeoutException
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
 * - Probes the real UDP port of every endpoint: an endpoint proven UDP-blocked
 *   (ICMP port unreachable) is ranked last even when TCP:443 to its host works.
 *   A TCP-only probe can never prove a WireGuard UDP port is open.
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

        // A TCP:443 handshake says nothing about WireGuard UDP on this exact
        // port: an ISP can allow TCP 443 while blocking UDP 2408/4500/500.
        // Probe the real UDP port. Only a hard ICMP "port unreachable" counts
        // as blocked; a timeout is unknown (Cloudflare drops malformed packets
        // silently even when the port is open), so it keeps its TCP latency.
        val udpBlocked = probeUdpBlocked(endpoint.host, endpoint.port, physicalNetwork)
        return endpoint.copy(
            latencyMs = if (udpBlocked) null else rttMs,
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

    /**
     * Returns true only when the network proves this UDP host:port is closed
     * (ICMP port unreachable). Returns false on timeout / any other error,
     * because a silent drop is also what a healthy WARP endpoint does with a
     * probe packet that is not a valid WireGuard handshake.
     */
    private fun probeUdpBlocked(host: String, port: Int, physicalNetwork: Network?): Boolean {
        return try {
            val socket = DatagramSocket()
            socket.use { s ->
                runCatching { physicalNetwork?.bindSocket(s) }
                s.soTimeout = 700
                val payload = byteArrayOf(0x01)
                s.send(DatagramPacket(payload, payload.size, InetSocketAddress(host, port)))
                val buf = ByteArray(256)
                s.receive(DatagramPacket(buf, buf.size))
                false // Any reply means the port is alive.
            }
        } catch (e: PortUnreachableException) {
            true
        } catch (e: SocketTimeoutException) {
            false
        } catch (_: Exception) {
            false
        }
    }

    private fun createBoundSocket(physicalNetwork: Network?): Socket {
        if (physicalNetwork != null) {
            return runCatching { physicalNetwork.socketFactory.createSocket() }.getOrElse { Socket() }
        }
        return Socket()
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
