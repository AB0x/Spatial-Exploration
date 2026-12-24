package com.ab0x.spatial.device

import android.content.Context
import android.media.*
import com.ab0x.spatial.core.*
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.math.*

enum class RadioSource { MIC, USB, NETWORK }

/** One receiver, whatever feeds it: samples in, spectrum and sound out. */
class SdrEngine(private val c: Context) {
    @Volatile var running = false; private set
    @Volatile var note = ""; @Volatile var tuner = "–"; private set
    @Volatile var spectrum = FloatArray(0); private set
    @Volatile var frames = 0; private set
    @Volatile var level = -120.0; private set
    @Volatile var rate = 48000; private set
    /** Hz at the middle of the spectrum. Zero for the microphone, whose spectrum starts at nothing. */
    @Volatile var centre = 0.0; private set
    @Volatile var tuned = 1000.0; private set
    @Volatile var mode = Mode.AM; private set
    @Volatile var volume = 1f; @Volatile var gain: Int? = null; @Volatile var ppm = 0; @Volatile var dropped = 0; private set
    private var th: Thread? = null; private var link: RtlTcp? = null; private var sock: Socket? = null; private var mic: Mic? = null; @Volatile private var fresh = true

    fun tune(hz: Double) { tuned = hz; if (rate > 48000 && abs(hz - centre) > 380e3 || rate > 48000 && centre == 0.0) { centre = max(24e6, hz - 130e3); command { it.frequency(centre.toLong()) } } }
    fun use(m: Mode) { mode = m; fresh = true }
    fun setGain(g: Int?) { gain = g; command { it.gain(g) } }
    fun setPpm(v: Int) { ppm = v; command { it.ppm(v) } }
    private fun command(f: (RtlTcp) -> Unit) { val l = link ?: return; Thread { runCatching { f(l) } }.start() }

    fun start(src: RadioSource, host: String, port: Int, demo: Boolean) {
        stop(); running = true; note = ""; dropped = 0; tuner = "–"; spectrum = FloatArray(0)
        th = Thread({ android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO); try { if (demo) loop(960000, demoFeed()) else if (src == RadioSource.MIC) microphone() else dongle(host, port) }
            catch (e: InterruptedException) { } catch (e: Exception) { if (running) note = when (e) { is java.net.ConnectException, is java.net.SocketTimeoutException, is java.net.UnknownHostException -> "Nothing answered at $host:$port. Check that the receiver program is running."; is java.io.EOFException -> "The receiver stopped sending."; else -> e.message ?: e.javaClass.simpleName } }
            finally { running = false; runCatching { sock?.close() }; link = null; mic?.stop(); mic = null } }, "sdr").apply { start() }
    }
    fun stop() { running = false; runCatching { sock?.close() }; th?.interrupt(); th?.join(500); th = null }

    private fun dongle(host: String, port: Int) {
        var s: Socket? = null; for (k in 1..12) { try { s = Socket().apply { tcpNoDelay = true; connect(InetSocketAddress(host, port), 2500); soTimeout = 6000 }; break } catch (e: java.io.IOException) { if (k == 12 || !running || (host != "127.0.0.1" && k == 3)) throw e; Thread.sleep(400) } } // the driver needs a moment
        sock = s; val l = RtlTcp(s!!.getInputStream(), s.getOutputStream()); link = l; tuner = l.tuner; rate = 960000; l.rate(960000); l.ppm(ppm); l.gain(gain)
        if (tuned < 24e6) tuned = 100e6; centre = tuned - 130e3; l.frequency(centre.toLong()); val i = FloatArray(38400); val q = FloatArray(38400)
        loop(960000) { l.read(i, q, 38400); Triple(i, q, 38400) }
    }
    private fun microphone() {
        val box = ArrayBlockingQueue<FloatArray>(16); rate = 48000; centre = 0.0; if (tuned > 23500) tuned = 19000.0; if (mode == Mode.WFM) mode = Mode.USB; tuner = "microphone"
        val m = Mic(c, 1920, false) { x, _ -> if (!box.offer(x)) dropped++ }; mic = m; m.start(); val z = FloatArray(1920)
        loop(48000) { var x: FloatArray? = null; while (running && x == null) { x = box.poll(500, TimeUnit.MILLISECONDS); if (m.failed) error("The microphone is busy or blocked") }; Triple(x ?: z, z, 1920) }
    }
    /** A make-believe FM band: three stations, one of them tuned. */
    private fun demoFeed(): () -> Triple<FloatArray, FloatArray, Int> {
        rate = 960000; tuned = 98.4e6; centre = 98.27e6; mode = Mode.WFM; tuner = "invented band"; val n = 38400; val i = FloatArray(n); val q = FloatArray(n); val r = java.util.Random(1); val ph = DoubleArray(3); var t = 0L; val nz = FloatArray(8192) { (r.nextGaussian() * .004).toFloat() }
        return { for (k in 0 until n) { val s = (t + k) / 960000.0; var a = nz[(k * 7 + t.toInt()) and 8191].toDouble(); var b = nz[(k * 13 + 91 + t.toInt()) and 8191].toDouble()
            for ((j, st) in listOf(130e3 to .16, -210e3 to .05, 345e3 to .02).withIndex()) { ph[j] += 2 * PI * (st.first + 38e3 * sin(2 * PI * (440 + 130 * j) * s) * (.6 + .4 * sin(5 * s + j))) / 960000; a += st.second * cos(ph[j]); b += st.second * sin(ph[j]) }; i[k] = a.toFloat(); q[k] = b.toFloat() }; for (j in 0..2) ph[j] %= 2 * PI; t += n; Triple(i, q, n) }
    }

    private fun loop(fs: Int, feed: () -> Triple<FloatArray, FloatArray, Int>) {
        val out = AudioTrack.Builder().setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()).setAudioFormat(AudioFormat.Builder().setSampleRate(RATE).setEncoding(AudioFormat.ENCODING_PCM_FLOAT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()).setBufferSizeInBytes(RATE * 4 * 35 / 100).build()
        val cs = ComplexSpectrum(1024); val rs = RealSpectrum(2048, 48000); val keep = FloatArray(2048); var rx = Receiver(fs, mode); fresh = false; out.play()
        try { while (running) {
            val (i, q, n) = feed(); if (!running) break; if (fresh) { fresh = false; rx = Receiver(fs, mode) }; rx.offset = tuned - centre
            if (fs == 48000) { System.arraycopy(keep, n, keep, 0, 2048 - n); System.arraycopy(i, 0, keep, 2048 - n, n); spectrum = rs.run(keep) } else spectrum = cs.run(i, q, n)
            frames++; val a = rx.run(i, q, n); level = rx.level; val v = volume; for (k in a.indices) a[k] = (a[k] * v).coerceIn(-1f, 1f); out.write(a, 0, a.size, AudioTrack.WRITE_BLOCKING)
        } } finally { runCatching { out.stop() }; out.release() }
    }
}
