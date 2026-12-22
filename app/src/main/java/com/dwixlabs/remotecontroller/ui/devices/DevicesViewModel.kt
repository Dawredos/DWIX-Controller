package com.dwixlabs.remotecontroller.ui.devices

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dwixlabs.remotecontroller.domain.model.AuthState
import com.dwixlabs.remotecontroller.domain.model.AuthorizationState
import com.dwixlabs.remotecontroller.domain.model.ConnectionHistoryEntry
import com.dwixlabs.remotecontroller.domain.model.Device
import com.dwixlabs.remotecontroller.domain.repository.AuthRepository
import com.dwixlabs.remotecontroller.domain.repository.DeviceRepository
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
) : ViewModel() {

    private val currentUid = authRepository.authState
        .flatMapLatest { state ->
            flowOf((state as? AuthState.Authenticated)?.account?.uid)
        }

    private val devicesFlow = currentUid.flatMapLatest { uid ->
        if (uid == null) flowOf(emptyList()) else deviceRepository.observeDevices(uid)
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
        historyDeviceFlow,
        historyEntriesFlow,
        localControls,
    ) { devices, historyDevice, historyEntries, controls ->
        val filteredDevices = if (controls.showRevoked) {
            devices
        } else {
            devices.filter { it.authorizationState != AuthorizationState.REVOKED }
        }
        DevicesUiState(
            devices = filteredDevices,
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

    fun toggleShowRevoked() {
        localControls.update { it.copy(showRevoked = !it.showRevoked) }
    }

    fun renameDevice(deviceId: String, customName: String) {
        viewModelScope.launch {
            deviceRepository.renameDevice(deviceId, customName).fold(
                onSuccess = {
                    localControls.update { it.copy(feedbackMessage = "Nama diperbarui.", errorMessage = null) }
                },
                onFailure = { error ->
                    localControls.update { it.copy(errorMessage = error.message) }
                },
            )
        }
    }

    fun revokeDevice(deviceId: String) {
        viewModelScope.launch {
            deviceRepository.revokeDevice(deviceId).fold(
                onSuccess = {
                    localControls.update { it.copy(feedbackMessage = "Perangkat diblokir.", errorMessage = null) }
                },
                onFailure = { error ->
                    localControls.update { it.copy(errorMessage = error.message) }
                },
            )
        }
    }

    /** Jeda perangkat yang sudah terhubung/terpairing: pairing tetap ada, perintah & sync berhenti sementara. */
    fun pauseDevice(deviceId: String) {
        viewModelScope.launch {
            deviceRepository.pauseDevice(deviceId).fold(
                onSuccess = {
                    localControls.update { it.copy(feedbackMessage = "Perangkat dijeda.", errorMessage = null) }
                },
                onFailure = { error ->
                    localControls.update { it.copy(errorMessage = error.message) }
                },
            )
        }
    }

    /** Lanjutkan kembali perangkat yang sebelumnya dijeda. */
    fun resumeDevice(deviceId: String) {
        viewModelScope.launch {
            deviceRepository.resumeDevice(deviceId).fold(
                onSuccess = {
                    localControls.update { it.copy(feedbackMessage = "Perangkat dilanjutkan.", errorMessage = null) }
                },
                onFailure = { error ->
                    localControls.update { it.copy(errorMessage = error.message) }
                },
            )
        }
    }

    /** Hapus permanen perangkat ini dari Controller. Perangkat harus dipasangkan ulang untuk muncul lagi. */
    fun deleteDevice(deviceId: String) {
        viewModelScope.launch {
            deviceRepository.deleteDevice(deviceId).fold(
                onSuccess = {
                    localControls.update { it.copy(feedbackMessage = "Perangkat dihapus.", errorMessage = null) }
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
