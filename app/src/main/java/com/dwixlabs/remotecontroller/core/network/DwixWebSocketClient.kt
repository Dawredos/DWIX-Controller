package com.dwixlabs.remotecontroller.core.network

import com.dwixlabs.remotecontroller.core.network.protocol.RelayConfig
import com.dwixlabs.remotecontroller.core.network.protocol.RelayProtocol
import com.dwixlabs.remotecontroller.core.network.protocol.ProtocolConstants
import com.dwixlabs.remotecontroller.core.network.protocol.WebSocketFrameDto
import com.dwixlabs.remotecontroller.domain.model.MonitoringMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.min

enum class WebSocketConnectionState {
    UNCONFIGURED,
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    RECONNECTING,
}

object WebSocketReconnectionPolicy {
    private const val BASE_DELAY_MS = 2_000L
    private const val MAX_DELAY_MS = 60_000L

    fun nextDelayMillis(attempt: Int): Long {
        val clampedAttempt = attempt.coerceIn(0, 10)
        return min(BASE_DELAY_MS * (1L shl clampedAttempt), MAX_DELAY_MS)
    }

    fun keepaliveIntervalMillis(mode: MonitoringMode): Long = when (mode) {
        MonitoringMode.POWER_SAVING -> 120_000L
        MonitoringMode.BALANCED -> 45_000L
        MonitoringMode.REAL_TIME -> 15_000L
    }
}

@Singleton
class DwixWebSocketClient @Inject constructor(
    private val okHttpClient: OkHttpClient,
    private val json: Json,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _connectionState = MutableStateFlow(
        if (isConfigured()) WebSocketConnectionState.DISCONNECTED else WebSocketConnectionState.UNCONFIGURED,
    )
    val connectionState: StateFlow<WebSocketConnectionState> = _connectionState.asStateFlow()

    private val _incomingFrames = MutableSharedFlow<WebSocketFrameDto>(extraBufferCapacity = 128)
    val incomingFrames: SharedFlow<WebSocketFrameDto> = _incomingFrames.asSharedFlow()

    /** Pesan singkat bila relay menolak (mis. PAIR_SECRET beda dengan Camera). */
    private val _lastError = MutableStateFlow<String?>(null)
    val lastError: StateFlow<String?> = _lastError.asStateFlow()

    @Volatile private var activeSocket: WebSocket? = null
    private var reconnectJob: Job? = null
    private var currentMode: MonitoringMode = MonitoringMode.BALANCED
    private var shouldStayConnected: Boolean = false
    private var reconnectAttempt: Int = 0
    private var generation: Int = 0

    fun isConfigured(): Boolean = RelayConfig.isConfigured

    /** Mode baru berlaku pada koneksi berikutnya (ping protokol OkHttp dipasang saat socket dibuat). */
    fun updateMonitoringMode(mode: MonitoringMode) {
        currentMode = mode
    }

    @Synchronized
    fun connect() {
        if (!isConfigured()) {
            _connectionState.value = WebSocketConnectionState.UNCONFIGURED
            return
        }
        shouldStayConnected = true
        if (_connectionState.value == WebSocketConnectionState.CONNECTED ||
            _connectionState.value == WebSocketConnectionState.CONNECTING
        ) {
            return
        }
        reconnectJob?.cancel()
        openSocket()
    }

    @Synchronized
    fun disconnect() {
        shouldStayConnected = false
        reconnectJob?.cancel()
        generation++
        val socket = activeSocket
        activeSocket = null
        runCatching { socket?.close(1000, "Client disconnected") }
        reconnectAttempt = 0
        _connectionState.value = if (isConfigured()) {
            WebSocketConnectionState.DISCONNECTED
        } else {
            WebSocketConnectionState.UNCONFIGURED
        }
    }

    fun sendFrame(eventType: String, payloadJson: String): Boolean {
        val socket = activeSocket ?: return false
        val frame = WebSocketFrameDto(
            protocolVersion = ProtocolConstants.PROTOCOL_VERSION,
            eventType = eventType,
            messageId = UUID.randomUUID().toString(),
            timestamp = System.currentTimeMillis(),
            payloadJson = payloadJson,
        )
        return socket.send(json.encodeToString(frame))
    }

    private fun openSocket() {
        runCatching { activeSocket?.cancel() }
        activeSocket = null
        _connectionState.value = if (reconnectAttempt == 0) {
            WebSocketConnectionState.CONNECTING
        } else {
            WebSocketConnectionState.RECONNECTING
        }
        val request = Request.Builder()
            .url(RelayProtocol.roomWebSocketUrl(RelayConfig.relayUrl, RelayConfig.secret))
            .header("Authorization", "Bearer ${RelayConfig.secret}")
            .header("X-Dwix-Role", "controller")
            .build()

        // Ping protokol OkHttp menggantikan frame PING JSON; readTimeout 0 wajib untuk WebSocket panjang.
        val client = okHttpClient.newBuilder()
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .pingInterval(WebSocketReconnectionPolicy.keepaliveIntervalMillis(currentMode), TimeUnit.MILLISECONDS)
            .build()

        val gen = ++generation
        activeSocket = client.newWebSocket(
            request,
            object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    if (gen != generation) return
                    reconnectAttempt = 0
                    _lastError.value = null
                    _connectionState.value = WebSocketConnectionState.CONNECTED
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    if (gen != generation) return
                    runCatching { json.decodeFromString<WebSocketFrameDto>(text) }
                        .onSuccess { frame -> _incomingFrames.tryEmit(frame) }
                }

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    webSocket.close(1000, null)
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    handleDisconnect(gen, code, null)
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    // Sertakan isi balasan server (mis. {"error":"internal","detail":...}) agar penyebab 500 terlihat.
                    val body = runCatching { response?.body?.string()?.trim()?.take(300) }.getOrNull()
                    val detail = listOfNotNull(t.message, body?.takeIf { it.isNotEmpty() }).joinToString(" | ")
                    handleDisconnect(gen, response?.code ?: 0, detail.ifEmpty { null })
                }
            },
        )
    }

    @Synchronized
    private fun handleDisconnect(gen: Int, code: Int, error: String?) {
        if (gen != generation) return // callback socket lama
        activeSocket = null
        if (code == 401 || code == 403) {
            // Secret salah: mencoba ulang tidak ada gunanya.
            _lastError.value = "Relay menolak (HTTP $code). Pastikan PAIR_SECRET sama dengan DWIX Camera."
            shouldStayConnected = false
            _connectionState.value = WebSocketConnectionState.DISCONNECTED
            return
        }
        if (code == 4000) {
            // Digantikan koneksi lain dari Controller yang sama; jangan berebut.
            _lastError.value = "Koneksi diganti oleh Controller lain di ruang yang sama."
            shouldStayConnected = false
            _connectionState.value = WebSocketConnectionState.DISCONNECTED
            return
        }
        if (error != null) _lastError.value = error
        if (!shouldStayConnected) {
            _connectionState.value = WebSocketConnectionState.DISCONNECTED
            return
        }
        _connectionState.value = WebSocketConnectionState.RECONNECTING
        reconnectJob?.cancel()
        reconnectJob = scope.launch {
            val waitMs = WebSocketReconnectionPolicy.nextDelayMillis(reconnectAttempt)
            reconnectAttempt++
            delay(waitMs)
            if (shouldStayConnected && isActive) {
                synchronized(this@DwixWebSocketClient) {
                    if (activeSocket == null) openSocket()
                }
            }
        }
    }
}
