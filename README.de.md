[EN](README.md) | **DE** | [PL](README.pl.md)

# AddCam 2 Suite (Android + LG webOS TV + Windows Host)

Ein **Offline-First-Ökosystem für Mehrkamera-Überwachung und Regie** im **Federal Standard Blue**-Design mit direkter **EN / DE / PL**-Sprachumschaltung in allen drei Clients. Verbinden Sie bis zu **9 Android-Smartphones** als Kameras und überwachen Sie sie über ein **Host-Telefon**, einen **Windows-PC (`AddCam.exe`)** oder einen **LG webOS Smart TV (`AddCamLGTV`)** — **ohne Internet, ohne Cloud-Konto und ohne Abo**.

> **Downloads:** Fertige Dateien im [**neuesten GitHub-Release**](https://github.com/ostrowto/addcam2-suite/releases/latest):
> - **`addcam2-debug.apk`** — Android-App (`v2.3`, Host / Kamera / Monitor)
> - **`com.antigravity.addcamlgtv_1.1.0_all.ipk`** — LG webOS TV-App (`v1.1.0`)
> - **`AddCam.exe`** — Eigenständiger Windows 10/11 Desktop-Host (kein Python erforderlich)

---

## So funktioniert der Offline-Betrieb (ohne Internet)

Die gesamte Übertragung läuft direkt über Ihren **lokalen WLAN-Router**, einen **Telefon-Hotspot** oder ein **USB-Kabel (ADB)**. Sie wählen, welches Gerät als Host dient:

```mermaid
flowchart LR
    C1["Android-Kamera 1..9<br/>(AddCam 2: KAMERA)"] -->|"LAN / Hotspot / Mesh<br/>TCP 59200-59204"| HUB["Option A: Telefon-HOST<br/>(AddCam 2 Studio)<br/>HTTP 8888 / 8080"]
    HUB -->|"MJPEG / JPEG / WAV<br/>(Offline-LAN)"| TV["LG webOS TV<br/>(AddCamLGTV .ipk)"]
    HUB -->|"Web-Studio-UI<br/>(EN / DE / PL)"| BR["Jeder Smart TV / Browser"]
    C1 -->|"USB (ADB) oder lokales WLAN<br/>TCP 59200-59203"| WIN["Option B: Windows-Host<br/>(AddCam.exe)"]
    WIN -->|"MP4 + AAC"| DISK["~/Videos/AddCam"]
    C1 -.->|"Option C (optional):<br/>WebSocket-Relay (LTE/5G)"| RELAY["Internet-Relay<br/>(entfernte Kameras)"]
```

| Modus | Host-Gerät | Internet nötig? | Verwendete Ports | Empfohlen für |
| :--- | :--- | :---: | :--- | :--- |
| **Option A — Telefon-Host** | Android-Gerät im `HOST`-Modus | **Nein (100 % offline)** | `8888` / `8080` (TV-Web & MJPEG), `59204` (Mesh) | Heim-WLAN, Smart-TV-Überwachung, Garage, Babyphone |
| **Option B — Windows-Host** | Windows 10/11 PC mit `AddCam.exe` | **Nein (100 % offline)** | `59200` (Video), `59201` (Audio), `59202` (UDP-Beacon), `59203` (Steuerung) | Desktop-Leitstelle, USB + WLAN Mehrkamera-Aufnahme |
| **Option C — Mobilfunk-Relay** | Optionaler WebSocket-Relay-Server | Ja (optional) | Benutzerdefinierte `wss://`-URL | Weit entfernte Kameras mit eigenen SIM-Karten (LTE/5G) |

---

## Komponenten & Funktionen

### 1. Android-App — `android-addcam2/` (`AddCam 2 v2.3`)
- **Drei Rollen in einer APK:** `HOST (Regie 3×33%)`, `KAMERA` (Sender) und `MONITOR` (Einzelansicht).
- **Mesh-Relay-Engine (Slots 1–9):** verkettet Telefone per Wi-Fi Direct / P2P außerhalb der direkten Router-Reichweite.
- **Integrierter Smart-TV-Server (`TvStudioWebServer`):** liefert MJPEG/JPEG + WAV-Audio auf den Ports `8888` und `8080` inklusive PIN-Schutz, Layout-Wechsel (`2x2`, `3x3`, `3 Sp.`, `Panorama`) und **`EN / DE / PL`**-Umschaltung.
- **Loop-Aufnahme & Bewegungserkennung:** 2-Minuten-MP4+AAC-Segmente (Intern oder MicroSD), optionale Aufnahme nur bei Bewegung, Zeitstempel-Einblendung und integrierte Galerie.
- **BLE-Auto-Kopplung & Sicherheit:** 6-stellige Cluster-PIN, optionale AES-128-GCM-Verschlüsselung, Auto-Start nach Neustart und Foreground-Service für Android 12–17.
- **Federal Standard Blue UI** mit direkter **`EN | DE | PL`**-Auswahl auf dem Startbildschirm und in den Cluster-Einstellungen.

### 2. LG webOS TV-App — `lg-webos-tv/` (`AddCamLGTV v1.1.0`)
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
- **Telemetrie & Fernsteuerung:** Akkustand, Ladezustand, Bildschirm-Status, FPS, Kamera wechseln, Taschenlampe, 90° drehen, Telefonbildschirm abdunkeln.
- **MP4 + AAC-Aufnahme:** speichert Video und Audio lokal in `%USERPROFILE%\Videos\AddCam` mittels integriertem FFmpeg.
- **Federal Standard Blue**-Oberfläche mit klickbarer **`EN | DE | PL`**-Auswahl (gespeichert in `~/.addcam_studio.json`).

---

## Screenshots

### Android — `AddCam 2` (`1084×2412`, Nothing Phone 2a)

| Startseite (EN) | Startseite (DE) | Startseite (PL) |
| :---: | :---: | :---: |
| ![AddCam 2 Start EN](docs/android_home_en.png) | ![AddCam 2 Start DE](docs/android_home_de.png) | ![AddCam 2 Start PL](docs/android_home_pl.png) |

| Cluster-Einstellungen (EN) | HOST-Studio Live (EN) |
| :---: | :---: |
| ![AddCam 2 Einstellungen EN](docs/android_settings_en.png) | ![AddCam 2 Host Studio EN](docs/android_host_studio_en.png) |

### LG webOS TV — `AddCamLGTV` (`1920×1080`, OLED55C12LA)

| TV-Radar (EN) | TV-Radar (DE) | TV-Radar (PL) |
| :---: | :---: | :---: |
| ![LG TV Radar EN](docs/lgtv_radar_en.png) | ![LG TV Radar DE](docs/lgtv_radar_de.png) | ![LG TV Radar PL](docs/lgtv_radar_pl.png) |

### Windows-Host — `AddCam Studio` (`1280×800`)

| Windows-Host (EN) | Windows-Host (DE) | Windows-Host (PL) |
| :---: | :---: | :---: |
| ![Windows Studio EN](docs/windows_studio_en.png) | ![Windows Studio DE](docs/windows_studio_de.png) | ![Windows Studio PL](docs/windows_studio_pl.png) |

---

## Installationsanleitung

### Android (`AddCam 2`)
1. `addcam2-debug.apk` aus dem [neuesten Release](https://github.com/ostrowto/addcam2-suite/releases/latest) auf jedes Android-Gerät laden.
2. **Installation aus unbekannten Quellen** erlauben und die APK installieren.
3. Berechtigungen für **Kamera**, **Mikrofon**, **Benachrichtigungen** und **Geräte in der Nähe / Standort** erteilen.
4. Ein Telefon im Modus **`HOST`** starten (Modus A: Lokales WLAN oder Modus B: HUB-Hotspot), alle weiteren im Modus **`KAMERA`**.

### LG webOS TV (`AddCamLGTV`)
1. Offizielle App **Developer Mode** aus dem LG Content Store installieren und **Dev Mode Status** + **Key Server** aktivieren.
2. `com.antigravity.addcamlgtv_1.1.0_all.ipk` aus dem [neuesten Release](https://github.com/ostrowto/addcam2-suite/releases/latest) herunterladen.
3. Per **webOS Dev Manager** (GUI) oder CLI (`ares-setup-device` und `ares-install -d <tv-name> com.antigravity.addcamlgtv_1.1.0_all.ipk`) installieren.
4. **AddCamLGTV** auf dem Fernseher starten, während ein Android-Telefon im `HOST`-Modus im selben WLAN läuft.

> Für Fernseher ohne Developer Mode (Samsung Tizen, Android TV oder Browser) einfach `http://<host-ip>:8888` im TV-Browser öffnen.

### Windows-Host (`AddCam.exe`)
1. **`AddCam.exe`** aus dem [neuesten Release](https://github.com/ostrowto/addcam2-suite/releases/latest) herunterladen und starten (kein Python nötig).
2. Telefone per **USB-Kabel** (mit aktivem USB-Debugging — `adb.exe` wird automatisch erkannt) oder im **selben lokalen WLAN / Hotspot** verbinden.
3. Auf **`WLAN / HOTSPOT (LAN)`** klicken oder **`I`** drücken, um die IP-Adresse manuell einzugeben.
4. Aufnahmen landen in `%USERPROFILE%\Videos\AddCam`.

---

## Aus dem Quellcode bauen

```bash
# 1. Android-APK
cd android-addcam2
./gradlew :addcam2:assembleDebug

# 2. LG webOS IPK (reines Python)
cd ../lg-webos-tv
python build_ipk.py

# 3. Windows-Host EXE
cd ../windows-host
pip install -r requirements.txt
python -m PyInstaller AddCam.spec --clean --noconfirm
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
| **Windows PC** | Windows 11 (64-Bit) | Python `3.13.17`, PyInstaller `6.13.0` | Eigenständiger `AddCam.exe`-Build & EN/DE/PL-Renderprüfung |

---

## Datenschutz & Sicherheit

- Keine fest einprogrammierten privaten IP-Adressen, Seriennummern, MAC-Adressen oder SSH-Schlüssel im Quellcode, in den Binärdateien oder in Screenshots.
- Im Offline-Betrieb bleiben sämtliche Video- und Audiodaten vollständig im eigenen LAN oder Hotspot.
- Optionaler **6-stelliger PIN-Schutz** für TV-Weboberfläche und Steuerkanal sowie optionale **AES-128-GCM**-Frame-Verschlüsselung.

## Lizenz

MIT-Lizenz — siehe [LICENSE](LICENSE).
