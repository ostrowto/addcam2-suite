package com.example.addcam2

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Dialog Ustawień Klastra:
 * - PIN bezpieczeństwa i szyfrowanie AES-GCM
 * - Auto-parowanie przez Bluetooth w aucie (Zero-Click)
 * - Znak czasu (Watermark) na nagraniach MP4
 * - Detekcja ruchu i nagrywanie po ruchu
 * - Internet Relay (Opcja C GSM/LTE przez CGNAT)
 * - Auto-start po restarcie oraz wyłączenie optymalizacji baterii
 */
@SuppressLint("BatteryLife")
@Composable
fun ClusterSettingsDialog(
    onDismiss: () -> Unit,
    onSettingsSaved: () -> Unit = {}
) {
    val context = LocalContext.current

    var pin by remember { mutableStateOf(AddCamPrefs.getClusterPin(context)) }
    var pinRequired by remember { mutableStateOf(AddCamPrefs.isPinRequired(context)) }
    var autoPairBle by remember { mutableStateOf(AddCamPrefs.isAutoPairBleEnabled(context)) }
    var encryptFrames by remember { mutableStateOf(AddCamPrefs.isEncryptFramesEnabled(context)) }
    var watermarkEnabled by remember { mutableStateOf(AddCamPrefs.isWatermarkEnabled(context)) }
    var motionEnabled by remember { mutableStateOf(AddCamPrefs.isMotionEnabled(context)) }
    var motionSound by remember { mutableStateOf(AddCamPrefs.isMotionSoundEnabled(context)) }
    var motionOnlyRec by remember { mutableStateOf(AddCamPrefs.isMotionOnlyRecording(context)) }
    var motionSens by remember { mutableIntStateOf(AddCamPrefs.getMotionSensitivity(context)) }
    var relayUrl by remember { mutableStateOf(AddCamPrefs.getRelayUrl(context)) }
    var relayRoom by remember { mutableStateOf(AddCamPrefs.getRelayRoom(context)) }
    var autoBootMode by remember { mutableStateOf(AddCamPrefs.getAutoBootMode(context)) }

    val pm = remember { context.getSystemService(PowerManager::class.java) }
    val isBatteryExempt = remember {
        pm?.isIgnoringBatteryOptimizations(context.packageName) ?: true
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF09568D),
        title = {
            Text(
                text = tr("⚙️ Cluster, Security & Network Settings", "⚙️ Cluster-, Sicherheits- & Netzwerkeinstellungen", "⚙️ Ustawienia Klastra, Bezpieczeństwa i Sieci"),
                color = Color(0xFF47ADD5),
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // 0. Language Switcher (EN | DE | PL)
                Card(
                    colors = CardDefaults.cardColors(containerColor = AcColors.Well),
                    border = BorderStroke(1.dp, AcColors.Border)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(tr("🌐 Language", "🌐 Sprache", "🌐 Język"), color = AcColors.TextPrimary, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        LanguageSelectorPill(
                            currentLang = AddCamI18n.currentLang,
                            onSelect = { AddCamI18n.setLanguage(context, it) }
                        )
                    }
                }

                // 1. Bezpieczeństwo & Auto-Parowanie BLE
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF0F4267)),
                    border = BorderStroke(1.dp, Color(0xFF47ADD5))
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(tr("🔐 Security & BLE Auto-Pairing", "🔐 Sicherheit & BLE-Auto-Pairing", "🔐 Bezpieczeństwo i Auto-Parowanie BLE"), color = Color(0xFF47ADD5), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        OutlinedTextField(
                            value = pin,
                            onValueChange = { if (it.length <= 6) pin = it.filter { ch -> ch.isDigit() } },
                            label = { Text(tr("6-digit cluster PIN (TV & Cameras)", "6-stellige Cluster-PIN (TV & Kameras)", "6-cyfrowy PIN klastra (TV & Kamery)"), fontSize = 11.sp) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = Color(0xFF2CF59B),
                                unfocusedTextColor = Color.White,
                                focusedBorderColor = Color(0xFF2CF59B),
                                unfocusedBorderColor = Color(0xFF3B6BA5)
                            ),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                            Text(tr("Require PIN on TV and control channel", "PIN auf TV und Steuerkanal erforderlich", "Wymagaj PIN na TV i kanale sterowania"), color = Color.White, fontSize = 11.sp, modifier = Modifier.weight(1f))
                            Switch(checked = pinRequired, onCheckedChange = { pinRequired = it })
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                            Text(tr("Auto-pair via Bluetooth in vehicle (zero-click)", "Auto-Kopplung per Bluetooth im Auto (Zero-Click)", "Auto-parowanie w aucie przez Bluetooth (bez klikania)"), color = Color(0xFF2CF59B), fontSize = 11.sp, modifier = Modifier.weight(1f))
                            Switch(checked = autoPairBle, onCheckedChange = { autoPairBle = it })
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                            Text(tr("AES-128-GCM frame encryption (optional)", "AES-128-GCM-Frame-Verschlüsselung (optional)", "Szyfrowanie klatek AES-128-GCM (opcjonalne)"), color = Color.LightGray, fontSize = 11.sp, modifier = Modifier.weight(1f))
                            Switch(checked = encryptFrames, onCheckedChange = { encryptFrames = it })
                        }
                    }
                }

                // 2. Detekcja ruchu i Nagrywanie MP4
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF0F4267)),
                    border = BorderStroke(1.dp, Color(0xFFFFCC00))
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(tr("🚨 Motion Detection & MP4 Timestamp", "🚨 Bewegungserkennung & MP4-Zeitstempel", "🚨 Detekcja Ruchu & Wypalanie Czasu MP4"), color = Color(0xFFFFCC00), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                            Text(tr("Detect motion on camera tiles", "Bewegung auf Kamerakacheln erkennen", "Wykrywanie ruchu na kafelkach"), color = Color.White, fontSize = 11.sp, modifier = Modifier.weight(1f))
                            Switch(checked = motionEnabled, onCheckedChange = { motionEnabled = it })
                        }
                        if (motionEnabled) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                                Text(tr("Motion sensitivity: $motionSens / 10", "Bewegungsempfindlichkeit: $motionSens / 10", "Czułość ruchu: $motionSens / 10"), color = Color(0xFFFFCC00), fontSize = 11.sp)
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    OutlinedButton(onClick = { if (motionSens > 1) motionSens-- }) { Text("-", color = Color.White) }
                                    OutlinedButton(onClick = { if (motionSens < 10) motionSens++ }) { Text("+", color = Color.White) }
                                }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                                Text(tr("Audio alert on motion detection", "Akustischer Alarm bei Bewegung", "Sygnał dźwiękowy przy wykryciu ruchu"), color = Color.LightGray, fontSize = 11.sp, modifier = Modifier.weight(1f))
                                Switch(checked = motionSound, onCheckedChange = { motionSound = it })
                            }
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                                Text(tr("Record MP4 only on motion", "MP4 nur bei Bewegung aufnehmen", "Nagrywaj MP4 tylko podczas ruchu"), color = Color.LightGray, fontSize = 11.sp, modifier = Modifier.weight(1f))
                                Switch(checked = motionOnlyRec, onCheckedChange = { motionOnlyRec = it })
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                            Text(tr("Burn date, time & hop onto MP4 video", "Datum, Zeit & Hop in MP4-Video einbrennen", "Wypalaj datę, czas i skok na wideo MP4"), color = Color(0xFF47ADD5), fontSize = 11.sp, modifier = Modifier.weight(1f))
                            Switch(checked = watermarkEnabled, onCheckedChange = { watermarkEnabled = it })
                        }
                    }
                }

                // 3. Opcja C: Internet Relay (przez LTE/5G i NAT)
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF09568D)),
                    border = BorderStroke(1.dp, Color(0xFF2CF59B))
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(tr("🌍 Internet Relay for Mode C (LTE/5G outside Wi-Fi)", "🌍 Internet-Relay für Modus C (LTE/5G außerhalb WLAN)", "🌍 Internet Relay dla Opcji C (GSM/LTE poza Wi-Fi)"), color = Color(0xFF2CF59B), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        Text(
                            text = tr("Optional WebSocket server URL (e.g. wss://relay.example.com:8443) to link cameras on separate SIM cards over the internet.", "Optionale WebSocket-URL (z. B. wss://relay.example.com:8443) zur Verbindung von Kameras mit separaten SIM-Karten über das Internet.", "Opcjonalny adres serwera WebSocket (np. wss://relay.example.com:8443) pozwalający połączyć kamery na osobnych kartach SIM przez Internet."),
                            color = Color(0xFF8EB1D6),
                            fontSize = 10.sp
                        )
                        OutlinedTextField(
                            value = relayUrl,
                            onValueChange = { relayUrl = it },
                            placeholder = { Text(tr("wss://... (optional)", "wss://... (optional)", "wss://... (opcjonalnie)"), color = Color.Gray, fontSize = 11.sp) },
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White,
                                focusedBorderColor = Color(0xFF2CF59B),
                                unfocusedBorderColor = Color(0xFF3B6BA5)
                            ),
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = relayRoom,
                            onValueChange = { relayRoom = it },
                            label = { Text(tr("Relay room code", "Relay-Raumcode", "Kod pokoju Relay"), fontSize = 11.sp) },
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White,
                                focusedBorderColor = Color(0xFF2CF59B),
                                unfocusedBorderColor = Color(0xFF3B6BA5)
                            ),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                // 4. Auto-start po restarcie & Bateria
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF0065B1)),
                    border = BorderStroke(1.dp, Color(0xFF8EB1D6))
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(tr("⚡ Auto-Start on Boot & Continuous Mode", "⚡ Auto-Start nach Neustart & Dauerbetrieb", "⚡ Auto-Start po restarcie & Praca ciągła"), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                            listOf("NONE" to tr("Off", "Aus", "Wył."), "TRANSMITTER" to tr("📷 Camera", "📷 Kamera", "📷 Kamera"), "HOST" to "HOST").forEach { (key, label) ->
                                val selected = autoBootMode == key
                                val fg = if (selected) Color(0xFF003254) else Color.White
                                Button(
                                    onClick = { autoBootMode = key },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (selected) Color(0xFFFFCC00) else Color(0xFF0D649E)
                                    ),
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    if (key == "HOST") {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            HostCrownIcon(
                                                size = 13.dp,
                                                tint = if (selected) Color(0xFF003254) else Color(0xFFFFCC00)
                                            )
                                            Text(label, color = fg, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                        }
                                    } else {
                                        Text(label, color = fg, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                        if (!isBatteryExempt && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                            Button(
                                onClick = {
                                    try {
                                        val i = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                                            data = Uri.parse("package:${context.packageName}")
                                            flags = Intent.FLAG_ACTIVITY_NEW_TASK
                                        }
                                        context.startActivity(i)
                                    } catch (_: Exception) {
                                        try {
                                            context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                                        } catch (_: Exception) {}
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF47ADD5)),
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text(tr("🔋 Disable battery optimization (recommended)", "🔋 Akkuoptimierung deaktivieren (empfohlen)", "🔋 Wyłącz usypianie baterii (zalecane)"), color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                            }
                        } else {
                            Text(tr("✅ Battery optimization disabled (uninterrupted)", "✅ Akkuoptimierung aus (unterbrechungsfrei)", "✅ Oszczędzanie baterii wyłączone (praca bez przerw)"), color = Color(0xFF2CF59B), fontSize = 11.sp)
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val cleanPin = pin.filter { it.isDigit() }.padStart(6, '0').take(6)
                    AddCamPrefs.setClusterPin(context, cleanPin)
                    AddCamPrefs.setPinRequired(context, pinRequired)
                    AddCamPrefs.setAutoPairBleEnabled(context, autoPairBle)
                    AddCamPrefs.setEncryptFramesEnabled(context, encryptFrames)
                    AddCamPrefs.setWatermarkEnabled(context, watermarkEnabled)
                    AddCamPrefs.setMotionEnabled(context, motionEnabled)
                    AddCamPrefs.setMotionSensitivity(context, motionSens)
                    AddCamPrefs.setMotionSoundEnabled(context, motionSound)
                    AddCamPrefs.setMotionOnlyRecording(context, motionOnlyRec)
                    AddCamPrefs.setRelayUrl(context, relayUrl)
                    AddCamPrefs.setRelayRoom(context, relayRoom)
                    AddCamPrefs.setAutoBootMode(context, autoBootMode)
                    Toast.makeText(context, tr("Cluster settings saved", "Clustereinstellungen gespeichert", "Zapisano ustawienia klastra"), Toast.LENGTH_SHORT).show()
                    onSettingsSaved()
                    onDismiss()
                },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2CF59B))
            ) {
                Text(tr("Save", "Speichern", "Zapisz"), color = Color.Black, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(tr("Cancel", "Abbrechen", "Anuluj"), color = Color.Gray)
            }
        }
    )
}

