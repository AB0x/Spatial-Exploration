package com.ab0x.spatial

import com.ab0x.spatial.core.*
import kotlin.math.*
import kotlin.random.Random

/** Plain checks with known answers. Runs under JUnit in CI and as a main() on any JVM. */
class CoreTest {
    private fun near(want: Double, got: Double, tol: Double, what: String) =
        check(abs(want - got) <= tol) { "$what: wanted $want ± $tol, got $got" }

    fun atmosphere() {
        near(0.0, Air.altitude(1013.25), 0.01, "sea level")
        near(1000.0, Air.altitude(898.75), 1.0, "ISA 1000 m")
        near(612.0, Air.altitude(940.0, Air.qnhFor(940.0, 612.0)), 0.01, "qnh round trip")
        near(100.0, Air.boilingPoint(1013.25), 0.1, "boiling at sea level")
        near(8.4, Air.metresPerHpa(1013.25, 15.0), 0.1, "m per hPa")
        near(1.225, Air.density(1013.25, 15.0), 0.002, "density")
    }

    fun altitudeFusion() {
        val f = AltitudeFusion(); val r = Random(1)
        repeat(300) { f.gps(it.toDouble(), 620 + r.nextDouble(-8.0, 8.0), 6.0, 575.0) }
        near(45.0, f.bias, 1.5, "fused bias")
    }

    fun depth() {
        val d = 0.05; val s = 0.02
        near(d, Magnetics.depth(1 / d.pow(3), 1 / (d + s).pow(3), s)!!.second, 1e-6, "compact depth")
        near(d, Magnetics.depth(1 / d.pow(2), 1 / (d + s).pow(2), s)!!.first, 1e-6, "bar depth")
        check(Magnetics.depth(1.0, 1.0, s) == null)
        near(10.0, Magnetics.singleCoreAmps(10 * 0.2 / 0.05, 0.05), 1e-6, "single core")
        val b = 0.2 * 10 * (1 / (0.05 - 0.003) - 1 / (0.05 + 0.003))
        near(10.0, Magnetics.twinCoreAmps(b, 0.05, 0.006), 0.05, "twin core")
    }

    /** 60 Hz is recoverable at 100 samples/s because the frequency is known, even though it aliases. */
    fun mains() {
        val r = Random(3); var t = 0.0
        val ts = DoubleArray(200) { t += 0.01 + r.nextDouble(-2e-4, 2e-4); t }
        fun sig(f: Double, a: Double) = Array(3) { ax -> DoubleArray(200) { a * (ax + 1) * sin(2 * PI * f * ts[it] + ax) + 40 + r.nextDouble(-0.4, 0.4) } }
        val m = MainsFit.measure(ts, sig(60.0, 1.0), 60.0)
        near(sqrt(14.0 / 2), m.rms, 0.15, "60 Hz rms"); check(m.snr > 8) { "snr ${m.snr}" }
        val q = MainsFit.measure(ts, sig(60.0, 0.0), 60.0); check(q.snr < 3) { "quiet snr ${q.snr}" }
        near(40.0, Magnetics.alias(60.0, 100.0), 1e-9, "alias")
    }

    fun thermal() {
        val m = ThermalModel()
        m.calibrate(listOf(ThermalModel.Ref(30.0, 34.0, 25.0))); near(25.0, m.air(30.0, 34.0), 1e-9, "one point")
        m.calibrate(listOf(ThermalModel.Ref(30.0, 34.0, 27.0), ThermalModel.Ref(33.0, 41.0, 27.0)))
        near(27.0, m.air(30.0, 34.0), 1e-6, "two point a"); near(27.0, m.air(33.0, 41.0), 1e-6, "two point b"); near(0.75, m.beta, 1e-6, "beta")
        fun c(x: Double) = 24 + 10 * exp(-x)
        near(24.0, ThermalModel.settle(c(0.0), c(0.5), c(1.0))!!, 1e-6, "settle")
    }

    fun tap() {
        val fs = 48000; val r = Random(5)
        fun knock(f: Double, tau: Double) = FloatArray(fs) { if (it < 4800) (r.nextDouble(-1.0, 1.0) * 0.001).toFloat() else { val t = (it - 4800.0) / fs; (0.5 * exp(-t / tau) * sin(2 * PI * f * t) + r.nextDouble(-1.0, 1.0) * 0.001).toFloat() } }
        val x = knock(2000.0, 0.05); val at = Tap.onset(x, 0, x.size, 0.001)
        near(4800.0, at.toDouble(), 20.0, "onset")
        val s = Tap.analyse(x, at, fs); near(2000.0, s.peakHz, 15.0, "peak"); near(115.0, s.decayMs, 12.0, "decay of 20 dB")
        fun sig(f: Double, tau: Double) = knock(f, tau).let { Tap.analyse(it, Tap.onset(it, 0, it.size, 0.001), fs).vector() }
        val set = List(4) { Sample("Steel", sig(3000.0 + 60 * it, 0.06)) } + List(4) { Sample("Wood", sig(600.0 + 20 * it, 0.008)) }
        check(Knn.classify(sig(3080.0, 0.055), set).first[0].label == "Steel"); check(Knn.classify(sig(640.0, 0.009), set).first[0].label == "Wood")
    }

