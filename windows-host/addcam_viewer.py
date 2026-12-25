#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
AddCam Studio - Offline Multi-Camera Command Center (Windows Host)
Supports multiple Android phones simultaneously over USB (ADB) and local Wi-Fi / Hotspot
with zero internet requirement, A/V MP4 recording, remote camera/torch/screen control,
battery telemetry, Federal Standard Blue UI, and live EN / DE / PL switching.
"""

import argparse
import concurrent.futures
import json
import locale
import math
import os
import shutil
import socket
import struct
import subprocess
import sys
import threading
import time
import wave
import webbrowser

import cv2
import numpy as np

# Federal Standard Blue palette in OpenCV BGR order
C_BG_DEEP = (114, 68, 0)        # #004472
C_BG_DARK = (84, 50, 0)         # #003254
C_WELL = (103, 66, 15)          # #0F4267
C_CARD = (141, 86, 9)           # #09568D
C_RAISED = (158, 100, 13)       # #0D649E
C_BORDER = (165, 107, 59)       # #3B6BA5
C_CYAN = (199, 144, 0)          # #0090C7
C_CYAN_LIGHT = (213, 173, 71)   # #47ADD5
C_ACTION = (177, 101, 0)        # #0065B1
C_TEXT = (255, 251, 246)        # #F6FBFF
C_TEXT_SOFT = (250, 233, 214)   # #D6E9FA
C_TEXT_MUTED = (214, 177, 142)  # #8EB1D6
C_OK = (155, 245, 44)           # #2CF59B
C_GOLD = (0, 204, 255)          # #FFCC00
C_RED = (52, 41, 227)           # #E32934

PORT_VIDEO = 59200
PORT_AUDIO = 59201
PORT_BEACON = 59202
PORT_CONTROL = 59203

CREATE_NO_WINDOW = 0x08000000 if sys.platform == "win32" else 0
CONFIG_PATH = os.path.join(os.path.expanduser("~"), ".addcam_studio.json")
RECORDINGS_DIR = os.path.join(os.path.expanduser("~"), "Videos", "AddCam")
os.makedirs(RECORDINGS_DIR, exist_ok=True)

# ASCII-safe strings for crisp OpenCV font rendering across EN / DE / PL
I18N = {
    "EN": {
        "win_title": "AddCam Studio - Multi-Camera Command Center",
        "subtitle": "Offline Multi-Camera Command Center (Wi-Fi + USB)",
        "usb_title": "USB CABLE (ADB)",
        "usb_sub": "Automatic tunnel active",
        "wifi_title": "WI-FI / HOTSPOT (LAN)",
        "wifi_idle": "CLICK TO SCAN LOCAL WI-FI",
        "wifi_scan": "SCANNING SUBNET...",
        "ip_btn": "[+] ENTER PHONE IP (Key I)",
        "tip": "Tip: phone IP is shown at the top of the AddCam 2 screen (offline LAN / hotspot).",
        "ports_info": "Ports: 59200 Video | 59201 Audio | 59202 Beacon | 59203 Ctrl",
        "dialog_title": "AddCam Studio - Wi-Fi Connect",
        "dialog_prompt": "Enter the phone IP address shown on the phone screen (same LAN or hotspot):",
        "batt": "BATT",
        "chg": "CHG",
        "scr_off": "SCR:OFF",
        "scr_on": "SCR:ON",
        "connecting": "Connecting...",
        "btn_rec": "REC",
        "btn_stop": "STOP",
        "btn_listen": "AUDIO",
        "btn_mute": "MUTE",
        "btn_cam": "CAM",
        "btn_torch": "TORCH",
        "btn_rot": "ROT",
        "btn_scr": "SCR",
        "open_dir": "OPEN RECORDINGS",
        "web_btn": "WEB :8888",
        "web_on": "WEB LIVE :8888",
        "hint": "[1-4] Sel | [R] Rec | [M] Audio | [C] Cam | [L] Torch | [S] Scr | [O] Rot | [W] Scan | [I] IP | [Q] Quit",
    },
    "DE": {
        "win_title": "AddCam Studio - Mehrkamera-Leitstelle",
        "subtitle": "Offline Mehrkamera-Leitstelle (WLAN + USB)",
        "usb_title": "USB-KABEL (ADB)",
        "usb_sub": "Automatischer Tunnel aktiv",
        "wifi_title": "WLAN / HOTSPOT (LAN)",
        "wifi_idle": "KLICKEN FUER WLAN-SCAN",
        "wifi_scan": "SCANNE SUBNETZ...",
        "ip_btn": "[+] TELEFON-IP EINGEBEN (Taste I)",
        "tip": "Tipp: Die Telefon-IP steht oben in der AddCam 2 App (Offline-LAN / Hotspot).",
        "ports_info": "Ports: 59200 Video | 59201 Audio | 59202 Beacon | 59203 Ctrl",
        "dialog_title": "AddCam Studio - WLAN verbinden",
        "dialog_prompt": "Telefon-IP aus der AddCam 2 App eingeben (gleiches LAN oder Hotspot):",
        "batt": "AKKU",
        "chg": "LADT",
        "scr_off": "DISP:AUS",
        "scr_on": "DISP:AN",
        "connecting": "Verbinde...",
        "btn_rec": "AUFN",
        "btn_stop": "STOP",
        "btn_listen": "TON",
        "btn_mute": "STUMM",
        "btn_cam": "KAM",
        "btn_torch": "LICHT",
        "btn_rot": "DREH",
        "btn_scr": "DISP",
        "open_dir": "AUFNAHMEN OEFFNEN",
        "web_btn": "WEB :8888",
        "web_on": "WEB AKTIV :8888",
        "hint": "[1-4] Wahl | [R] Aufn | [M] Ton | [C] Kam | [L] Licht | [S] Disp | [O] Dreh | [W] Scan | [I] IP | [Q] Ende",
    },
    "PL": {
        "win_title": "AddCam Studio - Wielokamerowe Centrum",
        "subtitle": "Centrum Dowodzenia Offline (Wi-Fi + USB)",
        "usb_title": "KABEL USB (ADB)",
        "usb_sub": "Automatyczny tunel aktywny",
        "wifi_title": "WI-FI / HOTSPOT (LAN)",
        "wifi_idle": "KLIKNIJ ABY SKANOWAC WI-FI",
        "wifi_scan": "SKANOWANIE SIECI...",
        "ip_btn": "[+] WPISZ IP TELEFONU (Klawisz I)",
        "tip": "Wskazowka: adres IP widoczny jest na gorze ekranu AddCam 2 (offline LAN / hotspot).",
        "ports_info": "Porty: 59200 Wideo | 59201 Audio | 59202 Beacon | 59203 Ctrl",
        "dialog_title": "AddCam Studio - Polaczenie Wi-Fi",
        "dialog_prompt": "Wprowadz adres IP widoczny na ekranie telefonu (ta sama siec LAN lub hotspot):",
        "batt": "BAT",
        "chg": "LAD",
        "scr_off": "EKR:OFF",
        "scr_on": "EKR:ON",
        "connecting": "Laczenie...",
        "btn_rec": "NAGRAJ",
        "btn_stop": "STOP",
        "btn_listen": "AUDIO",
        "btn_mute": "WYCISZ",
        "btn_cam": "KAM",
        "btn_torch": "LATARKA",
        "btn_rot": "OBROT",
        "btn_scr": "EKRAN",
        "open_dir": "FOLDER NAGRAN",
        "web_btn": "WEB :8888",
        "web_on": "WEB LIVE :8888",
        "hint": "[1-4] Wyb | [R] Nag | [M] Audio | [C] Kam | [L] Lat | [S] Ekr | [O] Obr | [W] Skan | [I] IP | [Q] Wyjdz",
    },
}


def load_config():
    try:
        if os.path.isfile(CONFIG_PATH):
            with open(CONFIG_PATH, "r", encoding="utf-8") as fp:
                return json.load(fp)
    except Exception:
        pass
    return {}


def save_config(cfg):
    try:
        with open(CONFIG_PATH, "w", encoding="utf-8") as fp:
            json.dump(cfg, fp, indent=2)
    except Exception:
        pass


def detect_default_lang():
    cfg = load_config()
    saved = str(cfg.get("lang", "")).upper()
    if saved in I18N:
        return saved
    try:
        sys_loc = (locale.getdefaultlocale()[0] or "").lower()
    except Exception:
        sys_loc = ""
    if sys_loc.startswith("pl"):
        return "PL"
    if sys_loc.startswith("de"):
        return "DE"
    return "EN"


def find_adb():
    if hasattr(sys, "_MEIPASS"):
        p = os.path.join(sys._MEIPASS, "adb.exe")
        if os.path.isfile(p):
            return p
    base_dir = os.path.dirname(os.path.abspath(sys.argv[0]))
    p = os.path.join(base_dir, "adb.exe")
    if os.path.isfile(p):
        return p
    sdk_adb = os.path.expandvars(r"%LOCALAPPDATA%\Android\Sdk\platform-tools\adb.exe")
    if os.path.isfile(sdk_adb):
        return sdk_adb
    which_adb = shutil.which("adb")
    if which_adb:
        return which_adb
    return "adb"


ADB_BIN = find_adb()


def get_ffmpeg_bin():
    try:
        import imageio_ffmpeg
        return imageio_ffmpeg.get_ffmpeg_exe()
    except Exception:
        return "ffmpeg"


FFMPEG_BIN = get_ffmpeg_bin()


def open_recordings_folder():
    try:
        os.startfile(RECORDINGS_DIR)
    except Exception as e:
        print(f"[AddCam] Folder open error: {e}")


def recv_exact(sock, n):
    buf = bytearray(n)
    view = memoryview(buf)
    pos = 0
    while pos < n:
        chunk = sock.recv_into(view[pos:], n - pos)
        if chunk <= 0:
            return None
        pos += chunk
    return bytes(buf)


def draw_rounded_rect(img, p1, p2, color, radius=10, thickness=-1):
    x1, y1 = p1
    x2, y2 = p2
    r = min(radius, (x2 - x1) // 2, (y2 - y1) // 2)
    if thickness < 0:
        cv2.rectangle(img, (x1 + r, y1), (x2 - r, y2), color, -1)
        cv2.rectangle(img, (x1, y1 + r), (x2, y2 - r), color, -1)
        for cx, cy in ((x1 + r, y1 + r), (x2 - r, y1 + r), (x1 + r, y2 - r), (x2 - r, y2 - r)):
            cv2.circle(img, (cx, cy), r, color, -1, cv2.LINE_AA)
    else:
        cv2.line(img, (x1 + r, y1), (x2 - r, y1), color, thickness, cv2.LINE_AA)
        cv2.line(img, (x1 + r, y2), (x2 - r, y2), color, thickness, cv2.LINE_AA)
        cv2.line(img, (x1, y1 + r), (x1, y2 - r), color, thickness, cv2.LINE_AA)
        cv2.line(img, (x2, y1 + r), (x2, y2 - r), color, thickness, cv2.LINE_AA)
        cv2.ellipse(img, (x1 + r, y1 + r), (r, r), 180, 0, 90, color, thickness, cv2.LINE_AA)
        cv2.ellipse(img, (x2 - r, y1 + r), (r, r), 270, 0, 90, color, thickness, cv2.LINE_AA)
        cv2.ellipse(img, (x1 + r, y2 - r), (r, r), 90, 0, 90, color, thickness, cv2.LINE_AA)
        cv2.ellipse(img, (x2 - r, y2 - r), (r, r), 0, 0, 90, color, thickness, cv2.LINE_AA)


class CameraChannel:
    def __init__(self, target_ip, video_port=PORT_VIDEO, audio_port=PORT_AUDIO, control_port=PORT_CONTROL, label="Camera"):
        self.target_ip = target_ip
        self.video_port = video_port
        self.audio_port = audio_port
        self.control_port = control_port
        self.label = label

        self.device_name = label
        self.battery_pct = 100
        self.is_charging = False
        self.is_screen_off = False
        self.camera_facing = "back"
        self.is_torch_on = False
        self.fps = 0

        self.is_running = True
        self.is_muted = True
        self.is_recording = False
        self.rec_count = 0
        self.manual_rotation = 0
        self.flip_horizontal = False

        self.current_frame = None
        self.lock = threading.Lock()
        self.control_sock = None

        self.temp_vid_path = None
        self.temp_aud_path = None
        self.final_mp4_path = None
        self.video_writer = None
        self.wave_writer = None
        self.audio_lock = threading.Lock()

        threading.Thread(target=self._video_worker, daemon=True).start()
        threading.Thread(target=self._audio_worker, daemon=True).start()
        threading.Thread(target=self._control_worker, daemon=True).start()

    def send_command(self, cmd_str):
        try:
            if self.control_sock:
                self.control_sock.sendall((cmd_str + "\n").encode("utf-8"))
        except Exception:
            pass

    def toggle_camera(self):
        self.send_command("CMD_SWITCH_CAMERA")

    def toggle_torch(self):
        self.send_command("CMD_TOGGLE_TORCH")

    def toggle_screen(self):
        self.send_command("CMD_TOGGLE_SCREEN")

    def close(self):
        self.is_running = False
        try:
            if self.control_sock:
                self.control_sock.close()
        except Exception:
            pass

    def toggle_mute(self):
        self.is_muted = not self.is_muted

    def toggle_recording(self):
        if not self.is_recording:
            self._start_record()
        else:
            self._stop_record()

    def _start_record(self):
        ts = time.strftime("%Y%m%d_%H%M%S")
        safe_name = "".join(c for c in self.device_name if c.isalnum() or c in (" ", "_", "-")).strip().replace(" ", "_")
        self.temp_vid_path = os.path.join(RECORDINGS_DIR, f"temp_{safe_name}_{ts}.mp4")
        self.temp_aud_path = os.path.join(RECORDINGS_DIR, f"temp_{safe_name}_{ts}.wav")
        self.final_mp4_path = os.path.join(RECORDINGS_DIR, f"AddCam_{safe_name}_{ts}.mp4")

        with self.lock:
            if self.current_frame is not None:
                h, w = self.current_frame.shape[:2]
                fourcc = cv2.VideoWriter_fourcc(*"mp4v")
                self.video_writer = cv2.VideoWriter(self.temp_vid_path, fourcc, 30.0, (w, h))

        try:
            self.wave_writer = wave.open(self.temp_aud_path, "wb")
            self.wave_writer.setnchannels(1)
            self.wave_writer.setsampwidth(2)
            self.wave_writer.setframerate(44100)
        except Exception:
            pass

        self.rec_count = 0
        self.is_recording = True

    def _stop_record(self):
        self.is_recording = False
        with self.lock:
            if self.video_writer is not None:
                self.video_writer.release()
                self.video_writer = None

        with self.audio_lock:
            if self.wave_writer is not None:
                try:
                    self.wave_writer.close()
                except Exception:
                    pass
                self.wave_writer = None

        def mux_async():
            if self.temp_vid_path and self.temp_aud_path and os.path.isfile(self.temp_vid_path) and os.path.isfile(self.temp_aud_path) and os.path.getsize(self.temp_aud_path) > 44:
                cmd = [
                    FFMPEG_BIN, "-y",
                    "-i", self.temp_vid_path,
                    "-i", self.temp_aud_path,
                    "-c:v", "copy",
                    "-c:a", "aac",
                    "-shortest",
                    self.final_mp4_path,
                ]
                try:
                    subprocess.run(cmd, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, timeout=30, creationflags=CREATE_NO_WINDOW)
                    for p in (self.temp_vid_path, self.temp_aud_path):
                        try:
                            os.remove(p)
                        except Exception:
                            pass
                    return
                except Exception:
                    pass

            if self.temp_vid_path and os.path.isfile(self.temp_vid_path):
                shutil.move(self.temp_vid_path, self.final_mp4_path)
                try:
                    os.remove(self.temp_aud_path)
                except Exception:
                    pass

        threading.Thread(target=mux_async, daemon=True).start()

    def _video_worker(self):
        sock = None
        for _ in range(10):
            if not self.is_running:
                return
            try:
                s = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
                s.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
                s.settimeout(2.0)
                s.connect((self.target_ip, self.video_port))
                s.settimeout(None)
                sock = s
                break
            except Exception:
                time.sleep(0.8)

        if not self.is_running or sock is None:
            self.is_running = False
            return

        while self.is_running:
            try:
                raw_len = recv_exact(sock, 4)
                if not raw_len:
                    break
                frame_len = struct.unpack(">I", raw_len)[0]
                if frame_len <= 0 or frame_len > 10 * 1024 * 1024:
                    break
                frame_data = recv_exact(sock, frame_len)
                if not frame_data:
                    break

                np_arr = np.frombuffer(frame_data, dtype=np.uint8)
                frame = cv2.imdecode(np_arr, cv2.IMREAD_COLOR)
                if frame is not None:
                    if self.manual_rotation == 90:
                        frame = cv2.rotate(frame, cv2.ROTATE_90_CLOCKWISE)
                    elif self.manual_rotation == 180:
                        frame = cv2.rotate(frame, cv2.ROTATE_180)
                    elif self.manual_rotation == 270:
                        frame = cv2.rotate(frame, cv2.ROTATE_90_COUNTERCLOCKWISE)
                    if self.flip_horizontal:
                        frame = cv2.flip(frame, 1)

                    with self.lock:
                        self.current_frame = frame
                        if self.is_recording and self.video_writer is not None:
                            self.video_writer.write(frame)
                            self.rec_count += 1
            except Exception:
                break
        sock.close()
        self.is_running = False

    def _audio_worker(self):
        try:
            import soundcard as sc
            speaker = sc.default_speaker()
            with speaker.player(samplerate=44100, channels=1, blocksize=1024) as player:
                sock = None
                for _ in range(8):
                    if not self.is_running:
                        return
                    try:
                        s = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
                        s.settimeout(2.0)
                        s.connect((self.target_ip, self.audio_port))
                        s.settimeout(None)
                        sock = s
                        break
                    except Exception:
                        time.sleep(0.8)
                if sock is None:
                    return

                pcm_buf = bytearray(2048)
                while self.is_running:
                    r = sock.recv_into(pcm_buf)
                    if r <= 0:
                        break
                    if self.is_recording and self.wave_writer is not None:
                        with self.audio_lock:
                            try:
                                self.wave_writer.writeframes(pcm_buf[:r])
                            except Exception:
                                pass
                    if not self.is_muted:
                        audio_data = np.frombuffer(pcm_buf[:r], dtype=np.int16).astype(np.float32) / 32768.0
                        player.play(audio_data)
        except Exception:
            pass

    def _control_worker(self):
        try:
            sock = None
            for _ in range(8):
                if not self.is_running:
                    return
                try:
                    s = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
                    s.settimeout(2.0)
                    s.connect((self.target_ip, self.control_port))
                    s.settimeout(None)
                    sock = s
                    break
                except Exception:
                    time.sleep(0.8)
            if sock is None:
                return

            self.control_sock = sock
            f = sock.makefile("r", encoding="utf-8")
            while self.is_running:
                line = f.readline()
                if not line:
                    break
                try:
                    data = json.loads(line.strip())
                    if "battery" in data:
                        self.battery_pct = data["battery"]
                    if "charging" in data:
                        self.is_charging = data["charging"]
                    if "screen_off" in data:
                        self.is_screen_off = data["screen_off"]
                    if "device" in data:
                        self.device_name = data["device"]
                    if "fps" in data:
                        self.fps = data["fps"]
                    if "torch" in data:
                        self.is_torch_on = data["torch"]
                    if "camera" in data:
                        self.camera_facing = data["camera"]
                except Exception:
                    pass
        except Exception:
            pass


class AddCamStudio:
    def __init__(self, web_port=8888, web_pin="", recordings_dir=None):
        self.cameras = []
        self.lock = threading.Lock()
        self.is_running = True
        self.button_rects = []
        self.active_camera_idx = 0
        self.is_scanning_wifi = False
        self.lang = detect_default_lang()
        self.web_port = web_port
        self.web_pin = web_pin
        self.recordings_dir = recordings_dir or RECORDINGS_DIR
        self.web_server_started = False
        self._web_manager = None

    def open_web_host(self):
        if not self.web_server_started:
            try:
                ws = _import_web_server()
                self._web_manager, _ = ws.start_web_server_thread(
                    host="0.0.0.0",
                    port=self.web_port,
                    pin=self.web_pin,
                    recordings_dir=self.recordings_dir,
                    external_studio=self,
                )
                self.web_server_started = True
            except Exception as exc:
                print(f"[WEB] Failed to start web host: {exc}")
                return
        webbrowser.open(f"http://127.0.0.1:{self.web_port}")

    def t(self, key):
        return I18N.get(self.lang, I18N["EN"]).get(key, key)

    def set_lang(self, code):
        if code in I18N:
            self.lang = code
            cfg = load_config()
            cfg["lang"] = code
            save_config(cfg)

    def add_camera_if_new(self, ip, v_port=PORT_VIDEO, a_port=PORT_AUDIO, c_port=PORT_CONTROL, label="Camera"):
        with self.lock:
            self.cameras = [c for c in self.cameras if c.is_running]
            for cam in self.cameras:
                if cam.target_ip == ip and cam.video_port == v_port:
                    return
            cam = CameraChannel(ip, v_port, a_port, c_port, label)
            self.cameras.append(cam)

    def scan_usb(self):
        try:
            out = subprocess.run([ADB_BIN, "devices"], capture_output=True, text=True, timeout=2, creationflags=CREATE_NO_WINDOW).stdout
            lines = out.strip().splitlines()[1:]
            dev_idx = 0
            for line in lines:
                parts = line.strip().split()
                if len(parts) >= 2 and parts[1] == "device":
                    dev_serial = parts[0]
                    v_port = PORT_VIDEO + dev_idx * 10
                    a_port = PORT_AUDIO + dev_idx * 10
                    c_port = PORT_CONTROL + dev_idx * 10
                    subprocess.run([ADB_BIN, "-s", dev_serial, "forward", f"tcp:{v_port}", f"tcp:{PORT_VIDEO}"], capture_output=True, timeout=1, creationflags=CREATE_NO_WINDOW)
                    subprocess.run([ADB_BIN, "-s", dev_serial, "forward", f"tcp:{a_port}", f"tcp:{PORT_AUDIO}"], capture_output=True, timeout=1, creationflags=CREATE_NO_WINDOW)
                    subprocess.run([ADB_BIN, "-s", dev_serial, "forward", f"tcp:{c_port}", f"tcp:{PORT_CONTROL}"], capture_output=True, timeout=1, creationflags=CREATE_NO_WINDOW)
                    self.add_camera_if_new("127.0.0.1", v_port, a_port, c_port, label=f"USB #{dev_idx + 1}")
                    dev_idx += 1
        except Exception:
            pass

    def _detect_local_subnets(self):
        subnets = []
        try:
            for info in socket.getaddrinfo(socket.gethostname(), None, socket.AF_INET):
                ip = info[4][0]
                if not ip.startswith("127.") and not ip.startswith("169.254."):
                    parts = ip.split(".")
                    if len(parts) == 4:
                        subnets.append(".".join(parts[:3]) + ".")
        except Exception:
            pass
        if not subnets:
            subnets = ["192.168.1.", "192.168.0.", "192.168.43."]
        return list(set(subnets))

    def scan_network_ports(self):
        if self.is_scanning_wifi:
            return
        self.is_scanning_wifi = True
        try:
            subnets = self._detect_local_subnets()

            def check_ip(target_ip):
                if not self.is_running:
                    return None
                s = socket.socket()
                s.settimeout(0.32)
                try:
                    s.connect((target_ip, PORT_VIDEO))
                    s.close()
                    return target_ip
                except Exception:
                    return None

            all_ips = []
            for prefix in subnets:
                all_ips.extend([f"{prefix}{i}" for i in range(1, 255)])

            with concurrent.futures.ThreadPoolExecutor(max_workers=60) as ex:
                for res in ex.map(check_ip, all_ips):
                    if res and self.is_running:
                        self.add_camera_if_new(res, PORT_VIDEO, PORT_AUDIO, PORT_CONTROL, label=f"Wi-Fi {res}")
        except Exception:
            pass
        finally:
            self.is_scanning_wifi = False

    def trigger_wifi_scan(self):
        threading.Thread(target=self.scan_network_ports, daemon=True).start()

    def connect_manual_ip(self):
        def prompt_thread():
            try:
                import tkinter as tk
                from tkinter import simpledialog
                root = tk.Tk()
                root.withdraw()
                root.attributes("-topmost", True)
                ip = simpledialog.askstring(self.t("dialog_title"), self.t("dialog_prompt"), parent=root)
                root.destroy()
                if ip:
                    ip = ip.strip()
                    self.add_camera_if_new(ip, PORT_VIDEO, PORT_AUDIO, PORT_CONTROL, label=f"Wi-Fi {ip}")
            except Exception:
                pass
        threading.Thread(target=prompt_thread, daemon=True).start()

    def scan_wifi_beacons(self):
        sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        sock.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
        sock.setsockopt(socket.SOL_SOCKET, socket.SO_BROADCAST, 1)
        sock.settimeout(1.5)
        try:
            sock.bind(("", PORT_BEACON))
            while self.is_running:
                try:
                    data, _ = sock.recvfrom(1024)
                    text = data.decode("utf-8", errors="ignore")
                    if text.startswith("ADDCAM_BEACON:"):
                        cam_ip = text.split(":", 1)[1].strip()
                        self.add_camera_if_new(cam_ip, PORT_VIDEO, PORT_AUDIO, PORT_CONTROL, label=f"Wi-Fi {cam_ip}")
                except socket.timeout:
                    pass
                except Exception:
                    pass
        except Exception:
            pass
        finally:
            sock.close()

    def handle_click(self, x, y):
        for (rx1, ry1, rx2, ry2, callback) in self.button_rects:
            if rx1 <= x <= rx2 and ry1 <= y <= ry2:
                callback()
                return

    def render_frame(self, win_w=1280, win_h=800, radar_phase=None):
        new_buttons = []
        with self.lock:
            active_cams = [c for c in self.cameras if c.is_running]

        canvas = np.zeros((win_h, win_w, 3), dtype=np.uint8)

        # Federal Standard Blue vertical backdrop gradient
        for y in range(win_h):
            ratio = y / max(1, win_h - 1)
            b = int(C_CARD[0] * (1 - ratio) + C_BG_DARK[0] * ratio)
            g = int(C_CARD[1] * (1 - ratio) + C_BG_DARK[1] * ratio)
            r = int(C_CARD[2] * (1 - ratio) + C_BG_DARK[2] * ratio)
            canvas[y, :] = (b, g, r)

        if not active_cams:
            # Top-right EN | DE | PL selector pill
            pill_x, pill_y = win_w - 196, 20
            draw_rounded_rect(canvas, (pill_x, pill_y), (pill_x + 172, pill_y + 38), C_WELL, 10, -1)
            draw_rounded_rect(canvas, (pill_x, pill_y), (pill_x + 172, pill_y + 38), C_BORDER, 10, 1)
            for idx, code in enumerate(("EN", "DE", "PL")):
                bx1 = pill_x + 5 + idx * 54
                bx2 = bx1 + 50
                by1, by2 = pill_y + 5, pill_y + 33
                if self.lang == code:
                    draw_rounded_rect(canvas, (bx1, by1), (bx2, by2), C_CYAN, 7, -1)
                    tx_col = C_TEXT
                else:
                    tx_col = C_TEXT_MUTED
                cv2.putText(canvas, code, (bx1 + 14, by1 + 19), cv2.FONT_HERSHEY_SIMPLEX, 0.50, tx_col, 2 if self.lang == code else 1, cv2.LINE_AA)
                new_buttons.append((bx1, by1, bx2, by2, lambda c=code: self.set_lang(c)))

            # Radar
            radar_t = radar_phase if radar_phase is not None else time.time()
            cx, cy = win_w // 2, 265
            for radius in (46, 90, 134, 178):
                cv2.circle(canvas, (cx, cy), radius, C_BORDER, 1, cv2.LINE_AA)
            cv2.circle(canvas, (cx, cy), 178, C_CYAN_LIGHT, 2, cv2.LINE_AA)
            cv2.line(canvas, (cx - 195, cy), (cx + 195, cy), C_BORDER, 1)
            cv2.line(canvas, (cx, cy - 195), (cx, cy + 195), C_BORDER, 1)

            angle = (radar_t * 1.8) % (2 * math.pi)
            rx = int(cx + 176 * math.cos(angle))
            ry = int(cy + 176 * math.sin(angle))
            cv2.line(canvas, (cx, cy), (rx, ry), C_OK, 3, cv2.LINE_AA)
            # Trailing glow arc
            for step in range(1, 14):
                a2 = angle - step * 0.055
                alpha = 1.0 - step / 15.0
                col = (
                    int(C_CARD[0] + (C_CYAN_LIGHT[0] - C_CARD[0]) * alpha * 0.55),
                    int(C_CARD[1] + (C_CYAN_LIGHT[1] - C_CARD[1]) * alpha * 0.55),
                    int(C_CARD[2] + (C_CYAN_LIGHT[2] - C_CARD[2]) * alpha * 0.55),
                )
                cv2.line(canvas, (cx, cy), (int(cx + 174 * math.cos(a2)), int(cy + 174 * math.sin(a2))), col, 2, cv2.LINE_AA)
            cv2.circle(canvas, (cx, cy), 8, C_OK, -1, cv2.LINE_AA)

            # Title & subtitle centered
            title = "ADDCAM 2 STUDIO"
            (tw, _), _ = cv2.getTextSize(title, cv2.FONT_HERSHEY_SIMPLEX, 1.25, 3)
            cv2.putText(canvas, title, (cx - tw // 2, 495), cv2.FONT_HERSHEY_SIMPLEX, 1.25, C_TEXT, 3, cv2.LINE_AA)

            sub = self.t("subtitle")
            (sw, _), _ = cv2.getTextSize(sub, cv2.FONT_HERSHEY_SIMPLEX, 0.65, 1)
            cv2.putText(canvas, sub, (cx - sw // 2, 530), cv2.FONT_HERSHEY_SIMPLEX, 0.65, C_CYAN_LIGHT, 1, cv2.LINE_AA)

            # Status cards
            box_y = 562
            draw_rounded_rect(canvas, (cx - 335, box_y), (cx - 15, box_y + 70), C_WELL, 12, -1)
            draw_rounded_rect(canvas, (cx - 335, box_y), (cx - 15, box_y + 70), C_BORDER, 12, 1)
            cv2.putText(canvas, self.t("usb_title"), (cx - 315, box_y + 28), cv2.FONT_HERSHEY_SIMPLEX, 0.56, C_OK, 2, cv2.LINE_AA)
            cv2.putText(canvas, self.t("usb_sub"), (cx - 315, box_y + 52), cv2.FONT_HERSHEY_SIMPLEX, 0.44, C_TEXT_SOFT, 1, cv2.LINE_AA)

            wifi_fill = C_RAISED if self.is_scanning_wifi else C_WELL
            wifi_border = C_OK if self.is_scanning_wifi else C_CYAN_LIGHT
            draw_rounded_rect(canvas, (cx + 15, box_y), (cx + 335, box_y + 70), wifi_fill, 12, -1)
            draw_rounded_rect(canvas, (cx + 15, box_y), (cx + 335, box_y + 70), wifi_border, 12, 2)
            cv2.putText(canvas, self.t("wifi_title"), (cx + 35, box_y + 28), cv2.FONT_HERSHEY_SIMPLEX, 0.56, C_CYAN_LIGHT, 2, cv2.LINE_AA)
            wifi_status = self.t("wifi_scan") if self.is_scanning_wifi else self.t("wifi_idle")
            cv2.putText(canvas, wifi_status, (cx + 35, box_y + 52), cv2.FONT_HERSHEY_SIMPLEX, 0.44, C_OK if self.is_scanning_wifi else C_TEXT_SOFT, 1, cv2.LINE_AA)
            new_buttons.append((cx + 15, box_y, cx + 335, box_y + 70, self.trigger_wifi_scan))

            # Manual IP button
            ip_w, ip_h = 430, 42
            ip_x1, ip_x2 = cx - ip_w // 2, cx + ip_w // 2
            ip_y = 650
            draw_rounded_rect(canvas, (ip_x1, ip_y), (ip_x2, ip_y + ip_h), C_ACTION, 10, -1)
            draw_rounded_rect(canvas, (ip_x1, ip_y), (ip_x2, ip_y + ip_h), C_CYAN_LIGHT, 10, 1)
            ip_txt = self.t("ip_btn")
            (iw, _), _ = cv2.getTextSize(ip_txt, cv2.FONT_HERSHEY_SIMPLEX, 0.54, 1)
            cv2.putText(canvas, ip_txt, (cx - iw // 2, ip_y + 27), cv2.FONT_HERSHEY_SIMPLEX, 0.54, C_TEXT, 1, cv2.LINE_AA)
            new_buttons.append((ip_x1, ip_y, ip_x2, ip_y + ip_h, self.connect_manual_ip))

            tip = self.t("tip")
            (tip_w, _), _ = cv2.getTextSize(tip, cv2.FONT_HERSHEY_SIMPLEX, 0.45, 1)
            cv2.putText(canvas, tip, (cx - tip_w // 2, 715), cv2.FONT_HERSHEY_SIMPLEX, 0.45, C_TEXT_SOFT, 1, cv2.LINE_AA)

            pinfo = self.t("ports_info")
            (pw, _), _ = cv2.getTextSize(pinfo, cv2.FONT_HERSHEY_SIMPLEX, 0.42, 1)
            cv2.putText(canvas, pinfo, (cx - pw // 2, 738), cv2.FONT_HERSHEY_SIMPLEX, 0.42, C_TEXT_MUTED, 1, cv2.LINE_AA)

            # Brand badge top-left
            draw_rounded_rect(canvas, (20, 20), (222, 58), C_WELL, 10, -1)
            draw_rounded_rect(canvas, (20, 20), (222, 58), C_BORDER, 10, 1)
            cv2.circle(canvas, (40, 39), 6, C_OK, -1, cv2.LINE_AA)
            cv2.putText(canvas, "OFFLINE HOST READY", (56, 44), cv2.FONT_HERSHEY_SIMPLEX, 0.46, C_TEXT, 1, cv2.LINE_AA)
        else:
            num_cams = len(active_cams)
            col_w = win_w // num_cams
            header_h = 50
            toolbar_h = 56
            view_h = win_h - header_h - toolbar_h - 48

            for idx, cam in enumerate(active_cams):
                x_start = idx * col_w
                x_end = x_start + col_w
                cv2.rectangle(canvas, (x_start, 0), (x_end, header_h), C_WELL, -1)
                cv2.line(canvas, (x_start, header_h), (x_end, header_h), C_BORDER, 1)

                chg_mark = f" ({self.t('chg')})" if cam.is_charging else ""
                scr_txt = self.t("scr_off") if cam.is_screen_off else self.t("scr_on")
                title = f"[{idx + 1}] {cam.device_name} | {self.t('batt')}:{cam.battery_pct}%{chg_mark} | {scr_txt} | {cam.fps} FPS"
                cv2.putText(canvas, title, (x_start + 12, 32), cv2.FONT_HERSHEY_SIMPLEX, 0.50, C_OK if not cam.is_screen_off else C_GOLD, 1, cv2.LINE_AA)

                with cam.lock:
                    frame = cam.current_frame.copy() if cam.current_frame is not None else None

                if frame is not None:
                    fh, fw = frame.shape[:2]
                    scale = min(col_w / fw, view_h / fh)
                    new_w, new_h = int(fw * scale), int(fh * scale)
                    resized = cv2.resize(frame, (new_w, new_h))
                    y_off = header_h + (view_h - new_h) // 2
                    x_off = x_start + (col_w - new_w) // 2
                    canvas[y_off:y_off + new_h, x_off:x_off + new_w] = resized
                    if cam.is_recording:
                        cv2.rectangle(canvas, (x_off, y_off), (x_off + new_w, y_off + new_h), C_RED, 3)
                else:
                    cv2.putText(canvas, self.t("connecting"), (x_start + col_w // 3, header_h + view_h // 2), cv2.FONT_HERSHEY_SIMPLEX, 0.7, C_TEXT_MUTED, 2, cv2.LINE_AA)

                bar_y = header_h + view_h
                cv2.rectangle(canvas, (x_start, bar_y), (x_end, bar_y + toolbar_h), C_WELL, -1)
                btn_w = max(44, (col_w - 56) // 6)
                btn_h = 38
                by = bar_y + 9

                buttons = [
                    (f"{self.t('btn_stop')} ({cam.rec_count})" if cam.is_recording else self.t("btn_rec"), C_RED if cam.is_recording else C_CARD, cam.toggle_recording),
                    (self.t("btn_listen") if cam.is_muted else self.t("btn_mute"), C_CARD if cam.is_muted else C_CYAN, cam.toggle_mute),
                    (self.t("btn_cam"), C_CARD, cam.toggle_camera),
                    (self.t("btn_torch"), C_GOLD if cam.is_torch_on else C_CARD, cam.toggle_torch),
                    (f"{self.t('btn_rot')} {cam.manual_rotation}" if cam.manual_rotation else self.t("btn_rot"), C_RAISED if cam.manual_rotation else C_CARD, lambda c=cam: setattr(c, "manual_rotation", (c.manual_rotation + 90) % 360)),
                    (self.t("btn_scr"), C_ACTION if cam.is_screen_off else C_CARD, cam.toggle_screen),
                ]
                bx1 = x_start + 8
                for b_txt, b_col, b_cb in buttons:
                    bx2 = bx1 + btn_w
                    draw_rounded_rect(canvas, (bx1, by), (bx2, by + btn_h), b_col, 8, -1)
                    draw_rounded_rect(canvas, (bx1, by), (bx2, by + btn_h), C_BORDER, 8, 1)
                    txt_col = C_BG_DARK if b_col == C_GOLD else C_TEXT
                    cv2.putText(canvas, b_txt, (bx1 + 6, by + 24), cv2.FONT_HERSHEY_SIMPLEX, 0.40, txt_col, 1, cv2.LINE_AA)
                    new_buttons.append((bx1, by, bx2, by + btn_h, b_cb))
                    bx1 = bx2 + 8

                if idx < num_cams - 1:
                    cv2.line(canvas, (x_end, 0), (x_end, win_h - 48), C_BORDER, 2)

        # Global bottom bar
        bot_y = win_h - 48
        cv2.rectangle(canvas, (0, bot_y), (win_w, win_h), C_BG_DARK, -1)
        cv2.line(canvas, (0, bot_y), (win_w, bot_y), C_BORDER, 1)

        f_btn_w, f_btn_h = 188, 32
        fy = bot_y + 8
        draw_rounded_rect(canvas, (16, fy), (16 + f_btn_w, fy + f_btn_h), C_ACTION, 8, -1)
        draw_rounded_rect(canvas, (16, fy), (16 + f_btn_w, fy + f_btn_h), C_CYAN_LIGHT, 8, 1)
        cv2.putText(canvas, self.t("open_dir"), (28, fy + 21), cv2.FONT_HERSHEY_SIMPLEX, 0.44, C_TEXT, 1, cv2.LINE_AA)
        new_buttons.append((16, fy, 16 + f_btn_w, fy + f_btn_h, open_recordings_folder))

        w_x1 = 16 + f_btn_w + 10
        w_btn_w = 168
        w_fill = C_CYAN if self.web_server_started else C_WELL
        w_border = C_OK if self.web_server_started else C_CYAN_LIGHT
        draw_rounded_rect(canvas, (w_x1, fy), (w_x1 + w_btn_w, fy + f_btn_h), w_fill, 8, -1)
        draw_rounded_rect(canvas, (w_x1, fy), (w_x1 + w_btn_w, fy + f_btn_h), w_border, 8, 1)
        if self.web_server_started:
            cv2.circle(canvas, (w_x1 + 16, fy + 16), 5, C_OK, -1, cv2.LINE_AA)
            w_label = self.t("web_on").replace("8888", str(self.web_port))
            cv2.putText(canvas, w_label, (w_x1 + 28, fy + 21), cv2.FONT_HERSHEY_SIMPLEX, 0.42, C_TEXT, 1, cv2.LINE_AA)
        else:
            w_label = self.t("web_btn").replace("8888", str(self.web_port))
            cv2.putText(canvas, w_label, (w_x1 + 36, fy + 21), cv2.FONT_HERSHEY_SIMPLEX, 0.44, C_CYAN_LIGHT, 1, cv2.LINE_AA)
        new_buttons.append((w_x1, fy, w_x1 + w_btn_w, fy + f_btn_h, self.open_web_host))

        cv2.putText(canvas, self.t("hint"), (w_x1 + w_btn_w + 16, fy + 21), cv2.FONT_HERSHEY_SIMPLEX, 0.40, C_TEXT_SOFT, 1, cv2.LINE_AA)
        self.button_rects = new_buttons
        return canvas

    def run(self):
        threading.Thread(target=lambda: [self.scan_usb() or time.sleep(3) for _ in iter(lambda: self.is_running, False)], daemon=True).start()
        threading.Thread(target=lambda: (time.sleep(1), [self.scan_network_ports() or time.sleep(5) for _ in iter(lambda: self.is_running, False)]), daemon=True).start()
        threading.Thread(target=self.scan_wifi_beacons, daemon=True).start()

        win_name = self.t("win_title")
        cv2.namedWindow(win_name, cv2.WINDOW_NORMAL)
        cv2.resizeWindow(win_name, 1280, 800)
        cv2.setMouseCallback(win_name, lambda e, x, y, f, p: self.handle_click(x, y) if e == cv2.EVENT_LBUTTONDOWN else None)

        while self.is_running:
            canvas = self.render_frame(1280, 800)
            cv2.imshow(win_name, canvas)
            try:
                if cv2.getWindowProperty(win_name, cv2.WND_PROP_VISIBLE) < 1:
                    break
            except Exception:
                break

            with self.lock:
                active_cams = [c for c in self.cameras if c.is_running]

            key = cv2.waitKey(25) & 0xFF
            if key in (27, ord("q"), ord("Q")):
                break
            elif key in (ord("1"), ord("2"), ord("3"), ord("4")):
                sel = key - ord("1")
                if sel < len(active_cams):
                    self.active_camera_idx = sel
            elif key in (ord("r"), ord("R")):
                if active_cams and self.active_camera_idx < len(active_cams):
                    active_cams[self.active_camera_idx].toggle_recording()
            elif key in (ord("m"), ord("M")):
                if active_cams and self.active_camera_idx < len(active_cams):
                    active_cams[self.active_camera_idx].toggle_mute()
            elif key in (ord("c"), ord("C")):
                if active_cams and self.active_camera_idx < len(active_cams):
                    active_cams[self.active_camera_idx].toggle_camera()
            elif key in (ord("l"), ord("L")):
                if active_cams and self.active_camera_idx < len(active_cams):
                    active_cams[self.active_camera_idx].toggle_torch()
            elif key in (ord("s"), ord("S")):
                if active_cams and self.active_camera_idx < len(active_cams):
                    active_cams[self.active_camera_idx].toggle_screen()
            elif key in (ord("o"), ord("O")):
                if active_cams and self.active_camera_idx < len(active_cams):
                    cam = active_cams[self.active_camera_idx]
                    cam.manual_rotation = (cam.manual_rotation + 90) % 360
            elif key in (ord("w"), ord("W")):
                self.trigger_wifi_scan()
            elif key in (ord("i"), ord("I")):
                self.connect_manual_ip()
            elif key in (ord("e"), ord("E")):
                open_recordings_folder()

        self.is_running = False
        for cam in self.cameras:
            cam.is_running = False
            if cam.is_recording:
                cam._stop_record()
        cv2.destroyAllWindows()


def _import_web_server():
    try:
        import web_server
        return web_server
    except ImportError:
        candidates = [
            os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "web-host"),
            getattr(sys, "_MEIPASS", ""),
        ]
        for cand in candidates:
            if cand and os.path.isfile(os.path.join(cand, "web_server.py")):
                if cand not in sys.path:
                    sys.path.insert(0, cand)
                import web_server
                return web_server
        raise


def main():
    parser = argparse.ArgumentParser(description="AddCam 2 Studio — Offline Multi-Camera Host (Desktop + Web)")
    parser.add_argument("--web", action="store_true", help="Run headless Flask local web host (http://localhost:<port>)")
    parser.add_argument("--host", default=os.environ.get("ADDCAM_HOST", "0.0.0.0"), help="Bind host for web mode")
    parser.add_argument("--port", type=int, default=int(os.environ.get("ADDCAM_PORT", "8888")), help="Port for web host")
    parser.add_argument("--pin", default=os.environ.get("ADDCAM_PIN", ""), help="Optional PIN lock for web UI / API")
    parser.add_argument("--recordings", default=os.environ.get("ADDCAM_RECORDINGS_DIR", ""), help="Custom MP4 recordings directory")
    parser.add_argument("--no-browser", action="store_true", help="Do not auto-open browser in --web mode")
    parser.add_argument("--screenshot", nargs="+", help=argparse.SUPPRESS)
    args = parser.parse_args()

    if args.screenshot:
        out_path = args.screenshot[0]
        lang = args.screenshot[1].upper() if len(args.screenshot) >= 2 else "EN"
        studio = AddCamStudio(web_port=args.port, web_pin=args.pin, recordings_dir=args.recordings or None)
        if lang in I18N:
            studio.lang = lang
        frame = studio.render_frame(1280, 800, radar_phase=0.85)
        cv2.imwrite(out_path, frame)
        print(f"Saved screenshot: {out_path}")
        return

    if args.web:
        ws = _import_web_server()
        ws_argv = [sys.argv[0], "--host", args.host, "--port", str(args.port)]
        if args.pin:
            ws_argv += ["--pin", args.pin]
        if args.recordings:
            ws_argv += ["--recordings", args.recordings]
        if args.no_browser:
            ws_argv += ["--no-browser"]
        old_argv = sys.argv
        try:
            sys.argv = ws_argv
            ws.main()
        finally:
            sys.argv = old_argv
        return

    # Single-instance guard for interactive desktop mode
    try:
        global _instance_lock
        _instance_lock = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
        _instance_lock.bind(("127.0.0.1", 59299))
    except Exception:
        sys.exit(0)

    studio = AddCamStudio(web_port=args.port, web_pin=args.pin, recordings_dir=args.recordings or None)
    studio.run()


if __name__ == "__main__":
    main()
