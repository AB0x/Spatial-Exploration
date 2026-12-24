package com.ab0x.spatial

import com.ab0x.spatial.core.*
import java.io.*
import java.util.Random
import kotlin.math.*

class SignalTest {
    private fun near(want: Double, got: Double, tol: Double, what: String) = check(abs(want - got) <= tol) { "$what: wanted $want ± $tol, got $got" }

    fun frequencies() {
        near(1815.0, Freq.lte(1300)!!.first, 1e-9, "4G band 3"); check(Freq.lte(1300)!!.second == 3); near(806.0, Freq.lte(6300)!!.first, 1e-9, "band 20"); near(2300.0, Freq.lte(38650)!!.first, 1e-9, "band 40")
        near(3500.01, Freq.nr(633334), 1e-6, "5G 3.5 GHz"); near(2565.0, Freq.nr(513000), 1e-6, "5G n41"); near(2112.4, Freq.wcdma(10562), 1e-9, "3G band 1"); near(927.4, Freq.wcdma(2937), 1e-9, "3G band 8"); near(947.0, Freq.gsm(60), 1e-9, "2G")
        check(Freq.wifiChannel(2437) == 6 && Freq.wifiChannel(5180) == 36 && Freq.wifiChannel(5975) == 5)
        near(40.2, Path.freeSpace(1.0, 2442.0), .1, "1 m at 2.4 GHz"); near(3.0, Path.metres(-50 - 24 * log10(3.0), -50.0), 1e-6, "distance")
        near(.25766, Stuff.CONCRETE.conductivity(9.0), 5e-5, "ITU concrete at 9 GHz"); near(.068299, Stuff.GLASS.conductivity(9.0), 5e-6, "ITU glass at 9 GHz")
        check(Stuff.CONCRETE.loss(20.0, 2.44) in 13.0..16.0) { "20 cm concrete ${Stuff.CONCRETE.loss(20.0, 2.44)}" }; check(Stuff.GYPSUM.loss(1.3, 2.44) < 1.5)
        check(wallVerdict(15.0, 40.0).first == "Steel" && wallVerdict(15.0, 1.0).first.startsWith("Metal") && wallVerdict(1.0, 1.0).first.startsWith("Little"))
    }

    fun ripples() {
        val r = Random(1); val s = Stir(); s.startLearning(); var t = 0.0
        fun run(sec: Double, extra: Double) { val end = t + sec; while (t < end) { t += .1; for (k in 0..4) s.add("b$k", t, -60 - k + r.nextGaussian() * 1.2 + if (k < 2) extra * sin(t * 4 + k) else 0.0) } }
        run(10.0, 0.0); s.stopLearning(); run(5.0, 0.0); val calm = s.level(t); run(4.0, 7.0); val busy = s.level(t); check(calm < .5 && busy > 1.2) { "calm $calm busy $busy" }
    }

    fun turning() {
        val r = Random(2); val s = Sweep(); for (h in 0 until 720) s.add(h * .5 * 1.0, -60 + 6 * cos(Math.toRadians(h * .5 - 250)) + r.nextGaussian() * 3)
        val b = s.bearing()!!; near(250.0, b.deg, 8.0, "bearing"); near(6.0, b.depth, 1.5, "depth"); check(b.sigma < 15)
        val half = Sweep(); for (h in 100..260) half.add(h.toDouble(), -60 + 6 * cos(Math.toRadians(h - 190.0))); near(190.0, half.bearing()!!.deg, 6.0, "part turn")
    }

    fun hello() {
        val h = Hello(-123456, "Alpha", true, false, -7, 201, 24017.359375); val b = h.bytes(); check(b.size <= 24); val g = Hello.read(b)!!
        check(g.id == h.id && g.name == "Alpha" && g.sound && !g.quiet && g.tx == -7 && g.seq == 201); near(h.gap, g.gap, 1e-9, "gap"); check(Hello.read(byteArrayOf(1, 2, 3)) == null)
        check(Hello(1, "خالد محمد", true, true, 0, 0, 0.0).bytes().size <= 21); check('\uFFFD' !in Hello.read(Hello(1, "خالد محمد", true, true, 0, 0, 0.0).bytes())!!.name)
    }

