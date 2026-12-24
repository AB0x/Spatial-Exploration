package com.ab0x.spatial.core

import java.nio.ByteBuffer
import kotlin.math.*

/** Channel numbers to megahertz, for every kind of transmitter a phone reports. */
object Freq {
    private class Lte(val band: Int, val low: Double, val first: Int, val last: Int)
    private val lte = listOf(
        Lte(1, 2110.0, 0, 599), Lte(2, 1930.0, 600, 1199), Lte(3, 1805.0, 1200, 1949), Lte(4, 2110.0, 1950, 2399), Lte(5, 869.0, 2400, 2649), Lte(7, 2620.0, 2750, 3449),
        Lte(8, 925.0, 3450, 3799), Lte(12, 729.0, 5010, 5179), Lte(13, 746.0, 5180, 5279), Lte(17, 734.0, 5730, 5849), Lte(18, 860.0, 5850, 5999), Lte(19, 875.0, 6000, 6149),
        Lte(20, 791.0, 6150, 6449), Lte(25, 1930.0, 8040, 8689), Lte(26, 859.0, 8690, 9039), Lte(28, 758.0, 9210, 9659), Lte(32, 1452.0, 9920, 10359), Lte(34, 2010.0, 36200, 36349),
        Lte(38, 2570.0, 37750, 38249), Lte(39, 1880.0, 38250, 38649), Lte(40, 2300.0, 38650, 39649), Lte(41, 2496.0, 39650, 41589), Lte(42, 3400.0, 41590, 43589), Lte(43, 3600.0, 43590, 45589),
        Lte(48, 3550.0, 55240, 56739), Lte(66, 2110.0, 66436, 67335), Lte(71, 617.0, 68586, 68935))

    /** Downlink MHz and band number for a 4G channel. */
    fun lte(n: Int): Pair<Double, Int>? = lte.firstOrNull { n in it.first..it.last }?.let { it.low + .1 * (n - it.first) to it.band }

    /** 5G channel raster, 3GPP TS 38.104. */
    fun nr(n: Int): Double = when { n < 600000 -> .005 * n; n < 2016667 -> 3000 + .015 * (n - 600000); else -> 24250.08 + .06 * (n - 2016667) }
    fun wcdma(n: Int): Double = if (n in 2937..3088) 340 + n / 5.0 else n / 5.0
    fun gsm(n: Int): Double = when (n) { in 0..124 -> 935 + .2 * n; in 512..885 -> 1805.2 + .2 * (n - 512); in 975..1023 -> 935 + .2 * (n - 1024); else -> Double.NaN }

    fun wifiChannel(mhz: Int): Int = when { mhz == 2484 -> 14; mhz in 2412..2472 -> (mhz - 2407) / 5; mhz in 5160..5885 -> (mhz - 5000) / 5; mhz in 5955..7115 -> (mhz - 5950) / 5; else -> 0 }
    fun wifiBand(mhz: Int): String = when { mhz < 3000 -> "2.4 GHz"; mhz < 5925 -> "5 GHz"; mhz < 8000 -> "6 GHz"; else -> "60 GHz" }
    fun wavelengthCm(mhz: Double) = 29979.2458 / mhz
}

object Path {
    /** Free-space loss in dB between simple antennas. */
    fun freeSpace(m: Double, mhz: Double) = 20 * log10(max(m, .01)) + 20 * log10(mhz) - 27.55
    /** Distance from strength, given the strength at one metre and how fast the place swallows signal ([n] is 2 in the open, 2.5 to 4 indoors). */
    fun metres(dbm: Double, atOne: Double, n: Double = 2.4) = 10.0.pow((atOne - dbm) / (10 * n))
}

/** Building materials after ITU-R P.2040-3: relative permittivity [e], conductivity c·f^d with f in GHz. */
enum class Stuff(val title: String, val e: Double, private val c: Double, private val d: Double, val cm: Double) {
    GYPSUM("Gypsum board", 2.73, .0085, .9395, 1.3), WOOD("Wood", 1.99, .0047, 1.0718, 4.0), GLASS("Glass", 6.31, .0036, 1.3394, .6),
    BRICK("Brick", 3.91, .0238, .16, 10.0), CONCRETE("Concrete", 5.24, .0462, .7822, 15.0);

    fun conductivity(ghz: Double) = c * ghz.pow(d)
    /** Loss in dB going straight through [cm] of it: absorption inside plus reflection off both faces. */
    fun loss(cm: Double, ghz: Double): Double {
        val r = ((sqrt(e) - 1) / (sqrt(e) + 1)).pow(2)
        return 1636 * conductivity(ghz) / sqrt(e) * cm / 100 - 20 * log10(1 - r)
    }
}

/** What one cell of a wall says, from radio shadow and magnetism together. Neither can tell these apart alone. */
fun wallVerdict(loss: Double, magnet: Double): Pair<String, String> = when {
    magnet >= 10 && loss >= 6 -> "Steel" to "It bends the magnetic field and blocks radio."
    magnet >= 10 -> "Steel, slim" to "Magnetic, but radio gets round it: a bar, a stud edge or screws."
    loss >= 12 -> "Metal that is not steel, or water" to "Radio is stopped dead with no magnetism: foil, aluminium, copper sheet, a tank or a thick wet wall."
    loss >= 5 -> "Dense" to "Concrete, brick or tile. Or metal off to one side."
    loss >= -3 -> "Little in the way" to "Gypsum, wood, plastic or a hollow."
    else -> "Stronger than open air" to "Something is reflecting radio towards you, or a gap is letting it through."
}

