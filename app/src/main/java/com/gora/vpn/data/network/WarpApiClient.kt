package com.gora.vpn.data.network

import com.gora.vpn.data.model.EndpointEntry
import com.gora.vpn.data.model.RemoteConfig
import com.gora.vpn.data.model.TraceInfo
import com.gora.vpn.data.model.WarpAccount
import com.gora.vpn.vpn.DiagnosticLogLevel
import com.gora.vpn.vpn.VpnStateHub
import com.wireguard.crypto.KeyPair
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.ConnectionPool
import okhttp3.Protocol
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
/**
 * Result of MASQUE identity enrollment: the endpoint pin (PEM P-256
 * public key of the MASQUE endpoint) and the assigned tunnel addresses.
 */
data class MasqueEnrollment(
    val endpointPinPem: String,
    val assignedIpv4: String,
    val assignedIpv6: String,
)

class WarpApiClient {

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .writeTimeout(8, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    /**
     * Builds a fresh client for one WARP registration attempt. It is
     * deliberately stricter than [httpClient]: a hard call timeout so a
     * stalled connection can never hang the UI on "Registering..." forever,
     * no silent OkHttp retries (the caller retries with backoff instead),
     * and NO_PROXY so the request always uses the physical network
     * directly — never a system/local proxy and never a VPN tunnel that
     * does not exist yet.
     *
     * A new client is built per attempt (instead of sharing one) so no
     * pooled connection is ever reused: a stale pooled connection is a
     * classic source of "Connection reset" on the first request of a
     * retry. The pool is also emptied (0 idle connections) for the same
     * reason. On later attempts the client speaks HTTP/1.1 only: some
     * middleboxes reset HTTP/2 (ALPN h2) connections to
     * api.cloudflareclient.com while plain HTTP/1.1 TLS passes.
     * TLS verification is never disabled.
     */
    private fun newRegistrationClient(http1Only: Boolean): OkHttpClient {
        val builder = OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .writeTimeout(8, TimeUnit.SECONDS)
            .callTimeout(REGISTRATION_CALL_TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .proxy(Proxy.NO_PROXY)
            .connectionPool(ConnectionPool(0, 1, TimeUnit.NANOSECONDS))
        if (http1Only) builder.protocols(listOf(Protocol.HTTP_1_1))
        return builder.build()
    }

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
            // Bounded retries: each HTTP call has a hard 15s call timeout, and
            // GoraVpnService caps the whole step at 60s total. Every attempt
            // uses a fresh client (no pooled connection reuse) and later
            // attempts speak HTTP/1.1 only, which survives middleboxes that
            // reset HTTP/2 connections to api.cloudflareclient.com.
            // Each failure is recorded per host so the Diagnostics log (and
            // the error message) names exactly which host failed and how,
            // instead of a bare "Connection reset".
            val failures = mutableListOf<String>()
            repeat(REGISTRATION_MAX_ATTEMPTS) { attempt ->
                for (baseUrl in REGISTRATION_URLS) {
                    try {
                        // v1.0.17: send the CF-Client-Version that matches
                        // the API version being called. v0a4471 pairs with
                        // a-6.35-4471 (Usque's confirmed pairing); the other
                        // versions keep a-6.30-3596. The fallback host used
                        // to send a-6.30-3596 to v0a4471, which risks a
                        // subtly poisoned account.
                        val clientVersion = if (baseUrl.substringAfterLast("/") == "v0a4471") {
                            MASQUE_CF_CLIENT_VERSION
                        } else {
                            CF_CLIENT_VERSION
                        }
                        val request = Request.Builder()
                            .url("$baseUrl/reg")
                            .header("User-Agent", USER_AGENT)
                            .header("CF-Client-Version", clientVersion)
                            .header("Accept", "application/json")
                            .post(bodyText.toRequestBody(jsonMediaType))
                            .build()

                        val raw = executeCancellable(
                            newRegistrationClient(http1Only = attempt > 0),
                            request
                        )
                        val account = parseRegistrationResponse(raw, privateKey, publicKey)
                        if (account.isValidForTunnel()) {
                            VpnStateHub.logEvent(
                                DiagnosticLogLevel.INFO,
                                "warp",
                                "WARP registration succeeded via $baseUrl ($clientVersion)"
                            )
                            return@runCatching account
                        }
                        // v1.0.17: never hand the caller a poisoned account.
                        // A response missing client_id (or with a client_id
                        // that does not decode to 3 usable reserved bytes)
                        // makes Cloudflare silently drop WireGuard packets,
                        // so discard it and try the next registration URL
                        // instead of saving it.
                        val incomplete = "registration response incomplete " +
                            "(missing: ${account.invalidReasons().joinToString()})"
                        failures.add("$baseUrl: $incomplete")
                        VpnStateHub.logEvent(
                            DiagnosticLogLevel.WARN,
                            "warp",
                            "WARP registration failed: $baseUrl: $incomplete"
                        )
                    } catch (t: Throwable) {
                        val reason = describeFailure(t)
                        failures.add("$baseUrl: $reason")
                        VpnStateHub.logEvent(
                            DiagnosticLogLevel.WARN,
                            "warp",
                            "WARP registration failed: $baseUrl: $reason"
                        )
                    }
                }
                if (attempt < REGISTRATION_MAX_ATTEMPTS - 1) {
                    delay(REGISTRATION_RETRY_DELAY_MS * (attempt + 1))
                }
            }
            throw IllegalStateException(buildRegistrationFailureMessage(failures))
        }
    }


