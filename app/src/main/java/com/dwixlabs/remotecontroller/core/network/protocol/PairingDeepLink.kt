package com.dwixlabs.remotecontroller.core.network.protocol

import java.net.URI
import java.net.URLDecoder

/**
 * Membaca link pairing `dwix://pair?v=1&sid=...&code=XXXX-XXXX&uid=...`.
 * Hanya mengambil parameter `code`. Hasilnya sekadar mengisi form; pengguna tetap
 * harus menekan tombol kirim sendiri, dan kodenya divalidasi lagi oleh InputValidator.
 */
object PairingDeepLink {
    private const val MAX_CODE_LENGTH = 16

    fun extractCode(uri: String?): String? {
        if (uri.isNullOrBlank()) return null
        val parsed = runCatching { URI(uri.trim()) }.getOrNull() ?: return null
        if (!parsed.scheme.equals("dwix", ignoreCase = true)) return null
        if (!parsed.host.equals("pair", ignoreCase = true)) return null
        val query = parsed.rawQuery ?: return null
        for (pair in query.split('&')) {
            val idx = pair.indexOf('=')
            if (idx <= 0) continue
            if (pair.substring(0, idx) != "code") continue
            val value = runCatching {
                URLDecoder.decode(pair.substring(idx + 1), "UTF-8")
            }.getOrNull() ?: return null
            val trimmed = value.trim()
            if (trimmed.isEmpty() || trimmed.length > MAX_CODE_LENGTH) return null
            return trimmed
        }
        return null
    }
}
