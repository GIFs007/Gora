package com.gora.vpn.vpn

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.system.OsConstants
import io.nekohasekai.libbox.ConnectionOwner
import io.nekohasekai.libbox.InterfaceUpdateListener
import io.nekohasekai.libbox.Libbox
import io.nekohasekai.libbox.LocalDNSTransport
import io.nekohasekai.libbox.NetworkInterface
import io.nekohasekai.libbox.NetworkInterfaceIterator
import io.nekohasekai.libbox.Notification
import io.nekohasekai.libbox.PlatformInterface
import io.nekohasekai.libbox.StringIterator
import io.nekohasekai.libbox.TunOptions
import io.nekohasekai.libbox.WIFIState
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface as JavaNetInterface
import java.util.Collections

/**
 * Bridges `libbox` (`sing-box` Go core) to Android's standard [VpnService]:
 *
 * - Establishes a standard Android VPN TUN interface compatible with Android 7.0–16 (API 24–37).
 * - Uses `setUnderlyingNetworks(null)` so Android dynamically binds to whichever Wi-Fi or SIM
 *   network is currently active without pinning to a stale snapshot network.
 * - Calls [VpnService.protect] on every outbound socket to guarantee zero routing loops.
 * - Ignores standby secondary interfaces (e.g. idle cellular while on Wi-Fi) to stop
 *   spurious handover resets.
 */
