package com.dwixlabs.remotecontroller.data.sync

import com.dwixlabs.remotecontroller.core.database.CommandDao
import com.dwixlabs.remotecontroller.core.database.CommandEntity
import com.dwixlabs.remotecontroller.core.database.DeviceDao
import com.dwixlabs.remotecontroller.core.database.DeviceNotificationEntity
import com.dwixlabs.remotecontroller.core.database.LocationDao
import com.dwixlabs.remotecontroller.core.database.LocationPointEntity
import com.dwixlabs.remotecontroller.core.database.NotificationDao
import com.dwixlabs.remotecontroller.core.network.DwixWebSocketClient
import com.dwixlabs.remotecontroller.core.network.protocol.CommandStatusEnvelopeDto
import com.dwixlabs.remotecontroller.core.network.protocol.DeviceStatusSyncDto
import com.dwixlabs.remotecontroller.core.network.protocol.LocationUpdateDto
import com.dwixlabs.remotecontroller.core.network.protocol.NotificationSyncDto
import com.dwixlabs.remotecontroller.data.remote.FirestoreRemoteDataSource
import com.dwixlabs.remotecontroller.domain.model.AuthState
import com.dwixlabs.remotecontroller.domain.model.ChargingState
import com.dwixlabs.remotecontroller.domain.model.WebRtcSessionStatus
import com.dwixlabs.remotecontroller.domain.repository.AuthRepository
import com.dwixlabs.remotecontroller.domain.repository.PreferencesRepository
import com.dwixlabs.remotecontroller.domain.repository.RemoteSessionRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Event-driven sync bridge connecting WebSocket frames & Firestore listeners to local Room DAOs.
 * Respects Doze Mode: disconnects WebSocket when backgrounded unless a WebRTC session is active,
 * avoids background polling, and reconnects on foreground or network restoration.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@Singleton
