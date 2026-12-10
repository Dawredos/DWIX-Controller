package com.dwixlabs.remotecontroller.core.network

import com.dwixlabs.remotecontroller.core.network.protocol.IceServersResponseDto
import com.dwixlabs.remotecontroller.core.network.protocol.RelayConfig
import com.dwixlabs.remotecontroller.core.network.protocol.RelayProtocol
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import javax.inject.Inject
import javax.inject.Singleton

/** Satu-satunya panggilan HTTP Controller: mengambil daftar STUN/TURN dari relay. Selebihnya lewat WebSocket. */
@Singleton
class RelayHttpClient @Inject constructor(
    private val okHttpClient: OkHttpClient,
    private val json: Json,
) {
    suspend fun fetchIceServers(): IceServersResponseDto? = withContext(Dispatchers.IO) {
        if (!RelayConfig.isConfigured) return@withContext null
        runCatching {
            val request = Request.Builder().url(RelayProtocol.iceUrl(RelayConfig.relayUrl)).get().build()
            okHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use null
                val body = response.body?.string() ?: return@use null
                json.decodeFromString<IceServersResponseDto>(body)
            }
        }.getOrNull()
    }
}
