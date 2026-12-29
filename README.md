# Elite Remote Camera — Setup & Deployment Guide

## 1. Architecture Overview
- **Mode 1 (Camera Host):** Uses Android CameraX (`Preview` + `ImageAnalysis`) inside a foreground `LifecycleService` (`foregroundServiceType="camera|microphone"`), feeding YUV_420_888 frames to WebRTC (`io.getstream:stream-webrtc-android`).
- **Mode 2 (Remote Viewer):** Connects via WebSocket signaling, performs ephemeral ECDH P-256 + AES-256-GCM handshake bound to the temporary 6-digit pairing code, awaits explicit Host approval, and renders live DTLS-SRTP encrypted WebRTC video via `SurfaceViewRenderer`.
- **Dual Transport:**
  - **Local Wi-Fi:** Embedded `LocalWebSocketSignalingServer` + Android `NsdManager` (`_elitecam._tcp.`) mDNS auto-discovery.
  - **Remote Internet:** Connects over `wss://` TLS to the standalone Node.js signaling server (`signaling-server/`).

## 2. Running the Secure Remote Signaling Server
```bash
cd signaling-server
npm install
# For local development:
PORT=8443 npm start
# For production TLS (WSS) with Let's Encrypt / custom certificates:
TLS_CERT_PATH=/etc/letsencrypt/live/your-domain/fullchain.pem \
TLS_KEY_PATH=/etc/letsencrypt/live/your-domain/privkey.pem \
PORT=8443 npm start
```
Then open **Settings** in the Elite Camera Android app and set **Remote Secure Signaling URL** to `wss://your-domain:8443/ws` (or put it behind Nginx/Caddy/Cloud Run TLS termination at `wss://your-domain/ws`).

## 3. Building Debug & Release Android APKs
```bash
# Debug APK:
./gradlew :app:assembleDebug
# Output: app/build/outputs/apk/debug/app-debug.apk

# Release APK:
./gradlew :app:assembleRelease
# Output: app/build/outputs/apk/release/app-release.apk
```
Install on Android 11+ (API 30+) devices using:
```bash
adb install app/build/outputs/apk/debug/app-debug.apk
```
