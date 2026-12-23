package com.dwixlabs.remotecontroller

import android.app.Activity
import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.net.ConnectivityManager
import android.net.Network
import android.os.Build
import android.os.Bundle
import com.dwixlabs.remotecontroller.data.sync.BackendSyncCoordinator
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class DwixApplication : Application() {

    @Inject
    lateinit var backendSyncCoordinator: BackendSyncCoordinator

    private var startedActivityCount = 0

    override fun onCreate() {
        super.onCreate()
        createNotificationChannels()
        backendSyncCoordinator.start()
        registerLifecycleAndNetworkCallbacks()
    }

    private fun registerLifecycleAndNetworkCallbacks() {
        registerActivityLifecycleCallbacks(
            object : ActivityLifecycleCallbacks {
                override fun onActivityStarted(activity: Activity) {
                    if (startedActivityCount == 0) {
                        backendSyncCoordinator.onAppForegrounded()
                    }
                    startedActivityCount++
                }

                override fun onActivityStopped(activity: Activity) {
                    startedActivityCount = (startedActivityCount - 1).coerceAtLeast(0)
                    if (startedActivityCount == 0) {
                        backendSyncCoordinator.onAppBackgrounded()
                    }
                }

                override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
                override fun onActivityResumed(activity: Activity) = Unit
                override fun onActivityPaused(activity: Activity) = Unit
                override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
                override fun onActivityDestroyed(activity: Activity) = Unit
            },
        )

        val connectivityManager = getSystemService(ConnectivityManager::class.java) ?: return
        runCatching {
            connectivityManager.registerDefaultNetworkCallback(
                object : ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(network: Network) {
                        backendSyncCoordinator.onNetworkRestored()
                    }
                },
            )
        }
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(NotificationManager::class.java) ?: return

        val silentStatusChannel = NotificationChannel(
            CHANNEL_STATUS_UPDATES,
            getString(R.string.channel_status_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = getString(R.string.channel_status_desc)
            setSound(null, null)
            enableVibration(false)
            enableLights(false)
        }

        val alertsChannel = NotificationChannel(
            CHANNEL_DEVICE_ALERTS,
            getString(R.string.channel_alerts_name),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = getString(R.string.channel_alerts_desc)
        }

        val onlineChannel = NotificationChannel(
            CHANNEL_DEVICE_ONLINE,
            getString(R.string.channel_online_name),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = getString(R.string.channel_online_desc)
        }

        val watchChannel = NotificationChannel(
            CHANNEL_WATCH,
            getString(R.string.channel_watch_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = getString(R.string.channel_watch_desc)
            setSound(null, null)
            enableVibration(false)
            setShowBadge(false)
        }

        manager.createNotificationChannels(listOf(silentStatusChannel, alertsChannel, onlineChannel, watchChannel))
    }

    companion object {
        const val CHANNEL_STATUS_UPDATES = "dwix_silent_status"
        const val CHANNEL_DEVICE_ALERTS = "dwix_device_alerts"
        const val CHANNEL_DEVICE_ONLINE = "dwix_device_online"
        const val CHANNEL_WATCH = "dwix_watch"
    }
}
