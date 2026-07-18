package com.paulscode.keyvaluecopy.net

import kotlinx.coroutines.Dispatchers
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

    private val lanClient: OkHttpClient? by lazy { buildLanClient() }

    private val torClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .callTimeout(60, TimeUnit.SECONDS)
            .connectTimeout(45, TimeUnit.SECONDS)
            .build()
    }

    private fun buildLanClient(): OkHttpClient? {
        val pem = endpoints.caPem ?: return null
        val tm = CaPinning.trustManagerFor(pem, endpoints.caSha256)
        return OkHttpClient.Builder()
            .sslSocketFactory(CaPinning.sslContextFor(tm).socketFactory, tm)
            .hostnameVerifier(CaPinning.hostnameVerifier(tm))
            .callTimeout(30, TimeUnit.SECONDS)
            .connectTimeout(10, TimeUnit.SECONDS)
            .build()
    }

    /** Ordered candidate routes to try; prefers last-good, then LAN, then Tor. */
    private fun candidates(): List<Route> {
        val available = buildList {
            if (endpoints.lanUrl != null && lanClient != null) add(Route.Lan)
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
        Route.Lan -> lanClient!!
        Route.Tor -> {
            val proxy = tor.proxy()
                ?: throw IllegalStateException("Tor not ready")
            torClient.newBuilder().proxy(proxy).build()
        }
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
                    return@withContext text
                }
            } catch (e: ApiException) {
                if (e.status in intArrayOf(400, 401, 403, 413)) throw e
                last = e // 429/5xx: try the next route
            } catch (e: Exception) {
                last = e // connect/timeout: try the next route
            }
        }
        throw last ?: IllegalStateException("request failed with no route")
    }
}
