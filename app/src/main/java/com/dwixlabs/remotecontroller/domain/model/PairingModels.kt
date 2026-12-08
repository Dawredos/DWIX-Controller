package com.dwixlabs.remotecontroller.domain.model

enum class PairingDirection {
    CONTROLLER_INITIATED,
    AGENT_INITIATED,
}

enum class PairingState {
    AWAITING_AGENT,
    AWAITING_BACKEND_SYNC,
    COMPLETED,
    EXPIRED,
    CANCELLED,
    FAILED,
}

data class PairingSession(
    val pairingId: String,
    val ownerUid: String,
    val formattedCode: String,
    val qrUri: String,
    val direction: PairingDirection,
    val state: PairingState,
    val targetCustomName: String? = null,
    val createdAt: Long,
    val expiresAt: Long,
    val linkedDeviceId: String? = null,
    val failureReason: String? = null,
) {
    fun isExpiredAt(nowMillis: Long): Boolean = nowMillis >= expiresAt
}
