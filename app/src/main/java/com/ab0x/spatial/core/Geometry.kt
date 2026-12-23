package com.ab0x.spatial.core

import kotlin.math.*

data class V3(val x: Float, val y: Float, val z: Float) {
    operator fun plus(o: V3) = V3(x + o.x, y + o.y, z + o.z)
    operator fun minus(o: V3) = V3(x - o.x, y - o.y, z - o.z)
    operator fun times(k: Float) = V3(x * k, y * k, z * k)
    infix fun dot(o: V3) = x * o.x + y * o.y + z * o.z
    infix fun cross(o: V3) = V3(y * o.z - z * o.y, z * o.x - x * o.z, x * o.y - y * o.x)
    val len get() = sqrt(this dot this)
    fun unit(): V3 { val l = len; return if (l < 1e-9f) V3(0f, 1f, 0f) else this * (1 / l) }
}

class Stroke(val color: Int, val width: Float, val pts: List<V3>, val closed: Boolean = false) {
    fun with(p: List<V3>, c: Boolean = closed) = Stroke(color, width, p, c)
    val loop get() = if (closed && pts.size > 2) pts + pts[0] else pts
    val length get() = loop.zipWithNext { a, b -> (b - a).len }.sum()
}

/** Anything the app captures: strokes (air drawing), taps (survey points) and a cloud (sweep). Y is up, metres. */
class Scene(val strokes: List<Stroke> = emptyList(), val marks: List<V3> = emptyList(), val cloud: FloatArray = FloatArray(0)) {
    val cloudSize get() = cloud.size / 3
    val isEmpty get() = strokes.isEmpty() && marks.isEmpty() && cloud.isEmpty()
    fun map(f: (V3) -> V3) = Scene(
        strokes.map { it.with(it.pts.map(f)) }, marks.map(f),
        FloatArray(cloud.size).also { o -> for (i in 0 until cloudSize) { val p = f(V3(cloud[3 * i], cloud[3 * i + 1], cloud[3 * i + 2])); o[3 * i] = p.x; o[3 * i + 1] = p.y; o[3 * i + 2] = p.z } })

    fun bounds(): Pair<V3, V3> {
        var a = V3(Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE); var b = a * -1f
        fun add(x: Float, y: Float, z: Float) { a = V3(min(a.x, x), min(a.y, y), min(a.z, z)); b = V3(max(b.x, x), max(b.y, y), max(b.z, z)) }
        strokes.forEach { s -> s.pts.forEach { add(it.x, it.y, it.z) } }; marks.forEach { add(it.x, it.y, it.z) }
        for (i in 0 until cloudSize) add(cloud[3 * i], cloud[3 * i + 1], cloud[3 * i + 2])
        return if (isEmpty) V3(0f, 0f, 0f) to V3(0f, 0f, 0f) else a to b
    }

    fun write(): String = buildString {
        append("SPATIAL 1\n")
        for (s in strokes) { append("S ${s.color} ${s.width} ${if (s.closed) 1 else 0}\n"); s.pts.forEach { append("${it.x} ${it.y} ${it.z}\n") } }
        if (marks.isNotEmpty()) { append("M\n"); marks.forEach { append("${it.x} ${it.y} ${it.z}\n") } }
        if (cloud.isNotEmpty()) { append("C\n"); for (i in 0 until cloudSize) append("${cloud[3 * i]} ${cloud[3 * i + 1]} ${cloud[3 * i + 2]}\n") }
    }

    companion object {
        fun read(text: String): Scene {
            val strokes = ArrayList<Stroke>(); val marks = ArrayList<V3>(); val cloud = ArrayList<V3>()
            var into: MutableList<V3> = marks
            for (l in text.lineSequence().drop(1)) {
                if (l.isBlank()) continue
                val p = l.split(' ')
                when (p[0]) {
                    "S" -> { val list = ArrayList<V3>(); strokes += Stroke(p[1].toInt(), p[2].toFloat(), list, p.getOrNull(3) == "1"); into = list }
                    "M" -> into = marks
                    "C" -> into = cloud
                    else -> into += V3(p[0].toFloat(), p[1].toFloat(), p[2].toFloat())
                }
            }
            return Scene(strokes, marks, FloatArray(cloud.size * 3) { val v = cloud[it / 3]; when (it % 3) { 0 -> v.x; 1 -> v.y; else -> v.z } })
        }
    }
}

