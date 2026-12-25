package com.example.addcam2

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.MediaStore
import android.util.Log
import android.view.Surface
import androidx.core.content.ContextCompat
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Informacja o dostępnym nośniku pamięci (Pamięć wewnętrzna lub Karta SD).
 */
data class StorageTarget(
    val name: String,
    val path: File,
    val isRemovableSd: Boolean,
    val totalBytes: Long,
    val availableBytes: Long,
    val usedByAddCamBytes: Long
) {
    val totalGb: Double get() = totalBytes / (1024.0 * 1024.0 * 1024.0)
    val availableGb: Double get() = availableBytes / (1024.0 * 1024.0 * 1024.0)
    val usedGb: Double get() = usedByAddCamBytes / (1024.0 * 1024.0 * 1024.0)
}

/**
 * Inteligentny zarządca nagrywania w pętli (Circular Loop Recording).
 * Zapewnia ciągłe nagrywanie na Androidzie 12–17: gdy pamięć telefonu/karty SD
 * się zapełnia, automatycznie usuwa najstarsze pliki wideo, robiąc miejsce na nowe nagrania.
 */
class LoopRecorderManager(private val context: Context) {

    companion object {
        private const val TAG = "LoopRecorder"
        const val DEFAULT_MAX_STORAGE_GB = 10.0
        const val MIN_FREE_DISK_RESERVE_BYTES = 500L * 1024L * 1024L
    }

    fun getAvailableStorages(): List<StorageTarget> {
        val targets = mutableListOf<StorageTarget>()
        val mediaDirs = ContextCompat.getExternalFilesDirs(context, Environment.DIRECTORY_MOVIES)

        for ((index, dir) in mediaDirs.withIndex()) {
            if (dir != null && (dir.exists() || dir.mkdirs())) {
                val isSd = index > 0 || Environment.isExternalStorageRemovable(dir)
                val stat = StatFs(dir.path)
                val totalBytes = stat.totalBytes
                val availBytes = stat.availableBytes

                val recFolder = File(dir, "AddCam2_Recordings")
                if (!recFolder.exists()) {
                    recFolder.mkdirs()
                }

                val usedByApp = calculateFolderSize(recFolder)
                val label = if (isSd) tr("MicroSD Card (External)", "MicroSD-Karte (Extern)", "Karta MicroSD (Zewnętrzna)") else tr("Internal Phone Storage", "Interner Telefonspeicher", "Pamięć Wewnętrzna Telefonu")

                targets.add(
                    StorageTarget(
                        name = label,
                        path = recFolder,
                        isRemovableSd = isSd,
                        totalBytes = totalBytes,
                        availableBytes = availBytes,
                        usedByAddCamBytes = usedByApp
                    )
                )
            }
        }
        return targets
    }

    fun calculateFolderSize(folder: File): Long {
        var size = 0L
        val files = folder.listFiles() ?: return 0L
        for (f in files) {
            if (f.isFile) {
                size += f.length()
            }
        }
        return size
    }

    fun ensureStorageSpace(targetFolder: File, maxAllowedAddCamGb: Double = DEFAULT_MAX_STORAGE_GB): Boolean {
        if (!targetFolder.exists()) {
            targetFolder.mkdirs()
        }

        return try {
            val stat = StatFs(targetFolder.path)
            var freeBytes = stat.availableBytes
            val maxAllowedBytes = (maxAllowedAddCamGb * 1024.0 * 1024.0 * 1024.0).toLong()

            val videoFiles = (targetFolder.listFiles { f ->
                f.isFile && (f.name.endsWith(".mp4") || f.name.endsWith(".ts") || f.name.endsWith(".jpg"))
            } ?: emptyArray())
                .sortedBy { it.lastModified() }
                .toMutableList()

            var totalUsed = videoFiles.sumOf { it.length() }

            while (videoFiles.isNotEmpty() && (freeBytes < MIN_FREE_DISK_RESERVE_BYTES || totalUsed > maxAllowedBytes)) {
                val oldest = videoFiles.removeAt(0)
                val length = oldest.length()
                val name = oldest.name
                if (oldest.delete()) {
                    totalUsed -= length
                    freeBytes += length
                    Log.i(TAG, "Zapis w pętli: usunięto najstarszy plik: $name (zwolniono ${length / 1024 / 1024} MB)")
                }
            }
            true
        } catch (e: Exception) {
            Log.e(TAG, "Błąd podczas czyszczenia pętli zapisu: ${e.message}")
            false
        }
    }

