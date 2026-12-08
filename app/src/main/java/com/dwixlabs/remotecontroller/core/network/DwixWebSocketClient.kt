package com.dwixlabs.remotecontroller.core.network

import com.dwixlabs.remotecontroller.BuildConfig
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
    private val authTokenProvider: AuthTokenProvider,
    private val json: Json,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _connectionState = MutableStateFlow(
        if (isGatewayConfigured()) WebSocketConnectionState.DISCONNECTED else WebSocketConnectionState.UNCONFIGURED,
    )
    val connectionState: StateFlow<WebSocketConnectionState> = _connectionState.asStateFlow()

    private val _incomingFrames = MutableSharedFlow<WebSocketFrameDto>(extraBufferCapacity = 64)
    val incomingFrames: SharedFlow<WebSocketFrameDto> = _incomingFrames.asSharedFlow()

    private var activeSocket: WebSocket? = null
    private var reconnectJob: Job? = null
    private var keepaliveJob: Job? = null
    private var currentMode: MonitoringMode = MonitoringMode.BALANCED
    private var shouldStayConnected: Boolean = false
    private var reconnectAttempt: Int = 0

    fun isGatewayConfigured(): Boolean {
        val url = BuildConfig.WEBSOCKET_URL
        return url.startsWith("wss://") && !url.contains(".invalid")
    }

    fun updateMonitoringMode(mode: MonitoringMode) {
        currentMode = mode
        if (_connectionState.value == WebSocketConnectionState.CONNECTED) {
            restartKeepalive()
        }
    }

    fun connect() {
        if (!isGatewayConfigured() || !authTokenProvider.isFirebaseReady) {
            _connectionState.value = WebSocketConnectionState.UNCONFIGURED
            return
        }
        shouldStayConnected = true
        if (_connectionState.value == WebSocketConnectionState.CONNECTED ||
            _connectionState.value == WebSocketConnectionState.CONNECTING
        ) {
            return
        }
        openSocket()
    }

    fun disconnect() {
        shouldStayConnected = false
        reconnectJob?.cancel()
        keepaliveJob?.cancel()
        activeSocket?.close(1000, "Client disconnected")
        activeSocket = null
        reconnectAttempt = 0
        _connectionState.value = if (isGatewayConfigured()) {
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
        _connectionState.value = WebSocketConnectionState.CONNECTING
        val request = Request.Builder()
            .url(BuildConfig.WEBSOCKET_URL)
            .build()

        activeSocket = okHttpClient.newWebSocket(
            request,
            object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    reconnectAttempt = 0
                    _connectionState.value = WebSocketConnectionState.CONNECTED
                    sendFrame("AUTH_HELLO", """{"protocolVersion":"${ProtocolConstants.PROTOCOL_VERSION}"}""")
                    restartKeepalive()
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    runCatching { json.decodeFromString<WebSocketFrameDto>(text) }
                        .onSuccess { frame -> _incomingFrames.tryEmit(frame) }
                }

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    webSocket.close(1000, null)
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    handleDisconnect()
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    handleDisconnect()
                }
            },
        )
    }

    private fun handleDisconnect() {
        keepaliveJob?.cancel()
        activeSocket = null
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
                openSocket()
            }
        }
    }

    private fun restartKeepalive() {
        keepaliveJob?.cancel()
        keepaliveJob = scope.launch {
            while (isActive && _connectionState.value == WebSocketConnectionState.CONNECTED) {
                delay(WebSocketReconnectionPolicy.keepaliveIntervalMillis(currentMode))
                sendFrame("PING", "{}")
            }
        }
    }
}
