package com.ab0x.spatial.core

import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.max

/** A raw depth picture: 16-bit millimetres and 8-bit confidence, with the pinhole camera that took it. */
class DepthPicture(
    val w: Int, val h: Int, private val mm: ByteBuffer, private val mmRow: Int, private val sure: ByteBuffer, private val sureRow: Int,
    val fx: Float, val fy: Float, val cx: Float, val cy: Float,
) {
    fun metres(x: Int, y: Int) = (mm.getShort(y * mmRow + x * 2).toInt() and 0xFFFF) / 1000f
    fun sure(x: Int, y: Int) = (sure.get(y * sureRow + x).toInt() and 255) / 255f

    /** Median depth, mean confidence and spread of a small patch in the middle. */
    fun centre(half: Int = 3): Triple<Double, Double, Double>? {
        val v = ArrayList<Double>(); var q = 0.0
        for (y in h / 2 - half..h / 2 + half) for (x in w / 2 - half..w / 2 + half) { val d = metres(x, y); if (d > 0) { v += d.toDouble(); q += sure(x, y) } }
        if (v.size < 8) return null
        val med = v.sorted()[v.size / 2]
        return Triple(med, q / v.size, v.map { abs(it - med) }.sorted()[v.size / 2] * 1.5)
    }

    /** Places confident pixels in the room. [m] is the camera's pose as a column-major matrix, looking along -Z with +Y up. */
    fun gather(m: FloatArray, into: VoxelCloud, minSure: Float = .45f, near: Float = .15f, far: Float = 5f) {
        val step = max(1, w / 80)
        for (y in step / 2 until h step step) for (x in step / 2 until w step step) {
            val q = sure(x, y); if (q < minSure) continue
            val z = metres(x, y); if (z < near || z > far) continue
            val a = (x - cx) / fx * z; val b = (cy - y) / fy * z; val e = -z
            into.add(m[0] * a + m[4] * b + m[8] * e + m[12], m[1] * a + m[5] * b + m[9] * e + m[13], m[2] * a + m[6] * b + m[10] * e + m[14], q / (1 + z))
        }
    }
}
