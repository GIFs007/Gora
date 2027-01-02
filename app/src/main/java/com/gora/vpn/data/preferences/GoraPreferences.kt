package com.gora.vpn.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.io.IOException
import com.gora.vpn.data.model.AccentColor
import com.gora.vpn.data.model.AppLanguage
import com.gora.vpn.data.model.AppSettings
import com.gora.vpn.data.model.AppThemeMode
import com.gora.vpn.data.model.ChainProxyConfig
import com.gora.vpn.data.model.DnsMode
import com.gora.vpn.data.model.DnsTransport
import com.gora.vpn.data.model.EndpointEntry
import com.gora.vpn.data.model.RoutingRule
import com.gora.vpn.data.model.SplitTunnelMode
import com.gora.vpn.data.model.TunnelEngine
import com.gora.vpn.data.model.TunStack
import com.gora.vpn.data.model.WarpAccount
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.goraDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "gora_vpn_store"
)

class GoraPreferences(private val context: Context) {

    private val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    private val endpointListAdapter = moshi.adapter<List<EndpointEntry>>(
        Types.newParameterizedType(List::class.java, EndpointEntry::class.java)
    )
    private val ruleListAdapter = moshi.adapter<List<RoutingRule>>(
        Types.newParameterizedType(List::class.java, RoutingRule::class.java)
    )
    private val chainAdapter = moshi.adapter(ChainProxyConfig::class.java)
    private val accountAdapter = moshi.adapter(WarpAccount::class.java)

    private object Keys {
        val WARP_ACCOUNT_JSON = stringPreferencesKey("warp_account_json")
        val CACHED_ENDPOINTS_JSON = stringPreferencesKey("cached_endpoints_json")
        val CUSTOM_ENDPOINTS_JSON = stringPreferencesKey("custom_endpoints_json")
        val ROUTING_RULES_JSON = stringPreferencesKey("routing_rules_json")
        val CHAIN_PROXY_JSON = stringPreferencesKey("chain_proxy_json")
        val DNS_MODE = stringPreferencesKey("dns_mode")
        val DNS_TRANSPORT = stringPreferencesKey("dns_transport")
        val AD_BLOCK = booleanPreferencesKey("ad_block_enabled")
        val TUNNEL_ENGINE = stringPreferencesKey("tunnel_engine")
        val TUN_ENABLED = booleanPreferencesKey("tun_enabled")
        val TUN_STACK = stringPreferencesKey("tun_stack")
        val SOCKS_ENABLED = booleanPreferencesKey("socks_proxy_enabled")
        val SOCKS_PORT = intPreferencesKey("socks_proxy_port")
        val HTTP_ENABLED = booleanPreferencesKey("http_proxy_enabled")
        val HTTP_PORT = intPreferencesKey("http_proxy_port")
        val KILL_SWITCH = booleanPreferencesKey("kill_switch")
        val SPLIT_MODE = stringPreferencesKey("split_mode")
        val SPLIT_APPS = stringSetPreferencesKey("split_apps")
        val IPV6_ENABLED = booleanPreferencesKey("ipv6_enabled")
        val MTU = intPreferencesKey("mtu")
        val AUTO_BOOT = booleanPreferencesKey("auto_connect_boot")
        val AUTO_UNTRUSTED_WIFI = booleanPreferencesKey("auto_connect_untrusted_wifi")
        val TRUSTED_WIFI_IDS = stringSetPreferencesKey("trusted_wifi_ids")
        val SELECTED_ENDPOINT = stringPreferencesKey("selected_endpoint")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val ACCENT_COLOR = stringPreferencesKey("accent_color")
        val LANGUAGE_TAG = stringPreferencesKey("language_tag")
        val PREMIUM_UNLOCK_UNTIL = longPreferencesKey("premium_unlock_until")
        val PRO_ACTIVE = booleanPreferencesKey("pro_active")
        val LAST_SCAN_TIME = longPreferencesKey("last_scan_time")
        val SCAN_COOLDOWN_UNTIL = longPreferencesKey("scan_cooldown_until")
        val REMOTE_CONFIG_SYNCED = booleanPreferencesKey("remote_config_synced")
        val LAST_WORKING_ENDPOINT = stringPreferencesKey("last_working_endpoint")
        // Connect session (v1.0.17): endpoints that already failed to carry
        // traffic in this connect session, when the session started, and
        // whether MASQUE auto-failover was already tried. Persisted so a
        // START_STICKY service restart after the process was killed cannot
        // reset the failover cap and loop forever; cleared on an explicit
        // user Connect tap, on success, and on disconnect.
        val FAILED_ENDPOINTS_SESSION = stringSetPreferencesKey("failed_endpoints_session")
        val CONNECT_STARTED_AT_MS = longPreferencesKey("connect_started_at_ms")
        val MASQUE_AUTO_FAILOVER_TRIED = booleanPreferencesKey("masque_auto_failover_tried")
        // MASQUE identity (step 3): AES-256-GCM ciphertext (Base64) of the
        // enrolled P-256 private key + endpoint pin. The plaintext is never
        // stored; the encryption key lives in the Android Keystore.
        val MASQUE_IDENTITY_ENCRYPTED = stringPreferencesKey("masque_identity_encrypted")
    }

