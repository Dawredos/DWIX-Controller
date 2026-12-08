package com.dwixlabs.remotecontroller.domain.repository

import com.dwixlabs.remotecontroller.domain.model.AuthState
import com.dwixlabs.remotecontroller.domain.model.CameraLens
import com.dwixlabs.remotecontroller.domain.model.CommandType
import com.dwixlabs.remotecontroller.domain.model.ConnectionHistoryEntry
import com.dwixlabs.remotecontroller.domain.model.Device
import com.dwixlabs.remotecontroller.domain.model.DeviceLocation
import com.dwixlabs.remotecontroller.domain.model.DeviceNotification
import com.dwixlabs.remotecontroller.domain.model.MonitoringMode
import com.dwixlabs.remotecontroller.domain.model.PairingSession
import com.dwixlabs.remotecontroller.domain.model.RemoteCommand
import com.dwixlabs.remotecontroller.domain.model.RemoteMediaSession
import com.dwixlabs.remotecontroller.domain.model.StreamQualityProfile
import com.dwixlabs.remotecontroller.domain.model.ThemePreference
import com.dwixlabs.remotecontroller.domain.model.UserPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

interface AuthRepository {
    val authState: Flow<AuthState>
    val isFirebaseConfigured: Boolean
    suspend fun signIn(email: String, password: String): Result<Unit>
    suspend fun register(email: String, password: String, displayLabel: String): Result<Unit>
    suspend fun signOut()
}

interface DeviceRepository {
    fun observeDevices(ownerUid: String): Flow<List<Device>>
    fun observeDevice(deviceId: String): Flow<Device?>
    fun observeConnectionHistory(deviceId: String): Flow<List<ConnectionHistoryEntry>>
    suspend fun renameDevice(deviceId: String, customName: String): Result<Unit>
    suspend fun revokeDevice(deviceId: String): Result<Unit>
}

interface PairingRepository {
    fun observeActivePairingSessions(ownerUid: String): Flow<List<PairingSession>>
    suspend fun generatePairingCode(ownerUid: String, targetCustomName: String?): Result<PairingSession>
    suspend fun joinWithPairingCode(
        ownerUid: String,
        rawCode: String,
        customName: String,
    ): Result<PairingSession>
    suspend fun cancelPairingSession(pairingId: String): Result<Unit>
}

interface CommandRepository {
    fun observeCommands(deviceId: String? = null): Flow<List<RemoteCommand>>
    suspend fun queueCommand(
        targetDeviceId: String,
        commandType: CommandType,
        params: Map<String, String> = emptyMap(),
    ): Result<RemoteCommand>
    suspend fun cancelCommand(commandId: String): Result<Unit>
    suspend fun expireStaleCommands()
}

interface NotificationRepository {
    fun observeNotifications(deviceId: String? = null): Flow<List<DeviceNotification>>
    suspend fun markAsRead(notificationId: String): Result<Unit>
    suspend fun markAllAsRead(deviceId: String? = null): Result<Unit>
}

interface LocationRepository {
    fun observeLatestLocation(deviceId: String): Flow<DeviceLocation?>
    fun observeLocationHistory(deviceId: String): Flow<List<DeviceLocation>>
}

interface PreferencesRepository {
    val preferences: Flow<UserPreferences>
    suspend fun setThemePreference(theme: ThemePreference)
    suspend fun setMonitoringMode(mode: MonitoringMode)
    suspend fun setSilentStatusNotifications(enabled: Boolean)
    suspend fun setAttentionAlertsEnabled(enabled: Boolean)
}

interface RemoteSessionRepository {
    val sessionState: StateFlow<RemoteMediaSession>
    suspend fun startScreenMirroring(deviceId: String, quality: StreamQualityProfile): Result<Unit>
    suspend fun startCameraStream(
        deviceId: String,
        lens: CameraLens,
        quality: StreamQualityProfile,
    ): Result<Unit>
    suspend fun switchCameraLens(lens: CameraLens): Result<Unit>
    suspend fun updateQuality(quality: StreamQualityProfile): Result<Unit>
    suspend fun endSession(reason: String = "USER_ENDED"): Result<Unit>
}