    /** An echo from someone walking at 0.8 m/s towards the phone, 45 dB below the outgoing tone. */
    fun doppler() {
        val fs = 48000; val f = 19000.0; val r = Random(3); val d = Doppler(fs, f); val x = FloatArray(fs * 5); val v = .8
        for (i in x.indices) { val t = i / fs.toDouble(); x[i] = (.3 * sin(2 * PI * f * t) + (if (t > 2.5) .3 * 10.0.pow(-45 / 20.0) * sin(2 * PI * f * (1 + 2 * v / 343) * t + 25 * sin(t * 3) * .3) else 0.0) + r.nextGaussian() * .00003).toFloat() }
        var calm = 0.0; var busy = 0; var sp = 0.0; var n = 0; var at = 0
        while (at + d.size < x.size) { val e = d.run(x, at); if (at + d.size < fs * 2.5) { if (d.ready) calm = max(calm, e.strength) } else if (at > fs * 2.6) { n++; if (e.towards > e.away && e.moving) busy++; sp += e.speed }; at += 2048 }
        check(calm < 4) { "calm $calm" }; check(busy > n * .9) { "saw $busy of $n" }; near(v, sp / n, .15, "walking speed")
        val deaf = Doppler(fs, f); val hiss = FloatArray(deaf.size) { (r.nextGaussian() * .003).toFloat() }; repeat(40) { check(!deaf.run(hiss).moving && !deaf.ready) { "moved without a tone" } }
    }

    /** Two phones 4.2 m apart, with different clocks, unknown playback delays, noise and a wall echo louder than the direct sound. */
    fun chirps(quiet: Boolean, dist: Double) {
        val fs = 48000; val c = 343.0; val r = Random(4); val len = fs * 12; val air = Array(2) { FloatArray(len + fs) }; val right = Array(2) { FloatArray(len + fs) }
        val a = SoundRanger(fs, true, quiet); val b = SoundRanger(fs, false, quiet); val slip = 1733; val lag = 9.0
        fun play(who: Int, w: FloatArray, at: Int) { val far = 1 - who; val fly = dist / c * fs
            fun put(z: FloatArray, t: Double, g: Double) { val k = floor(t).toInt(); val u = t - k; for (i in 0..w.size) { val v = (if (i < w.size) w[i] * (1 - u) else 0.0) + (if (i > 0) w[i - 1] * u else 0.0); if (at + k + i in z.indices) z[at + k + i] += (v * g).toFloat() } }
            put(air[who], 0.0, .5); put(right[who], 0.0, .5); put(air[far], fly, .01); put(right[far], fly + lag, .01); put(air[far], fly + 300, .016); put(right[far], fly + 306, .016) }
        val got = ArrayList<Double>(); var sa = 0; var sb = 0; val ga = HashMap<Int, Double>(); val gb = HashMap<Int, Double>()
        var k = 0
        while ((k + 1) * Chirp.HOP + slip < len) { for ((who, e) in listOf(0 to a, 1 to b)) { val off = k * Chirp.HOP + if (who == 1) slip else 0
            val x = FloatArray(Chirp.HOP) { air[who][off + it] + (r.nextGaussian() * .001).toFloat() }; val y = FloatArray(Chirp.HOP) { right[who][off + it] + (r.nextGaussian() * .001).toFloat() }
            when (e.feed(x, y)) { SoundRanger.Act.PLAY_UP -> play(who, e.up.wave, off + Chirp.HOP + 5211); SoundRanger.Act.PLAY_DOWN -> play(who, e.down.wave, off + Chirp.HOP + 7340); else -> {} } }
            if (a.seq != sa) { sa = a.seq; ga[sa] = a.gap }; if (b.seq != sb) { sb = b.seq; gb[sb] = b.gap }; k++ }
        for ((s, g) in ga) gb[s]?.let { got += SoundRanger.metres(g, it, fs) }
        check(got.size >= 3) { "only ${got.size} ranges" }; got.forEach { near(dist, it, .02, "sound range, quiet=$quiet") }; near(lag, a.lag, .7, "stereo lag at leader"); near(lag, b.lag, .7, "stereo lag at follower")
    }