    private val safeData: Flow<Preferences> = context.goraDataStore.data.catch { err ->
        if (err is IOException) emit(emptyPreferences()) else throw err
    }

    val settingsFlow: Flow<AppSettings> = safeData.map { prefs ->
        val rules = prefs[Keys.ROUTING_RULES_JSON]?.let {
            runCatching { ruleListAdapter.fromJson(it) }.getOrNull()
        } ?: AppSettings.DEFAULT_ROUTING_RULES

        val chain = prefs[Keys.CHAIN_PROXY_JSON]?.let {
            runCatching { chainAdapter.fromJson(it) }.getOrNull()
        } ?: ChainProxyConfig()

        AppSettings(
            dnsMode = DnsMode.fromId(prefs[Keys.DNS_MODE]),
            dnsTransport = DnsTransport.fromId(prefs[Keys.DNS_TRANSPORT]),
            adBlockEnabled = prefs[Keys.AD_BLOCK] ?: true,
            tunEnabled = prefs[Keys.TUN_ENABLED] ?: true,
            tunnelEngine = TunnelEngine.fromId(prefs[Keys.TUNNEL_ENGINE]),
            tunStack = TunStack.fromId(prefs[Keys.TUN_STACK]),
            socksProxyEnabled = prefs[Keys.SOCKS_ENABLED] ?: true,
            socksProxyPort = (prefs[Keys.SOCKS_PORT] ?: 10808).coerceIn(1024, 65535),
            httpProxyEnabled = prefs[Keys.HTTP_ENABLED] ?: true,
            httpProxyPort = (prefs[Keys.HTTP_PORT] ?: 10809).coerceIn(1024, 65535),
            killSwitchEnabled = prefs[Keys.KILL_SWITCH] ?: false,
            splitTunnelMode = SplitTunnelMode.fromId(prefs[Keys.SPLIT_MODE]),
            splitTunnelApps = prefs[Keys.SPLIT_APPS] ?: emptySet(),
            ipv6Enabled = prefs[Keys.IPV6_ENABLED] ?: false,
            mtu = (prefs[Keys.MTU] ?: 1280).coerceIn(1200, 1420),
            autoConnectOnBoot = prefs[Keys.AUTO_BOOT] ?: false,
            autoConnectUntrustedWifi = prefs[Keys.AUTO_UNTRUSTED_WIFI] ?: false,
            selectedEndpoint = prefs[Keys.SELECTED_ENDPOINT] ?: AppSettings.AUTO_ENDPOINT,
            themeMode = AppThemeMode.fromId(prefs[Keys.THEME_MODE]),
            accentColor = AccentColor.fromId(prefs[Keys.ACCENT_COLOR]),
            language = AppLanguage.fromTag(prefs[Keys.LANGUAGE_TAG]),
            premiumUnlockUntilMs = prefs[Keys.PREMIUM_UNLOCK_UNTIL] ?: 0L,
            isProActive = prefs[Keys.PRO_ACTIVE] ?: false,
            lastScanTimeMs = prefs[Keys.LAST_SCAN_TIME] ?: 0L,
            scanCooldownUntilMs = prefs[Keys.SCAN_COOLDOWN_UNTIL] ?: 0L,
            remoteConfigSynced = prefs[Keys.REMOTE_CONFIG_SYNCED] ?: false,
            routingRules = rules,
            chainProxy = chain
        )
    }

    val warpAccountFlow: Flow<WarpAccount?> = safeData.map { prefs ->
        val json = prefs[Keys.WARP_ACCOUNT_JSON] ?: return@map null
        runCatching { accountAdapter.fromJson(json) }.getOrNull()
    }

