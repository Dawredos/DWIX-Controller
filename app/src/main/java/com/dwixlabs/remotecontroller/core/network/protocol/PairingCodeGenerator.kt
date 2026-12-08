package com.dwixlabs.remotecontroller.core.network.protocol

import java.net.URLEncoder
import java.security.SecureRandom
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class PairingCodeGenerator @Inject constructor() {

    private val secureRandom = SecureRandom()

    fun generateFormattedCode(): String {
        val raw = CharArray(8) {
            CROCKFORD_ALPHABET[secureRandom.nextInt(CROCKFORD_ALPHABET.length)]
        }.concatToString()
        return "${raw.substring(0, 4)}-${raw.substring(4, 8)}"
    }

    fun buildPairingUri(pairingId: String, formattedCode: String, ownerUid: String): String {
        val cleanCode = formattedCode.replace("-", "")
        val encodedSid = URLEncoder.encode(pairingId, Charsets.UTF_8.name())
        val encodedCode = URLEncoder.encode(cleanCode, Charsets.UTF_8.name())
        val encodedUid = URLEncoder.encode(ownerUid, Charsets.UTF_8.name())
        return "dwix://pair?v=1&sid=$encodedSid&code=$encodedCode&uid=$encodedUid"
    }

    companion object {
        // Crockford Base32 excludes I, L, O, U to avoid visual ambiguity when typing codes.
        private const val CROCKFORD_ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
    }
}
