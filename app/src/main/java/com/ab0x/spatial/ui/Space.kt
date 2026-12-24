package com.ab0x.spatial.ui

import android.Manifest
import android.app.Activity
import android.opengl.GLSurfaceView
import android.os.SystemClock
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.ab0x.spatial.Keys
import com.ab0x.spatial.core.*
import com.ab0x.spatial.device.*
import com.google.ar.core.ArCoreApk
import kotlinx.coroutines.*
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.*

private val Paper = Color(0xFFF1EFE8)

/** Camera window shared by the three spatial tools, with everything that can stop it explained in place. */
@Composable
private fun ArStage(e: ArEngine, m: Modifier, over: @Composable BoxScope.() -> Unit) {
    val c = LocalContext.current; val act = LocalActivity.current
    var cam by remember { mutableStateOf(c.granted(Manifest.permission.CAMERA)) }; var ready by remember { mutableStateOf(false) }; var issue by remember { mutableStateOf("") }; var install by remember { mutableStateOf(false) }; var tries by remember { mutableIntStateOf(0) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { cam = it; if (!it) issue = "Allow the camera in the phone's settings to use this tool." }
    val gl = remember { mutableStateOf<GLSurfaceView?>(null) }
    fun begin(a: Activity) {
        issue = ""; try {
            when (val s = ArCoreApk.getInstance().checkAvailability(c)) {
                ArCoreApk.Availability.SUPPORTED_INSTALLED -> { e.open(a); e.session?.resume(); gl.value?.onResume(); ready = true }
                ArCoreApk.Availability.SUPPORTED_APK_TOO_OLD, ArCoreApk.Availability.SUPPORTED_NOT_INSTALLED -> { install = true; issue = "Needs Google Play Services for AR, a free add-on that tracks the phone's movement." }
                else -> issue = if (s.isTransient && tries < 20) "Checking this phone" else "Google's motion tracking does not support this phone, so distance, mapping and drawing cannot run here. The other tools still work."
            }
        } catch (x: Exception) { android.util.Log.w("SpatialAR", "start failed", x); issue = "The camera could not start: ${x.javaClass.simpleName}. Close other camera apps and try again." }
    }
    if (!Demo.on) {
        LaunchedEffect(cam) { if (!cam) { if (tries++ == 0) ask.launch(Manifest.permission.CAMERA) } else if (act != null) { begin(act); while (issue == "Checking this phone") { delay(250); tries++; begin(act) } } }
        LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { if (cam && act != null && !ready) begin(act) else if (ready) runCatching { e.session?.resume(); gl.value?.onResume() }.onFailure { issue = "The camera is busy. Go back and open this tool again." } }
        LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { if (ready) { gl.value?.onPause(); runCatching { e.session?.pause() } } }
        DisposableEffect(e) { onDispose { gl.value?.onPause(); runCatching { e.session?.pause() }; e.close() } }
    } else LaunchedEffect(e) { val t0 = SystemClock.elapsedRealtime(); while (true) { e.demo((SystemClock.elapsedRealtime() - t0) / 1000.0); delay(60) } }
    Box(m.background(Color(0xFF14171A)).clipToBounds()) {
        if (Demo.on) { if (e.mode != ArMode.RANGE) SceneView(remember(e.version) { e.scene() }, remember { ViewState() }, Modifier.fillMaxSize(), dark = true) }
        else if (ready) AndroidView({ x -> GLSurfaceView(x).apply { preserveEGLContextOnPause = true; setEGLContextClientVersion(2); setEGLConfigChooser(8, 8, 8, 8, 16, 0); setRenderer(e); renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY; gl.value = this } }, Modifier.fillMaxSize())
        if (ready || Demo.on) { over(); if (!e.reading.tracking) Txt(e.reading.why, T.strong, Color(0xFF1B1E21), Modifier.align(Alignment.BottomCenter).padding(14.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xFFF7CB15)).padding(horizontal = 14.dp, vertical = 8.dp)) }
        else Column(Modifier.align(Alignment.Center).padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Txt(if (!cam && issue.isEmpty()) "This tool tracks movement with the camera. Nothing is recorded." else issue.ifEmpty { "Starting" }, T.body, Paper, align = androidx.compose.ui.text.style.TextAlign.Center)
            if (!cam) Btn("Allow camera", Paint.PINK, Modifier.padding(top = 16.dp)) { ask.launch(Manifest.permission.CAMERA) }
            if (install && act != null) Btn("Install add-on", Paint.PINK, Modifier.padding(top = 16.dp)) { runCatching { ArCoreApk.getInstance().requestInstall(act, true) }.onFailure { issue = "The add-on was not installed." } }
        }
    }
}

