package com.dwixlabs.remotecontroller.data.repository

import com.dwixlabs.remotecontroller.core.database.CommandDao
import com.dwixlabs.remotecontroller.core.database.CommandEntity
import com.dwixlabs.remotecontroller.core.database.ConnectionHistoryEntity
import com.dwixlabs.remotecontroller.core.database.DeviceDao
import com.dwixlabs.remotecontroller.core.database.LocationDao
import com.dwixlabs.remotecontroller.core.database.NotificationDao
import com.dwixlabs.remotecontroller.core.database.RemoteMediaDao
import com.dwixlabs.remotecontroller.core.datastore.UserPreferencesDataStore
import com.dwixlabs.remotecontroller.core.network.DwixWebSocketClient
import com.dwixlabs.remotecontroller.core.network.WebSocketConnectionState
import com.dwixlabs.remotecontroller.core.network.protocol.CommandRequestEnvelopeDto
import com.dwixlabs.remotecontroller.core.network.protocol.ProtocolConstants
import com.dwixlabs.remotecontroller.core.network.protocol.RelayConfig
import com.dwixlabs.remotecontroller.core.security.AuthorizationGuard
import com.dwixlabs.remotecontroller.core.security.InputValidator
import com.dwixlabs.remotecontroller.data.mapper.toDomain
import com.dwixlabs.remotecontroller.domain.model.AuthState
import com.dwixlabs.remotecontroller.domain.model.AuthorizationState
import com.dwixlabs.remotecontroller.domain.model.CommandStatus
import com.dwixlabs.remotecontroller.domain.model.CommandType
import com.dwixlabs.remotecontroller.domain.model.ConnectionEventType
import com.dwixlabs.remotecontroller.domain.model.ConnectionHistoryEntry
import com.dwixlabs.remotecontroller.domain.model.Device
import com.dwixlabs.remotecontroller.domain.model.DeviceLocation
import com.dwixlabs.remotecontroller.domain.model.DeviceNotification
import com.dwixlabs.remotecontroller.domain.model.LocalOperator
import com.dwixlabs.remotecontroller.domain.model.MonitoringMode
import com.dwixlabs.remotecontroller.domain.model.RemoteCommand
import com.dwixlabs.remotecontroller.domain.model.RemoteMediaItem
import com.dwixlabs.remotecontroller.domain.model.ThemePreference
import com.dwixlabs.remotecontroller.domain.model.UserPreferences
import com.dwixlabs.remotecontroller.domain.repository.AuthRepository
import com.dwixlabs.remotecontroller.domain.repository.CommandRepository
import com.dwixlabs.remotecontroller.domain.repository.DeviceRepository
import com.dwixlabs.remotecontroller.domain.repository.LocationRepository
import com.dwixlabs.remotecontroller.domain.repository.NotificationRepository
import com.dwixlabs.remotecontroller.domain.repository.PreferencesRepository
import com.dwixlabs.remotecontroller.domain.repository.RemoteMediaRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Tanpa login: operator selalu "local". Pairing dengan DWIX Camera ditentukan oleh PAIR_SECRET
 * yang tertanam di build, bukan oleh sesi pengguna.
 */
@Singleton
class AuthRepositoryImpl @Inject constructor() : AuthRepository {
    override val authState: Flow<AuthState> = flowOf(AuthState.Authenticated(LocalOperator.account))
    override val isRelayConfigured: Boolean get() = RelayConfig.isConfigured
}

