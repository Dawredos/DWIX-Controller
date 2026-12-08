package com.dwixlabs.remotecontroller.core.network.protocol

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

class ProtocolWebRtcSerializationTest {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    @Test
    fun `webrtc session request and ice candidate round trip`() {
        val request = RtcSessionRequestDto(
            sessionId = "sess-1",
            deviceId = "dev-1",
            sessionType = "CAMERA",
            qualityProfile = "HIGH",
            cameraLens = "FRONT",
        )
        val decodedReq = json.decodeFromString<RtcSessionRequestDto>(json.encodeToString(request))
        assertEquals(request, decodedReq)

        val ice = RtcIceCandidateDto(
            sessionId = "sess-1",
            deviceId = "dev-1",
            sdpMid = "0",
            sdpMLineIndex = 0,
            candidate = "candidate:1 1 UDP 2122252543 192.0.2.1 54400 typ host",
        )
        val decodedIce = json.decodeFromString<RtcIceCandidateDto>(json.encodeToString(ice))
        assertEquals(ice, decodedIce)
    }

    @Test
    fun `notification and location dtos round trip`() {
        val notif = NotificationSyncDto(
            notificationId = "n-1",
            deviceId = "dev-1",
            packageName = "com.dwixlabs.test",
            appName = "TestApp",
            title = "Alert",
            content = null,
            postedAt = 123456L,
            isSensitiveRedacted = true,
            isRead = false,
        )
        assertEquals(notif, json.decodeFromString<NotificationSyncDto>(json.encodeToString(notif)))

        val loc = LocationUpdateDto(
            locationId = "loc-1",
            deviceId = "dev-1",
            latitude = 13.7563,
            longitude = 100.5018,
            accuracyMeters = 10.5f,
            provider = "FUSED",
            recordedAt = 123456L,
        )
        assertEquals(loc, json.decodeFromString<LocationUpdateDto>(json.encodeToString(loc)))
    }
}
