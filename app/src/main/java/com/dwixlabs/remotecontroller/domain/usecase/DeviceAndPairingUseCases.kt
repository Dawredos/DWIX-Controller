package com.dwixlabs.remotecontroller.domain.usecase

import com.dwixlabs.remotecontroller.domain.model.PairingSession
import com.dwixlabs.remotecontroller.domain.repository.DeviceRepository
import com.dwixlabs.remotecontroller.domain.repository.PairingRepository
import javax.inject.Inject

class GeneratePairingCodeUseCase @Inject constructor(
    private val pairingRepository: PairingRepository,
) {
    suspend operator fun invoke(ownerUid: String, targetCustomName: String?): Result<PairingSession> =
        pairingRepository.generatePairingCode(ownerUid, targetCustomName)
}

class JoinPairingCodeUseCase @Inject constructor(
    private val pairingRepository: PairingRepository,
) {
    suspend operator fun invoke(
        ownerUid: String,
        rawCode: String,
        customName: String,
    ): Result<PairingSession> = pairingRepository.joinWithPairingCode(ownerUid, rawCode, customName)
}

class CancelPairingSessionUseCase @Inject constructor(
    private val pairingRepository: PairingRepository,
) {
    suspend operator fun invoke(pairingId: String): Result<Unit> =
        pairingRepository.cancelPairingSession(pairingId)
}

class RenameDeviceUseCase @Inject constructor(
    private val deviceRepository: DeviceRepository,
) {
    suspend operator fun invoke(deviceId: String, customName: String): Result<Unit> =
        deviceRepository.renameDevice(deviceId, customName)
}

class RevokeDeviceUseCase @Inject constructor(
    private val deviceRepository: DeviceRepository,
) {
    suspend operator fun invoke(deviceId: String): Result<Unit> =
        deviceRepository.revokeDevice(deviceId)
}
