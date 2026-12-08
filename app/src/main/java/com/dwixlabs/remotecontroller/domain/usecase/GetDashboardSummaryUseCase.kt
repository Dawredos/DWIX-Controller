package com.dwixlabs.remotecontroller.domain.usecase

import com.dwixlabs.remotecontroller.domain.model.AuthorizationState
import com.dwixlabs.remotecontroller.domain.model.DashboardSummary
import com.dwixlabs.remotecontroller.domain.model.Device
import com.dwixlabs.remotecontroller.domain.model.OverallConnectionStatus
import javax.inject.Inject

class GetDashboardSummaryUseCase @Inject constructor() {
    operator fun invoke(
        devices: List<Device>,
        isBackendConnected: Boolean,
    ): DashboardSummary {
        val authorizedDevices = devices.filter { it.authorizationState != AuthorizationState.REVOKED }
        val total = authorizedDevices.size
        val online = authorizedDevices.count { it.isOnline }
        val offline = total - online
        val attention = authorizedDevices.count { it.requiresAttention }

        val recentlyActive = authorizedDevices
            .sortedByDescending { it.lastOnlineAt ?: it.lastSyncAt ?: it.pairedAt }
            .take(5)

        val overallStatus = when {
            total == 0 -> OverallConnectionStatus.NO_DEVICES
            !isBackendConnected -> OverallConnectionStatus.BACKEND_LOCAL_ONLY
            online == total -> OverallConnectionStatus.ALL_CONNECTED
            online > 0 -> OverallConnectionStatus.PARTIALLY_CONNECTED
            else -> OverallConnectionStatus.ALL_OFFLINE
        }

        return DashboardSummary(
            totalRegisteredDevices = total,
            onlineDevices = online,
            offlineDevices = offline,
            attentionRequiredDevices = attention,
            recentlyActiveDevices = recentlyActive,
            overallConnectionStatus = overallStatus,
        )
    }
}
