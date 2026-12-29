package com.example.signaling

import android.util.Log
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Lightweight pure-Kotlin MQTT 3.1.1 binary packet encoder/decoder over WebSocket (WSS).
 * Enables zero-setup, real Internet signaling between Android devices over public TLS MQTT brokers
 * while keeping pairing codes hashed and WebRTC SDP/ICE payloads E2EE via ECDH + AES-256-GCM.
 */
object MqttCodec {

    const val TYPE_CONNECT = 1
    const val TYPE_CONNACK = 2
    const val TYPE_PUBLISH = 3
    const val TYPE_PUBACK = 4
    const val TYPE_SUBSCRIBE = 8
    const val TYPE_SUBACK = 9
    const val TYPE_UNSUBSCRIBE = 10
    const val TYPE_UNSUBACK = 11
    const val TYPE_PINGREQ = 12
    const val TYPE_PINGRESP = 13
    const val TYPE_DISCONNECT = 14

    data class Packet(
        val type: Int,
        val flags: Int,
        val body: ByteArray
    )

    data class PublishMessage(
        val topic: String,
        val payload: String,
        val qos: Int,
        val packetId: Int?
    )

    fun encodeConnect(clientId: String, keepAliveSeconds: Int = 25): ByteArray {
        val varHeader = ByteArrayOutputStream().apply {
            writeUtf8("MQTT")
            write(4) // MQTT 3.1.1
            write(0x02) // Clean session
            write((keepAliveSeconds shr 8) and 0xFF)
            write(keepAliveSeconds and 0xFF)
        }.toByteArray()

        val payload = ByteArrayOutputStream().apply {
            writeUtf8(clientId)
        }.toByteArray()

        return frame(TYPE_CONNECT shl 4, varHeader + payload)
    }

    fun encodeSubscribe(packetId: Int, topicFilter: String, qos: Int = 1): ByteArray {
        val body = ByteArrayOutputStream().apply {
            write((packetId shr 8) and 0xFF)
            write(packetId and 0xFF)
            writeUtf8(topicFilter)
            write(qos and 0x03)
        }.toByteArray()
        return frame((TYPE_SUBSCRIBE shl 4) or 0x02, body)
    }

    fun encodeUnsubscribe(packetId: Int, topicFilter: String): ByteArray {
        val body = ByteArrayOutputStream().apply {
            write((packetId shr 8) and 0xFF)
            write(packetId and 0xFF)
            writeUtf8(topicFilter)
        }.toByteArray()
        return frame((TYPE_UNSUBSCRIBE shl 4) or 0x02, body)
    }

    fun encodePublish(
        topic: String,
        payloadText: String,
        qos: Int = 1,
        packetId: Int = 1
    ): ByteArray {
        val body = ByteArrayOutputStream().apply {
            writeUtf8(topic)
            if (qos > 0) {
                write((packetId shr 8) and 0xFF)
                write(packetId and 0xFF)
            }
            write(payloadText.toByteArray(StandardCharsets.UTF_8))
        }.toByteArray()
        val fixedHeader = (TYPE_PUBLISH shl 4) or ((qos and 0x03) shl 1)
        return frame(fixedHeader, body)
    }

    fun encodePuback(packetId: Int): ByteArray {
        val body = byteArrayOf(
            ((packetId shr 8) and 0xFF).toByte(),
            (packetId and 0xFF).toByte()
        )
        return frame(TYPE_PUBACK shl 4, body)
    }

    fun encodePingreq(): ByteArray = byteArrayOf((TYPE_PINGREQ shl 4).toByte(), 0)

    fun encodeDisconnect(): ByteArray = byteArrayOf((TYPE_DISCONNECT shl 4).toByte(), 0)

    fun parseConnackReturnCode(packet: Packet): Int {
        return if (packet.body.size >= 2) packet.body[1].toInt() and 0xFF else -1
    }

    fun parsePublish(packet: Packet): PublishMessage? {
        val data = packet.body
        if (data.size < 2) return null
        val topicLen = ((data[0].toInt() and 0xFF) shl 8) or (data[1].toInt() and 0xFF)
        var offset = 2
        if (offset + topicLen > data.size) return null
        val topic = String(data, offset, topicLen, StandardCharsets.UTF_8)
        offset += topicLen

        val qos = (packet.flags shr 1) and 0x03
        var packetId: Int? = null
        if (qos > 0) {
            if (offset + 2 > data.size) return null
            packetId = ((data[offset].toInt() and 0xFF) shl 8) or (data[offset + 1].toInt() and 0xFF)
            offset += 2
        }
        val payload = if (offset <= data.size) {
            String(data, offset, data.size - offset, StandardCharsets.UTF_8)
        } else {
            ""
        }
        return PublishMessage(topic = topic, payload = payload, qos = qos, packetId = packetId)
    }

