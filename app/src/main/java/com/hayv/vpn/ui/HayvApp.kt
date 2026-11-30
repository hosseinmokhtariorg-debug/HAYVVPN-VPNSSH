package com.hayv.vpn.ui

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.hayv.vpn.ui.components.HayvBottomNavBar
import com.hayv.vpn.ui.components.HayvTab
import com.hayv.vpn.ui.components.HayvTopBar
import com.hayv.vpn.ui.i18n.stringsFor
import com.hayv.vpn.ui.screens.HomeScreen
import com.hayv.vpn.ui.screens.LogsPrivacySheet
import com.hayv.vpn.ui.screens.ServerManagementSheet
import com.hayv.vpn.ui.screens.ServersScreen
import com.hayv.vpn.ui.screens.SettingsScreen
import com.hayv.vpn.ui.theme.HayvColors
import com.hayv.vpn.ui.theme.HayvVpnTheme

object HayvRoutes {
    const val HOME = "home"
    const val SERVERS = "servers"
    const val SETTINGS = "settings"
}

@Composable
fun HayvApp(
    viewModel: MainViewModel,
    onRequestVpnPermission: (Intent) -> Unit,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val strings = stringsFor(uiState.settings.language)
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination?.route

    val currentTab = when (currentDestination) {
        HayvRoutes.SERVERS -> HayvTab.SERVERS
        HayvRoutes.SETTINGS -> HayvTab.SETTINGS
        else -> HayvTab.HOME
    }

    var showServerManagement by remember { mutableStateOf(false) }
    var showLogsPrivacy by remember { mutableStateOf(false) }

    fun navigateToTab(tab: HayvTab) {
        val route = when (tab) {
            HayvTab.HOME -> HayvRoutes.HOME
            HayvTab.SERVERS -> HayvRoutes.SERVERS
            HayvTab.SETTINGS -> HayvRoutes.SETTINGS
        }
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    HayvVpnTheme(language = uiState.settings.language) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            HayvColors.BgTop,
                            HayvColors.BgMid,
                            HayvColors.BgBottom,
                        )
                    )
                )
        ) {
            Scaffold(
                containerColor = Color.Transparent,
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                topBar = {
                    HayvTopBar(
                        connectionState = uiState.connectionState,
                        strings = strings,
                    )
                },
                bottomBar = {
                    HayvBottomNavBar(
                        currentTab = currentTab,
                        onSelectTab = ::navigateToTab,
                        strings = strings,
                    )
                },
            ) { innerPadding ->
                NavHost(
                    navController = navController,
                    startDestination = HayvRoutes.HOME,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                ) {
                    composable(HayvRoutes.HOME) {
                        HomeScreen(
                            uiState = uiState,
                            strings = strings,
                            onToggleConnection = {
                                viewModel.toggleConnection(
                                    onNeedVpnPermission = onRequestVpnPermission,
                                    onNeedBackendConfig = { showServerManagement = true },
                                )
                            },
                            onSmartConnect = {
                                viewModel.triggerSmartConnect(
                                    onNeedVpnPermission = onRequestVpnPermission,
                                    onNeedBackendConfig = { showServerManagement = true },
                                )
                            },
                            onSelectQuickServer = { viewModel.selectServer(it) },
                            onOpenServers = { navigateToTab(HayvTab.SERVERS) },
                            onOpenBackendConfig = { showServerManagement = true },
                        )
                    }

                    composable(HayvRoutes.SERVERS) {
                        ServersScreen(
                            uiState = uiState,
                            strings = strings,
                            onSelectServer = { server ->
                                viewModel.selectServer(server)
                                navigateToTab(HayvTab.HOME)
                            },
                            onToggleFavorite = viewModel::toggleFavorite,
                            onRefresh = viewModel::refreshServers,
                        )
                    }

                    composable(HayvRoutes.SETTINGS) {
                        SettingsScreen(
                            uiState = uiState,
                            strings = strings,
                            onToggleKillSwitch = viewModel::setKillSwitch,
                            onToggleAutoConnect = viewModel::setAutoConnect,
                            onChangeLanguage = viewModel::setLanguage,
                            onOpenServerManagement = { showServerManagement = true },
                            onOpenLogsPrivacy = { showLogsPrivacy = true },
                        )
                    }
                }
            }

            if (showServerManagement) {
                ServerManagementSheet(
                    uiState = uiState,
                    strings = strings,
                    onDismiss = {
                        viewModel.clearAdminMessage()
                        showServerManagement = false
                    },
                    onVerifyPin = viewModel::verifyPin,
                    onSetPin = viewModel::setAdminPin,
                    onClearPin = viewModel::clearAdminPin,
                    onSaveBackendConfig = viewModel::saveBackendConfig,
                    onCreateServer = viewModel::createServer,
                    onDeleteServer = viewModel::deleteServer,
                )
            }

            if (showLogsPrivacy) {
                LogsPrivacySheet(
                    uiState = uiState,
                    strings = strings,
                    onToggleKeepLogs = viewModel::setKeepLogs,
                    onClearLogs = viewModel::clearLogs,
                    onDismiss = { showLogsPrivacy = false },
                )
            }
        }
    }
}