@Composable private fun BoxScope.Reticle(c: Color, r: Float = 26f) = Canvas(Modifier.align(Alignment.Center).size(110.dp)) { target(Color(0x99000000), center, r.dp.toPx(), 6.dp.toPx(), .5f, 1.55f); target(c, center, r.dp.toPx(), 3.dp.toPx(), .5f, 1.55f) }

private val PinkRaw = Color(0xFFFF5C93)

@Composable
fun DistanceScreen(prefs: Prefs, start: Int, back: () -> Unit) {
    val paint = Paint.PINK; var tab by remember { mutableIntStateOf(start) }; val e = remember { ArEngine(ArMode.RANGE, prefs) }
    var hold by remember { mutableStateOf<RangeSource?>(null) }; val log = remember { mutableStateListOf<Double>() }; var ask by remember { mutableStateOf(false) }; var view by remember { mutableStateOf(true) }
    ToolFrame("Distance", paint, back, listOf("Measure", "Live data", "How it works"), tab, { tab = it }, scroll = false) {
        ArStage(e, Modifier.fillMaxWidth().padding(top = 0.dp).then(when (tab) { 0 -> Modifier.weight(.8f); 1 -> Modifier.height(170.dp); else -> Modifier.height(1.dp) })) { Reticle(if (e.reading.best != null) PinkRaw else Paper) }
        if (tab == 2) { Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) { Lesson(Lessons.distance, paint); Spacer(Modifier.height(32.dp)) }; return@ToolFrame }
        val r = e.reading; val b = hold ?: r.best
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) { Pad(top = 14.dp) {
            if (tab == 0) {
                Row(verticalAlignment = Alignment.Bottom) { Reading(b?.d?.f(2) ?: "–", "m", m = Modifier.weight(1f)); Txt(if (b == null) "" else "± ${(b.sigma * 100).f(0)} cm", T.mid, ink.dim, Modifier.padding(bottom = 14.dp)) }
                Txt(when { hold != null -> "Held. Touch Hold again to release."; b == null -> "Sweep the phone gently from side to side so it can judge depth."; else -> "From the camera to the target." }, T.small, ink.dim)
                Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) { Btn(if (hold == null) "Hold" else "Release", paint, Modifier.weight(1f), b != null) { hold = if (hold == null) r.best else null }; Btn("Log it", m = Modifier.weight(1f), on = b != null) { b?.let { log.add(0, it.d) } } }
                Head("Three ways of knowing"); Sources(r.sources, b)
                if (log.isNotEmpty()) { Head("Logged"); Params(log.take(20).mapIndexed { i, d -> Param("Reading ${log.size - i}", "${d.f(3)} m") }); if (log.size > 1) Txt("First two multiplied: ${(log[0] * log[1]).f(2)} m²", T.small, ink.dim, Modifier.padding(top = 6.dp)) }
                Head("Calibrate the focus reading"); Txt("Stand a measured distance under 1 m from a wall, aim, and enter it.", T.small, ink.dim, Modifier.padding(bottom = 10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Btn("Enter true distance", m = Modifier.weight(1f), on = !r.dioptre.isNaN()) { ask = true }; Btn(if (view) "Dim camera" else "Show camera", m = Modifier.weight(1f)) { view = !view; e.dimCamera = if (view) .72f else .18f } }
                Spacer(Modifier.height(28.dp))
            } else {
                Params(listOf(Param("Distance", b?.let { "${it.d.f(3)} ± ${it.sigma.f(3)} m" } ?: "–", b?.let { "from " + it.name.lowercase() })) + r.sources.map { Param(it.name, "${it.d.f(3)} ± ${it.sigma.f(3)} m") } + listOf(
                    Param("Lens position", "${r.dioptre.f(3)} dioptres", if (r.lensStill) "settled" else "moving"), Param("Focus correction", "${e.focusTrim.f(3)} dioptres"), Param("Depth confidence", "${(r.depthConf * 100).f(0)} %"), Param("Depth spread at centre", "${(r.depthSpread * 100).f(1)} cm"), Param("Depth image", r.depthSize), Param("Tracked features", r.features.toString()), Param("Flat surfaces found", r.planes.toString()),
                    Param("Camera frames", "${r.fps.f(0)} per second"), Param("Tilt", "${r.tiltDeg.f(1)}°"), Param("Horizontal part", b?.let { "${(it.d * cos(Math.toRadians(r.tiltDeg))).f(2)} m" } ?: "–"), Param("Vertical part", b?.let { "${(it.d * sin(Math.toRadians(r.tiltDeg))).f(2)} m" } ?: "–"), Param("Light there and back", b?.let { "${(it.d * 6.671).f(1)} ns" } ?: "–"), Param("Phone position", r.pose.let { "${it.x.f(2)}, ${it.y.f(2)}, ${it.z.f(2)} m" })))
                Spacer(Modifier.height(28.dp))
            }
        } }
    }
    if (ask) Ask("True distance to the target", "", "m", true, { ask = false }) { s -> s.replace(',', '.').toDoubleOrNull()?.let { v -> if (v in .1..3.0 && !e.reading.dioptre.isNaN()) { e.focusTrim = 1 / v - e.reading.dioptre; prefs.put("focusTrim", e.focusTrim) } }; ask = false }
}

