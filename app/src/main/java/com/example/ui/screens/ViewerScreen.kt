package com.example.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.WifiFind
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.example.data.model.CameraLensFacing
import com.example.data.model.ConnectionMode
import com.example.data.model.DiscoveredHost
import com.example.data.model.SharedFolderPhotoItem
import com.example.data.model.SharedGalleryPhoto
import com.example.data.model.VideoQualityPreset
import com.example.data.model.ViewerStatus
import com.example.data.settings.AppSettings
import com.example.service.ViewerSessionState
import com.example.ui.components.StatusBadge
import com.example.ui.components.TelemetryGrid
import com.example.ui.components.TransportModeSelector
import com.example.ui.components.WebRtcTextureVideoView
import com.example.ui.theme.AmberPending
import com.example.ui.theme.CobaltPrimary
import com.example.ui.theme.CrimsonAlert
import com.example.ui.theme.CyanSecondary
import com.example.ui.theme.EmeraldLive
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.MidnightCard
import com.example.ui.theme.MidnightCardElevated
import com.example.ui.theme.ObsidianBackground
import com.example.ui.theme.OutlineSteel
import org.webrtc.EglBase
import org.webrtc.VideoTrack

@Composable
fun ViewerScreen(
    viewerState: ViewerSessionState,
    settings: AppSettings,
    eglBaseContext: EglBase.Context,
    onStartDiscovery: () -> Unit,
    onStopDiscovery: () -> Unit,
    onCodeChange: (String) -> Unit,
    onModeChange: (ConnectionMode) -> Unit,
    onManualAddressChange: (String) -> Unit,
    onConnect: (DiscoveredHost?) -> Unit,
    onDisconnect: () -> Unit,
    onSwitchRemoteCamera: () -> Unit = {},
    onSelectRemoteQuality: (VideoQualityPreset) -> Unit = {},
    onRequestHostPhotos: () -> Unit = {},
    onListSharedFolder: () -> Unit = {},
    onFetchFolderPhoto: (SharedFolderPhotoItem) -> Unit = {},
    onSavePhotoToGallery: (SharedGalleryPhoto) -> Unit = {},
    onCaptureSnapshot: () -> Unit = {},
    onDismissSnapshotMessage: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    DisposableEffect(viewerState.mode) {
        if (viewerState.mode == ConnectionMode.LOCAL_WIFI) {
            onStartDiscovery()
        }
        onDispose {
            onStopDiscovery()
        }
    }

    var selectedHost by remember { mutableStateOf<DiscoveredHost?>(null) }
    var isFullscreen by remember { mutableStateOf(false) }
    var showGalleryDialog by remember { mutableStateOf(false) }
    var previewPhoto by remember { mutableStateOf<SharedGalleryPhoto?>(null) }

    val isBusy = viewerState.status == ViewerStatus.CONNECTING ||
        viewerState.status == ViewerStatus.AWAITING_APPROVAL ||
        viewerState.status == ViewerStatus.STREAMING

    if (viewerState.status != ViewerStatus.STREAMING && isFullscreen) {
        isFullscreen = false
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 680.dp),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "Remote Viewer",
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            text = if (viewerState.connectedHostName.isNotBlank() && isBusy) {
                                "Host: ${viewerState.connectedHostName} • ${viewerState.hostLensFacing.label}"
                            } else {
                                "Enter 6-digit code to pair"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    StatusBadge(
                        label = viewerState.status.label,
                        accentColor = when (viewerState.status) {
                            ViewerStatus.STREAMING -> EmeraldLive
                            ViewerStatus.AWAITING_APPROVAL -> AmberPending
                            ViewerStatus.ERROR -> CrimsonAlert
                            ViewerStatus.CONNECTING -> CyanSecondary
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        isPulsing = isBusy
                    )
                }
            }

            // Live WebRTC Video Viewport (paused when Fullscreen Dialog renders the VideoTrack)
            if (!isFullscreen) {
                item {
                    RemoteVideoViewport(
                        viewerState = viewerState,
                        eglBaseContext = eglBaseContext,
                        onEnterFullscreen = { isFullscreen = true }
                    )
                }
            }

            if (viewerState.status == ViewerStatus.STREAMING) {
                item {
                    RemoteStreamControlsCard(
                        viewerState = viewerState,
                        onSwitchRemoteCamera = onSwitchRemoteCamera,
                        onSelectRemoteQuality = onSelectRemoteQuality,
                        onCaptureSnapshot = onCaptureSnapshot,
                        onOpenGallery = { showGalleryDialog = true },
                        onEnterFullscreen = { isFullscreen = true }
                    )
                }
            } else if (viewerState.galleryPhotos.isNotEmpty()) {
                item {
                    OutlinedButton(
                        onClick = { showGalleryDialog = true },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("viewer_gallery_button"),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, CyanSecondary.copy(alpha = 0.65f))
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PhotoLibrary,
                            contentDescription = null,
                            tint = CyanSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Open Viewer Gallery (${viewerState.galleryPhotos.size})")
                    }
                }
            }

            viewerState.snapshotMessage?.let { msg ->
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        color = EmeraldLive.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, EmeraldLive.copy(alpha = 0.45f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = msg,
                                style = MaterialTheme.typography.bodyMedium,
                                color = EmeraldLive,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = onDismissSnapshotMessage) {
                                Text("OK", color = Color.White)
                            }
                        }
                    }
                }
            }

            // Connect / Disconnect controls
            if (isBusy) {
                item {
                    Button(
                        onClick = onDisconnect,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .testTag("viewer_disconnect_button"),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = CrimsonAlert)
                    ) {
                        Icon(imageVector = Icons.Rounded.LinkOff, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Disconnect", style = MaterialTheme.typography.labelLarge)
                    }
                }
            } else {
                item {
                    TransportModeSelector(
                        selectedMode = viewerState.mode,
                        enabled = true,
                        onSelect = {
                            selectedHost = null
                            onModeChange(it)
                        }
                    )
                }

                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(20.dp),
                        colors = CardDefaults.cardColors(containerColor = MidnightCard),
                        border = BorderStroke(1.dp, OutlineSteel)
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(
                                text = "6-DIGIT PAIRING CODE",
                                style = MaterialTheme.typography.labelSmall,
                                color = CyanSecondary
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            OutlinedTextField(
                                value = viewerState.pairingCodeInput,
                                onValueChange = onCodeChange,
                                placeholder = {
                                    Text(
                                        "000000",
                                        fontFamily = JetBrainsMonoFontFamily,
                                        letterSpacing = 6.sp
                                    )
                                },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                textStyle = MaterialTheme.typography.headlineMedium.copy(
                                    fontFamily = JetBrainsMonoFontFamily,
                                    letterSpacing = 8.sp,
                                    textAlign = TextAlign.Center
                                ),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = CyanSecondary,
                                    unfocusedBorderColor = OutlineSteel,
                                    focusedTextColor = Color.White,
                                    unfocusedTextColor = Color.White
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("viewer_code_input")
                            )
                            if (settings.lastViewerPairingCode.length == 6 &&
                                viewerState.pairingCodeInput == settings.lastViewerPairingCode
                            ) {
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = "Remembered code loaded — tap Connect to reconnect automatically",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = EmeraldLive
                                )
                            }

                            Spacer(modifier = Modifier.height(14.dp))

                            if (viewerState.mode == ConnectionMode.LOCAL_WIFI) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "DISCOVERED HOSTS ON WI-FI",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    IconButton(
                                        onClick = onStartDiscovery,
                                        modifier = Modifier.testTag("refresh_nsd_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Refresh,
                                            contentDescription = "Refresh discovered hosts",
                                            tint = CyanSecondary,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }

                                if (viewerState.discoveredHosts.isEmpty()) {
                                    Surface(
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(12.dp),
                                        color = MidnightCardElevated
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.WifiFind,
                                                contentDescription = null,
                                                tint = CyanSecondary,
                                                modifier = Modifier.size(20.dp)
                                            )
                                            Text(
                                                text = "Scanning Wi-Fi for Elite Camera hosts… or enter Host IP below.",
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                } else {
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        viewerState.discoveredHosts.forEach { host ->
                                            val isPicked = selectedHost == host
                                            Surface(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(RoundedCornerShape(12.dp))
                                                    .border(
                                                        1.dp,
                                                        if (isPicked) CyanSecondary else OutlineSteel,
                                                        RoundedCornerShape(12.dp)
                                                    )
                                                    .clickable { selectedHost = host },
                                                color = if (isPicked) CobaltPrimary.copy(alpha = 0.22f) else MidnightCardElevated
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(12.dp),
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Column {
                                                        Text(
                                                            text = host.serviceName,
                                                            style = MaterialTheme.typography.titleMedium,
                                                            color = Color.White
                                                        )
                                                        Text(
                                                            text = "${host.hostAddress}:${host.port}",
                                                            fontFamily = JetBrainsMonoFontFamily,
                                                            style = MaterialTheme.typography.bodyMedium,
                                                            color = CyanSecondary
                                                        )
                                                    }
                                                    if (isPicked) {
                                                        StatusBadge(
                                                            label = "Selected",
                                                            accentColor = EmeraldLive
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }

                                Spacer(modifier = Modifier.height(10.dp))
                                OutlinedTextField(
                                    value = viewerState.manualHostAddress,
                                    onValueChange = onManualAddressChange,
                                    label = { Text("Direct Host IP (optional, e.g. 192.168.1.42:8443)") },
                                    singleLine = true,
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = CobaltPrimary,
                                        unfocusedBorderColor = OutlineSteel
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("viewer_manual_ip_input")
                                )
                            } else {
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp),
                                    color = MidnightCardElevated
                                ) {
                                    Column(modifier = Modifier.padding(12.dp)) {
                                        Text(
                                            text = "INTERNET TLS SIGNALING RELAY",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = CyanSecondary
                                        )
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text(
                                            text = if (settings.remoteSignalingUrl.contains("broker.emqx.io") ||
                                                settings.remoteSignalingUrl.contains("broker.hivemq.com")
                                            ) {
                                                "Built-in Public TLS Relay (${settings.remoteSignalingUrl})"
                                            } else {
                                                settings.remoteSignalingUrl
                                            },
                                            fontFamily = JetBrainsMonoFontFamily,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = Color.White,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(14.dp))
                            Button(
                                onClick = { onConnect(selectedHost) },
                                enabled = viewerState.pairingCodeInput.length == 6,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(52.dp)
                                    .testTag("viewer_connect_button"),
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = CobaltPrimary)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CastConnected,
                                    contentDescription = null
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Connect to Camera Host", style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                }
            }

            if (!viewerState.errorMessage.isNullOrBlank()) {
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        color = CrimsonAlert.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, CrimsonAlert.copy(alpha = 0.5f))
                    ) {
                        Text(
                            text = viewerState.errorMessage,
                            style = MaterialTheme.typography.bodyMedium,
                            color = CrimsonAlert,
                            modifier = Modifier.padding(14.dp)
                        )
                    }
                }
            }

            if (viewerState.status == ViewerStatus.STREAMING) {
                item {
                    TelemetryGrid(telemetry = viewerState.telemetry)
                }
            }
        }
    }

    val track = viewerState.remoteVideoTrack
    if (isFullscreen && track != null && viewerState.status == ViewerStatus.STREAMING) {
        FullscreenVideoDialog(
            viewerState = viewerState,
            videoTrack = track,
            eglBaseContext = eglBaseContext,
            onSwitchRemoteCamera = onSwitchRemoteCamera,
            onSelectRemoteQuality = onSelectRemoteQuality,
            onCaptureSnapshot = onCaptureSnapshot,
            onExitFullscreen = { isFullscreen = false },
            onDisconnect = {
                isFullscreen = false
                onDisconnect()
            }
        )
    }

    if (showGalleryDialog) {
        ViewerGalleryDialog(
            photos = viewerState.galleryPhotos,
            isStreaming = viewerState.status == ViewerStatus.STREAMING,
            canBrowseSharedFolder = viewerState.canBrowseSharedFolder,
            sharedFolderName = viewerState.hostSharedFolderName,
            folderItems = viewerState.hostFolderItems,
            isLoadingFolder = viewerState.isLoadingFolder,
            previewPhoto = previewPhoto,
            onSelectPhoto = { previewPhoto = it },
            onClearPreview = { previewPhoto = null },
            onRequestHostPhotos = onRequestHostPhotos,
            onListSharedFolder = onListSharedFolder,
            onFetchFolderPhoto = onFetchFolderPhoto,
            onSavePhotoToGallery = onSavePhotoToGallery,
            onDismiss = {
                previewPhoto = null
                showGalleryDialog = false
            }
        )
    }
}

