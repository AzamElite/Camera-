package com.example.service

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import android.util.Log
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.core.content.ContextCompat
import com.example.data.local.ConnectionHistoryEntity
import com.example.data.local.ConnectionHistoryRepository
import com.example.data.local.SharedFolderHelper
import com.example.data.model.CameraLensFacing
import com.example.data.model.ConnectedViewerInfo
import com.example.data.model.ConnectionMode
import com.example.data.model.DiscoveredHost
import com.example.data.model.HostStatus
import com.example.data.model.PairingCodeState
import com.example.data.model.PendingViewerRequest
import com.example.data.model.SessionRole
import com.example.data.model.SharedFolderPhotoItem
import com.example.data.model.SharedGalleryPhoto
import com.example.data.model.StreamTelemetry
import com.example.data.model.TrustedViewerDevice
import com.example.data.model.VideoQualityPreset
import com.example.data.model.ViewerStatus
import com.example.data.settings.AppSettings
import com.example.data.settings.SettingsRepository
import com.example.security.PairingCodeGenerator
import com.example.security.SignalCrypto
import com.example.signaling.DecryptedRtcPayload
import com.example.signaling.LocalNsdHelper
import com.example.signaling.LocalWebSocketSignalingServer
import com.example.signaling.MqttWebSocketSignalingClient
import com.example.signaling.SignalTypes
import com.example.signaling.SignalingClient
import com.example.signaling.SignalingEnvelope
import com.example.signaling.signalingJson
import com.example.webrtc.WebRtcEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import org.webrtc.PeerConnection
import org.webrtc.VideoTrack
import java.io.ByteArrayOutputStream
import java.security.KeyPair
import java.util.UUID

data class HostSessionState(
    val status: HostStatus = HostStatus.IDLE,
    val mode: ConnectionMode = ConnectionMode.LOCAL_WIFI,
    val lensFacing: CameraLensFacing = CameraLensFacing.BACK,
    val activeQuality: VideoQualityPreset = VideoQualityPreset.AUTO_SPEED,
    val audioEnabled: Boolean = false,
    val pairingCode: PairingCodeState = PairingCodeState(),
    val localIpAddress: String? = null,
    val localPort: Int = 8443,
    val serverEndpointLabel: String = "",
    val pendingRequest: PendingViewerRequest? = null,
    val connectedViewer: ConnectedViewerInfo? = null,
    val viewerRequestedPhotos: Boolean = false,
    val sharedPhotosCount: Int = 0,
    val isSendingPhotos: Boolean = false,
    val sendingPhotosProgress: String = "",
    val telemetry: StreamTelemetry = StreamTelemetry(),
    val errorMessage: String? = null,
    val sessionStartedAtMs: Long = 0L
)

data class ViewerSessionState(
    val status: ViewerStatus = ViewerStatus.IDLE,
    val mode: ConnectionMode = ConnectionMode.LOCAL_WIFI,
    val pairingCodeInput: String = "",
    val manualHostAddress: String = "",
    val discoveredHosts: List<DiscoveredHost> = emptyList(),
    val connectedHostName: String = "",
    val hostLensFacing: CameraLensFacing = CameraLensFacing.BACK,
    val activeQuality: VideoQualityPreset = VideoQualityPreset.AUTO_SPEED,
    val galleryPhotos: List<SharedGalleryPhoto> = emptyList(),
    val hostSharedFolderName: String = "",
    val hostFolderItems: List<SharedFolderPhotoItem> = emptyList(),
    val canSwitchRemoteCamera: Boolean = true,
    val canChangeRemoteQuality: Boolean = true,
    val canBrowseSharedFolder: Boolean = true,
    val isLoadingFolder: Boolean = false,
    val snapshotMessage: String? = null,
    val telemetry: StreamTelemetry = StreamTelemetry(),
    val remoteVideoTrack: VideoTrack? = null,
    val errorMessage: String? = null,
    val connectedAtMs: Long = 0L
)

