package com.example.ui

import android.net.Uri
import androidx.camera.core.Preview
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.ConnectionHistoryEntity
import com.example.data.local.ConnectionHistoryRepository
import com.example.data.model.CameraLensFacing
import com.example.data.model.ConnectionMode
import com.example.data.model.DiscoveredHost
import com.example.data.model.SharedFolderPhotoItem
import com.example.data.model.VideoQualityPreset
import com.example.data.settings.AppSettings
import com.example.data.settings.SettingsRepository
import com.example.di.AppContainer
import com.example.service.HostSessionState
import com.example.service.StreamController
import com.example.service.ViewerSessionState
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class MainViewModel(
    private val streamController: StreamController,
    private val settingsRepository: SettingsRepository,
    private val historyRepository: ConnectionHistoryRepository
) : ViewModel() {

    val hostState: StateFlow<HostSessionState> = streamController.hostState
    val viewerState: StateFlow<ViewerSessionState> = streamController.viewerState
    val eglBaseContext get() = streamController.webRtcEngine.eglBase.eglBaseContext

    val settings: StateFlow<AppSettings> = settingsRepository.settings.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = AppSettings()
    )

    val history: StateFlow<List<ConnectionHistoryEntity>> = historyRepository.history.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    // Host actions
    fun attachPreviewSurfaceProvider(provider: Preview.SurfaceProvider?) =
        streamController.attachPreviewSurfaceProvider(provider)

    fun startHost(mode: ConnectionMode, lens: CameraLensFacing, audioEnabled: Boolean) =
        streamController.requestStartHost(mode, lens, audioEnabled)

    fun stopHost() = streamController.requestStopHost()

    fun switchCameraLens() = streamController.switchHostCameraLens()

    fun setHostLiveQuality(preset: VideoQualityPreset) = streamController.setHostLiveQuality(preset)

    fun shareHostPhotos(uris: List<Uri>) = streamController.shareHostPhotosWithViewer(uris)

    fun setHostSharedFolder(uri: Uri) = streamController.setHostSharedFolder(uri)

    fun clearHostSharedFolder() = streamController.clearHostSharedFolder()

    fun dismissHostPhotoRequest() = streamController.dismissHostPhotoRequest()

    fun toggleHostAudio(enabled: Boolean) = streamController.toggleHostAudio(enabled)

    fun regeneratePairingCode() = streamController.regeneratePairingCode()

    fun approveViewer(requestId: String, rememberDevice: Boolean = true) =
        streamController.approvePendingViewer(requestId, rememberDevice)

    fun rejectViewer(requestId: String) = streamController.rejectPendingViewer(requestId)

    // Viewer actions
    fun startViewerDiscovery() = streamController.startViewerDiscovery()

    fun stopViewerDiscovery() = streamController.stopViewerDiscovery()

    fun updateViewerCode(code: String) = streamController.updateViewerCodeInput(code)

    fun updateViewerMode(mode: ConnectionMode) = streamController.updateViewerMode(mode)

    fun updateManualHostAddress(address: String) = streamController.updateManualHostAddress(address)

    fun connectViewer(selectedHost: DiscoveredHost? = null) =
        streamController.connectViewer(selectedHost)

    fun disconnectViewer() = streamController.disconnectViewer()

    fun requestViewerSwitchCamera() = streamController.requestViewerSwitchCamera()

    fun requestViewerQuality(preset: VideoQualityPreset) = streamController.requestViewerQuality(preset)

    fun requestPhotosFromHost() = streamController.requestPhotosFromHost()

    fun requestListHostSharedFolder() = streamController.requestListHostSharedFolder()

    fun requestFetchFolderPhoto(item: SharedFolderPhotoItem) = streamController.requestFetchFolderPhoto(item)

    fun saveViewerPhotoToGallery(photo: com.example.data.model.SharedGalleryPhoto) =
        streamController.saveViewerPhotoToGallery(photo)

    fun captureViewerSnapshot() = streamController.captureViewerSnapshot()

    fun clearViewerSnapshotMessage() = streamController.clearViewerSnapshotMessage()

    // History actions
    fun deleteHistoryEntry(id: Long) {
        viewModelScope.launch { historyRepository.deleteEntry(id) }
    }

    fun clearHistory() {
        viewModelScope.launch { historyRepository.clearAll() }
    }

    // Settings actions
    fun updateDeviceName(name: String) {
        viewModelScope.launch {
            settingsRepository.updateSettings { it.copy(deviceName = name) }
        }
    }

    fun updateDefaultMode(mode: ConnectionMode) {
        viewModelScope.launch {
            settingsRepository.updateSettings { it.copy(defaultMode = mode) }
        }
    }

    fun updateRemoteSignalingUrl(url: String) {
        viewModelScope.launch {
            settingsRepository.updateSettings { it.copy(remoteSignalingUrl = url) }
        }
    }

    fun updateLocalPort(port: Int) {
        viewModelScope.launch {
            settingsRepository.updateSettings { it.copy(localServerPort = port) }
        }
    }

    fun updateStunUrl(url: String) {
        viewModelScope.launch {
            settingsRepository.updateSettings { it.copy(stunServerUrl = url) }
        }
    }

    fun updateTurnConfig(url: String, user: String, cred: String) {
        viewModelScope.launch {
            settingsRepository.updateSettings {
                it.copy(turnServerUrl = url, turnUsername = user, turnCredential = cred)
            }
        }
    }

    fun updateVideoQuality(quality: VideoQualityPreset) {
        viewModelScope.launch {
            settingsRepository.updateSettings { it.copy(videoQuality = quality) }
        }
    }

    fun updatePairingExpiry(seconds: Int) {
        viewModelScope.launch {
            settingsRepository.updateSettings { it.copy(pairingExpirySeconds = seconds) }
        }
    }

    fun updateRequireHostApproval(required: Boolean) {
        viewModelScope.launch {
            settingsRepository.updateSettings { it.copy(requireHostApproval = required) }
        }
    }

    fun updateEnableAudioByDefault(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.updateSettings { it.copy(enableAudioByDefault = enabled) }
        }
    }

    fun updateHostPhotoShareLimit(limit: Int) {
        viewModelScope.launch {
            settingsRepository.updateSettings { it.copy(hostPhotoShareLimit = limit) }
        }
    }

    fun updateUseFixedPairingCode(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.updateSettings { it.copy(useFixedPairingCode = enabled) }
        }
    }

    fun updateTrustedDevicePermissions(
        deviceId: String,
        canSwitchCamera: Boolean,
        canChangeQuality: Boolean,
        canAccessSharedFolder: Boolean
    ) {
        streamController.notifyTrustedPermissionsUpdated(
            deviceId = deviceId,
            canSwitchCamera = canSwitchCamera,
            canChangeQuality = canChangeQuality,
            canAccessSharedFolder = canAccessSharedFolder
        )
        viewModelScope.launch {
            settingsRepository.updateTrustedDevicePermissions(
                deviceId = deviceId,
                canSwitchCamera = canSwitchCamera,
                canChangeQuality = canChangeQuality,
                canAccessSharedFolder = canAccessSharedFolder
            )
        }
    }

    fun removeTrustedViewer(viewerDeviceId: String) {
        viewModelScope.launch {
            settingsRepository.removeTrustedViewer(viewerDeviceId)
        }
    }

    fun clearTrustedViewers() {
        viewModelScope.launch {
            settingsRepository.clearTrustedViewers()
        }
    }

    companion object {
        fun factory(container: AppContainer): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return MainViewModel(
                        streamController = container.streamController,
                        settingsRepository = container.settingsRepository,
                        historyRepository = container.historyRepository
                    ) as T
                }
            }
    }
}