@Composable
private fun RemoteStreamControlsCard(
    viewerState: ViewerSessionState,
    onSwitchRemoteCamera: () -> Unit,
    onSelectRemoteQuality: (VideoQualityPreset) -> Unit,
    onCaptureSnapshot: () -> Unit,
    onOpenGallery: () -> Unit,
    onEnterFullscreen: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MidnightCard),
        border = BorderStroke(1.dp, OutlineSteel)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onSwitchRemoteCamera,
                    enabled = viewerState.canSwitchRemoteCamera,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("viewer_switch_host_camera_button"),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = CobaltPrimary)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Cameraswitch,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = when {
                            !viewerState.canSwitchRemoteCamera -> "Cam Locked"
                            viewerState.hostLensFacing == CameraLensFacing.BACK -> "Use Front Cam"
                            else -> "Use Rear Cam"
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                OutlinedButton(
                    onClick = onEnterFullscreen,
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("viewer_fullscreen_button"),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, CyanSecondary.copy(alpha = 0.7f))
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Fullscreen,
                        contentDescription = "Enter fullscreen",
                        tint = CyanSecondary,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Full", color = Color.White)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onCaptureSnapshot,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("viewer_capture_snapshot_button"),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, EmeraldLive.copy(alpha = 0.65f))
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PhotoCamera,
                        contentDescription = null,
                        tint = EmeraldLive,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Snapshot", color = Color.White)
                }
                OutlinedButton(
                    onClick = onOpenGallery,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("viewer_open_gallery_button"),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, OutlineSteel)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PhotoLibrary,
                        contentDescription = null,
                        tint = CyanSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Gallery (${viewerState.galleryPhotos.size})", color = Color.White)
                }
            }

            if (viewerState.canChangeRemoteQuality) {
                Text(
                    text = "REMOTE QUALITY CONTROL",
                    style = MaterialTheme.typography.labelSmall,
                    color = CyanSecondary
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    VideoQualityPreset.entries.forEach { preset ->
                        val selected = viewerState.activeQuality == preset
                        val shortLabel = when (preset) {
                            VideoQualityPreset.AUTO_SPEED -> "Auto"
                            VideoQualityPreset.SD_480P_30 -> "480p"
                            VideoQualityPreset.HD_720P_30 -> "720p"
                            VideoQualityPreset.FHD_1080P_30 -> "1080p"
                        }
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onSelectRemoteQuality(preset) }
                                .testTag("viewer_quality_${preset.name.lowercase()}"),
                            color = if (selected) CobaltPrimary else MidnightCardElevated,
                            border = BorderStroke(
                                1.dp,
                                if (selected) CyanSecondary else OutlineSteel
                            )
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = shortLabel,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color.White,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RemoteVideoViewport(
    viewerState: ViewerSessionState,
    eglBaseContext: EglBase.Context,
    onEnterFullscreen: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        border = BorderStroke(
            1.dp,
            if (viewerState.status == ViewerStatus.STREAMING) EmeraldLive.copy(alpha = 0.6f) else OutlineSteel
        ),
        colors = CardDefaults.cardColors(containerColor = ObsidianBackground)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 10f),
            contentAlignment = Alignment.Center
        ) {
            val track = viewerState.remoteVideoTrack
            if (track != null && (viewerState.status == ViewerStatus.STREAMING || viewerState.status == ViewerStatus.CONNECTING)) {
                WebRtcTextureVideoView(
                    videoTrack = track,
                    eglBaseContext = eglBaseContext,
                    fillScreen = false,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Column(
                    modifier = Modifier.padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    if (viewerState.status == ViewerStatus.CONNECTING ||
                        viewerState.status == ViewerStatus.AWAITING_APPROVAL
                    ) {
                        CircularProgressIndicator(
                            color = CyanSecondary,
                            modifier = Modifier.size(36.dp)
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = if (viewerState.status == ViewerStatus.AWAITING_APPROVAL) {
                                "Waiting for Host Approval…"
                            } else {
                                "Negotiating Encrypted WebRTC Stream…"
                            },
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White,
                            textAlign = TextAlign.Center
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(54.dp)
                                .clip(CircleShape)
                                .background(MidnightCardElevated),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Lock,
                                contentDescription = "Encrypted viewer standby",
                                tint = CyanSecondary,
                                modifier = Modifier.size(26.dp)
                            )
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = "Encrypted Remote Feed Ready",
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Enter the 6-digit code shown on the Camera Host phone to begin.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }

            if (viewerState.status == ViewerStatus.STREAMING) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .padding(10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    StatusBadge(
                        label = "${viewerState.telemetry.resolution} • ${viewerState.telemetry.fps}fps • ${viewerState.telemetry.latencyMs}ms",
                        accentColor = EmeraldLive,
                        isPulsing = true
                    )
                    IconButton(
                        onClick = onEnterFullscreen,
                        colors = IconButtonDefaults.iconButtonColors(
                            containerColor = ObsidianBackground.copy(alpha = 0.72f),
                            contentColor = Color.White
                        ),
                        modifier = Modifier.testTag("viewport_fullscreen_icon")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Fullscreen,
                            contentDescription = "Fullscreen stream",
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

@Composable
private fun FullscreenVideoDialog(
    viewerState: ViewerSessionState,
    videoTrack: VideoTrack,
    eglBaseContext: EglBase.Context,
    onSwitchRemoteCamera: () -> Unit,
    onSelectRemoteQuality: (VideoQualityPreset) -> Unit,
    onCaptureSnapshot: () -> Unit,
    onExitFullscreen: () -> Unit,
    onDisconnect: () -> Unit
) {
    var showHud by remember { mutableStateOf(true) }
    var fillScreen by remember { mutableStateOf(false) }
    var isLandscape by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }

    DisposableEffect(isLandscape) {
        val prev = activity?.requestedOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        if (isLandscape) {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
        onDispose {
            activity?.requestedOrientation = prev
        }
    }

    Dialog(
        onDismissRequest = onExitFullscreen,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        val dialogWindow = (LocalView.current.parent as? DialogWindowProvider)?.window
        DisposableEffect(dialogWindow) {
            if (dialogWindow != null) {
                WindowCompat.setDecorFitsSystemWindows(dialogWindow, false)
                val controller = WindowInsetsControllerCompat(dialogWindow, dialogWindow.decorView)
                controller.systemBarsBehavior =
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                controller.hide(WindowInsetsCompat.Type.systemBars())
            }
            onDispose {
                if (dialogWindow != null) {
                    val controller = WindowInsetsControllerCompat(dialogWindow, dialogWindow.decorView)
                    controller.show(WindowInsetsCompat.Type.systemBars())
                }
            }
        }

        BackHandler { onExitFullscreen() }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) { showHud = !showHud }
        ) {
            WebRtcTextureVideoView(
                videoTrack = videoTrack,
                eglBaseContext = eglBaseContext,
                fillScreen = fillScreen,
                modifier = Modifier.fillMaxSize()
            )

            if (showHud) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .safeDrawingPadding()
                        .align(Alignment.TopCenter)
                        .padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    StatusBadge(
                        label = "${viewerState.telemetry.resolution} • ${viewerState.telemetry.latencyMs}ms • ${viewerState.hostLensFacing.label}",
                        accentColor = EmeraldLive,
                        isPulsing = true
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        IconButton(
                            onClick = { fillScreen = !fillScreen },
                            colors = IconButtonDefaults.iconButtonColors(
                                containerColor = ObsidianBackground.copy(alpha = 0.78f),
                                contentColor = if (fillScreen) CyanSecondary else Color.White
                            ),
                            modifier = Modifier.testTag("toggle_fill_fullscreen_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AspectRatio,
                                contentDescription = if (fillScreen) "Fit video" else "Fill screen",
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        IconButton(
                            onClick = { isLandscape = !isLandscape },
                            colors = IconButtonDefaults.iconButtonColors(
                                containerColor = ObsidianBackground.copy(alpha = 0.78f),
                                contentColor = if (isLandscape) CyanSecondary else Color.White
                            ),
                            modifier = Modifier.testTag("toggle_landscape_fullscreen_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ScreenRotation,
                                contentDescription = "Rotate fullscreen",
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        IconButton(
                            onClick = onExitFullscreen,
                            colors = IconButtonDefaults.iconButtonColors(
                                containerColor = ObsidianBackground.copy(alpha = 0.78f),
                                contentColor = Color.White
                            ),
                            modifier = Modifier.testTag("exit_fullscreen_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.FullscreenExit,
                                contentDescription = "Exit fullscreen",
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .safeDrawingPadding()
                        .align(Alignment.BottomCenter)
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (viewerState.canChangeRemoteQuality) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            VideoQualityPreset.entries.forEach { preset ->
                                val selected = viewerState.activeQuality == preset
                                val shortLabel = when (preset) {
                                    VideoQualityPreset.AUTO_SPEED -> "Auto"
                                    VideoQualityPreset.SD_480P_30 -> "480p"
                                    VideoQualityPreset.HD_720P_30 -> "720p"
                                    VideoQualityPreset.FHD_1080P_30 -> "1080p"
                                }
                                Surface(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable { onSelectRemoteQuality(preset) },
                                    color = if (selected) CobaltPrimary.copy(alpha = 0.9f) else ObsidianBackground.copy(alpha = 0.75f),
                                    border = BorderStroke(1.dp, if (selected) CyanSecondary else OutlineSteel)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(shortLabel, style = MaterialTheme.typography.labelMedium, color = Color.White)
                                    }
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = onSwitchRemoteCamera,
                            enabled = viewerState.canSwitchRemoteCamera,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = CobaltPrimary.copy(alpha = 0.9f))
                        ) {
                            Icon(Icons.Rounded.Cameraswitch, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                when {
                                    !viewerState.canSwitchRemoteCamera -> "Cam Locked"
                                    viewerState.hostLensFacing == CameraLensFacing.BACK -> "Front Cam"
                                    else -> "Rear Cam"
                                }
                            )
                        }
                        Button(
                            onClick = onCaptureSnapshot,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = EmeraldLive.copy(alpha = 0.85f), contentColor = ObsidianBackground)
                        ) {
                            Icon(Icons.Rounded.PhotoCamera, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Snapshot", fontWeight = FontWeight.Bold)
                        }
                        IconButton(
                            onClick = onDisconnect,
                            colors = IconButtonDefaults.iconButtonColors(
                                containerColor = CrimsonAlert,
                                contentColor = Color.White
                            ),
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(Icons.Rounded.LinkOff, contentDescription = "Disconnect stream")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ViewerGalleryDialog(
    photos: List<SharedGalleryPhoto>,
    isStreaming: Boolean,
    canBrowseSharedFolder: Boolean,
    sharedFolderName: String,
    folderItems: List<SharedFolderPhotoItem>,
    isLoadingFolder: Boolean,
    previewPhoto: SharedGalleryPhoto?,
    onSelectPhoto: (SharedGalleryPhoto) -> Unit,
    onClearPreview: () -> Unit,
    onRequestHostPhotos: () -> Unit,
    onListSharedFolder: () -> Unit,
    onFetchFolderPhoto: (SharedFolderPhotoItem) -> Unit,
    onSavePhotoToGallery: (SharedGalleryPhoto) -> Unit,
    onDismiss: () -> Unit
) {
    DisposableEffect(isStreaming, canBrowseSharedFolder, sharedFolderName) {
        if (isStreaming && canBrowseSharedFolder && sharedFolderName.isNotBlank() && folderItems.isEmpty()) {
            onListSharedFolder()
        }
        onDispose {}
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            shape = RoundedCornerShape(20.dp),
            color = MidnightCard,
            border = BorderStroke(1.dp, OutlineSteel)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (previewPhoto != null) previewPhoto.title else "Viewer Gallery (${photos.size})",
                        style = MaterialTheme.typography.titleLarge,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = if (previewPhoto != null) onClearPreview else onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close gallery", tint = Color.White)
                    }
                }

                if (previewPhoto != null) {
                    val bmp = remember(previewPhoto.id) {
                        BitmapFactory.decodeByteArray(previewPhoto.jpegBytes, 0, previewPhoto.jpegBytes.size)?.asImageBitmap()
                    }
                    if (bmp != null) {
                        Image(
                            bitmap = bmp,
                            contentDescription = previewPhoto.title,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(4f / 3f)
                                .clip(RoundedCornerShape(14.dp))
                                .background(ObsidianBackground)
                        )
                    }
                    Button(
                        onClick = { onSavePhotoToGallery(previewPhoto) },
                        enabled = !previewPhoto.isSavedToDevice,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = EmeraldLive,
                            contentColor = ObsidianBackground
                        )
                    ) {
                        Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (previewPhoto.isSavedToDevice) "Saved to Phone Gallery" else "Save to Phone Gallery",
                            fontWeight = FontWeight.Bold
                        )
                    }
                } else {
                    if (isStreaming && canBrowseSharedFolder) {
                        OutlinedButton(
                            onClick = onListSharedFolder,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("browse_host_folder_button"),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, CyanSecondary.copy(alpha = 0.7f))
                        ) {
                            Icon(
                                Icons.Rounded.FolderOpen,
                                contentDescription = null,
                                tint = CyanSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = when {
                                    isLoadingFolder -> "Loading Host Folder…"
                                    sharedFolderName.isNotBlank() -> "Browse Host Folder: $sharedFolderName"
                                    else -> "Browse Host Shared Folder"
                                },
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        if (folderItems.isNotEmpty()) {
                            Text(
                                text = "HOST FOLDER PHOTOS (${folderItems.size}) — TAP TO VIEW",
                                style = MaterialTheme.typography.labelSmall,
                                color = EmeraldLive
                            )
                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(160.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                items(folderItems, key = { it.docId }) { item ->
                                    Surface(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(48.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .clickable { onFetchFolderPhoto(item) },
                                        color = MidnightCardElevated,
                                        border = BorderStroke(1.dp, OutlineSteel)
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text(
                                                text = item.displayName,
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = Color.White,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                            Icon(
                                                imageVector = Icons.Rounded.Download,
                                                contentDescription = "Fetch photo",
                                                tint = CyanSecondary,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (isStreaming) {
                        Button(
                            onClick = {
                                onRequestHostPhotos()
                                onDismiss()
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("request_host_photos_button"),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = CobaltPrimary)
                        ) {
                            Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Request Photos from Host Phone")
                        }
                    }
                    if (photos.isEmpty()) {
                        Text(
                            text = "No snapshots or shared photos yet. Tap Snapshot during live stream, browse the Host shared folder, or tap Request Photos from Host Phone.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(photos, key = { it.id }) { photo ->
                                val thumb = remember(photo.id) {
                                    BitmapFactory.decodeByteArray(photo.jpegBytes, 0, photo.jpegBytes.size)?.asImageBitmap()
                                }
                                Card(
                                    modifier = Modifier
                                        .width(150.dp)
                                        .clickable { onSelectPhoto(photo) },
                                    shape = RoundedCornerShape(14.dp),
                                    colors = CardDefaults.cardColors(containerColor = MidnightCardElevated),
                                    border = BorderStroke(1.dp, OutlineSteel)
                                ) {
                                    Column {
                                        if (thumb != null) {
                                            Image(
                                                bitmap = thumb,
                                                contentDescription = photo.title,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(110.dp)
                                            )
                                        }
                                        Text(
                                            text = photo.title,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = Color.White,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.padding(8.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
