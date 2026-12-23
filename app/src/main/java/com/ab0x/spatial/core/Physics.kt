package com.ab0x.spatial.core

import kotlin.math.*

/** Atmosphere maths: ISA troposphere, SI units inside, hPa and °C at the edges. */
object Air {
    const val ISA_HPA = 1013.25

    /** Height above the level where pressure equals [qnh]. */
    fun altitude(p: Double, qnh: Double = ISA_HPA) = 44330.77 * (1 - (p / qnh).pow(0.190263))

    /** Sea-level pressure that makes [p] read as [alt]. */
    fun qnhFor(p: Double, alt: Double) = p / (1 - alt / 44330.77).pow(1 / 0.190263)

    /** Metres climbed for a 1 hPa drop at this pressure and temperature. */
    fun metresPerHpa(p: Double, tC: Double) = 287.05 * (tC + 273.15) / (9.80665 * p)

    /** Height between two pressures through air at [tC] (hypsometric equation). */
    fun heightBetween(p0: Double, p1: Double, tC: Double) = 287.05 * (tC + 273.15) / 9.80665 * ln(p0 / p1)

    fun density(p: Double, tC: Double) = p * 100 / (287.05 * (tC + 273.15))

    /** Boiling point of water, Antoine equation (valid 1..100 °C and just above). */
    fun boilingPoint(p: Double) = 1730.63 / (8.07131 - log10(p * 0.750062)) - 233.426

    fun soundSpeed(tC: Double) = 331.3 * sqrt(1 + tC / 273.15)
}

/** One-state Kalman filter: the slowly wandering gap between barometric and satellite height. */
class AltitudeFusion {
    var bias = 0.0; private set
    var sigma = Double.NaN; private set
    val ready get() = !sigma.isNaN()
    private var last = 0.0

    fun gps(tSec: Double, gpsAlt: Double, gpsSigma: Double, baroAlt: Double) {
        val z = gpsAlt - baroAlt
        val r = max(gpsSigma, 1.0).pow(2)
        if (!ready) { bias = z; sigma = sqrt(r); last = tSec; return }
        // Weather moves the bias by roughly a metre per ten minutes. Successive fixes share most of
        // their error, so each one is given less weight than its quoted accuracy claims.
        val p = sigma.pow(2) + (tSec - last).coerceAtLeast(0.0) * 0.0017
        last = tSec
        val k = p / (p + r * 8)
        bias += k * (z - bias)
        sigma = sqrt((1 - k) * p)
    }

    fun reset() { bias = 0.0; sigma = Double.NaN }
}

object Magnetics {
    /**
     * Depth from two readings, the second taken [spacer] further away.
     * Field of a compact object falls as 1/r³, of a long bar or pipe as 1/r². Returns (bar, compact).
     */
    fun depth(near: Double, far: Double, spacer: Double): Pair<Double, Double>? {
        if (far <= 0 || near <= far * 1.02) return null
        val k = near / far
        return spacer / (k.pow(1 / 2.0) - 1) to spacer / (k.pow(1 / 3.0) - 1)
    }

    /** Current in a single conductor from rms field (µT) at [r] metres. */
    fun singleCoreAmps(b: Double, r: Double) = 5 * b * r

    /** Current in a flat twin cable whose cores are [s] metres apart: the two fields nearly cancel. */
    fun twinCoreAmps(b: Double, r: Double, s: Double) = 5 * b * (r * r - s * s / 4) / s

    /** Frequency that [f] appears at when sampled at [fs]. */
    fun alias(f: Double, fs: Double): Double { val m = f % fs; return if (m > fs / 2) fs - m else m }
}

