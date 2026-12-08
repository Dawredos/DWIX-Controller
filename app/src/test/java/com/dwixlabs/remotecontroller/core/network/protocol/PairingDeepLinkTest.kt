package com.dwixlabs.remotecontroller.core.network.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PairingDeepLinkTest {

    @Test
    fun `extracts code from a valid pairing link`() {
        val uri = "dwix://pair?v=1&sid=abc12345&code=ABCD-2345&uid=user1"
        assertEquals("ABCD-2345", PairingDeepLink.extractCode(uri))
    }

    @Test
    fun `generated link round trips`() {
        val generator = PairingCodeGenerator()
        val formatted = generator.generateFormattedCode()
        val uri = "dwix://pair?v=1&sid=abc12345&code=$formatted&uid=user1"
        assertEquals(formatted, PairingDeepLink.extractCode(uri))
    }

    @Test
    fun `rejects other schemes and hosts`() {
        assertNull(PairingDeepLink.extractCode("https://pair?code=ABCD-2345"))
        assertNull(PairingDeepLink.extractCode("dwix://other?code=ABCD-2345"))
    }

    @Test
    fun `rejects missing, empty or oversized code`() {
        assertNull(PairingDeepLink.extractCode(null))
        assertNull(PairingDeepLink.extractCode(""))
        assertNull(PairingDeepLink.extractCode("dwix://pair?v=1"))
        assertNull(PairingDeepLink.extractCode("dwix://pair?code="))
        assertNull(PairingDeepLink.extractCode("dwix://pair?code=" + "A".repeat(40)))
    }
}