    val cachedEndpointsFlow: Flow<List<EndpointEntry>> = safeData.map { prefs ->
        val json = prefs[Keys.CACHED_ENDPOINTS_JSON] ?: return@map emptyList()
        runCatching { endpointListAdapter.fromJson(json).orEmpty() }.getOrDefault(emptyList())
    }

    val customEndpointsFlow: Flow<List<EndpointEntry>> = safeData.map { prefs ->
        val json = prefs[Keys.CUSTOM_ENDPOINTS_JSON] ?: return@map emptyList()
        runCatching { endpointListAdapter.fromJson(json).orEmpty() }.getOrDefault(emptyList())
    }

    suspend fun getSettings(): AppSettings = settingsFlow.first()
    suspend fun getWarpAccount(): WarpAccount? = warpAccountFlow.first()

    suspend fun getMasqueIdentityEncrypted(): String? =
        safeData.first()[Keys.MASQUE_IDENTITY_ENCRYPTED]

    suspend fun saveMasqueIdentityEncrypted(encrypted: String?) {
        context.goraDataStore.edit {
            if (encrypted.isNullOrBlank()) it.remove(Keys.MASQUE_IDENTITY_ENCRYPTED)
            else it[Keys.MASQUE_IDENTITY_ENCRYPTED] = encrypted
        }
    }

    suspend fun clearMasqueIdentity() {
        context.goraDataStore.edit { it.remove(Keys.MASQUE_IDENTITY_ENCRYPTED) }
    }

    suspend fun saveWarpAccount(account: WarpAccount) {
        context.goraDataStore.edit { it[Keys.WARP_ACCOUNT_JSON] = accountAdapter.toJson(account) }
    }

    suspend fun clearWarpAccount() {
        context.goraDataStore.edit { it.remove(Keys.WARP_ACCOUNT_JSON) }
    }

    suspend fun saveCachedEndpoints(endpoints: List<EndpointEntry>) {
        context.goraDataStore.edit { it[Keys.CACHED_ENDPOINTS_JSON] = endpointListAdapter.toJson(endpoints) }
    }

    suspend fun saveCustomEndpoints(endpoints: List<EndpointEntry>) {
        context.goraDataStore.edit { it[Keys.CUSTOM_ENDPOINTS_JSON] = endpointListAdapter.toJson(endpoints) }
    }

    suspend fun saveRoutingRules(rules: List<RoutingRule>) {
        context.goraDataStore.edit { it[Keys.ROUTING_RULES_JSON] = ruleListAdapter.toJson(rules) }
    }

    suspend fun saveChainProxy(config: ChainProxyConfig) {
        context.goraDataStore.edit { it[Keys.CHAIN_PROXY_JSON] = chainAdapter.toJson(config) }
    }

    suspend fun setDnsMode(mode: DnsMode) {
        context.goraDataStore.edit { it[Keys.DNS_MODE] = mode.id }
    }

    suspend fun setDnsTransport(transport: DnsTransport) {
        context.goraDataStore.edit { it[Keys.DNS_TRANSPORT] = transport.id }
    }

    suspend fun setAdBlockEnabled(enabled: Boolean) {
        context.goraDataStore.edit { it[Keys.AD_BLOCK] = enabled }
    }

    suspend fun setTunnelEngine(engine: TunnelEngine) {
        context.goraDataStore.edit { it[Keys.TUNNEL_ENGINE] = engine.id }
    }

    suspend fun setTunEnabled(enabled: Boolean) {
        context.goraDataStore.edit { it[Keys.TUN_ENABLED] = enabled }
    }

    suspend fun setTunStack(stack: TunStack) {
        context.goraDataStore.edit { it[Keys.TUN_STACK] = stack.id }
    }

    suspend fun setSocksProxy(enabled: Boolean, port: Int? = null) {
        context.goraDataStore.edit {
            it[Keys.SOCKS_ENABLED] = enabled
            if (port != null) it[Keys.SOCKS_PORT] = port.coerceIn(1024, 65535)
        }
    }

    suspend fun setHttpProxy(enabled: Boolean, port: Int? = null) {
        context.goraDataStore.edit {
            it[Keys.HTTP_ENABLED] = enabled
            if (port != null) it[Keys.HTTP_PORT] = port.coerceIn(1024, 65535)
        }
    }

    suspend fun setKillSwitch(enabled: Boolean) {
        context.goraDataStore.edit { it[Keys.KILL_SWITCH] = enabled }
    }

    suspend fun setSplitTunnel(mode: SplitTunnelMode, apps: Set<String>) {
        context.goraDataStore.edit {
            it[Keys.SPLIT_MODE] = mode.id
            it[Keys.SPLIT_APPS] = apps
        }
    }

