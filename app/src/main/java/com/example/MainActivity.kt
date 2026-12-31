package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CastConnected
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.SpaceDashboard
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.SpaceDashboard
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.ui.MainViewModel
import com.example.ui.navigation.CameraHostRoute
import com.example.ui.navigation.DashboardRoute
import com.example.ui.navigation.HistoryRoute
import com.example.ui.navigation.RemoteViewerRoute
import com.example.ui.navigation.SettingsRoute
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.HistoryScreen
import com.example.ui.screens.HostScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.ViewerScreen
import com.example.ui.theme.CobaltPrimary
import com.example.ui.theme.CyanSecondary
import com.example.ui.theme.EliteCameraTheme
import com.example.ui.theme.MidnightCard
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.ObsidianSurface

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        val appContainer = (application as EliteCameraApp).container
        setContent {
            EliteCameraTheme {
                val mainViewModel: MainViewModel = viewModel(
                    factory = MainViewModel.factory(appContainer)
                )
                EliteCameraRoot(viewModel = mainViewModel)
            }
        }
    }
}

private data class TopLevelDestination(
    val route: Any,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

@Composable
fun EliteCameraRoot(viewModel: MainViewModel) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination

    val hostState by viewModel.hostState.collectAsStateWithLifecycle()
    val viewerState by viewModel.viewerState.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val history by viewModel.history.collectAsStateWithLifecycle()

    val destinations = listOf(
        TopLevelDestination(
            route = DashboardRoute,
            label = "Home",
            selectedIcon = Icons.Rounded.SpaceDashboard,
            unselectedIcon = Icons.Outlined.SpaceDashboard,
            testTag = "nav_dashboard"
        ),
        TopLevelDestination(
            route = CameraHostRoute,
            label = "Host",
            selectedIcon = Icons.Rounded.Videocam,
            unselectedIcon = Icons.Outlined.Videocam,
            testTag = "nav_host"
        ),
        TopLevelDestination(
            route = RemoteViewerRoute,
            label = "Viewer",
            selectedIcon = Icons.Rounded.CastConnected,
            unselectedIcon = Icons.Outlined.CastConnected,
            testTag = "nav_viewer"
        ),
        TopLevelDestination(
            route = HistoryRoute,
            label = "History",
            selectedIcon = Icons.Rounded.History,
            unselectedIcon = Icons.Outlined.History,
            testTag = "nav_history"
        ),
        TopLevelDestination(
            route = SettingsRoute,
            label = "Settings",
            selectedIcon = Icons.Rounded.Tune,
            unselectedIcon = Icons.Outlined.Tune,
            testTag = "nav_settings"
        )
    )

    fun navigateTopLevel(route: Any) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = ObsidianBackground,
            contentWindowInsets = WindowInsets.safeDrawing,
            bottomBar = {
                if (!useRail) {
                    NavigationBar(
                        containerColor = ObsidianSurface,
                        tonalElevation = 0.dp
                    ) {
                        destinations.forEach { dest ->
                            val selected = currentDestination?.hasRoute(dest.route::class) == true
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateTopLevel(dest.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = dest.label
                                    )
                                },
                                label = {
                                    Text(
                                        text = dest.label,
                                        style = MaterialTheme.typography.labelMedium,
                                        maxLines = 1
                                    )
                                },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = CyanSecondary,
                                    selectedTextColor = CyanSecondary,
                                    indicatorColor = CobaltPrimary.copy(alpha = 0.25f),
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                ),
                                modifier = Modifier.testTag(dest.testTag)
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail) {
                    NavigationRail(
                        containerColor = MidnightCard
                    ) {
                        destinations.forEach { dest ->
                            val selected = currentDestination?.hasRoute(dest.route::class) == true
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateTopLevel(dest.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                        contentDescription = dest.label
                                    )
                                },
                                label = {
                                    Text(
                                        text = dest.label,
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                },
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = CyanSecondary,
                                    selectedTextColor = CyanSecondary,
                                    indicatorColor = CobaltPrimary.copy(alpha = 0.25f),
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                ),
                                modifier = Modifier.testTag(dest.testTag)
                            )
                        }
                    }
                }

                NavHost(
                    navController = navController,
                    startDestination = DashboardRoute,
                    modifier = Modifier.weight(1f)
                ) {
                    composable<DashboardRoute> {
                        DashboardScreen(
                            hostState = hostState,
                            viewerState = viewerState,
                            recentHistory = history,
                            onOpenHost = { navigateTopLevel(CameraHostRoute) },
                            onOpenViewer = { navigateTopLevel(RemoteViewerRoute) },
                            onOpenHistory = { navigateTopLevel(HistoryRoute) }
                        )
                    }
                    composable<CameraHostRoute> {
                        HostScreen(
                            hostState = hostState,
                            settings = settings,
                            onAttachPreview = viewModel::attachPreviewSurfaceProvider,
                            onStartHost = viewModel::startHost,
                            onStopHost = viewModel::stopHost,
                            onSwitchLens = viewModel::switchCameraLens,
                            onSetLiveQuality = viewModel::setHostLiveQuality,
                            onSharePhotos = viewModel::shareHostPhotos,
                            onSetSharedFolder = viewModel::setHostSharedFolder,
                            onClearSharedFolder = viewModel::clearHostSharedFolder,
                            onDismissPhotoRequest = viewModel::dismissHostPhotoRequest,
                            onUpdatePhotoShareLimit = viewModel::updateHostPhotoShareLimit,
                            onUpdateRequireApproval = viewModel::updateRequireHostApproval,
                            onToggleAudio = viewModel::toggleHostAudio,
                            onRegenerateCode = viewModel::regeneratePairingCode,
                            onApproveViewer = viewModel::approveViewer,
                            onRejectViewer = viewModel::rejectViewer
                        )
                    }
                    composable<RemoteViewerRoute> {
                        ViewerScreen(
                            viewerState = viewerState,
                            settings = settings,
                            eglBaseContext = viewModel.eglBaseContext,
                            onStartDiscovery = viewModel::startViewerDiscovery,
                            onStopDiscovery = viewModel::stopViewerDiscovery,
                            onCodeChange = viewModel::updateViewerCode,
                            onModeChange = viewModel::updateViewerMode,
                            onManualAddressChange = viewModel::updateManualHostAddress,
                            onConnect = viewModel::connectViewer,
                            onDisconnect = viewModel::disconnectViewer,
                            onSwitchRemoteCamera = viewModel::requestViewerSwitchCamera,
                            onSelectRemoteQuality = viewModel::requestViewerQuality,
                            onRequestHostPhotos = viewModel::requestPhotosFromHost,
                            onListSharedFolder = viewModel::requestListHostSharedFolder,
                            onFetchFolderPhoto = viewModel::requestFetchFolderPhoto,
                            onSavePhotoToGallery = viewModel::saveViewerPhotoToGallery,
                            onCaptureSnapshot = viewModel::captureViewerSnapshot,
                            onDismissSnapshotMessage = viewModel::clearViewerSnapshotMessage
                        )
                    }
                    composable<HistoryRoute> {
                        HistoryScreen(
                            entries = history,
                            onDeleteEntry = viewModel::deleteHistoryEntry,
                            onClearAll = viewModel::clearHistory
                        )
                    }
                    composable<SettingsRoute> {
                        SettingsScreen(
                            settings = settings,
                            onUpdateDeviceName = viewModel::updateDeviceName,
                            onUpdateDefaultMode = viewModel::updateDefaultMode,
                            onUpdateRemoteSignalingUrl = viewModel::updateRemoteSignalingUrl,
                            onUpdateLocalPort = viewModel::updateLocalPort,
                            onUpdateStunUrl = viewModel::updateStunUrl,
                            onUpdateTurnConfig = viewModel::updateTurnConfig,
                            onUpdateVideoQuality = viewModel::updateVideoQuality,
                            onUpdatePairingExpiry = viewModel::updatePairingExpiry,
                            onUpdateUseFixedPairingCode = viewModel::updateUseFixedPairingCode,
                            onUpdateRequireApproval = viewModel::updateRequireHostApproval,
                            onUpdateAudioByDefault = viewModel::updateEnableAudioByDefault,
                            onUpdatePhotoShareLimit = viewModel::updateHostPhotoShareLimit,
                            onSetSharedFolder = viewModel::setHostSharedFolder,
                            onClearSharedFolder = viewModel::clearHostSharedFolder,
                            onUpdateTrustedDevicePermissions = viewModel::updateTrustedDevicePermissions,
                            onRemoveTrustedViewer = viewModel::removeTrustedViewer,
                            onClearTrustedViewers = viewModel::clearTrustedViewers
                        )
                    }
                }
            }
        }
    }
}
