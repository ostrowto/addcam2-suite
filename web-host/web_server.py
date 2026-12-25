#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
AddCam 2 Web Host - Offline Local Flask Server (Windows / Linux / Orange Pi)
Serves a Federal Standard Blue web dashboard (EN / DE / PL) on http://localhost:8888,
streams live MJPEG/JPEG + WAV audio compatible with LG webOS AddCamLGTV & Smart TV browsers,
and records MP4+AAC directly to disk with optional 6-digit PIN protection.
"""

import argparse
import concurrent.futures
import hmac
import json
import math
import os
import re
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
from flask import (
    Flask,
    Response,
    abort,
    jsonify,
    make_response,
    render_template,
    request,
    send_from_directory,
)

# Federal Standard Blue palette (OpenCV BGR)
C_BG_DEEP = (114, 68, 0)        # #004472
C_BG_DARK = (84, 50, 0)         # #003254
C_WELL = (103, 66, 15)          # #0F4267
C_CARD = (141, 86, 9)           # #09568D
C_BORDER = (165, 107, 59)       # #3B6BA5
C_CYAN = (199, 144, 0)          # #0090C7
C_CYAN_LIGHT = (213, 173, 71)   # #47ADD5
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
SAFE_REC_RE = re.compile(r"^[A-Za-z0-9._-]+\.mp4$")
PIN_COOKIE = "addcam_pin"
IPV4_RE = re.compile(r"^(?:\d{1,3}\.){3}\d{1,3}$")


def resource_path(rel_path: str) -> str:
    if hasattr(sys, "_MEIPASS"):
        p = os.path.join(sys._MEIPASS, rel_path)
        if os.path.exists(p):
            return p
    return os.path.join(os.path.dirname(os.path.abspath(__file__)), rel_path)


def find_adb() -> str:
    if hasattr(sys, "_MEIPASS"):
        p = os.path.join(sys._MEIPASS, "adb.exe")
        if os.path.isfile(p):
            return p
    base_dir = os.path.dirname(os.path.abspath(sys.argv[0]))
    p = os.path.join(base_dir, "adb.exe")
    if os.path.isfile(p):
        return p
    sdk_adb = os.path.expandvars(r"%LOCALAPPDATA%\Android\Sdk\platform-tools\adb.exe")
    if sys.platform == "win32" and os.path.isfile(sdk_adb):
        return sdk_adb
    return shutil.which("adb") or "adb"


def get_ffmpeg_bin() -> str:
    try:
        import imageio_ffmpeg
        return imageio_ffmpeg.get_ffmpeg_exe()
    except Exception:
        return shutil.which("ffmpeg") or "ffmpeg"


def recv_exact(sock: socket.socket, n: int):
    buf = bytearray(n)
    view = memoryview(buf)
    pos = 0
    while pos < n:
        chunk = sock.recv_into(view[pos:], n - pos)
        if chunk <= 0:
            return None
        pos += chunk
    return bytes(buf)


def get_local_ipv4_addresses():
    ips = set()
    try:
        for info in socket.getaddrinfo(socket.gethostname(), None, socket.AF_INET):
            ip = info[4][0]
            if ip and not ip.startswith("127.") and not ip.startswith("169.254."):
                ips.add(ip)
    except Exception:
        pass
    if not ips:
        try:
            s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
            s.connect(("10.255.255.255", 1))
            ip = s.getsockname()[0]
            s.close()
            if ip and not ip.startswith("127."):
                ips.add(ip)
        except Exception:
            pass
    return sorted(ips)


def create_wav_header(sample_rate=44100, channels=1, bits_per_sample=16) -> bytes:
    total_data_len = 0x7FFFFF00
    total_audio_len = total_data_len - 36
    byte_rate = sample_rate * channels * bits_per_sample // 8
    block_align = channels * bits_per_sample // 8
    return struct.pack(
        "<4sI4s4sIHHIIHH4sI",
        b"RIFF",
        total_audio_len,
        b"WAVE",
        b"fmt ",
        16,
        1,
        channels,
        sample_rate,
        byte_rate,
        block_align,
        bits_per_sample,
        b"data",
        total_data_len,
    )


class WebCameraChannel:
    """Connects to one AddCam 2 phone camera (TCP 59200/59201/59203) with recording."""

    def __init__(self, target_ip, video_port=PORT_VIDEO, audio_port=PORT_AUDIO, control_port=PORT_CONTROL, label="Camera", recordings_dir=None):
        self.target_ip = target_ip
        self.video_port = video_port
        self.audio_port = audio_port
        self.control_port = control_port
        self.label = label
        self.recordings_dir = recordings_dir or os.path.join(os.path.expanduser("~"), "Videos", "AddCam")
        os.makedirs(self.recordings_dir, exist_ok=True)

        self.device_name = label
        self.battery_pct = 100
        self.is_charging = False
        self.is_screen_off = False
        self.camera_facing = "back"
        self.is_torch_on = False
        self.fps = 0
        self.measured_fps = 0
        self._frame_counter = 0
        self._fps_ts = time.time()

        self.is_running = True
        self.is_recording = False
        self.rec_count = 0
        self.rec_started_at = 0.0
        self.manual_rotation = 0

        self.current_frame = None
        self.lock = threading.Lock()
        self.control_sock = None

        self.audio_lock = threading.Lock()
        self.audio_subscribers = []
        self.temp_vid_path = None
        self.temp_aud_path = None
        self.final_mp4_path = None
        self.video_writer = None
        self.wave_writer = None

        threading.Thread(target=self._video_worker, daemon=True).start()
        threading.Thread(target=self._audio_worker, daemon=True).start()
        threading.Thread(target=self._control_worker, daemon=True).start()

    def send_command(self, cmd_str: str):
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

    def rotate_90(self):
        self.manual_rotation = (self.manual_rotation + 90) % 360

    def close(self):
        self.is_running = False
        if self.is_recording:
            self._stop_record()
        try:
            if self.control_sock:
                self.control_sock.close()
        except Exception:
            pass

    def toggle_recording(self):
        if not self.is_recording:
            self._start_record()
        else:
            self._stop_record()

    def _start_record(self):
        ts = time.strftime("%Y%m%d_%H%M%S")
        safe_name = "".join(c for c in self.device_name if c.isalnum() or c in ("_", "-")).strip() or "Camera"
        self.temp_vid_path = os.path.join(self.recordings_dir, f"temp_{safe_name}_{ts}.mp4")
        self.temp_aud_path = os.path.join(self.recordings_dir, f"temp_{safe_name}_{ts}.wav")
        self.final_mp4_path = os.path.join(self.recordings_dir, f"AddCam_{safe_name}_{ts}.mp4")
        self.video_writer = None
        with self.lock:
            if self.current_frame is not None:
                h, w = self.current_frame.shape[:2]
                fourcc = cv2.VideoWriter_fourcc(*"mp4v")
                self.video_writer = cv2.VideoWriter(self.temp_vid_path, fourcc, 25.0, (w, h))
        try:
            self.wave_writer = wave.open(self.temp_aud_path, "wb")
            self.wave_writer.setnchannels(1)
            self.wave_writer.setsampwidth(2)
            self.wave_writer.setframerate(44100)
        except Exception:
            self.wave_writer = None
        self.rec_count = 0
        self.rec_started_at = time.time()
        self.is_recording = True

    def _stop_record(self):
        self.is_recording = False
        with self.lock:
            if self.video_writer is not None:
                try:
                    self.video_writer.release()
                except Exception:
                    pass
                self.video_writer = None
        with self.audio_lock:
            if self.wave_writer is not None:
                try:
                    self.wave_writer.close()
                except Exception:
                    pass
                self.wave_writer = None

        temp_v = self.temp_vid_path
        temp_a = self.temp_aud_path
        final_p = self.final_mp4_path

        def mux():
            ffmpeg_bin = get_ffmpeg_bin()
            if temp_v and temp_a and os.path.isfile(temp_v) and os.path.isfile(temp_a) and os.path.getsize(temp_a) > 44:
                cmd = [
                    ffmpeg_bin, "-y",
                    "-i", temp_v,
                    "-i", temp_a,
                    "-c:v", "copy",
                    "-c:a", "aac",
                    "-shortest",
                    final_p,
                ]
                try:
                    subprocess.run(cmd, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, timeout=45, creationflags=CREATE_NO_WINDOW)
                    for p in (temp_v, temp_a):
                        try:
                            os.remove(p)
                        except Exception:
                            pass
                    return
                except Exception:
                    pass
            if temp_v and os.path.isfile(temp_v):
                try:
                    shutil.move(temp_v, final_p)
                except Exception:
                    pass
            if temp_a and os.path.isfile(temp_a):
                try:
                    os.remove(temp_a)
                except Exception:
                    pass

        threading.Thread(target=mux, daemon=True).start()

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
                time.sleep(0.7)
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
                frame = cv2.imdecode(np.frombuffer(frame_data, dtype=np.uint8), cv2.IMREAD_COLOR)
                if frame is not None:
                    if self.manual_rotation == 90:
                        frame = cv2.rotate(frame, cv2.ROTATE_90_CLOCKWISE)
                    elif self.manual_rotation == 180:
                        frame = cv2.rotate(frame, cv2.ROTATE_180)
                    elif self.manual_rotation == 270:
                        frame = cv2.rotate(frame, cv2.ROTATE_90_COUNTERCLOCKWISE)
                    with self.lock:
                        self.current_frame = frame
                        self._frame_counter += 1
                        now = time.time()
                        if now - self._fps_ts >= 1.0:
                            self.measured_fps = self._frame_counter
                            self._frame_counter = 0
                            self._fps_ts = now
                        if self.is_recording:
                            if self.video_writer is None and self.temp_vid_path:
                                h, w = frame.shape[:2]
                                self.video_writer = cv2.VideoWriter(self.temp_vid_path, cv2.VideoWriter_fourcc(*"mp4v"), 25.0, (w, h))
                            if self.video_writer is not None:
                                self.video_writer.write(frame)
                                self.rec_count += 1
            except Exception:
                break
        try:
            sock.close()
        except Exception:
            pass
        self.is_running = False

    def _audio_worker(self):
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
        try:
            while self.is_running:
                r = sock.recv_into(pcm_buf)
                if r <= 0:
                    break
                chunk = bytes(pcm_buf[:r])
                if self.is_recording and self.wave_writer is not None:
                    with self.audio_lock:
                        try:
                            self.wave_writer.writeframes(chunk)
                        except Exception:
                            pass
                with self.audio_lock:
                    alive = []
                    for q in self.audio_subscribers:
                        try:
                            if len(q) < 40:
                                q.append(chunk)
                            alive.append(q)
                        except Exception:
                            pass
                    self.audio_subscribers = alive
        except Exception:
            pass
        finally:
            try:
                sock.close()
            except Exception:
                pass

    def _control_worker(self):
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
        try:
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


class WebCameraManager:
    """Manages discovery (USB ADB + local Wi-Fi + UDP beacons) and live composition."""

    def __init__(self, recordings_dir=None, external_studio=None):
        self.recordings_dir = recordings_dir or os.environ.get(
            "ADDCAM_RECORDINGS_DIR",
            os.path.join(os.path.expanduser("~"), "Videos", "AddCam"),
        )
        os.makedirs(self.recordings_dir, exist_ok=True)
        self.external_studio = external_studio
        self.adb_bin = find_adb()
        self.lock = threading.Lock()
        self.cameras = []
        self.is_running = True
        self.is_scanning_wifi = False
        self.layout_mode = "grid"   # grid | grid9 | columns | panorama | single
        self.layout_slot = 1        # 1-based main/single slot
        self.layout_page = 0        # 0 (1-3), 1 (4-6), 2 (7-9)
        self.started_at = time.time()
        self._jpeg_cache = None
        self._jpeg_cache_ts = 0.0

        if self.external_studio is None:
            threading.Thread(target=self._usb_loop, daemon=True).start()
            threading.Thread(target=self._wifi_loop, daemon=True).start()
            threading.Thread(target=self._beacon_loop, daemon=True).start()

    def active_cameras(self):
        if self.external_studio is not None:
            with self.external_studio.lock:
                return [c for c in self.external_studio.cameras if c.is_running]
        with self.lock:
            self.cameras = [c for c in self.cameras if c.is_running]
            return list(self.cameras)

    def add_camera(self, ip, v_port=PORT_VIDEO, a_port=PORT_AUDIO, c_port=PORT_CONTROL, label="Camera"):
        if self.external_studio is not None:
            self.external_studio.add_camera_if_new(ip, v_port, a_port, c_port, label=label)
            return
        with self.lock:
            self.cameras = [c for c in self.cameras if c.is_running]
            for c in self.cameras:
                if c.target_ip == ip and c.video_port == v_port:
                    return
            cam = WebCameraChannel(ip, v_port, a_port, c_port, label=label, recordings_dir=self.recordings_dir)
            self.cameras.append(cam)

    def scan_usb(self):
        if self.external_studio is not None:
            self.external_studio.scan_usb()
            return
        try:
            out = subprocess.run([self.adb_bin, "devices"], capture_output=True, text=True, timeout=2, creationflags=CREATE_NO_WINDOW).stdout
            idx = 0
            for line in out.strip().splitlines()[1:]:
                parts = line.strip().split()
                if len(parts) >= 2 and parts[1] == "device":
                    serial = parts[0]
                    vp = PORT_VIDEO + idx * 10
                    ap = PORT_AUDIO + idx * 10
                    cp = PORT_CONTROL + idx * 10
                    for local_p, remote_p in ((vp, PORT_VIDEO), (ap, PORT_AUDIO), (cp, PORT_CONTROL)):
                        subprocess.run([self.adb_bin, "-s", serial, "forward", f"tcp:{local_p}", f"tcp:{remote_p}"], capture_output=True, timeout=1, creationflags=CREATE_NO_WINDOW)
                    self.add_camera("127.0.0.1", vp, ap, cp, label=f"USB #{idx + 1}")
                    idx += 1
        except Exception:
            pass

    def scan_wifi(self):
        if self.external_studio is not None:
            self.external_studio.trigger_wifi_scan()
            return
        if self.is_scanning_wifi:
            return
        self.is_scanning_wifi = True
        try:
            ips = get_local_ipv4_addresses()
            subnets = [".".join(ip.split(".")[:3]) + "." for ip in ips if len(ip.split(".")) == 4]
            if not subnets:
                subnets = ["192.168.1.", "192.168.0.", "192.168.43."]
            subnets = list(set(subnets))

            def probe(target_ip):
                if not self.is_running:
                    return None
                s = socket.socket()
                s.settimeout(0.30)
                try:
                    s.connect((target_ip, PORT_VIDEO))
                    s.close()
                    return target_ip
                except Exception:
                    return None

            targets = [f"{p}{i}" for p in subnets for i in range(1, 255)]
            with concurrent.futures.ThreadPoolExecutor(max_workers=50) as ex:
                for res in ex.map(probe, targets):
                    if res and self.is_running:
                        self.add_camera(res, label=f"Wi-Fi {res}")
        except Exception:
            pass
        finally:
            self.is_scanning_wifi = False

    def trigger_scan(self):
        threading.Thread(target=self.scan_usb, daemon=True).start()
        threading.Thread(target=self.scan_wifi, daemon=True).start()

    def _usb_loop(self):
        while self.is_running:
            self.scan_usb()
            time.sleep(4)

    def _wifi_loop(self):
        time.sleep(1.5)
        while self.is_running:
            self.scan_wifi()
            time.sleep(8)

    def _beacon_loop(self):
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
                        ip = text.split(":", 1)[1].strip()
                        if IPV4_RE.match(ip):
                            self.add_camera(ip, label=f"Wi-Fi {ip}")
                except socket.timeout:
                    pass
                except Exception:
                    pass
        except Exception:
            pass
        finally:
            try:
                sock.close()
            except Exception:
                pass

    def _fit_tile(self, canvas, x, y, w, h, cam, label_idx):
        cv2.rectangle(canvas, (x, y), (x + w, y + h), C_BG_DARK, -1)
        frame = None
        if cam is not None:
            with cam.lock:
                if cam.current_frame is not None:
                    frame = cam.current_frame.copy()
        if frame is not None:
            fh, fw = frame.shape[:2]
            scale = min(w / max(1, fw), h / max(1, fh))
            nw, nh = max(1, int(fw * scale)), max(1, int(fh * scale))
            resized = cv2.resize(frame, (nw, nh))
            ox = x + (w - nw) // 2
            oy = y + (h - nh) // 2
            canvas[oy:oy + nh, ox:ox + nw] = resized
            badge = f"[{label_idx}] {cam.device_name} | {cam.battery_pct}% | {getattr(cam, 'measured_fps', cam.fps)} FPS"
            cv2.rectangle(canvas, (x + 8, y + 8), (min(x + w - 8, x + 20 + len(badge) * 8), y + 32), (103, 66, 15), -1)
            cv2.putText(canvas, badge, (x + 14, y + 25), cv2.FONT_HERSHEY_SIMPLEX, 0.45, C_OK if not cam.is_recording else C_RED, 1, cv2.LINE_AA)
            if cam.is_recording:
                cv2.rectangle(canvas, (x + 2, y + 2), (x + w - 2, y + h - 2), C_RED, 4)
        else:
            msg = f"CAM {label_idx} • NO SIGNAL" if cam is None else f"CAM {label_idx} • CONNECTING..."
            (tw, _), _ = cv2.getTextSize(msg, cv2.FONT_HERSHEY_SIMPLEX, 0.58, 1)
            cv2.putText(canvas, msg, (x + (w - tw) // 2, y + h // 2), cv2.FONT_HERSHEY_SIMPLEX, 0.58, C_TEXT_MUTED, 1, cv2.LINE_AA)
        cv2.rectangle(canvas, (x, y), (x + w - 1, y + h - 1), C_BORDER, 2)

    def render_standby(self, w=1280, h=720):
        canvas = np.zeros((h, w, 3), dtype=np.uint8)
        for row in range(h):
            ratio = row / max(1, h - 1)
            canvas[row, :] = (
                int(C_CARD[0] * (1 - ratio) + C_BG_DARK[0] * ratio),
                int(C_CARD[1] * (1 - ratio) + C_BG_DARK[1] * ratio),
                int(C_CARD[2] * (1 - ratio) + C_BG_DARK[2] * ratio),
            )
        cx, cy = w // 2, h // 2 - 42
        for rad in (44, 88, 132):
            cv2.circle(canvas, (cx, cy), rad, C_BORDER, 1, cv2.LINE_AA)
        cv2.circle(canvas, (cx, cy), 132, C_CYAN_LIGHT, 2, cv2.LINE_AA)
        ang = (time.time() * 1.6) % (2 * math.pi)
        cv2.line(canvas, (cx, cy), (int(cx + 130 * math.cos(ang)), int(cy + 130 * math.sin(ang))), C_OK, 3, cv2.LINE_AA)
        cv2.circle(canvas, (cx, cy), 8, C_OK, -1, cv2.LINE_AA)

        t1 = "ADDCAM 2 WEB HOST READY"
        (tw, _), _ = cv2.getTextSize(t1, cv2.FONT_HERSHEY_SIMPLEX, 1.05, 2)
        cv2.putText(canvas, t1, (cx - tw // 2, cy + 188), cv2.FONT_HERSHEY_SIMPLEX, 1.05, C_TEXT, 2, cv2.LINE_AA)
        t2 = "Waiting for AddCam 2 cameras (USB ADB / Local Wi-Fi / Hotspot)"
        (tw2, _), _ = cv2.getTextSize(t2, cv2.FONT_HERSHEY_SIMPLEX, 0.56, 1)
        cv2.putText(canvas, t2, (cx - tw2 // 2, cy + 224), cv2.FONT_HERSHEY_SIMPLEX, 0.56, C_CYAN_LIGHT, 1, cv2.LINE_AA)
        t3 = "TCP 59200 Video | 59201 Audio | 59202 Beacon | 59203 Control"
        (tw3, _), _ = cv2.getTextSize(t3, cv2.FONT_HERSHEY_SIMPLEX, 0.45, 1)
        cv2.putText(canvas, t3, (cx - tw3 // 2, cy + 258), cv2.FONT_HERSHEY_SIMPLEX, 0.45, C_TEXT_MUTED, 1, cv2.LINE_AA)
        return canvas

    def render_composite_jpeg(self, w=1280, h=720, quality=80) -> bytes:
        now = time.time()
        if self._jpeg_cache is not None and (now - self._jpeg_cache_ts) < 0.035:
            return self._jpeg_cache

        cams = self.active_cameras()
        if not cams:
            canvas = self.render_standby(w, h)
        else:
            canvas = np.full((h, w, 3), C_BG_DEEP, dtype=np.uint8)
            mode = self.layout_mode
            if mode == "single":
                idx = max(0, min(len(cams) - 1, self.layout_slot - 1))
                self._fit_tile(canvas, 0, 0, w, h, cams[idx], idx + 1)
            elif mode == "columns":
                start = self.layout_page * 3
                slice_cams = cams[start:start + 3]
                tw = w // 3
                for i in range(3):
                    c = slice_cams[i] if i < len(slice_cams) else None
                    self._fit_tile(canvas, i * tw, 0, tw, h, c, start + i + 1)
            elif mode == "panorama":
                main_idx = max(0, min(len(cams) - 1, self.layout_slot - 1))
                others = [(i, c) for i, c in enumerate(cams) if i != main_idx][:2]
                top_h = int(h * 0.34)
                bot_h = h - top_h
                tw = w // 2
                for k in range(2):
                    if k < len(others):
                        oi, oc = others[k]
                        self._fit_tile(canvas, k * tw, 0, tw, top_h, oc, oi + 1)
                    else:
                        self._fit_tile(canvas, k * tw, 0, tw, top_h, None, k + 1)
                self._fit_tile(canvas, 0, top_h, w, bot_h, cams[main_idx], main_idx + 1)
            elif mode == "grid9":
                cw, ch = w // 3, h // 3
                for i in range(9):
                    r, col = divmod(i, 3)
                    c = cams[i] if i < len(cams) else None
                    self._fit_tile(canvas, col * cw, r * ch, cw, ch, c, i + 1)
            else:  # 2x2 grid default
                start = self.layout_page * 4
                cw, ch = w // 2, h // 2
                for i in range(4):
                    r, col = divmod(i, 2)
                    idx = start + i
                    c = cams[idx] if idx < len(cams) else None
                    self._fit_tile(canvas, col * cw, r * ch, cw, ch, c, idx + 1)

        ok, enc = cv2.imencode(".jpg", canvas, [int(cv2.IMWRITE_JPEG_QUALITY), quality])
        data = enc.tobytes() if ok else b""
        self._jpeg_cache = data
        self._jpeg_cache_ts = now
        return data

    def list_recordings(self):
        out = []
        try:
            for fn in sorted(os.listdir(self.recordings_dir), reverse=True):
                if not SAFE_REC_RE.match(fn) or fn.startswith("temp_"):
                    continue
                fp = os.path.join(self.recordings_dir, fn)
                if not os.path.isfile(fp):
                    continue
                st = os.stat(fp)
                out.append({
                    "name": fn,
                    "sizeBytes": st.st_size,
                    "modified": time.strftime("%Y-%m-%d %H:%M:%S", time.localtime(st.st_mtime)),
                })
        except Exception:
            pass
        return out


def create_app(manager: WebCameraManager, pin: str = "") -> Flask:
    app = Flask(__name__, template_folder=resource_path("templates"))
    app.config["MAX_CONTENT_LENGTH"] = 2 * 1024 * 1024

    def pin_ok() -> bool:
        if not pin:
            return True
        cand = (
            request.args.get("pin", "")
            or request.headers.get("X-AddCam-Pin", "")
            or request.cookies.get(PIN_COOKIE, "")
        ).strip()
        return hmac.compare_digest(cand, pin)

    def add_cors(resp):
        resp.headers["Access-Control-Allow-Origin"] = "*"
        resp.headers["Access-Control-Allow-Headers"] = "Content-Type, X-AddCam-Pin"
        resp.headers["Access-Control-Allow-Methods"] = "GET, POST, DELETE, OPTIONS"
        return resp

    @app.after_request
    def _after(resp):
        return add_cors(resp)

    @app.route("/")
    def index():
        if not pin_ok():
            return render_template("pin_gate.html")
        resp = make_response(render_template("dashboard.html", pin_required=bool(pin)))
        qpin = request.args.get("pin", "").strip()
        if pin and qpin and hmac.compare_digest(qpin, pin):
            resp.set_cookie(PIN_COOKIE, pin, httponly=True, samesite="Lax")
        return resp

    @app.route("/frame.jpg")
    def frame_jpg():
        if not pin_ok():
            return Response("PIN required", status=401)
        data = manager.render_composite_jpeg()
        resp = Response(data, mimetype="image/jpeg")
        resp.headers["Cache-Control"] = "no-store, no-cache, must-revalidate"
        return resp

    @app.route("/stream")
    def mjpeg_stream():
        if not pin_ok():
            return Response("PIN required", status=401)

        def generate():
            while manager.is_running:
                jpg = manager.render_composite_jpeg(quality=78)
                yield (
                    b"--frame\r\n"
                    b"Content-Type: image/jpeg\r\n"
                    b"Content-Length: " + str(len(jpg)).encode() + b"\r\n\r\n"
                    + jpg + b"\r\n"
                )
                time.sleep(0.05)

        return Response(generate(), mimetype="multipart/x-mixed-replace; boundary=frame")

    @app.route("/audio.wav")
    def audio_wav():
        if not pin_ok():
            return Response("PIN required", status=401)
        try:
            ch = max(1, int(request.args.get("ch", "1")))
        except ValueError:
            ch = 1
        cams = manager.active_cameras()
        if ch > len(cams):
            return Response("No camera audio", status=404)
        cam = cams[ch - 1]
        if not hasattr(cam, "audio_subscribers"):
            return Response("Audio relay unavailable in attached desktop mode", status=503)

        from collections import deque
        q = deque(maxlen=40)
        with cam.audio_lock:
            cam.audio_subscribers.append(q)

        def gen():
            try:
                yield create_wav_header()
                while manager.is_running and cam.is_running:
                    if q:
                        yield q.popleft()
                    else:
                        time.sleep(0.02)
            finally:
                with cam.audio_lock:
                    if q in cam.audio_subscribers:
                        cam.audio_subscribers.remove(q)

        return Response(gen(), mimetype="audio/wav")

    @app.route("/set_layout")
    def set_layout():
        if not pin_ok():
            return jsonify({"ok": False, "error": "PIN required"}), 401
        mode = request.args.get("mode", "")
        slot = request.args.get("slot", "")
        page = request.args.get("page", "")
        if mode in ("grid", "grid9", "columns", "panorama", "single"):
            manager.layout_mode = mode
        if slot.isdigit():
            manager.layout_slot = max(1, min(9, int(slot)))
        if page.isdigit():
            manager.layout_page = max(0, min(2, int(page)))
        return jsonify({"ok": True, "layout": manager.layout_mode, "slot": manager.layout_slot, "page": manager.layout_page})

    @app.route("/rotate")
    def rotate_slot():
        if not pin_ok():
            return jsonify({"ok": False, "error": "PIN required"}), 401
        try:
            slot = max(1, int(request.args.get("slot", "1")))
        except ValueError:
            slot = 1
        cams = manager.active_cameras()
        if 1 <= slot <= len(cams):
            cam = cams[slot - 1]
            cam.manual_rotation = (cam.manual_rotation + 90) % 360
            return jsonify({"ok": True, "slot": slot, "rotation": cam.manual_rotation})
        return jsonify({"ok": False, "error": "Invalid slot"}), 404

    @app.route("/api/status")
    def api_status():
        if not pin_ok():
            return jsonify({"ok": False, "error": "PIN required"}), 401
        cams = manager.active_cameras()
        cam_list = []
        for idx, c in enumerate(cams, 1):
            cam_list.append({
                "slot": idx,
                "name": c.device_name,
                "ip": c.target_ip,
                "battery": c.battery_pct,
                "charging": c.is_charging,
                "screenOff": c.is_screen_off,
                "torch": c.is_torch_on,
                "cameraFacing": c.camera_facing,
                "fps": getattr(c, "measured_fps", c.fps) or c.fps,
                "recording": c.is_recording,
                "recFrames": c.rec_count,
                "rotation": c.manual_rotation,
            })
        return jsonify({
            "ok": True,
            "activeCameras": len(cam_list),
            "motionCount": 0,
            "cameras": cam_list,
            "layout": manager.layout_mode,
            "slot": manager.layout_slot,
            "page": manager.layout_page,
            "scanning": manager.is_scanning_wifi,
            "hostIps": get_local_ipv4_addresses(),
            "ports": {"video": PORT_VIDEO, "audio": PORT_AUDIO, "beacon": PORT_BEACON, "control": PORT_CONTROL},
            "recordingsCount": len(manager.list_recordings()),
            "recordingsDir": manager.recordings_dir,
            "uptimeSec": int(time.time() - manager.started_at),
            "pinRequired": bool(pin),
        })

    @app.route("/api/camera/<int:slot>/<action>", methods=["POST"])
    def camera_action(slot: int, action: str):
        if not pin_ok():
            return jsonify({"ok": False, "error": "PIN required"}), 401
        cams = manager.active_cameras()
        if slot < 1 or slot > len(cams):
            return jsonify({"ok": False, "error": "Camera not found"}), 404
        cam = cams[slot - 1]
        if action == "record":
            cam.toggle_recording()
        elif action == "camera":
            cam.toggle_camera()
        elif action == "torch":
            cam.toggle_torch()
        elif action == "screen":
            cam.toggle_screen()
        elif action == "rotate":
            cam.manual_rotation = (cam.manual_rotation + 90) % 360
        elif action == "disconnect":
            cam.close()
        else:
            return jsonify({"ok": False, "error": "Unknown action"}), 400
        return jsonify({"ok": True, "slot": slot, "action": action, "recording": cam.is_recording, "rotation": cam.manual_rotation})

    @app.route("/api/scan", methods=["POST"])
    def api_scan():
        if not pin_ok():
            return jsonify({"ok": False, "error": "PIN required"}), 401
        manager.trigger_scan()
        return jsonify({"ok": True})

    @app.route("/api/connect", methods=["POST"])
    def api_connect():
        if not pin_ok():
            return jsonify({"ok": False, "error": "PIN required"}), 401
        body = request.get_json(silent=True) or {}
        ip = str(body.get("ip", "")).strip()
        if not IPV4_RE.match(ip):
            return jsonify({"ok": False, "error": "Invalid IPv4 address"}), 400
        manager.add_camera(ip, label=f"Wi-Fi {ip}")
        return jsonify({"ok": True, "ip": ip})

    @app.route("/api/recordings")
    def api_recordings():
        if not pin_ok():
            return jsonify({"ok": False, "error": "PIN required"}), 401
        return jsonify({"ok": True, "recordings": manager.list_recordings(), "dir": manager.recordings_dir})

    @app.route("/recordings/<filename>")
    def serve_recording(filename: str):
        if not pin_ok():
            return Response("PIN required", status=401)
        if not SAFE_REC_RE.match(filename):
            abort(400)
        return send_from_directory(manager.recordings_dir, filename, as_attachment=request.args.get("dl") == "1")

    @app.route("/recordings/<filename>", methods=["DELETE"])
    def delete_recording(filename: str):
        if not pin_ok():
            return jsonify({"ok": False, "error": "PIN required"}), 401
        if not SAFE_REC_RE.match(filename):
            abort(400)
        fp = os.path.join(manager.recordings_dir, filename)
        if os.path.isfile(fp):
            os.remove(fp)
            return jsonify({"ok": True})
        return jsonify({"ok": False, "error": "Not found"}), 404

    return app


def _ensure_stdio():
    if sys.stdout is None:
        sys.stdout = open(os.devnull, "w", encoding="utf-8")
    if sys.stderr is None:
        sys.stderr = open(os.devnull, "w", encoding="utf-8")


def start_web_server_thread(host="0.0.0.0", port=8888, pin="", recordings_dir=None, external_studio=None):
    _ensure_stdio()
    manager = WebCameraManager(recordings_dir=recordings_dir, external_studio=external_studio)
    app = create_app(manager, pin=pin)
    t = threading.Thread(
        target=lambda: app.run(host=host, port=port, threaded=True, use_reloader=False),
        daemon=True,
    )
    t.start()
    return manager, t


def main():
    _ensure_stdio()
    parser = argparse.ArgumentParser(description="AddCam 2 Offline Local Web Host (Flask)")
    parser.add_argument("--host", default=os.environ.get("ADDCAM_HOST", "0.0.0.0"))
    parser.add_argument("--port", type=int, default=int(os.environ.get("ADDCAM_PORT", "8888")))
    parser.add_argument("--pin", default=os.environ.get("ADDCAM_PIN", ""))
    parser.add_argument("--recordings", default=os.environ.get("ADDCAM_RECORDINGS_DIR", ""))
    parser.add_argument("--no-browser", action="store_true")
    args = parser.parse_args()

    rec_dir = args.recordings.strip() or None
    manager = WebCameraManager(recordings_dir=rec_dir)
    app = create_app(manager, pin=args.pin.strip())

    ips = get_local_ipv4_addresses()
    print("=" * 64)
    print("  AddCam 2 Web Host — Offline Local Studio")
    print(f"  Local URL : http://127.0.0.1:{args.port}")
    for ip in ips:
        print(f"  LAN / TV  : http://{ip}:{args.port}")
    print(f"  Recordings: {manager.recordings_dir}")
    print(f"  PIN Lock  : {'ENABLED' if args.pin.strip() else 'OFF'}")
    print("=" * 64)

    if not args.no_browser and sys.platform == "win32":
        threading.Timer(1.2, lambda: webbrowser.open(f"http://127.0.0.1:{args.port}")).start()

    app.run(host=args.host, port=args.port, threaded=True, use_reloader=False)


if __name__ == "__main__":
    main()