    /**
     * Decodes as many complete MQTT packets as available from [buffer], returning
     * `(decodedPackets, remainingUnparsedBytes)`.
     */
    fun decodeStream(buffer: ByteArray): Pair<List<Packet>, ByteArray> {
        val packets = mutableListOf<Packet>()
        var index = 0

        while (index < buffer.size) {
            if (index + 1 >= buffer.size) break
            val headerByte = buffer[index].toInt() and 0xFF
            val type = (headerByte shr 4) and 0x0F
            val flags = headerByte and 0x0F

            var multiplier = 1
            var remainingLength = 0
            var lenBytes = 0
            var pos = index + 1
            var completeVarInt = false

            while (pos < buffer.size && lenBytes < 4) {
                val encodedByte = buffer[pos].toInt() and 0xFF
                remainingLength += (encodedByte and 0x7F) * multiplier
                multiplier *= 128
                lenBytes++
                pos++
                if ((encodedByte and 0x80) == 0) {
                    completeVarInt = true
                    break
                }
            }
            if (!completeVarInt) break
            if (pos + remainingLength > buffer.size) break

            val body = buffer.copyOfRange(pos, pos + remainingLength)
            packets.add(Packet(type = type, flags = flags, body = body))
            index = pos + remainingLength
        }

        val remaining = if (index < buffer.size) {
            buffer.copyOfRange(index, buffer.size)
        } else {
            ByteArray(0)
        }
        return packets to remaining
    }

    private fun frame(firstByte: Int, body: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(2 + body.size)
        out.write(firstByte)
        var x = body.size
        do {
            var encoded = x % 128
            x /= 128
            if (x > 0) encoded = encoded or 0x80
            out.write(encoded)
        } while (x > 0)
        out.write(body)
        return out.toByteArray()
    }

    private fun ByteArrayOutputStream.writeUtf8(value: String) {
        val bytes = value.toByteArray(StandardCharsets.UTF_8)
        write((bytes.size shr 8) and 0xFF)
        write(bytes.size and 0xFF)
        write(bytes)
    }
}

