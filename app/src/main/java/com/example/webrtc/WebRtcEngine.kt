package com.example.webrtc

import android.content.Context
import android.util.Log
import androidx.camera.core.ImageProxy
import com.example.data.model.StreamTelemetry
import com.example.data.model.VideoQualityPreset
import org.webrtc.AudioSource
import org.webrtc.AudioTrack
import org.webrtc.DataChannel
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.IceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.RtpTransceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.VideoFrame
import org.webrtc.VideoSource
import org.webrtc.VideoTrack
import org.webrtc.audio.JavaAudioDeviceModule
import java.util.concurrent.atomic.AtomicBoolean

class WebRtcEngine(private val context: Context) {

    companion object {
        private const val TAG = "WebRtcEngine"
        private val initialized = AtomicBoolean(false)
    }

    val eglBase: EglBase = EglBase.create()

    private val peerConnectionFactory: PeerConnectionFactory by lazy {
        if (initialized.compareAndSet(false, true)) {
            PeerConnectionFactory.initialize(
                PeerConnectionFactory.InitializationOptions.builder(context.applicationContext)
                    .setEnableInternalTracer(false)
                    .createInitializationOptions()
            )
        }
        val adm = JavaAudioDeviceModule.builder(context.applicationContext)
            .setUseHardwareAcousticEchoCanceler(true)
            .setUseHardwareNoiseSuppressor(true)
            .createAudioDeviceModule()

        PeerConnectionFactory.builder()
            .setAudioDeviceModule(adm)
            .setVideoEncoderFactory(
                DefaultVideoEncoderFactory(eglBase.eglBaseContext, true, true)
            )
            .setVideoDecoderFactory(
                DefaultVideoDecoderFactory(eglBase.eglBaseContext)
            )
            .createPeerConnectionFactory()
            .also { adm.release() }
    }

    private var peerConnection: PeerConnection? = null
    private var localVideoSource: VideoSource? = null
    private var localVideoTrack: VideoTrack? = null
    private var localAudioSource: AudioSource? = null
    private var localAudioTrack: AudioTrack? = null

    private var lastBytesTotal: Long = 0L
    private var lastStatsTimeMs: Long = 0L

