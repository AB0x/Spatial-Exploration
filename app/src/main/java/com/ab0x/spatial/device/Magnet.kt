package com.ab0x.spatial.device

import android.hardware.SensorManager
import com.ab0x.spatial.core.Magnetics
import com.ab0x.spatial.core.MainsFit
import kotlin.math.*

/**
 * Watches the raw (uncalibrated) magnetometer against a zero taken in clear air.
 * The factory-calibrated stream is avoided because Android keeps re-centring it, which slowly hides nearby steel.
 */
class MagnetEngine(private val mag: Stream, private val rot: Stream) {
    private var base: DoubleArray? = null
    private var baseLen = 0.0
    private var bias = DoubleArray(3)
    val zeroed get() = base != null
    var signal = 0.0; private set       // µT, size of the change as a vector
    var strength = 0.0; private set     // µT, change in total field
    var total = 0.0; private set
    var noise = 0.0; private set
    var pull = 0f to 0f; private set    // direction of the change in the plane of the phone
    var peak = 0.0
    val trail = FloatArray(400); private var seen = 0L

    private fun raw(n: Int) = DoubleArray(3) { mag.mean(it, n) }
    private fun matrix(): FloatArray? {
        if (!rot.live) return null
        val m = FloatArray(9); val v = FloatArray(min(4, max(3, rot.channels))) { rot.last(it) }
        SensorManager.getRotationMatrixFromVector(m, v); return m
    }
    private fun toWorld(m: FloatArray?, d: DoubleArray) = if (m == null) d else DoubleArray(3) { m[3 * it] * d[0] + m[3 * it + 1] * d[1] + m[3 * it + 2] * d[2] }
    private fun toPhone(m: FloatArray?, d: DoubleArray) = if (m == null) d else DoubleArray(3) { m[it] * d[0] + m[it + 3] * d[1] + m[it + 6] * d[2] }
    private fun len(d: DoubleArray) = sqrt(d.sumOf { it * it })

    fun zero() {
        if (!mag.live) return
        // Channels 3..5 hold Android's current estimate of the phone's own magnetism; freeze it here.
        bias = DoubleArray(3) { if (mag.channels == 6) mag.last(it + 3).toDouble() else 0.0 }
        val b = raw(50).let { r -> DoubleArray(3) { r[it] - bias[it] } }
        base = toWorld(matrix(), b); baseLen = len(b); peak = 0.0; trail.fill(0f)
    }

    fun update() {
        if (!mag.live || mag.total == seen) return
        seen = mag.total
        val b = raw(6).let { r -> DoubleArray(3) { r[it] - bias[it] } }
        total = len(b); noise = sqrt((0..2).sumOf { mag.sigma(it, 50).pow(2) } / 3)
        val z = base ?: return
        val m = matrix(); val w = toWorld(m, b); val d = DoubleArray(3) { w[it] - z[it] }
        signal = len(d); strength = total - baseLen
        toPhone(m, d).let { pull = it[0].toFloat() to it[1].toFloat() }
        peak = max(peak, signal)
        System.arraycopy(trail, 1, trail, 0, trail.size - 1); trail[trail.size - 1] = signal.toFloat()
    }

    /** What the size of the change says, and no more than that. */
    fun verdict(): Pair<String, String> = when {
        !zeroed -> "Not zeroed" to "Hold the phone away from metal and tap Zero."
        signal < max(2.5, noise * 4) -> "Nothing magnetic" to "Could be empty, or wood, plastic, copper, brass or aluminium. A magnetometer cannot see those."
        signal < 10 -> "Trace of steel" to "A screw, a thin stud, stainless fittings, or a larger bar further in."
        signal < 60 -> "Steel or iron" to "Typical of rebar, conduit, a steel stud or an iron pipe close to the surface."
        signal < 600 -> "Strong steel" to "Large or very close steel, or something slightly magnetised."
        else -> "Magnet" to "Only a permanent magnet or a big motor or speaker reads this high."
    }
}

class MainsReading(val fs: Double, val rms: Double, val snr: Double, val alias: Double, val blind: Boolean, val n: Int)

/** Mains hum in the last two seconds of magnetometer data. */
fun mains(mag: Stream, hz: Double): MainsReading? {
    val t = mag.times(220); if (t.size < 60) return null
    val n = t.size; val fs = (n - 1) / t.last()
    val r = MainsFit.measure(t, Array(3) { c -> mag.series(c, n).let { s -> DoubleArray(n) { s.getOrElse(it) { 0f }.toDouble() } } }, hz)
    val a = Magnetics.alias(hz, fs)
    return MainsReading(fs, r.rms, r.snr, a, a < 1.5 || abs(a - fs / 2) < 1.0, n)
}
