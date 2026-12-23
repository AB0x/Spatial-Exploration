package com.ab0x.spatial.core

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import kotlin.math.max

enum class Format(val ext: String, val mime: String, val title: String, val note: String) {
    STL("stl", "model/stl", "STL", "3D printing, millimetres"),
    GLB("glb", "model/gltf-binary", "GLB", "3D viewers and AR"),
    OBJ("obj", "model/obj", "OBJ", "3D editors"),
    PLY("ply", "application/octet-stream", "PLY", "Point cloud tools"),
    DXF("dxf", "image/vnd.dxf", "DXF", "CAD, 3D, metres"),
    SVG("svg", "image/svg+xml", "SVG", "Flat drawing, true scale"),
    CSV("csv", "text/csv", "CSV", "Coordinates"),
}

object Export {
    fun bytes(s: Scene, f: Format): ByteArray = when (f) {
        Format.STL -> stl(Mesher.solid(s))
        Format.GLB -> glb(Mesher.solid(s))
        Format.OBJ -> obj(Mesher.solid(s)).toByteArray()
        Format.PLY -> ply(s)
        Format.DXF -> dxf(s).toByteArray()
        Format.SVG -> svg(s).toByteArray()
        Format.CSV -> csv(s).toByteArray()
    }

    private fun n(v: Float) = String.format(Locale.US, "%.4f", v)
    private fun hex(c: Int) = String.format("#%06x", c and 0xffffff)

    /** Binary STL, Z up, millimetres, which is what slicers assume. */
    fun stl(m: Mesh): ByteArray {
        val b = ByteBuffer.allocate(84 + 50 * m.triangles).order(ByteOrder.LITTLE_ENDIAN)
        b.put("Spatial Exploration".toByteArray()); b.position(80); b.putInt(m.triangles)
        fun put(p: V3, k: Float) { b.putFloat(p.x * k); b.putFloat(-p.z * k); b.putFloat(p.y * k) }
        for (i in 0 until m.triangles) {
            val a = m.at(m.tri[3 * i]); val c = m.at(m.tri[3 * i + 1]); val d = m.at(m.tri[3 * i + 2])
            put(((c - a) cross (d - a)).unit(), 1f); put(a, 1000f); put(c, 1000f); put(d, 1000f); b.putShort(0)
        }
        return b.array()
    }

    fun obj(m: Mesh) = buildString {
        append("# Spatial Exploration, metres, Y up\n")
        for (i in 0 until m.v.size / 3) append("v ${n(m.v[3 * i])} ${n(m.v[3 * i + 1])} ${n(m.v[3 * i + 2])}\n")
        for (i in 0 until m.triangles) append("f ${m.tri[3 * i] + 1} ${m.tri[3 * i + 1] + 1} ${m.tri[3 * i + 2] + 1}\n")
    }

    private fun points(s: Scene) = s.strokes.flatMap { it.pts } + s.marks +
        List(s.cloudSize) { V3(s.cloud[3 * it], s.cloud[3 * it + 1], s.cloud[3 * it + 2]) }

    fun ply(s: Scene): ByteArray {
        val p = points(s)
        val head = "ply\nformat binary_little_endian 1.0\ncomment Spatial Exploration, metres, Y up\nelement vertex ${p.size}\nproperty float x\nproperty float y\nproperty float z\nend_header\n".toByteArray()
        val b = ByteBuffer.allocate(p.size * 12).order(ByteOrder.LITTLE_ENDIAN)
        p.forEach { b.putFloat(it.x); b.putFloat(it.y); b.putFloat(it.z) }
        return head + b.array()
    }