    private fun watertight(m: Mesh, what: String) {
        check(m.triangles > 0) { "$what empty" }
        val e = HashMap<Pair<Int, Int>, Int>()
        for (i in 0 until m.triangles) for (k in 0..2) e.merge(m.tri[3 * i + k] to m.tri[3 * i + (k + 1) % 3], 1, Int::plus)
        val bad = e.count { (k, n) -> e[k.second to k.first] != n }
        check(bad == 0) { "$what: $bad unmatched edges of ${e.size}" }
    }

    private fun volume(m: Mesh) = (0 until m.triangles).sumOf { (m.at(m.tri[3 * it]) dot (m.at(m.tri[3 * it + 1]) cross m.at(m.tri[3 * it + 2]))).toDouble() } / 6

    fun geometry() {
        val sq = listOf(V3(0f, 0f, 0f), V3(1f, 0f, 0f), V3(1f, 0f, 1f), V3(0f, 0f, 1f))
        near(1.0, Shape.area(sq).toDouble(), 1e-6, "area")
        val line = List(50) { V3(it / 49f, 0f, if (it == 25) 0.2f else 0f) }; check(Shape.simplify(line, 0.01f).size in 4..5)
        val circle = List(80) { val a = 2 * PI * it / 80; V3(cos(a).toFloat() * 0.3f, 1 + sin(a).toFloat() * 0.3f, 2f) }
        check(abs(Shape.fitPlane(circle).n.z) > 0.999f)
        val sm = Shape.smooth(circle, true); near(0.3, (sm[0] - V3(0f, 1f, 2f)).len.toDouble(), 0.003, "smoothing keeps size")
        val rod = Mesher.tube(Stroke(0, 0.02f, listOf(V3(0f, 0f, 0f), V3(0f, 1f, 0f))), 32)
        watertight(rod, "rod"); near(PI * 0.0001, volume(rod), 5e-6, "rod volume, outward facing")
        val ring = Mesher.tube(Stroke(0, 0.02f, circle, true)); watertight(ring, "ring"); check(volume(ring) > 0)
        val v = VoxelCloud(); val r = Random(2)
        repeat(60000) { v.add(r.nextFloat(), 0f + r.nextFloat() * 0.004f, r.nextFloat(), 1f) }
        val skin = Mesher.skin(v.toArray()); watertight(skin, "skin"); check(volume(skin) > 0) { "skin inside out" }
        val sc = Scene(listOf(Stroke(0xff00ff, 0.01f, circle, true)), sq, v.toArray())
        val back = Scene.read(sc.write()); check(back.strokes[0].pts == circle && back.strokes[0].closed && back.marks == sq && back.cloud.contentEquals(sc.cloud))
        val cl = v.toArray() + floatArrayOf(5f, 5f, 5f); check(Shape.denoise(cl).size == v.toArray().size) { "denoise" }
        for (f in Format.entries) check(Export.bytes(sc, f).size > 500) { f.name }
        System.getProperty("out")?.let { o -> val small = Scene(sc.strokes, sq); for (f in Format.entries) java.io.File(o, "t.${f.ext}").writeBytes(Export.bytes(small, f)) }
    }

    /** A camera at (1, 2, 3) turned 90° left looks along -X. A wall 2 m ahead must land on x = -1, the right way up and round. */
    fun depthPicture() {
        val w = 160; val h = 90; val row = 336
        val mm = java.nio.ByteBuffer.allocate(row * h).order(java.nio.ByteOrder.LITTLE_ENDIAN); val sure = java.nio.ByteBuffer.allocate(w * h)
        for (y in 0 until h) for (x in 0 until w) { mm.putShort(y * row + x * 2, 2000); sure.put(y * w + x, if (x >= 80 && y < 45) 230.toByte() else 20) }
        val d = DepthPicture(w, h, mm, row, sure, w, 130f, 130f, 80f, 45f)
        near(2.0, d.centre()!!.first, 1e-6, "centre depth")
        val c = VoxelCloud(); d.gather(floatArrayOf(0f, 0f, -1f, 0f, 0f, 1f, 0f, 0f, 1f, 0f, 0f, 0f, 1f, 2f, 3f, 1f), c); val p = c.toArray()
        check(p.isNotEmpty())
        // Only the upper right quarter was trusted: up is +Y, and right of a camera facing -X is -Z.
        for (i in 0 until p.size / 3) { near(-1.0, p[3 * i].toDouble(), 1e-4, "wall"); check(p[3 * i + 1] >= 2f && p[3 * i + 2] <= 3f) { "flipped" } }
        val s = Ranging.fuse(listOf(RangeSource("a", 2.0, .03), RangeSource("b", 2.02, .05), RangeSource("wild", 5.0, .2)))!!
        check(s.d in 2.0..2.02 && s.sigma < .03 && "wild" !in s.name) { "fusion" }
    }

    @org.junit.Test fun all() { depthPicture(); atmosphere(); altitudeFusion(); depth(); mains(); thermal(); tap(); geometry() }
}
