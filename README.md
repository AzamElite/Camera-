# Elite Camera (`lit_camera.apk`) — Mobile APK Download & Setup Guide

## 1. Download APK on Mobile (`lit_camera.apk`) & Play Store AAB
Every time code is pushed to GitHub, GitHub Actions automatically builds and publishes **`lit_camera.apk`** (for direct Android phone testing) and **`.aab`** (for Google Play Console).

### Option A: Direct 1-Tap Mobile Download (Recommended — No ZIP!)
1. On this GitHub repository page, open **Releases** (on mobile, scroll down below the file list or tap **Releases -> Latest**).
2. Under **Assets**, tap **`lit_camera.apk`** to download it directly to your phone and tap **Install**.
3. For Google Play Console, download **`lit_camera-release-unsigned.aab`** (or signed **`lit_camera-release.aab`** if your signing secrets are configured).

### Option B: Download Directly Inside the `app/` Folder on GitHub (`apk-files` branch)
1. Tap the branch selector dropdown (**`main`**) at the top of this repository and switch to **`apk-files`**.
2. Open **`app/lit_camera.apk`**.
3. Tap **View raw** / the **Download** icon to save `lit_camera.apk` directly on mobile.

### Option C: Download via GitHub Actions Artifacts (ZIP)
1. Open the **Actions** tab -> click the latest green **Build Elite Camera APK & AAB** run.
2. Scroll down to **Artifacts** and download **`lit-camera-apk`** or **`lit-camera-aab`**.

---

## 2. Options to Change File Name, Build Variant & App Files
### Change Output APK / AAB File Name on GitHub
1. Open **Actions** -> **Build Elite Camera APK & AAB** -> tap **Run workflow**.
2. Customize the options before running:
   - **`apk_name`**: Change output APK name (default: `lit_camera.apk`).
   - **`aab_name`**: Change output AAB base name (default: `lit_camera`).
   - **`build_variant`**: Choose `debug_and_release_aab`, `debug_only`, or `release_only`.
   - **`publish_to_release`**: Toggle whether to update **Releases -> Latest**.

### Change App Code, Name, ID & In-App Options
- **App Launcher Name:** `app/src/main/res/values/strings.xml` (`app_name`) and `settings.gradle.kts` (`rootProject.name`).
- **Package / Version:** `app/build.gradle.kts` (`applicationId`, `versionCode`, `versionName`).
- **In-App Settings Tab:** Change Device Name, Local Wi-Fi Port, Remote WSS URL, STUN/TURN servers, Video Quality (`360p`–`1080p`), Host Approval toggle, Audio default, and Pairing Code Expiry (`No Limit` or timed).

---

## 3. Architecture Overview
- **Mode 1 (Camera Host):** CameraX (`Preview` + `ImageAnalysis`) inside a foreground `LifecycleService` (`foregroundServiceType="camera|microphone"`), feeding YUV_420_888 frames to WebRTC (`io.getstream:stream-webrtc-android`).
- **Mode 2 (Remote Viewer):** Connects via WebSocket signaling, performs ephemeral ECDH P-256 + AES-256-GCM handshake bound to the 6-digit pairing code, awaits explicit Host approval, and renders live DTLS-SRTP encrypted WebRTC video via `SurfaceViewRenderer`.
- **Dual Transport:**
  - **Local Wi-Fi:** Embedded `LocalWebSocketSignalingServer` + Android `NsdManager` (`_elitecam._tcp.`) mDNS auto-discovery.
  - **Remote Internet:** Connects over `wss://` TLS to the stateless Node.js signaling relay (`signaling-server/`). Note: no private credentials, user data, or keystores are stored in this repository.

## 4. Building Locally (Android Studio / Gradle)
```bash
# Debug APK:
./gradlew :app:assembleDebug
# Output: app/build/outputs/apk/debug/app-debug.apk

# Release AAB:
./gradlew :app:bundleRelease
# Output: app/build/outputs/bundle/release/app-release.aab
```
