package com.dwixlabs.remotecontroller.core.network.protocol

import com.dwixlabs.remotecontroller.core.security.InputValidator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PairingCodeGeneratorTest {

    private val generator = PairingCodeGenerator()

    @Test
    fun `generated pairing codes match XXXX-XXXX crockford format`() {
        repeat(50) {
            val code = generator.generateFormattedCode()
            assertEquals(9, code.length)
            assertEquals('-', code[4])
            assertTrue(InputValidator.validatePairingCode(code) is InputValidator.ValidationResult.Valid)
        }
    }

    @Test
    fun `pairing URI contains dwix scheme and query parameters`() {
        val uri = generator.buildPairingUri(
            pairingId = "pair-123",
            formattedCode = "9K4M-2P7Q",
            ownerUid = "uid-abc",
        )
        assertTrue(uri.startsWith("dwix://pair?v=1"))
        assertTrue(uri.contains("sid=pair-123"))
        assertTrue(uri.contains("code=9K4M2P7Q"))
        assertTrue(uri.contains("uid=uid-abc"))
    }
}
