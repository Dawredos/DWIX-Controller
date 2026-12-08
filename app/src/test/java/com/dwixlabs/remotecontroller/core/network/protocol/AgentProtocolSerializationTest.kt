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
}
