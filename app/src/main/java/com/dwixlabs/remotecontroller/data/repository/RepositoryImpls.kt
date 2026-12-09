package com.dwixlabs.remotecontroller.data.repository

import android.content.Context
import com.dwixlabs.remotecontroller.BuildConfig
import com.dwixlabs.remotecontroller.core.database.CommandDao
import com.dwixlabs.remotecontroller.core.database.CommandEntity
import com.dwixlabs.remotecontroller.core.database.ConnectionHistoryEntity
import com.dwixlabs.remotecontroller.core.database.DeviceDao
import com.dwixlabs.remotecontroller.core.database.LocationDao
import com.dwixlabs.remotecontroller.core.database.NotificationDao
import com.dwixlabs.remotecontroller.core.database.PairingSessionDao
import com.dwixlabs.remotecontroller.core.database.PairingSessionEntity
import com.dwixlabs.remotecontroller.core.datastore.UserPreferencesDataStore
import com.dwixlabs.remotecontroller.core.network.DwixApiService
import com.dwixlabs.remotecontroller.core.network.DwixWebSocketClient
import com.dwixlabs.remotecontroller.core.network.WebSocketConnectionState
import com.dwixlabs.remotecontroller.core.network.protocol.CommandRequestEnvelopeDto
import com.dwixlabs.remotecontroller.core.network.protocol.DevicePatchRequestDto
import com.dwixlabs.remotecontroller.core.network.protocol.PairingCodeGenerator
import com.dwixlabs.remotecontroller.core.network.protocol.PairingConfirmRequestDto
import com.dwixlabs.remotecontroller.core.network.protocol.PairingSessionCreateRequestDto
import com.dwixlabs.remotecontroller.core.network.protocol.ProtocolConstants
import com.dwixlabs.remotecontroller.core.security.AuthorizationGuard
import com.dwixlabs.remotecontroller.core.security.InputValidator
import com.dwixlabs.remotecontroller.core.security.KeystoreCryptoManager
import com.dwixlabs.remotecontroller.data.mapper.toDomain
import com.dwixlabs.remotecontroller.data.remote.FirestoreRemoteDataSource
import com.dwixlabs.remotecontroller.domain.model.AuthState
import com.dwixlabs.remotecontroller.domain.model.AuthorizationState
import com.dwixlabs.remotecontroller.domain.model.CommandStatus
import com.dwixlabs.remotecontroller.domain.model.CommandType
import com.dwixlabs.remotecontroller.domain.model.ConnectionEventType
import com.dwixlabs.remotecontroller.domain.model.ConnectionHistoryEntry
import com.dwixlabs.remotecontroller.domain.model.Device
import com.dwixlabs.remotecontroller.domain.model.DeviceLocation
import com.dwixlabs.remotecontroller.domain.model.DeviceNotification
import com.dwixlabs.remotecontroller.domain.model.MonitoringMode
import com.dwixlabs.remotecontroller.domain.model.PairingDirection
import com.dwixlabs.remotecontroller.domain.model.PairingSession
import com.dwixlabs.remotecontroller.domain.model.PairingState
import com.dwixlabs.remotecontroller.domain.model.RemoteCommand
import com.dwixlabs.remotecontroller.domain.model.ThemePreference
import com.dwixlabs.remotecontroller.domain.model.UserAccount
import com.dwixlabs.remotecontroller.domain.model.UserPreferences
import com.dwixlabs.remotecontroller.domain.repository.AuthRepository
import com.dwixlabs.remotecontroller.domain.repository.CommandRepository
import com.dwixlabs.remotecontroller.domain.repository.DeviceRepository
import com.dwixlabs.remotecontroller.domain.repository.LocationRepository
import com.dwixlabs.remotecontroller.domain.repository.NotificationRepository
import com.dwixlabs.remotecontroller.domain.repository.PairingRepository
import com.dwixlabs.remotecontroller.domain.repository.PreferencesRepository
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AuthRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    private val preferencesDataStore: UserPreferencesDataStore,
    private val cryptoManager: KeystoreCryptoManager,
) : AuthRepository {

    override val isFirebaseConfigured: Boolean
        get() = BuildConfig.FIREBASE_CONFIGURED && FirebaseApp.getApps(context).isNotEmpty()

    override val authState: Flow<AuthState> = preferencesDataStore.cachedSession.map { account ->
        if (account != null) AuthState.Authenticated(account) else AuthState.SignedOut
    }

    override suspend fun signIn(email: String, password: String): Result<Unit> {
        val emailCheck = InputValidator.validateEmail(email)
        if (emailCheck is InputValidator.ValidationResult.Invalid) {
            return Result.failure(IllegalArgumentException(emailCheck.message))
        }
        val passwordCheck = InputValidator.validatePassword(password)
        if (passwordCheck is InputValidator.ValidationResult.Invalid) {
            return Result.failure(IllegalArgumentException(passwordCheck.message))
        }

        val cleanEmail = email.trim().lowercase()
        val now = System.currentTimeMillis()
        val expiresAt = now + SESSION_TTL_MILLIS

        if (isFirebaseConfigured) {
            return runCatching {
                val result = FirebaseAuth.getInstance()
                    .signInWithEmailAndPassword(cleanEmail, password)
                    .await()
                val user = requireNotNull(result.user) { "Firebase returned null user" }
                preferencesDataStore.saveSession(
                    UserAccount(
                        uid = user.uid,
                        email = user.email ?: cleanEmail,
                        displayLabel = user.displayName ?: cleanEmail.substringBefore('@'),
                        isLocalSessionOnly = false,
                        sessionCreatedAt = now,
                        sessionExpiresAt = expiresAt,
                    ),
                )
            }
        }

        val localUid = "local_${cryptoManager.sha256Hex(cleanEmail).take(20)}"
        preferencesDataStore.saveSession(
            UserAccount(
                uid = localUid,
                email = cleanEmail,
                displayLabel = cleanEmail.substringBefore('@'),
                isLocalSessionOnly = true,
                sessionCreatedAt = now,
                sessionExpiresAt = expiresAt,
            ),
        )
        return Result.success(Unit)
    }

    override suspend fun register(email: String, password: String, displayLabel: String): Result<Unit> {
        val emailCheck = InputValidator.validateEmail(email)
        if (emailCheck is InputValidator.ValidationResult.Invalid) {
            return Result.failure(IllegalArgumentException(emailCheck.message))
        }
        val passwordCheck = InputValidator.validatePassword(password)
        if (passwordCheck is InputValidator.ValidationResult.Invalid) {
            return Result.failure(IllegalArgumentException(passwordCheck.message))
        }

        val cleanEmail = email.trim().lowercase()
        val cleanLabel = displayLabel.trim().ifBlank { cleanEmail.substringBefore('@') }
        val now = System.currentTimeMillis()
        val expiresAt = now + SESSION_TTL_MILLIS

        if (isFirebaseConfigured) {
            return runCatching {
                val result = FirebaseAuth.getInstance()
                    .createUserWithEmailAndPassword(cleanEmail, password)
                    .await()
                val user = requireNotNull(result.user) { "Firebase returned null user" }
                preferencesDataStore.saveSession(
                    UserAccount(
                        uid = user.uid,
                        email = user.email ?: cleanEmail,
                        displayLabel = cleanLabel,
                        isLocalSessionOnly = false,
                        sessionCreatedAt = now,
                        sessionExpiresAt = expiresAt,
                    ),
                )
            }
        }

        val localUid = "local_${cryptoManager.sha256Hex(cleanEmail).take(20)}"
        preferencesDataStore.saveSession(
            UserAccount(
                uid = localUid,
                email = cleanEmail,
                displayLabel = cleanLabel,
                isLocalSessionOnly = true,
                sessionCreatedAt = now,
                sessionExpiresAt = expiresAt,
            ),
        )
        return Result.success(Unit)
    }

    override suspend fun signOut() {
        if (isFirebaseConfigured) {
            runCatching { FirebaseAuth.getInstance().signOut() }
        }
        preferencesDataStore.clearSession()
    }

    companion object {
        private const val SESSION_TTL_MILLIS = 24 * 60 * 60 * 1000L
    }
}

