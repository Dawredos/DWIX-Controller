package com.dwixlabs.remotecontroller.core.network.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RelayProtocolTest {

    @Test
    fun `roomId matches the vector shared with DWIX Camera and the relay`() {
        assertEquals("0wZ0TE37NNKi6AX1QrCrDB", RelayProtocol.roomId("test-secret"))
    }

    @Test
    fun `secret validation accepts 43 char base64url and rejects junk`() {
        assertTrue(RelayProtocol.isValidSecret("A".repeat(43)))
        assertTrue(RelayProtocol.isValidSecret("abc_DEF-123".padEnd(40, 'x')))
        assertFalse(RelayProtocol.isValidSecret(""))
        assertFalse(RelayProtocol.isValidSecret("short"))
        assertFalse(RelayProtocol.isValidSecret("has space ".repeat(5)))
    }

    @Test
    fun `http base accepts https wss and bare host`() {
        assertEquals("https://r.example.workers.dev", RelayProtocol.httpBase("https://r.example.workers.dev/"))
        assertEquals("https://r.example.workers.dev", RelayProtocol.httpBase("wss://r.example.workers.dev"))
        assertEquals("https://r.example.workers.dev", RelayProtocol.httpBase("r.example.workers.dev"))
        assertEquals("", RelayProtocol.httpBase("  "))
    }

    @Test
    fun `placeholder and empty relay urls are invalid`() {
        assertFalse(RelayProtocol.isRelayUrlValid(""))
        assertFalse(RelayProtocol.isRelayUrlValid("https://api.dwixlabs.invalid"))
        assertTrue(RelayProtocol.isRelayUrlValid("https://dwix-relay.me.workers.dev"))
    }

    @Test
    fun `websocket url targets the room path`() {
        assertEquals(
            "wss://dwix-relay.me.workers.dev/v1/room/0wZ0TE37NNKi6AX1QrCrDB",
            RelayProtocol.roomWebSocketUrl("https://dwix-relay.me.workers.dev/", "test-secret"),
        )
        assertEquals("https://dwix-relay.me.workers.dev/v1/ice", RelayProtocol.iceUrl("wss://dwix-relay.me.workers.dev"))
    }

    @Test
    fun `turn url without scheme gets the turn prefix`() {
        assertEquals("turn:free.expressturn.com:3478", RelayProtocol.normalizeIceUrl("free.expressturn.com:3478"))
        assertEquals("turn:host:3478", RelayProtocol.normalizeIceUrl("turn:host:3478"))
        assertEquals("stun:stun.l.google.com:19302", RelayProtocol.normalizeIceUrl("stun:stun.l.google.com:19302"))
    }
}