@Singleton
class DeviceRepositoryImpl @Inject constructor(
    private val deviceDao: DeviceDao,
) : DeviceRepository {

    override fun observeDevices(ownerUid: String): Flow<List<Device>> =
        deviceDao.observeDevices(ownerUid).map { list -> list.map { it.toDomain() } }

    override fun observeDevice(deviceId: String): Flow<Device?> =
        deviceDao.observeDevice(deviceId).map { it?.toDomain() }

    override fun observeConnectionHistory(deviceId: String): Flow<List<ConnectionHistoryEntry>> =
        deviceDao.observeConnectionHistory(deviceId).map { list -> list.map { it.toDomain() } }

    override suspend fun renameDevice(deviceId: String, customName: String): Result<Unit> {
        val validation = InputValidator.validateDeviceName(customName)
        if (validation is InputValidator.ValidationResult.Invalid) {
            return Result.failure(IllegalArgumentException(validation.message))
        }
        deviceDao.updateCustomName(deviceId, customName.trim())
        return Result.success(Unit)
    }

    /** Hanya menyembunyikan & memblokir perangkat di Controller ini; Camera tetap satu ruang dengan rahasia yang sama. */
    override suspend fun revokeDevice(deviceId: String): Result<Unit> {
        val device = deviceDao.getDevice(deviceId)
            ?: return Result.failure(IllegalArgumentException("Device not found."))
        deviceDao.updateAuthorizationState(deviceId, AuthorizationState.REVOKED.name)
        deviceDao.insertConnectionEvent(
            ConnectionHistoryEntity(
                eventId = UUID.randomUUID().toString(),
                deviceId = device.deviceId,
                eventType = ConnectionEventType.REVOKED.name,
                summary = "Device blocked by this Controller.",
                timestamp = System.currentTimeMillis(),
            ),
        )
        return Result.success(Unit)
    }

    /** Menjeda perangkat yang sudah terpasang/terhubung: pairing tetap ada, tapi perintah & sinkronisasi berhenti sementara. */
    override suspend fun pauseDevice(deviceId: String): Result<Unit> {
        val device = deviceDao.getDevice(deviceId)
            ?: return Result.failure(IllegalArgumentException("Device not found."))
        deviceDao.updateAuthorizationState(deviceId, AuthorizationState.PAUSED.name)
        deviceDao.insertConnectionEvent(
            ConnectionHistoryEntity(
                eventId = UUID.randomUUID().toString(),
                deviceId = device.deviceId,
                eventType = ConnectionEventType.PAUSED.name,
                summary = "Device paused from this Controller.",
                timestamp = System.currentTimeMillis(),
            ),
        )
        return Result.success(Unit)
    }

    /** Melanjutkan kembali perangkat yang sebelumnya dijeda. */
    override suspend fun resumeDevice(deviceId: String): Result<Unit> {
        val device = deviceDao.getDevice(deviceId)
            ?: return Result.failure(IllegalArgumentException("Device not found."))
        deviceDao.updateAuthorizationState(deviceId, AuthorizationState.AUTHORIZED.name)
        deviceDao.insertConnectionEvent(
            ConnectionHistoryEntity(
                eventId = UUID.randomUUID().toString(),
                deviceId = device.deviceId,
                eventType = ConnectionEventType.RESUMED.name,
                summary = "Device resumed from this Controller.",
                timestamp = System.currentTimeMillis(),
            ),
        )
        return Result.success(Unit)
    }

    /** Menghapus permanen catatan perangkat (dan riwayat koneksinya) dari Controller ini. Tidak bisa dibatalkan; perangkat harus dipasangkan ulang untuk muncul lagi. */
    override suspend fun deleteDevice(deviceId: String): Result<Unit> {
        deviceDao.getDevice(deviceId)
            ?: return Result.failure(IllegalArgumentException("Device not found."))
        deviceDao.deleteConnectionHistory(deviceId)
        deviceDao.deleteDevice(deviceId)
        return Result.success(Unit)
    }
}

