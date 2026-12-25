package com.example.addcam2

import android.Manifest
import android.bluetooth.BluetoothManager
import android.bluetooth.le.*
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Bundle
import android.os.ParcelUuid
import android.view.OrientationEventListener
import android.view.Surface
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import android.content.res.Configuration
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.viewinterop.AndroidView
import android.graphics.Matrix
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.*
import java.io.*
import java.net.*
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.util.*
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.atomic.AtomicReference
import android.app.Activity
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.json.JSONObject

fun Modifier.tvFocusRing(
    focusColor: Color = Color(0xFF47ADD5),
    cornerRadius: Dp = 12.dp
): Modifier = composed {
    var isFocused by remember { mutableStateOf(false) }
    this
        .onFocusChanged { isFocused = it.isFocused }
        .then(
            if (isFocused) Modifier.border(3.dp, focusColor, RoundedCornerShape(cornerRadius))
            else Modifier
        )
}

fun Modifier.tvFocusable(
    focusColor: Color = Color(0xFF47ADD5),
    cornerRadius: Dp = 12.dp,
    onClick: () -> Unit
): Modifier = composed {
    var isFocused by remember { mutableStateOf(false) }
    val interactionSource = remember { MutableInteractionSource() }
    this
        .onFocusChanged { isFocused = it.isFocused }
        .then(
            if (isFocused) Modifier.border(3.dp, focusColor, RoundedCornerShape(cornerRadius))
            else Modifier
        )
        .clickable(
            interactionSource = interactionSource,
            indication = LocalIndication.current,
            onClick = onClick
        )
}

enum class AppMode {
    SELECT,
    TRANSMITTER, // Camera mode
    RECEIVER,    // Monitor mode
    HOST         // Multi-View Studio (3x33% multi-camera host)
}

val ADDCAM_SERVICE_UUID: UUID = UUID.fromString("0000addc-0000-1000-8000-00805f9b34fb")

class MainActivity : ComponentActivity() {

    private fun getRequiredPermissions(): Array<String> {
        val list = mutableListOf(
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.ACCESS_FINE_LOCATION
        )
        if (packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)) {
            list.add(Manifest.permission.CAMERA)
        }
        if (packageManager.hasSystemFeature(PackageManager.FEATURE_MICROPHONE)) {
            list.add(Manifest.permission.RECORD_AUDIO)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            list.add(Manifest.permission.NEARBY_WIFI_DEVICES)
            list.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (Build.VERSION.SDK_INT >= 37) {
            list.add(Manifest.permission.ACCESS_LOCAL_NETWORK)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            list.add(Manifest.permission.BLUETOOTH_SCAN)
            list.add(Manifest.permission.BLUETOOTH_ADVERTISE)
            list.add(Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            @Suppress("DEPRECATION")
            list.add(Manifest.permission.BLUETOOTH)
            @Suppress("DEPRECATION")
            list.add(Manifest.permission.BLUETOOTH_ADMIN)
        }
        return list.toTypedArray()
    }

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { perms ->
        val hasCamHw = packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)
        val cameraGranted = perms[Manifest.permission.CAMERA] ?: true
        val audioGranted = perms[Manifest.permission.RECORD_AUDIO] ?: true
        if (hasCamHw && (!cameraGranted || !audioGranted)) {
            Toast.makeText(this, tr("Allow camera and microphone access to broadcast from this device.", "Kamera- und Mikrofonzugriff erlauben, um von diesem Gerät zu senden.", "Aby nadawać z tego urządzenia, zezwól na kamerę i mikrofon."), Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AddCamI18n.init(this)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                } else {
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }
        }
        try {
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
        } catch (_: Exception) {}
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
        @Suppress("DEPRECATION")
        window.addFlags(
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
            WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD or
            WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
            WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
        )
        hideSystemBars()

        val needed = getRequiredPermissions()
        if (needed.any { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }) {
            permissionLauncher.launch(needed)
        }

        val autoBootMode = intent?.getStringExtra("AUTO_BOOT_MODE")
        val autoBootNet = intent?.getStringExtra("AUTO_BOOT_NET")

        setContent {
            AddCam2Theme {
                AddCamApp(initialBootMode = autoBootMode, initialBootNet = autoBootNet)
            }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            hideSystemBars()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isFinishing) {
            AddCamForegroundService.stop(this)
        }
    }

    private fun hideSystemBars() {
        val insetsController = WindowCompat.getInsetsController(window, window.decorView)
        insetsController.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        insetsController.hide(WindowInsetsCompat.Type.systemBars())
    }
}

@Composable
fun AddCamApp(
    initialBootMode: String? = null,
    initialBootNet: String? = null
) {
    val context = LocalContext.current
    var mode by remember {
        mutableStateOf(
            when (initialBootMode) {
                "HOST" -> AppMode.HOST
                "TRANSMITTER" -> AppMode.TRANSMITTER
                else -> AppMode.SELECT
            }
        )
    }
    var selectedHubNetworkMode by remember {
        mutableStateOf(
            try {
                if (!initialBootNet.isNullOrBlank()) HubNetworkMode.valueOf(initialBootNet) else HubNetworkMode.LOCAL_WIFI
            } catch (_: Exception) {
                HubNetworkMode.LOCAL_WIFI
            }
        )
    }

    LaunchedEffect(mode) {
        when (mode) {
            AppMode.SELECT -> AddCamForegroundService.stop(context)
            AppMode.TRANSMITTER -> AddCamForegroundService.start(context, tr("CAMERA mode: Camera, Mesh & Mic active", "KAMERA-Modus: Kamera, Mesh & Mikrofon aktiv", "Tryb NADAJĘ: Kamera, Mesh & Mikrofon aktywne"))
            AppMode.RECEIVER -> AddCamForegroundService.start(context, tr("MONITOR mode: Preview & Recording active", "MONITOR-Modus: Vorschau & Aufnahme aktiv", "Tryb ODBIERAM: Podgląd & Nagrywanie aktywne"))
            AppMode.HOST -> AddCamForegroundService.start(context, tr("HOST STUDIO mode: 9-Cam Mesh & TV Server active", "HOST-STUDIO-Modus: 9-Kamera-Mesh & TV-Server aktiv", "Tryb HOST STUDIO: 9-Cam Mesh & Serwer TV aktywne"))
        }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = Color(0xFF004472)
    ) {
        when (mode) {
            AppMode.SELECT -> ModeSelectionScreen(
                onSelectTransmitter = { mode = AppMode.TRANSMITTER },
                onSelectReceiver = { mode = AppMode.RECEIVER },
                onSelectHost = { networkMode ->
                    selectedHubNetworkMode = networkMode
                    AddCamPrefs.setAutoBootNetMode(context, networkMode.name)
                    mode = AppMode.HOST
                }
            )
            AppMode.TRANSMITTER -> TransmitterScreen(onBack = { mode = AppMode.SELECT })
            AppMode.RECEIVER -> ReceiverScreen(onBack = { mode = AppMode.SELECT })
            AppMode.HOST -> HostStudioScreen(networkMode = selectedHubNetworkMode, onBack = { mode = AppMode.SELECT })
        }
    }
}

// -------------------------------------------------------------
// 1. Ekran Wyboru Trybu (Z trybem HOST dla studia reżyserskiego)
// -------------------------------------------------------------
@Composable
fun ModeSelectionScreen(
    onSelectTransmitter: () -> Unit,
    onSelectReceiver: () -> Unit,
    onSelectHost: (HubNetworkMode) -> Unit
) {
    var showNetworkModeDialog by remember { mutableStateOf(false) }
    var showClusterSettings by remember { mutableStateOf(false) }
    val hostFocusRequester = remember { FocusRequester() }
    val optionAFocusRequester = remember { FocusRequester() }

    if (showClusterSettings) {
        ClusterSettingsDialog(onDismiss = { showClusterSettings = false })
    }

    LaunchedEffect(Unit) {
        delay(120)
        try { hostFocusRequester.requestFocus() } catch (_: Exception) {}
    }

    LaunchedEffect(showNetworkModeDialog) {
        if (showNetworkModeDialog) {
            delay(100)
            try { optionAFocusRequester.requestFocus() } catch (_: Exception) {}
        }
    }

    if (showNetworkModeDialog) {
        AlertDialog(
            onDismissRequest = { showNetworkModeDialog = false },
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    HostCrownIcon(size = 20.dp, tint = Color(0xFFFFCC00))
                    Text(
                        text = tr("Select HUB Network Mode", "HUB-Netzwerkmodus wählen", "Wybierz Tryb Sieciowy HUBA"),
                        color = Color(0xFFFFCC00),
                        fontWeight = FontWeight.Bold,
                        fontSize = 18.sp
                    )
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = tr("How should cameras connect to the HUB?", "Wie sollen sich die Kameras mit dem HUB verbinden?", "W jaki sposób kamery mają łączyć się z HUB-em?"),
                        fontSize = 12.sp,
                        color = Color(0xFFD6E9FA)
                    )

                    // Opcja A
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(optionAFocusRequester)
                            .tvFocusable(Color(0xFF47ADD5), 12.dp) {
                                showNetworkModeDialog = false
                                onSelectHost(HubNetworkMode.LOCAL_WIFI)
                            },
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF09568D)),
                        border = CardDefaults.outlinedCardBorder().copy(brush = androidx.compose.ui.graphics.SolidColor(Color(0xFF47ADD5)))
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(tr("🌐 Mode A: Local Wi-Fi (Router / Offline LAN)", "🌐 Modus A: Lokales WLAN (Router / Offline-LAN)", "🌐 Opcja A: Dostępne Wi-Fi (Router)"), fontWeight = FontWeight.Bold, color = Color(0xFF47ADD5), fontSize = 14.sp)
                            Text(tr("Home or office Wi-Fi. Works 100% offline with no internet required.", "Heim- oder Büro-WLAN. Funktioniert 100% offline ohne Internet.", "Standardowa sieć domowa/biurowa. Wszystkie telefony w tej samej sieci Wi-Fi."), color = Color.LightGray, fontSize = 11.sp)
                        }
                    }

                    // Opcja B
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .tvFocusable(Color(0xFFFFCC00), 12.dp) {
                                showNetworkModeDialog = false
                                onSelectHost(HubNetworkMode.HUB_HOTSPOT)
                            },
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF0065B1)),
                        border = CardDefaults.outlinedCardBorder().copy(brush = androidx.compose.ui.graphics.SolidColor(Color(0xFFFFCC00)))
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(tr("📡 Mode B: HUB Hotspot (No Router)", "📡 Modus B: HUB-Hotspot (ohne Router)", "📡 Opcja B: Wi-Fi z HUBA (Hotspot)"), fontWeight = FontWeight.Bold, color = Color(0xFFFFCC00), fontSize = 14.sp)
                            Text(tr("HUB acts as the Wi-Fi router. Works outdoors or in a vehicle with zero internet.", "HUB arbeitet als WLAN-Router. Funktioniert unterwegs/im Auto ganz ohne Internet.", "HUB sam staje się routerem. Działa w plenerze, lesie, aucie bez zewnętrznego internetu."), color = Color.LightGray, fontSize = 11.sp)
                        }
                    }

                    // Opcja C
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .tvFocusable(Color(0xFF2CF59B), 12.dp) {
                                showNetworkModeDialog = false
                                onSelectHost(HubNetworkMode.CELLULAR_SIM)
                            },
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF09568D)),
                        border = CardDefaults.outlinedCardBorder().copy(brush = androidx.compose.ui.graphics.SolidColor(Color(0xFF2CF59B)))
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text(tr("📶 Mode C: Cellular (LTE / 5G Relay)", "📶 Modus C: Mobilfunk (LTE / 5G Relay)", "📶 Opcja C: Sieć Komórkowa (GSM / SIM)"), fontWeight = FontWeight.Bold, color = Color(0xFF2CF59B), fontSize = 14.sp)
                            Text(tr("Optional streaming over LTE/5G mobile internet for distant cameras.", "Optionale Übertragung über LTE/5G für weit entfernte Kameras.", "Transmisja przez internet mobilny LTE/5G dla kamer oddalonych o dużą odległość."), color = Color.LightGray, fontSize = 11.sp)
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(
                    onClick = { showNetworkModeDialog = false },
                    modifier = Modifier.tvFocusRing(Color.White, 8.dp)
                ) {
                    Text(tr("Cancel", "Abbrechen", "Anuluj"), color = Color.Gray)
                }
            },
            containerColor = Color(0xFF09568D)
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        val ctx = LocalContext.current
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
            horizontalArrangement = Arrangement.End
        ) {
            LanguageSelectorPill(
                currentLang = AddCamI18n.currentLang,
                onSelect = { AddCamI18n.setLanguage(ctx, it) }
            )
        }
        Text(
            text = "📹 AddCam 2 Studio",
            fontSize = 36.sp,
            fontWeight = FontWeight.Bold,
            color = AcColors.CyanLight
        )
        Text(
            text = tr("Offline-First Multi-Camera Monitoring & Studio (Mesh & Smart TV)", "Offline-First Mehrkamera-Überwachung & Regie (Mesh & Smart TV)", "Bezprzewodowy Monitoring Wielokamerowy & Reżyseria (Mesh & Smart TV)"),
            fontSize = 13.sp,
            color = Color(0xFFD6E9FA),
            modifier = Modifier.padding(top = 4.dp, bottom = 24.dp)
        )

        // Główny KAFELEK: HOST (Centrum Reżyserskie Multi-View)
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .height(130.dp)
                .focusRequester(hostFocusRequester)
                .tvFocusable(Color(0xFFFFCC00), 12.dp) { showNetworkModeDialog = true },
            colors = CardDefaults.cardColors(containerColor = Color(0xFF0065B1)),
            border = CardDefaults.outlinedCardBorder().copy(brush = androidx.compose.ui.graphics.SolidColor(Color(0xFFFFCC00)))
        ) {
            Row(
                modifier = Modifier.fillMaxSize().padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                HostCrownIcon(size = 50.dp, tint = Color(0xFFFFCC00))
                Spacer(modifier = Modifier.width(16.dp))
                Column {
                    Text(
                        text = tr("HOST (STUDIO 3×33%)", "HOST (REGIE 3×33%)", "HOST (REŻYSERKA 3x33%)"),
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFFFFCC00)
                    )
                    Text(
                        text = tr("3 live cameras at once • Dual-Cam • Smart TV server (LG, Samsung, Android)", "3 Live-Kameras gleichzeitig • Dual-Cam • Smart-TV-Server (LG, Samsung, Android)", "Podgląd 3 kamer na raz • Dual-Cam (Góra Przód/Dół Tył) • Smart TV (LG, Samsung, Android)"),
                        fontSize = 11.sp,
                        color = Color.White
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // Dwa mniejsze kafelki pod spodem: NADAJĘ oraz ODBIERAM
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Card(
                modifier = Modifier
                    .weight(1f)
                    .height(170.dp)
                    .tvFocusable(Color(0xFF47ADD5), 12.dp) { onSelectTransmitter() },
                colors = CardDefaults.cardColors(containerColor = Color(0xFF09568D)),
                border = CardDefaults.outlinedCardBorder().copy(brush = androidx.compose.ui.graphics.SolidColor(Color(0xFF47ADD5)))
            ) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(text = "📷", fontSize = 40.sp)
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = tr("CAMERA", "KAMERA", "NADAJĘ"),
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF47ADD5)
                    )
                    Text(
                        text = tr("(Phone as Camera)", "(Telefon als Kamera)", "(Telefon jako Kamera)"),
                        fontSize = 11.sp,
                        color = Color.White,
                        textAlign = TextAlign.Center
                    )
                }
            }

            Card(
                modifier = Modifier
                    .weight(1f)
                    .height(170.dp)
                    .tvFocusable(Color(0xFF2CF59B), 12.dp) { onSelectReceiver() },
                colors = CardDefaults.cardColors(containerColor = Color(0xFF09568D)),
                border = CardDefaults.outlinedCardBorder().copy(brush = androidx.compose.ui.graphics.SolidColor(Color(0xFF2CF59B)))
            ) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(text = "📺", fontSize = 40.sp)
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = tr("MONITOR", "MONITOR", "ODBIERAM"),
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF2CF59B)
                    )
                    Text(
                        text = tr("(Single Viewer)", "(Einzelmonitor)", "(Pojedynczy Monitor)"),
                        fontSize = 11.sp,
                        color = Color.White,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(14.dp))

        Card(
            modifier = Modifier
                .fillMaxWidth()
                .tvFocusable(Color(0xFF8EB1D6), 12.dp) { showClusterSettings = true },
            colors = CardDefaults.cardColors(containerColor = Color(0xFF0F4267)),
            border = CardDefaults.outlinedCardBorder().copy(brush = androidx.compose.ui.graphics.SolidColor(Color(0xFF3B6BA5)))
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(tr("⚙️ Cluster Settings, PIN, Motion & Language", "⚙️ Cluster, PIN, Bewegung & Sprache", "⚙️ Ustawienia Klastra, PIN, Ruch & Internet Relay"), color = Color(0xFFF6FBFF), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    Text(tr("BLE auto-pairing • Encryption • Auto-start • EN / DE / PL", "BLE-Auto-Kopplung • Verschlüsselung • Auto-Start • EN / DE / PL", "Auto-parowanie Bluetooth w aucie • Szyfrowanie • Auto-start po restarcie"), color = Color(0xFF8EB1D6), fontSize = 10.sp)
                }
                Text("➡️", fontSize = 16.sp)
            }
        }
    }
}

