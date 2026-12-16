package com.dwixlabs.remotecontroller.data.repository

import com.dwixlabs.remotecontroller.core.network.RelayHttpClient
import com.dwixlabs.remotecontroller.core.network.DwixWebSocketClient
import com.dwixlabs.remotecontroller.core.network.WebSocketConnectionState
import com.dwixlabs.remotecontroller.core.network.protocol.RtcIceCandidateDto
import com.dwixlabs.remotecontroller.core.network.protocol.RtcQualityUpdateDto
import com.dwixlabs.remotecontroller.core.network.protocol.RtcSdpDto
import com.dwixlabs.remotecontroller.core.network.protocol.RtcSessionDecisionDto
import com.dwixlabs.remotecontroller.core.network.protocol.RtcSessionEndDto
import com.dwixlabs.remotecontroller.core.network.protocol.RtcSessionRequestDto
import com.dwixlabs.remotecontroller.core.webrtc.DwixWebRtcClient
import com.dwixlabs.remotecontroller.domain.model.CameraLens
import com.dwixlabs.remotecontroller.domain.model.CommandType
import com.dwixlabs.remotecontroller.domain.model.RemoteMediaSession
import com.dwixlabs.remotecontroller.domain.model.RemoteMediaSessionType
import com.dwixlabs.remotecontroller.domain.model.StreamQualityProfile
import com.dwixlabs.remotecontroller.domain.model.WebRtcSessionStatus
import com.dwixlabs.remotecontroller.domain.repository.CommandRepository
import com.dwixlabs.remotecontroller.domain.repository.RemoteSessionRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.webrtc.IceCandidate
import org.webrtc.PeerConnection
import org.webrtc.SessionDescription
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class RemoteSessionRepositoryImpl @Inject constructor(
    private val webRtcClient: DwixWebRtcClient,
    private val webSocketClient: DwixWebSocketClient,
    private val relayHttpClient: RelayHttpClient,
    private val commandRepository: CommandRepository,
    private val json: Json,
) : RemoteSessionRepository, DwixWebRtcClient.Listener {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _sessionState = MutableStateFlow(RemoteMediaSession())
    override val sessionState: StateFlow<RemoteMediaSession> = _sessionState.asStateFlow()

    private var statsJob: Job? = null

    init {
        webRtcClient.setListener(this)
        observeSignalingFrames()
    }

    override suspend fun startScreenMirroring(
        deviceId: String,
        quality: StreamQualityProfile,
    ): Result<Unit> = startMediaSession(
        deviceId = deviceId,
        type = RemoteMediaSessionType.SCREEN,
        lens = CameraLens.REAR,
        quality = quality,
    )

    override suspend fun startCameraStream(
        deviceId: String,
        lens: CameraLens,
        quality: StreamQualityProfile,
    ): Result<Unit> = startMediaSession(
        deviceId = deviceId,
        type = RemoteMediaSessionType.CAMERA,
        lens = lens,
        quality = quality,
    )

    override suspend fun startMicrophoneStream(deviceId: String): Result<Unit> = startMediaSession(
        deviceId = deviceId,
        type = RemoteMediaSessionType.MICROPHONE,
        lens = CameraLens.REAR, // tidak dipakai untuk audio, hanya nilai default DTO
        quality = StreamQualityProfile.AUTO, // audio tidak memakai profil bitrate video
    )

    override fun setRemoteAudioMuted(muted: Boolean) {
        webRtcClient.setRemoteAudioMuted(muted)
        _sessionState.update { it.copy(isRemoteAudioMuted = muted) }
    }

    private suspend fun startMediaSession(
        deviceId: String,
        type: RemoteMediaSessionType,
        lens: CameraLens,
        quality: StreamQualityProfile,
    ): Result<Unit> {
        val sessionId = UUID.randomUUID().toString()
        val commandType = when (type) {
            RemoteMediaSessionType.SCREEN -> CommandType.START_SCREEN_SHARE
            RemoteMediaSessionType.CAMERA -> CommandType.START_CAMERA_STREAM
            RemoteMediaSessionType.MICROPHONE -> CommandType.START_MICROPHONE_STREAM
        }

        // Always record the audited command first.
        commandRepository.queueCommand(
            targetDeviceId = deviceId,
            commandType = commandType,
            params = buildMap {
                put("sessionId", sessionId)
                put("qualityProfile", quality.name)
                if (type == RemoteMediaSessionType.CAMERA) put("lens", lens.name)
            },
        )

        if (webSocketClient.connectionState.value != WebSocketConnectionState.CONNECTED) {
            _sessionState.value = RemoteMediaSession(
                sessionId = sessionId,
                deviceId = deviceId,
                sessionType = type,
                status = WebRtcSessionStatus.FAILED,
                qualityProfile = quality,
                activeCameraLens = lens,
                statusMessage = "Belum tersambung ke relay. Pastikan RELAY_URL/PAIR_SECRET sama dengan DWIX Camera dan internet aktif.",
            )
            return Result.failure(IllegalStateException("Relay disconnected."))
        }

        _sessionState.value = RemoteMediaSession(
            sessionId = sessionId,
            deviceId = deviceId,
            sessionType = type,
            status = WebRtcSessionStatus.REQUESTING_AUTHORIZATION,
            qualityProfile = quality,
            activeCameraLens = lens,
            statusMessage = "Menunggu kamera menyetujui...",
        )

        val iceServers = relayHttpClient.fetchIceServers()?.iceServers.orEmpty()

        webRtcClient.startPeerConnection(iceServers)

        val request = RtcSessionRequestDto(
            sessionId = sessionId,
            deviceId = deviceId,
            sessionType = type.name,
            qualityProfile = quality.name,
            cameraLens = if (type == RemoteMediaSessionType.CAMERA) lens.name else null,
        )
        val sent = webSocketClient.sendFrame("RTC_SESSION_REQUEST", json.encodeToString(request))
        if (!sent) {
            cleanupSession(
                status = WebRtcSessionStatus.FAILED,
                message = "Unable to transmit WebRTC session request over WebSocket.",
            )
            return Result.failure(IllegalStateException("Failed to send RTC_SESSION_REQUEST"))
        }
        return Result.success(Unit)
    }

    override suspend fun switchCameraLens(lens: CameraLens): Result<Unit> {
        val current = _sessionState.value
        val deviceId = current.deviceId ?: return Result.failure(IllegalStateException("No active session."))
        val sessionId = current.sessionId ?: return Result.failure(IllegalStateException("No active session."))
        commandRepository.queueCommand(
            targetDeviceId = deviceId,
            commandType = CommandType.SWITCH_CAMERA_LENS,
            params = mapOf("sessionId" to sessionId, "lens" to lens.name),
        )
        _sessionState.update { it.copy(activeCameraLens = lens) }
        return Result.success(Unit)
    }

    override suspend fun updateQuality(quality: StreamQualityProfile): Result<Unit> {
        val current = _sessionState.value
        _sessionState.update { it.copy(qualityProfile = quality) }
        val sessionId = current.sessionId ?: return Result.success(Unit)
        val deviceId = current.deviceId ?: return Result.success(Unit)
        val dto = RtcQualityUpdateDto(
            sessionId = sessionId,
            deviceId = deviceId,
            qualityProfile = quality.name,
            maxBitrateKbps = quality.maxBitrateKbps,
            maxFramerate = quality.maxFramerate,
        )
        webSocketClient.sendFrame("RTC_QUALITY_UPDATE", json.encodeToString(dto))
        return Result.success(Unit)
    }

    override suspend fun endSession(reason: String): Result<Unit> {
        val current = _sessionState.value
        val sessionId = current.sessionId
        val deviceId = current.deviceId
        if (sessionId != null && deviceId != null) {
            webSocketClient.sendFrame(
                "RTC_SESSION_END",
                json.encodeToString(RtcSessionEndDto(sessionId, deviceId, reason)),
            )
            commandRepository.queueCommand(
                targetDeviceId = deviceId,
                commandType = CommandType.TERMINATE_SESSION,
                params = mapOf("sessionId" to sessionId, "reason" to reason),
            )
        }
        cleanupSession(WebRtcSessionStatus.ENDED, "Session ended ($reason).")
        return Result.success(Unit)
    }

    override fun onLocalSdpCreated(type: SessionDescription.Type, sdp: String) {
        val current = _sessionState.value
        val sessionId = current.sessionId ?: return
        val deviceId = current.deviceId ?: return
        val dto = RtcSdpDto(
            sessionId = sessionId,
            deviceId = deviceId,
            type = type.name,
            sdp = sdp,
        )
        val eventType = if (type == SessionDescription.Type.OFFER) "RTC_OFFER" else "RTC_ANSWER"
        webSocketClient.sendFrame(eventType, json.encodeToString(dto))
    }

    override fun onLocalIceCandidate(candidate: IceCandidate) {
        val current = _sessionState.value
        val sessionId = current.sessionId ?: return
        val deviceId = current.deviceId ?: return
        val dto = RtcIceCandidateDto(
            sessionId = sessionId,
            deviceId = deviceId,
            sdpMid = candidate.sdpMid ?: "",
            sdpMLineIndex = candidate.sdpMLineIndex,
            candidate = candidate.sdp,
        )
        webSocketClient.sendFrame("RTC_ICE_CANDIDATE", json.encodeToString(dto))
    }

    override fun onIceConnectionStateChanged(state: PeerConnection.IceConnectionState) {
        when (state) {
            PeerConnection.IceConnectionState.CONNECTED,
            PeerConnection.IceConnectionState.COMPLETED,
            -> {
                _sessionState.update {
                    it.copy(
                        status = WebRtcSessionStatus.CONNECTED,
                        startedAtMillis = it.startedAtMillis ?: System.currentTimeMillis(),
                        statusMessage = "Encrypted WebRTC stream active.",
                    )
                }
                startStatsLoop()
            }
            PeerConnection.IceConnectionState.DISCONNECTED -> {
                _sessionState.update {
                    it.copy(
                        status = WebRtcSessionStatus.RECONNECTING,
                        statusMessage = "Network interruption detected. Attempting ICE recovery...",
                    )
                }
            }
            PeerConnection.IceConnectionState.FAILED -> {
                cleanupSession(WebRtcSessionStatus.INTERRUPTED, "WebRTC connection lost.")
            }
            PeerConnection.IceConnectionState.CLOSED -> {
                cleanupSession(WebRtcSessionStatus.ENDED, "WebRTC connection closed.")
            }
            else -> Unit
        }
    }

    override fun onRemoteVideoTrackChanged(available: Boolean) {
        _sessionState.update { it.copy(hasRemoteVideoTrack = available) }
    }

    override fun onRemoteAudioTrackChanged(available: Boolean) {
        _sessionState.update { it.copy(hasRemoteAudioTrack = available, isRemoteAudioMuted = false) }
    }

    override fun onError(message: String) {
        cleanupSession(WebRtcSessionStatus.FAILED, message)
    }

    private fun observeSignalingFrames() {
        scope.launch {
            webSocketClient.incomingFrames.collect { frame ->
                val activeSessionId = _sessionState.value.sessionId ?: return@collect
                when (frame.eventType) {
                    "RTC_SESSION_READY" -> {
                        val decision = runCatching {
                            json.decodeFromString<RtcSessionDecisionDto>(frame.payloadJson)
                        }.getOrNull() ?: return@collect
                        if (decision.sessionId == activeSessionId) {
                            _sessionState.update {
                                it.copy(
                                    status = WebRtcSessionStatus.NEGOTIATING,
                                    statusMessage = "Agent authorized session. Negotiating WebRTC...",
                                )
                            }
                        }
                    }
                    "RTC_SESSION_REJECTED" -> {
                        val decision = runCatching {
                            json.decodeFromString<RtcSessionDecisionDto>(frame.payloadJson)
                        }.getOrNull() ?: return@collect
                        if (decision.sessionId == activeSessionId) {
                            cleanupSession(
                                WebRtcSessionStatus.FAILED,
                                decision.reason ?: "Agent rejected media session.",
                            )
                        }
                    }
                    "RTC_OFFER" -> {
                        val sdpDto = runCatching {
                            json.decodeFromString<RtcSdpDto>(frame.payloadJson)
                        }.getOrNull() ?: return@collect
                        if (sdpDto.sessionId == activeSessionId) {
                            webRtcClient.applyRemoteOfferAndCreateAnswer(sdpDto.sdp)
                        }
                    }
                    "RTC_ANSWER" -> {
                        val sdpDto = runCatching {
                            json.decodeFromString<RtcSdpDto>(frame.payloadJson)
                        }.getOrNull() ?: return@collect
                        if (sdpDto.sessionId == activeSessionId) {
                            webRtcClient.applyRemoteAnswer(sdpDto.sdp)
                        }
                    }
                    "RTC_ICE_CANDIDATE" -> {
                        val ice = runCatching {
                            json.decodeFromString<RtcIceCandidateDto>(frame.payloadJson)
                        }.getOrNull() ?: return@collect
                        if (ice.sessionId == activeSessionId) {
                            webRtcClient.addRemoteIceCandidate(ice.sdpMid, ice.sdpMLineIndex, ice.candidate)
                        }
                    }
                    "RTC_SESSION_END" -> {
                        val endDto = runCatching {
                            json.decodeFromString<RtcSessionEndDto>(frame.payloadJson)
                        }.getOrNull() ?: return@collect
                        if (endDto.sessionId == activeSessionId) {
                            cleanupSession(WebRtcSessionStatus.ENDED, "Session ended by Agent (${endDto.reason}).")
                        }
                    }
                }
            }
        }
    }

    private fun startStatsLoop() {
        statsJob?.cancel()
        statsJob = scope.launch {
            while (isActive && _sessionState.value.status == WebRtcSessionStatus.CONNECTED) {
                webRtcClient.collectStats { snapshot ->
                    _sessionState.update { it.copy(stats = snapshot) }
                }
                delay(2_000L)
            }
        }
    }

    private fun cleanupSession(status: WebRtcSessionStatus, message: String) {
        statsJob?.cancel()
        statsJob = null
        webRtcClient.releasePeerConnection()
        _sessionState.update {
            it.copy(
                status = status,
                hasRemoteVideoTrack = false,
                hasRemoteAudioTrack = false,
                isRemoteAudioMuted = false,
                statusMessage = message,
            )
        }
    }
}
