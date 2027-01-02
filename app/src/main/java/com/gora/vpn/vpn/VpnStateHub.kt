package com.gora.vpn.vpn

import com.example.BuildConfig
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

/** Severity of one diagnostics log entry. */
enum class DiagnosticLogLevel {
    INFO,
    WARN,
    ERROR
}

/**
 * One diagnostics log entry. [timestampMs] is the wall-clock time the
 * event was recorded; [tag] names the subsystem ("vpn", "warp", "masque").
 * Entries are in-memory only and are lost on process death — they are
 * never written to DataStore. Never put private keys, tokens, full
 * account IDs, or IPs in [message]; mask device IDs with `.take(8)`.
 */
data class DiagnosticLogEntry(
    val timestampMs: Long = System.currentTimeMillis(),
    val level: DiagnosticLogLevel = DiagnosticLogLevel.INFO,
    val tag: String = "vpn",
    val message: String
) {
    /** Display line: `[HH:mm:ss] [LEVEL] message`. */
    fun formatLine(): String = VpnStateHub.formatEntry(this)
}

/**
 * In-memory reactive state hub connecting [GoraVpnService], Quick Settings Tile,
 * and Compose UI layers cleanly without leaking sensitive credentials.
 */
object VpnStateHub {

    private const val MAX_HISTORY = 32
    private const val MAX_LOGS = 500

    private val _connectionState = MutableStateFlow<VpnConnectionState>(VpnConnectionState.Disconnected)
    val connectionState: StateFlow<VpnConnectionState> = _connectionState.asStateFlow()

    private val _stats = MutableStateFlow(VpnStats())
    val stats: StateFlow<VpnStats> = _stats.asStateFlow()

    private val _diagnosticLogs = MutableStateFlow<List<String>>(emptyList())
    val diagnosticLogs: StateFlow<List<String>> = _diagnosticLogs.asStateFlow()

    private val _diagnosticEntries = MutableStateFlow<List<DiagnosticLogEntry>>(emptyList())
    val diagnosticEntries: StateFlow<List<DiagnosticLogEntry>> = _diagnosticEntries.asStateFlow()

    private val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.US)
    private val dateTimeFmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)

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

    /** Formats one entry as `[HH:mm:ss] [LEVEL] message`. */
    internal fun formatEntry(entry: DiagnosticLogEntry): String {
        val stamp = synchronized(timeFmt) { timeFmt.format(Date(entry.timestampMs)) }
        return "[$stamp] [${entry.level.name}] ${entry.message}"
    }

    /** Plain `logEvent(message)` keeps its old meaning: INFO, tag "vpn". */
    fun logEvent(message: String) {
        logEvent(DiagnosticLogLevel.INFO, "vpn", message)
    }

    fun logEvent(level: DiagnosticLogLevel, tag: String, message: String) {
        val entry = DiagnosticLogEntry(
            timestampMs = System.currentTimeMillis(),
            level = level,
            tag = tag,
            message = message
        )
        _diagnosticEntries.update { current -> (current + entry).takeLast(MAX_LOGS) }
        _diagnosticLogs.update { current -> (current + entry.formatLine()).takeLast(MAX_LOGS) }
    }

    /**
     * Full shareable text: a dated header (including the app version,
     * so a shared log always proves which build produced it) plus one
     * `[HH:mm:ss] [LEVEL] message` line per entry, oldest first.
     * Contains no keys, tokens,
     * full account IDs, or IPs — see [DiagnosticLogEntry].
     */
    fun buildShareText(): String {
        val entries = _diagnosticEntries.value
        val now = synchronized(dateTimeFmt) { dateTimeFmt.format(Date()) }
        return buildString {
            appendLine("Gora diagnostics — $now • app v${BuildConfig.VERSION_NAME}")
            appendLine("In-memory log, ${entries.size} entries (no keys, tokens, or IPs)")
            entries.forEach { appendLine(it.formatLine()) }
        }.trimEnd()
    }

    fun clearLogs() {
        _diagnosticLogs.value = emptyList()
        _diagnosticEntries.value = emptyList()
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
