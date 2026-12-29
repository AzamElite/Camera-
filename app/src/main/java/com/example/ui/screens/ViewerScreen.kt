package com.example.ui.screens

import android.view.ViewGroup
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.WifiFind
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.data.model.ConnectionMode
import com.example.data.model.DiscoveredHost
import com.example.data.model.ViewerStatus
import com.example.data.settings.AppSettings
import com.example.service.ViewerSessionState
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
import org.webrtc.EglBase
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer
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

    val isBusy = viewerState.status == ViewerStatus.CONNECTING ||
        viewerState.status == ViewerStatus.AWAITING_APPROVAL ||
        viewerState.status == ViewerStatus.STREAMING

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
                                "Host: ${viewerState.connectedHostName}"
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

            // Live WebRTC Video Viewport
            item {
                RemoteVideoViewport(
                    viewerState = viewerState,
                    eglBaseContext = eglBaseContext
                )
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
}

@Composable
private fun RemoteVideoViewport(
    viewerState: ViewerSessionState,
    eglBaseContext: EglBase.Context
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
                WebRtcVideoRenderer(
                    videoTrack = track,
                    eglBaseContext = eglBaseContext,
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
                        .align(Alignment.TopStart)
                        .padding(12.dp)
                ) {
                    StatusBadge(
                        label = "${viewerState.telemetry.resolution} • ${viewerState.telemetry.latencyMs}ms",
                        accentColor = EmeraldLive,
                        isPulsing = true
                    )
                }
            }
        }
    }
}

@Composable
private fun WebRtcVideoRenderer(
    videoTrack: VideoTrack,
    eglBaseContext: EglBase.Context,
    modifier: Modifier = Modifier
) {
    var rendererRef by remember { mutableStateOf<SurfaceViewRenderer?>(null) }

    AndroidView(
        factory = { ctx ->
            SurfaceViewRenderer(ctx).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                init(eglBaseContext, null)
                setMirror(false)
                setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FIT)
                setEnableHardwareScaler(true)
                rendererRef = this
            }
        },
        modifier = modifier
    )

    DisposableEffect(videoTrack, rendererRef) {
        val renderer = rendererRef
        if (renderer != null) {
            videoTrack.setEnabled(true)
            videoTrack.addSink(renderer)
        }
        onDispose {
            if (renderer != null) {
                runCatching { videoTrack.removeSink(renderer) }
                runCatching { renderer.clearImage() }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { rendererRef?.release() }
            rendererRef = null
        }
    }
}
