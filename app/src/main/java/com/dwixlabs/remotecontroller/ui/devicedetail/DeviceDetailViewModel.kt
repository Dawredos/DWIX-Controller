package com.dwixlabs.remotecontroller.ui.devicedetail

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dwixlabs.remotecontroller.core.webrtc.DwixWebRtcClient
import com.dwixlabs.remotecontroller.domain.model.CameraLens
import com.dwixlabs.remotecontroller.domain.model.CommandType
import com.dwixlabs.remotecontroller.domain.model.Device
import com.dwixlabs.remotecontroller.domain.model.DeviceLocation
import com.dwixlabs.remotecontroller.domain.model.DeviceNotification
import com.dwixlabs.remotecontroller.domain.model.RemoteCommand
import com.dwixlabs.remotecontroller.domain.model.RemoteMediaItem
import com.dwixlabs.remotecontroller.domain.model.RemoteMediaSession
import com.dwixlabs.remotecontroller.domain.model.StreamQualityProfile
import com.dwixlabs.remotecontroller.domain.repository.CommandRepository
import com.dwixlabs.remotecontroller.domain.repository.DeviceRepository
import com.dwixlabs.remotecontroller.domain.repository.LocationRepository
import com.dwixlabs.remotecontroller.domain.repository.NotificationRepository
import com.dwixlabs.remotecontroller.domain.repository.RemoteMediaRepository
import com.dwixlabs.remotecontroller.domain.repository.RemoteSessionRepository
import com.dwixlabs.remotecontroller.ui.navigation.DwixRoutes
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class DeviceDetailUiState(
    val device: Device? = null,
    val notifications: List<DeviceNotification> = emptyList(),
    val latestLocation: DeviceLocation? = null,
    val locationHistory: List<DeviceLocation> = emptyList(),
    val commands: List<RemoteCommand> = emptyList(),
    val media: List<RemoteMediaItem> = emptyList(),
    val mediaSession: RemoteMediaSession = RemoteMediaSession(),
    val actionMessage: String? = null,
)

@HiltViewModel
class DeviceDetailViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    deviceRepository: DeviceRepository,
    private val notificationRepository: NotificationRepository,
    locationRepository: LocationRepository,
    private val commandRepository: CommandRepository,
    remoteMediaRepository: RemoteMediaRepository,
    private val remoteSessionRepository: RemoteSessionRepository,
    val webRtcClient: DwixWebRtcClient,
) : ViewModel() {

    private val deviceId: String = checkNotNull(savedStateHandle[DwixRoutes.DEVICE_DETAIL_ARG])
    private val messageFlow = MutableStateFlow<String?>(null)

    val uiState: StateFlow<DeviceDetailUiState> = combine(
        deviceRepository.observeDevice(deviceId),
        notificationRepository.observeNotifications(deviceId),
        locationRepository.observeLatestLocation(deviceId),
        locationRepository.observeLocationHistory(deviceId),
        commandRepository.observeCommands(deviceId),
        remoteMediaRepository.observeMedia(deviceId),
        remoteSessionRepository.sessionState,
        messageFlow,
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        DeviceDetailUiState(
            device = values[0] as Device?,
            notifications = values[1] as List<DeviceNotification>,
            latestLocation = values[2] as DeviceLocation?,
            locationHistory = values[3] as List<DeviceLocation>,
            commands = values[4] as List<RemoteCommand>,
            media = values[5] as List<RemoteMediaItem>,
            mediaSession = values[6] as RemoteMediaSession,
            actionMessage = values[7] as String?,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = DeviceDetailUiState(),
    )

    fun queueCommand(commandType: CommandType) {
        viewModelScope.launch {
            commandRepository.queueCommand(deviceId, commandType).fold(
                onSuccess = { cmd ->
                    messageFlow.value = "Command ${cmd.commandType.name} -> ${cmd.status.name}."
                },
                onFailure = { error ->
                    messageFlow.value = error.message
                },
            )
        }
    }

    fun markNotificationRead(notificationId: String) {
        viewModelScope.launch {
            notificationRepository.markAsRead(notificationId)
        }
    }

    fun startScreenMirroring(quality: StreamQualityProfile) {
        viewModelScope.launch {
            remoteSessionRepository.startScreenMirroring(deviceId, quality)
                .onFailure { messageFlow.value = it.message }
        }
    }

    fun startCameraStream(lens: CameraLens, quality: StreamQualityProfile) {
        viewModelScope.launch {
            remoteSessionRepository.startCameraStream(deviceId, lens, quality)
                .onFailure { messageFlow.value = it.message }
        }
    }

    fun startMicrophoneStream() {
        viewModelScope.launch {
            remoteSessionRepository.startMicrophoneStream(deviceId)
                .onFailure { messageFlow.value = it.message }
        }
    }

    fun setRemoteAudioMuted(muted: Boolean) {
        remoteSessionRepository.setRemoteAudioMuted(muted)
    }

    fun switchCameraLens(lens: CameraLens) {
        viewModelScope.launch {
            remoteSessionRepository.switchCameraLens(lens)
                .onFailure { messageFlow.value = it.message }
        }
    }

    fun updateStreamQuality(quality: StreamQualityProfile) {
        viewModelScope.launch {
            remoteSessionRepository.updateQuality(quality)
        }
    }

    fun endMediaSession() {
        viewModelScope.launch {
            remoteSessionRepository.endSession()
        }
    }

    fun clearMessage() {
        messageFlow.value = null
    }
}
