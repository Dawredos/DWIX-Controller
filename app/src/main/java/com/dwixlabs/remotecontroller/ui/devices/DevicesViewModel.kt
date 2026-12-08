package com.dwixlabs.remotecontroller.ui.devices

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dwixlabs.remotecontroller.domain.model.AuthState
import com.dwixlabs.remotecontroller.domain.model.AuthorizationState
import com.dwixlabs.remotecontroller.domain.model.ConnectionHistoryEntry
import com.dwixlabs.remotecontroller.domain.model.Device
import com.dwixlabs.remotecontroller.domain.model.PairingSession
import com.dwixlabs.remotecontroller.domain.repository.AuthRepository
import com.dwixlabs.remotecontroller.domain.repository.DeviceRepository
import com.dwixlabs.remotecontroller.domain.repository.PairingRepository
import com.dwixlabs.remotecontroller.domain.usecase.CancelPairingSessionUseCase
import com.dwixlabs.remotecontroller.domain.usecase.GeneratePairingCodeUseCase
import com.dwixlabs.remotecontroller.domain.usecase.JoinPairingCodeUseCase
import com.dwixlabs.remotecontroller.domain.usecase.RenameDeviceUseCase
import com.dwixlabs.remotecontroller.domain.usecase.RevokeDeviceUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class DevicesUiState(
    val devices: List<Device> = emptyList(),
    val pairingSessions: List<PairingSession> = emptyList(),
    val showRevokedDevices: Boolean = false,
    val selectedHistoryDevice: Device? = null,
    val selectedHistoryEntries: List<ConnectionHistoryEntry> = emptyList(),
    val feedbackMessage: String? = null,
    val errorMessage: String? = null,
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class DevicesViewModel @Inject constructor(
    private val authRepository: AuthRepository,
    private val deviceRepository: DeviceRepository,
    private val pairingRepository: PairingRepository,
    private val generatePairingCodeUseCase: GeneratePairingCodeUseCase,
    private val joinPairingCodeUseCase: JoinPairingCodeUseCase,
    private val cancelPairingSessionUseCase: CancelPairingSessionUseCase,
    private val renameDeviceUseCase: RenameDeviceUseCase,
    private val revokeDeviceUseCase: RevokeDeviceUseCase,
) : ViewModel() {

    private val currentUid = authRepository.authState
        .flatMapLatest { state ->
            flowOf((state as? AuthState.Authenticated)?.account?.uid)
        }

    private val devicesFlow = currentUid.flatMapLatest { uid ->
        if (uid == null) flowOf(emptyList()) else deviceRepository.observeDevices(uid)
    }

    private val sessionsFlow = currentUid.flatMapLatest { uid ->
        if (uid == null) flowOf(emptyList()) else pairingRepository.observeActivePairingSessions(uid)
    }

    private val historyDeviceFlow = MutableStateFlow<Device?>(null)
    private val historyEntriesFlow = historyDeviceFlow.flatMapLatest { device ->
        if (device == null) flowOf(emptyList()) else deviceRepository.observeConnectionHistory(device.deviceId)
    }

    private val localControls = MutableStateFlow(LocalControlsState())

    private data class LocalControlsState(
        val showRevoked: Boolean = false,
        val feedbackMessage: String? = null,
        val errorMessage: String? = null,
    )

    val uiState: StateFlow<DevicesUiState> = combine(
        devicesFlow,
        sessionsFlow,
        historyDeviceFlow,
        historyEntriesFlow,
        localControls,
    ) { devices, sessions, historyDevice, historyEntries, controls ->
        val filteredDevices = if (controls.showRevoked) {
            devices
        } else {
            devices.filter { it.authorizationState != AuthorizationState.REVOKED }
        }
        DevicesUiState(
            devices = filteredDevices,
            pairingSessions = sessions,
            showRevokedDevices = controls.showRevoked,
            selectedHistoryDevice = historyDevice,
            selectedHistoryEntries = historyEntries,
            feedbackMessage = controls.feedbackMessage,
            errorMessage = controls.errorMessage,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = DevicesUiState(),
    )

    private var cachedUid: String? = null

    init {
        viewModelScope.launch {
            currentUid.collect { uid -> cachedUid = uid }
        }
    }

    fun toggleShowRevoked() {
        localControls.update { it.copy(showRevoked = !it.showRevoked) }
    }

    fun generatePairingCode(customName: String?) {
        val uid = cachedUid ?: return
        viewModelScope.launch {
            generatePairingCodeUseCase(uid, customName).fold(
                onSuccess = { session ->
                    localControls.update {
                        it.copy(
                            feedbackMessage = "Pairing code ${session.formattedCode} generated (valid 5 min).",
                            errorMessage = null,
                        )
                    }
                },
                onFailure = { error ->
                    localControls.update { it.copy(errorMessage = error.message) }
                },
            )
        }
    }

    fun joinWithPairingCode(rawCode: String, customName: String) {
        val uid = cachedUid ?: return
        viewModelScope.launch {
            joinPairingCodeUseCase(uid, rawCode, customName).fold(
                onSuccess = { session ->
                    localControls.update {
                        it.copy(
                            feedbackMessage = "Pairing request ${session.formattedCode} saved. Complete sync when Phase 3 backend and Agent are connected.",
                            errorMessage = null,
                        )
                    }
                },
                onFailure = { error ->
                    localControls.update { it.copy(errorMessage = error.message) }
                },
            )
        }
    }

    fun cancelPairingSession(pairingId: String) {
        viewModelScope.launch {
            cancelPairingSessionUseCase(pairingId)
        }
    }

    fun renameDevice(deviceId: String, customName: String) {
        viewModelScope.launch {
            renameDeviceUseCase(deviceId, customName).fold(
                onSuccess = {
                    localControls.update { it.copy(feedbackMessage = "Device name updated.", errorMessage = null) }
                },
                onFailure = { error ->
                    localControls.update { it.copy(errorMessage = error.message) }
                },
            )
        }
    }

    fun revokeDevice(deviceId: String) {
        viewModelScope.launch {
            revokeDeviceUseCase(deviceId).fold(
                onSuccess = {
                    localControls.update { it.copy(feedbackMessage = "Device authorization revoked.", errorMessage = null) }
                },
                onFailure = { error ->
                    localControls.update { it.copy(errorMessage = error.message) }
                },
            )
        }
    }

    fun openConnectionHistory(device: Device) {
        historyDeviceFlow.value = device
    }

    fun closeConnectionHistory() {
        historyDeviceFlow.value = null
    }

    fun clearMessages() {
        localControls.update { it.copy(feedbackMessage = null, errorMessage = null) }
    }
}
