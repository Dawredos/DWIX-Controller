package com.dwixlabs.remotecontroller.domain.model

enum class CommandType {
    SYNC_STATUS,
    REQUEST_LOCATION,
    SYNC_NOTIFICATIONS,
    SYNC_GALLERY,
    START_SCREEN_SHARE,
    START_CAMERA_STREAM,
    SWITCH_CAMERA_LENS,
    START_MICROPHONE_STREAM,
    TERMINATE_SESSION,
    REVOKE_DEVICE,
}

enum class CommandStatus(val isTerminal: Boolean) {
    PENDING(false),
    DELIVERED(false),
    ACCEPTED(false),
    EXECUTING(false),
    COMPLETED(true),
    FAILED(true),
    CANCELLED(true),
    EXPIRED(true),
}

data class RemoteCommand(
    val commandId: String,
    val targetDeviceId: String,
    val commandType: CommandType,
    val createdAt: Long,
    val updatedAt: Long,
    val expiresAt: Long,
    val status: CommandStatus,
    val responseSummary: String? = null,
    val errorCode: String? = null,
    val errorMessage: String? = null,
) {
    init {
        require(commandId.isNotBlank()) { "commandId must not be blank" }
        require(targetDeviceId.isNotBlank()) { "targetDeviceId must not be blank" }
    }
}