    suspend fun setIpv6Enabled(enabled: Boolean) {
        context.goraDataStore.edit { it[Keys.IPV6_ENABLED] = enabled }
    }

    suspend fun setMtu(mtu: Int) {
        context.goraDataStore.edit { it[Keys.MTU] = mtu.coerceIn(1200, 1420) }
    }

    suspend fun setAutoConnectOnBoot(enabled: Boolean) {
        context.goraDataStore.edit { it[Keys.AUTO_BOOT] = enabled }
    }

    suspend fun setAutoConnectUntrustedWifi(enabled: Boolean) {
        context.goraDataStore.edit { it[Keys.AUTO_UNTRUSTED_WIFI] = enabled }
    }

    suspend fun setSelectedEndpoint(address: String) {
        context.goraDataStore.edit { it[Keys.SELECTED_ENDPOINT] = address }
    }

    suspend fun setThemeMode(mode: AppThemeMode) {
        context.goraDataStore.edit { it[Keys.THEME_MODE] = mode.id }
    }

    suspend fun setAccentColor(accent: AccentColor) {
        context.goraDataStore.edit { it[Keys.ACCENT_COLOR] = accent.id }
    }

    suspend fun setLanguage(language: AppLanguage) {
        context.goraDataStore.edit { it[Keys.LANGUAGE_TAG] = language.tag }
    }

    suspend fun unlockPremiumPoolFor(durationMs: Long) {
        val until = System.currentTimeMillis() + durationMs
        context.goraDataStore.edit { it[Keys.PREMIUM_UNLOCK_UNTIL] = until }
    }

    suspend fun setProActive(active: Boolean) {
        context.goraDataStore.edit { it[Keys.PRO_ACTIVE] = active }
    }

    suspend fun recordScanCompleted(cooldownMs: Long) {
        val now = System.currentTimeMillis()
        context.goraDataStore.edit {
            it[Keys.LAST_SCAN_TIME] = now
            it[Keys.SCAN_COOLDOWN_UNTIL] = now + cooldownMs
        }
    }

    suspend fun setRemoteConfigSynced(synced: Boolean) {
        context.goraDataStore.edit { it[Keys.REMOTE_CONFIG_SYNCED] = synced }
    }

    suspend fun getFailedEndpointsSession(): Set<String> =
        safeData.first()[Keys.FAILED_ENDPOINTS_SESSION] ?: emptySet()

    suspend fun getConnectStartedAtMs(): Long =
        safeData.first()[Keys.CONNECT_STARTED_AT_MS] ?: 0L

    suspend fun wasMasqueAutoFailoverTried(): Boolean =
        safeData.first()[Keys.MASQUE_AUTO_FAILOVER_TRIED] ?: false

    /** Persists the current connect session's failover state (v1.0.17). */
    suspend fun saveConnectSession(
        failedEndpoints: Set<String>,
        startedAtMs: Long,
        masqueAutoFailoverTried: Boolean
    ) {
        context.goraDataStore.edit {
            it[Keys.FAILED_ENDPOINTS_SESSION] = failedEndpoints
            it[Keys.CONNECT_STARTED_AT_MS] = startedAtMs
            it[Keys.MASQUE_AUTO_FAILOVER_TRIED] = masqueAutoFailoverTried
        }
    }

    /** Clears the persisted connect session — explicit user Connect, success, or disconnect. */
    suspend fun clearConnectSession() {
        context.goraDataStore.edit {
            it.remove(Keys.FAILED_ENDPOINTS_SESSION)
            it.remove(Keys.CONNECT_STARTED_AT_MS)
            it.remove(Keys.MASQUE_AUTO_FAILOVER_TRIED)
        }
    }

    suspend fun getLastWorkingEndpoint(): String? =
        safeData.first()[Keys.LAST_WORKING_ENDPOINT]?.takeIf { it.isNotBlank() }

    suspend fun setLastWorkingEndpoint(address: String) {
        if (address.isBlank()) return
        context.goraDataStore.edit { it[Keys.LAST_WORKING_ENDPOINT] = address.trim() }
    }

    suspend fun isWifiTrusted(networkKey: String): Boolean {
        val trusted = safeData.first()[Keys.TRUSTED_WIFI_IDS] ?: emptySet()
        return networkKey in trusted
    }

    suspend fun clearAll() {
        context.goraDataStore.edit { it.clear() }
    }
}