object Shape {
    /** Taubin smoothing: removes hand tremor without shrinking the shape. */
    fun smooth(p: List<V3>, closed: Boolean = false, rounds: Int = 6): List<V3> {
        if (p.size < 4) return p
        var a = p
        repeat(rounds) { for (k in floatArrayOf(0.5f, -0.53f)) a = a.indices.map { i ->
            if (!closed && (i == 0 || i == a.lastIndex)) a[i]
            else { val m = (a[(i - 1 + a.size) % a.size] + a[(i + 1) % a.size]) * 0.5f; a[i] + (m - a[i]) * k }
        } }
        return a
    }

    /** Ramer-Douglas-Peucker: drops points that sit within [tol] metres of the line. */
    fun simplify(p: List<V3>, tol: Float): List<V3> {
        if (p.size < 3) return p
        val keep = BooleanArray(p.size); keep[0] = true; keep[p.lastIndex] = true
        val stack = ArrayDeque(listOf(0 to p.lastIndex))
        while (stack.isNotEmpty()) {
            val (a, b) = stack.removeLast(); val ab = p[b] - p[a]; val l2 = ab dot ab
            var far = -1; var best = tol
            for (i in a + 1 until b) {
                val t = if (l2 < 1e-12f) 0f else (((p[i] - p[a]) dot ab) / l2).coerceIn(0f, 1f)
                val d = (p[i] - (p[a] + ab * t)).len
                if (d > best) { best = d; far = i }
            }
            if (far > 0) { keep[far] = true; stack.addLast(a to far); stack.addLast(far to b) }
        }
        return p.filterIndexed { i, _ -> keep[i] }
    }

    class Plane(val o: V3, val u: V3, val v: V3, val n: V3) {
        fun flat(p: V3) = ((p - o) dot u) to ((p - o) dot v)
        fun project(p: V3) = p - n * ((p - o) dot n)
    }

    /** Best-fit plane through points; axes are chosen so walls stay upright and floors read as plans. */
    fun fitPlane(pts: List<V3>): Plane {
        val c = pts.fold(V3(0f, 0f, 0f)) { a, b -> a + b } * (1f / max(1, pts.size))
        val m = Array(3) { DoubleArray(3) }
        for (p in pts) { val d = floatArrayOf(p.x - c.x, p.y - c.y, p.z - c.z); for (i in 0..2) for (j in 0..2) m[i][j] += (d[i] * d[j]).toDouble() }
        val (vals, vecs) = eigen(m)
        val k = vals.indices.minByOrNull { vals[it] } ?: 1
        var n = V3(vecs[0][k].toFloat(), vecs[1][k].toFloat(), vecs[2][k].toFloat()).unit()
        if (abs(n.y) > 0.8f) { if (n.y < 0) n = n * -1f; val u = (V3(1f, 0f, 0f) - n * n.x).unit(); return Plane(c, u, n cross u, n) }
        if (n.z < 0) n = n * -1f
        val v = (V3(0f, 1f, 0f) - n * n.y).unit()
        return Plane(c, v cross n, v, n)
    }

    /** Jacobi eigenvalues of a symmetric 3x3 matrix; eigenvectors are columns. */
    private fun eigen(a: Array<DoubleArray>): Pair<DoubleArray, Array<DoubleArray>> {
        val v = Array(3) { i -> DoubleArray(3) { if (it == i) 1.0 else 0.0 } }
        repeat(30) {
            var p = 0; var q = 1
            for ((i, j) in listOf(0 to 2, 1 to 2)) if (abs(a[i][j]) > abs(a[p][q])) { p = i; q = j }
            if (abs(a[p][q]) < 1e-15) return@repeat
            val th = 0.5 * atan2(2 * a[p][q], a[q][q] - a[p][p]); val c = cos(th); val s = sin(th)
            for (k in 0..2) { val x = a[k][p]; val y = a[k][q]; a[k][p] = c * x - s * y; a[k][q] = s * x + c * y }
            for (k in 0..2) { val x = a[p][k]; val y = a[q][k]; a[p][k] = c * x - s * y; a[q][k] = s * x + c * y }
            for (k in 0..2) { val x = v[k][p]; val y = v[k][q]; v[k][p] = c * x - s * y; v[k][q] = s * x + c * y }
        }
        return doubleArrayOf(a[0][0], a[1][1], a[2][2]) to v
    }

    /** Area enclosed by points taken in order, measured in their own plane. */
    fun area(p: List<V3>): Float {
        if (p.size < 3) return 0f
        var s = V3(0f, 0f, 0f)
        for (i in 1 until p.size - 1) s += (p[i] - p[0]) cross (p[i + 1] - p[0])
        return s.len / 2
    }