// -------------------------------------------------------------
// 2. Ekran NADAJNIKA (Camera + Wi-Fi & BLE Beacon Advertiser)
// -------------------------------------------------------------
@Composable
fun TransmitterScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var isBackCamera by remember { mutableStateOf(true) }
    var isFlashOn by remember { mutableStateOf(false) }
    var connectedClients by remember { mutableIntStateOf(0) }
    var localIp by remember { mutableStateOf(tr("Searching...", "Suche...", "Wyszukiwanie...")) }
    var cameraInstance by remember { mutableStateOf<Camera?>(null) }
    var fpsCounter by remember { mutableIntStateOf(0) }

    var isStealthMode by remember { mutableStateOf(false) }
    var isMicMuted by remember { mutableStateOf(true) } // Domyślnie mikrofon wyciszony (zero szumów)
    var manualRotationDegrees by remember { mutableIntStateOf(0) }
    var wifiSsid by remember { mutableStateOf("Wczytywanie...") }
    var batteryPercent by remember { mutableIntStateOf(100) }
    var isBatteryCharging by remember { mutableStateOf(false) }

    var blePairingState by remember { mutableStateOf(BlePairingState()) }
    var chainStatus by remember { mutableStateOf(ChainNodeStatus()) }
    var meshNodes by remember { mutableStateOf<List<MeshNodeInfo>>(emptyList()) }
    var relayStatusText by remember { mutableStateOf("") }
    var showRadarDialog by remember { mutableStateOf(false) }
    var p2pRelayEnabled by remember { mutableStateOf(false) }

    val configuration = LocalConfiguration.current
    val isPortrait = configuration.orientation != Configuration.ORIENTATION_LANDSCAPE
    var controlsVisible by remember { mutableStateOf(true) }
    var controlsInteractionEpoch by remember { mutableIntStateOf(0) }
    var isPortraitAccordionOpen by remember { mutableStateOf(false) }
    var isCamSectionExpanded by remember { mutableStateOf(true) }
    var isNetSectionExpanded by remember { mutableStateOf(true) }

    fun touchUi() {
        controlsVisible = true
        controlsInteractionEpoch++
    }

    LaunchedEffect(isPortrait) {
        if (!isPortrait) {
            isPortraitAccordionOpen = false
        }
        touchUi()
    }

    LaunchedEffect(
        controlsInteractionEpoch,
        controlsVisible,
        isPortraitAccordionOpen,
        showRadarDialog,
        isStealthMode
    ) {
        if (controlsVisible && !isPortraitAccordionOpen && !showRadarDialog && !isStealthMode) {
            delay(3000L)
            controlsVisible = false
        }
    }

    BackHandler {
        when {
            showRadarDialog -> showRadarDialog = false
            isStealthMode -> isStealthMode = false
            isPortraitAccordionOpen -> {
                isPortraitAccordionOpen = false
                touchUi()
            }
            else -> onBack()
        }
    }

    LaunchedEffect(Unit) {
        localIp = getLocalIpAddress(context)
        wifiSsid = getWifiSsid(context)
        val (lvl, chg) = getBatteryInfo(context)
        batteryPercent = lvl
        isBatteryCharging = chg
    }

    LaunchedEffect(isStealthMode) {
        val activity = context as? Activity
        val lp = activity?.window?.attributes
        if (lp != null) {
            lp.screenBrightness = if (isStealthMode) 0.01f else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            activity.window.attributes = lp
        }
    }

    val cameraExecutor = remember { Executors.newSingleThreadExecutor() }
    val scope = rememberCoroutineScope()

    val clientsList = remember { Collections.synchronizedList(mutableListOf<Socket>()) }
    val audioClientsList = remember { Collections.synchronizedList(mutableListOf<Socket>()) }
    val controlClientsList = remember { Collections.synchronizedList(mutableListOf<Socket>()) }
    val latestJpeg = remember { AtomicReference<ByteArray?>(null) }
    val videoServerRef = remember { AtomicReference<ServerSocket?>(null) }
    val audioServerRef = remember { AtomicReference<ServerSocket?>(null) }
    val controlServerRef = remember { AtomicReference<ServerSocket?>(null) }
    val meshRelayRef = remember { AtomicReference<MeshRelayEngine?>(null) }
    val blePairerRef = remember { AtomicReference<NodeBleAutoPairer?>(null) }
    val relayClientRef = remember { AtomicReference<RelayBridgeClient?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            try { cameraExecutor.shutdown() } catch (_: Exception) {}
            try { videoServerRef.getAndSet(null)?.close() } catch (_: Exception) {}
            try { audioServerRef.getAndSet(null)?.close() } catch (_: Exception) {}
            try { controlServerRef.getAndSet(null)?.close() } catch (_: Exception) {}
            try { meshRelayRef.getAndSet(null)?.stop() } catch (_: Exception) {}
            try { blePairerRef.getAndSet(null)?.stop() } catch (_: Exception) {}
            try { relayClientRef.getAndSet(null)?.stop() } catch (_: Exception) {}
            try { ProcessCameraProvider.getInstance(context).get().unbindAll() } catch (_: Exception) {}
            synchronized(clientsList) {
                for (s in clientsList) { try { s.close() } catch (_: Exception) {} }
                clientsList.clear()
            }
            synchronized(audioClientsList) {
                for (s in audioClientsList) { try { s.close() } catch (_: Exception) {} }
                audioClientsList.clear()
            }
            synchronized(controlClientsList) {
                for (s in controlClientsList) { try { s.close() } catch (_: Exception) {} }
                controlClientsList.clear()
            }
            val activity = context as? Activity
            val lp = activity?.window?.attributes
            if (lp != null) {
                lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                activity.window.attributes = lp
            }
        }
    }

    DisposableEffect(Unit) {
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val wakeLock = powerManager?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AddCam:TransmitterWakeLock")?.apply {
            acquire(10 * 60 * 60 * 1000L)
        }

        val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val wifiLockType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            WifiManager.WIFI_MODE_FULL_LOW_LATENCY
        } else {
            @Suppress("DEPRECATION")
            WifiManager.WIFI_MODE_FULL_HIGH_PERF
        }
        val wifiLock = wifiManager?.createWifiLock(wifiLockType, "AddCam:TransmitterWifiLock")?.apply {
            acquire()
        }
        val multicastLock = wifiManager?.createMulticastLock("AddCam:MulticastLock")?.apply {
            setReferenceCounted(true)
            acquire()
        }

        onDispose {
            try { wakeLock?.release() } catch (_: Exception) {}
            try { wifiLock?.release() } catch (_: Exception) {}
            try { multicastLock?.release() } catch (_: Exception) {}
        }
    }

    // 1. Silnik Mesh Relay v2 (UDP Beacon v2 + Ping/RSSI + Przekazywanie 59204 dla łańcucha do 9 kamer)
    DisposableEffect(Unit) {
        val engine = MeshRelayEngine(
            context = context,
            scope = scope,
            isHub = false,
            localIpProvider = {
                localIp = getLocalIpAddress(context)
                wifiSsid = getWifiSsid(context)
                localIp
            },
            deviceNameProvider = { Build.MODEL },
            fpsProvider = { fpsCounter },
            batteryProvider = { getBatteryInfo(context) },
            latestJpegProvider = { latestJpeg.get() },
            rssiProvider = { getWifiRssiDbm(context) },
            onPeerTableUpdated = { nodes -> meshNodes = nodes },
            onChainStatusChanged = { st -> chainStatus = st }
        )
        meshRelayRef.set(engine)
        engine.start()

        val relayClient = RelayBridgeClient(
            scope = scope,
            relayUrlProvider = { AddCamPrefs.getRelayUrl(context) },
            roomProvider = { AddCamPrefs.getRelayRoom(context) },
            pinProvider = { AddCamPrefs.getClusterPin(context) },
            role = "cam",
            camKey = "${Build.MODEL}_${Build.DEVICE}".take(24),
            onStatusChanged = { _, info -> relayStatusText = info },
            onRemoteCommand = { cmd ->
                when (cmd.trim()) {
                    "CMD_SWITCH_CAMERA", "CMD_FLIP" -> isBackCamera = !isBackCamera
                    "CMD_CAMERA_FRONT" -> isBackCamera = false
                    "CMD_CAMERA_BACK" -> isBackCamera = true
                    "CMD_TOGGLE_TORCH" -> if (isBackCamera) isFlashOn = !isFlashOn
                    "CMD_TOGGLE_SCREEN" -> isStealthMode = !isStealthMode
                    "CMD_TOGGLE_MIC" -> isMicMuted = !isMicMuted
                    "CMD_ROTATE" -> manualRotationDegrees = (manualRotationDegrees + 90) % 360
                }
            }
        )
        relayClientRef.set(relayClient)
        relayClient.start()

        onDispose {
            engine.stop()
            relayClient.stop()
        }
    }

    // 2. Auto-Parowanie Bluetooth GATT (Car Zero-Click) + lekki Advertiser dla Receivera
    DisposableEffect(Unit) {
        val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val btAdapter = btManager?.adapter
        val advertiser: BluetoothLeAdvertiser? = btAdapter?.bluetoothLeAdvertiser

        val settings = AdvertiseSettings.Builder()
            .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
            .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_HIGH)
            .setConnectable(false)
            .build()

        val data = AdvertiseData.Builder()
            .addServiceUuid(ParcelUuid(ADDCAM_SERVICE_UUID))
            .setIncludeDeviceName(false)
            .build()

        val callback = object : AdvertiseCallback() {}

        try {
            if (advertiser != null && btAdapter.isEnabled) {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                    ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_ADVERTISE) == PackageManager.PERMISSION_GRANTED) {
                    advertiser.startAdvertising(settings, data, callback)
                }
            }
        } catch (_: Exception) {}

        val autoPairer = NodeBleAutoPairer(
            context = context,
            localIpProvider = { getLocalIpAddress(context) },
            onStateChanged = { st -> blePairingState = st },
            onPairedConfig = { hubIp, _, ssid, pass, _, _ ->
                meshRelayRef.get()?.setKnownHubIp(hubIp)
                if (ssid.isNotBlank() && ssid != wifiSsid) {
                    // Na Androidzie 10+ sugestia Wi-Fi jest już zapisana; użytkownik ma też 1-klik na ekranie
                }
            }
        )
        blePairerRef.set(autoPairer)
        if (AddCamPrefs.isAutoPairBleEnabled(context)) {
            autoPairer.start()
        }

        onDispose {
            autoPairer.stop()
            try {
                advertiser?.stopAdvertising(callback)
            } catch (_: Exception) {}
        }
    }

    // 3. Serwery TCP Wideo (59200), Audio (59201) oraz Kanał Kontrolny (59203)
    LaunchedEffect(Unit) {
        // Video TCP Server
        scope.launch(Dispatchers.IO) {
            var server: ServerSocket? = null
            try {
                server = ServerSocket().apply {
                    reuseAddress = true
                    bind(InetSocketAddress(59200))
                }
                videoServerRef.set(server)
                while (isActive) {
                    val socket = server.accept()
                    socket.tcpNoDelay = true
                    synchronized(clientsList) {
                        clientsList.add(socket)
                    }
                    withContext(Dispatchers.Main) {
                        connectedClients = clientsList.size
                    }
                }
            } catch (_: Exception) {
            } finally {
                try { server?.close() } catch (_: Exception) {}
                videoServerRef.compareAndSet(server, null)
            }
        }

        // Dedicated Video Sender Coroutine (TCP + opcjonalnie Internet Relay)
        scope.launch(Dispatchers.IO) {
            var lastRelaySentMs = 0L
            while (isActive) {
                val jpegBytes = latestJpeg.get()
                if (jpegBytes != null) {
                    val hasClients = synchronized(clientsList) { clientsList.isNotEmpty() }
                    if (hasClients) {
                        val wireBytes = ClusterCrypto.maybeEncryptFrame(
                            jpegBytes,
                            AddCamPrefs.getClusterPin(context),
                            AddCamPrefs.isEncryptFramesEnabled(context)
                        )
                        val header = ByteBuffer.allocate(4).putInt(wireBytes.size).array()
                        val deadSockets = mutableListOf<Socket>()
                        synchronized(clientsList) {
                            for (s in clientsList) {
                                try {
                                    val stream = s.getOutputStream()
                                    stream.write(header)
                                    stream.write(wireBytes)
                                    stream.flush()
                                } catch (_: Exception) {
                                    deadSockets.add(s)
                                }
                            }
                            if (deadSockets.isNotEmpty()) {
                                clientsList.removeAll(deadSockets)
                            }
                        }
                        if (deadSockets.isNotEmpty()) {
                            withContext(Dispatchers.Main) {
                                connectedClients = clientsList.size
                            }
                        }
                    }

                    // Wysyłka do Opcji C Internet Relay (jeśli skonfigurowano URL)
                    val now = System.currentTimeMillis()
                    if (AddCamPrefs.getRelayUrl(context).isNotBlank() && now - lastRelaySentMs >= 100) {
                        lastRelaySentMs = now
                        relayClientRef.get()?.sendFrame(jpegBytes)
                    }
                }
                delay(15) // ~60 FPS max
            }
        }

        // Audio TCP Server
        scope.launch(Dispatchers.IO) {
            var audioServer: ServerSocket? = null
            try {
                audioServer = ServerSocket().apply {
                    reuseAddress = true
                    bind(InetSocketAddress(59201))
                }
                audioServerRef.set(audioServer)
                while (isActive) {
                    val audioSock = audioServer.accept()
                    audioSock.tcpNoDelay = true
                    synchronized(audioClientsList) {
                        audioClientsList.add(audioSock)
                    }
                }
            } catch (_: Exception) {
            } finally {
                try { audioServer?.close() } catch (_: Exception) {}
                audioServerRef.compareAndSet(audioServer, null)
            }
        }

        // Audio Recording & Streaming Coroutine
        scope.launch(Dispatchers.IO) {
            val sampleRate = 44100
            val minBuf = AudioRecord.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )

            var recorder: AudioRecord? = null
            try {
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                    recorder = AudioRecord(
                        MediaRecorder.AudioSource.MIC,
                        sampleRate,
                        AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT,
                        minBuf.coerceAtLeast(4096)
                    )
                    recorder.startRecording()
                }

                val audioBuffer = ByteArray(2048)
                while (isActive) {
                    if (isMicMuted) {
                        delay(120)
                        continue
                    }

                    if (recorder == null || recorder.state != AudioRecord.STATE_INITIALIZED || recorder.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                        delay(200)
                        continue
                    }

                    val hasAudioClients = synchronized(audioClientsList) { audioClientsList.isNotEmpty() }
                    if (!hasAudioClients) {
                        delay(50)
                        continue
                    }

                    val read = recorder.read(audioBuffer, 0, audioBuffer.size)
                    if (read > 0) {
                        val deadList = mutableListOf<Socket>()
                        synchronized(audioClientsList) {
                            for (s in audioClientsList) {
                                try {
                                    val stream = s.getOutputStream()
                                    stream.write(audioBuffer, 0, read)
                                    stream.flush()
                                } catch (_: Exception) {
                                    deadList.add(s)
                                }
                            }
                            if (deadList.isNotEmpty()) {
                                audioClientsList.removeAll(deadList)
                            }
                        }
                    } else {
                        delay(10)
                    }
                }
            } catch (_: Exception) {
            } finally {
                try {
                    recorder?.stop()
                    recorder?.release()
                } catch (_: Exception) {}
            }
        }

        // Control & Telemetry TCP Server (Port 59203)
        scope.launch(Dispatchers.IO) {
            var controlServer: ServerSocket? = null
            try {
                controlServer = ServerSocket().apply {
                    reuseAddress = true
                    bind(InetSocketAddress(59203))
                }
                controlServerRef.set(controlServer)
                while (isActive) {
                    val socket = controlServer.accept()
                    socket.tcpNoDelay = true
                    synchronized(controlClientsList) {
                        controlClientsList.add(socket)
                    }

                    // Command reader loop (z opcjonalną autoryzacją PIN/HMAC)
                    scope.launch(Dispatchers.IO) {
                        var isSocketAuthorized = !AddCamPrefs.isPinRequired(context)
                        try {
                            val reader = BufferedReader(InputStreamReader(socket.getInputStream()))
                            while (isActive) {
                                val rawLine = reader.readLine() ?: break
                                val line = rawLine.trim()
                                if (line.startsWith("AUTH:")) {
                                    val token = line.substringAfter("AUTH:")
                                    if (ClusterCrypto.verifyAuthToken(AddCamPrefs.getClusterPin(context), token)) {
                                        isSocketAuthorized = true
                                    }
                                    continue
                                }
                                if (!isSocketAuthorized) continue
                                withContext(Dispatchers.Main) {
                                    when (line) {
                                        "CMD_SWITCH_CAMERA", "CMD_FLIP" -> isBackCamera = !isBackCamera
                                        "CMD_CAMERA_FRONT" -> isBackCamera = false
                                        "CMD_CAMERA_BACK" -> isBackCamera = true
                                        "CMD_TOGGLE_TORCH" -> if (isBackCamera) isFlashOn = !isFlashOn
                                        "CMD_TOGGLE_SCREEN" -> isStealthMode = !isStealthMode
                                        "CMD_TOGGLE_MIC" -> isMicMuted = !isMicMuted
                                        "CMD_ROTATE" -> manualRotationDegrees = (manualRotationDegrees + 90) % 360
                                    }
                                }
                            }
                        } catch (_: Exception) {
                        } finally {
                            synchronized(controlClientsList) { controlClientsList.remove(socket) }
                            try { socket.close() } catch (_: Exception) {}
                        }
                    }
                }
            } catch (_: Exception) {
            } finally {
                try { controlServer?.close() } catch (_: Exception) {}
                controlServerRef.compareAndSet(controlServer, null)
            }
        }

        // Periodic Telemetry Broadcaster over port 59203
        scope.launch(Dispatchers.IO) {
            while (isActive) {
                val (lvl, chg) = getBatteryInfo(context)
                batteryPercent = lvl
                isBatteryCharging = chg
                val statusJson = "{\"battery\":$lvl,\"charging\":$chg,\"screen_off\":$isStealthMode,\"camera\":\"${if (isBackCamera) "back" else "front"}\",\"torch\":$isFlashOn,\"device\":\"${Build.MODEL}\",\"fps\":$fpsCounter,\"ssid\":\"$wifiSsid\",\"ip\":\"$localIp\"}\n"
                val dead = mutableListOf<Socket>()
                synchronized(controlClientsList) {
                    for (s in controlClientsList) {
                        try {
                            s.getOutputStream().write(statusJson.toByteArray(StandardCharsets.UTF_8))
                            s.getOutputStream().flush()
                        } catch (_: Exception) {
                            dead.add(s)
                        }
                    }
                    controlClientsList.removeAll(dead)
                }
                delay(1000)
            }
        }
    }

    // 4. CameraX ImageAnalysis + Live Preview
    val previewView = remember {
        PreviewView(context).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }

    val imageAnalysisRef = remember { java.util.concurrent.atomic.AtomicReference<ImageAnalysis?>(null) }
    val previewRef = remember { java.util.concurrent.atomic.AtomicReference<Preview?>(null) }

    var isSensorUpsideDown by remember { mutableStateOf(false) }
    var isManualUpsideDown by remember { mutableStateOf(false) }
    val isUpsideDown = isSensorUpsideDown xor isManualUpsideDown

    val orientationEventListener = remember {
        object : OrientationEventListener(context) {
            override fun onOrientationChanged(orientation: Int) {
                if (orientation == ORIENTATION_UNKNOWN) return
                val upside = orientation in 135..224
                if (isSensorUpsideDown != upside) {
                    isSensorUpsideDown = upside
                }
                val targetRot = when (orientation) {
                    in 45..134 -> Surface.ROTATION_270
                    in 135..224 -> Surface.ROTATION_180
                    in 225..314 -> Surface.ROTATION_90
                    else -> Surface.ROTATION_0
                }
                try {
                    imageAnalysisRef.get()?.targetRotation = targetRot
                    previewRef.get()?.targetRotation = targetRot
                } catch (_: Exception) {}
            }
        }
    }

    DisposableEffect(Unit) {
        if (orientationEventListener.canDetectOrientation()) {
            orientationEventListener.enable()
        }
        onDispose {
            orientationEventListener.disable()
        }
    }

    var focusTapOffset by remember { mutableStateOf<Offset?>(null) }
    var isFocusing by remember { mutableStateOf(false) }

    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    LaunchedEffect(isBackCamera) {
        if (!context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)) {
            Toast.makeText(context, tr("This device has no camera.", "Dieses Gerät hat keine Kamera.", "To urządzenie nie posiada aparatu."), Toast.LENGTH_LONG).show()
            return@LaunchedEffect
        }
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(context, tr("Missing camera permission!", "Kameraberechtigung fehlt!", "Brak uprawnienia do aparatu!"), Toast.LENGTH_LONG).show()
            return@LaunchedEffect
        }
        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        cameraProviderFuture.addListener({
            val cameraProvider = cameraProviderFuture.get()
            val cameraSelector = if (isBackCamera) CameraSelector.DEFAULT_BACK_CAMERA else CameraSelector.DEFAULT_FRONT_CAMERA

            val preview = Preview.Builder().build().also {
                it.setSurfaceProvider(previewView.surfaceProvider)
            }
            previewRef.set(preview)

            val imageAnalysis = ImageAnalysis.Builder()
                .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
            imageAnalysisRef.set(imageAnalysis)

            var lastFrameTime = System.currentTimeMillis()
            var framesInSec = 0

            imageAnalysis.setAnalyzer(cameraExecutor) { imageProxy ->
                try {
                    val totalRotation = (imageProxy.imageInfo.rotationDegrees + manualRotationDegrees) % 360
                    val rawBitmap = imageProxy.toBitmap()
                    val matrix = Matrix()
                    if (totalRotation != 0) {
                        matrix.postRotate(totalRotation.toFloat())
                    }
                    if (!isBackCamera) {
                        matrix.postScale(-1f, 1f)
                    }
                    val finalBitmap = Bitmap.createBitmap(rawBitmap, 0, 0, rawBitmap.width, rawBitmap.height, matrix, true)
                    if (finalBitmap !== rawBitmap) {
                        rawBitmap.recycle()
                    }

                    val out = ByteArrayOutputStream(48 * 1024)
                    finalBitmap.compress(Bitmap.CompressFormat.JPEG, 65, out)
                    finalBitmap.recycle()
                    latestJpeg.set(out.toByteArray())

                    framesInSec++
                    val now = System.currentTimeMillis()
                    if (now - lastFrameTime >= 1000) {
                        fpsCounter = framesInSec
                        framesInSec = 0
                        lastFrameTime = now
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                } finally {
                    imageProxy.close()
                }
            }

            try {
                cameraProvider.unbindAll()
                cameraInstance = cameraProvider.bindToLifecycle(lifecycleOwner, cameraSelector, preview, imageAnalysis)
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }, ContextCompat.getMainExecutor(context))
    }

    LaunchedEffect(isFlashOn) {
        try {
            cameraInstance?.cameraControl?.enableTorch(isFlashOn && isBackCamera)
        } catch (_: Exception) {}
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        // 1. Live Camera Preview with Double-Tap to Stealth Mode
        AndroidView(
            factory = { previewView },
            modifier = Modifier
                .fillMaxSize()
                .rotate(manualRotationDegrees.toFloat())
                .pointerInput(Unit) {
                    detectTapGestures(
                        onDoubleTap = {
                            isStealthMode = !isStealthMode
                            if (!isStealthMode) touchUi()
                        },
                        onTap = { offset ->
                            if (isStealthMode) {
                                isStealthMode = false
                                touchUi()
                            } else {
                                touchUi()
                                focusTapOffset = offset
                                isFocusing = true
                                try {
                                    val factory = previewView.meteringPointFactory
                                    val point = factory.createPoint(offset.x, offset.y)
                                    val action = FocusMeteringAction.Builder(point, FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE)
                                        .setAutoCancelDuration(3, java.util.concurrent.TimeUnit.SECONDS)
                                        .build()
                                    cameraInstance?.cameraControl?.startFocusAndMetering(action)
                                } catch (_: Exception) {}
                                scope.launch {
                                    delay(2500)
                                    isFocusing = false
                                }
                            }
                        }
                    )
                }
        )

        // 2. Kontrolki i nakładki UI (z automatycznym obrotem 180° w trybie podsufitki)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .graphicsLayer {
                    if (isUpsideDown) {
                        rotationZ = 180f
                    }
                }
        ) {
            // High-Tech Focus Crosshair / Viewfinder Overlay (Celownik - zawsze widoczny)
            if (!isStealthMode) {
                FocusViewfinderOverlay(
                    focusTapOffset = if (isFocusing) focusTapOffset else null
                )
            }

            // 3. Top Floating Control Bar (auto-ukrywanie po 3 sekundach bezczynności)
            AnimatedVisibility(
                visible = controlsVisible,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.TopCenter)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = {
                            touchUi()
                            onBack()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xCC1E293B)),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(tr("⬅ Back", "⬅ Zurück", "⬅ Wróć"), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    }

                    // Connection, Mesh Hop & Battery indicator badge (kliknięcie otwiera Radar Łańcucha!)
                    Surface(
                        modifier = Modifier.clickable {
                            touchUi()
                            showRadarDialog = true
                        },
                        color = Color(0xCC0F172A),
                        shape = RoundedCornerShape(20.dp),
                        border = androidx.compose.foundation.BorderStroke(
                            1.dp,
                            when {
                                connectedClients > 0 || chainStatus.hopLevel > 0 -> Color(0xFF2CF59B)
                                blePairingState.paired -> Color(0xFF47ADD5)
                                else -> Color(0xFFFFCC00)
                            }
                        )
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(9.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (connectedClients > 0 || chainStatus.hopLevel > 0) Color(0xFF2CF59B)
                                        else Color(0xFFFFCC00)
                                    )
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            val hopText = when {
                                chainStatus.hopLevel == 1 -> "HUB • Skok 1"
                                chainStatus.hopLevel > 1 -> "Mesh • Skok ${chainStatus.hopLevel}"
                                connectedClients > 0 -> tr("Connected ($connectedClients)", "Verbunden ($connectedClients)", "Połączono ($connectedClients)")
                                else -> "Szukam..."
                            }
                            Text(
                                text = "$hopText (${chainStatus.wifiRssiDbm} dBm)",
                                color = Color.White,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "🔋$batteryPercent%${if (isBatteryCharging) "⚡" else ""}",
                                color = Color(0xFF47ADD5),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    if (isUpsideDown && !isPortrait) {
                        Surface(
                            modifier = Modifier.clickable {
                                touchUi()
                                isManualUpsideDown = !isManualUpsideDown
                            },
                            color = Color(0xCC064E3B),
                            shape = RoundedCornerShape(16.dp),
                            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF2CF59B))
                        ) {
                            Text(
                                text = "🚗 180° Podsufitka",
                                color = Color(0xFF2CF59B),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }

                    if (isPortrait) {
                        Button(
                            onClick = {
                                touchUi()
                                isPortraitAccordionOpen = !isPortraitAccordionOpen
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (isPortraitAccordionOpen) Color(0xFF47ADD5) else Color(0xCC1E293B)
                            ),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text(
                                text = if (isPortraitAccordionOpen) tr("✕ Close", "✕ Schließen", "✕ Zamknij") else "☰ Menu",
                                color = if (isPortraitAccordionOpen) Color.Black else Color.White,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp
                            )
                        }
                    } else {
                        // Układ Poziomy: ikonki z wyraźnym odstępem (12.dp)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            IconButton(
                                onClick = {
                                    touchUi()
                                    isStealthMode = !isStealthMode
                                },
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xCC1E293B))
                            ) {
                                Text(text = "🌙", fontSize = 15.sp)
                            }

                            IconButton(
                                onClick = {
                                    touchUi()
                                    isMicMuted = !isMicMuted
                                    Toast.makeText(context, if (isMicMuted) tr("🔇 Mic muted", "🔇 Mikrofon stumm", "🔇 Mikrofon wyciszony (zero szumu)") else tr("🎙️ Mic active", "🎙️ Mikrofon aktiv", "🎙️ Mikrofon włączony"), Toast.LENGTH_SHORT).show()
                                },
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(if (!isMicMuted) Color(0xFF2CF59B) else Color(0xCC1E293B))
                            ) {
                                Text(text = if (!isMicMuted) "🎙️" else "🔇", fontSize = 15.sp)
                            }

                            IconButton(
                                onClick = {
                                    touchUi()
                                    isBackCamera = !isBackCamera
                                },
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xCC1E293B))
                            ) {
                                Text(text = "🔄", fontSize = 15.sp)
                            }

                            IconButton(
                                onClick = {
                                    touchUi()
                                    isManualUpsideDown = !isManualUpsideDown
                                    Toast.makeText(context, if (isManualUpsideDown) tr("🚗 Ceiling Flip (180°) forced", "🚗 Überkopf-Modus (180°) aktiv", "🚗 Wymuszony tryb Podsufitka (180°)") else tr("Standard orientation", "Standardausrichtung", "Standardowa orientacja"), Toast.LENGTH_SHORT).show()
                                },
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(if (isUpsideDown) Color(0xFF0D649E) else Color(0xCC1E293B))
                            ) {
                                Text(text = if (isUpsideDown) "🚗" else "📐", fontSize = 15.sp)
                            }

                            if (isBackCamera) {
                                IconButton(
                                    onClick = {
                                        touchUi()
                                        isFlashOn = !isFlashOn
                                    },
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(CircleShape)
                                        .background(if (isFlashOn) Color(0xFFFFCC00) else Color(0xCC1E293B))
                                ) {
                                    Text(text = "💡", fontSize = 15.sp)
                                }
                            }
                        }
                    }
                }
            }

            // Network, BLE Auto-Pair & Mesh Chain chip (Landscape, auto-ukrywanie po 3s)
            AnimatedVisibility(
                visible = controlsVisible && !isPortrait,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 56.dp)
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Surface(
                        color = Color(0xCC0F172A),
                        shape = RoundedCornerShape(16.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, Color(0x4400FF66))
                    ) {
                        Row(
                            modifier = Modifier
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "🌐 $wifiSsid ($localIp)",
                                color = Color(0xFFF6FBFF),
                                fontSize = 10.sp
                            )
                            Button(
                                onClick = {
                                    touchUi()
                                    showRadarDialog = true
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF132A40)),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text(tr("🕸️ Map (${meshNodes.size})", "🕸️ Karte (${meshNodes.size})", "🕸️ Mapa (${meshNodes.size})"), fontSize = 10.sp, color = Color(0xFF47ADD5), fontWeight = FontWeight.Bold)
                            }
                            Button(
                                onClick = {
                                    touchUi()
                                    if (!p2pRelayEnabled) {
                                        meshRelayRef.get()?.startP2pRelayGroup { ok, msg ->
                                            p2pRelayEnabled = ok
                                            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                        }
                                    } else {
                                        meshRelayRef.get()?.stopP2pRelayGroup()
                                        p2pRelayEnabled = false
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (p2pRelayEnabled) Color(0xFF0D649E) else Color(0xFF0D649E)
                                ),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text(
                                    text = if (p2pRelayEnabled) tr("🔗 Relay ON", "🔗 Relay EIN", "🔗 Przekaźnik WŁ") else tr("🔗 P2P Relay", "🔗 P2P-Relay", "🔗 Przekaźnik P2P"),
                                    fontSize = 10.sp,
                                    color = if (p2pRelayEnabled) Color(0xFF2CF59B) else Color.White,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            if (blePairingState.ssid.isNotBlank() && wifiSsid != blePairingState.ssid) {
                                Button(
                                    onClick = {
                                        touchUi()
                                        blePairerRef.get()?.requestJoinHotspot(blePairingState.ssid, blePairingState.passphrase) { ok ->
                                            Toast.makeText(
                                                context,
                                                if (ok) tr("✅ Connected to HUB Hotspot!", "✅ Mit HUB-Hotspot verbunden!", "✅ Połączono z Hotspotem HUBA!") else tr("Select Wi-Fi: ${blePairingState.ssid}", "WLAN wählen: ${blePairingState.ssid}", "Wybierz Wi-Fi: ${blePairingState.ssid}"),
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFFCC00)),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Text(tr("📶 Connect to ${blePairingState.ssid}", "📶 Verbinden mit ${blePairingState.ssid}", "📶 Połącz z ${blePairingState.ssid}"), fontSize = 10.sp, color = Color.Black, fontWeight = FontWeight.Bold)
                                }
                            }
                            Button(
                                onClick = {
                                    touchUi()
                                    try {
                                        context.startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS).apply {
                                            flags = Intent.FLAG_ACTIVITY_NEW_TASK
                                        })
                                    } catch (_: Exception) {}
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0D649E)),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text("⚙️ Wi-Fi", fontSize = 10.sp, color = Color(0xFF2CF59B), fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    // Ostrzeżenie na parkingu gdy zasięg słabnie lub trasa przerwana
                    chainStatus.warningMessage?.let { warn ->
                        Spacer(modifier = Modifier.height(4.dp))
                        Surface(
                            color = Color(0xDD7F1D1D),
                            shape = RoundedCornerShape(10.dp),
                            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFFF6B81))
                        ) {
                            Text(
                                text = warn,
                                color = Color.White,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }

            // Układ Pionowy: Pełnoekranowe półprzezroczyste Akordeon Menu (duże przyciski jeden pod drugim)
            AnimatedVisibility(
                visible = controlsVisible && isPortrait && isPortraitAccordionOpen,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically(),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .padding(top = 60.dp, start = 12.dp, end = 12.dp, bottom = 12.dp)
            ) {
                Surface(
                    color = Color(0xCC0B1220),
                    shape = RoundedCornerShape(18.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, Color(0x6600E5FF))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        // Sekcja 1 Akordeonu: Sterowanie Kamerą
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    touchUi()
                                    isCamSectionExpanded = !isCamSectionExpanded
                                },
                            color = Color(0xCC162238),
                            shape = RoundedCornerShape(12.dp),
                            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0x4400E5FF))
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = tr("📷 Camera controls", "📷 Kamerasteuerung", "📷 Sterowanie kamerą"),
                                    color = Color(0xFF47ADD5),
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.sp
                                )
                                Text(
                                    text = if (isCamSectionExpanded) "▾" else "▸",
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 16.sp
                                )
                            }
                        }

                        AnimatedVisibility(visible = isCamSectionExpanded) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = {
                                        touchUi()
                                        isBackCamera = !isBackCamera
                                    },
                                    modifier = Modifier.fillMaxWidth().height(50.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xE60D649E)),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Text(
                                        text = tr(
                                            "🔄 Switch camera (${if (isBackCamera) "Back ➔ Front" else "Front ➔ Back"})",
                                            "🔄 Kamera wechseln (${if (isBackCamera) "Rück ➔ Front" else "Front ➔ Rück"})",
                                            "🔄 Przełącz kamerę (${if (isBackCamera) "Tył ➔ Przód" else "Przód ➔ Tył"})"
                                        ),
                                        color = Color.White,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }

                                Button(
                                    onClick = {
                                        touchUi()
                                        isMicMuted = !isMicMuted
                                        Toast.makeText(context, if (isMicMuted) tr("🔇 Mic muted", "🔇 Mikrofon stumm", "🔇 Mikrofon wyciszony (zero szumu)") else tr("🎙️ Mic active", "🎙️ Mikrofon aktiv", "🎙️ Mikrofon włączony"), Toast.LENGTH_SHORT).show()
                                    },
                                    modifier = Modifier.fillMaxWidth().height(50.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (!isMicMuted) Color(0xE6064E3B) else Color(0xE61E293B)
                                    ),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Text(
                                        text = if (!isMicMuted) tr("🎙️ Mic ON", "🎙️ Mikrofon EIN", "🎙️ Mikrofon WŁĄCZONY") else tr("🔇 Mic MUTED", "🔇 Mikrofon STUMM", "🔇 Mikrofon WYCISZONY"),
                                        color = if (!isMicMuted) Color(0xFF2CF59B) else Color.White,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }

                                Button(
                                    onClick = {
                                        isPortraitAccordionOpen = false
                                        isStealthMode = true
                                    },
                                    modifier = Modifier.fillMaxWidth().height(50.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xE61E293B)),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Text(
                                        text = "🌙 Wygaszenie ekranu (Stealth)",
                                        color = Color.White,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }

                                Button(
                                    onClick = {
                                        touchUi()
                                        isManualUpsideDown = !isManualUpsideDown
                                        Toast.makeText(context, if (isManualUpsideDown) tr("🚗 Ceiling Flip (180°) forced", "🚗 Überkopf-Modus (180°) aktiv", "🚗 Wymuszony tryb Podsufitka (180°)") else tr("Standard orientation", "Standardausrichtung", "Standardowa orientacja"), Toast.LENGTH_SHORT).show()
                                    },
                                    modifier = Modifier.fillMaxWidth().height(50.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (isUpsideDown) Color(0xE6064E3B) else Color(0xE61E293B)
                                    ),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Text(
                                        text = if (isUpsideDown) tr("🚗 Ceiling Flip 180° (ON)", "🚗 Überkopf 180° (EIN)", "🚗 Podsufitka 180° (WŁĄCZONA)") else tr("📐 Rotate 180° / Ceiling", "📐 180° drehen / Überkopf", "📐 Obrót 180° / Podsufitka"),
                                        color = if (isUpsideDown) Color(0xFF2CF59B) else Color.White,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }

                                if (isBackCamera) {
                                    Button(
                                        onClick = {
                                            touchUi()
                                            isFlashOn = !isFlashOn
                                        },
                                        modifier = Modifier.fillMaxWidth().height(50.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = if (isFlashOn) Color(0xE6FFB800) else Color(0xE61E293B)
                                        ),
                                        shape = RoundedCornerShape(12.dp)
                                    ) {
                                        Text(
                                            text = if (isFlashOn) tr("💡 Torch ON", "💡 Taschenlampe EIN", "💡 Latarka WŁĄCZONA") else tr("💡 Torch OFF", "💡 Taschenlampe AUS", "💡 Latarka WYŁĄCZONA"),
                                            color = if (isFlashOn) Color.Black else Color.White,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                        }

                        // Sekcja 2 Akordeonu: Sieć, Mesh i Wi-Fi
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    touchUi()
                                    isNetSectionExpanded = !isNetSectionExpanded
                                },
                            color = Color(0xCC162238),
                            shape = RoundedCornerShape(12.dp),
                            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0x4400FF66))
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = tr("🌐 Network, Mesh & Wi-Fi ($wifiSsid)", "🌐 Netzwerk, Mesh & WLAN ($wifiSsid)", "🌐 Sieć, Mesh i Wi-Fi ($wifiSsid)"),
                                    color = Color(0xFF2CF59B),
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.sp
                                )
                                Text(
                                    text = if (isNetSectionExpanded) "▾" else "▸",
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 16.sp
                                )
                            }
                        }

                        AnimatedVisibility(visible = isNetSectionExpanded) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "📡 IP: $localIp • $fpsCounter FPS • Ping: ${if (chainStatus.hubPingMs >= 0) "${chainStatus.hubPingMs}ms" else "--"}",
                                    color = Color(0xFFD6E9FA),
                                    fontSize = 12.sp,
                                    modifier = Modifier.padding(horizontal = 4.dp)
                                )

                                Button(
                                    onClick = {
                                        touchUi()
                                        isPortraitAccordionOpen = false
                                        showRadarDialog = true
                                    },
                                    modifier = Modifier.fillMaxWidth().height(50.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xE6132A40)),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Text(
                                        text = "🕸️ Mapa Mesh & Radar (${meshNodes.size})",
                                        color = Color(0xFF47ADD5),
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }

                                Button(
                                    onClick = {
                                        touchUi()
                                        if (!p2pRelayEnabled) {
                                            meshRelayRef.get()?.startP2pRelayGroup { ok, msg ->
                                                p2pRelayEnabled = ok
                                                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                            }
                                        } else {
                                            meshRelayRef.get()?.stopP2pRelayGroup()
                                            p2pRelayEnabled = false
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth().height(50.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (p2pRelayEnabled) Color(0xE6064E3B) else Color(0xE61E293B)
                                    ),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Text(
                                        text = if (p2pRelayEnabled) tr("🔗 P2P Relay ON", "🔗 P2P-Relay EIN", "🔗 Przekaźnik P2P WŁĄCZONY") else tr("🔗 P2P Relay OFF", "🔗 P2P-Relay AUS", "🔗 Przekaźnik P2P WYŁĄCZONY"),
                                        color = if (p2pRelayEnabled) Color(0xFF2CF59B) else Color.White,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }

                                if (blePairingState.ssid.isNotBlank() && wifiSsid != blePairingState.ssid) {
                                    Button(
                                        onClick = {
                                            touchUi()
                                            blePairerRef.get()?.requestJoinHotspot(blePairingState.ssid, blePairingState.passphrase) { ok ->
                                                Toast.makeText(
                                                    context,
                                                    if (ok) tr("✅ Connected to HUB Hotspot!", "✅ Mit HUB-Hotspot verbunden!", "✅ Połączono z Hotspotem HUBA!") else tr("Select Wi-Fi: ${blePairingState.ssid}", "WLAN wählen: ${blePairingState.ssid}", "Wybierz Wi-Fi: ${blePairingState.ssid}"),
                                                    Toast.LENGTH_SHORT
                                                ).show()
                                            }
                                        },
                                        modifier = Modifier.fillMaxWidth().height(50.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xE6FFB800)),
                                        shape = RoundedCornerShape(12.dp)
                                    ) {
                                        Text(
                                            text = tr("📶 Connect to ${blePairingState.ssid}", "📶 Verbinden mit ${blePairingState.ssid}", "📶 Połącz z ${blePairingState.ssid}"),
                                            color = Color.Black,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }

                                Button(
                                    onClick = {
                                        touchUi()
                                        try {
                                            context.startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS).apply {
                                                flags = Intent.FLAG_ACTIVITY_NEW_TASK
                                            })
                                        } catch (_: Exception) {}
                                    },
                                    modifier = Modifier.fillMaxWidth().height(50.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xE61E293B)),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Text(
                                        text = "⚙️ Ustawienia Wi-Fi telefonu",
                                        color = Color(0xFF2CF59B),
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }

                        chainStatus.warningMessage?.let { warn ->
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                color = Color(0xDD7F1D1D),
                                shape = RoundedCornerShape(10.dp),
                                border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFFF6B81))
                            ) {
                                Text(
                                    text = warn,
                                    color = Color.White,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                        }

                        Button(
                            onClick = {
                                isPortraitAccordionOpen = false
                                touchUi()
                            },
                            modifier = Modifier.fillMaxWidth().height(48.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xE60F172A)),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text(
                                text = tr("✕ Close menu (live view)", "✕ Menü schließen (Livebild)", "✕ Zamknij menu (podgląd na żywo)"),
                                color = Color(0xFF47ADD5),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            // 4. Bottom Info Pill (Wideo + BLE + Ping + FPS, znika po 3s z resztą kontrolek)
            AnimatedVisibility(
                visible = controlsVisible && !(isPortrait && isPortraitAccordionOpen),
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 12.dp)
            ) {
                Surface(
                    modifier = Modifier.clickable {
                        touchUi()
                        showRadarDialog = true
                    },
                    color = Color(0xCC0F172A),
                    shape = RoundedCornerShape(24.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, Color(0x4400E5FF))
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        val pingStr = if (chainStatus.hubPingMs >= 0) "${chainStatus.hubPingMs}ms" else "--"
                        Text(
                            text = "📡 $localIp • $fpsCounter FPS • Ping $pingStr • ${blePairingState.statusText}",
                            color = Color(0xFF47ADD5),
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.sp,
                            textAlign = TextAlign.Center
                        )
                        Text(
                            text = tr("🎯 Tap: menu (3s) + focus • Double-tap: dim screen", "🎯 Tippen: Menü (3s) + Fokus • 2x tippen: abdunkeln", "🎯 Dotknij: menu (3s) + ostrość • Stuknij 2x: wygaszenie"),
                            color = Color(0xFFD6E9FA),
                            fontSize = 10.sp
                        )
                    }
                }
            }
        }

        if (showRadarDialog) {
            MeshRadarDialog(
                title = tr("Camera & Mesh Chain Radar", "Kamera- & Mesh-Radar", "Radar Kamery & Łańcucha Mesh"),
                localIp = localIp,
                clusterPin = AddCamPrefs.getClusterPin(context),
                blePeers = emptyList(),
                meshNodes = meshNodes,
                chainStatus = chainStatus,
                relayStatus = relayStatusText,
                onDismiss = { showRadarDialog = false }
            )
        }

        // 5. Stealth Mode Full-Screen Black Overlay
        if (isStealthMode) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black)
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onTap = { isStealthMode = false },
                            onDoubleTap = { isStealthMode = false }
                        )
                    },
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "🌙 Ekran wygaszony (Kamera nadal nadaje)",
                        color = Color(0x55FFFFFF),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = tr("Tap screen to wake preview", "Bildschirm tippen zum Aufwecken", "Dotknij ekranu, aby wybudzić podgląd"),
                        color = Color(0x33FFFFFF),
                        fontSize = 11.sp
                    )
                }
            }
        }
    }
}

