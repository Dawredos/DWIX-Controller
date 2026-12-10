package com.dwixlabs.remotecontroller.core.network.protocol

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

class AgentProtocolSerializationTest {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    @Test
    fun `command request envelope round trips accurately`() {
        val dto = CommandRequestEnvelopeDto(
            commandId = "cmd-1",
            targetDeviceId = "dev-1",
            issuedByUid = "uid-1",
            commandType = "REQUEST_LOCATION",
            params = mapOf("priority" to "BALANCED"),
            createdAt = 1000L,
            expiresAt = 61000L,
            idempotencyKey = "cmd-1",
        )
        val encoded = json.encodeToString(dto)
        val decoded = json.decodeFromString<CommandRequestEnvelopeDto>(encoded)
        assertEquals(dto, decoded)
    }

    @Test
    fun `device status sync dto round trips accurately`() {
        val dto = DeviceStatusSyncDto(
            deviceId = "dev-1",
            online = true,
            monitoringMode = "BALANCED",
            batteryPercent = 82,
            isCharging = true,
            networkType = "WIFI",
            wifiConnected = true,
            androidVersion = "15",
            lastSyncAt = 1765159200000L,
        )
        val encoded = json.encodeToString(dto)
        val decoded = json.decodeFromString<DeviceStatusSyncDto>(encoded)
        assertEquals(dto, decoded)
    }

    @Test
    fun `agent hello from camera decodes with unknown fields ignored`() {
        val payload = """{"protocolVersion":"1.0.0","deviceId":"cam-1","deviceName":"Pixel","manufacturer":"Google","model":"Pixel 9","androidVersion":"15","sdkInt":35,"agentAppVersion":"1.1.0-lite","capabilities":["STATUS","CAMERA"],"extra":"x"}"""
        val dto = json.decodeFromString<DeviceHelloDto>(payload)
        assertEquals("cam-1", dto.deviceId)
        assertEquals(listOf("STATUS", "CAMERA"), dto.capabilities)
    }

    @Test
    fun `peer presence decodes with and without device id`() {
        val withId = json.decodeFromString<PeerPresenceDto>("""{"role":"agent","online":false,"count":0,"deviceId":"cam-1"}""")
        assertEquals("cam-1", withId.deviceId)
        val bare = json.decodeFromString<PeerPresenceDto>("""{"role":"agent","online":true,"count":2}""")
        assertEquals(null, bare.deviceId)
    }
}
