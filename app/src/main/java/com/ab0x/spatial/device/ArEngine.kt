package com.ab0x.spatial.device

import android.app.Activity
import android.opengl.GLES11Ext
import android.opengl.GLES20.*
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.view.Surface
import androidx.compose.runtime.*
import com.ab0x.spatial.core.*
import com.google.ar.core.*
import com.google.ar.core.exceptions.*
import java.nio.*
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.*

enum class ArMode { RANGE, MAP, DRAW }

class ArReading(
    val tracking: Boolean = false, val why: String = "Starting", val best: RangeSource? = null, val sources: List<RangeSource> = emptyList(),
    val depthConf: Double = 0.0, val depthSpread: Double = Double.NaN, val dioptre: Double = Double.NaN, val lensStill: Boolean = false,
    val features: Int = 0, val planes: Int = 0, val depthSize: String = "–", val fps: Double = 0.0, val pose: V3 = V3(0f, 0f, 0f), val tiltDeg: Double = 0.0,
)

/**
 * One ARCore session shared by the distance, map and drawing tools.
 * It draws the camera, captured points and strokes, and publishes a reading every frame.
 */
class ArEngine(val mode: ArMode, private val prefs: Prefs) : GLSurfaceView.Renderer {
    var reading by mutableStateOf(ArReading()); private set
    var session: Session? = null; private set
    var version by mutableIntStateOf(0); private set

    // Controls, written by the UI and read on the GL thread.
    @Volatile var dimCamera = 0.72f
    @Volatile var sweeping = false
    @Volatile var pen = false
    @Volatile var reach = 0.25f
    @Volatile var penWidth = 0.008f
    @Volatile var penColor = 0xFF5C93
    @Volatile var focusTrim = prefs.num("focusTrim", 0.0)

    private val lock = Any()
    private val marks = ArrayList<V3>()
    private val strokes = ArrayList<Stroke>()
    private var live: ArrayList<V3>? = null
    private val cloud = VoxelCloud()
    val cloudSize get() = cloud.size
    val markList: List<V3> get() = synchronized(lock) { marks.toList() }
    val strokeCount get() = synchronized(lock) { strokes.size }
    val inkLength get() = synchronized(lock) { strokes.sumOf { it.length.toDouble() } }
    fun scene() = synchronized(lock) { Scene(strokes.toList(), marks.toList(), cloud.toArray(if (cloud.size > 3000) 1.2f else 0f)) }
    fun undo() { synchronized(lock) { if (mode == ArMode.DRAW) strokes.removeLastOrNull() else marks.removeLastOrNull() }; version++ }
    fun clear() { synchronized(lock) { strokes.clear(); marks.clear(); cloud.clear(); live = null }; version++ }

    @Volatile private var wantMark = false
    fun mark() { wantMark = true }

    fun open(a: Activity) {
        if (session != null) return
        val s = Session(a)
        s.configure(Config(s).apply {
            depthMode = if (s.isDepthModeSupported(Config.DepthMode.AUTOMATIC)) Config.DepthMode.AUTOMATIC else Config.DepthMode.DISABLED
            // Auto focus is what fires the laser, so the lens position carries its answer.
            focusMode = if (mode == ArMode.RANGE) Config.FocusMode.AUTO else Config.FocusMode.FIXED
            planeFindingMode = if (mode == ArMode.DRAW) Config.PlaneFindingMode.DISABLED else Config.PlaneFindingMode.HORIZONTAL_AND_VERTICAL
            updateMode = Config.UpdateMode.LATEST_CAMERA_IMAGE
            lightEstimationMode = Config.LightEstimationMode.DISABLED
        })
        session = s
    }

    fun close() { val s = session; session = null; if (s != null) Thread { runCatching { s.close() } }.start() }

