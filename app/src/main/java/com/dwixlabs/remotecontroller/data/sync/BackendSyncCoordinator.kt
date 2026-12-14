package com.dwixlabs.remotecontroller.data.sync

import com.dwixlabs.remotecontroller.core.database.CommandDao
import com.dwixlabs.remotecontroller.core.database.CommandEntity
import com.dwixlabs.remotecontroller.core.database.ConnectionHistoryEntity
import com.dwixlabs.remotecontroller.core.database.DeviceDao
import com.dwixlabs.remotecontroller.core.database.DeviceEntity
import com.dwixlabs.remotecontroller.core.database.DeviceNotificationEntity
import com.dwixlabs.remotecontroller.core.database.LocationDao
import com.dwixlabs.remotecontroller.core.database.LocationPointEntity
import com.dwixlabs.remotecontroller.core.database.NotificationDao
import com.dwixlabs.remotecontroller.core.database.RemoteMediaDao
import com.dwixlabs.remotecontroller.core.database.RemoteMediaEntity
import com.dwixlabs.remotecontroller.core.network.DwixWebSocketClient
import com.dwixlabs.remotecontroller.core.network.WebSocketConnectionState
import com.dwixlabs.remotecontroller.core.network.protocol.CommandStatusEnvelopeDto
import com.dwixlabs.remotecontroller.core.network.protocol.DeviceHelloDto
import com.dwixlabs.remotecontroller.core.network.protocol.DeviceStatusSyncDto
import com.dwixlabs.remotecontroller.core.network.protocol.GalleryMediaMetadataDto
import com.dwixlabs.remotecontroller.core.network.protocol.LocationUpdateDto
import com.dwixlabs.remotecontroller.core.network.protocol.NotificationSyncDto
import com.dwixlabs.remotecontroller.core.network.protocol.PeerPresenceDto
import com.dwixlabs.remotecontroller.domain.model.AuthorizationState
import com.dwixlabs.remotecontroller.domain.model.ChargingState
import com.dwixlabs.remotecontroller.domain.model.ConnectionEventType
import com.dwixlabs.remotecontroller.domain.model.LocalOperator
import com.dwixlabs.remotecontroller.domain.model.NetworkConnectivity
import com.dwixlabs.remotecontroller.domain.model.WebRtcSessionStatus
import com.dwixlabs.remotecontroller.domain.repository.PreferencesRepository
import com.dwixlabs.remotecontroller.domain.repository.RemoteSessionRepository
import android.content.Context
import android.util.Base64
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Jembatan frame relay -> Room. Daftar perangkat dibangun dari AGENT_HELLO (tanpa pairing manual).
 * Hemat baterai: WebSocket hanya hidup saat aplikasi di layar atau sesi media berjalan.
 */
