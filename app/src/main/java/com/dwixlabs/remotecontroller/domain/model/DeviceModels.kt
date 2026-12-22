package com.dwixlabs.remotecontroller.domain.model

enum class AuthorizationState {
    AUTHORIZED,
    PENDING,
    PAUSED,
    REVOKED,
}

enum class NetworkConnectivity {
    WIFI,
    CELLULAR,
    ETHERNET,
    NONE,
    UNKNOWN,
}

enum class ChargingState {
    CHARGING,
    DISCHARGING,
    FULL,
    UNKNOWN,
}

enum class MonitoringMode(
    val label: String,
    val description: String,
    val syncIntervalSeconds: Int,
) {
    POWER_SAVING(
        label = "Power Saving",
        description = "Reduced synchronization and minimal network usage with periodic status updates.",
        syncIntervalSeconds = 900,
    ),
    BALANCED(
        label = "Balanced",
        description = "Event-driven synchronization with moderate background update frequency.",
        syncIntervalSeconds = 180,
    ),
    REAL_TIME(
        label = "Real-Time",
        description = "Fastest synchronization over WebSocket for active remote sessions.",
        syncIntervalSeconds = 15,
    ),
}

enum class DeviceFormFactor {
    PHONE,
    TABLET,
    ANDROID_TV,
    GENERIC,
}

data class Device(
    val deviceId: String,
    val ownerUid: String,
    val customName: String,
    val manufacturer: String,
    val model: String,
    val androidVersion: String,
    val sdkInt: Int,
    val agentAppVersion: String,
    val protocolVersion: String,
    val authorizationState: AuthorizationState,
    val formFactor: DeviceFormFactor = DeviceFormFactor.PHONE,
    val isOnline: Boolean = false,
    val batteryPercent: Int? = null,
    val chargingState: ChargingState = ChargingState.UNKNOWN,
    val networkConnectivity: NetworkConnectivity = NetworkConnectivity.UNKNOWN,
    val wifiConnected: Boolean = false,
    val wifiSignalDbm: Int? = null,
    val storageTotalBytes: Long? = null,
    val storageAvailableBytes: Long? = null,
    val uptimeMillis: Long? = null,
    val lastSyncAt: Long? = null,
    val lastOnlineAt: Long? = null,
    val pairedAt: Long,
    val capabilities: Set<String> = emptySet(),
    val attentionReason: String? = null,
) {
    val displayName: String
        get() = customName.ifBlank { "$manufacturer $model".trim() }

    val requiresAttention: Boolean
        get() = authorizationState == AuthorizationState.AUTHORIZED &&
            (attentionReason != null || (batteryPercent != null && batteryPercent <= 15 && chargingState != ChargingState.CHARGING))
}

enum class OverallConnectionStatus {
    NO_DEVICES,
    ALL_CONNECTED,
    PARTIALLY_CONNECTED,
    ALL_OFFLINE,
    BACKEND_LOCAL_ONLY,
}

data class DashboardSummary(
    val totalRegisteredDevices: Int,
    val onlineDevices: Int,
    val offlineDevices: Int,
    val attentionRequiredDevices: Int,
    val recentlyActiveDevices: List<Device>,
    val overallConnectionStatus: OverallConnectionStatus,
)

enum class ConnectionEventType {
    PAIRED,
    ONLINE,
    OFFLINE,
    SYNCED,
    REVOKED,
    PAUSED,
    RESUMED,
    ATTENTION_RAISED,
}

data class ConnectionHistoryEntry(
    val eventId: String,
    val deviceId: String,
    val eventType: ConnectionEventType,
    val summary: String,
    val timestamp: Long,
)