class GoraPlatformInterface(
    private val vpnService: VpnService,
    private val onDefaultNetworkChanged: (network: Network?, interfaceName: String, isMetered: Boolean) -> Unit,
    private val onTunOpened: (mtu: Int) -> Unit,
    private val onNotificationRequested: (title: String, body: String) -> Unit
) : PlatformInterface {

    private val connectivityManager =
        vpnService.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    private var activeTunPfd: ParcelFileDescriptor? = null
    private var defaultInterfaceListener: InterfaceUpdateListener? = null
    private var defaultNetworkCallback: ConnectivityManager.NetworkCallback? = null

    @Volatile
    private var currentUnderlyingNetwork: Network? = null

    @Volatile
    private var lastPushedHandle: Long = -1L

    @Volatile
    private var lastPushedIfName: String = ""

    override fun usePlatformAutoDetectInterfaceControl(): Boolean = true

    override fun autoDetectInterfaceControl(fd: Int) {
        val protected = vpnService.protect(fd)
        if (!protected) {
            VpnStateHub.logEvent("WARN: socket protect returned false for fd=$fd")
            return
        }
        // Usque-style: also bind the socket to the active physical network.
        // protect() alone is not enough on some ROMs (e.g. HyperOS): packets
        // leave but replies never come back. bindSocket pins the fd to the
        // live physical network so replies route back on it.
        val network = connectivityManager.activeNetwork
        if (network == null) {
            VpnStateHub.logEvent("WARN: no active network to bind socket fd=$fd")
            return
        }
        runCatching {
            // NOTE: ParcelFileDescriptor.fromFd(fd) adopts the fd, so closing
            // it would close libbox's socket. detachFd() in the finally block
            // hands ownership back, so only the wrapper is closed.
            val pfd = ParcelFileDescriptor.fromFd(fd)
            try {
                network.bindSocket(pfd.fileDescriptor)
            } finally {
                pfd.detachFd()
                pfd.close()
            }
            VpnStateHub.logEvent("Socket fd=$fd protected + bound to active network")
        }.onFailure { e ->
            VpnStateHub.logEvent("WARN: bindSocket failed for fd=$fd: ${e.message}")
        }
    }

    override fun openTun(options: TunOptions): Int {
        closeTun()

        val mtu = options.mtu.coerceIn(1200, 1420)
        val builder = vpnService.Builder().apply {
            setSession("Gora")
            setMtu(mtu)

            // Let Android dynamically route underlying VPN traffic over the live default network
            // (prevents dead dual-Wi-Fi pins and stale-network stalls)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP_MR1) {
                runCatching { setUnderlyingNetworks(null) }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                runCatching { setMetered(false) }
            }

            // Virtual TUN IPv4 addresses
            val v4Addresses = options.inet4Address
            var addedAnyV4 = false
            while (v4Addresses.hasNext()) {
                val prefix = v4Addresses.next()
                runCatching {
                    addAddress(prefix.address(), prefix.prefix())
                    addedAnyV4 = true
                }
            }
            if (!addedAnyV4) {
                addAddress("172.19.0.1", 30)
            }

            // Virtual TUN IPv6 addresses (only if requested)
            var addedAnyV6 = false
            val v6Addresses = options.inet6Address
            while (v6Addresses.hasNext()) {
                val prefix = v6Addresses.next()
                runCatching {
                    addAddress(prefix.address(), prefix.prefix())
                    addedAnyV6 = true
                }
            }

            // DNS Server (intercepted by sing-box hijack-dns)
            val dnsServer = runCatching { options.dnsServerAddress?.value }.getOrNull()
            if (!dnsServer.isNullOrBlank()) {
                runCatching { addDnsServer(dnsServer) }
                    .onFailure { addDnsServer("172.19.0.2") }
            } else {
                addDnsServer("172.19.0.2")
            }

            // Standard VPN full routing (with safe fallback on all Android 7.0–16 ROMs)
            if (options.autoRoute) {
                var addedV4Route = false
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    runCatching {
                        val v4Routes = options.inet4RouteAddress
                        while (v4Routes.hasNext()) {
                            val p = v4Routes.next()
                            addRoute(p.address(), p.prefix())
                            addedV4Route = true
                        }
                    }
                    if (addedAnyV6) {
                        runCatching {
                            val v6Routes = options.inet6RouteAddress
                            while (v6Routes.hasNext()) {
                                val p = v6Routes.next()
                                addRoute(p.address(), p.prefix())
                            }
                        }
                    }
                    runCatching {
                        val excludes = options.inet4RouteExcludeAddress
                        while (excludes.hasNext()) {
                            val p = excludes.next()
                            excludeRoute(
                                android.net.IpPrefix(InetAddress.getByName(p.address()), p.prefix())
                            )
                        }
                    }
                }
                if (!addedV4Route) {
                    addRoute("0.0.0.0", 0)
                }
                if (addedAnyV6) {
                    runCatching {
                        if (options.inet6RouteRange.hasNext()) {
                            addRoute("::", 0)
                        }
                    }
                }
            }

            // Per-app split tunneling (always exclude Gora itself to prevent socket loops)
            val includeIt = options.includePackage
            var hasInclude = false
            while (includeIt.hasNext()) {
                val pkg = includeIt.next()
                if (pkg.isNotBlank() && pkg != vpnService.packageName) {
                    runCatching {
                        addAllowedApplication(pkg)
                        hasInclude = true
                    }
                }
            }

            if (!hasInclude) {
                val excludeIt = options.excludePackage
                var excludedSelf = false
                while (excludeIt.hasNext()) {
                    val pkg = excludeIt.next()
                    if (pkg.isNotBlank()) {
                        runCatching { addDisallowedApplication(pkg) }
                        if (pkg == vpnService.packageName) excludedSelf = true
                    }
                }
                if (!excludedSelf) {
                    runCatching { addDisallowedApplication(vpnService.packageName) }
                }
            }

            // Allow standard VPN apps to behave cleanly with captive portals & local LAN
            runCatching { allowBypass() }
        }

        val pfd = builder.establish()
            ?: throw IllegalStateException("Android VpnService refused to establish TUN interface")
        activeTunPfd = pfd
        onTunOpened(mtu)
        VpnStateHub.logEvent("TUN established (fd=${pfd.fd}, mtu=$mtu)")
        return pfd.fd
    }

    fun closeTun() {
        runCatching { activeTunPfd?.close() }
        activeTunPfd = null
    }

    override fun startDefaultInterfaceMonitor(listener: InterfaceUpdateListener) {
        defaultInterfaceListener = listener
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .build()

        // Push initial physical non-VPN network immediately
        pushBestPhysicalNetwork(notifyService = false)

        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                // Only switch if there's no active physical network yet OR Android made this active
                val active = connectivityManager.activeNetwork
                if (currentUnderlyingNetwork == null || network == active) {
                    pushActiveInterface(network, notifyService = true)
                }
            }

            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return
                if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) return
                val isValidated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                val isActive = network == connectivityManager.activeNetwork
                if (currentUnderlyingNetwork == null || (isValidated && isActive)) {
                    pushActiveInterface(network, notifyService = true)
                }
            }

            override fun onLinkPropertiesChanged(network: Network, linkProperties: android.net.LinkProperties) {
                if (network == currentUnderlyingNetwork) {
                    pushActiveInterface(network, notifyService = true)
                }
            }

            override fun onLost(network: Network) {
                if (network == currentUnderlyingNetwork) {
                    currentUnderlyingNetwork = null
                    lastPushedHandle = -1L
                    lastPushedIfName = ""
                    if (!pushBestPhysicalNetwork(notifyService = true)) {
                        defaultInterfaceListener?.updateDefaultInterface("", -1, false, false)
                        onDefaultNetworkChanged(null, "", false)
                    }
                }
            }
        }

        defaultNetworkCallback = callback
        runCatching {
            connectivityManager.registerNetworkCallback(request, callback)
        }
    }

    private fun pushBestPhysicalNetwork(notifyService: Boolean): Boolean {
        val active = connectivityManager.activeNetwork
        if (active != null) {
            val caps = connectivityManager.getNetworkCapabilities(active)
            if (caps != null && !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            ) {
                pushActiveInterface(active, notifyService)
                return true
            }
        }
        @Suppress("DEPRECATION")
        val candidates = runCatching {
            connectivityManager.allNetworks.mapNotNull { net ->
                val caps = connectivityManager.getNetworkCapabilities(net) ?: return@mapNotNull null
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return@mapNotNull null
                if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) return@mapNotNull null
                val validated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                val isWifi = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                Triple(net, validated, isWifi)
            }
        }.getOrDefault(emptyList())

        val best = candidates
            .sortedWith(
                compareByDescending<Triple<Network, Boolean, Boolean>> { it.second }
                    .thenByDescending { it.third }
            )
            .firstOrNull()?.first
        if (best != null) {
            pushActiveInterface(best, notifyService)
            return true
        }
        return false
    }

    override fun closeDefaultInterfaceMonitor(listener: InterfaceUpdateListener) {
        defaultNetworkCallback?.let { cb ->
            runCatching { connectivityManager.unregisterNetworkCallback(cb) }
        }
        defaultNetworkCallback = null
        defaultInterfaceListener = null
    }

    /**
     * Unregisters the default-interface NetworkCallback registered by
     * [startDefaultInterfaceMonitor], if any. Convenience for teardown
     * paths (e.g. [GoraVpnService.stopLibboxCore]) that do not hold the
     * listener libbox was given — without this the callback leaks once
     * per connect.
     */
    fun closeDefaultInterfaceMonitor() {
        defaultInterfaceListener?.let { closeDefaultInterfaceMonitor(it) }
    }

    private fun pushActiveInterface(network: Network?, notifyService: Boolean) {
        if (network == null) {
            defaultInterfaceListener?.updateDefaultInterface("", -1, false, false)
            return
        }
        val caps = connectivityManager.getNetworkCapabilities(network) ?: return
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return

        val linkProps = connectivityManager.getLinkProperties(network) ?: return
        val ifName = linkProps.interfaceName ?: return
        val ifIndex = resolveInterfaceIndex(ifName)

        val handle = network.networkHandle
        val isExpensive = caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ||
            !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        val isConstrained = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_BANDWIDTH_CONSTRAINED)
        } else {
            false
        }

        // Skip redundant duplicate pushes so libbox doesn't churn sockets
        if (handle == lastPushedHandle && ifName == lastPushedIfName) {
            return
        }

        currentUnderlyingNetwork = network
        lastPushedHandle = handle
        lastPushedIfName = ifName

        runCatching {
            defaultInterfaceListener?.updateDefaultInterface(ifName, ifIndex, isExpensive, isConstrained)
        }
        if (notifyService) {
            onDefaultNetworkChanged(network, ifName, isExpensive)
        } else {
            VpnStateHub.updateStats { it.copy(activeInterfaceName = ifName) }
        }
    }

    private fun resolveInterfaceIndex(ifName: String): Int {
        return runCatching {
            JavaNetInterface.getByName(ifName)?.index
        }.getOrNull() ?: runCatching {
            Collections.list(JavaNetInterface.getNetworkInterfaces())
                .firstOrNull { it.name == ifName }?.index
        }.getOrNull() ?: 0
    }

    override fun getInterfaces(): NetworkInterfaceIterator {
        val list = mutableListOf<NetworkInterface>()
        val javaIfaces = runCatching { Collections.list(JavaNetInterface.getNetworkInterfaces()) }
            .getOrDefault(emptyList())

        for (iface in javaIfaces) {
            val isUp = runCatching { iface.isUp }.getOrDefault(false)
            val isLoop = runCatching { iface.isLoopback }.getOrDefault(false)
            if (!isUp || isLoop) continue
            val name = iface.name ?: continue
            val addrs = runCatching {
                iface.interfaceAddresses.mapNotNull { ia ->
                    val addr = ia.address?.hostAddress?.substringBefore('%') ?: return@mapNotNull null
                    "$addr/${ia.networkPrefixLength}"
                }
            }.getOrDefault(emptyList())
            if (addrs.isEmpty()) continue

            val type = when {
                name.startsWith("wlan", ignoreCase = true) -> Libbox.InterfaceTypeWIFI
                name.startsWith("rmnet", ignoreCase = true) ||
                    name.startsWith("ccmni", ignoreCase = true) ||
                    name.startsWith("pdp", ignoreCase = true) -> Libbox.InterfaceTypeCellular
                name.startsWith("eth", ignoreCase = true) -> Libbox.InterfaceTypeEthernet
                else -> Libbox.InterfaceTypeOther
            }

            list.add(
                NetworkInterface().apply {
                    index = iface.index
                    mtu = iface.mtu.takeIf { it > 0 } ?: 1500
                    this.name = name
                    flags = (if (isUp) OsConstants.IFF_UP else 0) or
                        (if (runCatching { iface.supportsMulticast() }.getOrDefault(false)) OsConstants.IFF_MULTICAST else 0)
                    this.type = type
                    addresses = SimpleStringIterator(addrs)
                    dnsServer = SimpleStringIterator(emptyList())
                    metered = type == Libbox.InterfaceTypeCellular
                }
            )
        }
        return SimpleNetworkInterfaceIterator(list)
    }

    override fun underNetworkExtension(): Boolean = false
    override fun includeAllNetworks(): Boolean = false
    override fun useProcFS(): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q

    override fun findConnectionOwner(
        ipProtocol: Int,
        sourceAddress: String,
        sourcePort: Int,
        destinationAddress: String,
        destinationPort: Int
    ): ConnectionOwner {
        val owner = ConnectionOwner()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                val uid = connectivityManager.getConnectionOwnerUid(
                    ipProtocol,
                    InetSocketAddress(sourceAddress, sourcePort),
                    InetSocketAddress(destinationAddress, destinationPort)
                )
                if (uid > 0) {
                    owner.userId = uid
                    val pkgs = vpnService.packageManager.getPackagesForUid(uid)
                    if (!pkgs.isNullOrEmpty()) {
                        owner.androidPackageName = pkgs[0]
                    }
                }
            }
        }
        return owner
    }

    override fun clearDNSCache() {}
    override fun localDNSTransport(): LocalDNSTransport? = null
    override fun readWIFIState(): WIFIState? = null
    override fun systemCertificates(): StringIterator = SimpleStringIterator(emptyList())

    override fun sendNotification(notification: Notification) {
        val title = notification.title.orEmpty().ifBlank { "Gora" }
        val body = notification.body.orEmpty()
        onNotificationRequested(title, body)
    }

    private class SimpleStringIterator(items: List<String>) : StringIterator {
        private val data = items.toList()
        private var index = 0
        override fun hasNext(): Boolean = index < data.size
        override fun len(): Int = data.size
        override fun next(): String = data[index++]
    }

    private class SimpleNetworkInterfaceIterator(items: List<NetworkInterface>) : NetworkInterfaceIterator {
        private val data = items.toList()
        private var index = 0
        override fun hasNext(): Boolean = index < data.size
        override fun next(): NetworkInterface = data[index++]
    }
}
