package com.paulscode.keyvaluecopy.net

/**
 * JNI binding to the embedded Arti (Tor) client. The native library serves a
 * local SOCKS5 proxy the app routes `.onion` requests through. Symbols map to
 * `Java_com_paulscode_keyvaluecopy_net_ArtiNative_*` in rust/arti-jni.
 */
object ArtiNative {
    @Volatile private var loaded = false

    /** @return true if the native library is present and loaded. */
    @Synchronized
    fun ensureLoaded(): Boolean {
        if (loaded) return true
        return try {
            System.loadLibrary("arti_jni")
            loaded = true
            true
        } catch (_: Throwable) {
            false
        }
    }

    /** Begin bootstrapping + serving SOCKS on 127.0.0.1:[port]. Returns immediately. */
    external fun nativeStart(stateDir: String, cacheDir: String, port: Int): Int

    /** Bootstrap progress 0..100, or -1 on failure. */
    external fun nativeBootstrapPercent(): Int
}