// -------------------------------------------------------------
// Celownik (Focus Viewfinder Overlay) z krzyżakiem i ramkami
// -------------------------------------------------------------
@Composable
fun FocusViewfinderOverlay(focusTapOffset: Offset?) {
    Box(modifier = Modifier.fillMaxSize()) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val crossColor = Color(0xCC00FF66)
            val strokeW = 2.dp.toPx()
            val armLen = 14.dp.toPx()
            val gap = 6.dp.toPx()

            // Środkowy krzyżak z przerwą w środku
            drawLine(crossColor, Offset(center.x - armLen - gap, center.y), Offset(center.x - gap, center.y), strokeW)
            drawLine(crossColor, Offset(center.x + gap, center.y), Offset(center.x + armLen + gap, center.y), strokeW)
            drawLine(crossColor, Offset(center.x, center.y - armLen - gap), Offset(center.x, center.y - gap), strokeW)
            drawLine(crossColor, Offset(center.x, center.y + gap), Offset(center.x, center.y + armLen + gap), strokeW)

            // Środkowy punkcik
            drawCircle(crossColor, radius = 2.dp.toPx(), center = center)

            // Narożniki celownika (ramka ostrości w centrum)
            val boxSize = 72.dp.toPx()
            val bracketLen = 16.dp.toPx()
            val left = center.x - boxSize / 2f
            val right = center.x + boxSize / 2f
            val top = center.y - boxSize / 2f
            val bottom = center.y + boxSize / 2f
            val bracketColor = Color(0x9900FF66)

            // Górny lewy
            drawLine(bracketColor, Offset(left, top), Offset(left + bracketLen, top), strokeW)
            drawLine(bracketColor, Offset(left, top), Offset(left, top + bracketLen), strokeW)
            // Górny prawy
            drawLine(bracketColor, Offset(right, top), Offset(right - bracketLen, top), strokeW)
            drawLine(bracketColor, Offset(right, top), Offset(right, top + bracketLen), strokeW)
            // Dolny lewy
            drawLine(bracketColor, Offset(left, bottom), Offset(left + bracketLen, bottom), strokeW)
            drawLine(bracketColor, Offset(left, bottom), Offset(left, bottom - bracketLen), strokeW)
            // Dolny prawy
            drawLine(bracketColor, Offset(right, bottom), Offset(right - bracketLen, bottom), strokeW)
            drawLine(bracketColor, Offset(right, bottom), Offset(right, bottom - bracketLen), strokeW)

            // Jeśli dotknięto ekranu: ramka ostrości w miejscu dotknięcia
            if (focusTapOffset != null) {
                val fBox = 64.dp.toPx()
                val fLeft = focusTapOffset.x - fBox / 2f
                val fTop = focusTapOffset.y - fBox / 2f
                drawRect(
                    color = Color(0xFF2CF59B),
                    topLeft = Offset(fLeft, fTop),
                    size = androidx.compose.ui.geometry.Size(fBox, fBox),
                    style = Stroke(width = 2.5.dp.toPx())
                )
                drawCircle(
                    color = Color(0xFF2CF59B),
                    radius = 3.dp.toPx(),
                    center = focusTapOffset
                )
            }
        }
    }
}

