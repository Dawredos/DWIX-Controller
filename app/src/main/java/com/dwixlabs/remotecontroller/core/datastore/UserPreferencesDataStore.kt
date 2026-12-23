package com.dwixlabs.remotecontroller.core.datastore

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.dwixlabs.remotecontroller.domain.model.MonitoringMode
import com.dwixlabs.remotecontroller.domain.model.ThemePreference
import com.dwixlabs.remotecontroller.domain.model.UserPreferences
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.dwixDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "dwix_controller_prefs",
)

@Singleton
class UserPreferencesDataStore @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private object Keys {
        val THEME_PREFERENCE = stringPreferencesKey("theme_preference")
        val MONITORING_MODE = stringPreferencesKey("monitoring_mode")
        val SILENT_STATUS_NOTIFS = booleanPreferencesKey("silent_status_notifs")
        val ATTENTION_ALERTS = booleanPreferencesKey("attention_alerts")
        val DEVICE_ONLINE_ALERTS = booleanPreferencesKey("device_online_alerts")
        val AUTO_OPEN_ON_ONLINE = booleanPreferencesKey("auto_open_on_online")
    }

    val preferences: Flow<UserPreferences> = context.dwixDataStore.data.map { prefs ->
        val theme = prefs[Keys.THEME_PREFERENCE]?.let {
            runCatching { ThemePreference.valueOf(it) }.getOrNull()
        } ?: ThemePreference.SYSTEM

        val mode = prefs[Keys.MONITORING_MODE]?.let {
            runCatching { MonitoringMode.valueOf(it) }.getOrNull()
        } ?: MonitoringMode.BALANCED

        UserPreferences(
            themePreference = theme,
            monitoringMode = mode,
            silentStatusNotifications = prefs[Keys.SILENT_STATUS_NOTIFS] ?: true,
            attentionAlertsEnabled = prefs[Keys.ATTENTION_ALERTS] ?: true,
            deviceOnlineAlertsEnabled = prefs[Keys.DEVICE_ONLINE_ALERTS] ?: true,
            autoOpenOnDeviceOnline = prefs[Keys.AUTO_OPEN_ON_ONLINE] ?: false,
        )
    }

    suspend fun setThemePreference(theme: ThemePreference) {
        context.dwixDataStore.edit { it[Keys.THEME_PREFERENCE] = theme.name }
    }

    suspend fun setMonitoringMode(mode: MonitoringMode) {
        context.dwixDataStore.edit { it[Keys.MONITORING_MODE] = mode.name }
    }

    suspend fun setSilentStatusNotifications(enabled: Boolean) {
        context.dwixDataStore.edit { it[Keys.SILENT_STATUS_NOTIFS] = enabled }
    }

    suspend fun setAttentionAlertsEnabled(enabled: Boolean) {
        context.dwixDataStore.edit { it[Keys.ATTENTION_ALERTS] = enabled }
    }

    suspend fun setDeviceOnlineAlertsEnabled(enabled: Boolean) {
        context.dwixDataStore.edit { it[Keys.DEVICE_ONLINE_ALERTS] = enabled }
    }

    suspend fun setAutoOpenOnDeviceOnline(enabled: Boolean) {
        context.dwixDataStore.edit { it[Keys.AUTO_OPEN_ON_ONLINE] = enabled }
    }

}