/** Watches many transmitters at once and says how much their strength is rippling compared with a quiet room. */
class Stir(private val windowSec: Double = 2.5) {
    private class Track { val t = ArrayDeque<Double>(); val v = ArrayDeque<Double>(); var quiet = Double.NaN; val learn = ArrayList<Double>() }
    private val tracks = HashMap<String, Track>()
    var learning = false; private set
    val emitters get() = tracks.count { it.value.t.size >= 5 }
    val ready get() = tracks.any { !it.value.quiet.isNaN() }

    @Synchronized fun add(id: String, t: Double, dbm: Double) {
        val k = tracks.getOrPut(id) { Track() }; k.t.addLast(t); k.v.addLast(dbm)
        while (k.t.isNotEmpty() && k.t.first() < t - windowSec) { k.t.removeFirst(); k.v.removeFirst() }
        if (learning) ripple(k)?.let { k.learn += it }
    }
    private fun ripple(k: Track): Double? { if (k.v.size < 5) return null; val m = k.v.average(); return sqrt(k.v.sumOf { (it - m).pow(2) } / (k.v.size - 1)) }
    @Synchronized fun startLearning() { learning = true; tracks.values.forEach { it.learn.clear() } }
    @Synchronized fun stopLearning() { learning = false; tracks.values.forEach { k -> if (k.learn.size >= 5) k.quiet = k.learn.sorted()[k.learn.size * 3 / 4] } }

    /** 0 is as calm as the learned room; 1 and above means something is moving. */
    @Synchronized fun level(now: Double): Double {
        val s = tracks.values.filter { it.t.isNotEmpty() && it.t.last() > now - 1.5 }.mapNotNull { k -> ripple(k)?.let { r -> val q = if (k.quiet.isNaN()) 2.0 else k.quiet; max(0.0, (r - q) / (q * .6 + .8)) } }.sortedDescending()
        if (s.isEmpty()) return 0.0
        return s.take(max(1, (s.size + 2) / 3)).average() // people cross only some of the paths
    }
}

/** Finds which way a transmitter lies from strength read while turning on the spot, with the body as the reflector behind the antenna. */
class Sweep {
    private val mean = DoubleArray(36); private val n = IntArray(36)
    @Synchronized fun add(headingDeg: Double, dbm: Double) { val b = (Math.floorMod(headingDeg.roundToInt(), 360)) / 10; n[b]++; mean[b] += (dbm - mean[b]) * max(1.0 / n[b], .12) } // recent turns count for more, so the picture follows a partner who moves
    @Synchronized fun clear() { mean.fill(0.0); n.fill(0) }
    @Synchronized fun bins() = DoubleArray(36) { if (n[it] == 0) Double.NaN else mean[it] }
    val covered get() = n.count { it > 0 } / 36.0

    class Bearing(val deg: Double, val depth: Double, val sigma: Double)

    /** Least-squares fit of mean + depth·cos(heading − bearing) to the bins that have data. */
    fun bearing(): Bearing? {
        val b = bins(); val at = b.indices.filter { !b[it].isNaN() }; if (at.size < 14) return null
        val a = Array(3) { DoubleArray(4) }
        for (i in at) { val w = Math.toRadians(i * 10 + 5.0); val r = doubleArrayOf(1.0, cos(w), sin(w)); for (p in 0..2) { for (q in 0..2) a[p][q] += r[p] * r[q]; a[p][3] += r[p] * b[i] } }
        for (p in 0..2) { val m = (p..2).maxByOrNull { abs(a[it][p]) }!!; val s = a[p]; a[p] = a[m]; a[m] = s; if (abs(a[p][p]) < 1e-6) return null
            for (q in 0..2) if (q != p) { val f = a[q][p] / a[p][p]; for (c in p..3) a[q][c] -= f * a[p][c] } }
        val (m, x, y) = (0..2).map { a[it][3] / a[it][it] }
        val depth = hypot(x, y); val res = sqrt(at.sumOf { i -> val w = Math.toRadians(i * 10 + 5.0); (b[i] - m - x * cos(w) - y * sin(w)).pow(2) } / max(1, at.size - 3))
        return Bearing((Math.toDegrees(atan2(y, x)) + 360) % 360, depth, Math.toDegrees(atan2(res * sqrt(2.0 / at.size), depth)).coerceIn(4.0, 90.0))
    }
}

/** The few bytes each phone announces over Bluetooth, so partners need no pairing or network. */
class Hello(val id: Int, val name: String, val sound: Boolean, val quiet: Boolean, val tx: Int, val seq: Int, val gap: Double) {
    fun bytes(): ByteArray {
        val nm = name.toByteArray().let { b -> var k = min(8, b.size); while (k > 0 && k < b.size && b[k].toInt() and 0xC0 == 0x80) k--; b.copyOf(k) }
        return ByteBuffer.allocate(13 + nm.size).put('S'.code.toByte()).put('X'.code.toByte()).put(((if (sound) 1 else 0) or (if (quiet) 2 else 0) or 16).toByte())
            .putInt(id).put(tx.toByte()).put(seq.toByte()).putInt((gap * 64).roundToLong().toInt()).put(nm).array()
    }
    companion object {
        fun read(b: ByteArray): Hello? {
            if (b.size < 13 || b[0] != 'S'.code.toByte() || b[1] != 'X'.code.toByte()) return null
            val k = ByteBuffer.wrap(b); k.position(2); val f = k.get().toInt(); if (f shr 4 != 1) return null
            val id = k.int; val tx = k.get().toInt(); val seq = k.get().toInt() and 255; val gap = k.int / 64.0
            return Hello(id, String(b, 13, b.size - 13), f and 1 != 0, f and 2 != 0, tx, seq, gap)
        }
    }
}