    /** Drops cloud points with fewer than [min] neighbours in the surrounding cells. */
    fun denoise(c: FloatArray, cell: Float = 0.04f, min: Int = 5): FloatArray {
        val n = HashMap<Long, Int>()
        fun q(v: Float) = floor(v / cell).toInt()
        for (i in 0 until c.size / 3) n.merge(key(q(c[3 * i]), q(c[3 * i + 1]), q(c[3 * i + 2])), 1, Int::plus)
        val out = ArrayList<Float>(c.size)
        for (i in 0 until c.size / 3) {
            val x = q(c[3 * i]); val y = q(c[3 * i + 1]); val z = q(c[3 * i + 2]); var k = 0
            for (a in -1..1) for (b in -1..1) for (d in -1..1) k += n[key(x + a, y + b, z + d)] ?: 0
            if (k > min) { out += c[3 * i]; out += c[3 * i + 1]; out += c[3 * i + 2] }
        }
        return out.toFloatArray()
    }
}

fun key(x: Int, y: Int, z: Int): Long = ((x + 1048576L) shl 42) or ((y + 1048576L) shl 21) or (z + 1048576L)

/** Averages repeated depth readings into cells so a sweep gets steadier, not just denser. */
class VoxelCloud(val cell: Float = 0.02f, val limit: Int = 150_000) {
    private class Cell(var x: Float, var y: Float, var z: Float, var w: Float)
    private val map = HashMap<Long, Cell>()
    val size get() = map.size
    var version = 0; private set

    fun add(x: Float, y: Float, z: Float, w: Float) {
        val k = key(floor(x / cell).toInt(), floor(y / cell).toInt(), floor(z / cell).toInt())
        val c = map[k]
        if (c == null) { if (map.size < limit) { map[k] = Cell(x, y, z, w); version++ }; return }
        val t = w / (c.w + w); c.x += (x - c.x) * t; c.y += (y - c.y) * t; c.z += (z - c.z) * t; c.w = min(c.w + w, 40f); version++
    }

    /** Cells seen with enough confidence to keep. */
    fun toArray(minW: Float = 0f): FloatArray {
        val a = FloatArray(map.size * 3); var n = 0
        for (c in map.values) if (c.w >= minW) { a[n++] = c.x; a[n++] = c.y; a[n++] = c.z }
        return a.copyOf(n)
    }

    fun clear() { map.clear(); version++ }
}

class Mesh(val v: FloatArray, val tri: IntArray) {
    val triangles get() = tri.size / 3
    operator fun plus(o: Mesh) = Mesh(v + o.v, tri + IntArray(o.tri.size) { o.tri[it] + v.size / 3 })
    fun at(i: Int) = V3(v[3 * i], v[3 * i + 1], v[3 * i + 2])
    companion object { val EMPTY = Mesh(FloatArray(0), IntArray(0)) }
}

object Mesher {
    /** Round, capped, watertight tube along a stroke, printable as it is. */
    fun tube(s: Stroke, sides: Int = 10): Mesh {
        val p = s.pts.fold(ArrayList<V3>()) { a, q -> if (a.isEmpty() || (q - a.last()).len > 1e-4f) a += q; a }
        if (p.size < 2) return Mesh.EMPTY
        val closed = s.closed && p.size > 2
        val r = s.width / 2; val n = p.size
        val v = ArrayList<V3>(); val t = ArrayList<Int>()
        var tan = (p[1] - p[0]).unit()
        var nor = (if (abs(tan.y) < 0.9f) V3(0f, 1f, 0f) else V3(1f, 0f, 0f)).let { (it - tan * (it dot tan)).unit() }
        for (i in 0 until n) {
            tan = (if (closed) p[(i + 1) % n] - p[(i - 1 + n) % n] else p[min(i + 1, n - 1)] - p[max(i - 1, 0)]).unit()
            nor = (nor - tan * (nor dot tan)).unit()
            val bin = tan cross nor
            for (k in 0 until sides) { val a = 2 * PI.toFloat() * k / sides; v += p[i] + (nor * cos(a) + bin * sin(a)) * r }
        }
        fun ring(a: Int, b: Int, shift: Int = 0) { for (k in 0 until sides) {
            val k2 = (k + 1) % sides; val q = (k + shift) % sides; val q2 = (k2 + shift) % sides
            t += listOf(a * sides + k, b * sides + q2, b * sides + q, a * sides + k, a * sides + k2, b * sides + q2) } }
        for (i in 0 until n - 1) ring(i, i + 1)
        if (closed) {
            // The frame twists on its way round; join with the rotation that lines the two rings up.
            val shift = (0 until sides).minByOrNull { sh -> (0 until sides).sumOf { (v[(n - 1) * sides + it] - v[(it + sh) % sides]).len.toDouble() } } ?: 0
            ring(n - 1, 0, shift)
        } else {
            v += p[0]; v += p[n - 1]; val a = v.size - 2; val b = v.size - 1
            for (k in 0 until sides) { val k2 = (k + 1) % sides; t += listOf(a, k2, k, b, (n - 1) * sides + k, (n - 1) * sides + k2) }
        }
        return Mesh(flat(v), t.toIntArray())
    }

