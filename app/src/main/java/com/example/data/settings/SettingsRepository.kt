package com.example.data.settings

import android.content.Context
import android.os.Build
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.model.ConnectionMode
import com.example.data.model.TrustedViewerDevice
import com.example.data.model.VideoQualityPreset
import com.example.signaling.MqttWebSocketSignalingClient
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.util.UUID

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "elite_camera_settings"
)

data class AppSettings(
    val deviceName: String = "${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL}",
    val viewerDeviceId: String = "",
    val trustedViewerIds: Set<String> = emptySet(),
    val trustedViewerDevices: List<TrustedViewerDevice> = emptyList(),
    val defaultMode: ConnectionMode = ConnectionMode.LOCAL_WIFI,
    val remoteSignalingUrl: String = MqttWebSocketSignalingClient.DEFAULT_PRIMARY_BROKER,
    val localServerPort: Int = 8443,
    val stunServerUrl: String = "stun:stun.l.google.com:19302",
    val turnServerUrl: String = "",
    val turnUsername: String = "",
    val turnCredential: String = "",
    val videoQuality: VideoQualityPreset = VideoQualityPreset.AUTO_SPEED,
    val pairingExpirySeconds: Int = 0,
    val requireHostApproval: Boolean = true,
    val enableAudioByDefault: Boolean = false,
    val hostPhotoShareLimit: Int = 0, // 0 = No Limit, 1 = 1 Photo, 10 = 10 Photos
    val useFixedPairingCode: Boolean = true,
    val permanentPairingCode: String = "",
    val lastViewerPairingCode: String = "",
    val sharedFolderUri: String = "",
    val sharedFolderName: String = ""
)

class SettingsRepository(private val context: Context) {

    private object Keys {
        val DEVICE_NAME = stringPreferencesKey("device_name")
        val VIEWER_DEVICE_ID = stringPreferencesKey("viewer_device_id")
        val TRUSTED_VIEWER_IDS = stringSetPreferencesKey("trusted_viewer_ids")
        val TRUSTED_VIEWER_RECORDS = stringSetPreferencesKey("trusted_viewer_records")
        val DEFAULT_MODE = stringPreferencesKey("default_mode")
        val REMOTE_SIGNALING_URL = stringPreferencesKey("remote_signaling_url")
        val LOCAL_SERVER_PORT = intPreferencesKey("local_server_port")
        val STUN_SERVER_URL = stringPreferencesKey("stun_server_url")
        val TURN_SERVER_URL = stringPreferencesKey("turn_server_url")
        val TURN_USERNAME = stringPreferencesKey("turn_username")
        val TURN_CREDENTIAL = stringPreferencesKey("turn_credential")
        val VIDEO_QUALITY = stringPreferencesKey("video_quality")
        val PAIRING_EXPIRY_SECONDS = intPreferencesKey("pairing_expiry_seconds")
        val REQUIRE_HOST_APPROVAL = booleanPreferencesKey("require_host_approval")
        val ENABLE_AUDIO = booleanPreferencesKey("enable_audio")
        val HOST_PHOTO_SHARE_LIMIT = intPreferencesKey("host_photo_share_limit")
        val USE_FIXED_PAIRING_CODE = booleanPreferencesKey("use_fixed_pairing_code")
        val PERMANENT_PAIRING_CODE = stringPreferencesKey("permanent_pairing_code")
        val LAST_VIEWER_PAIRING_CODE = stringPreferencesKey("last_viewer_pairing_code")
        val SHARED_FOLDER_URI = stringPreferencesKey("shared_folder_uri")
        val SHARED_FOLDER_NAME = stringPreferencesKey("shared_folder_name")
    }