class MqttWebSocketSignalingClient(
    private val urls: List<String>,
    private val onReady: (connectedUrl: String) -> Unit,
    private val onEnvelope: (topic: String, envelope: SignalingEnvelope) -> Unit,
    private val onDisconnected: (String) -> Unit,
    private val onError: (String) -> Unit
) {
    companion object {
        private const val TAG = "MqttWssSignal"
        const val DEFAULT_PRIMARY_BROKER = "wss://broker.emqx.io:8084/mqtt"
        const val DEFAULT_FALLBACK_BROKER = "wss://broker.hivemq.com:8884/mqtt"
        private const val HANDSHAKE_TIMEOUT_MS = 10_000L
        private const val MAX_AUTO_RECONNECTS = 4

        fun isMqttRelayUrl(url: String): Boolean {
            val lower = url.trim().lowercase().trimEnd('/')
            return lower.endsWith("/mqtt") ||
                lower.contains("broker.emqx.io") ||
                lower.contains("broker.hivemq.com") ||
                lower == "auto"
        }

        fun resolveBrokerChain(configuredUrl: String): List<String> {
            val trimmed = configuredUrl.trim()
            val lower = trimmed.lowercase()
            val primary = when {
                trimmed.isBlank() ||
                    trimmed.equals("auto", ignoreCase = true) ||
                    lower.contains("example.com") ||
                    lower.contains("example.org") ||
                    (!lower.startsWith("wss://") && !lower.startsWith("ws://")) ->
                    DEFAULT_PRIMARY_BROKER
                else -> trimmed
            }
            return listOf(primary, DEFAULT_PRIMARY_BROKER, DEFAULT_FALLBACK_BROKER).distinct()
        }

        fun roomTopicPrefix(pairingCode: String): String {
            val digest = MessageDigest.getInstance("SHA-256")
                .digest("elitecam:v2:room:${pairingCode.trim()}".toByteArray(StandardCharsets.UTF_8))
            val hex = digest.joinToString("") { "%02x".format(Locale.US, it) }.take(24)
            return "elitecam/v2/$hex"
        }
    }

    private val client = OkHttpClient.Builder()
        .protocols(listOf(Protocol.HTTP_1_1))
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(15, TimeUnit.SECONDS)
        .build()

    private val scheduler = Executors.newSingleThreadScheduledExecutor()
    private val packetIdGen = AtomicInteger(1)
    private val closedManually = AtomicBoolean(false)
    private val connackReceived = AtomicBoolean(false)
    private val reconnectCount = AtomicInteger(0)
    private val subAckCallbacks = ConcurrentHashMap<Int, () -> Unit>()

    @Volatile
    private var activeWebSocket: WebSocket? = null
    @Volatile
    private var pingFuture: ScheduledFuture<*>? = null
    @Volatile
    private var handshakeTimeoutFuture: ScheduledFuture<*>? = null
    @Volatile
    private var currentIndex = 0
    @Volatile
    private var activeConnectedUrl: String = DEFAULT_PRIMARY_BROKER
    @Volatile
    private var rxBuffer = ByteArray(0)

    private val clientId = "elitecam_${System.nanoTime().toString(36).takeLast(10)}"

    fun connect() {
        closedManually.set(false)
        currentIndex = 0
        reconnectCount.set(0)
        connectNext(lastError = null)
    }

    private fun connectNext(lastError: String?) {
        if (closedManually.get()) return
        stopHandshakeTimeout()
        if (currentIndex >= urls.size) {
            if (reconnectCount.get() in 1..MAX_AUTO_RECONNECTS) {
                scheduleReconnect(lastError ?: "Internet relay connection interrupted")
                return
            }
            onError(lastError ?: "Unable to connect to Internet signaling relay")
            return
        }
        val url = urls[currentIndex]
        connackReceived.set(false)
        rxBuffer = ByteArray(0)

        val request = runCatching {
            Request.Builder()
                .url(url)
                .header("Sec-WebSocket-Protocol", "mqtt")
                .build()
        }.getOrElse { ex ->
            currentIndex++
            connectNext(ex.message ?: "Invalid URL $url")
            return
        }

        Log.d(TAG, "Connecting MQTT WSS relay [$currentIndex]: $url")
        lateinit var createdSocket: WebSocket
        createdSocket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (closedManually.get() || webSocket !== activeWebSocket) {
                    webSocket.close(1000, "Closed")
                    return
                }
                val connectBytes = MqttCodec.encodeConnect(clientId, keepAliveSeconds = 25)
                webSocket.send(connectBytes.toByteString())
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                if (webSocket !== activeWebSocket) return
                handleIncomingBytes(webSocket, url, bytes.toByteArray())
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
                if (closedManually.get() || webSocket !== activeWebSocket) return
                activeWebSocket = null
                stopHandshakeTimeout()
                stopKeepAlive()
                val msg = reason.ifBlank { "Connection closed before handshake" }
                if (!connackReceived.get() && currentIndex + 1 < urls.size) {
                    currentIndex++
                    connectNext(msg)
                } else if (connackReceived.get() && reconnectCount.incrementAndGet() <= MAX_AUTO_RECONNECTS) {
                    scheduleReconnect(msg)
                } else {
                    onDisconnected(reason.ifBlank { "Internet relay closed" })
                }
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                Log.w(TAG, "MQTT WSS failure on $url: ${t.message}")
                if (closedManually.get() || webSocket !== activeWebSocket) return
                activeWebSocket = null
                stopHandshakeTimeout()
                stopKeepAlive()
                val msg = t.message ?: "Internet relay unreachable"
                if (!connackReceived.get() && currentIndex + 1 < urls.size) {
                    currentIndex++
                    connectNext(msg)
                } else if (connackReceived.get() && reconnectCount.incrementAndGet() <= MAX_AUTO_RECONNECTS) {
                    scheduleReconnect(msg)
                } else {
                    onError(msg)
                }
            }
        })
        activeWebSocket = createdSocket
        handshakeTimeoutFuture = scheduler.schedule({
            if (!closedManually.get() && !connackReceived.get() && activeWebSocket === createdSocket) {
                Log.w(TAG, "MQTT handshake timeout on $url")
                activeWebSocket = null
                runCatching { createdSocket.cancel() }
                currentIndex++
                connectNext("Connection timeout on ${url.substringAfter("://").substringBefore("/")}")
            }
        }, HANDSHAKE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
    }

    private fun scheduleReconnect(reason: String) {
        if (closedManually.get()) return
        val attempt = reconnectCount.get()
        Log.d(TAG, "Scheduling MQTT relay reconnect attempt #$attempt ($reason)")
        scheduler.schedule({
            if (!closedManually.get()) {
                currentIndex = 0
                connectNext(reason)
            }
        }, 2L * attempt.coerceAtLeast(1), TimeUnit.SECONDS)
    }

    @Synchronized
    private fun handleIncomingBytes(webSocket: WebSocket, url: String, chunk: ByteArray) {
        val combined = ByteArray(rxBuffer.size + chunk.size)
        System.arraycopy(rxBuffer, 0, combined, 0, rxBuffer.size)
        System.arraycopy(chunk, 0, combined, rxBuffer.size, chunk.size)

        val (packets, remaining) = MqttCodec.decodeStream(combined)
        rxBuffer = remaining

        packets.forEach { packet ->
            when (packet.type) {
                MqttCodec.TYPE_CONNACK -> {
                    val rc = MqttCodec.parseConnackReturnCode(packet)
                    stopHandshakeTimeout()
                    if (rc == 0) {
                        connackReceived.set(true)
                        reconnectCount.set(0)
                        activeConnectedUrl = url
                        startKeepAlive(webSocket)
                        onReady(url)
                    } else {
                        onError("Internet relay rejected connection (code $rc)")
                    }
                }
                MqttCodec.TYPE_SUBACK -> {
                    if (packet.body.size >= 2) {
                        val pid = ((packet.body[0].toInt() and 0xFF) shl 8) or (packet.body[1].toInt() and 0xFF)
                        subAckCallbacks.remove(pid)?.invoke()
                    }
                }
                MqttCodec.TYPE_PUBLISH -> {
                    val pub = MqttCodec.parsePublish(packet)
                    if (pub != null) {
                        if (pub.qos == 1 && pub.packetId != null) {
                            webSocket.send(MqttCodec.encodePuback(pub.packetId).toByteString())
                        }
                        val env = runCatching {
                            signalingJson.decodeFromString<SignalingEnvelope>(pub.payload)
                        }.getOrNull()
                        if (env != null) {
                            onEnvelope(pub.topic, env)
                        }
                    }
                }
            }
        }
    }

    fun subscribe(topicFilter: String, onAck: (() -> Unit)? = null): Boolean {
        val ws = activeWebSocket ?: return false
        val id = nextPacketId()
        if (onAck != null) {
            subAckCallbacks[id] = onAck
        }
        val sent = ws.send(MqttCodec.encodeSubscribe(id, topicFilter, qos = 1).toByteString())
        if (!sent) {
            subAckCallbacks.remove(id)
        }
        return sent
    }

    fun unsubscribe(topicFilter: String): Boolean {
        val ws = activeWebSocket ?: return false
        val id = nextPacketId()
        return ws.send(MqttCodec.encodeUnsubscribe(id, topicFilter).toByteString())
    }

    fun publish(topic: String, envelope: SignalingEnvelope): Boolean {
        val ws = activeWebSocket ?: return false
        val json = signalingJson.encodeToString(SignalingEnvelope.serializer(), envelope)
        val id = nextPacketId()
        return ws.send(MqttCodec.encodePublish(topic, json, qos = 1, packetId = id).toByteString())
    }

    fun disconnect() {
        closedManually.set(true)
        subAckCallbacks.clear()
        stopHandshakeTimeout()
        stopKeepAlive()
        val ws = activeWebSocket
        activeWebSocket = null
        runCatching {
            ws?.send(MqttCodec.encodeDisconnect().toByteString())
            ws?.close(1000, "Client disconnected")
        }
    }

    private fun startKeepAlive(webSocket: WebSocket) {
        stopKeepAlive()
        pingFuture = scheduler.scheduleAtFixedRate({
            runCatching {
                if (!closedManually.get()) {
                    webSocket.send(MqttCodec.encodePingreq().toByteString())
                }
            }
        }, 20, 20, TimeUnit.SECONDS)
    }

    private fun stopKeepAlive() {
        pingFuture?.cancel(false)
        pingFuture = null
    }

    private fun stopHandshakeTimeout() {
        handshakeTimeoutFuture?.cancel(false)
        handshakeTimeoutFuture = null
    }

    private fun nextPacketId(): Int {
        val next = packetIdGen.getAndIncrement()
        return if (next > 65000) {
            packetIdGen.set(1)
            1
        } else {
            next
        }
    }
}