@Singleton
class DeviceRepositoryImpl @Inject constructor(
    private val deviceDao: DeviceDao,
    private val firestoreRemoteDataSource: FirestoreRemoteDataSource,
    private val apiService: DwixApiService,
    private val webSocketClient: DwixWebSocketClient,
) : DeviceRepository {

    override fun observeDevices(ownerUid: String): Flow<List<Device>> =
        deviceDao.observeDevices(ownerUid).map { list -> list.map { it.toDomain() } }

    override fun observeDevice(deviceId: String): Flow<Device?> =
        deviceDao.observeDevice(deviceId).map { it?.toDomain() }

    override fun observeConnectionHistory(deviceId: String): Flow<List<ConnectionHistoryEntry>> =
        deviceDao.observeConnectionHistory(deviceId).map { list -> list.map { it.toDomain() } }

    override suspend fun renameDevice(deviceId: String, customName: String): Result<Unit> {
        val validation = InputValidator.validateDeviceName(customName)
        if (validation is InputValidator.ValidationResult.Invalid) {
            return Result.failure(IllegalArgumentException(validation.message))
        }
        val cleanName = customName.trim()
        val device = deviceDao.getDevice(deviceId)
        deviceDao.updateCustomName(deviceId, cleanName)
        if (device != null) {
            firestoreRemoteDataSource.upsertDeviceName(device.ownerUid, deviceId, cleanName)
            if (webSocketClient.isGatewayConfigured()) {
                runCatching { apiService.updateDevice(deviceId, DevicePatchRequestDto(customName = cleanName)) }
            }
        }
        return Result.success(Unit)
    }

    override suspend fun revokeDevice(deviceId: String): Result<Unit> {
        val device = deviceDao.getDevice(deviceId)
            ?: return Result.failure(IllegalArgumentException("Device not found."))
        val now = System.currentTimeMillis()
        deviceDao.updateAuthorizationState(deviceId, AuthorizationState.REVOKED.name)
        deviceDao.insertConnectionEvent(
            ConnectionHistoryEntity(
                eventId = UUID.randomUUID().toString(),
                deviceId = device.deviceId,
                eventType = ConnectionEventType.REVOKED.name,
                summary = "Device authorization revoked by Controller.",
                timestamp = now,
            ),
        )
        firestoreRemoteDataSource.markDeviceRevoked(device.ownerUid, deviceId, now)
        if (webSocketClient.isGatewayConfigured()) {
            runCatching { apiService.revokeDevice(deviceId) }
        }
        return Result.success(Unit)
    }
}