/** Each source as a bar with its own error band, on one scale. */
@Composable
private fun Sources(l: List<RangeSource>, best: RangeSource?) {
    val k = ink; val pink = Paint.PINK.color; val top = ceil(max(1.0, l.maxOfOrNull { it.d + it.sigma } ?: 1.0))
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) { for ((n, w) in listOf("Laser-aided focus" to "Where the lens settled. Best under 1 m", "Depth" to "How the view shifts as you move", "Surface" to "A flat plane fitted to many points")) {
        val s = l.firstOrNull { it.name == n }
        Column { Row { Column(Modifier.weight(1f)) { Txt(n, T.strong); Txt(w, T.tick, ink.dim) }; Txt(s?.let { "${it.d.f(2)} m" } ?: "–", T.data, if (s == null) ink.dim else ink.text) }
            Canvas(Modifier.fillMaxWidth().padding(top = 5.dp).height(14.dp)) { drawLine(k.line, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), 1.5.dp.toPx())
                fun x(d: Double) = (d / top).toFloat().coerceIn(0f, 1f) * size.width
                if (s != null) { drawLine(pink.copy(alpha = .4f), Offset(x(s.d - s.sigma), size.height / 2), Offset(x(s.d + s.sigma), size.height / 2), 8.dp.toPx()); drawCircle(pink, 5.dp.toPx(), Offset(x(s.d), size.height / 2)) }
                if (best != null) drawLine(k.text, Offset(x(best.d), 0f), Offset(x(best.d), size.height), 2.dp.toPx()) } }
    } }
}

private fun stamp(k: String) = "$k ${SimpleDateFormat("d MMM HH.mm", Locale.US).format(Date())}"

