[EN](README.md) | [DE](README.de.md) | **PL**

# AddCam 2 Suite (Android + LG webOS TV + Host Windows + Lokalny Host Web)

**System wielokamerowego monitoringu i reżyserii działający w trybie offline-first**, utrzymany w stylistyce **Federal Standard Blue**, z przełączaniem języka **EN / DE / PL** na żywo we wszystkich aplikacjach. Połącz nawet **9 telefonów Android** jako kamery i oglądaj je na **telefonie hosta**, na **komputerze Windows (`AddCam.exe`)**, przez **lokalny host WWW offline (`AddCam.exe --web`, `AddCamWeb.exe` lub Linux `systemd`)** albo na **telewizorze LG webOS (`AddCamLGTV`)** — **bez internetu, bez chmury i bez abonamentu**.

> **Do pobrania:** Gotowe pliki binarne w [**najnowszym wydaniu na GitHubie (`v2.4.1`)**](https://github.com/ostrowto/addcam2-suite/releases/latest):
> - **`addcam2-debug.apk`** — aplikacja Android (`v2.4`, Host / Kamera / Monitor)
> - **`com.antigravity.addcamlgtv_1.1.0_all.ipk`** — aplikacja na telewizor LG webOS (`v1.1.0`)
> - **`AddCam.exe`** — host desktopowy na Windows 10/11 **z wbudowanym trybem `--web` i przyciskiem `WEB :8888`**
> - **`AddCamWeb.exe`** — osobny, samodzielny host WWW Flask (bez okna desktopowego, nie wymaga Pythona)

---

## Jak działa bez internetu (tryb lokalny)

Cały obraz i dźwięk krążą wyłącznie w **lokalnej sieci Wi-Fi**, przez **hotspot z telefonu** albo po **kablu USB (ADB)**. Sam wybierasz urządzenie pełniące rolę hosta:

```mermaid
flowchart LR
    C1["Kamera Android 1..9<br/>(AddCam 2: NADAJĘ)"] -->|"LAN / Hotspot / Mesh<br/>TCP 59200-59204"| HUB["Opcja A: Telefon HOST<br/>(AddCam 2 Studio)<br/>HTTP 8888 / 8080"]
    C1 -->|"USB (ADB) lub lokalne Wi-Fi<br/>TCP 59200-59203"| WIN["Opcja B1: Host Windows Desktop<br/>(AddCam.exe + WEB :8888)"]
    C1 -->|"USB (ADB) lub lokalne Wi-Fi<br/>TCP 59200-59203"| WEB["Opcja B2: Lokalny Host Web<br/>(AddCam.exe --web / AddCamWeb.exe<br/>/ Linux addcam-web.service)<br/>HTTP :8888"]
    HUB -->|"MJPEG / JPEG / WAV<br/>(Offline LAN)"| TV["LG webOS TV<br/>(AddCamLGTV .ipk)"]
    WEB -->|"MJPEG / JPEG / WAV<br/>(CORS *)"| TV
    HUB -->|"Panel WWW<br/>(EN / DE / PL)"| BR["Dowolna przeglądarka / Smart TV / Tablet"]
    WEB -->|"Panel Web + Odtwarzacz MP4<br/>(EN / DE / PL + opcjonalny PIN)"| BR
    WIN -->|"MP4 + AAC"| DISK["~/Videos/AddCam"]
    WEB -->|"MP4 + AAC"| DISK
    C1 -.->|"Opcja C (opcjonalna):<br/>Relay WebSocket (LTE/5G)"| RELAY["Internet Relay<br/>(zdalne kamery)"]
```

| Tryb | Urządzenie Hosta | Wymaga internetu? | Używane porty | Najlepszy do |
| :--- | :--- | :---: | :--- | :--- |
| **Opcja A — Telefon Host** | Telefon Android w trybie `HOST` | **Nie (100% offline)** | `8888` / `8080` (WWW TV i MJPEG), `59204` (Mesh) | Sieć domowa, podgląd na Smart TV, garaż, niania |
| **Opcja B1 — Host Desktop** | Komputer Windows 10/11 z `AddCam.exe` | **Nie (100% offline)** | `59200`–`59203` (+ opcjonalny `8888` przez `WEB :8888`) | Stanowisko na biurku, nagrywanie wielu kamer USB + Wi-Fi |
| **Opcja B2 — Lokalny Host Web** | Windows (`AddCam.exe --web` / `AddCamWeb.exe`) lub Linux / Orange Pi / Raspberry Pi (`systemd`) | **Nie (100% offline)** | `8888` (panel Flask, MJPEG, WAV, odtwarzacz MP4, API) + `59200`–`59203` | Serwer w tle, podgląd z telefonu/tabletu/TV, archiwum MP4 |
| **Opcja C — Relay GSM/LTE** | Opcjonalny serwer WebSocket | Tak (opcjonalnie) | Własny adres `wss://` | Odległe kamery na osobnych kartach SIM |

---

## Składniki projektu i funkcje

### 1. Aplikacja Android — `android-addcam2/` (`AddCam 2 v2.4`)
- **Trzy tryby w jednym pliku APK:** `HOST (Reżyserka 3×33%)`, `NADAJĘ` (kamera) oraz `ODBIERAM` (pojedynczy monitor).
- **Łańcuch Mesh Relay (Sloty 1–9):** łączenie telefonów przez Wi-Fi Direct / P2P poza zasięgiem routera.
- **Wbudowany serwer TV (`TvStudioWebServer`):** strumień MJPEG/JPEG + audio WAV na portach `8888` i `8080`, bramka PIN, zmiana układu (`2x2`, `3x3`, `3 Kol`, `Panorama`) i przełącznik **`EN / DE / PL`**.
- **Nagrywanie w pętli i detekcja ruchu:** segmenty MP4+AAC po 2 min (pamięć wewnętrzna lub MicroSD), opcja nagrywania tylko po ruchu, znak czasu oraz wbudowana galeria nagrań.
- **Auto-parowanie BLE i bezpieczeństwo:** 6-cyfrowy PIN klastra, opcjonalne szyfrowanie klatek AES-128-GCM, auto-start po restarcie i usługa pierwszego planu dla Androida 12–17.
- **Stylistyka Federal Standard Blue** z przełącznikiem **`EN | DE | PL`** na ekranie startowym oraz w Ustawieniach Klastra.

### 2. Aplikacja LG webOS TV — `lg-webos-tv/` (`AddCamLGTV v1.1.0`)
- **Współpracuje zarówno z telefonem HOST, jak i z hostem WWW na PC/Linux** (`/stream`, `/frame.jpg`, `/audio.wav`, `/set_layout`, `/rotate`, `/api/status`, CORS `*`).
- **Zero zapisanych prywatnych adresów IP:** aplikacja sama wykrywa podsieć TV przez `luna://com.webos.service.connectionmanager/getStatus`, zapamiętuje ostatniego hosta w `localStorage` i udostępnia pole **ręcznego wpisania IP Hosta** wygodne dla pilota Magic Remote.
- **Ochrona przed wygaszaczem OLED:** utrzymuje podgląd na żywo bez usypiania telewizora.
- **Skróty pilota Magic Remote:**
  - `NIEBIESKI / OK / Enter / Play` — zmiana układu (3 kolumny, Panorama, Pełny ekran)
  - `ZIELONY` — obrót aktywnej kamery o 90°
  - `ŻÓŁTY` — wyciszenie / odsłuch audio
  - `1–3` — wybór kanału audio
  - `CZERWONY` — ponowne skanowanie sieci lokalnej
- **Radar i HUD w kolorach Federal Standard Blue** z przełącznikiem języka **`EN | DE | PL`**.

### 3. Host Desktopowy na Windows — `windows-host/` (`AddCam Studio` / `AddCam.exe`)
- **Jeden samodzielny plik (`AddCam.exe`):** obsługuje wiele telefonów Android jednocześnie po **kablu USB (automatyczny tunel ADB)** i przez **lokalne Wi-Fi / hotspot** (UDP Beacon + skaner podsieci).
- **Wbudowany tryb Web (`WEB :8888` oraz flaga `--web`):** kliknij **`WEB :8888`** na dolnym pasku, aby włączyć panel Flask na żywo współdzielący podłączone kamery, albo uruchom bez okna przez `AddCam.exe --web`.
- **Telemetria i zdalne sterowanie:** poziom baterii, ładowanie, stan ekranu, FPS, zmiana aparatu (przód/tył), latarka, obrót o 90° i wygaszanie ekranu telefonu.
- **Nagrywanie MP4 + AAC:** lokalny zapis wideo z dźwiękiem do `%USERPROFILE%\Videos\AddCam` przy użyciu wbudowanego FFmpeg.
- **Interfejs Federal Standard Blue** z klikalnym przełącznikiem **`EN | DE | PL`** zapisywanym w `~/.addcam_studio.json`.

### 4. Lokalny Host WWW Offline — `web-host/` (`AddCamWeb.exe` / `web_server.py` / `addcam-web.service`)
- **Dwa sposoby uruchamiania:** jako wbudowany tryb w **`AddCam.exe --web`** / przycisk **`WEB :8888`** albo całkowicie osobno jako **`AddCamWeb.exe`** (Windows) lub **`python3 web_server.py`** (Linux / Orange Pi / Raspberry Pi).
- **Panel Flask w 100% offline (`http://localhost:8888` / `http://<ip-hosta>:8888`):** podgląd MJPEG na żywo, zmiana układu (`2x2`, `3x3`, `3 Kolumny`, `Panorama`, `Pojedyncza`), telemetria i sterowanie kamerą (`NAGRAJ`, `KAM`, `LATARKA`, `OBRÓT`, `EKRAN`, `ROZŁĄCZ`), skan LAN/USB oraz ręczne wpisanie IP.
- **Nagrywanie MP4 + AAC na dysku hosta i galeria WWW:** uruchamiaj i zatrzymuj nagrywanie prosto z przeglądarki, zapisuj pliki MP4+AAC lokalnie oraz **odtwarzaj, pobieraj i usuwaj** je w wbudowanym oknie HTML5 (`/api/recordings`, `/recordings/<filename>`).
- **Opcjonalna ochrona 6-cyfrowym PIN-em:** flaga `--pin 123456` lub zmienna `ADDCAM_PIN=123456` blokuje panel WWW, strumienie i API (`?pin=`, nagłówek `X-AddCam-Pin` lub cookie HTTP-only).
- **Pełna zgodność z `AddCamLGTV`:** udostępnia `/stream`, `/frame.jpg`, `/audio.wav?ch=N`, `/set_layout`, `/rotate`, `/api/status` z `Access-Control-Allow-Origin: *`.
- **Gotowa usługa Linux `systemd`:** plik `web-host/addcam-web.service` pozwala uruchomić serwer w tle na Orange Pi, Raspberry Pi lub dowolnym minikomputerze z Linuxem.
- **Responsywny interfejs Federal Standard Blue** z przełącznikiem języka **`EN | DE | PL`**.

---

## Zrzuty ekranu

### Android — `AddCam 2` (`1084×2412`, Nothing Phone 2a)

| Ekran główny (EN) | Ekran główny (DE) | Ekran główny (PL) |
| :---: | :---: | :---: |
| ![AddCam 2 Ekran EN](docs/android_home_en.png) | ![AddCam 2 Ekran DE](docs/android_home_de.png) | ![AddCam 2 Ekran PL](docs/android_home_pl.png) |

| Ustawienia Klastra (EN) | Studio HOST na żywo (EN) |
| :---: | :---: |
| ![AddCam 2 Ustawienia EN](docs/android_settings_en.png) | ![AddCam 2 Host Studio EN](docs/android_host_studio_en.png) |

#### Widok poziomy (`2412×1084`, Nothing Phone 2a)

| Ekran główny poziomo (EN) | Ekran główny poziomo (DE) | Ekran główny poziomo (PL) |
| :---: | :---: | :---: |
| ![AddCam 2 Poziomo EN](docs/android_home_land_en.png) | ![AddCam 2 Poziomo DE](docs/android_home_land_de.png) | ![AddCam 2 Poziomo PL](docs/android_home_land_pl.png) |

| Okno wyboru trybu sieciowego HUBA (poziomo EN) |
| :---: |
| ![AddCam 2 Dialog HUB Poziomo EN](docs/android_hub_dialog_land_en.png) |

### LG webOS TV — `AddCamLGTV` (`1920×1080`, OLED55C12LA)

| Radar TV (EN) | Radar TV (DE) | Radar TV (PL) |
| :---: | :---: | :---: |
| ![LG TV Radar EN](docs/lgtv_radar_en.png) | ![LG TV Radar DE](docs/lgtv_radar_de.png) | ![LG TV Radar PL](docs/lgtv_radar_pl.png) |

### Host Desktopowy Windows — `AddCam Studio` (`1280×800`)

| Host Windows (EN) | Host Windows (DE) | Host Windows (PL) |
| :---: | :---: | :---: |
| ![Windows Studio EN](docs/windows_studio_en.png) | ![Windows Studio DE](docs/windows_studio_de.png) | ![Windows Studio PL](docs/windows_studio_pl.png) |

### Lokalny Host WWW Offline — `http://localhost:8888` (`1280×820`)

| Host Web (EN) | Host Web (DE) | Host Web (PL) |
| :---: | :---: | :---: |
| ![Web Host EN](docs/web_host_en.png) | ![Web Host DE](docs/web_host_de.png) | ![Web Host PL](docs/web_host_pl.png) |

---

## Instrukcja instalacji i uruchamiania

### Android (`AddCam 2`)
1. Pobierz plik `addcam2-debug.apk` z [najnowszego wydania](https://github.com/ostrowto/addcam2-suite/releases/latest) na każdy telefon.
2. Zezwól na instalację z nieznanych źródeł i zainstaluj APK.
3. Nadaj uprawnienia: **Aparat**, **Mikrofon**, **Powiadomienia** oraz **Urządzenia w pobliżu / Lokalizacja** (wymagane do lokalnego wykrywania Wi-Fi / BLE).
4. Na jednym telefonie uruchom tryb **`HOST`** (Opcja A: lokalne Wi-Fi lub Opcja B: Hotspot HUBA), a na pozostałych tryb **`NADAJĘ`**.

### Telewizor LG webOS (`AddCamLGTV`)
1. Zainstaluj oficjalną aplikację **Developer Mode** z LG Content Store i włącz **Dev Mode Status** oraz **Key Server**.
2. Pobierz plik `com.antigravity.addcamlgtv_1.1.0_all.ipk` z [najnowszego wydania](https://github.com/ostrowto/addcam2-suite/releases/latest).
3. Zainstaluj pakiet przez **webOS Dev Manager** (GUI) lub CLI (`ares-setup-device`, następnie `ares-install -d <nazwa-tv> com.antigravity.addcamlgtv_1.1.0_all.ipk`).
4. Uruchom **AddCamLGTV** na telewizorze, gdy telefon z włączonym trybem `HOST` **lub** host WWW na PC/Linux (`:8888`) działa w tej samej sieci lokalnej.

> Na telewizorach bez Developer Mode (Samsung Tizen, Android TV lub dowolna przeglądarka) wystarczy otworzyć adres `http://<ip-hosta>:8888`.

### Host Desktopowy Windows (`AddCam.exe`)
1. Pobierz **`AddCam.exe`** z [najnowszego wydania](https://github.com/ostrowto/addcam2-suite/releases/latest) i uruchom go (nie trzeba instalować Pythona).
2. Podłącz telefony **kablem USB** (z włączonym debugowaniem USB — `adb.exe` jest wykrywany automatycznie) albo w **tej samej sieci Wi-Fi / hotspocie**.
3. Kliknij **`WI-FI / HOTSPOT (LAN)`**, aby przeskanować sieć, lub naciśnij **`I`**, aby ręcznie wpisać adres IP telefonu.
4. Kliknij **`WEB :8888`** na dolnym pasku, aby otworzyć panel na żywo pod adresem `http://127.0.0.1:8888` (i udostępnić go w sieci LAN dla telefonów, tabletów i Smart TV).
5. Nagrania MP4 zapisują się w `%USERPROFILE%\Videos\AddCam`.

### Lokalny Host WWW (`AddCam.exe --web` / `AddCamWeb.exe`)

```powershell
# Opcja 1: Osobny host WWW (Windows EXE)
.\AddCamWeb.exe

# Opcja 2: Tryb Web bez okna w AddCam.exe
.\AddCam.exe --web

# Z własnym portem, opcjonalnym PIN-em 6-cyfrowym, folderem nagrań i bez auto-otwierania przeglądarki:
.\AddCamWeb.exe --port 8888 --pin 123456 --recordings D:\Nagrania --no-browser
```

| Flaga CLI | Zmienna środowiskowa | Domyślnie | Opis |
| :--- | :--- | :--- | :--- |
| `--web` | — | wył. | (tylko `AddCam.exe`) Uruchamia lokalny serwer WWW Flask bez okna GUI |
| `--host` | `ADDCAM_HOST` | `0.0.0.0` | Interfejs sieciowy (`127.0.0.1` tylko dla tego komputera) |
| `--port` | `ADDCAM_PORT` | `8888` | Port HTTP dla panelu, strumienia, audio i API |
| `--pin` | `ADDCAM_PIN` | *(wył.)* | Opcjonalny PIN blokujący panel WWW, strumienie i nagrania |
| `--recordings` | `ADDCAM_RECORDINGS_DIR` | `~/Videos/AddCam` | Folder zapisu nagrań MP4 + AAC |
| `--no-browser` | — | wył. | Nie otwiera automatycznie przeglądarki przy starcie |

### Linux / Orange Pi / Raspberry Pi (`systemd`)

```bash
cd web-host
python3 -m pip install -r requirements.txt
sudo cp addcam-web.service /etc/systemd/system/
# Ustaw User, WorkingDirectory, ExecStart oraz opcjonalnie ADDCAM_PIN w pliku usługi
sudo systemctl daemon-reload
sudo systemctl enable --now addcam-web.service
sudo systemctl status addcam-web.service
```

---

## Budowanie ze źródeł

```bash
# 1. APK Android
cd android-addcam2
./gradlew :addcam2:assembleDebug

# 2. Pakiet IPK na LG webOS (czysty Python)
cd ../lg-webos-tv
python build_ipk.py

# 3. Windows Desktop Host EXE (z wbudowanym trybem --web)
cd ../windows-host
pip install -r requirements.txt
python -m PyInstaller AddCam.spec --clean --noconfirm

# 4. Osobny Lokalny Host WWW EXE
cd ../web-host
pip install -r requirements.txt
python -m PyInstaller AddCamWeb.spec --clean --noconfirm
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
| **Komputer PC** | Windows 11 (64-bit) | Python `3.13.17`, PyInstaller `6.13.0`, Flask `3.1.3` | `AddCam.exe` (GUI + `--web`), `AddCamWeb.exe`, testy API/CORS/PIN/traversal, zrzuty WWW i desktopu EN/DE/PL |

---

## Prywatność i bezpieczeństwo

- Zero zaszytych prywatnych adresów IP, numerów seryjnych urządzeń, adresów MAC czy kluczy SSH w kodzie źródłowym, plikach binarnych i zrzutach ekranu.
- Praca w sieci lokalnej utrzymuje obraz i dźwięk wyłącznie w obrębie własnego LAN lub hotspotu.
- Opcjonalne zabezpieczenie **6-cyfrowym PIN-em** dla panelu WWW TV oraz hosta PC/Linux (oraz walidacja ścieżek `/recordings/<filename>` i opcjonalne szyfrowanie klatek **AES-128-GCM** na Androidzie).

## Licencja

Licencja MIT — zobacz [LICENSE](LICENSE).
