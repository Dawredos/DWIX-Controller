package com.dwixlabs.remotecontroller.ui.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.ui.graphics.vector.ImageVector

enum class MainDestination(
    val route: String,
    val label: String,
    val icon: ImageVector,
) {
    DASHBOARD("dashboard", "Dashboard", Icons.Outlined.Dashboard),
    DEVICES("devices", "Devices", Icons.Outlined.Devices),
    NOTIFICATIONS("notifications", "Notifications", Icons.Outlined.Notifications),
    ACTIVITY("activity", "Activity", Icons.Outlined.History),
    SETTINGS("settings", "Settings", Icons.Outlined.Settings),
}

object DwixRoutes {
    const val AUTH = "auth"
    const val DEVICE_DETAIL_ARG = "deviceId"
    const val DEVICE_DETAIL_PATTERN = "device/{$DEVICE_DETAIL_ARG}"

    fun deviceDetail(deviceId: String): String = "device/$deviceId"
}
