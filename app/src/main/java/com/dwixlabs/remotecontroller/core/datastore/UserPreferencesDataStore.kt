package com.dwixlabs.remotecontroller.core.datastore

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.dwixlabs.remotecontroller.core.security.KeystoreCryptoManager
import com.dwixlabs.remotecontroller.domain.model.MonitoringMode
import com.dwixlabs.remotecontroller.domain.model.ThemePreference
import com.dwixlabs.remotecontroller.domain.model.UserAccount
import com.dwixlabs.remotecontroller.domain.model.UserPreferences
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

private val Context.dwixDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "dwix_controller_prefs",
)

@Serializable
private data class EncryptedSessionPayload(
    val uid: String,
    val email: String,
    val displayLabel: String,
    val isLocalSessionOnly: Boolean,
    val sessionCreatedAt: Long,
    val sessionExpiresAt: Long,
)

@Singleton
class UserPreferencesDataStore @Inject constructor(
    @ApplicationContext private val context: Context,
    private val cryptoManager: KeystoreCryptoManager,
    private val json: Json,
) {
    private object Keys {
        val THEME_PREFERENCE = stringPreferencesKey("theme_preference")
        val MONITORING_MODE = stringPreferencesKey("monitoring_mode")
        val SILENT_STATUS_NOTIFS = booleanPreferencesKey("silent_status_notifs")
        val ATTENTION_ALERTS = booleanPreferencesKey("attention_alerts")
        val ENCRYPTED_SESSION = stringPreferencesKey("encrypted_session")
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
        )
    }

    val cachedSession: Flow<UserAccount?> = context.dwixDataStore.data.map { prefs ->
        val encrypted = prefs[Keys.ENCRYPTED_SESSION] ?: return@map null
        val decrypted = cryptoManager.decrypt(encrypted) ?: return@map null
        runCatching {
            val payload = json.decodeFromString<EncryptedSessionPayload>(decrypted)
            if (System.currentTimeMillis() >= payload.sessionExpiresAt) {
                null
            } else {
                UserAccount(
                    uid = payload.uid,
                    email = payload.email,
                    displayLabel = payload.displayLabel,
                    isLocalSessionOnly = payload.isLocalSessionOnly,
                    sessionCreatedAt = payload.sessionCreatedAt,
                    sessionExpiresAt = payload.sessionExpiresAt,
                )
            }
        }.getOrNull()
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

    suspend fun saveSession(account: UserAccount) {
        val payload = EncryptedSessionPayload(
            uid = account.uid,
            email = account.email,
            displayLabel = account.displayLabel,
            isLocalSessionOnly = account.isLocalSessionOnly,
            sessionCreatedAt = account.sessionCreatedAt,
            sessionExpiresAt = account.sessionExpiresAt,
        )
        val encrypted = cryptoManager.encrypt(json.encodeToString(payload))
        context.dwixDataStore.edit { it[Keys.ENCRYPTED_SESSION] = encrypted }
    }

    suspend fun clearSession() {
        context.dwixDataStore.edit { it.remove(Keys.ENCRYPTED_SESSION) }
    }
}