// -------------------------------------------------------------
// 3. Ekran ODBIORNIKA (Z Auto-Wykrywaniem Wi-Fi & Bluetooth)
// -------------------------------------------------------------
@Composable
fun ReceiverScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var targetIp by remember { mutableStateOf("") }
    var isConnected by remember { mutableStateOf(false) }
    var isConnecting by remember { mutableStateOf(false) }
    var currentBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var isRecording by remember { mutableStateOf(false) }
    var recordedFramesCount by remember { mutableIntStateOf(0) }
    var bufferDelaySec by remember { mutableIntStateOf(0) }
    var autoDetectedNotice by remember { mutableStateOf<String?>(null) }

    var remoteBattery by remember { mutableIntStateOf(-1) }
    var remoteCharging by remember { mutableStateOf(false) }
    var remoteScreenOff by remember { mutableStateOf(false) }
    var remoteDeviceName by remember { mutableStateOf("Kamera") }
    var controlSocket by remember { mutableStateOf<Socket?>(null) }
    val activeVideoSocket = remember { AtomicReference<Socket?>(null) }
    val activeAudioSocket = remember { AtomicReference<Socket?>(null) }
    val udpListenerRef = remember { AtomicReference<DatagramSocket?>(null) }

    val loopRecorder = remember { LoopRecorderManager(context) }
    val activeMp4Recorder = remember { AtomicReference<Mp4SegmentRecorder?>(null) }
    val activeMp4File = remember { AtomicReference<File?>(null) }
    val recordFrameRef = remember { AtomicReference<Bitmap?>(null) }

    var isMuted by remember { mutableStateOf(true) }
    var scale by remember { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }

    val scope = rememberCoroutineScope()
    val frameQueue = remember { LinkedBlockingQueue<ByteArray>() }

    fun stopAndPublishRecording(showToast: Boolean) {
        val rec = activeMp4Recorder.getAndSet(null)
        val file = activeMp4File.getAndSet(null)
        recordFrameRef.set(null)
        isRecording = false
        if (rec != null) {
            scope.launch(Dispatchers.IO) {
                rec.stop()
                val published = if (file != null && file.exists() && file.length() > 0L) {
                    loopRecorder.publishToGallery(file)
                } else {
                    try { file?.delete() } catch (_: Exception) {}
                    false
                }
                if (showToast) {
                    withContext(Dispatchers.Main) {
                        val msg = if (published && file != null) {
                            "💾 Zapisano: ${file.name} (Movies/AddCam2)"
                        } else if (file != null && file.exists() && file.length() > 0L) {
                            "💾 Zapisano w folderze aplikacji: ${file.name}"
                        } else {
                            tr("Recording finished (no video frames)", "Aufnahme beendet (keine Videoframes)", "Nagranie zakończone (brak klatek wideo)")
                        }
                        Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            stopAndPublishRecording(showToast = false)
            isConnected = false
            isConnecting = false
            frameQueue.clear()
            try { udpListenerRef.getAndSet(null)?.close() } catch (_: Exception) {}
            try { activeVideoSocket.getAndSet(null)?.close() } catch (_: Exception) {}
            try { activeAudioSocket.getAndSet(null)?.close() } catch (_: Exception) {}
            try { controlSocket?.close() } catch (_: Exception) {}
            controlSocket = null
        }
    }

    // Wątek zapisu klatek MP4 (H.264 + Audio AAC + Znak czasu) podczas nagrywania w trybie Odbiornika
    LaunchedEffect(isRecording) {
        if (!isRecording) return@LaunchedEffect
        withContext(Dispatchers.IO) {
            val storages = loopRecorder.getAvailableStorages()
            val targetDir = (storages.firstOrNull { it.isRemovableSd } ?: storages.firstOrNull())?.path
                ?: File(context.filesDir, "AddCam2_Recordings")
            val outFile = loopRecorder.createNewSegmentFile(targetDir, "Odbiornik")
            val watermarkProvider: (() -> String)? = if (AddCamPrefs.isWatermarkEnabled(context)) {
                { remoteDeviceName }
            } else null
            val rec = Mp4SegmentRecorder(
                outputFile = outFile,
                width = 1280,
                height = 720,
                bitrate = 2_000_000,
                fps = 15,
                enableAudio = true,
                watermarkTextProvider = watermarkProvider
            )
            if (!rec.start()) {
                withContext(Dispatchers.Main) {
                    isRecording = false
                    Toast.makeText(context, tr("Failed to start MP4 recording", "MP4-Aufnahme konnte nicht gestartet werden", "Nie udało się uruchomić nagrywania MP4"), Toast.LENGTH_SHORT).show()
                }
                return@withContext
            }
            activeMp4File.set(outFile)
            activeMp4Recorder.set(rec)
            var lastWrittenBmp: Bitmap? = null
            while (isActive && isRecording) {
                val bmp = recordFrameRef.get() ?: currentBitmap
                if (bmp != null && !bmp.isRecycled) {
                    rec.writeBitmapFrame(bmp)
                    if (bmp !== lastWrittenBmp) {
                        lastWrittenBmp = bmp
                        recordedFramesCount++
                    }
                }
                delay(66) // ~15 FPS
            }
        }
    }

    BackHandler {
        onBack()
    }

    fun sendRemoteCommand(cmd: String) {
        scope.launch(Dispatchers.IO) {
            try {
                controlSocket?.getOutputStream()?.let {
                    it.write((cmd + "\n").toByteArray(StandardCharsets.UTF_8))
                    it.flush()
                }
            } catch (_: Exception) {}
        }
    }

    fun startConnecting(ipToConnect: String) {
        val cleanIp = ipToConnect.trim()
        if (cleanIp.isBlank() || isConnected || isConnecting) return
        isConnecting = true
        targetIp = cleanIp

        // 1. Klient Wideo (59200)
        scope.launch(Dispatchers.IO) {
            var videoSocket: Socket? = null
            try {
                videoSocket = Socket()
                videoSocket.connect(InetSocketAddress(cleanIp, 59200), 4000)
                videoSocket.tcpNoDelay = true
                activeVideoSocket.set(videoSocket)
                isConnected = true
                isConnecting = false

                val inStream = DataInputStream(BufferedInputStream(videoSocket.getInputStream(), 128 * 1024))
                val buffer = ByteArray(1024 * 1024 * 2)
                val clusterPin = AddCamPrefs.getClusterPin(context)

                while (isActive && isConnected) {
                    val frameLen = inStream.readInt()
                    if (frameLen <= 0 || frameLen > buffer.size) break

                    val rawPayload = ByteArray(frameLen)
                    inStream.readFully(rawPayload)
                    val frameData = ClusterCrypto.maybeDecryptFrame(rawPayload, clusterPin)

                    if (bufferDelaySec == 0) {
                        val bmp = BitmapFactory.decodeByteArray(frameData, 0, frameData.size)
                        if (bmp != null) {
                            currentBitmap = bmp
                            if (isRecording) recordFrameRef.set(bmp)
                        }
                    } else {
                        while (frameQueue.size > 300) frameQueue.poll()
                        frameQueue.offer(frameData)
                    }
                }
            } catch (_: Exception) {
            } finally {
                try { videoSocket?.close() } catch (_: Exception) {}
                activeVideoSocket.compareAndSet(videoSocket, null)
                isConnected = false
                isConnecting = false
            }
        }

        // 2. Klient Audio (59201) -> głośnik oraz ścieżka AAC do nagrania MP4
        scope.launch(Dispatchers.IO) {
            val sampleRate = 44100
            val minBuf = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )

            var track: AudioTrack? = null
            var audioSocket: Socket? = null
            try {
                track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(minBuf.coerceAtLeast(4096))
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()

                track.play()

                audioSocket = Socket()
                audioSocket.connect(InetSocketAddress(cleanIp, 59201), 4000)
                activeAudioSocket.set(audioSocket)
                val inAudio = audioSocket.getInputStream()
                val pcmBuf = ByteArray(2048)

                while (isActive && isConnected) {
                    val r = inAudio.read(pcmBuf)
                    if (r > 0) {
                        if (!isMuted) {
                            track.write(pcmBuf, 0, r)
                        }
                        if (isRecording) {
                            activeMp4Recorder.get()?.writeAudioPcm(pcmBuf, r)
                        }
                    } else {
                        break
                    }
                }
            } catch (_: Exception) {
            } finally {
                try { audioSocket?.close() } catch (_: Exception) {}
                activeAudioSocket.compareAndSet(audioSocket, null)
                try { track?.stop(); track?.release() } catch (_: Exception) {}
            }
        }

        // 3. Klient Kanału Kontrolnego (59203) z autoryzacją PIN/HMAC
        scope.launch(Dispatchers.IO) {
            var cSock: Socket? = null
            try {
                cSock = Socket()
                cSock.connect(InetSocketAddress(cleanIp, 59203), 4000)
                controlSocket = cSock
                val authToken = ClusterCrypto.computeAuthToken(AddCamPrefs.getClusterPin(context))
                cSock.getOutputStream().write(("AUTH:$authToken\n").toByteArray(StandardCharsets.UTF_8))
                cSock.getOutputStream().flush()
                val reader = BufferedReader(InputStreamReader(cSock.getInputStream()))
                while (isActive && isConnected) {
                    val line = reader.readLine() ?: break
                    try {
                        val json = JSONObject(line)
                        if (json.has("battery")) remoteBattery = json.getInt("battery")
                        if (json.has("charging")) remoteCharging = json.getBoolean("charging")
                        if (json.has("screen_off")) remoteScreenOff = json.getBoolean("screen_off")
                        if (json.has("device")) remoteDeviceName = json.getString("device")
                    } catch (_: Exception) {}
                }
            } catch (_: Exception) {
            } finally {
                try { cSock?.close() } catch (_: Exception) {}
                controlSocket = null
            }
        }
    }

    // Auto-Discovery: 1. Wi-Fi UDP Beacon Listener (v1 + v2)
    LaunchedEffect(Unit) {
        scope.launch(Dispatchers.IO) {
            var socket: DatagramSocket? = null
            try {
                socket = DatagramSocket(null).apply {
                    reuseAddress = true
                    broadcast = true
                    bind(InetSocketAddress(59202))
                }
                udpListenerRef.set(socket)
                val buf = ByteArray(2048)
                val packet = DatagramPacket(buf, buf.size)

                while (isActive && !isConnected) {
                    socket.receive(packet)
                    val text = String(packet.data, 0, packet.length, StandardCharsets.UTF_8).trim()
                    val senderIp = when {
                        text.startsWith("ADDCAM_BEACON_V2:") -> {
                            try {
                                val j = JSONObject(text.substringAfter("ADDCAM_BEACON_V2:"))
                                if (j.optBoolean("isHub", false)) "" else j.optString("ip", "")
                            } catch (_: Exception) { "" }
                        }
                        text.startsWith("ADDCAM_BEACON:") -> text.substringAfter("ADDCAM_BEACON:").trim()
                        else -> ""
                    }
                    val myIp = getLocalIpAddress(context)
                    if (senderIp.isNotBlank() && senderIp != myIp && !isConnected && !isConnecting) {
                        withContext(Dispatchers.Main) {
                            autoDetectedNotice = tr("Camera detected on Wi-Fi ($senderIp)!", "Kamera im WLAN erkannt ($senderIp)!", "Wykryto kamerę w sieci Wi-Fi ($senderIp)!")
                            targetIp = senderIp
                            startConnecting(senderIp)
                        }
                        break
                    }
                }
            } catch (_: Exception) {
            } finally {
                try { socket?.close() } catch (_: Exception) {}
                udpListenerRef.compareAndSet(socket, null)
            }
        }
    }

    // Auto-Discovery: 2. Bluetooth LE Scanner
    DisposableEffect(Unit) {
        val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val btAdapter = btManager?.adapter
        val scanner = btAdapter?.bluetoothLeScanner

        val scanFilter = ScanFilter.Builder()
            .setServiceUuid(ParcelUuid(ADDCAM_SERVICE_UUID))
            .build()

        val scanSettings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()

        val scanCallback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult?) {
                if (result != null && !isConnected) {
                    autoDetectedNotice = tr("Nearby phone detected via Bluetooth!", "Telefon in der Nähe per Bluetooth erkannt!", "Wykryto drugi telefon w pobliżu przez Bluetooth!")
                }
            }
        }

        try {
            if (scanner != null && btAdapter.isEnabled) {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                    ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED) {
                    scanner.startScan(listOf(scanFilter), scanSettings, scanCallback)
                }
            }
        } catch (_: Exception) {}

        onDispose {
            try {
                scanner?.stopScan(scanCallback)
            } catch (_: Exception) {}
        }
    }

    LaunchedEffect(bufferDelaySec) {
        scope.launch(Dispatchers.Default) {
            while (isActive) {
                if (bufferDelaySec > 0 && frameQueue.size < (bufferDelaySec * 15)) {
                    delay(50)
                    continue
                }

                val frameBytes = frameQueue.poll()
                if (frameBytes != null) {
                    val bmp = BitmapFactory.decodeByteArray(frameBytes, 0, frameBytes.size)
                    if (bmp != null) {
                        currentBitmap = bmp
                        if (isRecording) recordFrameRef.set(bmp)
                    }
                } else {
                    delay(15)
                }
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        currentBitmap?.let { bmp ->
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = "Live Cam Stream",
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer(
                        scaleX = scale,
                        scaleY = scale,
                        translationX = offsetX,
                        translationY = offsetY
                    )
                    .pointerInput(Unit) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            scale = (scale * zoom).coerceIn(1f, 4f)
                            if (scale > 1f) {
                                offsetX += pan.x
                                offsetY += pan.y
                            } else {
                                offsetX = 0f
                                offsetY = 0f
                            }
                        }
                    }
            )
        }

        // Top Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 14.dp, vertical = 8.dp)
                .align(Alignment.TopCenter),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Button(
                onClick = onBack,
                modifier = Modifier.tvFocusRing(Color(0xFF47ADD5), 10.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xAA000000)),
                shape = RoundedCornerShape(10.dp)
            ) {
                Text(tr("⬅ Exit", "⬅ Beenden", "⬅ Wyjdź"), color = Color.White, fontSize = 12.sp)
            }

            if (isConnected && remoteBattery >= 0) {
                Surface(
                    color = Color(0xCC0F172A),
                    shape = RoundedCornerShape(16.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, Color(0x4400E5FF))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "🔋 $remoteBattery%${if (remoteCharging) "⚡" else ""}",
                            color = Color(0xFF47ADD5),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (remoteScreenOff) tr("🌙 Dimmed", "🌙 Aus", "🌙 Wygaszony") else tr("☀️ Awake", "☀️ An", "☀️ Włączony"),
                            color = if (remoteScreenOff) Color(0xFFFFCC00) else Color(0xFF2CF59B),
                            fontSize = 10.sp
                        )
                    }
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Button(
                    onClick = {
                        bufferDelaySec = when (bufferDelaySec) {
                            0 -> 3
                            3 -> 5
                            else -> 0
                        }
                    },
                    modifier = Modifier.tvFocusRing(Color(0xFF47ADD5), 10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (bufferDelaySec > 0) Color(0xFF47ADD5) else Color(0xAA000000)
                    ),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = if (bufferDelaySec == 0) "⚡ Live" else "🛡️ ${bufferDelaySec}s",
                        color = if (bufferDelaySec > 0) Color.Black else Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                Spacer(modifier = Modifier.width(6.dp))

                Button(
                    onClick = {
                        if (!isRecording) {
                            recordedFramesCount = 0
                            isRecording = true
                            Toast.makeText(context, tr("🔴 MP4 recording started...", "🔴 MP4-Aufnahme gestartet...", "🔴 Rozpoczęto nagrywanie MP4..."), Toast.LENGTH_SHORT).show()
                        } else {
                            stopAndPublishRecording(showToast = true)
                        }
                    },
                    modifier = Modifier.tvFocusRing(Color(0xFFE32934), 10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isRecording) Color(0xFFE32934) else Color(0xAA000000)
                    ),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = if (isRecording) "⏹ REC ($recordedFramesCount)" else "🔴 REC",
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        // Bottom Remote Toolbar (Gdy połączono)
        if (isConnected) {
            Surface(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 16.dp, start = 8.dp, end = 8.dp),
                color = Color(0xDD0F172A),
                shape = RoundedCornerShape(24.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, Color(0x4400E5FF))
            ) {
                Row(
                    modifier = Modifier
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Wyciszanie / Włączanie dźwięku
                    IconButton(
                        onClick = { isMuted = !isMuted },
                        modifier = Modifier.size(38.dp).tvFocusRing(Color(0xFF2CF59B), 19.dp).clip(CircleShape).background(if (isMuted) Color(0xFF0D649E) else Color(0xFF2CF59B))
                    ) {
                        Text(text = if (isMuted) "🔇" else "🔊", fontSize = 16.sp)
                    }

                    // Zdalna zmiana kamery
                    IconButton(
                        onClick = { sendRemoteCommand("CMD_SWITCH_CAMERA") },
                        modifier = Modifier.size(38.dp).tvFocusRing(Color(0xFF47ADD5), 19.dp).clip(CircleShape).background(Color(0xFF0D649E))
                    ) {
                        Text(text = "🔄", fontSize = 16.sp)
                    }

                    // Zdalna latarka
                    IconButton(
                        onClick = { sendRemoteCommand("CMD_TOGGLE_TORCH") },
                        modifier = Modifier.size(38.dp).tvFocusRing(Color(0xFFFFCC00), 19.dp).clip(CircleShape).background(Color(0xFF0D649E))
                    ) {
                        Text(text = "💡", fontSize = 16.sp)
                    }

                    // Zdalne wygaszanie ekranu kamery
                    IconButton(
                        onClick = { sendRemoteCommand("CMD_TOGGLE_SCREEN") },
                        modifier = Modifier.size(38.dp).tvFocusRing(Color(0xFFFFCC00), 19.dp).clip(CircleShape).background(if (remoteScreenOff) Color(0xFFFFCC00) else Color(0xFF0D649E))
                    ) {
                        Text(text = "🌙", fontSize = 16.sp)
                    }

                    // Otwórz folder z nagraniami
                    Button(
                        onClick = { openRecordingsFolder(context) },
                        modifier = Modifier.tvFocusRing(Color(0xFF2CF59B), 12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0D649E)),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text(tr("📂 Recordings", "📂 Aufnahmen", "📂 Folder nagrań"), fontSize = 11.sp, color = Color(0xFF2CF59B))
                    }
                }
            }
        }

        // Search Card (Gdy nie połączono)
        AnimatedVisibility(
            visible = !isConnected,
            modifier = Modifier.align(Alignment.Center)
        ) {
            Card(
                modifier = Modifier.fillMaxWidth(0.88f),
                colors = CardDefaults.cardColors(containerColor = Color(0xEE0F172A))
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "Szukam kamery...",
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF2CF59B)
                    )
                    Spacer(modifier = Modifier.height(8.dp))

                    autoDetectedNotice?.let {
                        Text(
                            text = "✨ $it",
                            color = Color(0xFF47ADD5),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                    }

                    Text(
                        text = tr("Enable CAMERA mode on the other phone — they will pair automatically over Wi-Fi / Bluetooth!", "KAMERA-Modus auf dem zweiten Telefon aktivieren — automatische Kopplung über WLAN / Bluetooth!", "Włącz 'NADAJĘ' na drugim telefonie - połączą się automatycznie przez Wi-Fi / Bluetooth!"),
                        color = Color(0xFF8EB1D6),
                        fontSize = 12.sp,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(14.dp))

                    OutlinedTextField(
                        value = targetIp,
                        onValueChange = { targetIp = it },
                        label = { Text(tr("IP address (or 127.0.0.1 for USB cable)", "IP-Adresse (oder 127.0.0.1 für USB-Kabel)", "Adres IP (lub 127.0.0.1 dla kabla USB)")) },
                        placeholder = { Text(tr("e.g. <host-ip>", "z. B. <host-ip>", "np. <ip-hosta>")) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                            focusedBorderColor = Color(0xFF2CF59B)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(modifier = Modifier.height(14.dp))

                    Button(
                        onClick = { startConnecting(targetIp) },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2CF59B)),
                        modifier = Modifier.fillMaxWidth().height(46.dp).tvFocusRing(Color.White, 24.dp)
                    ) {
                        Text(tr("CONNECT MANUALLY", "MANUELL VERBINDEN", "POŁĄCZ RĘCZNIE"), color = Color.Black, fontWeight = FontWeight.Bold)
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    OutlinedButton(
                        onClick = { openRecordingsFolder(context) },
                        modifier = Modifier.fillMaxWidth().height(42.dp).tvFocusRing(Color(0xFF47ADD5), 24.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFF47ADD5))
                    ) {
                        Text(tr("📂 Open recordings folder", "📂 Aufnahmeordner öffnen", "📂 Otwórz folder z nagraniami"), fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

fun getLocalIpAddress(context: Context): String {
    try {
        val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        if (cm != null) {
            val activeNet = cm.activeNetwork
            val caps = cm.getNetworkCapabilities(activeNet)
            if (caps != null && (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                        caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))) {
                val linkProps = cm.getLinkProperties(activeNet)
                val v4 = linkProps?.linkAddresses?.firstOrNull {
                    it.address is Inet4Address && !it.address.isLoopbackAddress
                }?.address?.hostAddress
                if (!v4.isNullOrBlank()) return v4
            }
        }

        // Fallback dla Hotspotu (wlan / ap / swlan / eth) - unikamy adresów CGNAT karty SIM (rmnet/ccmni), jeśli jest sieć lokalna!
        val interfaces = Collections.list(NetworkInterface.getNetworkInterfaces())
        val candidates = mutableListOf<Pair<Int, String>>()
        for (intf in interfaces) {
            if (!intf.isUp || intf.isLoopback) continue
            val name = intf.name.lowercase(Locale.US)
            val priority = when {
                name.startsWith("ap") || name.startsWith("swlan") || name.startsWith("softap") -> 1
                name.startsWith("wlan") || name.startsWith("eth") -> 2
                name.startsWith("rmnet") || name.startsWith("ccmni") || name.startsWith("tun") -> 4
                else -> 3
            }
            for (addr in Collections.list(intf.inetAddresses)) {
                if (!addr.isLoopbackAddress && addr is Inet4Address) {
                    val host = addr.hostAddress ?: continue
                    candidates.add(priority to host)
                }
            }
        }
        val best = candidates.minByOrNull { it.first }?.second
        if (!best.isNullOrBlank()) return best
    } catch (_: Exception) {}
    return "127.0.0.1"
}

@Suppress("DEPRECATION")
fun getWifiSsid(context: Context): String {
    try {
        val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val caps = cm?.getNetworkCapabilities(cm.activeNetwork)
        if (caps?.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) == true) {
            return "Kabel Ethernet (LAN)"
        }
        val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val info = wifiManager?.connectionInfo
        val ssid = info?.ssid ?: ""
        if (ssid.isNotEmpty() && ssid != "<unknown ssid>") {
            return ssid.replace("\"", "")
        }
    } catch (_: Exception) {}
    return tr("Local LAN / Hotspot", "Lokales LAN / Hotspot", "Sieć lokalna / Hotspot")
}

@Suppress("DEPRECATION")
fun getWifiRssiDbm(context: Context): Int {
    return try {
        val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val caps = cm?.getNetworkCapabilities(cm.activeNetwork)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && caps != null && caps.signalStrength != Int.MIN_VALUE) {
            return caps.signalStrength
        }
        val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        wifiManager?.connectionInfo?.rssi ?: -60
    } catch (_: Exception) {
        -60
    }
}

fun getBatteryInfo(context: Context): Pair<Int, Boolean> {
    return try {
        val batteryStatus = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = batteryStatus?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: 100
        val scale = batteryStatus?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: 100
        val batteryPct = if (level >= 0 && scale > 0) (level * 100) / scale else 100
        val status = batteryStatus?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
        Pair(batteryPct, isCharging)
    } catch (_: Exception) {
        Pair(100, false)
    }
}

fun openRecordingsFolder(context: Context) {
    try {
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI, "video/*")
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        context.startActivity(intent)
    } catch (_: Exception) {
        try {
            val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
                type = "video/*"
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            context.startActivity(Intent.createChooser(intent, tr("Open recordings", "Aufnahmen öffnen", "Otwórz nagrania")))
        } catch (_: Exception) {
            Toast.makeText(context, tr("Recordings are saved in Movies / Downloads", "Aufnahmen werden in Videos / Downloads gespeichert", "Nagrania znajdują się w folderze Pobrane / Wideo"), Toast.LENGTH_LONG).show()
        }
    }
}

// =============================================================
// 4. MODEL DANYCH KANAŁU KAMERY W TRYBIE HOST & DUAL-CAM ZOOM
// =============================================================
enum class TileZoomState {
    FULL_MAIN,       // Domyślnie: Cały kafelek 33% na główną kamerę (tył)
    SPLIT_HALF       // Po kliknięciu w ten kafelek: Dzieli się na pół (Góra = Przód, Dół = Tył)
}

class HostChannelState(
    val id: Int,
    initialIp: String = "",
    deviceName: String = "Kamera $id"
) {
    var ip by mutableStateOf(initialIp)
    var isConnected by mutableStateOf(false)
    var isLocked by mutableStateOf(false)
    var isMuted by mutableStateOf(true)
    var isBackCamera by mutableStateOf(true)
    var battery by mutableIntStateOf(-1)
    var charging by mutableStateOf(false)
    var deviceName by mutableStateOf(deviceName)
    var activeActionGlow by mutableStateOf<String?>(null)
    var rotationDegrees by mutableIntStateOf(0)

    // AddCam 2: Dual-Cam (Góra Przód / Dół Tył) & Mesh Relay
    var zoomState by mutableStateOf(TileZoomState.FULL_MAIN) // DOMYŚLNIE: Cały kafelek na kamerę główną!
    var tileTapStep by mutableIntStateOf(0) // 0 = 33% Tył, 1 = 33% Przód, 2 = 100% Przód, 3 = 100% Tył
    var frontBitmap by mutableStateOf<Bitmap?>(null)
    var backBitmap by mutableStateOf<Bitmap?>(null)
    var hopLevel by mutableIntStateOf(1)
    var parentHopId by mutableIntStateOf(1)
    var routePath by mutableStateOf("")
    var motionDetected by mutableStateOf(false)
    var lastMotionMs by mutableStateOf(0L)
}