    fun startHostSession(
        stunUrl: String,
        turnUrl: String,
        turnUser: String,
        turnCred: String,
        quality: VideoQualityPreset,
        includeAudio: Boolean,
        onIceCandidate: (IceCandidate) -> Unit,
        onOfferCreated: (SessionDescription) -> Unit,
        onConnectionStateChange: (PeerConnection.PeerConnectionState) -> Unit,
        onError: (String) -> Unit
    ) {
        closeSession()
        val pc = createPeerConnection(
            stunUrl = stunUrl,
            turnUrl = turnUrl,
            turnUser = turnUser,
            turnCred = turnCred,
            onIceCandidate = onIceCandidate,
            onRemoteVideoTrack = {},
            onConnectionStateChange = onConnectionStateChange
        ) ?: run {
            onError("Failed to create WebRTC PeerConnection")
            return
        }
        peerConnection = pc

        val vSource = peerConnectionFactory.createVideoSource(false)
        vSource.adaptOutputFormat(quality.width, quality.height, quality.fps)
        localVideoSource = vSource

        val vTrack = peerConnectionFactory.createVideoTrack("ELITE_VIDEO_TRACK", vSource)
        vTrack.setEnabled(true)
        localVideoTrack = vTrack
        pc.addTrack(vTrack, listOf("ELITE_STREAM"))

        if (includeAudio) {
            val aSource = peerConnectionFactory.createAudioSource(MediaConstraints())
            val aTrack = peerConnectionFactory.createAudioTrack("ELITE_AUDIO_TRACK", aSource)
            aTrack.setEnabled(true)
            localAudioSource = aSource
            localAudioTrack = aTrack
            pc.addTrack(aTrack, listOf("ELITE_STREAM"))
        }

        // Apply max bitrate to video sender parameters
        pc.senders.firstOrNull { it.track()?.kind() == "video" }?.let { sender ->
            val params = sender.parameters
            params.encodings.forEach { enc ->
                enc.maxBitrateBps = quality.maxBitrateKbps * 1000
                enc.maxFramerate = quality.fps
            }
            sender.parameters = params
        }

        val sdpConstraints = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", "false"))
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "false"))
        }
        pc.createOffer(object : SdpObserver {
            override fun onCreateSuccess(desc: SessionDescription) {
                pc.setLocalDescription(object : SdpObserver {
                    override fun onSetSuccess() = onOfferCreated(desc)
                    override fun onSetFailure(err: String?) = onError(err ?: "SetLocalDescription failed")
                    override fun onCreateSuccess(p0: SessionDescription?) {}
                    override fun onCreateFailure(p0: String?) {}
                }, desc)
            }

            override fun onCreateFailure(err: String?) = onError(err ?: "CreateOffer failed")
            override fun onSetSuccess() {}
            override fun onSetFailure(p0: String?) {}
        }, sdpConstraints)
    }

    fun startViewerSession(
        stunUrl: String,
        turnUrl: String,
        turnUser: String,
        turnCred: String,
        onIceCandidate: (IceCandidate) -> Unit,
        onRemoteVideoTrack: (VideoTrack) -> Unit,
        onConnectionStateChange: (PeerConnection.PeerConnectionState) -> Unit,
        onError: (String) -> Unit
    ) {
        closeSession()
        val pc = createPeerConnection(
            stunUrl = stunUrl,
            turnUrl = turnUrl,
            turnUser = turnUser,
            turnCred = turnCred,
            onIceCandidate = onIceCandidate,
            onRemoteVideoTrack = onRemoteVideoTrack,
            onConnectionStateChange = onConnectionStateChange
        ) ?: run {
            onError("Failed to initialize viewer PeerConnection")
            return
        }
        peerConnection = pc
    }

    fun handleRemoteOfferAndCreateAnswer(
        offerSdp: String,
        onAnswerCreated: (SessionDescription) -> Unit,
        onError: (String) -> Unit
    ) {
        val pc = peerConnection ?: run {
            onError("Viewer PeerConnection not ready")
            return
        }
        val remoteDesc = SessionDescription(SessionDescription.Type.OFFER, offerSdp)
        pc.setRemoteDescription(object : SdpObserver {
            override fun onSetSuccess() {
                val constraints = MediaConstraints().apply {
                    mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", "true"))
                    mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
                }
                pc.createAnswer(object : SdpObserver {
                    override fun onCreateSuccess(answer: SessionDescription) {
                        pc.setLocalDescription(object : SdpObserver {
                            override fun onSetSuccess() = onAnswerCreated(answer)
                            override fun onSetFailure(err: String?) =
                                onError(err ?: "Failed to set local answer")
                            override fun onCreateSuccess(p0: SessionDescription?) {}
                            override fun onCreateFailure(p0: String?) {}
                        }, answer)
                    }

                    override fun onCreateFailure(err: String?) =
                        onError(err ?: "Failed to create SDP answer")
                    override fun onSetSuccess() {}
                    override fun onSetFailure(p0: String?) {}
                }, constraints)
            }

            override fun onSetFailure(err: String?) =
                onError(err ?: "Failed to set remote offer")
            override fun onCreateSuccess(p0: SessionDescription?) {}
            override fun onCreateFailure(p0: String?) {}
        }, remoteDesc)
    }

    fun handleRemoteAnswer(answerSdp: String, onError: (String) -> Unit) {
        val pc = peerConnection ?: return
        val remoteDesc = SessionDescription(SessionDescription.Type.ANSWER, answerSdp)
        pc.setRemoteDescription(object : SdpObserver {
            override fun onSetSuccess() {
                Log.d(TAG, "Remote answer applied")
            }

            override fun onSetFailure(err: String?) = onError(err ?: "Failed to apply remote answer")
            override fun onCreateSuccess(p0: SessionDescription?) {}
            override fun onCreateFailure(p0: String?) {}
        }, remoteDesc)
    }

    fun addIceCandidate(sdpMid: String, sdpMLineIndex: Int, candidate: String) {
        peerConnection?.addIceCandidate(IceCandidate(sdpMid, sdpMLineIndex, candidate))
    }

    fun pushCameraXFrame(imageProxy: ImageProxy) {
        val source = localVideoSource ?: return
        var videoFrame: VideoFrame? = null
        try {
            videoFrame = YuvFrameConverter.toVideoFrame(imageProxy)
            source.capturerObserver.onFrameCaptured(videoFrame)
        } catch (t: Throwable) {
            Log.w(TAG, "Error pushing frame to WebRTC VideoSource", t)
        } finally {
            videoFrame?.release()
        }
    }

    fun setAudioMuted(muted: Boolean) {
        localAudioTrack?.setEnabled(!muted)
    }

    fun sampleStats(isHost: Boolean, onTelemetry: (StreamTelemetry) -> Unit) {
        val pc = peerConnection ?: return
        pc.getStats { report ->
            val now = System.currentTimeMillis()
            var bytes = 0L
            var fps = 0
            var width = 0
            var height = 0
            var rttMs = 0
            var packetsLost = 0L
            var packetsTotal = 0L
            var codecName = "VP8 / H.264"
            var cipher = "DTLS-SRTP AES_128_GCM"

            report.statsMap.values.forEach { stats ->
                when (stats.type) {
                    if (isHost) "outbound-rtp" else "inbound-rtp" -> {
                        val kind = stats.members["kind"]?.toString()
                            ?: stats.members["mediaType"]?.toString()
                        if (kind == "video") {
                            val bKey = if (isHost) "bytesSent" else "bytesReceived"
                            bytes = (stats.members[bKey] as? Number)?.toLong() ?: bytes
                            fps = (stats.members["framesPerSecond"] as? Number)?.toInt() ?: fps
                            width = (stats.members["frameWidth"] as? Number)?.toInt() ?: width
                            height = (stats.members["frameHeight"] as? Number)?.toInt() ?: height
                            if (!isHost) {
                                packetsLost = (stats.members["packetsLost"] as? Number)?.toLong() ?: 0L
                                val recv = (stats.members["packetsReceived"] as? Number)?.toLong() ?: 0L
                                packetsTotal = recv + packetsLost
                            }
                        }
                    }
                    "remote-inbound-rtp" -> {
                        val rttSec = (stats.members["roundTripTime"] as? Number)?.toDouble()
                        if (rttSec != null) rttMs = (rttSec * 1000.0).toInt()
                        if (isHost) {
                            packetsLost = (stats.members["packetsLost"] as? Number)?.toLong() ?: 0L
                            val sent = (stats.members["packetsReceived"] as? Number)?.toLong() ?: 0L
                            packetsTotal = sent + packetsLost
                        }
                    }
                    "candidate-pair" -> {
                        val state = stats.members["state"]?.toString()
                        val nominated = stats.members["nominated"] as? Boolean ?: false
                        if (state == "succeeded" || nominated) {
                            val rttSec = (stats.members["currentRoundTripTime"] as? Number)?.toDouble()
                            if (rttSec != null && rttMs == 0) {
                                rttMs = (rttSec * 1000.0).toInt()
                            }
                        }
                    }
                    "codec" -> {
                        val mime = stats.members["mimeType"]?.toString().orEmpty()
                        if (mime.startsWith("video/", ignoreCase = true)) {
                            codecName = mime.removePrefix("video/").uppercase()
                        }
                    }
                    "transport" -> {
                        val srtp = stats.members["srtpCipher"]?.toString()
                        if (!srtp.isNullOrBlank()) {
                            cipher = "DTLS $srtp"
                        }
                    }
                }
            }

            var bitrateKbps = 0
            if (lastStatsTimeMs > 0L && bytes >= lastBytesTotal) {
                val dtMs = (now - lastStatsTimeMs).coerceAtLeast(1L)
                bitrateKbps = (((bytes - lastBytesTotal) * 8L) / dtMs).toInt()
            }
            lastBytesTotal = bytes
            lastStatsTimeMs = now

            val lossPct = if (packetsTotal > 0L) {
                ((packetsLost.toFloat() / packetsTotal.toFloat()) * 100f).coerceIn(0f, 100f)
            } else {
                0f
            }

            val resLabel = if (width > 0 && height > 0) "${width}x${height}" else "Negotiating"
            onTelemetry(
                StreamTelemetry(
                    resolution = resLabel,
                    fps = fps,
                    bitrateKbps = bitrateKbps,
                    latencyMs = rttMs,
                    packetLossPct = lossPct,
                    codec = codecName,
                    encryptionCipher = cipher
                )
            )
        }
    }

    private fun createPeerConnection(
        stunUrl: String,
        turnUrl: String,
        turnUser: String,
        turnCred: String,
        onIceCandidate: (IceCandidate) -> Unit,
        onRemoteVideoTrack: (VideoTrack) -> Unit,
        onConnectionStateChange: (PeerConnection.PeerConnectionState) -> Unit
    ): PeerConnection? {
        val iceServers = mutableListOf<PeerConnection.IceServer>()
        if (stunUrl.isNotBlank()) {
            iceServers.add(PeerConnection.IceServer.builder(stunUrl.trim()).createIceServer())
        }
        if (turnUrl.isNotBlank()) {
            val builder = PeerConnection.IceServer.builder(turnUrl.trim())
            if (turnUser.isNotBlank()) builder.setUsername(turnUser.trim())
            if (turnCred.isNotBlank()) builder.setPassword(turnCred.trim())
            iceServers.add(builder.createIceServer())
        }

        val rtcConfig = PeerConnection.RTCConfiguration(iceServers).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
        }

        return peerConnectionFactory.createPeerConnection(
            rtcConfig,
            object : PeerConnection.Observer {
                override fun onSignalingChange(state: PeerConnection.SignalingState?) {}
                override fun onIceConnectionChange(state: PeerConnection.IceConnectionState?) {}
                override fun onIceConnectionReceivingChange(receiving: Boolean) {}
                override fun onIceGatheringChange(state: PeerConnection.IceGatheringState?) {}
                override fun onIceCandidate(candidate: IceCandidate) = onIceCandidate(candidate)
                override fun onIceCandidatesRemoved(candidates: Array<out IceCandidate>?) {}
                override fun onAddStream(stream: MediaStream?) {}
                override fun onRemoveStream(stream: MediaStream?) {}
                override fun onDataChannel(channel: DataChannel?) {}
                override fun onRenegotiationNeeded() {}
                override fun onAddTrack(receiver: RtpReceiver?, streams: Array<out MediaStream>?) {
                    val track = receiver?.track()
                    if (track is VideoTrack) {
                        onRemoteVideoTrack(track)
                    }
                }

                override fun onTrack(transceiver: RtpTransceiver?) {
                    val track = transceiver?.receiver?.track()
                    if (track is VideoTrack) {
                        onRemoteVideoTrack(track)
                    }
                }

                override fun onConnectionChange(newState: PeerConnection.PeerConnectionState) {
                    onConnectionStateChange(newState)
                }
            }
        )
    }

    fun closeSession() {
        lastBytesTotal = 0L
        lastStatsTimeMs = 0L
        runCatching { localVideoTrack?.setEnabled(false) }
        runCatching { localVideoTrack?.dispose() }
        localVideoTrack = null
        runCatching { localVideoSource?.dispose() }
        localVideoSource = null
        runCatching { localAudioTrack?.setEnabled(false) }
        runCatching { localAudioTrack?.dispose() }
        localAudioTrack = null
        runCatching { localAudioSource?.dispose() }
        localAudioSource = null
        runCatching { peerConnection?.close() }
        runCatching { peerConnection?.dispose() }
        peerConnection = null
    }
}
