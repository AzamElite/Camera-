package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.data.local.ConnectionHistoryEntity
import com.example.data.model.ConnectionMode
import com.example.data.model.HostStatus
import com.example.data.model.VideoQualityPreset
import com.example.data.settings.AppSettings
import com.example.data.settings.SettingsRepository
import com.example.security.PairingCodeGenerator
import com.example.security.SignalCrypto
import com.example.service.HostSessionState
import com.example.service.ViewerSessionState
import com.example.signaling.DecryptedRtcPayload
import com.example.signaling.LocalWebSocketSignalingServer
import com.example.signaling.MqttCodec
import com.example.signaling.MqttWebSocketSignalingClient
import com.example.signaling.SignalTypes
import com.example.signaling.SignalingClient
import com.example.signaling.SignalingEnvelope
import com.example.signaling.signalingJson
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.HistoryScreen
import com.example.ui.theme.EliteCameraTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class EliteCameraTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `pairing code generator produces valid 6 digit codes and masks safely`() {
        val code = PairingCodeGenerator.generateSixDigitCode()
        assertTrue(PairingCodeGenerator.isValidFormat(code))
        assertEquals(6, code.length)
        assertEquals("${code.take(2)}••${code.takeLast(2)}", PairingCodeGenerator.maskCode(code))
    }

    @Test
    fun `ecdh key agreement and aes gcm encryption round trip succeeds only with matching code`() {
        val hostKeys = SignalCrypto.generateEphemeralKeyPair()
        val viewerKeys = SignalCrypto.generateEphemeralKeyPair()
        val code = "482910"

        val hostPub = SignalCrypto.decodePublicKey(SignalCrypto.encodePublicKey(hostKeys.public))
        val viewerPub = SignalCrypto.decodePublicKey(SignalCrypto.encodePublicKey(viewerKeys.public))

        val hostAes = SignalCrypto.deriveSharedAesKey(hostKeys, viewerPub, code)
        val viewerAes = SignalCrypto.deriveSharedAesKey(viewerKeys, hostPub, code)

        val secretSdp = "v=0\r\no=- 12345 2 IN IP4 127.0.0.1\r\n"
        val (iv, ciphertext) = SignalCrypto.encrypt(secretSdp, hostAes)
        assertNotEquals(secretSdp, ciphertext)

        val decrypted = SignalCrypto.decrypt(iv, ciphertext, viewerAes)
        assertEquals(secretSdp, decrypted)

        // Wrong pairing code derives a different key and must fail GCM authentication
        val wrongAes = SignalCrypto.deriveSharedAesKey(viewerKeys, hostPub, "999999")
        val wrongResult = runCatching { SignalCrypto.decrypt(iv, ciphertext, wrongAes) }
        assertTrue(wrongResult.isFailure)
    }

    @Test
    fun `local websocket signaling server enforces pairing proof and host approval`() {
        val readyLatch = CountDownLatch(1)
        val approvalLatch = CountDownLatch(1)
        val approvedClientLatch = CountDownLatch(1)
        val rejectedWrongCodeLatch = CountDownLatch(1)
        val pendingReqId = AtomicReference<String>()
        val boundPortRef = AtomicReference<Int>()

        val server = LocalWebSocketSignalingServer(
            port = 0,
            hostName = "TestHost",
            requireApproval = true,
            onServerReady = { port ->
                boundPortRef.set(port)
                readyLatch.countDown()
            },
            onPendingViewerRequest = { req, _ ->
                pendingReqId.set(req.requestId)
                approvalLatch.countDown()
            },
            onAutoApprovedViewer = { _, _ -> },
            onEncryptedSignalReceived = { _, _, _ -> },
            onViewerDisconnected = {},
            onServerError = {}
        )
        server.updatePairingCode("123456", System.currentTimeMillis() + 60_000L)
        server.start()

        try {
            assertTrue(readyLatch.await(5, TimeUnit.SECONDS))
            val url = "ws://127.0.0.1:${boundPortRef.get()}"

            // 1. Test wrong code rejection
            val badKeyPair = SignalCrypto.generateEphemeralKeyPair()
            val badClient = SignalingClient(
                onConnected = {},
                onMessage = { env ->
                    if (env.type == SignalTypes.SERVER_HELLO) {
                        val badProof = SignalCrypto.computeCodeProof("000000", env.nonce)
                        // handled outside
                    }
                },
                onClosed = {},
                onFailure = {}
            )
            var badClientRef: SignalingClient? = null
            badClientRef = SignalingClient(
                onConnected = {},
                onMessage = { env ->
                    when (env.type) {
                        SignalTypes.SERVER_HELLO -> {
                            badClientRef?.send(
                                SignalingEnvelope(
                                    type = SignalTypes.PAIR_REQUEST,
                                    requestId = "req-bad",
                                    codeProof = SignalCrypto.computeCodeProof("000000", env.nonce),
                                    viewerPubKey = SignalCrypto.encodePublicKey(badKeyPair.public)
                                )
                            )
                        }
                        SignalTypes.PAIR_REJECTED -> rejectedWrongCodeLatch.countDown()
                    }
                },
                onClosed = {},
                onFailure = {}
            )
            badClientRef.connect(url)
            assertTrue(rejectedWrongCodeLatch.await(5, TimeUnit.SECONDS))
            badClientRef.disconnect()
            badClient.disconnect()

            // 2. Test valid code + host approval gate
            val goodKeyPair = SignalCrypto.generateEphemeralKeyPair()
            var goodClientRef: SignalingClient? = null
            goodClientRef = SignalingClient(
                onConnected = {},
                onMessage = { env ->
                    when (env.type) {
                        SignalTypes.SERVER_HELLO -> {
                            goodClientRef?.send(
                                SignalingEnvelope(
                                    type = SignalTypes.PAIR_REQUEST,
                                    requestId = "req-good",
                                    viewerName = "Pixel Viewer",
                                    codeProof = SignalCrypto.computeCodeProof("123456", env.nonce),
                                    viewerPubKey = SignalCrypto.encodePublicKey(goodKeyPair.public)
                                )
                            )
                        }
                        SignalTypes.PAIR_APPROVED -> approvedClientLatch.countDown()
                    }
                },
                onClosed = {},
                onFailure = {}
            )
            goodClientRef.connect(url)
            assertTrue(approvalLatch.await(5, TimeUnit.SECONDS))
            assertFalse(approvedClientLatch.await(200, TimeUnit.MILLISECONDS))

            server.approveViewer(pendingReqId.get())
            assertTrue(approvedClientLatch.await(5, TimeUnit.SECONDS))
            goodClientRef.disconnect()
        } finally {
            server.stop(300)
        }
    }

    @Test
    fun `dashboard and history screens render and trigger actions`() {
        var hostClicked = false
        composeRule.setContent {
            EliteCameraTheme {
                DashboardScreen(
                    hostState = HostSessionState(status = HostStatus.IDLE),
                    viewerState = ViewerSessionState(),
                    recentHistory = listOf(
                        ConnectionHistoryEntity(
                            id = 1,
                            role = "Camera Host",
                            peerName = "Pixel 9",
                            transportMode = ConnectionMode.LOCAL_WIFI.label,
                            pairingCodeMasked = "48••10",
                            endpointSummary = "192.168.1.12",
                            statusOutcome = "Stopped by Host",
                            durationSeconds = 95,
                            avgBitrateKbps = 2100,
                            avgLatencyMs = 18
                        )
                    ),
                    onOpenHost = { hostClicked = true },
                    onOpenViewer = {},
                    onOpenHistory = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("ELITE CAMERA").assertIsDisplayed()
        composeRule.onNodeWithTag("launch_host_button").performClick()
        assertTrue(hostClicked)
    }

    @Test
    fun `history screen empty state renders cleanly`() {
        composeRule.setContent {
            EliteCameraTheme {
                HistoryScreen(
                    entries = emptyList(),
                    onDeleteEntry = {},
                    onClearAll = {}
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("No Connection Logs Yet").assertIsDisplayed()
    }

    @Test
    fun `mqtt codec encodes and decodes fragmented publish packets and normalizes legacy url`() {
        val pub1 = MqttCodec.encodePublish("elitecam/v2/abc/to_host/1", "{\"type\":\"join_room\"}", qos = 1, packetId = 7)
        val pub2 = MqttCodec.encodePublish("elitecam/v2/abc/to_viewer/1", "{\"type\":\"pair_approved\"}", qos = 1, packetId = 8)
        val combined = pub1 + pub2

        // Feed fragmented chunks across decodeStream
        val firstHalf = combined.copyOfRange(0, 12)
        val (p1, rem1) = MqttCodec.decodeStream(firstHalf)
        assertTrue(p1.isEmpty())

        val secondHalf = rem1 + combined.copyOfRange(12, combined.size)
        val (p2, rem2) = MqttCodec.decodeStream(secondHalf)
        assertEquals(2, p2.size)
        assertTrue(rem2.isEmpty())

        val parsed1 = MqttCodec.parsePublish(p2[0])!!
        assertEquals("elitecam/v2/abc/to_host/1", parsed1.topic)
        assertEquals("{\"type\":\"join_room\"}", parsed1.payload)
        assertEquals(7, parsed1.packetId)

        val parsed2 = MqttCodec.parsePublish(p2[1])!!
        assertEquals("{\"type\":\"pair_approved\"}", parsed2.payload)
        assertEquals(8, parsed2.packetId)

        // Legacy placeholder URL automatically heals to live public TLS MQTT broker
        assertEquals(
            MqttWebSocketSignalingClient.DEFAULT_PRIMARY_BROKER,
            SettingsRepository.normalizeRemoteSignalingUrl("wss://elite-camera-signal.example.com/ws")
        )
        assertEquals(
            MqttWebSocketSignalingClient.DEFAULT_PRIMARY_BROKER,
            SettingsRepository.normalizeRemoteSignalingUrl("wss://foo.example.org/ws")
        )
        assertEquals(
            MqttWebSocketSignalingClient.DEFAULT_PRIMARY_BROKER,
            SettingsRepository.normalizeRemoteSignalingUrl("not-a-url")
        )
        assertTrue(MqttWebSocketSignalingClient.isMqttRelayUrl("wss://broker.emqx.io:8084/mqtt/"))
        val chain = MqttWebSocketSignalingClient.resolveBrokerChain("wss://elite-camera-signal.example.com/ws")
        assertEquals(
            listOf(
                MqttWebSocketSignalingClient.DEFAULT_PRIMARY_BROKER,
                MqttWebSocketSignalingClient.DEFAULT_FALLBACK_BROKER
            ),
            chain
        )
        // Topic hash hides raw 6-digit pairing code
        val topic = MqttWebSocketSignalingClient.roomTopicPrefix("123456")
        assertTrue(topic.startsWith("elitecam/v2/"))
        assertFalse(topic.contains("123456"))
    }

    @Test
    fun `quality presets keep anti-pixelation minimum bitrates and remote command payloads round-trip`() {
        for (preset in VideoQualityPreset.entries) {
            assertTrue(preset.minBitrateKbps >= 500)
            assertTrue(preset.startBitrateKbps >= preset.minBitrateKbps)
            assertTrue(preset.maxBitrateKbps >= preset.startBitrateKbps)
        }
        assertTrue(VideoQualityPreset.FHD_1080P_30.minBitrateKbps >= 2000)

        val switchCmd = DecryptedRtcPayload(
            kind = "cmd",
            command = "switch_camera",
            arg = "FRONT"
        )
        val decodedCmd = signalingJson.decodeFromString(
            DecryptedRtcPayload.serializer(),
            signalingJson.encodeToString(DecryptedRtcPayload.serializer(), switchCmd)
        )
        assertEquals("cmd", decodedCmd.kind)
        assertEquals("switch_camera", decodedCmd.command)
        assertEquals("FRONT", decodedCmd.arg)

        val photoChunk = DecryptedRtcPayload(
            kind = "photo_chunk",
            arg = "photo.jpg",
            chunkId = "chunk-1",
            chunkIndex = 0,
            chunkTotal = 2,
            data = "base64payload"
        )
        val decodedChunk = signalingJson.decodeFromString(
            DecryptedRtcPayload.serializer(),
            signalingJson.encodeToString(DecryptedRtcPayload.serializer(), photoChunk)
        )
        assertEquals("photo_chunk", decodedChunk.kind)
        assertEquals(2, decodedChunk.chunkTotal)
        assertEquals("base64payload", decodedChunk.data)
    }

    @Test
    fun `local websocket signaling server auto-approves trusted viewer device ids`() {
        val readyLatch = CountDownLatch(1)
        val autoApprovedLatch = CountDownLatch(1)
        val clientApprovedLatch = CountDownLatch(1)
        val boundPortRef = AtomicReference<Int>()

        val server = LocalWebSocketSignalingServer(
            port = 0,
            hostName = "TrustedHost",
            requireApproval = true,
            isTrustedViewer = { deviceId -> deviceId == "trusted-device-xyz" },
            onServerReady = { port ->
                boundPortRef.set(port)
                readyLatch.countDown()
            },
            onPendingViewerRequest = { _, _ -> },
            onAutoApprovedViewer = { req, _ ->
                if (req.viewerDeviceId == "trusted-device-xyz") {
                    autoApprovedLatch.countDown()
                }
            },
            onEncryptedSignalReceived = { _, _, _ -> },
            onViewerDisconnected = {},
            onServerError = {}
        )
        server.updatePairingCode("654321", 0L)
        server.start()

        try {
            assertTrue(readyLatch.await(5, TimeUnit.SECONDS))
            val url = "ws://127.0.0.1:${boundPortRef.get()}"
            val keyPair = SignalCrypto.generateEphemeralKeyPair()
            var clientRef: SignalingClient? = null
            clientRef = SignalingClient(
                onConnected = {},
                onMessage = { env ->
                    when (env.type) {
                        SignalTypes.SERVER_HELLO -> {
                            clientRef?.send(
                                SignalingEnvelope(
                                    type = SignalTypes.PAIR_REQUEST,
                                    requestId = "req-trusted",
                                    viewerDeviceId = "trusted-device-xyz",
                                    viewerName = "Trusted Phone",
                                    codeProof = SignalCrypto.computeCodeProof("654321", env.nonce),
                                    viewerPubKey = SignalCrypto.encodePublicKey(keyPair.public)
                                )
                            )
                        }
                        SignalTypes.PAIR_APPROVED -> clientApprovedLatch.countDown()
                    }
                },
                onClosed = {},
                onFailure = {}
            )
            clientRef.connect(url)
            assertTrue(autoApprovedLatch.await(5, TimeUnit.SECONDS))
            assertTrue(clientApprovedLatch.await(5, TimeUnit.SECONDS))
            clientRef.disconnect()
        } finally {
            server.stop(300)
        }
    }

    @Test
    fun `trusted viewer device record encodes and decodes name model permissions and legacy format`() {
        val original = com.example.data.model.TrustedViewerDevice(
            deviceId = "dev-123",
            viewerName = "Azam | Phone",
            deviceModel = "Xiaomi 2312BPC51H",
            approvedAtMs = 1767000000000L,
            canSwitchCamera = false,
            canChangeQuality = true,
            canAccessSharedFolder = false
        )
        val encoded = SettingsRepository.encodeTrustedRecord(original)
        val decoded = SettingsRepository.decodeTrustedRecord(encoded)
        assertEquals("dev-123", decoded?.deviceId)
        assertEquals("Azam   Phone", decoded?.viewerName)
        assertEquals("Xiaomi 2312BPC51H", decoded?.deviceModel)
        assertEquals(1767000000000L, decoded?.approvedAtMs)
        assertEquals(false, decoded?.canSwitchCamera)
        assertEquals(true, decoded?.canChangeQuality)
        assertEquals(false, decoded?.canAccessSharedFolder)

        val legacyDecoded = SettingsRepository.decodeTrustedRecord("old-id|Old Phone|Pixel 8|1700000000000")
        assertEquals("old-id", legacyDecoded?.deviceId)
        assertEquals(true, legacyDecoded?.canSwitchCamera)
        assertEquals(true, legacyDecoded?.canChangeQuality)
        assertEquals(true, legacyDecoded?.canAccessSharedFolder)
    }
}
