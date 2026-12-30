package com.example.signaling

import android.util.Log
import com.example.data.model.PendingViewerRequest
import com.example.security.SignalCrypto
import kotlinx.serialization.encodeToString
import org.java_websocket.WebSocket
import org.java_websocket.handshake.ClientHandshake
import org.java_websocket.server.WebSocketServer
import java.net.InetSocketAddress
import java.security.KeyPair
import java.util.concurrent.ConcurrentHashMap

class LocalWebSocketSignalingServer(
    port: Int,
    private val hostName: String,
    private val requireApproval: Boolean,
    private val isTrustedViewer: (viewerDeviceId: String) -> Boolean = { false },
    private val onServerReady: (Int) -> Unit,
    private val onPendingViewerRequest: (PendingViewerRequest, String) -> Unit,
    private val onAutoApprovedViewer: (PendingViewerRequest, String) -> Unit,
    private val onEncryptedSignalReceived: (requestId: String, iv: String, ciphertext: String) -> Unit,
    private val onViewerDisconnected: (requestId: String) -> Unit,
    private val onServerError: (String) -> Unit
) : WebSocketServer(InetSocketAddress(port)) {

    companion object {
        private const val TAG = "LocalWsSignalingServer"
    }

    @Volatile
    private var activePairingCode: String = ""

    @Volatile
    private var pairingExpiresAtMs: Long = 0L

    @Volatile
    private var hostKeyPair: KeyPair = SignalCrypto.generateEphemeralKeyPair()

    private val connectionNonces = ConcurrentHashMap<WebSocket, String>()
    private val requestToSocket = ConcurrentHashMap<String, WebSocket>()
    private val socketToRequest = ConcurrentHashMap<WebSocket, String>()
    private val approvedRequests = ConcurrentHashMap.newKeySet<String>()

    init {
        isReuseAddr = true
        connectionLostTimeout = 15
    }

    fun updatePairingCode(code: String, expiresAtMs: Long) {
        activePairingCode = code
        pairingExpiresAtMs = expiresAtMs
        hostKeyPair = SignalCrypto.generateEphemeralKeyPair()
    }

    fun invalidatePairingCode() {
        activePairingCode = ""
        pairingExpiresAtMs = 0L
    }

    fun getHostPublicKeyBase64(): String {
        return SignalCrypto.encodePublicKey(hostKeyPair.public)
    }

    fun getHostKeyPair(): KeyPair = hostKeyPair

    override fun onStart() {
        Log.d(TAG, "Local WebSocket signaling server listening on port $port")
        onServerReady(port)
    }

    override fun onOpen(conn: WebSocket, handshake: ClientHandshake) {
        val nonce = SignalCrypto.randomSessionId()
        connectionNonces[conn] = nonce
        val hello = SignalingEnvelope(
            type = SignalTypes.SERVER_HELLO,
            hostName = hostName,
            nonce = nonce,
            hostPubKey = getHostPublicKeyBase64(),
            requireApproval = requireApproval
        )
        conn.send(signalingJson.encodeToString(hello))
    }

    override fun onMessage(conn: WebSocket, message: String) {
        val env = runCatching {
            signalingJson.decodeFromString<SignalingEnvelope>(message)
        }.getOrNull() ?: return

        when (env.type) {
            SignalTypes.PAIR_REQUEST -> handlePairRequest(conn, env)
            SignalTypes.ENCRYPTED_SIGNAL -> {
                val reqId = socketToRequest[conn]
                if (reqId != null && approvedRequests.contains(reqId)) {
                    onEncryptedSignalReceived(reqId, env.iv, env.ciphertext)
                } else {
                    sendError(conn, "Unauthorized signaling attempt before host approval.")
                }
            }
            SignalTypes.PING -> {
                val pong = SignalingEnvelope(type = SignalTypes.PONG, timestampMs = env.timestampMs)
                conn.send(signalingJson.encodeToString(pong))
            }
        }
    }

    private fun handlePairRequest(conn: WebSocket, env: SignalingEnvelope) {
        val code = activePairingCode
        val now = System.currentTimeMillis()
        val hasExpiry = pairingExpiresAtMs > 0L && pairingExpiresAtMs != Long.MAX_VALUE
        if (code.isBlank() || (hasExpiry && now > pairingExpiresAtMs)) {
            sendRejected(conn, env.requestId, "Pairing code expired or invalidated.")
            return
        }

        val nonce = connectionNonces[conn]
        if (nonce == null) {
            sendRejected(conn, env.requestId, "Missing handshake nonce.")
            return
        }

        val expectedProof = SignalCrypto.computeCodeProof(code, nonce)
        if (!SignalCrypto.constantTimeEquals(expectedProof, env.codeProof)) {
            sendRejected(conn, env.requestId, "Invalid 6-digit pairing code.")
            return
        }

        if (env.viewerPubKey.isBlank()) {
            sendRejected(conn, env.requestId, "Missing viewer public key.")
            return
        }

        val reqId = env.requestId.ifBlank { SignalCrypto.randomSessionId() }
        requestToSocket[reqId] = conn
        socketToRequest[conn] = reqId

        val request = PendingViewerRequest(
            requestId = reqId,
            viewerDeviceId = env.viewerDeviceId,
            viewerName = env.viewerName.ifBlank { "Remote Viewer" },
            deviceModel = env.deviceModel.ifBlank { "Android Device" },
            endpointLabel = conn.remoteSocketAddress?.address?.hostAddress ?: "Local Wi-Fi",
            requestedAtMs = now
        )

        val trusted = env.viewerDeviceId.isNotBlank() && isTrustedViewer(env.viewerDeviceId)
        if (requireApproval && !trusted) {
            onPendingViewerRequest(request, env.viewerPubKey)
        } else {
            approveViewer(reqId)
            onAutoApprovedViewer(request, env.viewerPubKey)
        }
    }

    fun approveViewer(requestId: String) {
        val conn = requestToSocket[requestId] ?: return
        approvedRequests.add(requestId)
        val approved = SignalingEnvelope(
            type = SignalTypes.PAIR_APPROVED,
            requestId = requestId,
            hostName = hostName,
            hostPubKey = getHostPublicKeyBase64(),
            sessionToken = SignalCrypto.randomSessionId()
        )
        runCatching {
            conn.send(signalingJson.encodeToString(approved))
        }
    }

    fun rejectViewer(requestId: String, reason: String = "Host declined request") {
        val conn = requestToSocket.remove(requestId)
        approvedRequests.remove(requestId)
        if (conn != null) {
            socketToRequest.remove(conn)
            sendRejected(conn, requestId, reason)
            runCatching { conn.close() }
        }
    }

    fun sendEncryptedSignal(requestId: String, iv: String, ciphertext: String) {
        val conn = requestToSocket[requestId] ?: return
        if (!approvedRequests.contains(requestId)) return
        val msg = SignalingEnvelope(
            type = SignalTypes.ENCRYPTED_SIGNAL,
            requestId = requestId,
            iv = iv,
            ciphertext = ciphertext
        )
        runCatching { conn.send(signalingJson.encodeToString(msg)) }
    }

    fun notifyHostStopped() {
        val stopped = SignalingEnvelope(
            type = SignalTypes.HOST_STOPPED,
            reason = "Camera host stopped streaming."
        )
        val payload = signalingJson.encodeToString(stopped)
        connections.forEach { conn ->
            runCatching {
                conn.send(payload)
                conn.close()
            }
        }
        requestToSocket.clear()
        socketToRequest.clear()
        approvedRequests.clear()
        connectionNonces.clear()
    }

    private fun sendRejected(conn: WebSocket, requestId: String, reason: String) {
        val msg = SignalingEnvelope(
            type = SignalTypes.PAIR_REJECTED,
            requestId = requestId,
            reason = reason
        )
        runCatching { conn.send(signalingJson.encodeToString(msg)) }
    }

    private fun sendError(conn: WebSocket, reason: String) {
        val msg = SignalingEnvelope(type = SignalTypes.ERROR, reason = reason)
        runCatching { conn.send(signalingJson.encodeToString(msg)) }
    }

    override fun onClose(conn: WebSocket, code: Int, reason: String?, remote: Boolean) {
        connectionNonces.remove(conn)
        val reqId = socketToRequest.remove(conn)
        if (reqId != null) {
            requestToSocket.remove(reqId)
            val wasApproved = approvedRequests.remove(reqId)
            if (wasApproved) {
                onViewerDisconnected(reqId)
            }
        }
    }

    override fun onError(conn: WebSocket?, ex: Exception) {
        Log.e(TAG, "Local signaling server error", ex)
        if (conn == null) {
            onServerError(ex.message ?: "Unable to start local signaling server")
        }
    }
}
