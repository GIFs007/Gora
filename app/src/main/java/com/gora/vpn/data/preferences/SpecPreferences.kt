package com.gora.vpn.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.io.IOException
import com.gora.vpn.data.model.ConnectionScene
import com.gora.vpn.data.model.DirectDnsMode
import com.gora.vpn.data.model.EndpointSelectionMode
import com.gora.vpn.data.model.ExitRegionMode
import com.gora.vpn.data.model.TransportPreference
import com.gora.vpn.data.model.WarpAccountProfile
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.specDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "gora_spec_store"
)

data class SpecAppState(
    val onboardingCompleted: Boolean = false,
    val termsAccepted: Boolean = false,
    val hideFromRecents: Boolean = false,
    val autoCheckUpdates: Boolean = true,
    val disableAppQuic: Boolean = false,
    val directDnsMode: DirectDnsMode = DirectDnsMode.SYSTEM,
    val directDnsEndpoint: String = "https://cloudflare-dns.com/dns-query",
    val proxyListenHost: String = "127.0.0.1",
    val proxyAuthEnabled: Boolean = false,
    val proxyAuthUsername: String = "",
    val exitRegionCode: String = "AUTO",
    val exitRegionMode: ExitRegionMode = ExitRegionMode.SMART,
    val endpointMode: EndpointSelectionMode = EndpointSelectionMode.AUTO,
    val endpointSni: String = "speed.cloudflare.com",
    val transportPreference: TransportPreference = TransportPreference.AUTO,
    val enabledGeoCountries: Set<String> = emptySet(),
    val activeSceneId: String = "default_scene",
    val scenes: List<ConnectionScene> = listOf(defaultScene()),
    val activeProfileId: String = "",
    val profiles: List<WarpAccountProfile> = emptyList(),
    val perAppIncludeApps: Set<String> = emptySet(),
    val perAppExcludeApps: Set<String> = emptySet(),
    val adsRuleUpdatedAtMs: Long = 0L
) {
    val isNonLoopbackProxy: Boolean
        get() = proxyListenHost != "127.0.0.1" && proxyListenHost != "::1" && proxyListenHost != "localhost"

    companion object {
        fun defaultScene(): ConnectionScene = ConnectionScene(
            id = "default_scene",
            name = "Default (Auto)",
            endpointMode = EndpointSelectionMode.AUTO,
            transport = TransportPreference.AUTO,
            ipv4Only = true,
            isApplied = true
        )
    }
}

/**
 * Persistence store for MY-APP-SPEC.md v1.1 non-secret state (scenes, profile metadata,
 * onboarding, per-app independent lists, direct DNS, exit region, updates, recents).
 * Secrets ALWAYS reside exclusively in [com.gora.vpn.security.SecureSecretStore].
 */
class SpecPreferences(private val context: Context) {

    // Synchronous boot mirror prevents flashing "Welcome to Gora" while DataStore loads on relaunch.
    private val bootFlags by lazy {
        context.getSharedPreferences("gora_boot_flags", Context.MODE_PRIVATE)
    }

    fun isOnboardingCompletedSync(): Boolean =
        bootFlags.getBoolean("onboarding_done", false)

    fun syncOnboardingFlag(completed: Boolean) {
        if (bootFlags.getBoolean("onboarding_done", false) != completed) {
            bootFlags.edit().putBoolean("onboarding_done", completed).apply()
        }
    }

    private val moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
    private val sceneListAdapter = moshi.adapter<List<ConnectionScene>>(
        Types.newParameterizedType(List::class.java, ConnectionScene::class.java)
    )
    private val profileListAdapter = moshi.adapter<List<WarpAccountProfile>>(
        Types.newParameterizedType(List::class.java, WarpAccountProfile::class.java)
    )

