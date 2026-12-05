package com.mobiledabao.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.mobiledabao.core.model.LogicalModuleId
import com.mobiledabao.ui.navigation.NavDestination
import com.mobiledabao.ui.screens.AuditHistoryScreen
import com.mobiledabao.ui.screens.BleAuditScreen
import com.mobiledabao.ui.screens.DashboardScreen
import com.mobiledabao.ui.screens.HardwareLabScreen
import com.mobiledabao.ui.screens.SettingsScreen
import com.mobiledabao.ui.screens.UsbHidResearchScreen
import com.mobiledabao.ui.screens.WifiAuditScreen
import com.mobiledabao.ui.theme.MobileDabaoTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels {
        val app = application as MobileDabaoApplication
        MainViewModel.Factory(app.container)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        viewModel.onUiStarted()
        setContent {
            val settings by viewModel.settings.collectAsStateWithLifecycle()
            MobileDabaoTheme(themePreference = settings.themePreference) {
                MobileDabaoRoot(viewModel = viewModel)
            }
        }
    }

    override fun onDestroy() {
        if (!isChangingConfigurations) {
            viewModel.onUiDestroyed()
        }
        super.onDestroy()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MobileDabaoRoot(viewModel: MainViewModel) {
    val navController = rememberNavController()
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: NavDestination.DASHBOARD.route
    val currentDestination = NavDestination.entries.firstOrNull { it.route == currentRoute }
        ?: NavDestination.DASHBOARD

    val capabilities by viewModel.capabilities.collectAsStateWithLifecycle()
    val usbState by viewModel.usbState.collectAsStateWithLifecycle()
    val wifiState by viewModel.wifiState.collectAsStateWithLifecycle()
    val bleState by viewModel.bleState.collectAsStateWithLifecycle()
    val hidState by viewModel.hidState.collectAsStateWithLifecycle()
    val hardwareLabState by viewModel.hardwareLabState.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val recentErrors by viewModel.recentErrors.collectAsStateWithLifecycle()
    val auditRecords by viewModel.auditRecords.collectAsStateWithLifecycle()
    val persistedLogs by viewModel.persistedLogs.collectAsStateWithLifecycle()

    val wifiPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results -> viewModel.onPermissionResult(LogicalModuleId.WIFI, results) }

    val blePermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results -> viewModel.onPermissionResult(LogicalModuleId.BLE, results) }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet {
                Text(
                    text = "MobileDabao",
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 16.dp)
                )
                NavDestination.entries.forEach { dest ->
                    NavigationDrawerItem(
                        label = { Text(dest.title) },
                        selected = dest.route == currentRoute,
                        icon = { Icon(dest.icon, contentDescription = dest.title) },
                        onClick = {
                            navController.navigate(dest.route) {
                                popUpTo(NavDestination.DASHBOARD.route) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                            scope.launch { drawerState.close() }
                        },
                        modifier = Modifier.padding(horizontal = 12.dp)
                    )
                }
            }
        }
    ) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text(currentDestination.title) },
                    navigationIcon = {
                        IconButton(onClick = { scope.launch { drawerState.open() } }) {
                            Icon(Icons.Default.Menu, contentDescription = "Open navigation")
                        }
                    }
                )
            }
        ) { innerPadding ->
            NavHost(
                navController = navController,
                startDestination = NavDestination.DASHBOARD.route,
                modifier = Modifier.padding(innerPadding)
            ) {
                composable(NavDestination.DASHBOARD.route) {
                    DashboardScreen(
                        appConfig = viewModel.appConfig,
                        usbState = usbState,
                        wifiState = wifiState,
                        bleState = bleState,
                        hidState = hidState,
                        hardwareLabState = hardwareLabState,
                        reportsState = viewModel.reportsState,
                        capabilities = capabilities,
                        recentErrors = recentErrors,
                        onRefreshCapabilities = viewModel::refreshAllCapabilities,
                        onClearErrors = viewModel::clearErrors
                    )
                }
                composable(NavDestination.WIFI_AUDIT.route) {
                    WifiAuditScreen(
                        wifiState = wifiState,
                        capabilities = capabilities,
                        onRequestWifiPermissions = {
                            wifiPermLauncher.launch(viewModel.requiredWifiPermissions())
                        },
                        onRefresh = viewModel::refreshAllCapabilities
                    )
                }
                composable(NavDestination.BLE_AUDIT.route) {
                    BleAuditScreen(
                        bleState = bleState,
                        capabilities = capabilities,
                        onRequestBlePermissions = {
                            blePermLauncher.launch(viewModel.requiredBlePermissions())
                        },
                        onRefresh = viewModel::refreshAllCapabilities
                    )
                }
                composable(NavDestination.USB_HID.route) {
                    UsbHidResearchScreen(
                        usbState = usbState,
                        hidState = hidState,
                        capabilities = capabilities,
                        onScanUsb = viewModel::scanUsbDevices,
                        onRequestPermission = viewModel::requestUsbPermission,
                        onConnect = viewModel::connectUsb,
                        onDisconnect = viewModel::disconnectUsb,
                        onPing = viewModel::pingDabao,
                        onIdentify = viewModel::identifyDabao,
                        onReadVersion = viewModel::readDabaoVersion,
                        onReadCapabilities = viewModel::readDabaoCapabilities
                    )
                }
                composable(NavDestination.HARDWARE_LAB.route) {
                    HardwareLabScreen(
                        hardwareLabState = hardwareLabState,
                        capabilities = capabilities
                    )
                }
                composable(NavDestination.AUDIT_HISTORY.route) {
                    AuditHistoryScreen(
                        auditRecords = auditRecords,
                        persistedLogs = persistedLogs,
                        reportsState = viewModel.reportsState,
                        onClearLogs = viewModel::clearLogs
                    )
                }
                composable(NavDestination.SETTINGS.route) {
                    SettingsScreen(
                        appConfig = viewModel.appConfig,
                        settings = settings,
                        onSelectTheme = viewModel::setThemePreference,
                        onSelectTimeoutMs = viewModel::setUsbTimeoutMs,
                        onToggleVerboseLogging = viewModel::setVerboseLogging
                    )
                }
            }
        }
    }
}
