package com.example.addcam2

import android.content.Intent
import android.widget.MediaController
import android.widget.Toast
import android.widget.VideoView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class RecordedVideoItem(
    val file: File,
    val storageLabel: String,
    val sizeMb: Double,
    val modifiedMs: Long
) {
    val formattedDate: String
        get() = SimpleDateFormat("dd.MM.yyyy HH:mm:ss", Locale.getDefault()).format(Date(modifiedMs))
}

/**
 * Wbudowana galeria i odtwarzacz nagrań MP4 w aplikacji AddCam 2.
 */
@Composable
fun RecordingsGalleryDialog(
    loopRecorder: LoopRecorderManager,
    storages: List<StorageTarget>,
    onDismiss: () -> Unit,
    onFilesChanged: () -> Unit
) {
    val context = LocalContext.current
    var videos by remember { mutableStateOf<List<RecordedVideoItem>>(emptyList()) }
    var playingFile by remember { mutableStateOf<File?>(null) }

    fun reloadVideos() {
        val list = mutableListOf<RecordedVideoItem>()
        storages.forEach { st ->
            val files = st.path.listFiles { f -> f.isFile && f.name.endsWith(".mp4") && f.length() > 0L } ?: emptyArray()
            files.forEach { f ->
                list.add(
                    RecordedVideoItem(
                        file = f,
                        storageLabel = if (st.isRemovableSd) "SD" else tr("Internal", "Intern", "Pamięć"),
                        sizeMb = f.length() / (1024.0 * 1024.0),
                        modifiedMs = f.lastModified()
                    )
                )
            }
        }
        videos = list.sortedByDescending { it.modifiedMs }
    }

    LaunchedEffect(storages) {
        reloadVideos()
    }

    // Pełnoekranowy odtwarzacz MP4 wewnątrz aplikacji
    playingFile?.let { fileToPlay ->
        AlertDialog(
            onDismissRequest = { playingFile = null },
            containerColor = Color(0xFF003254),
            title = {
                Text(
                    text = "🎬 ${fileToPlay.name}",
                    color = Color(0xFF47ADD5),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(260.dp)
                        .background(Color.Black, RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    AndroidView(
                        factory = { ctx ->
                            VideoView(ctx).apply {
                                val mc = MediaController(ctx)
                                mc.setAnchorView(this)
                                setMediaController(mc)
                                setVideoPath(fileToPlay.absolutePath)
                                setOnPreparedListener { mp ->
                                    mp.isLooping = false
                                    start()
                                }
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { playingFile = null }) {
                    Text(tr("Close player", "Player schließen", "Zamknij odtwarzacz"), color = Color(0xFF2CF59B), fontWeight = FontWeight.Bold)
                }
            }
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF0F4267),
        title = {
            Text(
                text = tr("🎬 MP4 Recordings Gallery (${videos.size})", "🎬 MP4-Aufnahmegalerie (${videos.size})", "🎬 Galeria nagrań MP4 (${videos.size})"),
                color = Color(0xFF2CF59B),
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            if (videos.isEmpty()) {
                Text(
                    text = tr("No MP4 files saved yet. Enable loop recording or tap REC to capture video and audio.", "Noch keine MP4-Dateien gespeichert. Loop-Aufnahme aktivieren oder REC tippen.", "Brak zapisanych plików MP4. Włącz zapis w pętli lub przycisk REC, aby nagrywać obraz i dźwięk."),
                    color = Color(0xFF8EB1D6),
                    fontSize = 12.sp
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(340.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(videos, key = { it.file.absolutePath }) { item ->
                        Card(
                            colors = CardDefaults.cardColors(containerColor = Color(0xFF0D649E)),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text(
                                    text = item.file.name,
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.sp
                                )
                                Text(
                                    text = "${item.formattedDate} • ${String.format(Locale.US, "%.1f", item.sizeMb)} MB • ${item.storageLabel}",
                                    color = Color(0xFF8EB1D6),
                                    fontSize = 10.sp
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Button(
                                        onClick = { playingFile = item.file },
                                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF47ADD5)),
                                        modifier = Modifier.weight(1f),
                                        shape = RoundedCornerShape(8.dp)
                                    ) {
                                        Text(tr("▶ Play", "▶ Abspielen", "▶ Graj"), color = Color.Black, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                    }
                                    Button(
                                        onClick = {
                                            try {
                                                val uri = FileProvider.getUriForFile(
                                                    context,
                                                    "${context.packageName}.fileprovider",
                                                    item.file
                                                )
                                                val share = Intent(Intent.ACTION_SEND).apply {
                                                    type = "video/mp4"
                                                    putExtra(Intent.EXTRA_STREAM, uri)
                                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                                }
                                                context.startActivity(Intent.createChooser(share, tr("Share AddCam 2 recording", "AddCam 2 Aufnahme teilen", "Udostępnij nagranie AddCam 2")))
                                            } catch (e: Exception) {
                                                Toast.makeText(context, tr("Share error: ${e.message}", "Fehler beim Teilen: ${e.message}", "Błąd udostępniania: ${e.message}"), Toast.LENGTH_SHORT).show()
                                            }
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF3B6BA5)),
                                        shape = RoundedCornerShape(8.dp)
                                    ) {
                                        Text("📤", fontSize = 12.sp)
                                    }
                                    Button(
                                        onClick = {
                                            val ok = loopRecorder.publishToGallery(item.file)
                                            Toast.makeText(
                                                context,
                                                if (ok) tr("Saved to system Gallery (Movies/AddCam2)", "In Systemgalerie gespeichert (Movies/AddCam2)", "Zapisano w systemowej Galerii (Movies/AddCam2)") else tr("Failed to save to Gallery", "Speichern in Galerie fehlgeschlagen", "Nie udało się zapisać w Galerii"),
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0D649E)),
                                        shape = RoundedCornerShape(8.dp)
                                    ) {
                                        Text("🖼️", fontSize = 12.sp)
                                    }
                                    Button(
                                        onClick = {
                                            if (item.file.delete()) {
                                                reloadVideos()
                                                onFilesChanged()
                                            }
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE32934)),
                                        shape = RoundedCornerShape(8.dp)
                                    ) {
                                        Text("🗑️", fontSize = 12.sp)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Row {
                TextButton(onClick = { reloadVideos() }) {
                    Text(tr("🔄 Refresh", "🔄 Aktualisieren", "🔄 Odśwież"), color = Color(0xFF47ADD5))
                }
                Spacer(modifier = Modifier.width(6.dp))
                TextButton(onClick = onDismiss) {
                    Text(tr("Close", "Schließen", "Zamknij"), color = Color.White)
                }
            }
        }
    )
}