    /**
     * Enrolls a MASQUE identity for an already-registered WARP account
     * (step 3). Adapted from Usque `crates/usque-core/src/registration.rs`
     * `RegistrationClient::enroll` (MIT reference, no code copied):
     * PATCH `{apiRoot}/reg/{device_id}` with Bearer = the WARP account
     * token and body `{"key": base64(SPKI DER of the P-256 key),
     * "key_type": "secp256r1", "tunnel_type": "masque", "name": ...}`.
     * API version v0a4471 with `CF-Client-Version: a-6.35-4471` is
     * Usque's confirmed pairing; fallback host api.devices.cloudflare.com
     * retries the same request once, like registration. The response's
     * `config.peers[0].public_key` is the PEM P-256 public key of the
     * MASQUE endpoint (the endpoint pin); `config.interface.addresses`
     * carries the assigned tunnel addresses.
     *
     * Same honest limit as registration: this talks to
     * api.cloudflareclient.com, which the user's network resets — if
     * every host is reset, the caller falls back to WireGuard.
     */
    suspend fun enrollMasqueIdentity(
        account: WarpAccount,
        publicSpkiBase64: String,
        deviceName: String = "Gora Android",
    ): Result<MasqueEnrollment> = withContext(Dispatchers.IO) {
        runCatching {
            val bodyJson = JSONObject().apply {
                put("key", publicSpkiBase64)
                put("key_type", "secp256r1")
                put("tunnel_type", "masque")
                put("name", deviceName)
            }
            val bodyText = bodyJson.toString()
            val failures = mutableListOf<String>()
            repeat(REGISTRATION_MAX_ATTEMPTS) { attempt ->
                for (baseUrl in MASQUE_ENROLLMENT_URLS) {
                    try {
                        val request = Request.Builder()
                            .url("$baseUrl/reg/${account.deviceId}")
                            .header("Authorization", "Bearer ${account.token}")
                            .header("User-Agent", MASQUE_USER_AGENT)
                            .header("CF-Client-Version", MASQUE_CF_CLIENT_VERSION)
                            .header("Accept", "application/json")
                            .patch(bodyText.toRequestBody(jsonMediaType))
                            .build()
                        val raw = executeCancellable(
                            newRegistrationClient(http1Only = attempt > 0),
                            request,
                        )
                        return@runCatching parseMasqueEnrollmentResponse(raw)
                    } catch (t: Throwable) {
                        failures.add("$baseUrl: ${describeFailure(t)}")
                    }
                }
                if (attempt < REGISTRATION_MAX_ATTEMPTS - 1) {
                    delay(REGISTRATION_RETRY_DELAY_MS * (attempt + 1))
                }
            }
            throw IllegalStateException(
                "MASQUE enrollment failed: " + failures.joinToString("; ").take(300)
            )
        }
    }

    private fun parseMasqueEnrollmentResponse(raw: String): MasqueEnrollment {
        val root = JSONObject(raw)
        val config = root.optJSONObject("config")
            ?: throw IllegalStateException("MASQUE enrollment response has no config")
        val peers: JSONArray = config.optJSONArray("peers")
            ?: throw IllegalStateException("MASQUE enrollment response has no peers")
        if (peers.length() == 0) {
            throw IllegalStateException("MASQUE enrollment response has no peers")
        }
        // The peer public key is a PEM P-256 public key — the endpoint pin
        // the MASQUE client must trust. It is public key material, not a
        // secret, but it is still never logged.
        val endpointPinPem = peers.getJSONObject(0).optString("public_key")
            .takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("MASQUE enrollment response has no endpoint public key")
        val iface = config.optJSONObject("interface")
            ?: throw IllegalStateException("MASQUE enrollment response has no interface")
        val addresses = iface.optJSONObject("addresses")
            ?: throw IllegalStateException("MASQUE enrollment response has no addresses")
        return MasqueEnrollment(
            endpointPinPem = endpointPinPem,
            assignedIpv4 = addresses.optString("v4", ""),
            assignedIpv6 = addresses.optString("v6", ""),
        )
    }

