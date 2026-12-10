package com.dwixlabs.remotecontroller.domain.model

enum class ThemePreference {
    SYSTEM,
    LIGHT,
    DARK,
}

data class UserAccount(
    val uid: String,
    val email: String,
    val displayLabel: String,
    val isLocalSessionOnly: Boolean,
    val sessionCreatedAt: Long,
    val sessionExpiresAt: Long,
)

sealed interface AuthState {
    data object Loading : AuthState
    data object SignedOut : AuthState
    data class Authenticated(val account: UserAccount) : AuthState
}

data class UserPreferences(
    val themePreference: ThemePreference = ThemePreference.SYSTEM,
    val monitoringMode: MonitoringMode = MonitoringMode.BALANCED,
    val silentStatusNotifications: Boolean = true,
    val attentionAlertsEnabled: Boolean = true,
)

/** Tanpa akun: seluruh perangkat milik satu operator lokal yang tetap. */
object LocalOperator {
    const val UID = "local"
    val account = UserAccount(
        uid = UID,
        email = "",
        displayLabel = "Controller",
        isLocalSessionOnly = false,
        sessionCreatedAt = 0L,
        sessionExpiresAt = Long.MAX_VALUE,
    )
}
