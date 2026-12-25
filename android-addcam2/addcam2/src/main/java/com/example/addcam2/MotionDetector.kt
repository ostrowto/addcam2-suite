package com.example.addcam2

import android.graphics.Bitmap
import android.media.AudioManager
import android.media.ToneGenerator
import android.util.Log
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

data class MotionEventEntry(
    val channelId: Int,
    val cameraName: String,
    val timestampMs: Long,
    val scorePercent: Float
) {
    val formattedTime: String
        get() = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(timestampMs))
}

data class MotionAnalysisResult(
    val detected: Boolean,
    val scorePercent: Float
)

/**
 * Szybki detektor ruchu dla strumieni wielokamerowych (siatka luminancji 32x18).
 * Ignoruje drobne migotanie i zmiany oświetlenia po przełączeniu obiektywu.
 */
class MotionDetector {
    companion object {
        private const val TAG = "MotionDetector"
        private const val GRID_W = 32
        private const val GRID_H = 18
        private const val COOLDOWN_MS = 2500L
    }

    private val prevGrids = ConcurrentHashMap<Int, IntArray>()
    private val lastSoundTime = ConcurrentHashMap<Int, Long>()
    private val suppressUntil = ConcurrentHashMap<Int, Long>()
    private var toneGenerator: ToneGenerator? = null

    fun resetChannel(channelId: Int, suppressMs: Long = 1500L) {
        prevGrids.remove(channelId)
        suppressUntil[channelId] = System.currentTimeMillis() + suppressMs
    }

    fun analyze(
        channelId: Int,
        bitmap: Bitmap,
        sensitivity: Int = 6
    ): MotionAnalysisResult {
        if (bitmap.isRecycled || bitmap.width < GRID_W || bitmap.height < GRID_H) {
            return MotionAnalysisResult(false, 0f)
        }
        val now = System.currentTimeMillis()
        if (now < (suppressUntil[channelId] ?: 0L)) {
            return MotionAnalysisResult(false, 0f)
        }

        val current = IntArray(GRID_W * GRID_H)
        val stepX = (bitmap.width / GRID_W).coerceAtLeast(1)
        val stepY = (bitmap.height / GRID_H).coerceAtLeast(1)

        var idx = 0
        for (gy in 0 until GRID_H) {
            val py = (gy * stepY + stepY / 2).coerceAtMost(bitmap.height - 1)
            for (gx in 0 until GRID_W) {
                val px = (gx * stepX + stepX / 2).coerceAtMost(bitmap.width - 1)
                val c = bitmap.getPixel(px, py)
                val r = (c shr 16) and 0xFF
                val g = (c shr 8) and 0xFF
                val b = c and 0xFF
                current[idx++] = (r * 30 + g * 59 + b * 11) / 100
            }
        }

        val prev = prevGrids.put(channelId, current)
        if (prev == null) {
            return MotionAnalysisResult(false, 0f)
        }

        // Czułość 1..10 -> próg różnicy luminancji (od ~44 do ~12) i % zmienionych komórek
        val sens = sensitivity.coerceIn(1, 10)
        val pixelThreshold = 48 - sens * 3
        val requiredChangedPct = (14f - sens * 1.0f).coerceAtLeast(2.5f)

        var changedCells = 0
        for (i in current.indices) {
            if (abs(current[i] - prev[i]) > pixelThreshold) {
                changedCells++
            }
        }

        val scorePct = (changedCells * 100f) / current.size
        if (scorePct > 85f) {
            suppressUntil[channelId] = now + 800L
            return MotionAnalysisResult(false, scorePct)
        }

        val detected = scorePct >= requiredChangedPct
        return MotionAnalysisResult(detected, scorePct)
    }

    fun shouldPlaySound(channelId: Int): Boolean {
        val now = System.currentTimeMillis()
        val last = lastSoundTime[channelId] ?: 0L
        return if (now - last >= COOLDOWN_MS) {
            lastSoundTime[channelId] = now
            true
        } else {
            false
        }
    }

    fun playAlertBeep() {
        try {
            if (toneGenerator == null) {
                toneGenerator = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 70)
            }
            toneGenerator?.startTone(ToneGenerator.TONE_PROP_BEEP2, 160)
        } catch (e: Exception) {
            Log.w(TAG, "Beep error: ${e.message}")
        }
    }

    fun release() {
        try {
            toneGenerator?.release()
        } catch (_: Exception) {}
        toneGenerator = null
        prevGrids.clear()
        lastSoundTime.clear()
        suppressUntil.clear()
    }
}
