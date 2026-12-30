package com.example.ui.components

import android.content.Context
import android.graphics.SurfaceTexture
import android.view.TextureView
import android.view.ViewGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import org.webrtc.EglBase
import org.webrtc.EglRenderer
import org.webrtc.GlRectDrawer
import org.webrtc.RendererCommon
import org.webrtc.VideoFrame
import org.webrtc.VideoSink
import org.webrtc.VideoTrack

/**
 * TextureView-backed WebRTC VideoSink using EglRenderer.
 * Unlike SurfaceViewRenderer, TextureView never punches black holes or gets occluded behind
 * Compose rounded Card clips, LazyColumn items, or fullscreen Dialog overlays on Xiaomi/HyperOS.
 */
class WebRtcTextureView(context: Context) : TextureView(context),
    TextureView.SurfaceTextureListener,
    VideoSink {

    private val eglRenderer = EglRenderer("EliteCamTexture")
    private var isInitialized = false
    private var scalingType: RendererCommon.ScalingType = RendererCommon.ScalingType.SCALE_ASPECT_FIT
    private var lastFrameWidth = 0
    private var lastFrameHeight = 0
    private var lastFrameRotation = 0

    init {
        isOpaque = false
        surfaceTextureListener = this
    }

    fun init(sharedContext: EglBase.Context) {
        if (isInitialized) return
        isInitialized = true
        eglRenderer.init(sharedContext, EglBase.CONFIG_PLAIN, GlRectDrawer())
        eglRenderer.setMirror(false)
        eglRenderer.setLayoutAspectRatio(0f)
        if (isAvailable && surfaceTexture != null) {
            eglRenderer.createEglSurface(surfaceTexture)
        }
    }

    fun setScalingMode(type: RendererCommon.ScalingType) {
        if (scalingType == type) return
        scalingType = type
        post { applyAspectRatio() }
    }

    fun releaseRenderer() {
        if (!isInitialized) return
        isInitialized = false
        runCatching { eglRenderer.clearImage() }
        runCatching { eglRenderer.releaseEglSurface {} }
        runCatching { eglRenderer.release() }
    }

    override fun onFrame(frame: VideoFrame) {
        if (!isInitialized) return
        val w = frame.rotatedWidth
        val h = frame.rotatedHeight
        val rot = frame.rotation
        if (w != lastFrameWidth || h != lastFrameHeight || rot != lastFrameRotation) {
            lastFrameWidth = w
            lastFrameHeight = h
            lastFrameRotation = rot
            post { applyAspectRatio() }
        }
        eglRenderer.onFrame(frame)
    }

    private fun applyAspectRatio() {
        val viewW = width
        val viewH = height
        if (viewW <= 0 || viewH <= 0 || lastFrameWidth <= 0 || lastFrameHeight <= 0) return
        val frameAspect = lastFrameWidth.toFloat() / lastFrameHeight.toFloat()
        val viewAspect = viewW.toFloat() / viewH.toFloat()

        // Reset layout transform cleanly so both FIT and FILL render accurately
        val (scaleX, scaleY) = when (scalingType) {
            RendererCommon.ScalingType.SCALE_ASPECT_FILL -> {
                if (frameAspect > viewAspect) {
                    (frameAspect / viewAspect) to 1f
                } else {
                    1f to (viewAspect / frameAspect)
                }
            }
            else -> {
                // EglRenderer fits frame inside view aspect automatically when layoutAspectRatio is set
                1f to 1f
            }
        }
        val effectiveLayoutAspect = if (scalingType == RendererCommon.ScalingType.SCALE_ASPECT_FILL) {
            frameAspect
        } else {
            viewAspect
        }
        eglRenderer.setLayoutAspectRatio(effectiveLayoutAspect)
        this.scaleX = scaleX
        this.scaleY = scaleY
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        applyAspectRatio()
    }

    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
        if (isInitialized) {
            eglRenderer.createEglSurface(surface)
            applyAspectRatio()
        }
    }

    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
        applyAspectRatio()
    }

    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
        if (isInitialized) {
            eglRenderer.releaseEglSurface {}
        }
        return true
    }

    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) {}
}

@Composable
fun WebRtcTextureVideoView(
    videoTrack: VideoTrack,
    eglBaseContext: EglBase.Context,
    fillScreen: Boolean = false,
    modifier: Modifier = Modifier
) {
    var textureViewRef by remember { mutableStateOf<WebRtcTextureView?>(null) }

    AndroidView(
        factory = { ctx ->
            WebRtcTextureView(ctx).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                init(eglBaseContext)
                setScalingMode(
                    if (fillScreen) {
                        RendererCommon.ScalingType.SCALE_ASPECT_FILL
                    } else {
                        RendererCommon.ScalingType.SCALE_ASPECT_FIT
                    }
                )
                textureViewRef = this
            }
        },
        modifier = modifier
    )

    LaunchedEffect(fillScreen, textureViewRef) {
        textureViewRef?.setScalingMode(
            if (fillScreen) {
                RendererCommon.ScalingType.SCALE_ASPECT_FILL
            } else {
                RendererCommon.ScalingType.SCALE_ASPECT_FIT
            }
        )
    }

    DisposableEffect(videoTrack, textureViewRef) {
        val view = textureViewRef
        if (view != null) {
            videoTrack.setEnabled(true)
            videoTrack.addSink(view)
        }
        onDispose {
            if (view != null) {
                runCatching { videoTrack.removeSink(view) }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            textureViewRef?.releaseRenderer()
            textureViewRef = null
        }
    }
}