    private object Keys {
        val ONBOARDING_DONE = booleanPreferencesKey("onboarding_done")
        val TERMS_ACCEPTED = booleanPreferencesKey("terms_accepted")
        val HIDE_RECENTS = booleanPreferencesKey("hide_from_recents")
        val AUTO_CHECK_UPDATES = booleanPreferencesKey("auto_check_updates")
        val DISABLE_APP_QUIC = booleanPreferencesKey("disable_app_quic")
        val DIRECT_DNS_MODE = stringPreferencesKey("direct_dns_mode")
        val DIRECT_DNS_ENDPOINT = stringPreferencesKey("direct_dns_endpoint")
        val PROXY_LISTEN_HOST = stringPreferencesKey("proxy_listen_host")
        val PROXY_AUTH_ENABLED = booleanPreferencesKey("proxy_auth_enabled")
        val PROXY_AUTH_USER = stringPreferencesKey("proxy_auth_user")
        val EXIT_REGION_CODE = stringPreferencesKey("exit_region_code")
        val EXIT_REGION_MODE = stringPreferencesKey("exit_region_mode")
        val ENDPOINT_MODE = stringPreferencesKey("endpoint_mode")
        val ENDPOINT_SNI = stringPreferencesKey("endpoint_sni")
        val TRANSPORT_PREF = stringPreferencesKey("transport_pref")
        val GEO_COUNTRIES = stringSetPreferencesKey("geo_countries")
        val ACTIVE_SCENE_ID = stringPreferencesKey("active_scene_id")
        val SCENES_JSON = stringPreferencesKey("scenes_json")
        val ACTIVE_PROFILE_ID = stringPreferencesKey("active_profile_id")
        val PROFILES_JSON = stringPreferencesKey("profiles_json")
        val PER_APP_INCLUDE = stringSetPreferencesKey("per_app_include")
        val PER_APP_EXCLUDE = stringSetPreferencesKey("per_app_exclude")
        val ADS_UPDATED_AT = longPreferencesKey("ads_updated_at")
    }

    val stateFlow: Flow<SpecAppState> = context.specDataStore.data
        .catch { err ->
            if (err is IOException) emit(emptyPreferences()) else throw err
        }
        .map { p ->
        val scenes = p[Keys.SCENES_JSON]?.let {
            runCatching { sceneListAdapter.fromJson(it) }.getOrNull()
        }?.takeIf { it.isNotEmpty() } ?: listOf(SpecAppState.defaultScene())

        val profiles = p[Keys.PROFILES_JSON]?.let {
            runCatching { profileListAdapter.fromJson(it) }.getOrNull()
        } ?: emptyList()

        SpecAppState(
            onboardingCompleted = p[Keys.ONBOARDING_DONE] ?: false,
            termsAccepted = p[Keys.TERMS_ACCEPTED] ?: false,
            hideFromRecents = p[Keys.HIDE_RECENTS] ?: false,
            autoCheckUpdates = p[Keys.AUTO_CHECK_UPDATES] ?: true,
            disableAppQuic = p[Keys.DISABLE_APP_QUIC] ?: false,
            directDnsMode = DirectDnsMode.fromId(p[Keys.DIRECT_DNS_MODE]),
            directDnsEndpoint = p[Keys.DIRECT_DNS_ENDPOINT] ?: "https://cloudflare-dns.com/dns-query",
            proxyListenHost = p[Keys.PROXY_LISTEN_HOST] ?: "127.0.0.1",
            proxyAuthEnabled = p[Keys.PROXY_AUTH_ENABLED] ?: false,
            proxyAuthUsername = p[Keys.PROXY_AUTH_USER].orEmpty(),
            exitRegionCode = p[Keys.EXIT_REGION_CODE] ?: "AUTO",
            exitRegionMode = ExitRegionMode.fromId(p[Keys.EXIT_REGION_MODE]),
            endpointMode = EndpointSelectionMode.fromId(p[Keys.ENDPOINT_MODE]),
            endpointSni = p[Keys.ENDPOINT_SNI] ?: "speed.cloudflare.com",
            transportPreference = TransportPreference.fromId(p[Keys.TRANSPORT_PREF]),
            enabledGeoCountries = p[Keys.GEO_COUNTRIES] ?: emptySet(),
            activeSceneId = p[Keys.ACTIVE_SCENE_ID] ?: scenes.first().id,
            scenes = scenes,
            activeProfileId = p[Keys.ACTIVE_PROFILE_ID].orEmpty(),
            profiles = profiles,
            perAppIncludeApps = p[Keys.PER_APP_INCLUDE] ?: emptySet(),
            perAppExcludeApps = p[Keys.PER_APP_EXCLUDE] ?: emptySet(),
            adsRuleUpdatedAtMs = p[Keys.ADS_UPDATED_AT] ?: 0L
        )
    }