@Singleton
class PairingRepositoryImpl @Inject constructor(
    private val pairingSessionDao: PairingSessionDao,
    private val pairingCodeGenerator: PairingCodeGenerator,
    private val cryptoManager: KeystoreCryptoManager,
    private val apiService: DwixApiService,
    private val webSocketClient: DwixWebSocketClient,
) : PairingRepository {

    override fun observeActivePairingSessions(ownerUid: String): Flow<List<PairingSession>> =
        pairingSessionDao.observeSessions(ownerUid).map { list ->
            val now = System.currentTimeMillis()
            list.map { entity ->
                val domain = entity.toDomain()
                if (
                    (domain.state == PairingState.AWAITING_AGENT || domain.state == PairingState.AWAITING_BACKEND_SYNC) &&
                    domain.isExpiredAt(now)
                ) {
                    domain.copy(state = PairingState.EXPIRED)
                } else {
                    domain
                }
            }
        }

    override suspend fun generatePairingCode(
        ownerUid: String,
        targetCustomName: String?,
    ): Result<PairingSession> {
        val nameCheck = InputValidator.validateDeviceName(targetCustomName.orEmpty(), allowBlank = true)
        if (nameCheck is InputValidator.ValidationResult.Invalid) {
            return Result.failure(IllegalArgumentException(nameCheck.message))
        }

        val now = System.currentTimeMillis()
        pairingSessionDao.markExpiredSessions(now)

        val pairingId = UUID.randomUUID().toString()
        val formattedCode = pairingCodeGenerator.generateFormattedCode()
        val normalizedCode = InputValidator.normalizePairingCode(formattedCode)
        val codeHash = cryptoManager.sha256Hex(normalizedCode)
        val qrUri = pairingCodeGenerator.buildPairingUri(pairingId, formattedCode, ownerUid)
        val expiresAt = now + ProtocolConstants.PAIRING_TTL_MILLIS
        val cleanTargetName = targetCustomName?.trim()?.ifBlank { null }

        if (webSocketClient.isGatewayConfigured()) {
            runCatching {
                apiService.createPairingSession(
                    PairingSessionCreateRequestDto(
                        pairingId = pairingId,
                        pairingCodeHash = codeHash,
                        controllerNonce = UUID.randomUUID().toString(),
                        targetCustomName = cleanTargetName,
                        createdAt = now,
                        expiresAt = expiresAt,
                    ),
                )
            }
        }

        val entity = PairingSessionEntity(
            pairingId = pairingId,
            ownerUid = ownerUid,
            formattedCode = formattedCode,
            codeHash = codeHash,
            qrUri = qrUri,
            direction = PairingDirection.CONTROLLER_INITIATED.name,
            state = PairingState.AWAITING_AGENT.name,
            targetCustomName = cleanTargetName,
            createdAt = now,
            expiresAt = expiresAt,
            linkedDeviceId = null,
            failureReason = null,
        )
        pairingSessionDao.upsertSession(entity)
        return Result.success(entity.toDomain())
    }

    override suspend fun joinWithPairingCode(
        ownerUid: String,
        rawCode: String,
        customName: String,
    ): Result<PairingSession> {
        val codeValidation = InputValidator.validatePairingCode(rawCode)
        if (codeValidation is InputValidator.ValidationResult.Invalid) {
            return Result.failure(IllegalArgumentException(codeValidation.message))
        }
        val nameValidation = InputValidator.validateDeviceName(customName, allowBlank = true)
        if (nameValidation is InputValidator.ValidationResult.Invalid) {
            return Result.failure(IllegalArgumentException(nameValidation.message))
        }

        val now = System.currentTimeMillis()
        pairingSessionDao.markExpiredSessions(now)

        val normalized = InputValidator.normalizePairingCode(rawCode)
        val formatted = InputValidator.formatPairingCode(normalized)
        val pairingId = UUID.randomUUID().toString()
        val qrUri = pairingCodeGenerator.buildPairingUri(pairingId, formatted, ownerUid)
        val expiresAt = now + ProtocolConstants.PAIRING_TTL_MILLIS
        val cleanName = customName.trim().ifBlank { "Paired Agent" }

        var finalState = PairingState.AWAITING_BACKEND_SYNC
        var linkedId: String? = null
        var failureReason: String? = null

        if (webSocketClient.isGatewayConfigured()) {
            runCatching {
                apiService.confirmPairing(
                    PairingConfirmRequestDto(
                        pairingCode = normalized,
                        customName = cleanName,
                    ),
                )
            }.onSuccess { response ->
                if (response.isSuccessful && response.body() != null) {
                    finalState = PairingState.COMPLETED
                    linkedId = response.body()?.deviceId
                } else {
                    failureReason = "Backend rejected pairing code (${response.code()})."
                    finalState = PairingState.FAILED
                }
            }
        }

        val entity = PairingSessionEntity(
            pairingId = pairingId,
            ownerUid = ownerUid,
            formattedCode = formatted,
            codeHash = cryptoManager.sha256Hex(normalized),
            qrUri = qrUri,
            direction = PairingDirection.AGENT_INITIATED.name,
            state = finalState.name,
            targetCustomName = customName.trim().ifBlank { null },
            createdAt = now,
            expiresAt = expiresAt,
            linkedDeviceId = linkedId,
            failureReason = failureReason,
        )
        pairingSessionDao.upsertSession(entity)
        return Result.success(entity.toDomain())
    }

    override suspend fun cancelPairingSession(pairingId: String): Result<Unit> {
        pairingSessionDao.updateState(pairingId, PairingState.CANCELLED.name)
        return Result.success(Unit)
    }
}