class BackendSyncCoordinator @Inject constructor(
    private val authRepository: AuthRepository,
    private val preferencesRepository: PreferencesRepository,
    private val remoteSessionRepository: RemoteSessionRepository,
    private val webSocketClient: DwixWebSocketClient,
    private val firestoreRemoteDataSource: FirestoreRemoteDataSource,
    private val deviceDao: DeviceDao,
    private val commandDao: CommandDao,
    private val notificationDao: NotificationDao,
    private val locationDao: LocationDao,
    private val json: Json,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val isForeground = MutableStateFlow(false)
    private var started = false

    fun start() {
        if (started) return
        started = true

        scope.launch {
            preferencesRepository.preferences.collectLatest { prefs ->
                webSocketClient.updateMonitoringMode(prefs.monitoringMode)
            }
        }

        scope.launch {
            combine(
                authRepository.authState,
                isForeground,
                remoteSessionRepository.sessionState,
            ) { auth, foreground, mediaSession ->
                val isAuthenticatedRemote = auth is AuthState.Authenticated && !auth.account.isLocalSessionOnly
                val hasActiveMedia = mediaSession.status == WebRtcSessionStatus.CONNECTED ||
                    mediaSession.status == WebRtcSessionStatus.NEGOTIATING
                isAuthenticatedRemote && (foreground || hasActiveMedia)
            }.collectLatest { shouldConnect ->
                if (shouldConnect) {
                    webSocketClient.connect()
                } else {
                    webSocketClient.disconnect()
                }
            }
        }

        scope.launch {
            authRepository.authState.flatMapLatest { auth ->
                if (auth is AuthState.Authenticated && !auth.account.isLocalSessionOnly) {
                    firestoreRemoteDataSource.observeDevices(auth.account.uid)
                } else {
                    flowOf(emptyList())
                }
            }.collectLatest { remoteDevices ->
                remoteDevices.forEach { deviceDao.upsertDevice(it) }
                commandDao.markExpiredCommands(System.currentTimeMillis())
            }
        }

        scope.launch {
            webSocketClient.incomingFrames.collect { frame ->
                when (frame.eventType) {
                    "DEVICE_STATUS_UPDATE" -> handleStatusUpdate(frame.payloadJson)
                    "COMMAND_STATUS_UPDATE" -> handleCommandStatusUpdate(frame.payloadJson)
                    "NOTIFICATION_SYNC" -> handleNotificationSync(frame.payloadJson)
                    "LOCATION_UPDATE" -> handleLocationUpdate(frame.payloadJson)
                }
            }
        }
    }

    fun onAppForegrounded() {
        isForeground.value = true
        scope.launch {
            commandDao.markExpiredCommands(System.currentTimeMillis())
        }
    }

    fun onAppBackgrounded() {
        isForeground.value = false
        val sessionStatus = remoteSessionRepository.sessionState.value.status
        if (sessionStatus != WebRtcSessionStatus.CONNECTED &&
            sessionStatus != WebRtcSessionStatus.NEGOTIATING
        ) {
            scope.launch { remoteSessionRepository.endSession("APP_BACKGROUNDED") }
        }
    }

    fun onNetworkRestored() {
        if (isForeground.value) {
            webSocketClient.connect()
        }
    }

    private suspend fun handleStatusUpdate(payloadJson: String) {
        val dto = runCatching { json.decodeFromString<DeviceStatusSyncDto>(payloadJson) }.getOrNull() ?: return
        val existing = deviceDao.getDevice(dto.deviceId) ?: return
        deviceDao.upsertDevice(
            existing.copy(
                isOnline = dto.online,
                batteryPercent = dto.batteryPercent,
                chargingState = if (dto.isCharging) ChargingState.CHARGING.name else ChargingState.DISCHARGING.name,
                networkConnectivity = dto.networkType,
                wifiConnected = dto.wifiConnected,
                wifiSignalDbm = dto.wifiSignalDbm,
                storageTotalBytes = dto.storageTotalBytes,
                storageAvailableBytes = dto.storageAvailableBytes,
                uptimeMillis = dto.uptimeMillis,
                androidVersion = dto.androidVersion,
                lastSyncAt = dto.lastSyncAt,
                lastOnlineAt = if (dto.online) dto.lastSyncAt else existing.lastOnlineAt,
            ),
        )
    }

    private suspend fun handleCommandStatusUpdate(payloadJson: String) {
        val dto = runCatching { json.decodeFromString<CommandStatusEnvelopeDto>(payloadJson) }.getOrNull() ?: return
        // Pertahankan commandType/createdAt/expiresAt asli supaya update status tidak menimpa data perintah.
        val existing = commandDao.getCommand(dto.commandId)
        commandDao.upsertCommand(
            CommandEntity(
                commandId = dto.commandId,
                targetDeviceId = dto.deviceId,
                commandType = existing?.commandType ?: "SYNC_STATUS",
                createdAt = existing?.createdAt ?: dto.updatedAt,
                updatedAt = dto.updatedAt,
                expiresAt = existing?.expiresAt ?: (dto.updatedAt + 60_000L),
                status = dto.status,
                responseSummary = dto.result?.summary,
                errorCode = dto.error?.code,
                errorMessage = dto.error?.message,
            ),
        )
    }

    private suspend fun handleNotificationSync(payloadJson: String) {
        val dto = runCatching { json.decodeFromString<NotificationSyncDto>(payloadJson) }.getOrNull() ?: return
        notificationDao.upsertAll(
            listOf(
                DeviceNotificationEntity(
                    notificationId = dto.notificationId,
                    deviceId = dto.deviceId,
                    packageName = dto.packageName,
                    appName = dto.appName,
                    title = dto.title,
                    content = dto.content,
                    postedAt = dto.postedAt,
                    isSensitiveRedacted = dto.isSensitiveRedacted,
                    isRead = dto.isRead,
                ),
            ),
        )
    }

    private suspend fun handleLocationUpdate(payloadJson: String) {
        val dto = runCatching { json.decodeFromString<LocationUpdateDto>(payloadJson) }.getOrNull() ?: return
        locationDao.upsertAll(
            listOf(
                LocationPointEntity(
                    locationId = dto.locationId,
                    deviceId = dto.deviceId,
                    latitude = dto.latitude,
                    longitude = dto.longitude,
                    accuracyMeters = dto.accuracyMeters,
                    altitudeMeters = dto.altitudeMeters,
                    provider = dto.provider,
                    recordedAt = dto.recordedAt,
                ),
            ),
        )
    }
}
