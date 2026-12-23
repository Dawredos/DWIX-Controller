package com.dwixlabs.remotecontroller.core.notification

import android.annotation.SuppressLint
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.dwixlabs.remotecontroller.DwixApplication
import com.dwixlabs.remotecontroller.MainActivity
import com.dwixlabs.remotecontroller.R
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Notifikasi realtime "perangkat online" dan (opsional) membuka aplikasi otomatis.
 *
 * Android membatasi aplikasi latar belakang membuka Activity. Pembukaan otomatis berhasil bila izin
 * "Tampil di atas aplikasi lain" diberikan, dan notifikasi full-screen dipasang sebagai cadangan
 * (di Android 14+ butuh izin full-screen intent dan hanya memicu saat layar terkunci/mati).
 */
@Singleton
class DeviceOnlineNotifier @Inject constructor(
    @ApplicationContext private val context: Context,
) {

    @SuppressLint("MissingPermission")
    fun notifyOnline(deviceId: String, deviceName: String, autoOpen: Boolean, appInForeground: Boolean) {
        val openIntent = MainActivity.openDeviceIntent(context, deviceId)
        val contentIntent = PendingIntent.getActivity(
            context,
            deviceId.hashCode(),
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val shouldAutoOpen = autoOpen && !appInForeground

        val builder = NotificationCompat.Builder(context, DwixApplication.CHANNEL_DEVICE_ONLINE)
            .setSmallIcon(R.drawable.ic_stat_dwix)
            .setContentTitle("$deviceName online")
            .setContentText("Perangkat aktif dan tersambung ke relay.")
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(contentIntent)

        if (shouldAutoOpen && canUseFullScreenIntent()) {
            builder.setFullScreenIntent(contentIntent, true)
        }

        runCatching { NotificationManagerCompat.from(context).notify(NOTIFICATION_BASE + deviceId.hashCode(), builder.build()) }

        if (shouldAutoOpen && Settings.canDrawOverlays(context)) {
            runCatching { context.startActivity(openIntent) }
        }
    }

    private fun canUseFullScreenIntent(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return true
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        return manager.canUseFullScreenIntent()
    }

    private companion object {
        const val NOTIFICATION_BASE = 20_000
    }
}