    fun createNewSegmentFile(targetFolder: File, cameraId: String = "Cam1"): File {
        ensureStorageSpace(targetFolder)
        val timeStamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val fileName = "REC_${cameraId}_${timeStamp}.mp4"
        return File(targetFolder, fileName)
    }

    fun publishToGallery(sourceFile: File): Boolean {
        if (!sourceFile.exists() || sourceFile.length() <= 0L) return false
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return true
        return try {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, sourceFile.name)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/AddCam2")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return false
            resolver.openOutputStream(uri)?.use { out ->
                sourceFile.inputStream().use { inp -> inp.copyTo(out) }
            }
            values.clear()
            values.put(MediaStore.Video.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            true
        } catch (e: Exception) {
            Log.w(TAG, "Nie udało się skopiować nagrania do Galerii: ${e.message}")
            false
        }
    }
}

/**
 * Sprzętowy rejestrator MP4 (H.264 AVC + opcjonalne Audio AAC + wypalanie znaku czasu).
 * Bezpieczny wielowątkowo: wideo i audio mogą być karmione z osobnych korutyn.
 */
class Mp4SegmentRecorder(
    private val outputFile: File,
    private val width: Int = 1280,
    private val height: Int = 720,
    private val bitrate: Int = 2_000_000,
    private val fps: Int = 15,
    private val enableAudio: Boolean = true,
    private val watermarkTextProvider: (() -> String)? = null
) {
    companion object {
        private const val TAG = "Mp4SegmentRecorder"
        private const val AUDIO_SAMPLE_RATE = 44100
        private const val AUDIO_BITRATE = 64_000
    }

    private var videoCodec: MediaCodec? = null
    private var inputSurface: Surface? = null
    private var audioCodec: MediaCodec? = null
    private var muxer: MediaMuxer? = null

    private var videoTrackIndex = -1
    private var audioTrackIndex = -1
    private var videoFormatPending: MediaFormat? = null
    private var audioFormatPending: MediaFormat? = null
    private var muxerStarted = false
    @Volatile private var isActive = false
    private var audioInitialized = false

    private var startTimeNs = 0L
    private var lastVideoPtsUs = -1L
    private var lastAudioPtsUs = -1L

    private val videoLock = Any()
    private val audioLock = Any()
    private val muxerLock = Any()

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val wmBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(175, 5, 10, 20)
    }
    private val wmTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 22f
        isFakeBoldText = true
    }
    private val videoBufInfo = MediaCodec.BufferInfo()
    private val audioBufInfo = MediaCodec.BufferInfo()
    private val dateFmt = SimpleDateFormat("dd.MM.yyyy HH:mm:ss", Locale.getDefault())

    fun start(): Boolean {
        return try {
            outputFile.parentFile?.mkdirs()
            startTimeNs = System.nanoTime()

            val vFormat = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
                setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
            }
            val vc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
            vc.configure(vFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            inputSurface = vc.createInputSurface()
            vc.start()
            videoCodec = vc

            if (enableAudio) {
                try {
                    val aFormat = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, AUDIO_SAMPLE_RATE, 1).apply {
                        setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                        setInteger(MediaFormat.KEY_BIT_RATE, AUDIO_BITRATE)
                        setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16_384)
                    }
                    val ac = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
                    ac.configure(aFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
                    ac.start()
                    audioCodec = ac
                    audioInitialized = true
                } catch (ae: Exception) {
                    Log.w(TAG, "Audio AAC niedostępne, zapis tylko wideo: ${ae.message}")
                    audioInitialized = false
                }
            }

            muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            isActive = true

            // Wstępna cisza AAC, aby format ścieżki audio był gotowy przed startem MediaMuxera
            if (audioInitialized) {
                writeAudioPcm(ByteArray(2048), 2048)
            }
            true
        } catch (e: Exception) {
            Log.e(TAG, "Błąd startu enkoderu MP4: ${e.message}")
            stop()
            false
        }
    }

    fun writeBitmapFrame(bitmap: Bitmap) {
        if (!isActive || bitmap.isRecycled) return
        synchronized(videoLock) {
            if (!isActive || bitmap.isRecycled) return
            val surf = inputSurface ?: return
            try {
                val canvas: Canvas = surf.lockCanvas(null)
                try {
                    canvas.drawColor(Color.BLACK)
                    val scale = minOf(width.toFloat() / bitmap.width, height.toFloat() / bitmap.height)
                    val drawW = bitmap.width * scale
                    val drawH = bitmap.height * scale
                    val left = (width - drawW) / 2f
                    val top = (height - drawH) / 2f
                    canvas.drawBitmap(bitmap, null, RectF(left, top, left + drawW, top + drawH), paint)

                    val wmLabel = watermarkTextProvider?.invoke()
                    if (!wmLabel.isNullOrBlank()) {
                        val stamp = "🛡️ $wmLabel • ${dateFmt.format(Date())}"
                        val textW = wmTextPaint.measureText(stamp)
                        val padX = 14f
                        val boxTop = height - 42f
                        canvas.drawRoundRect(
                            12f,
                            boxTop,
                            (12f + textW + padX * 2).coerceAtMost(width - 12f),
                            height - 10f,
                            8f,
                            8f,
                            wmBgPaint
                        )
                        canvas.drawText(stamp, 12f + padX, height - 19f, wmTextPaint)
                    }
                } finally {
                    surf.unlockCanvasAndPost(canvas)
                }
                drainVideoEncoder(false)
            } catch (e: Exception) {
                Log.w(TAG, "Błąd zapisu klatki wideo MP4: ${e.message}")
            }
        }
    }

    fun writeAudioPcm(pcmBytes: ByteArray, length: Int) {
        if (!isActive || !audioInitialized || length <= 0) return
        synchronized(audioLock) {
            if (!isActive || !audioInitialized) return
            val ac = audioCodec ?: return
            try {
                var offset = 0
                while (offset < length) {
                    val inIdx = ac.dequeueInputBuffer(2_000L)
                    if (inIdx < 0) break
                    val inBuf = ac.getInputBuffer(inIdx) ?: break
                    inBuf.clear()
                    val toCopy = minOf(inBuf.remaining(), length - offset)
                    inBuf.put(pcmBytes, offset, toCopy)
                    val ptsUs = ((System.nanoTime() - startTimeNs) / 1000L).coerceAtLeast(lastAudioPtsUs + 1_000L)
                    lastAudioPtsUs = ptsUs
                    ac.queueInputBuffer(inIdx, 0, toCopy, ptsUs, 0)
                    offset += toCopy
                }
                drainAudioEncoder(false)
            } catch (e: Exception) {
                Log.w(TAG, "Błąd zapisu ramki AAC: ${e.message}")
            }
        }
    }

    private fun tryStartMuxerLocked() {
        if (muxerStarted) return
        val m = muxer ?: return
        val vFmt = videoFormatPending ?: return
        if (audioInitialized && audioFormatPending == null) return

        videoTrackIndex = m.addTrack(vFmt)
        if (audioInitialized && audioFormatPending != null) {
            audioTrackIndex = m.addTrack(audioFormatPending!!)
        }
        m.start()
        muxerStarted = true
    }

    private fun drainVideoEncoder(endOfStream: Boolean) {
        val vc = videoCodec ?: return
        val m = muxer ?: return
        if (endOfStream) {
            try { vc.signalEndOfInputStream() } catch (_: Exception) {}
        }
        val timeoutUs = if (endOfStream) 10_000L else 0L
        while (true) {
            val outIndex = try {
                vc.dequeueOutputBuffer(videoBufInfo, timeoutUs)
            } catch (_: Exception) {
                break
            }
            if (outIndex == MediaCodec.INFO_TRY_AGAIN_LATER) {
                if (!endOfStream) break
            } else if (outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                synchronized(muxerLock) {
                    videoFormatPending = vc.outputFormat
                    tryStartMuxerLocked()
                }
            } else if (outIndex >= 0) {
                val encodedData = vc.getOutputBuffer(outIndex)
                if (encodedData != null && (videoBufInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && videoBufInfo.size > 0) {
                    synchronized(muxerLock) {
                        if (muxerStarted && videoTrackIndex >= 0) {
                            encodedData.position(videoBufInfo.offset)
                            encodedData.limit(videoBufInfo.offset + videoBufInfo.size)
                            if (videoBufInfo.presentationTimeUs <= lastVideoPtsUs) {
                                videoBufInfo.presentationTimeUs = lastVideoPtsUs + 1_000L
                            }
                            lastVideoPtsUs = videoBufInfo.presentationTimeUs
                            m.writeSampleData(videoTrackIndex, encodedData, videoBufInfo)
                        }
                    }
                }
                vc.releaseOutputBuffer(outIndex, false)
                if ((videoBufInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
            }
        }
    }

    private fun drainAudioEncoder(endOfStream: Boolean) {
        val ac = audioCodec ?: return
        val m = muxer ?: return
        if (endOfStream) {
            try {
                val idx = ac.dequeueInputBuffer(5_000L)
                if (idx >= 0) {
                    val pts = (lastAudioPtsUs + 1_000L).coerceAtLeast(0L)
                    ac.queueInputBuffer(idx, 0, 0, pts, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                }
            } catch (_: Exception) {}
        }
        val timeoutUs = if (endOfStream) 5_000L else 0L
        while (true) {
            val outIndex = try {
                ac.dequeueOutputBuffer(audioBufInfo, timeoutUs)
            } catch (_: Exception) {
                break
            }
            if (outIndex == MediaCodec.INFO_TRY_AGAIN_LATER) {
                if (!endOfStream) break
            } else if (outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                synchronized(muxerLock) {
                    audioFormatPending = ac.outputFormat
                    tryStartMuxerLocked()
                }
            } else if (outIndex >= 0) {
                val encodedData = ac.getOutputBuffer(outIndex)
                if (encodedData != null && (audioBufInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && audioBufInfo.size > 0) {
                    synchronized(muxerLock) {
                        if (muxerStarted && audioTrackIndex >= 0) {
                            encodedData.position(audioBufInfo.offset)
                            encodedData.limit(audioBufInfo.offset + audioBufInfo.size)
                            m.writeSampleData(audioTrackIndex, encodedData, audioBufInfo)
                        }
                    }
                }
                ac.releaseOutputBuffer(outIndex, false)
                if ((audioBufInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
            }
        }
    }

    fun stop() {
        if (!isActive && videoCodec == null && muxer == null) return
        isActive = false
        synchronized(videoLock) {
            try { drainVideoEncoder(true) } catch (_: Exception) {}
            try { videoCodec?.stop() } catch (_: Exception) {}
            try { videoCodec?.release() } catch (_: Exception) {}
            try { inputSurface?.release() } catch (_: Exception) {}
            videoCodec = null
            inputSurface = null
        }
        synchronized(audioLock) {
            try { if (audioInitialized) drainAudioEncoder(true) } catch (_: Exception) {}
            try { audioCodec?.stop() } catch (_: Exception) {}
            try { audioCodec?.release() } catch (_: Exception) {}
            audioCodec = null
            audioInitialized = false
        }
        synchronized(muxerLock) {
            try { if (muxerStarted) muxer?.stop() } catch (_: Exception) {}
            try { muxer?.release() } catch (_: Exception) {}
            muxer = null
            muxerStarted = false
            videoTrackIndex = -1
            audioTrackIndex = -1
            videoFormatPending = null
            audioFormatPending = null
            lastVideoPtsUs = -1L
            lastAudioPtsUs = -1L
        }
    }
}
