[EN](README.md) | **DE** | [PL](README.pl.md)

# AddCam 2 Suite (Android + LG webOS TV + Windows-Host + Offline-Web-Host)

Ein **Offline-First-Ökosystem für Mehrkamera-Überwachung und Regie** im **Federal Standard Blue**-Design mit direkter **EN / DE / PL**-Sprachumschaltung in allen Clients. Verbinden Sie bis zu **9 Android-Smartphones** als Kameras und überwachen Sie sie über ein **Host-Telefon**, einen **Windows-PC (`AddCam.exe`)**, einen **lokalen Offline-Web-Host (`AddCam.exe --web`, `AddCamWeb.exe` oder Linux `systemd`)** oder einen **LG webOS Smart TV (`AddCamLGTV`)** — **ohne Internet, ohne Cloud-Konto und ohne Abo**.

> **Downloads:** Fertige Dateien im [**neuesten GitHub-Release (`v2.4.1`)**](https://github.com/ostrowto/addcam2-suite/releases/latest):
> - **`addcam2-debug.apk`** — Android-App (`v2.4`, Host / Kamera / Monitor)
> - **`com.antigravity.addcamlgtv_1.1.0_all.ipk`** — LG webOS TV-App (`v1.1.0`)
> - **`AddCam.exe`** — Windows 10/11 Desktop-Host **mit integriertem `--web`-Modus und `WEB :8888`-Schaltfläche**
> - **`AddCamWeb.exe`** — Eigenständiger Offline-Flask-Web-Host (ohne Desktop-Fenster, kein Python erforderlich)

---

## So funktioniert der Offline-Betrieb (ohne Internet)

Die gesamte Übertragung läuft direkt über Ihren **lokalen WLAN-Router**, einen **Telefon-Hotspot** oder ein **USB-Kabel (ADB)**. Sie wählen, welches Gerät als Host dient:

```mermaid
flowchart LR
    C1["Android-Kamera 1..9<br/>(AddCam 2: KAMERA)"] -->|"LAN / Hotspot / Mesh<br/>TCP 59200-59204"| HUB["Option A: Telefon-HOST<br/>(AddCam 2 Studio)<br/>HTTP 8888 / 8080"]
    C1 -->|"USB (ADB) oder lokales WLAN<br/>TCP 59200-59203"| WIN["Option B1: Windows-Desktop-Host<br/>(AddCam.exe + WEB :8888)"]
    C1 -->|"USB (ADB) oder lokales WLAN<br/>TCP 59200-59203"| WEB["Option B2: Lokaler Web-Host<br/>(AddCam.exe --web / AddCamWeb.exe<br/>/ Linux addcam-web.service)<br/>HTTP :8888"]
    HUB -->|"MJPEG / JPEG / WAV<br/>(Offline-LAN)"| TV["LG webOS TV<br/>(AddCamLGTV .ipk)"]
    WEB -->|"MJPEG / JPEG / WAV<br/>(CORS *)"| TV
    HUB -->|"Web-Studio-UI<br/>(EN / DE / PL)"| BR["Jeder Browser / Smart TV / Tablet"]
    WEB -->|"Web-Dashboard + MP4-Player<br/>(EN / DE / PL + optionaler PIN)"| BR
    WIN -->|"MP4 + AAC"| DISK["~/Videos/AddCam"]
    WEB -->|"MP4 + AAC"| DISK
    C1 -.->|"Option C (optional):<br/>WebSocket-Relay (LTE/5G)"| RELAY["Internet-Relay<br/>(entfernte Kameras)"]
```

| Modus | Host-Gerät | Internet nötig? | Verwendete Ports | Empfohlen für |
| :--- | :--- | :---: | :--- | :--- |
| **Option A — Telefon-Host** | Android-Gerät im `HOST`-Modus | **Nein (100 % offline)** | `8888` / `8080` (TV-Web & MJPEG), `59204` (Mesh) | Heim-WLAN, Smart-TV-Überwachung, Garage, Babyphone |
| **Option B1 — Desktop-Host** | Windows 10/11 PC mit `AddCam.exe` | **Nein (100 % offline)** | `59200`–`59203` (+ optional `8888` per `WEB :8888`) | Desktop-Leitstelle, USB + WLAN Mehrkamera-Aufnahme |
| **Option B2 — Lokaler Web-Host** | Windows (`AddCam.exe --web` / `AddCamWeb.exe`) oder Linux / Orange Pi / Raspberry Pi (`systemd`) | **Nein (100 % offline)** | `8888` (Flask Web-UI, MJPEG, WAV, MP4-Player, API) + `59200`–`59203` | Headless-Server, Zugriff per Handy/Tablet/TV-Browser, MP4-Archiv |
| **Option C — Mobilfunk-Relay** | Optionaler WebSocket-Relay-Server | Ja (optional) | Benutzerdefinierte `wss://`-URL | Weit entfernte Kameras mit eigenen SIM-Karten (LTE/5G) |

---

## Komponenten & Funktionen

### 1. Android-App — `android-addcam2/` (`AddCam 2 v2.4`)
- **Drei Rollen in einer APK:** `HOST (Regie 3×33%)`, `KAMERA` (Sender) und `MONITOR` (Einzelansicht).
- **Mesh-Relay-Engine (Slots 1–9):** verkettet Telefone per Wi-Fi Direct / P2P außerhalb der direkten Router-Reichweite.
- **Integrierter Smart-TV-Server (`TvStudioWebServer`):** liefert MJPEG/JPEG + WAV-Audio auf den Ports `8888` und `8080` inklusive PIN-Schutz, Layout-Wechsel (`2x2`, `3x3`, `3 Sp.`, `Panorama`) und **`EN / DE / PL`**-Umschaltung.
- **Loop-Aufnahme & Bewegungserkennung:** 2-Minuten-MP4+AAC-Segmente (Intern oder MicroSD), optionale Aufnahme nur bei Bewegung, Zeitstempel-Einblendung und integrierte Galerie.
- **BLE-Auto-Kopplung & Sicherheit:** 6-stellige Cluster-PIN, optionale AES-128-GCM-Verschlüsselung, Auto-Start nach Neustart und Foreground-Service für Android 12–17.
- **Federal Standard Blue UI** mit direkter **`EN | DE | PL`**-Auswahl auf dem Startbildschirm und in den Cluster-Einstellungen.

### 2. LG webOS TV-App — `lg-webos-tv/` (`AddCamLGTV v1.1.0`)
- **Kompatibel mit Android-Telefon-Host UND PC/Linux-Web-Host** (`/stream`, `/frame.jpg`, `/audio.wav`, `/set_layout`, `/rotate`, `/api/status`, CORS `*`).
- **Keine fest eingetragenen IPs:** erkennt das Subnetz automatisch über `luna://com.webos.service.connectionmanager/getStatus`, speichert den letzten Host in `localStorage` und bietet eine Magic-Remote-freundliche **manuelle Host-IP-Eingabe**.
- **OLED-freundliches Keep-Alive:** verhindert, dass der LG OLED-Bildschirmschoner das Livebild unterbricht.
- **Magic-Remote-Tasten:**
  - `BLAU / OK / Enter / Play` — Layout wechseln (3 Spalten, Panorama, Vollbild)
  - `GRÜN` — Aktive Kamera um 90° drehen
  - `GELB` — Ton ein / stumm
  - `1–3` — Audiokanal wählen
  - `ROT` — Lokales Netzwerk erneut scannen
- **Federal Standard Blue** Radar-Suchbildschirm und ausblendbares HUD mit **`EN | DE | PL`**-Umschaltung.

### 3. Windows Desktop-Host — `windows-host/` (`AddCam Studio` / `AddCam.exe`)
- **Einzelne ausführbare Datei (`AddCam.exe`):** verbindet mehrere Android-Telefone gleichzeitig über **USB (ADB-Tunnel)** und **lokales WLAN / Hotspot** per UDP-Beacon und Subnetz-Scan.
- **Integrierter Web-Host (`WEB :8888`-Taste & `--web`-Flag):** ein Klick auf **`WEB :8888`** startet das Flask-Dashboard auf dem gemeinsamen Kamerapool, oder direkt headless per `AddCam.exe --web`.
- **Telemetrie & Fernsteuerung:** Akkustand, Ladezustand, Bildschirm-Status, FPS, Kamera wechseln, Taschenlampe, 90° drehen, Telefonbildschirm abdunkeln.
- **MP4 + AAC-Aufnahme:** speichert Video und Audio lokal in `%USERPROFILE%\Videos\AddCam` mittels integriertem FFmpeg.
- **Federal Standard Blue**-Oberfläche mit klickbarer **`EN | DE | PL`**-Auswahl (gespeichert in `~/.addcam_studio.json`).

### 4. Lokaler Offline-Web-Host — `web-host/` (`AddCamWeb.exe` / `web_server.py` / `addcam-web.service`)
- **Zwei Startvarianten:** direkt über **`AddCam.exe --web`** bzw. den **`WEB :8888`**-Button oder eigenständig als **`AddCamWeb.exe`** (Windows) bzw. **`python3 web_server.py`** (Linux / Orange Pi / Raspberry Pi).
- **100 % offline Flask-Dashboard (`http://localhost:8888` / `http://<host-ip>:8888`):** Live-MJPEG-Stream, Layout-Umschaltung (`2x2`, `3x3`, `3 Spalten`, `Panorama`, `Einzel`), Telemetrie & Steuerung (`AUFN`, `KAM`, `LICHT`, `DREH`, `DISP`, `TRENNEN`), LAN/USB-Scan und manuelle IP-Eingabe.
- **MP4 + AAC-Aufnahme & Browser-Galerie:** Aufnahmen pro Kamera im Browser starten/stoppen, lokal auf dem Host speichern und im integrierten HTML5-Modal **abspielen, herunterladen oder löschen** (`/api/recordings`, `/recordings/<filename>`).
- **Optionaler 6-stelliger PIN-Schutz:** per `--pin 123456` oder `ADDCAM_PIN=123456` schützt Weboberfläche, Streams und API (`?pin=`, `X-AddCam-Pin` oder HTTP-only-Cookie).
- **Volle `AddCamLGTV`-Kompatibilität:** stellt `/stream`, `/frame.jpg`, `/audio.wav?ch=N`, `/set_layout`, `/rotate`, `/api/status` mit `Access-Control-Allow-Origin: *` bereit.
- **Bereit für Linux `systemd`:** enthält `web-host/addcam-web.service` für den Dauerbetrieb auf Orange Pi, Raspberry Pi oder jedem Linux-Mini-PC.
- **Federal Standard Blue** Responsive-Oberfläche mit direkter **`EN | DE | PL`**-Umschaltung.

---

## Screenshots

### Android — `AddCam 2` (`1084×2412`, Nothing Phone 2a)

| Startseite (EN) | Startseite (DE) | Startseite (PL) |
| :---: | :---: | :---: |
| ![AddCam 2 Start EN](docs/android_home_en.png) | ![AddCam 2 Start DE](docs/android_home_de.png) | ![AddCam 2 Start PL](docs/android_home_pl.png) |

| Cluster-Einstellungen (EN) | HOST-Studio Live (EN) |
| :---: | :---: |
| ![AddCam 2 Einstellungen EN](docs/android_settings_en.png) | ![AddCam 2 Host Studio EN](docs/android_host_studio_en.png) |

#### Querformat (`2412×1084`, Nothing Phone 2a)

| Startseite Querformat (EN) | Startseite Querformat (DE) | Startseite Querformat (PL) |
| :---: | :---: | :---: |
| ![AddCam 2 Querformat EN](docs/android_home_land_en.png) | ![AddCam 2 Querformat DE](docs/android_home_land_de.png) | ![AddCam 2 Querformat PL](docs/android_home_land_pl.png) |

| HUB-Netzwerkmodus-Dialog (Querformat EN) |
| :---: |
| ![AddCam 2 HUB Dialog Querformat EN](docs/android_hub_dialog_land_en.png) |

### LG webOS TV — `AddCamLGTV` (`1920×1080`, OLED55C12LA)

| TV-Radar (EN) | TV-Radar (DE) | TV-Radar (PL) |
| :---: | :---: | :---: |
| ![LG TV Radar EN](docs/lgtv_radar_en.png) | ![LG TV Radar DE](docs/lgtv_radar_de.png) | ![LG TV Radar PL](docs/lgtv_radar_pl.png) |

### Windows Desktop-Host — `AddCam Studio` (`1280×800`)

| Windows-Host (EN) | Windows-Host (DE) | Windows-Host (PL) |
| :---: | :---: | :---: |
| ![Windows Studio EN](docs/windows_studio_en.png) | ![Windows Studio DE](docs/windows_studio_de.png) | ![Windows Studio PL](docs/windows_studio_pl.png) |

### Lokaler Offline-Web-Host — `http://localhost:8888` (`1280×820`)

| Web-Host (EN) | Web-Host (DE) | Web-Host (PL) |
| :---: | :---: | :---: |
| ![Web Host EN](docs/web_host_en.png) | ![Web Host DE](docs/web_host_de.png) | ![Web Host PL](docs/web_host_pl.png) |

---

## Installations- & Nutzungsanleitung

### Android (`AddCam 2`)
1. `addcam2-debug.apk` aus dem [neuesten Release](https://github.com/ostrowto/addcam2-suite/releases/latest) auf jedes Android-Gerät laden.
2. **Installation aus unbekannten Quellen** erlauben und die APK installieren.
3. Berechtigungen für **Kamera**, **Mikrofon**, **Benachrichtigungen** und **Geräte in der Nähe / Standort** erteilen.
4. Ein Telefon im Modus **`HOST`** starten (Modus A: Lokales WLAN oder Modus B: HUB-Hotspot), alle weiteren im Modus **`KAMERA`**.

### LG webOS TV (`AddCamLGTV`)
1. Offizielle App **Developer Mode** aus dem LG Content Store installieren und **Dev Mode Status** + **Key Server** aktivieren.
2. `com.antigravity.addcamlgtv_1.1.0_all.ipk` aus dem [neuesten Release](https://github.com/ostrowto/addcam2-suite/releases/latest) herunterladen.
3. Per **webOS Dev Manager** (GUI) oder CLI (`ares-setup-device` und `ares-install -d <tv-name> com.antigravity.addcamlgtv_1.1.0_all.ipk`) installieren.
4. **AddCamLGTV** auf dem Fernseher starten, während ein Android-`HOST`-Telefon **oder** der PC/Linux-Web-Host (`:8888`) im selben WLAN läuft.

> Für Fernseher ohne Developer Mode (Samsung Tizen, Android TV oder Browser) einfach `http://<host-ip>:8888` im TV-Browser öffnen.

### Windows Desktop-Host (`AddCam.exe`)
1. **`AddCam.exe`** aus dem [neuesten Release](https://github.com/ostrowto/addcam2-suite/releases/latest) herunterladen und starten (kein Python nötig).
2. Telefone per **USB-Kabel** (mit aktivem USB-Debugging — `adb.exe` wird automatisch erkannt) oder im **selben lokalen WLAN / Hotspot** verbinden.
3. Auf **`WLAN / HOTSPOT (LAN)`** klicken oder **`I`** drücken, um die IP-Adresse manuell einzugeben.
4. Auf **`WEB :8888`** in der unteren Leiste klicken, um das Live-Web-Dashboard unter `http://127.0.0.1:8888` zu öffnen (und im LAN für Smartphones, Tablets und Smart TVs freizugeben).
5. Aufnahmen landen in `%USERPROFILE%\Videos\AddCam`.

### Lokaler Web-Host (`AddCam.exe --web` / `AddCamWeb.exe`)

```powershell
# Option 1: Eigenständiger Web-Host (Windows EXE)
.\AddCamWeb.exe

# Option 2: Headless Web-Modus in AddCam.exe
.\AddCam.exe --web

# Mit eigenem Port, optionaler 6-stelliger PIN, Aufnahmeordner und ohne Browser-Autostart:
.\AddCamWeb.exe --port 8888 --pin 123456 --recordings D:\Recordings --no-browser
```

| CLI-Flag | Umgebungsvariable | Standard | Beschreibung |
| :--- | :--- | :--- | :--- |
| `--web` | — | aus | (nur `AddCam.exe`) Startet den Headless-Flask-Web-Host statt der Desktop-GUI |
| `--host` | `ADDCAM_HOST` | `0.0.0.0` | Netzwerkinterface (`127.0.0.1` für nur lokal) |
| `--port` | `ADDCAM_PORT` | `8888` | HTTP-Port für Dashboard, Stream, Audio und API |
| `--pin` | `ADDCAM_PIN` | *(aus)* | Optionaler PIN-Schutz für Web-UI, Streams und Aufnahme-API |
| `--recordings` | `ADDCAM_RECORDINGS_DIR` | `~/Videos/AddCam` | Speicherordner für MP4 + AAC-Aufnahmen |
| `--no-browser` | — | aus | Browser beim Start nicht automatisch öffnen |

### Linux / Orange Pi / Raspberry Pi (`systemd`)

```bash
cd web-host
python3 -m pip install -r requirements.txt
sudo cp addcam-web.service /etc/systemd/system/
# User, WorkingDirectory, ExecStart und optional ADDCAM_PIN in der Service-Datei anpassen
sudo systemctl daemon-reload
sudo systemctl enable --now addcam-web.service
sudo systemctl status addcam-web.service
```

---

## Aus dem Quellcode bauen

```bash
# 1. Android-APK
cd android-addcam2
./gradlew :addcam2:assembleDebug

# 2. LG webOS IPK (reines Python)
cd ../lg-webos-tv
python build_ipk.py

# 3. Windows Desktop-Host EXE (inkl. --web Modus)
cd ../windows-host
pip install -r requirements.txt
python -m PyInstaller AddCam.spec --clean --noconfirm

# 4. Eigenständiger Offline-Web-Host EXE
cd ../web-host
pip install -r requirements.txt
python -m PyInstaller AddCamWeb.spec --clean --noconfirm
```

---

## Getestete Hardware

Alle Komponenten dieses Releases wurden direkt auf folgenden Geräten gebaut, installiert und getestet:

| Plattform | Gerät / Modell | OS / Firmware | Prüfung |
| :--- | :--- | :--- | :--- |
| **Android** | Nothing Phone (2a) (`A142`) | Android 17 (API 37) | APK-Installation, EN/DE/PL-Wechsel, Einstellungen, HOST-Studio, Screenshots |
| **Android** | Samsung Galaxy S20 FE 5G (`SM-G781B`) | Android 13 (API 33) | APK-Installation & Startprüfung |
| **Android** | Samsung Galaxy A21s (`SM-A217F`) | Android 12 (API 31) | APK-Installation & Startprüfung |
| **LG webOS TV** | LG OLED C1 55" (`OLED55C12LA`) | webOS `6.5.3` (`6.5.3-47`), FW `03.53.45` (3 GB RAM / 8 GB) | IPK-Installation, Start, Live-CDP-Screenshots (EN/DE/PL) |
| **Windows PC** | Windows 11 (64-Bit) | Python `3.13.17`, PyInstaller `6.13.0`, Flask `3.1.3` | `AddCam.exe` (GUI + `--web`), `AddCamWeb.exe` Rauchtests, API/CORS/PIN/Traversal-Tests, EN/DE/PL Browser- & Desktop-Screenshots |

---

## Datenschutz & Sicherheit

- Keine fest einprogrammierten privaten IP-Adressen, Seriennummern, MAC-Adressen oder SSH-Schlüssel im Quellcode, in den Binärdateien oder in Screenshots.
- Im Offline-Betrieb bleiben sämtliche Video- und Audiodaten vollständig im eigenen LAN oder Hotspot.
- Optionaler **6-stelliger PIN-Schutz** für TV-Weboberfläche und PC/Linux-Web-Host (sowie Pfad-Traversal-Schutz auf `/recordings/<filename>` und optionale **AES-128-GCM**-Frame-Verschlüsselung unter Android).

## Lizenz

MIT-Lizenz — siehe [LICENSE](LICENSE).
