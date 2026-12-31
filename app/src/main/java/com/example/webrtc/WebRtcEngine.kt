package com.example.webrtc

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.YuvImage
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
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
import org.webrtc.RtpParameters
import org.webrtc.RtpReceiver
import org.webrtc.RtpTransceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.VideoFrame
import org.webrtc.VideoSink
import org.webrtc.VideoSource
import org.webrtc.VideoTrack
import org.webrtc.audio.JavaAudioDeviceModule
import java.io.ByteArrayOutputStream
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
    @Volatile
    private var activeQualityPreset: VideoQualityPreset = VideoQualityPreset.HD_720P_30

    private val iceLock = Any()
    private var remoteDescriptionSet = false
    private val pendingRemoteIceCandidates = mutableListOf<IceCandidate>()
    private val remoteTrackEmitted = AtomicBoolean(false)

    private var lastBytesTotal: Long = 0L
    private var lastStatsTimeMs: Long = 0L

    fun resolveEffectiveQuality(preset: VideoQualityPreset): VideoQualityPreset {
        if (preset != VideoQualityPreset.AUTO_SPEED) return preset
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val caps = cm?.getNetworkCapabilities(cm.activeNetwork)
        val isWifiOrEthernet = caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true ||
            caps?.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) == true
        val downstreamKbps = caps?.linkDownstreamBandwidthKbps ?: 0
        return if (isWifiOrEthernet || downstreamKbps >= 15_000) {
            VideoQualityPreset.FHD_1080P_30
        } else {
            VideoQualityPreset.HD_720P_30
        }
    }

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
        val effective = resolveEffectiveQuality(quality)
        activeQualityPreset = effective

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
        vSource.adaptOutputFormat(effective.width, effective.height, effective.fps)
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

        applyVideoSenderParameters(pc, effective)

        val sdpConstraints = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", "false"))
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "false"))
        }
        pc.createOffer(object : SdpObserver {
            override fun onCreateSuccess(desc: SessionDescription) {
                val tuned = SessionDescription(
                    desc.type,
                    tuneSdpBitrates(desc.description, effective)
                )
                pc.setLocalDescription(object : SdpObserver {
                    override fun onSetSuccess() = onOfferCreated(tuned)
                    override fun onSetFailure(err: String?) = onError(err ?: "SetLocalDescription failed")
                    override fun onCreateSuccess(p0: SessionDescription?) {}
                    override fun onCreateFailure(p0: String?) {}
                }, tuned)
            }

            override fun onCreateFailure(err: String?) = onError(err ?: "CreateOffer failed")
            override fun onSetSuccess() {}
            override fun onSetFailure(p0: String?) {}
        }, sdpConstraints)
    }

    fun updateHostVideoQuality(quality: VideoQualityPreset): VideoQualityPreset {
        val effective = resolveEffectiveQuality(quality)
        activeQualityPreset = effective
        localVideoSource?.adaptOutputFormat(effective.width, effective.height, effective.fps)
        peerConnection?.let { applyVideoSenderParameters(it, effective) }
        return effective
    }

    private fun applyVideoSenderParameters(pc: PeerConnection, quality: VideoQualityPreset) {
        pc.senders.firstOrNull { it.track()?.kind() == "video" }?.let { sender ->
            val params = sender.parameters
            params.degradationPreference = RtpParameters.DegradationPreference.MAINTAIN_RESOLUTION
            params.encodings.forEach { enc ->
                enc.minBitrateBps = quality.minBitrateKbps * 1000
                enc.maxBitrateBps = quality.maxBitrateKbps * 1000
                enc.maxFramerate = quality.fps
                enc.scaleResolutionDownBy = 1.0
            }
            sender.parameters = params
        }
    }

    private fun tuneSdpBitrates(sdp: String, quality: VideoQualityPreset): String {
        val lines = sdp.split("\r\n")
        val out = ArrayList<String>(lines.size + 8)
        var inVideoSection = false
        var addedBandwidth = false
        val bitrateParams =
            "x-google-min-bitrate=${quality.minBitrateKbps};x-google-start-bitrate=${quality.startBitrateKbps};x-google-max-bitrate=${quality.maxBitrateKbps}"

        // Collect payload types inside m=video
        val existingFmtpPts = HashSet<String>()
        val targetCodecPts = LinkedHashSet<String>()
        val h264Pts = LinkedHashSet<String>()
        var scanVideo = false
        for (line in lines) {
            when {
                line.startsWith("m=video") -> scanVideo = true
                line.startsWith("m=") -> scanVideo = false
                scanVideo && line.startsWith("a=fmtp:") -> {
                    val pt = line.removePrefix("a=fmtp:").substringBefore(" ")
                    existingFmtpPts.add(pt)
                }
                scanVideo && line.startsWith("a=rtpmap:") -> {
                    val rest = line.removePrefix("a=rtpmap:")
                    val pt = rest.substringBefore(" ")
                    val codec = rest.substringAfter(" ").uppercase()
                    if (codec.startsWith("VP8/") || codec.startsWith("VP9/") || codec.startsWith("H264/")) {
                        targetCodecPts.add(pt)
                        if (codec.startsWith("H264/")) {
                            h264Pts.add(pt)
                        }
                    }
                }
            }
        }

        for (line in lines) {
            if (line.startsWith("m=video")) {
                inVideoSection = true
                addedBandwidth = false
                val tokens = line.split(" ")
                if (tokens.size > 3 && h264Pts.isNotEmpty()) {
                    val header = tokens.take(3)
                    val pts = tokens.drop(3)
                    val preferred = pts.filter { h264Pts.contains(it) }
                    val others = pts.filterNot { h264Pts.contains(it) }
                    out.add((header + preferred + others).joinToString(" "))
                } else {
                    out.add(line)
                }
                continue
            }
            if (line.startsWith("m=") && !line.startsWith("m=video")) {
                inVideoSection = false
            }
            if (inVideoSection && !addedBandwidth && line.startsWith("c=IN")) {
                out.add(line)
                out.add("b=AS:${quality.maxBitrateKbps}")
                addedBandwidth = true
                continue
            }
            if (inVideoSection && line.startsWith("b=AS:")) {
                out.add("b=AS:${quality.maxBitrateKbps}")
                addedBandwidth = true
                continue
            }
            if (inVideoSection && line.startsWith("a=fmtp:")) {
                val pt = line.removePrefix("a=fmtp:").substringBefore(" ")
                if (targetCodecPts.contains(pt) && !line.contains("x-google-start-bitrate")) {
                    out.add("$line;$bitrateParams")
                } else {
                    out.add(line)
                }
                continue
            }
            out.add(line)
            if (inVideoSection && line.startsWith("a=rtpmap:")) {
                val pt = line.removePrefix("a=rtpmap:").substringBefore(" ")
                if (targetCodecPts.contains(pt) && !existingFmtpPts.contains(pt)) {
                    out.add("a=fmtp:$pt $bitrateParams")
                }
            }
        }
        return out.joinToString("\r\n")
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
                            override fun onSetSuccess() {
                                flushPendingIceCandidates(pc)
                                onAnswerCreated(answer)
                            }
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
        val tunedAnswer = tuneSdpBitrates(answerSdp, activeQualityPreset)
        val remoteDesc = SessionDescription(SessionDescription.Type.ANSWER, tunedAnswer)
        pc.setRemoteDescription(object : SdpObserver {
            override fun onSetSuccess() {
                Log.d(TAG, "Remote answer applied")
                applyVideoSenderParameters(pc, activeQualityPreset)
                flushPendingIceCandidates(pc)
            }

            override fun onSetFailure(err: String?) = onError(err ?: "Failed to apply remote answer")
            override fun onCreateSuccess(p0: SessionDescription?) {}
            override fun onCreateFailure(p0: String?) {}
        }, remoteDesc)
    }

    fun captureSnapshotFromTrack(track: VideoTrack, onCaptured: (ByteArray?) -> Unit) {
        val done = AtomicBoolean(false)
        lateinit var sink: VideoSink
        sink = VideoSink { frame ->
            if (!done.compareAndSet(false, true)) return@VideoSink
            runCatching { track.removeSink(sink) }
            val jpeg = runCatching { videoFrameToJpeg(frame) }.getOrNull()
            onCaptured(jpeg)
        }
        runCatching { track.addSink(sink) }.onFailure {
            if (done.compareAndSet(false, true)) onCaptured(null)
        }
    }

    private fun videoFrameToJpeg(frame: VideoFrame): ByteArray? {
        val i420 = frame.buffer.toI420() ?: return null
        return try {
            val w = i420.width
            val h = i420.height
            val nv21 = ByteArray(w * h * 3 / 2)
            val yBuf = i420.dataY
            val uBuf = i420.dataU
            val vBuf = i420.dataV
            val yStride = i420.strideY
            val uStride = i420.strideU
            val vStride = i420.strideV

            var pos = 0
            for (row in 0 until h) {
                yBuf.position(row * yStride)
                yBuf.get(nv21, pos, w)
                pos += w
            }
            val chromaH = (h + 1) / 2
            val chromaW = (w + 1) / 2
            for (row in 0 until chromaH) {
                val uRow = row * uStride
                val vRow = row * vStride
                for (col in 0 until chromaW) {
                    if (pos + 1 < nv21.size) {
                        nv21[pos++] = vBuf.get(vRow + col)
                        nv21[pos++] = uBuf.get(uRow + col)
                    }
                }
            }

            val rawOut = ByteArrayOutputStream()
            YuvImage(nv21, ImageFormat.NV21, w, h, null)
                .compressToJpeg(Rect(0, 0, w, h), 92, rawOut)
            val rawBytes = rawOut.toByteArray()
            if (frame.rotation == 0) {
                rawBytes
            } else {
                val bmp = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size) ?: return rawBytes
                val matrix = Matrix().apply { postRotate(frame.rotation.toFloat()) }
                val rotated = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, matrix, true)
                val rotOut = ByteArrayOutputStream()
                rotated.compress(Bitmap.CompressFormat.JPEG, 92, rotOut)
                if (rotated !== bmp) rotated.recycle()
                bmp.recycle()
                rotOut.toByteArray()
            }
        } finally {
            i420.release()
        }
    }

    fun addIceCandidate(sdpMid: String, sdpMLineIndex: Int, candidate: String) {
        val ice = IceCandidate(sdpMid, sdpMLineIndex, candidate)
        val activePc: PeerConnection
        synchronized(iceLock) {
            val pc = peerConnection
            if (pc == null || !remoteDescriptionSet) {
                pendingRemoteIceCandidates.add(ice)
                return
            }
            activePc = pc
        }
        activePc.addIceCandidate(ice)
    }

    private fun flushPendingIceCandidates(pc: PeerConnection) {
        val toAdd: List<IceCandidate>
        synchronized(iceLock) {
            remoteDescriptionSet = true
            toAdd = pendingRemoteIceCandidates.toList()
            pendingRemoteIceCandidates.clear()
        }
        toAdd.forEach { ice ->
            pc.addIceCandidate(ice)
        }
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
        val stunList = linkedSetOf<String>()
        stunUrl.split(",")
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .forEach { stunList.add(it) }
        stunList.add("stun:stun.l.google.com:19302")
        stunList.add("stun:stun1.l.google.com:19302")
        stunList.add("stun:stun2.l.google.com:19302")
        stunList.add("stun:stun.cloudflare.com:3478")

        stunList.forEach { url ->
            iceServers.add(PeerConnection.IceServer.builder(url).createIceServer())
        }
        if (turnUrl.isNotBlank()) {
            turnUrl.split(",")
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .forEach { tUrl ->
                    val builder = PeerConnection.IceServer.builder(tUrl)
                    if (turnUser.isNotBlank()) builder.setUsername(turnUser.trim())
                    if (turnCred.isNotBlank()) builder.setPassword(turnCred.trim())
                    iceServers.add(builder.createIceServer())
                }
        }

        val rtcConfig = PeerConnection.RTCConfiguration(iceServers).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
            iceTransportsType = PeerConnection.IceTransportsType.ALL
            tcpCandidatePolicy = PeerConnection.TcpCandidatePolicy.ENABLED
        }

        fun emitRemoteVideoIfVideo(track: org.webrtc.MediaStreamTrack?) {
            if (track is VideoTrack) {
                track.setEnabled(true)
                if (remoteTrackEmitted.compareAndSet(false, true)) {
                    onRemoteVideoTrack(track)
                }
            }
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
                override fun onAddStream(stream: MediaStream?) {
                    stream?.videoTracks?.firstOrNull()?.let { emitRemoteVideoIfVideo(it) }
                }
                override fun onRemoveStream(stream: MediaStream?) {}
                override fun onDataChannel(channel: DataChannel?) {}
                override fun onRenegotiationNeeded() {}
                override fun onAddTrack(receiver: RtpReceiver?, streams: Array<out MediaStream>?) {
                    emitRemoteVideoIfVideo(receiver?.track())
                }

                override fun onTrack(transceiver: RtpTransceiver?) {
                    emitRemoteVideoIfVideo(transceiver?.receiver?.track())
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
        remoteTrackEmitted.set(false)
        synchronized(iceLock) {
            remoteDescriptionSet = false
            pendingRemoteIceCandidates.clear()
        }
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
