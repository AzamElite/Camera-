package com.example.signaling

import android.util.Log
import kotlinx.serialization.encodeToString
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.TimeUnit

class SignalingClient(
    private val onConnected: () -> Unit,
    private val onMessage: (SignalingEnvelope) -> Unit,
    private val onClosed: (String) -> Unit,
    private val onFailure: (String) -> Unit
) {
    companion object {
        private const val TAG = "SignalingClient"
    }

    private val client = OkHttpClient.Builder()
        .protocols(listOf(Protocol.HTTP_1_1))
        .pingInterval(15, TimeUnit.SECONDS)
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build()

    @Volatile
    private var webSocket: WebSocket? = null

    fun connect(url: String) {
        disconnect()
        val request = runCatching { Request.Builder().url(url).build() }
            .getOrElse {
                onFailure("Invalid signaling URL: $url")
                return
            }

        webSocket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                Log.d(TAG, "WebSocket connected to $url")
                onConnected()
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                val env = runCatching {
                    signalingJson.decodeFromString<SignalingEnvelope>(text)
                }.getOrNull()
                if (env != null) {
                    onMessage(env)
                }
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
                onClosed(reason.ifBlank { "Signaling connection closed" })
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                onClosed(reason.ifBlank { "Signaling connection closed" })
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                Log.w(TAG, "WebSocket failure: ${t.message}")
                onFailure(t.message ?: "Network signaling failure")
            }
        })
    }

    fun send(envelope: SignalingEnvelope): Boolean {
        val ws = webSocket ?: return false
        val json = signalingJson.encodeToString(envelope)
        return ws.send(json)
    }

    fun disconnect() {
        val ws = webSocket
        webSocket = null
        runCatching { ws?.close(1000, "Client disconnected") }
    }
}
