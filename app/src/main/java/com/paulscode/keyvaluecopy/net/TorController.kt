package com.paulscode.keyvaluecopy.net

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.net.InetSocketAddress
import java.net.Proxy

/**
 * Seam isolating all Tor from the rest of the app so the engine can be swapped
 * (embedded Arti ↔ a maintained C-tor wrapper ↔ an external SOCKS proxy for dev)
 * without touching sync/UI. Arti mobile integration is the highest-risk
 * dependency; nothing above this interface may depend on which impl is wired.
 */
interface TorController {
    val status: StateFlow<TorStatus>

    /** Bootstrap a working Tor client; suspends until reachable or throws. */
    suspend fun start()

    fun stop()

    /** SOCKS5 address once [status] is [TorStatus.Ready], else null. */
    fun socksAddress(): InetSocketAddress?

    /** OkHttp-ready proxy for `.onion` requests once ready, else null. */
    fun proxy(): Proxy? = socksAddress()?.let { Proxy(Proxy.Type.SOCKS, it) }
}

enum class TorStatus { Stopped, Bootstrapping, Ready, Failed }

/**
 * Dev/interim controller pointing at an already-running SOCKS proxy (e.g. a
 * desktop Tor at 127.0.0.1:9050, or Orbot at 9050). Lets the transport +
 * pairing + sync stack be exercised end-to-end before the embedded Arti build
 * lands; swapped for `ArtiTorController` behind this same interface.
 */
class ExternalSocksTorController(
    private val host: String = "127.0.0.1",
    private val port: Int = 9050,
) : TorController {
    private val _status = MutableStateFlow(TorStatus.Stopped)
    override val status: StateFlow<TorStatus> = _status

    override suspend fun start() {
        _status.value = TorStatus.Ready
    }

    override fun stop() {
        _status.value = TorStatus.Stopped
    }

    override fun socksAddress(): InetSocketAddress? =
        if (_status.value == TorStatus.Ready) InetSocketAddress(host, port) else null
}
