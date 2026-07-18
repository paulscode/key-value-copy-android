package com.paulscode.keyvaluecopy.net

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/** Where the server can be reached (from pairing / GET /api/enrollment). */
data class ServerEndpoints(
    val onionUrl: String? = null,
    val lanUrl: String? = null,
    val lanIp: String? = null,
    val caPem: String? = null,
    val caSha256: String? = null,
)

/** Which route a request took (for status UI + last-good caching). */
enum class Route { Lan, Tor }

/** Non-2xx from the API; carries the status so callers can branch (401/403/429/413). */
class ApiException(val status: Int, val bodySnippet: String) :
    Exception("HTTP $status: $bodySnippet")

private val JSON = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    explicitNulls = false
}
private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()

/**
 * Thin coroutine HTTP client over the device-sync API. Builds a LAN client pinned
 * to the server CA and a Tor client through the [TorController]'s SOCKS proxy,
 * prefers LAN when reachable, and falls back to Tor. Kept transport-only: it knows
 * nothing about crypto, HLC, or Room.
 */
class Transport(
    @Volatile var endpoints: ServerEndpoints,
    private val tor: TorController,
    private val apiKeyProvider: () -> String?,
) {
    @Volatile private var lastGood: Route? = null

    private val _route = MutableStateFlow<Route?>(null)
    /** The last route that successfully carried a request (for status UI). */
    val route: StateFlow<Route?> = _route

    // LAN client is cached but rebuilt if ca_pem changes (it can arrive at pairing,
    // after the transport is first constructed for Tor-only pairing).
    @Volatile private var cachedPem: String? = null
    @Volatile private var cachedLanClient: OkHttpClient? = null

    private val torClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .callTimeout(60, TimeUnit.SECONDS)
            .connectTimeout(45, TimeUnit.SECONDS)
            .build()
    }

    @Synchronized
    private fun lanClient(): OkHttpClient? {
        val pem = endpoints.caPem ?: return null
        if (pem == cachedPem) return cachedLanClient
        val tm = CaPinning.trustManagerFor(pem, endpoints.caSha256)
        val client = OkHttpClient.Builder()
            .sslSocketFactory(CaPinning.sslContextFor(tm).socketFactory, tm)
            .hostnameVerifier(CaPinning.hostnameVerifier(tm))
            .callTimeout(30, TimeUnit.SECONDS)
            .connectTimeout(10, TimeUnit.SECONDS)
            .build()
        cachedPem = pem
        cachedLanClient = client
        return client
    }

    /** Ordered candidate routes to try; prefers last-good, then LAN, then Tor. */
    private fun candidates(): List<Route> {
        val available = buildList {
            if (endpoints.lanUrl != null && lanClient() != null) add(Route.Lan)
            if (endpoints.onionUrl != null) add(Route.Tor)
        }
        val lg = lastGood
        return if (lg != null && lg in available) listOf(lg) + available.filter { it != lg }
        else available
    }

    private fun baseUrl(route: Route): String = when (route) {
        Route.Lan -> endpoints.lanUrl ?: endpoints.lanIp!!
        Route.Tor -> endpoints.onionUrl!!
    }

    private fun clientFor(route: Route): OkHttpClient = when (route) {
        Route.Lan -> lanClient()!!
        Route.Tor -> {
            val proxy = tor.proxy()
                ?: throw IllegalStateException("Tor not ready")
            torClient.newBuilder().proxy(proxy).build()
        }
    }

    /**
     * Capture the server's root CA over LAN, verifying it against the QR
     * fingerprint (API.md §7, plan §6 LAN-pairing path). Returns the root PEM, or
     * null if LAN isn't usable. The request is unauthenticated — any response
     * (even 401/404) completes the TLS handshake we need. StartOS presents the
     * full chain including the root, so this works without pre-installed trust.
     */
    suspend fun acquireLanRootPem(lanUrl: String, expectedSha256: String): String? =
        withContext(Dispatchers.IO) {
            var pem: String? = null
            val tm = CaPinning.tofuByFingerprint(expectedSha256) { pem = CaPinning.toPem(it) }
            val client = OkHttpClient.Builder()
                .sslSocketFactory(CaPinning.sslContextFor(tm).socketFactory, tm)
                .hostnameVerifier(CaPinning.hostnameVerifier(tm))
                .callTimeout(15, TimeUnit.SECONDS)
                .connectTimeout(8, TimeUnit.SECONDS)
                .build()
            val url = (lanUrl.trimEnd('/') + "/api/v1/bootstrap").toHttpUrl()
            runCatching {
                client.newCall(Request.Builder().url(url).get().build()).execute().use { }
            }
            pem
        }

    // ---- typed endpoints -------------------------------------------------

    suspend fun pair(req: PairRequest): PairResponse =
        post("/api/v1/pair", JSON.encodeToString(PairRequest.serializer(), req), auth = false)
            .let { JSON.decodeFromString(PairResponse.serializer(), it) }

    suspend fun bootstrap(): BootstrapResponse =
        get("/api/v1/bootstrap").let { JSON.decodeFromString(BootstrapResponse.serializer(), it) }

    suspend fun sync(req: SyncRequest): SyncResponse =
        post("/api/v1/sync", JSON.encodeToString(SyncRequest.serializer(), req))
            .let { JSON.decodeFromString(SyncResponse.serializer(), it) }

    suspend fun changes(since: Long): ChangesResponse =
        get("/api/v1/changes?since=$since").let { JSON.decodeFromString(ChangesResponse.serializer(), it) }

    suspend fun enrollment(): EnrollmentResponse =
        get("/api/enrollment").let { JSON.decodeFromString(EnrollmentResponse.serializer(), it) }

    // ---- request plumbing ------------------------------------------------

    private suspend fun get(path: String, auth: Boolean = true): String =
        execute(path, auth) { Request.Builder().get() }

    private suspend fun post(path: String, body: String, auth: Boolean = true): String =
        execute(path, auth) { Request.Builder().post(body.toRequestBody(JSON_MEDIA)) }

    private suspend fun execute(
        path: String,
        auth: Boolean,
        build: () -> Request.Builder,
    ): String = withContext(Dispatchers.IO) {
        val routes = candidates()
        require(routes.isNotEmpty()) { "no reachable endpoint configured" }
        var last: Exception? = null
        for (route in routes) {
            try {
                // Bootstrap Tor on demand the first time we fall to the onion route
                // (e.g. off-LAN). Idempotent and fast once ready.
                if (route == Route.Tor && tor.status.value != TorStatus.Ready) {
                    Log.i(TAG, "bootstrapping Tor before $path…")
                    tor.start()
                    Log.i(TAG, "Tor status after start: ${tor.status.value}")
                }
                Log.i(TAG, "try $route $path")
                val url = (baseUrl(route).trimEnd('/') + path).toHttpUrl()
                val b = build().url(url)
                if (auth) apiKeyProvider()?.let { b.header("Authorization", "Bearer $it") }
                clientFor(route).newCall(b.build()).execute().use { resp ->
                    val text = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        // Auth/permission/size errors are the server's verdict, not a
                        // transport fault — don't retry another route, surface them.
                        if (resp.code in intArrayOf(400, 401, 403, 413)) {
                            throw ApiException(resp.code, text.take(200))
                        }
                        throw ApiException(resp.code, text.take(200))
                    }
                    lastGood = route
                    _route.value = route
                    Log.i(TAG, "$route $path -> ${resp.code} OK")
                    return@withContext text
                }
            } catch (e: ApiException) {
                Log.w(TAG, "$route $path -> HTTP ${e.status}")
                if (e.status in intArrayOf(400, 401, 403, 413)) throw e
                last = e // 429/5xx: try the next route
            } catch (e: Exception) {
                Log.w(TAG, "$route $path failed: ${e.javaClass.simpleName}: ${e.message}")
                last = e // connect/timeout: try the next route
            }
        }
        Log.w(TAG, "all routes failed for $path: ${last?.message}")
        throw last ?: IllegalStateException("request failed with no route")
    }

    private companion object {
        const val TAG = "KvcNet"
    }
}
