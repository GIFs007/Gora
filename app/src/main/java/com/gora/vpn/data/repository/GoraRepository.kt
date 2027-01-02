package com.gora.vpn.data.repository

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import com.gora.vpn.data.model.AppSettings
import com.gora.vpn.data.model.EndpointEntry
import com.gora.vpn.data.model.InstalledAppInfo
import com.gora.vpn.data.model.RemoteConfig
import com.gora.vpn.data.model.TraceInfo
import com.gora.vpn.data.model.WarpAccount
import com.gora.vpn.data.network.EndpointDefaults
import com.gora.vpn.data.network.MasqueIdentity
import com.gora.vpn.data.network.MasqueIdentityManager
import com.gora.vpn.data.network.WarpApiClient
import com.gora.vpn.data.preferences.GoraPreferences
import com.gora.vpn.data.scanner.EndpointScanner
import com.gora.vpn.data.scanner.ScanProgress
import com.gora.vpn.vpn.VpnStateHub
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

class GoraRepository(
    private val context: Context,
    val preferences: GoraPreferences,
    private val warpApi: WarpApiClient,
    private val scanner: EndpointScanner
) {
    val settingsFlow: Flow<AppSettings> = preferences.settingsFlow
    val warpAccountFlow: Flow<WarpAccount?> = preferences.warpAccountFlow

    private val masqueIdentityManager by lazy {
        MasqueIdentityManager(context, preferences, warpApi)
    }

    /**
     * MASQUE identity for this WARP account (step 3): returns the stored
     * identity, or enrolls a fresh P-256 identity first when none exists.
     * Callers fall back to WireGuard on failure — enrollment must never
     * fail the whole connect.
     */
    suspend fun ensureMasqueIdentity(account: WarpAccount): Result<MasqueIdentity> =
        masqueIdentityManager.ensureIdentity(account)

    /**
     * Side-effect-free read: true when a MASQUE identity is already
     * cached for this WARP device id. Never triggers enrollment — safe
     * to call from the UI (Diagnostics screen) and from the connect flow
     * to tell a cached identity from a fresh enrollment.
     */
    suspend fun hasMasqueIdentityCached(deviceId: String): Boolean =
        masqueIdentityManager.hasCachedIdentity(deviceId)

    /** Forget the MASQUE identity (WARP account cleared/rotated). */
    suspend fun clearMasqueIdentity() = masqueIdentityManager.clearIdentity()

    val endpointsFlow: Flow<List<EndpointEntry>> = combine(
        preferences.cachedEndpointsFlow,
        preferences.customEndpointsFlow
    ) { cached, custom ->
        val base = if (cached.isNotEmpty()) cached else EndpointDefaults.BUILT_IN_ENDPOINTS
        val customClean = custom.map { it.copy(isCustom = true) }
        (customClean + base)
            .distinctBy { it.address }
            .sortedWith(EndpointScanner.endpointRankingComparator())
    }

    suspend fun getOrRegisterWarpAccount(): Result<WarpAccount> {
        val existing = preferences.getWarpAccount()
        if (existing != null) {
            val missing = missingAccountFields(existing)
            if (missing.isEmpty()) return Result.success(existing)
            // A saved account without the 3-byte client_id (reserved) makes
            // Cloudflare silently drop WireGuard packets ("connected, no
            // internet"), so it is unusable even if every other field is set.
            // Register fresh instead of reusing it, and name the missing
            // fields in the Diagnostics log so a re-register is explainable.
            VpnStateHub.logEvent(
                "Saved WARP account incomplete (missing: ${missing.joinToString()}) — registering fresh"
            )
            preferences.clearWarpAccount()
            // The MASQUE identity belongs to the old device id; a fresh
            // account needs a fresh enrollment.
            masqueIdentityManager.clearIdentity()
        }
        // Retries with backoff and a hard per-call timeout live inside
        // WarpApiClient.registerDevice(); one call here is enough and keeps
        // the total wait bounded so the UI never sits on "Registering..."
        // forever. (The old code repeated the whole registration twice here
        // on top of the client's own URL loop, with no overall deadline.)
        return saveRegisteredAccountOrFail(warpApi.registerDevice())
    }

    /**
     * Saves a freshly registered account only if it can actually carry
     * traffic (v1.0.17). A registration that answers with a missing or
     * unusable `client_id` used to be saved as-is, and the tunnel then
     * failed on every endpoint with no visible cause. Such an account is
     * discarded instead — [WarpApiClient.registerDevice] already tries the
     * next registration URL when one answers incompletely, so this is the
     * backstop for a response that slips through.
     */
    private suspend fun saveRegisteredAccountOrFail(
        result: Result<WarpAccount>
    ): Result<WarpAccount> {
        val account = result.getOrNull() ?: return result
        if (account.isValidForTunnel()) {
            preferences.saveWarpAccount(account)
            return result
        }
        val problems = account.invalidReasons().joinToString()
        VpnStateHub.logEvent(
            "Registered WARP account incomplete (missing: $problems) — discarding, not saving"
        )
        return Result.failure(
            IllegalStateException(
                "WARP registration returned an incomplete account (missing: $problems)"
            )
        )
    }

    private fun missingAccountFields(account: WarpAccount): List<String> =
        account.missingFields()

    suspend fun rotateKeysAndReregister(): Result<WarpAccount> {
        preferences.clearWarpAccount()
        masqueIdentityManager.clearIdentity()
        return saveRegisteredAccountOrFail(warpApi.registerDevice())
    }

    suspend fun applyWarpPlusLicense(licenseKey: String): Result<WarpAccount> {
        val current = getOrRegisterWarpAccount().getOrElse { return Result.failure(it) }
        val updated = warpApi.applyWarpPlusLicense(current, licenseKey)
        updated.onSuccess { preferences.saveWarpAccount(it) }
        return updated
    }

    suspend fun refreshWarpAccount(): Result<WarpAccount> {
        val current = preferences.getWarpAccount()
            ?: return Result.failure(IllegalStateException("Account not registered"))
        val updated = warpApi.refreshAccountStatus(current)
        updated.onSuccess { preferences.saveWarpAccount(it) }
        return updated
    }

    suspend fun fetchRealExitTrace(): Result<TraceInfo> = warpApi.fetchTrace()

    suspend fun fetchRealExitTraceViaProxy(proxy: java.net.Proxy?): Result<TraceInfo> =
        withContext(Dispatchers.IO) {
            if (proxy == null) return@withContext warpApi.fetchTrace()
            runCatching {
                val client = okhttp3.OkHttpClient.Builder()
                    .proxy(proxy)
                    .connectTimeout(3, java.util.concurrent.TimeUnit.SECONDS)
                    .readTimeout(3500, java.util.concurrent.TimeUnit.MILLISECONDS)
                    .build()
                val req = okhttp3.Request.Builder()
                    .url("https://cloudflare.com/cdn-cgi/trace")
                    .header("Cache-Control", "no-cache")
                    .build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) error("HTTP ${resp.code}")
                    val body = resp.body?.string().orEmpty()
                    val map = body.lines()
                        .mapNotNull { line ->
                            val idx = line.indexOf('=')
                            if (idx <= 0) null else line.substring(0, idx).trim() to line.substring(idx + 1).trim()
                        }.toMap()
                    TraceInfo(
                        ip = map["ip"].orEmpty(),
                        countryCode = map["loc"].orEmpty(),
                        colo = map["colo"].orEmpty(),
                        warpStatus = map["warp"].orEmpty(),
                        fetchedAtMs = System.currentTimeMillis()
                    )
                }
            }
        }

    suspend fun syncRemoteConfig(): Result<RemoteConfig> {
        val result = warpApi.fetchRemoteConfig()
        result.onSuccess { remote ->
            if (remote.endpoints.isNotEmpty()) {
                val previousByAddress = preferences.cachedEndpointsFlow.first()
                    .associateBy { it.address }
                val merged = remote.endpoints.map { ep ->
                    val prev = previousByAddress[ep.address]
                    if (prev != null) ep.copy(
                        latencyMs = prev.latencyMs,
                        lastTestedMs = prev.lastTestedMs
                    ) else ep
                }
                preferences.saveCachedEndpoints(merged)
            }
            preferences.setRemoteConfigSynced(true)
        }.onFailure {
            preferences.setRemoteConfigSynced(false)
        }
        return result
    }

    suspend fun scanAllEndpoints(
        onProgress: (ScanProgress) -> Unit = {}
    ): List<EndpointEntry> {
        val current = endpointsFlow.first()
        val scanned = scanner.scanAll(current, onProgress)
        val (custom, standard) = scanned.partition { it.isCustom }
        preferences.saveCustomEndpoints(custom)
        preferences.saveCachedEndpoints(standard)
        val settings = preferences.getSettings()
        val cooldownMs = if (settings.isProActive) 0L else FREE_SCAN_COOLDOWN_MS
        preferences.recordScanCompleted(cooldownMs)
        return scanned
    }

    suspend fun addCustomEndpoint(rawAddress: String): EndpointEntry? {
        val parsed = EndpointDefaults.parseCustomEndpoint(rawAddress) ?: return null
        val tested = scanner.measureSingle(parsed)
        val existing = preferences.customEndpointsFlow.first()
            .filterNot { it.address == tested.address }
        preferences.saveCustomEndpoints(listOf(tested) + existing)
        preferences.setSelectedEndpoint(tested.address)
        return tested
    }

    suspend fun removeCustomEndpoint(address: String) {
        val updated = preferences.customEndpointsFlow.first()
            .filterNot { it.address == address }
        preferences.saveCustomEndpoints(updated)
        if (preferences.getSettings().selectedEndpoint == address) {
            preferences.setSelectedEndpoint(AppSettings.AUTO_ENDPOINT)
        }
    }

    suspend fun pickBestEndpoint(
        allowPremium: Boolean,
        // Endpoints that already failed in this connect session: the last
        // working endpoint is never returned when it is one of them, so a
        // redelivered connect cannot start on a known-dead endpoint.
        excludeAddresses: Set<String> = emptySet()
    ): String {
        val lastWorking = preferences.getLastWorkingEndpoint()
        val all = endpointsFlow.first()
        val eligible = all.filter { !it.isPremium || allowPremium || it.isCustom }

        // Keep the last verified working endpoint on top so a TCP-only scan never breaks a working Wi-Fi tunnel
        if (!lastWorking.isNullOrBlank() && lastWorking !in excludeAddresses &&
            eligible.any { it.address == lastWorking }
        ) {
            return lastWorking
        }
        // Strongly prefer standard WireGuard port 2408 (widest home router / ISP compatibility)
        val best2408 = eligible.firstOrNull { it.port == 2408 && it.latencyMs != null }
            ?: eligible.firstOrNull { it.port == 2408 }
        val fastest = best2408
            ?: eligible.firstOrNull { it.latencyMs != null }
            ?: eligible.firstOrNull()
        return fastest?.address ?: EndpointDefaults.DEFAULT_FALLBACK_ENDPOINT
    }

    /**
     * Builds an ordered failover list of distinct endpoints when a chosen endpoint stops passing traffic
     * after an endpoint scan or on a restrictive home Wi-Fi network.
     */
    suspend fun buildFallbackCandidates(
        excludeAddresses: Set<String>,
        allowPremium: Boolean,
        maxCandidates: Int = 6,
        // v1.0.19: the engage.cloudflareclient.com address resolved via
        // DNS for this connect session, if any. It goes first — on the
        // user's networks the hardcoded anycast IPs below never answered
        // while Usque connected via this hostname — but it is still
        // subject to the same excludeAddresses guard, so a DNS-resolved
        // endpoint that already failed in this session is never retried.
        // The hardcoded list is unchanged and remains the fallback when
        // DNS resolution failed (preferredEndpoint == null).
        preferredEndpoint: String? = null
    ): List<String> {
        val lastWorking = preferences.getLastWorkingEndpoint()
        val all = endpointsFlow.first()
        val eligible = all.filter { !it.isPremium || allowPremium || it.isCustom }

        val candidates = LinkedHashSet<String>()
        if (!lastWorking.isNullOrBlank() && lastWorking !in excludeAddresses) {
            candidates.add(lastWorking)
        }
        if (!preferredEndpoint.isNullOrBlank() && preferredEndpoint !in excludeAddresses) {
            candidates.add(preferredEndpoint)
        }
        // Cover distinct anycast subnets and UDP ports (2408, 4500, 500, 1701,
        // 443, 854) so restrictive Wi-Fi routers and mobile SIM carriers that
        // block the standard WireGuard port still have a port to connect on.
        listOf(
            "162.159.192.1:2408",
            "162.159.193.1:2408",
            "162.159.192.1:4500",
            "162.159.192.1:500",
            "162.159.192.1:443",
            "162.159.193.1:443",
            "188.114.96.1:2408",
            "188.114.96.1:4500",
            "162.159.195.1:2408",
            "162.159.195.1:500",
            "162.159.192.1:1701",
            "188.114.97.1:4500",
            "162.159.192.1:854",
            "162.159.193.5:890"
        ).forEach { addr ->
            if (addr !in excludeAddresses) candidates.add(addr)
        }
        eligible.forEach { ep ->
            if (ep.address !in excludeAddresses) candidates.add(ep.address)
        }
        return candidates.take(maxCandidates)
    }

    suspend fun loadInstalledLaunchableApps(): List<InstalledAppInfo> =
        withContext(Dispatchers.IO) {
            val pm = context.packageManager
            val launcherIntent = Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
            }
            val resolveInfos = pm.queryIntentActivities(launcherIntent, PackageManager.MATCH_ALL)
            val selfPackage = context.packageName
            resolveInfos
                .mapNotNull { info ->
                    val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
                    if (pkg == selfPackage) return@mapNotNull null
                    val appInfo = info.activityInfo?.applicationInfo
                    val isSystem = appInfo != null &&
                        (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0 &&
                        (appInfo.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0
                    val label = info.loadLabel(pm).toString().ifBlank { pkg }
                    InstalledAppInfo(
                        packageName = pkg,
                        label = label,
                        isSystemApp = isSystem
                    )
                }
                .distinctBy { it.packageName }
                .sortedWith(compareBy<InstalledAppInfo> { it.isSystemApp }.thenBy { it.label.lowercase() })
        }

    companion object {
        const val FREE_SCAN_COOLDOWN_MS = 30_000L
        const val REWARDED_UNLOCK_DURATION_MS = 3L * 60L * 60L * 1000L // 3 hours
    }
}
