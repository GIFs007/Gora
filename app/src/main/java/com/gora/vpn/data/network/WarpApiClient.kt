package com.gora.vpn.data.network

import com.gora.vpn.data.model.EndpointEntry
import com.gora.vpn.data.model.RemoteConfig
import com.gora.vpn.data.model.TraceInfo
import com.gora.vpn.data.model.WarpAccount
import com.wireguard.crypto.KeyPair
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.Proxy
import java.text.SimpleDateFormat
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

/**
 * Direct client for Cloudflare WARP registration & account API (wgcf-compatible),
 * plus real exit-IP trace verification and static JSON remote config fetch.
 *
 * Zero-logs guarantee: never logs WireGuard keys, tokens, license keys, or user IPs.
 */
class WarpApiClient {

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .writeTimeout(8, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    /**
     * Client used only for WARP registration. It is deliberately stricter than
     * [httpClient]: a hard call timeout so a stalled connection can never hang
     * the UI on "Registering..." forever, no silent OkHttp retries (the caller
     * retries with backoff instead), and NO_PROXY so the request always uses
     * the physical network directly — never a system/local proxy and never a
     * VPN tunnel that does not exist yet.
     */
    private val registrationClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .writeTimeout(8, TimeUnit.SECONDS)
        .callTimeout(REGISTRATION_CALL_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        .retryOnConnectionFailure(false)
        .proxy(Proxy.NO_PROXY)
        .build()

    /**
     * Generates a WireGuard Curve25519 keypair on-device and registers a new
     * anonymous Cloudflare WARP device profile.
     */
    suspend fun registerDevice(): Result<WarpAccount> = withContext(Dispatchers.IO) {
        runCatching {
            val keyPair = KeyPair()
            val privateKey = keyPair.privateKey.toBase64()
            val publicKey = keyPair.publicKey.toBase64()

            val bodyJson = JSONObject().apply {
                put("key", publicKey)
                put("install_id", java.util.UUID.randomUUID().toString())
                put("fcm_token", "")
                put("tos", currentIsoTimestamp())
                put("model", "Android")
                put("type", "Android")
                put("locale", Locale.getDefault().toLanguageTag().replace('-', '_'))
            }

            val bodyText = bodyJson.toString()
            // Bounded retries: each HTTP call has a hard 15s call timeout, so
            // the whole registration can take at most ~3 attempts x 2 URLs x
            // 15s, and GoraVpnService caps it further at 60s total. Before
            // this fix the call had no call timeout and OkHttp silently
            // retried, so the UI could sit on "Registering..." forever.
            var lastError: Throwable? = null
            repeat(REGISTRATION_MAX_ATTEMPTS) { attempt ->
                for (baseUrl in REGISTRATION_URLS) {
                    try {
                        val request = Request.Builder()
                            .url("$baseUrl/reg")
                            .header("User-Agent", USER_AGENT)
                            .header("CF-Client-Version", CF_CLIENT_VERSION)
                            .header("Accept", "application/json")
                            .post(bodyText.toRequestBody(jsonMediaType))
                            .build()

                        val raw = executeCancellable(registrationClient, request)
                        return@runCatching parseRegistrationResponse(raw, privateKey, publicKey)
                    } catch (t: Throwable) {
                        lastError = t
                    }
                }
                if (attempt < REGISTRATION_MAX_ATTEMPTS - 1) {
                    delay(REGISTRATION_RETRY_DELAY_MS * (attempt + 1))
                }
            }
            throw (lastError ?: IllegalStateException("WARP registration failed"))
        }
    }

    /**
     * Executes an OkHttp call so coroutine cancellation actually aborts the
     * in-flight HTTP request. A blocking `execute()` inside
     * `withContext(Dispatchers.IO)` ignores cancellation, which is how a tap
     * on Disconnect during a hung registration used to leave the call (and
     * the "Registering..." state) running anyway.
     */
    private suspend fun executeCancellable(client: OkHttpClient, request: Request): String =
        suspendCancellableCoroutine { cont ->
            val call = client.newCall(request)
            cont.invokeOnCancellation { runCatching { call.cancel() } }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isActive) cont.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    response.use {
                        val raw = it.body?.string().orEmpty()
                        if (!it.isSuccessful) {
                            if (cont.isActive) {
                                cont.resumeWithException(
                                    IllegalStateException(
                                        "WARP registration HTTP ${it.code}: ${raw.take(120)}"
                                    )
                                )
                            }
                        } else if (cont.isActive) {
                            cont.resume(raw)
                        }
                    }
                }
            })
        }

    /**
     * Applies a WARP+ license key to an already registered device account.
     */
    suspend fun applyWarpPlusLicense(
        account: WarpAccount,
        licenseKey: String
    ): Result<WarpAccount> = withContext(Dispatchers.IO) {
        runCatching {
            val sanitizedKey = licenseKey.trim()
            require(sanitizedKey.length in 10..64) { "Invalid license key format" }

            val bodyJson = JSONObject().apply {
                put("license", sanitizedKey)
            }

            val request = Request.Builder()
                .url("$BASE_URL/reg/${account.deviceId}/account")
                .header("Authorization", "Bearer ${account.token}")
                .header("User-Agent", USER_AGENT)
                .header("CF-Client-Version", CF_CLIENT_VERSION)
                .header("Accept", "application/json")
                .put(bodyJson.toString().toRequestBody(jsonMediaType))
                .build()

            httpClient.newCall(request).execute().use { response ->
                val raw = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw IllegalStateException("License update HTTP ${response.code}")
                }
                val json = JSONObject(raw)
                val newType = json.optString("account_type", "unlimited")
                account.copy(
                    accountType = newType,
                    licenseKey = sanitizedKey
                )
            }
        }
    }

    /**
     * Refreshes the WARP account type (free vs plus/unlimited) from the client API.
     */
    suspend fun refreshAccountStatus(account: WarpAccount): Result<WarpAccount> =
        withContext(Dispatchers.IO) {
            runCatching {
                val request = Request.Builder()
                    .url("$BASE_URL/reg/${account.deviceId}/account")
                    .header("Authorization", "Bearer ${account.token}")
                    .header("User-Agent", USER_AGENT)
                    .header("CF-Client-Version", CF_CLIENT_VERSION)
                    .header("Accept", "application/json")
                    .get()
                    .build()

                httpClient.newCall(request).execute().use { response ->
                    val raw = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        throw IllegalStateException("Account refresh HTTP ${response.code}")
                    }
                    val json = JSONObject(raw)
                    val accountType = json.optString("account_type", account.accountType)
                    val license = json.optString("license", "").ifBlank { account.licenseKey }
                    account.copy(accountType = accountType, licenseKey = license)
                }
            }
        }

    /**
     * Reads the real exit IP, country code, Cloudflare PoP colo, and WARP state
     * directly from Cloudflare's trace endpoint.
     */
    suspend fun fetchTrace(): Result<TraceInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val request = Request.Builder()
                .url(TRACE_URL)
                .header("Cache-Control", "no-cache")
                .get()
                .build()

            httpClient.newCall(request).execute().use { response ->
                val raw = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw IllegalStateException("Trace HTTP ${response.code}")
                }
                parseTrace(raw)
            }
        }
    }

    /**
     * Fetches the optional static JSON endpoint catalog from Cloudflare Pages / GitHub Pages.
     * Falls back cleanly if unreachable or not yet deployed.
     */
    suspend fun fetchRemoteConfig(
        url: String = EndpointDefaults.DEFAULT_REMOTE_CONFIG_URL
    ): Result<RemoteConfig> = withContext(Dispatchers.IO) {
        runCatching {
            val request = Request.Builder()
                .url(url)
                .header("Cache-Control", "no-cache")
                .get()
                .build()

            httpClient.newCall(request).execute().use { response ->
                val raw = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw IllegalStateException("Config HTTP ${response.code}")
                }
                parseRemoteConfig(raw)
            }
        }
    }

    private fun parseRegistrationResponse(
        raw: String,
        privateKey: String,
        publicKey: String
    ): WarpAccount {
        val root = JSONObject(raw)
        val deviceId = root.optString("id").takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("WARP registration response has no device id")
        val token = root.optString("token").takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("WARP registration response has no token")
        val accountObj = root.optJSONObject("account")
        val accountType = accountObj?.optString("account_type", "free") ?: "free"
        val license = accountObj?.optString("license", "")?.takeIf { it.isNotBlank() }

        val config = root.optJSONObject("config")
            ?: throw IllegalStateException("WARP registration response has no config")
        val clientId = config.optString("client_id", "").takeIf { it.isNotBlank() }

        val peers: JSONArray = config.optJSONArray("peers")
            ?: throw IllegalStateException("WARP registration response has no peers")
        if (peers.length() == 0) {
            throw IllegalStateException("WARP registration response has no peers")
        }
        val peer = peers.getJSONObject(0)
        val peerPublicKey = peer.optString(
            "public_key",
            EndpointDefaults.DEFAULT_PEER_PUBLIC_KEY
        )
        val endpointObj = peer.optJSONObject("endpoint")
        val defaultEndpoint = endpointObj?.optString("host")
            ?.takeIf { it.isNotBlank() }
            ?: endpointObj?.optString("v4")?.takeIf { it.isNotBlank() }
            ?: EndpointDefaults.DEFAULT_FALLBACK_ENDPOINT

        val iface = config.optJSONObject("interface")
            ?: throw IllegalStateException("WARP registration response has no interface")
        val addresses = iface.optJSONObject("addresses")
            ?: throw IllegalStateException("WARP registration response has no addresses")
        val ipv4Raw = addresses.optString("v4", "172.16.0.2")
        val ipv6Raw = addresses.optString("v6", "2606:4700:110:8a36:df92:102a:9602:fa18")

        val ipv4 = if (ipv4Raw.contains('/')) ipv4Raw else "$ipv4Raw/32"
        val ipv6 = if (ipv6Raw.contains('/')) ipv6Raw else "$ipv6Raw/128"

        return WarpAccount(
            deviceId = deviceId,
            token = token,
            privateKey = privateKey,
            publicKey = publicKey,
            peerPublicKey = peerPublicKey,
            defaultEndpoint = defaultEndpoint,
            ipv4 = ipv4,
            ipv6 = ipv6,
            accountType = accountType,
            licenseKey = license,
            clientIdBase64 = clientId
        )
    }

    private fun parseTrace(raw: String): TraceInfo {
        val map = raw.lineSequence()
            .mapNotNull { line ->
                val idx = line.indexOf('=')
                if (idx <= 0) null
                else line.substring(0, idx).trim() to line.substring(idx + 1).trim()
            }
            .toMap()

        return TraceInfo(
            ip = map["ip"].orEmpty(),
            countryCode = map["loc"].orEmpty().uppercase(Locale.US),
            colo = map["colo"].orEmpty().uppercase(Locale.US),
            warpStatus = map["warp"].orEmpty().lowercase(Locale.US).ifBlank { "off" },
            fetchedAtMs = System.currentTimeMillis()
        )
    }

    private fun parseRemoteConfig(raw: String): RemoteConfig {
        val root = JSONObject(raw)
        val version = root.optInt("version", 1)
        val mtu = root.optInt("recommendedMtu", 1280).coerceIn(1200, 1420)
        val notice = root.optString("notice", "").takeIf { it.isNotBlank() }
        val array = root.optJSONArray("endpoints") ?: JSONArray()
        val endpoints = buildList {
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i) ?: continue
                val host = obj.optString("host").trim()
                val port = obj.optInt("port", 0)
                if (host.isEmpty() || port !in 1..65535) continue
                add(
                    EndpointEntry(
                        host = host,
                        port = port,
                        label = obj.optString("label", "Edge ${i + 1}"),
                        cluster = obj.optString("cluster", "Cloudflare"),
                        isPremium = obj.optBoolean("isPremium", false),
                        isCustom = false
                    )
                )
            }
        }
        return RemoteConfig(
            version = version,
            recommendedMtu = mtu,
            notice = notice,
            endpoints = endpoints
        )
    }

    private fun currentIsoTimestamp(): String {
        val format = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
        format.timeZone = TimeZone.getTimeZone("UTC")
        return format.format(Date())
    }

    companion object {
        private const val BASE_URL = "https://api.cloudflareclient.com/v0a2158"
        private val REGISTRATION_URLS = listOf(
            "https://api.cloudflareclient.com/v0a2158",
            "https://api.cloudflareclient.com/v0a4005"
        )
        private const val TRACE_URL = "https://cloudflare.com/cdn-cgi/trace"
        private const val USER_AGENT = "okhttp/3.12.1"
        private const val CF_CLIENT_VERSION = "a-6.30-3596"
        // Hard per-call timeout for a registration HTTP request, max attempts
        // across all registration base URLs, and backoff between attempts.
        private const val REGISTRATION_CALL_TIMEOUT_SECONDS = 15L
        private const val REGISTRATION_MAX_ATTEMPTS = 3
        private const val REGISTRATION_RETRY_DELAY_MS = 1000L
    }
}
