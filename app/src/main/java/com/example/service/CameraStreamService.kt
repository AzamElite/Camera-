package com.example.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.PowerManager
import android.util.Log
import android.util.Size
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import com.example.EliteCameraApp
import com.example.MainActivity
import com.example.R
import com.example.data.model.CameraLensFacing
import com.example.data.model.HostStatus
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class CameraStreamService : LifecycleService() {

    companion object {
        private const val TAG = "CameraStreamService"
        const val CHANNEL_ID = "elite_camera_streaming_channel"
        const val NOTIFICATION_ID = 4041

        const val ACTION_START_HOST = "com.example.action.START_HOST"
        const val ACTION_STOP_HOST = "com.example.action.STOP_HOST"
        const val ACTION_SWITCH_CAMERA = "com.example.action.SWITCH_CAMERA"
        const val ACTION_UPDATE_QUALITY = "com.example.action.UPDATE_QUALITY"
        const val EXTRA_INCLUDE_AUDIO = "extra_include_audio"
    }

    private val controller: StreamController by lazy {
        (application as EliteCameraApp).container.streamController
    }

    private var cameraProvider: ProcessCameraProvider? = null
    private var previewUseCase: Preview? = null
    private var analysisExecutor: ExecutorService? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var isStreamingStarted = false

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        observeUiSurfaceAndStatus()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        when (intent?.action) {
            ACTION_START_HOST -> {
                val includeAudio = intent.getBooleanExtra(EXTRA_INCLUDE_AUDIO, false)
                startHostForeground(includeAudio)
            }
            ACTION_SWITCH_CAMERA -> {
                if (isStreamingStarted) {
                    bindCameraUseCases()
                }
            }
            ACTION_UPDATE_QUALITY -> {
                if (isStreamingStarted) {
                    bindCameraUseCases()
                }
            }
            ACTION_STOP_HOST -> {
                stopHostCompletely()
            }
        }
        // Never restart camera access silently after process termination
        return START_NOT_STICKY
    }

    private fun startHostForeground(includeAudio: Boolean) {
        val hasCamera = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED

        if (!hasCamera) {
            controller.teardownHostInternal("Camera permission required")
            stopSelf()
            return
        }

        val hasMic = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (includeAudio && hasMic) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA or
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            } else {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
            }
        } else {
            0
        }

        val notification = buildNotification(
            contentText = getString(
                R.string.notif_streaming_text_waiting,
                controller.hostState.value.pairingCode.code.ifBlank { "------" }
            )
        )

        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgsType)
        acquireWakeLock()
        isStreamingStarted = true
        controller.onServiceHostStarted()
        bindCameraUseCases()
    }

    private fun bindCameraUseCases() {
        val providerFuture = ProcessCameraProvider.getInstance(this)
        providerFuture.addListener({
            if (!isStreamingStarted) return@addListener
            val provider = runCatching { providerFuture.get() }.getOrNull() ?: run {
                controller.teardownHostInternal("Unable to access CameraX provider")
                stopSelf()
                return@addListener
            }
            cameraProvider = provider

            if (analysisExecutor == null || analysisExecutor?.isShutdown == true) {
                analysisExecutor = Executors.newSingleThreadExecutor()
            }

            val lensFacing = when (controller.hostState.value.lensFacing) {
                CameraLensFacing.FRONT -> CameraSelector.LENS_FACING_FRONT
                CameraLensFacing.BACK -> CameraSelector.LENS_FACING_BACK
            }
            val selector = CameraSelector.Builder()
                .requireLensFacing(lensFacing)
                .build()

            val targetPreset = controller.resolveActiveHostQuality()
            val targetSize = Size(targetPreset.width, targetPreset.height)
            val resolutionSelector = ResolutionSelector.Builder()
                .setAspectRatioStrategy(AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY)
                .setResolutionStrategy(
                    ResolutionStrategy(
                        targetSize,
                        ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                    )
                )
                .build()

            val preview = Preview.Builder()
                .setResolutionSelector(resolutionSelector)
                .build()
                .also { p ->
                    p.surfaceProvider = controller.previewSurfaceProvider.value
                }
            previewUseCase = preview

            val imageAnalysis = ImageAnalysis.Builder()
                .setResolutionSelector(resolutionSelector)
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_YUV_420_888)
                .build()
                .also { analysis ->
                    analysis.setAnalyzer(analysisExecutor!!) { imageProxy ->
                        try {
                            controller.pushCameraFrame(imageProxy)
                        } finally {
                            imageProxy.close()
                        }
                    }
                }

            runCatching {
                provider.unbindAll()
                provider.bindToLifecycle(this, selector, preview, imageAnalysis)
            }.onFailure { ex ->
                Log.e(TAG, "CameraX bindToLifecycle failed", ex)
                controller.teardownHostInternal("Camera failed to start: ${ex.message}")
                stopHostCompletely()
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun observeUiSurfaceAndStatus() {
        lifecycleScope.launch {
            controller.previewSurfaceProvider.collectLatest { provider ->
                previewUseCase?.surfaceProvider = provider
            }
        }
        lifecycleScope.launch {
            controller.hostState.collectLatest { state ->
                if (!isStreamingStarted) return@collectLatest
                val manager = getSystemService(NotificationManager::class.java)
                val text = when (state.status) {
                    HostStatus.STREAMING -> getString(
                        R.string.notif_streaming_text_connected,
                        state.connectedViewer?.viewerName ?: "Viewer"
                    )
                    HostStatus.APPROVAL_PENDING -> "Viewer awaiting approval: ${state.pendingRequest?.viewerName ?: "Device"}"
                    HostStatus.WAITING_FOR_VIEWER -> getString(
                        R.string.notif_streaming_text_waiting,
                        state.pairingCode.code.ifBlank { "------" }
                    )
                    else -> "Camera host active"
                }
                manager?.notify(NOTIFICATION_ID, buildNotification(text))
            }
        }
    }

    private fun stopHostCompletely() {
        isStreamingStarted = false
        runCatching { cameraProvider?.unbindAll() }
        previewUseCase = null
        cameraProvider = null
        runCatching { analysisExecutor?.shutdownNow() }
        analysisExecutor = null
        releaseWakeLock()
        controller.teardownHostInternal("Stopped by Host")
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        if (isStreamingStarted) {
            isStreamingStarted = false
            runCatching { cameraProvider?.unbindAll() }
            runCatching { analysisExecutor?.shutdownNow() }
            releaseWakeLock()
            controller.teardownHostInternal("Service destroyed")
        }
        super.onDestroy()
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(PowerManager::class.java)
        wakeLock = pm?.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            "EliteCamera::CameraHostWakeLock"
        )?.apply {
            setReferenceCounted(false)
            acquire()
        }
    }

    private fun releaseWakeLock() {
        runCatching {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        }
        wakeLock = null
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.channel_streaming_name),
                NotificationManager.IMPORTANCE_MIN
            ).apply {
                description = getString(R.string.channel_streaming_desc)
                setShowBadge(false)
                setSound(null, null)
                enableVibration(false)
            }
            val manager = getSystemService(NotificationManager::class.java)
            manager?.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(contentText: String): Notification {
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPendingIntent = PendingIntent.getActivity(
            this,
            0,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, CameraStreamService::class.java).apply {
            action = ACTION_STOP_HOST
        }
        val stopPendingIntent = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(getString(R.string.notif_streaming_title))
            .setContentText(contentText)
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openPendingIntent)
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                getString(R.string.notif_action_stop),
                stopPendingIntent
            )
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setVisibility(NotificationCompat.VISIBILITY_SECRET)
            .build()
    }
}
