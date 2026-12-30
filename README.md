# Elite Camera (`lit_camera.apk`) — Mobile APK & Setup Guide

> **Direct Mobile APK & Compressed ZIP Folder:** **`apk/lit_camera.apk`** & **`apk/lit_camera.zip`** (automatically compiled & saved inside the **`apk/`** folder on GitHub after every push).

## How to Download `lit_camera.apk` on Your Mobile Phone
1. **Option 1 (1-Tap Direct Link at Bottom):** Scroll to **Direct Mobile Download (`lit_camera.apk`)** at the bottom of this page and tap **`Download lit_camera.apk Directly`** (or compressed **`lit_camera.zip`**).
2. **Option 2 (Inside `apk/` Folder on GitHub):** Open the **`apk/`** folder above -> tap **`lit_camera.apk`** (or **`lit_camera.zip`**) -> tap **View raw** / **Download**.
3. **Option 3 (GitHub Releases & Actions):** Open **Releases -> Latest** or **Actions -> Artifacts** (`lit-camera-apk` / `lit-camera-aab`).

---

## Options to Change APK Filename / Build Variant / Signing on GitHub
1. Open **Actions -> Build Elite Camera APK & AAB -> Run workflow** to change:
   - **`apk_name`**: Output APK filename (default: `lit_camera.apk`).
   - **`aab_name`**: Output AAB base filename (default: `lit_camera`).
   - **`build_variant`**: `debug_and_release_aab`, `debug_only`, or `release_only`.
   - **`publish_to_release`**: Update **Releases -> Latest** (`true` / `false`).
2. **Release / Play Store Signing (Optional):** In GitHub **Settings -> Secrets and variables -> Actions**, add `KEYSTORE_BASE64`, `STORE_PASSWORD`, and `KEY_PASSWORD` to generate signed release `.apk` and `.aab` files automatically (without secrets, `apk/lit_camera.apk` is pre-signed with the debug key for instant mobile installation).
3. **Workflow Write Permission:** Make sure GitHub **Settings -> Actions -> General -> Workflow permissions** is set to **Read and write permissions** so GitHub Actions can save `apk/lit_camera.apk` and `apk/lit_camera.zip` into the `apk/` folder.

---

## Architecture Overview
- **Mode 1 (Camera Host):** CameraX (`Preview` + `ImageAnalysis`) inside a foreground `LifecycleService` (`foregroundServiceType="camera|microphone"`), feeding YUV_420_888 frames to WebRTC (`io.getstream:stream-webrtc-android`).
- **Mode 2 (Remote Viewer):** WebSocket signaling with ephemeral ECDH P-256 + AES-256-GCM handshake bound to the 6-digit pairing code, explicit Host approval, and DTLS-SRTP encrypted WebRTC video via `SurfaceViewRenderer`.
- **Dual Transport:** Local Wi-Fi embedded signaling + Android `NsdManager` (`_elitecam._tcp.`) mDNS discovery, or remote `wss://` TLS relay (`signaling-server/`). No private server data, `.env`, or keystores are stored in this repository.

---

## Direct Mobile Download (`lit_camera.apk`)
<!-- DIRECT_APK_LINK_START -->
- **1-Tap Direct Mobile APK Download (No ZIP):** [Download `lit_camera.apk` Directly](https://github.com/AzamElite/Camera-/releases/latest/download/lit_camera.apk)
- **Compressed ZIP Download (Smaller Size):** [Download `lit_camera.zip`](https://github.com/AzamElite/Camera-/raw/refs/heads/main/apk/lit_camera.zip)
- **Direct APK Inside `apk/` Folder:** [`apk/lit_camera.apk` (Tap to download raw APK)](https://github.com/AzamElite/Camera-/raw/refs/heads/main/apk/lit_camera.apk)
- **Play Console `.aab` & All Releases:** [Open GitHub Releases](https://github.com/AzamElite/Camera-/releases/latest)
<!-- DIRECT_APK_LINK_END -->
