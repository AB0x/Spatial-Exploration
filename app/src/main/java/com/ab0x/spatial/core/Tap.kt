package com.ab0x.spatial.core

import kotlin.math.*

/** In-place radix-2 FFT. */
fun fft(re: DoubleArray, im: DoubleArray) {
    val n = re.size
    var j = 0
    for (i in 1 until n) {
        var bit = n shr 1
        while (j and bit != 0) { j = j xor bit; bit = bit shr 1 }
        j = j xor bit
        if (i < j) { val a = re[i]; re[i] = re[j]; re[j] = a; val b = im[i]; im[i] = im[j]; im[j] = b }
    }
    var len = 2
    while (len <= n) {
        val ang = -2 * PI / len
        for (k in 0 until len / 2) {
            val wr = cos(ang * k); val wi = sin(ang * k)
            var i = k
            while (i < n) {
                val m = i + len / 2
                val xr = re[m] * wr - im[m] * wi; val xi = re[m] * wi + im[m] * wr
                re[m] = re[i] - xr; im[m] = im[i] - xi; re[i] += xr; im[i] += xi
                i += len
            }
        }
        len = len shl 1
    }
}

/** What one knock sounds like. */
class TapSignature(
    val peakHz: Double, val centroidHz: Double, val decayMs: Double,
    val bands: DoubleArray, val spectrum: FloatArray, val wave: FloatArray,
) {
    /** Scaled so each entry moves by about 1 between clearly different materials. */
    fun vector() = doubleArrayOf(ln(peakHz) / 0.7, ln(centroidHz) / 0.35, ln(decayMs) / 0.4) +
        DoubleArray(bands.size) { bands[it] / 8 }
}

object Tap {
    private const val N = 4096
    val bandEdges = doubleArrayOf(80.0, 180.0, 350.0, 700.0, 1400.0, 2800.0, 5600.0, 11000.0, 20000.0)

    /** Index of a sharp onset well above the running background, or -1. */
    fun onset(x: FloatArray, from: Int, to: Int, floor: Double): Int {
        for (i in from until to) if (abs(x[i]) > max(0.04, floor * 10)) return i
        return -1
    }

    fun analyse(x: FloatArray, start: Int, fs: Int): TapSignature {
        val s = max(0, start - 32)
        val re = DoubleArray(N); val im = DoubleArray(N)
        for (i in 0 until N) if (s + i < x.size)
            re[i] = x[s + i] * (if (i < 32) i / 32.0 else 0.5 + 0.5 * cos(PI * (i - 32) / (N - 32)))
        fft(re, im)
        val mag = DoubleArray(N / 2) { hypot(re[it], im[it]) }
        val hz = fs.toDouble() / N
        val lo = (80 / hz).toInt(); val hi = min(N / 2 - 1, (20000 / hz).toInt())
        var pk = lo; var sum = 1e-12; var c = 0.0
        for (i in lo..hi) { val p = mag[i] * mag[i]; if (mag[i] > mag[pk]) pk = i; sum += p; c += p * i * hz }
        val bands = DoubleArray(bandEdges.size - 1) { b ->
            var e = 1e-12
            for (i in (bandEdges[b] / hz).toInt()..min(hi, (bandEdges[b + 1] / hz).toInt())) e += mag[i] * mag[i]
            max(10 * log10(e / sum), -48.0)
        }
        // Decay: time for the 1 ms energy envelope to fall 20 dB from its peak.
        val w = fs / 1000; val env = ArrayList<Double>()
        var i = s
        while (i + w < x.size && env.size < 400) { var e = 0.0; for (k in i until i + w) e += x[k] * x[k]; env += e; i += w }
        val top = env.indices.take(30).maxByOrNull { env[it] } ?: 0
        val smooth = { k: Int -> (k until min(env.size, k + 4)).maxOf { env[it] } }
        var d = top; while (d < env.size - 1 && smooth(d) > env[top] / 100) d++
        val spec = FloatArray(96) { k ->
            val f0 = 80 * (250.0).pow(k / 96.0); val f1 = 80 * (250.0).pow((k + 1) / 96.0)
            var m = 1e-9; for (q in (f0 / hz).toInt()..max((f0 / hz).toInt(), (f1 / hz).toInt())) if (q <= hi) m = max(m, mag[q])
            (20 * log10(m / mag[pk])).coerceIn(-60.0, 0.0).toFloat()
        }
        val wave = FloatArray(240) { k -> var m = 0f; for (q in 0 until 16) { val v = x.getOrElse(s + k * 16 + q) { 0f }; if (abs(v) > abs(m)) m = v }; m }
        return TapSignature(pk * hz, c / sum, max(1.0, (d - top).toDouble()), bands, spec, wave)
    }
}

class Sample(val label: String, val v: DoubleArray)
class Guess(val label: String, val share: Double)

/** Nearest neighbours over samples the user has taught, weighted by closeness. */
object Knn {
    fun distance(a: DoubleArray, b: DoubleArray): Double {
        var s = 0.0; for (i in a.indices) s += (a[i] - b[i]).pow(2); return sqrt(s / a.size)
    }

    /** Best guesses, plus how familiar the reading is (1 = just like a taught sample, 0 = nothing like any). */
    fun classify(x: DoubleArray, set: List<Sample>, k: Int = 5): Pair<List<Guess>, Double> {
        val near = set.filter { it.v.size == x.size }.map { it.label to distance(x, it.v) }.sortedBy { it.second }.take(k)
        if (near.isEmpty()) return emptyList<Guess>() to 0.0
        val w = near.groupBy({ it.first }, { 1 / (0.05 + it.second * it.second) }).mapValues { it.value.sum() }
        val total = w.values.sum()
        return w.map { Guess(it.key, it.value / total) }.sortedByDescending { it.share } to exp(-near[0].second.pow(2) * 1.2)
    }
}

/** Untaught first guess for a knock. Deliberately coarse: only the user's own samples earn a firm answer. */
fun roughTapGuess(s: TapSignature): String = when {
    s.decayMs > 90 && s.centroidHz > 1800 -> "Ringing: sheet metal, pipe or glass"
    s.centroidHz > 3200 && s.decayMs < 35 -> "Hard and dense: concrete, stone or tile"
    s.peakHz < 260 && s.decayMs >= 18 -> "Hollow: gypsum board or cavity"
    s.centroidHz < 1900 -> "Soft body: wood or plastic"
    else -> "Solid: masonry or thick timber"
}
