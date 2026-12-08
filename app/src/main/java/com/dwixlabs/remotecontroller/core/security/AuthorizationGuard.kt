package com.dwixlabs.remotecontroller.core.security

import com.dwixlabs.remotecontroller.core.database.DeviceEntity
import com.dwixlabs.remotecontroller.domain.model.AuthorizationState
import com.dwixlabs.remotecontroller.domain.model.CommandType
import com.dwixlabs.remotecontroller.domain.model.UserAccount

/**
 * Enforces owner-scoped device access, session validity, and command parameter validation
 * before dispatching any command or starting a WebRTC session.
 */
object AuthorizationGuard {

    fun verifyDeviceCommandAccess(
        account: UserAccount?,
        device: DeviceEntity?,
        commandType: CommandType,
        params: Map<String, String>,
        nowMillis: Long = System.currentTimeMillis(),
    ): Result<Unit> {
        if (account == null) {
            return Result.failure(SecurityException("Operator session is required."))
        }
        if (nowMillis >= account.sessionExpiresAt) {
            return Result.failure(SecurityException("Operator session has expired. Please sign in again."))
        }
        if (device == null) {
            return Result.failure(IllegalArgumentException("Target device is not registered."))
        }
        if (device.ownerUid != account.uid) {
            return Result.failure(SecurityException("Unauthorized access: device belongs to a different account."))
        }
        if (device.authorizationState != AuthorizationState.AUTHORIZED.name) {
            return Result.failure(SecurityException("Device authorization state is ${device.authorizationState}."))
        }
        if (params.size > MAX_PARAM_COUNT) {
            return Result.failure(IllegalArgumentException("Too many command parameters."))
        }
        params.forEach { (key, value) ->
            if (key.isBlank() || key.length > MAX_PARAM_KEY_LEN || value.length > MAX_PARAM_VAL_LEN) {
                return Result.failure(IllegalArgumentException("Invalid command parameter dimensions."))
            }
            if (key.any { it.isISOControl() } || value.any { it.isISOControl() }) {
                return Result.failure(IllegalArgumentException("Command parameters contain invalid control characters."))
            }
        }
        if (commandType == CommandType.START_CAMERA_STREAM || commandType == CommandType.SWITCH_CAMERA_LENS) {
            val lens = params["lens"]
            if (lens != null && lens != "FRONT" && lens != "REAR") {
                return Result.failure(IllegalArgumentException("Unsupported camera lens parameter: $lens"))
            }
        }
        return Result.success(Unit)
    }

    private const val MAX_PARAM_COUNT = 16
    private const val MAX_PARAM_KEY_LEN = 64
    private const val MAX_PARAM_VAL_LEN = 256
}
