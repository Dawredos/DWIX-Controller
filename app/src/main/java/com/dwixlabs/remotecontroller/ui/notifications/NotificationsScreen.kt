package com.dwixlabs.remotecontroller.ui.notifications

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DoneAll
import androidx.compose.material.icons.outlined.MarkEmailRead
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.dwixlabs.remotecontroller.core.designsystem.component.DwixEmptyState
import com.dwixlabs.remotecontroller.core.designsystem.component.DwixFormatters
import com.dwixlabs.remotecontroller.core.designsystem.component.DwixSectionHeader
import com.dwixlabs.remotecontroller.domain.model.DeviceNotification
import com.dwixlabs.remotecontroller.domain.repository.NotificationRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class NotificationsUiState(
    val searchQuery: String = "",
    val selectedApp: String? = null,
    val unreadOnly: Boolean = false,
    val unreadCount: Int = 0,
    val availableApps: List<String> = emptyList(),
    val groupedNotifications: Map<String, List<DeviceNotification>> = emptyMap(),
)

@HiltViewModel
class NotificationsViewModel @Inject constructor(
    private val notificationRepository: NotificationRepository,
) : ViewModel() {

    private val searchQuery = MutableStateFlow("")
    private val selectedApp = MutableStateFlow<String?>(null)
    private val unreadOnly = MutableStateFlow(false)

    val uiState: StateFlow<NotificationsUiState> = combine(
        notificationRepository.observeNotifications(),
        searchQuery,
        selectedApp,
        unreadOnly,
    ) { all, query, app, onlyUnread ->
        val apps = all.map { it.appName }.distinct().sorted()
        val filtered = all.filter { item ->
            val matchesApp = app == null || item.appName == app
            val matchesRead = !onlyUnread || !item.isRead
            val matchesQuery = query.isBlank() ||
                item.appName.contains(query, ignoreCase = true) ||
                item.title.orEmpty().contains(query, ignoreCase = true) ||
                item.content.orEmpty().contains(query, ignoreCase = true)
            matchesApp && matchesRead && matchesQuery
        }
        NotificationsUiState(
            searchQuery = query,
            selectedApp = app,
            unreadOnly = onlyUnread,
            unreadCount = all.count { !it.isRead },
            availableApps = apps,
            groupedNotifications = filtered.groupBy { it.appName },
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = NotificationsUiState(),
    )

    fun onSearchQueryChanged(query: String) {
        searchQuery.value = query
    }

    fun onSelectApp(app: String?) {
        selectedApp.value = if (selectedApp.value == app) null else app
    }

    fun toggleUnreadOnly() {
        unreadOnly.value = !unreadOnly.value
    }

    fun markAsRead(notificationId: String) {
        viewModelScope.launch {
            notificationRepository.markAsRead(notificationId)
        }
    }

    fun markAllAsRead() {
        viewModelScope.launch {
            notificationRepository.markAllAsRead()
        }
    }
}

@Composable
fun NotificationsScreen(
    viewModel: NotificationsViewModel,
    modifier: Modifier = Modifier,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            DwixSectionHeader(
                title = "Notification Center",
                subtitle = "${uiState.unreadCount} unread • Synced via backend from paired Agents",
                trailing = {
                    if (uiState.unreadCount > 0) {
                        TextButton(onClick = viewModel::markAllAsRead) {
                            Icon(Icons.Outlined.DoneAll, contentDescription = null, modifier = Modifier.padding(end = 4.dp))
                            Text("Mark All Read")
                        }
                    }
                },
            )
        }

        item {
            OutlinedTextField(
                value = uiState.searchQuery,
                onValueChange = viewModel::onSearchQueryChanged,
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                placeholder = { Text("Search synced notifications...") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    FilterChip(
                        selected = uiState.unreadOnly,
                        onClick = viewModel::toggleUnreadOnly,
                        label = { Text("Unread") },
                    )
                }
                items(uiState.availableApps) { app ->
                    FilterChip(
                        selected = uiState.selectedApp == app,
                        onClick = { viewModel.onSelectApp(app) },
                        label = { Text(app) },
                    )
                }
            }
        }

        if (uiState.groupedNotifications.isEmpty()) {
            item {
                DwixEmptyState(
                    icon = Icons.Outlined.NotificationsNone,
                    title = "No Synced Notifications",
                    description = "Notifications forwarded by authorized DWIX Remote Agent devices appear here grouped by application. The Controller never reads other apps directly.",
                )
            }
        } else {
            uiState.groupedNotifications.forEach { (appName, itemsForApp) ->
                item(key = "header_$appName") {
                    Text(
                        text = "$appName (${itemsForApp.size})",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                items(items = itemsForApp, key = { it.notificationId }) { notif ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = notif.title ?: "(No title)",
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                Text(
                                    text = if (notif.isSensitiveRedacted) {
                                        "Sensitive content redacted by Agent privacy policy"
                                    } else {
                                        notif.content.orEmpty()
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = DwixFormatters.formatTimestamp(notif.postedAt),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (!notif.isRead) {
                                IconButton(onClick = { viewModel.markAsRead(notif.notificationId) }) {
                                    Icon(Icons.Outlined.MarkEmailRead, contentDescription = "Mark as read")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