    // ---- drawing ----
    private var w = 1; private var h = 1; private var tex = 0; private var bg = 0; private var dots = 0; private var resized = true
    private val ndc = floats(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)); private val uv = floats(FloatArray(8))
    private val view = FloatArray(16); private val proj = FloatArray(16); private val vp = FloatArray(16)
    private var cloudBuf = floats(FloatArray(3)); private var cloudN = 0; private var cloudV = -1; private var cloudAt = 0L
    private var lastDepth = 0L; private var lastFrame = 0L; private var frameN = 0; private var fpsAt = 0L; private var fps = 0.0
    private val smooth = ArrayDeque<Double>()

    private fun floats(a: FloatArray): FloatBuffer = ByteBuffer.allocateDirect(a.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().put(a).also { it.position(0) }
    private fun program(v: String, f: String): Int {
        val p = glCreateProgram()
        for ((t, src) in listOf(GL_VERTEX_SHADER to v, GL_FRAGMENT_SHADER to f)) { val s = glCreateShader(t); glShaderSource(s, src); glCompileShader(s); val ok = IntArray(1); glGetShaderiv(s, GL_COMPILE_STATUS, ok, 0); if (ok[0] == 0) android.util.Log.w("SpatialAR", "shader: " + glGetShaderInfoLog(s)); glAttachShader(p, s) }
        glLinkProgram(p); return p
    }

    override fun onSurfaceCreated(gl: GL10?, c: EGLConfig?) {
        val t = IntArray(1); glGenTextures(1, t, 0); tex = t[0]
        glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, tex)
        for ((k, v) in listOf(GL_TEXTURE_WRAP_S to GL_CLAMP_TO_EDGE, GL_TEXTURE_WRAP_T to GL_CLAMP_TO_EDGE, GL_TEXTURE_MIN_FILTER to GL_LINEAR, GL_TEXTURE_MAG_FILTER to GL_LINEAR)) glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, k, v)
        bg = program("attribute vec2 p; attribute vec2 t; varying vec2 u; void main(){ u=t; gl_Position=vec4(p,0.,1.); }",
            "#extension GL_OES_EGL_image_external : require\nprecision mediump float; uniform samplerExternalOES s; uniform float k; varying vec2 u; void main(){ vec3 c=texture2D(s,u).rgb; float g=dot(c,vec3(.3,.59,.11)); gl_FragColor=vec4(mix(vec3(g),c,.55)*k,1.); }")
        dots = program("uniform mat4 m; uniform float r; uniform float lim; uniform float low; attribute vec3 p; varying float y; void main(){ gl_Position=m*vec4(p,1.); y=p.y; gl_PointSize=clamp(r/gl_Position.w,low,lim); }",
            "precision mediump float; uniform vec4 a; uniform vec4 b; uniform vec2 yr; varying float y; void main(){ vec2 q=gl_PointCoord*2.-1.; float d=dot(q,q); if(d>1.) discard; vec4 c=mix(a,b,clamp((y-yr.x)/(yr.y-yr.x),0.,1.)); gl_FragColor=vec4(c.rgb*(1.-.35*d),c.a); }")
        resized = true
    }

    override fun onSurfaceChanged(gl: GL10?, ww: Int, hh: Int) { w = ww; h = hh; resized = true; glViewport(0, 0, w, h) }

    override fun onDrawFrame(gl: GL10?) {
        glClearColor(.08f, .09f, .1f, 1f); glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
        val s = session ?: return
        try {
            if (resized) { s.setDisplayGeometry(Surface.ROTATION_0, w, h); resized = false }
            s.setCameraTextureName(tex)
            val f = s.update(); val cam = f.camera
            f.transformCoordinates2d(Coordinates2d.OPENGL_NORMALIZED_DEVICE_COORDINATES, ndc.also { it.position(0) }, Coordinates2d.TEXTURE_NORMALIZED, uv.also { it.position(0) })
            if (f.timestamp != 0L) drawCamera()
            step(s, f, cam)
            if (cam.trackingState == TrackingState.TRACKING) {
                cam.getViewMatrix(view, 0); cam.getProjectionMatrix(proj, 0, .02f, 60f); Matrix.multiplyMM(vp, 0, proj, 0, view, 0); drawScene()
            }
        } catch (e: SessionPausedException) { // the view outlives the session for a frame or two
        } catch (e: CameraNotAvailableException) { reading = ArReading(why = "Another app is using the camera")
        } catch (e: Exception) { reading = ArReading(why = "Tracking stopped: ${e.javaClass.simpleName}") }
    }

    private fun drawCamera() {
        glDisable(GL_DEPTH_TEST); glDepthMask(false); glUseProgram(bg)
        glActiveTexture(GL_TEXTURE0); glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, tex)
        glUniform1i(glGetUniformLocation(bg, "s"), 0); glUniform1f(glGetUniformLocation(bg, "k"), dimCamera)
        val p = glGetAttribLocation(bg, "p"); val t = glGetAttribLocation(bg, "t")
        ndc.position(0); uv.position(0)
        glVertexAttribPointer(p, 2, GL_FLOAT, false, 0, ndc); glVertexAttribPointer(t, 2, GL_FLOAT, false, 0, uv)
        glEnableVertexAttribArray(p); glEnableVertexAttribArray(t); glDrawArrays(GL_TRIANGLE_STRIP, 0, 4)
        glDisableVertexAttribArray(p); glDisableVertexAttribArray(t); glDepthMask(true); glEnable(GL_DEPTH_TEST)
    }

    private fun drawDots(b: FloatBuffer, n: Int, size: Float, lo: Int, hi: Int = lo, y0: Float = 0f, y1: Float = 1f, least: Float = 3f) {
        if (n == 0) return
        glUseProgram(dots); glUniformMatrix4fv(glGetUniformLocation(dots, "m"), 1, false, vp, 0)
        glUniform1f(glGetUniformLocation(dots, "r"), size * proj[5] * h / 2); glUniform1f(glGetUniformLocation(dots, "lim"), 160f); glUniform1f(glGetUniformLocation(dots, "low"), least * w / 540f)
        fun col(n: String, c: Int) = glUniform4f(glGetUniformLocation(dots, n), (c shr 16 and 255) / 255f, (c shr 8 and 255) / 255f, (c and 255) / 255f, 1f)
        col("a", lo); col("b", hi); glUniform2f(glGetUniformLocation(dots, "yr"), y0, max(y1, y0 + .01f))
        val p = glGetAttribLocation(dots, "p"); b.position(0)
        glVertexAttribPointer(p, 3, GL_FLOAT, false, 0, b); glEnableVertexAttribArray(p); glDrawArrays(GL_POINTS, 0, n); glDisableVertexAttribArray(p)
    }

    private fun beads(p: List<V3>, gap: Float): FloatArray {
        val o = ArrayList<Float>()
        for (i in 0 until p.size - 1) { val d = p[i + 1] - p[i]; val k = max(1, min(4000, (d.len / gap).toInt())); for (j in 0 until k) { val q = p[i] + d * (j / k.toFloat()); o += q.x; o += q.y; o += q.z } }
        p.lastOrNull()?.let { o += it.x; o += it.y; o += it.z }
        return o.toFloatArray()
    }

    private fun drawScene() {
        val now = System.currentTimeMillis()
        if (cloud.version != cloudV && now - cloudAt > 200) { val a = synchronized(lock) { cloud.toArray() }; cloudBuf = floats(a); cloudN = a.size / 3; cloudV = cloud.version; cloudAt = now }
        val y = reading.pose.y
        drawDots(cloudBuf, cloudN, .014f, 0x4DAEFF, 0xF7CB15, y - 1.5f, y + 1.2f)
        val (ks, m, l) = synchronized(lock) { Triple(strokes.toList(), marks.toList(), live?.toList()) }
        for (k in ks) beads(k.pts, k.width * .3f).let { drawDots(floats(it), it.size / 3, k.width, k.color, least = 5f) }
        l?.let { beads(it, penWidth * .3f).let { b -> drawDots(floats(b), b.size / 3, penWidth, penColor, least = 5f) } }
        if (m.isNotEmpty()) {
            beads(m, .03f).let { drawDots(floats(it), it.size / 3, .006f, 0xF1EFE8) }
            val a = FloatArray(m.size * 3) { val p = m[it / 3]; when (it % 3) { 0 -> p.x; 1 -> p.y; else -> p.z } }; drawDots(floats(a), m.size, .03f, 0xFF5C93, least = 15f)
        }
        if (mode == ArMode.DRAW) tip?.let { drawDots(floats(floatArrayOf(it.x, it.y, it.z)), 1, max(penWidth, .008f) * 1.4f, penColor, least = 9f) }
    }

    // ---- measuring ----
    private var tip: V3? = null

    private fun step(s: Session, f: Frame, cam: Camera) {
        // Count new camera images against the clock; the screen may redraw the same image several times.
        if (f.timestamp != lastFrame) { lastFrame = f.timestamp; frameN++ }
        val now = System.nanoTime()
        if (now - fpsAt > 1_000_000_000L) { fps = if (fpsAt == 0L) 0.0 else frameN * 1e9 / (now - fpsAt); fpsAt = now; frameN = 0 }
        if (cam.trackingState != TrackingState.TRACKING) {
            if (Demo.rehearse) { rehearse(); return }
            finishStroke(); smooth.clear()
            reading = ArReading(why = when (cam.trackingFailureReason) {
                TrackingFailureReason.INSUFFICIENT_LIGHT -> "Too dark to track. Add light"
                TrackingFailureReason.EXCESSIVE_MOTION -> "Moving too fast. Slow down"
                TrackingFailureReason.INSUFFICIENT_FEATURES -> "Nothing to hold on to. Aim at something with detail"
                TrackingFailureReason.CAMERA_UNAVAILABLE -> "Another app is using the camera"
                else -> "Move the phone slowly from side to side"
            }, fps = fps); return
        }
        val pose = cam.displayOrientedPose
        val src = ArrayList<RangeSource>()
        var conf = 0.0; var spread = Double.NaN; var size = "–"; var dpt = Double.NaN; var still = false; var planes = 0
        if (mode != ArMode.DRAW) {
            runCatching { f.acquireRawDepthImage16Bits().use { d -> f.acquireRawDepthConfidenceImage().use { c ->
                size = "${d.width} × ${d.height}"
                val pic = picture(d, c, cam); val r = pic.centre(); if (r != null) { conf = r.second; spread = r.third; if (r.first in 0.1..12.0 && conf > .08) src += RangeSource("Depth", r.first, max(Ranging.depthSigma(r.first, conf), r.third)) }
                if (sweeping && d.timestamp != lastDepth && abs(d.timestamp - f.timestamp) < 120_000_000) { lastDepth = d.timestamp; val m = FloatArray(16); cam.pose.toMatrix(m, 0); synchronized(lock) { pic.gather(m, cloud) } }
            } } }
            f.hitTest(w / 2f, h / 2f).firstOrNull { val t = it.trackable; t is Plane && t.isPoseInPolygon(it.hitPose) }?.let { src += RangeSource("Surface", it.distance.toDouble(), Ranging.planeSigma(it.distance.toDouble())) }
            planes = s.getAllTrackables(Plane::class.java).count { it.trackingState == TrackingState.TRACKING && it.subsumedBy == null }
        }
        if (mode == ArMode.RANGE) runCatching {
            val md = f.imageMetadata
            dpt = md.getFloat(ImageMetadata.LENS_FOCUS_DISTANCE).toDouble(); still = runCatching { md.getByte(ImageMetadata.LENS_STATE).toInt() == 0 }.getOrDefault(true)
            val k = dpt + focusTrim; if (still && k > .25) src += RangeSource("Laser-aided focus", 1 / k, Ranging.focusSigma(1 / k))
        }
        val feat = runCatching { f.acquirePointCloud().use { it.ids.remaining() } }.getOrDefault(0)
        act(pose, src) { b -> val z = pose.zAxis
            ArReading(true, "Tracking", b, src, conf, spread, dpt, still, feat, planes, size, fps, V3(pose.tx(), pose.ty(), pose.tz()), Math.toDegrees(asin(-z[1].toDouble().coerceIn(-1.0, 1.0)))) }
    }

    /** Everything that follows from knowing where the phone is and how far it sees: steady the range, place marks, extend the stroke. */
    private fun act(pose: Pose, src: List<RangeSource>, tell: (RangeSource?) -> ArReading) {
        var best = Ranging.fuse(src)
        if (best != null) {
            smooth.addLast(best.d); if (smooth.size > 7) smooth.removeFirst()
            val mid = smooth.sorted()[smooth.size / 2]
            if (abs(mid - best.d) > max(.15, best.d * .12) && smooth.size >= 7) smooth.clear() // aimed at something else
            best = RangeSource(best.name, mid, best.sigma)
        } else smooth.clear()
        if (wantMark) { wantMark = false; best?.let { b -> val p = pose.transformPoint(floatArrayOf(0f, 0f, -b.d.toFloat())); synchronized(lock) { marks += V3(p[0], p[1], p[2]) }; version++ } }
        if (mode == ArMode.DRAW) stroke(pose)
        reading = tell(best)
    }

    private fun picture(d: android.media.Image, c: android.media.Image, cam: Camera): DepthPicture {
        val k = cam.textureIntrinsics; val dim = k.imageDimensions; val sx = d.width / dim[0].toFloat(); val sy = d.height / dim[1].toFloat()
        return DepthPicture(d.width, d.height, d.planes[0].buffer.order(ByteOrder.LITTLE_ENDIAN), d.planes[0].rowStride, c.planes[0].buffer, c.planes[0].rowStride,
            k.focalLength[0] * sx, k.focalLength[1] * sy, k.principalPoint[0] * sx, k.principalPoint[1] * sy)
    }

    private fun stroke(pose: Pose) {
        val p = pose.transformPoint(floatArrayOf(0f, if (reach < .05f) .03f else 0f, -reach)); val now = V3(p[0], p[1], p[2])
        val t = tip?.takeIf { (it - now).len < .3f }?.let { it + (now - it) * .55f } ?: now; tip = t
        synchronized(lock) {
            if (pen) { val l = live ?: ArrayList<V3>().also { live = it }; if (l.isEmpty() || (l.last() - t).len > .004f) l += t } else finishStroke()
        }
    }

    private fun finishStroke() = synchronized(lock) { live?.let { if (it.size > 2) { strokes += Stroke(penColor, penWidth, it.toList()); version++ } }; live = null }

    /** Test aid: walks a known circle instead of tracking, so marking, drawing and rendering can be checked on an emulator. */
    private val t0 = System.nanoTime()
    private fun rehearse() {
        val t = (System.nanoTime() - t0) / 1e9; val a = t * .5; val pose = Pose(floatArrayOf((.9 * sin(a)).toFloat(), (.25 * sin(2 * a)).toFloat(), (.9 * cos(a)).toFloat()), floatArrayOf(0f, sin(a / 2).toFloat(), 0f, cos(a / 2).toFloat()))
        val src = listOf(RangeSource("Depth", 1.4, .04))
        if (mode != ArMode.DRAW || pen) act(pose, src) { b -> ArReading(true, "Tracking", b, src, .8, .01, .7, true, 200, 1, "rehearsal", fps, V3(pose.tx(), pose.ty(), pose.tz()), 0.0) }
        else { finishStroke(); reading = ArReading(true, "Tracking", null, src, fps = fps) }
        Pose(floatArrayOf(.7f, 1.1f, 3f), floatArrayOf(-.17f, .11f, .02f, .98f)).inverse().toMatrix(view, 0); Matrix.perspectiveM(proj, 0, 55f, w / h.toFloat(), .02f, 60f)
        Matrix.multiplyMM(vp, 0, proj, 0, view, 0); drawScene()
    }

    /** Stand-in readings for demo mode. */
    fun demo(t: Double) {
        val d = 2.18 + .012 * sin(t * 1.7)
        val s = listOf(RangeSource("Depth", d + .01, .062), RangeSource("Surface", d - .004, .034), RangeSource("Laser-aided focus", d + .16, .57)).let { if (mode == ArMode.RANGE) it else it.take(2) }
        reading = ArReading(true, "Tracking", Ranging.fuse(s), s, .82, .014, .43, true, 214, 3, "160 × 90", 30.0, V3(.1f, 0f, .2f), 2.4)
    }
    fun load(s: Scene) { synchronized(lock) { strokes.clear(); strokes += s.strokes; marks.clear(); marks += s.marks; for (i in 0 until s.cloudSize) cloud.add(s.cloud[3 * i], s.cloud[3 * i + 1], s.cloud[3 * i + 2], 2f) }; version++ }
}
