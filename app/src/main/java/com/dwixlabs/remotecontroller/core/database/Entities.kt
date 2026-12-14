package com.dwixlabs.remotecontroller.core.database

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "devices",
    indices = [Index("ownerUid"), Index("authorizationState")],
)
data class DeviceEntity(
    @PrimaryKey val deviceId: String,
    val ownerUid: String,
    val customName: String,
    val manufacturer: String,
    val model: String,
    val androidVersion: String,
    val sdkInt: Int,
    val agentAppVersion: String,
    val protocolVersion: String,
    val authorizationState: String,
    val formFactor: String,
    val isOnline: Boolean,
    val batteryPercent: Int?,
    val chargingState: String,
    val networkConnectivity: String,
    val wifiConnected: Boolean,
    val wifiSignalDbm: Int?,
    val storageTotalBytes: Long?,
    val storageAvailableBytes: Long?,
    val uptimeMillis: Long?,
    val lastSyncAt: Long?,
    val lastOnlineAt: Long?,
    val pairedAt: Long,
    val capabilitiesCsv: String,
    val attentionReason: String?,
)

@Entity(
    tableName = "connection_history",
    indices = [Index("deviceId"), Index("timestamp")],
)
data class ConnectionHistoryEntity(
    @PrimaryKey val eventId: String,
    val deviceId: String,
    val eventType: String,
    val summary: String,
    val timestamp: Long,
)

@Entity(
    tableName = "commands",
    indices = [Index("targetDeviceId"), Index("createdAt")],
)
data class CommandEntity(
    @PrimaryKey val commandId: String,
    val targetDeviceId: String,
    val commandType: String,
    val createdAt: Long,
    val updatedAt: Long,
    val expiresAt: Long,
    val status: String,
    val responseSummary: String?,
    val errorCode: String?,
    val errorMessage: String?,
)

@Entity(
    tableName = "device_notifications",
    indices = [Index("deviceId"), Index("postedAt")],
)
data class DeviceNotificationEntity(
    @PrimaryKey val notificationId: String,
    val deviceId: String,
    val packageName: String,
    val appName: String,
    val title: String?,
    val content: String?,
    val postedAt: Long,
    val isSensitiveRedacted: Boolean,
    val isRead: Boolean,
)

@Entity(
    tableName = "device_locations",
    indices = [Index("deviceId"), Index("recordedAt")],
)
data class LocationPointEntity(
    @PrimaryKey val locationId: String,
    val deviceId: String,
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float,
    val altitudeMeters: Double?,
    val provider: String,
    val recordedAt: Long,
)

/** Thumbnail disimpan sebagai berkas di filesDir/remote_media; basis data hanya menyimpan jalurnya. */
@Entity(
    tableName = "remote_media",
    indices = [Index("deviceId"), Index("dateTakenMillis"), Index("bucketId")],
)
data class RemoteMediaEntity(
    @PrimaryKey val mediaKey: String,
    val deviceId: String,
    val mediaStoreId: Long,
    val bucketId: String,
    val albumName: String,
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val width: Int,
    val height: Int,
    val durationMs: Long?,
    val dateTakenMillis: Long,
    val thumbnailPath: String?,
    val receivedAt: Long,
)
