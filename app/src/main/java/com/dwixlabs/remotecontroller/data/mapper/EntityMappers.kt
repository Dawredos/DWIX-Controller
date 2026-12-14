package com.dwixlabs.remotecontroller.data.mapper

import com.dwixlabs.remotecontroller.core.database.CommandEntity
import com.dwixlabs.remotecontroller.core.database.ConnectionHistoryEntity
import com.dwixlabs.remotecontroller.core.database.DeviceEntity
import com.dwixlabs.remotecontroller.core.database.DeviceNotificationEntity
import com.dwixlabs.remotecontroller.core.database.LocationPointEntity
import com.dwixlabs.remotecontroller.core.database.RemoteMediaEntity
import com.dwixlabs.remotecontroller.domain.model.AuthorizationState
import com.dwixlabs.remotecontroller.domain.model.ChargingState
import com.dwixlabs.remotecontroller.domain.model.CommandStatus
import com.dwixlabs.remotecontroller.domain.model.CommandType
import com.dwixlabs.remotecontroller.domain.model.ConnectionEventType
import com.dwixlabs.remotecontroller.domain.model.ConnectionHistoryEntry
import com.dwixlabs.remotecontroller.domain.model.Device
import com.dwixlabs.remotecontroller.domain.model.DeviceFormFactor
import com.dwixlabs.remotecontroller.domain.model.DeviceLocation
import com.dwixlabs.remotecontroller.domain.model.DeviceNotification
import com.dwixlabs.remotecontroller.domain.model.NetworkConnectivity
import com.dwixlabs.remotecontroller.domain.model.RemoteCommand
import com.dwixlabs.remotecontroller.domain.model.RemoteMediaItem

fun DeviceEntity.toDomain(): Device = Device(
    deviceId = deviceId,
    ownerUid = ownerUid,
    customName = customName,
    manufacturer = manufacturer,
    model = model,
    androidVersion = androidVersion,
    sdkInt = sdkInt,
    agentAppVersion = agentAppVersion,
    protocolVersion = protocolVersion,
    authorizationState = safeEnum(authorizationState, AuthorizationState.PENDING),
    formFactor = safeEnum(formFactor, DeviceFormFactor.PHONE),
    isOnline = isOnline,
    batteryPercent = batteryPercent,
    chargingState = safeEnum(chargingState, ChargingState.UNKNOWN),
    networkConnectivity = safeEnum(networkConnectivity, NetworkConnectivity.UNKNOWN),
    wifiConnected = wifiConnected,
    wifiSignalDbm = wifiSignalDbm,
    storageTotalBytes = storageTotalBytes,
    storageAvailableBytes = storageAvailableBytes,
    uptimeMillis = uptimeMillis,
    lastSyncAt = lastSyncAt,
    lastOnlineAt = lastOnlineAt,
    pairedAt = pairedAt,
    capabilities = capabilitiesCsv.split(',').filter { it.isNotBlank() }.toSet(),
    attentionReason = attentionReason,
)

fun ConnectionHistoryEntity.toDomain(): ConnectionHistoryEntry = ConnectionHistoryEntry(
    eventId = eventId,
    deviceId = deviceId,
    eventType = safeEnum(eventType, ConnectionEventType.SYNCED),
    summary = summary,
    timestamp = timestamp,
)

fun CommandEntity.toDomain(): RemoteCommand = RemoteCommand(
    commandId = commandId,
    targetDeviceId = targetDeviceId,
    commandType = safeEnum(commandType, CommandType.SYNC_STATUS),
    createdAt = createdAt,
    updatedAt = updatedAt,
    expiresAt = expiresAt,
    status = safeEnum(status, CommandStatus.PENDING),
    responseSummary = responseSummary,
    errorCode = errorCode,
    errorMessage = errorMessage,
)

fun DeviceNotificationEntity.toDomain(): DeviceNotification = DeviceNotification(
    notificationId = notificationId,
    deviceId = deviceId,
    packageName = packageName,
    appName = appName,
    title = title,
    content = content,
    postedAt = postedAt,
    isSensitiveRedacted = isSensitiveRedacted,
    isRead = isRead,
)

fun LocationPointEntity.toDomain(): DeviceLocation = DeviceLocation(
    locationId = locationId,
    deviceId = deviceId,
    latitude = latitude,
    longitude = longitude,
    accuracyMeters = accuracyMeters,
    altitudeMeters = altitudeMeters,
    provider = provider,
    recordedAt = recordedAt,
)

fun RemoteMediaEntity.toDomain(): RemoteMediaItem = RemoteMediaItem(
    mediaKey = mediaKey,
    deviceId = deviceId,
    bucketId = bucketId,
    albumName = albumName,
    displayName = displayName,
    mimeType = mimeType,
    sizeBytes = sizeBytes,
    width = width,
    height = height,
    durationMs = durationMs,
    dateTakenMillis = dateTakenMillis,
    thumbnailPath = thumbnailPath,
)

private inline fun <reified T : Enum<T>> safeEnum(name: String, fallback: T): T =
    runCatching { enumValueOf<T>(name) }.getOrDefault(fallback)
