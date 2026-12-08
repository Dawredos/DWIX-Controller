package com.dwixlabs.remotecontroller.domain.usecase

import com.dwixlabs.remotecontroller.domain.model.AuthorizationState
import com.dwixlabs.remotecontroller.domain.model.ChargingState
import com.dwixlabs.remotecontroller.domain.model.Device
import com.dwixlabs.remotecontroller.domain.model.OverallConnectionStatus
import org.junit.Assert.assertEquals
import org.junit.Test

class GetDashboardSummaryUseCaseTest {

    private val useCase = GetDashboardSummaryUseCase()

    @Test
    fun `empty device list returns NO_DEVICES status`() {
        val summary = useCase(devices = emptyList(), isBackendConnected = true)
        assertEquals(0, summary.totalRegisteredDevices)
        assertEquals(OverallConnectionStatus.NO_DEVICES, summary.overallConnectionStatus)
    }

    @Test
    fun `supports more than two devices and excludes revoked devices`() {
        val devices = listOf(
            sampleDevice("d1", isOnline = true, battery = 85, lastOnlineAt = 300L),
            sampleDevice("d2", isOnline = false, battery = 12, lastOnlineAt = 200L),
            sampleDevice("d3", isOnline = true, battery = 60, lastOnlineAt = 400L),
            sampleDevice("d4", isOnline = false, battery = 50, authState = AuthorizationState.REVOKED),
        )

        val summary = useCase(devices = devices, isBackendConnected = true)

        assertEquals(3, summary.totalRegisteredDevices)
        assertEquals(2, summary.onlineDevices)
        assertEquals(1, summary.offlineDevices)
        assertEquals(1, summary.attentionRequiredDevices)
        assertEquals(OverallConnectionStatus.PARTIALLY_CONNECTED, summary.overallConnectionStatus)
        assertEquals(listOf("d3", "d1", "d2"), summary.recentlyActiveDevices.map { it.deviceId })
    }

    private fun sampleDevice(
        id: String,
        isOnline: Boolean,
        battery: Int,
        lastOnlineAt: Long = 100L,
        authState: AuthorizationState = AuthorizationState.AUTHORIZED,
    ) = Device(
        deviceId = id,
        ownerUid = "owner-1",
        customName = "Device $id",
        manufacturer = "Google",
        model = "Pixel",
        androidVersion = "15",
        sdkInt = 35,
        agentAppVersion = "1.0.0",
        protocolVersion = "1.0.0",
        authorizationState = authState,
        isOnline = isOnline,
        batteryPercent = battery,
        chargingState = ChargingState.DISCHARGING,
        lastOnlineAt = lastOnlineAt,
        pairedAt = 50L,
    )
}