@Composable
fun MapScreen(prefs: Prefs, start: Int, back: () -> Unit, saved: () -> Unit) {
    val c = LocalContext.current; val paint = Paint.PINK; var tab by remember { mutableIntStateOf(start) }; val e = remember { ArEngine(ArMode.MAP, prefs).apply { if (Demo.on) load(Samples.room()) } }
    var sweep by remember { mutableStateOf(false) }; var dim by remember { mutableStateOf(false) }; val t by rememberTick(200)
    val scope = rememberCoroutineScope(); fun keep(k: String) { scope.launch { withContext(Dispatchers.IO) { Captures.save(c, stamp(k), e.scene()) }; saved() } }
    ToolFrame("Point map", paint, back, listOf("Measure", "Live data", "How it works"), tab, { tab = it }, scroll = false) {
        ArStage(e, Modifier.fillMaxWidth().then(when (tab) { 0 -> Modifier.weight(1.5f); 1 -> Modifier.height(200.dp); else -> Modifier.height(1.dp) })) { if (!Demo.on) Reticle(if (e.reading.best != null) PinkRaw else Paper); e.reading.best?.let { Txt("${it.d.f(2)} m", T.mid, Paper, Modifier.align(Alignment.TopEnd).padding(14.dp)) } }
        if (tab == 2) { Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) { Lesson(Lessons.map, paint); Spacer(Modifier.height(32.dp)) }; return@ToolFrame }
        val m = remember(e.version) { e.markList }; val n = if (t >= 0) e.cloudSize else 0
        if (tab == 0) Pad(Modifier.padding(bottom = 16.dp), top = 12.dp) {
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                @Composable fun one(a: String, v: String, u: String) = Column(Modifier.weight(1f)) { Txt(a, T.tick, ink.dim, lines = 1); Reading(v, u, T.mid) }
                one("Last side", if (m.size > 1) (m[m.size - 1] - m[m.size - 2]).len.f(2) else "–", "m"); one("Area, ${m.size} points", if (m.size > 2) Shape.area(m).f(2) else "–", "m²"); one("Swept", if (n > 9999) "${(n / 1000.0).f(0)}k" else "$n", "dots")
            }
            Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) { Btn("Mark point", paint, Modifier.weight(1f), e.reading.best != null) { e.mark() }; Btn(if (sweep) "Stop sweep" else "Sweep", if (sweep) Paint.YELLOW else null, Modifier.weight(1f)) { sweep = !sweep; e.sweeping = sweep } }
            Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) { Btn("Undo", m = Modifier.weight(1f), on = m.isNotEmpty()) { e.undo() }; Btn(if (dim) "Camera" else "Dots only", m = Modifier.weight(1f)) { dim = !dim; e.dimCamera = if (dim) .1f else .72f }; Btn("Save", m = Modifier.weight(1f), on = m.isNotEmpty() || n > 0) { e.sweeping = false; keep("Map") } }
        } else Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) { Pad { val r = e.reading; Params(listOf(Param("Range to target", r.best?.let { "${it.d.f(3)} ± ${it.sigma.f(3)} m" } ?: "–", r.best?.name), Param("Points marked", "${m.size}"), Param("Perimeter", if (m.size > 2) "${((m + m[0]).zipWithNext { a, b -> (b - a).len }.sum()).f(3)} m" else "–"), Param("Swept dots", "$n", "averaged into 2 cm cells, up to 150,000"), Param("Depth image", r.depthSize), Param("Depth confidence", "${(r.depthConf * 100).f(0)} %", "a sweep keeps readings above 45 %"), Param("Tracked features", "${r.features}"), Param("Flat surfaces", "${r.planes}"), Param("Camera frames", "${r.fps.f(0)} per second"), Param("Phone position", r.pose.let { "${it.x.f(2)}, ${it.y.f(2)}, ${it.z.f(2)} m" })) + m.mapIndexed { i, p -> Param("Point ${i + 1}", "${p.x.f(3)}, ${p.y.f(3)}, ${p.z.f(3)}", if (i > 0) "${(p - m[i - 1]).len.f(3)} m from the last" else null) }); Spacer(Modifier.height(28.dp)) } }
    }
}

