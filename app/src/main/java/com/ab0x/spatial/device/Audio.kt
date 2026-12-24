package com.ab0x.spatial.device

import android.annotation.SuppressLint
import android.content.Context
import android.media.*
import kotlin.math.*

const val RATE = 48000

/** Continuous raw microphone feed in blocks. Asks for two real channels when the phone has them. */
class Mic(private val c: Context, private val block: Int, private val stereo: Boolean, private val on: (FloatArray, FloatArray?) -> Unit) {
    @Volatile private var run = false; private var th: Thread? = null
    /** Null until known; false when both channels carry the same microphone. */
    @Volatile var twoEars: Boolean? = null; private set
    @Volatile var source = "–"; private set
    @Volatile var failed = false; private set

    @SuppressLint("MissingPermission")
    private fun open(src: Int, ch: Int): AudioRecord? = runCatching {
        AudioRecord.Builder().setAudioSource(src).setAudioFormat(AudioFormat.Builder().setSampleRate(RATE).setEncoding(AudioFormat.ENCODING_PCM_FLOAT).setChannelMask(if (ch == 2) AudioFormat.CHANNEL_IN_STEREO else AudioFormat.CHANNEL_IN_MONO).build())
            .setBufferSizeInBytes(max(AudioRecord.getMinBufferSize(RATE, if (ch == 2) AudioFormat.CHANNEL_IN_STEREO else AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_FLOAT), block * ch * 4 * 4)).build().takeIf { it.state == AudioRecord.STATE_INITIALIZED }
    }.getOrNull()

    fun start() {
        if (run) return; run = true; failed = false
        th = Thread({
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_AUDIO)
            val raw = c.getSystemService(AudioManager::class.java).getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED) == "true"
            val tries = listOfNotNull(if (raw) MediaRecorder.AudioSource.UNPROCESSED to "unprocessed" else null, MediaRecorder.AudioSource.CAMCORDER to "camera microphone", MediaRecorder.AudioSource.VOICE_RECOGNITION to "voice")
            var k = 0
            while (run) {
                val ch = if (stereo && k < tries.size) 2 else 1; val (src, name) = tries[min(k, tries.size - 1)]
                val r = open(src, ch); if (r == null) { k++; if (k > tries.size) { failed = true; break }; continue }
                source = name + if (ch == 2) ", two channels" else ""
                try { r.startRecording(); val buf = FloatArray(block * ch); var same = 0; var seen = 0; var next = false
                    while (run && !next) {
                        var n = 0; while (n < buf.size && run) { val g = r.read(buf, n, buf.size - n, AudioRecord.READ_BLOCKING); if (g <= 0) break; n += g }
                        if (n < buf.size) { if (run) failed = true; run = false; break }
                        if (ch == 1) { if (stereo) twoEars = false; on(buf.copyOf(), null) } else {
                            val a = FloatArray(block) { buf[2 * it] }; val b = FloatArray(block) { buf[2 * it + 1] }
                            if (twoEars == null) { var d = 0.0; var p = 1e-12; for (i in 0 until block) { d += abs(a[i] - b[i]); p += abs(a[i]) }; if (d / p < .001) same++; if (++seen >= 10) { if (same >= 9) { k++; next = true; if (k >= tries.size) twoEars = false } else twoEars = true } }
                            on(a, if (twoEars == false) null else b)
                        }
                    }
                } finally { runCatching { r.stop() }; r.release() }
            }
        }, "mic").apply { start() }
    }
    fun stop() { run = false; th?.join(400); th = null }
}

private fun fixed(w: FloatArray): AudioTrack = AudioTrack.Builder().setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
    .setAudioFormat(AudioFormat.Builder().setSampleRate(RATE).setEncoding(AudioFormat.ENCODING_PCM_FLOAT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()).setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(w.size * 4).build().apply { write(w, 0, w.size, AudioTrack.WRITE_BLOCKING) }

/** An endless steady tone, faded in so it starts without a click. */
class Tone(hz: Double, loud: Float) {
    private val t = runCatching { fixed(FloatArray(RATE) { (loud * sin(2 * PI * hz * it / RATE)).toFloat() }).apply { setLoopPoints(0, RATE, -1); setVolume(0f); play() } }.getOrNull()
    init { t?.let { a -> Thread { for (i in 1..20) { runCatching { a.setVolume(i / 20f) }; Thread.sleep(12) } }.start() } }
    fun stop() { runCatching { t?.stop(); t?.release() } }
}

class Clip(w: FloatArray, loud: Float) {
    private val t = runCatching { fixed(FloatArray(w.size + 960) { if (it < w.size) w[it] * loud else 0f }) }.getOrNull()
    fun play() { runCatching { t?.stop(); t?.reloadStaticData(); t?.play() } }
    fun release() { runCatching { t?.release() } }
}

fun Context.mediaMuted() = getSystemService(AudioManager::class.java).getStreamVolume(AudioManager.STREAM_MUSIC) == 0