@Singleton
class CommandRepositoryImpl @Inject constructor(
    private val commandDao: CommandDao,
    private val deviceDao: DeviceDao,
    private val webSocketClient: DwixWebSocketClient,
    private val json: Json,
) : CommandRepository {

    override fun observeCommands(deviceId: String?): Flow<List<RemoteCommand>> =
        if (deviceId == null) {
            commandDao.observeAllCommands().map { list -> list.map { it.toDomain() } }
        } else {
            commandDao.observeDeviceCommands(deviceId).map { list -> list.map { it.toDomain() } }
        }

    override suspend fun queueCommand(
        targetDeviceId: String,
        commandType: CommandType,
        params: Map<String, String>,
    ): Result<RemoteCommand> {
        if (targetDeviceId.isBlank()) {
            return Result.failure(IllegalArgumentException("Target device ID is required."))
        }
        val now = System.currentTimeMillis()
        val device = deviceDao.getDevice(targetDeviceId)

        AuthorizationGuard.verifyDeviceCommandAccess(
            account = LocalOperator.account,
            device = device,
            commandType = commandType,
            params = params,
            nowMillis = now,
        ).onFailure { return Result.failure(it) }

        val expiresAt = now + ProtocolConstants.DEFAULT_COMMAND_TTL_MILLIS
        val commandId = UUID.randomUUID().toString()

        var status = CommandStatus.PENDING
        var summary = "Menunggu relay tersambung; perintah dibuang bila lewat 60 detik."

        val envelope = CommandRequestEnvelopeDto(
            commandId = commandId,
            targetDeviceId = targetDeviceId,
            issuedByUid = LocalOperator.UID,
            commandType = commandType.name,
            params = params,
            createdAt = now,
            expiresAt = expiresAt,
            idempotencyKey = commandId,
        )

        if (webSocketClient.connectionState.value == WebSocketConnectionState.CONNECTED) {
            val sent = webSocketClient.sendFrame("COMMAND_DISPATCH", json.encodeToString(envelope))
            if (sent) {
                status = CommandStatus.DELIVERED
                summary = "Terkirim lewat relay; menunggu kamera menerima."
            }
        }

        val entity = CommandEntity(
            commandId = commandId,
            targetDeviceId = targetDeviceId,
            commandType = commandType.name,
            createdAt = now,
            updatedAt = now,
            expiresAt = expiresAt,
            status = status.name,
            responseSummary = summary,
            errorCode = null,
            errorMessage = null,
        )
        commandDao.upsertCommand(entity)
        return Result.success(entity.toDomain())
    }

    override suspend fun cancelCommand(commandId: String): Result<Unit> {
        commandDao.updateStatus(commandId, CommandStatus.CANCELLED.name, System.currentTimeMillis())
        return Result.success(Unit)
    }

    override suspend fun expireStaleCommands() {
        val now = System.currentTimeMillis()
        commandDao.markExpiredCommands(now)
        commandDao.pruneOldTerminalCommands(now - SEVEN_DAYS_MILLIS)
    }

    companion object {
        private const val SEVEN_DAYS_MILLIS = 7 * 24 * 60 * 60 * 1000L
    }
}

@Singleton
class NotificationRepositoryImpl @Inject constructor(
    private val notificationDao: NotificationDao,
) : NotificationRepository {

    override fun observeNotifications(deviceId: String?): Flow<List<DeviceNotification>> =
        if (deviceId == null) {
            notificationDao.observeAll().map { list -> list.map { it.toDomain() } }
        } else {
            notificationDao.observeByDevice(deviceId).map { list -> list.map { it.toDomain() } }
        }

    override suspend fun markAsRead(notificationId: String): Result<Unit> {
        notificationDao.markAsRead(notificationId)
        return Result.success(Unit)
    }

    override suspend fun markAllAsRead(deviceId: String?): Result<Unit> {
        notificationDao.markAllAsRead(deviceId)
        return Result.success(Unit)
    }
}

@Singleton
class LocationRepositoryImpl @Inject constructor(
    private val locationDao: LocationDao,
) : LocationRepository {

    override fun observeLatestLocation(deviceId: String): Flow<DeviceLocation?> =
        locationDao.observeLatest(deviceId).map { it?.toDomain() }

    override fun observeLocationHistory(deviceId: String): Flow<List<DeviceLocation>> =
        locationDao.observeHistory(deviceId).map { list -> list.map { it.toDomain() } }
}

@Singleton
class RemoteMediaRepositoryImpl @Inject constructor(
    private val remoteMediaDao: RemoteMediaDao,
) : RemoteMediaRepository {

    override fun observeMedia(deviceId: String): Flow<List<RemoteMediaItem>> =
        remoteMediaDao.observeForDevice(deviceId).map { list -> list.map { it.toDomain() } }
}

@Singleton
class PreferencesRepositoryImpl @Inject constructor(
    private val dataStore: UserPreferencesDataStore,
) : PreferencesRepository {

    override val preferences: Flow<UserPreferences> = dataStore.preferences

    override suspend fun setThemePreference(theme: ThemePreference) =
        dataStore.setThemePreference(theme)

    override suspend fun setMonitoringMode(mode: MonitoringMode) =
        dataStore.setMonitoringMode(mode)

    override suspend fun setSilentStatusNotifications(enabled: Boolean) =
        dataStore.setSilentStatusNotifications(enabled)

    override suspend fun setAttentionAlertsEnabled(enabled: Boolean) =
        dataStore.setAttentionAlertsEnabled(enabled)

    override suspend fun setDeviceOnlineAlertsEnabled(enabled: Boolean) =
        dataStore.setDeviceOnlineAlertsEnabled(enabled)

    override suspend fun setAutoOpenOnDeviceOnline(enabled: Boolean) =
        dataStore.setAutoOpenOnDeviceOnline(enabled)
}