    companion object {
        fun normalizeRemoteSignalingUrl(raw: String?): String {
            val trimmed = raw?.trim().orEmpty()
            val lower = trimmed.lowercase()
            return if (trimmed.isBlank() ||
                lower.contains("example.com") ||
                lower.contains("example.org") ||
                lower.contains("localhost") ||
                (!lower.startsWith("wss://") && !lower.startsWith("ws://"))
            ) {
                MqttWebSocketSignalingClient.DEFAULT_PRIMARY_BROKER
            } else {
                trimmed
            }
        }
        fun encodeTrustedRecord(device: TrustedViewerDevice): String {
            val safeName = device.viewerName.replace("|", " ").trim().ifBlank { "Trusted Viewer" }
            val safeModel = device.deviceModel.replace("|", " ").trim().ifBlank { "Android" }
            return "${device.deviceId}|$safeName|$safeModel|${device.approvedAtMs}|${device.canSwitchCamera}|${device.canChangeQuality}|${device.canAccessSharedFolder}"
        }

        fun decodeTrustedRecord(raw: String): TrustedViewerDevice? {
            val parts = raw.split("|")
            if (parts.isEmpty() || parts[0].isBlank()) return null
            return TrustedViewerDevice(
                deviceId = parts[0],
                viewerName = parts.getOrNull(1).orEmpty().ifBlank { "Trusted Viewer" },
                deviceModel = parts.getOrNull(2).orEmpty().ifBlank { "Android" },
                approvedAtMs = parts.getOrNull(3)?.toLongOrNull() ?: 0L,
                canSwitchCamera = parts.getOrNull(4)?.toBooleanStrictOrNull() ?: true,
                canChangeQuality = parts.getOrNull(5)?.toBooleanStrictOrNull() ?: true,
                canAccessSharedFolder = parts.getOrNull(6)?.toBooleanStrictOrNull() ?: true
            )
        }
    }

    val settings: Flow<AppSettings> = context.settingsDataStore.data.map { prefs ->
        val default = AppSettings()
        val records = (prefs[Keys.TRUSTED_VIEWER_RECORDS] ?: emptySet())
            .mapNotNull(::decodeTrustedRecord)
            .sortedByDescending { it.approvedAtMs }
        val ids = (prefs[Keys.TRUSTED_VIEWER_IDS] ?: emptySet()) + records.map { it.deviceId }
        AppSettings(
            deviceName = prefs[Keys.DEVICE_NAME]?.takeIf { it.isNotBlank() } ?: default.deviceName,
            viewerDeviceId = prefs[Keys.VIEWER_DEVICE_ID].orEmpty(),
            trustedViewerIds = ids,
            trustedViewerDevices = records,
            defaultMode = prefs[Keys.DEFAULT_MODE]?.let { name ->
                ConnectionMode.entries.find { it.name == name }
            } ?: default.defaultMode,
            remoteSignalingUrl = normalizeRemoteSignalingUrl(prefs[Keys.REMOTE_SIGNALING_URL]),
            localServerPort = prefs[Keys.LOCAL_SERVER_PORT] ?: default.localServerPort,
            stunServerUrl = prefs[Keys.STUN_SERVER_URL]?.takeIf { it.isNotBlank() }
                ?: default.stunServerUrl,
            turnServerUrl = prefs[Keys.TURN_SERVER_URL] ?: default.turnServerUrl,
            turnUsername = prefs[Keys.TURN_USERNAME] ?: default.turnUsername,
            turnCredential = prefs[Keys.TURN_CREDENTIAL] ?: default.turnCredential,
            videoQuality = prefs[Keys.VIDEO_QUALITY]?.let { name ->
                VideoQualityPreset.entries.find { it.name == name }
            } ?: default.videoQuality,
            pairingExpirySeconds = prefs[Keys.PAIRING_EXPIRY_SECONDS] ?: default.pairingExpirySeconds,
            requireHostApproval = prefs[Keys.REQUIRE_HOST_APPROVAL] ?: default.requireHostApproval,
            enableAudioByDefault = prefs[Keys.ENABLE_AUDIO] ?: default.enableAudioByDefault,
            hostPhotoShareLimit = prefs[Keys.HOST_PHOTO_SHARE_LIMIT] ?: default.hostPhotoShareLimit,
            useFixedPairingCode = prefs[Keys.USE_FIXED_PAIRING_CODE] ?: default.useFixedPairingCode,
            permanentPairingCode = prefs[Keys.PERMANENT_PAIRING_CODE].orEmpty(),
            lastViewerPairingCode = prefs[Keys.LAST_VIEWER_PAIRING_CODE].orEmpty(),
            sharedFolderUri = prefs[Keys.SHARED_FOLDER_URI].orEmpty(),
            sharedFolderName = prefs[Keys.SHARED_FOLDER_NAME].orEmpty()
        )
    }

