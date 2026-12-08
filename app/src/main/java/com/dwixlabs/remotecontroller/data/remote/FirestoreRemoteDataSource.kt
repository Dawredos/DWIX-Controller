package com.dwixlabs.remotecontroller.data.remote

import com.dwixlabs.remotecontroller.core.database.CommandEntity
import com.dwixlabs.remotecontroller.core.database.DeviceEntity
import com.dwixlabs.remotecontroller.core.database.DeviceNotificationEntity
import com.dwixlabs.remotecontroller.core.database.LocationPointEntity
import com.dwixlabs.remotecontroller.core.network.AuthTokenProvider
import com.dwixlabs.remotecontroller.domain.model.AuthorizationState
import com.dwixlabs.remotecontroller.domain.model.ChargingState
import com.dwixlabs.remotecontroller.domain.model.NetworkConnectivity
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.tasks.await
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class FirestoreRemoteDataSource @Inject constructor(
    private val authTokenProvider: AuthTokenProvider,
) {
    private val firestore: FirebaseFirestore?
        get() = if (authTokenProvider.isFirebaseReady) {
            runCatching { FirebaseFirestore.getInstance() }.getOrNull()
        } else {
            null
        }

    fun observeDevices(ownerUid: String): Flow<List<DeviceEntity>> {
        val db = firestore ?: return emptyFlow()
        return callbackFlow {
            val registration = db.collection("users")
                .document(ownerUid)
                .collection("devices")
                .addSnapshotListener { snapshot, error ->
                    if (error != null || snapshot == null) return@addSnapshotListener
                    val devices = snapshot.documents.mapNotNull { doc ->
                        val deviceId = doc.getString("deviceId") ?: doc.id
                        DeviceEntity(
                            deviceId = deviceId,
                            ownerUid = doc.getString("ownerUid") ?: ownerUid,
                            customName = doc.getString("customName").orEmpty(),
                            manufacturer = doc.getString("manufacturer").orEmpty(),
                            model = doc.getString("model").orEmpty(),
                            androidVersion = doc.getString("androidVersion").orEmpty(),
                            sdkInt = (doc.getLong("sdkInt") ?: 0L).toInt(),
                            agentAppVersion = doc.getString("agentAppVersion").orEmpty(),
                            protocolVersion = doc.getString("protocolVersion") ?: "1.0.0",
                            authorizationState = doc.getString("authorizationState")
                                ?: AuthorizationState.AUTHORIZED.name,
                            formFactor = doc.getString("formFactor") ?: "PHONE",
                            isOnline = doc.getBoolean("online") ?: false,
                            batteryPercent = doc.getLong("batteryPercent")?.toInt(),
                            chargingState = doc.getString("chargingState") ?: ChargingState.UNKNOWN.name,
                            networkConnectivity = doc.getString("networkType")
                                ?: NetworkConnectivity.UNKNOWN.name,
                            wifiConnected = doc.getBoolean("wifiConnected") ?: false,
                            wifiSignalDbm = doc.getLong("wifiSignalDbm")?.toInt(),
                            storageTotalBytes = doc.getLong("storageTotalBytes"),
                            storageAvailableBytes = doc.getLong("storageAvailableBytes"),
                            uptimeMillis = doc.getLong("uptimeMillis"),
                            lastSyncAt = doc.getLong("lastSyncAt"),
                            lastOnlineAt = doc.getLong("lastOnlineAt"),
                            pairedAt = doc.getLong("pairedAt") ?: System.currentTimeMillis(),
                            capabilitiesCsv = (doc.get("capabilities") as? List<*>)
                                ?.filterIsInstance<String>()
                                ?.joinToString(",")
                                .orEmpty(),
                            attentionReason = doc.getString("attentionReason"),
                        )
                    }
                    trySend(devices)
                }
            awaitClose { registration.remove() }
        }
    }

    fun observeDeviceNotifications(ownerUid: String, deviceId: String): Flow<List<DeviceNotificationEntity>> {
        val db = firestore ?: return emptyFlow()
        return callbackFlow {
            val registration = db.collection("users")
                .document(ownerUid)
                .collection("devices")
                .document(deviceId)
                .collection("notifications")
                .orderBy("postedAt", Query.Direction.DESCENDING)
                .limit(100)
                .addSnapshotListener { snapshot, error ->
                    if (error != null || snapshot == null) return@addSnapshotListener
                    val items = snapshot.documents.map { doc ->
                        DeviceNotificationEntity(
                            notificationId = doc.getString("notificationId") ?: doc.id,
                            deviceId = deviceId,
                            packageName = doc.getString("packageName").orEmpty(),
                            appName = doc.getString("appName").orEmpty(),
                            title = doc.getString("title"),
                            content = doc.getString("content"),
                            postedAt = doc.getLong("postedAt") ?: 0L,
                            isSensitiveRedacted = doc.getBoolean("isSensitiveRedacted") ?: false,
                            isRead = doc.getBoolean("isRead") ?: false,
                        )
                    }
                    trySend(items)
                }
            awaitClose { registration.remove() }
        }
    }

    fun observeDeviceLocations(ownerUid: String, deviceId: String): Flow<List<LocationPointEntity>> {
        val db = firestore ?: return emptyFlow()
        return callbackFlow {
            val registration = db.collection("users")
                .document(ownerUid)
                .collection("devices")
                .document(deviceId)
                .collection("locations")
                .orderBy("recordedAt", Query.Direction.DESCENDING)
                .limit(50)
                .addSnapshotListener { snapshot, error ->
                    if (error != null || snapshot == null) return@addSnapshotListener
                    val points = snapshot.documents.mapNotNull { doc ->
                        val lat = doc.getDouble("latitude") ?: return@mapNotNull null
                        val lng = doc.getDouble("longitude") ?: return@mapNotNull null
                        LocationPointEntity(
                            locationId = doc.getString("locationId") ?: doc.id,
                            deviceId = deviceId,
                            latitude = lat,
                            longitude = lng,
                            accuracyMeters = (doc.getDouble("accuracyMeters") ?: 0.0).toFloat(),
                            altitudeMeters = doc.getDouble("altitudeMeters"),
                            provider = doc.getString("provider") ?: "FUSED",
                            recordedAt = doc.getLong("recordedAt") ?: 0L,
                        )
                    }
                    trySend(points)
                }
            awaitClose { registration.remove() }
        }
    }

    fun observeDeviceCommands(ownerUid: String, deviceId: String): Flow<List<CommandEntity>> {
        val db = firestore ?: return emptyFlow()
        return callbackFlow {
            val registration = db.collection("users")
                .document(ownerUid)
                .collection("devices")
                .document(deviceId)
                .collection("commands")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(50)
                .addSnapshotListener { snapshot, error ->
                    if (error != null || snapshot == null) return@addSnapshotListener
                    val commands = snapshot.documents.mapNotNull { doc ->
                        CommandEntity(
                            commandId = doc.getString("commandId") ?: doc.id,
                            targetDeviceId = deviceId,
                            commandType = doc.getString("commandType") ?: return@mapNotNull null,
                            createdAt = doc.getLong("createdAt") ?: 0L,
                            updatedAt = doc.getLong("updatedAt") ?: 0L,
                            expiresAt = doc.getLong("expiresAt") ?: 0L,
                            status = doc.getString("status") ?: "PENDING",
                            responseSummary = doc.getString("responseSummary"),
                            errorCode = doc.getString("errorCode"),
                            errorMessage = doc.getString("errorMessage"),
                        )
                    }
                    trySend(commands)
                }
            awaitClose { registration.remove() }
        }
    }

    suspend fun upsertDeviceName(ownerUid: String, deviceId: String, customName: String) {
        val db = firestore ?: return
        runCatching {
            db.collection("users").document(ownerUid)
                .collection("devices").document(deviceId)
                .update("customName", customName)
                .await()
        }
    }

    suspend fun markDeviceRevoked(ownerUid: String, deviceId: String, revokedAt: Long) {
        val db = firestore ?: return
        runCatching {
            db.collection("users").document(ownerUid)
                .collection("devices").document(deviceId)
                .update(
                    mapOf(
                        "authorizationState" to AuthorizationState.REVOKED.name,
                        "online" to false,
                        "revokedAt" to revokedAt,
                    ),
                )
                .await()
        }
    }

    suspend fun markNotificationRead(ownerUid: String, deviceId: String, notificationId: String) {
        val db = firestore ?: return
        runCatching {
            db.collection("users").document(ownerUid)
                .collection("devices").document(deviceId)
                .collection("notifications").document(notificationId)
                .update("isRead", true)
                .await()
        }
    }

    suspend fun saveControllerFcmToken(ownerUid: String, token: String) {
        val db = firestore ?: return
        runCatching {
            db.collection("users").document(ownerUid)
                .collection("profile").document("meta")
                .set(
                    mapOf(
                        "controllerFcmToken" to token,
                        "updatedAt" to System.currentTimeMillis(),
                    ),
                    com.google.firebase.firestore.SetOptions.merge(),
                )
                .await()
        }
    }
}
