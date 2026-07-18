package com.paulscode.keyvaluecopy.net

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.net.InetSocketAddress

/**
 * [TorController] backed by the embedded Arti client (rust/arti-jni). Starts the
 * native SOCKS proxy, waits for bootstrap, and exposes 127.0.0.1:[port]. All Tor
 * specifics stay behind this class so the rest of the app is engine-agnostic.
 */
class ArtiTorController(
    context: Context,
    private val port: Int = 9150,
    private val bootstrapTimeoutMs: Long = 120_000,
) : TorController {
    private val appContext = context.applicationContext
    private val _status = MutableStateFlow(TorStatus.Stopped)
    override val status: StateFlow<TorStatus> = _status

    /** Bootstrap progress 0..100 for UI, when bootstrapping. */
    val progress = MutableStateFlow(0)

    override suspend fun start() {
        if (_status.value == TorStatus.Ready) return
        _status.value = TorStatus.Bootstrapping

        // Any failure to load or bootstrap Arti must degrade to Failed — never
        // escape as an uncaught Throwable (a native error/Error would otherwise
        // crash the app). Callers treat Failed as "no Tor route available".
        try {
            if (!ArtiNative.ensureLoaded()) {
                _status.value = TorStatus.Failed
                return
            }
            val stateDir = File(appContext.filesDir, "arti/state").apply { mkdirs() }.absolutePath
            val cacheDir = File(appContext.cacheDir, "arti/cache").apply { mkdirs() }.absolutePath

            withContext(Dispatchers.IO) { ArtiNative.nativeStart(stateDir, cacheDir, port) }

            val ready = withTimeoutOrNull(bootstrapTimeoutMs) {
                while (true) {
                    val pct = ArtiNative.nativeBootstrapPercent()
                    if (pct < 0) return@withTimeoutOrNull false
                    progress.value = pct
                    if (pct >= 100) return@withTimeoutOrNull true
                    delay(500)
                }
                @Suppress("UNREACHABLE_CODE") false
            }
            _status.value = if (ready == true) TorStatus.Ready else TorStatus.Failed
        } catch (t: Throwable) {
            _status.value = TorStatus.Failed
        }
    }

    // Arti keeps running for the process lifetime; there's no clean per-call stop.
    // Marking Stopped just makes socksAddress() withhold the proxy.
    override fun stop() { _status.value = TorStatus.Stopped }

    override fun socksAddress(): InetSocketAddress? =
        if (_status.value == TorStatus.Ready) InetSocketAddress("127.0.0.1", port) else null
}
