package com.paulscode.keyvaluecopy

import com.paulscode.keyvaluecopy.net.PairingPayload
import com.paulscode.keyvaluecopy.net.SyncResponse
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The DTOs must parse real API.md payloads, tolerating unknown/absent fields. */
class DtoParsingTest {
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }

    @Test
    fun parses_qr_pairing_payload_without_server_id() {
        val qr = """
            {"v":1,"enroll_code":"e_abc","enroll_exp":1710000300000,
             "onion_url":"http://x.onion","lan_url":"https://name.local",
             "ca_sha256":"AA:BB"}
        """.trimIndent()
        val p = json.decodeFromString(PairingPayload.serializer(), qr)
        assertEquals("e_abc", p.enrollCode)
        assertEquals("https://name.local", p.lanUrl)
        assertNull(p.serverId)
        assertNull(p.lanIp)
    }

    @Test
    fun parses_sync_response_with_conflict_and_tombstone() {
        val body = """
            {"applied":[{"id":"a","rev":8,"result":"conflict"}],
             "changes":[
               {"id":"a","key":"AWS","value":{"iv":[1,2],"ct":[3,4]},"order":1024,
                "created":1710000000000,"rev":8,"hlc":"1:0:2a","deleted":false,
                "conflict":{"of":"b"}},
               {"id":"c","key":"Old","value":null,"order":10,"created":1,"rev":2,
                "hlc":"1:0:2a","deleted":true,"conflict":null}
             ],
             "new_since":431,"server_hlc":"1:0:2a"}
        """.trimIndent()
        val r = json.decodeFromString(SyncResponse.serializer(), body)
        assertEquals(431L, r.newSince)
        assertEquals("conflict", r.applied[0].result)
        assertEquals(2, r.changes.size)
        assertTrue(r.changes[1].deleted)
        assertNull(r.changes[1].value)
    }
}