class StreamController(
    private val context: Context,
    private val settingsRepository: SettingsRepository,
    private val historyRepository: ConnectionHistoryRepository,
    private val nsdHelper: LocalNsdHelper,
    val webRtcEngine: WebRtcEngine
) {
    companion object {
        private const val TAG = "StreamController"
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _hostState = MutableStateFlow(HostSessionState())
    val hostState: StateFlow<HostSessionState> = _hostState.asStateFlow()

    private val _viewerState = MutableStateFlow(ViewerSessionState())
    val viewerState: StateFlow<ViewerSessionState> = _viewerState.asStateFlow()

    private val _previewSurfaceProvider = MutableStateFlow<Preview.SurfaceProvider?>(null)
    val previewSurfaceProvider: StateFlow<Preview.SurfaceProvider?> =
        _previewSurfaceProvider.asStateFlow()

    private var localServer: LocalWebSocketSignalingServer? = null
    private var remoteHostSignalClient: SignalingClient? = null
    private var remoteHostMqttClient: MqttWebSocketSignalingClient? = null
    private var activeHostMqttRoomTopic: String? = null
    private var viewerSignalClient: SignalingClient? = null
    private var viewerMqttClient: MqttWebSocketSignalingClient? = null
    private var viewerMqttRoomTopic: String? = null

    private var hostTickerJob: Job? = null
    private var viewerStatsJob: Job? = null
    private var viewerTimeoutJob: Job? = null
    private var nsdCollectorJob: Job? = null

    private var hostId: String = SignalCrypto.randomSessionId().take(12)
    private var activeViewerRequestId: String? = null
    private var activeViewerDeviceId: String? = null
    private var hostAesKey: ByteArray? = null
    private var hostRemoteKeyPair: KeyPair? = null
    private var pendingViewerPubKeys = mutableMapOf<String, String>()
    private var pendingViewerRequests = mutableMapOf<String, PendingViewerRequest>()

    private var viewerKeyPair: KeyPair? = null
    private var viewerAesKey: ByteArray? = null
    private var viewerRequestId: String = ""
    private var viewerDeviceId: String = ""
    private var viewerConnectedHostLabel: String = ""
    private var viewerEndpointUsed: String = ""
    private val pendingPhotoChunks = mutableMapOf<String, MutableMap<Int, String>>()

    private var cachedSettings: AppSettings = AppSettings()
    private val trustedIdsMemory = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val trustedDevicesMemory = java.util.concurrent.ConcurrentHashMap<String, TrustedViewerDevice>()

    init {
        scope.launch {
            settingsRepository.settings.collect { settings ->
                cachedSettings = settings
                trustedIdsMemory.clear()
                trustedIdsMemory.addAll(settings.trustedViewerIds)
                trustedDevicesMemory.clear()
                settings.trustedViewerDevices.forEach { trustedDevicesMemory[it.deviceId] = it }
                if (_hostState.value.status == HostStatus.IDLE) {
                    _hostState.update {
                        it.copy(
                            mode = settings.defaultMode,
                            localPort = settings.localServerPort
                        )
                    }
                }
                if (_viewerState.value.status == ViewerStatus.IDLE) {
                    _viewerState.update {
                        it.copy(
                            mode = settings.defaultMode,
                            pairingCodeInput = it.pairingCodeInput.ifBlank { settings.lastViewerPairingCode }
                        )
                    }
                }
            }
        }
        nsdCollectorJob = scope.launch {
            nsdHelper.discoveredHosts.collect { hosts ->
                _viewerState.update { it.copy(discoveredHosts = hosts) }
            }
        }
    }

    fun attachPreviewSurfaceProvider(provider: Preview.SurfaceProvider?) {
        _previewSurfaceProvider.value = provider
    }

    fun requestStartHost(
        mode: ConnectionMode,
        lensFacing: CameraLensFacing,
        audioEnabled: Boolean
    ) {
        scope.launch {
            val settings = settingsRepository.settings.first()
            cachedSettings = settings
            val hasMicPermission = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            val effectiveAudio = audioEnabled && hasMicPermission

            _hostState.update {
                it.copy(
                    status = HostStatus.STARTING,
                    mode = mode,
                    lensFacing = lensFacing,
                    activeQuality = settings.videoQuality,
                    audioEnabled = effectiveAudio,
                    sharedPhotosCount = 0,
                    errorMessage = null,
                    pendingRequest = null,
                    connectedViewer = null,
                    telemetry = StreamTelemetry()
                )
            }

            val intent = Intent(context, CameraStreamService::class.java).apply {
                action = CameraStreamService.ACTION_START_HOST
                putExtra(CameraStreamService.EXTRA_INCLUDE_AUDIO, effectiveAudio)
            }
            ContextCompat.startForegroundService(context, intent)
        }
    }

    fun requestStopHost() {
        val intent = Intent(context, CameraStreamService::class.java).apply {
            action = CameraStreamService.ACTION_STOP_HOST
        }
        context.startService(intent)
        // Also immediately tear down state in case service hasn't bound yet
        teardownHostInternal(statusReason = "Stopped by Host")
    }

    fun switchHostCameraLens() {
        val current = _hostState.value
        val next = if (current.lensFacing == CameraLensFacing.BACK) {
            CameraLensFacing.FRONT
        } else {
            CameraLensFacing.BACK
        }
        _hostState.update { it.copy(lensFacing = next) }
        val intent = Intent(context, CameraStreamService::class.java).apply {
            action = CameraStreamService.ACTION_SWITCH_CAMERA
        }
        context.startService(intent)
        activeViewerRequestId?.let { reqId ->
            sendEncryptedToViewer(
                reqId,
                DecryptedRtcPayload(kind = "host_state", command = "lens", arg = next.name)
            )
        }
    }

    fun resolveActiveHostQuality(): VideoQualityPreset {
        return webRtcEngine.resolveEffectiveQuality(_hostState.value.activeQuality)
    }

    fun setHostLiveQuality(preset: VideoQualityPreset) {
        _hostState.update { it.copy(activeQuality = preset) }
        val effective = webRtcEngine.updateHostVideoQuality(preset)
        if (_hostState.value.status != HostStatus.IDLE) {
            val intent = Intent(context, CameraStreamService::class.java).apply {
                action = CameraStreamService.ACTION_UPDATE_QUALITY
            }
            context.startService(intent)
            activeViewerRequestId?.let { reqId ->
                sendEncryptedToViewer(
                    reqId,
                    DecryptedRtcPayload(kind = "host_state", command = "quality", arg = effective.name)
                )
            }
        }
    }

    fun dismissHostPhotoRequest() {
        _hostState.update { it.copy(viewerRequestedPhotos = false) }
    }

    fun shareHostPhotosWithViewer(uris: List<Uri>) {
        val reqId = activeViewerRequestId ?: return
        if (uris.isEmpty()) return
        val limit = cachedSettings.hostPhotoShareLimit
        val selected = if (limit > 0) uris.take(limit) else uris
        _hostState.update {
            it.copy(
                viewerRequestedPhotos = false,
                isSendingPhotos = true,
                sendingPhotosProgress = "0/${selected.size}"
            )
        }
        scope.launch {
            try {
                val baseNumber = _hostState.value.sharedPhotosCount
                selected.forEachIndexed { idx, uri ->
                    if (activeViewerRequestId != reqId) return@launch
                    val jpegBytes = withContext(Dispatchers.IO) { compressUriToShareJpeg(uri) }
                    if (jpegBytes != null && jpegBytes.isNotEmpty()) {
                        val b64 = Base64.encodeToString(jpegBytes, Base64.NO_WRAP)
                        val chunkSize = 14_000
                        val chunks = b64.chunked(chunkSize)
                        val chunkId = UUID.randomUUID().toString().take(8)
                        val title = "Shared Photo ${baseNumber + idx + 1}"
                        chunks.forEachIndexed { cIdx, piece ->
                            if (activeViewerRequestId != reqId) return@launch
                            sendEncryptedToViewer(
                                reqId,
                                DecryptedRtcPayload(
                                    kind = "photo_chunk",
                                    arg = title,
                                    chunkId = chunkId,
                                    chunkIndex = cIdx,
                                    chunkTotal = chunks.size,
                                    data = piece
                                )
                            )
                            delay(40L)
                        }
                        _hostState.update {
                            it.copy(
                                sharedPhotosCount = it.sharedPhotosCount + 1,
                                sendingPhotosProgress = "${idx + 1}/${selected.size}"
                            )
                        }
                    }
                }
            } finally {
                _hostState.update { it.copy(isSendingPhotos = false, sendingPhotosProgress = "") }
            }
        }
    }

    fun setHostSharedFolder(treeUri: Uri) {
        runCatching {
            val takeFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION
            context.contentResolver.takePersistableUriPermission(treeUri, takeFlags)
        }
        val name = SharedFolderHelper.resolveFolderDisplayName(context, treeUri)
        val uriStr = treeUri.toString()
        scope.launch {
            settingsRepository.setSharedFolder(uriStr, name)
            activeViewerRequestId?.let { reqId ->
                sendEncryptedToViewer(
                    reqId,
                    DecryptedRtcPayload(kind = "host_state", command = "shared_folder", arg = name)
                )
            }
        }
    }

    fun clearHostSharedFolder() {
        val old = cachedSettings.sharedFolderUri
        if (old.isNotBlank()) {
            runCatching {
                context.contentResolver.releasePersistableUriPermission(
                    Uri.parse(old),
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
        }
        scope.launch {
            settingsRepository.clearSharedFolder()
            activeViewerRequestId?.let { reqId ->
                sendEncryptedToViewer(
                    reqId,
                    DecryptedRtcPayload(kind = "host_state", command = "shared_folder", arg = "")
                )
            }
        }
    }

    fun notifyTrustedPermissionsUpdated(
        deviceId: String,
        canSwitchCamera: Boolean,
        canChangeQuality: Boolean,
        canAccessSharedFolder: Boolean
    ) {
        trustedDevicesMemory[deviceId]?.let { existing ->
            trustedDevicesMemory[deviceId] = existing.copy(
                canSwitchCamera = canSwitchCamera,
                canChangeQuality = canChangeQuality,
                canAccessSharedFolder = canAccessSharedFolder
            )
        }
        val reqId = activeViewerRequestId
        if (reqId != null && activeViewerDeviceId == deviceId) {
            sendEncryptedToViewer(
                reqId,
                DecryptedRtcPayload(
                    kind = "host_state",
                    command = "permissions",
                    arg = "$canSwitchCamera,$canChangeQuality,$canAccessSharedFolder"
                )
            )
            sendEncryptedToViewer(
                reqId,
                DecryptedRtcPayload(
                    kind = "host_state",
                    command = "shared_folder",
                    arg = if (canAccessSharedFolder) cachedSettings.sharedFolderName else ""
                )
            )
        }
    }

    private fun activeViewerPermissions(): TrustedViewerDevice? {
        val devId = activeViewerDeviceId ?: return null
        return trustedDevicesMemory[devId]
    }

    private fun compressUriToShareJpeg(uri: Uri): ByteArray? {
        return runCatching {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, opts)
            }
            var sample = 1
            while (opts.outWidth / sample > 1280 || opts.outHeight / sample > 1280) {
                sample *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
            val bmp = context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, decodeOpts)
            } ?: return null
            val out = ByteArrayOutputStream()
            bmp.compress(Bitmap.CompressFormat.JPEG, 78, out)
            bmp.recycle()
            out.toByteArray()
        }.getOrNull()
    }

    fun toggleHostAudio(enabled: Boolean) {
        val hasMic = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        val effective = enabled && hasMic
        _hostState.update { it.copy(audioEnabled = effective) }
        webRtcEngine.setAudioMuted(!effective)
    }

    fun regeneratePairingCode() {
        if (_hostState.value.status == HostStatus.IDLE) return
        val settings = cachedSettings
        val code = PairingCodeGenerator.generateSixDigitCode()
        if (settings.useFixedPairingCode) {
            scope.launch { settingsRepository.savePermanentPairingCode(code) }
        }
        val expiresAt = if (settings.useFixedPairingCode || settings.pairingExpirySeconds <= 0) {
            Long.MAX_VALUE
        } else {
            System.currentTimeMillis() + settings.pairingExpirySeconds * 1000L
        }

        _hostState.update {
            it.copy(
                pairingCode = PairingCodeState(
                    code = code,
                    expiresAtMs = expiresAt,
                    remainingSeconds = if (expiresAt == Long.MAX_VALUE) 0 else settings.pairingExpirySeconds,
                    isExpired = false
                ),
                errorMessage = null
            )
        }

        if (_hostState.value.mode == ConnectionMode.LOCAL_WIFI) {
            localServer?.updatePairingCode(code, expiresAt)
        } else {
            val isBrokenOrUnconnected = _hostState.value.status == HostStatus.ERROR ||
                (remoteHostMqttClient == null && remoteHostSignalClient == null)
            if (isBrokenOrUnconnected) {
                startRemoteHostSignaling(settings, code, expiresAt)
                return
            }
            hostRemoteKeyPair = SignalCrypto.generateEphemeralKeyPair()
            val mqtt = remoteHostMqttClient
            if (mqtt != null) {
                activeHostMqttRoomTopic?.let { oldTopic -> mqtt.unsubscribe("$oldTopic/to_host/+") }
                val newTopic = MqttWebSocketSignalingClient.roomTopicPrefix(code)
                activeHostMqttRoomTopic = newTopic
                mqtt.subscribe("$newTopic/to_host/+")
            } else {
                remoteHostSignalClient?.send(
                    SignalingEnvelope(
                        type = SignalTypes.REGISTER_HOST,
                        hostId = hostId,
                        hostName = settings.deviceName,
                        code = code,
                        ttlSeconds = if (expiresAt == Long.MAX_VALUE) 0 else settings.pairingExpirySeconds,
                        requireApproval = settings.requireHostApproval,
                        hostPubKey = SignalCrypto.encodePublicKey(hostRemoteKeyPair!!.public)
                    )
                )
            }
        }
    }

    internal fun onServiceHostStarted() {
        scope.launch {
            val state = _hostState.value
            val settings = settingsRepository.settings.first()
            cachedSettings = settings
            val code = if (settings.useFixedPairingCode) {
                settingsRepository.getOrCreatePermanentPairingCode {
                    PairingCodeGenerator.generateSixDigitCode()
                }
            } else {
                PairingCodeGenerator.generateSixDigitCode()
            }
            val expiresAt = if (settings.useFixedPairingCode || settings.pairingExpirySeconds <= 0) {
                Long.MAX_VALUE
            } else {
                System.currentTimeMillis() + settings.pairingExpirySeconds * 1000L
            }

            if (state.mode == ConnectionMode.LOCAL_WIFI) {
                startLocalSignalingServer(settings, code, expiresAt)
            } else {
                startRemoteHostSignaling(settings, code, expiresAt)
            }
            startHostTicker()
        }
    }

    private fun startLocalSignalingServer(
        settings: AppSettings,
        code: String,
        expiresAt: Long
    ) {
        stopSignalingTransports()
        val localIp = nsdHelper.getLocalIpv4Address()
        val port = settings.localServerPort

        val server = LocalWebSocketSignalingServer(
            port = port,
            hostName = settings.deviceName,
            requireApproval = settings.requireHostApproval,
            isTrustedViewer = { deviceId ->
                trustedIdsMemory.contains(deviceId) || cachedSettings.trustedViewerIds.contains(deviceId)
            },
            onServerReady = { boundPort ->
                val nsdName = "EliteCam-${hostId.take(4)}"
                nsdHelper.registerHostService(nsdName, boundPort)
                val endpoint = if (localIp != null) "ws://$localIp:$boundPort" else "Port $boundPort (Local Wi-Fi)"
                _hostState.update {
                    it.copy(
                        status = HostStatus.WAITING_FOR_VIEWER,
                        localIpAddress = localIp,
                        localPort = boundPort,
                        serverEndpointLabel = endpoint,
                        pairingCode = PairingCodeState(
                            code = code,
                            expiresAtMs = expiresAt,
                            remainingSeconds = settings.pairingExpirySeconds,
                            isExpired = false
                        )
                    )
                }
            },
            onPendingViewerRequest = { req, viewerPubKey ->
                pendingViewerRequests[req.requestId] = req
                pendingViewerPubKeys[req.requestId] = viewerPubKey
                _hostState.update {
                    it.copy(
                        status = HostStatus.APPROVAL_PENDING,
                        pendingRequest = req
                    )
                }
            },
            onAutoApprovedViewer = { req, viewerPubKey ->
                pendingViewerRequests[req.requestId] = req
                pendingViewerPubKeys[req.requestId] = viewerPubKey
                beginHostWebRtcForViewer(req, viewerPubKey)
            },
            onEncryptedSignalReceived = { reqId, iv, ciphertext ->
                handleEncryptedSignalFromViewer(reqId, iv, ciphertext)
            },
            onViewerDisconnected = { reqId ->
                if (reqId == activeViewerRequestId) {
                    handleActiveViewerDropped("Viewer disconnected")
                }
            },
            onServerError = { err ->
                _hostState.update {
                    it.copy(status = HostStatus.ERROR, errorMessage = err)
                }
            }
        )
        server.updatePairingCode(code, expiresAt)
        localServer = server
        runCatching { server.start() }.onFailure { ex ->
            _hostState.update {
                it.copy(
                    status = HostStatus.ERROR,
                    errorMessage = ex.message ?: "Failed to bind port $port"
                )
            }
        }
    }

    private fun startRemoteHostSignaling(
        settings: AppSettings,
        code: String,
        expiresAt: Long
    ) {
        stopSignalingTransports()
        hostRemoteKeyPair = SignalCrypto.generateEphemeralKeyPair()
        val url = SettingsRepository.normalizeRemoteSignalingUrl(settings.remoteSignalingUrl)

        if (MqttWebSocketSignalingClient.isMqttRelayUrl(url)) {
            val roomTopic = MqttWebSocketSignalingClient.roomTopicPrefix(code)
            activeHostMqttRoomTopic = roomTopic
            val chain = MqttWebSocketSignalingClient.resolveBrokerChain(url)
            val mqtt = MqttWebSocketSignalingClient(
                urls = chain,
                onReady = { connectedUrl ->
                    val activeTopic = activeHostMqttRoomTopic ?: roomTopic
                    remoteHostMqttClient?.subscribe("$activeTopic/to_host/+") {
                        val hostLabel = connectedUrl.substringAfter("://").substringBefore(":").substringBefore("/")
                        scope.launch {
                            if (_hostState.value.status != HostStatus.IDLE) {
                                _hostState.update {
                                    it.copy(
                                        status = if (it.connectedViewer != null) HostStatus.STREAMING else HostStatus.WAITING_FOR_VIEWER,
                                        serverEndpointLabel = "Internet TLS Relay ($hostLabel)",
                                        errorMessage = null
                                    )
                                }
                            }
                        }
                    }
                },
                onEnvelope = { _, env ->
                    scope.launch { handleRemoteHostMessage(env) }
                },
                onDisconnected = { reason ->
                    scope.launch {
                        if (_hostState.value.status != HostStatus.IDLE) {
                            _hostState.update {
                                it.copy(status = HostStatus.ERROR, errorMessage = reason)
                            }
                        }
                    }
                },
                onError = { err ->
                    scope.launch {
                        if (_hostState.value.status != HostStatus.IDLE) {
                            _hostState.update {
                                it.copy(
                                    status = HostStatus.ERROR,
                                    errorMessage = "Internet relay unreachable: $err. Check internet connection or tap New Code to retry."
                                )
                            }
                        }
                    }
                }
            )
            remoteHostMqttClient = mqtt
            _hostState.update {
                it.copy(
                    status = HostStatus.STARTING,
                    serverEndpointLabel = "Connecting Internet TLS Relay...",
                    errorMessage = null,
                    pairingCode = PairingCodeState(
                        code = code,
                        expiresAtMs = expiresAt,
                        remainingSeconds = settings.pairingExpirySeconds,
                        isExpired = false
                    )
                )
            }
            mqtt.connect()
            return
        }

        val client = SignalingClient(
            onConnected = {
                remoteHostSignalClient?.send(
                    SignalingEnvelope(
                        type = SignalTypes.REGISTER_HOST,
                        hostId = hostId,
                        hostName = settings.deviceName,
                        code = code,
                        ttlSeconds = settings.pairingExpirySeconds,
                        requireApproval = settings.requireHostApproval,
                        hostPubKey = SignalCrypto.encodePublicKey(hostRemoteKeyPair!!.public)
                    )
                )
            },
            onMessage = { env -> scope.launch { handleRemoteHostMessage(env) } },
            onClosed = { reason ->
                scope.launch {
                    if (_hostState.value.status != HostStatus.IDLE) {
                        _hostState.update {
                            it.copy(status = HostStatus.ERROR, errorMessage = reason)
                        }
                    }
                }
            },
            onFailure = { err ->
                scope.launch {
                    if (_hostState.value.status != HostStatus.IDLE) {
                        _hostState.update {
                            it.copy(
                                status = HostStatus.ERROR,
                                errorMessage = "Remote signaling unreachable: $err"
                            )
                        }
                    }
                }
            }
        )
        remoteHostSignalClient = client
        _hostState.update {
            it.copy(
                serverEndpointLabel = url,
                errorMessage = null,
                pairingCode = PairingCodeState(
                    code = code,
                    expiresAtMs = expiresAt,
                    remainingSeconds = settings.pairingExpirySeconds,
                    isExpired = false
                )
            )
        }
        client.connect(url)
    }

    private fun handleRemoteHostMessage(env: SignalingEnvelope) {
        when (env.type) {
            SignalTypes.HOST_REGISTERED -> {
                _hostState.update {
                    it.copy(
                        status = HostStatus.WAITING_FOR_VIEWER,
                        pairingCode = it.pairingCode.copy(
                            code = env.code.ifBlank { it.pairingCode.code },
                            expiresAtMs = if (env.expiresAtMs > 0) env.expiresAtMs else it.pairingCode.expiresAtMs,
                            isExpired = false
                        )
                    )
                }
            }

            SignalTypes.JOIN_ROOM,
            SignalTypes.INCOMING_PAIR_REQUEST -> {
                val codeState = _hostState.value.pairingCode
                val hasLimit = codeState.expiresAtMs > 0L && codeState.expiresAtMs != Long.MAX_VALUE
                if (codeState.isExpired || (hasLimit && System.currentTimeMillis() > codeState.expiresAtMs)) {
                    val rejectEnv = SignalingEnvelope(
                        type = SignalTypes.PAIR_REJECTED,
                        requestId = env.requestId,
                        reason = "Pairing code expired"
                    )
                    val mqtt = remoteHostMqttClient
                    val roomTopic = activeHostMqttRoomTopic
                    if (mqtt != null && roomTopic != null) {
                        mqtt.publish("$roomTopic/to_viewer/${env.requestId}", rejectEnv)
                    } else {
                        remoteHostSignalClient?.send(
                            rejectEnv.copy(type = SignalTypes.REJECT_VIEWER)
                        )
                    }
                    return
                }
                val req = PendingViewerRequest(
                    requestId = env.requestId,
                    viewerDeviceId = env.viewerDeviceId,
                    viewerName = env.viewerName.ifBlank { "Remote Viewer" },
                    deviceModel = env.deviceModel.ifBlank { "Android" },
                    endpointLabel = if (remoteHostMqttClient != null) "Internet TLS Relay" else "Remote WSS Relay",
                    requestedAtMs = System.currentTimeMillis()
                )
                pendingViewerRequests[req.requestId] = req
                pendingViewerPubKeys[req.requestId] = env.viewerPubKey
                val isTrusted = env.viewerDeviceId.isNotBlank() &&
                    (trustedIdsMemory.contains(env.viewerDeviceId) || cachedSettings.trustedViewerIds.contains(env.viewerDeviceId))
                if (cachedSettings.requireHostApproval && !isTrusted) {
                    _hostState.update {
                        it.copy(status = HostStatus.APPROVAL_PENDING, pendingRequest = req)
                    }
                } else {
                    approvePendingViewer(req.requestId, rememberDevice = false)
                }
            }

            SignalTypes.ENCRYPTED_SIGNAL -> {
                handleEncryptedSignalFromViewer(env.requestId, env.iv, env.ciphertext)
            }

            SignalTypes.VIEWER_DISCONNECTED -> {
                if (env.requestId == activeViewerRequestId) {
                    handleActiveViewerDropped("Viewer disconnected")
                }
            }

            SignalTypes.ERROR -> {
                _hostState.update {
                    it.copy(status = HostStatus.ERROR, errorMessage = env.reason)
                }
            }
        }
    }

    fun approvePendingViewer(requestId: String, rememberDevice: Boolean = true) {
        val req = pendingViewerRequests[requestId] ?: return
        val viewerPubKey = pendingViewerPubKeys[requestId] ?: return
        if (_hostState.value.pairingCode.isExpired) {
            rejectPendingViewer(requestId, "Pairing code expired")
            return
        }
        if (rememberDevice && req.viewerDeviceId.isNotBlank()) {
            trustedIdsMemory.add(req.viewerDeviceId)
            val existing = trustedDevicesMemory[req.viewerDeviceId]
            trustedDevicesMemory[req.viewerDeviceId] = TrustedViewerDevice(
                deviceId = req.viewerDeviceId,
                viewerName = req.viewerName,
                deviceModel = req.deviceModel,
                approvedAtMs = System.currentTimeMillis(),
                canSwitchCamera = existing?.canSwitchCamera ?: true,
                canChangeQuality = existing?.canChangeQuality ?: true,
                canAccessSharedFolder = existing?.canAccessSharedFolder ?: true
            )
            scope.launch {
                settingsRepository.trustViewerDevice(
                    viewerDeviceId = req.viewerDeviceId,
                    viewerName = req.viewerName,
                    deviceModel = req.deviceModel,
                    canSwitchCamera = existing?.canSwitchCamera ?: true,
                    canChangeQuality = existing?.canChangeQuality ?: true,
                    canAccessSharedFolder = existing?.canAccessSharedFolder ?: true
                )
            }
        }

        if (_hostState.value.mode == ConnectionMode.LOCAL_WIFI) {
            localServer?.approveViewer(requestId)
        } else {
            val pubKeyB64 = SignalCrypto.encodePublicKey(hostRemoteKeyPair!!.public)
            val mqtt = remoteHostMqttClient
            val roomTopic = activeHostMqttRoomTopic
            if (mqtt != null && roomTopic != null) {
                mqtt.publish(
                    "$roomTopic/to_viewer/$requestId",
                    SignalingEnvelope(
                        type = SignalTypes.PAIR_APPROVED,
                        requestId = requestId,
                        hostId = hostId,
                        hostName = cachedSettings.deviceName,
                        hostPubKey = pubKeyB64
                    )
                )
            } else {
                remoteHostSignalClient?.send(
                    SignalingEnvelope(
                        type = SignalTypes.APPROVE_VIEWER,
                        requestId = requestId,
                        hostId = hostId,
                        hostName = cachedSettings.deviceName,
                        hostPubKey = pubKeyB64
                    )
                )
            }
        }
        beginHostWebRtcForViewer(req, viewerPubKey)
    }

    fun rejectPendingViewer(requestId: String, reason: String = "Host declined request") {
        pendingViewerRequests.remove(requestId)
        pendingViewerPubKeys.remove(requestId)
        if (_hostState.value.mode == ConnectionMode.LOCAL_WIFI) {
            localServer?.rejectViewer(requestId, reason)
        } else {
            val mqtt = remoteHostMqttClient
            val roomTopic = activeHostMqttRoomTopic
            if (mqtt != null && roomTopic != null) {
                mqtt.publish(
                    "$roomTopic/to_viewer/$requestId",
                    SignalingEnvelope(
                        type = SignalTypes.PAIR_REJECTED,
                        requestId = requestId,
                        reason = reason
                    )
                )
            } else {
                remoteHostSignalClient?.send(
                    SignalingEnvelope(
                        type = SignalTypes.REJECT_VIEWER,
                        requestId = requestId,
                        reason = reason
                    )
                )
            }
        }
        _hostState.update {
            it.copy(
                pendingRequest = null,
                status = if (it.connectedViewer != null) HostStatus.STREAMING else HostStatus.WAITING_FOR_VIEWER
            )
        }
    }

    private fun beginHostWebRtcForViewer(req: PendingViewerRequest, viewerPubKeyB64: String) {
        val code = _hostState.value.pairingCode.code
        val keyPair = if (_hostState.value.mode == ConnectionMode.LOCAL_WIFI) {
            localServer?.getHostKeyPair()
        } else {
            hostRemoteKeyPair
        } ?: return

        val aesKey = runCatching {
            val remotePub = SignalCrypto.decodePublicKey(viewerPubKeyB64)
            SignalCrypto.deriveSharedAesKey(keyPair, remotePub, code)
        }.getOrNull() ?: return

        activeViewerRequestId = req.requestId
        activeViewerDeviceId = req.viewerDeviceId.takeIf { it.isNotBlank() }
        hostAesKey = aesKey
        val now = System.currentTimeMillis()
        _hostState.update {
            it.copy(
                status = HostStatus.STREAMING,
                pendingRequest = null,
                connectedViewer = ConnectedViewerInfo(
                    viewerId = req.requestId,
                    viewerName = req.viewerName,
                    deviceModel = req.deviceModel,
                    endpointLabel = req.endpointLabel,
                    connectedAtMs = now,
                    isEncryptedDtls = true
                ),
                sessionStartedAtMs = now
            )
        }

        val settings = cachedSettings
        webRtcEngine.startHostSession(
            stunUrl = settings.stunServerUrl,
            turnUrl = settings.turnServerUrl,
            turnUser = settings.turnUsername,
            turnCred = settings.turnCredential,
            quality = settings.videoQuality,
            includeAudio = _hostState.value.audioEnabled,
            onIceCandidate = { ice ->
                scope.launch {
                    sendEncryptedToViewer(
                        req.requestId,
                        DecryptedRtcPayload(
                            kind = "ice",
                            sdpMid = ice.sdpMid ?: "",
                            sdpMLineIndex = ice.sdpMLineIndex,
                            candidate = ice.sdp
                        )
                    )
                }
            },
            onOfferCreated = { offer ->
                scope.launch {
                    sendEncryptedToViewer(
                        req.requestId,
                        DecryptedRtcPayload(kind = "offer", sdp = offer.description)
                    )
                }
            },
            onConnectionStateChange = { pcState ->
                scope.launch {
                    if (pcState == PeerConnection.PeerConnectionState.DISCONNECTED ||
                        pcState == PeerConnection.PeerConnectionState.FAILED ||
                        pcState == PeerConnection.PeerConnectionState.CLOSED
                    ) {
                        if (activeViewerRequestId == req.requestId) {
                            handleActiveViewerDropped("WebRTC connection ${pcState.name.lowercase()}")
                        }
                    }
                }
            },
            onError = { err ->
                scope.launch {
                    _hostState.update { it.copy(errorMessage = err) }
                }
            }
        )
    }

    private fun sendEncryptedToViewer(requestId: String, payload: DecryptedRtcPayload) {
        val key = hostAesKey ?: return
        val json = signalingJson.encodeToString(payload)
        val (iv, cipher) = SignalCrypto.encrypt(json, key)
        if (_hostState.value.mode == ConnectionMode.LOCAL_WIFI) {
            localServer?.sendEncryptedSignal(requestId, iv, cipher)
        } else {
            val env = SignalingEnvelope(
                type = SignalTypes.ENCRYPTED_SIGNAL,
                requestId = requestId,
                iv = iv,
                ciphertext = cipher
            )
            val mqtt = remoteHostMqttClient
            val roomTopic = activeHostMqttRoomTopic
            if (mqtt != null && roomTopic != null) {
                mqtt.publish("$roomTopic/to_viewer/$requestId", env)
            } else {
                remoteHostSignalClient?.send(env)
            }
        }
    }

    private fun handleEncryptedSignalFromViewer(requestId: String, iv: String, ciphertext: String) {
        if (requestId != activeViewerRequestId) return
        val key = hostAesKey ?: return
        val payload = runCatching {
            val plain = SignalCrypto.decrypt(iv, ciphertext, key)
            signalingJson.decodeFromString<DecryptedRtcPayload>(plain)
        }.getOrNull() ?: return

        when (payload.kind) {
            "answer" -> {
                webRtcEngine.handleRemoteAnswer(payload.sdp) { err ->
                    _hostState.update { it.copy(errorMessage = err) }
                }
                val perms = activeViewerPermissions()
                sendEncryptedToViewer(
                    requestId,
                    DecryptedRtcPayload(
                        kind = "host_state",
                        command = "lens",
                        arg = _hostState.value.lensFacing.name
                    )
                )
                sendEncryptedToViewer(
                    requestId,
                    DecryptedRtcPayload(
                        kind = "host_state",
                        command = "quality",
                        arg = resolveActiveHostQuality().name
                    )
                )
                sendEncryptedToViewer(
                    requestId,
                    DecryptedRtcPayload(
                        kind = "host_state",
                        command = "permissions",
                        arg = "${perms?.canSwitchCamera ?: true},${perms?.canChangeQuality ?: true},${perms?.canAccessSharedFolder ?: true}"
                    )
                )
                sendEncryptedToViewer(
                    requestId,
                    DecryptedRtcPayload(
                        kind = "host_state",
                        command = "shared_folder",
                        arg = if (perms?.canAccessSharedFolder != false) cachedSettings.sharedFolderName else ""
                    )
                )
            }
            "ice" -> webRtcEngine.addIceCandidate(
                payload.sdpMid,
                payload.sdpMLineIndex,
                payload.candidate
            )
            "cmd" -> when (payload.command) {
                "switch_camera" -> {
                    if (activeViewerPermissions()?.canSwitchCamera != false) {
                        switchHostCameraLens()
                    }
                }
                "set_quality" -> {
                    if (activeViewerPermissions()?.canChangeQuality != false) {
                        val requested = VideoQualityPreset.entries.find { it.name == payload.arg }
                        if (requested != null) {
                            setHostLiveQuality(requested)
                        }
                    }
                }
                "request_photos" -> {
                    _hostState.update { it.copy(viewerRequestedPhotos = true) }
                }
                "list_folder" -> {
                    if (activeViewerPermissions()?.canAccessSharedFolder == false) return
                    val treeUri = cachedSettings.sharedFolderUri
                    if (treeUri.isBlank()) {
                        sendEncryptedToViewer(
                            requestId,
                            DecryptedRtcPayload(kind = "host_state", command = "folder_list", arg = "")
                        )
                        return
                    }
                    scope.launch {
                        val items = withContext(Dispatchers.IO) {
                            SharedFolderHelper.listImagesInTree(context, treeUri, maxItems = 120)
                        }
                        val encoded = items.joinToString("\n") { item ->
                            "${Base64.encodeToString(item.docId.toByteArray(), Base64.NO_WRAP)}|${Base64.encodeToString(item.displayName.toByteArray(), Base64.NO_WRAP)}|${item.sizeBytes}"
                        }
                        val chunkSize = 14_000
                        val chunks = if (encoded.isEmpty()) listOf("") else encoded.chunked(chunkSize)
                        val chunkId = "fld_${UUID.randomUUID().toString().take(6)}"
                        chunks.forEachIndexed { idx, piece ->
                            if (activeViewerRequestId != requestId) return@launch
                            sendEncryptedToViewer(
                                requestId,
                                DecryptedRtcPayload(
                                    kind = "folder_list_chunk",
                                    arg = cachedSettings.sharedFolderName,
                                    chunkId = chunkId,
                                    chunkIndex = idx,
                                    chunkTotal = chunks.size,
                                    data = piece
                                )
                            )
                            delay(35L)
                        }
                    }
                }
                "fetch_folder_photo" -> {
                    if (activeViewerPermissions()?.canAccessSharedFolder == false) return
                    val docId = payload.arg
                    val title = payload.data.ifBlank { "Folder Photo" }
                    val treeUri = cachedSettings.sharedFolderUri
                    if (treeUri.isBlank() || docId.isBlank()) return
                    scope.launch {
                        val jpeg = withContext(Dispatchers.IO) {
                            SharedFolderHelper.readImageAsJpeg(context, treeUri, docId)
                        } ?: return@launch
                        val b64 = Base64.encodeToString(jpeg, Base64.NO_WRAP)
                        val chunks = b64.chunked(14_000)
                        val chunkId = UUID.randomUUID().toString().take(8)
                        chunks.forEachIndexed { cIdx, piece ->
                            if (activeViewerRequestId != requestId) return@launch
                            sendEncryptedToViewer(
                                requestId,
                                DecryptedRtcPayload(
                                    kind = "photo_chunk",
                                    arg = title,
                                    chunkId = chunkId,
                                    chunkIndex = cIdx,
                                    chunkTotal = chunks.size,
                                    data = piece
                                )
                            )
                            delay(35L)
                        }
                    }
                }
            }
        }
    }

    private fun handleActiveViewerDropped(reason: String) {
        val current = _hostState.value
        val viewer = current.connectedViewer
        if (viewer != null) {
            val durationSec = ((System.currentTimeMillis() - current.sessionStartedAtMs) / 1000L)
                .coerceAtLeast(1L)
            scope.launch {
                historyRepository.recordSession(
                    ConnectionHistoryEntity(
                        role = SessionRole.HOST.label,
                        peerName = viewer.viewerName,
                        transportMode = current.mode.label,
                        pairingCodeMasked = PairingCodeGenerator.maskCode(current.pairingCode.code),
                        endpointSummary = viewer.endpointLabel,
                        statusOutcome = reason,
                        durationSeconds = durationSec,
                        avgBitrateKbps = current.telemetry.bitrateKbps,
                        avgLatencyMs = current.telemetry.latencyMs
                    )
                )
            }
        }
        activeViewerRequestId = null
        activeViewerDeviceId = null
        hostAesKey = null
        webRtcEngine.closeSession()
        if (_hostState.value.status != HostStatus.IDLE) {
            _hostState.update {
                it.copy(
                    status = HostStatus.WAITING_FOR_VIEWER,
                    connectedViewer = null,
                    viewerRequestedPhotos = false,
                    telemetry = StreamTelemetry()
                )
            }
        }
    }

    internal fun pushCameraFrame(imageProxy: ImageProxy) {
        if (_hostState.value.status == HostStatus.STREAMING) {
            webRtcEngine.pushCameraXFrame(imageProxy)
        }
    }

    private fun startHostTicker() {
        hostTickerJob?.cancel()
        hostTickerJob = scope.launch {
            while (isActive) {
                delay(1000L)
                val state = _hostState.value
                if (state.status == HostStatus.IDLE) break

                val now = System.currentTimeMillis()
                val hasTimeLimit = state.pairingCode.expiresAtMs > 0L &&
                    state.pairingCode.expiresAtMs != Long.MAX_VALUE

                if (hasTimeLimit) {
                    val remaining = ((state.pairingCode.expiresAtMs - now) / 1000L).toInt().coerceAtLeast(0)
                    val expiredNow = remaining <= 0 && !state.pairingCode.isExpired

                    if (expiredNow) {
                        localServer?.invalidatePairingCode()
                        val pending = state.pendingRequest
                        if (pending != null) {
                            rejectPendingViewer(pending.requestId, "Pairing code expired")
                        }
                        _hostState.update {
                            it.copy(
                                pairingCode = it.pairingCode.copy(remainingSeconds = 0, isExpired = true)
                            )
                        }
                    } else if (!state.pairingCode.isExpired) {
                        _hostState.update {
                            it.copy(
                                pairingCode = it.pairingCode.copy(remainingSeconds = remaining)
                            )
                        }
                    }
                }

                if (state.status == HostStatus.STREAMING) {
                    webRtcEngine.sampleStats(isHost = true) { stats ->
                        _hostState.update { it.copy(telemetry = stats) }
                    }
                }
            }
        }
    }

    internal fun teardownHostInternal(statusReason: String = "Stopped") {
        hostTickerJob?.cancel()
        hostTickerJob = null
        val current = _hostState.value
        val viewer = current.connectedViewer
        if (viewer != null) {
            val durationSec = ((System.currentTimeMillis() - current.sessionStartedAtMs) / 1000L)
                .coerceAtLeast(1L)
            scope.launch {
                historyRepository.recordSession(
                    ConnectionHistoryEntity(
                        role = SessionRole.HOST.label,
                        peerName = viewer.viewerName,
                        transportMode = current.mode.label,
                        pairingCodeMasked = PairingCodeGenerator.maskCode(current.pairingCode.code),
                        endpointSummary = viewer.endpointLabel,
                        statusOutcome = statusReason,
                        durationSeconds = durationSec,
                        avgBitrateKbps = current.telemetry.bitrateKbps,
                        avgLatencyMs = current.telemetry.latencyMs
                    )
                )
            }
        }

        localServer?.invalidatePairingCode()
        localServer?.notifyHostStopped()
        val reqId = activeViewerRequestId
        val mqtt = remoteHostMqttClient
        val roomTopic = activeHostMqttRoomTopic
        if (mqtt != null && roomTopic != null && reqId != null) {
            mqtt.publish(
                "$roomTopic/to_viewer/$reqId",
                SignalingEnvelope(
                    type = SignalTypes.HOST_STOPPED,
                    requestId = reqId,
                    hostId = hostId,
                    reason = statusReason
                )
            )
        }
        remoteHostSignalClient?.send(
            SignalingEnvelope(type = SignalTypes.HOST_STOPPED, hostId = hostId)
        )
        stopSignalingTransports()
        webRtcEngine.closeSession()
        activeViewerRequestId = null
        activeViewerDeviceId = null
        hostAesKey = null
        pendingViewerRequests.clear()
        pendingViewerPubKeys.clear()
        _hostState.update {
            HostSessionState(
                mode = cachedSettings.defaultMode,
                localPort = cachedSettings.localServerPort
            )
        }
    }

    private fun stopSignalingTransports() {
        nsdHelper.unregisterHostService()
        runCatching { localServer?.stop(500) }
        localServer = null
        remoteHostSignalClient?.disconnect()
        remoteHostSignalClient = null
        remoteHostMqttClient?.disconnect()
        remoteHostMqttClient = null
        activeHostMqttRoomTopic = null
    }

    // ==================== VIEWER MODE ====================

    fun startViewerDiscovery() {
        nsdHelper.startDiscovery()
    }

    fun stopViewerDiscovery() {
        nsdHelper.stopDiscovery()
    }

    fun updateViewerCodeInput(code: String) {
        val filtered = code.filter { it.isDigit() }.take(6)
        _viewerState.update { it.copy(pairingCodeInput = filtered, errorMessage = null) }
    }

    fun updateViewerMode(mode: ConnectionMode) {
        _viewerState.update { it.copy(mode = mode, errorMessage = null) }
        if (mode == ConnectionMode.LOCAL_WIFI) {
            nsdHelper.startDiscovery()
        } else {
            nsdHelper.stopDiscovery()
        }
    }

    fun updateManualHostAddress(address: String) {
        _viewerState.update { it.copy(manualHostAddress = address, errorMessage = null) }
    }

    fun connectViewer(selectedHost: DiscoveredHost? = null) {
        val state = _viewerState.value
        val code = state.pairingCodeInput.trim()
        if (!PairingCodeGenerator.isValidFormat(code)) {
            _viewerState.update {
                it.copy(errorMessage = "Enter a valid 6-digit pairing code.")
            }
            return
        }

        scope.launch {
            val settings = settingsRepository.settings.first()
            cachedSettings = settings
            settingsRepository.saveLastViewerPairingCode(code)
            viewerDeviceId = settingsRepository.getOrCreateViewerDeviceId()
            viewerKeyPair = SignalCrypto.generateEphemeralKeyPair()
            viewerAesKey = null
            viewerRequestId = SignalCrypto.randomSessionId()
            pendingPhotoChunks.clear()

            val targetUrl = when (state.mode) {
                ConnectionMode.LOCAL_WIFI -> {
                    val manual = state.manualHostAddress.trim()
                    when {
                        selectedHost != null -> "ws://${selectedHost.hostAddress}:${selectedHost.port}"
                        manual.isNotBlank() -> {
                            when {
                                manual.startsWith("ws://") || manual.startsWith("wss://") -> manual
                                manual.contains(":") -> "ws://$manual"
                                else -> "ws://$manual:${settings.localServerPort}"
                            }
                        }
                        state.discoveredHosts.isNotEmpty() -> {
                            val firstHost = state.discoveredHosts.first()
                            "ws://${firstHost.hostAddress}:${firstHost.port}"
                        }
                        else -> {
                            _viewerState.update {
                                it.copy(
                                    status = ViewerStatus.ERROR,
                                    errorMessage = "No Camera Host found on local Wi-Fi. Tap Refresh or enter Host IP."
                                )
                            }
                            return@launch
                        }
                    }
                }
                ConnectionMode.REMOTE_RELAY -> SettingsRepository.normalizeRemoteSignalingUrl(settings.remoteSignalingUrl)
            }

            viewerEndpointUsed = targetUrl
            _viewerState.update {
                it.copy(
                    status = ViewerStatus.CONNECTING,
                    errorMessage = null,
                    remoteVideoTrack = null,
                    telemetry = StreamTelemetry()
                )
            }

            if (state.mode == ConnectionMode.REMOTE_RELAY && MqttWebSocketSignalingClient.isMqttRelayUrl(targetUrl)) {
                val roomTopic = MqttWebSocketSignalingClient.roomTopicPrefix(code)
                viewerMqttRoomTopic = roomTopic
                val chain = MqttWebSocketSignalingClient.resolveBrokerChain(targetUrl)
                val mqtt = MqttWebSocketSignalingClient(
                    urls = chain,
                    onReady = { _ ->
                        viewerMqttClient?.subscribe("$roomTopic/to_viewer/$viewerRequestId") {
                            viewerMqttClient?.publish(
                                "$roomTopic/to_host/$viewerRequestId",
                                SignalingEnvelope(
                                    type = SignalTypes.JOIN_ROOM,
                                    requestId = viewerRequestId,
                                    viewerDeviceId = viewerDeviceId,
                                    code = code,
                                    viewerName = settings.deviceName,
                                    deviceModel = Build.MODEL,
                                    viewerPubKey = SignalCrypto.encodePublicKey(viewerKeyPair!!.public)
                                )
                            )
                            scope.launch {
                                _viewerState.update { it.copy(status = ViewerStatus.AWAITING_APPROVAL) }
                                viewerTimeoutJob?.cancel()
                                viewerTimeoutJob = launch {
                                    delay(20_000L)
                                    if (_viewerState.value.status == ViewerStatus.AWAITING_APPROVAL) {
                                        disconnectViewerInternal(
                                            ViewerStatus.ERROR,
                                            "No Camera Host responded for code $code on Internet Relay. Verify the code on the Host phone."
                                        )
                                    }
                                }
                            }
                        }
                    },
                    onEnvelope = { _, env ->
                        scope.launch { handleViewerSignalMessage(env, code, settings) }
                    },
                    onDisconnected = { reason ->
                        scope.launch {
                            if (_viewerState.value.status == ViewerStatus.STREAMING ||
                                _viewerState.value.status == ViewerStatus.CONNECTING ||
                                _viewerState.value.status == ViewerStatus.AWAITING_APPROVAL
                            ) {
                                disconnectViewerInternal(ViewerStatus.DISCONNECTED, reason)
                            }
                        }
                    },
                    onError = { err ->
                        scope.launch {
                            disconnectViewerInternal(ViewerStatus.ERROR, "Internet relay unreachable: $err")
                        }
                    }
                )
                viewerMqttClient = mqtt
                mqtt.connect()
                return@launch
            }

            val client = SignalingClient(
                onConnected = {
                    if (state.mode == ConnectionMode.REMOTE_RELAY) {
                        viewerSignalClient?.send(
                            SignalingEnvelope(
                                type = SignalTypes.JOIN_ROOM,
                                requestId = viewerRequestId,
                                viewerDeviceId = viewerDeviceId,
                                code = code,
                                viewerName = settings.deviceName,
                                deviceModel = Build.MODEL,
                                viewerPubKey = SignalCrypto.encodePublicKey(viewerKeyPair!!.public)
                            )
                        )
                        scope.launch {
                            _viewerState.update { it.copy(status = ViewerStatus.AWAITING_APPROVAL) }
                        }
                    }
                },
                onMessage = { env -> scope.launch { handleViewerSignalMessage(env, code, settings) } },
                onClosed = { reason ->
                    scope.launch {
                        if (_viewerState.value.status == ViewerStatus.STREAMING ||
                            _viewerState.value.status == ViewerStatus.CONNECTING ||
                            _viewerState.value.status == ViewerStatus.AWAITING_APPROVAL
                        ) {
                            disconnectViewerInternal(ViewerStatus.DISCONNECTED, reason)
                        }
                    }
                },
                onFailure = { err ->
                    scope.launch {
                        disconnectViewerInternal(ViewerStatus.ERROR, err)
                    }
                }
            )
            viewerSignalClient = client
            client.connect(targetUrl)
        }
    }

    private fun handleViewerSignalMessage(
        env: SignalingEnvelope,
        code: String,
        settings: AppSettings
    ) {
        when (env.type) {
            SignalTypes.SERVER_HELLO -> {
                val proof = SignalCrypto.computeCodeProof(code, env.nonce)
                viewerConnectedHostLabel = env.hostName.ifBlank { "Elite Camera Host" }
                viewerSignalClient?.send(
                    SignalingEnvelope(
                        type = SignalTypes.PAIR_REQUEST,
                        requestId = viewerRequestId,
                        viewerDeviceId = viewerDeviceId,
                        viewerName = settings.deviceName,
                        deviceModel = Build.MODEL,
                        codeProof = proof,
                        viewerPubKey = SignalCrypto.encodePublicKey(viewerKeyPair!!.public)
                    )
                )
                _viewerState.update {
                    it.copy(
                        status = if (env.requireApproval) ViewerStatus.AWAITING_APPROVAL else ViewerStatus.CONNECTING,
                        connectedHostName = viewerConnectedHostLabel
                    )
                }
            }

            SignalTypes.PAIR_APPROVED -> {
                viewerTimeoutJob?.cancel()
                val keyPair = viewerKeyPair ?: return
                val aesKey = runCatching {
                    val hostPub = SignalCrypto.decodePublicKey(env.hostPubKey)
                    SignalCrypto.deriveSharedAesKey(keyPair, hostPub, code)
                }.getOrElse {
                    disconnectViewerInternal(ViewerStatus.ERROR, "Key exchange verification failed")
                    return
                }
                viewerAesKey = aesKey
                viewerConnectedHostLabel = env.hostName.ifBlank { viewerConnectedHostLabel.ifBlank { "Elite Camera Host" } }
                val now = System.currentTimeMillis()
                _viewerState.update {
                    it.copy(
                        status = ViewerStatus.CONNECTING,
                        connectedHostName = viewerConnectedHostLabel,
                        connectedAtMs = now
                    )
                }
                startViewerWebRtc(settings)
            }

            SignalTypes.PAIR_REJECTED -> {
                viewerTimeoutJob?.cancel()
                disconnectViewerInternal(
                    ViewerStatus.ERROR,
                    env.reason.ifBlank { "Host declined or pairing code expired" }
                )
            }

            SignalTypes.HOST_STOPPED -> {
                viewerTimeoutJob?.cancel()
                disconnectViewerInternal(
                    ViewerStatus.DISCONNECTED,
                    env.reason.ifBlank { "Host stopped live streaming" }
                )
            }

            SignalTypes.ENCRYPTED_SIGNAL -> {
                val aesKey = viewerAesKey ?: return
                val payload = runCatching {
                    val plain = SignalCrypto.decrypt(env.iv, env.ciphertext, aesKey)
                    signalingJson.decodeFromString<DecryptedRtcPayload>(plain)
                }.getOrNull() ?: return

                when (payload.kind) {
                    "offer" -> {
                        webRtcEngine.handleRemoteOfferAndCreateAnswer(
                            offerSdp = payload.sdp,
                            onAnswerCreated = { answer ->
                                scope.launch {
                                    sendEncryptedToHost(
                                        DecryptedRtcPayload(kind = "answer", sdp = answer.description)
                                    )
                                }
                            },
                            onError = { err ->
                                scope.launch {
                                    disconnectViewerInternal(ViewerStatus.ERROR, err)
                                }
                            }
                        )
                    }
                    "ice" -> {
                        webRtcEngine.addIceCandidate(
                            payload.sdpMid,
                            payload.sdpMLineIndex,
                            payload.candidate
                        )
                    }
                    "host_state" -> {
                        when (payload.command) {
                            "lens" -> {
                                val lens = CameraLensFacing.entries.find { it.name == payload.arg }
                                if (lens != null) {
                                    _viewerState.update { it.copy(hostLensFacing = lens) }
                                }
                            }
                            "quality" -> {
                                val q = VideoQualityPreset.entries.find { it.name == payload.arg }
                                if (q != null) {
                                    _viewerState.update { it.copy(activeQuality = q) }
                                }
                            }
                            "permissions" -> {
                                val parts = payload.arg.split(",")
                                _viewerState.update {
                                    it.copy(
                                        canSwitchRemoteCamera = parts.getOrNull(0)?.toBooleanStrictOrNull() ?: true,
                                        canChangeRemoteQuality = parts.getOrNull(1)?.toBooleanStrictOrNull() ?: true,
                                        canBrowseSharedFolder = parts.getOrNull(2)?.toBooleanStrictOrNull() ?: true
                                    )
                                }
                            }
                            "shared_folder" -> {
                                _viewerState.update { it.copy(hostSharedFolderName = payload.arg) }
                            }
                            "folder_list" -> {
                                _viewerState.update { it.copy(isLoadingFolder = false, hostFolderItems = emptyList()) }
                            }
                        }
                    }
                    "folder_list_chunk" -> {
                        if (payload.chunkId.isNotBlank() && payload.chunkTotal > 0) {
                            val map = pendingPhotoChunks.getOrPut(payload.chunkId) { mutableMapOf() }
                            map[payload.chunkIndex] = payload.data
                            if (map.size >= payload.chunkTotal) {
                                pendingPhotoChunks.remove(payload.chunkId)
                                val assembled = (0 until payload.chunkTotal).joinToString("") { idx ->
                                    map[idx].orEmpty()
                                }
                                val parsed = assembled.lines()
                                    .filter { it.contains("|") }
                                    .mapNotNull { line ->
                                        val parts = line.split("|")
                                        val docId = runCatching { String(Base64.decode(parts[0], Base64.DEFAULT)) }.getOrNull()
                                        val name = runCatching { String(Base64.decode(parts[1], Base64.DEFAULT)) }.getOrNull()
                                        val sz = parts.getOrNull(2)?.toLongOrNull() ?: 0L
                                        if (!docId.isNullOrBlank() && !name.isNullOrBlank()) {
                                            SharedFolderPhotoItem(docId = docId, displayName = name, sizeBytes = sz)
                                        } else null
                                    }
                                _viewerState.update {
                                    it.copy(
                                        isLoadingFolder = false,
                                        hostSharedFolderName = payload.arg.ifBlank { it.hostSharedFolderName },
                                        hostFolderItems = parsed
                                    )
                                }
                            }
                        }
                    }
                    "photo_chunk" -> {
                        if (payload.chunkId.isNotBlank() && payload.chunkTotal > 0) {
                            val map = pendingPhotoChunks.getOrPut(payload.chunkId) { mutableMapOf() }
                            map[payload.chunkIndex] = payload.data
                            if (map.size >= payload.chunkTotal) {
                                pendingPhotoChunks.remove(payload.chunkId)
                                val assembled = (0 until payload.chunkTotal).joinToString("") { idx ->
                                    map[idx].orEmpty()
                                }
                                val bytes = runCatching {
                                    Base64.decode(assembled, Base64.DEFAULT)
                                }.getOrNull()
                                if (bytes != null && bytes.isNotEmpty()) {
                                    val photo = SharedGalleryPhoto(
                                        id = payload.chunkId,
                                        title = payload.arg.ifBlank { "Host Shared Photo" },
                                        jpegBytes = bytes,
                                        receivedAtMs = System.currentTimeMillis(),
                                        isLocalCapture = false
                                    )
                                    _viewerState.update {
                                        it.copy(
                                            galleryPhotos = listOf(photo) + it.galleryPhotos,
                                            snapshotMessage = "Received ${photo.title}"
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            SignalTypes.ERROR -> {
                viewerTimeoutJob?.cancel()
                disconnectViewerInternal(ViewerStatus.ERROR, env.reason)
            }
        }
    }

    fun requestListHostSharedFolder() {
        if (_viewerState.value.status != ViewerStatus.STREAMING) return
        _viewerState.update { it.copy(isLoadingFolder = true) }
        sendEncryptedToHost(DecryptedRtcPayload(kind = "cmd", command = "list_folder"))
    }

    fun requestFetchFolderPhoto(item: SharedFolderPhotoItem) {
        if (_viewerState.value.status != ViewerStatus.STREAMING) return
        sendEncryptedToHost(
            DecryptedRtcPayload(
                kind = "cmd",
                command = "fetch_folder_photo",
                arg = item.docId,
                data = item.displayName
            )
        )
        _viewerState.update { it.copy(snapshotMessage = "Loading ${item.displayName}…") }
    }

    fun requestViewerSwitchCamera() {
        if (_viewerState.value.status != ViewerStatus.STREAMING) return
        sendEncryptedToHost(DecryptedRtcPayload(kind = "cmd", command = "switch_camera"))
    }

    fun requestViewerQuality(preset: VideoQualityPreset) {
        if (_viewerState.value.status != ViewerStatus.STREAMING) return
        _viewerState.update { it.copy(activeQuality = preset) }
        sendEncryptedToHost(
            DecryptedRtcPayload(kind = "cmd", command = "set_quality", arg = preset.name)
        )
    }

    fun requestPhotosFromHost() {
        if (_viewerState.value.status != ViewerStatus.STREAMING) return
        sendEncryptedToHost(
            DecryptedRtcPayload(kind = "cmd", command = "request_photos")
        )
        _viewerState.update {
            it.copy(snapshotMessage = "Photo request sent to Host phone. Once Host selects photos, they appear in Gallery.")
        }
    }

    fun saveViewerPhotoToGallery(photo: SharedGalleryPhoto) {
        scope.launch {
            val saved = withContext(Dispatchers.IO) { saveJpegToMediaStore(photo.jpegBytes) }
            _viewerState.update { state ->
                state.copy(
                    galleryPhotos = state.galleryPhotos.map {
                        if (it.id == photo.id && saved) it.copy(isSavedToDevice = true) else it
                    },
                    snapshotMessage = if (saved) "Saved to Phone Gallery (Pictures/EliteCamera)" else "Could not save photo to Gallery"
                )
            }
        }
    }

    fun captureViewerSnapshot() {
        val track = _viewerState.value.remoteVideoTrack ?: return
        webRtcEngine.captureSnapshotFromTrack(track) { jpeg ->
            scope.launch {
                if (jpeg == null || jpeg.isEmpty()) {
                    _viewerState.update { it.copy(snapshotMessage = "Unable to capture frame yet") }
                    return@launch
                }
                val saved = withContext(Dispatchers.IO) { saveJpegToMediaStore(jpeg) }
                val item = SharedGalleryPhoto(
                    id = UUID.randomUUID().toString(),
                    title = if (saved) "Live Capture (Saved to Gallery)" else "Live Capture",
                    jpegBytes = jpeg,
                    receivedAtMs = System.currentTimeMillis(),
                    isLocalCapture = true,
                    isSavedToDevice = saved
                )
                _viewerState.update {
                    it.copy(
                        galleryPhotos = listOf(item) + it.galleryPhotos,
                        snapshotMessage = if (saved) "Snapshot saved to Gallery" else "Snapshot captured in Viewer Gallery"
                    )
                }
            }
        }
    }

    fun clearViewerSnapshotMessage() {
        _viewerState.update { it.copy(snapshotMessage = null) }
    }

    private fun saveJpegToMediaStore(jpegBytes: ByteArray): Boolean {
        return runCatching {
            val resolver = context.contentResolver
            val fileName = "EliteCamera_${System.currentTimeMillis()}.jpg"
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(
                        MediaStore.Images.Media.RELATIVE_PATH,
                        "${Environment.DIRECTORY_PICTURES}/EliteCamera"
                    )
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
            }
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return false
            resolver.openOutputStream(uri)?.use { it.write(jpegBytes) }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            }
            true
        }.getOrDefault(false)
    }

    private fun startViewerWebRtc(settings: AppSettings) {
        webRtcEngine.startViewerSession(
            stunUrl = settings.stunServerUrl,
            turnUrl = settings.turnServerUrl,
            turnUser = settings.turnUsername,
            turnCred = settings.turnCredential,
            onIceCandidate = { ice ->
                scope.launch {
                    sendEncryptedToHost(
                        DecryptedRtcPayload(
                            kind = "ice",
                            sdpMid = ice.sdpMid ?: "",
                            sdpMLineIndex = ice.sdpMLineIndex,
                            candidate = ice.sdp
                        )
                    )
                }
            },
            onRemoteVideoTrack = { track ->
                scope.launch {
                    _viewerState.update {
                        it.copy(
                            status = ViewerStatus.STREAMING,
                            remoteVideoTrack = track
                        )
                    }
                    startViewerStatsTicker()
                }
            },
            onConnectionStateChange = { pcState ->
                scope.launch {
                    when (pcState) {
                        PeerConnection.PeerConnectionState.CONNECTED -> {
                            _viewerState.update { it.copy(status = ViewerStatus.STREAMING) }
                            startViewerStatsTicker()
                        }
                        PeerConnection.PeerConnectionState.FAILED -> {
                            val hint = if (settings.turnServerUrl.isBlank()) {
                                "WebRTC ICE connection failed (strict mobile carrier NAT). Try Wi-Fi or add a TURN server in Settings."
                            } else {
                                "WebRTC ICE connection failed"
                            }
                            disconnectViewerInternal(ViewerStatus.ERROR, hint)
                        }
                        PeerConnection.PeerConnectionState.DISCONNECTED,
                        PeerConnection.PeerConnectionState.CLOSED -> {
                            if (_viewerState.value.status == ViewerStatus.STREAMING) {
                                disconnectViewerInternal(ViewerStatus.DISCONNECTED, "Stream closed")
                            }
                        }
                        else -> {}
                    }
                }
            },
            onError = { err ->
                scope.launch {
                    disconnectViewerInternal(ViewerStatus.ERROR, err)
                }
            }
        )
    }

    private fun sendEncryptedToHost(payload: DecryptedRtcPayload) {
        val key = viewerAesKey ?: return
        val json = signalingJson.encodeToString(payload)
        val (iv, cipher) = SignalCrypto.encrypt(json, key)
        val env = SignalingEnvelope(
            type = SignalTypes.ENCRYPTED_SIGNAL,
            requestId = viewerRequestId,
            iv = iv,
            ciphertext = cipher
        )
        val mqtt = viewerMqttClient
        val roomTopic = viewerMqttRoomTopic
        if (mqtt != null && roomTopic != null) {
            mqtt.publish("$roomTopic/to_host/$viewerRequestId", env)
        } else {
            viewerSignalClient?.send(env)
        }
    }

    private fun startViewerStatsTicker() {
        viewerStatsJob?.cancel()
        viewerStatsJob = scope.launch {
            while (isActive) {
                delay(1000L)
                if (_viewerState.value.status != ViewerStatus.STREAMING) break
                webRtcEngine.sampleStats(isHost = false) { stats ->
                    _viewerState.update { it.copy(telemetry = stats) }
                }
            }
        }
    }

    fun disconnectViewer() {
        disconnectViewerInternal(ViewerStatus.DISCONNECTED, "Disconnected by viewer")
    }

    private fun disconnectViewerInternal(targetStatus: ViewerStatus, message: String) {
        viewerTimeoutJob?.cancel()
        viewerTimeoutJob = null
        viewerStatsJob?.cancel()
        viewerStatsJob = null
        val prev = _viewerState.value
        if (prev.connectedAtMs > 0L && prev.status == ViewerStatus.STREAMING) {
            val durationSec = ((System.currentTimeMillis() - prev.connectedAtMs) / 1000L)
                .coerceAtLeast(1L)
            scope.launch {
                historyRepository.recordSession(
                    ConnectionHistoryEntity(
                        role = SessionRole.VIEWER.label,
                        peerName = prev.connectedHostName.ifBlank { "Camera Host" },
                        transportMode = prev.mode.label,
                        pairingCodeMasked = PairingCodeGenerator.maskCode(prev.pairingCodeInput),
                        endpointSummary = viewerEndpointUsed.ifBlank { prev.mode.label },
                        statusOutcome = message,
                        durationSeconds = durationSec,
                        avgBitrateKbps = prev.telemetry.bitrateKbps,
                        avgLatencyMs = prev.telemetry.latencyMs
                    )
                )
            }
        }
        val mqtt = viewerMqttClient
        val roomTopic = viewerMqttRoomTopic
        if (mqtt != null && roomTopic != null && viewerRequestId.isNotBlank()) {
            mqtt.publish(
                "$roomTopic/to_host/$viewerRequestId",
                SignalingEnvelope(
                    type = SignalTypes.VIEWER_DISCONNECTED,
                    requestId = viewerRequestId
                )
            )
        }
        mqtt?.disconnect()
        viewerMqttClient = null
        viewerMqttRoomTopic = null
        viewerSignalClient?.disconnect()
        viewerSignalClient = null
        webRtcEngine.closeSession()
        viewerAesKey = null
        _viewerState.update {
            it.copy(
                status = targetStatus,
                remoteVideoTrack = null,
                errorMessage = if (targetStatus == ViewerStatus.ERROR) message else null,
                connectedAtMs = 0L
            )
        }
    }
}