@Composable
fun DrawScreen(prefs: Prefs, start: Int, back: () -> Unit, saved: () -> Unit) {
    val c = LocalContext.current; val paint = Paint.GREEN; var tab by remember { mutableIntStateOf(start) }; val e = remember { ArEngine(ArMode.DRAW, prefs).apply { if (Demo.on) load(Samples.knot()) } }
    var down by remember { mutableStateOf(false) }; var col by remember { mutableStateOf(Paint.PINK) }; var wide by remember { mutableDoubleStateOf(8.0) }; var ahead by remember { mutableStateOf(true) }
    fun press(on: Boolean) { down = on; e.pen = on }
    DisposableEffect(Unit) { Keys.hold = { press(it) }; onDispose { Keys.hold = null } }
    SideEffect { e.penColor = col.raw; e.penWidth = (wide / 1000).toFloat(); e.reach = if (ahead) .25f else 0f }
    val scope = rememberCoroutineScope(); fun keep(k: String) { scope.launch { withContext(Dispatchers.IO) { Captures.save(c, stamp(k), e.scene()) }; saved() } }
    ToolFrame("Air drawing", paint, back, listOf("Draw", "Live data", "How it works"), tab, { tab = it }, scroll = false) {
        ArStage(e, Modifier.fillMaxWidth().then(when (tab) { 0 -> Modifier.weight(1f); 1 -> Modifier.height(200.dp); else -> Modifier.height(1.dp) })) {}
        if (tab == 2) { Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) { Lesson(Lessons.draw, paint); Spacer(Modifier.height(32.dp)) }; return@ToolFrame }
        val n = remember(e.version) { e.strokeCount }; val len = remember(e.version) { e.inkLength }
        if (tab == 0) Pad(Modifier.padding(bottom = 14.dp), top = 12.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) { Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(2.dp)) { Paint.entries.filter { it != Paint.PURPLE }.forEach { p -> Box(Modifier.size(42.dp).clip(CircleShape).clickable { col = p }.semantics { contentDescription = "${p.name.lowercase()} paint" }.padding(6.dp).then(if (p == col) Modifier.border(2.5.dp, ink.text, CircleShape) else Modifier).padding(5.dp).clip(CircleShape).background(Color(p.raw))) } }; Txt("${len.f(2)} m", T.mid) }
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) { Pick(listOf(4.0 to "4", 8.0 to "8", 16.0 to "16 mm"), wide, paint, Modifier.weight(1f)) { wide = it }; Pick(listOf(true to "25 cm ahead", false to "At phone"), ahead, paint, Modifier.weight(1.25f)) { ahead = it } }
            Box(Modifier.padding(top = 10.dp).fillMaxWidth().height(84.dp).clip(RoundedCornerShape(8.dp)).background(if (down) Color(col.raw) else ink.raised).pointerInput(Unit) { awaitEachGesture { awaitFirstDown(); press(true); waitForUpOrCancellation(); press(false) } }, Alignment.Center) { Txt(if (down) "Drawing" else "Hold to draw, or hold a volume key", T.strong, if (down) Color(0xFF14171A) else ink.text) }
            Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) { Btn("Undo", m = Modifier.weight(1f), on = n > 0) { e.undo() }; Btn("Clear", m = Modifier.weight(1f), on = n > 0) { e.clear() }; Btn("Save", paint, Modifier.weight(1f), n > 0) { keep("Drawing") } }
        } else Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) { Pad { val r = e.reading; val (a, b) = remember(e.version) { e.scene().bounds() }; Params(listOf(Param("Tracking", r.why), Param("Phone position", r.pose.let { "${it.x.f(3)}, ${it.y.f(3)}, ${it.z.f(3)} m" }), Param("Tilt", "${r.tiltDeg.f(1)}°"), Param("Tracked features", "${r.features}", "more is steadier; under 50 will wander"), Param("Camera frames", "${r.fps.f(0)} per second"), Param("Strokes", "$n"), Param("Line drawn", "${len.f(3)} m"), Param("Size, wide × high × deep", "${(b.x - a.x).f(2)} × ${(b.y - a.y).f(2)} × ${(b.z - a.z).f(2)} m"), Param("Point spacing", "4 mm"))) } }
    }
}

object Samples {
    fun knot() = Scene(listOf(Stroke(Paint.GREEN.raw, .016f, List(160) { val t = 2 * PI * it / 160; V3((.12 * (sin(t) + 2 * sin(2 * t))).toFloat(), (.12 * (cos(t) - 2 * cos(2 * t))).toFloat(), (-.14 * sin(3 * t)).toFloat()) }, true),
        Stroke(Paint.PINK.raw, .008f, List(90) { val t = it / 89.0; V3((-.45 + .9 * t).toFloat(), (-.42 + .035 * sin(t * 26)).toFloat(), .05f) })))
    fun room(): Scene {
        val r = Random(4); val o = ArrayList<Float>(); fun p(x: Double, y: Double, z: Double) { o += (x + r.nextGaussian() * .008).toFloat(); o += (y + r.nextGaussian() * .008).toFloat(); o += (z + r.nextGaussian() * .008).toFloat() }
        repeat(9000) { when (it % 4) { 0 -> p(r.nextDouble() * 3.2, 0.0, r.nextDouble() * 2.4); 1 -> p(r.nextDouble() * 3.2, r.nextDouble() * 2.1, 0.0); 2 -> p(0.0, r.nextDouble() * 2.1, r.nextDouble() * 2.4); else -> { val a = r.nextInt(3); val u = r.nextDouble(); val v = r.nextDouble(); when (a) { 0 -> p(1.4 + u * 1.2, .72, .7 + v * .7); 1 -> p(1.4 + u * 1.2, .72 * v, 1.4); else -> p(2.6, .72 * u, .7 + v * .7) } } } }
        return Scene(marks = listOf(V3(0f, 0f, 0f), V3(3.2f, 0f, 0f), V3(3.2f, 0f, 2.4f), V3(0f, 0f, 2.4f)), cloud = o.toFloatArray())
    }
}