    suspend fun getOrCreateViewerDeviceId(): String {
        val existing = settings.first().viewerDeviceId
        if (existing.isNotBlank()) return existing
        val generated = UUID.randomUUID().toString()
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.VIEWER_DEVICE_ID] = generated
        }
        return generated
    }

    suspend fun getOrCreatePermanentPairingCode(generator: () -> String): String {
        val existing = settings.first().permanentPairingCode
        if (existing.length == 6 && existing.all { it.isDigit() }) return existing
        val generated = generator()
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.PERMANENT_PAIRING_CODE] = generated
        }
        return generated
    }

    suspend fun savePermanentPairingCode(code: String) {
        if (code.length != 6 || !code.all { it.isDigit() }) return
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.PERMANENT_PAIRING_CODE] = code
        }
    }

    suspend fun saveLastViewerPairingCode(code: String) {
        if (code.length != 6 || !code.all { it.isDigit() }) return
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.LAST_VIEWER_PAIRING_CODE] = code
        }
    }

    suspend fun setSharedFolder(uri: String, name: String) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.SHARED_FOLDER_URI] = uri
            prefs[Keys.SHARED_FOLDER_NAME] = name
        }
    }

    suspend fun clearSharedFolder() {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.SHARED_FOLDER_URI] = ""
            prefs[Keys.SHARED_FOLDER_NAME] = ""
        }
    }

    suspend fun trustViewerDevice(
        viewerDeviceId: String,
        viewerName: String = "Trusted Viewer",
        deviceModel: String = "Android",
        canSwitchCamera: Boolean = true,
        canChangeQuality: Boolean = true,
        canAccessSharedFolder: Boolean = true
    ) {
        if (viewerDeviceId.isBlank()) return
        val record = TrustedViewerDevice(
            deviceId = viewerDeviceId,
            viewerName = viewerName,
            deviceModel = deviceModel,
            approvedAtMs = System.currentTimeMillis(),
            canSwitchCamera = canSwitchCamera,
            canChangeQuality = canChangeQuality,
            canAccessSharedFolder = canAccessSharedFolder
        )
        context.settingsDataStore.edit { prefs ->
            val currentIds = prefs[Keys.TRUSTED_VIEWER_IDS] ?: emptySet()
            prefs[Keys.TRUSTED_VIEWER_IDS] = currentIds + viewerDeviceId
            val currentRecords = (prefs[Keys.TRUSTED_VIEWER_RECORDS] ?: emptySet())
                .filterNot { it.startsWith("$viewerDeviceId|") }
                .toSet()
            prefs[Keys.TRUSTED_VIEWER_RECORDS] = currentRecords + encodeTrustedRecord(record)
        }
    }

    suspend fun updateTrustedDevicePermissions(
        deviceId: String,
        canSwitchCamera: Boolean,
        canChangeQuality: Boolean,
        canAccessSharedFolder: Boolean
    ) {
        if (deviceId.isBlank()) return
        context.settingsDataStore.edit { prefs ->
            val existing = (prefs[Keys.TRUSTED_VIEWER_RECORDS] ?: emptySet())
                .mapNotNull(::decodeTrustedRecord)
                .firstOrNull { it.deviceId == deviceId } ?: return@edit
            val updated = existing.copy(
                canSwitchCamera = canSwitchCamera,
                canChangeQuality = canChangeQuality,
                canAccessSharedFolder = canAccessSharedFolder
            )
            val others = (prefs[Keys.TRUSTED_VIEWER_RECORDS] ?: emptySet())
                .filterNot { it.startsWith("$deviceId|") }
                .toSet()
            prefs[Keys.TRUSTED_VIEWER_RECORDS] = others + encodeTrustedRecord(updated)
        }
    }

    suspend fun removeTrustedViewer(viewerDeviceId: String) {
        if (viewerDeviceId.isBlank()) return
        context.settingsDataStore.edit { prefs ->
            val currentIds = prefs[Keys.TRUSTED_VIEWER_IDS] ?: emptySet()
            prefs[Keys.TRUSTED_VIEWER_IDS] = currentIds - viewerDeviceId
            val currentRecords = (prefs[Keys.TRUSTED_VIEWER_RECORDS] ?: emptySet())
                .filterNot { it.startsWith("$viewerDeviceId|") }
                .toSet()
            prefs[Keys.TRUSTED_VIEWER_RECORDS] = currentRecords
        }
    }

    suspend fun clearTrustedViewers() {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.TRUSTED_VIEWER_IDS] = emptySet()
            prefs[Keys.TRUSTED_VIEWER_RECORDS] = emptySet()
        }
    }

    suspend fun updateSettings(transform: (AppSettings) -> AppSettings) {
        context.settingsDataStore.edit { prefs ->
            val current = AppSettings(
                deviceName = prefs[Keys.DEVICE_NAME] ?: AppSettings().deviceName,
                viewerDeviceId = prefs[Keys.VIEWER_DEVICE_ID].orEmpty(),
                trustedViewerIds = prefs[Keys.TRUSTED_VIEWER_IDS] ?: emptySet(),
                defaultMode = prefs[Keys.DEFAULT_MODE]?.let { n ->
                    ConnectionMode.entries.find { it.name == n }
                } ?: ConnectionMode.LOCAL_WIFI,
                remoteSignalingUrl = normalizeRemoteSignalingUrl(prefs[Keys.REMOTE_SIGNALING_URL]),
                localServerPort = prefs[Keys.LOCAL_SERVER_PORT] ?: 8443,
                stunServerUrl = prefs[Keys.STUN_SERVER_URL] ?: AppSettings().stunServerUrl,
                turnServerUrl = prefs[Keys.TURN_SERVER_URL] ?: "",
                turnUsername = prefs[Keys.TURN_USERNAME] ?: "",
                turnCredential = prefs[Keys.TURN_CREDENTIAL] ?: "",
                videoQuality = prefs[Keys.VIDEO_QUALITY]?.let { n ->
                    VideoQualityPreset.entries.find { it.name == n }
                } ?: VideoQualityPreset.AUTO_SPEED,
                pairingExpirySeconds = prefs[Keys.PAIRING_EXPIRY_SECONDS] ?: 0,
                requireHostApproval = prefs[Keys.REQUIRE_HOST_APPROVAL] ?: true,
                enableAudioByDefault = prefs[Keys.ENABLE_AUDIO] ?: false,
                hostPhotoShareLimit = prefs[Keys.HOST_PHOTO_SHARE_LIMIT] ?: 0,
                useFixedPairingCode = prefs[Keys.USE_FIXED_PAIRING_CODE] ?: true,
                permanentPairingCode = prefs[Keys.PERMANENT_PAIRING_CODE].orEmpty(),
                lastViewerPairingCode = prefs[Keys.LAST_VIEWER_PAIRING_CODE].orEmpty(),
                sharedFolderUri = prefs[Keys.SHARED_FOLDER_URI].orEmpty(),
                sharedFolderName = prefs[Keys.SHARED_FOLDER_NAME].orEmpty()
            )
            val updated = transform(current)
            prefs[Keys.DEVICE_NAME] = updated.deviceName
            prefs[Keys.DEFAULT_MODE] = updated.defaultMode.name
            prefs[Keys.REMOTE_SIGNALING_URL] = normalizeRemoteSignalingUrl(updated.remoteSignalingUrl)
            prefs[Keys.LOCAL_SERVER_PORT] = updated.localServerPort.coerceIn(1024, 65535)
            prefs[Keys.STUN_SERVER_URL] = updated.stunServerUrl
            prefs[Keys.TURN_SERVER_URL] = updated.turnServerUrl
            prefs[Keys.TURN_USERNAME] = updated.turnUsername
            prefs[Keys.TURN_CREDENTIAL] = updated.turnCredential
            prefs[Keys.VIDEO_QUALITY] = updated.videoQuality.name
            prefs[Keys.PAIRING_EXPIRY_SECONDS] = if (updated.pairingExpirySeconds <= 0) {
                0
            } else {
                updated.pairingExpirySeconds.coerceIn(30, 600)
            }
            prefs[Keys.REQUIRE_HOST_APPROVAL] = updated.requireHostApproval
            prefs[Keys.ENABLE_AUDIO] = updated.enableAudioByDefault
            prefs[Keys.HOST_PHOTO_SHARE_LIMIT] = when (updated.hostPhotoShareLimit) {
                1, 10 -> updated.hostPhotoShareLimit
                else -> 0
            }
            prefs[Keys.USE_FIXED_PAIRING_CODE] = updated.useFixedPairingCode
            if (updated.permanentPairingCode.length == 6) {
                prefs[Keys.PERMANENT_PAIRING_CODE] = updated.permanentPairingCode
            }
            if (updated.lastViewerPairingCode.length == 6) {
                prefs[Keys.LAST_VIEWER_PAIRING_CODE] = updated.lastViewerPairingCode
            }
        }
    }
}