/**
 * Dialog Radaru i Mapy Łańcucha Mesh (1–9 kamer):
 * Pokazuje dokładnie, które urządzenia się widzą (Bluetooth + Wi-Fi + Relay),
 * jaki mają sygnał dBm, opóźnienie ping oraz potwierdzenie nadawania/odbioru.
 */
@Composable
fun MeshRadarDialog(
    title: String,
    localIp: String,
    clusterPin: String,
    blePeers: List<BlePairedPeer>,
    meshNodes: List<MeshNodeInfo>,
    channels: List<HostChannelState>? = null,
    chainStatus: ChainNodeStatus? = null,
    relayStatus: String = "",
    motionLog: List<MotionEventEntry> = emptyList(),
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF09568D),
        title = {
            Text(
                text = "🕸️ $title",
                color = Color(0xFF47ADD5),
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(410.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = tr("This device IP: $localIp • Cluster PIN: $clusterPin", "Geräte-IP: $localIp • Cluster-PIN: $clusterPin", "IP tego urządzenia: $localIp • PIN klastra: $clusterPin"),
                    color = Color(0xFFFFCC00),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
                if (relayStatus.isNotBlank()) {
                    Text(text = "🌍 $relayStatus", color = Color(0xFF2CF59B), fontSize = 11.sp)
                }

                chainStatus?.let { st ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF09568D)),
                        border = BorderStroke(1.dp, if (st.hopLevel > 0) Color(0xFF2CF59B) else Color(0xFFE32934))
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(tr("📡 Connection status of this phone:", "📡 Verbindungsstatus dieses Telefons:", "📡 Status połączenia tego telefonu:"), color = Color(0xFF47ADD5), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            Text(tr("• Route: ${st.roleLabel}", "• Route: ${st.roleLabel}", "• Trasa: ${st.roleLabel}"), color = Color.White, fontSize = 11.sp)
                            Text(
                                "• Wi-Fi RSSI: ${st.wifiRssiDbm} dBm • Ping: ${if (st.hubPingMs >= 0) "${st.hubPingMs} ms" else "Brak"} • TX: ${st.txFps} FPS",
                                color = Color(0xFF2CF59B),
                                fontSize = 11.sp
                            )
                            if (st.forwardingCount > 0) {
                                Text(tr("• Relaying streams from ${st.forwardingCount} phones!", "• Leitet Streams von ${st.forwardingCount} Telefonen weiter!", "• Przekazuje dalej strumienie z ${st.forwardingCount} telefonów!"), color = Color(0xFFFFCC00), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                            st.warningMessage?.let { w ->
                                Text(w, color = Color(0xFFFF6B81), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                // Sparowane przez Bluetooth w aucie
                Text(tr("🔵 Paired via Bluetooth GATT (${blePeers.size}):", "🔵 Gekoppelt über Bluetooth GATT (${blePeers.size}):", "🔵 Sparowane przez Bluetooth GATT (${blePeers.size}):"), color = Color(0xFF47ADD5), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                if (blePeers.isEmpty()) {
                    Text(tr("• No active BLE beacons (devices can pair via Wi-Fi / UDP)", "• Keine aktiven BLE-Beacons (Kopplung via WLAN / UDP möglich)", "• Brak aktywnych potwierdzeń BLE (urządzenia mogą parować się po Wi-Fi / UDP)"), color = Color.Gray, fontSize = 10.sp)
                } else {
                    blePeers.forEach { p ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(Color(0xFF47ADD5)))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("${p.deviceName} (${p.ipAddress.ifBlank { p.address }}) • ${p.rssi} dBm", color = Color.White, fontSize = 11.sp)
                        }
                    }
                }

                // Aktywne sloty 1..9 na Hoście
                if (!channels.isNullOrEmpty()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(tr("📹 Active camera chain (Slots 1–9):", "📹 Aktive Kamerakette (Slots 1–9):", "📹 Łańcuch aktywnych kamer (Sloty 1–9):"), color = Color(0xFF2CF59B), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    channels.forEach { ch ->
                        val dotColor = if (ch.isConnected) Color(0xFF2CF59B) else Color(0xFF3B6BA5)
                        Card(
                            colors = CardDefaults.cardColors(containerColor = Color(0xFF0F4267)),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                    Box(modifier = Modifier.size(9.dp).clip(CircleShape).background(dotColor))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Column {
                                        Text(
                                            text = "Slot ${ch.id}: ${ch.deviceName}",
                                            color = if (ch.isConnected) Color.White else Color.Gray,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 11.sp
                                        )
                                        Text(
                                            text = if (ch.isConnected) {
                                                "Skok ${ch.hopLevel} • ${ch.routePath.ifBlank { ch.ip.ifBlank { "Lokalna" } }}"
                                            } else {
                                                tr("Waiting for camera...", "Warte auf Kamera...", "Oczekuje na kamerę...")
                                            },
                                            color = if (ch.hopLevel > 1) Color(0xFFFFCC00) else Color(0xFF8EB1D6),
                                            fontSize = 10.sp
                                        )
                                    }
                                }
                                if (ch.isConnected) {
                                    Text(
                                        text = "🔋${ch.battery}%",
                                        color = Color(0xFF47ADD5),
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }

                // Widoczne węzły z Beaconów Mesh v2
                if (meshNodes.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(tr("📡 Nearby phones detected (${meshNodes.size}):", "📡 Erkannte Nachbargeräte (${meshNodes.size}):", "📡 Widoczne sąsiednie telefony w eterze (${meshNodes.size}):"), color = Color(0xFFFFCC00), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    meshNodes.forEach { n ->
                        Text(
                            text = "• ${n.deviceName} (${n.ipAddress}) • Skok ${n.hopLevel} • ${n.signalStrengthDbm} dBm • ${n.fps} FPS • 🔋${n.batteryPercent}%",
                            color = Color.LightGray,
                            fontSize = 10.sp
                        )
                    }
                }

                // Historia alertów ruchu
                if (motionLog.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(tr("🚨 Recent motion events:", "🚨 Letzte Bewegungsereignisse:", "🚨 Ostatnie wykrycia ruchu:"), color = Color(0xFFFF6B81), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    motionLog.take(8).forEach { ev ->
                        Text(
                            text = "• [${ev.formattedTime}] ${ev.cameraName} (${String.format(java.util.Locale.US, "%.1f", ev.scorePercent)}%)",
                            color = Color(0xFFFCA5A5),
                            fontSize = 10.sp
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF47ADD5))
            ) {
                Text(tr("Close", "Schließen", "Zamknij"), color = Color.Black, fontWeight = FontWeight.Bold)
            }
        }
    )
}
