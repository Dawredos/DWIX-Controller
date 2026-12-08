package com.dwixlabs.remotecontroller.core.security

object InputValidator {

    private val EMAIL_REGEX = Regex("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")
    private val CROCKFORD_BASE32_REGEX = Regex("^[0-9A-HJKMNP-TV-Z]{8}$")

    sealed interface ValidationResult {
        data object Valid : ValidationResult
        data class Invalid(val message: String) : ValidationResult
    }

    fun validateEmail(email: String): ValidationResult {
        val trimmed = email.trim()
        return when {
            trimmed.isEmpty() -> ValidationResult.Invalid("Email is required.")
            trimmed.length > 254 -> ValidationResult.Invalid("Email exceeds maximum length.")
            !EMAIL_REGEX.matches(trimmed) -> ValidationResult.Invalid("Enter a valid email address.")
            else -> ValidationResult.Valid
        }
    }

    fun validatePassword(password: String): ValidationResult = when {
        password.length < 8 -> ValidationResult.Invalid("Password must be at least 8 characters.")
        password.length > 128 -> ValidationResult.Invalid("Password exceeds maximum length.")
        else -> ValidationResult.Valid
    }

    fun validateDeviceName(name: String, allowBlank: Boolean = false): ValidationResult {
        val trimmed = name.trim()
        return when {
            trimmed.isEmpty() && allowBlank -> ValidationResult.Valid
            trimmed.isEmpty() -> ValidationResult.Invalid("Device name cannot be empty.")
            trimmed.length > 48 -> ValidationResult.Invalid("Device name must be 48 characters or fewer.")
            trimmed.any { it.isISOControl() } -> ValidationResult.Invalid("Device name contains invalid characters.")
            else -> ValidationResult.Valid
        }
    }

    fun normalizePairingCode(raw: String): String =
        raw.trim().uppercase().replace("-", "").replace(" ", "")

    fun validatePairingCode(raw: String): ValidationResult {
        val normalized = normalizePairingCode(raw)
        return if (CROCKFORD_BASE32_REGEX.matches(normalized)) {
            ValidationResult.Valid
        } else {
            ValidationResult.Invalid("Enter an 8-character pairing code (e.g., 9K4M-2P7Q).")
        }
    }

    fun formatPairingCode(normalized8Char: String): String =
        if (normalized8Char.length == 8) {
            "${normalized8Char.substring(0, 4)}-${normalized8Char.substring(4, 8)}"
        } else {
            normalized8Char
        }
}
