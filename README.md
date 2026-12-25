**EN** | [DE](README.de.md) | [PL](README.pl.md)

# AddCam 2 Suite (Android + LG webOS TV + Windows Host)

An **offline-first, multi-camera monitoring and studio ecosystem** built in **Federal Standard Blue** with live **EN / DE / PL** language switching across every client. Connect up to **9 Android phones** as cameras, monitor them on a **phone host**, a **Windows PC (`AddCam.exe`)**, or an **LG webOS Smart TV (`AddCamLGTV`)** — **no internet connection, no cloud account, and no subscription required**.

> **Downloads:** Grab ready-to-run binaries from the [**Latest GitHub Release**](https://github.com/ostrowto/addcam2-suite/releases/latest):
> - **`addcam2-debug.apk`** — Android app (`v2.3`, Host / Camera / Monitor)
> - **`com.antigravity.addcamlgtv_1.1.0_all.ipk`** — LG webOS TV app (`v1.1.0`)
> - **`AddCam.exe`** — Standalone Windows 10/11 desktop host (no Python needed)

---

## How Offline Mode Works (No Internet Required)

Everything runs directly on your **local Wi-Fi router**, a **phone hotspot**, or a **USB cable (ADB)**. You choose who acts as the host:

```mermaid
flowchart LR
    C1["Android Camera 1..9<br/>(AddCam 2: CAMERA)"] -->|"LAN / Hotspot / Mesh<br/>TCP 59200-59204"| HUB["Option A: Phone HOST<br/>(AddCam 2 Studio)<br/>HTTP 8888 / 8080"]
    HUB -->|"MJPEG / JPEG / WAV<br/>(Offline LAN)"| TV["LG webOS TV<br/>(AddCamLGTV .ipk)"]
    HUB -->|"Web Studio UI<br/>(EN / DE / PL)"| BR["Any Smart TV / Browser"]
    C1 -->|"USB (ADB) or Local Wi-Fi<br/>TCP 59200-59203"| WIN["Option B: Windows Host<br/>(AddCam.exe)"]
    WIN -->|"MP4 + AAC"| DISK["~/Videos/AddCam"]
    C1 -.->|"Optional Option C:<br/>WebSocket Relay (LTE/5G)"| RELAY["Internet Relay<br/>(Remote Cameras)"]
```

| Mode | Host Device | Internet Required? | Ports Used | Best For |
| :--- | :--- | :---: | :--- | :--- |
| **Option A — Phone Host** | Android phone in `HOST` mode | **No (100% offline)** | `8888` / `8080` (TV Web & MJPEG), `59204` (Mesh) | Home LAN, Smart TV monitoring, garage, baby/pet monitor |
| **Option B — Windows Host** | Windows 10/11 PC running `AddCam.exe` | **No (100% offline)** | `59200` (Video), `59201` (Audio), `59202` (UDP Beacon), `59203` (Control) | Desk command center, USB + Wi-Fi multi-cam recording |
| **Option C — Cellular Relay** | Optional WebSocket relay server | Yes (optional) | User-configured `wss://` endpoint | Distant cameras on separate SIM cards over LTE/5G |

---

## Components & Features

### 1. Android App — `android-addcam2/` (`AddCam 2 v2.3`)
- **Three roles in one APK:** `HOST (Studio 3×33%)`, `CAMERA` (transmitter), and `MONITOR` (single viewer).
- **Mesh Relay Engine (Slots 1–9):** chain phones over Wi-Fi Direct / P2P when out of direct router range.
- **Built-in Smart TV Server (`TvStudioWebServer`):** serves live MJPEG/JPEG + WAV audio on ports `8888` and `8080`, PIN gate, layout switcher (`2x2`, `3x3`, `3 Col`, `Panorama`), and live **`EN / DE / PL`** controls.
- **Loop Recorder & Motion Detection:** 2-minute MP4+AAC segments (Internal or MicroSD), optional motion-only recording, timestamp burn-in, and built-in playback/share gallery.
- **BLE Auto-Pairing & Security:** 6-digit cluster PIN, optional AES-128-GCM frame encryption, auto-start on boot, and foreground service support for Android 12–17.
- **Federal Standard Blue UI** with an instant **`EN | DE | PL`** switcher pill on the home screen and inside Cluster Settings.

### 2. LG webOS TV App — `lg-webos-tv/` (`AddCamLGTV v1.1.0`)
- **Zero hardcoded IPs:** automatically detects your TV's subnet via `luna://com.webos.service.connectionmanager/getStatus`, remembers the last host in `localStorage`, and provides a Magic Remote-friendly **manual Host IP** input.
- **OLED-safe keep-alive:** prevents LG OLED screensaver from cutting off your live feed.
- **Magic Remote shortcuts:**
  - `BLUE / OK / Enter / Play` — Cycle layout (3 Columns, Panorama, Fullscreen)
  - `GREEN` — Rotate active camera 90°
  - `YELLOW` — Mute / unmute audio
  - `1–3` — Switch audio channel
  - `RED` — Rescan local network
- **Federal Standard Blue** radar discovery screen and auto-hiding HUD with live **`EN | DE | PL`** switching.

### 3. Windows Desktop Host — `windows-host/` (`AddCam Studio` / `AddCam.exe`)
- **Single standalone executable (`AddCam.exe`):** connects multiple Android phones simultaneously over **USB (ADB auto-forward)** and **local Wi-Fi / hotspot** with UDP beacon discovery and subnet scanning.
- **Live telemetry & remote control:** battery percentage, charging state, screen-off status, FPS, switch front/back camera, toggle torch, rotate 90°, dim phone screen.
- **MP4 + AAC recording:** records video and audio locally to `%USERPROFILE%\Videos\AddCam` using bundled FFmpeg.
- **Federal Standard Blue** interface with clickable **`EN | DE | PL`** language switcher saved in `~/.addcam_studio.json`.

---

## Screenshots

### Android — `AddCam 2` (`1084×2412`, Nothing Phone 2a)

| Home (EN) | Home (DE) | Home (PL) |
| :---: | :---: | :---: |
| ![AddCam 2 Home EN](docs/android_home_en.png) | ![AddCam 2 Home DE](docs/android_home_de.png) | ![AddCam 2 Home PL](docs/android_home_pl.png) |

| Cluster Settings (EN) | HOST Studio Live (EN) |
| :---: | :---: |
| ![AddCam 2 Settings EN](docs/android_settings_en.png) | ![AddCam 2 Host Studio EN](docs/android_host_studio_en.png) |

### LG webOS TV — `AddCamLGTV` (`1920×1080`, OLED55C12LA)

| TV Radar (EN) | TV Radar (DE) | TV Radar (PL) |
| :---: | :---: | :---: |
| ![LG TV Radar EN](docs/lgtv_radar_en.png) | ![LG TV Radar DE](docs/lgtv_radar_de.png) | ![LG TV Radar PL](docs/lgtv_radar_pl.png) |

### Windows Host — `AddCam Studio` (`1280×800`)

| Windows Host (EN) | Windows Host (DE) | Windows Host (PL) |
| :---: | :---: | :---: |
| ![Windows Studio EN](docs/windows_studio_en.png) | ![Windows Studio DE](docs/windows_studio_de.png) | ![Windows Studio PL](docs/windows_studio_pl.png) |

---

## Installation Guide

### Android (`AddCam 2`)
1. Download `addcam2-debug.apk` from the [Latest Release](https://github.com/ostrowto/addcam2-suite/releases/latest) onto each Android phone.
2. Enable **Install from unknown sources** and install the APK.
3. Grant **Camera**, **Microphone**, **Notifications**, and **Nearby Devices / Location** permissions (used for local Wi-Fi / BLE discovery).
4. Start one phone in **`HOST`** mode (Option A: Local Wi-Fi, or Option B: HUB Hotspot) and the other phones in **`CAMERA`** mode.

### LG webOS TV (`AddCamLGTV`)
1. Install the official **Developer Mode** app from the LG Content Store on your TV and enable **Dev Mode Status** + **Key Server**.
2. Download `com.antigravity.addcamlgtv_1.1.0_all.ipk` from the [Latest Release](https://github.com/ostrowto/addcam2-suite/releases/latest).
3. Install it using **webOS Dev Manager** (GUI) or the webOS CLI (`ares-setup-device` then `ares-install -d <tv-name> com.antigravity.addcamlgtv_1.1.0_all.ipk`).
4. Launch **AddCamLGTV** on the TV while your Android phone is running in `HOST` mode on the same local Wi-Fi.

> For TVs without Developer Mode (Samsung Tizen, Android TV, or any browser), simply open `http://<host-ip>:8888` in the TV's browser.

### Windows Host (`AddCam.exe`)
1. Download **`AddCam.exe`** from the [Latest Release](https://github.com/ostrowto/addcam2-suite/releases/latest) and run it (no Python installation required).
2. Connect phones either via **USB cable** (with USB Debugging enabled — `adb.exe` is detected automatically from your PATH or Android SDK) or over the **same local Wi-Fi / hotspot**.
3. Click **`WI-FI / HOTSPOT (LAN)`** to scan or press **`I`** to enter a phone's IP address manually.
4. Recorded MP4 videos are saved in `%USERPROFILE%\Videos\AddCam`.

---

## Building from Source

```bash
# 1. Android APK
cd android-addcam2
./gradlew :addcam2:assembleDebug

# 2. LG webOS IPK (pure Python, no CLI needed)
cd ../lg-webos-tv
python build_ipk.py

# 3. Windows Host EXE
cd ../windows-host
pip install -r requirements.txt
python -m PyInstaller AddCam.spec --clean --noconfirm
```

---

## Tested Hardware

All components in this release were built, installed, and verified directly on the following devices:

| Platform | Device / Model | OS / Firmware | Verification |
| :--- | :--- | :--- | :--- |
| **Android** | Nothing Phone (2a) (`A142`) | Android 17 (API 37) | APK install, EN/DE/PL switching, Settings, HOST Studio, screenshots |
| **Android** | Samsung Galaxy S20 FE 5G (`SM-G781B`) | Android 13 (API 33) | APK install & runtime launch verified |
| **Android** | Samsung Galaxy A21s (`SM-A217F`) | Android 12 (API 31) | APK install & runtime launch verified |
| **LG webOS TV** | LG OLED C1 55" (`OLED55C12LA`) | webOS `6.5.3` (`6.5.3-47`), FW `03.53.45` (3 GB RAM / 8 GB) | IPK install, launch, live CDP EN/DE/PL screenshots |
| **Windows PC** | Windows 11 (64-bit) | Python `3.13.17`, PyInstaller `6.13.0` | Standalone `AddCam.exe` build & EN/DE/PL render verification |

---

## Privacy & Security

- Zero hardcoded private IP addresses, device serials, MAC addresses, or SSH keys in source code, binaries, or screenshots.
- Local network operation keeps all video and audio strictly inside your LAN or hotspot.
- Optional **6-digit PIN** protection for the TV web dashboard and control channel, plus optional **AES-128-GCM** frame encryption.

## License

MIT License — see [LICENSE](LICENSE).
