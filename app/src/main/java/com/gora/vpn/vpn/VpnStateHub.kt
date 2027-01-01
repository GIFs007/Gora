package com.gora.vpn.vpn

import com.gora.vpn.data.model.ActiveNetworkType
import com.gora.vpn.data.model.ConnectivityCheckStatus
import com.gora.vpn.data.model.ThroughputSample
import com.gora.vpn.data.model.TraceInfo
import com.gora.vpn.data.model.VpnConnectionState
import com.gora.vpn.data.model.VpnStats
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * In-memory reactive state hub connecting [GoraVpnService], Quick Settings Tile,
 * and Compose UI layers cleanly without leaking sensitive credentials.
 */
object VpnStateHub {

    private const val MAX_HISTORY = 32
    private const val MAX_LOGS = 80

    private val _connectionState = MutableStateFlow<VpnConnectionState>(VpnConnectionState.Disconnected)
    val connectionState: StateFlow<VpnConnectionState> = _connectionState.asStateFlow()

    private val _stats = MutableStateFlow(VpnStats())
    val stats: StateFlow<VpnStats> = _stats.asStateFlow()

    private val _diagnosticLogs = MutableStateFlow<List<String>>(emptyList())
    val diagnosticLogs: StateFlow<List<String>> = _diagnosticLogs.asStateFlow()

    private val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.US)

    fun setState(state: VpnConnectionState) {
        _connectionState.value = state
    }

    fun updateStats(transform: (VpnStats) -> VpnStats) {
        _stats.update(transform)
    }

    fun appendThroughputSample(rxRate: Long, txRate: Long) {
        _stats.update { current ->
            val updated = (current.history + ThroughputSample(rxRate, txRate)).takeLast(MAX_HISTORY)
            current.copy(history = updated)
        }
    }

    fun setTrace(trace: TraceInfo) {
        _stats.update { it.copy(trace = trace) }
    }

    fun setConnectivityCheck(status: ConnectivityCheckStatus) {
        _stats.update { it.copy(connectivityCheck = status) }
    }

    fun setNetworkType(networkType: ActiveNetworkType) {
        _stats.update { it.copy(networkType = networkType) }
    }

    fun logEvent(message: String) {
        val stamp = synchronized(timeFmt) { timeFmt.format(Date()) }
        val line = "[$stamp] $message"
        _diagnosticLogs.update { current -> (current + line).takeLast(MAX_LOGS) }
    }

    fun clearLogs() {
        _diagnosticLogs.value = emptyList()
    }

    fun resetSessionStats(keepTrace: Boolean = false) {
        _stats.update { current ->
            VpnStats(
                trace = if (keepTrace) current.trace else null,
                networkType = current.networkType,
                coreVersion = current.coreVersion
            )
        }
    }
}
