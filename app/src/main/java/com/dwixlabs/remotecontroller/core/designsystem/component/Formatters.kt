package com.dwixlabs.remotecontroller.core.designsystem.component

import com.dwixlabs.remotecontroller.domain.model.ChargingState
import com.dwixlabs.remotecontroller.domain.model.NetworkConnectivity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object DwixFormatters {
    private val dateTimeFormat = SimpleDateFormat("MMM d, HH:mm", Locale.getDefault())

    fun formatTimestamp(epochMillis: Long?): String {
        if (epochMillis == null) return "Never synced"
        val diff = System.currentTimeMillis() - epochMillis
        return when {
            diff < 60_000L -> "Just now"
            diff < 3_600_000L -> "${diff / 60_000L}m ago"
            diff < 86_400_000L -> "${diff / 3_600_000L}h ago"
            else -> synchronized(dateTimeFormat) { dateTimeFormat.format(Date(epochMillis)) }
        }
    }

    fun formatFullDateTime(epochMillis: Long?): String {
        if (epochMillis == null) return "Unavailable"
        return synchronized(dateTimeFormat) { dateTimeFormat.format(Date(epochMillis)) }
    }

    fun formatBytes(bytes: Long?): String {
        if (bytes == null || bytes < 0) return "Unavailable"
        val gb = bytes / (1024.0 * 1024.0 * 1024.0)
        return String.format(Locale.getDefault(), "%.1f GB", gb)
    }

    fun formatUptime(uptimeMillis: Long?): String {
        if (uptimeMillis == null || uptimeMillis < 0) return "Unavailable"
        val totalMinutes = uptimeMillis / 60_000L
        val days = totalMinutes / (60 * 24)
        val hours = (totalMinutes % (60 * 24)) / 60
        val mins = totalMinutes % 60
        return when {
            days > 0 -> "${days}d ${hours}h ${mins}m"
            hours > 0 -> "${hours}h ${mins}m"
            else -> "${mins}m"
        }
    }

    fun formatCharging(state: ChargingState): String = when (state) {
        ChargingState.CHARGING -> "Charging"
        ChargingState.DISCHARGING -> "Discharging"
        ChargingState.FULL -> "Full"
        ChargingState.UNKNOWN -> "Unknown"
    }

    fun formatNetwork(connectivity: NetworkConnectivity): String = when (connectivity) {
        NetworkConnectivity.WIFI -> "Wi-Fi"
        NetworkConnectivity.CELLULAR -> "Cellular"
        NetworkConnectivity.ETHERNET -> "Ethernet"
        NetworkConnectivity.NONE -> "Disconnected"
        NetworkConnectivity.UNKNOWN -> "Unknown"
    }
}