    private fun tone(x: FloatArray, f: Double): Double { var a = 0.0; var b = 0.0; var p = 0.0; val from = x.size / 3; for (i in from until x.size) { val w = 2 * PI * f * i / 48000; a += x[i] * cos(w); b += x[i] * sin(w); p += x[i] * x[i] }; val n = x.size - from; return 2 * (a * a + b * b) / n / (p + 1e-12) }

    fun radio() {
        for (fs in listOf(960000, 48000)) for (m in Mode.entries) { if (fs == 48000 && m == Mode.WFM) continue
            val off = if (fs == 48000) 14000.0 else 130000.0; val rx = Receiver(fs, m); rx.offset = off; val n = fs * 6 / 10; val r = Random(6); var ph = 0.0
            val i = FloatArray(n); val q = FloatArray(n)
            for (k in 0 until n) { val t = k / fs.toDouble(); val s = sin(2 * PI * 1000 * t); val (a, p) = when (m) {
                Mode.AM -> (.05 * (1 + .6 * s)) to 2 * PI * off * t; Mode.USB -> .05 to 2 * PI * (off + 1000) * t; Mode.LSB -> .05 to 2 * PI * (off - 1000) * t
                else -> { ph += 2 * PI * (off + (if (m == Mode.WFM) 50e3 else 3e3) * s) / fs; .05 to ph } }
                i[k] = (a * cos(p) + r.nextGaussian() * .002).toFloat(); q[k] = if (fs == 48000) 0f else (a * sin(p) + r.nextGaussian() * .002).toFloat() }
            val out = ArrayList<Float>(); var at = 0; val step = fs / 25; while (at + step <= n) { rx.run(i.copyOfRange(at, at + step), q.copyOfRange(at, at + step), step).forEach { out += it }; at += step }
            near(28800.0, out.size.toDouble(), 2.0, "$m output length"); val c = tone(out.toFloatArray(), 1000.0); check(c > .85) { "$m at $fs: only $c of the sound is the 1 kHz tone" } }
        val s = ComplexSpectrum(1024); val i = FloatArray(4096) { cos(2 * PI * .125 * it).toFloat() }; val q = FloatArray(4096) { sin(2 * PI * .125 * it).toFloat() }; val z = s.run(i, q, 4096); check(z.indices.maxByOrNull { z[it] } == 640); near(0.0, z[640].toDouble(), .1, "full scale")
    }

    fun server() {
        val head = "RTL0".toByteArray() + byteArrayOf(0, 0, 0, 5, 0, 0, 0, 29); val data = ByteArray(2000) { if (it % 2 == 0) 255.toByte() else 0 }; val out = ByteArrayOutputStream()
        val r = RtlTcp(ByteArrayInputStream(head + data), out); check(r.tuner == "R820T"); r.frequency(1_090_000_000L); r.gain(null); check(out.toByteArray().take(5) == listOf<Byte>(1, 0x40, 0xF8.toByte(), 0x14, 0x80.toByte())); check(out.size() == 10)
        val i = FloatArray(1000); val q = FloatArray(1000); r.read(i, q, 1000); check(i[5] > .99f && q[5] < -.99f)
    }

    @org.junit.Test fun all() { frequencies(); ripples(); turning(); hello(); doppler(); chirps(false, 4.2); chirps(true, 4.2); chirps(false, .5); radio(); server() }
}
