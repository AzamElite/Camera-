package com.example.signaling

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

val signalingJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

@Serializable
data class SignalingEnvelope(
    val type: String,
    val requestId: String = "",
    val hostId: String = "",
    val hostName: String = "",
    val viewerDeviceId: String = "",
    val viewerName: String = "",
    val deviceModel: String = "",
    val code: String = "",
    val codeProof: String = "",
    val nonce: String = "",
    val ttlSeconds: Int = 180,
    val expiresAtMs: Long = 0L,
    val requireApproval: Boolean = true,
    val hostPubKey: String = "",
    val viewerPubKey: String = "",
    val sessionToken: String = "",
    val iv: String = "",
    val ciphertext: String = "",
    val reason: String = "",
    val timestampMs: Long = System.currentTimeMillis()
)

@Serializable
data class DecryptedRtcPayload(
    val kind: String, // "offer", "answer", "ice", "cmd", "host_state", "photo_chunk"
    val sdp: String = "",
    val sdpMid: String = "",
    val sdpMLineIndex: Int = 0,
    val candidate: String = "",
    val command: String = "",
    val arg: String = "",
    val chunkId: String = "",
    val chunkIndex: Int = 0,
    val chunkTotal: Int = 0,
    val data: String = "",
    val sentAtMs: Long = System.currentTimeMillis()
)

object SignalTypes {
    const val SERVER_HELLO = "server_hello"
    const val REGISTER_HOST = "register_host"
    const val HOST_REGISTERED = "host_registered"
    const val PAIR_REQUEST = "pair_request"
    const val JOIN_ROOM = "join_room"
    const val INCOMING_PAIR_REQUEST = "incoming_pair_request"
    const val PAIR_APPROVED = "pair_approved"
    const val PAIR_REJECTED = "pair_rejected"
    const val APPROVE_VIEWER = "approve_viewer"
    const val REJECT_VIEWER = "reject_viewer"
    const val ENCRYPTED_SIGNAL = "encrypted_signal"
    const val VIEWER_DISCONNECTED = "viewer_disconnected"
    const val HOST_STOPPED = "host_stopped"
    const val PING = "ping"
    const val PONG = "pong"
    const val ERROR = "error"
}