@Singleton
class CommandRepositoryImpl @Inject constructor(
    private val commandDao: CommandDao,
    private val deviceDao: DeviceDao,
    private val preferencesDataStore: UserPreferencesDataStore,
    private val apiService: DwixApiService,
    private val webSocketClient: DwixWebSocketClient,
    private val json: Json,
) : CommandRepository {

    override fun observeCommands(deviceId: String?): Flow<List<RemoteCommand>> =
        if (deviceId == null) {
            commandDao.observeAllCommands().map { list -> list.map { it.toDomain() } }
        } else {
            commandDao.observeDeviceCommands(deviceId).map { list -> list.map { it.toDomain() } }
        }

    override suspend fun queueCommand(
        targetDeviceId: String,
        commandType: CommandType,
        params: Map<String, String>,
    ): Result<RemoteCommand> {
        if (targetDeviceId.isBlank()) {
            return Result.failure(IllegalArgumentException("Target device ID is required."))
        }
        val now = System.currentTimeMillis()
        val device = deviceDao.getDevice(targetDeviceId)
        val session = preferencesDataStore.cachedSession.first()

        AuthorizationGuard.verifyDeviceCommandAccess(
            account = session,
            device = device,
            commandType = commandType,
            params = params,
            nowMillis = now,
        ).onFailure { return Result.failure(it) }

        val validDevice = requireNotNull(device)
        val validSession = requireNotNull(session)
        val expiresAt = now + ProtocolConstants.DEFAULT_COMMAND_TTL_MILLIS
        val commandId = UUID.randomUUID().toString()

        var status = CommandStatus.PENDING
        var summary = "Queued locally; awaiting backend gateway & Agent confirmation."
        var errorCode: String? = null
        var errorMessage: String? = null

        val envelope = CommandRequestEnvelopeDto(
            commandId = commandId,
            targetDeviceId = targetDeviceId,
            issuedByUid = validSession.uid.ifBlank { validDevice.ownerUid },
            commandType = commandType.name,
            params = params,
            createdAt = now,
            expiresAt = expiresAt,
            idempotencyKey = commandId,
        )

        if (webSocketClient.connectionState.value == WebSocketConnectionState.CONNECTED) {
            val sent = webSocketClient.sendFrame("COMMAND_DISPATCH", json.encodeToString(envelope))
            if (sent) {
                status = CommandStatus.DELIVERED
                summary = "Dispatched over WebSocket; awaiting Agent acceptance."
            }
        } else if (webSocketClient.isGatewayConfigured()) {
            runCatching { apiService.dispatchCommand(targetDeviceId, envelope) }
                .onSuccess { response ->
                    if (response.isSuccessful) {
                        status = CommandStatus.DELIVERED
                        summary = "Dispatched via HTTPS gateway; awaiting Agent acceptance."
                    } else {
                        status = CommandStatus.FAILED
                        errorCode = "HTTP_${response.code()}"
                        val rejectedMessage = "Gateway rejected command (${response.code()})."
                        errorMessage = rejectedMessage
                        summary = rejectedMessage
                    }
                }
                .onFailure { err ->
                    errorCode = "NETWORK_ERROR"
                    errorMessage = err.message
                    summary = "Gateway unreachable; retained locally as PENDING."
                }
        }

        val entity = CommandEntity(
            commandId = commandId,
            targetDeviceId = targetDeviceId,
            commandType = commandType.name,
            createdAt = now,
            updatedAt = now,
            expiresAt = expiresAt,
            status = status.name,
            responseSummary = summary,
            errorCode = errorCode,
            errorMessage = errorMessage,
        )
        commandDao.upsertCommand(entity)
        return Result.success(entity.toDomain())
    }

    override suspend fun cancelCommand(commandId: String): Result<Unit> {
        commandDao.updateStatus(commandId, CommandStatus.CANCELLED.name, System.currentTimeMillis())
        return Result.success(Unit)
    }

    override suspend fun expireStaleCommands() {
        val now = System.currentTimeMillis()
        commandDao.markExpiredCommands(now)
        commandDao.pruneOldTerminalCommands(now - SEVEN_DAYS_MILLIS)
    }

    companion object {
        private const val SEVEN_DAYS_MILLIS = 7 * 24 * 60 * 60 * 1000L
    }
}

