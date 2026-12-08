package com.dwixlabs.remotecontroller.core.network

import com.dwixlabs.remotecontroller.domain.model.MonitoringMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WebSocketReconnectionPolicyTest {

    @Test
    fun `exponential backoff caps at 60 seconds`() {
        assertEquals(2_000L, WebSocketReconnectionPolicy.nextDelayMillis(0))
        assertEquals(4_000L, WebSocketReconnectionPolicy.nextDelayMillis(1))
        assertEquals(8_000L, WebSocketReconnectionPolicy.nextDelayMillis(2))
        assertEquals(60_000L, WebSocketReconnectionPolicy.nextDelayMillis(10))
    }

    @Test
    fun `keepalive interval adapts to monitoring mode`() {
        val powerSaving = WebSocketReconnectionPolicy.keepaliveIntervalMillis(MonitoringMode.POWER_SAVING)
        val balanced = WebSocketReconnectionPolicy.keepaliveIntervalMillis(MonitoringMode.BALANCED)
        val realTime = WebSocketReconnectionPolicy.keepaliveIntervalMillis(MonitoringMode.REAL_TIME)

        assertTrue(powerSaving > balanced)
        assertTrue(balanced > realTime)
    }
}