    fun glb(m: Mesh): ByteArray {
        val nv = m.v.size / 3
        val nor = Array(nv) { V3(0f, 0f, 0f) }
        for (i in 0 until m.triangles) {
            val (a, b, c) = Triple(m.tri[3 * i], m.tri[3 * i + 1], m.tri[3 * i + 2])
            val f = (m.at(b) - m.at(a)) cross (m.at(c) - m.at(a)); nor[a] += f; nor[b] += f; nor[c] += f
        }
        val bin = ByteBuffer.allocate(nv * 24 + m.tri.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        m.v.forEach { bin.putFloat(it) }
        nor.forEach { val u = it.unit(); bin.putFloat(u.x); bin.putFloat(u.y); bin.putFloat(u.z) }
        m.tri.forEach { bin.putInt(it) }
        val lo = FloatArray(3) { Float.MAX_VALUE }; val hi = FloatArray(3) { -Float.MAX_VALUE }
        for (i in m.v.indices) { if (m.v[i] < lo[i % 3]) lo[i % 3] = m.v[i]; if (m.v[i] > hi[i % 3]) hi[i % 3] = m.v[i] }
        val json = """{"asset":{"version":"2.0","generator":"Spatial Exploration"},"scene":0,"scenes":[{"nodes":[0]}],"nodes":[{"mesh":0}],""" +
            """"materials":[{"doubleSided":true,"pbrMetallicRoughness":{"baseColorFactor":[0.92,0.25,0.5,1],"metallicFactor":0,"roughnessFactor":0.7}}],""" +
            """"meshes":[{"primitives":[{"attributes":{"POSITION":0,"NORMAL":1},"indices":2,"material":0}]}],""" +
            """"buffers":[{"byteLength":${bin.capacity()}}],"bufferViews":[{"buffer":0,"byteOffset":0,"byteLength":${nv * 12},"target":34962},""" +
            """{"buffer":0,"byteOffset":${nv * 12},"byteLength":${nv * 12},"target":34962},{"buffer":0,"byteOffset":${nv * 24},"byteLength":${m.tri.size * 4},"target":34963}],""" +
            """"accessors":[{"bufferView":0,"componentType":5126,"count":$nv,"type":"VEC3","min":[${lo.joinToString()}],"max":[${hi.joinToString()}]},""" +
            """{"bufferView":1,"componentType":5126,"count":$nv,"type":"VEC3"},{"bufferView":2,"componentType":5125,"count":${m.tri.size},"type":"SCALAR"}]}"""
        val j = json.toByteArray().let { it + ByteArray((4 - it.size % 4) % 4) { 32 } }
        val o = ByteBuffer.allocate(28 + j.size + bin.capacity()).order(ByteOrder.LITTLE_ENDIAN)
        o.putInt(0x46546C67).putInt(2).putInt(o.capacity()).putInt(j.size).putInt(0x4E4F534A).put(j)
            .putInt(bin.capacity()).putInt(0x004E4942).put(bin.array())
        return o.array()
    }

    /** R12 DXF, the version every CAD program reads. Z up, metres. */
    fun dxf(s: Scene) = buildString {
        fun g(code: Int, v: Any) { append(code).append('\n').append(v).append('\n') }
        fun xyz(p: V3) { g(10, n(p.x)); g(20, n(-p.z)); g(30, n(p.y)) }
        fun poly(p: List<V3>, layer: String, closed: Boolean) {
            g(0, "POLYLINE"); g(8, layer); g(66, 1); g(10, "0.0"); g(20, "0.0"); g(30, "0.0"); g(70, if (closed) 9 else 8)
            p.forEach { g(0, "VERTEX"); g(8, layer); xyz(it); g(70, 32) }
            g(0, "SEQEND"); g(8, layer)
        }
        g(0, "SECTION"); g(2, "HEADER"); g(9, "\$ACADVER"); g(1, "AC1009"); g(9, "\$INSUNITS"); g(70, 6); g(0, "ENDSEC")
        g(0, "SECTION"); g(2, "TABLES"); g(0, "TABLE"); g(2, "LAYER"); g(70, 3)
        for ((name, c) in listOf("STROKES" to 6, "SURVEY" to 1, "CLOUD" to 8)) { g(0, "LAYER"); g(2, name); g(70, 0); g(62, c); g(6, "CONTINUOUS") }
        g(0, "ENDTAB"); g(0, "ENDSEC")
        g(0, "SECTION"); g(2, "ENTITIES")
        s.strokes.forEach { if (it.pts.size > 1) poly(it.pts, "STROKES", it.closed) }
        if (s.marks.size > 1) poly(s.marks, "SURVEY", s.marks.size > 2)
        s.marks.forEach { g(0, "POINT"); g(8, "SURVEY"); xyz(it) }
        for (i in 0 until s.cloudSize) { g(0, "POINT"); g(8, "CLOUD"); xyz(V3(s.cloud[3 * i], s.cloud[3 * i + 1], s.cloud[3 * i + 2])) }
        g(0, "ENDSEC"); g(0, "EOF")
    }

    /** Projects onto the best-fit plane, one SVG millimetre per real millimetre. */
    fun svg(s: Scene): String {
        val outline = s.strokes.flatMap { it.pts } + s.marks
        val pl = Shape.fitPlane(outline.ifEmpty { points(s) })
        fun f(p: V3) = pl.flat(p).let { (it.first * 1000) to (-it.second * 1000) }
        val all = points(s).map(::f)
        val x0 = (all.minOfOrNull { it.first } ?: 0f) - 20; val y0 = (all.minOfOrNull { it.second } ?: 0f) - 20
        val w = (all.maxOfOrNull { it.first } ?: 0f) + 20 - x0; val h = (all.maxOfOrNull { it.second } ?: 0f) + 20 - y0
        fun line(p: List<V3>, closed: Boolean, c: String, sw: Float) = "<${if (closed) "polygon" else "polyline"} points=\"${p.joinToString(" ") { val q = f(it); "${n(q.first)},${n(q.second)}" }}\" fill=\"none\" stroke=\"$c\" stroke-width=\"${n(sw)}\" stroke-linecap=\"round\" stroke-linejoin=\"round\"/>\n"
        return buildString {
            append("<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"${n(w)}mm\" height=\"${n(h)}mm\" viewBox=\"${n(x0)} ${n(y0)} ${n(w)} ${n(h)}\">\n")
            for (i in 0 until s.cloudSize step max(1, s.cloudSize / 20000)) { val q = f(V3(s.cloud[3 * i], s.cloud[3 * i + 1], s.cloud[3 * i + 2])); append("<circle cx=\"${n(q.first)}\" cy=\"${n(q.second)}\" r=\"4\" fill=\"#8a9299\"/>\n") }
            s.strokes.forEach { append(line(it.pts, it.closed, hex(it.color), it.width * 1000)) }
            if (s.marks.size > 1) append(line(s.marks, s.marks.size > 2, "#e5407a", 6f))
            append("</svg>\n")
        }
    }

    fun csv(s: Scene) = buildString {
        append("kind,index,x_m,y_up_m,z_m\n")
        s.strokes.forEachIndexed { i, k -> k.pts.forEach { append("stroke,$i,${n(it.x)},${n(it.y)},${n(it.z)}\n") } }
        s.marks.forEachIndexed { i, p -> append("point,$i,${n(p.x)},${n(p.y)},${n(p.z)}\n") }
        for (i in 0 until s.cloudSize) append("cloud,$i,${n(s.cloud[3 * i])},${n(s.cloud[3 * i + 1])},${n(s.cloud[3 * i + 2])}\n")
    }
}