@Singleton
class NotificationRepositoryImpl @Inject constructor(
    private val notificationDao: NotificationDao,
) : NotificationRepository {

    override fun observeNotifications(deviceId: String?): Flow<List<DeviceNotification>> =
        if (deviceId == null) {
            notificationDao.observeAll().map { list -> list.map { it.toDomain() } }
        } else {
            notificationDao.observeByDevice(deviceId).map { list -> list.map { it.toDomain() } }
        }

    override suspend fun markAsRead(notificationId: String): Result<Unit> {
        notificationDao.markAsRead(notificationId)
        return Result.success(Unit)
    }

    override suspend fun markAllAsRead(deviceId: String?): Result<Unit> {
        notificationDao.markAllAsRead(deviceId)
        return Result.success(Unit)
    }
}

@Singleton
class LocationRepositoryImpl @Inject constructor(
    private val locationDao: LocationDao,
) : LocationRepository {

    override fun observeLatestLocation(deviceId: String): Flow<DeviceLocation?> =
        locationDao.observeLatest(deviceId).map { it?.toDomain() }

    override fun observeLocationHistory(deviceId: String): Flow<List<DeviceLocation>> =
        locationDao.observeHistory(deviceId).map { list -> list.map { it.toDomain() } }
}

@Singleton
class PreferencesRepositoryImpl @Inject constructor(
    private val dataStore: UserPreferencesDataStore,
) : PreferencesRepository {

    override val preferences: Flow<UserPreferences> = dataStore.preferences

    override suspend fun setThemePreference(theme: ThemePreference) =
        dataStore.setThemePreference(theme)

    override suspend fun setMonitoringMode(mode: MonitoringMode) =
        dataStore.setMonitoringMode(mode)

    override suspend fun setSilentStatusNotifications(enabled: Boolean) =
        dataStore.setSilentStatusNotifications(enabled)

    override suspend fun setAttentionAlertsEnabled(enabled: Boolean) =
        dataStore.setAttentionAlertsEnabled(enabled)
}
