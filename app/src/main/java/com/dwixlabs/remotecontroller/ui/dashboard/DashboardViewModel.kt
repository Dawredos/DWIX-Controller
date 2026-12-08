package com.dwixlabs.remotecontroller.ui.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dwixlabs.remotecontroller.domain.model.AuthState
import com.dwixlabs.remotecontroller.domain.model.DashboardSummary
import com.dwixlabs.remotecontroller.domain.model.Device
import com.dwixlabs.remotecontroller.domain.model.MonitoringMode
import com.dwixlabs.remotecontroller.domain.model.OverallConnectionStatus
import com.dwixlabs.remotecontroller.domain.repository.AuthRepository
import com.dwixlabs.remotecontroller.domain.repository.DeviceRepository
import com.dwixlabs.remotecontroller.domain.repository.PreferencesRepository
import com.dwixlabs.remotecontroller.domain.usecase.GetDashboardSummaryUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

data class DashboardUiState(
    val summary: DashboardSummary = DashboardSummary(
        totalRegisteredDevices = 0,
        onlineDevices = 0,
        offlineDevices = 0,
        attentionRequiredDevices = 0,
        recentlyActiveDevices = emptyList(),
        overallConnectionStatus = OverallConnectionStatus.NO_DEVICES,
    ),
    val allAuthorizedDevices: List<Device> = emptyList(),
    val monitoringMode: MonitoringMode = MonitoringMode.BALANCED,
    val isFirebaseConfigured: Boolean = false,
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class DashboardViewModel @Inject constructor(
    authRepository: AuthRepository,
    deviceRepository: DeviceRepository,
    preferencesRepository: PreferencesRepository,
    private val getDashboardSummaryUseCase: GetDashboardSummaryUseCase,
) : ViewModel() {

    private val devicesFlow = authRepository.authState.flatMapLatest { state ->
        when (state) {
            is AuthState.Authenticated -> deviceRepository.observeDevices(state.account.uid)
            else -> flowOf(emptyList())
        }
    }

    val uiState: StateFlow<DashboardUiState> = combine(
        devicesFlow,
        preferencesRepository.preferences,
    ) { devices, prefs ->
        val summary = getDashboardSummaryUseCase(
            devices = devices,
            isBackendConnected = authRepository.isFirebaseConfigured,
        )
        DashboardUiState(
            summary = summary,
            allAuthorizedDevices = summary.recentlyActiveDevices,
            monitoringMode = prefs.monitoringMode,
            isFirebaseConfigured = authRepository.isFirebaseConfigured,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = DashboardUiState(isFirebaseConfigured = authRepository.isFirebaseConfigured),
    )
}