/** Fits one sinusoid of known frequency to unevenly timed samples; robust to jitter, unlike an FFT. */
object MainsFit {
    /** Amplitude squared (a² + b²) of [f] Hz in [y] sampled at [t] seconds, mean removed. */
    fun power(t: DoubleArray, y: DoubleArray, f: Double): Double {
        var cc = 0.0; var ss = 0.0; var cs = 0.0; var c1 = 0.0; var s1 = 0.0
        var yc = 0.0; var ys = 0.0; var y1 = 0.0
        val n = t.size.toDouble(); val w = 2 * PI * f; val t0 = t[0]
        for (i in t.indices) {
            val c = cos(w * (t[i] - t0)); val s = sin(w * (t[i] - t0))
            cc += c * c; ss += s * s; cs += c * s; c1 += c; s1 += s
            yc += y[i] * c; ys += y[i] * s; y1 += y[i]
        }
        cc -= c1 * c1 / n; ss -= s1 * s1 / n; cs -= c1 * s1 / n
        yc -= y1 * c1 / n; ys -= y1 * s1 / n
        val det = cc * ss - cs * cs
        if (det < 1e-3 * n * n / 4) return 0.0
        val a = (yc * ss - ys * cs) / det; val b = (ys * cc - yc * cs) / det
        return a * a + b * b
    }

    class Result(val rms: Double, val floor: Double) { val snr get() = if (floor > 0) rms / floor else 0.0 }

    /** RMS field at [f] across three axes, with a noise floor taken from neighbouring frequencies. */
    fun measure(t: DoubleArray, axes: Array<DoubleArray>, f: Double): Result {
        fun rms(q: Double) = sqrt(axes.sumOf { power(t, it, q) } / 2)
        val side = doubleArrayOf(-7.3, -5.1, -3.7, 3.7, 5.1, 7.3).map { rms(f + it) }.sorted()
        return Result(rms(f), (side[2] + side[3]) / 2)
    }
}

/**
 * Air temperature from thermometers buried in a warm phone.
 * Heat flows core -> edge -> air, so (edge - air) is taken as proportional to (core - edge).
 */
class ThermalModel(var beta: Double = 0.45, var offset: Double = 0.0) {
    fun air(edge: Double, core: Double) = edge - beta * max(core - edge, 0.0) + offset

    class Ref(val edge: Double, val core: Double, val truth: Double)

    /** One reference fixes the offset; two or more with different warmth also fit beta. */
    fun calibrate(refs: List<Ref>) {
        if (refs.isEmpty()) { beta = 0.45; offset = 0.0; return }
        val x = refs.map { max(it.core - it.edge, 0.0) }; val y = refs.map { it.edge - it.truth }
        val mx = x.average(); val my = y.average()
        val sxx = x.sumOf { (it - mx).pow(2) }
        if (refs.size >= 2 && sxx > 0.5)
            beta = (x.indices.sumOf { (x[it] - mx) * (y[it] - my) } / sxx).coerceIn(0.0, 2.0)
        offset = beta * mx - my
    }

    companion object {
        /** Where an exponential settling curve is heading, from three equally spaced points (Aitken). */
        fun settle(a: Double, b: Double, c: Double): Double? {
            val d1 = b - a; val d2 = c - b
            if (abs(d1) < 0.05 || d2 / d1 !in 0.05..0.92) return null
            return c + d2 * d2 / (d1 - d2)
        }
    }
}

/** One way of knowing a distance, with an honest one-sigma error in metres. */
class RangeSource(val name: String, val d: Double, val sigma: Double)

object Ranging {
    /** Lens position is read in dioptres (1/m), so its error in metres grows with distance squared. */
    fun focusSigma(d: Double) = max(0.008, 0.12 * d * d)
    fun depthSigma(d: Double, conf: Double) = (0.012 + 0.02 * d) / conf.coerceIn(0.15, 1.0)
    fun planeSigma(d: Double) = 0.008 + 0.012 * d

    /** Inverse-variance average of every source that agrees with the most trusted one. */
    fun fuse(all: List<RangeSource>): RangeSource? {
        val best = all.minByOrNull { it.sigma } ?: return null
        val ok = all.filter { abs(it.d - best.d) <= 3 * hypot(it.sigma, best.sigma) }
        val w = ok.sumOf { 1 / it.sigma.pow(2) }
        return RangeSource(ok.joinToString(" + ") { it.name }, ok.sumOf { it.d / it.sigma.pow(2) } / w, sqrt(1 / w))
    }
}
