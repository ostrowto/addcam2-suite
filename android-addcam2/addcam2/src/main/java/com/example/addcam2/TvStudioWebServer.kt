package com.example.addcam2

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicReference

/**
 * Zintegrowany Serwer HTTP Smart TV (Samsung Tizen, LG webOS, Android TV) i Przeglądarek.
 * Nasłuchuje jednocześnie na portach 8888 i 8080, obsługuje do 9 kamer, układy Grid (2x2/3x3),
 * 3 Columny (stronicowanie 1-3 / 4-6 / 7-9), Panorama, Audio WAV z kamer, pilota TV oraz weryfikację PIN.
 */
class TvStudioWebServer(
    private val context: Context,
    private val networkMode: HubNetworkMode,
    private val pinProvider: () -> String,
    private val pinRequiredProvider: () -> Boolean,
    private val latestCompositeJpegProvider: () -> ByteArray,
    private val tvLayoutModeRef: AtomicReference<String>,
    private val activePageProvider: () -> Int,
    private val audioBroadcastEnabledProvider: () -> Boolean,
    private val audioBuffers: Map<Int, ConcurrentLinkedQueue<ByteArray>>,
    private val statusJsonProvider: () -> JSONObject,
    private val onLayoutRequested: (mode: String, page: Int?) -> Unit,
    private val onRotateRequested: (slotId: Int) -> Unit,
    private val onSwitchCamRequested: (slotId: Int) -> Unit
) {
    companion object {
        private const val TAG = "TvStudioWebServer"
    }

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val server8888Ref = AtomicReference<ServerSocket?>(null)
    private val server8080Ref = AtomicReference<ServerSocket?>(null)
    private var job8888: Job? = null
    private var job8080: Job? = null
    @Volatile private var running = false

    fun start() {
        if (running) return
        running = true
        job8888 = launchPortLoop(8888, server8888Ref)
        job8080 = launchPortLoop(8080, server8080Ref)
    }

    fun stop() {
        running = false
        job8888?.cancel()
        job8080?.cancel()
        try { server8888Ref.getAndSet(null)?.close() } catch (_: Exception) {}
        try { server8080Ref.getAndSet(null)?.close() } catch (_: Exception) {}
        scope.cancel()
    }

    private fun launchPortLoop(port: Int, ref: AtomicReference<ServerSocket?>): Job {
        return scope.launch(Dispatchers.IO) {
            while (isActive && running) {
                var srv: ServerSocket? = null
                try {
                    srv = ServerSocket().apply {
                        reuseAddress = true
                        bind(InetSocketAddress(port))
                    }
                    ref.set(srv)
                    Log.i(TAG, "Serwer TV Studio aktywny na porcie $port")
                    while (isActive && running) {
                        val client = srv.accept()
                        launch { handleClientHttp(client) }
                    }
                } catch (_: Exception) {
                    delay(1000)
                } finally {
                    try { srv?.close() } catch (_: Exception) {}
                    ref.compareAndSet(srv, null)
                }
            }
        }
    }

    private fun extractQueryParam(reqLine: String, key: String): String {
        val rawPath = reqLine.substringAfter(" ", "").substringBefore(" ", "")
        val query = rawPath.substringAfter("?", "")
        if (query.isEmpty()) return ""
        return query.split("&")
            .firstOrNull { it.startsWith("$key=") }
            ?.substringAfter("=")
            ?.trim()
            ?: ""
    }

    private fun isAuthorized(reqLine: String): Boolean {
        if (!pinRequiredProvider()) return true
        val expected = pinProvider()
        if (expected.isBlank()) return true
        val got = extractQueryParam(reqLine, "pin")
        return got == expected
    }

    private suspend fun handleClientHttp(client: Socket) {
        try {
            client.tcpNoDelay = true
            client.soTimeout = 2500
            val inStream = BufferedReader(InputStreamReader(client.getInputStream()))
            val reqLine = inStream.readLine() ?: ""
            while (true) {
                val h = inStream.readLine()
                if (h.isNullOrEmpty()) break
            }

            val outStream = client.getOutputStream()

            // Publiczne pobieranie APK lub ekran logowania PIN gdy brak poprawnego ?pin=
            if (reqLine.startsWith("GET /addcam.apk")) {
                val apkFile = File(context.applicationInfo.sourceDir)
                if (apkFile.exists()) {
                    val len = apkFile.length()
                    val header = "HTTP/1.1 200 OK\r\n" +
                        "Content-Type: application/vnd.android.package-archive\r\n" +
                        "Content-Length: $len\r\n" +
                        "Access-Control-Allow-Origin: *\r\n" +
                        "Content-Disposition: attachment; filename=\"addcam2.apk\"\r\n" +
                        "Connection: close\r\n\r\n"
                    outStream.write(header.toByteArray(StandardCharsets.UTF_8))
                    apkFile.inputStream().use { it.copyTo(outStream) }
                    outStream.flush()
                } else {
                    outStream.write("HTTP/1.1 404 Not Found\r\n\r\n".toByteArray())
                    outStream.flush()
                }
                return
            }

            // Bramka PIN dla głównej strony lub żądań API/obrazu
            if (!isAuthorized(reqLine)) {
                if (reqLine.startsWith("GET /frame.jpg") || reqLine.startsWith("GET /api/")) {
                    val resp = "HTTP/1.1 401 Unauthorized\r\nContent-Type: text/plain\r\nAccess-Control-Allow-Origin: *\r\nConnection: close\r\n\r\nPIN_REQUIRED"
                    outStream.write(resp.toByteArray(StandardCharsets.UTF_8))
                    outStream.flush()
                } else {
                    val pinHtml = buildPinGateHtml()
                    val bytes = pinHtml.toByteArray(StandardCharsets.UTF_8)
                    val header = "HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=UTF-8\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
                    outStream.write(header.toByteArray(StandardCharsets.UTF_8))
                    outStream.write(bytes)
                    outStream.flush()
                }
                return
            }

            when {
                reqLine.startsWith("GET /frame.jpg") -> {
                    val bytes = latestCompositeJpegProvider()
                    val header = "HTTP/1.1 200 OK\r\n" +
                        "Content-Type: image/jpeg\r\n" +
                        "Content-Length: ${bytes.size}\r\n" +
                        "Access-Control-Allow-Origin: *\r\n" +
                        "Cache-Control: no-cache, no-store, must-revalidate\r\n" +
                        "Pragma: no-cache\r\n" +
                        "Expires: 0\r\n" +
                        "Connection: close\r\n\r\n"
                    outStream.write(header.toByteArray(StandardCharsets.UTF_8))
                    outStream.write(bytes)
                    outStream.flush()
                }
                reqLine.startsWith("GET /stream") -> {
                    outStream.write(
                        ("HTTP/1.1 200 OK\r\nContent-Type: multipart/x-mixed-replace; boundary=frame\r\nAccess-Control-Allow-Origin: *\r\n\r\n")
                            .toByteArray(StandardCharsets.UTF_8)
                    )
                    outStream.flush()
                    while (scope.isActive && running && !client.isClosed) {
                        val bytes = latestCompositeJpegProvider()
                        val partHeader = "--frame\r\nContent-Type: image/jpeg\r\nContent-Length: ${bytes.size}\r\n\r\n"
                        outStream.write(partHeader.toByteArray(StandardCharsets.UTF_8))
                        outStream.write(bytes)
                        outStream.write("\r\n".toByteArray(StandardCharsets.UTF_8))
                        outStream.flush()
                        delay(45)
                    }
                }
                reqLine.startsWith("GET /audio.wav") -> {
                    if (!audioBroadcastEnabledProvider()) {
                        outStream.write("HTTP/1.1 204 No Content\r\nAccess-Control-Allow-Origin: *\r\nConnection: close\r\n\r\n".toByteArray())
                        outStream.flush()
                        return
                    }
                    val chNum = extractQueryParam(reqLine, "ch").toIntOrNull()?.coerceIn(1, 9) ?: 1
                    val q = audioBuffers[chNum]
                    val wavHeader = createWavHeader()
                    val header = "HTTP/1.1 200 OK\r\n" +
                        "Content-Type: audio/wav\r\n" +
                        "Access-Control-Allow-Origin: *\r\n" +
                        "Cache-Control: no-cache, no-store, must-revalidate\r\n" +
                        "Connection: close\r\n\r\n"
                    outStream.write(header.toByteArray(StandardCharsets.UTF_8))
                    outStream.write(wavHeader)
                    outStream.flush()

                    val silenceChunk = ByteArray(1024)
                    while (scope.isActive && running && !client.isClosed && audioBroadcastEnabledProvider()) {
                        val chunk = q?.poll()
                        if (chunk != null) {
                            outStream.write(chunk)
                            outStream.flush()
                        } else {
                            delay(35)
                            if (q.isNullOrEmpty()) {
                                outStream.write(silenceChunk)
                                outStream.flush()
                            }
                        }
                    }
                }
                reqLine.startsWith("GET /set_layout") -> {
                    val mode = extractQueryParam(reqLine, "mode")
                    val page = extractQueryParam(reqLine, "page").toIntOrNull()
                    if (mode in listOf("grid", "grid9", "columns", "panorama", "single")) {
                        onLayoutRequested(mode, page)
                    } else if (page != null) {
                        onLayoutRequested(tvLayoutModeRef.get(), page)
                    }
                    outStream.write("HTTP/1.1 200 OK\r\nContent-Type: text/plain\r\nAccess-Control-Allow-Origin: *\r\nConnection: close\r\n\r\nOK".toByteArray())
                    outStream.flush()
                }
                reqLine.startsWith("GET /rotate") -> {
                    val slot = extractQueryParam(reqLine, "slot").toIntOrNull() ?: 1
                    onRotateRequested(slot)
                    outStream.write("HTTP/1.1 200 OK\r\nContent-Type: text/plain\r\nAccess-Control-Allow-Origin: *\r\nConnection: close\r\n\r\nOK".toByteArray())
                    outStream.flush()
                }
                reqLine.startsWith("GET /switch_cam") -> {
                    val slot = extractQueryParam(reqLine, "slot").toIntOrNull() ?: 1
                    onSwitchCamRequested(slot)
                    outStream.write("HTTP/1.1 200 OK\r\nContent-Type: text/plain\r\nAccess-Control-Allow-Origin: *\r\nConnection: close\r\n\r\nOK".toByteArray())
                    outStream.flush()
                }
                reqLine.startsWith("GET /api/status") -> {
                    val jsonBytes = statusJsonProvider().toString().toByteArray(StandardCharsets.UTF_8)
                    val header = "HTTP/1.1 200 OK\r\nContent-Type: application/json; charset=UTF-8\r\nContent-Length: ${jsonBytes.size}\r\nAccess-Control-Allow-Origin: *\r\nConnection: close\r\n\r\n"
                    outStream.write(header.toByteArray(StandardCharsets.UTF_8))
                    outStream.write(jsonBytes)
                    outStream.flush()
                }
                else -> {
                    val pinParam = extractQueryParam(reqLine, "pin")
                    val html = buildDashboardHtml(pinParam)
                    val bytes = html.toByteArray(StandardCharsets.UTF_8)
                    val header = "HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=UTF-8\r\nContent-Length: ${bytes.size}\r\nAccess-Control-Allow-Origin: *\r\nConnection: close\r\n\r\n"
                    outStream.write(header.toByteArray(StandardCharsets.UTF_8))
                    outStream.write(bytes)
                    outStream.flush()
                }
            }
        } catch (_: Exception) {
        } finally {
            try { client.close() } catch (_: Exception) {}
        }
    }

    private fun buildPinGateHtml(): String = """
        <!DOCTYPE html>
        <html lang="en">
        <head>
            <meta charset="utf-8">
            <meta name="viewport" content="width=device-width, initial-scale=1">
            <title>AddCam 2 Studio • PIN Authorization</title>
            <style>
                body { background: #004472; color: #fff; font-family: sans-serif; display: flex; align-items: center; justify-content: center; height: 100vh; margin: 0; }
                .card { background: #09568d; border: 2px solid #47add5; border-radius: 16px; padding: 28px; text-align: center; max-width: 360px; width: 90%; }
                h2 { color: #47add5; margin-top: 0; }
                input { width: 100%; padding: 12px; font-size: 22px; text-align: center; letter-spacing: 6px; border-radius: 8px; border: 1px solid #3b6ba5; background: #0f4267; color: #2cf59b; margin: 14px 0; box-sizing: border-box; }
                button { width: 100%; padding: 12px; font-size: 16px; font-weight: bold; background: #0090c7; color: #f6fbff; border: none; border-radius: 8px; cursor: pointer; }
            </style>
        </head>
        <body>
            <div class="card">
                <h2>🛡️ AddCam 2 Studio</h2>
                <p style="color:#94a3b8;font-size:13px;">Enter 6-digit PIN from HUB screen:</p>
                <form onsubmit="location.href='/?pin='+document.getElementById('pin').value; return false;">
                    <input id="pin" type="password" inputmode="numeric" maxlength="6" placeholder="••••••" autofocus />
                    <button type="submit">OPEN TV STUDIO</button>
                </form>
            </div>
        </body>
        </html>
    """.trimIndent()

    private fun buildDashboardHtml(pinParam: String): String {
        val netBadgeLabel = when (networkMode) {
            HubNetworkMode.LOCAL_WIFI -> tr("🌐 Mode A (Local Wi-Fi)", "🌐 Modus A (Lokales WLAN)", "🌐 Tryb A (Wi-Fi Lokalne)")
            HubNetworkMode.HUB_HOTSPOT -> tr("📡 Mode B (HUB Hotspot)", "📡 Modus B (HUB-Hotspot)", "📡 Tryb B (Hotspot HUBA)")
            HubNetworkMode.CELLULAR_SIM -> tr("📶 Mode C (LTE / Internet Relay)", "📶 Modus C (LTE / Internet-Relay)", "📶 Tryb C (GSM / Internet Relay)")
        }
        val pinSuffix = if (pinParam.isNotBlank()) "&pin=$pinParam" else ""
        val pinQuery = if (pinParam.isNotBlank()) "?pin=$pinParam" else ""
        val curLayout = tvLayoutModeRef.get()
        val curPage = activePageProvider()

        return """
            <!DOCTYPE html>
            <html lang="en">
            <head>
                <meta charset="utf-8">
                <meta name="viewport" content="width=device-width, initial-scale=1">
                <title>AddCam 2 Studio • 9-Cam Mesh Monitor</title>
                <style>
                    * { margin: 0; padding: 0; box-sizing: border-box; }
                    body { background: #004472; color: #fff; font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif; display: flex; flex-direction: column; width: 100vw; height: 100vh; overflow: hidden; }
                    #topBar { height: 52px; background: #0f4267; display: flex; align-items: center; justify-content: space-between; padding: 0 14px; border-bottom: 2px solid #3b6ba5; z-index: 10; gap: 8px; overflow-x: auto; }
                    .brand { font-size: 14px; font-weight: bold; color: #f6fbff; white-space: nowrap; }
                    .controls { display: flex; align-items: center; gap: 6px; flex-wrap: nowrap; }
                    .btn-group { display: flex; align-items: center; background: #09568d; padding: 2px; border-radius: 8px; border: 1px solid #3b6ba5; }
                    .btn-ctrl, .btn-aud { background: transparent; color: #d6e9fa; border: none; padding: 6px 9px; border-radius: 6px; font-weight: bold; font-size: 11px; cursor: pointer; white-space: nowrap; }
                    .btn-ctrl.active { background: #0090c7; color: #f6fbff; }
                    .btn-aud.active { background: #0090c7; color: #f6fbff; }
                    .btn-fs { background: #0065b1; color: #f6fbff; border: 1px solid #47add5; padding: 6px 10px; border-radius: 8px; font-weight: bold; cursor: pointer; font-size: 11px; white-space: nowrap; }
                    .badge { background: #09568d; color: #2cf59b; border: 1.5px solid #2cf59b; padding: 4px 9px; border-radius: 20px; font-weight: bold; font-size: 11px; white-space: nowrap; }
                    #stage { flex: 1; width: 100%; display: flex; align-items: center; justify-content: center; background: #004472; }
                    #liveFeed { max-width: 100%; max-height: 100%; width: 100%; height: 100%; object-fit: contain; }
                </style>
            </head>
            <body>
                <div id="topBar">
                    <div class="brand">🛡️ AddCam 2 • <span style="color:#2cf59b;font-size:11px;">$netBadgeLabel</span></div>
                    <div class="controls">
                        <div class="btn-group">
                            <button class="btn-ctrl ${if (curLayout == "grid") "active" else ""}" id="btnGrid" onclick="setLayout('grid')">🪟 2x2</button>
                            <button class="btn-ctrl ${if (curLayout == "grid9") "active" else ""}" id="btnGrid9" onclick="setLayout('grid9')">🎛️ 3x3 (9)</button>
                            <button class="btn-ctrl ${if (curLayout == "columns") "active" else ""}" id="btnCols" onclick="setLayout('columns')">⏸️ 3 Col</button>
                            <button class="btn-ctrl ${if (curLayout == "panorama") "active" else ""}" id="btnPan" onclick="setLayout('panorama')">📺 Panorama</button>
                        </div>
                        <div class="btn-group">
                            <button class="btn-ctrl ${if (curPage == 0) "active" else ""}" id="btnPg0" onclick="setPage(0)">1-3</button>
                            <button class="btn-ctrl ${if (curPage == 1) "active" else ""}" id="btnPg1" onclick="setPage(1)">4-6</button>
                            <button class="btn-ctrl ${if (curPage == 2) "active" else ""}" id="btnPg2" onclick="setPage(2)">7-9</button>
                        </div>
                        <div class="btn-group">
                            <button class="btn-aud active" id="btnAud0" onclick="setAudio(0)">🔇</button>
                            <button class="btn-aud" id="btnAud1" onclick="setAudio(1)">🔊1</button>
                            <button class="btn-aud" id="btnAud2" onclick="setAudio(2)">🔊2</button>
                            <button class="btn-aud" id="btnAud3" onclick="setAudio(3)">🔊3</button>
                            <button class="btn-aud" id="btnAud4" onclick="setAudio(4)">🔊4</button>
                        </div>
                        <div class="btn-group">
                            <button class="btn-ctrl" id="langEN" onclick="setLang('EN')">EN</button>
                            <button class="btn-ctrl" id="langDE" onclick="setLang('DE')">DE</button>
                            <button class="btn-ctrl" id="langPL" onclick="setLang('PL')">PL</button>
                        </div>
                        <button class="btn-fs" onclick="toggleFs()">📺 FULL</button>
                        <div class="badge" id="fpsBadge">● CONNECTING...</div>
                    </div>
                </div>
                <div id="stage">
                    <img id="liveFeed" src="/frame.jpg$pinQuery" alt="Live feed" />
                </div>
                <audio id="tvAudio" preload="none"></audio>
                <video id="keepAwakeVid" autoplay loop muted playsinline style="position:fixed;bottom:0;right:0;width:1px;height:1px;opacity:0.01;pointer-events:none;">
                    <source src="data:video/mp4;base64,AAAAIGZ0eXBpc29tAAACAGlzb21pc28yYXZjMW1wNDEAAAAIZnJlZQAAAB5tZGF0AAAC" type="video/mp4">
                </video>
                <script>
                    var img = document.getElementById('liveFeed');
                    var badge = document.getElementById('fpsBadge');
                    var tvAudio = document.getElementById('tvAudio');
                    var pinSuffix = "$pinSuffix";
                    var pinQuery = "$pinQuery";
                    var count = 0, fps = 0;

                    var LANG_KEY = 'addcam_web_lang';
                    var I18N = {
                        EN: { cols: '⏸️ 3 Col', pan: '📺 Panorama', conn: '● CONNECTING...', live: 'LIVE', cam: 'CAM', mot: 'MOTION' },
                        DE: { cols: '⏸️ 3 Sp.', pan: '📺 Panorama', conn: '● VERBINDE...', live: 'LIVE', cam: 'KAM', mot: 'BEWEGUNG' },
                        PL: { cols: '⏸️ 3 Kol', pan: '📺 Panorama', conn: '● ŁĄCZENIE...', live: 'NA ŻYWO', cam: 'KAM', mot: 'RUCH' }
                    };
                    var curLang = localStorage.getItem(LANG_KEY) || 'EN';
                    function setLang(l) {
                        curLang = I18N[l] ? l : 'EN';
                        localStorage.setItem(LANG_KEY, curLang);
                        document.getElementById('langEN').classList.toggle('active', curLang === 'EN');
                        document.getElementById('langDE').classList.toggle('active', curLang === 'DE');
                        document.getElementById('langPL').classList.toggle('active', curLang === 'PL');
                        document.getElementById('btnCols').textContent = I18N[curLang].cols;
                        document.getElementById('btnPan').textContent = I18N[curLang].pan;
                    }
                    setLang(curLang);

                    function setLayout(mode) {
                        fetch('/set_layout?mode=' + mode + pinSuffix).catch(function(){});
                        document.getElementById('btnGrid').classList.toggle('active', mode === 'grid');
                        document.getElementById('btnGrid9').classList.toggle('active', mode === 'grid9');
                        document.getElementById('btnCols').classList.toggle('active', mode === 'columns');
                        document.getElementById('btnPan').classList.toggle('active', mode === 'panorama');
                    }

                    function setPage(p) {
                        fetch('/set_layout?page=' + p + pinSuffix).catch(function(){});
                        document.getElementById('btnPg0').classList.toggle('active', p === 0);
                        document.getElementById('btnPg1').classList.toggle('active', p === 1);
                        document.getElementById('btnPg2').classList.toggle('active', p === 2);
                    }

                    window.addEventListener('keydown', function(e) {
                        if (e.key === '1') setLayout('grid');
                        else if (e.key === '2') setLayout('columns');
                        else if (e.key === '3') setLayout('panorama');
                        else if (e.key === '9') setLayout('grid9');
                        else if (e.key === '0') setAudio(0);
                        else if (e.key === 'ArrowLeft') setPage(0);
                        else if (e.key === 'ArrowRight') setPage(1);
                        else if (e.key === 'f' || e.key === 'F') toggleFs();
                    });

                    function setAudio(ch) {
                        document.querySelectorAll('.btn-aud').forEach(function(b){ b.classList.remove('active'); });
                        var btn = document.getElementById('btnAud' + ch);
                        if (btn) btn.classList.add('active');
                        if (ch === 0) {
                            tvAudio.pause();
                            tvAudio.src = "";
                        } else {
                            tvAudio.src = '/audio.wav?ch=' + ch + '&ts=' + Date.now() + pinSuffix;
                            tvAudio.play().catch(function(){});
                        }
                    }

                    function keepScreenOn() {
                        if ('wakeLock' in navigator) {
                            navigator.wakeLock.request('screen').catch(function(){});
                        }
                    }
                    keepScreenOn();
                    setInterval(keepScreenOn, 30000);

                    function toggleFs() {
                        if (!document.fullscreenElement) {
                            document.documentElement.requestFullscreen().catch(function(){});
                        } else {
                            document.exitFullscreen().catch(function(){});
                        }
                    }

                    setInterval(function() {
                        fps = count;
                        count = 0;
                        fetch('/api/status' + pinQuery).then(function(r){ return r.json(); }).then(function(d){
                            var mot = d.motionCount > 0 ? " • 🚨 MOTION(" + d.motionCount + ")" : "";
                            badge.textContent = "● " + d.activeCameras + "/9 CAM • " + fps + " FPS" + mot;
                        }).catch(function(){
                            badge.textContent = "● LIVE (" + fps + " FPS)";
                        });
                    }, 1000);

                    function nextFrame() {
                        var n = new Image();
                        n.onload = function() {
                            img.src = n.src;
                            count++;
                            setTimeout(nextFrame, 40);
                        };
                        n.onerror = function() {
                            setTimeout(nextFrame, 500);
                        };
                        n.src = '/frame.jpg?ts=' + Date.now() + pinSuffix;
                    }
                    nextFrame();
                </script>
            </body>
            </html>
        """.trimIndent()
    }

    private fun createWavHeader(
        sampleRate: Int = 44100,
        channels: Int = 1,
        bitsPerSample: Int = 16
    ): ByteArray {
        val header = ByteArray(44)
        val totalDataLen = 0x7FFFFF00L
        val totalAudioLen = totalDataLen - 36
        val byteRate = sampleRate * channels * bitsPerSample / 8
        header[0] = 'R'.code.toByte(); header[1] = 'I'.code.toByte(); header[2] = 'F'.code.toByte(); header[3] = 'F'.code.toByte()
        header[4] = (totalDataLen and 0xff).toByte()
        header[5] = ((totalDataLen shr 8) and 0xff).toByte()
        header[6] = ((totalDataLen shr 16) and 0xff).toByte()
        header[7] = ((totalDataLen shr 24) and 0xff).toByte()
        header[8] = 'W'.code.toByte(); header[9] = 'A'.code.toByte(); header[10] = 'V'.code.toByte(); header[11] = 'E'.code.toByte()
        header[12] = 'f'.code.toByte(); header[13] = 'm'.code.toByte(); header[14] = 't'.code.toByte(); header[15] = ' '.code.toByte()
        header[16] = 16; header[17] = 0; header[18] = 0; header[19] = 0
        header[20] = 1; header[21] = 0
        header[22] = channels.toByte(); header[23] = 0
        header[24] = (sampleRate and 0xff).toByte()
        header[25] = ((sampleRate shr 8) and 0xff).toByte()
        header[26] = ((sampleRate shr 16) and 0xff).toByte()
        header[27] = ((sampleRate shr 24) and 0xff).toByte()
        header[28] = (byteRate and 0xff).toByte()
        header[29] = ((byteRate shr 8) and 0xff).toByte()
        header[30] = ((byteRate shr 16) and 0xff).toByte()
        header[31] = ((byteRate shr 24) and 0xff).toByte()
        header[32] = (channels * bitsPerSample / 8).toByte(); header[33] = 0
        header[34] = bitsPerSample.toByte(); header[35] = 0
        header[36] = 'd'.code.toByte(); header[37] = 'a'.code.toByte(); header[38] = 't'.code.toByte(); header[39] = 'a'.code.toByte()
        header[40] = (totalAudioLen and 0xff).toByte()
        header[41] = ((totalAudioLen shr 8) and 0xff).toByte()
        header[42] = ((totalAudioLen shr 16) and 0xff).toByte()
        header[43] = ((totalAudioLen shr 24) and 0xff).toByte()
        return header
    }
}
