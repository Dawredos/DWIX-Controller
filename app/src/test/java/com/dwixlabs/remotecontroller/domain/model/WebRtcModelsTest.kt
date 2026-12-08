package com.dwixlabs.remotecontroller.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WebRtcModelsTest {

    @Test
    fun `stream quality profiles order bitrates from LOW to HIGH`() {
        assertTrue(StreamQualityProfile.LOW.maxBitrateKbps < StreamQualityProfile.MEDIUM.maxBitrateKbps)
        assertTrue(StreamQualityProfile.MEDIUM.maxBitrateKbps < StreamQualityProfile.HIGH.maxBitrateKbps)
        assertEquals(StreamQualityProfile.AUTO.maxFramerate, 30)
    }

    @Test
    fun `default remote media session starts IDLE without video track`() {
        val session = RemoteMediaSession()
        assertEquals(WebRtcSessionStatus.IDLE, session.status)
        assertEquals(false, session.hasRemoteVideoTrack)
    }
}
