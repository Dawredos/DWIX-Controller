package com.dwixlabs.remotecontroller.core.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InputValidatorTest {

    @Test
    fun `valid email passes validation`() {
        assertTrue(InputValidator.validateEmail("operator@dwixlabs.com") is InputValidator.ValidationResult.Valid)
    }

    @Test
    fun `invalid email fails validation`() {
        assertTrue(InputValidator.validateEmail("not-an-email") is InputValidator.ValidationResult.Invalid)
    }

    @Test
    fun `password shorter than 8 chars fails validation`() {
        assertTrue(InputValidator.validatePassword("short7") is InputValidator.ValidationResult.Invalid)
    }

    @Test
    fun `pairing code normalization strips dashes and spaces`() {
        assertEquals("9K4M2P7Q", InputValidator.normalizePairingCode(" 9k4m-2p7q "))
    }

    @Test
    fun `pairing code rejects visually ambiguous letters I L O U`() {
        assertTrue(InputValidator.validatePairingCode("9I4M-2P7Q") is InputValidator.ValidationResult.Invalid)
        assertTrue(InputValidator.validatePairingCode("9L4M-2P7Q") is InputValidator.ValidationResult.Invalid)
        assertTrue(InputValidator.validatePairingCode("9O4M-2P7Q") is InputValidator.ValidationResult.Invalid)
        assertTrue(InputValidator.validatePairingCode("9U4M-2P7Q") is InputValidator.ValidationResult.Invalid)
    }

    @Test
    fun `valid crockford pairing code passes validation`() {
        assertTrue(InputValidator.validatePairingCode("9K4M-2P7Q") is InputValidator.ValidationResult.Valid)
    }
}
