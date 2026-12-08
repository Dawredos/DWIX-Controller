package com.dwixlabs.remotecontroller.domain.model

data class DeviceNotification(
    val notificationId: String,
    val deviceId: String,
    val packageName: String,
    val appName: String,
    val title: String?,
    val content: String?,
    val postedAt: Long,
    val isSensitiveRedacted: Boolean,
    val isRead: Boolean,
)

data class DeviceLocation(
    val locationId: String,
    val deviceId: String,
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float,
    val altitudeMeters: Double? = null,
    val provider: String,
    val recordedAt: Long,
)