    suspend fun getState(): SpecAppState = stateFlow.first()

    suspend fun completeOnboarding() {
        bootFlags.edit().putBoolean("onboarding_done", true).apply()
        context.specDataStore.edit {
            it[Keys.TERMS_ACCEPTED] = true
            it[Keys.ONBOARDING_DONE] = true
        }
    }

    suspend fun setHideFromRecents(hide: Boolean) {
        context.specDataStore.edit { it[Keys.HIDE_RECENTS] = hide }
    }

    suspend fun setAutoCheckUpdates(enabled: Boolean) {
        context.specDataStore.edit { it[Keys.AUTO_CHECK_UPDATES] = enabled }
    }

    suspend fun setDisableAppQuic(disabled: Boolean) {
        context.specDataStore.edit { it[Keys.DISABLE_APP_QUIC] = disabled }
    }

    suspend fun setDirectDns(mode: DirectDnsMode, endpoint: String) {
        context.specDataStore.edit {
            it[Keys.DIRECT_DNS_MODE] = mode.id
            it[Keys.DIRECT_DNS_ENDPOINT] = endpoint.trim()
        }
    }

    suspend fun setProxyListenHost(host: String) {
        context.specDataStore.edit { it[Keys.PROXY_LISTEN_HOST] = host.trim() }
    }

    suspend fun setProxyAuthMetadata(enabled: Boolean, username: String) {
        context.specDataStore.edit {
            it[Keys.PROXY_AUTH_ENABLED] = enabled
            it[Keys.PROXY_AUTH_USER] = username.trim()
        }
    }

    suspend fun setExitRegion(code: String, mode: ExitRegionMode) {
        context.specDataStore.edit {
            it[Keys.EXIT_REGION_CODE] = code.uppercase()
            it[Keys.EXIT_REGION_MODE] = mode.id
        }
    }

    suspend fun setEndpointOptions(mode: EndpointSelectionMode, sni: String) {
        context.specDataStore.edit {
            it[Keys.ENDPOINT_MODE] = mode.id
            it[Keys.ENDPOINT_SNI] = sni.trim().ifBlank { "speed.cloudflare.com" }
        }
    }

    suspend fun setTransportPreference(pref: TransportPreference) {
        context.specDataStore.edit { it[Keys.TRANSPORT_PREF] = pref.id }
    }

    suspend fun setGeoCountries(codes: Set<String>) {
        context.specDataStore.edit { it[Keys.GEO_COUNTRIES] = codes }
    }

    suspend fun saveScenes(scenes: List<ConnectionScene>, activeId: String? = null) {
        context.specDataStore.edit {
            it[Keys.SCENES_JSON] = sceneListAdapter.toJson(scenes)
            if (activeId != null) it[Keys.ACTIVE_SCENE_ID] = activeId
        }
    }

    suspend fun saveProfiles(profiles: List<WarpAccountProfile>, activeId: String? = null) {
        context.specDataStore.edit {
            it[Keys.PROFILES_JSON] = profileListAdapter.toJson(profiles)
            if (activeId != null) it[Keys.ACTIVE_PROFILE_ID] = activeId
        }
    }

    suspend fun setPerAppInclude(apps: Set<String>) {
        context.specDataStore.edit { it[Keys.PER_APP_INCLUDE] = apps }
    }

    suspend fun setPerAppExclude(apps: Set<String>) {
        context.specDataStore.edit { it[Keys.PER_APP_EXCLUDE] = apps }
    }

    suspend fun setAdsRuleUpdatedNow() {
        context.specDataStore.edit { it[Keys.ADS_UPDATED_AT] = System.currentTimeMillis() }
    }

    suspend fun clearAll() {
        bootFlags.edit().putBoolean("onboarding_done", false).apply()
        context.specDataStore.edit { it.clear() }
    }
}