@Singleton
class BackendSyncCoordinator @Inject constructor(
    @ApplicationContext private val context: Context,
    private val preferencesRepository: PreferencesRepository,
    private val remoteSessionRepository: RemoteSessionRepository,
    private val webSocketClient: DwixWebSocketClient,
    private val deviceDao: DeviceDao,
    private val commandDao: CommandDao,
    private val notificationDao: NotificationDao,
    private val locationDao: LocationDao,
    private val remoteMediaDao: RemoteMediaDao,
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
                isForeground,
                remoteSessionRepository.sessionState,
            ) { foreground, mediaSession ->
                val hasActiveMedia = mediaSession.status == WebRtcSessionStatus.CONNECTED ||
                    mediaSession.status == WebRtcSessionStatus.NEGOTIATING
                foreground || hasActiveMedia
            }.distinctUntilChanged().collectLatest { shouldConnect ->
                if (shouldConnect) {
                    webSocketClient.connect()
                } else {
                    webSocketClient.disconnect()
                }
            }
        }

        // Saat relay putus, status online lama tidak bisa dipercaya.
        scope.launch {
            webSocketClient.connectionState.collect { state ->
                if (state == WebSocketConnectionState.DISCONNECTED ||
                    state == WebSocketConnectionState.RECONNECTING ||
                    state == WebSocketConnectionState.UNCONFIGURED
                ) {
                    deviceDao.markAllOffline()
                }
            }
        }
        
        scope.launch {
            webSocketClient.incomingFrames.collect { frame ->
                runCatching {
                    when (frame.eventType) {
                        "AGENT_HELLO" -> handleHello(frame.payloadJson)
                        "PEER_PRESENCE" -> handlePresence(frame.payloadJson)
                        "DEVICE_STATUS_UPDATE" -> handleStatusUpdate(frame.payloadJson)
                        "COMMAND_STATUS_UPDATE" -> handleCommandStatusUpdate(frame.payloadJson)
                        "NOTIFICATION_SYNC" -> handleNotificationSync(frame.payloadJson)
                        "LOCATION_UPDATE" -> handleLocationUpdate(frame.payloadJson)
                        "GALLERY_MEDIA" -> handleGalleryMedia(frame.payloadJson)
                    }
                }
            }
        }

        scope.launch { commandDao.markExpiredCommands(System.currentTimeMillis()) }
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

    private suspend fun handleHello(payloadJson: String) {
        val dto = json.decodeFromString<DeviceHelloDto>(payloadJson)
        if (dto.deviceId.isBlank()) return
        val now = System.currentTimeMillis()
        val existing = deviceDao.getDevice(dto.deviceId)
        val isNew = existing == null
        // Nama buatan pengguna dipertahankan; nama dari kamera dipakai hanya untuk perangkat baru.
        val name = existing?.customName?.takeIf { it.isNotBlank() } ?: dto.deviceName.ifBlank { dto.model }
        deviceDao.upsertDevice(
            DeviceEntity(
                deviceId = dto.deviceId,
                ownerUid = LocalOperator.UID,
                customName = name,
                manufacturer = dto.manufacturer,
                model = dto.model,
                androidVersion = dto.androidVersion,
                sdkInt = dto.sdkInt,
                agentAppVersion = dto.agentAppVersion,
                protocolVersion = dto.protocolVersion,
                // Perangkat yang diblokir tetap diblokir walau kamera tersambung lagi.
                authorizationState = existing?.authorizationState ?: AuthorizationState.AUTHORIZED.name,
                formFactor = existing?.formFactor ?: "PHONE",
                isOnline = true,
                batteryPercent = existing?.batteryPercent,
                chargingState = existing?.chargingState ?: ChargingState.UNKNOWN.name,
                networkConnectivity = existing?.networkConnectivity ?: NetworkConnectivity.UNKNOWN.name,
                wifiConnected = existing?.wifiConnected ?: false,
                wifiSignalDbm = existing?.wifiSignalDbm,
                storageTotalBytes = existing?.storageTotalBytes,
                storageAvailableBytes = existing?.storageAvailableBytes,
                uptimeMillis = existing?.uptimeMillis,
                lastSyncAt = now,
                lastOnlineAt = now,
                pairedAt = existing?.pairedAt ?: now,
                capabilitiesCsv = dto.capabilities.joinToString(","),
                attentionReason = existing?.attentionReason,
            ),
        )
        deviceDao.insertConnectionEvent(
            ConnectionHistoryEntity(
                eventId = UUID.randomUUID().toString(),
                deviceId = dto.deviceId,
                eventType = (if (isNew) ConnectionEventType.PAIRED else ConnectionEventType.ONLINE).name,
                summary = if (isNew) "Terpasang otomatis lewat relay." else "Kamera tersambung.",
                timestamp = now,
            ),
        )
    }

    private suspend fun handlePresence(payloadJson: String) {
        val dto = json.decodeFromString<PeerPresenceDto>(payloadJson)
        if (dto.role != "agent") return
        val id = dto.deviceId
        if (id != null) {
            if (!dto.online) {
                val known = deviceDao.getDevice(id) ?: return
                if (known.isOnline) {
                    deviceDao.markOffline(id)
                    deviceDao.insertConnectionEvent(
                        ConnectionHistoryEntity(
                            eventId = UUID.randomUUID().toString(),
                            deviceId = id,
                            eventType = ConnectionEventType.OFFLINE.name,
                            summary = "Kamera terputus dari relay.",
                            timestamp = System.currentTimeMillis(),
                        ),
                    )
                }
            }
            // online=true tanpa AGENT_HELLO belum cukup info; hello menyusul dari kamera.
        } else if (!dto.online) {
            deviceDao.markAllOffline()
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

    /** Simpan thumbnail dari Camera sebagai berkas, metadatanya ke Room; hanya dari perangkat yang berwenang. */
    private suspend fun handleGalleryMedia(payloadJson: String) {
        val dto = runCatching { json.decodeFromString<GalleryMediaMetadataDto>(payloadJson) }.getOrNull() ?: return
        if (dto.deviceId.isBlank() || dto.mediaStoreId <= 0L) return
        val device = deviceDao.getDevice(dto.deviceId) ?: return
        if (device.authorizationState != AuthorizationState.AUTHORIZED.name) return

        val mediaKey = "${dto.deviceId}:${dto.mediaStoreId}"
        val albumBucketId = dto.bucketId.ifBlank { dto.albumName.ifBlank { "default" } }
        val thumbnailPath = dto.thumbnailBase64?.takeIf { it.isNotBlank() }?.let { encoded ->
            runCatching {
                val dir = File(context.filesDir, MEDIA_DIR).apply { mkdirs() }
                val file = File(dir, mediaKey.replace(Regex("[^A-Za-z0-9_-]"), "_") + ".jpg")
                file.writeBytes(Base64.decode(encoded, Base64.DEFAULT))
                file.absolutePath
            }.getOrNull()
        }
        remoteMediaDao.upsert(
            RemoteMediaEntity(
                mediaKey = mediaKey,
                deviceId = dto.deviceId,
                mediaStoreId = dto.mediaStoreId,
                bucketId = albumBucketId,
                albumName = dto.albumName,
                displayName = dto.displayName,
                mimeType = dto.mimeType,
                sizeBytes = dto.sizeBytes,
                width = dto.width,
                height = dto.height,
                durationMs = dto.durationMs,
                dateTakenMillis = dto.dateTakenMillis,
                thumbnailPath = thumbnailPath,
                receivedAt = System.currentTimeMillis(),
            ),
        )
        // Batasi cache per album: hapus berkas thumbnail yang tergeser, lalu barisnya.
        remoteMediaDao.overflowThumbnailPaths(dto.deviceId, albumBucketId, MAX_MEDIA_PER_ALBUM).forEach { path ->
            runCatching { File(path).delete() }
        }
        remoteMediaDao.trim(dto.deviceId, albumBucketId, MAX_MEDIA_PER_ALBUM)
    }

    private companion object {
        const val MEDIA_DIR = "remote_media"
        const val MAX_MEDIA_PER_ALBUM = 100
    }
}
