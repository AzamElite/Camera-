# Elite Camera (`lit_camera.apk`) — Mobile APK & Setup Guide

> **Direct Mobile APK Folder:** **`apk/lit_camera.apk`** (automatically compiled & saved inside the **`apk/`** folder on GitHub after every push).

## How to Download `lit_camera.apk` on Your Mobile Phone
1. **Option 1 (1-Tap Direct Download Link at Bottom):** Scroll to the **Direct Mobile Download (`lit_camera.apk`)** section at the bottom of this page and tap **`Download lit_camera.apk Directly`**. Your phone downloads the `.apk` file immediately (no ZIP extraction needed).
2. **Option 2 (Inside `apk/` Folder on GitHub):** Open the **`apk/`** folder at the top of this repo -> tap **`lit_camera.apk`** -> tap **View raw** / **Download**.
3. **Option 3 (GitHub Releases):** Open **Releases -> Latest** and tap **`lit_camera.apk`** (or **`lit_camera-release-unsigned.aab`** for Google Play Console).

---

## Options to Change APK Filename / Build Variant on GitHub
1. Open **Actions -> Build Elite Camera APK & AAB -> Run workflow**.
2. Customize any option before building:
   - **`apk_name`**: Output APK filename (default: `lit_camera.apk`).
   - **`aab_name`**: Output AAB base filename (default: `lit_camera`).
   - **`build_variant`**: `debug_and_release_aab`, `debug_only`, or `release_only`.
   - **`publish_to_release`**: Update **Releases -> Latest** (`true` / `false`).

---

## Architecture Overview
- **Mode 1 (Camera Host):** CameraX (`Preview` + `ImageAnalysis`) inside a foreground `LifecycleService` (`foregroundServiceType="camera|microphone"`), feeding YUV_420_888 frames to WebRTC (`io.getstream:stream-webrtc-android`).
- **Mode 2 (Remote Viewer):** WebSocket signaling with ephemeral ECDH P-256 + AES-256-GCM handshake bound to the 6-digit pairing code, explicit Host approval, and DTLS-SRTP encrypted WebRTC video via `SurfaceViewRenderer`.
- **Dual Transport:** Local Wi-Fi embedded signaling + Android `NsdManager` (`_elitecam._tcp.`) mDNS discovery, or remote `wss://` TLS relay (`signaling-server/`). No private server data, `.env`, or keystores are stored in this repository.

---

## Direct Mobile Download (`lit_camera.apk`)
<!-- DIRECT_APK_LINK_START -->
- **1-Tap Direct Mobile APK Download (No ZIP):** [Download `lit_camera.apk` Directly](https://github.com/AzamElite/Camera-/releases/latest/download/lit_camera.apk)
- **Direct File Inside `apk/` Folder:** [`apk/lit_camera.apk` (Tap to download raw APK)](https://github.com/AzamElite/Camera-/raw/refs/heads/main/apk/lit_camera.apk)
- **Play Console `.aab` & All Releases:** [Open GitHub Releases](https://github.com/AzamElite/Camera-/releases/latest)
<!-- DIRECT_APK_LINK_END -->
