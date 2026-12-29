# Elite Camera (`lit_camera.apk`) — Mobile APK & Setup Guide

> **Direct Mobile APK inside `app/` folder:** `app/lit_camera.apk` (automatically compiled & saved inside the `app/` folder on GitHub after every push).

## How to Download `lit_camera.apk` on Your Mobile Phone
1. **Option 1 (Fastest — 1-Tap Direct Download Link at Bottom):** Scroll to the **Direct Mobile Download** section at the bottom of this page and tap **`Direct Download lit_camera.apk`**. Your phone will download the `.apk` file directly (no ZIP extraction needed).
2. **Option 2 (From the `app/` Folder on GitHub):** Open the **`app/`** folder above -> tap **`lit_camera.apk`** -> tap **View raw** / **Download** to save it directly on your phone.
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
- Once the GitHub Actions workflow finishes building, this section automatically updates with your **1-tap direct `lit_camera.apk` download link** and saves the compiled **`app/lit_camera.apk`** file right inside the `app/` folder.
- You can also open **Releases -> Latest** on this repository to download `lit_camera.apk` directly on mobile.
<!-- DIRECT_APK_LINK_END -->
