[EN](README.md) | [DE](README.de.md) | **PL**

# AddCam 2 Suite (Android + LG webOS TV + Host Windows)

**System wielokamerowego monitoringu i reżyserii działający w trybie offline-first**, utrzymany w stylistyce **Federal Standard Blue**, z przełączaniem języka **EN / DE / PL** na żywo we wszystkich trzech aplikacjach. Połącz nawet **9 telefonów Android** jako kamery i oglądaj je na **telefonie hosta**, na **komputerze Windows (`AddCam.exe`)** lub na **telewizorze LG webOS (`AddCamLGTV`)** — **bez internetu, bez chmury i bez abonamentu**.

> **Do pobrania:** Gotowe pliki binarne w [**najnowszym wydaniu na GitHubie**](https://github.com/ostrowto/addcam2-suite/releases/latest):
> - **`addcam2-debug.apk`** — aplikacja Android (`v2.3`, Host / Kamera / Monitor)
> - **`com.antigravity.addcamlgtv_1.1.0_all.ipk`** — aplikacja na telewizor LG webOS (`v1.1.0`)
> - **`AddCam.exe`** — samodzielny host na Windows 10/11 (nie wymaga Pythona)

---

## Jak działa bez internetu (tryb lokalny)

Cały obraz i dźwięk krążą wyłącznie w **lokalnej sieci Wi-Fi**, przez **hotspot z telefonu** albo po **kablu USB (ADB)**. Sam wybierasz urządzenie pełniące rolę hosta:

```mermaid
flowchart LR
    C1["Kamera Android 1..9<br/>(AddCam 2: NADAJĘ)"] -->|"LAN / Hotspot / Mesh<br/>TCP 59200-59204"| HUB["Opcja A: Telefon HOST<br/>(AddCam 2 Studio)<br/>HTTP 8888 / 8080"]
    HUB -->|"MJPEG / JPEG / WAV<br/>(Offline LAN)"| TV["LG webOS TV<br/>(AddCamLGTV .ipk)"]
    HUB -->|"Panel WWW<br/>(EN / DE / PL)"| BR["Dowolny Smart TV / Przeglądarka"]
    C1 -->|"USB (ADB) lub lokalne Wi-Fi<br/>TCP 59200-59203"| WIN["Opcja B: Host Windows<br/>(AddCam.exe)"]
    WIN -->|"MP4 + AAC"| DISK["~/Videos/AddCam"]
    C1 -.->|"Opcja C (opcjonalna):<br/>Relay WebSocket (LTE/5G)"| RELAY["Internet Relay<br/>(zdalne kamery)"]
```

| Tryb | Urządzenie Hosta | Wymaga internetu? | Używane porty | Najlepszy do |
| :--- | :--- | :---: | :--- | :--- |
| **Opcja A — Telefon Host** | Telefon Android w trybie `HOST` | **Nie (100% offline)** | `8888` / `8080` (WWW TV i MJPEG), `59204` (Mesh) | Sieć domowa, podgląd na Smart TV, garaż, niania |
| **Opcja B — Host Windows** | Komputer Windows 10/11 z `AddCam.exe` | **Nie (100% offline)** | `59200` (Wideo), `59201` (Audio), `59202` (UDP Beacon), `59203` (Sterowanie) | Stanowisko na biurku, nagrywanie wielu kamer USB + Wi-Fi |
| **Opcja C — Relay GSM/LTE** | Opcjonalny serwer WebSocket | Tak (opcjonalnie) | Własny adres `wss://` | Odległe kamery na osobnych kartach SIM |

---

## Składniki projektu i funkcje

### 1. Aplikacja Android — `android-addcam2/` (`AddCam 2 v2.3`)
- **Trzy tryby w jednym pliku APK:** `HOST (Reżyserka 3×33%)`, `NADAJĘ` (kamera) oraz `ODBIERAM` (pojedynczy monitor).
- **Łańcuch Mesh Relay (Sloty 1–9):** łączenie telefonów przez Wi-Fi Direct / P2P poza zasięgiem routera.
- **Wbudowany serwer TV (`TvStudioWebServer`):** strumień MJPEG/JPEG + audio WAV na portach `8888` i `8080`, bramka PIN, zmiana układu (`2x2`, `3x3`, `3 Kol`, `Panorama`) i przełącznik **`EN / DE / PL`**.
- **Nagrywanie w pętli i detekcja ruchu:** segmenty MP4+AAC po 2 min (pamięć wewnętrzna lub MicroSD), opcja nagrywania tylko po ruchu, znak czasu oraz wbudowana galeria nagrań.
- **Auto-parowanie BLE i bezpieczeństwo:** 6-cyfrowy PIN klastra, opcjonalne szyfrowanie klatek AES-128-GCM, auto-start po restarcie i usługa pierwszego planu dla Androida 12–17.
- **Stylistyka Federal Standard Blue** z przełącznikiem **`EN | DE | PL`** na ekranie startowym oraz w Ustawieniach Klastra.

### 2. Aplikacja LG webOS TV — `lg-webos-tv/` (`AddCamLGTV v1.1.0`)
- **Zero zapisanych prywatnych adresów IP:** aplikacja sama wykrywa podsieć TV przez `luna://com.webos.service.connectionmanager/getStatus`, zapamiętuje ostatniego hosta w `localStorage` i udostępnia pole **ręcznego wpisania IP Hosta** wygodne dla pilota Magic Remote.
- **Ochrona przed wygaszaczem OLED:** utrzymuje podgląd na żywo bez usypiania telewizora.
- **Skróty pilota Magic Remote:**
  - `NIEBIESKI / OK / Enter / Play` — zmiana układu (3 kolumny, Panorama, Pełny ekran)
  - `ZIELONY` — obrót aktywnej kamery o 90°
  - `ŻÓŁTY` — wyciszenie / odsłuch audio
  - `1–3` — wybór kanału audio
  - `CZERWONY` — ponowne skanowanie sieci lokalnej
- **Radar i HUD w kolorach Federal Standard Blue** z przełącznikiem języka **`EN | DE | PL`**.

### 3. Host na Windows — `windows-host/` (`AddCam Studio` / `AddCam.exe`)
- **Jeden samodzielny plik (`AddCam.exe`):** obsługuje wiele telefonów Android jednocześnie po **kablu USB (automatyczny tunel ADB)** i przez **lokalne Wi-Fi / hotspot** (UDP Beacon + skaner podsieci).
- **Telemetria i zdalne sterowanie:** poziom baterii, ładowanie, stan ekranu, FPS, zmiana aparatu (przód/tył), latarka, obrót o 90° i wygaszanie ekranu telefonu.
- **Nagrywanie MP4 + AAC:** lokalny zapis wideo z dźwiękiem do `%USERPROFILE%\Videos\AddCam` przy użyciu wbudowanego FFmpeg.
- **Interfejs Federal Standard Blue** z klikalnym przełącznikiem **`EN | DE | PL`** zapisywanym w `~/.addcam_studio.json`.

---

## Zrzuty ekranu

### Android — `AddCam 2` (`1084×2412`, Nothing Phone 2a)

| Ekran główny (EN) | Ekran główny (DE) | Ekran główny (PL) |
| :---: | :---: | :---: |
| ![AddCam 2 Ekran EN](docs/android_home_en.png) | ![AddCam 2 Ekran DE](docs/android_home_de.png) | ![AddCam 2 Ekran PL](docs/android_home_pl.png) |

| Ustawienia Klastra (EN) | Studio HOST na żywo (EN) |
| :---: | :---: |
| ![AddCam 2 Ustawienia EN](docs/android_settings_en.png) | ![AddCam 2 Host Studio EN](docs/android_host_studio_en.png) |

### LG webOS TV — `AddCamLGTV` (`1920×1080`, OLED55C12LA)

| Radar TV (EN) | Radar TV (DE) | Radar TV (PL) |
| :---: | :---: | :---: |
| ![LG TV Radar EN](docs/lgtv_radar_en.png) | ![LG TV Radar DE](docs/lgtv_radar_de.png) | ![LG TV Radar PL](docs/lgtv_radar_pl.png) |

### Host Windows — `AddCam Studio` (`1280×800`)

| Host Windows (EN) | Host Windows (DE) | Host Windows (PL) |
| :---: | :---: | :---: |
| ![Windows Studio EN](docs/windows_studio_en.png) | ![Windows Studio DE](docs/windows_studio_de.png) | ![Windows Studio PL](docs/windows_studio_pl.png) |

---

## Instrukcja instalacji

### Android (`AddCam 2`)
1. Pobierz plik `addcam2-debug.apk` z [najnowszego wydania](https://github.com/ostrowto/addcam2-suite/releases/latest) na każdy telefon.
2. Zezwól na instalację z nieznanych źródeł i zainstaluj APK.
3. Nadaj uprawnienia: **Aparat**, **Mikrofon**, **Powiadomienia** oraz **Urządzenia w pobliżu / Lokalizacja** (wymagane do lokalnego wykrywania Wi-Fi / BLE).
4. Na jednym telefonie uruchom tryb **`HOST`** (Opcja A: lokalne Wi-Fi lub Opcja B: Hotspot HUBA), a na pozostałych tryb **`NADAJĘ`**.

### Telewizor LG webOS (`AddCamLGTV`)
1. Zainstaluj oficjalną aplikację **Developer Mode** z LG Content Store i włącz **Dev Mode Status** oraz **Key Server**.
2. Pobierz plik `com.antigravity.addcamlgtv_1.1.0_all.ipk` z [najnowszego wydania](https://github.com/ostrowto/addcam2-suite/releases/latest).
3. Zainstaluj pakiet przez **webOS Dev Manager** (GUI) lub CLI (`ares-setup-device`, następnie `ares-install -d <nazwa-tv> com.antigravity.addcamlgtv_1.1.0_all.ipk`).
4. Uruchom **AddCamLGTV** na telewizorze, gdy telefon z włączonym trybem `HOST` działa w tej samej sieci lokalnej.

> Na telewizorach bez Developer Mode (Samsung Tizen, Android TV lub dowolna przeglądarka) wystarczy otworzyć adres `http://<ip-hosta>:8888`.

### Host Windows (`AddCam.exe`)
1. Pobierz **`AddCam.exe`** z [najnowszego wydania](https://github.com/ostrowto/addcam2-suite/releases/latest) i uruchom go (nie trzeba instalować Pythona).
2. Podłącz telefony **kablem USB** (z włączonym debugowaniem USB — `adb.exe` jest wykrywany automatycznie) albo w **tej samej sieci Wi-Fi / hotspocie**.
3. Kliknij **`WI-FI / HOTSPOT (LAN)`**, aby przeskanować sieć, lub naciśnij **`I`**, aby ręcznie wpisać adres IP telefonu.
4. Nagrania MP4 zapisują się w `%USERPROFILE%\Videos\AddCam`.

---

## Budowanie ze źródeł

```bash
# 1. APK Android
cd android-addcam2
./gradlew :addcam2:assembleDebug

# 2. Pakiet IPK na LG webOS (czysty Python)
cd ../lg-webos-tv
python build_ipk.py

# 3. Plik wykonywalny Windows EXE
cd ../windows-host
pip install -r requirements.txt
python -m PyInstaller AddCam.spec --clean --noconfirm
```

---

## Przetestowany sprzęt

Wszystkie elementy tego wydania zostały zbudowane, zainstalowane i sprawdzone bezpośrednio na poniższych urządzeniach:

| Platforma | Urządzenie / Model | System / Firmware | Zakres testów |
| :--- | :--- | :--- | :--- |
| **Android** | Nothing Phone (2a) (`A142`) | Android 17 (API 37) | Instalacja APK, przełączanie EN/DE/PL, Ustawienia, Studio HOST, zrzuty ekranu |
| **Android** | Samsung Galaxy S20 FE 5G (`SM-G781B`) | Android 13 (API 33) | Instalacja APK i uruchomienie |
| **Android** | Samsung Galaxy A21s (`SM-A217F`) | Android 12 (API 31) | Instalacja APK i uruchomienie |
| **LG webOS TV** | LG OLED C1 55" (`OLED55C12LA`) | webOS `6.5.3` (`6.5.3-47`), FW `03.53.45` (3 GB RAM / 8 GB) | Instalacja IPK, uruchomienie, zrzuty ekranu z TV przez CDP (EN/DE/PL) |
| **Komputer PC** | Windows 11 (64-bit) | Python `3.13.17`, PyInstaller `6.13.0` | Budowa samodzielnego `AddCam.exe` i render podglądu EN/DE/PL |

---

## Prywatność i bezpieczeństwo

- Zero zaszytych prywatnych adresów IP, numerów seryjnych urządzeń, adresów MAC czy kluczy SSH w kodzie źródłowym, plikach binarnych i zrzutach ekranu.
- Praca w sieci lokalnej utrzymuje obraz i dźwięk wyłącznie w obrębie własnego LAN lub hotspotu.
- Opcjonalne zabezpieczenie **6-cyfrowym PIN-em** dla panelu WWW TV i kanału sterowania oraz opcjonalne szyfrowanie klatek **AES-128-GCM**.

## Licencja

Licencja MIT — zobacz [LICENSE](LICENSE).
