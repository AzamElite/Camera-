package com.example.data.model

enum class ConnectionMode(val label: String, val subtitle: String) {
    LOCAL_WIFI("Local Wi-Fi", "Direct LAN WebSocket + NSD discovery"),
    REMOTE_RELAY("Remote Internet", "Secure WSS signaling server + STUN/TURN")
}

enum class CameraLensFacing(val label: String) {
    BACK("Rear Camera"),
    FRONT("Front Camera")
}

enum class VideoQualityPreset(
    val label: String,
    val width: Int,
    val height: Int,
    val fps: Int,
    val minBitrateKbps: Int,
    val startBitrateKbps: Int,
    val maxBitrateKbps: Int
) {
    AUTO_SPEED("Auto (Wi-Fi FHD / Data HD)", 1280, 720, 30, 1800, 3200, 6500),
    SD_480P_30("480p • 30 FPS", 640, 480, 30, 700, 1100, 1800),
    HD_720P_30("720p HD • 30 FPS", 1280, 720, 30, 1600, 2800, 5000),
    FHD_1080P_30("1080p FHD • 30 FPS", 1920, 1080, 30, 2800, 4500, 8000)
}

enum class HostStatus(val label: String) {
    IDLE("Standby"),
    STARTING("Starting Server & Camera"),
    WAITING_FOR_VIEWER("Awaiting Viewer"),
    APPROVAL_PENDING("Approval Required"),
    STREAMING("Live Encrypted Stream"),
    ERROR("Host Error")
}

enum class ViewerStatus(val label: String) {
    IDLE("Ready to Connect"),
    DISCOVERING("Discovering Host"),
    CONNECTING("Handshaking"),
    AWAITING_APPROVAL("Waiting for Host Approval"),
    STREAMING("Live Stream Active"),
    DISCONNECTED("Disconnected"),
    ERROR("Connection Failed")
}

enum class SessionRole(val label: String) {
    HOST("Camera Host"),
    VIEWER("Remote Viewer")
}

data class PairingCodeState(
    val code: String = "",
    val expiresAtMs: Long = 0L,
    val remainingSeconds: Int = 0,
    val isExpired: Boolean = false
)

data class PendingViewerRequest(
    val requestId: String,
    val viewerDeviceId: String = "",
    val viewerName: String,
    val deviceModel: String,
    val endpointLabel: String,
    val requestedAtMs: Long
)

data class ConnectedViewerInfo(
    val viewerId: String,
    val viewerName: String,
    val deviceModel: String,
    val endpointLabel: String,
    val connectedAtMs: Long,
    val isEncryptedDtls: Boolean = true
)

data class StreamTelemetry(
    val resolution: String = "--",
    val fps: Int = 0,
    val bitrateKbps: Int = 0,
    val latencyMs: Int = 0,
    val packetLossPct: Float = 0f,
    val codec: String = "VP8 / H.264",
    val encryptionCipher: String = "DTLS-SRTP AES_128_GCM"
)

data class DiscoveredHost(
    val serviceName: String,
    val hostAddress: String,
    val port: Int
)

data class TrustedViewerDevice(
    val deviceId: String,
    val viewerName: String,
    val deviceModel: String,
    val approvedAtMs: Long,
    val canSwitchCamera: Boolean = true,
    val canChangeQuality: Boolean = true,
    val canAccessSharedFolder: Boolean = true
)

data class SharedFolderPhotoItem(
    val docId: String,
    val displayName: String,
    val sizeBytes: Long = 0L
)

data class SharedGalleryPhoto(
    val id: String,
    val title: String,
    val jpegBytes: ByteArray,
    val receivedAtMs: Long,
    val isLocalCapture: Boolean = false,
    val isSavedToDevice: Boolean = false
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is SharedGalleryPhoto) return false
        return id == other.id && title == other.title && receivedAtMs == other.receivedAtMs &&
            isSavedToDevice == other.isSavedToDevice
    }

    override fun hashCode(): Int = id.hashCode()
}