    /**
     * Short, human-readable cause for one failed registration attempt, so
     * the Diagnostics log can name the host and the failure kind.
     */
    private fun describeFailure(t: Throwable): String {
        val msg = t.message.orEmpty()
        return when {
            // An HTTP error thrown by executeCancellable already carries the
            // status code ("WARP registration HTTP 429: ..."); keep it whole.
            msg.startsWith("WARP registration HTTP") -> msg.take(120)
            msg.contains("reset", ignoreCase = true) ->
                "connection reset by network"
            msg.contains("timed out", ignoreCase = true) ||
                msg.contains("timeout", ignoreCase = true) -> "timed out"
            msg.contains("Unable to resolve host", ignoreCase = true) ->
                "DNS lookup failed"
            msg.isNotBlank() -> msg.take(80)
            else -> t.javaClass.simpleName
        }
    }

    /**
     * Error for the whole registration step. The full text is written to the
     * Diagnostics log by GoraVpnService; the Home screen shows the first
     * part of it. A reset on every host means this network is interrupting
     * the TLS connection to the registration hosts (SNI/host filtering),
     * so the message says so and suggests mobile data — retrying the same
     * host on the same network will keep failing the same way.
     */
    private fun buildRegistrationFailureMessage(failures: List<String>): String {
        if (failures.isEmpty()) return "WARP registration failed"
        val allReset = failures.all { it.contains("connection reset") }
        val detail = failures.joinToString("; ").take(300)
        return if (allReset) {
            "WARP registration failed: connection reset by this network on " +
                "the registration hosts (tried ${failures.size} endpoints). " +
                "Try mobile data or another Wi-Fi network. [$detail]"
        } else {
            "WARP registration failed: $detail"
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

        // Store bare numeric IPs, never CIDR. Cloudflare answers plain
        // IPs here, but the old code appended "/32" / "/128" — and that
        // CIDR string then reached `VpnService.Builder.addAddress()`,
        // which throws "Not a numeric address: 172.16.0.2/32" and killed
        // every MASQUE start in v1.0.18. `substringBefore('/')` also
        // normalizes the form if the server ever answers CIDR directly.
        // sing-box still gets the prefix it wants: SingBoxConfigFactory
        // re-adds "/32" / "/128" when building the WireGuard config.
        // (Accounts saved by older versions may still hold CIDR strings,
        // so callers that parse an address must use
        // `WarpAccount.plainIpv4` / `plainIpv6`, which strip the prefix.)
        val ipv4 = ipv4Raw.substringBefore('/').trim()
        val ipv6 = ipv6Raw.substringBefore('/').trim()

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
        // Registration host order (v1.0.19, from real v1.0.18 Diagnostics
        // logs on three networks): every api.cloudflareclient.com host
        // TIMED OUT (10s each, 40s wasted) and registration only
        // succeeded via api.devices.cloudflare.com/v0a4471, on Wi-Fi and
        // mobile data alike — so the devices host goes FIRST now and the
        // cloudflareclient hosts are the fallback, not the other way
        // round. All entries are kept: on a network that does not reset
        // api.cloudflareclient.com the original hosts still work.
        // engage.cloudflareclient.com is the WireGuard/MASQUE tunnel
        // endpoint host, not a registration host, so it is deliberately
        // not listed here. Extra version paths (v0a2223, v0a5641) are
        // ones other clients use; they help if Cloudflare stops
        // answering one version, but they cannot help if the host
        // itself is reset by the network.
        private val REGISTRATION_URLS = listOf(
            // Proven first: succeeded on all three of the user's networks.
            "https://api.devices.cloudflare.com/v0a4471",
            "https://api.cloudflareclient.com/v0a2158",
            "https://api.cloudflareclient.com/v0a4005",
            "https://api.cloudflareclient.com/v0a2223",
            "https://api.cloudflareclient.com/v0a5641",
            "https://api.devices.cloudflare.com/v0a2158"
        )
        private const val TRACE_URL = "https://cloudflare.com/cdn-cgi/trace"
        private const val USER_AGENT = "okhttp/3.12.1"
        private const val CF_CLIENT_VERSION = "a-6.30-3596"
        // MASQUE enrollment (step 3): Usque's confirmed pairing — API
        // version v0a4471 with CF-Client-Version a-6.35-4471, primary host
        // api.cloudflareclient.com, fallback api.devices.cloudflare.com.
        private const val MASQUE_CF_CLIENT_VERSION = "a-6.35-4471"
        private const val MASQUE_USER_AGENT = "WARP for Android"
        private val MASQUE_ENROLLMENT_URLS = listOf(
            "https://api.cloudflareclient.com/v0a4471",
            "https://api.devices.cloudflare.com/v0a4471"
        )
        // Hard per-call timeout for a registration HTTP request, max attempts
        // across all registration base URLs, and backoff between attempts.
        private const val REGISTRATION_CALL_TIMEOUT_SECONDS = 15L
        private const val REGISTRATION_MAX_ATTEMPTS = 2
        private const val REGISTRATION_RETRY_DELAY_MS = 1000L
    }
}
