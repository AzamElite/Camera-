package com.example.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.ViewGroup
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Preview
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BatterySaver
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.VideocamOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.example.data.model.CameraLensFacing
import com.example.data.model.ConnectionMode
import com.example.data.model.HostStatus
import com.example.data.model.PendingViewerRequest
import com.example.data.model.VideoQualityPreset
import com.example.data.settings.AppSettings
import com.example.service.HostSessionState
import com.example.ui.components.StatusBadge
import com.example.ui.components.TelemetryGrid
import com.example.ui.components.TransportModeSelector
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

@Composable
fun HostScreen(
    hostState: HostSessionState,
    settings: AppSettings,
    onAttachPreview: (Preview.SurfaceProvider?) -> Unit,
    onStartHost: (ConnectionMode, CameraLensFacing, Boolean) -> Unit,
    onStopHost: () -> Unit,
    onSwitchLens: () -> Unit,
    onSetLiveQuality: (VideoQualityPreset) -> Unit,
    onSharePhotos: (List<Uri>) -> Unit,
    onSetSharedFolder: (Uri) -> Unit = {},
    onClearSharedFolder: () -> Unit = {},
    onDismissPhotoRequest: () -> Unit = {},
    onUpdatePhotoShareLimit: (Int) -> Unit = {},
    onUpdateRequireApproval: (Boolean) -> Unit = {},
    onToggleAudio: (Boolean) -> Unit,
    onRegenerateCode: () -> Unit,
    onApproveViewer: (String, Boolean) -> Unit,
    onRejectViewer: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current

    var selectedMode by remember(hostState.mode, hostState.status) {
        mutableStateOf(hostState.mode)
    }
    var selectedLens by remember(hostState.lensFacing) {
        mutableStateOf(hostState.lensFacing)
    }
    var wantAudio by remember(settings.enableAudioByDefault) {
        mutableStateOf(hostState.audioEnabled || settings.enableAudioByDefault)
    }
    var permissionError by remember { mutableStateOf<String?>(null) }
    var copiedNotice by remember { mutableStateOf(false) }

    val singlePhotoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            onSharePhotos(listOf(uri))
        }
    }

    val tenPhotosLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 10)
    ) { uris ->
        if (uris.isNotEmpty()) {
            onSharePhotos(uris)
        }
    }

    val unlimitedPhotosLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetMultipleContents()
    ) { uris ->
        if (uris.isNotEmpty()) {
            onSharePhotos(uris)
        }
    }

    val sharedFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            onSetSharedFolder(uri)
        }
    }

    fun launchHostPhotoPicker() {
        when (settings.hostPhotoShareLimit) {
            1 -> singlePhotoLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
            )
            10 -> tenPhotosLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
            )
            else -> unlimitedPhotosLauncher.launch("image/*")
        }
    }

    val startPermissionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val camGranted = results[Manifest.permission.CAMERA] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        if (camGranted) {
            permissionError = null
            val micGranted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            onStartHost(selectedMode, selectedLens, wantAudio && micGranted)
        } else {
            permissionError = "Camera permission is required only while streaming. Enable Camera permission to start Host mode."
        }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        wantAudio = granted
        if (!granted) {
            permissionError = "Microphone permission declined. Streaming video-only."
        }
        if (hostState.status != HostStatus.IDLE) {
            onToggleAudio(granted)
        }
    }

    fun handleStartPressed() {
        permissionError = null
        val required = mutableListOf<String>()
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            required.add(Manifest.permission.CAMERA)
        }
        if (wantAudio &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED
        ) {
            required.add(Manifest.permission.RECORD_AUDIO)
        }
        if (required.isEmpty()) {
            onStartHost(selectedMode, selectedLens, wantAudio)
        } else {
            startPermissionsLauncher.launch(required.toTypedArray())
        }
    }

    val isActive = hostState.status != HostStatus.IDLE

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
                            text = "Camera Host",
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            text = "Foreground service • ${selectedLens.label}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    StatusBadge(
                        label = hostState.status.label,
                        accentColor = when (hostState.status) {
                            HostStatus.STREAMING -> EmeraldLive
                            HostStatus.APPROVAL_PENDING -> AmberPending
                            HostStatus.ERROR -> CrimsonAlert
                            HostStatus.IDLE -> MaterialTheme.colorScheme.onSurfaceVariant
                            else -> CyanSecondary
                        },
                        isPulsing = isActive && hostState.status != HostStatus.ERROR
                    )
                }
            }

            item {
                CameraPreviewViewport(
                    isActive = isActive,
                    hostState = hostState,
                    wantAudio = wantAudio,
                    onAttachPreview = onAttachPreview,
                    onSwitchLens = {
                        if (isActive) {
                            onSwitchLens()
                        } else {
                            selectedLens = if (selectedLens == CameraLensFacing.BACK) {
                                CameraLensFacing.FRONT
                            } else {
                                CameraLensFacing.BACK
                            }
                        }
                    },
                    onToggleAudio = {
                        val next = !wantAudio
                        if (next && ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.RECORD_AUDIO
                            ) != PackageManager.PERMISSION_GRANTED
                        ) {
                            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        } else {
                            wantAudio = next
                            if (isActive) onToggleAudio(next)
                        }
                    }
                )
            }

            // Host Approval Gate Card
            hostState.pendingRequest?.let { req ->
                item {
                    HostApprovalPromptCard(
                        request = req,
                        onApproveOnce = { onApproveViewer(req.requestId, false) },
                        onTrustAndApprove = { onApproveViewer(req.requestId, true) },
                        onReject = { onRejectViewer(req.requestId) }
                    )
                }
            }

            // Incoming Viewer Request for Photos (consented Photo Picker)
            if (hostState.viewerRequestedPhotos && hostState.connectedViewer != null) {
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        color = MidnightCardElevated,
                        border = BorderStroke(1.5.dp, AmberPending)
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "VIEWER REQUESTED PHOTOS",
                                style = MaterialTheme.typography.labelSmall,
                                color = AmberPending
                            )
                            Text(
                                text = "${hostState.connectedViewer.viewerName} asked to view photos. Pick the photos you want to share securely.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color.White
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = onDismissPhotoRequest,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp),
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, OutlineSteel)
                                ) {
                                    Text("Ignore", color = Color.White)
                                }
                                Button(
                                    onClick = ::launchHostPhotoPicker,
                                    modifier = Modifier
                                        .weight(1.4f)
                                        .height(48.dp)
                                        .testTag("host_pick_requested_photos_button"),
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = CyanSecondary,
                                        contentColor = ObsidianBackground
                                    )
                                ) {
                                    Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Pick & Share", fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }

            // Primary Start / Stop Controls
            item {
                if (!isActive) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        TransportModeSelector(
                            selectedMode = selectedMode,
                            enabled = true,
                            onSelect = { selectedMode = it }
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(MidnightCard)
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Include Microphone Audio",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "Optional — leave off for silent video streaming",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = wantAudio,
                                onCheckedChange = { checked ->
                                    if (checked && ContextCompat.checkSelfPermission(
                                            context,
                                            Manifest.permission.RECORD_AUDIO
                                        ) != PackageManager.PERMISSION_GRANTED
                                    ) {
                                        micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                    } else {
                                        wantAudio = checked
                                    }
                                },
                                colors = SwitchDefaults.colors(checkedTrackColor = CobaltPrimary)
                            )
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(MidnightCard)
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Auto-Pair Matching Code",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = if (!settings.requireHostApproval) {
                                        "Any phone entering your 6-digit code connects immediately without pop-ups"
                                    } else {
                                        "First connection asks once; trusted phones reconnect automatically"
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = !settings.requireHostApproval,
                                onCheckedChange = { autoPair -> onUpdateRequireApproval(!autoPair) },
                                colors = SwitchDefaults.colors(checkedTrackColor = EmeraldLive),
                                modifier = Modifier.testTag("host_autopair_switch")
                            )
                        }
                        Button(
                            onClick = ::handleStartPressed,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(54.dp)
                                .testTag("start_live_camera_button"),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = CobaltPrimary)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = null
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Start Live Camera", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                } else {
                    Button(
                        onClick = onStopHost,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .testTag("stop_streaming_button"),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = CrimsonAlert)
                    ) {
                        Icon(imageVector = Icons.Rounded.Stop, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Stop Streaming Immediately", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }

            if (!permissionError.isNullOrBlank() || !hostState.errorMessage.isNullOrBlank()) {
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        color = CrimsonAlert.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, CrimsonAlert.copy(alpha = 0.5f))
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = permissionError ?: hostState.errorMessage.orEmpty(),
                                style = MaterialTheme.typography.bodyMedium,
                                color = CrimsonAlert
                            )
                            if (isActive && permissionError.isNullOrBlank()) {
                                OutlinedButton(
                                    onClick = {
                                        copiedNotice = false
                                        onRegenerateCode()
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("retry_host_connection_button"),
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, CrimsonAlert.copy(alpha = 0.7f)),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Refresh,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Retry Connection")
                                }
                            }
                        }
                    }
                }
            }

            // Pairing Code Card (when active)
            if (isActive) {
                item {
                    PairingCodeCard(
                        hostState = hostState,
                        useFixedCode = settings.useFixedPairingCode,
                        totalExpirySeconds = settings.pairingExpirySeconds,
                        copiedNotice = copiedNotice,
                        onCopy = {
                            if (hostState.pairingCode.code.isNotBlank()) {
                                clipboard.setText(AnnotatedString(hostState.pairingCode.code))
                                copiedNotice = true
                            }
                        },
                        onRegenerate = {
                            copiedNotice = false
                            onRegenerateCode()
                        }
                    )
                }

                item {
                    ServerStatusCard(hostState = hostState)
                }
            }

            // Connected Viewer Card, Live Quality / Photo Share & Telemetry
            hostState.connectedViewer?.let { viewer ->
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = MidnightCard),
                        border = BorderStroke(1.dp, EmeraldLive.copy(alpha = 0.45f))
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Devices,
                                    contentDescription = null,
                                    tint = EmeraldLive,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "CONNECTED VIEWER",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = EmeraldLive
                                )
                            }
                            Column {
                                Text(
                                    text = viewer.viewerName,
                                    style = MaterialTheme.typography.titleLarge,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "${viewer.deviceModel} • ${viewer.endpointLabel}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                text = "STREAM QUALITY",
                                style = MaterialTheme.typography.labelSmall,
                                color = CyanSecondary
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                VideoQualityPreset.entries.forEach { preset ->
                                    val selected = hostState.activeQuality == preset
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
                                            .clickable { onSetLiveQuality(preset) },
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
                            Text(
                                text = "PHOTO SHARE LIMIT",
                                style = MaterialTheme.typography.labelSmall,
                                color = CyanSecondary
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                listOf(1 to "1 Photo", 10 to "10 Photos", 0 to "No Limit").forEach { (limit, label) ->
                                    val selected = settings.hostPhotoShareLimit == limit
                                    Surface(
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .clickable { onUpdatePhotoShareLimit(limit) }
                                            .testTag("host_photo_limit_$limit"),
                                        color = if (selected) CobaltPrimary else MidnightCardElevated,
                                        border = BorderStroke(
                                            1.dp,
                                            if (selected) CyanSecondary else OutlineSteel
                                        )
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Text(
                                                text = label,
                                                style = MaterialTheme.typography.labelMedium,
                                                color = Color.White,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                }
                            }
                            OutlinedButton(
                                onClick = ::launchHostPhotoPicker,
                                enabled = !hostState.isSendingPhotos,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("host_share_photos_button"),
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, CyanSecondary.copy(alpha = 0.65f))
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.PhotoLibrary,
                                    contentDescription = null,
                                    tint = CyanSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = when {
                                        hostState.isSendingPhotos -> "Sending Photos (${hostState.sendingPhotosProgress})…"
                                        hostState.sharedPhotosCount > 0 -> "Share More Photos (${hostState.sharedPhotosCount} sent)"
                                        settings.hostPhotoShareLimit == 1 -> "Pick 1 Photo to Share"
                                        settings.hostPhotoShareLimit == 10 -> "Pick up to 10 Photos"
                                        else -> "Pick Any Photos (No Limit)"
                                    },
                                    color = Color.White
                                )
                            }
                        }
                    }
                }

                item {
                    TelemetryGrid(telemetry = hostState.telemetry)
                }
            }

            // One-Time Shared Folder Access Card
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MidnightCard),
                    border = BorderStroke(
                        1.dp,
                        if (settings.sharedFolderUri.isNotBlank()) EmeraldLive.copy(alpha = 0.55f) else OutlineSteel
                    )
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.FolderOpen,
                                contentDescription = null,
                                tint = if (settings.sharedFolderUri.isNotBlank()) EmeraldLive else CyanSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "SHARED FOLDER (ONE-TIME ACCESS)",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (settings.sharedFolderUri.isNotBlank()) EmeraldLive else CyanSecondary
                            )
                        }
                        Text(
                            text = if (settings.sharedFolderUri.isNotBlank()) {
                                "Authorized folder: ${settings.sharedFolderName.ifBlank { "Selected Folder" }}. Trusted viewers can browse and download photos from this folder every time without asking again."
                            } else {
                                "Pick one photo folder once (e.g. DCIM/Camera or Pictures). Trusted viewers can access photos inside it on every reconnect with zero repeated prompts."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = { sharedFolderLauncher.launch(null) },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("host_select_shared_folder_button"),
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = CobaltPrimary)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.FolderOpen,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (settings.sharedFolderUri.isNotBlank()) "Change Folder" else "Select Folder Once",
                                    maxLines = 1
                                )
                            }
                            if (settings.sharedFolderUri.isNotBlank()) {
                                OutlinedButton(
                                    onClick = onClearSharedFolder,
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("host_revoke_shared_folder_button"),
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, CrimsonAlert.copy(alpha = 0.7f)),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = CrimsonAlert)
                                ) {
                                    Text("Revoke")
                                }
                            }
                        }
                    }
                }
            }

            // Background Keep-Alive Helper
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MidnightCard),
                    border = BorderStroke(1.dp, OutlineSteel)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.BatterySaver,
                                contentDescription = null,
                                tint = CyanSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "BACKGROUND KEEP-ALIVE",
                                style = MaterialTheme.typography.labelSmall,
                                color = CyanSecondary
                            )
                        }
                        Text(
                            text = "Uses silent minimal notification as required by Android OS so camera continues streaming with screen locked or app minimized.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedButton(
                            onClick = {
                                runCatching {
                                    context.startActivity(
                                        Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                                    )
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("host_battery_settings_button"),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, OutlineSteel)
                        ) {
                            Text("Set Battery to Unrestricted (Prevent Background Kill)")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CameraPreviewViewport(
    isActive: Boolean,
    hostState: HostSessionState,
    wantAudio: Boolean,
    onAttachPreview: (Preview.SurfaceProvider?) -> Unit,
    onSwitchLens: () -> Unit,
    onToggleAudio: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        border = BorderStroke(
            1.dp,
            if (isActive) CobaltPrimary.copy(alpha = 0.6f) else OutlineSteel
        ),
        colors = CardDefaults.cardColors(containerColor = ObsidianBackground)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(4f / 3f)
        ) {
            if (isActive) {
                var previewViewRef by remember { mutableStateOf<PreviewView?>(null) }
                AndroidView(
                    factory = { ctx ->
                        PreviewView(ctx).apply {
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                            scaleType = PreviewView.ScaleType.FILL_CENTER
                            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                            previewViewRef = this
                            onAttachPreview(surfaceProvider)
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )
                DisposableEffect(previewViewRef) {
                    previewViewRef?.let { onAttachPreview(it.surfaceProvider) }
                    onDispose { onAttachPreview(null) }
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .clip(CircleShape)
                            .background(MidnightCardElevated),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.VideocamOff,
                            contentDescription = "Camera offline",
                            tint = CyanSecondary,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "Camera Hardware Offline",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Camera access activates only when you tap Start Live Camera and stops immediately when you press Stop.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
            }

            // Top overlay controls
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp)
                    .align(Alignment.TopCenter),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                StatusBadge(
                    label = if (isActive) {
                        "${hostState.lensFacing.label} • FGS"
                    } else {
                        "Privacy Locked"
                    },
                    accentColor = if (isActive) EmeraldLive else CyanSecondary,
                    isPulsing = isActive
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    IconButton(
                        onClick = onToggleAudio,
                        colors = IconButtonDefaults.iconButtonColors(
                            containerColor = ObsidianBackground.copy(alpha = 0.72f),
                            contentColor = if (wantAudio) CyanSecondary else MaterialTheme.colorScheme.onSurfaceVariant
                        ),
                        modifier = Modifier.testTag("host_audio_toggle")
                    ) {
                        Icon(
                            imageVector = if (wantAudio) Icons.Rounded.Mic else Icons.Rounded.MicOff,
                            contentDescription = "Toggle microphone audio",
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    IconButton(
                        onClick = onSwitchLens,
                        colors = IconButtonDefaults.iconButtonColors(
                            containerColor = ObsidianBackground.copy(alpha = 0.72f),
                            contentColor = Color.White
                        ),
                        modifier = Modifier.testTag("switch_camera_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Cameraswitch,
                            contentDescription = "Switch front or rear camera",
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PairingCodeCard(
    hostState: HostSessionState,
    useFixedCode: Boolean,
    totalExpirySeconds: Int,
    copiedNotice: Boolean,
    onCopy: () -> Unit,
    onRegenerate: () -> Unit
) {
    val pairing = hostState.pairingCode
    val hasTimeLimit = !useFixedCode &&
        totalExpirySeconds > 0 &&
        pairing.expiresAtMs > 0L &&
        pairing.expiresAtMs != Long.MAX_VALUE
    val progress = if (hasTimeLimit) {
        (pairing.remainingSeconds.toFloat() / totalExpirySeconds.toFloat()).coerceIn(0f, 1f)
    } else 1f

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MidnightCard),
        border = BorderStroke(
            1.dp,
            if (hasTimeLimit && pairing.isExpired) AmberPending.copy(alpha = 0.7f) else CobaltPrimary.copy(alpha = 0.55f)
        )
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (useFixedCode) "FIXED PAIRING CODE" else "PAIRING CODE",
                    style = MaterialTheme.typography.labelSmall,
                    color = CyanSecondary
                )
                Text(
                    text = when {
                        useFixedCode -> "Fixed • Never Changes"
                        !hasTimeLimit -> "Active • No Time Limit"
                        pairing.isExpired -> "EXPIRED"
                        else -> "Expires in ${pairing.remainingSeconds}s"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (hasTimeLimit && pairing.isExpired) CrimsonAlert else EmeraldLive
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = if (pairing.code.length == 6) {
                    "${pairing.code.substring(0, 3)} ${pairing.code.substring(3, 6)}"
                } else {
                    "--- ---"
                },
                fontFamily = JetBrainsMonoFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 36.sp,
                letterSpacing = 6.sp,
                color = if (hasTimeLimit && pairing.isExpired) MaterialTheme.colorScheme.onSurfaceVariant else Color.White,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("host_pairing_code_text")
            )
            if (hasTimeLimit) {
                Spacer(modifier = Modifier.height(10.dp))
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp)),
                    color = if (pairing.remainingSeconds < 25) AmberPending else CyanSecondary,
                    trackColor = MidnightCardElevated
                )
            }
            Spacer(modifier = Modifier.height(14.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onCopy,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, OutlineSteel)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (copiedNotice) "Copied" else "Copy Code")
                }
                Button(
                    onClick = onRegenerate,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("regenerate_code_button"),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = CobaltPrimary)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("New Code")
                }
            }
        }
    }
}

@Composable
private fun ServerStatusCard(hostState: HostSessionState) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MidnightCard),
        border = BorderStroke(1.dp, OutlineSteel)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Security,
                    contentDescription = null,
                    tint = CyanSecondary,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = "SIGNALING SERVER STATUS",
                    style = MaterialTheme.typography.labelSmall,
                    color = CyanSecondary
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = hostState.mode.label,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = hostState.serverEndpointLabel.ifBlank { "Initializing socket..." },
                fontFamily = JetBrainsMonoFontFamily,
                style = MaterialTheme.typography.bodyMedium,
                color = EmeraldLive,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (hostState.mode == ConnectionMode.LOCAL_WIFI) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "NSD mDNS service broadcasting on LAN • ECDH P-256 + AES-256-GCM signaling",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun HostApprovalPromptCard(
    request: PendingViewerRequest,
    onApproveOnce: () -> Unit,
    onTrustAndApprove: () -> Unit,
    onReject: () -> Unit
) {
    AnimatedVisibility(visible = true) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MidnightCardElevated),
            border = BorderStroke(1.5.dp, CyanSecondary)
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "INCOMING VIEWER REQUEST",
                    style = MaterialTheme.typography.labelSmall,
                    color = AmberPending
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = request.viewerName,
                    style = MaterialTheme.typography.titleLarge,
                    color = Color.White
                )
                Text(
                    text = "${request.deviceModel} • ${request.endpointLabel}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "Approving remembers this phone (${request.deviceModel}) so it won't ask again next time it reconnects with your code.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(12.dp))
                Button(
                    onClick = onTrustAndApprove,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("trust_viewer_button"),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = EmeraldLive, contentColor = ObsidianBackground)
                ) {
                    Icon(Icons.Rounded.VerifiedUser, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Approve & Remember Device", fontWeight = FontWeight.Bold)
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onReject,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("deny_viewer_button"),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, CrimsonAlert),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = CrimsonAlert)
                    ) {
                        Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Decline")
                    }
                    OutlinedButton(
                        onClick = onApproveOnce,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("approve_viewer_button"),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, CyanSecondary.copy(alpha = 0.7f)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = CyanSecondary)
                    ) {
                        Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Allow Once")
                    }
                }
            }
        }
    }
}
