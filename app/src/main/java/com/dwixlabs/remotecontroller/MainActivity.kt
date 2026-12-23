package com.dwixlabs.remotecontroller

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.dwixlabs.remotecontroller.core.designsystem.theme.DwixTheme
import com.dwixlabs.remotecontroller.domain.repository.PreferencesRepository
import com.dwixlabs.remotecontroller.ui.activity.ActivityScreen
import com.dwixlabs.remotecontroller.ui.activity.ActivityViewModel
import com.dwixlabs.remotecontroller.ui.dashboard.DashboardScreen
import com.dwixlabs.remotecontroller.ui.dashboard.DashboardViewModel
import com.dwixlabs.remotecontroller.ui.devicedetail.DeviceDetailScreen
import com.dwixlabs.remotecontroller.ui.devicedetail.DeviceDetailViewModel
import com.dwixlabs.remotecontroller.ui.devices.DevicesScreen
import com.dwixlabs.remotecontroller.ui.devices.DevicesViewModel
import com.dwixlabs.remotecontroller.ui.navigation.DwixRoutes
import com.dwixlabs.remotecontroller.ui.navigation.MainDestination
import com.dwixlabs.remotecontroller.ui.notifications.NotificationsScreen
import com.dwixlabs.remotecontroller.ui.notifications.NotificationsViewModel
import com.dwixlabs.remotecontroller.ui.settings.SettingsScreen
import com.dwixlabs.remotecontroller.ui.settings.SettingsViewModel
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var preferencesRepository: PreferencesRepository

    private val pendingDeviceId = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        readOpenDeviceRequest(intent)
        setContent {
            val prefs by preferencesRepository.preferences.collectAsStateWithLifecycle(
                initialValue = com.dwixlabs.remotecontroller.domain.model.UserPreferences(),
            )
            // Tanpa login dan tanpa pairing manual: langsung masuk ke aplikasi.
            DwixTheme(themePreference = prefs.themePreference) {
                DwixControllerShell(
                    openDeviceId = pendingDeviceId.value,
                    onOpenDeviceHandled = { pendingDeviceId.value = null },
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readOpenDeviceRequest(intent)
    }

    private fun readOpenDeviceRequest(intent: Intent?) {
        if (intent?.action == ACTION_OPEN_DEVICE) {
            pendingDeviceId.value = intent.getStringExtra(EXTRA_DEVICE_ID)?.takeIf { it.isNotBlank() }
        }
    }

    companion object {
        const val ACTION_OPEN_DEVICE = "com.dwixlabs.remotecontroller.action.OPEN_DEVICE"
        const val EXTRA_DEVICE_ID = "device_id"

        /** Intent untuk membuka detail perangkat (dipakai notifikasi "perangkat online"). */
        fun openDeviceIntent(context: Context, deviceId: String): Intent =
            Intent(context, MainActivity::class.java).apply {
                action = ACTION_OPEN_DEVICE
                putExtra(EXTRA_DEVICE_ID, deviceId)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DwixControllerShell(
    openDeviceId: String? = null,
    onOpenDeviceHandled: () -> Unit = {},
) {
    val navController = rememberNavController()
    val context = LocalContext.current

    // Android 13+ butuh izin runtime agar notifikasi lokal bisa tampil.
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { /* Aplikasi tetap berjalan tanpa izin ini; hasilnya tidak perlu ditangani. */ }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination
    val isTopLevelRoute = MainDestination.entries.any { dest ->
        currentDestination?.hierarchy?.any { it.route == dest.route } == true
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            topBar = {
                if (isTopLevelRoute) {
                    TopAppBar(
                        title = {
                            Text(
                                text = "DWIX Remote Controller",
                                style = MaterialTheme.typography.titleLarge,
                            )
                        },
                    )
                }
            },
            bottomBar = {
                if (isTopLevelRoute && !useRail) {
                    NavigationBar {
                        MainDestination.entries.forEach { dest ->
                            val selected = currentDestination?.hierarchy?.any { it.route == dest.route } == true
                            NavigationBarItem(
                                selected = selected,
                                onClick = {
                                    navController.navigate(dest.route) {
                                        popUpTo(navController.graph.findStartDestination().id) {
                                            saveState = true
                                        }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = { Icon(dest.icon, contentDescription = dest.label) },
                                label = { Text(dest.label, maxLines = 1) },
                            )
                        }
                    }
                }
            },
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                if (isTopLevelRoute && useRail) {
                    NavigationRail {
                        MainDestination.entries.forEach { dest ->
                            val selected = currentDestination?.hierarchy?.any { it.route == dest.route } == true
                            NavigationRailItem(
                                selected = selected,
                                onClick = {
                                    navController.navigate(dest.route) {
                                        popUpTo(navController.graph.findStartDestination().id) {
                                            saveState = true
                                        }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = { Icon(dest.icon, contentDescription = dest.label) },
                                label = { Text(dest.label) },
                            )
                        }
                    }
                }

                NavHost(
                    navController = navController,
                    startDestination = MainDestination.DASHBOARD.route,
                    modifier = Modifier.weight(1f),
                ) {
                    composable(MainDestination.DASHBOARD.route) {
                        val vm: DashboardViewModel = hiltViewModel()
                        DashboardScreen(
                            viewModel = vm,
                            onOpenDevicesTab = {
                                navController.navigate(MainDestination.DEVICES.route) {
                                    popUpTo(navController.graph.findStartDestination().id) {
                                        saveState = true
                                    }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            onOpenDeviceDetail = { deviceId ->
                                navController.navigate(DwixRoutes.deviceDetail(deviceId))
                            },
                        )
                    }
                    composable(MainDestination.DEVICES.route) {
                        val vm: DevicesViewModel = hiltViewModel()
                        DevicesScreen(
                            viewModel = vm,
                            onOpenDeviceDetail = { deviceId ->
                                navController.navigate(DwixRoutes.deviceDetail(deviceId))
                            },
                        )
                    }
                    composable(MainDestination.NOTIFICATIONS.route) {
                        val vm: NotificationsViewModel = hiltViewModel()
                        NotificationsScreen(viewModel = vm)
                    }
                    composable(MainDestination.ACTIVITY.route) {
                        val vm: ActivityViewModel = hiltViewModel()
                        ActivityScreen(viewModel = vm)
                    }
                    composable(MainDestination.SETTINGS.route) {
                        val vm: SettingsViewModel = hiltViewModel()
                        SettingsScreen(viewModel = vm)
                    }
                    composable(
                        route = DwixRoutes.DEVICE_DETAIL_PATTERN,
                        arguments = listOf(navArgument(DwixRoutes.DEVICE_DETAIL_ARG) { type = NavType.StringType }),
                    ) {
                        val vm: DeviceDetailViewModel = hiltViewModel()
                        DeviceDetailScreen(
                            viewModel = vm,
                            onBack = { navController.popBackStack() },
                        )
                    }
                }
            }
        }
    }

    // Notifikasi "perangkat online" membuka layar detail perangkat tersebut.
    LaunchedEffect(openDeviceId) {
        if (openDeviceId != null) {
            navController.navigate(DwixRoutes.deviceDetail(openDeviceId)) { launchSingleTop = true }
            onOpenDeviceHandled()
        }
    }
}
