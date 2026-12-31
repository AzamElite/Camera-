package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.model.ConnectionMode
import com.example.data.model.VideoQualityPreset
import com.example.data.settings.AppSettings
import com.example.signaling.MqttWebSocketSignalingClient
import com.example.ui.components.EliteSectionHeader
import com.example.ui.components.TransportModeSelector
import com.example.ui.theme.CobaltPrimary
import com.example.ui.theme.CyanSecondary
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.MidnightCard
import com.example.ui.theme.MidnightCardElevated
import com.example.ui.theme.OutlineSteel

@Composable
fun SettingsScreen(
    settings: AppSettings,
    onUpdateDeviceName: (String) -> Unit,
    onUpdateDefaultMode: (ConnectionMode) -> Unit,
    onUpdateRemoteSignalingUrl: (String) -> Unit,
    onUpdateLocalPort: (Int) -> Unit,
    onUpdateStunUrl: (String) -> Unit,
    onUpdateTurnConfig: (String, String, String) -> Unit,
    onUpdateVideoQuality: (VideoQualityPreset) -> Unit,
    onUpdatePairingExpiry: (Int) -> Unit,
    onUpdateUseFixedPairingCode: (Boolean) -> Unit = {},
    onUpdateRequireApproval: (Boolean) -> Unit,
    onUpdateAudioByDefault: (Boolean) -> Unit,
    onUpdatePhotoShareLimit: (Int) -> Unit = {},
    onSetSharedFolder: (Uri) -> Unit = {},
    onClearSharedFolder: () -> Unit = {},
    onUpdateTrustedDevicePermissions: (String, Boolean, Boolean, Boolean) -> Unit = { _, _, _, _ -> },
    onRemoveTrustedViewer: (String) -> Unit = {},
    onClearTrustedViewers: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val sharedFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            onSetSharedFolder(uri)
        }
    }
    var deviceNameDraft by remember(settings.deviceName) { mutableStateOf(settings.deviceName) }
    var signalingUrlDraft by remember(settings.remoteSignalingUrl) { mutableStateOf(settings.remoteSignalingUrl) }
    var portDraft by remember(settings.localServerPort) { mutableStateOf(settings.localServerPort.toString()) }
    var stunDraft by remember(settings.stunServerUrl) { mutableStateOf(settings.stunServerUrl) }
    var turnUrlDraft by remember(settings.turnServerUrl) { mutableStateOf(settings.turnServerUrl) }
    var turnUserDraft by remember(settings.turnUsername) { mutableStateOf(settings.turnUsername) }
    var turnCredDraft by remember(settings.turnCredential) { mutableStateOf(settings.turnCredential) }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 680.dp),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item {
                Text(
                    text = "Settings",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
            }

            item {
                EliteSectionHeader(
                    title = "Identity & Network",
                    subtitle = "Configure device label, local Wi-Fi port, and remote WSS server",
                    icon = Icons.Rounded.Dns
                )
            }

            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MidnightCard),
                    border = BorderStroke(1.dp, OutlineSteel)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        OutlinedTextField(
                            value = deviceNameDraft,
                            onValueChange = {
                                deviceNameDraft = it
                                if (it.isNotBlank()) onUpdateDeviceName(it)
                            },
                            label = { Text("Device Display Name") },
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = CyanSecondary,
                                unfocusedBorderColor = OutlineSteel
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("settings_device_name")
                        )

                        Text(
                            text = "DEFAULT CONNECTION MODE",
                            style = MaterialTheme.typography.labelSmall,
                            color = CyanSecondary
                        )
                        TransportModeSelector(
                            selectedMode = settings.defaultMode,
                            onSelect = onUpdateDefaultMode
                        )

                        OutlinedTextField(
                            value = signalingUrlDraft,
                            onValueChange = {
                                signalingUrlDraft = it
                                if (it.startsWith("ws://") || it.startsWith("wss://")) {
                                    onUpdateRemoteSignalingUrl(it.trim())
                                }
                            },
                            label = { Text("Internet Relay URL (Built-in WSS MQTT or custom)") },
                            supportingText = {
                                Text("Default: wss://broker.emqx.io:8084/mqtt (works over mobile data & Internet)")
                            },
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(
                                fontFamily = JetBrainsMonoFontFamily
                            ),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = CyanSecondary,
                                unfocusedBorderColor = OutlineSteel
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("settings_remote_url")
                        )

                        if (signalingUrlDraft != MqttWebSocketSignalingClient.DEFAULT_PRIMARY_BROKER) {
                            TextButton(
                                onClick = {
                                    signalingUrlDraft = MqttWebSocketSignalingClient.DEFAULT_PRIMARY_BROKER
                                    onUpdateRemoteSignalingUrl(MqttWebSocketSignalingClient.DEFAULT_PRIMARY_BROKER)
                                },
                                modifier = Modifier.testTag("reset_default_relay_button")
                            ) {
                                Text("Use Built-in Internet Relay (broker.emqx.io)")
                            }
                        }

                        OutlinedTextField(
                            value = portDraft,
                            onValueChange = { v ->
                                val digits = v.filter { it.isDigit() }.take(5)
                                portDraft = digits
                                digits.toIntOrNull()?.takeIf { it in 1024..65535 }?.let {
                                    onUpdateLocalPort(it)
                                }
                            },
                            label = { Text("Local Wi-Fi Server Port (1024–65535)") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = CyanSecondary,
                                unfocusedBorderColor = OutlineSteel
                            ),
                            modifier = Modifier.fillMaxWidth()
                        )

                        OutlinedTextField(
                            value = stunDraft,
                            onValueChange = {
                                stunDraft = it
                                if (it.isNotBlank()) onUpdateStunUrl(it.trim())
                            },
                            label = { Text("STUN Server URL") },
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = CyanSecondary,
                                unfocusedBorderColor = OutlineSteel
                            ),
                            modifier = Modifier.fillMaxWidth()
                        )

                        OutlinedTextField(
                            value = turnUrlDraft,
                            onValueChange = {
                                turnUrlDraft = it
                                onUpdateTurnConfig(it.trim(), turnUserDraft, turnCredDraft)
                            },
                            label = { Text("TURN Server URL (optional for strict NAT)") },
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = CyanSecondary,
                                unfocusedBorderColor = OutlineSteel
                            ),
                            modifier = Modifier.fillMaxWidth()
                        )

                        if (turnUrlDraft.isNotBlank()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedTextField(
                                    value = turnUserDraft,
                                    onValueChange = {
                                        turnUserDraft = it
                                        onUpdateTurnConfig(turnUrlDraft, it, turnCredDraft)
                                    },
                                    label = { Text("TURN User") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = turnCredDraft,
                                    onValueChange = {
                                        turnCredDraft = it
                                        onUpdateTurnConfig(turnUrlDraft, turnUserDraft, it)
                                    },
                                    label = { Text("TURN Credential") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }

            item {
                EliteSectionHeader(
                    title = "Stream Quality",
                    subtitle = "Target CameraX + WebRTC encoder profile",
                    icon = Icons.Rounded.HighQuality
                )
            }

            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MidnightCard),
                    border = BorderStroke(1.dp, OutlineSteel)
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        VideoQualityPreset.entries.forEach { preset ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { onUpdateVideoQuality(preset) }
                                    .padding(horizontal = 8.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = settings.videoQuality == preset,
                                    onClick = { onUpdateVideoQuality(preset) },
                                    colors = RadioButtonDefaults.colors(selectedColor = CyanSecondary)
                                )
                                Column {
                                    Text(
                                        text = preset.label,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = Color.White
                                    )
                                    Text(
                                        text = "Max ${preset.maxBitrateKbps} kbps • Hardware VP8/H.264",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item {
                EliteSectionHeader(
                    title = "Security & Privacy",
                    subtitle = "Enforce explicit pairing approval and automatic expiry",
                    icon = Icons.Rounded.Security
                )
            }

            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = MidnightCard),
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
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Use Fixed Pairing Code",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = Color.White
                                )
                                Text(
                                    text = if (settings.permanentPairingCode.length == 6) {
                                        "Saved code ${settings.permanentPairingCode} stays the same every time"
                                    } else {
                                        "Keep the same 6-digit code across restarts until you tap New Code"
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = settings.useFixedPairingCode,
                                onCheckedChange = onUpdateUseFixedPairingCode,
                                colors = SwitchDefaults.colors(checkedTrackColor = CobaltPrimary),
                                modifier = Modifier.testTag("settings_fixed_code_switch")
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Require Host Approval",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = Color.White
                                )
                                Text(
                                    text = "Viewers must be manually accepted before video streams",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = settings.requireHostApproval,
                                onCheckedChange = onUpdateRequireApproval,
                                colors = SwitchDefaults.colors(checkedTrackColor = CobaltPrimary)
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Include Audio by Default",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = Color.White
                                )
                                Text(
                                    text = "Microphone remains optional and off unless enabled",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = settings.enableAudioByDefault,
                                onCheckedChange = onUpdateAudioByDefault,
                                colors = SwitchDefaults.colors(checkedTrackColor = CobaltPrimary)
                            )
                        }

                        Text(
                            text = "PAIRING CODE EXPIRY DURATION",
                            style = MaterialTheme.typography.labelSmall,
                            color = CyanSecondary
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf(0, 60, 180, 300).forEach { seconds ->
                                val selected = settings.pairingExpirySeconds == seconds
                                Surface(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable { onUpdatePairingExpiry(seconds) },
                                    color = if (selected) CobaltPrimary else MidnightCardElevated,
                                    border = BorderStroke(
                                        1.dp,
                                        if (selected) CyanSecondary else OutlineSteel
                                    )
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = if (seconds == 0) "No Limit" else "${seconds}s",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = Color.White
                                        )
                                    }
                                }
                            }
                        }

                        Text(
                            text = "HOST PHOTO SHARING LIMIT",
                            style = MaterialTheme.typography.labelSmall,
                            color = CyanSecondary
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf(1 to "1 Photo", 10 to "10 Photos", 0 to "No Limit").forEach { (limit, label) ->
                                val selected = settings.hostPhotoShareLimit == limit
                                Surface(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable { onUpdatePhotoShareLimit(limit) }
                                        .testTag("settings_photo_limit_$limit"),
                                    color = if (selected) CobaltPrimary else MidnightCardElevated,
                                    border = BorderStroke(
                                        1.dp,
                                        if (selected) CyanSecondary else OutlineSteel
                                    )
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.labelLarge,
                                            color = Color.White,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }

                        Text(
                            text = "SHARED FOLDER ACCESS (ONE-TIME)",
                            style = MaterialTheme.typography.labelSmall,
                            color = CyanSecondary
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedButton(
                                onClick = { sharedFolderLauncher.launch(null) },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("settings_pick_shared_folder_button"),
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, CyanSecondary.copy(alpha = 0.65f))
                            ) {
                                Text(
                                    text = if (settings.sharedFolderUri.isNotBlank()) {
                                        "Folder: ${settings.sharedFolderName.ifBlank { "Selected" }}"
                                    } else {
                                        "Pick Folder Once"
                                    },
                                    maxLines = 1
                                )
                            }
                            if (settings.sharedFolderUri.isNotBlank()) {
                                TextButton(onClick = onClearSharedFolder) {
                                    Text("Revoke")
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Saved Trusted Devices (${settings.trustedViewerDevices.size.coerceAtLeast(settings.trustedViewerIds.size)})",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = Color.White
                                )
                                Text(
                                    text = "Approved phones save their model history and reconnect automatically without approval pop-ups",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (settings.trustedViewerIds.isNotEmpty()) {
                                TextButton(onClick = onClearTrustedViewers) {
                                    Text("Clear All")
                                }
                            }
                        }

                        if (settings.trustedViewerDevices.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                settings.trustedViewerDevices.forEach { device ->
                                    Surface(
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(12.dp),
                                        color = MidnightCardElevated,
                                        border = BorderStroke(1.dp, OutlineSteel)
                                    ) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 12.dp, vertical = 10.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = device.viewerName,
                                                        style = MaterialTheme.typography.titleSmall,
                                                        color = Color.White
                                                    )
                                                    Text(
                                                        text = "Model: ${device.deviceModel} • Auto-Allowed",
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = CyanSecondary
                                                    )
                                                }
                                                TextButton(
                                                    onClick = { onRemoveTrustedViewer(device.deviceId) }
                                                ) {
                                                    Text("Remove")
                                                }
                                            }
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                listOf(
                                                    Triple("Cam", device.canSwitchCamera) { next: Boolean ->
                                                        onUpdateTrustedDevicePermissions(
                                                            device.deviceId,
                                                            next,
                                                            device.canChangeQuality,
                                                            device.canAccessSharedFolder
                                                        )
                                                    },
                                                    Triple("Quality", device.canChangeQuality) { next: Boolean ->
                                                        onUpdateTrustedDevicePermissions(
                                                            device.deviceId,
                                                            device.canSwitchCamera,
                                                            next,
                                                            device.canAccessSharedFolder
                                                        )
                                                    },
                                                    Triple("Folder", device.canAccessSharedFolder) { next: Boolean ->
                                                        onUpdateTrustedDevicePermissions(
                                                            device.deviceId,
                                                            device.canSwitchCamera,
                                                            device.canChangeQuality,
                                                            next
                                                        )
                                                    }
                                                ).forEach { (label, enabled, onToggle) ->
                                                    Surface(
                                                        modifier = Modifier
                                                            .weight(1f)
                                                            .height(48.dp)
                                                            .clip(RoundedCornerShape(10.dp))
                                                            .clickable { onToggle(!enabled) },
                                                        color = if (enabled) CobaltPrimary.copy(alpha = 0.85f) else MidnightCard,
                                                        border = BorderStroke(
                                                            1.dp,
                                                            if (enabled) CyanSecondary else OutlineSteel
                                                        )
                                                    ) {
                                                        Box(contentAlignment = Alignment.Center) {
                                                            Text(
                                                                text = "$label: ${if (enabled) "ON" else "OFF"}",
                                                                style = MaterialTheme.typography.labelMedium,
                                                                color = Color.White,
                                                                maxLines = 1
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
                                .height(48.dp),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, OutlineSteel)
                        ) {
                            Text("Background Battery Settings (Keep Streaming Alive)")
                        }
                    }
                }
            }
        }
    }
}
