package com.paulscode.keyvaluecopy.sync

/**
 * Client Hybrid Logical Clock — `"<physical_ms>:<counter>:<node_id>"` (API.md §5).
 * Must match the server/reference client so edits order deterministically.
 */
class Hlc(
    private val nodeId: String,
    private var lastP: Long = 0,
    private var lastC: Long = 0,
) {
    @Synchronized
    fun now(nowMs: Long = System.currentTimeMillis()): String {
        if (nowMs > lastP) {
            lastP = nowMs
            lastC = 0
        } else {
            lastC++
        }
        return "$lastP:$lastC:$nodeId"
    }

    /** Advance past an observed remote HLC so causality holds across a sync. */
    @Synchronized
    fun observe(remote: String?) {
        if (remote == null) return
        val p = remote.split(":")
        if (p.size < 2) return
        val rp = p[0].toLongOrNull() ?: return
        val rc = p[1].toLongOrNull() ?: return
        if (rp > lastP || (rp == lastP && rc > lastC)) {
            lastP = rp
            lastC = maxOf(lastC, rc)
        }
    }

    fun state(): Pair<Long, Long> = lastP to lastC

    companion object {
        /** Total order over HLC strings: (physical, counter, node). */
        fun compare(a: String, b: String): Int {
            val (ap, ac, an) = parse(a)
            val (bp, bc, bn) = parse(b)
            return when {
                ap != bp -> ap.compareTo(bp)
                ac != bc -> ac.compareTo(bc)
                else -> an.compareTo(bn)
            }
        }

        private fun parse(s: String): Triple<Long, Long, String> {
            val p = s.split(":", limit = 3)
            return Triple(p[0].toLong(), p[1].toLong(), p.getOrElse(2) { "" })
        }
    }
}
