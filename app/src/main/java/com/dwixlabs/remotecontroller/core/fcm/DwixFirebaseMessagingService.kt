package com.dwixlabs.remotecontroller.core.fcm

import android.Manifest
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.dwixlabs.remotecontroller.DwixApplication
import com.dwixlabs.remotecontroller.R
import com.dwixlabs.remotecontroller.core.database.CommandDao
import com.dwixlabs.remotecontroller.core.database.DeviceDao
import com.dwixlabs.remotecontroller.core.datastore.UserPreferencesDataStore
import com.dwixlabs.remotecontroller.data.remote.FirestoreRemoteDataSource
import com.dwixlabs.remotecontroller.domain.model.AuthorizationState
import com.dwixlabs.remotecontroller.domain.model.CommandStatus
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class DwixFirebaseMessagingService : FirebaseMessagingService() {

    @Inject lateinit var preferencesDataStore: UserPreferencesDataStore
    @Inject lateinit var firestoreRemoteDataSource: FirestoreRemoteDataSource
    @Inject lateinit var deviceDao: DeviceDao
    @Inject lateinit var commandDao: CommandDao

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onNewToken(token: String) {
        serviceScope.launch {
            val session = preferencesDataStore.cachedSession.first() ?: return@launch
            if (!session.isLocalSessionOnly) {
                firestoreRemoteDataSource.saveControllerFcmToken(session.uid, token)
            }
        }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        val data = message.data
        val type = data["type"] ?: return

        serviceScope.launch {
            val prefs = preferencesDataStore.preferences.first()
            when (type) {
                "DEVICE_REVOKED" -> {
                    val deviceId = data["deviceId"] ?: return@launch
                    deviceDao.updateAuthorizationState(deviceId, AuthorizationState.REVOKED.name)
                    if (prefs.attentionAlertsEnabled) {
                        postSilentOrAlertNotification(
                            id = deviceId.hashCode(),
                            channelId = DwixApplication.CHANNEL_DEVICE_ALERTS,
                            title = "Device Authorization Revoked",
                            body = "A paired DWIX Remote Agent device was revoked.",
                            silent = false,
                        )
                    }
                }
                "DEVICE_ATTENTION" -> {
                    if (prefs.attentionAlertsEnabled) {
                        val reason = data["reason"] ?: "Device requires attention."
                        postSilentOrAlertNotification(
                            id = (data["deviceId"] ?: "attn").hashCode(),
                            channelId = DwixApplication.CHANNEL_DEVICE_ALERTS,
                            title = "DWIX Device Attention",
                            body = reason,
                            silent = prefs.silentStatusNotifications,
                        )
                    }
                }
                "COMMAND_STATUS_UPDATE" -> {
                    val commandId = data["commandId"] ?: return@launch
                    val status = data["status"] ?: return@launch
                    val parsed = runCatching { CommandStatus.valueOf(status) }.getOrNull() ?: return@launch
                    commandDao.updateStatus(commandId, parsed.name, System.currentTimeMillis())
                }
            }
        }
    }

    private fun postSilentOrAlertNotification(
        id: Int,
        channelId: String,
        title: String,
        body: String,
        silent: Boolean,
    ) {
        if (ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS,
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val notification = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(R.drawable.ic_dwix_launcher)
            .setContentTitle(title)
            .setContentText(body)
            .setSilent(silent)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(this).notify(id, notification)
    }
}
