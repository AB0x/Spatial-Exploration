package com.ab0x.spatial.device

import android.annotation.SuppressLint
import android.content.Context
import android.media.*
import com.ab0x.spatial.core.*
import kotlinx.coroutines.*
import kotlin.math.*

object Ear {
    const val FS = 48000

    /** Waits up to [seconds] for a knock and returns its signature, or null. */
    @SuppressLint("MissingPermission")
    suspend fun knock(c: Context, seconds: Int = 8, level: (Float) -> Unit): TapSignature? = withContext(Dispatchers.IO) {
        val am = c.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val src = if (am.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED) == "true") MediaRecorder.AudioSource.UNPROCESSED else MediaRecorder.AudioSource.VOICE_RECOGNITION
        val rec = runCatching { AudioRecord(src, FS, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT, FS) }.getOrNull() ?: return@withContext null
        if (rec.state != AudioRecord.STATE_INITIALIZED) { rec.release(); return@withContext null }
        val x = FloatArray(FS * seconds); var n = 0
        try {
            rec.startRecording()
            var floor = 0.002; var at = -1
            while (n < x.size && isActive) {
                val k = rec.read(x, n, min(480, x.size - n), AudioRecord.READ_BLOCKING); if (k <= 0) break
                var e = 0.0; for (i in n until n + k) e += abs(x[i]); e /= k; level(e.toFloat())
                if (at < 0 && n > FS / 5) at = Tap.onset(x, n, n + k, floor)
                if (at < 0) floor = floor * .95 + e * .05
                n += k
                if (at >= 0 && n > at + FS / 2) return@withContext Tap.analyse(x.copyOf(n), at, FS)
            }
            null
        } finally { runCatching { rec.stop() }; rec.release() }
    }

    fun demo(): TapSignature {
        val r = java.util.Random()
        val x = FloatArray(FS) { i -> val t = i / FS.toDouble(); (0.5 * exp(-t / .045) * sin(2 * PI * 2480 * t) + .3 * exp(-t / .03) * sin(2 * PI * 5130 * t) + r.nextGaussian() * .0006).toFloat() }
        return Tap.analyse(x, 0, FS)
    }
}

/** Short beeps that come faster as the signal grows. Sound rather than vibration: the vibration motor would disturb the magnetometer. */
class Beeper {
    private var tone: ToneGenerator? = null; private var next = 0L
    fun update(level: Double) {
        if (level < .06) return
        val now = System.currentTimeMillis(); if (now < next) return
        if (tone == null) tone = runCatching { ToneGenerator(AudioManager.STREAM_MUSIC, 70) }.getOrNull()
        tone?.startTone(ToneGenerator.TONE_PROP_BEEP, 35); next = now + (700 - 620 * min(1.0, level)).toLong()
    }
    fun close() { tone?.release(); tone = null }
}