// =============================================================
// 5. EKRAN HOSTA (REŻYSERKA DO 9 KAMER, MESH RELAY, BLE, TV STREAM)
// =============================================================
@Composable
fun HostStudioScreen(
    networkMode: HubNetworkMode = HubNetworkMode.LOCAL_WIFI,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val configuration = androidx.compose.ui.platform.LocalConfiguration.current
    val isLandscape = configuration.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE

    // AddCam 2: Zarządca zapisu w pętli (Pamięć wewnętrzna / Karta MicroSD), Sieci Mesh & Detekcja Ruchu
    val loopRecorder = remember { LoopRecorderManager(context) }
    val meshManager = remember { MeshNetworkManager(context) }
    val motionDetector = remember { MotionDetector() }
    val hasCameraHardware = remember { context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY) }
    val hasCameraPerm = remember {
        ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    }

    var availableStorages by remember { mutableStateOf(emptyList<StorageTarget>()) }
    var selectedStorage by remember { mutableStateOf<StorageTarget?>(null) }
    var isLoopRecordingActive by remember { mutableStateOf(true) }
    var showStorageDialog by remember { mutableStateOf(false) }
    var showGalleryDialog by remember { mutableStateOf(false) }
    var showSettingsDialog by remember { mutableStateOf(false) }
    var showRadarDialog by remember { mutableStateOf(false) }
    var settingsVersion by remember { mutableIntStateOf(0) }

    var hotspotSsid by remember { mutableStateOf<String?>(null) }
    var hotspotPass by remember { mutableStateOf<String?>(null) }
    var hotspotStatusNote by remember { mutableStateOf<String?>(null) }

    var blePeers by remember { mutableStateOf<List<BlePairedPeer>>(emptyList()) }
    val blePeersMap = remember { java.util.concurrent.ConcurrentHashMap<String, BlePairedPeer>() }
    var meshNodes by remember { mutableStateOf<List<MeshNodeInfo>>(emptyList()) }
    val motionLog = remember { mutableStateListOf<MotionEventEntry>() }
    val lastMotionLogMs = remember { java.util.concurrent.ConcurrentHashMap<Int, Long>() }
    val lastRelayedMsByChannel = remember { java.util.concurrent.ConcurrentHashMap<Int, Long>() }
    var relayStatusText by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        val storages = loopRecorder.getAvailableStorages()
        availableStorages = storages
        selectedStorage = storages.firstOrNull { it.isRemovableSd } ?: storages.firstOrNull()
    }

    // Pamięć 9 aktywnych slotów kamer na żywo (stronicowane 1-3, 4-6, 7-9 lub siatka 3x3)
    val channels = remember {
        mutableStateListOf(
            *Array(9) { idx -> HostChannelState(idx + 1, deviceName = "Kamera ${idx + 1}") }
        )
    }

    // Bitmapy klatek dla każdego kanału (1..9)
    val channelBitmaps = remember {
        mutableStateMapOf<Int, Bitmap?>()
    }

    // Wstępna klatka domyślna 1280x720 (nigdy nie zwracamy pustej klatki na TV)
    val initialJpegBytes = remember {
        val b = Bitmap.createBitmap(1280, 720, Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(b)
        c.drawColor(android.graphics.Color.rgb(10, 15, 25))
        val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            textSize = 32f
            textAlign = android.graphics.Paint.Align.CENTER
        }
        c.drawText(tr("AddCam 2 Studio • Waiting for cameras (1–9)...", "AddCam 2 Studio • Warte auf Kameras (1–9)...", "AddCam 2 Studio • Oczekiwanie na sygnał kamer (1–9)..."), 640f, 360f, p)
        val baos = ByteArrayOutputStream()
        b.compress(Bitmap.CompressFormat.JPEG, 65, baos)
        b.recycle()
        baos.toByteArray()
    }

    // Tryb wyświetlania na TV: "columns", "grid" (2x2), "grid9" (3x3 dla 9 kamer), "panorama", "single"
    val tvLayoutMode = remember { AtomicReference("columns") }
    var currentTvLayoutMode by remember { mutableStateOf("columns") }
    val featuredSlotIndex = remember { java.util.concurrent.atomic.AtomicInteger(3) }
    var currentFeaturedSlotId by remember { mutableIntStateOf(3) }
    var activePage by remember { mutableIntStateOf(0) } // 0 = 1-3, 1 = 4-6, 2 = 7-9
    val activePageRef = remember { java.util.concurrent.atomic.AtomicInteger(0) }
    var isAudioBroadcasting by remember { mutableStateOf(false) }

    // Pierścieniowe bufory audio dla kanałów 1..9 (dla Smart TV) + osobna kolejka dla nagrywarki MP4
    val audioBuffers = remember {
        (1..9).associateWith { ConcurrentLinkedQueue<ByteArray>() }
    }
    val recAudioQueue = remember { ConcurrentLinkedQueue<ByteArray>() }

    // Współdzielony bufor JPEG kompozytu kamer dla telewizora Smart TV
    val latestCompositeJpeg = remember { AtomicReference<ByteArray?>(initialJpegBytes) }
    val latestCompositeBitmapRef = remember { AtomicReference<Bitmap?>(null) }

    // Wykryte kamery w sieci
    val discoveredIps = remember { mutableStateListOf<String>() }
    var focusedChannelId by remember { mutableStateOf<Int?>(null) } // null = siatka / 3x33%, 1..9 = Fullscreen
    var focusedCameraIsFront by remember { mutableStateOf(false) }
    var localIpState by remember { mutableStateOf(getLocalIpAddress(context)) }
    var tvServerUrl by remember { mutableStateOf("http://${localIpState}:8888") }
    var isLocalCameraEnabled by remember { mutableStateOf(hasCameraHardware && hasCameraPerm) }
    var localCameraIsBack by remember { mutableStateOf(true) }
    var showBigTvDialog by remember { mutableStateOf(false) }
    var hostBrightness by remember { mutableFloatStateOf(1f) }

    // Dialog zarządzania slotem / ręcznego wpisywania IP
    var selectedChannelForOptions by remember { mutableStateOf<HostChannelState?>(null) }
    var manualIpInput by remember { mutableStateOf("") }

    // Wykrywanie odwrócenia telefonu o 180° (Tryb Podsufitka w aucie)
    var isSensorUpsideDown by remember { mutableStateOf(false) }
    var isManualUpsideDown by remember { mutableStateOf(false) }
    val isUpsideDown = isSensorUpsideDown xor isManualUpsideDown

    val orientationEventListener = remember {
        object : OrientationEventListener(context) {
            override fun onOrientationChanged(orientation: Int) {
                if (orientation == ORIENTATION_UNKNOWN) return
                val upside = orientation in 135..224
                if (isSensorUpsideDown != upside) {
                    isSensorUpsideDown = upside
                }
            }
        }
    }

    DisposableEffect(Unit) {
        if (orientationEventListener.canDetectOrientation()) {
            orientationEventListener.enable()
        }
        onDispose {
            orientationEventListener.disable()
        }
    }

    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    val hostLocalExecutor = remember { Executors.newSingleThreadExecutor() }
    val hostLoopRecorderRef = remember { AtomicReference<Mp4SegmentRecorder?>(null) }
    val relayClientRef = remember { AtomicReference<RelayBridgeClient?>(null) }

    // Gniazda kontrolne TCP dla każdego kanału
    val controlSockets = remember { mutableMapOf<Int, Socket?>() }

    // Pomocnik analizy ruchu (bezpieczny z dowolnego wątku)
    fun analyzeAndMarkMotion(ch: HostChannelState, bmp: Bitmap) {
        if (!AddCamPrefs.isMotionEnabled(context)) return
        val res = motionDetector.analyze(ch.id, bmp, AddCamPrefs.getMotionSensitivity(context))
        if (!res.detected) return
        val now = System.currentTimeMillis()
        val prevLog = lastMotionLogMs[ch.id] ?: 0L
        val shouldLog = now - prevLog > 3000L
        if (shouldLog) {
            lastMotionLogMs[ch.id] = now
        }
        if (AddCamPrefs.isMotionSoundEnabled(context) && motionDetector.shouldPlaySound(ch.id)) {
            motionDetector.playAlertBeep()
        }
        scope.launch(Dispatchers.Main) {
            ch.motionDetected = true
            ch.lastMotionMs = now
            if (shouldLog) {
                motionLog.add(0, MotionEventEntry(ch.id, ch.deviceName, now, res.scorePercent))
                if (motionLog.size > 40) motionLog.removeAt(motionLog.lastIndex)
            }
        }
    }

    // Obsługa Trybu B (Hotspot bezpośrednio z HUBA przez MeshNetworkManager)
    LaunchedEffect(networkMode) {
        if (networkMode == HubNetworkMode.HUB_HOTSPOT) {
            meshManager.startHubHotspot(
                onStarted = { ssid, pass ->
                    hotspotSsid = ssid
                    hotspotPass = pass
                    hotspotStatusNote = "Hotspot HUBA aktywny!"
                    val ipNow = getLocalIpAddress(context)
                    localIpState = ipNow
                    tvServerUrl = "http://$ipNow:8888"
                },
                onFailed = { reason ->
                    hotspotStatusNote = reason
                }
            )
        }
    }

    // Blokady zasilania, Wi-Fi oraz kompletne sprzątanie zasobów przy wyjściu
    DisposableEffect(Unit) {
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val wakeLock = powerManager?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AddCam:HostWakeLock")?.apply {
            setReferenceCounted(false)
            acquire(12 * 60 * 60 * 1000L)
        }

        val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        @Suppress("DEPRECATION")
        val wifiLock = wifiManager?.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "AddCam:HostWifiLock")?.apply {
            setReferenceCounted(false)
            acquire()
        }

        val multicastLock = wifiManager?.createMulticastLock("AddCam:HostMulticastLock")?.apply {
            setReferenceCounted(true)
            acquire()
        }

        onDispose {
            try { hostLoopRecorderRef.getAndSet(null)?.stop() } catch (_: Exception) {}
            try { meshManager.stopHubHotspot() } catch (_: Exception) {}
            try { motionDetector.release() } catch (_: Exception) {}
            try { hostLocalExecutor.shutdown() } catch (_: Exception) {}
            try { ProcessCameraProvider.getInstance(context).get().unbindAll() } catch (_: Exception) {}
            for (ch in channels) {
                ch.isConnected = false
            }
            controlSockets.values.forEach { sock ->
                try { sock?.close() } catch (_: Exception) {}
            }
            controlSockets.clear()
            val activity = context as? Activity
            val lp = activity?.window?.attributes
            if (lp != null) {
                lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                activity.window.attributes = lp
            }
            try { wakeLock?.release() } catch (_: Exception) {}
            try { wifiLock?.release() } catch (_: Exception) {}
            try { multicastLock?.release() } catch (_: Exception) {}
        }
    }

    // Sterowanie jasnością ekranu Hosta
    LaunchedEffect(hostBrightness) {
        val activity = context as? Activity
        val lp = activity?.window?.attributes
        if (lp != null) {
            lp.screenBrightness = hostBrightness
            activity.window.attributes = lp
        }
    }

    // Wygaszanie alarmu ruchu po 3 sekundach bezruchu + timeout dla strumieni przekaźnikowych Mesh
    LaunchedEffect(Unit) {
        while (isActive) {
            delay(1000)
            val now = System.currentTimeMillis()
            for (ch in channels) {
                if (ch.motionDetected && (now - ch.lastMotionMs > 3000L)) {
                    ch.motionDetected = false
                }
                if (ch.isConnected && ch.hopLevel > 1) {
                    val lastR = lastRelayedMsByChannel[ch.id] ?: 0L
                    if (lastR > 0L && (now - lastR > 10_000L) && controlSockets[ch.id] == null) {
                        ch.isConnected = false
                        channelBitmaps.remove(ch.id)
                    }
                }
            }
        }
    }

    // AddCam 2: Ciągłe nagrywanie w pętli MP4 (Wideo H.264 + Audio AAC + Znak czasu + Tryb ruchu)
    LaunchedEffect(isLoopRecordingActive, selectedStorage, settingsVersion) {
        val targetStorage = selectedStorage
        if (!isLoopRecordingActive || targetStorage == null) {
            hostLoopRecorderRef.getAndSet(null)?.stop()
            return@LaunchedEffect
        }
        withContext(Dispatchers.IO) {
            val segmentDurationMs = 2 * 60 * 1000L // 2-minutowe segmenty MP4
            while (isActive && isLoopRecordingActive) {
                val hasActiveFeed = channels.any { it.isConnected && channelBitmaps[it.id] != null }
                val motionOnly = AddCamPrefs.isMotionOnlyRecording(context)
                val hasRecentMotion = !motionOnly || channels.any {
                    it.isConnected && (System.currentTimeMillis() - it.lastMotionMs < 12_000L)
                }
                if (!hasActiveFeed || !hasRecentMotion) {
                    delay(1000)
                    continue
                }
                val segFile = loopRecorder.createNewSegmentFile(targetStorage.path, "Studio")
                val recorder = Mp4SegmentRecorder(
                    outputFile = segFile,
                    width = 1280,
                    height = 720,
                    bitrate = 2_000_000,
                    fps = 10,
                    enableAudio = true,
                    watermarkTextProvider = {
                        if (AddCamPrefs.isWatermarkEnabled(context)) {
                            "AddCam 2 Studio • ${channels.count { it.isConnected }}/9 kam"
                        } else ""
                    }
                )
                if (!recorder.start()) {
                    delay(3000)
                    continue
                }
                hostLoopRecorderRef.set(recorder)
                val segStart = System.currentTimeMillis()
                try {
                    while (isActive && isLoopRecordingActive && (System.currentTimeMillis() - segStart < segmentDurationMs)) {
                        if (AddCamPrefs.isMotionOnlyRecording(context)) {
                            val stillMoving = channels.any {
                                it.isConnected && (System.currentTimeMillis() - it.lastMotionMs < 12_000L)
                            }
                            if (!stillMoving) break
                        }
                        val bmp = latestCompositeBitmapRef.get()
                        if (bmp != null && !bmp.isRecycled) {
                            recorder.writeBitmapFrame(bmp)
                        }
                        while (true) {
                            val pcm = recAudioQueue.poll() ?: break
                            recorder.writeAudioPcm(pcm, pcm.size)
                        }
                        delay(100) // ~10 FPS
                    }
                } finally {
                    hostLoopRecorderRef.compareAndSet(recorder, null)
                    recorder.stop()
                    if (segFile.exists() && segFile.length() == 0L) {
                        try { segFile.delete() } catch (_: Exception) {}
                    }
                    availableStorages = loopRecorder.getAvailableStorages()
                }
            }
        }
    }

    // Kamera lokalna telefonu Hostującego (Slot 3)
    LaunchedEffect(isLocalCameraEnabled, localCameraIsBack) {
        motionDetector.resetChannel(3, 1800L)
        val slot3 = channels.find { it.id == 3 } ?: return@LaunchedEffect
        slot3.isBackCamera = localCameraIsBack
        if (!isLocalCameraEnabled) {
            try {
                val cameraProvider = ProcessCameraProvider.getInstance(context).get()
                cameraProvider.unbindAll()
            } catch (_: Exception) {}
            if (slot3.deviceName == "Aparat Hosta") {
                slot3.isConnected = false
                slot3.deviceName = "Kamera 3"
                channelBitmaps.remove(3)
            }
            return@LaunchedEffect
        }

        if (!hasCameraHardware || !hasCameraPerm) {
            isLocalCameraEnabled = false
            slot3.isConnected = false
            slot3.isLocked = false
            slot3.deviceName = if (!hasCameraHardware) "Kamera 3 (TV/Zdalna)" else "Kamera 3 (Brak zgody)"
            return@LaunchedEffect
        }

        slot3.deviceName = "Aparat Hosta"
        slot3.isConnected = true
        slot3.isLocked = true
        slot3.hopLevel = 1
        slot3.routePath = "Lokalny aparat"

        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        cameraProviderFuture.addListener({
            try {
                val cameraProvider = cameraProviderFuture.get()
                val selector = if (localCameraIsBack) CameraSelector.DEFAULT_BACK_CAMERA else CameraSelector.DEFAULT_FRONT_CAMERA

                val analysis = ImageAnalysis.Builder()
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()

                var lastLocalFrameMs = 0L
                val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
                analysis.setAnalyzer(hostLocalExecutor) { imageProxy ->
                    try {
                        val now = System.currentTimeMillis()
                        if (now - lastLocalFrameMs < 60) {
                            return@setAnalyzer
                        }
                        lastLocalFrameMs = now
                        val rot = imageProxy.imageInfo.rotationDegrees
                        val rawBmp = imageProxy.toBitmap()
                        val matrix = Matrix()
                        if (rot != 0) matrix.postRotate(rot.toFloat())
                        if (!localCameraIsBack) matrix.postScale(-1f, 1f)
                        val finalBmp = Bitmap.createBitmap(rawBmp, 0, 0, rawBmp.width, rawBmp.height, matrix, true)
                        if (finalBmp != rawBmp) {
                            rawBmp.recycle()
                        }
                        analyzeAndMarkMotion(slot3, finalBmp)
                        mainHandler.post {
                            channelBitmaps[3] = finalBmp
                        }
                    } catch (_: Exception) {
                    } finally {
                        imageProxy.close()
                    }
                }

                cameraProvider.unbindAll()
                cameraProvider.bindToLifecycle(lifecycleOwner, selector, analysis)
            } catch (_: Exception) {}
        }, ContextCompat.getMainExecutor(context))
    }

    // Rejestrator mikrofonu dla aparatu lokalnego Hosta (Slot 3) - streamowany na TV + zapis AAC MP4
    LaunchedEffect(isLocalCameraEnabled) {
        if (!isLocalCameraEnabled) return@LaunchedEffect
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) return@LaunchedEffect

        withContext(Dispatchers.IO) {
            val sampleRate = 44100
            val minBuf = AudioRecord.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            var recorder: AudioRecord? = null
            try {
                recorder = AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minBuf.coerceAtLeast(4096)
                )
                recorder.startRecording()
                val audioBuf = ByteArray(2048)
                while (isActive && isLocalCameraEnabled) {
                    val r = recorder.read(audioBuf, 0, audioBuf.size)
                    if (r > 0) {
                        val copy = audioBuf.copyOf(r)
                        val q = audioBuffers[3]
                        if (q != null) {
                            while (q.size > 12) q.poll()
                            q.offer(copy)
                        }
                        if (isLoopRecordingActive) {
                            while (recAudioQueue.size > 16) recAudioQueue.poll()
                            recAudioQueue.offer(copy)
                        }
                    }
                }
            } catch (_: Exception) {
            } finally {
                try { recorder?.stop(); recorder?.release() } catch (_: Exception) {}
            }
        }
    }

    fun sendChannelCommand(chId: Int, cmd: String) {
        scope.launch(Dispatchers.IO) {
            val sock = controlSockets[chId]
            if (sock != null && !sock.isClosed) {
                try {
                    sock.getOutputStream().let {
                        it.write((cmd + "\n").toByteArray(StandardCharsets.UTF_8))
                        it.flush()
                    }
                    return@launch
                } catch (_: Exception) {}
            }
            val ch = channels.find { it.id == chId }
            if (ch != null && ch.ip.isNotBlank()) {
                relayClientRef.get()?.sendCommand(ch.ip, cmd)
            }
        }
    }

    fun sendChannelCamera(chId: Int, isBack: Boolean) {
        motionDetector.resetChannel(chId, 1800L)
        sendChannelCommand(chId, if (isBack) "CMD_CAMERA_BACK" else "CMD_CAMERA_FRONT")
    }

    fun disconnectChannel(channelIndex: Int) {
        if (channelIndex !in channels.indices) return
        val ch = channels[channelIndex]
        if (ch.id == 3 && isLocalCameraEnabled) {
            try { controlSockets[ch.id]?.close() } catch (_: Exception) {}
            controlSockets.remove(ch.id)
            return
        }
        ch.isConnected = false
        ch.ip = ""
        ch.hopLevel = 1
        ch.routePath = ""
        ch.motionDetected = false
        channelBitmaps.remove(ch.id)
        try { controlSockets[ch.id]?.close() } catch (_: Exception) {}
        controlSockets.remove(ch.id)
    }

    fun connectChannel(channelIndex: Int, ip: String) {
        if (channelIndex !in channels.indices) return
        val ch = channels[channelIndex]
        if ((ch.id == 3 || channelIndex == 2) && isLocalCameraEnabled) {
            return
        }
        disconnectChannel(channelIndex)
        ch.ip = ip
        ch.isConnected = true
        ch.hopLevel = 1
        ch.routePath = tr("Direct ($ip)", "Direkt ($ip)", "Bezpośrednio ($ip)")
        ch.deviceName = "Kamera ${ch.id} ($ip)"

        // 1. Odbiór Wideo dla kanału (z automatycznym deszyfrowaniem AES-GCM i detekcją ruchu)
        scope.launch(Dispatchers.IO) {
            var vSock: Socket? = null
            try {
                vSock = Socket()
                vSock.connect(InetSocketAddress(ip, 59200), 4000)
                vSock.tcpNoDelay = true
                val inStream = DataInputStream(BufferedInputStream(vSock.getInputStream(), 128 * 1024))
                val maxBuf = 2 * 1024 * 1024

                while (isActive && ch.isConnected) {
                    val frameLen = inStream.readInt()
                    if (frameLen <= 0 || frameLen > maxBuf) break
                    val frameData = ByteArray(frameLen)
                    inStream.readFully(frameData)
                    val decoded = ClusterCrypto.maybeDecryptFrame(frameData, AddCamPrefs.getClusterPin(context))
                    val bmp = BitmapFactory.decodeByteArray(decoded, 0, decoded.size)
                    if (bmp != null) {
                        analyzeAndMarkMotion(ch, bmp)
                        withContext(Dispatchers.Main) {
                            channelBitmaps[ch.id] = bmp
                        }
                    }
                }
            } catch (_: Exception) {
            } finally {
                try { vSock?.close() } catch (_: Exception) {}
                if (ch.hopLevel <= 1) {
                    ch.isConnected = false
                }
            }
        }

        // 2. Odbiór Audio dla kanału
        scope.launch(Dispatchers.IO) {
            val sampleRate = 44100
            val minBuf = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            var track: AudioTrack? = null
            var aSock: Socket? = null
            try {
                track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(minBuf.coerceAtLeast(4096))
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()
                track.play()

                aSock = Socket()
                aSock.connect(InetSocketAddress(ip, 59201), 4000)
                val inAudio = aSock.getInputStream()
                val pcmBuf = ByteArray(2048)

                while (isActive && ch.isConnected) {
                    val r = inAudio.read(pcmBuf)
                    if (r > 0) {
                        if (!ch.isMuted) {
                            track.write(pcmBuf, 0, r)
                        }
                        val copy = pcmBuf.copyOf(r)
                        val q = audioBuffers[ch.id]
                        if (q != null) {
                            while (q.size > 12) q.poll()
                            q.offer(copy)
                        }
                        if (isLoopRecordingActive && !isLocalCameraEnabled) {
                            while (recAudioQueue.size > 16) recAudioQueue.poll()
                            recAudioQueue.offer(copy)
                        }
                    } else {
                        break
                    }
                }
            } catch (_: Exception) {
            } finally {
                try { aSock?.close() } catch (_: Exception) {}
                try { track?.stop(); track?.release() } catch (_: Exception) {}
            }
        }

        // 3. Kanał Kontrolny z autoryzacją PIN HMAC i telemetrią
        scope.launch(Dispatchers.IO) {
            var cSock: Socket? = null
            try {
                cSock = Socket()
                cSock.connect(InetSocketAddress(ip, 59203), 4000)
                controlSockets[ch.id] = cSock
                try {
                    val out = cSock.getOutputStream()
                    val token = ClusterCrypto.computeAuthToken(AddCamPrefs.getClusterPin(context))
                    out.write("AUTH:$token\n".toByteArray(StandardCharsets.UTF_8))
                    out.flush()
                } catch (_: Exception) {}
                val reader = BufferedReader(InputStreamReader(cSock.getInputStream()))
                while (isActive && ch.isConnected) {
                    val line = reader.readLine() ?: break
                    try {
                        val json = JSONObject(line)
                        if (json.has("battery")) ch.battery = json.getInt("battery")
                        if (json.has("charging")) ch.charging = json.getBoolean("charging")
                        if (json.has("device")) ch.deviceName = json.getString("device")
                        if (json.has("camera")) ch.isBackCamera = (json.getString("camera") == "back")
                    } catch (_: Exception) {}
                }
            } catch (_: Exception) {
            } finally {
                try { cSock?.close() } catch (_: Exception) {}
                controlSockets.remove(ch.id)
            }
        }
    }

    fun tryConnectIp(ipToConnect: String) {
        val clean = ipToConnect.trim()
        val myIpNow = localIpState
        if (clean.isEmpty() || clean == myIpNow || clean == "127.0.0.1") return

        if (channels.any { it.isConnected && it.ip == clean && it.hopLevel <= 1 }) {
            return
        }
        if (!discoveredIps.contains(clean)) {
            discoveredIps.add(clean)
        }

        // Jeśli dany IP już był przypisany do slota (np. przez Relay), użyj go ponownie
        val existingSlot = channels.find { it.ip == clean && !it.isLocked && (!isLocalCameraEnabled || it.id != 3) }
        if (existingSlot != null) {
            connectChannel(channels.indexOf(existingSlot), clean)
            return
        }

        val allowedIds = (1..9).filter { !isLocalCameraEnabled || it != 3 }
        val freeSlot = channels.find { !it.isConnected && !it.isLocked && it.id in allowedIds }
        if (freeSlot != null) {
            connectChannel(channels.indexOf(freeSlot), clean)
        }
    }

    // Generator klatek JPEG kompozytu dla TV (działa w tle, obsługuje 1..9 kamer)
    LaunchedEffect(Unit) {
        withContext(Dispatchers.Default) {
            val compWidth = 1280
            val compHeight = 720
            val compBmp = Bitmap.createBitmap(compWidth, compHeight, Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(compBmp)
            val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
            val textPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.WHITE
                textSize = 18f
                isFakeBoldText = true
            }
            val subTextPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.rgb(148, 163, 184)
                textSize = 13f
            }
            val cardBgPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.rgb(15, 23, 42)
            }
            val borderPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.rgb(30, 41, 59)
                style = android.graphics.Paint.Style.STROKE
                strokeWidth = 2f
            }
            val motionBorderPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.rgb(255, 42, 77)
                style = android.graphics.Paint.Style.STROKE
                strokeWidth = 5f
            }

            fun slotSubtitle(ch: HostChannelState): String = when {
                ch.id == 3 && isLocalCameraEnabled -> "Aparat Hosta"
                ch.isConnected && ch.hopLevel > 1 -> "Skok ${ch.hopLevel}"
                ch.isConnected -> ch.ip.ifBlank { "Aktywna" }
                else -> tr("No signal", "Kein Signal", "Brak sygnału")
            }

            fun drawSlot(ch: HostChannelState, dest: android.graphics.RectF) {
                val bmp = channelBitmaps[ch.id]
                canvas.drawRect(dest, cardBgPaint)
                if (bmp != null && !bmp.isRecycled) {
                    val rot = (ch.rotationDegrees % 360 + 360) % 360
                    val isRot90 = (rot == 90 || rot == 270)
                    val effW = if (isRot90) bmp.height.toFloat() else bmp.width.toFloat()
                    val effH = if (isRot90) bmp.width.toFloat() else bmp.height.toFloat()
                    val scale = minOf(dest.width() / effW, dest.height() / effH)
                    val cx = dest.centerX()
                    val cy = dest.centerY()

                    canvas.save()
                    canvas.clipRect(dest)
                    canvas.translate(cx, cy)
                    if (rot != 0) canvas.rotate(rot.toFloat())
                    canvas.scale(scale, scale)
                    canvas.drawBitmap(bmp, -bmp.width / 2f, -bmp.height / 2f, paint)
                    canvas.restore()
                } else {
                    canvas.drawText("📡 KAMERA ${ch.id}", dest.centerX() - 62f, dest.centerY() - 6f, textPaint)
                    canvas.drawText(slotSubtitle(ch), dest.centerX() - 55f, dest.centerY() + 16f, subTextPaint)
                }
                canvas.drawRect(dest, if (ch.motionDetected) motionBorderPaint else borderPaint)
            }

            while (isActive) {
                canvas.drawColor(android.graphics.Color.BLACK)

                val mode = tvLayoutMode.get()
                val pageOffset = (activePageRef.get().coerceIn(0, 2)) * 3
                val c0 = channels[pageOffset]
                val c1 = channels[pageOffset + 1]
                val c2 = channels[pageOffset + 2]
                val featSlot = featuredSlotIndex.get().coerceIn(1, 9)

                when (mode) {
                    "single" -> {
                        drawSlot(channels[featSlot - 1], android.graphics.RectF(0f, 0f, 1280f, 720f))
                    }
                    "grid9" -> {
                        val cellW = compWidth / 3f
                        val cellH = compHeight / 3f
                        for (idx in 0 until 9) {
                            val col = idx % 3
                            val row = idx / 3
                            val rect = android.graphics.RectF(
                                col * cellW + 1f,
                                row * cellH + 1f,
                                (col + 1) * cellW - 1f,
                                (row + 1) * cellH - 1f
                            )
                            drawSlot(channels[idx], rect)
                        }
                    }
                    "panorama" -> {
                        val topH = 358f
                        val botY = 362f
                        val botH = 720f
                        when (featSlot) {
                            c0.id -> {
                                drawSlot(c1, android.graphics.RectF(0f, 0f, 638f, topH))
                                drawSlot(c2, android.graphics.RectF(642f, 0f, 1280f, topH))
                                drawSlot(c0, android.graphics.RectF(0f, botY, 1280f, botH))
                            }
                            c1.id -> {
                                drawSlot(c0, android.graphics.RectF(0f, 0f, 638f, topH))
                                drawSlot(c2, android.graphics.RectF(642f, 0f, 1280f, topH))
                                drawSlot(c1, android.graphics.RectF(0f, botY, 1280f, botH))
                            }
                            else -> {
                                drawSlot(c0, android.graphics.RectF(0f, 0f, 638f, topH))
                                drawSlot(c1, android.graphics.RectF(642f, 0f, 1280f, topH))
                                drawSlot(c2, android.graphics.RectF(0f, botY, 1280f, botH))
                            }
                        }
                    }
                    "grid" -> {
                        val midX = 640f
                        val midY = 360f
                        drawSlot(c0, android.graphics.RectF(0f, 0f, midX - 2f, midY - 2f))
                        drawSlot(c1, android.graphics.RectF(midX + 2f, 0f, compWidth.toFloat(), midY - 2f))
                        drawSlot(c2, android.graphics.RectF(0f, midY + 2f, midX - 2f, compHeight.toFloat()))

                        val statusDest = android.graphics.RectF(midX + 2f, midY + 2f, compWidth.toFloat(), compHeight.toFloat())
                        canvas.drawRect(statusDest, cardBgPaint)
                        val timeStr = java.text.SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
                        val dateStr = java.text.SimpleDateFormat("dd.MM.yyyy", Locale.getDefault()).format(Date())
                        val activeCnt = channels.count { it.isConnected }
                        canvas.drawText("🛡️ ADDCAM 2 STUDIO ($activeCnt/9 KAM)", statusDest.centerX() - 150f, statusDest.centerY() - 60f, textPaint)
                        canvas.drawText("🕒 $timeStr • $dateStr", statusDest.centerX() - 150f, statusDest.centerY() - 25f, textPaint)
                        canvas.drawText("🕸️ Strona ${activePageRef.get() + 1}/3 • BLE sparowane: ${blePeers.size}", statusDest.centerX() - 150f, statusDest.centerY() + 10f, subTextPaint)
                        canvas.drawText(if (isLoopRecordingActive) tr("🔴 MP4 + AUDIO RECORDING: ON", "🔴 MP4 + AUDIO-AUFNAHME: EIN", "🔴 REJESTRACJA MP4 + AUDIO: WŁĄCZONA") else tr("⚪ RECORDING: STOPPED", "⚪ AUFNAHME: GESTOPPT", "⚪ REJESTRACJA: ZATRZYMANA"), statusDest.centerX() - 150f, statusDest.centerY() + 35f, subTextPaint)
                        canvas.drawText("📺 Klawisz 9 = Siatka 3x3 (wszystkie 9 kamer)", statusDest.centerX() - 150f, statusDest.centerY() + 60f, subTextPaint)
                        canvas.drawRect(statusDest, borderPaint)
                    }
                    else -> {
                        val colW = compWidth / 3f
                        drawSlot(c0, android.graphics.RectF(0f, 0f, colW - 2f, compHeight.toFloat()))
                        drawSlot(c1, android.graphics.RectF(colW + 2f, 0f, colW * 2 - 2f, compHeight.toFloat()))
                        drawSlot(c2, android.graphics.RectF(colW * 2 + 2f, 0f, compWidth.toFloat(), compHeight.toFloat()))
                    }
                }

                if (isLoopRecordingActive) {
                    latestCompositeBitmapRef.set(compBmp.copy(Bitmap.Config.ARGB_8888, false))
                } else {
                    latestCompositeBitmapRef.set(null)
                }
                val baos = ByteArrayOutputStream(96 * 1024)
                compBmp.compress(Bitmap.CompressFormat.JPEG, 65, baos)
                latestCompositeJpeg.set(baos.toByteArray())

                delay(40) // ~25 FPS
            }
        }
    }

    // 1. Auto-Parowanie Bluetooth GATT (Zero-Click w aucie)
    DisposableEffect(settingsVersion, hotspotSsid, hotspotPass) {
        val bleServer = if (AddCamPrefs.isAutoPairBleEnabled(context)) {
            HubBleGattServer(
                context = context,
                payloadProvider = {
                    ClusterCrypto.buildPairingUri(
                        hubIp = localIpState,
                        pin = AddCamPrefs.getClusterPin(context),
                        ssid = hotspotSsid ?: "",
                        pass = hotspotPass ?: "",
                        relayUrl = AddCamPrefs.getRelayUrl(context),
                        room = AddCamPrefs.getRelayRoom(context)
                    )
                },
                onPeerAck = { peer ->
                    blePeersMap[peer.address] = peer
                    val sorted = blePeersMap.values.sortedByDescending { it.lastSeenMs }
                    scope.launch(Dispatchers.Main) {
                        blePeers = sorted
                        if (peer.ipAddress.isNotBlank()) {
                            tryConnectIp(peer.ipAddress)
                        }
                    }
                }
            ).apply { start() }
        } else null

        onDispose {
            try { bleServer?.stop() } catch (_: Exception) {}
        }
    }

    // 2. Opcja C: Internet Relay WebSocket (GSM / LTE / CGNAT)
    DisposableEffect(settingsVersion, networkMode) {
        val relayUrl = AddCamPrefs.getRelayUrl(context)
        val relayClient = if (relayUrl.isNotBlank()) {
            RelayBridgeClient(
                scope = scope,
                relayUrlProvider = { AddCamPrefs.getRelayUrl(context) },
                roomProvider = { AddCamPrefs.getRelayRoom(context) },
                pinProvider = { AddCamPrefs.getClusterPin(context) },
                role = "hub",
                camKey = "HUB",
                onStatusChanged = { _, info ->
                    scope.launch(Dispatchers.Main) { relayStatusText = info }
                },
                onRemoteFrame = { camKey, jpegBytes ->
                    val decoded = ClusterCrypto.maybeDecryptFrame(jpegBytes, AddCamPrefs.getClusterPin(context))
                    val bmp = BitmapFactory.decodeByteArray(decoded, 0, decoded.size)
                    if (bmp != null) {
                        scope.launch(Dispatchers.Main) {
                            val allowedIds = (1..9).filter { !isLocalCameraEnabled || it != 3 }
                            val targetCh = channels.find { it.ip == camKey }
                                ?: channels.find { !it.isConnected && !it.isLocked && it.id in allowedIds }
                            if (targetCh != null) {
                                targetCh.ip = camKey
                                targetCh.isConnected = true
                                targetCh.hopLevel = 1
                                targetCh.routePath = "🌍 Internet Relay"
                                if (targetCh.deviceName.startsWith("Kamera ")) {
                                    targetCh.deviceName = "GSM ($camKey)"
                                }
                                channelBitmaps[targetCh.id] = bmp
                                lastRelayedMsByChannel[targetCh.id] = System.currentTimeMillis()
                                analyzeAndMarkMotion(targetCh, bmp)
                            }
                        }
                    }
                },
                onRemoteTelemetry = { camKey, json ->
                    scope.launch(Dispatchers.Main) {
                        channels.find { it.ip == camKey }?.let { ch ->
                            if (json.has("battery")) ch.battery = json.getInt("battery")
                            if (json.has("charging")) ch.charging = json.getBoolean("charging")
                            if (json.has("device")) ch.deviceName = json.getString("device")
                            if (json.has("camera")) ch.isBackCamera = (json.getString("camera") == "back")
                        }
                    }
                }
            ).apply { start() }
        } else null
        relayClientRef.set(relayClient)

        onDispose {
            relayClientRef.compareAndSet(relayClient, null)
            try { relayClient?.stop() } catch (_: Exception) {}
        }
    }

    // 3. Silnik Mesh Relay (UDP 59202 + TCP 59204 dla skoków 1..9) + Serwer Smart TV (8888 & 8080)
    DisposableEffect(Unit) {
        val engine = MeshRelayEngine(
            context = context,
            scope = scope,
            isHub = true,
            localIpProvider = { getLocalIpAddress(context) },
            deviceNameProvider = { "HUB (${Build.MODEL})" },
            fpsProvider = { 25 },
            batteryProvider = { getBatteryInfo(context) },
            latestJpegProvider = { latestCompositeJpeg.get() },
            rssiProvider = { getWifiRssiDbm(context) },
            onPeerTableUpdated = { nodes ->
                scope.launch(Dispatchers.Main) {
                    meshNodes = nodes
                    nodes.filter { it.hopLevel <= 1 }.forEach { node ->
                        tryConnectIp(node.ipAddress)
                    }
                }
            },
            onRelayedFrameReceived = { camKey, camName, hopLevel, routeChain, battery, charging, _, jpeg ->
                val decoded = ClusterCrypto.maybeDecryptFrame(jpeg, AddCamPrefs.getClusterPin(context))
                val bmp = BitmapFactory.decodeByteArray(decoded, 0, decoded.size)
                if (bmp != null) {
                    scope.launch(Dispatchers.Main) {
                        val allowedIds = (1..9).filter { !isLocalCameraEnabled || it != 3 }
                        val targetCh = channels.find { it.ip == camKey }
                            ?: channels.find { !it.isConnected && !it.isLocked && it.id in allowedIds }
                        if (targetCh != null) {
                            targetCh.ip = camKey
                            targetCh.isConnected = true
                            targetCh.deviceName = camName
                            targetCh.hopLevel = hopLevel
                            targetCh.routePath = routeChain
                            targetCh.battery = battery
                            targetCh.charging = charging
                            channelBitmaps[targetCh.id] = bmp
                            lastRelayedMsByChannel[targetCh.id] = System.currentTimeMillis()
                            analyzeAndMarkMotion(targetCh, bmp)
                        }
                    }
                }
            }
        ).apply { start() }

        val webServer = TvStudioWebServer(
            context = context,
            networkMode = networkMode,
            pinProvider = { AddCamPrefs.getClusterPin(context) },
            pinRequiredProvider = { AddCamPrefs.isPinRequired(context) },
            latestCompositeJpegProvider = { latestCompositeJpeg.get() ?: initialJpegBytes },
            tvLayoutModeRef = tvLayoutMode,
            activePageProvider = { activePageRef.get() },
            audioBroadcastEnabledProvider = { isAudioBroadcasting },
            audioBuffers = audioBuffers,
            statusJsonProvider = {
                JSONObject().apply {
                    put("activeCameras", channels.count { it.isConnected })
                    put("motionCount", channels.count { it.motionDetected })
                    put("bleCount", blePeers.size)
                    put("hopMax", channels.filter { it.isConnected }.maxOfOrNull { it.hopLevel } ?: 0)
                }
            },
            onLayoutRequested = { mode, page ->
                scope.launch(Dispatchers.Main) {
                    tvLayoutMode.set(mode)
                    currentTvLayoutMode = mode
                    if (page != null && page in 0..2) {
                        activePage = page
                        activePageRef.set(page)
                    }
                }
            },
            onRotateRequested = { slotId ->
                scope.launch(Dispatchers.Main) {
                    if (slotId in 1..9) {
                        val ch = channels[slotId - 1]
                        ch.rotationDegrees = (ch.rotationDegrees + 90) % 360
                        ch.activeActionGlow = tr("📐 Rot: ${ch.rotationDegrees}°", "📐 Dreh: ${ch.rotationDegrees}°", "📐 Obrót: ${ch.rotationDegrees}°")
                    }
                }
            },
            onSwitchCamRequested = { slotId ->
                scope.launch(Dispatchers.Main) {
                    if (slotId in 1..9) {
                        val ch = channels[slotId - 1]
                        val nextBack = !ch.isBackCamera
                        if (ch.id == 3 && isLocalCameraEnabled) {
                            localCameraIsBack = nextBack
                            ch.isBackCamera = nextBack
                        } else {
                            sendChannelCamera(ch.id, nextBack)
                            ch.isBackCamera = nextBack
                        }
                    }
                }
            }
        ).apply { start() }

        onDispose {
            webServer.stop()
            engine.stop()
        }
    }

    // 4. Skaner Podsieci LAN (dla kamer 1..9, również w przypadku zablokowanego UDP broadcast)
    LaunchedEffect(Unit) {
        while (isActive) {
            val myIp = getLocalIpAddress(context)
            if (myIp != localIpState && myIp != "127.0.0.1") {
                localIpState = myIp
                tvServerUrl = "http://$myIp:8888"
            }
            if (myIp.contains(".") && myIp != "127.0.0.1") {
                val allowedIds = (1..9).filter { !isLocalCameraEnabled || it != 3 }
                val hasFreeSlot = channels.any { !it.isConnected && !it.isLocked && it.id in allowedIds }
                if (hasFreeSlot) {
                    val subnetPrefix = myIp.substringBeforeLast(".") + "."
                    val scanSemaphore = Semaphore(24)
                    withContext(Dispatchers.IO) {
                        (1..254).map { hostNum ->
                            async {
                                val probeIp = "$subnetPrefix$hostNum"
                                if (probeIp != myIp) {
                                    scanSemaphore.withPermit {
                                        var testSock: Socket? = null
                                        try {
                                            testSock = Socket()
                                            testSock.connect(InetSocketAddress(probeIp, 59200), 220)
                                            probeIp
                                        } catch (_: Exception) {
                                            null
                                        } finally {
                                            try { testSock?.close() } catch (_: Exception) {}
                                        }
                                    }
                                } else null
                            }
                        }.awaitAll().filterNotNull().forEach { foundIp ->
                            withContext(Dispatchers.Main) {
                                tryConnectIp(foundIp)
                            }
                        }
                    }
                }
            }
            delay(8000)
        }
    }

    fun handleTileCycleClick(ch: HostChannelState) {
        if (focusedChannelId == null) {
            // WIDOK 3x33%
            if (ch.tileTapStep == 0) {
                // KROK 1: Przełączenie kamery w kafelku (Tył -> Przód)
                val targetBack = false
                if (ch.id == 3) {
                    localCameraIsBack = targetBack
                    ch.isBackCamera = targetBack
                } else {
                    sendChannelCamera(ch.id, targetBack)
                    ch.isBackCamera = targetBack
                }
                ch.activeActionGlow = tr("1/4 🤳 FRONT (Tile 33%)", "1/4 🤳 VORNE (Kachel 33%)", "1/4 🤳 PRZÓD (Kafel 33%)")
                ch.tileTapStep = 1
            } else {
                // KROK 2: Powiększenie aktualnej kamery na Pełny Ekran 100%
                focusedChannelId = ch.id
                focusedCameraIsFront = !ch.isBackCamera
                ch.activeActionGlow = tr("2/4 🔍 FULLSCREEN 100%", "2/4 🔍 VOLLBILD 100%", "2/4 🔍 PEŁNY EKRAN 100%")
                ch.tileTapStep = 2
            }
        } else if (focusedChannelId == ch.id) {
            // PEŁNY EKRAN 100%
            if (ch.tileTapStep == 2) {
                // KROK 3: Przełączenie na kolejną kamerę na pełnym ekranie (np. Przód -> Tył)
                val targetBack = !ch.isBackCamera
                if (ch.id == 3) {
                    localCameraIsBack = targetBack
                    ch.isBackCamera = targetBack
                } else {
                    sendChannelCamera(ch.id, targetBack)
                    ch.isBackCamera = targetBack
                }
                focusedCameraIsFront = !targetBack
                ch.activeActionGlow = "3/4 ${if (targetBack) "📷 TYŁ" else "🤳 PRZÓD"} (100%)"
                ch.tileTapStep = 3
            } else {
                // KROK 4: Powrót do kafelka 33% (i powrót do kamery wyjściowej - tylnej)
                if (!ch.isBackCamera) {
                    if (ch.id == 3) {
                        localCameraIsBack = true
                        ch.isBackCamera = true
                    } else {
                        sendChannelCamera(ch.id, true)
                        ch.isBackCamera = true
                    }
                }
                focusedChannelId = null
                ch.activeActionGlow = tr("4/4 🪟 BACK TO 3 CAMERAS (33%)", "4/4 🪟 ZURÜCK ZU 3 KAMERAS (33%)", "4/4 🪟 POWRÓT DO 3 KAMER (33%)")
                ch.tileTapStep = 0
            }
        }
    }

    // =========================================================
    // UKŁAD INTERFEJSU HOSTA: MENU + 1-9 KAMER (AUTO-UKRYWANIE 5s + AKORDEON W PIONIE)
    // =========================================================
    var hostPanelVisible by remember { mutableStateOf(true) }
    var hostPanelEpoch by remember { mutableIntStateOf(0) }
    var isHostAccordionOpen by remember { mutableStateOf(false) }
    var isHostCamSectionExpanded by remember { mutableStateOf(true) }
    var isHostNetSectionExpanded by remember { mutableStateOf(true) }

    fun touchHostPanel() {
        hostPanelVisible = true
        hostPanelEpoch++
    }

    LaunchedEffect(isLandscape) {
        if (isLandscape) {
            isHostAccordionOpen = false
        }
        touchHostPanel()
    }

    LaunchedEffect(
        hostPanelEpoch,
        hostPanelVisible,
        isHostAccordionOpen,
        showRadarDialog,
        showSettingsDialog,
        showGalleryDialog,
        showBigTvDialog,
        showStorageDialog,
        selectedChannelForOptions
    ) {
        if (hostPanelVisible &&
            !isHostAccordionOpen &&
            !showRadarDialog &&
            !showSettingsDialog &&
            !showGalleryDialog &&
            !showBigTvDialog &&
            !showStorageDialog &&
            selectedChannelForOptions == null
        ) {
            delay(5000L)
            hostPanelVisible = false
        }
    }

    BackHandler {
        when {
            showRadarDialog -> showRadarDialog = false
            showSettingsDialog -> showSettingsDialog = false
            showGalleryDialog -> showGalleryDialog = false
            showBigTvDialog -> showBigTvDialog = false
            showStorageDialog -> showStorageDialog = false
            selectedChannelForOptions != null -> selectedChannelForOptions = null
            isHostAccordionOpen -> {
                isHostAccordionOpen = false
                touchHostPanel()
            }
            focusedChannelId != null -> {
                channels.find { it.id == focusedChannelId }?.let {
                    if (!it.isBackCamera) {
                        if (it.id == 3 && isLocalCameraEnabled) {
                            localCameraIsBack = true
                            it.isBackCamera = true
                        } else {
                            sendChannelCamera(it.id, true)
                            it.isBackCamera = true
                        }
                    }
                    it.tileTapStep = 0
                }
                focusedChannelId = null
            }
            else -> onBack()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF003254))
            .safeDrawingPadding()
            .graphicsLayer {
                if (isUpsideDown) {
                    rotationZ = 180f
                }
            }
    ) {
        val visibleChannels = when {
            focusedChannelId != null -> channels.filter { it.id == focusedChannelId }
            currentTvLayoutMode == "grid9" -> channels.toList()
            else -> {
                val start = (activePage.coerceIn(0, 2)) * 3
                channels.subList(start, (start + 3).coerceAtMost(channels.size))
            }
        }

        val activeCameraCount = channels.count { it.isConnected }
        val (modeIcon, modeLabel, modeColor) = when (networkMode) {
            HubNetworkMode.LOCAL_WIFI -> Triple("🌐", "Tryb A", Color(0xFF47ADD5))
            HubNetworkMode.HUB_HOTSPOT -> Triple("📡", "Tryb B", Color(0xFFFFCC00))
            HubNetworkMode.CELLULAR_SIM -> Triple("📶", "Tryb C", Color(0xFF2CF59B))
        }

        if (isLandscape) {
            Row(modifier = Modifier.fillMaxSize()) {
                // Lewe Menu Nawigacyjne (auto-ukrywanie po 5 sekundach bezczynności)
                AnimatedVisibility(visible = hostPanelVisible) {
                    Column(
                        modifier = Modifier
                            .fillMaxHeight()
                            .width(86.dp)
                            .background(Color(0xFF090D16))
                            .padding(4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        // Tryb sieci + TV Adres
                        Surface(
                            modifier = Modifier.fillMaxWidth().weight(0.95f).tvFocusable(modeColor, 8.dp) {
                                touchHostPanel()
                                showBigTvDialog = true
                            },
                            color = modeColor.copy(alpha = 0.2f),
                            shape = RoundedCornerShape(8.dp),
                            border = androidx.compose.foundation.BorderStroke(1.dp, modeColor)
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                                modifier = Modifier.fillMaxSize().padding(1.dp)
                            ) {
                                Text("$modeIcon 📺", fontSize = 11.sp)
                                Text("TV • $modeLabel", color = modeColor, fontSize = 7.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                            }
                        }

                        // Radar Łańcucha Mesh (1–9) + BLE
                        Surface(
                            modifier = Modifier.fillMaxWidth().weight(0.9f).tvFocusable(Color(0xFF2CF59B), 8.dp) {
                                touchHostPanel()
                                showRadarDialog = true
                            },
                            color = Color(0xFF0D649E),
                            shape = RoundedCornerShape(8.dp),
                            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF2CF59B))
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                                modifier = Modifier.fillMaxSize().padding(1.dp)
                            ) {
                                Text("🕸️ $activeCameraCount/9", color = Color(0xFF2CF59B), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                Text(tr("Chain", "Kette", "Łańcuch"), color = Color.White, fontSize = 7.sp)
                            }
                        }

                        // Strona kamer (1-3 -> 4-6 -> 7-9)
                        Surface(
                            modifier = Modifier.fillMaxWidth().weight(0.85f).tvFocusable(Color(0xFFFFCC00), 8.dp) {
                                touchHostPanel()
                                val nextP = (activePage + 1) % 3
                                activePage = nextP
                                activePageRef.set(nextP)
                            },
                            color = Color(0xFF0D649E),
                            shape = RoundedCornerShape(8.dp),
                            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFFFCC00))
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                                modifier = Modifier.fillMaxSize()
                            ) {
                                val pgLabel = when (activePage) {
                                    0 -> "1–3"
                                    1 -> "4–6"
                                    else -> "7–9"
                                }
                                Text("📄 $pgLabel", color = Color(0xFFFFCC00), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                Text(tr("Page", "Seite", "Strona"), color = Color.Gray, fontSize = 7.sp)
                            }
                        }

                        // Układ TV (Kolumny / 2x2 / 3x3 / Panorama)
                        Surface(
                            modifier = Modifier.fillMaxWidth().weight(0.95f).tvFocusable(Color(0xFF47ADD5), 8.dp) {
                                touchHostPanel()
                                val next = when (tvLayoutMode.get()) {
                                    "columns" -> "grid"
                                    "grid" -> "grid9"
                                    "grid9" -> "panorama"
                                    else -> "columns"
                                }
                                tvLayoutMode.set(next)
                                currentTvLayoutMode = next
                            },
                            color = Color(0xFF0D649E),
                            shape = RoundedCornerShape(8.dp),
                            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF47ADD5))
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                                modifier = Modifier.fillMaxSize().padding(1.dp)
                            ) {
                                val (layoutIcon, layoutLabel) = when (currentTvLayoutMode) {
                                    "grid" -> "🪟" to "2x2"
                                    "grid9" -> "🎛️" to "3x3 (9)"
                                    "columns" -> "⏸️" to "3 Kol"
                                    else -> "📺" to "Panor"
                                }
                                Text(layoutIcon, fontSize = 12.sp)
                                Text(layoutLabel, color = Color(0xFF47ADD5), fontSize = 8.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                            }
                        }

                        // Pamięć / Nagrywanie MP4 / Galeria
                        Surface(
                            modifier = Modifier.fillMaxWidth().weight(0.85f).tvFocusable(Color(0xFF47ADD5), 8.dp) {
                                touchHostPanel()
                                availableStorages = loopRecorder.getAvailableStorages()
                                showStorageDialog = true
                            },
                            color = if (isLoopRecordingActive) Color(0xFF2B1020) else Color(0xFF0D649E),
                            shape = RoundedCornerShape(8.dp),
                            border = androidx.compose.foundation.BorderStroke(1.dp, if (isLoopRecordingActive) Color(0xFFE32934) else Color(0x4400E5FF))
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                                modifier = Modifier.fillMaxSize().padding(1.dp)
                            ) {
                                Text("💾", fontSize = 12.sp)
                                Text(if (isLoopRecordingActive) "REC" else tr("Pause", "Pause", "Pauza"), color = if (isLoopRecordingActive) Color(0xFFFF6B81) else Color.White, fontSize = 8.sp, fontWeight = FontWeight.Bold)
                            }
                        }

                        // Audio TV + Aparat Hosta
                        Surface(
                            modifier = Modifier.fillMaxWidth().weight(0.8f).tvFocusable(Color(0xFF2CF59B), 8.dp) {
                                touchHostPanel()
                                isAudioBroadcasting = !isAudioBroadcasting
                            },
                            color = if (isAudioBroadcasting) Color(0xFF0D649E) else Color(0xFF0D649E),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                                modifier = Modifier.fillMaxSize()
                            ) {
                                Text(if (isAudioBroadcasting) "🔊" else "🔇", fontSize = 12.sp)
                                Text("Audio", color = if (isAudioBroadcasting) Color(0xFF2CF59B) else Color.White, fontSize = 7.sp, fontWeight = FontWeight.Bold)
                            }
                        }

                        if (hasCameraHardware) {
                            Surface(
                                modifier = Modifier.fillMaxWidth().weight(0.85f).tvFocusable(Color(0xFF2CF59B), 8.dp) {
                                    touchHostPanel()
                                    isLocalCameraEnabled = !isLocalCameraEnabled
                                },
                                color = if (isLocalCameraEnabled) Color(0xFF0D649E) else Color(0xFF0D649E),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center,
                                    modifier = Modifier.fillMaxSize()
                                ) {
                                    Text(if (isLocalCameraEnabled) tr("📷 ON", "📷 EIN", "📷 WŁ") else tr("📷 OFF", "📷 AUS", "📷 WYŁ"), fontSize = 9.sp, fontWeight = FontWeight.Bold, color = if (isLocalCameraEnabled) Color(0xFF2CF59B) else Color.White)
                                    Text("Slot 3", color = Color(0xFF8EB1D6), fontSize = 7.sp)
                                }
                            }
                        }

                        // Jasność / Ustawienia (z odstępem 4.dp)
                        Row(modifier = Modifier.fillMaxWidth().weight(0.85f), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Surface(
                                modifier = Modifier.weight(1f).fillMaxHeight().tvFocusable(Color(0xFFFFCC00), 6.dp) {
                                    touchHostPanel()
                                    hostBrightness = when {
                                        hostBrightness > 0.6f -> 0.40f
                                        hostBrightness > 0.25f -> 0.12f
                                        hostBrightness > 0.05f -> 0.01f
                                        else -> 1.0f
                                    }
                                },
                                color = if (hostBrightness <= 0.02f) Color(0xFFE32934) else Color(0xFF0D649E),
                                shape = RoundedCornerShape(6.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) { Text("☀️", fontSize = 11.sp) }
                            }
                            Surface(
                                modifier = Modifier.weight(1f).fillMaxHeight().tvFocusable(Color(0xFF47ADD5), 6.dp) {
                                    touchHostPanel()
                                    showSettingsDialog = true
                                },
                                color = Color(0xFF0D649E),
                                shape = RoundedCornerShape(6.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) { Text("⚙️", fontSize = 11.sp) }
                            }
                        }

                        // 180° / Wróć (z odstępem 4.dp)
                        Row(modifier = Modifier.fillMaxWidth().weight(0.75f), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Surface(
                                modifier = Modifier.weight(1f).fillMaxHeight().tvFocusable(Color(0xFF2CF59B), 6.dp) {
                                    touchHostPanel()
                                    isManualUpsideDown = !isManualUpsideDown
                                },
                                color = if (isUpsideDown) Color(0xFF0D649E) else Color(0xFF0D649E),
                                shape = RoundedCornerShape(6.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) { Text("🚗", fontSize = 11.sp) }
                            }
                            Surface(
                                modifier = Modifier.weight(1f).fillMaxHeight().tvFocusable(Color(0xFF47ADD5), 6.dp) {
                                    touchHostPanel()
                                    onBack()
                                },
                                color = Color(0xFF0D649E),
                                shape = RoundedCornerShape(6.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) { Text("⬅", fontSize = 11.sp) }
                            }
                        }

                        if (focusedChannelId != null) {
                            Surface(
                                modifier = Modifier.fillMaxWidth().weight(0.8f).tvFocusable(Color.White, 8.dp) {
                                    touchHostPanel()
                                    channels.find { it.id == focusedChannelId }?.let {
                                        if (!it.isBackCamera) {
                                            if (it.id == 3 && isLocalCameraEnabled) {
                                                localCameraIsBack = true
                                                it.isBackCamera = true
                                            } else {
                                                sendChannelCamera(it.id, true)
                                                it.isBackCamera = true
                                            }
                                        }
                                        it.tileTapStep = 0
                                    }
                                    focusedChannelId = null
                                },
                                color = Color(0xFFFFCC00),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(tr("🪟 Back", "🪟 Zurück", "🪟 Wróć"), color = Color.Black, fontSize = 8.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }

                // Obszar Kafelków (3x3 lub 3 Kolumny, rozszerza się do 100% po ukryciu panelu)
                if (focusedChannelId == null && currentTvLayoutMode == "grid9") {
                    Column(modifier = Modifier.fillMaxHeight().weight(1f)) {
                        for (rowIdx in 0 until 3) {
                            Row(modifier = Modifier.fillMaxWidth().weight(1f)) {
                                for (colIdx in 0 until 3) {
                                    val ch = channels[rowIdx * 3 + colIdx]
                                    Box(modifier = Modifier.weight(1f).fillMaxHeight().clipToBounds()) {
                                        DualCameraTile(
                                            channel = ch,
                                            primaryBitmap = channelBitmaps[ch.id],
                                            isGlobalFullscreen = false,
                                            onTileClick = { handleTileCycleClick(ch) },
                                            onChannelHeaderClick = {
                                                touchHostPanel()
                                                selectedChannelForOptions = ch
                                                manualIpInput = ch.ip
                                            },
                                            onQuarter1Lock = {
                                                ch.isLocked = !ch.isLocked
                                                ch.activeActionGlow = if (ch.isLocked) tr("🔒 LOCKED", "🔒 GESPERRT", "🔒 KŁÓDKA WŁĄCZONA") else tr("🔓 UNLOCKED", "🔓 ENTSPERRT", "🔓 ODBLOKOWANY")
                                            },
                                            onQuarter4ToggleMute = {
                                                ch.isMuted = !ch.isMuted
                                                ch.activeActionGlow = if (ch.isMuted) tr("🔇 MUTED", "🔇 STUMM", "🔇 WYCISZONY") else tr("🔊 AUDIO ON", "🔊 AUDIO EIN", "🔊 ODSŁUCH WŁĄCZONY")
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                } else {
                    Row(modifier = Modifier.fillMaxHeight().weight(1f)) {
                        visibleChannels.forEach { ch ->
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .clipToBounds()
                            ) {
                                DualCameraTile(
                                    channel = ch,
                                    primaryBitmap = channelBitmaps[ch.id],
                                    isGlobalFullscreen = (focusedChannelId == ch.id),
                                    onTileClick = { handleTileCycleClick(ch) },
                                    onChannelHeaderClick = {
                                        touchHostPanel()
                                        selectedChannelForOptions = ch
                                        manualIpInput = ch.ip
                                    },
                                    onQuarter1Lock = {
                                        ch.isLocked = !ch.isLocked
                                        ch.activeActionGlow = if (ch.isLocked) tr("🔒 LOCKED", "🔒 GESPERRT", "🔒 KŁÓDKA WŁĄCZONA") else tr("🔓 UNLOCKED", "🔓 ENTSPERRT", "🔓 ODBLOKOWANY")
                                    },
                                    onQuarter4ToggleMute = {
                                        ch.isMuted = !ch.isMuted
                                        ch.activeActionGlow = if (ch.isMuted) tr("🔇 MUTED", "🔇 STUMM", "🔇 WYCISZONY") else tr("🔊 AUDIO ON", "🔊 AUDIO EIN", "🔊 ODSŁUCH WŁĄCZONY")
                                    }
                                )
                            }
                        }
                    }
                }
            }
        } else {
            // UKŁAD PIONOWY: Kompaktowy pasek TV + Akordeon Menu + 100% ekranu po 5s bezczynności
            Column(modifier = Modifier.fillMaxSize()) {
                AnimatedVisibility(
                    visible = hostPanelVisible,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically()
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        // 1. Pasek TV + Status BLE / Łańcucha
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 6.dp, vertical = 3.dp)
                                .tvFocusable(Color(0xFF2CF59B), 8.dp) {
                                    touchHostPanel()
                                    showBigTvDialog = true
                                },
                            color = Color(0xFF0D1B2A),
                            shape = RoundedCornerShape(8.dp),
                            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF2CF59B))
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp, vertical = 5.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                    Surface(
                                        color = modeColor.copy(alpha = 0.25f),
                                        shape = RoundedCornerShape(6.dp),
                                        border = androidx.compose.foundation.BorderStroke(1.dp, modeColor)
                                    ) {
                                        Text(
                                            text = "$modeIcon $modeLabel",
                                            color = modeColor,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "📺 $tvServerUrl • PIN ${AddCamPrefs.getClusterPin(context)}",
                                        color = Color(0xFF2CF59B),
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1
                                    )
                                }
                                Surface(
                                    color = Color(0xFF0D649E),
                                    shape = RoundedCornerShape(6.dp),
                                    modifier = Modifier.tvFocusable(Color(0xFF2CF59B), 6.dp) {
                                        touchHostPanel()
                                        showRadarDialog = true
                                    }
                                ) {
                                    Text(
                                        text = "🕸️ $activeCameraCount/9",
                                        color = Color(0xFF2CF59B),
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }

                        // 2. Kompaktowy pasek nagłówka w pionie (bez ścisku: Wróć | Kamera Hosta | Menu Akordeon)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 6.dp, vertical = 3.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                modifier = Modifier.weight(0.9f).height(38.dp).tvFocusable(Color(0xFF47ADD5), 8.dp) {
                                    touchHostPanel()
                                    onBack()
                                },
                                color = Color(0xFF0D649E),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(tr("⬅ Back", "⬅ Zurück", "⬅ Wróć"), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                            }

                            if (hasCameraHardware) {
                                Surface(
                                    modifier = Modifier.weight(1.1f).height(38.dp).tvFocusable(Color(0xFF2CF59B), 8.dp) {
                                        touchHostPanel()
                                        isLocalCameraEnabled = !isLocalCameraEnabled
                                    },
                                    color = if (isLocalCameraEnabled) Color(0xFF0D649E) else Color(0xFF0D649E),
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = if (isLocalCameraEnabled) tr("📷 Slot 3 ON", "📷 Slot 3 EIN", "📷 Slot 3 WŁ") else tr("📷 Slot 3 OFF", "📷 Slot 3 AUS", "📷 Slot 3 WYŁ"),
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = if (isLocalCameraEnabled) Color(0xFF2CF59B) else Color.White
                                        )
                                    }
                                }
                            }

                            if (isLocalCameraEnabled) {
                                Surface(
                                    modifier = Modifier.weight(0.65f).height(38.dp).tvFocusable(Color(0xFF47ADD5), 8.dp) {
                                        touchHostPanel()
                                        localCameraIsBack = !localCameraIsBack
                                    },
                                    color = Color(0xFF0D649E),
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) { Text("🔄", fontSize = 14.sp) }
                                }
                            }

                            if (focusedChannelId != null) {
                                Surface(
                                    modifier = Modifier.weight(0.95f).height(38.dp).tvFocusable(Color.White, 8.dp) {
                                        touchHostPanel()
                                        channels.find { it.id == focusedChannelId }?.let {
                                            if (!it.isBackCamera) {
                                                if (it.id == 3 && isLocalCameraEnabled) {
                                                    localCameraIsBack = true
                                                    it.isBackCamera = true
                                                } else {
                                                    sendChannelCamera(it.id, true)
                                                    it.isBackCamera = true
                                                }
                                            }
                                            it.tileTapStep = 0
                                        }
                                        focusedChannelId = null
                                    },
                                    color = Color(0xFFFFCC00),
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(tr("🪟 Back", "🪟 Zurück", "🪟 Wróć"), color = Color.Black, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }

                            Surface(
                                modifier = Modifier.weight(1.1f).height(38.dp).tvFocusable(Color(0xFF47ADD5), 8.dp) {
                                    touchHostPanel()
                                    isHostAccordionOpen = !isHostAccordionOpen
                                },
                                color = if (isHostAccordionOpen) Color(0xFF47ADD5) else Color(0xFF0D649E),
                                shape = RoundedCornerShape(8.dp),
                                border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF47ADD5))
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = if (isHostAccordionOpen) tr("✕ Close", "✕ Schließen", "✕ Zamknij") else "☰ Menu",
                                        color = if (isHostAccordionOpen) Color.Black else Color(0xFF47ADD5),
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }

                // Obszar Kafelków w Pionie (3x3 lub 3 w pionie)
                if (focusedChannelId == null && currentTvLayoutMode == "grid9") {
                    Column(modifier = Modifier.fillMaxWidth().weight(1f)) {
                        for (rowIdx in 0 until 3) {
                            Row(modifier = Modifier.fillMaxWidth().weight(1f)) {
                                for (colIdx in 0 until 3) {
                                    val ch = channels[rowIdx * 3 + colIdx]
                                    Box(modifier = Modifier.weight(1f).fillMaxHeight().clipToBounds()) {
                                        DualCameraTile(
                                            channel = ch,
                                            primaryBitmap = channelBitmaps[ch.id],
                                            isGlobalFullscreen = false,
                                            onTileClick = { handleTileCycleClick(ch) },
                                            onChannelHeaderClick = {
                                                touchHostPanel()
                                                selectedChannelForOptions = ch
                                                manualIpInput = ch.ip
                                            },
                                            onQuarter1Lock = {
                                                ch.isLocked = !ch.isLocked
                                                ch.activeActionGlow = if (ch.isLocked) tr("🔒 LOCKED", "🔒 GESPERRT", "🔒 KŁÓDKA WŁĄCZONA") else tr("🔓 UNLOCKED", "🔓 ENTSPERRT", "🔓 ODBLOKOWANY")
                                            },
                                            onQuarter4ToggleMute = {
                                                ch.isMuted = !ch.isMuted
                                                ch.activeActionGlow = if (ch.isMuted) tr("🔇 MUTED", "🔇 STUMM", "🔇 WYCISZONY") else tr("🔊 AUDIO ON", "🔊 AUDIO EIN", "🔊 ODSŁUCH WŁĄCZONY")
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                } else {
                    Column(modifier = Modifier.fillMaxWidth().weight(1f)) {
                        visibleChannels.forEach { ch ->
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .clipToBounds()
                            ) {
                                DualCameraTile(
                                    channel = ch,
                                    primaryBitmap = channelBitmaps[ch.id],
                                    isGlobalFullscreen = (focusedChannelId == ch.id),
                                    onTileClick = { handleTileCycleClick(ch) },
                                    onChannelHeaderClick = {
                                        touchHostPanel()
                                        selectedChannelForOptions = ch
                                        manualIpInput = ch.ip
                                    },
                                    onQuarter1Lock = {
                                        ch.isLocked = !ch.isLocked
                                        ch.activeActionGlow = if (ch.isLocked) tr("🔒 LOCKED", "🔒 GESPERRT", "🔒 KŁÓDKA WŁĄCZONA") else tr("🔓 UNLOCKED", "🔓 ENTSPERRT", "🔓 ODBLOKOWANY")
                                    },
                                    onQuarter4ToggleMute = {
                                        ch.isMuted = !ch.isMuted
                                        ch.activeActionGlow = if (ch.isMuted) tr("🔇 MUTED", "🔇 STUMM", "🔇 WYCISZONY") else tr("🔊 AUDIO ON", "🔊 AUDIO EIN", "🔊 ODSŁUCH WŁĄCZONY")
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }

        // Układ Pionowy Hosta: Półprzezroczyste Akordeon Menu (duże przyciski na cały ekran jeden pod drugim)
        AnimatedVisibility(
            visible = !isLandscape && hostPanelVisible && isHostAccordionOpen,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxSize()
                .padding(top = 86.dp, start = 12.dp, end = 12.dp, bottom = 12.dp)
        ) {
            Surface(
                color = Color(0xCC0B1220),
                shape = RoundedCornerShape(18.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, Color(0x6600E5FF))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // Sekcja 1: Kamery, Układ TV i Zapis
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                touchHostPanel()
                                isHostCamSectionExpanded = !isHostCamSectionExpanded
                            },
                        color = Color(0xCC162238),
                        shape = RoundedCornerShape(12.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, Color(0x4400E5FF))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = tr("🎬 Cameras, Layout & Recording", "🎬 Kameras, Layout & Aufnahme", "🎬 Kamery, Układ i Zapis"),
                                color = Color(0xFF47ADD5),
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp
                            )
                            Text(
                                text = if (isHostCamSectionExpanded) "▾" else "▸",
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp
                            )
                        }
                    }

                    AnimatedVisibility(visible = isHostCamSectionExpanded) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            val pgLabel = when (activePage) {
                                0 -> "1–3"
                                1 -> "4–6"
                                else -> "7–9"
                            }
                            Button(
                                onClick = {
                                    touchHostPanel()
                                    val nextP = (activePage + 1) % 3
                                    activePage = nextP
                                    activePageRef.set(nextP)
                                },
                                modifier = Modifier.fillMaxWidth().height(50.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xE61E293B)),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text(
                                    text = tr("📄 Camera page: $pgLabel (Switch)", "📄 Kameraseite: $pgLabel (Wechseln)", "📄 Strona kamer: $pgLabel (Przełącz)"),
                                    color = Color(0xFFFFCC00),
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            val layoutLabel = when (currentTvLayoutMode) {
                                "grid" -> "🪟 Siatka 2x2"
                                "grid9" -> "🎛️ Siatka 3x3 (9)"
                                "columns" -> "⏸️ 3 Kolumny"
                                else -> "📺 Panorama"
                            }
                            Button(
                                onClick = {
                                    touchHostPanel()
                                    val next = when (tvLayoutMode.get()) {
                                        "columns" -> "grid"
                                        "grid" -> "grid9"
                                        "grid9" -> "panorama"
                                        else -> "columns"
                                    }
                                    tvLayoutMode.set(next)
                                    currentTvLayoutMode = next
                                },
                                modifier = Modifier.fillMaxWidth().height(50.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xE61E293B)),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text(
                                    text = tr("TV layout: $layoutLabel (Change)", "TV-Layout: $layoutLabel (Ändern)", "Układ TV: $layoutLabel (Zmień)"),
                                    color = Color(0xFF47ADD5),
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            Button(
                                onClick = {
                                    touchHostPanel()
                                    isHostAccordionOpen = false
                                    availableStorages = loopRecorder.getAvailableStorages()
                                    showStorageDialog = true
                                },
                                modifier = Modifier.fillMaxWidth().height(50.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (isLoopRecordingActive) Color(0xE62B1020) else Color(0xE61E293B)
                                ),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text(
                                    text = "💾 Pamięć / Nagrywanie MP4 (${if (isLoopRecordingActive) "REC" else tr("Pause", "Pause", "Pauza")})",
                                    color = if (isLoopRecordingActive) Color(0xFFFF6B81) else Color.White,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            Button(
                                onClick = {
                                    touchHostPanel()
                                    isAudioBroadcasting = !isAudioBroadcasting
                                },
                                modifier = Modifier.fillMaxWidth().height(50.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (isAudioBroadcasting) Color(0xE6064E3B) else Color(0xE61E293B)
                                ),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text(
                                    text = if (isAudioBroadcasting) tr("🔊 TV Audio ON", "🔊 TV-Audio EIN", "🔊 Audio TV WŁĄCZONE") else tr("🔇 TV Audio MUTED", "🔇 TV-Audio STUMM", "🔇 Audio TV WYCISZONE"),
                                    color = if (isAudioBroadcasting) Color(0xFF2CF59B) else Color.White,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            if (hasCameraHardware) {
                                Button(
                                    onClick = {
                                        touchHostPanel()
                                        isLocalCameraEnabled = !isLocalCameraEnabled
                                    },
                                    modifier = Modifier.fillMaxWidth().height(50.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (isLocalCameraEnabled) Color(0xE6064E3B) else Color(0xE61E293B)
                                    ),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Text(
                                        text = if (isLocalCameraEnabled) tr("📷 Host Camera Slot 3 (ON)", "📷 Host-Kamera Slot 3 (EIN)", "📷 Aparat Hosta Slot 3 (WŁ)") else tr("📷 Host Camera Slot 3 (OFF)", "📷 Host-Kamera Slot 3 (AUS)", "📷 Aparat Hosta Slot 3 (WYŁ)"),
                                        color = if (isLocalCameraEnabled) Color(0xFF2CF59B) else Color.White,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }

                            if (isLocalCameraEnabled) {
                                Button(
                                    onClick = {
                                        touchHostPanel()
                                        localCameraIsBack = !localCameraIsBack
                                    },
                                    modifier = Modifier.fillMaxWidth().height(50.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xE61E293B)),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Text(
                                        text = "🔄 Kamera Hosta: ${if (localCameraIsBack) "Tył ➔ Przód" else "Przód ➔ Tył"}",
                                        color = Color(0xFF47ADD5),
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }

                            Button(
                                onClick = {
                                    touchHostPanel()
                                    isManualUpsideDown = !isManualUpsideDown
                                },
                                modifier = Modifier.fillMaxWidth().height(50.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (isUpsideDown) Color(0xE6064E3B) else Color(0xE61E293B)
                                ),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text(
                                    text = if (isUpsideDown) tr("🚗 Ceiling Flip 180° (ON)", "🚗 Überkopf 180° (EIN)", "🚗 Tryb Podsufitka 180° (WŁ)") else tr("🚗 Ceiling Flip 180° (OFF)", "🚗 Überkopf 180° (AUS)", "🚗 Tryb Podsufitka 180° (WYŁ)"),
                                    color = if (isUpsideDown) Color(0xFF2CF59B) else Color.White,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            Button(
                                onClick = {
                                    touchHostPanel()
                                    hostBrightness = when {
                                        hostBrightness > 0.6f -> 0.40f
                                        hostBrightness > 0.25f -> 0.12f
                                        hostBrightness > 0.05f -> 0.01f
                                        else -> 1.0f
                                    }
                                },
                                modifier = Modifier.fillMaxWidth().height(50.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (hostBrightness <= 0.02f) Color(0xE67F1D1D) else Color(0xE61E293B)
                                ),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text(
                                    text = tr("☀️ Brightness (${(hostBrightness * 100).toInt()}%)", "☀️ Helligkeit (${(hostBrightness * 100).toInt()}%)", "☀️ Jasność ekranu (${(hostBrightness * 100).toInt()}%)"),
                                    color = Color(0xFFFFCC00),
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }

                    // Sekcja 2: Sieć, TV i Ustawienia
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                touchHostPanel()
                                isHostNetSectionExpanded = !isHostNetSectionExpanded
                            },
                        color = Color(0xCC162238),
                        shape = RoundedCornerShape(12.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, Color(0x4400FF66))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = tr("🌐 Network, TV & Settings", "🌐 Netzwerk, TV & Einstellungen", "🌐 Sieć, TV i Ustawienia"),
                                color = Color(0xFF2CF59B),
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp
                            )
                            Text(
                                text = if (isHostNetSectionExpanded) "▾" else "▸",
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp
                            )
                        }
                    }

                    AnimatedVisibility(visible = isHostNetSectionExpanded) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = {
                                    touchHostPanel()
                                    isHostAccordionOpen = false
                                    showBigTvDialog = true
                                },
                                modifier = Modifier.fillMaxWidth().height(50.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xE60D1B2A)),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text(
                                    text = "$modeIcon Adres Smart TV ($tvServerUrl)",
                                    color = modeColor,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            Button(
                                onClick = {
                                    touchHostPanel()
                                    isHostAccordionOpen = false
                                    showRadarDialog = true
                                },
                                modifier = Modifier.fillMaxWidth().height(50.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xE6064E3B)),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text(
                                    text = tr("🕸️ Mesh Chain Radar ($activeCameraCount/9)", "🕸️ Mesh-Kettenradar ($activeCameraCount/9)", "🕸️ Radar Łańcucha Mesh ($activeCameraCount/9)"),
                                    color = Color(0xFF2CF59B),
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            Button(
                                onClick = {
                                    touchHostPanel()
                                    isHostAccordionOpen = false
                                    showSettingsDialog = true
                                },
                                modifier = Modifier.fillMaxWidth().height(50.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xE61E293B)),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text(
                                    text = "⚙️ Ustawienia Studia & PIN",
                                    color = Color(0xFF47ADD5),
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }

                    Button(
                        onClick = {
                            isHostAccordionOpen = false
                            touchHostPanel()
                        },
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xE60F172A)),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(
                            text = tr("✕ Close menu (100% view)", "✕ Menü schließen (100% Ansicht)", "✕ Zamknij menu (podgląd 100%)"),
                            color = Color(0xFF47ADD5),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        // Dyskretny przycisk przywracania panelu na Hoście po ukryciu (5s)
        AnimatedVisibility(
            visible = !hostPanelVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 6.dp, end = 8.dp)
        ) {
            Surface(
                modifier = Modifier.tvFocusable(Color(0xFF47ADD5), 14.dp) {
                    touchHostPanel()
                },
                color = Color(0x990F172A),
                shape = RoundedCornerShape(14.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, Color(0x8800E5FF))
            ) {
                Text(
                    text = "☰ Panel",
                    color = Color(0xFF47ADD5),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                )
            }
        }

        // =========================================================
        // DIALOG ZARZĄDZANIA PAMIĘCIĄ I ZAPISEM W PĘTLI + GALERIA MP4
        // =========================================================
        if (showStorageDialog) {
            AlertDialog(
                onDismissRequest = { showStorageDialog = false },
                containerColor = Color(0xFF0F4267),
                title = {
                    Text(
                        text = tr("💾 Loop Recording (Internal & SD)", "💾 Loop-Aufnahme (Intern & SD)", "💾 Zapis w pętli (Pamięć & Karta SD)"),
                        color = Color(0xFF47ADD5),
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = { isLoopRecordingActive = !isLoopRecordingActive },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (isLoopRecordingActive) Color(0xFFE32934) else Color(0xFF2CF59B)
                            ),
                            modifier = Modifier.fillMaxWidth().tvFocusRing(Color.White, 10.dp),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text(
                                text = if (isLoopRecordingActive) tr("⏹ Stop loop recording", "⏹ Loop-Aufnahme stoppen", "⏹ Zatrzymaj zapis w pętli") else tr("🔴 Start continuous loop recording", "🔴 Dauer-Loop-Aufnahme starten", "🔴 Włącz ciągły zapis w pętli"),
                                color = if (isLoopRecordingActive) Color.White else Color.Black,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp
                            )
                        }
                        Button(
                            onClick = {
                                showStorageDialog = false
                                showGalleryDialog = true
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0065B1)),
                            modifier = Modifier.fillMaxWidth().tvFocusRing(Color(0xFF47ADD5), 10.dp),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text(
                                text = tr("🎬 MP4 Recordings Gallery (Play / Share)", "🎬 MP4-Galerie (Abspielen / Teilen)", "🎬 Galeria nagrań MP4 (Odtwórz / Udostępnij)"),
                                color = Color(0xFF47ADD5),
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp
                            )
                        }
                        Text(
                            text = tr("Choose storage for continuous 2-min MP4 segments with AAC audio. Oldest files are automatically recycled when full.", "Speicher für fortlaufende 2-Min-MP4-Segmente mit AAC-Audio wählen. Älteste Dateien werden automatisch überschrieben.", "Wybierz nośnik do ciągłego zapisu segmentów MP4 (2 min z audio AAC). Gdy pamięć się zapełni, najstarsze nagrania są automatycznie usuwane."),
                            fontSize = 11.sp,
                            color = Color(0xFF8EB1D6)
                        )
                        availableStorages.forEach { storage ->
                            val isSel = selectedStorage?.path == storage.path
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .tvFocusable(Color(0xFF47ADD5), 12.dp) {
                                        selectedStorage = storage
                                        showStorageDialog = false
                                    },
                                colors = CardDefaults.cardColors(
                                    containerColor = if (isSel) Color(0xFF0065B1) else Color(0xFF0F4267)
                                ),
                                border = CardDefaults.outlinedCardBorder().copy(
                                    brush = androidx.compose.ui.graphics.SolidColor(
                                        if (isSel) Color(0xFF47ADD5) else Color(0xFF2B3A4F)
                                    )
                                )
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Text(
                                        text = storage.name,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isSel) Color(0xFF47ADD5) else Color.White,
                                        fontSize = 13.sp
                                    )
                                    Text(
                                        text = "Wolne: ${String.format(Locale.US, "%.1f", storage.availableGb)} GB / Razem: ${String.format(Locale.US, "%.1f", storage.totalGb)} GB",
                                        color = Color(0xFF2CF59B),
                                        fontSize = 11.sp
                                    )
                                    Text(
                                        text = "Nagrania AddCam2: ${String.format(Locale.US, "%.2f", storage.usedGb)} GB",
                                        color = Color.LightGray,
                                        fontSize = 10.sp
                                    )
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = { showStorageDialog = false },
                        modifier = Modifier.tvFocusRing(Color(0xFF47ADD5), 8.dp)
                    ) {
                        Text(tr("Close", "Schließen", "Zamknij"), color = Color(0xFF47ADD5))
                    }
                }
            )
        }

        // =========================================================
        // DIALOG ZARZĄDZANIA SLOTEM / RĘCZNEGO DODAWANIA KAMER
        // =========================================================
        selectedChannelForOptions?.let { ch ->
            val chIndex = channels.indexOf(ch)
            val isDedicatedLocalSlot = (ch.id == 3 && isLocalCameraEnabled)
            AlertDialog(
                onDismissRequest = { selectedChannelForOptions = null },
                containerColor = Color(0xFF0F4267),
                title = {
                    Text(
                        text = tr("⚙️ Channel ${ch.id} Settings (${ch.deviceName})", "⚙️ Kanal ${ch.id} Einstellungen (${ch.deviceName})", "⚙️ Ustawienia Kanału ${ch.id} (${ch.deviceName})"),
                        color = Color(0xFFFFCC00),
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                },
                text = {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = when {
                                isDedicatedLocalSlot -> tr("Status: Active camera on this device (Host)", "Status: Aktive Kamera dieses Geräts (Host)", "Status: Aktywny aparat tego urządzenia (Host)")
                                ch.isConnected -> tr("Status: Connected (${ch.routePath.ifBlank { ch.ip }})", "Status: Verbunden (${ch.routePath.ifBlank { ch.ip }})", "Status: Połączono (${ch.routePath.ifBlank { ch.ip }})")
                                else -> tr("Status: Disconnected", "Status: Getrennt", "Status: Brak połączenia")
                            },
                            color = if (ch.isConnected) Color(0xFF2CF59B) else Color(0xFFE32934),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Spacer(modifier = Modifier.height(12.dp))

                        if (!isDedicatedLocalSlot) {
                            if (discoveredIps.isNotEmpty()) {
                                Text(
                                    text = "Wykryte kamery w sieci Wi-Fi:",
                                    color = Color(0xFF8EB1D6),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                discoveredIps.forEach { ip ->
                                    Button(
                                        onClick = {
                                            connectChannel(chIndex, ip)
                                            selectedChannelForOptions = null
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = Color(0x3300E5FF)),
                                        shape = RoundedCornerShape(8.dp),
                                        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp).tvFocusRing(Color(0xFF47ADD5), 8.dp)
                                    ) {
                                        Text(tr("📡 Connect to: $ip", "📡 Verbinden mit: $ip", "📡 Połącz z: $ip"), color = Color(0xFF47ADD5), fontSize = 13.sp)
                                    }
                                }
                                Spacer(modifier = Modifier.height(10.dp))
                            }

                            Text(
                                text = tr("Or enter camera IP manually:", "Oder Kamera-IP manuell eingeben:", "Lub wpisz adres IP kamery ręcznie:"),
                                color = Color(0xFF8EB1D6),
                                fontSize = 12.sp
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            OutlinedTextField(
                                value = manualIpInput,
                                onValueChange = { manualIpInput = it },
                                placeholder = { Text(tr("e.g. <host-ip>", "z. B. <host-ip>", "np. <ip-hosta>"), color = AcColors.TextMuted, fontSize = 13.sp) },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                                modifier = Modifier.fillMaxWidth(),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = Color(0xFF2CF59B),
                                    unfocusedBorderColor = Color(0xFF3B6BA5),
                                    focusedTextColor = Color.White,
                                    unfocusedTextColor = Color.White
                                )
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Button(
                                onClick = {
                                    val clean = manualIpInput.trim()
                                    if (clean.isNotEmpty()) {
                                        connectChannel(chIndex, clean)
                                        selectedChannelForOptions = null
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2CF59B)),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.fillMaxWidth().tvFocusRing(Color.White, 8.dp)
                            ) {
                                Text(tr("Connect to IP", "Mit IP verbinden", "Połącz z wpisanym IP"), color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            }
                        }

                        if (ch.id == 3 && hasCameraHardware) {
                            Spacer(modifier = Modifier.height(12.dp))
                            Button(
                                onClick = {
                                    isLocalCameraEnabled = !isLocalCameraEnabled
                                    selectedChannelForOptions = null
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (isLocalCameraEnabled) Color(0xFFE32934) else Color(0xFF47ADD5)
                                ),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.fillMaxWidth().tvFocusRing(Color.White, 8.dp)
                            ) {
                                Text(
                                    text = if (isLocalCameraEnabled) tr("📷 Disable Host camera (free Slot 3)", "📷 Host-Kamera aus (Slot 3 freigeben)", "📷 Wyłącz aparat Hosta (zwolnij Slot 3)") else tr("📷 Enable this phone's camera (Host)", "📷 Kamera dieses Telefons aktivieren (Host)", "📷 Włącz aparat tego telefonu (Host)"),
                                    color = Color.Black,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp
                                )
                            }
                        }

                        if (ch.isConnected && !isDedicatedLocalSlot) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Button(
                                onClick = {
                                    disconnectChannel(chIndex)
                                    selectedChannelForOptions = null
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0x33EF4444)),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.fillMaxWidth().tvFocusRing(Color(0xFFE32934), 8.dp)
                            ) {
                                Text(tr("❌ Disconnect channel", "❌ Kanal trennen", "❌ Rozłącz ten kanał"), color = Color(0xFFE32934), fontSize = 13.sp)
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = { selectedChannelForOptions = null },
                        modifier = Modifier.tvFocusRing(Color.White, 8.dp)
                    ) {
                        Text(tr("Close", "Schließen", "Zamknij"), color = Color.White)
                    }
                }
            )
        }

        // =========================================================
        // DUŻY PEŁNOEKRANOWY POP-UP ADRESU DLA TELEWIZORA SMART TV + PIN
        // =========================================================
        if (showBigTvDialog) {
            val clusterPin = AddCamPrefs.getClusterPin(context)
            val pinReq = AddCamPrefs.isPinRequired(context)
            val directTvUrl = if (pinReq) "$tvServerUrl/?pin=$clusterPin" else tvServerUrl
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xF5030712))
                    .clickable { showBigTvDialog = false }
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .verticalScroll(rememberScrollState())
                        .clip(RoundedCornerShape(24.dp))
                        .background(Color(0xFF0F4267))
                        .border(2.dp, Color(0xFF2CF59B), RoundedCornerShape(24.dp))
                        .padding(horizontal = 24.dp, vertical = 18.dp)
                ) {
                    Text(
                        text = tr("📺 TV CONNECTION (LG / SAMSUNG / BROWSER)", "📺 TV-VERBINDUNG (LG / SAMSUNG / BROWSER)", "📺 PODŁĄCZENIE TELEWIZORA (LG / SAMSUNG)"),
                        color = Color(0xFFFFCC00),
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = tr("Open in TV browser (port 8888 or 8080) or launch AddCamLGTV app:", "Im TV-Browser öffnen (Port 8888/8080) oder AddCamLGTV-App starten:", "Wpisz w przeglądarce telewizora (port 8888 lub 8080):"),
                        color = Color(0xFF8EB1D6),
                        fontSize = 12.sp
                    )
                    Spacer(modifier = Modifier.height(10.dp))

                    Surface(
                        color = Color(0xFF003254),
                        shape = RoundedCornerShape(16.dp),
                        border = androidx.compose.foundation.BorderStroke(2.dp, Color(0xFF47ADD5)),
                        modifier = Modifier.padding(4.dp)
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
                        ) {
                            Text(
                                text = tvServerUrl,
                                color = Color(0xFF2CF59B),
                                fontSize = 32.sp,
                                fontWeight = FontWeight.ExtraBold,
                                fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace
                            )
                            if (pinReq) {
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = "🔐 PIN do wpisania na TV: $clusterPin (lub $directTvUrl)",
                                    color = Color(0xFFFFCC00),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    val hotspotExtra = if (networkMode == HubNetworkMode.HUB_HOTSPOT) {
                        val creds = if (!hotspotSsid.isNullOrBlank()) {
                            "\n• Nazwa Wi-Fi (SSID): $hotspotSsid" +
                                (if (!hotspotPass.isNullOrBlank()) "\n• Hasło Wi-Fi: $hotspotPass" else "")
                        } else {
                            hotspotStatusNote?.let { "\n• Status: $it" } ?: ""
                        }
                        tr("• HUB phone broadcasts its own Wi-Fi + BLE GATT (zero-click pairing).$creds", "• HUB-Telefon sendet eigenes WLAN + BLE GATT (Zero-Click-Kopplung).$creds", "• Telefon HUB rozgłasza własną sieć Wi-Fi + Bluetooth GATT (auto-parowanie w aucie).$creds")
                    } else null

                    val (modeTitle, modeDesc, modeCardColor) = when (networkMode) {
                        HubNetworkMode.CELLULAR_SIM -> Triple(
                            "📶 AKTYWNY TRYB C: GSM / KARTA SIM W HUBIE",
                            tr("• HUB phone acts as Wi-Fi router / Relay.\n", "• HUB-Telefon arbeitet als WLAN-Router / Relay.\n", "• Telefon HUB działa jako router Wi-Fi / Relay.\n") +
                            (if (relayStatusText.isNotBlank()) "• Status Internet Relay: $relayStatusText\n" else "") +
                            tr("• Local Wi-Fi uses zero cellular data.", "• Lokales WLAN verbraucht keine mobilen Daten.", "• Lokalne Wi-Fi nie zużywa danych SIM."),
                            Color(0xFF2CF59B)
                        )
                        HubNetworkMode.HUB_HOTSPOT -> Triple(
                            "📡 AKTYWNY TRYB B: HOTSPOT HUBA + BLE AUTO-PAROWANIE",
                            hotspotExtra ?: tr("• HUB phone broadcasts its own Wi-Fi network and BLE GATT.", "• HUB-Telefon sendet eigenes WLAN und BLE GATT.", "• Telefon HUB rozgłasza własną sieć Wi-Fi i BLE GATT."),
                            Color(0xFFFFCC00)
                        )
                        HubNetworkMode.LOCAL_WIFI -> Triple(
                            tr("🌐 MODE A ACTIVE: LOCAL WI-FI + MESH CHAIN", "🌐 MODUS A AKTIV: LOKALES WLAN + MESH-KETTE", "🌐 AKTYWNY TRYB A: WSPÓLNA SIEĆ WI-FI + ŁAŃCUCH MESH"),
                            tr("• Cameras 1–9 connect automatically directly or via relay phones (port 59204).", "• Kameras 1–9 verbinden sich automatisch direkt oder über Relay-Telefone (Port 59204).", "• Kamery 1–9 automatycznie łączą się bezpośrednio lub przez sąsiednie telefony (port 59204)."),
                            Color(0xFF47ADD5)
                        )
                    }

                    Surface(
                        color = Color(0xFF0B192C),
                        shape = RoundedCornerShape(12.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, modeCardColor),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp)
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Text(text = modeTitle, color = modeCardColor, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(text = modeDesc, color = Color(0xFFD6E9FA), fontSize = 11.sp, lineHeight = 16.sp)
                            if (networkMode == HubNetworkMode.HUB_HOTSPOT || networkMode == HubNetworkMode.CELLULAR_SIM) {
                                Spacer(modifier = Modifier.height(6.dp))
                                OutlinedButton(
                                    onClick = {
                                        try {
                                            context.startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS).apply {
                                                flags = Intent.FLAG_ACTIVITY_NEW_TASK
                                            })
                                        } catch (_: Exception) {}
                                    },
                                    modifier = Modifier.tvFocusRing(modeCardColor, 8.dp)
                                ) {
                                    Text(tr("⚙️ Open Hotspot / Network Settings", "⚙️ Hotspot- / Netzwerkeinstellungen öffnen", "⚙️ Otwórz ustawienia Hotspotu / Sieci"), color = modeCardColor, fontSize = 11.sp)
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    Text(text = tr("Camera layout on TV screen:", "Kamera-Layout auf dem TV:", "Układ kamer na ekranie TV:"), color = Color(0xFFD6E9FA), fontSize = 12.sp)
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(
                            "grid" to "🪟 2x2",
                            "grid9" to "🎛️ 3x3 (9)",
                            "columns" to "⏸️ 3 Kol",
                            "panorama" to "📺 Panor"
                        ).forEach { (key, lbl) ->
                            Button(
                                onClick = {
                                    tvLayoutMode.set(key)
                                    currentTvLayoutMode = key
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (currentTvLayoutMode == key) Color(0xFF47ADD5) else Color(0xFF0D649E)
                                ),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text(lbl, color = if (currentTvLayoutMode == key) Color.Black else Color.White, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                showBigTvDialog = false
                                showRadarDialog = true
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0D649E)),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text(tr("🕸️ Chain Radar (${channels.count { it.isConnected }}/9)", "🕸️ Kettenradar (${channels.count { it.isConnected }}/9)", "🕸️ Radar Łańcucha (${channels.count { it.isConnected }}/9)"), color = Color(0xFF2CF59B), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                        Button(
                            onClick = { showBigTvDialog = false },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2CF59B)),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text(tr("✕ Close", "✕ Schließen", "✕ Zamknij"), color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                    }
                }
            }
        }

        if (showRadarDialog) {
            MeshRadarDialog(
                title = tr("9-Camera Mesh & BLE Radar", "9-Kamera-Mesh & BLE-Radar", "Radar Łańcucha 9 Kamer & BLE"),
                localIp = localIpState,
                clusterPin = AddCamPrefs.getClusterPin(context),
                blePeers = blePeers,
                meshNodes = meshNodes,
                channels = channels,
                relayStatus = relayStatusText,
                motionLog = motionLog,
                onDismiss = { showRadarDialog = false }
            )
        }

        if (showSettingsDialog) {
            ClusterSettingsDialog(
                onDismiss = { showSettingsDialog = false },
                onSettingsSaved = { settingsVersion++ }
            )
        }

        if (showGalleryDialog) {
            RecordingsGalleryDialog(
                loopRecorder = loopRecorder,
                storages = availableStorages,
                onDismiss = { showGalleryDialog = false },
                onFilesChanged = { availableStorages = loopRecorder.getAvailableStorages() }
            )
        }
    }
}

// =============================================================
// DUAL-CAMERA TILE: 4-KROKOWY CYKL DOTKNIĘĆ + ALARM RUCHU + SKOK MESH
// =============================================================
@Composable
fun DualCameraTile(
    channel: HostChannelState,
    primaryBitmap: Bitmap?,
    isGlobalFullscreen: Boolean,
    onTileClick: () -> Unit,
    onChannelHeaderClick: () -> Unit,
    onQuarter1Lock: () -> Unit,
    onQuarter4ToggleMute: () -> Unit,
    modifier: Modifier = Modifier
) {
    LaunchedEffect(channel.activeActionGlow) {
        if (channel.activeActionGlow != null) {
            delay(1200)
            channel.activeActionGlow = null
        }
    }

    val tileBorderWidth = when {
        channel.motionDetected -> 3.dp
        channel.isLocked -> 2.5.dp
        else -> 1.dp
    }
    val tileBorderColor = when {
        channel.motionDetected -> Color(0xFFE32934)
        channel.isLocked -> Color(0xFFFFCC00)
        else -> Color(0x3300E5FF)
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(2.dp)
            .background(Color(0xFF0F4267))
            .border(width = tileBorderWidth, color = tileBorderColor)
            .clipToBounds()
            .tvFocusable(Color(0xFF47ADD5), 4.dp) { onTileClick() }
    ) {
        if (primaryBitmap != null) {
            Image(
                bitmap = primaryBitmap.asImageBitmap(),
                contentDescription = if (channel.isBackCamera) tr("Back", "Rück", "Tył") else tr("Front", "Front", "Przód"),
                modifier = Modifier
                    .fillMaxSize()
                    .rotate(channel.rotationDegrees.toFloat()),
                contentScale = androidx.compose.ui.layout.ContentScale.Fit
            )
        } else {
            CameraTilePlaceholder(
                title = "${if (channel.isBackCamera) "📷 TYŁ" else "🤳 PRZÓD"} (Slot ${channel.id})",
                ip = channel.ip
            )
        }

        val hintText = if (isGlobalFullscreen) {
            if (channel.tileTapStep == 2) {
                "🔍 ${if (channel.isBackCamera) "📷 TYŁ" else "🤳 PRZÓD"} (100%) • Dotknij: 🔄 Kolejna kamera"
            } else {
                "🔍 ${if (channel.isBackCamera) "📷 TYŁ" else "🤳 PRZÓD"} (100%) • Dotknij: 🪟 Wróć"
            }
        } else {
            if (channel.tileTapStep == 0) {
                "${if (channel.isBackCamera) "📷 TYŁ" else "🤳 PRZÓD"} • Dotknij: 🔄 Przód"
            } else {
                "${if (channel.isBackCamera) "📷 TYŁ" else "🤳 PRZÓD"} • Dotknij: 🔍 Full"
            }
        }

        Surface(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = if (isGlobalFullscreen) 12.dp else 4.dp),
            color = Color(0xCC000000),
            shape = RoundedCornerShape(6.dp)
        ) {
            Text(
                text = hintText,
                color = if (isGlobalFullscreen) Color(0xFF47ADD5) else Color(0xFF2CF59B),
                fontSize = if (isGlobalFullscreen) 11.sp else 8.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }

        // Pasek informacyjny u góry kafelka (Nazwa, Skok Mesh / Ruch, Kłódka, Audio, Obrót)
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f, fill = false)
            ) {
                Surface(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .tvFocusable(Color(0xFFFFCC00), 6.dp) { onChannelHeaderClick() },
                    color = Color(0xCC000000),
                    shape = RoundedCornerShape(6.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, Color(0x44FFFFFF))
                ) {
                    Text(
                        text = "${channel.deviceName} • ${if (channel.isBackCamera) "📷" else "🤳"}",
                        color = Color.White,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                    )
                }
                if (channel.motionDetected) {
                    Spacer(modifier = Modifier.width(3.dp))
                    Surface(color = Color(0xFFE32934), shape = RoundedCornerShape(6.dp)) {
                        Text(
                            text = "🚨 RUCH",
                            color = Color.White,
                            fontSize = 8.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                        )
                    }
                } else if (channel.hopLevel > 1) {
                    Spacer(modifier = Modifier.width(3.dp))
                    Surface(color = Color(0xCCFFB800), shape = RoundedCornerShape(6.dp)) {
                        Text(
                            text = "🔗 Skok ${channel.hopLevel}",
                            color = Color.Black,
                            fontSize = 8.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                        )
                    }
                } else if (channel.routePath.contains("Relay")) {
                    Spacer(modifier = Modifier.width(3.dp))
                    Surface(color = Color(0xCC00FF66), shape = RoundedCornerShape(6.dp)) {
                        Text(
                            text = "🌍",
                            color = Color.Black,
                            fontSize = 8.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                        )
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    modifier = Modifier.tvFocusable(Color(0xFFFFCC00), 12.dp) { onQuarter1Lock() },
                    color = if (channel.isLocked) Color(0xFFFFCC00) else Color(0x99000000),
                    shape = CircleShape
                ) {
                    Text(
                        text = if (channel.isLocked) "🔒" else "🔓",
                        fontSize = 9.sp,
                        modifier = Modifier.padding(3.dp)
                    )
                }
                Spacer(modifier = Modifier.width(2.dp))
                Surface(
                    modifier = Modifier.tvFocusable(Color(0xFF2CF59B), 12.dp) { onQuarter4ToggleMute() },
                    color = if (channel.isMuted) Color(0x99000000) else Color(0xFF2CF59B),
                    shape = CircleShape
                ) {
                    Text(
                        text = if (channel.isMuted) "🔇" else "🔊",
                        fontSize = 9.sp,
                        modifier = Modifier.padding(3.dp)
                    )
                }
                Spacer(modifier = Modifier.width(2.dp))
                Surface(
                    modifier = Modifier.tvFocusable(Color(0xFF47ADD5), 6.dp) {
                        channel.rotationDegrees = (channel.rotationDegrees + 90) % 360
                        channel.activeActionGlow = tr("📐 Rot: ${channel.rotationDegrees}°", "📐 Dreh: ${channel.rotationDegrees}°", "📐 Obrót: ${channel.rotationDegrees}°")
                    },
                    color = if (channel.rotationDegrees != 0) Color(0xFF0088FF) else Color(0x99000000),
                    shape = RoundedCornerShape(6.dp)
                ) {
                    Text(
                        text = "📐${channel.rotationDegrees}°",
                        color = Color.White,
                        fontSize = 8.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = channel.activeActionGlow != null,
            modifier = Modifier.align(Alignment.Center)
        ) {
            Surface(
                color = Color(0xF20F172A),
                shape = RoundedCornerShape(12.dp),
                border = androidx.compose.foundation.BorderStroke(1.5.dp, Color(0xFF47ADD5))
            ) {
                Text(
                    text = channel.activeActionGlow ?: "",
                    color = Color(0xFF47ADD5),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }
    }
}

@Composable
fun CameraTilePlaceholder(title: String, ip: String) {
    Column(
        modifier = Modifier.fillMaxSize().padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(text = "📡", fontSize = 20.sp)
        Text(
            text = title,
            color = Color(0xFF8EB1D6),
            fontSize = 9.sp,
            textAlign = TextAlign.Center
        )
        if (ip.isNotEmpty()) {
            Text(text = ip, color = Color(0xFF47ADD5), fontSize = 8.sp)
        }
    }
}



