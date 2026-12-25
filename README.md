**EN** | [DE](README.de.md) | [PL](README.pl.md)

# AddCam 2 Suite (Android + LG webOS TV + Windows Host + Offline Web Host)

An **offline-first, multi-camera monitoring and studio ecosystem** built in **Federal Standard Blue** with live **EN / DE / PL** language switching across every client. Connect up to **9 Android phones** as cameras, monitor them on a **phone host**, a **Windows PC (`AddCam.exe`)**, a **local offline Web Host (`AddCam.exe --web`, `AddCamWeb.exe`, or Linux `systemd`)**, or an **LG webOS Smart TV (`AddCamLGTV`)** — **no internet connection, no cloud account, and no subscription required**.

> **Downloads:** Grab ready-to-run binaries from the [**Latest GitHub Release (`v2.4.1`)**](https://github.com/ostrowto/addcam2-suite/releases/latest):
> - **`addcam2-debug.apk`** — Android app (`v2.4`, Host / Camera / Monitor)
> - **`com.antigravity.addcamlgtv_1.1.0_all.ipk`** — LG webOS TV app (`v1.1.0`)
> - **`AddCam.exe`** — Windows 10/11 desktop host **with integrated `--web` mode and `WEB :8888` toggle**
> - **`AddCamWeb.exe`** — Standalone offline Flask Web Host (no desktop window, no Python needed)

---

## How Offline Mode Works (No Internet Required)

Everything runs directly on your **local Wi-Fi router**, a **phone hotspot**, or a **USB cable (ADB)**. You choose who acts as the host:

```mermaid
flowchart LR
    C1["Android Camera 1..9<br/>(AddCam 2: CAMERA)"] -->|"LAN / Hotspot / Mesh<br/>TCP 59200-59204"| HUB["Option A: Phone HOST<br/>(AddCam 2 Studio)<br/>HTTP 8888 / 8080"]
    C1 -->|"USB (ADB) or Local Wi-Fi<br/>TCP 59200-59203"| WIN["Option B1: Windows Desktop Host<br/>(AddCam.exe + WEB :8888)"]
    C1 -->|"USB (ADB) or Local Wi-Fi<br/>TCP 59200-59203"| WEB["Option B2: Local Web Host<br/>(AddCam.exe --web / AddCamWeb.exe<br/>/ Linux addcam-web.service)<br/>HTTP :8888"]
    HUB -->|"MJPEG / JPEG / WAV<br/>(Offline LAN)"| TV["LG webOS TV<br/>(AddCamLGTV .ipk)"]
    WEB -->|"MJPEG / JPEG / WAV<br/>(CORS *)"| TV
    HUB -->|"Web Studio UI<br/>(EN / DE / PL)"| BR["Any Browser / Smart TV / Tablet"]
    WEB -->|"Web Dashboard + MP4 Player<br/>(EN / DE / PL + optional PIN)"| BR
    WIN -->|"MP4 + AAC"| DISK["~/Videos/AddCam"]
    WEB -->|"MP4 + AAC"| DISK
    C1 -.->|"Optional Option C:<br/>WebSocket Relay (LTE/5G)"| RELAY["Internet Relay<br/>(Remote Cameras)"]
```

| Mode | Host Device | Internet Required? | Ports Used | Best For |
| :--- | :--- | :---: | :--- | :--- |
| **Option A — Phone Host** | Android phone in `HOST` mode | **No (100% offline)** | `8888` / `8080` (TV Web & MJPEG), `59204` (Mesh) | Home LAN, Smart TV monitoring, garage, baby/pet monitor |
| **Option B1 — Desktop Host** | Windows 10/11 PC running `AddCam.exe` | **No (100% offline)** | `59200`–`59203` (+ optional `8888` via `WEB :8888`) | Desk command center, USB + Wi-Fi multi-cam recording |
| **Option B2 — Local Web Host** | Windows (`AddCam.exe --web` / `AddCamWeb.exe`) or Linux / Orange Pi / Raspberry Pi (`systemd`) | **No (100% offline)** | `8888` (Flask Web UI, MJPEG, WAV, MP4 player, API) + `59200`–`59203` | Headless server, viewing from any phone/tablet/TV browser, MP4 archive |
| **Option C — Cellular Relay** | Optional WebSocket relay server | Yes (optional) | User-configured `wss://` endpoint | Distant cameras on separate SIM cards over LTE/5G |

---

## Components & Features

### 1. Android App — `android-addcam2/` (`AddCam 2 v2.4`)
- **Three roles in one APK:** `HOST (Studio 3×33%)`, `CAMERA` (transmitter), and `MONITOR` (single viewer).
- **Mesh Relay Engine (Slots 1–9):** chain phones over Wi-Fi Direct / P2P when out of direct router range.
- **Built-in Smart TV Server (`TvStudioWebServer`):** serves live MJPEG/JPEG + WAV audio on ports `8888` and `8080`, PIN gate, layout switcher (`2x2`, `3x3`, `3 Col`, `Panorama`), and live **`EN / DE / PL`** controls.
- **Loop Recorder & Motion Detection:** 2-minute MP4+AAC segments (Internal or MicroSD), optional motion-only recording, timestamp burn-in, and built-in playback/share gallery.
- **BLE Auto-Pairing & Security:** 6-digit cluster PIN, optional AES-128-GCM frame encryption, auto-start on boot, and foreground service support for Android 12–17.
- **Federal Standard Blue UI** with an instant **`EN | DE | PL`** switcher pill on the home screen and inside Cluster Settings.

### 2. LG webOS TV App — `lg-webos-tv/` (`AddCamLGTV v1.1.0`)
- **Works with BOTH the Android Phone Host AND the PC/Linux Web Host** (`/stream`, `/frame.jpg`, `/audio.wav`, `/set_layout`, `/rotate`, `/api/status`, CORS `*`).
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
- **Integrated Web Host (`WEB :8888` button & `--web` CLI flag):** click **`WEB :8888`** in the bottom bar to start the embedded Flask dashboard sharing your live camera pool, or launch headless with `AddCam.exe --web`.
- **Live telemetry & remote control:** battery percentage, charging state, screen-off status, FPS, switch front/back camera, toggle torch, rotate 90°, dim phone screen.
- **MP4 + AAC recording:** records video and audio locally to `%USERPROFILE%\Videos\AddCam` using bundled FFmpeg.
- **Federal Standard Blue** interface with clickable **`EN | DE | PL`** language switcher saved in `~/.addcam_studio.json`.

### 4. Offline Local Web Host — `web-host/` (`AddCamWeb.exe` / `web_server.py` / `addcam-web.service`)
- **Two ways to run:** either embedded inside **`AddCam.exe --web`** / **`WEB :8888`** button, or completely standalone as **`AddCamWeb.exe`** (Windows) or **`python3 web_server.py`** (Linux / Orange Pi / Raspberry Pi).
- **100% offline Flask dashboard (`http://localhost:8888` / `http://<host-ip>:8888`):** live MJPEG stream, layout switcher (`2x2`, `3x3`, `3 Columns`, `Panorama`, `Single`), camera telemetry & controls (`REC`, `CAM`, `TORCH`, `ROT`, `SCR`, `DROP`), LAN/USB scanner, and manual IP connect.
- **Host-side MP4 + AAC recording & browser gallery:** start/stop recording per camera directly from the web UI, save MP4+AAC to disk, and **play, download, or delete** recordings inside the built-in HTML5 modal (`/api/recordings`, `/recordings/<filename>`).
- **Optional 6-digit PIN protection:** enable via `--pin 123456` or `ADDCAM_PIN=123456` to lock both the web dashboard and API/stream endpoints (`?pin=`, `X-AddCam-Pin`, or HTTP-only cookie).
- **Full `AddCamLGTV` compatibility:** serves `/stream`, `/frame.jpg`, `/audio.wav?ch=N`, `/set_layout`, `/rotate`, `/api/status` with `Access-Control-Allow-Origin: *`.
- **Linux `systemd` service ready:** includes `web-host/addcam-web.service` for always-on hosting on Orange Pi, Raspberry Pi, or any Linux mini-PC.
- **Federal Standard Blue** responsive UI with live **`EN | DE | PL`** switching.

---

## Screenshots

### Android — `AddCam 2` (`1084×2412`, Nothing Phone 2a)

| Home (EN) | Home (DE) | Home (PL) |
| :---: | :---: | :---: |
| ![AddCam 2 Home EN](docs/android_home_en.png) | ![AddCam 2 Home DE](docs/android_home_de.png) | ![AddCam 2 Home PL](docs/android_home_pl.png) |

| Cluster Settings (EN) | HOST Studio Live (EN) |
| :---: | :---: |
| ![AddCam 2 Settings EN](docs/android_settings_en.png) | ![AddCam 2 Host Studio EN](docs/android_host_studio_en.png) |

#### Landscape Mode (`2412×1084`, Nothing Phone 2a)

| Landscape Home (EN) | Landscape Home (DE) | Landscape Home (PL) |
| :---: | :---: | :---: |
| ![AddCam 2 Landscape EN](docs/android_home_land_en.png) | ![AddCam 2 Landscape DE](docs/android_home_land_de.png) | ![AddCam 2 Landscape PL](docs/android_home_land_pl.png) |

| HUB Network Mode Dialog (Landscape EN) |
| :---: |
| ![AddCam 2 HUB Dialog Landscape EN](docs/android_hub_dialog_land_en.png) |

### LG webOS TV — `AddCamLGTV` (`1920×1080`, OLED55C12LA)

| TV Radar (EN) | TV Radar (DE) | TV Radar (PL) |
| :---: | :---: | :---: |
| ![LG TV Radar EN](docs/lgtv_radar_en.png) | ![LG TV Radar DE](docs/lgtv_radar_de.png) | ![LG TV Radar PL](docs/lgtv_radar_pl.png) |

### Windows Desktop Host — `AddCam Studio` (`1280×800`)

| Windows Host (EN) | Windows Host (DE) | Windows Host (PL) |
| :---: | :---: | :---: |
| ![Windows Studio EN](docs/windows_studio_en.png) | ![Windows Studio DE](docs/windows_studio_de.png) | ![Windows Studio PL](docs/windows_studio_pl.png) |

### Offline Local Web Host — `http://localhost:8888` (`1280×820`)

| Web Host (EN) | Web Host (DE) | Web Host (PL) |
| :---: | :---: | :---: |
| ![Web Host EN](docs/web_host_en.png) | ![Web Host DE](docs/web_host_de.png) | ![Web Host PL](docs/web_host_pl.png) |

---

## Installation & Usage Guide

### Android (`AddCam 2`)
1. Download `addcam2-debug.apk` from the [Latest Release](https://github.com/ostrowto/addcam2-suite/releases/latest) onto each Android phone.
2. Enable **Install from unknown sources** and install the APK.
3. Grant **Camera**, **Microphone**, **Notifications**, and **Nearby Devices / Location** permissions (used for local Wi-Fi / BLE discovery).
4. Start one phone in **`HOST`** mode (Option A: Local Wi-Fi, or Option B: HUB Hotspot) and the other phones in **`CAMERA`** mode.

### LG webOS TV (`AddCamLGTV`)
1. Install the official **Developer Mode** app from the LG Content Store on your TV and enable **Dev Mode Status** + **Key Server**.
2. Download `com.antigravity.addcamlgtv_1.1.0_all.ipk` from the [Latest Release](https://github.com/ostrowto/addcam2-suite/releases/latest).
3. Install it using **webOS Dev Manager** (GUI) or the webOS CLI (`ares-setup-device` then `ares-install -d <tv-name> com.antigravity.addcamlgtv_1.1.0_all.ipk`).
4. Launch **AddCamLGTV** on the TV while either your Android `HOST` phone **or** your PC/Linux Web Host (`:8888`) is running on the same local Wi-Fi.

> For TVs without Developer Mode (Samsung Tizen, Android TV, or any browser), simply open `http://<host-ip>:8888` in the TV's browser.

### Windows Desktop Host (`AddCam.exe`)
1. Download **`AddCam.exe`** from the [Latest Release](https://github.com/ostrowto/addcam2-suite/releases/latest) and run it (no Python installation required).
2. Connect phones either via **USB cable** (with USB Debugging enabled — `adb.exe` is detected automatically from your PATH or Android SDK) or over the **same local Wi-Fi / hotspot**.
3. Click **`WI-FI / HOTSPOT (LAN)`** to scan or press **`I`** to enter a phone's IP address manually.
4. Click **`WEB :8888`** in the bottom bar to open the live browser dashboard on `http://127.0.0.1:8888` (and share it on your LAN for phones, tablets, and Smart TVs).
5. Recorded MP4 videos are saved in `%USERPROFILE%\Videos\AddCam`.

### Local Web Host (`AddCam.exe --web` / `AddCamWeb.exe`)

```powershell
# Option 1: Standalone Web Host (Windows EXE)
.\AddCamWeb.exe

# Option 2: Headless Web Mode inside AddCam.exe
.\AddCam.exe --web

# With custom port, optional 6-digit PIN, custom recordings folder, and no auto-browser:
.\AddCamWeb.exe --port 8888 --pin 123456 --recordings D:\Recordings --no-browser
```

| CLI Flag | Env Var | Default | Description |
| :--- | :--- | :--- | :--- |
| `--web` | — | off | (`AddCam.exe` only) Run headless Flask web host instead of desktop GUI |
| `--host` | `ADDCAM_HOST` | `0.0.0.0` | Network interface to bind (`127.0.0.1` for local-only) |
| `--port` | `ADDCAM_PORT` | `8888` | HTTP port for dashboard, stream, audio, and API |
| `--pin` | `ADDCAM_PIN` | *(disabled)* | Optional PIN lock for web UI, streams, and recordings API |
| `--recordings` | `ADDCAM_RECORDINGS_DIR` | `~/Videos/AddCam` | Directory for recorded MP4 + AAC clips |
| `--no-browser` | — | off | Do not automatically open the browser on startup |

### Linux / Orange Pi / Raspberry Pi (`systemd`)

```bash
cd web-host
python3 -m pip install -r requirements.txt
sudo cp addcam-web.service /etc/systemd/system/
# Edit User, WorkingDirectory, ExecStart, and optional ADDCAM_PIN in the service file
sudo systemctl daemon-reload
sudo systemctl enable --now addcam-web.service
sudo systemctl status addcam-web.service
```

---

## Building from Source

```bash
# 1. Android APK
cd android-addcam2
./gradlew :addcam2:assembleDebug

# 2. LG webOS IPK (pure Python, no CLI needed)
cd ../lg-webos-tv
python build_ipk.py

# 3. Windows Desktop Host EXE (includes embedded --web mode)
cd ../windows-host
pip install -r requirements.txt
python -m PyInstaller AddCam.spec --clean --noconfirm

# 4. Standalone Offline Web Host EXE
cd ../web-host
pip install -r requirements.txt
python -m PyInstaller AddCamWeb.spec --clean --noconfirm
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
| **Windows PC** | Windows 11 (64-bit) | Python `3.13.17`, PyInstaller `6.13.0`, Flask `3.1.3` | `AddCam.exe` (GUI + `--web`), `AddCamWeb.exe` smoke tests, API/CORS/PIN/traversal tests, EN/DE/PL browser & desktop screenshots |

---

## Privacy & Security

- Zero hardcoded private IP addresses, device serials, MAC addresses, or SSH keys in source code, binaries, or screenshots.
- Local network operation keeps all video and audio strictly inside your LAN or hotspot.
- Optional **6-digit PIN** protection for both the Android TV web dashboard and the PC/Linux Web Host (plus path-traversal filtering on `/recordings/<filename>` and optional **AES-128-GCM** frame encryption on Android).

## License

MIT License — see [LICENSE](LICENSE).
