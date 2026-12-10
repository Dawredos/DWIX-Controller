package com.dwixlabs.remotecontroller.core.network.protocol

import java.security.MessageDigest
import java.util.Base64

/**
 * Aturan relay tanpa akun (identik dengan DWIX Camera):
 *  - secret : rahasia bersama (base64url, 32-64 karakter) yang ditanam saat build di Camera DAN Controller.
 *  - roomId : 22 karakter pertama base64url(SHA-256("dwix-room:" + secret)).
 * Siapa pun yang membawa secret yang sama otomatis berada di ruang yang sama: tidak ada kode, QR, atau login.
 */
object RelayProtocol {
    private val encoder = Base64.getUrlEncoder().withoutPadding()
    private val SECRET_RE = Regex("^[A-Za-z0-9_-]{32,64}$")

    fun roomId(secret: String): String =
        encoder.encodeToString(
            MessageDigest.getInstance("SHA-256").digest("dwix-room:$secret".toByteArray(Charsets.UTF_8)),
        ).take(22)

    fun isValidSecret(secret: String): Boolean = SECRET_RE.matches(secret.trim())

    /** Terima https://, wss://, atau tanpa skema; selalu hasilkan basis https://host tanpa garis miring akhir. */
    fun httpBase(relayUrl: String): String {
        val trimmed = relayUrl.trim().trimEnd('/')
        return when {
            trimmed.startsWith("wss://") -> "https://" + trimmed.removePrefix("wss://")
            trimmed.startsWith("ws://") -> "http://" + trimmed.removePrefix("ws://")
            trimmed.startsWith("https://") || trimmed.startsWith("http://") -> trimmed
            trimmed.isEmpty() -> ""
            else -> "https://$trimmed"
        }
    }

    fun isRelayUrlValid(relayUrl: String): Boolean {
        val base = httpBase(relayUrl)
        return base.startsWith("https://") && base.length > "https://".length + 3 &&
            !base.contains(' ') && !base.contains(".invalid")
    }

    fun roomWebSocketUrl(relayUrl: String, secret: String): String =
        httpBase(relayUrl).replaceFirst("https://", "wss://") + "/v1/room/" + roomId(secret.trim())

    fun iceUrl(relayUrl: String): String = httpBase(relayUrl) + "/v1/ice"

    /** Mengubah "host:3478" menjadi "turn:host:3478" agar diterima WebRTC. */
    fun normalizeIceUrl(url: String): String {
        val u = url.trim()
        return if (u.startsWith("turn:") || u.startsWith("turns:") || u.startsWith("stun:") || u.startsWith("stuns:")) u
        else "turn:$u"
    }
}

/** Konfigurasi bawaan yang ditanam saat build (lihat app/build.gradle.kts). */
object RelayConfig {
    val relayUrl: String get() = com.dwixlabs.remotecontroller.BuildConfig.RELAY_URL
    val secret: String get() = com.dwixlabs.remotecontroller.BuildConfig.PAIR_SECRET.trim()

    val isConfigured: Boolean
        get() = RelayProtocol.isRelayUrlValid(relayUrl) && RelayProtocol.isValidSecret(secret)
}
