package com.dwixlabs.remotecontroller.domain.model

enum class RemoteMediaSessionType {
    SCREEN,
    CAMERA,
    MICROPHONE,
}

enum class StreamQualityProfile(
    val label: String,
    val maxBitrateKbps: Int,
    val maxFramerate: Int,
) {
    AUTO("Auto (Adaptive)", 2_500, 30),
    LOW("Low (Bandwidth Saver)", 600, 15),
    MEDIUM("Balanced (720p)", 1_500, 24),
    HIGH("High (1080p)", 4_000, 30),
}

enum class CameraLens(val label: String) {
    REAR("Rear Camera"),
    FRONT("Front Camera"),
}

enum class WebRtcSessionStatus {
    IDLE,
    REQUESTING_AUTHORIZATION,
    NEGOTIATING,
    CONNECTED,
    RECONNECTING,
    INTERRUPTED,
    ENDED,
    FAILED,
}

data class WebRtcStatsSnapshot(
    val bitrateKbps: Int = 0,
    val fps: Int = 0,
    val rttMs: Int = 0,
    val packetLossPercent: Float = 0f,
    val resolution: String = "Unavailable",
    val connectionQuality: String = "Unknown",
)

data class RemoteMediaSession(
    val sessionId: String? = null,
    val deviceId: String? = null,
    val sessionType: RemoteMediaSessionType? = null,
    val status: WebRtcSessionStatus = WebRtcSessionStatus.IDLE,
    val qualityProfile: StreamQualityProfile = StreamQualityProfile.AUTO,
    val activeCameraLens: CameraLens = CameraLens.REAR,
    val startedAtMillis: Long? = null,
    val hasRemoteVideoTrack: Boolean = false,
    val hasRemoteAudioTrack: Boolean = false,
    val isRemoteAudioMuted: Boolean = false,
    val stats: WebRtcStatsSnapshot = WebRtcStatsSnapshot(),
    val statusMessage: String? = null,
)