    /** Surface nets over a softened occupancy field: turns a cloud into a closed, printable skin. */
    fun skin(c: FloatArray, cell: Float = 0.03f): Mesh {
        val f = HashMap<Long, Float>(); val cells = HashSet<Triple<Int, Int, Int>>()
        for (i in 0 until c.size / 3) {
            val gx = c[3 * i] / cell; val gy = c[3 * i + 1] / cell; val gz = c[3 * i + 2] / cell
            val x = gx.roundToInt(); val y = gy.roundToInt(); val z = gz.roundToInt()
            for (a in -2..2) for (b in -2..2) for (d in -2..2) {
                val r2 = (x + a - gx).pow(2) + (y + b - gy).pow(2) + (z + d - gz).pow(2)
                val w = exp(-r2 * 1.1f); if (w < 0.02f) continue
                f.merge(key(x + a, y + b, z + d), w, ::max); cells += Triple(x + a, y + b, z + d)
            }
        }
        val iso = 0.35f
        fun at(x: Int, y: Int, z: Int) = f[key(x, y, z)] ?: 0f
        val id = HashMap<Long, Int>(); val v = ArrayList<V3>()
        fun vert(x: Int, y: Int, z: Int): Int = id.getOrPut(key(x, y, z)) {
            var sx = 0f; var sy = 0f; var sz = 0f; var n = 0
            val g = FloatArray(8) { at(x + (it and 1), y + (it shr 1 and 1), z + (it shr 2)) }
            for (i in 0 until 8) for (bit in intArrayOf(1, 2, 4)) if (i and bit == 0) {
                val j = i or bit; if ((g[i] > iso) == (g[j] > iso)) continue
                val t = (iso - g[i]) / (g[j] - g[i])
                sx += (i and 1) + if (bit == 1) t else 0f; sy += (i shr 1 and 1) + if (bit == 2) t else 0f; sz += (i shr 2) + if (bit == 4) t else 0f; n++
            }
            v += V3((x + sx / max(n, 1)) * cell, (y + sy / max(n, 1)) * cell, (z + sz / max(n, 1)) * cell); v.size - 1
        }
        val t = ArrayList<Int>()
        for ((x, y, z) in cells) {
            if (at(x, y, z) <= iso) continue
            for (ax in 0..2) for (dir in intArrayOf(1, -1)) {
                val nx = x + if (ax == 0) dir else 0; val ny = y + if (ax == 1) dir else 0; val nz = z + if (ax == 2) dir else 0
                if (at(nx, ny, nz) > iso) continue
                val bx = min(x, nx); val by = min(y, ny); val bz = min(z, nz)
                val q = when (ax) {
                    0 -> intArrayOf(vert(bx, by - 1, bz - 1), vert(bx, by, bz - 1), vert(bx, by, bz), vert(bx, by - 1, bz))
                    1 -> intArrayOf(vert(bx - 1, by, bz - 1), vert(bx - 1, by, bz), vert(bx, by, bz), vert(bx, by, bz - 1))
                    else -> intArrayOf(vert(bx - 1, by - 1, bz), vert(bx, by - 1, bz), vert(bx, by, bz), vert(bx - 1, by, bz))
                }
                t += if (dir > 0) listOf(q[0], q[1], q[2], q[0], q[2], q[3]) else listOf(q[0], q[2], q[1], q[0], q[3], q[2])
            }
        }
        return Mesh(flat(v), t.toIntArray())
    }

    private fun flat(v: List<V3>) = FloatArray(v.size * 3) { val p = v[it / 3]; when (it % 3) { 0 -> p.x; 1 -> p.y; else -> p.z } }

    /** Everything solid in a scene. Survey points become a thin closed outline. */
    fun solid(s: Scene): Mesh {
        var m = s.strokes.fold(Mesh.EMPTY) { a, k -> a + tube(k) }
        if (s.marks.size > 1) m += tube(Stroke(0, 0.02f, s.marks, s.marks.size > 2))
        if (s.cloud.isNotEmpty()) m += skin(s.cloud)
        return m
    }
}
