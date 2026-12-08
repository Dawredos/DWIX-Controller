package com.dwixlabs.remotecontroller.core.security

import com.dwixlabs.remotecontroller.core.database.DeviceEntity
import com.dwixlabs.remotecontroller.domain.model.AuthorizationState
import com.dwixlabs.remotecontroller.domain.model.CommandType
import com.dwixlabs.remotecontroller.domain.model.UserAccount
import org.junit.Assert.assertTrue
import org.junit.Test

class AuthorizationGuardTest {

    private val activeAccount = UserAccount(
        uid = "uid-owner-1",
        email = "owner@dwixlabs.com",
        displayLabel = "Owner",
        isLocalSessionOnly = false,
        sessionCreatedAt = 1_000L,
        sessionExpiresAt = 10_000L,
    )

    private val authorizedDevice = DeviceEntity(
        deviceId = "dev-1",
        ownerUid = "uid-owner-1",
        customName = "Pixel 9",
        manufacturer = "Google",
        model = "Pixel 9",
        androidVersion = "15",
        sdkInt = 35,
        agentAppVersion = "1.0.0",
        protocolVersion = "1.0.0",
        authorizationState = AuthorizationState.AUTHORIZED.name,
        formFactor = "PHONE",
        isOnline = true,
        batteryPercent = 90,
        chargingState = "DISCHARGING",
        networkConnectivity = "WIFI",
        wifiConnected = true,
        wifiSignalDbm = -50,
        storageTotalBytes = 128_000_000_000L,
        storageAvailableBytes = 64_000_000_000L,
        uptimeMillis = 60_000L,
        lastSyncAt = 1_000L,
        lastOnlineAt = 1_000L,
        pairedAt = 500L,
        capabilitiesCsv = "STATUS,CAMERA",
        attentionReason = null,
    )

    @Test
    fun `authorized owner and valid command succeeds`() {
        val result = AuthorizationGuard.verifyDeviceCommandAccess(
            account = activeAccount,
            device = authorizedDevice,
            commandType = CommandType.START_CAMERA_STREAM,
            params = mapOf("lens" to "REAR"),
            nowMillis = 5_000L,
        )
        assertTrue(result.isSuccess)
    }

    @Test
    fun `expired session fails with SecurityException`() {
        val result = AuthorizationGuard.verifyDeviceCommandAccess(
            account = activeAccount,
            device = authorizedDevice,
            commandType = CommandType.SYNC_STATUS,
            params = emptyMap(),
            nowMillis = 10_000L,
        )
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is SecurityException)
    }

    @Test
    fun `device owned by another account fails with SecurityException`() {
        val otherDevice = authorizedDevice.copy(ownerUid = "uid-other-2")
        val result = AuthorizationGuard.verifyDeviceCommandAccess(
            account = activeAccount,
            device = otherDevice,
            commandType = CommandType.SYNC_STATUS,
            params = emptyMap(),
            nowMillis = 5_000L,
        )
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is SecurityException)
    }

    @Test
    fun `revoked device fails with SecurityException`() {
        val revoked = authorizedDevice.copy(authorizationState = AuthorizationState.REVOKED.name)
        val result = AuthorizationGuard.verifyDeviceCommandAccess(
            account = activeAccount,
            device = revoked,
            commandType = CommandType.SYNC_STATUS,
            params = emptyMap(),
            nowMillis = 5_000L,
        )
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull() is SecurityException)
    }

    @Test
    fun `invalid camera lens parameter fails validation`() {
        val result = AuthorizationGuard.verifyDeviceCommandAccess(
            account = activeAccount,
            device = authorizedDevice,
            commandType = CommandType.START_CAMERA_STREAM,
            params = mapOf("lens" to "HIDDEN_CAM"),
            nowMillis = 5_000L,
        )
        assertTrue(result.isFailure)
    }
}
